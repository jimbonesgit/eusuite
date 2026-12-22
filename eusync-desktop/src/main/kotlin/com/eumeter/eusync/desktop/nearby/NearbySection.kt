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
fun NearbySection() {
    val desk = Nearby.desk
    val state by desk.state.collectAsState()
    val note by desk.helperNote.collectAsState()
    val v by desk.version.collectAsState()
    val home = desk.home
    val on = remember(v) { home.on }
    val scope = rememberCoroutineScope()
    Surface(shape = EuShapes.Card, color = Surface1, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Nearby", style = MaterialTheme.typography.titleMedium)
            Text(
                "This computer and your phone, joined over Bluetooth: no account and no network. " +
                    "eusync on the phone is the other end.",
                style = MaterialTheme.typography.labelSmall, color = Muted,
            )
            EuSwitchRow("Link with your phone", on, { desk.setOn(it) })
            if (!on) return@Column

            // the phones this computer is paired with
            var phones by remember { mutableStateOf<List<Pair<String, String>>?>(emptyList()) }
            var looked by remember { mutableStateOf(false) }
            LaunchedEffect(on) {
                phones = withContext(Dispatchers.IO) { HelperWire.paired(Nearby.dataDir()) }
                looked = true
            }
            val chosen = remember(v) { home.deviceAddr }
            when {
                !looked -> Text("Looking at this computer's Bluetooth devices…", style = MaterialTheme.typography.labelSmall, color = Muted)
                phones == null -> Text(
                    "This computer can't run the Bluetooth helper (it needs python3 with its dbus and gi modules, and BlueZ).",
                    style = MaterialTheme.typography.labelSmall, color = Muted,
                )
                phones!!.isEmpty() -> Text(
                    "Pair the phone in this computer's Bluetooth settings first, then come back here.",
                    style = MaterialTheme.typography.labelSmall, color = Muted,
                )
                else -> Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((addr, name) in phones!!) FilterChip(
                        selected = addr == chosen,
                        onClick = { scope.launch(Dispatchers.IO) { if (addr == chosen) desk.choose("", "") else desk.choose(addr, name) } },
                        label = { EuLabel(name) },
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
                    if (chOn && linked && !there) " On here; the phone has it off." else ""
                EuSwitchRow(LinkFrames.label(ch), chOn, { desk.setChannel(ch, it) }, about = about)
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

/** The six digits to compare, while a first link waits for the person: shown wherever eusync opens. */
@Composable
fun NearbyPairingCard() {
    val state by Nearby.desk.state.collectAsState()
    val s = state ?: return
    val code = s.code ?: return
    Surface(shape = EuShapes.Card, color = com.eumeter.look.EuPalette.SurfaceElevated, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Pair with ${s.peer}", style = MaterialTheme.typography.titleMedium)
            Text(code, style = MaterialTheme.typography.headlineMedium)
            if (s.confirmedHere) Text("Confirmed here. Confirm the same code on the phone.", style = MaterialTheme.typography.bodySmall, color = Muted)
            else {
                Text("Does the phone show the same code?", style = MaterialTheme.typography.bodySmall, color = Muted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { Nearby.desk.confirm(true) }) { EuLabel("Same code") }
                    TextButton(onClick = { Nearby.desk.confirm(false) }) { EuLabel("Not the same") }
                }
            }
        }
    }
}
