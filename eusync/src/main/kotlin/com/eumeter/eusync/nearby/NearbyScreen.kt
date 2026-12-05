package com.eumeter.eusync.nearby

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eumeter.common.LinkFrames
import com.eumeter.eusync.EuColors
import com.eumeter.eusync.Hint
import com.eumeter.eusync.SectionCard
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSwitchRow
import com.eumeter.look.EuTopBar

/**
 * NEARBY: this phone and the person's computer, joined over Bluetooth with no
 * network and no account (docs/DEVICE_LINK.md). One switch for the link, the
 * computer chosen from those already paired, a code to compare the first
 * time, then each thing the link may carry with its own switch, every one off
 * until turned on (and it carries only once the computer has it on too).
 */
@Composable
fun NearbyScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val v by NearbyLink.version.collectAsState()
    val st by NearbyLink.state.collectAsState()
    val home = remember { NearbyLink.home(ctx) }
    val on = remember(v) { home.on }
    var allowed by remember { mutableStateOf(NearbyLink.allowed(ctx)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { got ->
        allowed = NearbyLink.allowed(ctx)
        if (allowed) NearbyLink.setOn(ctx, true)
    }
    LaunchedEffect(Unit) { if (home.on) { NearbyService.start(ctx); NearbyLink.poke(ctx, force = true) } }

    Column(Modifier.fillMaxSize().background(EuColors.BackgroundDeep).safeDrawingPadding()) {
        EuTopBar("Nearby", onBack = onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionCard {
                EuSwitchRow(
                    "Link with your computer", on,
                    { want ->
                        if (!want) NearbyLink.setOn(ctx, false)
                        else {
                            val granted = { p: String -> androidx.core.content.ContextCompat.checkSelfPermission(ctx, p) == android.content.pm.PackageManager.PERMISSION_GRANTED }
                            val need = buildList {
                                if (Build.VERSION.SDK_INT >= 31 && !granted(Manifest.permission.BLUETOOTH_CONNECT)) add(Manifest.permission.BLUETOOTH_CONNECT)
                                if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)) add(Manifest.permission.POST_NOTIFICATIONS)
                            }
                            if (need.isEmpty()) NearbyLink.setOn(ctx, true) else ask.launch(need.toTypedArray())
                        }
                    },
                    about = "Over Bluetooth, between this phone and a computer you paired it with. No network, no account. " +
                        "eusync on the computer needs Nearby on too.",
                )
                if (on && !allowed) Hint("Android has not allowed eusync to use nearby devices. It can be allowed in the phone's Settings › Apps › eusync › Permissions.")
            }

            if (on) {
                val computers = remember(v, allowed) { NearbyLink.paired(ctx) }
                SectionCard {
                    Text("Computer", style = MaterialTheme.typography.titleMedium)
                    if (computers.isEmpty()) Hint("Pair this phone with the computer in the phone's Bluetooth settings first; it then shows here.")
                    else Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for ((addr, name) in computers) FilterChip(
                            selected = addr == home.deviceAddr,
                            onClick = { NearbyLink.choose(ctx, if (addr == home.deviceAddr) "" else addr, name) },
                            label = { EuLabel(name) },
                        )
                    }
                    val line = remember(v, st) { NearbyLink.line(ctx) }
                    if (line.isNotBlank()) SelectionContainer { Text(line, style = MaterialTheme.typography.bodySmall, color = EuColors.OnSurfaceMuted) }
                    st?.sending?.takeIf { it.isNotBlank() }?.let { Hint(it) }
                    st?.receiving?.takeIf { it.isNotBlank() }?.let { Hint(it) }
                    st?.waitingFiles?.takeIf { it > 0 }?.let { Hint(if (it == 1) "1 file waiting to go." else "$it files waiting to go.") }
                }

                val code = st?.code
                if (code != null) SectionCard {
                    Text("Pairing with ${NearbyLink.peer(ctx)}", style = MaterialTheme.typography.titleMedium)
                    Hint("The first time, both screens show a code. If the computer shows the same one, they are your two devices and nobody is in between.")
                    SelectionContainer { Text(code, style = MaterialTheme.typography.headlineLarge.copy(fontSize = 40.sp, letterSpacing = 4.sp), color = EuColors.OnSurfaceWarm) }
                    if (st?.confirmedHere == true) Hint("Confirmed here. Confirm it on the computer too.")
                    else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { NearbyLink.confirm(ctx, true) }) { EuLabel("Same code on the computer") }
                        TextButton(onClick = { NearbyLink.confirm(ctx, false) }) { EuLabel("Not the same") }
                    }
                }

                SectionCard {
                    Text("What the link carries", style = MaterialTheme.typography.titleMedium)
                    Hint("Each starts off. It carries once it is on here and on the computer.")
                    for (ch in LinkFrames.CHANNELS) {
                        val chOn = remember(v) { home.channelOn(ch) }
                        val there = st?.linked == true && ch in st!!.theirChs
                        val about = LinkFrames.about(ch, phone = true) + when {
                            !chOn -> ""
                            st?.phase == com.eumeter.common.LinkSession.Phase.LINKED && !there -> " Off on the computer."
                            else -> ""
                        }
                        EuSwitchRow(LinkFrames.label(ch), chOn, { NearbyLink.setChannel(ctx, ch, it) }, about = about)
                    }
                    Hint("Unlocking eusafe and syncing with no server come later: they wait for eusafe's proof that both devices are yours.")
                }

                if (home.peerPub != null) SectionCard {
                    Hint("This phone keeps ${NearbyLink.peer(ctx)}'s key: everything on the link is sealed with keys only these two devices can make, on top of Bluetooth's own encryption.")
                    TextButton(onClick = { NearbyLink.forgetKey(ctx) }) { EuLabel("Forget ${NearbyLink.peer(ctx)}'s key") }
                }
            }
        }
    }
}
