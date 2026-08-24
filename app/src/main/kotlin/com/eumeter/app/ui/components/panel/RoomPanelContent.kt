package com.eumeter.app.ui.components.panel

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.app.ui.gesture.PanelGestureEvent
import com.eumeter.app.ui.gesture.panelGestures
import com.eumeter.app.ui.trackPanelOrigin

/**
 * The DOOR panel for a room: tap to enter. Shows the room name, a "room"
 * kind label, and a pulsing-free but unmistakable dot + "session active/
 * paused" line whenever a session is running so an open session is never
 * forgotten from the main grid.
 */
@Composable
fun RoomPanelContent(
    roomId        : Long,
    roomName      : String,
    bannerColorHex: String?,
    sessionActive : Boolean,
    sessionPaused : Boolean,
    onOpenRoom    : (Long) -> Unit,
    onLongPress   : () -> Unit,
    /** Double-tap: straight to the room's data space in the log. */
    onViewRoomData: (Long) -> Unit = {},
    modifier      : Modifier = Modifier,
) {
    val accent = parseRoomColor(bannerColorHex) ?: MaterialTheme.colorScheme.primary
    val onAccent = com.eumeter.app.ui.util.contrastingContentColor(accent)
    // Entering GROWS out of this door — record where the door sits on screen.
    val panelOrigin = androidx.compose.runtime.remember { com.eumeter.app.ui.PanelOrigin() }
    // The door IS the room: full room colour, so doors read instantly on the
    // grid and match the banner you'll walk into.
    androidx.compose.material3.Surface(
        shape    = MaterialTheme.shapes.medium,
        color    = accent,
        modifier = modifier
            .fillMaxSize()
            .trackPanelOrigin(panelOrigin)
            .panelGestures(key = roomId to "room") { event ->
                when (event) {
                    is PanelGestureEvent.Tap       -> { panelOrigin.capture(); onOpenRoom(roomId) }
                    is PanelGestureEvent.DoubleTap -> onViewRoomData(roomId)
                    is PanelGestureEvent.EditMode  -> onLongPress()
                    else                           -> Unit
                }
            },
    ) {
        Box(Modifier.fillMaxSize()) {
        Column(Modifier.align(Alignment.CenterStart).padding(horizontal = 10.dp)) {
            Text(
                text     = roomName,
                style    = MaterialTheme.typography.bodyMedium,
                color    = onAccent,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text  = "room ▸",
                style = MaterialTheme.typography.labelSmall,
                color = onAccent.copy(alpha = 0.75f),
            )
            if (sessionActive) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (sessionPaused) onAccent.copy(alpha = 0.5f) else onAccent),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text  = if (sessionPaused) "session paused" else "session active",
                        style = MaterialTheme.typography.labelSmall,
                        color = onAccent.copy(alpha = 0.8f),
                    )
                }
            }
        }
        }
    }
}

/** Door-panel display info resolved by the home screen. */
data class RoomDoorInfo(
    val name: String,
    val bannerColorHex: String?,
    val sessionActive: Boolean,
    val sessionPaused: Boolean,
)

/** "#RRGGBB" → Color, null on parse failure. */
internal fun parseRoomColor(hex: String?): Color? =
    hex?.let { runCatching { Color(android.graphics.Color.parseColor(it)) }.getOrNull() }
