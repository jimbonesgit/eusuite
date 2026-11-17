package com.eumeter.ui.panel

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.ui.gesture.PanelGestureEvent
import com.eumeter.ui.gesture.panelGestures
import com.eumeter.ui.trackPanelOrigin

/**
 * The DOOR panel for a drawer or cabinet (FILING_CABINET_SPEC.md §10): tap
 * to enter its surface. The room door applied to the cabinet: a cabinet's
 * door is the vault door on its record's home; a drawer's sits on its
 * parent's surface. Drawn as a closed drawer — a handle bar over a muted
 * ground — so it never passes for a room or a metric.
 */
@Composable
fun DrawerPanelContent(
    drawerUid   : String,
    name        : String,
    /** Notes and drawers inside, when known. */
    count       : Int?,
    isCabinet   : Boolean,
    onOpenDrawer: (String) -> Unit,
    onLongPress : () -> Unit,
    modifier    : Modifier = Modifier,
) {
    // A FULL CABINET IS LIT, a little (Jim, 2026-10-26: "grey full
    // cabinets beside a glowing loose note with one letter is off"). More
    // muted than a note or a metric — a wash of the theme colour over the
    // furniture ground, not the full accent — and plain grey only when
    // there is nothing inside. Unknown count reads as full.
    val full = count == null || count > 0
    val ground = if (full) androidx.compose.ui.graphics.lerp(
        MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.primary, 0.28f,
    ) else MaterialTheme.colorScheme.surfaceVariant
    val ink = if (full) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
    val panelOrigin = androidx.compose.runtime.remember { com.eumeter.ui.PanelOrigin() }
    val altOpen = com.eumeter.ui.cabinet.LocalAltOpen.current
    val drawerToFront = LocalDrawerToFront.current
    androidx.compose.material3.Surface(
        // Squarer than every other panel: the cabinet is furniture.
        shape    = RoundedCornerShape(6.dp),
        color    = ground,
        modifier = modifier
            .fillMaxSize()
            .trackPanelOrigin(panelOrigin)
            .panelGestures(key = drawerUid to "drawer") { event ->
                when (event) {
                    is PanelGestureEvent.Tap      -> { panelOrigin.capture(); onOpenDrawer(drawerUid) }
                    // A door filed in a closed drawer: back to that drawer's front (DrawerFront).
                    is PanelGestureEvent.DoubleTap -> drawerToFront?.invoke()
                    is PanelGestureEvent.EditMode -> onLongPress()
                    is PanelGestureEvent.AltOpen  -> altOpen?.invoke(com.eumeter.ui.cabinet.AltOpenTarget.Drawer(drawerUid))
                    else                          -> Unit
                }
            },
    ) {
        Box(Modifier.fillMaxSize()) {
            // The handle.
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 8.dp)
                    .width(if (isCabinet) 34.dp else 26.dp)
                    .height(5.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(ink.copy(alpha = 0.55f)),
            )
            Column(Modifier.align(Alignment.CenterStart).padding(horizontal = 10.dp).padding(top = 6.dp)) {
                Text(
                    text     = name,
                    style    = MaterialTheme.typography.bodyMedium,
                    color    = ink,
                    // Long names show (Jim, 2026-10-25: "cabinets with long
                    // names literally never show the full name anywhere").
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text  = (if (isCabinet) "cabinet" else "drawer") + " ▸",
                    style = MaterialTheme.typography.labelSmall,
                    color = ink.copy(alpha = 0.75f),
                )
                if (count != null) {
                    Text(
                        text  = when (count) { 0 -> "empty"; 1 -> "1 item"; else -> "$count items" },
                        style = MaterialTheme.typography.labelSmall,
                        color = ink.copy(alpha = 0.6f),
                    )
                }
            }
        }
    }
}
