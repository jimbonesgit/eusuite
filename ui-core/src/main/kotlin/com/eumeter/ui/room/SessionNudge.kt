package com.eumeter.ui.room

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * SOMETHING WAS TAPPED TO RECORD IN A ROOM WITH NO SESSION RUNNING: what the phone says there, and the computer too now.
 * THE ONE THAT ENDED IS A TAP AWAY (T88, 2027-01-01): the only way on from here was a new session, so adding to the last
 * one started another, short and holding nothing but what was added, and the last one never showed it.
 */
@Composable
fun SessionNudge(accent: Color, onLast: (() -> Unit)?, onStart: () -> Unit, modifier: Modifier = Modifier) {
    Surface(shape = MaterialTheme.shapes.large, color = accent.copy(alpha = 0.92f), tonalElevation = 4.dp, modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp)) {
            // Readable on any room colour: dark ink on a pale banner.
            val ink = if (accent.luminance() > 0.5f) Color.Black else Color.White
            Text("No session running. Start a new one to record here", style = MaterialTheme.typography.labelMedium, color = ink, modifier = Modifier.weight(1f, fill = false))
            Spacer(Modifier.width(8.dp))
            if (onLast != null) TextButton(onClick = onLast, modifier = Modifier.pointerHoverIcon(PointerIcon.Hand)) { Word("Last session", ink) }
            TextButton(onClick = onStart, modifier = Modifier.pointerHoverIcon(PointerIcon.Hand)) { Word("Start new", ink) }
        }
    }
}

@Composable
private fun Word(text: String, ink: Color) = Text(text, color = ink, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)

/** How long the nudge stays. */
const val SESSION_NUDGE_MS = 6_000L
