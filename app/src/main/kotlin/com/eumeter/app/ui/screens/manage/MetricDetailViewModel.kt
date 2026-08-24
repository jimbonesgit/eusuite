package com.eumeter.app.ui.screens.manage

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eumeter.app.data.local.dao.MetricEntryDao
import com.eumeter.app.domain.effectiveEntryBehavior
import com.eumeter.app.domain.effectiveEntrySemantics
import com.eumeter.app.domain.effectiveResetMode
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.Survey
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.SurveyRepository
import com.eumeter.app.domain.repository.TagRepository
import com.eumeter.app.ui.util.TimerEditItem
import com.eumeter.app.ui.util.parseTimerEditItems
import com.eumeter.app.ui.util.timerOptionsToJson
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject

@HiltViewModel
class MetricDetailViewModel @Inject constructor(
    private val metricRepository: MetricRepository,
    private val tagRepository   : TagRepository,
    private val metricEntryDao  : MetricEntryDao,
    surveyRepository            : SurveyRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val metricId: Long = checkNotNull(savedStateHandle["metricId"])

    private val _uiState = MutableStateFlow<CreateMetricUiState>(CreateMetricUiState())
    val uiState: StateFlow<CreateMetricUiState> = _uiState.asStateFlow()

    val availableTagNames: StateFlow<List<String>> = tagRepository.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Surveys offered in the SURVEY-type picker. */
    val availableSurveys: StateFlow<List<Survey>> = surveyRepository.observeActiveSurveys()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun addTag(name: String) {
        viewModelScope.launch { tagRepository.insert(name) }
    }

    private val _hasEntries = MutableStateFlow(true)
    val hasEntries: StateFlow<Boolean> = _hasEntries.asStateFlow()

    /** The metric as loaded — save() preserves its identity fields and detects type changes. */
    private var original: Metric? = null

    init {
        viewModelScope.launch {
            val metric = metricRepository.getMetricById(metricId)
            original = metric
            if (metric != null) _uiState.value = metric.toUiState()
            _hasEntries.value = metricEntryDao.countAllForMetric(metricId) > 0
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
                val trimmedName = state.name.trim()
                val conflicting = metricRepository.getMetricByName(trimmedName)
                if (conflicting != null && conflicting.id != metricId) {
                    _uiState.value = _uiState.value.copy(isSaving = false, error = "A metric named \"$trimmedName\" already exists")
                    return@launch
                }
                val config = buildConfig(state)
                // INTEGER = no decimal precision; NUMERIC = allows decimals.
                // accumulate is now stored separately in config, orthogonal to storage type.
                val effectiveInputType = if (
                    state.inputType == Metric.InputType.NUMERIC && !state.allowDecimals
                ) Metric.InputType.INTEGER else state.inputType
                val orig = original
                // Type changes within the text family are allowed and RECORDED:
                // a TYPE_CHANGED event (with from → to) joins the metric's
                // lifecycle log, visible in the timeline's "Metric events".
                val typeChanged = orig != null && orig.inputType != effectiveInputType
                val newLifecycleLog = if (typeChanged) {
                    val event = org.json.JSONObject()
                        .put("event", "TYPE_CHANGED")
                        .put("timestamp", System.currentTimeMillis())
                        .put("from", orig!!.inputType.displayName)
                        .put("to", effectiveInputType.displayName)
                        .toString()
                    val existing = orig.lifecycleLog
                    when {
                        existing.isNullOrBlank() || existing == "[]" -> "[$event]"
                        else -> "${existing.dropLast(1)},$event]"
                    }
                } else orig?.lifecycleLog
                val updated = Metric(
                    id               = metricId,
                    name             = state.name.trim(),
                    inputType        = effectiveInputType,
                    surveyId         = state.surveyId.takeIf { it > 0 && state.inputType == Metric.InputType.SURVEY },
                    config           = config,
                    unit             = state.unit.trimOrNull(),
                    icon             = state.icon.trimOrNull(),
                    completeColorHex   = state.completeColorHex.trimOrNull(),
                    incompleteColorHex = state.incompleteColorHex.trimOrNull(),
                    description      = state.description.trimOrNull(),
                    groupTag         = state.groupTag.trimOrNull(),
                    tags             = state.tags.trimOrNull(),
                    editLockMode     = if (effectiveInputType.isNoteLike)
                                           Metric.EditLockMode.ALWAYS_EDITABLE
                                       else state.editLockMode,
                    editGraceMinutes = state.editGraceMinutes.toIntOrNull() ?: 5,
                    // Identity fields the old construction silently WIPED on
                    // every edit — always carried over from the loaded metric.
                    isArchived       = orig?.isArchived ?: false,
                    createdAt        = orig?.createdAt ?: System.currentTimeMillis(),
                    lifecycleLog     = newLifecycleLog,
                )
                metricRepository.updateMetric(updated)
                original = updated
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
        // Derive UI fields from the bridge so that both old (stateMode/periodMode)
        // and new (resetMode/entryBehavior) config formats round-trip correctly.
        val resolvedResetMode     = effectiveResetMode(cfg, inputType).let { mode ->
            // Rolling reset is only valid for states. Auto-correct event metrics with rolling to "none".
            if (mode == "rolling" && effectiveEntrySemantics(cfg, inputType) == "event") "none" else mode
        }
        val resolvedEntryBehavior = effectiveEntryBehavior(cfg, inputType)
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
            cfg.has("goalValue")            && effectiveInputType == Metric.InputType.BOOLEAN -> "target"
            cfg.has("goalCount")            && effectiveInputType == Metric.InputType.BOOLEAN -> "count"
            cfg.has("goalFrequencyCount")   && effectiveInputType == Metric.InputType.BOOLEAN -> "frequency"
            else -> ""
        }
        val boolGoalCount = if (cfg.has("goalCount") && effectiveInputType == Metric.InputType.BOOLEAN)
            cfg.optInt("goalCount", 1).toString() else ""
        val boolGoalFrequencyCount = if (cfg.has("goalFrequencyCount") && effectiveInputType == Metric.InputType.BOOLEAN)
            cfg.optInt("goalFrequencyCount", 1).toString() else ""
        val boolGoalFrequencyTarget = if (effectiveInputType == Metric.InputType.BOOLEAN)
            cfg.optBoolean("goalFrequencyTarget", true).toString() else "true"
        // Goal period: parse stored goalPeriodMode / goalPeriodHours / goalPeriodAnchor
        val goalPeriodMode = cfg.optString("goalPeriodMode", "same")
        val gpHours = cfg.optDouble("goalPeriodHours", 48.0)
        val (gpVal, gpUnit) = when {
            gpHours < 1.0 -> Pair((gpHours * 60).toInt().toString(), "minutes")
            gpHours % 24 == 0.0 && gpHours >= 24 -> Pair((gpHours / 24).toInt().toString(), "days")
            else -> Pair(
                gpHours.let { if (it == it.toLong().toDouble()) it.toLong().toString() else it.toString() },
                "hours"
            )
        }
        val gpAnchor = cfg.optString("goalPeriodAnchor", "")
        val gpAnchorParts = gpAnchor.trim().split(" ")
        val gpFpType: String
        val gpFpWeekdays: List<String>
        val gpFpDaysOfMonth: List<Int>
        val gpFpTime: String
        when {
            gpAnchor.isEmpty() -> {
                gpFpType = "daily"; gpFpWeekdays = listOf("MON"); gpFpDaysOfMonth = listOf(1); gpFpTime = "04:00"
            }
            gpAnchorParts.size >= 2 && gpAnchorParts[0].all { it.isLetter() || it == ',' } -> {
                gpFpType = "weekly"
                gpFpWeekdays = gpAnchorParts[0].split(",").map { it.uppercase() }.filter { it.isNotBlank() }.ifEmpty { listOf("MON") }
                gpFpDaysOfMonth = listOf(1); gpFpTime = gpAnchorParts[1]
            }
            gpAnchorParts.size >= 2 && gpAnchorParts[0].all { c -> c.isDigit() || c == ',' } -> {
                gpFpType = "monthly"; gpFpWeekdays = listOf("MON")
                gpFpDaysOfMonth = gpAnchorParts[0].split(",").mapNotNull { it.toIntOrNull() }.ifEmpty { listOf(1) }
                gpFpTime = gpAnchorParts[1]
            }
            else -> {
                gpFpType = "daily"; gpFpWeekdays = listOf("MON"); gpFpDaysOfMonth = listOf(1)
                gpFpTime = gpAnchor.ifBlank { "04:00" }
            }
        }
        return CreateMetricUiState(
            name                  = name,
            inputType             = effectiveInputType,
            surveyId              = surveyId ?: -1L,
            unit                  = unit ?: "",
            icon                  = icon ?: "",
            completeColorHex      = completeColorHex ?: "",
            incompleteColorHex    = incompleteColorHex ?: "",
            description           = description ?: "",
            groupTag              = groupTag ?: "",
            tags                  = tags ?: "",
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
            goalValue             = if (effectiveInputType == Metric.InputType.DURATION && cfg.has("goalValue"))
                                        cfg.optDouble("goalValue", Double.NaN).takeIf { !it.isNaN() }
                                            ?.let { (it / 60.0).let { m -> if (m == Math.round(m).toDouble()) Math.round(m).toString() else "%.1f".format(m) } } ?: ""
                                    else goalValueStr,
            goalDirection         = cfg.optString("goalDirection", "over"),
            goalCheckMode         = cfg.optString("goalCheckMode", "latest"),
            numericGoalType       = numericGoalType,
            numericGoalSubtype    = numericGoalSubtype,
            satisfactionCount     = if (cfg.has("satisfactionCount")) cfg.optInt("satisfactionCount").toString() else "",
            resetMode             = resolvedResetMode,
            entryBehavior         = resolvedEntryBehavior,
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
            tapMeans              = cfg.optString("tapMeans", "true"),
            boolGoalValue             = if (cfg.has("goalValue") && effectiveInputType == Metric.InputType.BOOLEAN) cfg.optBoolean("goalValue", true).toString() else "",
            boolGoalType              = boolGoalType,
            boolGoalCount             = boolGoalCount,
            boolGoalFrequencyCount    = boolGoalFrequencyCount,
            boolGoalFrequencyTarget   = boolGoalFrequencyTarget,
            showValue             = cfg.optBoolean("showValue", true),
            exportAsFile          = cfg.optBoolean("exportAsFile", false),
            displayName           = cfg.optString("displayName", ""),
            multipleChoiceOptions = options,
            allowFreeEntry        = cfg.optBoolean("allowFreeEntry", false),
            timerPresets          = if (effectiveInputType == Metric.InputType.DURATION) parseTimerEditItems(config) else emptyList(),
            timerSound            = if (effectiveInputType == Metric.InputType.DURATION) cfg.optString("timerSound", "none") else "none",
            alarmItems            = if (effectiveInputType == Metric.InputType.ALARM) com.eumeter.app.ui.util.parseAlarmEditItems(config) else emptyList(),
            alarmsOn              = cfg.optBoolean("alarmsOn", true),
            alarmMessage          = cfg.optString("alarmMessage", ""),
            alarmSound            = cfg.optString("alarmSound", ""),
            noteColourMode        = cfg.optString("noteColourMode", "auto"),
            noteLengthFull        = cfg.optInt("noteLengthFull", 500).toString(),
            todoCleanup           = cfg.optString("todoCleanup", "reset"),
            alarmSnooze           = cfg.optJSONArray("snoozeMinutes")?.let { arr ->
                (0 until arr.length()).mapNotNull { arr.optInt(it, -1).takeIf { v -> v > 0 } }.joinToString(",")
            } ?: "",
            goalPeriodMode            = goalPeriodMode,
            goalPeriodValue           = gpVal,
            goalPeriodUnit            = gpUnit,
            goalPeriodFixedType       = gpFpType,
            goalPeriodFixedTime       = gpFpTime,
            goalPeriodFixedWeekdays   = gpFpWeekdays,
            goalPeriodFixedDaysOfMonth = gpFpDaysOfMonth,
            resetValue             = cfg.optString("resetValue", ""),
        )
    }

    private fun buildConfig(state: CreateMetricUiState): String {
        val obj = JSONObject()
        when (state.inputType) {
            Metric.InputType.NUMERIC, Metric.InputType.INTEGER -> {
                obj.put("accumulate", state.accumulate)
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
                // Reset mode
                obj.put("resetMode", state.resetMode)
                // entryBehavior: accumulate=true → always "timestamped" (event); otherwise use configured value
                obj.put("entryBehavior", if (state.accumulate) "timestamped" else state.entryBehavior)
                writePeriodDetails(obj, state)
                when (state.timerMode) {
                    "stopwatch" -> obj.put("enableStopwatch", true)
                    "countdown" -> {
                        obj.put("enableCountdown", true)
                        state.countdownMinutes.toIntOrNull()?.let { obj.put("countdownMinutes", it) }
                    }
                }
            }
            Metric.InputType.DURATION -> {
                obj.put("accumulate", state.accumulate)
                obj.put("entryBehavior", "timestamped")
                obj.put("resetMode", state.resetMode)
                writePeriodDetails(obj, state)
                obj.put("timers", timerOptionsToJson(state.timerPresets))
                if (state.timerSound != "none") obj.put("timerSound", state.timerSound)
                when (state.numericGoalType) {
                    "count"     -> state.goalValue.toIntOrNull()?.let { obj.put("goalCount", it) }
                    "threshold" -> {
                        state.goalValue.toDoubleOrNull()?.let { obj.put("goalValue", it * 60.0) }
                        obj.put("goalDirection", state.goalDirection)
                        obj.put("goalCheckMode", state.numericGoalSubtype)
                    }
                    "record"    -> obj.put("goalType", "record-${state.numericGoalSubtype}")
                }
            }
            Metric.InputType.ALARM -> {
                if (state.alarmItems.isNotEmpty()) obj.put("alarms", com.eumeter.app.ui.util.alarmsToJson(state.alarmItems))
                if (!state.alarmsOn) obj.put("alarmsOn", false)
                state.alarmMessage.trim().ifBlank { null }?.let { obj.put("alarmMessage", it) }
                state.alarmSound.trim().ifBlank { null }?.let { obj.put("alarmSound", it) }
                val snoozes = state.alarmSnooze.split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it > 0 }
                if (snoozes.isNotEmpty()) obj.put("snoozeMinutes", org.json.JSONArray(snoozes))
            }
            Metric.InputType.BOOLEAN -> {
                obj.put("tapMode",   state.tapMode)
                if (state.entryBehavior == "timestamped" && state.tapMode == "toggle") {
                    obj.put("tapMeans", state.tapMeans)
                }
                // Reset mode
                obj.put("resetMode", state.resetMode)
                obj.put("entryBehavior", state.entryBehavior)  // always written
                if (state.resetMode != "none") {
                    writePeriodDetails(obj, state)
                }
                when (state.boolGoalType) {
                    "target" -> when (state.boolGoalValue) {
                        "true"  -> obj.put("goalValue", true)
                        "false" -> obj.put("goalValue", false)
                    }
                    "count" -> state.boolGoalCount.toIntOrNull()?.let { obj.put("goalCount", it) }
                    "frequency" -> state.boolGoalFrequencyCount.toIntOrNull()?.let {
                        obj.put("goalFrequencyCount", it)
                        // Only persist target when it's false — true is the default, saving it is noise.
                        if (state.boolGoalFrequencyTarget == "false") obj.put("goalFrequencyTarget", false)
                    }
                }
            }
            Metric.InputType.STRING, Metric.InputType.SURVEY -> {
                state.satisfactionCount.toIntOrNull()?.let { obj.put("satisfactionCount", it) }
                obj.put("resetMode", state.resetMode)
                obj.put("entryBehavior", state.entryBehavior)
                writePeriodDetails(obj, state)
            }
            Metric.InputType.MULTIPLE_CHOICE -> {
                val arr = JSONArray()
                state.multipleChoiceOptions.forEach { arr.put(it) }
                obj.put("options", arr)
                state.satisfactionCount.toIntOrNull()?.let { obj.put("satisfactionCount", it) }
                obj.put("resetMode", state.resetMode)
                obj.put("entryBehavior", state.entryBehavior)
                writePeriodDetails(obj, state)
                if (state.allowFreeEntry) obj.put("allowFreeEntry", true)
            }
            Metric.InputType.SPACER -> {}
            Metric.InputType.ROOM   -> {}
            Metric.InputType.NOTE, Metric.InputType.TODO -> {
                // Standing-note reset: the note is editable up to the boundary,
                // then its content is logged (it already lives in the entry
                // history) and the editor clears. "none" (default) = never.
                obj.put("resetMode", state.resetMode)
                if (state.resetMode != "none") writePeriodDetails(obj, state)
                if (state.noteColourMode != "auto") obj.put("noteColourMode", state.noteColourMode)
                if (state.noteColourMode == "length") {
                    obj.put("noteLengthFull", state.noteLengthFull.toIntOrNull() ?: 500)
                }
                if (state.inputType == Metric.InputType.TODO && state.todoCleanup != "reset") {
                    obj.put("todoCleanup", state.todoCleanup)
                }
            }
        }
        if (state.goalPeriodMode != "same") {
            obj.put("goalPeriodMode", state.goalPeriodMode)
            when (state.goalPeriodMode) {
                "rolling" -> {
                    val gpHours = state.goalPeriodValue.toDoubleOrNull()?.let { v ->
                        when (state.goalPeriodUnit) {
                            "minutes" -> v / 60.0
                            "days"    -> v * 24.0
                            else      -> v
                        }
                    }
                    gpHours?.let { obj.put("goalPeriodHours", it) }
                }
                "fixed" -> {
                    val gpAnchor = when (state.goalPeriodFixedType) {
                        "weekly"  -> "${state.goalPeriodFixedWeekdays.sorted().joinToString(",")} ${state.goalPeriodFixedTime}"
                        "monthly" -> "${state.goalPeriodFixedDaysOfMonth.sorted().joinToString(",")} ${state.goalPeriodFixedTime}"
                        else      -> state.goalPeriodFixedTime
                    }
                    obj.put("goalPeriodAnchor", gpAnchor)
                }
            }
        }
        if (state.displayName.isNotBlank()) obj.put("displayName", state.displayName.trim())
        if (!state.showValue) obj.put("showValue", false)
        if (state.exportAsFile) obj.put("exportAsFile", true)
        if (state.resetMode != "none" && state.resetValue.isNotBlank()) {
            obj.put("resetValue", state.resetValue)
        }
        return obj.toString()
    }

    /**
     * Write the period detail keys (`periodHours`, `periodResetAnchor`) to [obj].
     * Does NOT write `resetMode` — callers are responsible for that before calling here.
     */
    private fun writePeriodDetails(obj: JSONObject, state: CreateMetricUiState) {
        val periodHours = state.periodValue.toDoubleOrNull()?.let { v ->
            when (state.periodUnit) {
                "minutes" -> v / 60.0
                "days"    -> v * 24.0
                else      -> v  // hours
            }
        }
        periodHours?.let { obj.put("periodHours", it) }
        if (state.resetMode == "fixed") {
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
