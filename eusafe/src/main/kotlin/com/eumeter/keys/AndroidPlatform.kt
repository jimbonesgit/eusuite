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
import kotlinx.coroutines.launch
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
 * eusafe on the phone. Its files live in its own app storage (no backup, no
 * device-to-device transfer: see data_extraction_rules.xml):
 *
 *   files/device.json      this phone's record (and device.json.bak, its copy: see [loadDevice])
 *   files/vault-local/     this phone's private copy of the vault
 *
 * A PIN or passphrase for eusafe (2026-11-22, Jim: "fingerprint is easiest,
 * phone pin/password fine for most cases"): the phrase's 32 bytes in the
 * desktop's own passphrase wrap (PassphraseWrap: Argon2id, AES-256-GCM; PBKDF2
 * until 2026-12-15, still read and made again at the next right PIN), and that
 * wrap sealed once more by an AES key this phone's keystore holds and never
 * gives out (no fingerprint asked: the PIN is the question). So the file alone
 * is not enough to try PINs against: the keystore has to open the outer seal
 * first. (It has to do so ONCE, not for every try, as this note used to say:
 * whoever can use that key on this phone has the wrap inside and can guess
 * elsewhere; docs/EUSAFE.md §14.5.) eusafe makes wrong tries wait (core
 * Tries). It is eusafe's own PIN, never the screen lock's: see below.
 *
 * Fingerprint unlock: the phrase's 32 bytes sealed by an Android keystore AES
 * key that needs a strong biometric (class 3: the fingerprint) for EVERY use
 * (timeout 0), through the system's own prompt. The key never leaves the
 * keystore, and the phone destroys it when a fingerprint is ADDED or the
 * screen lock is removed — so a finger enrolled by someone who learned the
 * PIN opens nothing; eusafe's own PIN or passphrase (or, without one, the 24
 * words) opens it and the fingerprint can be turned on afresh.
 *
 * The screen lock (PIN/pattern) is deliberately NOT accepted in the
 * fingerprint's place. A key that takes the screen lock is not destroyed by a
 * new fingerprint, so accepting it would make the phone's PIN a second key to
 * the vault; the fallback for a finger that won't read is eusafe's own PIN or
 * passphrase, and the 24 words.
 * (Until 2026-11-17 the key took either; such a key, if one exists, still
 * opens with the fingerprint and is replaced the next time it is turned on.)
 */
/** eusync's word for a range answer on the family's door (eusync's BreachCarry.OP). */
private const val BREACH_OP = "breachRange"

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
    override val quickNote = "If a fingerprint is added to this phone later, the phone switches this off; your PIN, passphrase or 24 words then open eusafe, and it can be turned on again."
    override val quickNeedsSecret = false
    override val offersPin = true
    override val typedMin = 6

    /** eusafe › Protect: sealed backups of the family's apps (AndroidProtect). */
    override val protect: com.eumeter.keys.ui.ProtectPlatform by lazy { AndroidProtect(ctx) }

    /** Set by the screen's owner: eusafe is sending the person out for something it waits on. */
    var errand: () -> Unit = {}

    /**
     * Something did not happen (a chooser that won't open, a picture with no
     * code in it). eusafe's own screen sets this to its notice that stays
     * until put away; elsewhere it is a toast.
     */
    var problem: (String) -> Unit = { toast(it) }

    override fun quickAvailable(): Boolean =
        ctx.getSystemService(BiometricManager::class.java).canAuthenticate(BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS

    private val recordFile get() = AtomicFile(File(ctx.filesDir, "device.json"))
    /**
     * A second copy of the record, written after every good save. The record
     * now holds the only way into a vault whose words aren't written down yet
     * (its PIN's wrap), so one damaged file must not be the end of it. Nothing
     * in it is readable: the wraps are sealed as in the first copy.
     */
    private val recordCopy get() = AtomicFile(File(ctx.filesDir, "device.json.bak"))
    private val localDir get() = File(ctx.filesDir, "vault-local")

    private fun read(f: AtomicFile): DeviceRecord? = runCatching { DeviceRecord.parse(f.readFully().toString(Charsets.UTF_8)) }.getOrNull()

    override fun loadDevice(): DeviceRecord? {
        val record = read(recordFile) ?: return read(recordCopy)
        mendCopy()
        return record
    }

    /**
     * The copy is written after the record, so a process killed between the two leaves a copy that is whole but
     * older. Whenever the record itself reads, the copy is brought up to it here rather than at the next save.
     * Never the other way: a record that does not read is left as it is, and the copy is what opens.
     */
    private fun mendCopy() {
        runCatching {
            val bytes = recordFile.readFully()
            val copy = runCatching { recordCopy.readFully() }.getOrNull()
            if (copy == null || !copy.contentEquals(bytes)) write(recordCopy, bytes)
        }
    }

    /** A record file is there, and neither it nor its copy can be read: said as damage, never shown as a first run. */
    override fun deviceDamaged(): Boolean =
        (recordFile.baseFile.exists() || recordCopy.baseFile.exists()) && loadDevice() == null

    override fun saveDevice(record: DeviceRecord) {
        // the vault kept with eusync (or no longer): eusafe's carry folder is offered to eusync while anything wants it carried
        CarryWants.set(ctx, CarryWants.VAULT, record.folderRef == com.eumeter.keys.ui.LockModel.EUSYNC_REF)
        val bytes = record.toJson().toByteArray(Charsets.UTF_8)
        write(recordFile, bytes)
        runCatching { write(recordCopy, bytes) }
    }

    private fun write(f: AtomicFile, bytes: ByteArray) {
        val out = f.startWrite()
        try { out.write(bytes); f.finishWrite(out) } catch (e: IOException) { f.failWrite(out); throw e }
    }

    override fun forgetDevice() {
        recordFile.delete()
        recordCopy.delete()
        localDir.deleteRecursively()
    }

    override fun forgetRecord() { recordFile.delete(); recordCopy.delete() }

    override fun localFolder(): VaultFolder = FileFolder(localDir, "this phone")

    override fun vaultBroughtHere(): Boolean =
        java.io.File(com.eumeter.seam.EuCarry.root(ctx), com.eumeter.keys.core.Layout.HEADER).let { it.isFile && it.length() > 0 }

    override fun setAsideLocal() {
        if (localDir.exists()) localDir.renameTo(File(ctx.filesDir, "vault-local-set-aside-${System.currentTimeMillis()}"))
    }

    /** eusync is on this phone: it reads eusafe's carry folder over the family's door (eu-seam EuCarry), which both hold already. */
    override val eusyncHere: Boolean get() = com.eumeter.seam.EuSeam.installed(ctx, com.eumeter.common.EuApps.EUSYNC)

    override suspend fun eusyncVault(carry: Boolean): com.eumeter.common.VaultCarry.State? = eusyncVaultAct(if (carry) com.eumeter.common.VaultCarry.CARRY else com.eumeter.common.VaultCarry.STATE)

    override suspend fun eusyncVaultAct(act: String): com.eumeter.common.VaultCarry.State? = withContext(Dispatchers.IO) {
        com.eumeter.common.VaultCarry.parse(com.eumeter.seam.EuSeam.call(ctx, com.eumeter.common.EuApps.EUSYNC, com.eumeter.common.VaultCarry.OP, act)?.getString("state"))
    }

    override fun carryDir(): java.io.File? = if (eusyncHere) com.eumeter.seam.EuCarry.root(ctx) else null

    /** Shared rooms: eusync writes and reads `files/carry/with/` over the family's door, which is open while a person has a room chosen ([CarryWants]). */
    override fun roomsDir(): java.io.File? = if (eusyncHere && peopleCarry == true) java.io.File(com.eumeter.seam.EuCarry.root(ctx), "with").also { it.mkdirs() } else null

    /** The hand-over's two small files ride with the vault: asking for the folder opens the door for it, as bringing the vault does. */
    override fun handoverDir(): java.io.File? = if (!eusyncHere) null else {
        CarryWants.set(ctx, CarryWants.VAULT, true)
        java.io.File(com.eumeter.seam.EuCarry.root(ctx), com.eumeter.keys.core.Handover.DIR).also { it.mkdirs() }
    }

    override val peopleCarry: Boolean? get() = CarryWants.said(ctx, CarryWants.PEOPLE)
    override fun setPeopleCarry(on: Boolean) = CarryWants.set(ctx, CarryWants.PEOPLE, on)
    override fun forgetPeopleCarry() = CarryWants.forget(ctx, CarryWants.PEOPLE)
    override fun dropRooms(): Boolean = com.eumeter.keys.core.CarryFolder.dropRooms(com.eumeter.seam.EuCarry.root(ctx))

    override fun openEusync(): Boolean = runCatching {
        val pkg = com.eumeter.common.EuApps.EUSYNC.androidPackage ?: return false
        val i = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        ctx.startActivity(i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)); true
    }.getOrDefault(false)

    override fun openFolder(ref: String): VaultFolder? {
        // The vault kept with eusync: eusafe's own carry folder (files/carry), in files no longer than the door hands over.
        // Offered to eusync from here on (also before a record exists: a vault being brought back to a new phone).
        if (ref == com.eumeter.keys.ui.LockModel.EUSYNC_REF) {
            CarryWants.set(ctx, CarryWants.VAULT, true)
            return com.eumeter.keys.core.CarryFolder(com.eumeter.seam.EuCarry.root(ctx).also { it.mkdirs() })
        }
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
        val ok = authenticate(cipher, "Unlock eusafe with fingerprint", "Not now") ?: run { dropAlias(alias); return null }
        val blob = ok.doFinal(entropy)
        val b64 = Base64.getEncoder()
        return JSONObject().put("type", TYPE).put("alias", alias)
            .put("iv", b64.encodeToString(ok.iv)).put("blob", b64.encodeToString(blob))
    }

    override suspend fun unlockQuick(quick: JSONObject, deviceId: String, secret: CharArray?): ByteArray? {
        if (quick.optString("type") != TYPE) return null
        val b64 = Base64.getDecoder()
        val cipher = withContext(Dispatchers.IO) { decryptCipher(quick) } ?: return null
        val ok = authenticate(cipher, "eusafe", "Not now") ?: return null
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

    // ---- the PIN or passphrase ---------------------------------------------------

    private fun pinAlias(deviceId: String) = "eulock.pin.$deviceId"

    /**
     * The desktop's passphrase wrap of the phrase's bytes, sealed once more by
     * a key only this phone's keystore holds (see the class note). The key
     * asks for no fingerprint: the PIN is what is being asked.
     */
    override suspend fun wrapPin(entropy: ByteArray, deviceId: String, secret: CharArray): JSONObject? = withContext(Dispatchers.Default) {
        runCatching {
            val inner = com.eumeter.keys.core.PassphraseWrap.wrap(entropy, secret, deviceId)
            val alias = pinAlias(deviceId)
            val key = (keystore().getKey(alias, null) as? SecretKey)
                ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
                    init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256)
                        .build())
                    generateKey()
                }
            val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
            val blob = c.doFinal(inner.toString().toByteArray(Charsets.UTF_8))
            val b64 = Base64.getEncoder()
            // "inner": how the wrap inside was stretched, in the open, so a wrap of before Argon2id is known for
            // one without the keystore being asked ([typedStale]). It is not sealed and need not be: it only
            // decides whether the wrap is made again after a right PIN.
            JSONObject().put("type", PIN_TYPE).put("alias", alias).put("iv", b64.encodeToString(c.iv)).put("blob", b64.encodeToString(blob))
                .put("inner", innerMark(inner))
        }.getOrNull()
    }

    private fun innerMark(inner: JSONObject): String =
        "${inner.optString("kdf")}/${inner.optInt("m")}/${inner.optInt("t")}/${inner.optInt("p")}"

    /** A PIN wrap from before Argon2id has no "inner"; one made at a lower cost than is written now names that cost. */
    override fun typedStale(typed: JSONObject): Boolean {
        if (typed.optString("type") != PIN_TYPE) return false
        val w = com.eumeter.keys.core.PassphraseWrap.Cost.WRITTEN
        return typed.optString("inner") != "${com.eumeter.keys.core.PassphraseWrap.KDF_ARGON2ID}/${w.memoryKiB}/${w.passes}/${w.lanes}"
    }

    override suspend fun unwrapPin(pin: JSONObject, deviceId: String, secret: CharArray): ByteArray? = withContext(Dispatchers.Default) {
        if (pin.optString("type") != PIN_TYPE) return@withContext null
        val inner = runCatching {
            val key = keystore().getKey(pin.getString("alias"), null) as? SecretKey ?: return@runCatching null
            val b64 = Base64.getDecoder()
            val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, b64.decode(pin.getString("iv")))) }
            JSONObject(String(c.doFinal(b64.decode(pin.getString("blob"))), Charsets.UTF_8))
        }.getOrNull() ?: return@withContext null
        // Outside the catch-all above: a phone without the memory for the stretching says so (PassphraseWrap.NoMemory),
        // which must not be told, or counted, as a wrong PIN.
        com.eumeter.keys.core.PassphraseWrap.unwrap(inner, secret, deviceId)
    }

    override fun dropPin(pin: JSONObject?) {
        pin?.optString("alias")?.takeIf { it.startsWith("eulock.pin.") }?.let { dropAlias(it) }
    }

    /** False only when the keystore answers and has no such key; any other trouble leaves the PIN as it is. */
    override fun pinUsable(pin: JSONObject): Boolean {
        if (pin.optString("type") != PIN_TYPE) return true
        return try { keystore().getKey(pin.getString("alias"), null) != null } catch (_: Exception) { true }
    }

    /**
     * The system's own fingerprint prompt, bound to [cipher]: the key answers
     * only to a fingerprint the phone itself has just checked. Null if
     * cancelled ([leave] is the prompt's way out) or failed.
     */
    /**
     * What the fingerprint prompt is FOR, said under its title (2026-12-24, docs/EUSAFE.md §14.45): set by the fill
     * prompt to the place that asks ([com.eumeter.keys.fill.FillPlan.promptWords]). Android's prompt comes up over the
     * card that names the place, so a finger laid at once answered a question nobody had read. Null: eusafe's own screen.
     */
    @Volatile var promptAbout: String? = null

    private suspend fun authenticate(cipher: Cipher, title: String, leave: String): Cipher? = withContext(Dispatchers.Main) {
        val activity = activity ?: return@withContext null
        // (nobody is looking: Android refuses the prompt then, and it is asked for when the person is back; [LockModel.askQuick])
        if (!activity.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) || !activity.getSystemService(android.os.PowerManager::class.java).isInteractive) return@withContext null
        val about = promptAbout
        suspendCancellableCoroutine { cont ->
            val cancel = CancellationSignal()
            val prompt = BiometricPrompt.Builder(activity)
                .setTitle(title)
                .apply { if (!about.isNullOrBlank()) setDescription(about) }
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
     * Clears the clipboard if it still holds eusafe's copy. In the foreground
     * that is known (the clip's label). In the background Android (10+) shows
     * no app the clipboard, so it can't be known — and then it IS cleared: a
     * password left there is the worse mistake. Runs in this process; if
     * Android ends eusafe before the time is up, nothing clears the clipboard.
     */
    private val clearClip = Runnable {
        runCatching {
            val cm = ctx.getSystemService(ClipboardManager::class.java)
            val d = cm.primaryClipDescription
            if (d == null || d.label == CLIP_LABEL) cm.clearPrimaryClip()
        }
    }

    /**
     * eusafe locked: its own copied secret goes now, where Android lets it see that the clipboard still holds it (its
     * window in front). Locked from the background nothing is known, and the person may be pasting: the timer does it.
     */
    override fun clearCopied() {
        runCatching {
            val cm = ctx.getSystemService(ClipboardManager::class.java)
            if (cm.primaryClipDescription?.label == CLIP_LABEL) { cm.clearPrimaryClip(); handler.removeCallbacks(clearClip) }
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
                // A folder Android won't let eusafe keep using (some providers refuse) is said, not half-chosen.
                val kept = runCatching {
                    ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                }.isSuccess
                if (!kept) problem("That folder can't be used: Android didn't let eusafe keep access to it. Choose another.")
                else {
                    prefs.edit().putString(LAST_FOLDER, uri.toString()).apply()
                    onPicked(uri.toString(), DocumentFile.fromTreeUri(ctx, uri)?.name ?: "your folder")
                }
            }
        }
        WeighedButton(weighty, onClick = {
            errand()
            runCatching { launcher.launch(chooserStart(startAt)) }.onFailure { problem("This phone has no folder chooser to open.") }
        }, modifier = Modifier.fillMaxWidth()) {
            IconLabel(Icons.Outlined.Folder, text)
        }
    }

    /**
     * Saving an export: Android's own "save as" page, then the bytes written
     * into the file it made. The bytes are made only after the place is
     * chosen, off the main thread, and wiped once written; a file that
     * couldn't be filled is removed again rather than left empty.
     */
    @Composable
    override fun SaveButton(text: String, name: String, weighty: Boolean, enabled: Boolean, make: () -> ByteArray?, onDone: (where: String?, error: String?) -> Unit) {
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        val makeNow = androidx.compose.runtime.rememberUpdatedState(make)
        val doneNow = androidx.compose.runtime.rememberUpdatedState(onDone)
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
            if (uri != null) scope.launch {
                var where: String? = null
                val error = withContext(Dispatchers.IO) {
                    val remove = { runCatching { DocumentsContract.deleteDocument(ctx.contentResolver, uri) } }
                    val bytes = runCatching { makeNow.value() }.getOrElse { remove(); return@withContext it.message ?: it.javaClass.simpleName }
                    if (bytes == null) { remove(); return@withContext "" }   // make() has said why
                    try {
                        (ctx.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("the file couldn't be opened")).use { it.write(bytes) }
                        where = DocumentFile.fromSingleUri(ctx, uri)?.name ?: name
                        null
                    } catch (e: Exception) { remove(); e.message ?: e.javaClass.simpleName } finally { bytes.fill(0) }
                }
                when (error) { null -> doneNow.value(where, null); "" -> {}; else -> doneNow.value(null, error) }
            }
        }
        WeighedButton(weighty, onClick = {
            errand()
            runCatching { launcher.launch(name) }.onFailure { onDone(null, "this phone has no file chooser to open") }
        }, enabled = enabled, modifier = Modifier.fillMaxWidth()) { Label(text) }
    }

    /** Saving what may be large: the system's "save as", then straight into the chosen document; a failure removes it. */
    @Composable
    override fun SaveStreamButton(text: String, name: String, weighty: Boolean, enabled: Boolean, write: (java.io.OutputStream) -> Unit, onDone: (where: String?, error: String?) -> Unit) {
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        val writeNow = androidx.compose.runtime.rememberUpdatedState(write)
        val doneNow = androidx.compose.runtime.rememberUpdatedState(onDone)
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
            if (uri != null) scope.launch {
                var where: String? = null
                val error = withContext(Dispatchers.IO) {
                    try {
                        (ctx.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("the file couldn't be opened")).use { out ->
                            java.io.BufferedOutputStream(out, 64 * 1024).let { writeNow.value(it); it.flush() }
                        }
                        where = DocumentFile.fromSingleUri(ctx, uri)?.name ?: name
                        null
                    } catch (e: Exception) { runCatching { DocumentsContract.deleteDocument(ctx.contentResolver, uri) }; e.message ?: e.javaClass.simpleName }
                }
                if (error == null) doneNow.value(where, null) else doneNow.value(null, error)
            }
        }
        WeighedButton(weighty, onClick = {
            errand()
            runCatching { launcher.launch(name) }.onFailure { onDone(null, "this phone has no file chooser to open") }
        }, enabled = enabled, modifier = Modifier.fillMaxWidth()) { Label(text) }
    }

    // ---- opening a file kept with an entry --------------------------------------------

    /**
     * The unsealed copy lies in eusafe's own cache (cacheDir/open/<random>/<name>: app-private storage, never
     * shared storage) and is LENT to the one app the person's phone opens such a file with, for reading, through
     * eusafe's FileProvider (not exported; one grant for one address). No permission is asked for. [clearOpened]
     * removes every copy: at lock, and at the next start.
     */
    private val openDir get() = File(ctx.cacheDir, OPEN_DIR)
    override val opensFiles: Boolean get() = true
    override fun openFile(name: String, type: String, write: (java.io.OutputStream) -> Unit): String? {
        val dir = File(openDir, java.util.UUID.randomUUID().toString().replace("-", "")).also { it.mkdirs() }
        val safe = name.substringAfterLast('/').map { c -> if (c < ' ' || c in "/\\:*?\"<>|") '_' else c }.joinToString("").trim().trimStart('.').ifEmpty { "file" }
        val f = File(dir, safe)
        try { f.outputStream().buffered(64 * 1024).use(write) } catch (e: Exception) { f.delete(); dir.delete(); throw e }
        return try {
            val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + SCAN_AUTHORITY, f)
            val mime = type.takeIf { it.contains('/') } ?: android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(safe.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"
            val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            errand()
            // the person's own app for such a file (or the phone's own question, where several could): never one chosen by eusafe
            (activity ?: ctx).startActivity(if (activity == null) view.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) else view)
            null
        } catch (e: android.content.ActivityNotFoundException) {
            f.delete(); dir.delete(); "no app on this phone opens this kind of file. Save a copy instead"
        } catch (e: Exception) {
            f.delete(); dir.delete(); e.message ?: e.javaClass.simpleName
        }
    }
    override fun clearOpened() { openDir.deleteRecursively() }

    // ---- the known-breach check: carried by eusync (docs/EUSAFE.md §14.9) -------------

    /**
     * Whether the eusync on this phone answers `breachRange` (asked off the main thread by [breachLoop], and only
     * while the check is on); null: not asked yet.
     */
    @Volatile private var eusyncCarries: Boolean? = null

    /**
     * eusafe has no internet on the phone either. eusync has, and is asked over the family's door (eu-seam), which
     * both hold already: no permission is added anywhere. No eusync on this phone: no carrier, and the check is not
     * offered here (what a computer found still shows).
     */
    override val breachCarrier: com.eumeter.keys.ui.BreachCarrier? get() =
        if (!com.eumeter.seam.EuSeam.installed(ctx, com.eumeter.common.EuApps.EUSYNC)) null else object : com.eumeter.keys.ui.BreachCarrier {
            override val name = "eusync"
            override val looks = "it says of itself only \"range-client/1\""
            override val asksWhen = "eusync is asked while eusafe is open and unlocked on this phone."
            override fun missing(): String? = if (eusyncCarries == false) "The eusync on this phone does not carry this yet (it is from before the check, or cannot be reached): nothing is asked until it does." else null
        }

    /**
     * While the check is on and the vault open: takes work from the model, asks eusync for each beginning and hands
     * the answer back. eusync is told five characters at a time and nothing else. Runs for as long as the process does.
     */
    suspend fun breachLoop(model: com.eumeter.keys.ui.LockModel) {
        while (true) {
            if (!model.breach.on || !model.isOpen || !com.eumeter.seam.EuSeam.installed(ctx, com.eumeter.common.EuApps.EUSYNC)) { kotlinx.coroutines.delay(5_000); continue }
            val carries = com.eumeter.seam.EuSeam.offers(ctx, com.eumeter.common.EuApps.EUSYNC, BREACH_OP)
            eusyncCarries = carries
            val w = if (carries) model.breach.work(8) else null
            if (w == null) { kotlinx.coroutines.delay(5_000); continue }
            for (p in w.prefixes) {
                val b = com.eumeter.seam.EuSeam.call(ctx, com.eumeter.common.EuApps.EUSYNC, BREACH_OP, p, timeoutMs = 30_000)
                val body = b?.getString("body")
                if (b != null && b.getBoolean("ok") && body != null) model.breach.answer(w.job, p, body)
                else model.breach.failed(w.job, p, "eusync: " + (b?.getString("why")?.take(120) ?: "it did not answer"))
                kotlinx.coroutines.delay(150L + java.util.Random().nextInt(250))
            }
        }
    }

    // ---- filling in other apps -----------------------------------------------------

    override val fillName = "Autofill"
    override val fillAbout = "eusafe fills your usernames and passwords in for you in apps and browsers."
    override fun fillOn(): Boolean =
        runCatching { activity?.getSystemService(android.view.autofill.AutofillManager::class.java)?.hasEnabledAutofillServices() == true }.getOrDefault(false)

    private var picked: LockPlatform.PickedFile? = null
    override fun pickedFile(): LockPlatform.PickedFile? = picked

    /**
     * Printing: Android's own print dialog (the person chooses the printer, or the system's "Save as PDF", there).
     * The page is the core's one-page PDF, handed to the print system through the descriptor it gives and wiped
     * here; eusafe writes no file. No permission is needed for it.
     */
    override val canPrint: Boolean get() = activity != null
    override fun printSheet(sheet: com.eumeter.keys.core.RecoverySheet, onDone: (error: String?) -> Unit) {
        val a = activity ?: return onDone("eusafe is not on the screen")
        val manager = a.getSystemService(android.print.PrintManager::class.java) ?: return onDone("this phone has no printing")
        val adapter = object : android.print.PrintDocumentAdapter() {
            override fun onLayout(old: android.print.PrintAttributes?, new: android.print.PrintAttributes?, cancel: android.os.CancellationSignal?,
                                  callback: LayoutResultCallback, extras: android.os.Bundle?) {
                if (cancel?.isCanceled == true) { callback.onLayoutCancelled(); return }
                callback.onLayoutFinished(android.print.PrintDocumentInfo.Builder("eusafe recovery sheet")
                    .setContentType(android.print.PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).setPageCount(1).build(), old != new)
            }
            override fun onWrite(pages: Array<out android.print.PageRange>?, destination: android.os.ParcelFileDescriptor?, cancel: android.os.CancellationSignal?, callback: WriteResultCallback) {
                val bytes = sheet.pdf()
                try {
                    java.io.FileOutputStream(destination!!.fileDescriptor).use { it.write(bytes) }
                    callback.onWriteFinished(arrayOf(android.print.PageRange.ALL_PAGES))
                } catch (e: Exception) { callback.onWriteFailed(e.message) } finally { bytes.fill(0) }
            }
            override fun onFinish() { onDone("") }      // (the dialog is closed; whether it printed is the print system's to say)
        }
        try { manager.print("eusafe recovery sheet", adapter, android.print.PrintAttributes.Builder().setMediaSize(android.print.PrintAttributes.MediaSize.ISO_A4).build()) }
        catch (e: Exception) { onDone(e.message ?: e.javaClass.simpleName) }
    }

    @Composable
    override fun FileButton(text: String, onPicked: (name: String, open: () -> java.io.InputStream) -> Unit) {
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                val doc = DocumentFile.fromSingleUri(ctx, uri)
                val name = doc?.name ?: "export"
                // where it lies, as the system names it ("primary:Download/export.csv"); deleting is the provider's to allow
                val where = runCatching { android.provider.DocumentsContract.getDocumentId(uri) }.getOrNull()?.takeIf { it.contains('/') || it.contains(':') }?.let { "$name ($it)" } ?: name
                picked = LockPlatform.PickedFile(where, {
                    try { if (android.provider.DocumentsContract.deleteDocument(ctx.contentResolver, uri)) null else "the phone did not delete it" }
                    catch (e: Exception) { e.message ?: e.javaClass.simpleName }
                })
                onPicked(name) { ctx.contentResolver.openInputStream(uri) ?: throw IOException("can't open $name") }
            }
        }
        FilledTonalButton(onClick = {
            errand()
            runCatching { launcher.launch(arrayOf("*/*")) }.onFailure { problem("This phone has no file chooser to open.") }
        }, modifier = Modifier.fillMaxWidth()) { Label(text) }
    }

    @Composable
    override fun codeScanner(onScanned: (String) -> Unit): (() -> Unit)? =
        rememberCodeScanner(ctx, errand, { problem(it) }, onScanned) { text, from -> handedOver?.invoke(text, from) ?: onScanned(text) }

    /** What another app handed over in answer to a scan request, with who it was in words; set by the screen that has a model ([MainActivity]). */
    var handedOver: ((text: String, from: String) -> Unit)? = null

    @Composable
    override fun ExtraSettings(model: com.eumeter.keys.ui.LockModel) { activity?.let { AutofillSettings(it); com.eumeter.keys.passkey.PasskeySettings(it) } }

    private fun toast(text: String) = handler.post { Toast.makeText(ctx, text, Toast.LENGTH_LONG).show() }

    companion object {
        const val TYPE = "android-keystore"
        /** A PIN's wrap: PassphraseWrap inside, a keystore key's seal outside. */
        const val PIN_TYPE = "android-pin"
        const val CLIP_LABEL = "eusafe"
        const val LAST_FOLDER = "lastFolder"
        /** Under the cache: the unsealed copies of files being shown by another app (res/xml/scan_paths.xml lends them). */
        const val OPEN_DIR = "open"
    }
}

/**
 * The synced folder through Android's storage access framework. The picked
 * folder is used as-is when it is an eusafe folder, else its eulock/ child.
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

    override fun openVault(name: String): java.io.InputStream? = vaultDir(false)?.findFile(name)?.let(::open)

    /** (what the folder's provider says the file's length is: a file past eusafe's ceiling is then never read, docs/EUSAFE.md §14.48) */
    override fun vaultSize(name: String): Long = vaultDir(false)?.findFile(name)?.takeIf { it.isFile }?.length() ?: -1

    override fun writeVault(name: String, text: String) = write(vaultDir(true)!!, name, text)

    // ---- the sealed files kept with entries (files/<id>.eufile) --------------------------

    private fun filesDir(create: Boolean): DocumentFile? {
        val r = root(create) ?: return null
        return r.findFile(Layout.FILES) ?: if (create) r.createDirectory(Layout.FILES) ?: throw IOException("can't create files/") else null
    }

    override fun blobs(): List<VaultFolder.BlobInfo> = filesDir(false)?.listFiles()?.filter { it.isFile }
        ?.mapNotNull { f -> f.name?.let { VaultFolder.BlobInfo(it, f.length(), f.lastModified()) } }.orEmpty()

    override fun openBlob(name: String): java.io.InputStream? = filesDir(false)?.findFile(name)?.takeIf { it.isFile }?.let { ctx.contentResolver.openInputStream(it.uri) }

    /**
     * Written under a temporary name and renamed once whole, so another device never takes a half-written file
     * for the file; where the provider cannot rename, written in place (the reader checks every piece and takes
     * nothing that is not whole). The length is read back: a provider that did not take it all is an error.
     */
    override fun writeBlob(name: String, write: (java.io.OutputStream) -> Unit) {
        val dir = filesDir(true)!!
        val tmpName = ".$name.part"
        dir.findFile(tmpName)?.delete()
        val tmp = dir.createFile("application/octet-stream", tmpName) ?: throw IOException("can't create $name")
        var written = 0L
        try {
            (ctx.contentResolver.openOutputStream(tmp.uri, "wt") ?: ctx.contentResolver.openOutputStream(tmp.uri, "w") ?: throw IOException("can't write $name")).use { raw ->
                val counting = object : java.io.OutputStream() {
                    override fun write(b: Int) { raw.write(b); written++ }
                    override fun write(b: ByteArray, off: Int, len: Int) { raw.write(b, off, len); written += len }
                }
                java.io.BufferedOutputStream(counting, 64 * 1024).let { write(it); it.flush() }
            }
            if (tmp.length() != written) throw IOException("$name didn't save whole")
            dir.findFile(name)?.delete()
            if (!tmp.renameTo(name) || dir.findFile(name) == null) throw IOException("the folder would not name the file $name")
        } catch (e: Exception) {
            runCatching { tmp.delete() }
            throw e
        }
    }

    override fun deleteBlob(name: String) { filesDir(false)?.findFile(name)?.delete() }

    // ---- shared collections (shared/<cid>/<deviceId>.eushare; docs/EUSAFE_FORMAT.md §19.1) -------

    private fun shareDir(cid: String, create: Boolean): DocumentFile? {
        require(com.eumeter.keys.core.Sharing.isCid(cid))
        val r = root(create) ?: return null
        val all = r.findFile(com.eumeter.keys.core.Sharing.DIR) ?: if (create) r.createDirectory(com.eumeter.keys.core.Sharing.DIR) ?: throw IOException("can't create shared/") else return null
        return all.findFile(cid) ?: if (create) all.createDirectory(cid) ?: throw IOException("can't create shared/$cid") else null
    }

    override fun shareIds(): List<String> = root(false)?.findFile(com.eumeter.keys.core.Sharing.DIR)?.listFiles()
        ?.filter { it.isDirectory && com.eumeter.keys.core.Sharing.isCid(it.name.orEmpty()) }?.mapNotNull { it.name }?.sorted().orEmpty()

    override fun shareFiles(cid: String): List<String> = shareDir(cid, false)?.listFiles()
        ?.filter { it.isFile && com.eumeter.keys.core.Sharing.isShareFile(it.name.orEmpty()) }?.mapNotNull { it.name }?.sorted().orEmpty()

    override fun readShare(cid: String, name: String): String? = shareDir(cid, false)?.findFile(name)?.takeIf { it.isFile }?.let(::read)

    override fun openShare(cid: String, name: String): java.io.InputStream? = shareDir(cid, false)?.findFile(name)?.takeIf { it.isFile }?.let(::open)

    override fun shareSize(cid: String, name: String): Long = shareDir(cid, false)?.findFile(name)?.takeIf { it.isFile }?.length() ?: -1

    override fun writeShare(cid: String, name: String, text: String) = write(shareDir(cid, true)!!, name, text)

    /** To be read line by line, never whole (docs/EUSAFE.md §14.51). */
    private fun open(f: DocumentFile): java.io.InputStream = ctx.contentResolver.openInputStream(f.uri) ?: throw IOException("can't read ${f.name}")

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
