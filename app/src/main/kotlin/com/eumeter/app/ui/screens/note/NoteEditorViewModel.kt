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
) : ViewModel() {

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

    // Saves are fire-and-forget and must survive the screen being popped
    // (the last save often fires from onDispose, moments before this
    // ViewModel is cleared and viewModelScope is cancelled). Main.immediate
    // keeps launch order == timestamp order, so the newest doc always wins
    // as the metric's latest entry.
    private val saveScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val isDirty: Boolean get() = buildDoc(_pages.value) != savedContent

    init {
        viewModelScope.launch {
            _metric.value = metricRepository.getMetricById(metricId)
            val text = metricRepository.getLatestEntry(metricId)?.valueText ?: ""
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
        if (doc == savedContent) return
        savedContent = doc
        saveScope.launch { logMetricEntry(metricId, valueText = doc) }
    }

    fun saveIfDirty() {
        if (isDirty) save()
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
