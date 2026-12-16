package com.eumeter.app.ui.screens.log

import com.eumeter.look.EuLabel
import com.eumeter.look.EuSort
import com.eumeter.look.EuSortButton
import com.eumeter.look.EuSortKey
import com.eumeter.look.rememberEuSort
import com.eumeter.app.ui.util.rememberAppListMemory
import com.eumeter.look.euBarBleed
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.eumeter.app.data.local.dao.NoteDao
import com.eumeter.app.data.local.entity.NoteEntity
import com.eumeter.app.data.local.entity.NoteType
import com.eumeter.app.domain.formatAtRecordedOffset
import com.eumeter.app.domain.repository.TagRepository
import com.eumeter.app.ui.components.TagPickerSection
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * The quick-notes navigator: every loose thought in one place. The analogy is
 * a desk of stickies and scraps — this screen is how they stay simply
 * organized: search, tag filters, a time window, and all of them laid out
 * together. Room-kept captures stay with their room, as always.
 */
@HiltViewModel
class QuickNotesViewModel @Inject constructor(
    private val noteDao: NoteDao,
    tagRepository: TagRepository,
    settings: com.eumeter.app.data.local.SettingsDataStore,
) : ViewModel() {

    /** The app's capture grace window — same discipline as metrics: within
     *  it, edit freely; past it, the editor warns before unlocking. */
    val graceMs: StateFlow<Long> = settings.pulseGraceMinutes
        .map { it.toLong() * 60_000L }
        .stateIn(viewModelScope, SharingStarted.Eagerly, 15L * 60_000L)

    enum class Window(val label: String, val ms: Long?) {
        ALL("All time", null),
        MONTH("30 days", 30L * 86_400_000L),
        WEEK("7 days", 7L * 86_400_000L),
        DAY("24 h", 86_400_000L),
    }

    data class Filters(
        val query      : String = "",
        val tags       : Set<String> = emptySet(),
        val window     : Window = Window.ALL,
        val newestFirst: Boolean = true,
        /** Reveal room-kept notes too — normally they live with their room. */
        val includeRoomKept: Boolean = false,
    )

    data class State(
        val notes        : List<NoteEntity> = emptyList(),
        val allTags      : List<String> = emptyList(),
        val totalCount   : Int = 0,
        val roomKeptCount: Int = 0,
    )

    private val _filters = MutableStateFlow(Filters())
    val filters: StateFlow<Filters> = _filters.asStateFlow()
    fun setQuery(q: String)       { _filters.value = _filters.value.copy(query = q) }
    fun setWindow(w: Window)      { _filters.value = _filters.value.copy(window = w) }
    fun setNewestFirst(on: Boolean) { if (_filters.value.newestFirst != on) _filters.value = _filters.value.copy(newestFirst = on) }
    fun toggleTag(tag: String) {
        val cur = _filters.value.tags
        _filters.value = _filters.value.copy(tags = if (tag in cur) cur - tag else cur + tag)
    }
    fun toggleRoomKept() {
        _filters.value = _filters.value.copy(includeRoomKept = !_filters.value.includeRoomKept)
    }

    /** Releases a room-kept note into the general streams ("both": it keeps
     *  its room link, it just stops hiding) — the self-service fix for notes
     *  that were silently room-stamped while another screen was open. */
    fun releaseToGeneral(note: NoteEntity) {
        viewModelScope.launch { noteDao.update(note.copy(inRoomOnly = false)) }
    }

    /** Bulk recovery from the silent room-stamping era: every room-kept note
     *  becomes "both" — visible in the general streams AND still linked to
     *  its room. Nothing is lost either way; genuinely private notes can be
     *  re-hidden individually afterwards. */
    fun releaseAllToGeneral() {
        viewModelScope.launch {
            state.value.notes
                .filter { it.inRoomOnly }
                .forEach { noteDao.update(it.copy(inRoomOnly = false)) }
        }
    }

    private val sourceNotes = noteDao.observeAll().map { list ->
        // Loose thoughts ONLY. Period reports are machine-generated summaries
        // — they live in the log timeline, never among the stickies.
        list.filter { it.type == NoteType.FREE_NOTE.name }
    }

    val state: StateFlow<State> = combine(sourceNotes, _filters) { notes, f ->
        fun tagsOf(n: NoteEntity): List<String> =
            n.tags.orEmpty().split(',', ' ').map { it.trim() }.filter { it.isNotBlank() }
        val allTags = notes.flatMap { tagsOf(it) }.distinct().sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it })
        val cutoff  = f.window.ms?.let { System.currentTimeMillis() - it }
        val q       = f.query.trim()
        val filtered = notes
            .filter { n ->
                // Room-only notes live with their room unless deliberately revealed.
                (f.includeRoomKept || !n.inRoomOnly) &&
                    (cutoff == null || n.timestamp >= cutoff) &&
                    (q.isBlank() || n.text.contains(q, ignoreCase = true) ||
                        tagsOf(n).any { it.contains(q, ignoreCase = true) }) &&
                    (f.tags.isEmpty() || tagsOf(n).containsAll(f.tags))
            }
            .let { list ->
                if (f.newestFirst) list.sortedByDescending { it.timestamp }
                else list.sortedBy { it.timestamp }
            }
        State(
            notes         = filtered,
            allTags       = allTags,
            totalCount    = notes.count { !it.inRoomOnly },
            roomKeptCount = notes.count { it.inRoomOnly },
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), State())

    val availableTagNames: StateFlow<List<String>> = tagRepository.observeAll()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    private val tagRepo = tagRepository
    fun addTag(name: String) {
        viewModelScope.launch { tagRepo.insert(name) }
    }

    fun saveNote(note: NoteEntity, text: String, tags: String?) {
        viewModelScope.launch {
            noteDao.update(note.copy(text = text, tags = tags?.takeIf { it.isNotBlank() }))
        }
    }

    /** Tombstone, never erase. */
    fun deleteNote(id: Long) {
        viewModelScope.launch { noteDao.deleteById(id, System.currentTimeMillis()) }
    }
}

/** Quick notes sort by one key: when they were written. */
private val QUICK_NOTES_SORT = listOf(EuSortKey("date", "Date", startsAscending = false))

@Composable
fun QuickNotesScreen(
    onBack: () -> Unit,
    viewModel: QuickNotesViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val filters by viewModel.filters.collectAsStateWithLifecycle()
    val availableTags by viewModel.availableTagNames.collectAsStateWithLifecycle()
    var openNote by remember { mutableStateOf<NoteEntity?>(null) }
    val graceMs by viewModel.graceMs.collectAsStateWithLifecycle()
    // Newest first unless this phone was left showing oldest first.
    val order = rememberEuSort("quick-notes", QUICK_NOTES_SORT, EuSort("date", false), rememberAppListMemory())
    LaunchedEffect(order.value) { viewModel.setNewestFirst(!order.value.ascending) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.euBarBleed().fillMaxWidth()) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text  = "Quick notes",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text  = "${state.notes.size} of ${state.totalCount} — every loose thought in one place",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // The family's sort button (eu-look, FAMILY_UI.md §12): one key, a tap flips it.
            EuSortButton(order.value, QUICK_NOTES_SORT, onSort = { order.set(it) })
        }

        OutlinedTextField(
            value         = filters.query,
            onValueChange = { viewModel.setQuery(it) },
            placeholder   = { Text("Search notes and tags…") },
            singleLine    = true,
            modifier      = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(6.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState()),
        ) {
            QuickNotesViewModel.Window.entries.forEach { w ->
                FilterChip(
                    selected = filters.window == w,
                    onClick  = { viewModel.setWindow(w) },
                    label    = { EuLabel(w.label) },
                )
            }
            if (state.roomKeptCount > 0) {
                FilterChip(
                    selected = filters.includeRoomKept,
                    onClick  = { viewModel.toggleRoomKept() },
                    label    = { EuLabel("room-kept (${state.roomKeptCount})") },
                )
            }
        }
        if (filters.includeRoomKept && state.roomKeptCount > 0) {
            var confirmRelease by remember { mutableStateOf(false) }
            TextButton(onClick = {
                if (confirmRelease) { viewModel.releaseAllToGeneral(); confirmRelease = false }
                else confirmRelease = true
            }) {
                Text(
                    text = if (confirmRelease)
                        "Tap again — all ${state.roomKeptCount} room-kept notes become visible everywhere (room links kept)"
                    else "Release all ${state.roomKeptCount} room-kept notes to general",
                    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (state.allTags.isNotEmpty()) {
            // The first few plus "+ n more" (TagPickerSection's shape); a
            // chosen tag is never among the hidden ones.
            var tagsExpanded by remember { mutableStateOf(false) }
            val head = state.allTags.take(TAGS_COLLAPSE_AT)
            val shownTags = if (tagsExpanded) state.allTags else state.allTags.filter { it in head || it in filters.tags }
            val overflow = state.allTags.size - shownTags.size
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState()),
            ) {
                shownTags.forEach { tag ->
                    FilterChip(
                        selected = tag in filters.tags,
                        onClick  = { viewModel.toggleTag(tag) },
                        label    = { EuLabel("#$tag") },
                    )
                }
                if (!tagsExpanded && overflow > 0) {
                    FilterChip(
                        selected = false,
                        onClick  = { tagsExpanded = true },
                        label    = { Text("+ $overflow more", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                    )
                }
                if (tagsExpanded) {
                    FilterChip(
                        selected = false,
                        onClick  = { tagsExpanded = false },
                        label    = { Text("less", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))

        if (state.notes.isEmpty()) {
            Text(
                text  = if (state.totalCount == 0)
                    "No quick notes yet — the note button beside the pulse captures them from anywhere."
                else "Nothing matches these filters.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 24.dp),
            )
        }
        LazyVerticalStaggeredGrid(
            columns               = StaggeredGridCells.Fixed(2),
            verticalItemSpacing   = 8.dp,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier              = Modifier.weight(1f),
        ) {
            items(state.notes, key = { it.id }) { note ->
                StickyNoteCard(note = note, onOpen = { openNote = note })
            }
        }
    }

    openNote?.let { note ->
        QuickNoteDialog(
            note          = note,
            lockRequired  = System.currentTimeMillis() - note.timestamp > graceMs,
            availableTags = availableTags,
            onCreateTag   = { viewModel.addTag(it) },
            onSave        = { text, tags -> viewModel.saveNote(note, text, tags); openNote = null },
            onDelete      = { viewModel.deleteNote(note.id); openNote = null },
            onDismiss     = { openNote = null },
            onReleaseToGeneral = { viewModel.releaseToGeneral(note); openNote = null },
        )
    }
}

@Composable
private fun StickyNoteCard(note: NoteEntity, onOpen: () -> Unit) {
    Surface(
        shape    = MaterialTheme.shapes.medium,
        color    = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen),
    ) {
        // COPYABLE — the note is the person's own text; a tap still opens it.
        androidx.compose.foundation.text.selection.SelectionContainer { Column(Modifier.padding(10.dp)) {
            Text(
                text     = note.text,
                style    = MaterialTheme.typography.bodyMedium,
                color    = MaterialTheme.colorScheme.onSurface,
                maxLines = 10,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text  = com.eumeter.app.domain.showAtRecordedOffset(note.timestamp, note.tzOffsetMin, "yyyy/MM/dd HH:mm", "yyyy/MM/dd")
                    .substringBeforeLast(' ') +
                    (if (note.inRoomOnly) "  ·  room-kept" else ""),
                style = MaterialTheme.typography.labelSmall,
                color = if (note.inRoomOnly) MaterialTheme.colorScheme.tertiary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            note.tags?.takeIf { it.isNotBlank() }?.let { t ->
                Text(
                    text  = t.split(',', ' ').map { it.trim() }.filter { it.isNotBlank() }
                        .joinToString(" ") { "#$it" },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
                )
            }
        } }
    }
}

@Composable
private fun QuickNoteDialog(
    note         : NoteEntity,
    /** Past the capture grace window: warn before unlocking, like metrics. */
    lockRequired : Boolean,
    availableTags: List<String>,
    onCreateTag  : (String) -> Unit,
    onSave       : (text: String, tags: String?) -> Unit,
    onDelete     : () -> Unit,
    onDismiss    : () -> Unit,
    onReleaseToGeneral: () -> Unit = {},
) {
    var text by remember(note.id) { mutableStateOf(note.text) }
    var tags by remember(note.id) { mutableStateOf(note.tags) }
    var confirmDelete by remember(note.id) { mutableStateOf(false) }
    // Read first, edit deliberately: the sticky opens locked and editing is
    // an explicit choice — a captured thought must never change by accident.
    var editing by remember(note.id) { mutableStateOf(false) }
    var lockPrompt by remember(note.id) { mutableStateOf(false) }
    if (lockPrompt) {
        AlertDialog(
            onDismissRequest = { lockPrompt = false },
            title            = { Text("Locked note") },
            text             = {
                Text(
                    "This note is past the edit window. Edit it anyway? " +
                        "The change is recorded like any other edit.",
                )
            },
            confirmButton    = {
                TextButton(onClick = { lockPrompt = false; editing = true }) { EuLabel("Edit anyway") }
            },
            dismissButton    = { TextButton(onClick = { lockPrompt = false }) { EuLabel("Cancel") } },
        )
    }
    // An edit with changes in it is not thrown away by a stray tap outside or
    // Back: Save or Cancel say what happens to it (walkthrough 2026-11-21).
    val unsaved = editing && (text != note.text || tags != note.tags)
    AlertDialog(
        onDismissRequest = { if (!unsaved) onDismiss() },
        properties       = androidx.compose.ui.window.DialogProperties(
            dismissOnBackPress = !unsaved, dismissOnClickOutside = !unsaved,
        ),
        title            = {
            Text(
                com.eumeter.app.domain.showAtRecordedOffset(note.timestamp, note.tzOffsetMin, com.eumeter.common.EuDate.withTime(), com.eumeter.common.EuDate.PATTERN)
                    .substringBeforeLast(' '),
            )
        },
        text             = {
            // A long note grew the field without limit and pushed the tag
            // picker and Delete below the dialog's cap — scroll, and cap
            // the field itself so the controls stay in reach.
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (editing) {
                    OutlinedTextField(
                        value         = text,
                        onValueChange = { text = it },
                        singleLine    = false,
                        maxLines      = 12,
                        modifier      = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    TagPickerSection(
                        currentTags   = tags,
                        availableTags = availableTags,
                        onTagsChanged = { tags = it },
                        onCreateTag   = onCreateTag,
                        startFolded   = true,
                    )
                } else {
                    androidx.compose.foundation.text.selection.SelectionContainer {
                        Text(
                            text  = note.text,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    note.tags?.takeIf { it.isNotBlank() }?.let { t ->
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text  = t.split(',', ' ').map { it.trim() }.filter { it.isNotBlank() }
                                .joinToString(" ") { "#$it" },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
                        )
                    }
                }
                if (note.inRoomOnly) {
                    TextButton(onClick = { onReleaseToGeneral() }) {
                        EuLabel("Show in general too")
                    }
                }
                if (editing) {
                    TextButton(onClick = { if (confirmDelete) onDelete() else confirmDelete = true }) {
                        Text(
                            text  = if (confirmDelete) "Tap again — marks deleted, never erased"
                                    else "Delete note",
                            color = MaterialTheme.colorScheme.error,
                            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        },
        confirmButton    = {
            if (editing) {
                TextButton(onClick = { onSave(text, tags) }) { EuLabel("Save") }
            } else {
                TextButton(onClick = {
                    if (lockRequired) lockPrompt = true else editing = true
                }) { EuLabel("Edit") }
            }
        },
        dismissButton    = {
            TextButton(onClick = onDismiss) { EuLabel(if (editing) "Cancel" else "Close") }
        },
    )
}

/** Tag chips beyond this collapse behind "+ n more". */
private const val TAGS_COLLAPSE_AT = 12
