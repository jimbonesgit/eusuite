package com.eumeter.app.ui.components

import com.eumeter.ui.files.EuLabel
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Per-kind capture scoping for a room — the ONE selector, used by room
 * settings and the create-room form alike. The choice, per kind:
 *
 *  - PERSONAL RECORD (default): the capture goes ONLY to your personal
 *    record, exactly as if taken anywhere else. Nothing lands in the room.
 *  - IN ROOM: kept only in the room — its record and its folder. Sessions
 *    are optional; a free-mode room keeps captures all the same.
 *  - BOTH: room-kept AND in your personal record — a note can belong to
 *    the sitting it was written in and still browse with every loose note.
 *
 * At least one place, always. Every capture kind decides independently —
 * but FIFTEEN CHIPS is a lot to face on a form, and most rooms want every
 * kind to go the same way. So the selector opens as one summary line with
 * an "All kinds" row that sets everything at once, and the per-kind rows
 * are there for the rooms that need them (Jim: "can be collapsed, not
 * always visible, and can have a toggle that switches all at once").
 */
val CAPTURE_KINDS = listOf(
    "pulses" to "Pulses",
    "words"  to "Words",
    "notes"  to "Quick notes",
    "hues"   to "Hues",
    "audio"  to "Audio",
)

/** The three destinations, in chip order. */
val CAPTURE_SCOPES = listOf("general" to "Personal record", "room" to "In room", "both" to "Both")

/** "Personal record" / "In room" / "Both" / "Mixed" for the summary line. */
fun captureScopeSummary(scopes: Map<String, String>): String {
    val all = CAPTURE_KINDS.map { (k, _) -> scopes[k] ?: "general" }.distinct()
    return if (all.size == 1) CAPTURE_SCOPES.first { it.first == all[0] }.second else "Mixed"
}

@Composable
fun CaptureScopeSelector(
    scopes  : Map<String, String>,
    onChange: (kind: String, scope: String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val everyKindSame = CAPTURE_KINDS.map { (k, _) -> scopes[k] ?: "general" }.distinct().singleOrNull()
    Column {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text  = "Captures taken in this room",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text  = "Go to: " + captureScopeSummary(scopes),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = { expanded = !expanded }) {
                EuLabel(if (expanded) "Done" else "Change")
            }
        }
        if (!expanded) return@Column
        Text(
            text  = "Personal record: only your own data — nothing lands in the room. " +
                "In room: kept only here. Both: here and in your " +
                "personal record. At least one place, always.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
        )
        // ONE ROW FOR EVERYTHING, first — the choice most rooms make.
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text     = "All kinds",
                style    = MaterialTheme.typography.bodySmall,
                color    = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            CAPTURE_SCOPES.forEach { (value, chipLabel) ->
                FilterChip(
                    selected = everyKindSame == value,
                    onClick  = { CAPTURE_KINDS.forEach { (kind, _) -> onChange(kind, value) } },
                    label    = { Text(chipLabel, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.padding(start = 4.dp),
                )
            }
        }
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
                CAPTURE_SCOPES.forEach { (value, chipLabel) ->
                    FilterChip(
                        selected = (scopes[kind] ?: "general") == value,
                        onClick  = { onChange(kind, value) },
                        label    = { Text(chipLabel, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
            }
        }
    }
}
