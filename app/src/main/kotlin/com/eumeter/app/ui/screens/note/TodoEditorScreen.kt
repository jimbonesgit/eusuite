package com.eumeter.app.ui.screens.note

import com.eumeter.look.EuTopBar
import com.eumeter.look.EuLabel
import com.eumeter.look.euBarBleed
import com.eumeter.ui.note.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.eumeter.app.domain.formatAtRecordedOffset
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.usecase.LogMetricEntryUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * ROUTER for the shared note/todo editor route: a to-do metric opens the
 * TASK editor (a to-do list is a to-do list from the first tap, never a raw
 * markdown surface); standing notes keep the full markdown editor. The task
 * editor offers "edit as text" as the power-user escape hatch — flexibility
 * without making markdown the front door.
 */
@Composable
fun NoteOrTodoEditor(
    onBack: () -> Unit,
    onOpenMetricSettings: (Long) -> Unit = {},
    /** Follow a [[wiki link]] to another standing note. */
    onOpenNote: (Long) -> Unit = {},
    /** One past version, in its editor. */
    onOpenVersion: (metricId: Long, entryId: Long) -> Unit = { _, _ -> },
    routerViewModel: EditorRouterViewModel = hiltViewModel(),
) {
    val inputType by routerViewModel.inputType.collectAsStateWithLifecycle()
    var asText by rememberSaveable { mutableStateOf(false) }
    when {
        inputType == null -> Unit   // loading — blank frame, no flash of the wrong editor
        inputType == Metric.InputType.TODO && !asText ->
            TodoEditorScreen(
                onBack = onBack,
                onEditAsText = { asText = true },
                onOpenMetricSettings = onOpenMetricSettings,
                onOpenVersion = onOpenVersion,
            )
        else -> NoteEditorScreen(onBack = onBack, onOpenNote = onOpenNote, onOpenVersion = onOpenVersion)
    }
}

@HiltViewModel
class EditorRouterViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    metricRepository: MetricRepository,
) : ViewModel() {
    private val metricId: Long = checkNotNull(savedStateHandle["metricId"])
    private val _inputType = MutableStateFlow<Metric.InputType?>(null)
    val inputType: StateFlow<Metric.InputType?> = _inputType.asStateFlow()
    init {
        viewModelScope.launch {
            _inputType.value = metricRepository.getMetricById(metricId)?.inputType
                ?: Metric.InputType.NOTE
        }
    }
}

@HiltViewModel
class TodoEditorViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val metricRepository: MetricRepository,
    private val logMetricEntry: LogMetricEntryUseCase,
    private val quickPush: com.eumeter.app.domain.usecase.QuickPushUseCase,
    private val addWindowUseCase: com.eumeter.app.domain.usecase.AddWindowUseCase,
    private val fileNote: com.eumeter.app.domain.usecase.FileNoteUseCase,
    private val archiveNoteUseCase: com.eumeter.app.domain.usecase.ArchiveNoteUseCase,
    ingestBusy: com.eumeter.app.domain.usecase.IngestBusy,
    private val chips: com.eumeter.app.ui.EntryUndoStore,
) : ViewModel() {

    /** A word after an act, in the family's chip stack (EntryUndoStore.say; docs/FAMILY_UI.md §14). */
    fun say(text: String) { chips.say(text) }

    /** DELETE this list (the editor's bin, after the ask): archived, every version kept — ArchiveNoteUseCase. */
    fun archiveNote() { saveScope.launch { runCatching { flush() }; runCatching { archiveNoteUseCase(metricId) } } }

    /** True while a big ingest rewrites the record — the list stands down
     *  rather than taking ticks it might lose (see IngestBusy). */
    val ingestBusy: StateFlow<Boolean> = ingestBusy.busy

    // ── Add a window (from the list itself) ─────────────────────────────
    private val _windowDestinations = MutableStateFlow<List<com.eumeter.ui.cabinet.WindowDestination>?>(null)
    val windowDestinations: StateFlow<List<com.eumeter.ui.cabinet.WindowDestination>?> = _windowDestinations.asStateFlow()
    fun openAddWindow() { viewModelScope.launch { _windowDestinations.value = addWindowUseCase.destinations(metricId) } }
    fun closeAddWindow() { _windowDestinations.value = null }
    fun addWindow(key: String, onDone: (Boolean) -> Unit) {
        viewModelScope.launch { onDone(addWindowUseCase.add(metricId, key)); _windowDestinations.value = null }
    }

    // ── Filing (FILING_CABINET_SPEC.md §16) — the note editor's chip, here too.
    private val _filing = MutableStateFlow<com.eumeter.app.domain.usecase.FileNoteUseCase.FilingLabel?>(null)
    val filing: StateFlow<com.eumeter.app.domain.usecase.FileNoteUseCase.FilingLabel?> = _filing.asStateFlow()
    private val _fileDestinations = MutableStateFlow<List<com.eumeter.ui.cabinet.WindowDestination>?>(null)
    val fileDestinations: StateFlow<List<com.eumeter.ui.cabinet.WindowDestination>?> = _fileDestinations.asStateFlow()
    fun openFileIn() { viewModelScope.launch { _fileDestinations.value = fileNote.destinations(metricId) } }
    fun closeFileIn() { _fileDestinations.value = null }
    fun fileAt(key: String, newDrawerName: String? = null, onDone: (String?) -> Unit) {
        viewModelScope.launch {
            val where = fileNote.fileAt(metricId, key, newDrawerName)
            _fileDestinations.value = null
            _metric.value = metricRepository.getMetricById(metricId)
            _filing.value = fileNote.label(metricId)
            _filing.value = fileNote.label(metricId)
            onDone(where)
        }
    }

    /** Leaving the list commits the ticks you just made — queued on the
     *  save lane so it always follows the final save, never precedes it. */
    override fun onCleared() {
        super.onCleared()
        saveScope.launch { quickPush.request("todo-close") }
    }

    val metricId: Long = checkNotNull(savedStateHandle["metricId"])

    /** ONE PAST VERSION of the list, opened from its session or the log, as the note editor has it. It opened the list
     *  as it is now instead, and what was ticked or written there went to that one (T88). */
    private val versionEntryId: Long = savedStateHandle["entryId"] ?: -1L
    val versionMode: Boolean get() = versionEntryId > 0L
    private val pastVersion = logMetricEntry.pastVersion(versionEntryId)
    private val _versionTitle = MutableStateFlow<String?>(null)
    /** When the past version was saved; null for the list as it is now. */
    val versionTitle: StateFlow<String?> = _versionTitle.asStateFlow()
    private var version: MetricEntry? = null

    private val _metric = MutableStateFlow<Metric?>(null)
    val metric: StateFlow<Metric?> = _metric.asStateFlow()

    /** The document as raw lines — tasks and free text keep their order. */
    private val _lines = MutableStateFlow<List<String>>(emptyList())
    val lines: StateFlow<List<String>> = _lines.asStateFlow()

    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    private var savedContent: String = ""

    /** The version this device's next save descends from — the same
     *  ancestry the standing-note editor records. Without it a to-do list's
     *  versions are all chain roots, so concurrent edits can never be seen
     *  as a fork and never merged. A tick is an edit like any other. */
    private var headUid: String? = null

    // Same durability discipline as the note editor: single-lane background
    // scope, survives the screen being popped, launch order == save order.
    @OptIn(ExperimentalCoroutinesApi::class)
    private val saveScope =
        CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))

    /** The session this sitting's saves belong to, settled once at open, as the note editor does: a list opened from
     *  outside its room, or left open when its session ended, is still that session's. */
    private val sessionAtOpen = saveScope.async {
        runCatching { logMetricEntry.resolveSessionNow(metricId) }.getOrDefault(com.eumeter.app.domain.usecase.ResolvedSession(null))
    }

    init {
        viewModelScope.launch {
            _metric.value = metricRepository.getMetricById(metricId)
            val shown = (if (versionMode) metricRepository.getEntryById(versionEntryId) else metricRepository.getLatestEntry(metricId))
                ?.takeIf { !it.isReset }
            val text = shown?.valueText ?: ""
            savedContent = text
            _lines.value = if (text.isBlank()) emptyList() else text.lines()
            headUid = shown?.uid
            if (versionMode) {
                version = shown
                _versionTitle.value = shown?.let { com.eumeter.ui.room.SessionWords.moment(it.timestamp, it.tzOffsetMin) }
            }
            _loaded.value = true
        }
    }

    private fun doc(): String = _lines.value.joinToString("\n")

    /** Every task action saves immediately — each tick is a real moment and
     *  a full version row, like any standing-note save. */
    private fun saveNow() {
        val text = doc()
        if (text == savedContent) return
        savedContent = text
        if (versionMode) { saveScope.launch { pastVersion.save(text, version?.note, version?.tags) }; return }
        val parents = com.eumeter.app.domain.sync.VersionGraph.parentsCsv(listOfNotNull(headUid))
        val newUid = com.eumeter.app.domain.sync.SyncStamp.newUid()
        headUid = newUid
        saveScope.launch {
            logMetricEntry(
                metricId = metricId,
                valueText = text,
                uid = newUid,
                basedOnUids = parents,
                resolvedSession = sessionAtOpen.await(),
            )
            // a tick made in a session is wanted on the other device now, not when the list is left (T87)
            if (sessionAtOpen.await().sessionId != null) quickPush.request("todo-tick")
        }
    }

    /** Awaits all queued saves — the escape hatch into the markdown editor
     *  must never race a pending write. */
    suspend fun flush() {
        saveScope.launch { }.join()
    }

    // ── Undo ────────────────────────────────────────────────────────────────
    // Every mutation pushes the prior document; one tap brings it back (an X
    // deletes fast — it must be reversible just as fast). Undo saves too, so
    // the version history stays the full truth.
    private val undoStack = ArrayDeque<List<String>>()
    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()

    private fun pushUndo() {
        undoStack.addLast(_lines.value)
        while (undoStack.size > 50) undoStack.removeFirst()
        _canUndo.value = true
    }

    fun undo() {
        val prev = undoStack.removeLastOrNull() ?: return
        _canUndo.value = undoStack.isNotEmpty()
        _lines.value = prev
        saveNow()
    }

    fun toggle(lineIndex: Int) {
        val next = com.eumeter.ui.note.TodoDoc.toggle(_lines.value, lineIndex) ?: return
        pushUndo()
        _lines.value = next
        saveNow()
    }

    /** Adds a task — or, when the text starts with "#", a section heading. */
    fun addTask(text: String) {
        if (text.isBlank()) return
        pushUndo()
        _lines.value = com.eumeter.ui.note.TodoDoc.addTask(_lines.value, text)
        saveNow()
    }

    // Blank edits are a NO-OP (the line restores) — commits also fire
    // implicitly when another row is tapped, and a removal there would shift
    // line indices under that second action. Removal is the X's job, and
    // it's undoable. (Rules live in TodoDoc, shared with the desktop.)
    fun editTask(lineIndex: Int, newText: String) {
        val next = com.eumeter.ui.note.TodoDoc.editTask(_lines.value, lineIndex, newText) ?: return
        pushUndo()
        _lines.value = next
        saveNow()
    }

    /** Raw edit for heading / free-text lines. Blank = no-op (see editTask). */
    fun editLine(lineIndex: Int, newRaw: String) {
        val next = com.eumeter.ui.note.TodoDoc.editLine(_lines.value, lineIndex, newRaw) ?: return
        pushUndo()
        _lines.value = next
        saveNow()
    }

    fun removeLine(lineIndex: Int) {
        val next = com.eumeter.ui.note.TodoDoc.removeLine(_lines.value, lineIndex) ?: return
        pushUndo()
        _lines.value = next
        saveNow()
    }

    // ── Drag reorder ────────────────────────────────────────────────────────
    // A drag is ONE edit: undo pushed once at the first crossing, the document
    // reshuffles live under the finger (no saves), one save at drop. Moving
    // between headings needs nothing special — position IS the structure.
    private var movePushed = false

    /** Reshuffles [fromLine] to sit at [toLine]; returns the moved line's new
     *  index (the caller keeps tracking the dragged row by it). */
    fun previewMove(fromLine: Int, toLine: Int): Int {
        val (next, to) = com.eumeter.ui.note.TodoDoc.move(_lines.value, fromLine, toLine)
        if (to == fromLine) return fromLine
        if (!movePushed) {
            pushUndo()
            movePushed = true
        }
        _lines.value = next
        return to
    }

    fun endMove() {
        // A drag that landed back where it started is not an edit — no save,
        // and the provisional undo entry comes back off the stack.
        if (movePushed && doc() == savedContent) {
            undoStack.removeLastOrNull()
            _canUndo.value = undoStack.isNotEmpty()
        }
        movePushed = false
        saveNow()
    }

    // ── History ─────────────────────────────────────────────────────────────
    // Completions derived from the version trail: a task's check-off moment
    // is the timestamp of the first version where its line turned checked.
    data class TaskCompletion(val label: String, val timestamp: Long, val tzOffsetMin: Int?)
    data class TodoHistory(val completions: List<TaskCompletion>, val versions: List<MetricEntry>, val pastSessions: Set<Long> = emptySet())

    private val _history = MutableStateFlow<TodoHistory?>(null)
    val history: StateFlow<TodoHistory?> = _history.asStateFlow()

    fun loadHistory() {
        viewModelScope.launch(Dispatchers.Default) {
            val entries = metricRepository.getRawEntriesInRange(metricId, 0, Long.MAX_VALUE)
            val versionsAsc = entries.filter { !it.isReset }.sortedBy { it.timestamp }
            val completions = com.eumeter.ui.note.TodoDoc.completions(
                versionsAsc.map { Triple(it.valueText.orEmpty(), it.timestamp, it.tzOffsetMin) },
            ).map { TaskCompletion(it.label, it.timestamp, it.tzOffsetMin) }
            _history.value = TodoHistory(
                completions = completions,
                versions    = versionsAsc.sortedByDescending { it.timestamp },
                pastSessions = logMetricEntry.ended(versionsAsc.mapNotNull { it.sessionId }.distinct()),
            )
        }
    }
}

// ── Document rows: the editor AND the home panel render the WHOLE document
// in order — tasks, headings, notes between them — so a list has structure.
// Row model + parse live in :ui-core TodoDoc (shared with the desktop
// task editor). The local names are kept as aliases so the screen reads
// as before.
internal typealias TodoDocRow = com.eumeter.ui.note.TodoDoc.Row
internal typealias TodoTaskRow = com.eumeter.ui.note.TodoDoc.TaskRow
internal typealias TodoHeadingRow = com.eumeter.ui.note.TodoDoc.HeadingRow
internal typealias TodoTextRow = com.eumeter.ui.note.TodoDoc.TextRow
internal fun parseTodoRows(lines: List<String>): List<TodoDocRow> =
    com.eumeter.ui.note.TodoDoc.rows(lines)

@Composable
fun TodoEditorScreen(
    onBack: () -> Unit,
    onEditAsText: () -> Unit,
    onOpenMetricSettings: (Long) -> Unit = {},
    onOpenVersion: (metricId: Long, entryId: Long) -> Unit = { _, _ -> },
    viewModel: TodoEditorViewModel = hiltViewModel(),
) {
    val metric by viewModel.metric.collectAsStateWithLifecycle()
    val lines by viewModel.lines.collectAsStateWithLifecycle()
    val loaded by viewModel.loaded.collectAsStateWithLifecycle()
    val canUndo by viewModel.canUndo.collectAsStateWithLifecycle()
    val ingestBusy by viewModel.ingestBusy.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    val rows = parseTodoRows(lines)

    var newTask      by rememberSaveable { mutableStateOf("") }
    var editIndex    by rememberSaveable { mutableStateOf<Int?>(null) }
    var editText     by rememberSaveable { mutableStateOf("") }
    var editRaw      by rememberSaveable { mutableStateOf(false) }
    var showHistory  by remember { mutableStateOf(false) }

    // Drag reorder: the gesture lives on the LIST, not the rows — a row's key
    // is its line index, which CHANGES as the document reshuffles mid-drag,
    // and a per-row pointerInput would restart (and drop the drag) each time.
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    var draggingLine by remember { mutableStateOf<Int?>(null) }
    // FIND: the lines as shown; a match brings its line into view.
    val findLines = remember(rows) { com.eumeter.ui.note.LinesFind(rows.map { it.shownText }) }
    val find = com.eumeter.ui.note.rememberNoteFind(Unit, findLines.text) { m ->
        listState.scrollToItem(findLines.lineOf(m), -80)
    }
    androidx.activity.compose.BackHandler(enabled = find.isOpen) { find.close() }

    fun commitEdit() {
        editIndex?.let { idx ->
            if (editRaw) viewModel.editLine(idx, editText)
            else viewModel.editTask(idx, editText)
        }
        editIndex = null
    }

    // Saves are immediate per action; this is belt-and-braces for a pending
    // inline edit when the screen goes away.
    // A task typed in the add field but never added is the person's words
    // too: leaving keeps it as a task (walkthrough 2026-11-21 — Back used to
    // drop it). Not on a mere rebuild (a turn of the phone): the field is
    // saveable and still holds it then.
    val hostActivity = androidx.compose.ui.platform.LocalContext.current.let { c ->
        generateSequence(c) { (it as? android.content.ContextWrapper)?.baseContext }
            .firstOrNull { it is android.app.Activity } as? android.app.Activity
    }
    val pendingTask by androidx.compose.runtime.rememberUpdatedState(newTask)
    DisposableEffect(Unit) {
        onDispose {
            editIndex?.let { idx ->
                if (editRaw) viewModel.editLine(idx, editText)
                else viewModel.editTask(idx, editText)
            }
            if (pendingTask.isNotBlank() && hostActivity?.isChangingConfigurations != true) {
                viewModel.addTask(pendingTask)
            }
        }
    }

    // The stand-down notice is an OVERLAY (IngestStandDown), not an early
    // return: returning rebuilt the list afterwards with its scroll and
    // half-typed task gone. The list stays composed underneath.
    Box(Modifier.fillMaxSize()) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 12.dp),
        ) {
            // the family's bar (eu-look EuTopBar; A2, 2026-12-21); no rule under it, as in the note editor
            val versionTitle by viewModel.versionTitle.collectAsStateWithLifecycle()
            EuTopBar((metric?.name ?: "") + (versionTitle?.let { " · $it" } ?: ""), onBack = onBack, modifier = Modifier.euBarBleed(12.dp, 12.dp), divider = false) {
                IconButton(enabled = canUndo, onClick = { commitEdit(); viewModel.undo() }) {
                    Icon(
                        imageVector        = Icons.AutoMirrored.Outlined.Undo,
                        contentDescription = "Undo",
                        tint               = MaterialTheme.colorScheme.onSurfaceVariant
                            .copy(alpha = if (canUndo) 1f else 0.35f),
                    )
                }
                // Add a window: another panel onto this list, wherever you like.
                val windowDests by viewModel.windowDestinations.collectAsStateWithLifecycle()
                windowDests?.let { dests ->
                    com.eumeter.ui.cabinet.WindowDestinationDialog(
                        title = "Add a window",
                        destinations = dests,
                        onPick = { d ->
                            viewModel.addWindow(d.key) { ok ->
                                viewModel.say(if (ok) "Window added to ${d.label}" else "Couldn't add the window")
                            }
                        },
                        onDismiss = { viewModel.closeAddWindow() },
                    )
                }
                IconButton(onClick = { viewModel.openAddWindow() }) {
                    Icon(
                        imageVector        = Icons.AutoMirrored.Outlined.OpenInNew,
                        contentDescription = "Add a window",
                        tint               = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // FILE IN… — the note editor's icon, here too; only when asked.
                val filing by viewModel.filing.collectAsStateWithLifecycle()
                val fileDests by viewModel.fileDestinations.collectAsStateWithLifecycle()
                fileDests?.let { dests ->
                    val toast = { where: String? ->
                        viewModel.say(if (where != null) "Filed in $where" else "Couldn't file the list")
                    }
                    com.eumeter.ui.cabinet.WindowDestinationDialog(
                        title = "File in\u2026",
                        destinations = dests,
                        blurb = "Now in ${filing?.text ?: "Home"}. Its tile moves with it; any windows stay where they are.",
                        newDrawerHint = "name a cabinet to make",
                        onPick = { d -> viewModel.fileAt(d.key) { toast(it) } },
                        onPickNewDrawer = { parent, name -> viewModel.fileAt(parent.key, name) { toast(it) } },
                        onDismiss = { viewModel.closeFileIn() },
                    )
                }
                IconButton(onClick = { viewModel.openFileIn() }) {
                    Icon(
                        imageVector        = Icons.Outlined.FolderOpen,
                        contentDescription = "File in\u2026",
                        tint               = if (filing?.loose == true) MaterialTheme.colorScheme.tertiary
                                             else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // DELETE, after the ask (Jim, 2026-10-26) — the note editor's bin, here.
                var askDelete by remember { mutableStateOf(false) }
                IconButton(onClick = { askDelete = true }) {
                    Icon(
                        imageVector        = Icons.Outlined.Delete,
                        contentDescription = "Delete\u2026",
                        tint               = MaterialTheme.colorScheme.error,
                    )
                }
                if (askDelete) {
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { askDelete = false },
                        title = { Text("Delete this list?") },
                        text = { Text("It goes to the archive: every version is kept, and Manage \u203A Archived brings it back to where it was.") },
                        confirmButton = {
                            androidx.compose.material3.TextButton(onClick = { askDelete = false; viewModel.archiveNote(); onBack() }) {
                                Text("Delete", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                            }
                        },
                        dismissButton = { androidx.compose.material3.TextButton(onClick = { askDelete = false }) { EuLabel("Cancel") } },
                    )
                }
                IconButton(onClick = { viewModel.loadHistory(); showHistory = true }) {
                    Icon(
                        imageVector        = Icons.Outlined.History,
                        contentDescription = "History",
                        tint               = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // The SAME gear as everywhere else: the metric's general
                // settings (which include "Completed tasks clear" for todo
                // lists) — never a second, todo-only settings surface.
                IconButton(onClick = {
                    commitEdit()
                    onOpenMetricSettings(viewModel.metricId)
                }) {
                    Icon(
                        imageVector        = Icons.Outlined.Settings,
                        contentDescription = "Edit metric",
                        tint               = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            OutlinedTextField(
                value           = newTask,
                onValueChange   = { newTask = it },
                placeholder     = { Text("Add a task: start with # for a heading") },
                singleLine      = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = {
                    viewModel.addTask(newTask); newTask = ""
                }),
                trailingIcon    = {
                    IconButton(onClick = { viewModel.addTask(newTask); newTask = "" }) {
                        Icon(Icons.Outlined.Add, contentDescription = "Add task")
                    }
                },
                modifier        = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))

            // The document IN ORDER: headings and notes give structure, done
            // tasks stay where they live (struck through) until they clear.
            // Long-press a task and drag: the document reshuffles live under
            // the finger — across headings too, position IS the structure.
            LazyColumn(
                state    = listState,
                modifier = Modifier
                    .weight(1f)
                    .pointerInput(Unit) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = start@{ offset ->
                                val hit = listState.layoutInfo.visibleItemsInfo.firstOrNull {
                                    offset.y.toInt() in it.offset until (it.offset + it.size)
                                } ?: return@start
                                val line = hit.key as? Int ?: return@start
                                val raw = viewModel.lines.value.getOrNull(line) ?: return@start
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
                                if (target != from) {
                                    draggingLine = viewModel.previewMove(from, target)
                                }
                            },
                            onDragEnd    = { draggingLine = null; viewModel.endMove() },
                            onDragCancel = { draggingLine = null; viewModel.endMove() },
                        )
                    },
            ) {
                itemsIndexed(rows, key = { _, it -> it.lineIndex }) { rowIndex, row ->
                    when (row) {
                        is TodoHeadingRow -> {
                            if (editIndex == row.lineIndex) {
                                InlineLineEditor(
                                    value         = editText,
                                    onValueChange = { editText = it },
                                    onDone        = { commitEdit() },
                                )
                            } else {
                                Text(
                                    text       = com.eumeter.ui.note.findLitLine(findLines, rowIndex, find),
                                    style      = when (row.level) {
                                        1    -> MaterialTheme.typography.titleMedium
                                        2    -> MaterialTheme.typography.titleSmall
                                        else -> MaterialTheme.typography.labelLarge
                                    },
                                    fontWeight = FontWeight.SemiBold,
                                    color      = MaterialTheme.colorScheme.onSurface,
                                    modifier   = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            commitEdit()
                                            editIndex = row.lineIndex
                                            editText  = lines[row.lineIndex]
                                            editRaw   = true
                                        }
                                        .padding(top = 10.dp, bottom = 2.dp),
                                )
                            }
                        }

                        is TodoTextRow -> {
                            if (editIndex == row.lineIndex) {
                                InlineLineEditor(
                                    value         = editText,
                                    onValueChange = { editText = it },
                                    onDone        = { commitEdit() },
                                )
                            } else {
                                Text(
                                    text     = com.eumeter.ui.note.findLitLine(findLines, rowIndex, find),
                                    style    = MaterialTheme.typography.bodyMedium,
                                    color    = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            commitEdit()
                                            editIndex = row.lineIndex
                                            editText  = lines[row.lineIndex]
                                            editRaw   = true
                                        }
                                        .padding(vertical = 2.dp),
                                )
                            }
                        }

                        is TodoTaskRow -> Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier          = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (draggingLine == row.lineIndex)
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
                                    else Color.Transparent,
                                )
                                .padding(vertical = 2.dp),
                        ) {
                            IconButton(
                                onClick  = { commitEdit(); viewModel.toggle(row.lineIndex) },
                                modifier = Modifier.size(36.dp),
                            ) {
                                Icon(
                                    imageVector        = if (row.checked) Icons.Outlined.CheckCircle
                                                         else Icons.Outlined.Circle,
                                    contentDescription = if (row.checked) "Mark not done" else "Mark done",
                                    tint               = MaterialTheme.colorScheme.primary
                                        .copy(alpha = if (row.checked) 0.6f else 1f),
                                    modifier           = Modifier.size(20.dp),
                                )
                            }
                            if (editIndex == row.lineIndex) {
                                OutlinedTextField(
                                    value           = editText,
                                    onValueChange   = { editText = it },
                                    singleLine      = true,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                    keyboardActions = KeyboardActions(onDone = { commitEdit() }),
                                    modifier        = Modifier.weight(1f),
                                )
                            } else {
                                Text(
                                    text           = com.eumeter.ui.note.findLitLine(findLines, rowIndex, find),
                                    style          = MaterialTheme.typography.bodyLarge,
                                    color          = if (row.checked)
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    else MaterialTheme.colorScheme.onSurface,
                                    textDecoration = if (row.checked) TextDecoration.LineThrough else null,
                                    modifier       = Modifier
                                        .weight(1f)
                                        .clickable {
                                            commitEdit()
                                            editIndex = row.lineIndex
                                            editText  = row.label
                                            editRaw   = false
                                        },
                                )
                            }
                            IconButton(
                                onClick  = { commitEdit(); viewModel.removeLine(row.lineIndex) },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    imageVector        = Icons.Outlined.Close,
                                    contentDescription = "Remove task",
                                    tint               = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                    modifier           = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }

            com.eumeter.ui.note.NoteFindBar(find, onClose = {})
            if (loaded) Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(modifier = Modifier.weight(1f, fill = false), onClick = {
                    scope.launch {
                        viewModel.flush()
                        onEditAsText()
                    }
                }) {
                    Text(
                        text  = "Edit as text: full markdown, everything",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                    )
                }
                // (the top row is full; Find keeps a quiet place beside this one)
                TextButton(onClick = { commitEdit(); find.open(androidx.compose.ui.text.input.TextFieldValue("")) }) {
                    Text(
                        text  = "Find",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, softWrap = false,
                    )
                }
            }
            // (the gap clears the pulse bar; over the keyboard it would push the find bar up)
            Spacer(Modifier.height(if (find.isOpen) 8.dp else 96.dp))
        }
    }
    // Stand down while the record is being rewritten — a tick taken now can
    // be overwritten by the version landing (see IngestBusy, 2026-09-10).
    if (ingestBusy) {
        IngestStandDown(
            body = "Your list opens again the moment it lands. Nothing is lost.",
            onBack = onBack,
        )
    }
    } // end Box

    // ── History: completions chronologically (when each task was checked
    // off), plus every saved version of the list.
    if (showHistory) {
        val history by viewModel.history.collectAsStateWithLifecycle()
        // ALL EDITS FIRST, as in the note editor's history (2026-09-21).
        var showCompleted by remember { mutableStateOf(false) }
        var openVersion by remember { mutableStateOf<MetricEntry?>(null) }
        AlertDialog(
            onDismissRequest = { showHistory = false },
            title            = { Text("History") },
            text             = {
                Column {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = showCompleted,
                            onClick  = { showCompleted = true },
                            label    = { EuLabel("Completed") },
                        )
                        FilterChip(
                            selected = !showCompleted,
                            onClick  = { showCompleted = false },
                            label    = { EuLabel("All edits") },
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    val h = history
                    when {
                        h == null -> SelectionContainer { Text("Loading…", style = MaterialTheme.typography.bodySmall) }
                        showCompleted -> {
                            if (h.completions.isEmpty()) {
                                SelectionContainer {
                                    Text(
                                        text  = "Nothing completed yet: checked-off tasks land here with their moment.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                                items(h.completions, key = { "${it.timestamp}·${it.label}" }) { c ->
                                    // COPYABLE — every shown text is.
                                    SelectionContainer {
                                        Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                                            Text(
                                                text  = c.label,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurface,
                                            )
                                            Text(
                                                text  = com.eumeter.app.domain.showAtRecordedOffset(c.timestamp, c.tzOffsetMin),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f),
                                    )
                                }
                            }
                        }
                        else -> {
                            LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                                items(h.versions, key = { it.id }) { v ->
                                    Column(
                                        Modifier
                                            .fillMaxWidth()
                                            .clickable { openVersion = v }
                                            .padding(vertical = 5.dp),
                                    ) {
                                        // COPYABLE (long press); a tap still opens.
                                        SelectionContainer {
                                            Column {
                                                Text(
                                                    text  = com.eumeter.app.domain.showAtRecordedOffset(v.timestamp, v.tzOffsetMin),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                )
                                                Text(
                                                    text     = v.valueText?.lineSequence()
                                                        ?.firstOrNull { it.isNotBlank() } ?: "(empty)",
                                                    style    = MaterialTheme.typography.bodySmall,
                                                    color    = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f),
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton    = { TextButton(onClick = { showHistory = false }) { EuLabel("Close") } },
        )
        openVersion?.let { v ->
            AlertDialog(
                onDismissRequest = { openVersion = null },
                title            = {
                    Text(
                        com.eumeter.app.domain.showAtRecordedOffset(v.timestamp, v.tzOffsetMin),
                        style = MaterialTheme.typography.titleSmall,
                    )
                },
                text             = {
                    // COPYABLE — every version is the person's own text.
                    SelectionContainer {
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            Text(
                                text  = v.valueText.orEmpty().ifBlank { "(empty)" },
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                },
                confirmButton    = { TextButton(onClick = { openVersion = null }) { EuLabel("Close") } },
                // a past session's list is changed there, as a note's version is
                dismissButton    = if (v.sessionId != null && v.sessionId in history?.pastSessions.orEmpty()) { {
                    TextButton(onClick = { openVersion = null; showHistory = false; commitEdit(); onOpenVersion(viewModel.metricId, v.id) }) { EuLabel("Open this version") }
                } } else null,
            )
        }
    }
}

@Composable
private fun InlineLineEditor(
    value: String,
    onValueChange: (String) -> Unit,
    onDone: () -> Unit,
) {
    OutlinedTextField(
        value           = value,
        onValueChange   = onValueChange,
        singleLine      = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        modifier        = Modifier.fillMaxWidth(),
    )
}
