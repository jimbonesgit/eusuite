package com.eumeter.keys.desktop

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.eumeter.keys.ui.Hint
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.eumeter.keys.core.DeviceRecord
import com.eumeter.keys.core.FileFolder
import com.eumeter.keys.core.Layout
import com.eumeter.keys.core.PassphraseWrap
import com.eumeter.keys.core.VaultFolder
import com.eumeter.keys.ui.EulockApp
import com.eumeter.keys.ui.LockModel
import com.eumeter.look.desk.euMouseBack
import com.eumeter.keys.ui.asking
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import com.eumeter.keys.ui.IconAction
import com.eumeter.keys.ui.Label
import com.eumeter.keys.ui.LockPlatform
import com.eumeter.keys.ui.WeighedButton
import com.eumeter.keys.ui.Section
import com.eumeter.keys.ui.SwitchRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions

/**
 * The time the waits and the locking count by: milliseconds since this computer started, time asleep included,
 * which setting the clock does not move (Linux: /proc/uptime). Where that cannot be read, the Java clock that
 * setting the clock does not move either, but which stands still while the computer sleeps.
 */
object SteadyClock {
    private val uptime = File("/proc/uptime")
    fun now(): Long = sinceStart() ?: (System.nanoTime() / 1_000_000)
    internal fun sinceStart(): Long? = runCatching { (uptime.readText().substringBefore(' ').trim().toDouble() * 1000).toLong() }.getOrNull()
}

/**
 * eusafe on the desktop. Its own files, never anyone else's:
 *
 *   ~/.config/eusafe/device.json   this computer's record (0600)
 *   ~/.local/share/eusafe/local/   this computer's private copy of the vault (0700)
 *
 * Quick unlock is a passphrase for this computer (PassphraseWrap). On Linux
 * any program running as you can read your files, so the passphrase protects
 * a stolen disk, not a compromised account (docs/EUSAFE.md §2).
 */
class DesktopPlatform(
    private val configDir: File = xdg("XDG_CONFIG_HOME", ".config").resolve("eusafe"),
    private val dataDir: File = xdg("XDG_DATA_HOME", ".local/share").resolve("eusafe"),
    /**
     * Where a file kept with an entry lies while another program shows it ([OpenedFiles]). The system's
     * in-memory folder for the real eusafe; beside [dataDir] for one made on other folders (the tests), which
     * must never empty the real one.
     */
    val opened: OpenedFiles = OpenedFiles(if (dataDir == xdg("XDG_DATA_HOME", ".local/share").resolve("eusafe")) OpenedFiles.defaultRoot() else File(dataDir, "opened")),
    /**
     * The installed eusync, started in the tray when the person wants the vault carried and none answers. A test that
     * runs this platform on its real folders names a file that is not there: no program is ever started by a test.
     */
    private val eusyncProgram: File = File("/opt/eusync/bin/eusync"),
    /** Hands an unsealed copy to the program the person's desktop opens such a file with; null once handed over, else why not. */
    private val handOver: (File) -> String? = OpenedFiles::handOver,
) : LockPlatform {
    override val deviceWord = "computer"
    override val quickName = "a passphrase for this computer"
    override val quickSwitchLabel = "Unlock with a passphrase"
    override val quickNeedsSecret = true
    override val fillWhere = "eubrowser"
    override fun quickAvailable() = true
    override val hasKeyboard = true
    override val lockMinutesFirst = 10
    /** What the computer says of its own use ([ComputerUse]); set by the running program, null in the tests. */
    var use: (() -> com.eumeter.keys.ui.DeviceUse?)? = null
    override fun deviceUse() = use?.invoke()
    /** Closing the window leaves eusafe in the tray (SafeStay), or eubrowser may still ask it: either way "Closing the window locks it" has something to say. */
    override val staysWhenClosed: Boolean get() = bridge?.settings?.enabled == true || SafeStay.closeHides(tray?.invoke())
    override var lockOnClose: Boolean
        get() = bridge?.settings?.lockOnClose == true
        set(on) { bridge?.update { it.copy(closeLocks = on) } }
    /** Where eusafe's tray icon is; set by the running program (SafeStay), null in the tests. */
    var tray: (() -> com.eumeter.desk.FamilyTray.State?)? = null
    override val closeWords: String? get() = SafeStay.words(tray?.invoke())
    override val startsWithDevice: Boolean? get() = AtLogin.isOn()
    override val canStartWithDevice: Boolean get() = AtLogin.launcher()?.let(AtLogin::exec) != null
    override fun startWithDevice(on: Boolean): Boolean = AtLogin.person(on)

    override val fillName = "Filling in eubrowser"
    override val fillAbout = "eubrowser fills your usernames and passwords from eusafe, and offers to save new ones."
    override fun fillOn(): Boolean = bridge?.settings?.enabled == true

    /** eusafe › Protect: sealed backups of the family's running apps (DesktopProtect). */
    override val protect: com.eumeter.keys.ui.ProtectPlatform by lazy { DesktopProtect(dataDir) }

    private val recordFile get() = File(configDir, "device.json")
    /**
     * A second copy of the record, written after every good save: it holds the
     * only way into a vault whose words aren't written down yet (the
     * passphrase's wrap), so one damaged file must not be the end of it.
     */
    private val recordCopy get() = File(configDir, "device.json.bak")
    private val localDir get() = File(dataDir, "local")

    private fun read(f: File): DeviceRecord? = runCatching { DeviceRecord.parse(f.takeIf { it.isFile }?.readText()) }.getOrNull()

    /**
     * What decides something for safety in the record is read through eusafe's own seal ([DeviceSeal]). The running
     * program sets it; a platform made without one (a test of something else) reads the record as it is written.
     */
    @Volatile internal var seal: DeviceSeal? = null
    private fun guarded(r: DeviceRecord?): DeviceRecord? = r?.let { seal?.guard(it) ?: it }

    override fun loadDevice(): DeviceRecord? {
        val record = read(recordFile) ?: return guarded(read(recordCopy))
        mendCopy()
        return guarded(record)
    }

    /**
     * The copy is written after the record, so a process killed between the two leaves a copy that is whole but
     * older (after a passphrase change: the old passphrase's wrap). Whenever the record itself reads, the copy is
     * brought up to it here, rather than at the next save, which may be long in coming. Never the other way: a
     * record that does not read is left for [deviceDamaged] and the copy is what opens.
     */
    private fun mendCopy() {
        runCatching {
            val text = recordFile.readText()
            if (recordCopy.takeIf { it.isFile }?.readText() != text) com.eumeter.common.SafeFile.writeText(recordCopy, text, ownerOnly = true)
        }
    }

    /** A record file is there, and neither it nor its copy can be read: said as damage, never shown as a first run. */
    override fun deviceDamaged(): Boolean = (recordFile.isFile || recordCopy.isFile) && loadDevice() == null

    override fun saveDevice(record: DeviceRecord) {
        privateDir(configDir)
        val out = seal?.outgoing(record) ?: record
        com.eumeter.common.SafeFile.writeText(recordFile, out.toJson(), ownerOnly = true)
        runCatching { com.eumeter.common.SafeFile.writeText(recordCopy, out.toJson(), ownerOnly = true) }
        seal?.saved(record)
    }

    override fun forgetDevice() {
        recordFile.delete()
        recordCopy.delete()
        localDir.deleteRecursively()
    }

    override fun forgetRecord() { recordFile.delete(); recordCopy.delete() }

    override fun localFolder(): VaultFolder { privateDir(dataDir); privateDir(localDir); return FileFolder(localDir, "this computer") }

    override fun setAsideLocal() {
        if (!localDir.exists()) return
        localDir.renameTo(File(dataDir, "local-set-aside-${System.currentTimeMillis()}"))
    }

    /**
     * eusync is on this computer: set up (its own `~/.config/eusync` is there) or only installed (2026-12-21 recheck:
     * an eusync never opened read as "not here", and the first page took that for "no vault anywhere"). It picks up
     * `~/.local/share/eusafe/carry` by itself when that folder exists (eusync-desktop DeskSuite), and carries it
     * as `eusuite/eulock/` beside the record: nothing is asked of it, and eusafe opens no connection.
     */
    override val eusyncHere: Boolean get() = File(configDir.absoluteFile.parentFile, "eusync").isDirectory || (real && eusyncProgram.canExecute())

    /** The real eusafe of this person; one made on other folders (the tests) asks no program anything. */
    private val real get() = dataDir == xdg("XDG_DATA_HOME", ".local/share").resolve("eusafe")

    override suspend fun eusyncVault(carry: Boolean): com.eumeter.common.VaultCarry.State? = eusyncVaultAct(if (carry) com.eumeter.common.VaultCarry.CARRY else com.eumeter.common.VaultCarry.STATE)

    override fun carryDir(): File? = if (eusyncHere) File(dataDir, "carry") else null

    override suspend fun eusyncVaultAct(act: String): com.eumeter.common.VaultCarry.State? = withContext(Dispatchers.IO) {
        if (!real) return@withContext null
        val carry = act == com.eumeter.common.VaultCarry.CARRY || act == com.eumeter.common.VaultCarry.TAKE
        fun ask() = com.eumeter.desk.FamilySocket.ask(com.eumeter.common.EuApps.EUSYNC,
            JSONObject().put("op", com.eumeter.common.VaultCarry.OP).put("act", act))
            ?.let { com.eumeter.common.VaultCarry.parse(it.optString("state")) }
        ask()?.let { return@withContext it }
        // not running, and the person wants it carried: started as its own login start does, in the tray, with no window
        if (!carry || !eusyncProgram.canExecute() || com.eumeter.desk.FamilySocket.isRunning(com.eumeter.common.EuApps.EUSYNC.name)) return@withContext null
        runCatching { ProcessBuilder(eusyncProgram.path, "--hidden").redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start() }.getOrElse { return@withContext null }
        repeat(20) { kotlinx.coroutines.delay(1_000); ask()?.let { return@withContext it } }
        null
    }

    override fun openEusync(): Boolean = real && eusyncProgram.canExecute() &&
        runCatching { ProcessBuilder(eusyncProgram.path).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start(); true }.getOrDefault(false)

    /**
     * eusync on a computer reads eusafe's carry folder as files. What is shared with people is there for it only
     * while `carry/with/.on` exists: written when the person says yes, taken away when they say no (what eusync
     * already carried stays). That a no was said is kept beside the device's settings.
     */
    private val peopleOn get() = File(dataDir, "carry/with/.on")
    private val peopleAsked get() = File(configDir, "people-carry-asked")
    override val peopleCarry: Boolean? get() = if (peopleOn.isFile) true else if (peopleAsked.isFile) false else null
    override fun setPeopleCarry(on: Boolean) {
        privateDir(configDir); peopleAsked.writeText("")
        if (on) { privateDir(File(dataDir, "carry")); privateDir(File(dataDir, "carry/with")); peopleOn.writeText("") } else peopleOn.delete()
    }

    override fun forgetPeopleCarry() { peopleOn.delete(); peopleAsked.delete() }
    override fun dropRooms(): Boolean = com.eumeter.keys.core.CarryFolder.dropRooms(File(dataDir, "carry"))

    override fun roomsDir(): File? = if (eusyncHere && peopleCarry == true) File(dataDir, "carry/with") else null
    override fun handoverDir(): File? = if (eusyncHere) File(dataDir, "carry/" + com.eumeter.keys.core.Handover.DIR).also { privateDir(File(dataDir, "carry")); privateDir(it) } else null

    override fun vaultBroughtHere(): Boolean = File(dataDir, "carry/" + com.eumeter.keys.core.Layout.HEADER).let { it.isFile && it.length() > 0 }

    override fun openFolder(ref: String): VaultFolder? {
        if (ref == com.eumeter.keys.ui.LockModel.EUSYNC_REF) return com.eumeter.keys.core.CarryFolder(File(dataDir, "carry").also { privateDir(it) })
        val picked = File(ref)
        if (!picked.isDirectory) return null
        return FileFolder(eusafeDirFor(picked), picked.path)
    }

    override suspend fun enrolQuick(entropy: ByteArray, deviceId: String, secret: CharArray?): JSONObject? =
        secret?.let { withContext(Dispatchers.Default) { PassphraseWrap.wrap(entropy, it, deviceId) } }

    override suspend fun unlockQuick(quick: JSONObject, deviceId: String, secret: CharArray?): ByteArray? =
        secret?.let { withContext(Dispatchers.Default) { Steps.at("stretch begins"); PassphraseWrap.unwrap(quick, it, deviceId).also { Steps.at("stretch ends") } } }

    override fun dropQuick(quick: JSONObject?) {}

    /** Set by main(): the eubrowser bridge this window controls. */
    var bridge: Bridge? = null
    var quit: () -> Unit = {}
    /** After an update, once, with the vault open: what was on before it ([BeforeUpdate]; set by main). */
    var askBefore: () -> Unit = {}
    /** "Quit eusafe" on every page that can stand before the unlock, and Ctrl+Q in every window (eusafe-ui quitEusafe). */
    override val quitWay: (() -> Unit)? get() = { quit() }
    /** Shows the quick-find window (set by main). */
    var find: () -> Unit = {}
    /** Set by main(): the SSH agent (docs/EUSAFE.md §14.21). */
    var ssh: SshAgent? = null
    /** Set by main(): the terminal command's door (docs/EUSAFE.md §14.27). */
    var door: SecretDoor? = null

    @Composable
    override fun ExtraSettings(model: LockModel) {
        bridge?.let { BridgeSection(it, quit) }
        LockKeySection(model)
        QuickFindSection(model, open = find)
        val b = bridge; val a = ssh
        if (b != null && a != null) SshSection(model, b, a)
        val d = door
        if (b != null && d != null) TerminalSection(model, b, d)
    }

    /**
     * The known-breach question is carried by eubrowser, over the bridge it already fills logins by (docs/EUSAFE.md
     * §14.9): eusafe itself has no internet. No bridge (it could not start): no carrier, and the check is not offered.
     */
    override val breachCarrier: com.eumeter.keys.ui.BreachCarrier? get() = bridge?.let { b ->
        object : com.eumeter.keys.ui.BreachCarrier {
            override val name = "eubrowser"
            override val looks = "it is a request like any other from that browser"
            override val asksWhen = "eubrowser asks for the work within a minute while it is open with \"Fill logins from eusafe\" on, and at once after that."
            override fun missing(): String? = when {
                !b.settings.enabled -> "eubrowser cannot reach eusafe: \"Let eubrowser fill and save logins\" is off (Settings › Filling in eubrowser). The check is carried through that same door, so nothing is asked until it is on."
                b.settings.clients.isEmpty() -> "No eubrowser is allowed here yet. In eubrowser, switch on \"Fill logins from eusafe\" (app menu › eubrowser options) and allow it here when it asks; nothing is asked until then."
                else -> null
            }
        }
    }

    /**
     * The clock a copied secret's time is counted by: the computer's own, time asleep included ([SteadyClock]), as
     * the idle lock's is (2026-12-24). It was a Java timer, which stands still while the computer sleeps: a password
     * copied a moment before the lid was closed was on the clipboard for the rest of its time after it was opened.
     */
    internal var steady: () -> Long = SteadyClock::now
    internal var clearTickMs = 500L
    /** The clipboard: the desktop's own. (A test stands one of its own here: the tests run with no display.) */
    internal var clipboard: () -> java.awt.datatransfer.Clipboard = { Toolkit.getDefaultToolkit().systemClipboard }

    override fun copy(text: String, sensitive: Boolean, clearSeconds: Int) {
        val clip = clipboard()
        clip.setContents(if (sensitive) SecretSelection(text) else StringSelection(text), null)
        val held = if (sensitive) Held(text).also { helds += it } else null
        copied = held
        // Only a secret is cleared again: a copied username used to vanish from the clipboard too.
        if (held != null) {
            val due = steady() + clearSeconds * 1000L
            Thread({
                // (looked at twice a second: a sleep of any length is over the moment the computer wakes)
                while (held.text != null && steady() < due) try { Thread.sleep(clearTickMs) } catch (_: InterruptedException) { return@Thread }
                held.text?.let(::clearIfHeld); helds -= held
            }, "eusafe-clipboard").apply { isDaemon = true }.start()
        }
    }

    /** The last secret copied here and not yet cleared; null when there is none. */
    @Volatile private var copied: Held? = null
    /** A copied secret for as long as its clearing waits. The clearing kept the text itself until its time was over, eusafe locked or not (2026-12-30). */
    private class Held(@Volatile var text: String?)
    private val helds = java.util.concurrent.CopyOnWriteArrayList<Held>()

    /** Off the clipboard, if it still holds [text]: what the person copied since, anywhere, is theirs and stays. */
    private fun clearIfHeld(text: String): Boolean {
        if (copied?.text == text) copied = null
        return runCatching {
            val clip = clipboard()
            if (clip.getData(DataFlavor.stringFlavor) as? String == text) clip.setContents(StringSelection(""), null)
        }.isSuccess
    }

    /** eusafe locks or quits: its copied secret goes now (docs/EUSAFE.md §14.13). Off the caller's thread, with a short wait: another program holds the clipboard and may be slow to answer. */
    override fun clearCopied() {
        val text = copied?.text
        if (helds.isEmpty()) return
        // (where the clipboard could not be reached, the text waits for its time and is tried once more)
        Thread({ if (text == null || clearIfHeld(text)) helds.forEach { it.text = null } }, "eusafe-clipboard-clear").apply { isDaemon = true; start(); join(700) }
    }

    /**
     * A copied secret, marked as one: clipboard managers that keep a history (KDE's Klipper and those that follow it)
     * leave out what carries the type "x-kde-passwordManagerHint" with the word "secret". One that does not know the
     * mark keeps it as any other text: that is the manager's own.
     */
    internal class SecretSelection(text: String) : java.awt.datatransfer.Transferable {
        private val plain = StringSelection(text)
        override fun getTransferDataFlavors(): Array<DataFlavor> = plain.transferDataFlavors + listOfNotNull(HINT)
        override fun isDataFlavorSupported(flavor: DataFlavor) = flavor == HINT || plain.isDataFlavorSupported(flavor)
        override fun getTransferData(flavor: DataFlavor): Any = if (flavor == HINT) java.io.ByteArrayInputStream("secret".toByteArray()) else plain.getTransferData(flavor)
        companion object {
            val HINT: DataFlavor? = runCatching {
                DataFlavor("application/x-eusafe-hint;class=java.io.InputStream", "secret").also { f ->
                    (java.awt.datatransfer.SystemFlavorMap.getDefaultFlavorMap() as java.awt.datatransfer.SystemFlavorMap).addUnencodedNativeForFlavor(f, "x-kde-passwordManagerHint")
                }
            }.getOrNull()
        }
    }

    @Composable
    override fun FolderButton(text: String, startAt: String, weighty: Boolean, onPicked: (ref: String, label: String) -> Unit) {
        val scope = rememberCoroutineScope()
        WeighedButton(weighty, onClick = {
            scope.launch {
                val path = withContext(Dispatchers.IO) { pickFolderNative(startAt) } ?: return@launch
                onPicked(path, path.replace(System.getProperty("user.home"), "~"))
            }
        }, modifier = Modifier.fillMaxWidth()) { Label(text) }
    }

    private var picked: LockPlatform.PickedFile? = null
    override fun pickedFile(): LockPlatform.PickedFile? = picked

    /** Printing: Java's own print dialog and the system's printers ([SheetPrint]); off the UI thread, the dialog blocks. */
    override val canPrint: Boolean get() = !java.awt.GraphicsEnvironment.isHeadless()
    override fun printSheet(sheet: com.eumeter.keys.core.RecoverySheet, onDone: (error: String?) -> Unit) {
        Thread({ onDone(SheetPrint.print(sheet)) }, "eusafe-print").apply { isDaemon = true }.start()
    }

    @Composable
    override fun FileButton(text: String, onPicked: (name: String, open: () -> java.io.InputStream) -> Unit) {
        val scope = rememberCoroutineScope()
        FilledTonalButton(onClick = {
            scope.launch {
                val path = withContext(Dispatchers.IO) { // (the import's two buttons look for an export first; "Add a file" and "Replace" take any file)
                    pickFileNative(text.trimEnd('…', '.'), exports = text.startsWith("Choose")) } ?: return@launch
                val f = File(path)
                picked = LockPlatform.PickedFile(f.absolutePath) {
                    // (for good, as the page says: no bin, which would keep every password readable)
                    try { java.nio.file.Files.deleteIfExists(f.toPath()); if (f.exists()) "it is still there" else null }
                    catch (e: Exception) { e.message ?: e.javaClass.simpleName }
                }
                onPicked(f.name) { f.inputStream() }
            }
        }, modifier = Modifier.fillMaxWidth()) { Label(text) }
    }

    /**
     * Saving an export: the desktop's own "save as" dialog, then the bytes.
     * They are made only after the place is chosen and wiped once written; a
     * file that couldn't be written whole is removed rather than left half-made.
     */
    @Composable
    override fun SaveButton(text: String, name: String, weighty: Boolean, enabled: Boolean, make: () -> ByteArray?, onDone: (where: String?, error: String?) -> Unit) {
        val scope = rememberCoroutineScope()
        WeighedButton(weighty, onClick = {
            scope.launch {
                val path = withContext(Dispatchers.IO) { saveFileNative(name) } ?: return@launch
                val error = withContext(Dispatchers.IO) {
                    val bytes = runCatching { make() }.getOrElse { return@withContext it.message ?: it.javaClass.simpleName } ?: return@withContext ""   // make() has said why
                    val f = File(path)
                    try {
                        writePrivate(f, bytes)
                        null
                    } catch (e: Exception) { runCatching { f.delete() }; e.message ?: e.javaClass.simpleName } finally { bytes.fill(0) }
                }
                when (error) { null -> onDone(path.replace(System.getProperty("user.home"), "~"), null); "" -> {}; else -> onDone(null, error) }
            }
        }, enabled = enabled, modifier = Modifier.fillMaxWidth()) { Label(text) }
    }

    /**
     * Saving what may be large (a file kept with an entry, an export with its files): the same dialog, then
     * straight into the file, for this account only from its first byte, whole or not there at all.
     */
    @Composable
    override fun SaveStreamButton(text: String, name: String, weighty: Boolean, enabled: Boolean, write: (java.io.OutputStream) -> Unit, onDone: (where: String?, error: String?) -> Unit) {
        val scope = rememberCoroutineScope()
        WeighedButton(weighty, onClick = {
            scope.launch {
                val path = withContext(Dispatchers.IO) { saveFileNative(name, text.trimEnd('…', '.')) } ?: return@launch
                val error = withContext(Dispatchers.IO) {
                    val f = File(path)
                    try { com.eumeter.common.SafeFile.writeStream(f, ownerOnly = true) { write(it) }; null }
                    catch (e: Exception) { e.message ?: e.javaClass.simpleName }
                }
                if (error == null) onDone(path.replace(System.getProperty("user.home"), "~"), null) else onDone(null, error)
            }
        }, enabled = enabled, modifier = Modifier.fillMaxWidth()) { Label(text) }
    }

    // ---- opening a file kept with an entry (OpenedFiles) ------------------------------

    override val opensFiles: Boolean get() = !java.awt.GraphicsEnvironment.isHeadless()
    override fun openFile(name: String, type: String, write: (java.io.OutputStream) -> Unit): String? {
        val f = opened.put(name, write)
        return handOver(f)?.also { runCatching { f.delete(); f.parentFile.delete() } }
    }
    override fun clearOpened() { opened.clear() }

    companion object {
        fun xdg(env: String, fallback: String): File =
            System.getenv(env)?.takeIf { it.isNotBlank() }?.let(::File) ?: File(System.getProperty("user.home"), fallback)

        /** The picked folder itself when it is an eusafe folder, else its eulock/ child. */
        fun eusafeDirFor(picked: File): File =
            if (picked.name == Layout.DIR || File(picked, Layout.HEADER).isFile || File(picked, Layout.VAULT).isDirectory) picked
            else File(picked, Layout.DIR)

        private fun privateDir(d: File) { d.mkdirs(); ownerOnly(d, "rwx------") }

        /**
         * A file of passwords (an export): this account only from its first byte, whatever the folder's default
         * is, and whole or not there at all. (It used to be written with the folder's default permissions and
         * narrowed afterwards: readable by others in a shared folder for as long as the writing took.)
         */
        fun writePrivate(f: File, bytes: ByteArray) = com.eumeter.common.SafeFile.write(f, bytes, ownerOnly = true)

        private fun ownerOnly(f: File, perms: String) {
            runCatching { Files.setPosixFilePermissions(f.toPath(), PosixFilePermissions.fromString(perms)) }
        }
    }
}

/**
 * The desktop's own folder dialog, through the family's one call (eu-desk
 * FilePick). It opens at [startAt] (the folder in use) when that still
 * exists, else at home.
 */
fun pickFolderNative(startAt: String = ""): String? =
    com.eumeter.desk.FilePick.folder("Choose the folder for your eusafe vault", File(startAt).takeIf { startAt.isNotEmpty() && it.isDirectory })?.absolutePath

/** Where to save a file named [name], through the desktop's own dialog (eu-desk FilePick); null if cancelled. */
fun saveFileNative(name: String, title: String = "Save the export"): String? =
    com.eumeter.desk.FilePick.save(title, File(System.getProperty("user.home") ?: "/", name))?.absolutePath

/** One export file, through the family's one chooser (eu-desk FilePick: eufiles where the person put it in GNOME Files' place, else the desktop's own dialog). */
fun pickFileNative(title: String = "Choose the export file", exports: Boolean = true): String? =
    com.eumeter.desk.FilePick.open(title, filter = if (exports) com.eumeter.desk.FilePick.Filter("Exports", listOf("*.1pux", "*.csv", "*.zip", "*.json", "*.xml")) else null)
        .firstOrNull()?.absolutePath

/**
 * A window of eusafe's comes to the front WITH THE KEYBOARD WHERE IT WAS IN IT. Asked of the window itself
 * (`requestFocus()`), a window that was already up took the keyboard away from its own page: the caret left the
 * passphrase field, and what was typed next went nowhere (seen 2026-12-23: the unlock box asked for a second time
 * while it was up). The keyboard is asked for the part of the window that last had it.
 */
internal fun comeForward(window: java.awt.Window, waits: Boolean = false) {
    window.toFront()
    (window.mostRecentFocusOwner ?: window).requestFocus()
    // TO THE FRONT, NOT MERELY OPEN BEHIND (Jim, 2026-12-23: "make sure things that require eusafe action bring eusafe
    // up not just in background but bring to foreground"). GNOME refuses `toFront` from a program that does not have
    // the keyboard; the window is asked for as a pager asks (eu-desk X11.activate, the family's way: SelfWindow), which
    // the desktop does honour. [waits]: eusafe is asking the person something. If the window still has not got the
    // keyboard a moment later, a notification says that eusafe is waiting and brings it up when pressed, so a
    // question is never left behind other windows without a word. It says nothing of what is asked.
    Thread({
        runCatching {
            var id: Long? = null
            for (i in 0 until 10) { id = if (window.isShowing) com.eumeter.desk.X11.windowId(window) else null; if (id != null) break; Thread.sleep(60) }
            id?.let { com.eumeter.desk.X11.activate(it) }
            if (waits) {
                Thread.sleep(1_500)
                if (window.isShowing && !window.isFocused) Waiting.say { java.awt.EventQueue.invokeLater { comeForward(window) } }
            }
        }
    }, "eusafe-forward").apply { isDaemon = true }.start()
}

/** In how many pieces what is not the unlock box is made at a start that begins with it. */
private const val REST = 5

/** [Steps] of the panel: on the screen, with the keyboard. */
private fun boxSteps(window: java.awt.Window, front: () -> Unit) {
    val l = object : java.awt.event.WindowAdapter() {
        override fun windowOpened(e: java.awt.event.WindowEvent?) { Steps.at("box shown") }
        override fun windowGainedFocus(e: java.awt.event.WindowEvent?) { Steps.at("box has the keyboard"); front() }
    }
    window.addWindowListener(l); window.addWindowFocusListener(l)
}

/** [Steps] of eusafe's own window: the same. */
@Composable
private fun boxSteps(window: java.awt.Window) {
    androidx.compose.runtime.DisposableEffect(window) {
        val l = object : java.awt.event.WindowAdapter() {
            override fun windowOpened(e: java.awt.event.WindowEvent?) { Steps.at("window shown") }
            override fun windowGainedFocus(e: java.awt.event.WindowEvent?) { Steps.at("window has the keyboard") }
        }
        window.addWindowListener(l); window.addWindowFocusListener(l); onDispose { window.removeWindowListener(l); window.removeWindowFocusListener(l) }
    }
}

/** The one notification "eusafe is waiting for you", for a question that could not come to the front; taken back once nothing waits. */
internal object Waiting {
    const val TITLE = "eusafe is waiting for you"
    const val BODY = "It asks you something and could not come to the front. Press to bring it up."
    /** eusafe's own window is brought up because something waits on the person: a question, or a program that asked for the unlock. */
    fun waits(asking: Boolean, attention: String?, screen: LockModel.Screen): Boolean = asking || (attention != null && screen is LockModel.Screen.Locked)
    @Volatile private var id: Long? = null
    fun say(bring: () -> Unit) { id = runCatching { com.eumeter.desk.FamilyNotify.own("eusafe", TITLE, BODY, click = bring, replaces = id ?: 0L) }.getOrNull() ?: id }
    fun done() { id?.let { runCatching { com.eumeter.desk.FamilyNotify.close(it) } }; id = null }
}

/**
 * An entry a family link asked for (`eu://eusafe/item/<uid or title>`, eu-desk FamilyOpen), as the model's
 * `wanted` ("item:<id>"): shown once the vault is open, so it is always behind the lock. Null for anything else.
 */
internal fun wantedOf(link: String?): String? =
    com.eumeter.common.EuLink.parse(link)?.takeIf { it.app == com.eumeter.common.EuApps.EUSAFE.name && it.kind == "item" && it.id.isNotBlank() }
        ?.let { "item:" + it.id }

fun main(args: Array<String>) {
    Steps.started(); Steps.at("main")
    // the command line's part of the SSH agent (docs/EUSAFE.md §14.21): words on the terminal, no window, no vault, nothing changed
    SshAgent.commandLine(args)?.let { kotlin.system.exitProcess(it) }
    // a secret for a command (§14.27): asked of the running eusafe, which asks the person in its window every time
    SecretDoor.commandLine(args)?.let { kotlin.system.exitProcess(it) }
    // ONE EUSAFE FOR A HOME ([OneEusafe]): claimed before anything is read or made. Another has it: what this start was for
    // (its window, a link, quick find, the lock key, a login box in eubrowser) is that one's to do, and this one ends.
    // (started with the computer, for the person or the SSH agent, docs/EUSAFE.md §14.26: ends as well where neither wants it
    // since; the login entry goes with the switches, and one left behind by hand starts nothing)
    val hidden = AtLogin.ARG in args
    if (hidden && !AtLogin.wanted(BridgeSettings.kept())) return
    Early.begin()
    val claim = OneEusafe.run(OneEusafe.wish(args)) ?: kotlin.system.exitProcess(0)
    Steps.at("claimed")
    // then, before anything is read or made: eusafe was eulock until 2026-11-22. What that kept on this
    // computer (~/.config/eulock: how it opens here; ~/.local/share/eulock: the vault's private copy, the
    // backups it carries) is renamed to eusafe's folders: a rename, never a copy or a delete (eu-desk
    // OldHome). Folders under both names are left exactly as they are, and said in the window.
    val adopted = com.eumeter.desk.OldHome.adoptFor(com.eumeter.common.EuApps.EUSAFE)
    // BEFORE A VAULT CAN BE OPENED HERE: a crash writes nothing of this program's memory to a file (Harden). Not for the
    // short commands above, which hold no key and end at once.
    Harden.now()
    val startWanted = wantedOf(com.eumeter.desk.FamilyOpen.linkArg(args))
    // quick find (docs/EUSAFE.md §14.20): the key's command
    val forFind = "--find" in args
    // the lock and unlock key (docs/EUSAFE.md §14.35): with none running this one starts, in the tray and locked, with the box
    val forToggle = SafeTray.ARG in args
    // eubrowser started it for a login box (EulockFill.sys.mjs "Open eusafe to fill"): out of the way again once unlocked
    val forFill = "--fill" in args
    // a program waits for the unlock, or a key asked for it, and there is a passphrase to ask for: the small box first ([SafeTray.boxAtStart])
    val boxFirst = (forFill || forToggle || startWanted != null) && SafeTray.boxAtStart(DesktopPlatform.xdg("XDG_CONFIG_HOME", ".config").resolve("eusafe"))
    // (where in eubrowser it was asked from: looked up beside the start, which does not wait for it)
    val firstEdge = if (boxFirst && forFill) java.util.concurrent.FutureTask { com.eumeter.desk.EuShell.from() }.also { Thread(it, "eusafe-from").apply { isDaemon = true }.start() } else null
    // had this person an eusafe here before today's? Looked at before this start writes anything (TrayTold)
    val told = TrayTold(DesktopPlatform.xdg("XDG_CONFIG_HOME", ".config").resolve("eusafe")).also { it.atStart() }
    com.eumeter.look.EuTones.save = com.eumeter.desk.TonesPref.bind("eusafe") { com.eumeter.look.EuTide.enabled = it }
    // this program's theme: dark unless the person chose light or the computer's (eu-look EuTheme, eu-desk ThemePref)
    com.eumeter.look.EuTheme.keptIn(com.eumeter.desk.ThemePref.get("eusafe")) { com.eumeter.desk.ThemePref.set("eusafe", it) }
    // eumeter's "Hide the clock" is followed here too (eu-desk DeskClock; docs/ROUTINES.md §11.4)
    if (!boxFirst) com.eumeter.desk.DeskClock.follow()
    Early.scaled()
    Steps.at("before the window system")
    application {
        Steps.once("composing")
        // X11 WM_CLASS pinned to "eusafe" so the dock matches the desktop entry (StartupWMClass=eusafe) and shows
        // eusafe's own icon; left alone, the JDK names it after the main class (com-eumeter-keys-desktop-MainKt).
        // The family's fix: like the others', inside application{} (early AWT init freezes display-scale detection).
        remember {
            runCatching {
                val toolkit = java.awt.Toolkit.getDefaultToolkit()
                val field = toolkit.javaClass.getDeclaredField("awtAppClassName")
                field.isAccessible = true
                field.set(toolkit, "eusafe")
            }
        }
        val scope = rememberCoroutineScope()
        var visible by remember { mutableStateOf(!forFind && !hidden && !forToggle && !boxFirst) }
        // the unlock at the tray (SafeTray): asked for by another program or by a key; waited for, in the panel
        var unlockWanted by remember { mutableStateOf(forToggle || boxFirst) }
        var unlocking by remember { mutableStateOf(boxFirst) }
        var boxDrawn by remember { mutableStateOf(false) }
        var boxFront by remember { mutableStateOf(false) }
        // THE CARET, ASKED FOR AGAIN each time the panel gets the keyboard: asked for as its page was drawn alone, it was now and then
        // lost while the page changed under a panel just brought up, and a passphrase typed then went nowhere (seen 2026-12-30)
        var caret by remember { mutableStateOf(0) }
        // (asked for again while the box is up: only brought forward, what is being typed in it stays)
        var unlockRaised by remember { mutableStateOf(0) }
        // asked for by another program (eubrowser, ssh, the terminal command), not by the person at the tray: where it has
        // to be the whole window (no passphrase here), that window goes away again once unlocked
        var unlockForOther by remember { mutableStateOf(boxFirst && !forToggle) }
        // A QUESTION FOR THE PERSON (Asks) comes in the panel at the tray, to the front, whether or not eusafe's window is up;
        // how many times one was raised
        var askRaised by remember { mutableStateOf(0) }
        var raised by remember { mutableStateOf(0) }
        // (the window is up but put down to the bar: not showing, for whoever asks for it from outside, SafeStay.askedFor)
        var minimized by remember { mutableStateOf(false) }
        // the one rest of every door's questions (AskRest)
        val rests = remember { AskRest() }
        val askUp: () -> Unit = { askRaised++ }
        val unlockUp: () -> Unit = { unlockForOther = true; unlockWanted = true }
        // ASKED FOR FROM EUBROWSER, the panel drops down there and not at the tray (Jim, 2027-01-01; docs/EUSAFE.md §14.63):
        // looked up on the asker's own thread, taken by the one showing it is for
        val edge = remember { java.util.concurrent.atomic.AtomicReference<com.eumeter.desk.PopPlace.Edge?>() }
        val fromBrowser: (com.eumeter.desk.PopPlace.Edge?) -> Unit = { said -> edge.set(com.eumeter.desk.EuShell.from() ?: said) }
        // quick find: asked for (by the key, or in settings); showing; how many times it was shown (each starts it afresh)
        var findWanted by remember { mutableStateOf(forFind) }
        var finding by remember { mutableStateOf(false) }
        var findShown by remember { mutableStateOf(0) }
        var hideAfterFind by remember { mutableStateOf(false) }
        var awayAfter by remember { mutableStateOf(forFill) }
        val platform = remember { DesktopPlatform().also { it.use = ComputerUse(SteadyClock::now)::now; it.seal = DeviceSeal(DesktopPlatform.xdg("XDG_CONFIG_HOME", ".config").resolve("eusafe")) } }
        // (ended last time by something other than the person's own Quit: said now, once)
        val ended = remember { SafeStay.EndedOutside(DesktopPlatform.xdg("XDG_CONFIG_HOME", ".config").resolve("eusafe")) }
        val model = remember { LockModel(platform, scope, clock = SteadyClock::now).also { m -> platform.seal?.sealSoon = { Thread({ runCatching { platform.seal?.look(m) } }, "eusafe-device-seal").apply { isDaemon = true }.start() } }.also { it.start(); adopted.notice?.let(it::fail); Harden.envSays()?.let(it::fail); OneEusafe.unkept(claim)?.let(it::fail); ended.said()?.let(it::fail); if (startWanted != null) it.wanted = startWanted } }
        Steps.once("model made")
        // THE PANEL AT THE TRAY (T33; Jim, 2026-12-28: "instead of big whole panel new window needing to be forced up could drop
        // down from the tray icon"). ONE small panel, the family's (eu-look TrayPop, euweather's), and what it holds is the state:
        // a question that waits; locked, the unlock; unlocked, the finding. The person's own click opens it ([own]) and it goes
        // when clicked away from; opened by a program or a key it stays until answered or put away, and goes once unlocked.
        val safeNow = SafeTray.state(model.screen, model.keyHeld)
        var own by remember { mutableStateOf(false) }
        val quickKeys = remember { QuickKeys() }
        // (how many times the panel was put away with a passphrase typed in it)
        var typedLeft by remember { mutableStateOf(0) }
        val toWindow = { awayAfter = false; visible = true; raised++ }
        val refuse: () -> Unit = {
            model.beforeAsk?.let { model.beforeAsk = null; it.answer.complete(null) }     // (not an answer: asked again)
            model.pairAsk?.let { model.pairAsk = null; it.answer.complete(false) }; model.passkeyAsk?.let { model.passkeyAsk = null; it.answer.complete(false) }
            model.sshAsk?.let { model.sshAsk = null; it.answer.complete(false) }; model.secretAsk?.let { model.secretAsk = null; it.answer.complete(false) }
            model.fillAsk?.let { model.fillAsk = null; it.answer.complete(false) }
        }
        val panel = remember {
            com.eumeter.look.desk.TrayPop("eusafe", runCatching { SafeStay::class.java.getResource("/eusafe-icon.png")?.let { javax.imageio.ImageIO.read(it) } }.getOrNull(), 440,
                com.eumeter.look.desk.PanelMemory.InFile(DesktopPlatform.xdg("XDG_CONFIG_HOME", ".config").resolve("eusafe").resolve("tray-panel")),
                title = { if (model.asking) "eusafe asks" else if (model.keyHeld) "eusafe" else "Unlock eusafe" },
                stays = { model.asking || unlocking }, escapes = { !model.asking }, back = { !model.asking && quickKeys.back?.invoke() ?: false },
                onKey = { model.touched(); com.eumeter.keys.ui.quitKey(model, it) || (!model.asking && model.screen is LockModel.Screen.Open && quickKeys.door?.invoke(it) ?: false) },
                // (the window manager's close on a question is a no, as its ✕ was)
                onRefused = refuse,
                onHidden = { own = false; unlocking = false; quickKeys.door = null; quickKeys.back = null; if (!model.asking) model.attention = null; if (SafeTray.state(model.screen, model.keyHeld) == SafeState.LOCKED) findWanted = false
                    if (model.keys.typed && !model.keyHeld) typedLeft++ },
                onMade = { w -> boxSteps(w) { boxFront = true; caret++ } },
                frame = { inside -> OwnFamily { com.eumeter.keys.ui.EuLockTheme { ownText(model) { inside() } } } }) {
                val state = SafeTray.state(model.screen, model.keyHeld)
                // (closed, nothing is drawn. A hidden window's page still stands in memory: with a half-typed passphrase in it, or an entry at a lock, the window is let go)
                if (isOpen) when {
                    model.asking -> androidx.compose.runtime.CompositionLocalProvider(com.eumeter.keys.ui.LocalQuitHere provides { com.eumeter.keys.ui.quitEusafe(model) }) { com.eumeter.keys.ui.Asks(model) }
                    state == SafeState.UNLOCKED && model.screen is LockModel.Screen.Open -> SafePanel(model, opened, quickKeys, close = ::close, openInMain = { uid -> model.wanted = "item:$uid"; toWindow() },
                        open = { close(); toWindow() }, lock = { close(); model.lock() }, caret = caret)
                    else -> {
                        LaunchedEffect(Unit) { repeat(2) { androidx.compose.runtime.withFrameNanos { } }; boxDrawn = true; Steps.once("box drawn") }
                        UnlockBox(model, opened, cancel = ::close, inWindow = { close(); toWindow() }, raised = unlockRaised, caret = caret)
                    }
                }
                if (isOpen && moved && away == null && !model.asking) TextButton(onClick = { backToTray(); caret++ }, modifier = Modifier.padding(start = 8.dp, bottom = 8.dp)) { Label(com.eumeter.look.desk.TrayPop.BACK) }
            }
        }
        // The icon clicked by the person (at its place on the screen), or its menu (no place): SafeTray.click.
        val trayPanel: (Pair<Int, Int>?) -> Unit = { at ->
            when (SafeTray.click(model.screen, model.keyHeld, model.asking, model.hasTyped && !model.pinDead)) {
                SafeTray.Click.QUESTION -> { panel.show(at); askRaised++ }
                SafeTray.Click.WAIT -> unlockWanted = true
                SafeTray.Click.WINDOW -> { panel.close(); toWindow() }
                SafeTray.Click.PANEL -> {
                    if (at != null) panel.toggle(at) else panel.show(null)
                    if (panel.isOpen) { own = true; model.front() }
                }
            }
        }
        // THE UNLOCK ASKED FOR BY A PROGRAM OR A KEY: the panel, where this computer has a passphrase; else the window's own locked
        // page (one place asks, never two). It goes the moment the vault is open, or there is nothing left to unlock.
        val canType = model.hasTyped && !model.pinDead
        val locking = model.screen is LockModel.Screen.Locked
        LaunchedEffect(safeNow, locking, unlockWanted, model.hasTyped, model.pinDead) {
            // (locked, but its key still held by work under way: asked once that has let go)
            if (unlockWanted && safeNow != SafeState.STARTING && !(locking && safeNow == SafeState.UNLOCKED)) {
                unlockWanted = false
                val from = edge.getAndSet(null)
                when {
                    safeNow == SafeState.UNLOCKED -> Unit
                    // (the box this start began with: up already, and left as it is)
                    boxFirst && unlocking && panel.opened == 1 && unlockRaised == 0 && SafeTray.asksInBox(safeNow, canType) -> Unit
                    SafeTray.asksInBox(safeNow, canType) -> {
                        // (the person's own key: no program asked, so no program is named in the box)
                        if (!unlockForOther) model.attention = null
                        model.front()
                        // (asked for while it is up, it is only brought forward: what is being typed in it stays)
                        unlocking = true; if (panel.isOpen) unlockRaised++; if (!panel.isOpen || from != null) panel.show(null, from)
                        panel.window?.let { comeForward(it, waits = true) }
                    }
                    else -> { awayAfter = unlockForOther && !visible; visible = true; raised++ }
                }
                unlockForOther = false
            }
            if (safeNow != SafeState.STARTING && !SafeTray.asksInBox(safeNow, canType)) {
                val wasAsked = unlocking; unlocking = false
                // (opened by the person, it stays and is the finding now)
                if (panel.isOpen && !model.asking && (safeNow != SafeState.UNLOCKED || model.screen is LockModel.Screen.Quick || (wasAsked && !own))) panel.close()
            }
        }
        // THE BOX FIRST (2026-12-26, docs/EUSAFE.md §14.56; Jim: "should be very very snappy and immediate because it doesnt need
        // to load much visually quite yet to start unlocking"): made before everything below. Started by a program that waits
        // for the unlock, eusafe makes this one window, draws it, and only then its doors, its tray, its other windows.
        if (boxFirst) LaunchedEffect(Unit) { panel.show(null, firstEdge?.let { runCatching { it.get(300, java.util.concurrent.TimeUnit.MILLISECONDS) }.getOrNull() }); panel.window?.let { comeForward(it, waits = true) } }
        // The rest is made IN PIECES, with a breath between them in which the letters typed meanwhile are taken: made in one, eusafe
        // had the box up and was deaf to it for as long as the rest took.
        var made by remember { mutableStateOf(if (boxFirst) 0 else REST) }
        if (boxFirst) LaunchedEffect(Unit) {
            // (once the box is drawn and has the keyboard and the record is read, so that Enter opens; a second and a half at the most, whatever becomes of it)
            kotlinx.coroutines.withTimeoutOrNull(1_500) { while (!boxDrawn || !boxFront || model.screen is LockModel.Screen.Loading) kotlinx.coroutines.delay(5) }
            Steps.at("the rest begins")
            while (made < REST) { made++; repeat(2) { androidx.compose.runtime.withFrameNanos { } }; kotlinx.coroutines.delay(15) }
            Steps.at("the rest is made")
            // the stretch of a passphrase is worked once with nothing of anybody's, so that Java has made it quick by the time one is typed
            Thread({ runCatching { PassphraseWrap.wrap(ByteArray(32), "nobody's".toCharArray(), "warm") }; Steps.at("stretch warmed") }, "eusafe-warm").apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
        }
        if (made < 1) return@application
        remember { if (boxFirst) com.eumeter.desk.DeskClock.follow() }
        // (started by a link to an entry: unlocked in the box, the window comes up with that entry)
        if (boxFirst && startWanted != null) LaunchedEffect(model.screen is LockModel.Screen.Open) { if (model.screen is LockModel.Screen.Open && model.wanted != null) { visible = true; raised++ } }
        // eusafe's family socket (eu-desk): hello / status / show, and Protect's
        // switches for eumeter's "What is recorded" (ProtectSwitches) — nothing
        // of the vault; eubrowser's filling keeps its own paired bridge.
        remember {
            val listens = com.eumeter.desk.FamilySocket("eusafe", offers = com.eumeter.desk.DeskSwitches.OPS + "open" + "find" + OneEusafe.FILL + SafeTray.OP + com.eumeter.common.SealedCarry.ASK) { op, req ->
                // (on its way out: whoever wants something of it is told so, and starts the next one once this has ended, [OneEusafe])
                if (Quitting.going) return@FamilySocket com.eumeter.desk.FamilySocket.err("ending")
                val runner = model.protect?.runner
                if (runner != null) {
                    // (a backup's switch turned over the socket is carried out, as eumeter's "What is recorded" asks it, and
                    // SAID in eusafe: any program of the account can send it, SafeStay.switched)
                    val before = if (op == com.eumeter.common.FamilySwitches.OP_SET) runner.state.let { s -> com.eumeter.common.EuApps.ALL.associate { it.name to s.app(it.name).on } + (com.eumeter.keys.ui.ProtectSwitches.CARRY to s.carry) } else null
                    com.eumeter.desk.DeskSwitches.answer(op, req, com.eumeter.keys.ui.ProtectSwitches.offers(runner) {
                        if (runner.deviceId.isNotEmpty()) Thread({ runCatching { runner.runDue() } }, "eusafe-protect-soon").apply { isDaemon = true }.start()
                    })?.let { answer ->
                        if (before != null) {
                            val after = runner.state.let { s -> com.eumeter.common.EuApps.ALL.associate { it.name to s.app(it.name).on } + (com.eumeter.keys.ui.ProtectSwitches.CARRY to s.carry) }
                            SafeStay.switched(before, after)?.let(model::fail)
                        }
                        return@FamilySocket answer
                    }
                }
                // a family link to an entry (eu-desk FamilyOpen): shown in this window once it is unlocked
                if (op == "open") {
                    val w = wantedOf(req.optString("link")) ?: return@FamilySocket com.eumeter.desk.FamilySocket.err("not-a-link")
                    // (asked from outside eusafe: an open vault that is out of sight is locked first, SafeStay.askedFor)
                    SafeStay.askedFor(model, showing = visible && !minimized)
                    model.wanted = w; visible = true; raised++; return@FamilySocket com.eumeter.desk.FamilySocket.ok()
                }
                // sealed carry (P4): an app that wants its carry key asks to be handed it again; eusafe answers only while
                // it is open here, and only by handing each app that wants one its own key at its own socket (never in this answer)
                if (op == com.eumeter.common.SealedCarry.ASK) {
                    return@FamilySocket if (model.protect?.handCarryKeys() == true) com.eumeter.desk.FamilySocket.ok() else com.eumeter.desk.FamilySocket.err("locked")
                }
                // the quick-find key's command: nothing of the vault is asked or answered, only the small window shown
                // (ASKED FROM OUTSIDE like the rest, 2026-12-25: the key's command is a second start of eusafe, which any
                // program of the account can run. Over an open vault whose window is not showing, the small window listed
                // the latest names and Enter copied the first one's password: locked first, SafeStay.askedFor; the small
                // window follows the unlock. With the window showing it comes as before, its keys armed, QuickFinder.armed.)
                if (op == "find") { SafeStay.askedFor(model, showing = (visible && !minimized) || finding); findWanted = true; return@FamilySocket com.eumeter.desk.FamilySocket.ok() }
                // the lock and unlock key's command: it can lock, or make eusafe ask in its own box, and nothing else (SafeTray.asked)
                if (op == SafeTray.OP) return@FamilySocket SafeTray.asked(model,
                    lock = { model.lock() }, ask = { javax.swing.SwingUtilities.invokeLater { unlockWanted = true } })
                // a login box in eubrowser wants eusafe unlocked (a second press on "Open eusafe to fill" is a second start): the
                // unlock box or its page comes up where it is locked, and an open eusafe stays as it is
                if (op == OneEusafe.FILL) { if (model.openState() == null) { fromBrowser(null); javax.swing.SwingUtilities.invokeLater { unlockUp() } }; return@FamilySocket com.eumeter.desk.FamilySocket.ok() }
                if (op == "show") { SafeStay.askedFor(model, showing = visible && !minimized); awayAfter = false; visible = true; raised++; com.eumeter.desk.FamilySocket.ok() } else null
            }.start()
            // (another answers there all the same: one from before the claim, too slow to say so when it was asked. This one ends
            // before a vault can be opened in it, and that one comes forward)
            if (!listens) { com.eumeter.desk.FamilySocket.ask(com.eumeter.common.EuApps.EUSAFE, OneEusafe.wish(args).op); kotlin.system.exitProcess(0) }
        }
        Steps.once("family socket")
        if (made < 2) return@application
        val bridge = remember {
            Bridge(model, DesktopPlatform.xdg("XDG_CONFIG_HOME", ".config").resolve("eusafe"), Bridge.defaultSocket(),
                raise = askUp, place = fromBrowser,
                // locked and out of sight: the small unlock box, and no window (a window that was open asks on its own page)
                raiseToUnlock = unlockUp,
                // ("Open eusafe" from a browser, or eusafe started a second time: asked from outside, SafeStay.askedFor)
                show = { SafeStay.askedFor(model, showing = visible && !minimized); awayAfter = false; visible = true; raised++ },
                rest = rests).also { b ->
                // THIS EUSAFE CANNOT ASK WHO CONNECTS (a Java packed without the means, as every installed one was until
                // 2026-12-24): said once, plainly, whatever is switched on; none of the three doors starts ([Peer]).
                val who = Peer.cannot()
                if (who != null) model.fail(who)
                // The bridge that couldn't start is said (eubrowser then finds no eusafe, with nothing here to explain it).
                runCatching { b.start() }.onFailure { e ->
                    if (who == null && b.settings.enabled) model.fail("eubrowser can't reach eusafe just now: its connection couldn't be opened (${e.message ?: e.javaClass.simpleName}). Quit eusafe and start it again.")
                }
                platform.bridge = b
                platform.find = { findWanted = true }
                // SSH (§14.21): there only once switched on. Asked while out of sight, the window comes up for the question.
                // (what an eusafe from before the seal had switched on: set aside by the two looks, asked about once after them)
                val before = BeforeUpdate(DesktopPlatform.xdg("XDG_CONFIG_HOME", ".config").resolve("eusafe"))
                b.before = before; platform.seal?.before = before; b.atLogin = { AtLogin.isOn() }
                val agent = SshAgent(model, raise = askUp, raiseToUnlock = unlockUp, rest = rests, trusted = { b.trusted() && b.settings.sshAgent })
                platform.ssh = agent
                if (b.settings.sshAgent && who == null) runCatching { agent.start() }.onFailure { e -> model.fail("The SSH agent couldn't start (${e.message ?: e.javaClass.simpleName}). Quit eusafe and start it again.") }
                // a secret for a command (§14.27): there only once switched on; every call is a question
                val door = SecretDoor(model, raise = askUp, raiseToUnlock = unlockUp,
                    switchOff = { b.update { it.copy(terminal = false) }; platform.door?.stop(); model.notice = "The terminal command is switched off. Settings switches it on again." },
                    rest = rests, trusted = { b.trusted() && b.settings.terminal })
                // what was kept about other programs turned out not to be eusafe's own (Bridge.trusted): the doors it had switched on are ended
                // (or a switch could not be kept, and is off again: what is still on stays)
                b.onReset = { if (!b.settings.sshAgent) { agent.stop(); runCatching { AtLogin.agent(false) } }; if (!b.settings.terminal) door.stop() }
                platform.door = door
                platform.askBefore = {
                    val program = BeforeUpdate.eubrowser()
                    before.ask(model, program, askUp, leave = { b.update { it.copy(putBack = false) } }, restore = { old ->
                        val ok = b.restore(old.settings, program)
                        if (ok) {
                            if (old.settings.sshAgent) { runCatching { agent.start() }.onFailure { e -> model.fail("The SSH agent couldn't start (${e.message ?: e.javaClass.simpleName}). Quit eusafe and start it again.") }; if (old.atLogin) runCatching { AtLogin.set(true) } }
                            if (old.settings.terminal) runCatching { door.start() }.onFailure { e -> model.fail("The terminal command couldn't be switched on (${e.message ?: e.javaClass.simpleName}). Quit eusafe and start it again.") }
                            if (old.breach) model.setBreachOn(true)
                            model.notice = "Switched on again, as before the update."
                        }
                        ok
                    })
                }
                if (b.settings.terminal && who == null) runCatching { door.start() }.onFailure { e -> model.fail("The terminal command couldn't be switched on (${e.message ?: e.javaClass.simpleName}). Quit eusafe and start it again.") }
                // (one Quit for every way there is, held up by nothing: Quitting)
                // (a switch turned a moment before is sealed first, a second at most: quit without, the next start would take it for a
                // change from outside and put every switch off)
                val quitting = Quitting(finish = { Quitting.first { b.trusted() }; Quitting.finish(model) }, listOf({ model.closeNow() }, { b.stop() }, { agent.stop() }, { door.stop() }),
                    exit = { javax.swing.SwingUtilities.invokeLater { exitApplication() } })
                platform.quit = { quitting.now() }
            }
        }
        Steps.once("doors")
        if (made < 3) return@application
        // WITH ITS WINDOW CLOSED EUSAFE IS IN THE TRAY, OR IT IS NOT RUNNING (SafeStay; docs/FAMILY_UI.md §22). Its icon is
        // there for as long as eusafe runs and shows whether the vault is locked (SafeTray; Jim, 2026-12-23: "icon always
        // showing"). A window that would be out of sight without the icon comes back; the short stay after a quick find
        // started by the key alone on a desktop with no tray (below: until the copy is cleared, then it ends) is not that.
        var trayState by remember { mutableStateOf<com.eumeter.desk.FamilyTray.State?>(null) }
        val staysNow = SafeStay.closeHides(trayState)
        val staysRef = androidx.compose.runtime.rememberUpdatedState(staysNow)
        // (asked for from outside, by the icon or a line of its menu: locked first where nothing showed, then the unlock as for any
        // program that asks, gone once it is open. Never the person's own click ([own]), so the finding is never left open by it.)
        val panelOutside = { javax.swing.SwingUtilities.invokeLater { if (!model.asking) { SafeStay.askedFor(model, showing = (visible && !minimized) || panel.isOpen); unlockUp() } } }
        val stay = remember {
            com.eumeter.desk.StayTray("eusafe", mark = { com.eumeter.desk.TrayMark.resource("/eusafe-icon.png", SafeStay::class.java) },
                onOpen = { javax.swing.SwingUtilities.invokeLater { awayAfter = false; visible = true; raised++ } },
                // THE MENU PRESSED BY A PROGRAM THAT IS NOT THE DESKTOP'S TRAY (eu-desk FamilyTray.pressedByTray, 2026-12-25): any
                // program on the session bus can press a line. Its Open is asked from outside like every other (locked first
                // where the window was not showing, SafeStay.askedFor); its Quit ends eusafe, as the family socket's does and
                // as ending the process would, and the next start says that it was not the tray's (SafeStay.EndedOutside).
                onOpenOutside = { javax.swing.SwingUtilities.invokeLater { SafeStay.askedFor(model, showing = visible && !minimized); awayAfter = false; visible = true; raised++ } },
                onQuitOutside = { javax.swing.SwingUtilities.invokeLater { ended.note("the tray menu, pressed by a program that is not this desktop's tray"); platform.quit() } },
                // the icon went (the desktop's shell or its tray extension restarted) and the window comes back unasked: locked
                // first, so that no open vault is put on the screen by anything but the person
                onBack = { javax.swing.SwingUtilities.invokeLater { SafeStay.cameBack(model); awayAfter = false; visible = true; raised++ } },
                onQuit = { javax.swing.SwingUtilities.invokeLater { platform.quit() } },
                // a click on the icon is the panel. By a program that is not the tray: asked from outside, so locked first
                // where nothing of eusafe was showing, and never closed by it (SafeStay.askedFor)
                onClick = { x, y -> javax.swing.SwingUtilities.invokeLater { trayPanel(x to y) } },
                onClickOutside = panelOutside,
                hidden = { !visible && !finding && !findWanted && !panel.isOpen && !unlockWanted && !model.asking && !(forFind && !staysRef.value) },
                note = { System.err.println("eusafe $it") },
                onState = { s -> javax.swing.SwingUtilities.invokeLater { trayState = s } },
                // at login the desktop's tray may come after eusafe
                firstMs = if (hidden) 60_000 else 5_000)
        }
        platform.tray = { trayState }
        // THE ICON SAYS THE STATE, AND ONLY THE MODEL'S OWN (SafeTray.state: is the key in memory), in one lane (SafeTray.follow)
        LaunchedEffect(stay) {
            val mark = withContext(Dispatchers.IO) { com.eumeter.desk.TrayMark.resource("/eusafe-icon.png", SafeStay::class.java) }
            SafeTray.follow(model, stay, mark,
                onUnlock = { javax.swing.SwingUtilities.invokeLater { trayPanel(null) } },
                onFind = { javax.swing.SwingUtilities.invokeLater { trayPanel(null) } }, onOutside = panelOutside,
                onLock = { javax.swing.SwingUtilities.invokeLater { model.lock() } },
                // (questions from other programs rest: said in the menu, AskRest)
                rest = { rests.words() })
        }
        // UNLOCKED: what is kept about other programs is looked at, at once (Bridge.trusted), and the computer's sleep
        // is held back until eusafe has locked (BeforeSleep). Locked: nothing is held back.
        if (made < 4) return@application
        val sleep = remember { BeforeSleep(lock = { model.lock("Locked before the computer went to sleep.") }, held = { model.keyHeld }).also { Thread({ it.start() }, "eusafe-sleep").apply { isDaemon = true; start() } } }
        androidx.compose.runtime.DisposableEffect(sleep) { onDispose { sleep.close() } }
        LaunchedEffect(model.keyHeld) {
            val open = model.keyHeld
            withContext(Dispatchers.IO) { if (open) { sleep.arm(); runCatching { bridge.trusted() }; runCatching { platform.seal?.look(model) }
                // (on a thread of its own: it waits for the person)
                Thread({ runCatching { platform.askBefore() } }, "eusafe-before").apply { isDaemon = true }.start() } else sleep.disarm() }
        }
        androidx.compose.runtime.DisposableEffect(Unit) {
            // what shows of it, and its own Quit, for whoever asks on the family socket (euinstaller, for an update that waits)
            com.eumeter.desk.FamilyQuit.seen = { com.eumeter.desk.FamilyQuit.Seen(window = visible || finding || panel.isOpen || model.asking, tray = stay.up) }
            com.eumeter.desk.FamilyQuit.way = { javax.swing.SwingUtilities.invokeLater { ended.note("the family's socket (an update of eusafe asks this way)"); platform.quit() } }
            onDispose { stay.close(); panel.dispose() }
        }
        // Unlocked for eubrowser, and for nothing else: the window goes, eubrowser is in front again with its list, as a
        // password manager's own quick unlock does. The vault stays open by the same rules (its idle time, Lock now).
        LaunchedEffect(model.screen) {
            if (awayAfter && model.screen !is LockModel.Screen.Loading) {
                if (model.screen is LockModel.Screen.Open && staysNow && model.wanted == null && !model.asking) { SafeStay.putAway(model, lockOnClose = false, proofStays = true); visible = false }
                if (model.screen !is LockModel.Screen.Locked) awayAfter = false
            }
        }
        // QUICK FIND. Only an OPEN vault has a small window: locked, the panel at the tray asks for the unlock; new or damaged, or
        // with no passphrase here, eusafe's own window comes up with the page that state needs. The small window follows the unlock.
        LaunchedEffect(model.screen, findWanted) {
            if (findWanted && model.screen !is LockModel.Screen.Loading) {
                if (model.screen is LockModel.Screen.Open) {
                    findWanted = false; finding = true; findShown++
                    // (back out of sight only into the tray, or for the key's own short run; else the window stays)
                    if (hideAfterFind) { hideAfterFind = false; if (staysNow || forFind) { SafeStay.putAway(model, lockOnClose = false, proofStays = true); visible = false } }
                } else if (SafeTray.asksInBox(SafeTray.state(model.screen, model.keyHeld), model.hasTyped && !model.pinDead)) unlockWanted = true
                else { if (!visible) hideAfterFind = true; visible = true; raised++ }
            }
            if (finding && model.screen !is LockModel.Screen.Open) finding = false
        }
        // Started by the key alone, with nothing else keeping eusafe going: it ends once the copy has been cleared.
        LaunchedEffect(finding, visible, findWanted, staysNow) {
            if (!finding && !visible && !findWanted && !staysNow && forFind) {
                kotlinx.coroutines.delay(((model.record?.clipSeconds ?: 45) + 3) * 1000L)
                platform.quit()
            }
        }
        LaunchedEffect(model.screen, model.busy) { Steps.at("page ${model.screen::class.simpleName}" + if (model.busy) ", working" else "") }
        val findKeys = remember { QuickKeys() }
        var findAgain by remember { mutableStateOf(0) }
        // LOCKED, NO PAGE IS LEFT BEHIND in a window that is out of sight: one hidden, or down in the bar, draws nothing, so what it showed last
        // would stand in memory until it is shown again; and it keeps every field changed anywhere in eusafe meanwhile, to draw it
        // some day. So all of them go together: the panel, made again at the next click, and the other two, made anew at once,
        // unseen and where they were left (WindowMemory). And Swing forgets what it painted, which held them too (forgetPainted).
        var mainAgain by remember { mutableStateOf(0) }
        val mainShown = remember { java.util.concurrent.atomic.AtomicBoolean() }; val wasOpen = remember { java.util.concurrent.atomic.AtomicBoolean() }
        var letGo by remember { mutableStateOf(0) }
        if (visible || safeNow == SafeState.UNLOCKED) mainShown.set(true)
        if (safeNow == SafeState.UNLOCKED) wasOpen.set(true)
        val letAllGo = { model.keys.typed = false; if (!panel.isOpen) panel.dispose(); if (!finding) findAgain++; if (!visible || minimized) { mainShown.set(false); mainAgain++ }; letGo++ }
        LaunchedEffect(safeNow, finding, visible) {
            if (!finding) findKeys.door = null
            if (safeNow == SafeState.LOCKED) {
                quickKeys.locked(panel.isOpen, panel::dispose); findKeys.locked(finding) { findAgain++ }
                if (wasOpen.getAndSet(false) || (model.keys.typed && !visible && !panel.isOpen)) letAllGo()
                else { if (!visible && mainShown.getAndSet(false)) mainAgain++; letGo++ }
            }
        }
        // a passphrase half typed in the panel goes with it as it is put away (opened again at once, it stays, its field empty as ever)
        LaunchedEffect(typedLeft) { if (typedLeft > 0 && !panel.isOpen) letAllGo() }
        // (once the windows let go are gone, which the drawing after this does)
        LaunchedEffect(letGo) { if (letGo > 0) { repeat(2) { androidx.compose.runtime.withFrameNanos { } }; forgetPainted() } }
        if (made < REST) return@application
        Steps.once("windows")
        // A WINDOW NOBODY HAS ASKED FOR IS NOT MADE YET: each of these held its whole page, drawn or not, from the start on. They
        // are made when first wanted, or all together once eusafe has been quiet for a while after the box.
        var windowsToo by remember { mutableStateOf(!boxFirst) }
        if (!windowsToo) LaunchedEffect(unlocking) { if (!unlocking) { kotlinx.coroutines.delay(3_000); windowsToo = true } }
        var findMade by remember { mutableStateOf(false) }; if (finding || windowsToo) findMade = true
        if (findMade) androidx.compose.runtime.key(findAgain) { Window(
            onCloseRequest = { finding = false }, visible = finding, title = "eusafe quick find", undecorated = true, alwaysOnTop = true, resizable = false,
            icon = painterResource("eusafe-icon.png"),
            onPreviewKeyEvent = { model.touched(); com.eumeter.keys.ui.quitKey(model, it) || findKeys.door?.invoke(it) ?: false },
            state = rememberWindowState(position = androidx.compose.ui.window.WindowPosition(Alignment.Center), size = DpSize(520.dp, 430.dp)),
        ) {
            LaunchedEffect(findShown) { if (findShown > 0) comeForward(window) }
            // losing the front is closing: a small window left open behind others would be a list of names on show
            androidx.compose.runtime.DisposableEffect(window) {
                val l = object : java.awt.event.WindowAdapter() { override fun windowLostFocus(e: java.awt.event.WindowEvent?) { finding = false } }
                window.addWindowFocusListener(l); onDispose { window.removeWindowFocusListener(l) }
            }
            OwnFamily {
                com.eumeter.keys.ui.EuLockTheme {
                    androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background) {
                        // (every window's text is under eusafe's own clipboard: ownText, below)
                        if (finding) ownText(model) { QuickFindPage(model, findShown, findKeys, close = { finding = false },
                            openInMain = { uid -> model.wanted = "item:$uid"; awayAfter = false; visible = true; raised++ }) }
                    }
                }
            }
        } }
        // A QUESTION: the panel at the tray with the question and its answers and nothing else, in front, over the program that asked.
        LaunchedEffect(askRaised, model.asking) {
            if (model.asking) { model.askFront(); panel.show(null, edge.getAndSet(null)); panel.window?.let { comeForward(it, waits = true) } }
            else if (panel.isOpen && !own && !unlocking) panel.close()
        }
        // nothing waits on the person any more: the "eusafe is waiting" notification, if one was needed, is taken back
        LaunchedEffect(model.asking, unlocking, model.attention) { if (!model.asking && !unlocking && model.attention == null) Waiting.done() }
        // the six figures of a hand-over have arrived and are to be typed here: the window, to the front
        LaunchedEffect(model.handHave) { if (model.handHave == LockModel.HandHave.Typing) { visible = true; raised++ } }
        // the idle lock counts with no window to count in, too
        LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(5_000); model.tick() } }
        var windowMade by remember { mutableStateOf(false) }; if (visible || windowsToo) windowMade = true
        val raisedDone = remember { intArrayOf(0) }
        if (windowMade) androidx.compose.runtime.key(mainAgain) { Window(
            // CLOSING THE WINDOW puts it away and eusafe goes on in the tray, in the state it is in, locking by its own
            // rules (or at once, where the person set that): but only while its icon really is in the tray. Where no
            // icon can show, closing QUITS. Until 2026-12-23 it could go on with nothing on screen at all (SafeStay).
            onCloseRequest = {
                awayAfter = false   // (closed instead of unlocked: opened again later, it is the person's window and stays)
                if (staysNow) {
                    // A PAGE THAT HOLDS THE 24 WORDS does not wait in the tray (2026-12-24): the offer of an easier way in
                    // stands with the vault unlocked behind it, and whoever opened the window again could set a passphrase of
                    // their own there. As on the phone when its window goes: the words wiped, the vault locked, a set-up
                    // left half-way started again.
                    // And EVERY page is left (SafeStay.putAway): the words on show in Settings, a proof just given, a passphrase
                    // typed and not sent are not there for whoever opens the window next.
                    SafeStay.putAway(model, bridge.settings.lockOnClose); visible = false
                }
                else platform.quit()
            },
            visible = visible,
            title = "eusafe",
            // The keyboard's doors (Esc, Ctrl+F, the row's Ctrl+B / Ctrl+C): the page on screen sets them, the window hands every key there first.
            onPreviewKeyEvent = { com.eumeter.keys.ui.quitKey(model, it) || com.eumeter.keys.ui.handleKey(model.keys, it) },
            icon = painterResource("eusafe-icon.png"),
            // made where it was left, so its first frame is there (eu-desk WindowMemory.opening; made anew after a lock, the same)
            state = run { val o = remember { com.eumeter.desk.WindowMemory.opening("eusafe", 560, 760, decorated = true) }; rememberWindowState(placement = if (o.maximized) androidx.compose.ui.window.WindowPlacement.Maximized else androidx.compose.ui.window.WindowPlacement.Floating, position = if (o.x != null && o.y != null) androidx.compose.ui.window.WindowPosition((o.x ?: 0).dp, (o.y ?: 0).dp) else androidx.compose.ui.window.WindowPosition.PlatformDefault, size = DpSize(o.width.dp, o.height.dp), isMinimized = minimized) },
        ) {
            boxSteps(window)
            // the window reopens as it was left: size, place, maximised (eu-desk WindowMemory)
            androidx.compose.runtime.DisposableEffect(window) { val m = com.eumeter.desk.WindowMemory.follow(window, "eusafe"); onDispose { m.close() } }
            androidx.compose.runtime.DisposableEffect(window) {
                val l = java.awt.event.WindowStateListener { e -> minimized = (e.newState and java.awt.Frame.ICONIFIED) != 0 }
                window.addWindowStateListener(l); onDispose { window.removeWindowStateListener(l) }
            }
            // Coming to the front, however it came there, the locked page has the caret in its field.
            androidx.compose.runtime.DisposableEffect(window) {
                val l = object : java.awt.event.WindowAdapter() { override fun windowGainedFocus(e: java.awt.event.WindowEvent?) { model.front(); model.tick() } }
                window.addWindowFocusListener(l); onDispose { window.removeWindowFocusListener(l) }
            }
            // ("waits": eusafe is asking something, or a program waits for it to be unlocked. A plain Open eusafe is neither,
            // whatever page is up: the "eusafe is waiting" notice is not raised for it.)
            LaunchedEffect(raised) { if (raised > raisedDone[0]) { raisedDone[0] = raised; window.isMinimized = false; comeForward(window, waits = Waiting.waits(false, model.attention, model.screen)) } }
            // "Clock hidden · Show the clock" while eumeter hides it (eu-look EuClockNote)
            // someone who had eusafe before is told once what closing does now, in the window, until they put it away (TrayTold)
            var change by remember { mutableStateOf<String?>(null) }
            LaunchedEffect(visible, trayState) { if (visible && change == null && told.due) change = TrayTold.words(trayState, bridge.settings.staysOn) }
            val changeSeen = { change = null; told.said() }
            OwnFamily {
                // the mouse's back button goes back, as in the family's other windows (2026-12-23: it did nothing here)
                androidx.compose.material3.Surface(Modifier.euMouseBack { model.keys.back?.let { it(); true } ?: false }, color = androidx.compose.material3.MaterialTheme.colorScheme.background) {
                    androidx.compose.foundation.layout.Box {
                        com.eumeter.look.EuClockNote({ com.eumeter.desk.DeskClock.showAgain() }) { ownText(model) { androidx.compose.runtime.CompositionLocalProvider(com.eumeter.keys.ui.LocalAsksOnPage provides false) { EulockApp(model) } } }
                        change?.let { com.eumeter.look.EuChip(it, onDismiss = changeSeen, modifier = Modifier.align(Alignment.BottomCenter).padding(start = 24.dp, end = 24.dp, bottom = 24.dp), action = "OK", onAction = changeSeen, lines = 4) }
                    }
                }
            }
        } }
    }
}

/**
 * ONE CLIPBOARD FOR EVERY WINDOW OF EUSAFE'S (2026-12-25, the fifth read's finding 7; eusafe-ui OwnClipboard.kt, which
 * the phone uses the same way). Everything eusafe shows can be selected and copied, and stays so. But Ctrl+C on a
 * selection (a revealed password, a note, the 24 words) went through Compose's own clipboard: never marked as a
 * secret for a clipboard history, never cleared at the clearing time or at the lock, while the copy icon beside the
 * same text did all three. A selection cannot say whether it is a secret, so every one is taken as one: it goes
 * through the model's copy ([DesktopPlatform.copy]: the mark, the timer, cleared at lock and at quit). Each of the
 * three windows (eusafe, quick find, the panel at the tray) stands inside this; a dialog inside a window is
 * eusafe-ui's own AlertDialog, which says it again for its own layer. The X11 "primary" selection (what a middle
 * click pastes) is not written by these windows at all: Compose's desktop text never hands a selection to it.
 */
/** The family's look, in every window of eusafe's, with the one set of read fonts ([Early]). */
@Composable
private fun OwnFamily(content: @Composable () -> Unit) = androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalFontFamilyResolver provides Early.fonts) {
    com.eumeter.look.EuFamily(com.eumeter.look.euDark(), content = content)
}

@Composable
internal fun ownText(model: LockModel, content: @Composable () -> Unit) = com.eumeter.keys.ui.OwnText({ model.copy(it, sensitive = true) }, content = content)

@Composable
fun BridgeSection(bridge: Bridge, quit: () -> Unit) {
    val s = bridge.settings
    fun change(f: (BridgeSettings) -> BridgeSettings) = bridge.update(f)
    // (a door that cannot ask who connects stays shut, and says why here too: [Peer])
    val who = remember { Peer.cannot() }
    SwitchRow("Let eubrowser fill and save logins", s.enabled, enabled = who == null || s.enabled) { on -> change { if (on) it.switchedOn() else it.copy(enabled = false, putBack = false) } }
    who?.let { Hint(it) }
    if (s.enabled) {
        if (s.clients.isEmpty()) Hint("One more step: go to eubrowser. It offers to connect, and eusafe asks you once.")
        else Hint("Click a login box in eubrowser and pick the login. Signing in somewhere new offers to save it here. Logins come only while " +
            "eusafe is unlocked; with its window closed it stays ready in the tray, where its icon says whether it is locked and has Unlock, Lock now, Open and Quit. It locks by itself as set under This computer.")
        SwitchRow("Show suggestions under login boxes", s.inline) { on -> change { it.copy(inline = on) } }
        SwitchRow("Offer to save new logins", s.offerSave) { on -> change { it.copy(offerSave = on) } }
        SwitchRow("Suggest a password in new-password boxes", s.suggest,
            detail = "Made here, adjusted right at the box, and kept from the moment it is filled or copied.") { on -> change { it.copy(suggest = on) } }
        SwitchRow("Fill identities and cards", s.forms,
            detail = "In an address or card field eubrowser's list offers your identities and cards by name; one is filled only when you pick it, " +
                "a card only on an https page. eusafe asks before a card's security code goes out, and before a second card does. A new address or card is saved here only when you say so.") { on -> change { it.copy(forms = on) } }
        SwitchRow("Make and use passkeys", s.passkeys,
            detail = "Where a site offers a passkey, eubrowser offers to keep it here and to sign in with it. A passkey is made only when you say so when eusafe asks; " +
                "its key never leaves eusafe. A security key or another device can always be chosen instead.") { on -> change { it.copy(passkeys = on) } }
        s.clients.forEach { c ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(c.name + " · allowed " + com.eumeter.common.EuDate.date(c.added), modifier = Modifier.weight(1f))
                IconAction(Icons.Outlined.Delete, "Remove ${c.name}", onClick = { change { it.copy(clients = it.clients - c) } }, tint = MaterialTheme.colorScheme.error)
            }
        }
    } else {
        Hint("Off: eubrowser gets nothing from eusafe. It may ask to be connected, and eusafe then asks you.")
    }
    // (whatever is switched on: until 2026-12-25 it stood here only while the filling was)
    TextButton(onClick = quit) { Label("Quit eusafe") }
}
