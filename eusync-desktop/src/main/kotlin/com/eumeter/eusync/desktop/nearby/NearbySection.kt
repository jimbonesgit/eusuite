package com.eumeter.eusync.desktop.nearby

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.eumeter.common.LinkFrames
import com.eumeter.look.EuLabel
import com.eumeter.look.EuShapes
import com.eumeter.look.EuSwitchRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Surface1 = com.eumeter.look.EuPalette.SurfaceDark
private val Muted = com.eumeter.look.EuPalette.OnSurfaceMuted

/** What the tray, the settings and the CLI share: sending to the phone. */
object NearbyActions {
    /** Sends the clipboard; a quiet notification only when it didn't go. */
    fun sendClipboard() {
        Thread({
            Nearby.desk.sendClipboard()?.let { Nearby.RealPorts.notify("Not sent to the phone", it, null) }
        }, "eusync-nearby-clip").apply { isDaemon = true }.start()
    }

    /** A file chooser (several at once), then the files go one after another. */
    fun chooseAndSendFiles() {
        javax.swing.SwingUtilities.invokeLater {
            val chooser = javax.swing.JFileChooser(System.getProperty("user.home")).apply {
                isMultiSelectionEnabled = true
                dialogTitle = "Send to ${Nearby.desk.home.deviceName.ifBlank { "the phone" }}"
            }
            if (chooser.showDialog(null, "Send") != javax.swing.JFileChooser.APPROVE_OPTION) return@invokeLater
            val paths = chooser.selectedFiles.map { it.absolutePath }
            Thread({
                Nearby.desk.sendFiles(paths)?.let { Nearby.RealPorts.notify("Not sent to the phone", it, null) }
            }, "eusync-nearby-files").apply { isDaemon = true }.start()
        }
    }
}

/**
 * Settings › Nearby: the link between this computer and the person's phone
 * (docs/DEVICE_LINK.md). One switch for the link, the phone chosen from those
 * already paired, each channel's switch (every one off until turned on, and
 * carrying only when on at both ends), and plain lines saying where it stands.
 * Needs no account.
 */
@Composable
fun NearbySection(
    desk: NearbyDesk = Nearby.desk,
    /** The devices this computer is paired with; null = the helper could not be run. */
    paired: () -> List<Pair<String, String>>? = { HelperWire.paired(Nearby.dataDir()) },
    /** Opens the desktop's own Bluetooth settings; null where this computer has none we know how to open. */
    bluetoothSettings: (() -> Unit)? = remember { if (com.eumeter.desk.BluetoothSettings.command() != null) ({ com.eumeter.desk.BluetoothSettings.open(); Unit }) else null },
) {
    val state by desk.state.collectAsState()
    val note by desk.helperNote.collectAsState()
    val v by desk.version.collectAsState()
    val home = desk.home
    val on = remember(v) { home.on }
    val scope = rememberCoroutineScope()
    Surface(shape = EuShapes.Card, color = Surface1, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // no heading of its own: the page's bar (Settings) or the fold's label (the welcome page) already says Nearby
            Text(
                "This computer and your phone, joined over Bluetooth: no account and no network. " +
                    "eusync on the phone is the other end.",
                style = MaterialTheme.typography.labelSmall, color = Muted,
            )
            com.eumeter.look.EuSettingAnchor("Link with your phone") { EuSwitchRow("Link with your phone", on, { desk.setOn(it) }) }
            if (!on) return@Column

            // the phones this computer is paired with
            var phones by remember { mutableStateOf<List<Pair<String, String>>?>(emptyList()) }
            var looked by remember { mutableStateOf(false) }
            var look by remember { mutableStateOf(0) }
            LaunchedEffect(on, look) {
                phones = withContext(Dispatchers.IO) { paired() }
                looked = true
            }
            val chosen = remember(v) { home.deviceAddr }
            when {
                !looked -> Text("Looking at this computer's Bluetooth devices…", style = MaterialTheme.typography.labelSmall, color = Muted)
                phones == null -> Text(
                    "This computer can't run the Bluetooth helper (it needs python3 with its dbus and gi modules, and BlueZ).",
                    style = MaterialTheme.typography.labelSmall, color = Muted,
                )
                phones!!.isEmpty() -> {
                    // nothing to choose from yet: say what comes first, and lead there
                    Text(
                        "No device is paired with this computer yet. Pair your phone in this computer's Bluetooth settings first " +
                            "(the phone's Bluetooth settings open, so it can be found), then press Look again.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (bluetoothSettings != null) FilledTonalButton(onClick = bluetoothSettings) { EuLabel("Open Bluetooth settings") }
                        TextButton(onClick = { looked = false; look++ }) { EuLabel("Look again") }
                    }
                }
                else -> Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((addr, name) in phones!!) FilterChip(
                        selected = addr == chosen,
                        onClick = { scope.launch(Dispatchers.IO) { if (addr == chosen) desk.choose("", "") else desk.choose(addr, name) } },
                        label = { EuLabel(name) },
                    )
                }
            }

            // THE PHONE'S SOUND: pairing in the system's Bluetooth settings also made this computer the phone's speaker
            // and hands-free set (Jim, 2026-12-23: "audio went from phone to comp, even for like a phone call")
            if (chosen.isNotBlank()) {
                val audio = remember(v) { home.phoneAudio }
                val phone = home.deviceName.ifBlank { "the phone" }
                com.eumeter.look.EuSettingAnchor(PHONE_AUDIO_LABEL) {
                    EuSwitchRow(
                        PHONE_AUDIO_LABEL, audio, { desk.setPhoneAudio(it) },
                        about = phoneAudioAbout(audio, phone),
                    )
                }
            }

            val line = remember(state, note, v) { desk.line() }
            if (line.isNotBlank()) SelectionContainer { Text(line, style = MaterialTheme.typography.bodySmall) }
            state?.let { s ->
                listOf(s.sending, s.receiving).filter { it.isNotBlank() }.forEach {
                    SelectionContainer { Text(it, style = MaterialTheme.typography.labelSmall, color = Muted) }
                }
                if (s.waitingFiles > 0 && s.sending.isBlank()) Text(
                    "${s.waitingFiles} file${if (s.waitingFiles == 1) "" else "s"} waiting to go.",
                    style = MaterialTheme.typography.labelSmall, color = Muted,
                )
            }

            for (ch in LinkFrames.CHANNELS) {
                val chOn = remember(v) { home.channelOn(ch) }
                val there = state?.theirChs?.contains(ch) == true
                val linked = state?.phase == com.eumeter.common.LinkSession.Phase.LINKED
                val about = LinkFrames.about(ch, phone = false) +
                    if (chOn && linked && !there) "\nOn here, off on the phone: it carries once it is on there too." else ""
                com.eumeter.look.EuSettingAnchor(LinkFrames.label(ch)) { EuSwitchRow(LinkFrames.label(ch), chOn, { desk.setChannel(ch, it) }, about = about) }
            }

            if (state?.linked == true) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (LinkFrames.CLIP in state!!.chs) FilledTonalButton(onClick = { NearbyActions.sendClipboard() }) { EuLabel("Send clipboard") }
                if (LinkFrames.FILE in state!!.chs) FilledTonalButton(onClick = { NearbyActions.chooseAndSendFiles() }) { EuLabel("Send a file…") }
            }

            val keyed = remember(v, state) { home.peerPub != null }
            Text(
                "Everything sent is sealed with a key the two devices agreed when you confirmed the same code on both, " +
                    "on top of Bluetooth's own pairing.",
                style = MaterialTheme.typography.labelSmall, color = Muted,
            )
            if (keyed) TextButton(onClick = { scope.launch(Dispatchers.IO) { desk.forget() } }) {
                EuLabel("Forget ${home.peerName.ifBlank { "the phone" }}'s key")
            }
        }
    }
}

const val PHONE_AUDIO_LABEL = "Play the phone's sound and calls through this computer"

/** What the sound switch does, said at it: what happens in each state, to which device only, and where it is switched off for good. */
fun phoneAudioAbout(on: Boolean, phone: String): String =
    (if (on) "On: eusync leaves it to $phone. Paired with this computer, a phone may send its music and its calls here, and this computer plays them."
    else "Off: a phone paired with a computer may send its music and its calls to it. While eusync runs with Nearby on, " +
        "this computer closes those two connections of $phone whenever they open, so its sound stays on the phone. " +
        "A moment of sound may reach this computer first.") +
        "\nOnly $phone, never headphones or speakers, and nothing in this computer's sound settings is changed." +
        "\nFor good, also while eusync is closed: on the phone, Settings › Connections › Bluetooth › the gear beside this computer's name › Calls and Audio off."

/** Settings › Nearby, whole: the codes of a first link first (this is the page the person chose the phone on), then the link. */
@Composable
fun NearbySettingsPage(
    desk: NearbyDesk = Nearby.desk,
    paired: () -> List<Pair<String, String>>? = { HelperWire.paired(Nearby.dataDir()) },
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        NearbyPairingCard(desk)
        NearbySection(desk, paired)
    }
}

/** The cards on screen now, in the order they came: only the first draws, so a page can never show the codes twice. */
private val pairingCards = androidx.compose.runtime.mutableStateListOf<Any>()

/**
 * The six digits to compare, while a first link waits for the person: on eusync's first page, the welcome page and
 * Settings › Nearby (Jim, 2026-12-23: he sat in Settings › Nearby, the codes were only on the first page, and he never
 * saw them). Nothing when no code waits; never twice at once.
 */
@Composable
fun NearbyPairingCard(desk: NearbyDesk = Nearby.desk) {
    val me = remember { Any() }
    androidx.compose.runtime.DisposableEffect(me) { pairingCards += me; onDispose { pairingCards -= me } }
    if (pairingCards.firstOrNull() !== me) return
    val state by desk.state.collectAsState()
    val s = state ?: return
    val code = s.code ?: return
    Surface(shape = EuShapes.Card, color = com.eumeter.look.EuPalette.SurfaceElevated, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Pair with ${s.peer}", style = MaterialTheme.typography.titleMedium)
            SelectionContainer { Text(code, style = MaterialTheme.typography.headlineMedium) }
            if (s.confirmedHere) Text("Confirmed here. Confirm the same code on the phone.", style = MaterialTheme.typography.bodySmall, color = Muted)
            else {
                Text("Does the phone show the same code?", style = MaterialTheme.typography.bodySmall, color = Muted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { desk.confirm(true) }) { EuLabel("Same code") }
                    TextButton(onClick = { desk.confirm(false) }) { EuLabel("Not the same") }
                }
            }
        }
    }
}
