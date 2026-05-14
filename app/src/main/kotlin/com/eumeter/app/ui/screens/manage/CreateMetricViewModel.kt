package com.eumeter.app.ui.screens.manage

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.Panel
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.PanelRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject

data class CreateMetricUiState(
    val name: String = "",
    val inputType: Metric.InputType = Metric.InputType.NUMERIC,
    val unit: String = "",
    val colorHex: String = "",
    val description: String = "",
    val tapIncrement: String = "1",
    val goalValue: String = "",
    val goalDirection: String = "over",
    val goalCheckMode: String = "latest",
    val satisfactionCount: String = "1",
    val periodMode: String = "rolling",
    val periodHours: String = "24",
    val periodResetAnchor: String = "",
    val editLockMode: Metric.EditLockMode = Metric.EditLockMode.GRACE_WINDOW,
    val editGraceMinutes: String = "5",
    val multipleChoiceOptions: List<String> = emptyList(),
    val isSaving: Boolean = false,
    val savedSuccessfully: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
class CreateMetricViewModel @Inject constructor(
    private val metricRepository: MetricRepository,
    private val panelRepository: PanelRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(CreateMetricUiState())
    val uiState: StateFlow<CreateMetricUiState> = _uiState.asStateFlow()

    fun update(block: CreateMetricUiState.() -> CreateMetricUiState) {
        _uiState.value = _uiState.value.block()
    }

    fun save() {
        val state = _uiState.value
        if (state.name.isBlank()) {
            _uiState.value = state.copy(error = "Name is required")
            return
        }
        viewModelScope.launch {
            _uiState.value = state.copy(isSaving = true, error = null)
            try {
                val config = buildConfig(state)
                val metric = Metric(
                    name             = state.name.trim(),
                    inputType        = state.inputType,
                    config           = config,
                    unit             = state.unit.trimOrNull(),
                    colorHex         = state.colorHex.trimOrNull(),
                    description      = state.description.trimOrNull(),
                    editLockMode     = state.editLockMode,
                    editGraceMinutes = state.editGraceMinutes.toIntOrNull() ?: 5,
                )
                val metricId = metricRepository.insertMetric(metric)

                // Create a default 1×1 panel alongside the metric
                panelRepository.insertPanel(
                    panel     = Panel(gridCol = 0, gridRow = nextFreeRow(), gridColSpan = 1, gridRowSpan = 1),
                    metricIds = listOf(metricId),
                )

                _uiState.value = _uiState.value.copy(isSaving = false, savedSuccessfully = true)
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(isSaving = false, error = e.message)
            }
        }
    }

    private suspend fun nextFreeRow(): Int {
        // Naive: place at row 0, col 0 — HomeViewModel handles layout ordering
        return 0
    }

    private fun buildConfig(state: CreateMetricUiState): String {
        val obj = JSONObject()
        when (state.inputType) {
            Metric.InputType.NUMERIC, Metric.InputType.INTEGER -> {
                state.tapIncrement.toDoubleOrNull()?.let { obj.put("tapIncrement", it) }
                state.goalValue.toDoubleOrNull()?.let {
                    obj.put("goalValue", it)
                    obj.put("goalDirection", state.goalDirection)
                    obj.put("goalCheckMode", state.goalCheckMode)
                }
                obj.put("periodMode", state.periodMode)
                state.periodHours.toIntOrNull()?.let { obj.put("periodHours", it) }
                state.periodResetAnchor.trimOrNull()?.let { obj.put("periodResetAnchor", it) }
            }
            Metric.InputType.BOOLEAN -> {
                obj.put("tapMode", "toggle")
                obj.put("stateMode", "timestamped")
            }
            Metric.InputType.STRING, Metric.InputType.SURVEY -> {
                state.satisfactionCount.toIntOrNull()?.let { obj.put("satisfactionCount", it) }
                obj.put("periodMode", state.periodMode)
            }
            Metric.InputType.MULTIPLE_CHOICE -> {
                val arr = JSONArray()
                state.multipleChoiceOptions.forEach { arr.put(it) }
                obj.put("options", arr)
                state.satisfactionCount.toIntOrNull()?.let { obj.put("satisfactionCount", it) }
                obj.put("periodMode", state.periodMode)
            }
        }
        return obj.toString()
    }

    private fun String.trimOrNull(): String? = trim().ifBlank { null }
}
