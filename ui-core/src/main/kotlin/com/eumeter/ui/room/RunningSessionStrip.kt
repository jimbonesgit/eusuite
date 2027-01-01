package com.eumeter.ui.room

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.unit.dp

/** A session keeps running while you are back on the main home: a slim line in its room's colour, so none is forgotten. */
@Composable
fun RunningSessionStrip(roomName: String, paused: Boolean, where: String?, accent: Color, press: String, onOpen: () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.small, color = accent.copy(alpha = 0.15f),
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp).pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onOpen),
    ) {
        Text(
            text = roomName + (if (paused) "  ·  session paused" else "  ·  session active") + (where?.let { " $it" } ?: "") + "  ·  $press to return",
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}
