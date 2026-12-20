package com.eumeter.desktop.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.eumeter.desktop.store.DesktopBell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/*
 * THE BELL in eumeter desktop's top bar, its room banner (as the phone's) and Settings › Notifications — ui-core's
 * shared bell (the phone's own), read from eumessages desktop's listener
 * (DesktopBell). Every switch is here; nothing of a notification is kept here.
 */

private val clockFmt = java.text.SimpleDateFormat("HH:mm")

private fun ago(at: Long): String {
    val m = ((System.currentTimeMillis() - at) / 60_000L).coerceAtLeast(0)
    return when {
        m < 1 -> "just now"
        m < 60 -> "$m min ago"
        m < 24 * 60 -> "${m / 60} h ago"
        else -> "${m / (24 * 60)} d ago"
    }
}

@Composable
fun DesktopTrayBell(size: Dp = 32.dp, tint: androidx.compose.ui.graphics.Color? = null) {
    val focused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    var read by remember { mutableStateOf<DesktopBell.Read?>(null) }
    var poke by remember { mutableIntStateOf(0) }
    val settings by DesktopBell.settings.collectAsState()
    LaunchedEffect(focused, poke, settings) {
        // read while the window is in front: every few seconds, cheaply
        while (true) {
            read = withContext(Dispatchers.IO) { DesktopBell.read(com.eumeter.desktop.FamilyDoor.context.onlyInBellNow) }
            if (!focused) break
            delay(4_000)
        }
    }
    val r = read
    val state = r?.state ?: com.eumeter.ui.bell.BellState(settings, false, 0L, "", emptyList())
    var open by remember { mutableStateOf(false) }
    var seenAt by remember { mutableStateOf(DesktopBell.seenAt()) }
    // red only while the bell is in use (or a room asks for it) and can't hear
    val inUse = !state.off || com.eumeter.desktop.FamilyDoor.context.onlyInBellNow
    com.eumeter.ui.bell.BellButton(
        state = state,
        seenAt = seenAt,
        inUse = inUse,
        open = open,
        onOpen = { open = true; poke++; DesktopBell.markSeen() },
        onDismiss = { open = false; seenAt = DesktopBell.seenAt() },
        onKeep = { k -> DesktopBell.setSettings(state.settings.copy(keep = k)); poke++ },
        onOrb = { on ->
            read = r?.copy(state = state.copy(settings = state.settings.copy(orb = on)))
            DesktopBell.setSettings(state.settings.copy(orb = on)); poke++
        },
        onItem = { item -> open = false; Thread { DesktopBell.open(item.id) }.start(); poke++ },
        onClear = {
            open = false
            read = r?.copy(state = state.copy(items = emptyList()))
            Thread { DesktopBell.clear() }.start()
        },
        onFix = { open = false; r?.problem?.let { p -> Thread { DesktopBell.fix(p) }.start() }; poke++ },
        ago = ::ago,
        clock = { com.eumeter.look.EuClock.phrase(clockFmt.format(java.util.Date(it))) },
        tint = tint ?: androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
        size = size,
    )
}

/** SETTINGS › NOTIFICATIONS on this computer: ui-core's shared section, told to eumessages' listener. */
@Composable
fun DesktopNotificationsSettings() {
    val now by DesktopBell.settings.collectAsState()
    val read by produceState<DesktopBell.Read?>(null, now) {
        value = withContext(Dispatchers.IO) { DesktopBell.read(com.eumeter.desktop.FamilyDoor.context.onlyInBellNow) }
    }
    val p = read?.problem
    com.eumeter.ui.bell.BellSettingsSection(
        now = now,
        onSet = { DesktopBell.setSettings(it) },
        intro = "The bell is the one quiet place for notifications you don't want popping up: from any program, of any kind. " +
            "It sits at the top only while something here is on, and stays quiet unless you ask it for a count. " +
            "What it holds stays on this computer, two weeks at most; clear it from the bell. eumessages does the listening; eumeter reads no notification itself.",
        onlyAbout = "Nothing stays on screen: every notification is closed the moment it comes and held in the bell, and the desktop's " +
            "do-not-disturb is on meanwhile (GNOME), so nothing flashes first; it is put back as it was afterwards. " +
            "Calls, alarms, transfers, urgent ones, the family's own (eumeter's alarms and reminders) and conversations set " +
            "\u201calways through\u201d in eumessages stay. When it ends, one notification says what came. " +
            "A room can ask for this during its sessions, in its own settings.",
        problem = read?.state?.problem,
        fixLabel = read?.state?.fixLabel,
        onFix = { p?.let { Thread { DesktopBell.fix(it) }.start() } },
    )
}
