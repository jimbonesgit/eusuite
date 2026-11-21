package com.eumeter.app.ui.screens.manage

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.allMetricIds
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.PanelRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import com.eumeter.app.domain.model.Panel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed class ManageUiState {
    data object Loading : ManageUiState()
    data class Success(val metrics: List<Metric>) : ManageUiState()
    data class Error(val message: String) : ManageUiState()
}

@HiltViewModel
class ManageViewModel @Inject constructor(
    private val metricRepository: MetricRepository,
    private val panelRepository: PanelRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow<ManageUiState>(ManageUiState.Loading)
    val uiState: StateFlow<ManageUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            metricRepository.observeAll()
                .catch { e -> _uiState.value = ManageUiState.Error(com.eumeter.app.domain.plainError(e)) }
                .collect { metrics ->
                    _uiState.value = ManageUiState.Success(metrics)
                }
        }
    }

    /** metricIds that currently have at least one panel on the home screen (including nested panels). */
    val metricIdsWithPanels: StateFlow<Set<Long>> = panelRepository.observePanelsWithMetrics()
        .map { panels -> panels.allMetricIds() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /** Create a 1×1 panel for [metricId] at the next free grid cell. */
    fun addToHome(metricId: Long) {
        viewModelScope.launch {
            val existing = panelRepository.observePanelsWithMetrics().first()
            val occupied = buildSet<Pair<Int, Int>> {
                existing.forEach { pwm ->
                    for (r in 0 until pwm.panel.gridRowSpan)
                        for (c in 0 until pwm.panel.gridColSpan)
                            add((pwm.panel.gridCol + c) to (pwm.panel.gridRow + r))
                }
            }
            var col = 0; var row = 0
            outer@ for (r in 0..999) {
                for (c in 0 until com.eumeter.ui.grid.GRID_COLUMNS step 2) {
                    if ((c to r) !in occupied && (c + 1 to r) !in occupied
                        && (c to r + 1) !in occupied && (c + 1 to r + 1) !in occupied
                    ) { col = c; row = r; break@outer }
                }
            }
            panelRepository.insertPanel(
                Panel(gridCol = col, gridRow = row, gridColSpan = 2, gridRowSpan = 2),
                listOf(metricId),
            )
        }
    }

    fun toggleArchive(metric: Metric) {
        viewModelScope.launch {
            val archiving = !metric.isArchived
            metricRepository.setArchived(metric.id, archiving)
            if (archiving) {
                // Remove this metric from every panel that contains it.
                // Single-metric panels are deleted entirely; compound panels just lose this metric.
                val allPanels = panelRepository.observePanelsWithMetrics().first()
                allPanels.forEach { pwm ->
                    if (pwm.metrics.any { it.id == metric.id }) {
                        val remaining = pwm.metrics.map { it.id }.filter { it != metric.id }
                        // A DRAWER is a panel in its own right: it stays, empty.
                        if (remaining.isEmpty() && !com.eumeter.ui.model.DrawerPanel.isDrawer(pwm.panel.displayConfig)) {
                            panelRepository.deletePanel(pwm.panel)
                        } else {
                            panelRepository.updatePanelMetrics(pwm.panel.id, remaining)
                        }
                    }
                }
            } else {
                // Invariant: archived ⇔ no home panel. Unarchiving must restore
                // a home panel if the metric has none.
                val hasPanel = metric.id in panelRepository.observePanelsWithMetrics().first().allMetricIds()
                if (!hasPanel) addToHome(metric.id)
            }
        }
    }

    fun deleteMetricPermanently(metric: Metric) {
        viewModelScope.launch {
            metricRepository.deleteMetric(metric.id)
        }
    }
}
