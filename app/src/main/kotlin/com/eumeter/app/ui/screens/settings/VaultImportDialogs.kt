package com.eumeter.app.ui.screens.settings

import com.eumeter.look.EuLabel
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.dp
import com.eumeter.app.domain.usecase.VaultImporter
import com.eumeter.ui.cabinet.humanListSize

// The one-time switch (FILING_CABINET_SPEC.md §5), reached from Settings:
// a one-shot folder pick — no persisted grant — then a confirm with the
// counts, then progress. Moved here from the home add menu: importing a
// vault is a record-level move, not adding a panel.

/** The confirm step of the one-time switch: what will happen, and where it goes. */
@Composable
internal fun VaultImportDialog(
    uri: android.net.Uri,
    plan: suspend () -> VaultImporter.Plan?,
    inDrawer: String?,
    inRoom: Long?,
    roomParentUid: String?,
    onStart: (VaultImporter.Destination) -> Unit,
    onDismiss: () -> Unit,
) {
    var planned by remember(uri) { mutableStateOf<VaultImporter.Plan?>(null) }
    var failed by remember(uri) { mutableStateOf(false) }
    LaunchedEffect(uri) {
        val p = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { plan() }.getOrNull() }
        if (p == null) failed = true else planned = p
    }
    var name by remember(planned?.folderName) { mutableStateOf(planned?.folderName ?: "") }
    // 0 = into this drawer (only when standing in one), 1 = new cabinet, 2 = new room
    var choice by remember(inDrawer) { mutableStateOf(if (inDrawer != null) 0 else 1) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Import a folder of notes") },
        text = {
            // Scrolls: three blurbs, three choices and a name field outgrow a
            // small phone once the keyboard is up (AlertDialog's text slot
            // never scrolls itself).
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()),
            ) {
                val p = planned
                when {
                    failed -> Text("That folder could not be read.")
                    p == null -> Text("Counting…")
                    else -> {
                        Text(
                            "${p.notes} notes · ${p.drawers} cabinets · ${p.files} other files · ${humanListSize(p.bytes)}",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (p.bytes > 16L * 1024 * 1024) {
                            Text(
                                "A large vault: it will take a while, and its history will grow the record. " +
                                    "Importing it as a room keeps the general record small.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            "Every note is filed where its folder was; other files are copied beside it; " +
                                "Obsidian's own settings are skipped. Nothing in the source is changed.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (inDrawer != null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(selected = choice == 0, onClick = { choice = 0 })
                                Text("Into this cabinet")
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = choice == 1, onClick = { choice = 1 })
                            Text(if (inRoom != null) "A new cabinet in this room" else "A new cabinet in home")
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = choice == 2, onClick = { choice = 2 })
                            Text("A new room" + (if (inRoom != null) " inside this one" else ""))
                        }
                        if (choice != 0) {
                            OutlinedTextField(
                                value = name, onValueChange = { name = it },
                                label = { Text(if (choice == 2) "Room name" else "Cabinet name") },
                                singleLine = true, modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = planned != null && (choice == 0 || name.isNotBlank()),
                onClick = {
                    val dest = when (choice) {
                        0 -> VaultImporter.Destination.IntoDrawer(inDrawer!!)
                        2 -> VaultImporter.Destination.NewRoom(name.trim(), roomParentUid)
                        else -> VaultImporter.Destination.NewCabinet(name.trim(), inRoom)
                    }
                    onStart(dest)
                },
            ) { EuLabel("Import") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

/** The import's progress, and its result. */
@Composable
internal fun VaultImportProgressDialog(
    prog: VaultImporter.Progress,
    onClear: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (prog.finished) onClear() },
        title = { Text(if (prog.finished) (if (prog.error == null) "Imported" else "Import failed") else "Importing…") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!prog.finished) {
                    androidx.compose.material3.LinearProgressIndicator(
                        progress = { if (prog.total > 0) prog.done.toFloat() / prog.total else 0f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Text(
                    "${prog.notes} notes · ${prog.drawers} cabinets · ${prog.files} other files" +
                        (if (prog.skippedNotes > 0) " · ${prog.skippedNotes} already here" else "") +
                        (if (prog.filesNotCopied > 0) " · ${prog.filesNotCopied} files not copied (no record folder yet)" else ""),
                    style = MaterialTheme.typography.bodySmall,
                )
                prog.error?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                if (!prog.finished) {
                    Text(
                        "Best on Wi-Fi and charging for a large vault. You can leave this screen; the import carries on.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onClear, enabled = prog.finished) {
                EuLabel(if (prog.finished) "Done" else "Working…")
            }
        },
    )
}
