package com.eumeter.app.ui.screens.manage

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.repository.MetricRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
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
) : ViewModel() {

    private val _uiState = MutableStateFlow<ManageUiState>(ManageUiState.Loading)
    val uiState: StateFlow<ManageUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            metricRepository.observeAll()
                .catch { e -> _uiState.value = ManageUiState.Error(e.message ?: "Unknown error") }
                .collect { metrics ->
                    _uiState.value = ManageUiState.Success(metrics)
                }
        }
    }

    fun toggleArchive(metric: Metric) {
        viewModelScope.launch {
            metricRepository.setArchived(metric.id, !metric.isArchived)
        }
    }
}
