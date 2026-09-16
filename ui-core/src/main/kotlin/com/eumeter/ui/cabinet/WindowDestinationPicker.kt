package com.eumeter.ui.cabinet

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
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
    /** The one-line explainer above the list; the window one by default. */
    blurb: String = "A window is another panel onto the same thing — same data, one more place to use it. " +
        "It lands at the next free spot; move it in edit mode.",
    /**
     * FILE-IN ONLY: a name field above the list. With a name typed, tapping
     * a destination makes a NEW drawer of that name inside it and files
     * there — one flow, not two screens. Null hides the field.
     */
    newDrawerHint: String? = null,
    onPickNewDrawer: ((parent: WindowDestination, name: String) -> Unit)? = null,
) {
    val newNameState = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
    val newName = newNameState.value
    val making = newDrawerHint != null && onPickNewDrawer != null && newName.isNotBlank()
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
                    blurb,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (newDrawerHint != null && onPickNewDrawer != null) {
                    androidx.compose.material3.OutlinedTextField(
                        value = newName,
                        onValueChange = { v -> newNameState.value = v },
                        singleLine = true,
                        label = { Text("New drawer") },
                        placeholder = { Text(newDrawerHint) },
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp),
                    )
                    if (making) {
                        Text(
                            "Tap where the new drawer goes.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                destinations.forEach { d ->
                    TextButton(
                        onClick = { if (making) onPickNewDrawer!!(d, newName.trim()) else onPick(d) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.fillMaxWidth()) {
                            Text(
                                if (making) "${d.label}  ›  ${newName.trim()}" else d.label,
                                style = MaterialTheme.typography.bodyLarge,
                            )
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
