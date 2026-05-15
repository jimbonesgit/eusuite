package com.eumeter.app.ui.screens.manage

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.repository.MetricRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject

@HiltViewModel
class MetricDetailViewModel @Inject constructor(
    private val metricRepository: MetricRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val metricId: Long = checkNotNull(savedStateHandle["metricId"])

    private val _uiState = MutableStateFlow<CreateMetricUiState>(CreateMetricUiState())
    val uiState: StateFlow<CreateMetricUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val metric = metricRepository.getMetricById(metricId)
            if (metric != null) _uiState.value = metric.toUiState()
        }
    }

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
                val updated = Metric(
                    id               = metricId,
                    name             = state.name.trim(),
                    inputType        = state.inputType,
                    config           = config,
                    unit             = state.unit.trimOrNull(),
                    icon             = state.icon.trimOrNull(),
                    colorHex         = state.colorHex.trimOrNull(),
                    description      = state.description.trimOrNull(),
                    groupTag         = state.groupTag.trimOrNull(),
                    editLockMode     = state.editLockMode,
                    editGraceMinutes = state.editGraceMinutes.toIntOrNull() ?: 5,
                )
                metricRepository.updateMetric(updated)
                _uiState.value = _uiState.value.copy(isSaving = false, savedSuccessfully = true)
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(isSaving = false, error = e.message)
            }
        }
    }

    private fun Metric.toUiState(): CreateMetricUiState {
        val cfg = try { JSONObject(config ?: "{}") } catch (_: Exception) { JSONObject() }
        val options = mutableListOf<String>().also { list ->
            val arr = cfg.optJSONArray("options")
            if (arr != null) repeat(arr.length()) { i -> list.add(arr.getString(i)) }
        }
        return CreateMetricUiState(
            name                  = name,
            inputType             = inputType,
            unit                  = unit ?: "",
            icon                  = icon ?: "",
            colorHex              = colorHex ?: "",
            description           = description ?: "",
            groupTag              = groupTag ?: "",
            tapIncrement          = cfg.optDouble("tapIncrement", 1.0).let { if (it == it.toLong().toDouble()) it.toLong().toString() else it.toString() },
            goalValue             = cfg.optDouble("goalValue", Double.NaN).takeIf { !it.isNaN() }?.toString() ?: "",
            goalDirection         = cfg.optString("goalDirection", "over"),
            goalCheckMode         = cfg.optString("goalCheckMode", "latest"),
            satisfactionCount     = cfg.optInt("satisfactionCount", 1).toString(),
            periodMode            = cfg.optString("periodMode", "rolling"),
            periodHours           = cfg.optInt("periodHours", 24).toString(),
            periodResetAnchor     = cfg.optString("periodResetAnchor", ""),
            editLockMode          = editLockMode,
            editGraceMinutes      = editGraceMinutes?.toString() ?: "5",
            enableStopwatch       = cfg.optBoolean("enableStopwatch", false),
            enableCountdown       = cfg.optBoolean("enableCountdown", false),
            countdownMinutes      = cfg.optInt("countdownMinutes", 5).toString(),
            tapMode               = cfg.optString("tapMode", "toggle"),
            stateMode             = cfg.optString("stateMode", "timestamped"),
            boolGoalValue         = if (cfg.has("goalValue")) cfg.optBoolean("goalValue", true).toString() else "",
            multipleChoiceOptions = options,
        )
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
                if (state.enableStopwatch) obj.put("enableStopwatch", true)
                if (state.enableCountdown) {
                    obj.put("enableCountdown", true)
                    state.countdownMinutes.toIntOrNull()?.let { obj.put("countdownMinutes", it) }
                }
            }
            Metric.InputType.BOOLEAN -> {
                obj.put("tapMode",   state.tapMode)
                obj.put("stateMode", state.stateMode)
                when (state.boolGoalValue) {
                    "true"  -> obj.put("goalValue", true)
                    "false" -> obj.put("goalValue", false)
                }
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
