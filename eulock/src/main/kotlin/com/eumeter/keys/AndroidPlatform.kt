package com.eumeter.keys

import android.app.KeyguardManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG
import android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import android.hardware.biometrics.BiometricPrompt
import android.net.Uri
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.documentfile.provider.DocumentFile
import com.eumeter.keys.core.DeviceRecord
import com.eumeter.keys.core.FileFolder
import com.eumeter.keys.core.Layout
import com.eumeter.keys.core.VaultFolder
import com.eumeter.keys.fill.AutofillSettings
import com.eumeter.keys.ui.LockPlatform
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
 * Quick unlock: the phrase's 32 bytes sealed by an Android keystore AES key
 * that needs the fingerprint or the screen lock for EVERY use (timeout 0),
 * through the system's own prompt. The key never leaves the keystore; losing
 * it (eulock uninstalled, screen lock removed) loses nothing — the 24 words
 * still open the vault.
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
    override val quickName = "fingerprint or screen lock"
    override val quickNeedsSecret = false

    override fun quickAvailable(): Boolean =
        ctx.getSystemService(KeyguardManager::class.java).isDeviceSecure &&
            ctx.getSystemService(BiometricManager::class.java).canAuthenticate(BIOMETRIC_STRONG or DEVICE_CREDENTIAL) ==
            BiometricManager.BIOMETRIC_SUCCESS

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
                    .setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL)
                    .build())
                generateKey()
            }
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
        val ok = authenticate(cipher, "Turn on quick unlock") ?: run { dropAlias(alias); return null }
        val blob = ok.doFinal(entropy)
        val b64 = Base64.getEncoder()
        return JSONObject().put("type", TYPE).put("alias", alias)
            .put("iv", b64.encodeToString(ok.iv)).put("blob", b64.encodeToString(blob))
    }

    override suspend fun unlockQuick(quick: JSONObject, deviceId: String, secret: CharArray?): ByteArray? {
        if (quick.optString("type") != TYPE) return null
        val b64 = Base64.getDecoder()
        val cipher = try {
            val key = withContext(Dispatchers.IO) { keystore().getKey(quick.getString("alias"), null) as? SecretKey } ?: run {
                toast("Quick unlock is gone from this phone. Use the 24 words, then turn it on again in Settings.")
                return null
            }
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, b64.decode(quick.getString("iv"))))
            }
        } catch (_: KeyPermanentlyInvalidatedException) {
            toast("The phone reset quick unlock (its screen lock changed). Use the 24 words, then turn it on again in Settings.")
            return null
        }
        val ok = authenticate(cipher, "Unlock eulock") ?: return null
        return runCatching { ok.doFinal(b64.decode(quick.getString("blob"))) }.getOrNull()
    }

    override fun dropQuick(quick: JSONObject?) {
        quick?.optString("alias")?.takeIf { it.isNotEmpty() }?.let { dropAlias(it) }
    }

    private fun dropAlias(alias: String) { runCatching { keystore().deleteEntry(alias) } }

    /** The system's own prompt (fingerprint, face or screen lock); null if cancelled. */
    private suspend fun authenticate(cipher: Cipher, title: String): Cipher? = withContext(Dispatchers.Main) {
        val activity = activity ?: return@withContext null
        suspendCancellableCoroutine { cont ->
            val cancel = CancellationSignal()
            val prompt = BiometricPrompt.Builder(activity)
                .setTitle(title)
                .setAllowedAuthenticators(BIOMETRIC_STRONG or DEVICE_CREDENTIAL)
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

    override fun copy(text: String, sensitive: Boolean) {
        val cm = ctx.getSystemService(ClipboardManager::class.java)
        val clip = ClipData.newPlainText(CLIP_LABEL, text)
        // Keeps the system's copy preview from showing it (Android 13+ honours this).
        if (sensitive) clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
        cm.setPrimaryClip(clip)
        handler.postDelayed({
            runCatching {
                val d = cm.primaryClipDescription
                if (d == null || d.label == CLIP_LABEL) cm.clearPrimaryClip()
            }
        }, LockPlatform.CLEAR_SECONDS * 1000L)
    }

    @Composable
    override fun FolderButton(text: String, onPicked: (ref: String, label: String) -> Unit) {
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) {
                ctx.contentResolver.takePersistableUriPermission(uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                onPicked(uri.toString(), DocumentFile.fromTreeUri(ctx, uri)?.name ?: "your folder")
            }
        }
        Button(onClick = { launcher.launch(null) }, modifier = Modifier.fillMaxWidth()) { Text(text) }
    }

    @Composable
    override fun FileButton(text: String, onPicked: (name: String, open: () -> java.io.InputStream) -> Unit) {
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                val name = DocumentFile.fromSingleUri(ctx, uri)?.name ?: "export"
                onPicked(name) { ctx.contentResolver.openInputStream(uri) ?: throw IOException("can't open $name") }
            }
        }
        Button(onClick = { launcher.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) { Text(text) }
    }

    @Composable
    override fun ExtraSettings(model: com.eumeter.keys.ui.LockModel) { activity?.let { AutofillSettings(it) } }

    private fun toast(text: String) = handler.post { Toast.makeText(ctx, text, Toast.LENGTH_LONG).show() }

    companion object {
        const val TYPE = "android-keystore"
        const val CLIP_LABEL = "eulock"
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
