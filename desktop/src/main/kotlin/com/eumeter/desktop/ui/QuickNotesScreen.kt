package com.eumeter.desktop.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.formatAt
import com.eumeter.desktop.model.intOrNull
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.model.rowUid
import com.eumeter.desktop.model.strOrNull
import com.eumeter.desktop.model.timestampMs
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import org.json.JSONObject

/** How many recent notes stay visible before "History" is asked for. */
private const val RECENT_COUNT = 5

@Composable
fun QuickNotesScreen(store: DesktopStore) {
    var draft by remember { mutableStateOf("") }
    var draftTags by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<JSONObject?>(null) }
    var showHistory by remember { mutableStateOf(false) }
    val capture = {
        if (draft.isNotBlank()) {
            Ops.addQuickNote(store, draft.trim(), draftTags)
            draft = ""; draftTags = ""
        }
    }

    val notes = store.rows(T.NOTES)
        .filter { it.isLive && it.optString("type") == "FREE_NOTE" && !it.optBoolean("inRoomOnly") }
        .sortedByDescending { it.timestampMs }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        // Composer — capture first, exactly like the phone.
        Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(12.dp)) {
            Column(Modifier.padding(12.dp)) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    label = { Text("quick note  ·  Ctrl+Enter captures") },
                    modifier = Modifier.fillMaxWidth().height(96.dp)
                        .onCommitKey(enabled = draft.isNotBlank()) { capture() },
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = draftTags,
                        onValueChange = { draftTags = it },
                        label = { Text("tags") },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                    )
                    Spacer(Modifier.width(12.dp))
                    Button(
                        enabled = draft.isNotBlank(),
                        onClick = capture,
                    ) { Text("Capture") }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        // Capturing is the point of this screen; history is a reference you
        // ask for. Showing the whole log always put the past in front of the
        // thing you came here to do. A few recent notes stay visible for
        // context, and "History" opens the rest.
        if (notes.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (showHistory) "History" else "Recent",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { showHistory = !showHistory }) {
                    Text(if (showHistory) "Hide history" else "History (${notes.size})")
                }
            }
            Spacer(Modifier.height(4.dp))
        }
        val shown = if (showHistory) notes else notes.take(RECENT_COUNT)
        if (notes.isEmpty()) {
            EmptyHint("No quick notes yet.")
        } else {
            ScrollableList(
                if (showHistory) Modifier.fillMaxSize() else Modifier.fillMaxWidth(),
            ) {
                items(shown, key = { it.rowUid }) { n ->
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
                            .handCursor()
                            .clickable { editing = n },
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text(
                                formatAt(n.timestampMs, n.intOrNull("tzOffsetMin")),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(n.optString("text"), style = MaterialTheme.typography.bodyMedium)
                            n.strOrNull("tags")?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = AmberGlowDim)
                            }
                        }
                    }
                }
            }
        }
    }

    editing?.let { n ->
        EditCaptureDialog(
            title = "Quick note",
            textLabel = "note",
            initialText = n.optString("text"),
            initialTags = n.strOrNull("tags") ?: "",
            onDismiss = { editing = null },
            onDelete = { store.tombstone(T.NOTES, n.rowUid); editing = null },
            onSave = { text, tags ->
                store.editRow(T.NOTES, n.rowUid) {
                    if (text.isNotBlank()) put("text", text)
                    if (tags.isBlank()) put("tags", JSONObject.NULL) else put("tags", tags)
                }
                editing = null
            },
        )
    }
}
