package com.eumeter.app.ui.screens.manage

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eumeter.app.data.local.SettingsDataStore
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.Panel
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.PanelRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject

data class CreateMetricUiState(
    val name: String = "",
    val inputType: Metric.InputType = Metric.InputType.BOOLEAN,
    val unit: String = "",
    val icon: String = "",
    // Two-slot colour model (see docs/design-system/COLOUR.md).
    // `completeColorHex` defaults to amber; `incompleteColorHex` is opt-in via the
    // "+ add incomplete colour" button and defaults to warm grey when not set.
    val completeColorHex: String = "",
    val incompleteColorHex: String = "",
    val description: String = "",
    val groupTag: String = "",
    val tapIncrement: String = "1",
    val accumulate: Boolean = false,       // NUMERIC: whether entries accumulate over the period
    val allowDecimals: Boolean = true,     // NUMERIC: false = integer-only values (saves as INTEGER)
    val entryMethod: String = "slider",   // "tap", "slider", "free"
    val sliderMin: String = "0",
    val sliderMax: String = "100",
    val sliderScale: String = "linear", // "linear" | "log"
    val goalValue: String = "",
    val goalDirection: String = "over",
    val goalCheckMode: String = "latest",
    val satisfactionCount: String = "1",
    val periodMode: String = "fixed",
    val periodValue: String = "24",        // number of period units
    val periodUnit: String = "hours",      // "minutes" | "hours" | "days"
    val periodResetAnchor: String = "",
    val numericGoalType: String = "none",      // NUMERIC goal: "none"|"count"|"threshold"|"record"
    val numericGoalSubtype: String = "latest", // threshold: "latest"|"total"; record: "high"|"low"
    val fixedPeriodType: String = "daily",     // fixed period resets: "daily"|"weekly"|"monthly"
    val fixedPeriodTime: String = "04:00",     // HH:MM reset time for fixed period
    val fixedPeriodWeekdays: List<String> = listOf("MON"), // for weekly, multi-select (MON/TUE/WED/THU/FRI/SAT/SUN)
    val fixedPeriodDaysOfMonth: List<Int> = listOf(1),  // for monthly (1–31), multi-select
    val editLockMode: Metric.EditLockMode = Metric.EditLockMode.GRACE_WINDOW,
    val editGraceMinutes: String = "5",
    val timerMode: String = "none",        // NUMERIC: "none" | "stopwatch" | "countdown"
    val countdownMinutes: String = "5",
    val tapMode: String = "toggle",        // BOOLEAN: "toggle" | "split"
    val stateMode: String = "daily-reset",  // BOOLEAN: "timestamped" | "daily-reset" | "persist-until-changed"
    val tapMeans: String = "true",         // BOOLEAN (stateMode=timestamped, tapMode=toggle): "true" | "false"
    // BOOLEAN goal
    val boolGoalType: String = "",         // "" = none | "target" = on/off target | "count" = X times per period
    val boolGoalValue: String = "",        // for boolGoalType=="target": "true" | "false"
    val boolGoalCount: String = "",        // for boolGoalType=="count": int
    val displayName: String = "",         // optional display name, stored in config JSON
    val multipleChoiceOptions: List<String> = emptyList(),
    val allowFreeEntry: Boolean = false,
    val isSaving: Boolean = false,
    val savedSuccessfully: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
class CreateMetricViewModel @Inject constructor(
    private val metricRepository: MetricRepository,
    private val panelRepository: PanelRepository,
    private val settings: SettingsDataStore,
) : ViewModel() {

    private val _uiState = MutableStateFlow(CreateMetricUiState())
    val uiState: StateFlow<CreateMetricUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val raw = settings.defaultEditLockMode.first()
            val mode = when (raw.uppercase()) {
                "ALWAYS_EDITABLE" -> Metric.EditLockMode.ALWAYS_EDITABLE
                else              -> Metric.EditLockMode.GRACE_WINDOW
            }
            _uiState.value = _uiState.value.copy(editLockMode = mode)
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
                // INTEGER = no decimal precision; NUMERIC = allows decimals.
                // accumulate is now stored separately in config, orthogonal to storage type.
                val effectiveInputType = if (
                    state.inputType == Metric.InputType.NUMERIC && !state.allowDecimals
                ) Metric.InputType.INTEGER else state.inputType
                val metric = Metric(
                    name             = state.name.trim(),
                    inputType        = effectiveInputType,
                    config           = config,
                    unit             = state.unit.trimOrNull(),
                    icon             = state.icon.trimOrNull(),
                    completeColorHex   = state.completeColorHex.trimOrNull(),
                    incompleteColorHex = state.incompleteColorHex.trimOrNull(),
                    description      = state.description.trimOrNull(),
                    groupTag         = state.groupTag.trimOrNull(),
                    editLockMode     = state.editLockMode,
                    editGraceMinutes = state.editGraceMinutes.toIntOrNull() ?: 5,
                )
                val metricId = metricRepository.insertMetric(metric)

                // Create a default 1×1 panel alongside the metric
                val (col, row) = nextFreeCell()
                panelRepository.insertPanel(
                    panel     = Panel(gridCol = col, gridRow = row, gridColSpan = 1, gridRowSpan = 1),
                    metricIds = listOf(metricId),
                )

                _uiState.value = _uiState.value.copy(isSaving = false, savedSuccessfully = true)
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(isSaving = false, error = e.message)
            }
        }
    }

    private suspend fun nextFreeCell(): Pair<Int, Int> {
        val existing = panelRepository.observePanelsWithMetrics().first()
        val occupied = buildSet<Pair<Int, Int>> {
            existing.forEach { pwm ->
                for (r in 0 until pwm.panel.gridRowSpan)
                    for (c in 0 until pwm.panel.gridColSpan)
                        add((pwm.panel.gridCol + c) to (pwm.panel.gridRow + r))
            }
        }
        repeat(1000) { row ->
            for (col in 0 until 4) {
                if ((col to row) !in occupied) return Pair(col, row)
            }
        }
        return Pair(0, 0)
    }

    private fun buildConfig(state: CreateMetricUiState): String {
        val obj = JSONObject()
        when (state.inputType) {
            Metric.InputType.NUMERIC, Metric.InputType.INTEGER -> {
                if (state.accumulate) obj.put("accumulate", true)
                if (!state.allowDecimals) obj.put("allowDecimals", false)
                state.tapIncrement.toDoubleOrNull()?.let { obj.put("tapIncrement", it) }
                obj.put("entryMethod", state.entryMethod)
                if (state.entryMethod == "slider") {
                    state.sliderMin.toDoubleOrNull()?.let { obj.put("min", it) }
                    state.sliderMax.toDoubleOrNull()?.let { obj.put("max", it) }
                    obj.put("sliderScale", state.sliderScale)
                }
                // Goal
                when (state.numericGoalType) {
                    "count"     -> state.goalValue.toIntOrNull()?.let { obj.put("goalCount", it) }
                    "threshold" -> {
                        state.goalValue.toDoubleOrNull()?.let { obj.put("goalValue", it) }
                        obj.put("goalDirection", state.goalDirection)
                        obj.put("goalCheckMode", state.numericGoalSubtype)
                    }
                    "record"    -> obj.put("goalType", "record-${state.numericGoalSubtype}")
                }
                // Period
                obj.put("periodMode", state.periodMode)
                // Convert periodValue + periodUnit → hours
                val periodHours = state.periodValue.toDoubleOrNull()?.let { v ->
                    when (state.periodUnit) {
                        "minutes" -> v / 60.0
                        "days"    -> v * 24.0
                        else      -> v  // hours
                    }
                }
                periodHours?.let { obj.put("periodHours", it) }
                if (state.periodMode == "fixed") {
                    val anchor = when (state.fixedPeriodType) {
                        "weekly"  -> "${state.fixedPeriodWeekdays.sorted().joinToString(",")} ${state.fixedPeriodTime}"
                        "monthly" -> "${state.fixedPeriodDaysOfMonth.sorted().joinToString(",")} ${state.fixedPeriodTime}"
                        else      -> state.fixedPeriodTime
                    }
                    obj.put("periodResetAnchor", anchor)
                }
                when (state.timerMode) {
                    "stopwatch" -> obj.put("enableStopwatch", true)
                    "countdown" -> {
                        obj.put("enableCountdown", true)
                        state.countdownMinutes.toIntOrNull()?.let { obj.put("countdownMinutes", it) }
                    }
                }
            }
            Metric.InputType.BOOLEAN -> {
                obj.put("tapMode",   state.tapMode)
                obj.put("stateMode", state.stateMode)
                if (state.stateMode == "timestamped" && state.tapMode == "toggle") {
                    obj.put("tapMeans", state.tapMeans)
                }
                when (state.boolGoalType) {
                    "target" -> when (state.boolGoalValue) {
                        "true"  -> obj.put("goalValue", true)
                        "false" -> obj.put("goalValue", false)
                    }
                    "count" -> state.boolGoalCount.toIntOrNull()?.let { obj.put("goalCount", it) }
                }
            }
            Metric.InputType.STRING, Metric.InputType.SURVEY -> {
                state.satisfactionCount.toIntOrNull()?.let { obj.put("satisfactionCount", it) }
                writePeriodConfig(obj, state)
            }
            Metric.InputType.MULTIPLE_CHOICE -> {
                val arr = JSONArray()
                state.multipleChoiceOptions.forEach { arr.put(it) }
                obj.put("options", arr)
                state.satisfactionCount.toIntOrNull()?.let { obj.put("satisfactionCount", it) }
                writePeriodConfig(obj, state)
                if (state.allowFreeEntry) obj.put("allowFreeEntry", true)
            }
        }
        if (state.displayName.isNotBlank()) obj.put("displayName", state.displayName.trim())
        return obj.toString()
    }

    /**
     * Write the user-defined reset-period to [obj]: periodMode, periodHours,
     * and (when fixed) periodResetAnchor. Mirrors the numeric branch so that
     * STRING / SURVEY / MULTIPLE_CHOICE "entries in period" goals work with a
     * real, user-configured period rather than the default 24-hour fallback.
     */
    private fun writePeriodConfig(obj: JSONObject, state: CreateMetricUiState) {
        obj.put("periodMode", state.periodMode)
        val periodHours = state.periodValue.toDoubleOrNull()?.let { v ->
            when (state.periodUnit) {
                "minutes" -> v / 60.0
                "days"    -> v * 24.0
                else      -> v  // hours
            }
        }
        periodHours?.let { obj.put("periodHours", it) }
        if (state.periodMode == "fixed") {
            val anchor = when (state.fixedPeriodType) {
                "weekly"  -> "${state.fixedPeriodWeekdays.sorted().joinToString(",")} ${state.fixedPeriodTime}"
                "monthly" -> "${state.fixedPeriodDaysOfMonth.sorted().joinToString(",")} ${state.fixedPeriodTime}"
                else      -> state.fixedPeriodTime
            }
            obj.put("periodResetAnchor", anchor)
        }
    }

    private fun String.trimOrNull(): String? = trim().ifBlank { null }
}
