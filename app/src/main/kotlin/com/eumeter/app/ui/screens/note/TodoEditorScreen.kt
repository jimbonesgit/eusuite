package com.eumeter.app.ui.screens.note

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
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
    routerViewModel: EditorRouterViewModel = hiltViewModel(),
) {
    val inputType by routerViewModel.inputType.collectAsStateWithLifecycle()
    var asText by rememberSaveable { mutableStateOf(false) }
    when {
        inputType == null -> Unit   // loading — blank frame, no flash of the wrong editor
        inputType == Metric.InputType.TODO && !asText ->
            TodoEditorScreen(onBack = onBack, onEditAsText = { asText = true })
        else -> NoteEditorScreen(onBack = onBack)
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
) : ViewModel() {

    val metricId: Long = checkNotNull(savedStateHandle["metricId"])

    private val _metric = MutableStateFlow<Metric?>(null)
    val metric: StateFlow<Metric?> = _metric.asStateFlow()

    /** The document as raw lines — tasks and free text keep their order. */
    private val _lines = MutableStateFlow<List<String>>(emptyList())
    val lines: StateFlow<List<String>> = _lines.asStateFlow()

    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    private var savedContent: String = ""

    // Same durability discipline as the note editor: single-lane background
    // scope, survives the screen being popped, launch order == save order.
    @OptIn(ExperimentalCoroutinesApi::class)
    private val saveScope =
        CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))

    init {
        viewModelScope.launch {
            _metric.value = metricRepository.getMetricById(metricId)
            val text = metricRepository.getLatestEntry(metricId)
                ?.takeIf { !it.isReset }?.valueText ?: ""
            savedContent = text
            _lines.value = if (text.isBlank()) emptyList() else text.lines()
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
        saveScope.launch { logMetricEntry(metricId, valueText = text) }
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
        val list = _lines.value.toMutableList()
        val flipped = list.getOrNull(lineIndex)?.let { toggleTaskLine(it) } ?: return
        pushUndo()
        list[lineIndex] = flipped
        _lines.value = list
        saveNow()
    }

    /** Adds a task — or, when the text starts with "#", a section heading. */
    fun addTask(text: String) {
        val t = text.trim()
        if (t.isBlank()) return
        pushUndo()
        val list = _lines.value.toMutableList()
        if (t.startsWith("#")) {
            if (list.isNotEmpty() && list.last().isNotBlank()) list.add("")
            list.add(t)
        } else {
            // Under a just-added trailing heading, new tasks go there; else
            // they join the last task block (or start one at the end).
            val lastNonBlank = list.indexOfLast { it.isNotBlank() }
            val lastTask = list.indexOfLast { TASK_LINE.matchEntire(it) != null }
            val line = "- [ ] $t"
            when {
                lastNonBlank >= 0 && list[lastNonBlank].startsWith("#") -> list.add(line)
                lastTask >= 0 -> list.add(lastTask + 1, line)
                else          -> list.add(line)
            }
        }
        _lines.value = list
        saveNow()
    }

    fun editTask(lineIndex: Int, newText: String) {
        val list = _lines.value.toMutableList()
        val m = list.getOrNull(lineIndex)?.let { TASK_LINE.matchEntire(it) } ?: return
        val box = if (m.isTaskChecked()) "- [x]" else "- [ ]"
        val t = newText.trim()
        // Blank edits are a NO-OP (the line restores) — commits also fire
        // implicitly when another row is tapped, and a removal there would
        // shift line indices under that second action. Removal is the X's
        // job, and it's undoable.
        if (t.isBlank()) return
        val newLine = "${m.groupValues[1]}$box $t"
        if (newLine == list[lineIndex]) return
        pushUndo()
        list[lineIndex] = newLine
        _lines.value = list
        saveNow()
    }

    /** Raw edit for heading / free-text lines. Blank = no-op (see editTask). */
    fun editLine(lineIndex: Int, newRaw: String) {
        val list = _lines.value.toMutableList()
        if (lineIndex !in list.indices) return
        if (newRaw.isBlank() || list[lineIndex] == newRaw) return
        pushUndo()
        list[lineIndex] = newRaw
        _lines.value = list
        saveNow()
    }

    fun removeLine(lineIndex: Int) {
        val list = _lines.value.toMutableList()
        if (lineIndex !in list.indices) return
        pushUndo()
        list.removeAt(lineIndex)
        _lines.value = list
        saveNow()
    }

    // ── History ─────────────────────────────────────────────────────────────
    // Completions derived from the version trail: a task's check-off moment
    // is the timestamp of the first version where its line turned checked.
    data class TaskCompletion(val label: String, val timestamp: Long, val tzOffsetMin: Int?)
    data class TodoHistory(val completions: List<TaskCompletion>, val versions: List<MetricEntry>)

    private val _history = MutableStateFlow<TodoHistory?>(null)
    val history: StateFlow<TodoHistory?> = _history.asStateFlow()

    fun loadHistory() {
        viewModelScope.launch(Dispatchers.Default) {
            val entries = metricRepository.getRawEntriesInRange(metricId, 0, Long.MAX_VALUE)
            val versionsAsc = entries.filter { !it.isReset }.sortedBy { it.timestamp }
            val completions = mutableListOf<TaskCompletion>()
            var prevChecked = emptySet<String>()
            versionsAsc.forEach { e ->
                val checked = e.valueText.orEmpty().lines()
                    .mapNotNull { TASK_LINE.matchEntire(it) }
                    .filter { it.isTaskChecked() }
                    .map { it.groupValues[3].trim() }
                    .toSet()
                (checked - prevChecked).forEach {
                    completions += TaskCompletion(it, e.timestamp, e.tzOffsetMin)
                }
                prevChecked = checked
            }
            _history.value = TodoHistory(
                completions = completions.sortedByDescending { it.timestamp },
                versions    = versionsAsc.sortedByDescending { it.timestamp },
            )
        }
    }
}

// ── Document rows: the editor AND the home panel render the WHOLE document
// in order — tasks, headings, notes between them — so a list has structure.
internal sealed interface TodoDocRow { val lineIndex: Int }
internal data class TodoTaskRow(override val lineIndex: Int, val checked: Boolean, val label: String) : TodoDocRow
internal data class TodoHeadingRow(override val lineIndex: Int, val level: Int, val text: String) : TodoDocRow
internal data class TodoTextRow(override val lineIndex: Int, val text: String) : TodoDocRow

internal fun parseTodoRows(lines: List<String>): List<TodoDocRow> = lines.mapIndexedNotNull { i, line ->
    val m = TASK_LINE.matchEntire(line)
    when {
        m != null      -> TodoTaskRow(i, m.isTaskChecked(), m.groupValues[3])
        line.isBlank() -> null
        line.startsWith("#") -> TodoHeadingRow(
            i,
            line.takeWhile { it == '#' }.length.coerceAtMost(3),
            line.dropWhile { it == '#' }.trim(),
        )
        else -> TodoTextRow(i, line)
    }
}

@Composable
fun TodoEditorScreen(
    onBack: () -> Unit,
    onEditAsText: () -> Unit,
    viewModel: TodoEditorViewModel = hiltViewModel(),
) {
    val metric by viewModel.metric.collectAsStateWithLifecycle()
    val lines by viewModel.lines.collectAsStateWithLifecycle()
    val loaded by viewModel.loaded.collectAsStateWithLifecycle()
    val canUndo by viewModel.canUndo.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    val rows = parseTodoRows(lines)

    var newTask     by remember { mutableStateOf("") }
    var editIndex   by remember { mutableStateOf<Int?>(null) }
    var editText    by remember { mutableStateOf("") }
    var editRaw     by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }

    fun commitEdit() {
        editIndex?.let { idx ->
            if (editRaw) viewModel.editLine(idx, editText)
            else viewModel.editTask(idx, editText)
        }
        editIndex = null
    }

    // Saves are immediate per action; this is belt-and-braces for a pending
    // inline edit when the screen goes away.
    DisposableEffect(Unit) {
        onDispose {
            editIndex?.let { idx ->
                if (editRaw) viewModel.editLine(idx, editText)
                else viewModel.editTask(idx, editText)
            }
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                }
                Text(
                    text     = metric?.name ?: "",
                    style    = MaterialTheme.typography.titleLarge,
                    color    = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(enabled = canUndo, onClick = { commitEdit(); viewModel.undo() }) {
                    Icon(
                        imageVector        = Icons.AutoMirrored.Outlined.Undo,
                        contentDescription = "Undo",
                        tint               = MaterialTheme.colorScheme.onSurfaceVariant
                            .copy(alpha = if (canUndo) 1f else 0.35f),
                    )
                }
                IconButton(onClick = { viewModel.loadHistory(); showHistory = true }) {
                    Icon(
                        imageVector        = Icons.Outlined.History,
                        contentDescription = "History",
                        tint               = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            OutlinedTextField(
                value           = newTask,
                onValueChange   = { newTask = it },
                placeholder     = { Text("Add a task — start with # for a heading") },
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
            LazyColumn(modifier = Modifier.weight(1f)) {
                items(rows, key = { it.lineIndex }) { row ->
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
                                    text       = row.text,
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
                                    text     = row.text,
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
                            modifier          = Modifier.fillMaxWidth().padding(vertical = 2.dp),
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
                                    text           = row.label,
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

            if (loaded) {
                TextButton(onClick = {
                    scope.launch {
                        viewModel.flush()
                        onEditAsText()
                    }
                }) {
                    Text(
                        text  = "Edit as text — full markdown, everything",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(96.dp))
        }
    }

    // ── History: completions chronologically (when each task was checked
    // off), plus every saved version of the list.
    if (showHistory) {
        val history by viewModel.history.collectAsStateWithLifecycle()
        var showCompleted by remember { mutableStateOf(true) }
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
                            label    = { Text("Completed") },
                        )
                        FilterChip(
                            selected = !showCompleted,
                            onClick  = { showCompleted = false },
                            label    = { Text("All edits") },
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    val h = history
                    when {
                        h == null -> Text("Loading…", style = MaterialTheme.typography.bodySmall)
                        showCompleted -> {
                            if (h.completions.isEmpty()) {
                                Text(
                                    text  = "Nothing completed yet — checked-off tasks land here with their moment.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                                items(h.completions, key = { "${it.timestamp}·${it.label}" }) { c ->
                                    Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                                        Text(
                                            text  = c.label,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        Text(
                                            text  = formatAtRecordedOffset(c.timestamp, c.tzOffsetMin),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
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
                                        Text(
                                            text  = formatAtRecordedOffset(v.timestamp, v.tzOffsetMin),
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
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f),
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton    = { TextButton(onClick = { showHistory = false }) { Text("Close") } },
        )
        openVersion?.let { v ->
            AlertDialog(
                onDismissRequest = { openVersion = null },
                title            = {
                    Text(
                        formatAtRecordedOffset(v.timestamp, v.tzOffsetMin),
                        style = MaterialTheme.typography.titleSmall,
                    )
                },
                text             = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        Text(
                            text  = v.valueText.orEmpty().ifBlank { "(empty)" },
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                },
                confirmButton    = { TextButton(onClick = { openVersion = null }) { Text("Close") } },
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
