package com.eumeter.desktop.ui

import com.eumeter.look.EuLabel
import com.eumeter.look.EuSort
import com.eumeter.look.EuSortButton
import com.eumeter.look.EuSortKey
import com.eumeter.look.rememberEuSort
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.focus.focusRequester
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.showAt
import com.eumeter.desktop.model.intOrNull
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.model.rowUid
import com.eumeter.desktop.model.strOrNull
import com.eumeter.desktop.model.timestampMs
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import com.eumeter.ui.model.containsTag
import com.eumeter.ui.model.parseTags
import com.eumeter.ui.model.tagsDisplay
import org.json.JSONObject

/**
 * The quick-notes navigator — a port of the phone's QuickNotesScreen
 * (app/ui/screens/log/QuickNotesScreen.kt), which is the spec.
 *
 * Same everything: the search field, the time-window chips, the room-kept
 * toggle and its release-all action, the #tag filter chips, the sort
 * toggle, the staggered grid of stickies, and the read-first note dialog
 * that opens locked and warns before editing past the grace window.
 *
 * Two things this adds, and only because the desktop needs them: a composer
 * at the top (the phone captures from its floating note button, which the
 * desktop reaches through the capture bar too, but this screen is where a
 * keyboard makes writing natural), and Ctrl+Enter to capture.
 *
 * If the phone's screen changes, change this to match.
 */

/** Time windows, the phone's QuickNotesViewModel.Window. */
private enum class NoteWindow(val label: String, val ms: Long?) {
    ALL("All time", null),
    MONTH("30 days", 30L * 86_400_000L),
    WEEK("7 days", 7L * 86_400_000L),
    DAY("24 h", 86_400_000L),
}

/** The capture grace window — the phone's default of 5 minutes. */
private const val GRACE_MS = 5L * 60_000L

/** Quick notes sort by one key: when they were written (the phone's, word for word). */
private val QUICK_NOTES_SORT = listOf(EuSortKey("date", "Date", startsAscending = false))

@Composable
fun QuickNotesScreen(store: DesktopStore) {
    var draft by remember { mutableStateOf("") }
    var draftTags by remember { mutableStateOf("") }
    var openNote by remember { mutableStateOf<JSONObject?>(null) }

    // The phone's Filters, one for one.
    var query by remember { mutableStateOf("") }
    var tagFilter by remember { mutableStateOf(emptySet<String>()) }
    var window by remember { mutableStateOf(NoteWindow.ALL) }
    // The phone's order, remembered the same way (eu-look, FAMILY_UI.md §12).
    val order = rememberEuSort("quick-notes", QUICK_NOTES_SORT, EuSort("date", false), com.eumeter.desktop.store.Prefs.listMemory)
    val newestFirst = !order.value.ascending
    var includeRoomKept by remember { mutableStateOf(false) }

    val revision by store.revision.collectAsState()
    val tagList = remember(revision) { store.tags() }

    val capture = {
        if (draft.isNotBlank()) {
            Ops.addQuickNote(store, draft.trim(), draftTags)
            draft = ""; draftTags = ""
        }
    }

    // Loose thoughts ONLY. Period reports are machine-generated summaries —
    // they live in the log timeline, never among the stickies.
    val sourceNotes = remember(revision) {
        store.rows(T.NOTES).filter { it.isLive && it.optString("type") == "FREE_NOTE" }
    }

    fun tagsOf(n: JSONObject): List<String> = parseTags(n.strOrNull("tags"))
    fun inRoomOnly(n: JSONObject): Boolean = n.optBoolean("inRoomOnly")

    val allTags = remember(sourceNotes) {
        sourceNotes.flatMap { tagsOf(it) }.distinctBy { it.lowercase() }
            .sortedWith(String.CASE_INSENSITIVE_ORDER)
    }
    val totalCount = remember(sourceNotes) { sourceNotes.count { !inRoomOnly(it) } }
    val roomKeptCount = remember(sourceNotes) { sourceNotes.count { inRoomOnly(it) } }

    val notes = remember(sourceNotes, query, tagFilter, window, newestFirst, includeRoomKept) {
        val cutoff = window.ms?.let { System.currentTimeMillis() - it }
        val q = query.trim()
        sourceNotes
            .filter { n ->
                // Room-only notes live with their room unless deliberately revealed.
                (includeRoomKept || !inRoomOnly(n)) &&
                    (cutoff == null || n.timestampMs >= cutoff) &&
                    (q.isBlank() || n.optString("text").contains(q, ignoreCase = true) ||
                        tagsOf(n).any { it.contains(q, ignoreCase = true) }) &&
                    (tagFilter.isEmpty() || tagFilter.all { t -> tagsOf(n).containsTag(t) })
            }
            .let { list ->
                if (newestFirst) list.sortedByDescending { it.timestampMs }
                else list.sortedBy { it.timestampMs }
            }
    }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "Quick notes",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "${notes.size} of $totalCount — every loose thought in one place",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            EuSortButton(order.value, QUICK_NOTES_SORT, onSort = { order.set(it) }, modifier = Modifier.handCursor())
        }

        // Composer — capture first.
        Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(12.dp)) {
            Column(Modifier.padding(12.dp)) {
                com.eumeter.look.EuOutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    label = { Text("quick note") },
                    modifier = Modifier.fillMaxWidth().height(96.dp)
                        .onCommitKey(enabled = draft.isNotBlank()) { capture() },
                )
                Spacer(Modifier.height(8.dp))
                TagField(
                    value = draftTags,
                    onValueChange = { draftTags = it },
                    known = tagList,
                    onCreateTag = { store.addTag(it) },
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.weight(1f))
                    FilledTonalButton(enabled = draft.isNotBlank(), onClick = capture) { EuLabel("Capture") }
                }
            }
        }
        Spacer(Modifier.height(12.dp))

        com.eumeter.look.EuOutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search notes and tags…") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().findField(),
        )
        Spacer(Modifier.height(6.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState()),
        ) {
            NoteWindow.entries.forEach { w ->
                FilterChip(
                    selected = window == w,
                    onClick = { window = w },
                    label = { EuLabel(w.label) },
                    modifier = Modifier.handCursor(),
                )
            }
            if (roomKeptCount > 0) {
                FilterChip(
                    selected = includeRoomKept,
                    onClick = { includeRoomKept = !includeRoomKept },
                    label = { EuLabel("room-kept ($roomKeptCount)") },
                    modifier = Modifier.handCursor(),
                )
            }
        }
        if (includeRoomKept && roomKeptCount > 0) {
            var confirmRelease by remember { mutableStateOf(false) }
            TextButton(onClick = {
                if (confirmRelease) {
                    // Bulk recovery from the silent room-stamping era: every
                    // room-kept note becomes "both" — visible in the general
                    // streams AND still linked to its room.
                    sourceNotes.filter { inRoomOnly(it) }.forEach { n ->
                        store.editRow(T.NOTES, n.rowUid) { put("inRoomOnly", false) }
                    }
                    confirmRelease = false
                } else confirmRelease = true
            }) {
                Text(
                    text = if (confirmRelease)
                        "Click again — all $roomKeptCount room-kept notes become visible everywhere (room links kept)"
                    else "Release all $roomKeptCount room-kept notes to general",
                    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (allTags.isNotEmpty()) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState()),
            ) {
                allTags.forEach { tag ->
                    FilterChip(
                        selected = tagFilter.containsTag(tag),
                        onClick = {
                            tagFilter = if (tagFilter.containsTag(tag)) {
                                tagFilter.filterNot { it.equals(tag, true) }.toSet()
                            } else tagFilter + tag
                        },
                        label = { EuLabel("#$tag") },
                        modifier = Modifier.handCursor(),
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))

        if (notes.isEmpty()) {
            Text(
                text = if (totalCount == 0)
                    "No quick notes yet — the note button beside the pulse captures them from anywhere."
                else "Nothing matches these filters.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 24.dp),
            )
        }
        LazyVerticalStaggeredGrid(
            columns = StaggeredGridCells.Fixed(2),
            verticalItemSpacing = 8.dp,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f),
        ) {
            items(notes, key = { it.rowUid }) { note ->
                StickyNoteCard(note = note, onOpen = { openNote = note })
            }
        }
    }

    openNote?.let { note ->
        QuickNoteDialog(
            note = note,
            lockRequired = System.currentTimeMillis() - note.timestampMs > GRACE_MS,
            availableTags = tagList,
            onCreateTag = { store.addTag(it) },
            onSave = { text, tags ->
                store.editRow(T.NOTES, note.rowUid) {
                    if (text.isNotBlank()) put("text", text)
                    if (tags.isNullOrBlank()) put("tags", JSONObject.NULL) else put("tags", tags)
                }
                openNote = null
            },
            onDelete = { store.tombstone(T.NOTES, note.rowUid); openNote = null },
            onDismiss = { openNote = null },
            onReleaseToGeneral = {
                store.editRow(T.NOTES, note.rowUid) { put("inRoomOnly", false) }
                openNote = null
            },
        )
    }
}

@Composable
private fun StickyNoteCard(note: JSONObject, onOpen: () -> Unit) {
    val roomKept = note.optBoolean("inRoomOnly")
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth().handCursor().clickable(onClick = onOpen),
    ) {
        androidx.compose.foundation.text.selection.SelectionContainer { Column(Modifier.padding(10.dp)) {
            Text(
                text = note.optString("text"),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 10,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = showAt(note.timestampMs, note.intOrNull("tzOffsetMin"), "yyyy/MM/dd HH:mm") +
                    (if (roomKept) "  ·  room-kept" else ""),
                style = MaterialTheme.typography.labelSmall,
                color = if (roomKept) MaterialTheme.colorScheme.tertiary
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            tagsDisplay(note.strOrNull("tags"))?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
                )
            }
        } }
    }
}

@Composable
private fun QuickNoteDialog(
    note: JSONObject,
    /** Past the capture grace window: warn before unlocking, like metrics. */
    lockRequired: Boolean,
    availableTags: List<String>,
    onCreateTag: (String) -> Unit,
    onSave: (text: String, tags: String?) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
    onReleaseToGeneral: () -> Unit = {},
) {
    val uid = note.rowUid
    var text by remember(uid) { mutableStateOf(note.optString("text")) }
    var tags by remember(uid) { mutableStateOf(note.strOrNull("tags").orEmpty()) }
    var confirmDelete by remember(uid) { mutableStateOf(false) }
    // Read first, edit deliberately: the sticky opens locked and editing is
    // an explicit choice — a captured thought must never change by accident.
    var editing by remember(uid) { mutableStateOf(false) }
    var lockPrompt by remember(uid) { mutableStateOf(false) }
    // Choosing "Edit" means the user wants to type NOW. Without this the
    // field appeared unfocused and the caret sat at the start, so every
    // edit began with a click into the box and a Ctrl+End — two moves the
    // phone never asks for.
    val editFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    // The edit field's own value: held as a TextFieldValue so the caret is
    // state, not something recomputed on every recomposition (that would
    // pin it to the end and make editing mid-text impossible).
    var field by remember(uid) {
        mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(text))
    }
    // FIND (Ctrl+F): the note is shown to read, matches lit, while the bar
    // is up; closing it goes back to what was open, the caret on the match.
    val shownText = if (editing) field.text else note.optString("text")
    val find = com.eumeter.ui.note.rememberNoteFind(uid, shownText) { m ->
        if (editing) field = field.copy(selection = m.caretIn(field.text))
    }
    androidx.compose.runtime.LaunchedEffect(find.isOpen) {
        if (editing && !find.isOpen) runCatching { editFocus.requestFocus() }
    }
    NoteFindTarget(find, onClosed = {}) { find.open(if (editing) field else androidx.compose.ui.text.input.TextFieldValue(shownText)) }
    androidx.compose.runtime.LaunchedEffect(editing) {
        if (!editing) return@LaunchedEffect
        field = androidx.compose.ui.text.input.TextFieldValue(
            text = text,
            selection = androidx.compose.ui.text.TextRange(text.length),
        )
        runCatching { editFocus.requestFocus() }
    }
    if (lockPrompt) {
        AlertDialog(
            onDismissRequest = { lockPrompt = false },
            title = { Text("Locked note") },
            text = {
                Text(
                    "This note is past the edit window. Edit it anyway? " +
                        "The change is recorded like any other edit.",
                )
            },
            confirmButton = {
                TextButton(onClick = { lockPrompt = false; editing = true }) { EuLabel("Edit anyway") }
            },
            dismissButton = { TextButton(onClick = { lockPrompt = false }) { EuLabel("Cancel") } },
        )
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(showAt(note.timestampMs, note.intOrNull("tzOffsetMin"), com.eumeter.common.EuDate.withTime()))
        },
        text = {
            Column {
            com.eumeter.ui.note.NoteFindBar(find, onClose = {})
            // A long note, or the tag picker expanded, must scroll rather
            // than push the dialog's buttons offscreen.
            Column(
                Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                if (find.isOpen) {
                    com.eumeter.ui.note.NoteFindReader(shownText, find, Modifier.fillMaxWidth())
                } else if (editing) {
                    com.eumeter.look.EuOutlinedTextField(
                        value = field,
                        onValueChange = { field = it; text = it.text },
                        singleLine = false,
                        modifier = Modifier.fillMaxWidth()
                            .focusRequester(editFocus),
                    )
                    Spacer(Modifier.height(8.dp))
                    TagField(
                        value = tags,
                        onValueChange = { tags = it },
                        known = availableTags,
                        onCreateTag = onCreateTag,
                    )
                } else {
                    androidx.compose.foundation.text.selection.SelectionContainer {
                        Text(
                            text = note.optString("text"),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    tagsDisplay(note.strOrNull("tags"))?.let {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = it,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
                        )
                    }
                }
                if (note.optBoolean("inRoomOnly")) {
                    TextButton(onClick = onReleaseToGeneral) {
                        EuLabel("Show in general too")
                    }
                }
                if (editing && !find.isOpen) {
                    TextButton(onClick = { if (confirmDelete) onDelete() else confirmDelete = true }) {
                        Text(
                            text = if (confirmDelete) "Click again — marks deleted, never erased"
                            else "Delete note",
                            color = MaterialTheme.colorScheme.error,
                            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            }
        },
        confirmButton = {
            if (editing) {
                TextButton(onClick = { onSave(text, tags) }) { EuLabel("Save") }
            } else {
                TextButton(onClick = {
                    if (lockRequired) lockPrompt = true else editing = true
                }) { EuLabel("Edit") }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { EuLabel(if (editing) "Cancel" else "Close") }
        },
    )
}
