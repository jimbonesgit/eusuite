package com.eumeter.ui.panel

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
import com.eumeter.ui.gesture.PanelGestureEvent
import com.eumeter.ui.gesture.panelGestures
import com.eumeter.ui.trackPanelOrigin
import com.eumeter.ui.util.parseColorOrNull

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
    /** Other people's sessions running here at once (view only); shown after the person's own. */
    othersRunning : Int = 0,
) {
    val accent = parseRoomColor(bannerColorHex) ?: MaterialTheme.colorScheme.primary
    val onAccent = com.eumeter.ui.util.contrastingContentColor(accent)
    // Entering GROWS out of this door — record where the door sits on screen.
    val panelOrigin = androidx.compose.runtime.remember { com.eumeter.ui.PanelOrigin() }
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
            val sessionLine = com.eumeter.ui.room.SessionsAcross.doorLine(sessionActive, sessionPaused, othersRunning)
            if (sessionLine != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (sessionPaused || !sessionActive) onAccent.copy(alpha = 0.5f) else onAccent),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text  = sessionLine,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelSmall,
                        color = onAccent.copy(alpha = 0.8f),
                    )
                }
            }
        }
        }
    }
}

/** "#RRGGBB" → Color, null on parse failure.
 *  RoomDoorInfo now lives in com.eumeter.ui.model alongside the other
 *  shared shapes — one definition, both platforms. */
internal fun parseRoomColor(hex: String?): Color? = parseColorOrNull(hex)
