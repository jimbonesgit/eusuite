package com.eumeter.app.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Per-kind capture scoping for a room — the ONE selector, used by room
 * settings and the create-room form alike. The choice, per kind:
 *
 *  - SUPER-ROOM (default): the capture goes ONLY to your main data, exactly
 *    as if taken anywhere else. Nothing lands in the room. Period.
 *  - IN ROOM: kept only in the room — its record and its folder. Sessions
 *    are optional; a free-mode room keeps captures all the same.
 *  - BOTH: room-kept AND in your main streams — a note can belong to the
 *    sitting it was written in and still browse with every loose note.
 *
 * At least one place, always. Every capture kind decides independently.
 */
val CAPTURE_KINDS = listOf(
    "pulses" to "Pulses",
    "words"  to "Words",
    "notes"  to "Quick notes",
    "hues"   to "Hues",
    "audio"  to "Audio",
)

@Composable
fun CaptureScopeSelector(
    scopes  : Map<String, String>,
    onChange: (kind: String, scope: String) -> Unit,
) {
    Column {
        Text(
            text  = "Captures taken in this room",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text  = "Each kind decides for itself. Super-room: only your main data — " +
                "nothing lands in the room. In room: kept only here, session or not. " +
                "Both: here and in your main streams. At least one place, always.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
        )
        CAPTURE_KINDS.forEach { (kind, kindLabel) ->
            Row(
                modifier          = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text     = kindLabel,
                    style    = MaterialTheme.typography.bodySmall,
                    color    = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                listOf("general" to "Super-room", "room" to "In room", "both" to "Both")
                    .forEach { (value, chipLabel) ->
                        FilterChip(
                            selected = (scopes[kind] ?: "general") == value,
                            onClick  = { onChange(kind, value) },
                            label    = { Text(chipLabel, style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.padding(start = 4.dp),
                        )
                    }
            }
        }
    }
}
