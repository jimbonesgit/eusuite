package com.eumeter.keys.desktop

import androidx.compose.foundation.layout.Row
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
import java.util.Timer
import java.util.TimerTask
import javax.swing.JFileChooser

/**
 * eulock on the desktop. Its own files, never anyone else's:
 *
 *   ~/.config/eulock/device.json   this computer's record (0600)
 *   ~/.local/share/eulock/local/   this computer's private copy of the vault (0700)
 *
 * Quick unlock is a passphrase for this computer (PassphraseWrap). On Linux
 * any program running as you can read your files, so the passphrase protects
 * a stolen disk, not a compromised account (docs/EULOCK.md §2).
 */
class DesktopPlatform(
    private val configDir: File = xdg("XDG_CONFIG_HOME", ".config").resolve("eulock"),
    private val dataDir: File = xdg("XDG_DATA_HOME", ".local/share").resolve("eulock"),
) : LockPlatform {
    override val deviceWord = "computer"
    override val quickName = "a passphrase for this computer"
    override val quickSwitchLabel = "Unlock with a passphrase"
    override val quickRevealsPhrase = true
    override val quickNeedsSecret = true
    override val fillWhere = "eubrowser"
    override fun quickAvailable() = true

    /** eulock › Protect: sealed backups of the family's running apps (DesktopProtect). */
    override val protect: com.eumeter.keys.ui.ProtectPlatform by lazy { DesktopProtect(dataDir) }

    private val recordFile get() = File(configDir, "device.json")
    private val localDir get() = File(dataDir, "local")

    override fun loadDevice(): DeviceRecord? = DeviceRecord.parse(recordFile.takeIf { it.isFile }?.readText())

    override fun saveDevice(record: DeviceRecord) {
        privateDir(configDir)
        com.eumeter.common.SafeFile.writeText(recordFile, record.toJson(), ownerOnly = true)
    }

    override fun forgetDevice() {
        recordFile.delete()
        localDir.deleteRecursively()
    }

    override fun localFolder(): VaultFolder { privateDir(dataDir); privateDir(localDir); return FileFolder(localDir, "this computer") }

    override fun setAsideLocal() {
        if (!localDir.exists()) return
        localDir.renameTo(File(dataDir, "local-set-aside-${System.currentTimeMillis()}"))
    }

    override fun openFolder(ref: String): VaultFolder? {
        val picked = File(ref)
        if (!picked.isDirectory) return null
        return FileFolder(eulockDirFor(picked), picked.path)
    }

    override suspend fun enrolQuick(entropy: ByteArray, deviceId: String, secret: CharArray?): JSONObject? =
        secret?.let { withContext(Dispatchers.Default) { PassphraseWrap.wrap(entropy, it, deviceId) } }

    override suspend fun unlockQuick(quick: JSONObject, deviceId: String, secret: CharArray?): ByteArray? =
        secret?.let { withContext(Dispatchers.Default) { PassphraseWrap.unwrap(quick, it, deviceId) } }

    override fun dropQuick(quick: JSONObject?) {}

    /** Set by main(): the eubrowser bridge this window controls. */
    var bridge: Bridge? = null
    var quit: () -> Unit = {}

    @Composable
    override fun ExtraSettings(model: LockModel) {
        bridge?.let { BridgeSection(it, quit) }
    }

    private val clearTimer = Timer("eulock-clipboard", true)

    override fun copy(text: String, sensitive: Boolean, clearSeconds: Int) {
        val clip = Toolkit.getDefaultToolkit().systemClipboard
        clip.setContents(StringSelection(text), null)
        clearTimer.schedule(object : TimerTask() {
            override fun run() {
                runCatching {
                    val now = clip.getData(DataFlavor.stringFlavor) as? String
                    if (now == text) clip.setContents(StringSelection(""), null)
                }
            }
        }, clearSeconds * 1000L)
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

    @Composable
    override fun FileButton(text: String, onPicked: (name: String, open: () -> java.io.InputStream) -> Unit) {
        val scope = rememberCoroutineScope()
        FilledTonalButton(onClick = {
            scope.launch {
                val path = withContext(Dispatchers.IO) { pickFileNative() } ?: return@launch
                val f = File(path)
                onPicked(f.name) { f.inputStream() }
            }
        }, modifier = Modifier.fillMaxWidth()) { Label(text) }
    }

    companion object {
        fun xdg(env: String, fallback: String): File =
            System.getenv(env)?.takeIf { it.isNotBlank() }?.let(::File) ?: File(System.getProperty("user.home"), fallback)

        /** The picked folder itself when it is an eulock folder, else its eulock/ child. */
        fun eulockDirFor(picked: File): File =
            if (picked.name == Layout.DIR || File(picked, Layout.HEADER).isFile || File(picked, Layout.VAULT).isDirectory) picked
            else File(picked, Layout.DIR)

        private fun privateDir(d: File) { d.mkdirs(); ownerOnly(d, "rwx------") }

        private fun ownerOnly(f: File, perms: String) {
            runCatching { Files.setPosixFilePermissions(f.toPath(), PosixFilePermissions.fromString(perms)) }
        }
    }
}

/**
 * The desktop's own folder dialog (zenity, kdialog), Swing only as a last
 * resort — as eumeter's desktop does. It opens at [startAt] (the folder in
 * use) when that still exists, else at home.
 */
fun pickFolderNative(startAt: String = ""): String? {
    val title = "Choose the folder for your eulock vault"
    val start = File(startAt).takeIf { startAt.isNotEmpty() && it.isDirectory }?.absolutePath ?: System.getProperty("user.home") ?: "/"
    val candidates = listOf(
        listOf("zenity", "--file-selection", "--directory", "--title=$title", "--filename=$start/"),
        listOf("kdialog", "--getexistingdirectory", start),
    )
    for (cmd in candidates) {
        try {
            val p = ProcessBuilder(cmd).start()
            val out = p.inputStream.bufferedReader().readText().trim()
            val code = p.waitFor()
            if (code == 0 && out.isNotBlank()) return out
            if (code == 1) return null
        } catch (_: Exception) {
            // not installed — try the next
        }
    }
    val chooser = JFileChooser(start).apply {
        dialogTitle = title
        fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
        preferredSize = java.awt.Dimension(820, 540)
    }
    return if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) chooser.selectedFile.absolutePath else null
}

/** One export file, through the desktop's own dialog (zenity, kdialog), Swing last. */
fun pickFileNative(): String? {
    val title = "Choose the export file"
    val candidates = listOf(
        listOf("zenity", "--file-selection", "--title=$title", "--file-filter=Exports | *.1pux *.csv *.zip", "--file-filter=All files | *"),
        listOf("kdialog", "--getopenfilename", System.getProperty("user.home") ?: "/", "*.1pux *.csv *.zip"),
    )
    for (cmd in candidates) {
        try {
            val p = ProcessBuilder(cmd).start()
            val out = p.inputStream.bufferedReader().readText().trim()
            val code = p.waitFor()
            if (code == 0 && out.isNotBlank()) return out
            if (code == 1) return null
        } catch (_: Exception) {
            // not installed — try the next
        }
    }
    val chooser = JFileChooser().apply { dialogTitle = title; preferredSize = java.awt.Dimension(820, 540) }
    return if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) chooser.selectedFile.absolutePath else null
}

fun main() {
    // One eulock per person: opening it again brings the running one forward.
    if (Bridge.showRunning()) return
    com.eumeter.look.EuTones.save = com.eumeter.desk.TonesPref.bind("eulock") { com.eumeter.look.EuTide.enabled = it }
    application {
        val scope = rememberCoroutineScope()
        var visible by remember { mutableStateOf(true) }
        var raised by remember { mutableStateOf(0) }
        val platform = remember { DesktopPlatform() }
        val model = remember { LockModel(platform, scope).also { it.start() } }
        // eulock's family socket (eu-desk): hello / status / show, nothing
        // of the vault — eubrowser's filling keeps its own paired bridge.
        remember {
            com.eumeter.desk.FamilySocket("eulock") { op, _ ->
                if (op == "show") { visible = true; raised++; com.eumeter.desk.FamilySocket.ok() } else null
            }.start()
        }
        val bridge = remember {
            Bridge(model, DesktopPlatform.xdg("XDG_CONFIG_HOME", ".config").resolve("eulock"), Bridge.defaultSocket(),
                raise = { visible = true; raised++ }).also { b ->
                runCatching { b.start() }
                platform.bridge = b
                platform.quit = { model.closeNow(); b.stop(); exitApplication() }
            }
        }
        Window(
            // While eubrowser may fill from eulock, closing the window locks and
            // hides it (eulock keeps answering "unlock first"); otherwise it quits.
            onCloseRequest = {
                if (bridge.settings.enabled) { model.lock(); visible = false }
                else { model.closeNow(); bridge.stop(); exitApplication() }
            },
            visible = visible,
            title = "eulock",
            icon = painterResource("eulock-icon.png"),
            state = rememberWindowState(size = DpSize(560.dp, 760.dp)),
        ) {
            LaunchedEffect(raised) { if (raised > 0) { window.isMinimized = false; window.toFront(); window.requestFocus() } }
            EulockApp(model)
        }
    }
}

@Composable
fun BridgeSection(bridge: Bridge, quit: () -> Unit) {
    var s by remember { mutableStateOf(bridge.settings) }
    fun change(f: (BridgeSettings) -> BridgeSettings) { bridge.update(f); s = bridge.settings }
    Section("Filling in eubrowser")
    SwitchRow("Let eubrowser fill and save logins", s.enabled) { on -> change { it.copy(enabled = on) } }
    if (s.enabled) {
        Hint("In eubrowser, switch on \"Fill logins from eulock\" (app menu › eubrowser options). Then: the eulock button " +
            "or Ctrl+\\ fills the page you're on, and signing in somewhere new offers to save it here. Logins come only while " +
            "eulock is unlocked; closing this window locks it and keeps it ready in the background.")
        SwitchRow("Show suggestions under login boxes", s.inline) { on -> change { it.copy(inline = on) } }
        SwitchRow("Offer to save new logins", s.offerSave) { on -> change { it.copy(offerSave = on) } }
        if (s.clients.isEmpty()) Hint("No browser allowed yet. eubrowser asks the first time it connects.")
        s.clients.forEach { c ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(c.name + " · allowed " + java.text.DateFormat.getDateInstance().format(java.util.Date(c.added)), modifier = Modifier.weight(1f))
                IconAction(Icons.Outlined.Delete, "Remove ${c.name}", onClick = { change { it.copy(clients = it.clients - c) } }, tint = MaterialTheme.colorScheme.error)
            }
        }
        TextButton(onClick = quit) { Label("Quit eulock") }
    } else {
        Hint("Off. eubrowser can't reach eulock at all.")
    }
}
