package com.eumeter.app.ui.screens.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eumeter.app.domain.model.PanelWithMetrics
import com.eumeter.app.domain.repository.PanelRepository
import com.eumeter.app.domain.usecase.LogMetricEntryUseCase
import com.eumeter.app.domain.usecase.ObservePanelsWithLatestEntriesUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
) : ViewModel() {

    private val _uiState = MutableStateFlow<HomeUiState>(HomeUiState.Loading)
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            observePanels().collect { panels ->
                _uiState.value = HomeUiState.Success(panels)
            }
        }
    }

    fun tapBoolean(metricId: Long, currentValue: Boolean?) {
        viewModelScope.launch {
            logMetricEntry(metricId = metricId, valueBool = !(currentValue ?: false))
        }
    }

    fun tapIncrement(metricId: Long, currentInt: Long?, increment: Long = 1L) {
        viewModelScope.launch {
            logMetricEntry(metricId = metricId, valueInt = (currentInt ?: 0L) + increment)
        }
    }

    fun tapIncrementNumeric(metricId: Long, currentNumeric: Double?, increment: Double = 1.0) {
        viewModelScope.launch {
            logMetricEntry(metricId = metricId, valueNumeric = (currentNumeric ?: 0.0) + increment)
        }
    }

    fun logString(metricId: Long, text: String) {
        viewModelScope.launch {
            logMetricEntry(metricId = metricId, valueText = text)
        }
    }

    fun logMultipleChoice(metricId: Long, selected: String) {
        viewModelScope.launch {
            logMetricEntry(metricId = metricId, valueText = selected)
        }
    }

    fun logNumericValue(metricId: Long, value: Double) {
        viewModelScope.launch {
            logMetricEntry(metricId = metricId, valueNumeric = value)
        }
    }

    fun logIntValue(metricId: Long, value: Long) {
        viewModelScope.launch {
            logMetricEntry(metricId = metricId, valueInt = value)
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
}
