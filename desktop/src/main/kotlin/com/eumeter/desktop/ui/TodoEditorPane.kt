package com.eumeter.desktop.ui

import com.eumeter.look.EuLabel
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import com.eumeter.ui.note.LabelTooltip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.showAt
import com.eumeter.desktop.model.intOrNull
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.model.metricLabel
import com.eumeter.desktop.model.rowUid
import com.eumeter.desktop.model.strOrNull
import com.eumeter.desktop.model.timestampMs
import com.eumeter.desktop.store.SessionsHere
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import com.eumeter.ui.note.TASK_LINE
import com.eumeter.ui.note.TodoDoc
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * THE TASK EDITOR — the phone's TodoEditorScreen, ported.
 *
 * A to-do list is a to-do list from the first click, never a raw markdown
 * surface (the phone's rule). Tick, add, edit in place, remove, drag to
 * reorder, undo — every action saves a version at once, so the history is
 * the full truth of the list. "Edit as text" remains the power-user escape
 * hatch into the full markdown editor, exactly as on the phone.
 *
 * The document rules (what a tick, an add, a drag DOES to the lines) live
 * in :ui-core TodoDoc, shared with the phone; this file is the desktop's
 * chrome around them, and the mouse dialect of the gestures.
 */
@Composable
internal fun TodoEditorPane(
    store: DesktopStore,
    metric: JSONObject,
    onEditAsText: () -> Unit,
) {
    val metricId = metric.optLong("id")
    // By UID: numeric metric ids are per-device and can collide or flip
    // (see Rows.renderId); the uid is the identity the entries carry.
    val metricUid = metric.optString("uid")
    val allRows: List<JSONObject> =
        if (metricUid.isNotBlank()) store.entriesOf(metricUid)
        else store.rows(T.ENTRIES).filter { it.isLive && it.optLong("metricId") == metricId }
    // The phone's load: the newest entry, unless it is a reset (a fresh
    // period = a fresh list).
    val newest: JSONObject? = allRows
        .filter { !it.optBoolean("isSummary") }
        .maxByOrNull { it.timestampMs }
    val head: JSONObject? = newest?.takeIf { !it.optBoolean("isReset") }
    val headText: String = head?.strOrNull("valueText") ?: ""
    val headUid: String? = head?.optString("uid")?.takeIf { it.isNotBlank() }
    val headTags: String? = head?.strOrNull("tags")

    var lines by remember(metric.rowUid) { mutableStateOf(TodoDoc.linesOf(headText)) }
    var savedContent by remember(metric.rowUid) { mutableStateOf(headText) }
    // The same ancestry the note editor records: each save descends from
    // this editor's previous save. A tick is an edit like any other.
    var chainHeadUid by remember(metric.rowUid) { mutableStateOf(headUid) }

    var newTask by remember(metric.rowUid) { mutableStateOf("") }
    var editIndex by remember(metric.rowUid) { mutableStateOf<Int?>(null) }
    var editText by remember(metric.rowUid) { mutableStateOf("") }
    var editRaw by remember(metric.rowUid) { mutableStateOf(false) }
    var showHistory by remember(metric.rowUid) { mutableStateOf(false) }

    // Follow the record only when nothing is mid-edit: every action here
    // saves at once, so "unsaved" can only mean an inline edit in flight.
    LaunchedEffect(headUid) {
        if (editIndex != null) return@LaunchedEffect
        if (headUid != chainHeadUid && TodoDoc.docOf(lines) == savedContent) {
            lines = TodoDoc.linesOf(headText)
            savedContent = headText
            chainHeadUid = headUid
        }
    }

    /** Every task action saves immediately — each tick is a real moment
     *  and a full version row, like any standing-note save. */
    fun saveNow() {
        val text = TodoDoc.docOf(lines)
        if (text == savedContent) return
        savedContent = text
        val saved = Ops.appendStandingVersion(
            store, metric, text,
            parents = listOfNotNull(chainHeadUid),
            tags = headTags,
        )
        chainHeadUid = saved.optString("uid").takeIf { it.isNotBlank() } ?: chainHeadUid
    }

    // ── Undo: every mutation pushes the prior document; undo saves too, so
    // the version history stays the full truth.
    val undoStack = remember(metric.rowUid) { ArrayDeque<List<String>>() }
    var canUndo by remember(metric.rowUid) { mutableStateOf(false) }
    fun pushUndo() {
        undoStack.addLast(lines)
        while (undoStack.size > 50) undoStack.removeFirst()
        canUndo = true
    }
    fun undo() {
        val prev = undoStack.removeLastOrNull() ?: return
        canUndo = undoStack.isNotEmpty()
        lines = prev
        saveNow()
    }

    fun commitEdit() {
        editIndex?.let { idx ->
            val next = if (editRaw) TodoDoc.editLine(lines, idx, editText)
            else TodoDoc.editTask(lines, idx, editText)
            if (next != null) { pushUndo(); lines = next; saveNow() }
        }
        editIndex = null
    }
    fun toggle(i: Int) {
        val next = TodoDoc.toggle(lines, i) ?: return
        pushUndo(); lines = next; saveNow()
    }
    fun addTask(text: String) {
        if (text.isBlank()) return
        pushUndo(); lines = TodoDoc.addTask(lines, text); saveNow()
    }
    fun removeLine(i: Int) {
        val next = TodoDoc.removeLine(lines, i) ?: return
        pushUndo(); lines = next; saveNow()
    }

    // ── Drag reorder: ONE edit — undo pushed once at the first crossing,
    // live reshuffle under the pointer (no saves), one save at drop.
    var movePushed by remember(metric.rowUid) { mutableStateOf(false) }
    fun previewMove(from: Int, to: Int): Int {
        val (next, landed) = TodoDoc.move(lines, from, to)
        if (landed == from) return from
        if (!movePushed) { pushUndo(); movePushed = true }
        lines = next
        return landed
    }
    fun endMove() {
        // A drag that landed back where it started is not an edit — no
        // save, and the provisional undo entry comes back off the stack.
        if (movePushed && TodoDoc.docOf(lines) == savedContent) {
            undoStack.removeLastOrNull()
            canUndo = undoStack.isNotEmpty()
        }
        movePushed = false
        saveNow()
    }

    // Belt-and-braces for a pending inline edit when the pane goes away —
    // and the window-close flush the note editor has.
    val guard = remember(metric.rowUid) { LeaveGuardHolder() }
    SideEffect { guard.flush = { commitEdit() } }
    DisposableEffect(metric.rowUid) {
        val g = guard
        val key = "todo:" + metric.rowUid
        EditorFlush.register(key) { g.flush() }
        onDispose {
            EditorFlush.unregister(key)
            runCatching { g.flush() }
            if (com.eumeter.desktop.store.EusyncCall.available()) {
                runCatching { com.eumeter.desktop.store.EusyncCall.requestSync(thorough = false) }
            }
        }
    }

    val rows = TodoDoc.rows(lines)
    val listState = rememberLazyListState()
    // FIND (Ctrl+F): the lines as shown; a match brings its line into view.
    val findLines = remember(rows) { com.eumeter.ui.note.LinesFind(rows.map { it.shownText }) }
    val find = com.eumeter.ui.note.rememberNoteFind(metric.rowUid, findLines.text) { m ->
        listState.scrollToItem(findLines.lineOf(m), -80)
    }
    NoteFindTarget(find, onClosed = {}) { find.open(androidx.compose.ui.text.input.TextFieldValue("")) }
    val scope = rememberCoroutineScope()
    var draggingLine by remember(metric.rowUid) { mutableStateOf<Int?>(null) }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                metric.metricLabel(),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(end = 8.dp),
            )
            LabelTooltip("Undo") {
IconButton(enabled = canUndo, onClick = { commitEdit(); undo() }) {
                Icon(
                    Icons.AutoMirrored.Outlined.Undo,
                    contentDescription = "Undo",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                        .copy(alpha = if (canUndo) 1f else 0.35f),
                )
            }
}
            LabelTooltip("History") {
IconButton(onClick = { showHistory = true }) {
                Icon(
                    Icons.Outlined.History,
                    contentDescription = "History",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
}
        }

        com.eumeter.look.EuOutlinedTextField(
            value = newTask,
            onValueChange = { newTask = it },
            placeholder = { Text("Add a task: start with # for a heading") },
            singleLine = true,
            trailingIcon = {
                LabelTooltip("Add task") {
IconButton(onClick = { addTask(newTask); newTask = "" }) {
                    Icon(Icons.Outlined.Add, contentDescription = "Add task")
                }
}
            },
            modifier = Modifier.fillMaxWidth().onCommitKey { addTask(newTask); newTask = "" },
        )
        Spacer(Modifier.height(8.dp))

        // The document IN ORDER: headings and notes give structure, done
        // tasks stay where they live (struck through) until they clear.
        // Drag a task: the document reshuffles live under the pointer —
        // across headings too, position IS the structure. (Mouse dialect of
        // the phone's long-press drag: press and move.)
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .pointerInput(metric.rowUid) {
                    detectDragGestures(
                        onDragStart = start@{ offset ->
                            val hit = listState.layoutInfo.visibleItemsInfo.firstOrNull {
                                offset.y.toInt() in it.offset until (it.offset + it.size)
                            } ?: return@start
                            val line = hit.key as? Int ?: return@start
                            val raw = lines.getOrNull(line) ?: return@start
                            if (TASK_LINE.matchEntire(raw) == null) return@start
                            commitEdit()
                            draggingLine = line
                        },
                        onDrag = drag@{ change, _ ->
                            val from = draggingLine ?: return@drag
                            change.consume()
                            val y = change.position.y
                            val info = listState.layoutInfo
                            // Near an edge the list crawls along with you.
                            if (y < 72f) {
                                scope.launch { listState.scrollBy(-14f) }
                            } else if (y > info.viewportEndOffset - 72f) {
                                scope.launch { listState.scrollBy(14f) }
                            }
                            val target = info.visibleItemsInfo.firstOrNull {
                                y.toInt() in it.offset until (it.offset + it.size)
                            }?.key as? Int ?: return@drag
                            if (target != from) draggingLine = previewMove(from, target)
                        },
                        onDragEnd = { draggingLine = null; endMove() },
                        onDragCancel = { draggingLine = null; endMove() },
                    )
                },
        ) {
            itemsIndexed(rows, key = { _, it -> it.lineIndex }) { rowIndex, row ->
                when (row) {
                    is TodoDoc.HeadingRow -> {
                        if (editIndex == row.lineIndex) {
                            InlineLineEditor(editText, { editText = it }) { commitEdit() }
                        } else {
                            Text(
                                text = com.eumeter.ui.note.findLitLine(findLines, rowIndex, find),
                                style = when (row.level) {
                                    1 -> MaterialTheme.typography.titleMedium
                                    2 -> MaterialTheme.typography.titleSmall
                                    else -> MaterialTheme.typography.labelLarge
                                },
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .handCursor()
                                    .clickable {
                                        commitEdit()
                                        editIndex = row.lineIndex
                                        editText = lines[row.lineIndex]
                                        editRaw = true
                                    }
                                    .padding(top = 10.dp, bottom = 2.dp),
                            )
                        }
                    }

                    is TodoDoc.TextRow -> {
                        if (editIndex == row.lineIndex) {
                            InlineLineEditor(editText, { editText = it }) { commitEdit() }
                        } else {
                            Text(
                                text = com.eumeter.ui.note.findLitLine(findLines, rowIndex, find),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .handCursor()
                                    .clickable {
                                        commitEdit()
                                        editIndex = row.lineIndex
                                        editText = lines[row.lineIndex]
                                        editRaw = true
                                    }
                                    .padding(vertical = 2.dp),
                            )
                        }
                    }

                    is TodoDoc.TaskRow -> Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                if (draggingLine == row.lineIndex)
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
                                else Color.Transparent,
                            )
                            .padding(vertical = 2.dp),
                    ) {
                        IconButton(
                            onClick = { commitEdit(); toggle(row.lineIndex) },
                            modifier = Modifier.size(36.dp).handCursor(),
                        ) {
                            Icon(
                                imageVector = if (row.checked) Icons.Outlined.CheckCircle
                                else Icons.Outlined.Circle,
                                contentDescription = if (row.checked) "Mark not done" else "Mark done",
                                tint = MaterialTheme.colorScheme.primary
                                    .copy(alpha = if (row.checked) 0.6f else 1f),
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        if (editIndex == row.lineIndex) {
                            com.eumeter.look.EuOutlinedTextField(
                                value = editText,
                                onValueChange = { editText = it },
                                singleLine = true,
                                modifier = Modifier.weight(1f).onCommitKey { commitEdit() },
                            )
                        } else {
                            Text(
                                text = com.eumeter.ui.note.findLitLine(findLines, rowIndex, find),
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (row.checked) MaterialTheme.colorScheme.onSurfaceVariant
                                else MaterialTheme.colorScheme.onSurface,
                                textDecoration = if (row.checked) TextDecoration.LineThrough else null,
                                modifier = Modifier
                                    .weight(1f)
                                    .handCursor()
                                    .clickable {
                                        commitEdit()
                                        editIndex = row.lineIndex
                                        editText = row.label
                                        editRaw = false
                                    },
                            )
                        }
                        IconButton(
                            onClick = { commitEdit(); removeLine(row.lineIndex) },
                            modifier = Modifier.size(32.dp).handCursor(),
                        ) {
                            Icon(
                                Icons.Outlined.Close,
                                contentDescription = "Remove task",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }

        com.eumeter.ui.note.NoteFindBar(find, onClose = {})
        TextButton(onClick = { commitEdit(); onEditAsText() }, modifier = Modifier.handCursor()) {
            Text(
                "Edit as text: full markdown, everything",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
            )
        }
    }

    // ── History: completions chronologically (when each task was checked
    // off), plus every saved version of the list. The phone's dialog.
    if (showHistory) {
        val versionsAsc = allRows.filter { !it.optBoolean("isReset") }.sortedBy { it.timestampMs }
        val completions = remember(versionsAsc.size, versionsAsc.lastOrNull()?.rowUid) {
            TodoDoc.completions(
                versionsAsc.map {
                    Triple(it.strOrNull("valueText") ?: "", it.timestampMs, it.intOrNull("tzOffsetMin"))
                },
            )
        }
        // ALL EDITS FIRST, as in the note editor's history (2026-09-21).
        var showCompleted by remember { mutableStateOf(false) }
        var openVersion by remember { mutableStateOf<JSONObject?>(null) }
        var changing by remember { mutableStateOf<String?>(null) }
        changing?.let { uid -> PastVersionDialog(store, uid) { changing = null } }
        AlertDialog(
            onDismissRequest = { showHistory = false },
            title = { Text("History") },
            text = {
                Column {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = showCompleted, onClick = { showCompleted = true },
                            label = { EuLabel("Completed") })
                        FilterChip(selected = !showCompleted, onClick = { showCompleted = false },
                            label = { EuLabel("All edits") })
                    }
                    Spacer(Modifier.height(6.dp))
                    if (showCompleted) {
                        if (completions.isEmpty()) {
                            androidx.compose.foundation.text.selection.SelectionContainer {
                                Text(
                                    "Nothing completed yet: checked-off tasks land here with their moment.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        LazyColumn(Modifier.heightIn(max = 420.dp)) {
                            items(completions, key = { "${it.timestamp}·${it.label}" }) { c ->
                                // COPYABLE — every shown text is.
                                androidx.compose.foundation.text.selection.SelectionContainer {
                                Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                                    Text(c.label, style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface)
                                    Text(showAt(c.timestamp, c.tzOffsetMin),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                            }
                        }
                    } else {
                        LazyColumn(Modifier.heightIn(max = 420.dp)) {
                            items(versionsAsc.asReversed(), key = { it.rowUid }) { v ->
                                Column(
                                    Modifier.fillMaxWidth().handCursor()
                                        .clickable { openVersion = v }
                                        .padding(vertical = 5.dp),
                                ) {
                                    // COPYABLE; a click still opens.
                                    androidx.compose.foundation.text.selection.SelectionContainer {
                                    Column {
                                    Text(showAt(v.timestampMs, v.intOrNull("tzOffsetMin")),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurface)
                                    Text(
                                        (v.strOrNull("valueText") ?: "").lineSequence()
                                            .firstOrNull { it.isNotBlank() } ?: "(empty)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                    }
                                    }
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showHistory = false }) { EuLabel("Close") } },
        )
        openVersion?.let { v ->
            AlertDialog(
                onDismissRequest = { openVersion = null },
                title = {
                    Text(showAt(v.timestampMs, v.intOrNull("tzOffsetMin")),
                        style = MaterialTheme.typography.titleSmall)
                },
                text = {
                    // COPYABLE — every version is the person's own text.
                    androidx.compose.foundation.text.selection.SelectionContainer {
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            Text((v.strOrNull("valueText") ?: "").ifBlank { "(empty)" },
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { openVersion = null }) { EuLabel("Close") } },
                // a past session's list is changed there, as a note's version is
                dismissButton = if (SessionsHere.ended(store, v)) { { TextButton(onClick = { changing = v.rowUid; openVersion = null }) { EuLabel("Open this version") } } } else null,
            )
        }
    }
}

@Composable
private fun InlineLineEditor(value: String, onValueChange: (String) -> Unit, onDone: () -> Unit) {
    com.eumeter.look.EuOutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        modifier = Modifier.fillMaxWidth().onCommitKey { onDone() },
    )
}

/** Holds the newest "commit any pending inline edit" closure. */
private class LeaveGuardHolder {
    var flush: () -> Unit = {}
}
