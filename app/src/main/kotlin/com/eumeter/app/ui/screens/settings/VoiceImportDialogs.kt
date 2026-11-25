package com.eumeter.app.ui.screens.settings

import com.eumeter.look.EuLabel
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.eumeter.app.domain.usecase.VoiceNoteImporter
import com.eumeter.app.ui.components.TagPickerSection
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Importing voice notes recorded elsewhere, reached from Settings: a file
// pick, then every file listed for confirming — when it was recorded, a
// note, tags, or left out — then progress. Nothing is written until Import.

/** One picked file while it is being confirmed. */
private class VoiceRow(val picked: VoiceNoteImporter.Picked) {
    var include by mutableStateOf(true)
    var timestamp by mutableStateOf(picked.timestamp)
    var editingTime by mutableStateOf(false)
    var text by mutableStateOf("")
    var tags by mutableStateOf<String?>(null)
}

/** The confirm step: every picked file, each one adjustable before it is registered. */
@Composable
internal fun VoiceImportDialog(
    uris: List<Uri>,
    inspect: suspend () -> List<VoiceNoteImporter.Picked>,
    availableTags: List<String>,
    onCreateTag: (String) -> Unit,
    onStart: (List<VoiceNoteImporter.Item>) -> Unit,
    onDismiss: () -> Unit,
) {
    var rows by remember(uris) { mutableStateOf<List<VoiceRow>?>(null) }
    var failed by remember(uris) { mutableStateOf(false) }
    LaunchedEffect(uris) {
        val found = runCatching { inspect() }.getOrNull()
        if (found.isNullOrEmpty()) failed = true else rows = found.map { VoiceRow(it) }
    }
    val chosen = rows.orEmpty().filter { it.include }
    AlertDialog(
        onDismissRequest = onDismiss,
        // Wider than a stock dialog: the time wheels need the room.
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        title = { Text("Import voice notes") },
        text = {
            // The list scrolls inside the dialog's text slot, which does not
            // scroll by itself — Import and Cancel stay where they are.
            Column(
                Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val list = rows
                when {
                    failed -> Text("Those files could not be read.")
                    list == null -> Text("Reading…")
                    else -> {
                        Text(
                            "Each one is copied into the record at the time shown — check it, add a note or tags, " +
                                "or leave it out. The originals stay where they are.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        list.forEachIndexed { i, row ->
                            if (i > 0) HorizontalDivider()
                            VoiceRowEditor(row, availableTags, onCreateTag)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = chosen.isNotEmpty(),
                onClick = {
                    onStart(
                        chosen.map {
                            VoiceNoteImporter.Item(
                                uri = it.picked.uri, name = it.picked.name, durationMs = it.picked.durationMs,
                                timestamp = it.timestamp, text = it.text, tags = it.tags,
                            )
                        },
                    )
                },
            ) { EuLabel("Import") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

@Composable
private fun VoiceRowEditor(row: VoiceRow, availableTags: List<String>, onCreateTag: (String) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Checkbox(checked = row.include, onCheckedChange = { row.include = it })
            Column(Modifier.weight(1f)) {
                Text(
                    row.picked.name,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    lengthLabel(row.picked.durationMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (!row.include) return@Column
        // One quiet line says when; the wheels open only if it is wrong.
        if (row.editingTime) {
            com.eumeter.ui.time.EntryTimeField(
                timestamp   = row.timestamp,
                tzOffsetMin = null,
                onApply     = { row.timestamp = it },
                original    = row.picked.timestamp,
                resetKey    = row.picked.uri,
            )
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { row.editingTime = true }
                    .padding(vertical = 6.dp),
            ) {
                Text(
                    SimpleDateFormat(com.eumeter.look.EuClock.pattern(com.eumeter.common.EuDate.withTime("HH:mm:ss", com.eumeter.common.EuDate.WITH_DAY), com.eumeter.common.EuDate.WITH_DAY), Locale.getDefault()).format(Date(row.timestamp)),
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "edit time",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        Text(
            if (row.timestamp != row.picked.timestamp) "set by you" else sourceLabel(row.picked.source),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value         = row.text,
            onValueChange = { row.text = it },
            placeholder   = { Text("Add a note…") },
            singleLine    = false,
            maxLines      = 4,
            modifier      = Modifier.fillMaxWidth().padding(top = 6.dp),
        )
        TagPickerSection(
            currentTags   = row.tags,
            availableTags = availableTags,
            onTagsChanged = { row.tags = it },
            onCreateTag   = onCreateTag,
            modifier      = Modifier.fillMaxWidth().padding(top = 4.dp),
        )
    }
}

/** Where the proposed time came from, in a few quiet words. */
private fun sourceLabel(source: VoiceNoteImporter.TimeSource): String = when (source) {
    VoiceNoteImporter.TimeSource.RECORDING      -> "from the recording"
    VoiceNoteImporter.TimeSource.FILE_NAME      -> "from the file name"
    VoiceNoteImporter.TimeSource.FILE_NAME_DATE -> "date from the file name — the time is a guess"
    VoiceNoteImporter.TimeSource.FILE_DATE      -> "file date"
    VoiceNoteImporter.TimeSource.NONE           -> "no date found — set it"
}

private fun lengthLabel(ms: Long): String {
    if (ms <= 0L) return "length unknown"
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/** The import's progress, and its result. */
@Composable
internal fun VoiceImportProgressDialog(
    prog: VoiceNoteImporter.Progress,
    onClear: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (prog.finished) onClear() },
        title = { Text(if (prog.finished) (if (prog.error == null) "Imported" else "Import failed") else "Importing…") },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (!prog.finished) {
                    LinearProgressIndicator(
                        progress = { if (prog.total > 0) prog.done.toFloat() / prog.total else 0f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Text(
                    (if (prog.imported == 1) "1 voice note" else "${prog.imported} voice notes") +
                        (if (prog.alreadyHere > 0) " · ${prog.alreadyHere} already here" else "") +
                        (if (prog.notCopied.isNotEmpty()) " · ${prog.notCopied.size} not copied" else ""),
                    style = MaterialTheme.typography.bodySmall,
                )
                if (prog.notCopied.isNotEmpty()) {
                    Text(
                        "Not copied: " + prog.notCopied.joinToString(", "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                prog.error?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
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
