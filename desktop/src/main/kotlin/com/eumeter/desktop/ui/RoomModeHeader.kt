package com.eumeter.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.lngOrNull
import com.eumeter.desktop.model.strOrNull
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import com.eumeter.ui.util.parseColorOrNull
import org.json.JSONObject

/**
 * The in-room header, as the phone does it.
 *
 * COLOUR says where you are. A tinted band in the room's own colour tells
 * you at a glance, so the header does not have to spell it out in a
 * sentence — the previous version spent a full-width bar saying "in room:
 * X — everything on these tabs records here", which is a paragraph doing a
 * colour's job.
 *
 * It also carries the SESSION controls, which the desktop had none of: a
 * room could be entered but never used, because nothing records until a
 * session is running.
 */
@Composable
fun RoomModeHeader(
    store: DesktopStore,
    roomName: String,
    onExit: () -> Unit,
    /** The ROOM's settings — the phone's gear in this banner. */
    onGear: () -> Unit = {},
) {
    val revision by store.revision.collectAsState()
    val room = remember(revision) {
        store.rows(T.ROOMS).firstOrNull { it.optString("uid") == store.roomUid }
    }
    val session = remember(revision) { Ops.activeSession(store) }
    val accent = remember(room) {
        runCatching {
            JSONObject(room?.strOrNull("config") ?: "{}")
                .optString("bannerColorHex").takeIf { it.isNotBlank() }
        }.getOrNull()?.let { parseColorOrNull(it) }
    } ?: MaterialTheme.colorScheme.primary

    // Does this room gate recording on a session at all? Absent = yes
    // (rooms made before the default flipped); the phone reads it the
    // same way (HomeViewModel.sessionGateOk).
    val requireSession = remember(room) {
        runCatching {
            JSONObject(room?.strOrNull("config") ?: "{}").optBoolean("requireSession", true)
        }.getOrDefault(true)
    }
    val paused = session?.lngOrNull("pauseStartedAt") != null
    var confirmDiscard by remember(session?.optString("uid")) { mutableStateOf(false) }

    // A live clock while the session runs, so the elapsed time is true
    // rather than frozen at whatever it was when the screen last drew.
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(session?.optString("uid"), paused) {
        while (session != null && !paused) {
            now = System.currentTimeMillis()
            kotlinx.coroutines.delay(1_000)
        }
    }
    val clock = remember(session?.optString("uid"), now, paused) {
        val s = session ?: return@remember ""
        val started = s.optLong("startedAt")
        val pausedMs = s.optLong("pausedAccumMs") +
            (s.lngOrNull("pauseStartedAt")?.let { now - it } ?: 0L)
        val secs = ((now - started - pausedMs) / 1000).coerceAtLeast(0)
        "%d:%02d:%02d".format(secs / 3600, (secs % 3600) / 60, secs % 60)
    }

    Column(Modifier.fillMaxWidth().background(accent.copy(alpha = 0.28f))) {
        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 6.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onExit, modifier = Modifier.size(36.dp)) {
                Icon(
                    Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "Leave room",
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    roomName,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    when {
                        session == null -> "room · no session running"
                        paused -> "session paused · $clock"
                        else -> "session active · $clock"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // The ROOM's settings — the phone's gear in this banner.
            IconButton(onClick = onGear, modifier = Modifier.size(36.dp).handCursor()) {
                Icon(
                    Icons.Outlined.Settings,
                    contentDescription = "Room settings",
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (session == null) {
                FilledTonalButton(onClick = { Ops.startSession(store, store.roomUid) }) {
                    Text("Start session")
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    if (requireSession) "Nothing records until you start."
                    else "Optional here \u2014 entries link to a session only while one runs.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                TextButton(onClick = {
                    if (paused) Ops.resumeSession(store, session) else Ops.pauseSession(store, session)
                }) { Text(if (paused) "Resume" else "Pause") }
                TextButton(onClick = { Ops.endSession(store, session); onExit() }) {
                    Text("Save & end")
                }
                TextButton(onClick = { confirmDiscard = !confirmDiscard }) {
                    Text("Discard", color = MaterialTheme.colorScheme.error)
                }
            }
        }
        if (confirmDiscard && session != null) {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Throw this session away — not a data point?",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = {
                    Ops.discardSession(store, session)
                    confirmDiscard = false
                    onExit()
                }) { Text("Discard session", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}
