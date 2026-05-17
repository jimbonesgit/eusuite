package com.eumeter.app.ui.screens.log

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eumeter.app.data.local.SettingsDataStore
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.domain.model.Pulse
import com.eumeter.app.data.local.dao.HueDao
import com.eumeter.app.data.local.dao.NoteDao
import com.eumeter.app.data.local.entity.HueEntity
import com.eumeter.app.data.local.entity.NoteEntity
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.PulseRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

// ── Filters ───────────────────────────────────────────────────────────────────

sealed class LogFilter {
    data object All    : LogFilter()
    data object Pulses : LogFilter()
    data object Notes  : LogFilter()
    data object Hues   : LogFilter()
    data class  ByMetric(val metricId: Long, val name: String) : LogFilter()
}

// ── Log entry types ───────────────────────────────────────────────────────────

sealed class LogEntry {
    data class PulseLogEntry(val pulse: Pulse) : LogEntry()
    data class NoteLogEntry(val note: NoteEntity) : LogEntry()
    data class HueLogEntry(val hue: HueEntity) : LogEntry()
    data class MetricLogEntry(
        val entry      : MetricEntry,
        val metricName : String,
        val metric     : Metric,        // needed for grace window + input type
    ) : LogEntry()
}

data class LogDay(
    val dateLabel: String,
    val entries: List<LogEntry>,
)

sealed class LogUiState {
    data object Loading : LogUiState()
    data class Success(
        val days          : List<LogDay>,
        val metrics       : List<Metric>,   // for filter chips
        val filter        : LogFilter,
        val expandedKey   : String?,        // "$type-$id" of expanded entry
        val pendingLockKey: String?,        // confirmation dialog pending key
    ) : LogUiState()
    data class Error(val message: String) : LogUiState()
}

// ── ViewModel ─────────────────────────────────────────────────────────────────

@HiltViewModel
class LogViewModel @Inject constructor(
    private val pulseRepository : PulseRepository,
    private val metricRepository: MetricRepository,
    private val noteDao         : NoteDao,
    private val hueDao          : HueDao,
    private val settings        : SettingsDataStore,
) : ViewModel() {

    // Expose pulse grace window as a StateFlow so LogScreen can use the live setting.
    val pulseGraceMs: StateFlow<Long> = settings.pulseGraceMinutes
        .map { it.toLong() * 60_000L }
        .stateIn(viewModelScope, SharingStarted.Eagerly, 5 * 60_000L)

    private val _uiState = MutableStateFlow<LogUiState>(LogUiState.Loading)
    val uiState: StateFlow<LogUiState> = _uiState.asStateFlow()

    private val _filter = MutableStateFlow<LogFilter>(LogFilter.All)

    /** Single state for expanded/pending-lock to eliminate the race between combine and a
     *  separate patch coroutine. Both are now driven by the same combine flow. */
    private data class Interaction(val expandedKey: String?, val pendingLockKey: String?)
    private val _interaction = MutableStateFlow(Interaction(null, null))

    private val dateFormat = SimpleDateFormat("EEEE, d MMMM", Locale.getDefault())

    init {
        viewModelScope.launch {
            combine(
                combine(
                    pulseRepository.observeAll(),
                    noteDao.observeAll(),
                ) { pulses, notes -> pulses to notes },
                combine(
                    hueDao.observeAll(),
                    metricRepository.observeAllEntries(),
                ) { hues, entries -> hues to entries },
                metricRepository.observeAll(),
                _filter,
                _interaction,
            ) { pulsesAndNotes, huesAndEntries, metrics, filter, interaction ->
                val (pulses, notes) = pulsesAndNotes
                val (hues, entries) = huesAndEntries
                val metricMap = metrics.associateBy { it.id }

                val allEntries: List<Pair<Long, LogEntry>> =
                    pulses.map { it.timestamp to LogEntry.PulseLogEntry(it) } +
                    notes.map { it.timestamp to LogEntry.NoteLogEntry(it) } +
                    hues.map { it.timestamp to LogEntry.HueLogEntry(it) } +
                    entries.mapNotNull { entry ->
                        val metric = metricMap[entry.metricId] ?: return@mapNotNull null
                        entry.timestamp to LogEntry.MetricLogEntry(
                            entry      = entry,
                            metricName = metric.name,
                            metric     = metric,
                        )
                    }

                val filtered = when (filter) {
                    is LogFilter.All      -> allEntries
                    is LogFilter.Pulses   -> allEntries.filter { it.second is LogEntry.PulseLogEntry }
                    is LogFilter.Notes    -> allEntries.filter { it.second is LogEntry.NoteLogEntry }
                    is LogFilter.Hues     -> allEntries.filter { it.second is LogEntry.HueLogEntry }
                    is LogFilter.ByMetric -> allEntries.filter { entry ->
                        entry.second is LogEntry.MetricLogEntry &&
                            (entry.second as LogEntry.MetricLogEntry).entry.metricId == filter.metricId
                    }
                }

                val days = filtered
                    .sortedByDescending { it.first }
                    .groupBy { dayKey(it.first) }
                    .map { (label, dayEntries) ->
                        LogDay(dateLabel = label, entries = dayEntries.map { it.second })
                    }

                LogUiState.Success(
                    days           = days,
                    metrics        = metrics,
                    filter         = filter,
                    expandedKey    = interaction.expandedKey,
                    pendingLockKey = interaction.pendingLockKey,
                )
            }.collect { state -> _uiState.value = state }
        }
    }

    fun setFilter(filter: LogFilter) { _filter.value = filter }

    fun toggleExpanded(key: String) {
        _interaction.value = _interaction.value.let {
            it.copy(expandedKey = if (it.expandedKey == key) null else key)
        }
    }

    // Grace window check: returns true if the entry can be edited without confirmation
    fun isEditable(entry: MetricEntry, metric: Metric): Boolean {
        if (metric.editLockMode == Metric.EditLockMode.ALWAYS_EDITABLE) return true
        if (entry.editLockedAt != null) return false
        val graceMs = (metric.editGraceMinutes ?: 5) * 60_000L
        return System.currentTimeMillis() - entry.timestamp <= graceMs
    }

    fun isPulseEditable(pulse: Pulse, graceMs: Long = pulseGraceMs.value): Boolean {
        if (pulse.editLockedAt != null) return false
        return System.currentTimeMillis() - pulse.timestamp <= graceMs
    }

    fun requestEdit(key: String, isLocked: Boolean) {
        if (isLocked) {
            _interaction.value = _interaction.value.copy(pendingLockKey = key)
        } else {
            _interaction.value = _interaction.value.copy(expandedKey = key)
        }
    }

    fun confirmLockedEdit() {
        val key = _interaction.value.pendingLockKey ?: return
        _interaction.value = _interaction.value.copy(expandedKey = key, pendingLockKey = null)
    }

    fun dismissLockedEdit() {
        _interaction.value = _interaction.value.copy(pendingLockKey = null)
    }

    // ── Edit operations ───────────────────────────────────────────────────────

    fun saveMetricEntry(entry: MetricEntry) {
        viewModelScope.launch {
            metricRepository.updateEntry(entry)
            _interaction.value = _interaction.value.copy(expandedKey = null)
        }
    }

    fun savePulse(pulse: Pulse) {
        viewModelScope.launch {
            pulseRepository.update(pulse)
            _interaction.value = _interaction.value.copy(expandedKey = null)
        }
    }

    // ── Delete operations ─────────────────────────────────────────────────────

    fun deleteEntry(entry: MetricEntry) {
        viewModelScope.launch {
            metricRepository.deleteEntry(entry)
        }
    }

    fun deletePulse(pulse: Pulse) {
        viewModelScope.launch {
            pulseRepository.delete(pulse)
        }
    }

    private fun dayKey(timestampMs: Long): String =
        dateFormat.format(Date(timestampMs))
}
