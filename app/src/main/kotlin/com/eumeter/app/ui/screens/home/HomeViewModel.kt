package com.eumeter.app.ui.screens.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.PanelWithMetrics
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.PanelRepository
import com.eumeter.app.domain.usecase.LogMetricEntryUseCase
import com.eumeter.app.domain.usecase.ObservePanelsWithLatestEntriesUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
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
) : ViewModel() {

    private val _uiState = MutableStateFlow<HomeUiState>(HomeUiState.Loading)
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    /** All non-archived metrics, for the panel-edit compound picker. */
    val allMetrics: StateFlow<List<Metric>> = metricRepository.observeActive()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        viewModelScope.launch {
            observePanels()
                .catch { e -> _uiState.value = HomeUiState.Error(e.message ?: "Unknown error") }
                .collect { panels ->
                    _uiState.value = HomeUiState.Success(panels)
                }
        }
    }

    /**
     * Log a boolean value.
     * If [explicitValue] is non-null, log that value directly (for split-tap).
     * If null, toggle the current value (for simple whole-panel tap).
     */
    fun tapBoolean(metricId: Long, currentValue: Boolean?, explicitValue: Boolean? = null) {
        viewModelScope.launch {
            val next = explicitValue ?: !(currentValue ?: false)
            logMetricEntry(metricId = metricId, valueBool = next)
            markRecentlyLogged(metricId)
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
            val acc    = incrementQueue.remove(metricId) ?: return@launch
            val latest = metricRepository.getLatestEntry(metricId)?.valueInt ?: (currentInt ?: 0L)
            logMetricEntry(metricId = metricId, valueInt = latest + acc)
            markRecentlyLogged(metricId)
            incrementJobs.remove(metricId)
        }
    }

    fun tapIncrementNumeric(metricId: Long, currentNumeric: Double?, increment: Double = 1.0) {
        incrementNumQueue[metricId] = (incrementNumQueue[metricId] ?: 0.0) + increment
        incrementNumJobs[metricId]?.cancel()
        incrementNumJobs[metricId] = viewModelScope.launch {
            delay(50L)
            val acc    = incrementNumQueue.remove(metricId) ?: return@launch
            val latest = metricRepository.getLatestEntry(metricId)?.valueNumeric ?: (currentNumeric ?: 0.0)
            logMetricEntry(metricId = metricId, valueNumeric = latest + acc)
            markRecentlyLogged(metricId)
            incrementNumJobs.remove(metricId)
        }
    }

    fun logString(metricId: Long, text: String) {
        viewModelScope.launch {
            logMetricEntry(metricId = metricId, valueText = text)
            markRecentlyLogged(metricId)
        }
    }

    fun logMultipleChoice(metricId: Long, selected: String) {
        viewModelScope.launch {
            logMetricEntry(metricId = metricId, valueText = selected)
            markRecentlyLogged(metricId)
        }
    }

    fun logNumericValue(metricId: Long, value: Double) {
        viewModelScope.launch {
            logMetricEntry(metricId = metricId, valueNumeric = value)
            markRecentlyLogged(metricId)
        }
    }

    fun logIntValue(metricId: Long, value: Long) {
        viewModelScope.launch {
            logMetricEntry(metricId = metricId, valueInt = value)
            markRecentlyLogged(metricId)
        }
    }

    fun removePanel(panelId: Long) {
        viewModelScope.launch {
            val panel = panelRepository.getPanelById(panelId) ?: return@launch
            panelRepository.deletePanel(panel)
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

    fun updatePanelMetrics(panelId: Long, metricIds: List<Long>) {
        viewModelScope.launch {
            panelRepository.updatePanelMetrics(panelId, metricIds)
        }
    }

    fun updatePanelDisplayConfig(panelId: Long, displayConfig: String) {
        viewModelScope.launch {
            val panel = panelRepository.getPanelById(panelId) ?: return@launch
            panelRepository.updatePanel(panel.copy(displayConfig = displayConfig))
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
            if (s.isInteger) logMetricEntry(metricId = s.metricId, valueInt = s.value.toLong())
            else             logMetricEntry(metricId = s.metricId, valueNumeric = s.value.toDouble())
            markRecentlyLogged(s.metricId)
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
                    if (metric?.inputType == Metric.InputType.NUMERIC)
                        logMetricEntry(metricId = metricId, valueNumeric = secs.toDouble())
                    else
                        logMetricEntry(metricId = metricId, valueInt = secs)
                    markRecentlyLogged(metricId)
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
            if (metric?.inputType == Metric.InputType.NUMERIC)
                logMetricEntry(metricId = metricId, valueNumeric = seconds.toDouble())
            else
                logMetricEntry(metricId = metricId, valueInt = seconds)
            markRecentlyLogged(metricId)
        }
    }

    fun resetTimer(metricId: Long) {
        timerJobs[metricId]?.cancel()
        timerJobs.remove(metricId)
        _timerStates.value = _timerStates.value - metricId
    }

    // ── Manual numeric entry ────────────────────────────────────────────────

    data class ManualEntryState(
        val metricId  : Long,
        val isInteger : Boolean,
        val unit      : String,
        val current   : String,
        val parseError: Boolean = false,
    )

    private val _manualEntryState = MutableStateFlow<ManualEntryState?>(null)
    val manualEntryState: StateFlow<ManualEntryState?> = _manualEntryState.asStateFlow()

    fun activateManualEntry(metricId: Long, isInteger: Boolean, unit: String, currentValue: String) {
        _manualEntryState.value = ManualEntryState(metricId, isInteger, unit, currentValue)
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
            if (s.isInteger) logMetricEntry(metricId = s.metricId, valueInt = longVal!!)
            else             logMetricEntry(metricId = s.metricId, valueNumeric = doubleVal!!)
            markRecentlyLogged(s.metricId)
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

    private fun markRecentlyLogged(metricId: Long) {
        _recentlyLoggedMetricIds.value = _recentlyLoggedMetricIds.value + metricId
        recentlyLoggedJobs[metricId]?.cancel()
        recentlyLoggedJobs[metricId] = viewModelScope.launch {
            delay(1500L)
            _recentlyLoggedMetricIds.value = _recentlyLoggedMetricIds.value - metricId
            recentlyLoggedJobs.remove(metricId)
        }
    }
}
