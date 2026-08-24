package com.eumeter.app.ui.screens.note

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eumeter.app.domain.model.Metric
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

@HiltViewModel
class NoteEditorViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val metricRepository: MetricRepository,
    private val logMetricEntry: LogMetricEntryUseCase,
    private val tagRepository: com.eumeter.app.domain.repository.TagRepository,
) : ViewModel() {

    fun addTag(name: String) {
        viewModelScope.launch { tagRepository.insert(name) }
    }

    val availableTagNames: StateFlow<List<String>> = tagRepository.observeAll()
        .let { flow ->
            kotlinx.coroutines.flow.MutableStateFlow(emptyList<String>()).also { state ->
                viewModelScope.launch { flow.collect { state.value = it } }
            }
        }

    val metricId: Long = checkNotNull(savedStateHandle["metricId"])

    private val _metric = MutableStateFlow<Metric?>(null)
    val metric: StateFlow<Metric?> = _metric.asStateFlow()

    private val _pages = MutableStateFlow(listOf(NotePage("", "")))
    val pages: StateFlow<List<NotePage>> = _pages.asStateFlow()

    private val _selectedPageIndex = MutableStateFlow(0)
    val selectedPageIndex: StateFlow<Int> = _selectedPageIndex.asStateFlow()

    // True only once the note's text has actually been loaded from the DB.
    // The UI must gate its open-time focus/scroll-to-end on THIS — _pages
    // starts with a placeholder page, so pages.isNotEmpty() is true before
    // the content exists (that bug left the view scrolled to the top).
    private val _contentLoaded = MutableStateFlow(false)
    val contentLoaded: StateFlow<Boolean> = _contentLoaded.asStateFlow()

    private var savedContent: String = ""

    // ── Period tags ─────────────────────────────────────────────────────────
    // Tags that ride THIS period's note: stored on every version row saved
    // while the period is open, so the content logged at the next reset
    // carries them — and the reset row that follows carries none, which is
    // exactly what makes them period-scoped. Nothing sticky, nothing manual.
    private val _periodTags = MutableStateFlow<String?>(null)
    val periodTags: StateFlow<String?> = _periodTags.asStateFlow()
    private var tagsDirty = false

    fun setPeriodTags(tags: String?) {
        _periodTags.value = tags?.takeIf { it.isNotBlank() }
        tagsDirty = true
    }

    // ── Entry name ──────────────────────────────────────────────────────────
    // A resetting note's CURRENT entry can carry its own name (an essay's
    // title, a report's heading) — the metric is "Essays", each period's
    // entry is its own piece. Stored on every version row (entry.note) and
    // gone after reset, exactly like period tags.
    private val _entryName = MutableStateFlow<String?>(null)
    val entryName: StateFlow<String?> = _entryName.asStateFlow()

    fun setEntryName(name: String?) {
        // Stored RAW while typing (a trim here would eat the space the user
        // just typed); trimmed once at save time.
        _entryName.value = name?.takeIf { it.isNotBlank() }
        tagsDirty = true
    }

    // Saves are fire-and-forget and must survive the screen being popped
    // (the last save often fires from onDispose, moments before this
    // ViewModel is cleared and viewModelScope is cancelled). A SINGLE-LANE
    // background dispatcher keeps launch order == save order (newest doc
    // wins) WITHOUT touching the main thread — the old Main.immediate lane
    // ran DB work during composition teardown, exactly when leaving a room
    // is busiest.
    @OptIn(ExperimentalCoroutinesApi::class)
    private val saveScope =
        CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))

    val isDirty: Boolean get() = buildDoc(_pages.value) != savedContent || tagsDirty

    init {
        viewModelScope.launch {
            _metric.value = metricRepository.getMetricById(metricId)
            val latest = metricRepository.getLatestEntry(metricId)
            val text = latest?.valueText ?: ""
            // A reset row as the latest entry = a fresh period = fresh tags/name.
            _periodTags.value = latest?.takeIf { !it.isReset }?.tags
            _entryName.value  = latest?.takeIf { !it.isReset }?.note
            savedContent = text
            _pages.value = parsePages(text)
            _contentLoaded.value = true
        }
    }

    /** Switching pages persists pending edits — autosave, no save/discard ceremony. */
    fun selectPage(index: Int) {
        saveIfDirty()
        _selectedPageIndex.value = index.coerceIn(0, _pages.value.lastIndex)
    }

    fun updateCurrentPage(newText: String) {
        val idx = _selectedPageIndex.value
        _pages.value = _pages.value.toMutableList().also { it[idx] = it[idx].copy(content = newText) }
    }

    fun addPage(name: String) {
        saveIfDirty()
        _pages.value = _pages.value + NotePage(name.trim(), "")
        _selectedPageIndex.value = _pages.value.lastIndex
    }

    fun save() {
        val doc = buildDoc(_pages.value)
        if (doc == savedContent && !tagsDirty) return
        savedContent = doc
        tagsDirty = false
        saveScope.launch {
            logMetricEntry(
                metricId,
                valueText = doc,
                tags      = _periodTags.value,
                note      = _entryName.value?.trim()?.takeIf { it.isNotBlank() },
            )
        }
    }

    fun saveIfDirty() {
        if (isDirty) save()
    }

    // ── Submit ──────────────────────────────────────────────────────────────
    /**
     * SUBMIT: log the current content as this entry's final version, then a
     * submit row — a reset row marked "submit", so every period-boundary
     * mechanism (illumination, projections, backup) treats it exactly like an
     * automatic reset — and clear for the next entry. [pageIndex] null = all
     * pages; a single page's submit carries the OTHER pages forward unchanged
     * (the to-do carry-over pattern). Title and period tags ride the
     * submitted version and start fresh, same as at a period boundary.
     */
    fun submit(pageIndex: Int?) {
        val pagesNow = _pages.value
        val doc = buildDoc(pagesNow)
        if (doc.isBlank()) return
        val remainderPages =
            if (pageIndex == null) listOf(NotePage("", ""))
            else pagesNow.mapIndexed { i, p -> if (i == pageIndex) p.copy(content = "") else p }
        val remainder = if (pageIndex == null) null
            else buildDoc(remainderPages).takeIf { it.isNotBlank() }
        val tags = _periodTags.value
        val name = _entryName.value?.trim()?.takeIf { it.isNotBlank() }
        _periodTags.value = null
        _entryName.value  = null
        tagsDirty = false
        _pages.value = remainderPages
        _selectedPageIndex.value = _selectedPageIndex.value.coerceIn(0, remainderPages.lastIndex)
        savedContent = remainder ?: ""
        saveScope.launch {
            logMetricEntry(metricId, valueText = doc, tags = tags, note = name)
            val t = System.currentTimeMillis()
            metricRepository.insertEntry(
                com.eumeter.app.domain.model.MetricEntry(
                    metricId  = metricId,
                    timestamp = t + 1,
                    isReset   = true,
                    note      = "submit",
                ),
            )
            remainder?.let {
                metricRepository.insertEntry(
                    com.eumeter.app.domain.model.MetricEntry(
                        metricId  = metricId,
                        timestamp = t + 2,
                        valueText = it,
                    ),
                )
            }
        }
    }

    // ── History ─────────────────────────────────────────────────────────────
    // Everything is logged anyway — let the user SEE it from inside the note:
    // edit versions, and submits (manual ones plus period resets, which are
    // automatic submits of whatever stood at the boundary).
    private val _history = MutableStateFlow<List<com.eumeter.app.domain.model.MetricEntry>?>(null)
    val history: StateFlow<List<com.eumeter.app.domain.model.MetricEntry>?> = _history.asStateFlow()

    fun loadHistory() {
        viewModelScope.launch(Dispatchers.Default) {
            _history.value = metricRepository
                .getRawEntriesInRange(metricId, 0, Long.MAX_VALUE)
                .sortedByDescending { it.timestamp }
        }
    }

    /** Drops everything since the last save — the explicit Discard button's action. */
    fun discardEdits() {
        _pages.value = parsePages(savedContent)
        _selectedPageIndex.value = _selectedPageIndex.value.coerceIn(0, _pages.value.lastIndex)
    }
}

data class NotePage(val name: String, val content: String)

internal fun parsePages(markdown: String): List<NotePage> {
    if (markdown.isBlank()) return listOf(NotePage("", ""))

    val lines = markdown.lines()
    val headingIndices = lines.indices.filter { lines[it].startsWith("## ") }

    if (headingIndices.isEmpty()) return listOf(NotePage("", markdown))

    return buildList {
        val beforeFirst = lines.take(headingIndices.first()).joinToString("\n").trim()
        if (beforeFirst.isNotBlank()) add(NotePage("", beforeFirst))

        headingIndices.forEachIndexed { i, headIdx ->
            val name = lines[headIdx].removePrefix("## ").trim()
            val end = if (i + 1 < headingIndices.size) headingIndices[i + 1] else lines.size
            val content = lines.subList(headIdx + 1, end).joinToString("\n").trim()
            add(NotePage(name, content))
        }
    }.ifEmpty { listOf(NotePage("", "")) }
}

internal fun buildDoc(pages: List<NotePage>): String = buildString {
    pages.forEachIndexed { i, page ->
        if (page.name.isNotBlank()) append("## ${page.name}\n")
        if (page.content.isNotBlank()) append(page.content)
        if (i < pages.lastIndex) append("\n\n")
    }
}
