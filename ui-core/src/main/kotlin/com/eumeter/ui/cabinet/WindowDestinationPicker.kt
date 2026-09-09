package com.eumeter.ui.cabinet

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Somewhere a WINDOW can be placed: the record's home, a drawer or cabinet
 * surface, or a room (where a window onto a general note is a super-room
 * window — the note stays general). The host names them; [key] is its own
 * handle back.
 */
data class WindowDestination(
    val key: String,
    val label: String,
    val detail: String = "",
)

/**
 * "Add a window" — from the note itself (Jim): pick where the window
 * goes, and it lands at the next free spot there, to be arranged in edit
 * mode like any panel. Shared by both platforms; the host builds the
 * destinations and adds the panel.
 */
@Composable
fun WindowDestinationDialog(
    title: String,
    destinations: List<WindowDestination>,
    onPick: (WindowDestination) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    "A window is another panel onto the same thing — same data, one more place to use it. " +
                        "It lands at the next free spot; move it in edit mode.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                destinations.forEach { d ->
                    TextButton(
                        onClick = { onPick(d) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.fillMaxWidth()) {
                            Text(d.label, style = MaterialTheme.typography.bodyLarge)
                            if (d.detail.isNotBlank()) {
                                Text(
                                    d.detail,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
