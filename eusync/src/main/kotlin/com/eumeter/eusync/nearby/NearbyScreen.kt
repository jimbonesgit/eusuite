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
import androidx.compose.runtime.DisposableEffect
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
import androidx.lifecycle.repeatOnLifecycle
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
    Column(Modifier.fillMaxSize().background(EuColors.BackgroundDeep).safeDrawingPadding()) {
        EuTopBar("Nearby", onBack = onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) { NearbyBody() }
    }
}

/**
 * The Nearby page's cards, under whatever bar and scroll hold them: [NearbyScreen] (the welcome page's line, a
 * notification) and Settings › Nearby, which draws them straight on its own page (Jim, 2026-12-23: the group "Nearby"
 * used to hold one row "Nearby" under a heading "Nearby", which led here).
 */
@Composable
fun NearbyBody() {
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
    LaunchedEffect(Unit) { if (home.on) NearbyLink.begin(ctx) }
    // out of range nothing of Nearby runs, so while the page is looked at it asks for itself: its line is the true state
    val life = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(life) {
        life.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            while (true) { kotlinx.coroutines.delay(15_000); if (home.on && NearbyLink.state.value?.linked != true) NearbyLink.poke(ctx) }
        }
    }
    // while these cards are on screen the codes of a first link are too: nothing has to bring a page forward
    DisposableEffect(Unit) { NearbyLink.bodyShown.incrementAndGet(); onDispose { NearbyLink.bodyShown.decrementAndGet() } }
    // back from the phone's Bluetooth settings: the list of computers is read again
    var resumes by remember { mutableStateOf(0) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { resumes++; allowed = NearbyLink.allowed(ctx); onPauseOrDispose { } }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // the codes of a first link, first of all: they wait on the person
        val code = st?.code
        if (on && code != null) SectionCard {
            Text("Pairing with ${NearbyLink.peer(ctx)}", style = MaterialTheme.typography.titleMedium)
            Hint("The first time, both screens show a code. If the computer shows the same one, they are your two devices and nobody is in between.")
            SelectionContainer { Text(code, style = MaterialTheme.typography.headlineLarge.copy(fontSize = 40.sp, letterSpacing = 4.sp), color = EuColors.OnSurfaceWarm) }
            if (st?.confirmedHere == true) Hint("Confirmed here. Confirm it on the computer too: eusync there shows the same code, on its first page and in Settings › Nearby.")
            else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { NearbyLink.confirm(ctx, true) }) { EuLabel("Same code on the computer") }
                TextButton(onClick = { NearbyLink.confirm(ctx, false) }) { EuLabel("Not the same") }
            }
        }

        SectionCard {
            com.eumeter.look.EuSettingAnchor("Link with your computer") { EuSwitchRow(
                "Link with your computer", on,
                { want ->
                    if (!want) NearbyLink.setOn(ctx, false)
                    else {
                        val granted = { p: String -> androidx.core.content.ContextCompat.checkSelfPermission(ctx, p) == android.content.pm.PackageManager.PERMISSION_GRANTED }
                        val need = buildList {
                            if (Build.VERSION.SDK_INT >= 31 && !granted(Manifest.permission.BLUETOOTH_CONNECT)) add(Manifest.permission.BLUETOOTH_CONNECT)
                            if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)) add(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        if (need.isEmpty()) { allowed = NearbyLink.allowed(ctx); NearbyLink.setOn(ctx, true) } else ask.launch(need.toTypedArray())
                    }
                },
                about = "Over Bluetooth, between this phone and a computer you paired it with. No network, no account. " +
                    "eusync on the computer needs Nearby on too.",
            ) }
            if (on && !allowed) Hint("Android has not allowed eusync to use nearby devices. It can be allowed in the phone's Settings › Apps › eusync › Permissions.")
        }

        if (on) {
            val computers = remember(v, allowed, resumes) { NearbyLink.paired(ctx) }
            SectionCard {
                Text("Computer", style = MaterialTheme.typography.titleMedium)
                if (computers.isEmpty()) {
                    // nothing to choose from yet: say what comes first, and lead there (not allowed to look: the card above says so)
                    if (allowed) Text(
                        "No device is paired with this phone yet. Pair the two in the phone's Bluetooth settings first " +
                            "(the computer's Bluetooth settings open, so it can be found). Back here, the computer then shows to choose.",
                        style = MaterialTheme.typography.bodySmall, color = EuColors.OnSurfaceWarm,
                    )
                    if (allowed) FilledTonalButton(onClick = {
                        runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    }) { EuLabel("Open Bluetooth settings") }
                } else Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((addr, name) in computers) FilterChip(
                        selected = addr == home.deviceAddr,
                        onClick = { NearbyLink.choose(ctx, if (addr == home.deviceAddr) "" else addr, name) },
                        label = { EuLabel(name) },
                    )
                }
                val line = remember(v, st) { NearbyLink.line(ctx) }
                // with nothing to choose from, "choose" is not said
                if (line.isNotBlank() && !(computers.isEmpty() && home.deviceAddr.isBlank())) SelectionContainer { Text(line, style = MaterialTheme.typography.bodySmall, color = EuColors.OnSurfaceMuted) }
                st?.sending?.takeIf { it.isNotBlank() }?.let { Hint(it) }
                st?.receiving?.takeIf { it.isNotBlank() }?.let { Hint(it) }
                st?.waitingFiles?.takeIf { it > 0 }?.let { Hint(if (it == 1) "1 file waiting to go." else "$it files waiting to go.") }
            }

            // the notice Android wants while the two are linked: how it is switched off, in Android's own settings
            if (home.deviceAddr.isNotBlank()) SectionCard {
                val off = remember(resumes, st?.linked) { NearbyLink.noticeOff(ctx) }
                Text("The notice while linked", style = MaterialTheme.typography.titleMedium)
                SelectionContainer { Text(NearbyNotice.words(off) + " " + NearbyNotice.STAYS, style = MaterialTheme.typography.bodySmall, color = EuColors.OnSurfaceWarm) }
                TextButton(onClick = { openNoticeSetting(ctx) }) { EuLabel(if (off) "Open its setting" else "Switch it off in Android's settings") }
            }

            // THE PHONE'S SOUND: pairing the two in Bluetooth settings also lets Android use the computer as a speaker and
            // for calls (Jim, 2026-12-23: "audio went from phone to comp, even for like a phone call"). An app cannot
            // change that on the phone, so it is said here, with the way to the place where it is switched off.
            if (home.deviceAddr.isNotBlank()) SectionCard {
                Text("This phone's sound and calls", style = MaterialTheme.typography.titleMedium)
                SelectionContainer { Text(
                    "Paired with a computer, a phone may send its music and its calls to it. Nearby needs neither. " +
                        "eusync on ${NearbyLink.peer(ctx)} closes those two connections while it runs with Nearby on, unless you switch " +
                        "\u201cPlay the phone's sound and calls through this computer\u201d on there.\n" +
                        "To switch them off here for good: Bluetooth settings › the gear beside ${NearbyLink.peer(ctx)} › Calls and Audio off " +
                        "(some phones call them Phone calls and Media audio). Headphones are not touched by any of this.",
                    style = MaterialTheme.typography.bodySmall, color = EuColors.OnSurfaceWarm,
                ) }
                TextButton(onClick = {
                    runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }) { EuLabel("Open Bluetooth settings") }
            }

            SectionCard {
                Text("What the link carries", style = MaterialTheme.typography.titleMedium)
                Hint("Each starts off. It carries once it is on here and on the computer. Under each: how you use it.")
                for (ch in LinkFrames.CHANNELS) {
                    val chOn = remember(v) { home.channelOn(ch) }
                    val there = st?.linked == true && ch in st!!.theirChs
                    val about = LinkFrames.about(ch, phone = true) + when {
                        !chOn -> ""
                        st?.phase == com.eumeter.common.LinkSession.Phase.LINKED && !there -> "\nOn here, off on the computer: it carries once it is on there too."
                        else -> ""
                    }
                    com.eumeter.look.EuSettingAnchor(LinkFrames.label(ch)) { EuSwitchRow(LinkFrames.label(ch), chOn, { NearbyLink.setChannel(ctx, ch, it) }, about = about) }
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

/** Android's own page for the standing notice: the button's press, and nothing else, opens it. */
private fun openNoticeSetting(c: android.content.Context) {
    NearbyLink.channels(c)    // there to be opened, even before the first link
    for (p in NearbyNotice.pages(c.packageName)) {
        val i = android.content.Intent(p.action).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        p.extras.forEach { (k, v) -> i.putExtra(k, v) }
        if (runCatching { c.startActivity(i) }.isSuccess) return
    }
}
