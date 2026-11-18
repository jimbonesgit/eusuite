package com.eumeter.keys

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG
import android.hardware.biometrics.BiometricPrompt
import android.net.Uri
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.provider.DocumentsContract
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Button
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.documentfile.provider.DocumentFile
import com.eumeter.keys.core.DeviceRecord
import com.eumeter.keys.core.FileFolder
import com.eumeter.keys.core.Layout
import com.eumeter.keys.core.VaultFolder
import com.eumeter.keys.fill.AutofillSettings
import com.eumeter.keys.ui.IconLabel
import com.eumeter.keys.ui.Label
import com.eumeter.keys.ui.LockPlatform
import com.eumeter.keys.ui.WeighedButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.coroutines.resume

/**
 * eulock on the phone. Its files live in its own app storage (no backup, no
 * device-to-device transfer: see data_extraction_rules.xml):
 *
 *   files/device.json      this phone's record
 *   files/vault-local/     this phone's private copy of the vault
 *
 * Fingerprint unlock: the phrase's 32 bytes sealed by an Android keystore AES
 * key that needs a strong biometric (class 3: the fingerprint) for EVERY use
 * (timeout 0), through the system's own prompt. The key never leaves the
 * keystore, and the phone destroys it when a fingerprint is ADDED or the
 * screen lock is removed — so a finger enrolled by someone who learned the
 * PIN opens nothing; the 24 words are asked again and it can be turned on
 * afresh. Losing the key loses nothing: the words still open the vault.
 *
 * The screen lock (PIN/pattern) is deliberately NOT accepted in the
 * fingerprint's place. A key that takes the screen lock is not destroyed by a
 * new fingerprint, so accepting it would make the phone's PIN a second key to
 * the vault; the fallback for a finger that won't read is the 24 words.
 * (Until 2026-11-17 the key took either; such a key, if one exists, still
 * opens with the fingerprint and is replaced the next time it is turned on.)
 */
class AndroidPlatform(appContext: Context) : LockPlatform {
    private val ctx: Context = appContext.applicationContext

    /**
     * The screen on show, for what needs one (the unlock prompt, Android's
     * settings). The vault outlives a screen ([Held]), so this is set and
     * cleared as screens come and go, never kept past its screen.
     */
    var activity: ComponentActivity? = null

    constructor(activity: ComponentActivity) : this(activity.applicationContext) { this.activity = activity }

    override val deviceWord = "phone"
    override val quickName = "fingerprint"
    override val quickSwitchLabel = "Unlock with fingerprint"
    override val quickRevealsPhrase = false
    override val quickNote = "If a fingerprint is added to this phone later, the phone switches this off and eulock asks for the 24 words once more."
    override val quickNeedsSecret = false

    /** eulock › Protect: sealed backups of the family's apps (AndroidProtect). */
    override val protect: com.eumeter.keys.ui.ProtectPlatform by lazy { AndroidProtect(ctx) }

    /** Set by the screen's owner: eulock is sending the person out for something it waits on. */
    var errand: () -> Unit = {}

    override fun quickAvailable(): Boolean =
        ctx.getSystemService(BiometricManager::class.java).canAuthenticate(BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS

    private val recordFile get() = AtomicFile(File(ctx.filesDir, "device.json"))
    private val localDir get() = File(ctx.filesDir, "vault-local")

    override fun loadDevice(): DeviceRecord? =
        runCatching { DeviceRecord.parse(recordFile.readFully().toString(Charsets.UTF_8)) }.getOrNull()

    override fun saveDevice(record: DeviceRecord) {
        val f = recordFile
        val out = f.startWrite()
        try { out.write(record.toJson().toByteArray(Charsets.UTF_8)); f.finishWrite(out) } catch (e: IOException) { f.failWrite(out); throw e }
    }

    override fun forgetDevice() {
        recordFile.delete()
        localDir.deleteRecursively()
    }

    override fun localFolder(): VaultFolder = FileFolder(localDir, "this phone")

    override fun setAsideLocal() {
        if (localDir.exists()) localDir.renameTo(File(ctx.filesDir, "vault-local-set-aside-${System.currentTimeMillis()}"))
    }

    override fun openFolder(ref: String): VaultFolder? {
        val uri = runCatching { Uri.parse(ref) }.getOrNull() ?: return null
        val granted = ctx.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission && it.isWritePermission }
        if (!granted) return null
        val picked = DocumentFile.fromTreeUri(ctx, uri) ?: return null
        return SafFolder(ctx, picked, picked.name ?: "your folder")
    }

    // ---- quick unlock -------------------------------------------------------

    private fun alias(deviceId: String) = "eulock.quick.$deviceId"

    private fun keystore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    override suspend fun enrolQuick(entropy: ByteArray, deviceId: String, secret: CharArray?): JSONObject? {
        val alias = alias(deviceId)
        val key = withContext(Dispatchers.IO) {
            val ks = keystore()
            if (ks.containsAlias(alias)) ks.deleteEntry(alias)
            KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
                init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .setUserAuthenticationRequired(true)
                    .setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
                    .setInvalidatedByBiometricEnrollment(true)
                    .build())
                generateKey()
            }
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
        val ok = authenticate(cipher, "Unlock eulock with fingerprint", "Not now") ?: run { dropAlias(alias); return null }
        val blob = ok.doFinal(entropy)
        val b64 = Base64.getEncoder()
        return JSONObject().put("type", TYPE).put("alias", alias)
            .put("iv", b64.encodeToString(ok.iv)).put("blob", b64.encodeToString(blob))
    }

    override suspend fun unlockQuick(quick: JSONObject, deviceId: String, secret: CharArray?): ByteArray? {
        if (quick.optString("type") != TYPE) return null
        val b64 = Base64.getDecoder()
        val cipher = withContext(Dispatchers.IO) { decryptCipher(quick) } ?: return null
        val ok = authenticate(cipher, "eulock", "Use the 24 words") ?: return null
        return runCatching { ok.doFinal(b64.decode(quick.getString("blob"))) }.getOrNull()
    }

    /** The cipher that opens [quick] once the fingerprint is given; null when the phone no longer has its key. */
    private fun decryptCipher(quick: JSONObject): Cipher? = try {
        (keystore().getKey(quick.getString("alias"), null) as? SecretKey)?.let { key ->
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, Base64.getDecoder().decode(quick.getString("iv"))))
            }
        }
    } catch (_: KeyPermanentlyInvalidatedException) {
        null
    }

    /**
     * False only when the key is certainly gone (deleted, or invalidated by a
     * new fingerprint / a removed screen lock). Any other trouble reading the
     * keystore leaves quick unlock as it is: it is not switched off on a doubt.
     */
    override fun quickUsable(quick: JSONObject): Boolean {
        if (quick.optString("type") != TYPE) return true
        return try {
            val key = keystore().getKey(quick.getString("alias"), null) as? SecretKey ?: return false
            Cipher.getInstance("AES/GCM/NoPadding").init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, Base64.getDecoder().decode(quick.getString("iv"))))
            true
        } catch (_: KeyPermanentlyInvalidatedException) {
            false
        } catch (_: Exception) {
            true
        }
    }

    override fun dropQuick(quick: JSONObject?) {
        quick?.optString("alias")?.takeIf { it.isNotEmpty() }?.let { dropAlias(it) }
    }

    private fun dropAlias(alias: String) { runCatching { keystore().deleteEntry(alias) } }

    /**
     * The system's own fingerprint prompt, bound to [cipher]: the key answers
     * only to a fingerprint the phone itself has just checked. Null if
     * cancelled ([leave] is the prompt's way out) or failed.
     */
    private suspend fun authenticate(cipher: Cipher, title: String, leave: String): Cipher? = withContext(Dispatchers.Main) {
        val activity = activity ?: return@withContext null
        suspendCancellableCoroutine { cont ->
            val cancel = CancellationSignal()
            val prompt = BiometricPrompt.Builder(activity)
                .setTitle(title)
                .setAllowedAuthenticators(BIOMETRIC_STRONG)
                .setNegativeButton(leave, activity.mainExecutor) { _, _ -> if (cont.isActive) cont.resume(null) }
                .build()
            prompt.authenticate(BiometricPrompt.CryptoObject(cipher), cancel, activity.mainExecutor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        if (cont.isActive) cont.resume(result.cryptoObject?.cipher)
                    }
                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        if (cont.isActive) cont.resume(null)
                    }
                })
            cont.invokeOnCancellation { cancel.cancel() }
        }
    }

    // ---- clipboard ------------------------------------------------------------

    private val handler = Handler(Looper.getMainLooper())

    /**
     * Clears the clipboard if it still holds eulock's copy. In the foreground
     * that is known (the clip's label). In the background Android (10+) shows
     * no app the clipboard, so it can't be known — and then it IS cleared: a
     * password left there is the worse mistake. Runs in this process; if
     * Android ends eulock before the time is up, nothing clears the clipboard.
     */
    private val clearClip = Runnable {
        runCatching {
            val cm = ctx.getSystemService(ClipboardManager::class.java)
            val d = cm.primaryClipDescription
            if (d == null || d.label == CLIP_LABEL) cm.clearPrimaryClip()
        }
    }

    override fun copy(text: String, sensitive: Boolean, clearSeconds: Int) {
        val cm = ctx.getSystemService(ClipboardManager::class.java)
        val clip = ClipData.newPlainText(if (sensitive) CLIP_LABEL else "text", text)
        // Keeps the system's copy preview from showing it (Android 13+ honours this).
        if (sensitive) clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
        cm.setPrimaryClip(clip)
        // One clearing, counted from the newest copy; a plain copy (a username) replaces a secret one and needs none.
        handler.removeCallbacks(clearClip)
        if (sensitive) handler.postDelayed(clearClip, clearSeconds * 1000L)
    }

    private val prefs get() = ctx.getSharedPreferences("eulock-screen", Context.MODE_PRIVATE)

    /**
     * Where the folder chooser opens (EXTRA_INITIAL_URI): the folder asked
     * for, else the one last chosen on this phone, else Documents — never the
     * storage root every time. A hint only: the chooser falls back by itself
     * where the folder is gone or its provider doesn't take hints.
     */
    private fun chooserStart(startAt: String): Uri? {
        val tree = startAt.ifEmpty { prefs.getString(LAST_FOLDER, "").orEmpty() }
        if (tree.isNotEmpty()) runCatching {
            val u = Uri.parse(tree)
            return DocumentsContract.buildDocumentUriUsingTree(u, DocumentsContract.getTreeDocumentId(u))
        }
        return runCatching { DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Documents") }.getOrNull()
    }

    @Composable
    override fun FolderButton(text: String, startAt: String, weighty: Boolean, onPicked: (ref: String, label: String) -> Unit) {
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) {
                ctx.contentResolver.takePersistableUriPermission(uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                prefs.edit().putString(LAST_FOLDER, uri.toString()).apply()
                onPicked(uri.toString(), DocumentFile.fromTreeUri(ctx, uri)?.name ?: "your folder")
            }
        }
        WeighedButton(weighty, onClick = { errand(); launcher.launch(chooserStart(startAt)) }, modifier = Modifier.fillMaxWidth()) {
            IconLabel(Icons.Outlined.Folder, text)
        }
    }

    @Composable
    override fun FileButton(text: String, onPicked: (name: String, open: () -> java.io.InputStream) -> Unit) {
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                val name = DocumentFile.fromSingleUri(ctx, uri)?.name ?: "export"
                onPicked(name) { ctx.contentResolver.openInputStream(uri) ?: throw IOException("can't open $name") }
            }
        }
        FilledTonalButton(onClick = { errand(); launcher.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) { Label(text) }
    }

    @Composable
    override fun codeScanner(onScanned: (String) -> Unit): (() -> Unit)? = rememberCodeScanner(ctx, errand, { toast(it) }, onScanned)

    @Composable
    override fun ExtraSettings(model: com.eumeter.keys.ui.LockModel) { activity?.let { AutofillSettings(it) } }

    private fun toast(text: String) = handler.post { Toast.makeText(ctx, text, Toast.LENGTH_LONG).show() }

    companion object {
        const val TYPE = "android-keystore"
        const val CLIP_LABEL = "eulock"
        const val LAST_FOLDER = "lastFolder"
    }
}

/**
 * The synced folder through Android's storage access framework. The picked
 * folder is used as-is when it is an eulock folder, else its eulock/ child.
 * Every write is read back and compared: a provider that didn't take it
 * whole is an error (the change stays pending), never a silent half-write.
 */
class SafFolder(private val ctx: Context, private val picked: DocumentFile, override val label: String) : VaultFolder {

    private fun root(create: Boolean): DocumentFile? {
        if (!picked.exists()) throw IOException("folder not available")
        if (picked.name == Layout.DIR || picked.findFile(Layout.HEADER) != null || picked.findFile(Layout.VAULT)?.isDirectory == true) return picked
        return picked.findFile(Layout.DIR) ?: if (create) picked.createDirectory(Layout.DIR) ?: throw IOException("can't create the eulock folder") else null
    }

    private fun vaultDir(create: Boolean): DocumentFile? {
        val r = root(create) ?: return null
        return r.findFile(Layout.VAULT) ?: if (create) r.createDirectory(Layout.VAULT) ?: throw IOException("can't create vault/") else null
    }

    override fun readText(name: String): String? = root(false)?.findFile(name)?.let(::read)

    override fun writeText(name: String, text: String) = write(root(true)!!, name, text)

    override fun vaultFiles(): List<String> = vaultDir(false)?.listFiles()
        ?.filter { it.isFile && Layout.isVaultFile(it.name.orEmpty()) }?.mapNotNull { it.name }?.sorted().orEmpty()

    override fun readVault(name: String): String? = vaultDir(false)?.findFile(name)?.let(::read)

    override fun writeVault(name: String, text: String) = write(vaultDir(true)!!, name, text)

    private fun read(f: DocumentFile): String =
        ctx.contentResolver.openInputStream(f.uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: throw IOException("can't read ${f.name}")

    private fun write(dir: DocumentFile, name: String, text: String) {
        val f = dir.findFile(name) ?: dir.createFile("application/octet-stream", name) ?: throw IOException("can't create $name")
        if (f.name != name) throw IOException("the folder renamed $name to ${f.name}")
        val bytes = text.toByteArray(Charsets.UTF_8)
        val out = runCatching { ctx.contentResolver.openOutputStream(f.uri, "wt") }.getOrNull()
            ?: ctx.contentResolver.openOutputStream(f.uri, "w") ?: throw IOException("can't write $name")
        out.use { it.write(bytes) }
        if (read(f) != text) throw IOException("$name didn't save whole")
    }
}
