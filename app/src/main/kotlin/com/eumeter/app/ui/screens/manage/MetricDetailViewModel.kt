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
                // INTEGER = no decimal precision; NUMERIC = allows decimals.
                // accumulate is now stored separately in config, orthogonal to storage type.
                val effectiveInputType = if (
                    state.inputType == Metric.InputType.NUMERIC && !state.allowDecimals
                ) Metric.InputType.INTEGER else state.inputType
                val updated = Metric(
                    id               = metricId,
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
        // INTEGER stored in DB = NUMERIC with accumulate=true; show as NUMERIC in the form
        val effectiveInputType = if (inputType == Metric.InputType.INTEGER)
            Metric.InputType.NUMERIC else inputType
        // Convert stored periodHours back to a displayable value+unit
        val storedHours = cfg.optDouble("periodHours", 24.0)
        val (periodVal, periodUnit) = when {
            storedHours < 1.0  -> Pair((storedHours * 60).toInt().toString(), "minutes")
            storedHours % 24 == 0.0 && storedHours >= 24 -> Pair((storedHours / 24).toInt().toString(), "days")
            else               -> Pair(storedHours.let {
                if (it == it.toLong().toDouble()) it.toLong().toString() else it.toString()
            }, "hours")
        }
        val timerMode = when {
            cfg.optBoolean("enableStopwatch", false) -> "stopwatch"
            cfg.optBoolean("enableCountdown", false) -> "countdown"
            else                                      -> "none"
        }
        // Fixed period: parse stored anchor string into structured fields
        val anchor = cfg.optString("periodResetAnchor", "")
        val anchorParts = anchor.trim().split(" ")
        val fpType: String
        val fpWeekdays: List<String>
        val fpDaysOfMonth: List<Int>
        val fpTime: String
        when {
            anchor.isEmpty() -> {
                fpType = "daily"; fpWeekdays = listOf("MON"); fpDaysOfMonth = listOf(1); fpTime = "04:00"
            }
            anchorParts.size >= 2 && anchorParts[0].all { it.isLetter() || it == ',' } -> {
                fpType = "weekly"
                fpWeekdays = anchorParts[0].split(",").map { it.uppercase() }.filter { it.isNotBlank() }.ifEmpty { listOf("MON") }
                fpDaysOfMonth = listOf(1); fpTime = anchorParts[1]
            }
            anchorParts.size >= 2 && anchorParts[0].all { c -> c.isDigit() || c == ',' } -> {
                fpType = "monthly"; fpWeekdays = listOf("MON")
                fpDaysOfMonth = anchorParts[0].split(",").mapNotNull { it.toIntOrNull() }.ifEmpty { listOf(1) }
                fpTime = anchorParts[1]
            }
            else -> {
                fpType = "daily"; fpWeekdays = listOf("MON"); fpDaysOfMonth = listOf(1)
                fpTime = anchor.ifBlank { "04:00" }
            }
        }
        // Goal: detect type from stored config keys
        val goalTypeRaw = cfg.optString("goalType", "")
        val numericGoalType = when {
            goalTypeRaw.startsWith("record") -> "record"
            cfg.has("goalCount")             -> "count"
            cfg.has("goalValue")             -> "threshold"
            else                             -> "none"
        }
        val numericGoalSubtype = when (numericGoalType) {
            "threshold" -> cfg.optString("goalCheckMode", "latest")
            "record"    -> goalTypeRaw.removePrefix("record-").ifBlank { "high" }
            else        -> "latest"
        }
        val goalValueStr = when (numericGoalType) {
            "count"     -> cfg.optInt("goalCount", 1).toString()
            "threshold" -> cfg.optDouble("goalValue", Double.NaN).takeIf { !it.isNaN() }?.toString() ?: ""
            else        -> ""
        }
        val boolGoalType = when {
            cfg.has("goalValue") && effectiveInputType == Metric.InputType.BOOLEAN -> "target"
            cfg.has("goalCount") && effectiveInputType == Metric.InputType.BOOLEAN -> "count"
            else -> ""
        }
        val boolGoalCount = if (cfg.has("goalCount") && effectiveInputType == Metric.InputType.BOOLEAN)
            cfg.optInt("goalCount", 1).toString() else ""
        return CreateMetricUiState(
            name                  = name,
            inputType             = effectiveInputType,
            unit                  = unit ?: "",
            icon                  = icon ?: "",
            completeColorHex      = completeColorHex ?: "",
            incompleteColorHex    = incompleteColorHex ?: "",
            description           = description ?: "",
            groupTag              = groupTag ?: "",
            tapIncrement          = cfg.optDouble("tapIncrement", 1.0).let { if (it == it.toLong().toDouble()) it.toLong().toString() else it.toString() },
            accumulate            = cfg.optBoolean("accumulate", inputType == Metric.InputType.INTEGER),
            allowDecimals         = cfg.optBoolean("allowDecimals", inputType != Metric.InputType.INTEGER),
            entryMethod           = cfg.optString(
                "entryMethod",
                // Back-compat default: accumulating NUMERIC (= INTEGER) was
                // historically tap-increment; everything else defaulted to
                // slider. Keeps pre-existing metrics behaving as before.
                if (inputType == Metric.InputType.INTEGER) "tap" else "slider",
            ),
            sliderMin             = cfg.optDouble("min", 0.0).let { if (it == it.toLong().toDouble()) it.toLong().toString() else it.toString() },
            sliderMax             = cfg.optDouble("max", 100.0).let { if (it == it.toLong().toDouble()) it.toLong().toString() else it.toString() },
            sliderScale           = cfg.optString("sliderScale", "linear"),
            goalValue             = goalValueStr,
            goalDirection         = cfg.optString("goalDirection", "over"),
            goalCheckMode         = cfg.optString("goalCheckMode", "latest"),
            numericGoalType       = numericGoalType,
            numericGoalSubtype    = numericGoalSubtype,
            satisfactionCount     = cfg.optInt("satisfactionCount", 1).toString(),
            periodMode            = cfg.optString("periodMode", "fixed"),
            periodValue           = periodVal,
            periodUnit            = periodUnit,
            periodResetAnchor     = anchor,
            fixedPeriodType       = fpType,
            fixedPeriodTime       = fpTime,
            fixedPeriodWeekdays   = fpWeekdays,
            fixedPeriodDaysOfMonth = fpDaysOfMonth,
            editLockMode          = editLockMode,
            editGraceMinutes      = editGraceMinutes?.toString() ?: "5",
            timerMode             = timerMode,
            countdownMinutes      = cfg.optInt("countdownMinutes", 5).toString(),
            tapMode               = cfg.optString("tapMode", "toggle"),
            stateMode             = cfg.optString("stateMode", "timestamped"),
            tapMeans              = cfg.optString("tapMeans", "true"),
            boolGoalValue         = if (cfg.has("goalValue") && effectiveInputType == Metric.InputType.BOOLEAN) cfg.optBoolean("goalValue", true).toString() else "",
            boolGoalType          = boolGoalType,
            boolGoalCount         = boolGoalCount,
            displayName           = cfg.optString("displayName", ""),
            multipleChoiceOptions = options,
            allowFreeEntry        = cfg.optBoolean("allowFreeEntry", false),
        )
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
