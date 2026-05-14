package com.eumeter.app.ui.screens.log

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.domain.model.Pulse
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.PulseRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

sealed class LogEntry {
    data class PulseLogEntry(val pulse: Pulse) : LogEntry()
    data class MetricLogEntry(val entry: MetricEntry, val metricName: String) : LogEntry()
}

data class LogDay(
    val dateLabel: String,
    val entries: List<LogEntry>,
)

sealed class LogUiState {
    data object Loading : LogUiState()
    data class Success(val days: List<LogDay>) : LogUiState()
    data class Error(val message: String) : LogUiState()
}

@HiltViewModel
class LogViewModel @Inject constructor(
    private val pulseRepository: PulseRepository,
    private val metricRepository: MetricRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow<LogUiState>(LogUiState.Loading)
    val uiState: StateFlow<LogUiState> = _uiState.asStateFlow()

    private val dateFormat = SimpleDateFormat("EEEE, d MMMM", Locale.getDefault())

    init {
        viewModelScope.launch {
            combine(
                pulseRepository.observeAll(),
                metricRepository.observeAllEntries(),
                metricRepository.observeAll(),
            ) { pulses, entries, metrics ->
                val metricNames = metrics.associate { it.id to it.name }

                val allEntries: List<Pair<Long, LogEntry>> =
                    pulses.map { it.timestamp to LogEntry.PulseLogEntry(it) } +
                    entries.map { entry ->
                        entry.timestamp to LogEntry.MetricLogEntry(
                            entry      = entry,
                            metricName = metricNames[entry.metricId] ?: "Unknown",
                        )
                    }

                allEntries
                    .sortedByDescending { it.first }
                    .groupBy { dayKey(it.first) }
                    .map { (dateLabel, dayEntries) ->
                        LogDay(
                            dateLabel = dateLabel,
                            entries   = dayEntries.map { it.second },
                        )
                    }
            }.collect { days ->
                _uiState.value = LogUiState.Success(days)
            }
        }
    }

    private fun dayKey(timestampMs: Long): String =
        dateFormat.format(Date(timestampMs))
}
