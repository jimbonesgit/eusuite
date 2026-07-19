package com.eumeter.app.ui.screens.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.Panel
import com.eumeter.app.domain.model.PanelWithMetrics
import com.eumeter.app.domain.model.allMetricIds
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.PanelRepository
import com.eumeter.app.domain.usecase.LogMetricEntryUseCase
import com.eumeter.app.domain.usecase.ObservePanelsWithLatestEntriesUseCase
import com.eumeter.app.domain.usecase.ResetMetricsUseCase
import com.eumeter.app.ui.EntryUndoStore
import com.eumeter.app.ui.util.label
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.json.JSONObject
import javax.inject.Inject

sealed class HomeUiState {
    data object Loading : HomeUiState()
    data class  Success(val panels: List<PanelWithMetrics>) : HomeUiState()
    data class  Error(val message: String) : HomeUiState()
}

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val observePanels: ObservePanelsWithLatestEntriesUseCase,
    private val logMetricEntry: LogMetricEntryUseCase,
    private val panelRepository: PanelRepository,
    private val metricRepository: MetricRepository,
    private val entryUndoStore: EntryUndoStore,
    private val resetMetrics: ResetMetricsUseCase,
) : ViewModel() {

    private val _uiState = MutableStateFlow<HomeUiState>(HomeUiState.Loading)
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    /** All non-archived metrics, for the panel-edit compound picker. */
    val allMetrics: StateFlow<List<Metric>> = metricRepository.observeActive()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // ── Home pages ──────────────────────────────────────────────────────────────
    // Pages exist implicitly as the distinct Panel.gridPage values (see Panel).
    // currentPage holds the page VALUE being viewed, not a list index.

    // ── Page-edge drop-zone indicator ───────────────────────────────────────
    // null = no panel drag in flight; -1 / +1 = drag hovering the left/right
    // edge; 0 = drag in flight, no edge hovered. Hoisted here so HomeScreen can
    // render the full-screen-height edge bars regardless of which per-page grid
    // instance owns the drag gesture.
    private val _dragEdgeDir = MutableStateFlow<Int?>(null)
    val dragEdgeDir: StateFlow<Int?> = _dragEdgeDir.asStateFlow()
    fun setDragEdgeDir(dir: Int?) { _dragEdgeDir.value = dir }

    init {
        // Empty child panels self-remove: when every metric of a nested panel
        // has been archived/deleted and no nested children remain, the shell is
        // dead weight inside its parent folder — delete it. Spacer panels are
        // exempt (deliberately metric-less). Runs on every panels emission and
        // converges: each deletion triggers a re-emission without that panel.
        viewModelScope.launch {
            panelRepository.observePanelsWithMetrics().collect { tops ->
                fun emptyChildren(pwm: PanelWithMetrics): List<PanelWithMetrics> =
                    pwm.childPanels.flatMap { emptyChildren(it) } +
                        pwm.childPanels.filter { child ->
                            child.metrics.isEmpty() && child.childPanels.isEmpty() &&
                                !runCatching {
                                    JSONObject(child.panel.displayConfig).optBoolean("spacer", false)
                                }.getOrDefault(false)
                        }
                tops.flatMap { emptyChildren(it) }.forEach { empty ->
                    panelRepository.deletePanel(empty.panel)
                }
            }
        }
    }

    private val _currentPage = MutableStateFlow(0)
    val currentPage: StateFlow<Int> = _currentPage.asStateFlow()

    fun setCurrentPage(page: Int) { _currentPage.value = page }

    /** Distinct sorted pages of the given top-level panel list (always contains 0). */
    fun pagesOf(panels: List<PanelWithMetrics>): List<Int> =
        (panels.map { it.panel.gridPage } + 0).distinct().sorted()

    /** Swipe navigation: step to the adjacent existing page in [direction] (±1), if any. */
    fun stepPage(direction: Int) {
        val panels = (_uiState.value as? HomeUiState.Success)?.panels ?: return
        val pages  = pagesOf(panels)
        val cur    = _currentPage.value
        val target = if (direction > 0) pages.firstOrNull { it > cur } else pages.lastOrNull { it < cur }
        if (target != null) _currentPage.value = target
    }

    /**
     * Edge-drop while dragging: moves [panelId] to the adjacent page in
     * [direction] (±1) — the next existing page, or a brand-new page beyond the
     * current extreme — placing it at the first free cell that fits its span.
     * The view follows the panel to its new page.
     */
    fun movePanelToAdjacentPage(panelId: Long, direction: Int) {
        viewModelScope.launch {
            val panel     = panelRepository.getPanelById(panelId) ?: return@launch
            val allPanels = panelRepository.observePanelsWithMetrics().first()
            val pages     = pagesOf(allPanels)
            val cur       = panel.gridPage
            val target    = if (direction > 0) pages.firstOrNull { it > cur } ?: (pages.max() + 1)
                            else                pages.lastOrNull  { it < cur } ?: (pages.min() - 1)
            val occupied = buildSet<Pair<Int, Int>> {
                allPanels.forEach { pwm ->
                    if (pwm.panel.gridPage != target || pwm.panel.id == panelId) return@forEach
                    for (r in 0 until pwm.panel.gridRowSpan)
                        for (c in 0 until pwm.panel.gridColSpan)
                            add((pwm.panel.gridCol + c) to (pwm.panel.gridRow + r))
                }
            }
            val cs = panel.gridColSpan
            val rs = panel.gridRowSpan
            var freeCol = 0; var freeRow = 0
            outer@ for (row in 0..999) {
                for (col in 0..(com.eumeter.app.ui.components.grid.GRID_COLUMNS - cs)) {
                    val fits = (0 until rs).all { dr -> (0 until cs).all { dc -> ((col + dc) to (row + dr)) !in occupied } }
                    if (fits) { freeCol = col; freeRow = row; break@outer }
                }
            }
            panelRepository.updatePanel(panel.copy(gridPage = target, gridCol = freeCol, gridRow = freeRow))
            _currentPage.value = target
        }
    }

    init {
        viewModelScope.launch {
            observePanels()
                .catch { e -> _uiState.value = HomeUiState.Error(e.message ?: "Unknown error") }
                .collect { panels ->
                    _uiState.value = HomeUiState.Success(panels)
                }
        }
        viewModelScope.launch {
            while (true) {
                resetMetrics()
                delay(60_000L)
            }
        }
    }

    /**
     * Log a boolean value.
     * If [explicitValue] is non-null, log that value directly (for split-tap).
     * If null, toggle the current value (for simple whole-panel tap).
     *
     * [currentValue] is only a hint from the UI closure. It can be stale
     * because panelGestures' pointerInput captures the first composition's
     * lambda (key = metric.id to "toggle" doesn't restart between recompositions),
     * so subsequent taps would re-read the original snapshot. We re-query the
     * latest entry from the repo to guarantee a true toggle each tap — same
     * pattern as tapIncrement / tapIncrementNumeric.
     */
    fun tapBoolean(metricId: Long, currentValue: Boolean?, explicitValue: Boolean? = null) {
        viewModelScope.launch {
            val latest = metricRepository.getLatestEntry(metricId)?.valueBool ?: currentValue
            val next   = explicitValue ?: !(latest ?: false)
            val entryId = logMetricEntry(metricId = metricId, valueBool = next)
            markRecentlyLogged(metricId, entryId)
        }
    }

    // Coalescing accumulators for tap-increment. Rapid taps accumulate into a single DB
    // write after a 50 ms debounce, preventing double-log when Flow hasn't re-emitted yet.
    private val incrementQueue    = mutableMapOf<Long, Long>()
    private val incrementNumQueue = mutableMapOf<Long, Double>()
    private val incrementJobs     = mutableMapOf<Long, Job>()
    private val incrementNumJobs  = mutableMapOf<Long, Job>()

    fun tapIncrement(metricId: Long, currentInt: Long?, increment: Long = 1L) {
        incrementQueue[metricId] = (incrementQueue[metricId] ?: 0L) + increment
        incrementJobs[metricId]?.cancel()
        incrementJobs[metricId] = viewModelScope.launch {
            delay(50L)
            val acc      = incrementQueue.remove(metricId) ?: return@launch
            val metric   = metricRepository.getMetricById(metricId)
            val isAccum  = try {
                JSONObject(metric?.config ?: "{}").optBoolean("accumulate", metric?.inputType == Metric.InputType.INTEGER)
            } catch (_: Exception) { false }
            val valueInt = if (isAccum) acc else {
                val latest = metricRepository.getLatestEntry(metricId)?.valueInt ?: (currentInt ?: 0L)
                latest + acc
            }
            val entryId = logMetricEntry(metricId = metricId, valueInt = valueInt)
            markRecentlyLogged(metricId, entryId)
            incrementJobs.remove(metricId)
        }
    }

    fun tapIncrementNumeric(metricId: Long, currentNumeric: Double?, increment: Double = 1.0) {
        incrementNumQueue[metricId] = (incrementNumQueue[metricId] ?: 0.0) + increment
        incrementNumJobs[metricId]?.cancel()
        incrementNumJobs[metricId] = viewModelScope.launch {
            delay(50L)
            val acc         = incrementNumQueue.remove(metricId) ?: return@launch
            val metric      = metricRepository.getMetricById(metricId)
            val isAccum     = try {
                JSONObject(metric?.config ?: "{}").optBoolean("accumulate", false)
            } catch (_: Exception) { false }
            val valueNumeric = if (isAccum) acc else {
                val latest = metricRepository.getLatestEntry(metricId)?.valueNumeric ?: (currentNumeric ?: 0.0)
                latest + acc
            }
            val entryId = logMetricEntry(metricId = metricId, valueNumeric = valueNumeric)
            markRecentlyLogged(metricId, entryId)
            incrementNumJobs.remove(metricId)
        }
    }

    fun logString(metricId: Long, text: String) {
        viewModelScope.launch {
            val entryId = logMetricEntry(metricId = metricId, valueText = text)
            markRecentlyLogged(metricId, entryId)
        }
    }

    fun logMultipleChoice(metricId: Long, selected: String) {
        viewModelScope.launch {
            val entryId = logMetricEntry(metricId = metricId, valueText = selected)
            markRecentlyLogged(metricId, entryId)
        }
    }

    fun logNumericValue(metricId: Long, value: Double) {
        viewModelScope.launch {
            val entryId = logMetricEntry(metricId = metricId, valueNumeric = value)
            markRecentlyLogged(metricId, entryId)
        }
    }

    fun logIntValue(metricId: Long, value: Long) {
        viewModelScope.launch {
            val entryId = logMetricEntry(metricId = metricId, valueInt = value)
            markRecentlyLogged(metricId, entryId)
        }
    }

    /**
     * Snapshot of a recently removed panel so the user can undo the deletion.
     * Captures both the [Panel] (for grid placement) and the metric IDs that
     * were assigned to it so re-insert restores the original metric set.
     * [archivedMetricIds] holds metrics that were auto-archived as part of the
     * deletion (because they had no other home panel) — undo must unarchive them.
     */
    data class RemovedPanelSnapshot(
        val panel: Panel,
        val metricIds: List<Long>,
        val archivedMetricIds: List<Long> = emptyList(),
    )

    private val _lastRemovedPanel = MutableStateFlow<RemovedPanelSnapshot?>(null)
    val lastRemovedPanel: StateFlow<RemovedPanelSnapshot?> = _lastRemovedPanel.asStateFlow()

    fun removePanel(panelId: Long) {
        viewModelScope.launch {
            val allPanels = panelRepository.observePanelsWithMetrics().first()
            val pwm = allPanels.firstOrNull { it.panel.id == panelId } ?: return@launch
            // Collect ALL metric IDs in this panel's subtree (direct + nested children).
            val idsInSubtree = pwm.allMetricIds()
            // Metrics that exist in at least one other panel (including other nested panels)
            // should NOT be archived — only true orphans.
            val idsInOtherPanels = allPanels.filter { it.panel.id != panelId }.allMetricIds()
            val toArchive = (idsInSubtree - idsInOtherPanels).toList()
            _lastRemovedPanel.value = RemovedPanelSnapshot(
                panel             = pwm.panel,
                metricIds         = pwm.metrics.map { it.id },
                archivedMetricIds = toArchive,
            )
            panelRepository.deletePanel(pwm.panel)
            toArchive.forEach { metricRepository.setArchived(it, true) }
        }
    }

    /** Re-inserts the most recently removed panel with its original metrics. */
    fun undoLastRemove() {
        val snap = _lastRemovedPanel.value ?: return
        _lastRemovedPanel.value = null
        viewModelScope.launch {
            snap.archivedMetricIds.forEach { metricRepository.setArchived(it, false) }
            panelRepository.insertPanel(snap.panel, snap.metricIds)
        }
    }

    /** Clears the pending remove-undo without restoring. */
    fun clearRemoveUndo() { _lastRemovedPanel.value = null }

    /** Removes metricId from the compound panel and creates a new standalone panel for it. */
    fun splitMetricFromPanel(panelId: Long, metricId: Long) {
        viewModelScope.launch {
            val allPanels = panelRepository.observePanelsWithMetrics().first()
            val pwm = allPanels.firstOrNull { it.panel.id == panelId } ?: return@launch
            val remaining = pwm.metrics.map { it.id }.filter { it != metricId }
            if (remaining.isNotEmpty()) {
                panelRepository.updatePanelMetrics(panelId, remaining)
            } else {
                // Last metric: can't split — leave the panel as-is.
                return@launch
            }
            // Find the first free 2×2 block on the source panel's home page.
            val occupied = buildSet<Pair<Int, Int>> {
                allPanels.forEach { p ->
                    if (p.panel.gridPage != pwm.panel.gridPage) return@forEach
                    for (r in 0 until p.panel.gridRowSpan)
                        for (c in 0 until p.panel.gridColSpan)
                            add((p.panel.gridCol + c) to (p.panel.gridRow + r))
                }
            }
            var col = 0; var row = 0
            outer@ for (r in 0..999) {
                for (c in 0 until com.eumeter.app.ui.components.grid.GRID_COLUMNS step 2) {
                    if ((c to r) !in occupied && (c + 1 to r) !in occupied
                        && (c to r + 1) !in occupied && (c + 1 to r + 1) !in occupied
                    ) { col = c; row = r; break@outer }
                }
            }
            panelRepository.insertPanel(
                Panel(
                    gridCol     = col,
                    gridRow     = row,
                    gridColSpan = 2,
                    gridRowSpan = 2,
                    gridPage    = pwm.panel.gridPage,
                ),
                listOf(metricId),
            )
        }
    }

    fun updatePanelGrid(panelId: Long, col: Int, row: Int, colSpan: Int, rowSpan: Int) {
        viewModelScope.launch {
            val panel = panelRepository.getPanelById(panelId) ?: return@launch
            panelRepository.updatePanel(
                panel.copy(
                    gridCol     = col,
                    gridRow     = row,
                    gridColSpan = colSpan,
                    gridRowSpan = rowSpan,
                )
            )
        }
    }

    /**
     * Moves [draggingId] to the new grid position and bumps [displacedId] to the
     * first free cell that fits its span (accounting for [draggingId]'s new footprint).
     */
    fun movePanelWithDisplacement(
        draggingId : Long, newCol: Int, newRow: Int, newColSpan: Int, newRowSpan: Int,
        displacedId: Long,
    ) {
        viewModelScope.launch {
            val dragging  = panelRepository.getPanelById(draggingId)  ?: return@launch
            val displaced = panelRepository.getPanelById(displacedId) ?: return@launch
            // Occupancy is per home page: only panels sharing the dragging panel's page count.
            val allPanels = panelRepository.observePanelsWithMetrics().first()
                .filter { it.panel.gridPage == dragging.gridPage }
            // Occupied cells after the move: all panels except both actors, plus dragging's new footprint.
            val occupied = buildSet<Pair<Int, Int>> {
                allPanels.forEach { pwm ->
                    if (pwm.panel.id == draggingId || pwm.panel.id == displacedId) return@forEach
                    for (r in 0 until pwm.panel.gridRowSpan)
                        for (c in 0 until pwm.panel.gridColSpan)
                            add((pwm.panel.gridCol + c) to (pwm.panel.gridRow + r))
                }
                for (r in 0 until newRowSpan)
                    for (c in 0 until newColSpan)
                        add((newCol + c) to (newRow + r))
            }
            val cs = displaced.gridColSpan
            val rs = displaced.gridRowSpan
            // Find the free cell nearest to the displaced panel's current position.
            val dCol = displaced.gridCol
            val dRow = displaced.gridRow
            var freeCol = 0; var freeRow = 0
            var bestDist = Int.MAX_VALUE
            for (row in 0..999) {
                for (col in 0..(com.eumeter.app.ui.components.grid.GRID_COLUMNS - cs)) {
                    val fits = (0 until rs).all { dr -> (0 until cs).all { dc -> ((col + dc) to (row + dr)) !in occupied } }
                    if (fits) {
                        val dist = kotlin.math.abs(col - dCol) + kotlin.math.abs(row - dRow)
                        if (dist < bestDist) { bestDist = dist; freeCol = col; freeRow = row }
                        // Once rows are further than best, no closer cell exists below.
                        if (row - dRow > bestDist) break
                    }
                }
                if (row - dRow > bestDist) break
            }
            panelRepository.updatePanel(dragging.copy(gridCol = newCol, gridRow = newRow, gridColSpan = newColSpan, gridRowSpan = newRowSpan))
            panelRepository.updatePanel(displaced.copy(gridCol = freeCol, gridRow = freeRow))
        }
    }

    fun updatePanelMetrics(panelId: Long, metricIds: List<Long>) {
        viewModelScope.launch {
            panelRepository.updatePanelMetrics(panelId, metricIds)
        }
    }

    private data class MergeUndoState(
        val deletedPanel          : Panel,
        val deletedPanelMetricIds : List<Long>,
        val targetId              : Long,
        val targetOriginalMetricIds: List<Long>,
    )

    private var lastMergeUndo: MergeUndoState? = null

    /**
     * Merges all metrics from [movingId] into [targetId], then deletes [movingId].
     * Called when the user drag-drops a panel directly onto another with centers aligned.
     * Stores undo state so the action can be reversed via [undoLastMerge].
     *
     * If the moving panel is itself compound (has multiple metrics OR nested children),
     * it is nested inside the target instead of flat-merged.
     */
    fun mergePanelInto(movingId: Long, targetId: Long) {
        viewModelScope.launch {
            val allPwm    = panelRepository.observePanelsWithMetrics().first()
            val movingPwm = allPwm.firstOrNull { it.panel.id == movingId } ?: return@launch
            val targetPwm = allPwm.firstOrNull { it.panel.id == targetId } ?: return@launch

            val movingIsCompound = movingPwm.metrics.size > 1 || movingPwm.childPanels.isNotEmpty()
            if (movingIsCompound) {
                panelRepository.nestPanelInside(movingId, targetId)
                return@launch
            }

            lastMergeUndo = MergeUndoState(
                deletedPanel           = movingPwm.panel,
                deletedPanelMetricIds  = movingPwm.metrics.map { it.id },
                targetId               = targetId,
                targetOriginalMetricIds = targetPwm.metrics.map { it.id },
            )
            val combined  = (targetPwm.metrics.map { it.id } + movingPwm.metrics.map { it.id }).distinct()
            panelRepository.updatePanelMetrics(targetId, combined)
            val movingPanel = panelRepository.getPanelById(movingId) ?: return@launch
            panelRepository.deletePanel(movingPanel)
        }
    }

    /** Undoes the last compound (merge) action. No-op if there is nothing to undo. */
    fun undoLastMerge() {
        val undo = lastMergeUndo ?: return
        lastMergeUndo = null
        viewModelScope.launch {
            panelRepository.updatePanelMetrics(undo.targetId, undo.targetOriginalMetricIds)
            panelRepository.insertPanel(undo.deletedPanel, undo.deletedPanelMetricIds)
        }
    }

    /** Nest [childId] inside [parentId] as a sub-panel. */
    fun nestPanelInside(childId: Long, parentId: Long) {
        viewModelScope.launch { panelRepository.nestPanelInside(childId, parentId) }
    }

    /** Remove [childId] from its parent and return it to the home grid. */
    fun detachChildPanel(childId: Long) {
        viewModelScope.launch { panelRepository.detachChildPanel(childId) }
    }

    /** Persist a reordered folder — [metricPositions] and [childPositions] are (id, position) pairs. */
    fun updateFolderOrder(
        parentId        : Long,
        metricPositions : List<Pair<Long, Int>>,
        childPositions  : List<Pair<Long, Int>>,
    ) {
        viewModelScope.launch {
            panelRepository.updateFolderOrder(parentId, metricPositions, childPositions)
        }
    }

    fun updatePanelDisplayConfig(panelId: Long, displayConfig: String) {
        viewModelScope.launch {
            val panel = panelRepository.getPanelById(panelId) ?: return@launch
            panelRepository.updatePanel(panel.copy(displayConfig = displayConfig))
        }
    }

    /**
     * Resizes [panelId] to (finCs × finRs) and moves each displaced panel to its
     * pre-computed free cell.  [pushes] is a list of (displacedId, newCol, newRow).
     */
    fun resizePanelWithPush(
        panelId : Long, pcol  : Int, prow  : Int,
        finCs   : Int,  finRs : Int,
        pushes  : List<Triple<Long, Int, Int>>,
    ) {
        viewModelScope.launch {
            val panel = panelRepository.getPanelById(panelId) ?: return@launch
            panelRepository.updatePanel(panel.copy(gridCol = pcol, gridRow = prow, gridColSpan = finCs, gridRowSpan = finRs))
            pushes.forEach { (pushedId, newCol, newRow) ->
                val pushed = panelRepository.getPanelById(pushedId) ?: return@forEach
                panelRepository.updatePanel(pushed.copy(gridCol = newCol, gridRow = newRow))
            }
        }
    }

    // ── Slider overlay ─────────────────────────────────────────────────────────

    data class SliderState(
        val metricId : Long,
        val value    : Float,
        val min      : Float,
        val max      : Float,
        val isInteger: Boolean,
        val unit     : String,
    )

    private val _sliderState = MutableStateFlow<SliderState?>(null)
    val sliderState: StateFlow<SliderState?> = _sliderState.asStateFlow()

    fun activateSlider(metricId: Long, value: Float, min: Float, max: Float, isInteger: Boolean, unit: String) {
        _sliderState.value = SliderState(metricId, value, min, max, isInteger, unit)
    }

    fun updateSlider(value: Float) {
        _sliderState.value = _sliderState.value?.copy(value = value)
    }

    fun commitSlider() {
        val s = _sliderState.value ?: return
        _sliderState.value = null
        viewModelScope.launch {
            val entryId = if (s.isInteger) logMetricEntry(metricId = s.metricId, valueInt = s.value.toLong())
                          else             logMetricEntry(metricId = s.metricId, valueNumeric = s.value.toDouble())
            markRecentlyLogged(s.metricId, entryId)
        }
    }

    fun cancelSlider() {
        _sliderState.value = null
    }

    /** Dismiss the slider overlay without logging. Called by the in-panel gesture after it
     *  has already logged via onSliderRelease, so the overlay doesn't stay on screen. */
    fun dismissSlider() {
        _sliderState.value = null
    }

    // ── Timer/stopwatch state (one per metricId) ────────────────────────────

    data class TimerState(
        val isRunning  : Boolean = false,
        val elapsedMs  : Long    = 0L,
        val targetMs   : Long?   = null,   // non-null = countdown mode
    )

    private val _timerStates = MutableStateFlow<Map<Long, TimerState>>(emptyMap())
    val timerStates: StateFlow<Map<Long, TimerState>> = _timerStates.asStateFlow()

    private val _countdownFinished = MutableSharedFlow<Long>(extraBufferCapacity = 1)
    /** Emits the metricId each time a countdown reaches zero and auto-logs. */
    val countdownFinished: SharedFlow<Long> = _countdownFinished.asSharedFlow()

    private val timerJobs = mutableMapOf<Long, Job>()

    fun startTimer(metricId: Long, targetMs: Long? = null) {
        val current = _timerStates.value[metricId] ?: TimerState(targetMs = targetMs)
        _timerStates.value = _timerStates.value + (metricId to current.copy(isRunning = true, targetMs = targetMs ?: current.targetMs))
        timerJobs[metricId]?.cancel()
        timerJobs[metricId] = viewModelScope.launch {
            while (true) {
                delay(1000L)
                val s = _timerStates.value[metricId] ?: break
                if (!s.isRunning) break
                val newElapsed = s.elapsedMs + 1000L
                val target     = s.targetMs
                if (target != null && newElapsed >= target) {
                    // Countdown complete — auto-log and stop
                    _timerStates.value = _timerStates.value + (metricId to s.copy(isRunning = false, elapsedMs = target))
                    val metric = metricRepository.getMetricById(metricId)
                    val secs   = target / 1000L
                    val entryId = if (metric?.inputType == Metric.InputType.NUMERIC)
                        logMetricEntry(metricId = metricId, valueNumeric = secs.toDouble())
                    else
                        logMetricEntry(metricId = metricId, valueInt = secs)
                    markRecentlyLogged(metricId, entryId)
                    _countdownFinished.tryEmit(metricId)
                    timerJobs.remove(metricId)
                    break
                }
                _timerStates.value = _timerStates.value + (metricId to s.copy(elapsedMs = newElapsed))
            }
        }
    }

    fun pauseTimer(metricId: Long) {
        timerJobs[metricId]?.cancel()
        timerJobs.remove(metricId)
        val s = _timerStates.value[metricId] ?: return
        _timerStates.value = _timerStates.value + (metricId to s.copy(isRunning = false))
    }

    fun stopAndLogTimer(metricId: Long) {
        timerJobs[metricId]?.cancel()
        timerJobs.remove(metricId)
        val s = _timerStates.value[metricId] ?: return
        val seconds = s.elapsedMs / 1000L
        _timerStates.value = _timerStates.value - metricId
        viewModelScope.launch {
            val metric = metricRepository.getMetricById(metricId)
            val entryId = if (metric?.inputType == Metric.InputType.NUMERIC)
                logMetricEntry(metricId = metricId, valueNumeric = seconds.toDouble())
            else
                logMetricEntry(metricId = metricId, valueInt = seconds)
            markRecentlyLogged(metricId, entryId)
        }
    }

    fun resetTimer(metricId: Long) {
        timerJobs[metricId]?.cancel()
        timerJobs.remove(metricId)
        _timerStates.value = _timerStates.value - metricId
    }

    // ── Manual numeric entry ────────────────────────────────────────────────

    data class ManualEntryState(
        val metricId   : Long,
        val isInteger  : Boolean,
        val unit       : String,
        val current    : String,
        val metricLabel: String = "",
        val parseError : Boolean = false,
    )

    private val _manualEntryState = MutableStateFlow<ManualEntryState?>(null)
    val manualEntryState: StateFlow<ManualEntryState?> = _manualEntryState.asStateFlow()

    fun activateManualEntry(metricId: Long, isInteger: Boolean, unit: String, currentValue: String) {
        val label = (_uiState.value as? HomeUiState.Success)
            ?.panels?.flatMap { it.metrics }?.firstOrNull { it.id == metricId }?.label() ?: ""
        _manualEntryState.value = ManualEntryState(metricId, isInteger, unit, currentValue, metricLabel = label)
    }

    fun commitManualEntry(text: String) {
        val s = _manualEntryState.value ?: return
        val longVal   = if (s.isInteger) text.toLongOrNull() else null
        val doubleVal = if (!s.isInteger) text.toDoubleOrNull() else null
        if ((s.isInteger && longVal == null) || (!s.isInteger && doubleVal == null)) {
            _manualEntryState.value = s.copy(parseError = true)
            return
        }
        _manualEntryState.value = null
        viewModelScope.launch {
            val entryId = if (s.isInteger) logMetricEntry(metricId = s.metricId, valueInt = longVal!!)
                          else             logMetricEntry(metricId = s.metricId, valueNumeric = doubleVal!!)
            markRecentlyLogged(s.metricId, entryId)
        }
    }

    fun cancelManualEntry() {
        _manualEntryState.value = null
    }

    // ── Edit mode ──────────────────────────────────────────────────────────

    private val _editModeActive = MutableStateFlow(false)
    val editModeActive: StateFlow<Boolean> = _editModeActive.asStateFlow()

    fun enterEditMode() { _editModeActive.value = true }
    fun exitEditMode()  { _editModeActive.value = false }

    // ── Recently-logged flash (for Track 7 illuminate-fade) ────────────────

    private val _recentlyLoggedMetricIds = MutableStateFlow<Set<Long>>(emptySet())
    val recentlyLoggedMetricIds: StateFlow<Set<Long>> = _recentlyLoggedMetricIds.asStateFlow()

    private val recentlyLoggedJobs = mutableMapOf<Long, Job>()

    private fun markRecentlyLogged(metricId: Long, entryId: Long) {
        recordLastEntry(metricId, entryId)
        _recentlyLoggedMetricIds.value = _recentlyLoggedMetricIds.value + metricId
        recentlyLoggedJobs[metricId]?.cancel()
        recentlyLoggedJobs[metricId] = viewModelScope.launch {
            // Just long enough for the snap-to-peak frame to register before
            // we hand off to the long fade. Keeping this near-zero means the
            // panel never "sits" at peak — it begins decaying immediately,
            // so a rapid follow-up tap still produces a perceptible flash.
            delay(50L)
            _recentlyLoggedMetricIds.value = _recentlyLoggedMetricIds.value - metricId
            recentlyLoggedJobs.remove(metricId)
        }
    }

    // ── Last-logged entry undo ─────────────────────────────────────────────
    // State lives in EntryUndoStore (singleton) so EumeterRoot can render
    // the chips above PulseOverlay without z-order issues. The store owns
    // per-chip coalescing and 4 s auto-expiry.

    private fun recordLastEntry(metricId: Long, entryId: Long) {
        viewModelScope.launch {
            val label = metricRepository.getMetricById(metricId)?.label() ?: ""
            entryUndoStore.appendPending(metricId, label, entryId)
        }
    }
}
