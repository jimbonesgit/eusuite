package com.eumeter.desktop.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.strOrNull
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.SessionsHere
import com.eumeter.ui.util.parseColorOrNull
import org.json.JSONObject

/** One window's word between a tile pressed with no session running, the nudge that answers, and the banner that starts one. */
class SessionGate {
    /** The room a tile was pressed in, and when. */
    var asked by mutableStateOf<Pair<DesktopStore, Long>?>(null)
        private set
    /** "Start new" on the nudge: the banner's own Start, its survey included. */
    var start by mutableStateOf<DesktopStore?>(null)

    fun nudge(room: DesktopStore) { asked = room to System.nanoTime() }
    fun done() { asked = null }
}

val LocalSessionGate = staticCompositionLocalOf<SessionGate?> { null }

/** The phone's nudge over the room's page (ui-core SessionNudge). */
@Composable
fun SessionNudgeHere(gate: SessionGate, room: DesktopStore, onLast: (sessionUid: String) -> Unit, modifier: Modifier = Modifier) {
    val asked = gate.asked?.takeIf { it.first === room } ?: return
    LaunchedEffect(asked) { kotlinx.coroutines.delay(com.eumeter.ui.room.SESSION_NUDGE_MS); gate.done() }
    val last = remember(asked) { SessionsHere.lastEnded(room)?.strOrNull("uid") }
    val accent = remember(asked) { runCatching { JSONObject(room.row(T.ROOMS, room.roomUid)?.strOrNull("config") ?: "{}").optString("bannerColorHex").let { parseColorOrNull(it) } }.getOrNull() }
    com.eumeter.ui.room.SessionNudge(
        accent ?: MaterialTheme.colorScheme.primary,
        onLast = last?.let { uid -> { gate.done(); onLast(uid) } },
        onStart = { gate.done(); gate.start = room },
        modifier = modifier,
    )
}
