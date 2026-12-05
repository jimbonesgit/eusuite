package com.eumeter.app.ui.screens.manage

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eumeter.app.data.local.dao.MetricEntryDao
import com.eumeter.app.domain.effectiveEntryBehavior
import com.eumeter.app.domain.effectiveEntrySemantics
import com.eumeter.app.domain.effectiveResetMode
import com.eumeter.app.domain.model.Metric
import com.eumeter.ui.survey.Survey
import com.eumeter.app.ui.toPanelEntry
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.SurveyRepository
import com.eumeter.app.domain.repository.TagRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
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
    private val nameScope       : com.eumeter.app.domain.usecase.MetricNameScopeUseCase,
    private val roomDao         : com.eumeter.app.data.local.dao.RoomDao,
    private val exactAlarmAsk   : com.eumeter.app.data.time.ExactAlarmAsk,
    private val fileNote        : com.eumeter.app.domain.usecase.FileNoteUseCase,
    surveyRepository            : SurveyRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val metricId: Long = checkNotNull(savedStateHandle["metricId"])

    /** The colour of the room this metric belongs to (null in the personal record) — every picker offers it. */
    private val _roomColorHex = MutableStateFlow<String?>(null)
    val roomColorHex: StateFlow<String?> = _roomColorHex.asStateFlow()
    init {
        viewModelScope.launch {
            val roomId = runCatching { nameScope.scopeRoomIdOf(metricId) }.getOrNull() ?: return@launch
            val room = roomDao.getRoomById(roomId)?.takeIf { it.deletedAt == null } ?: return@launch
            _roomColorHex.value = runCatching {
                org.json.JSONObject(room.config).optString("bannerColorHex").takeIf { it.isNotBlank() }
            }.getOrNull()
        }
    }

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

    /** For the goal builder's "met right now": this metric's id and its own entries (null until read). */
    val goalMetricId: Long get() = metricId
    val goalEntries: StateFlow<List<com.eumeter.ui.model.PanelEntry>?> = metricRepository.observeEntriesForMetric(metricId)
        .map { list -> list.map { it.toPanelEntry() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The metric as loaded — save() preserves its identity fields and detects type changes. */
    private var original: Metric? = null

    init {
        viewModelScope.launch {
            val metric = metricRepository.getMetricById(metricId)
            original = metric
            if (metric != null) _uiState.value = metric.toUiState()
            _hasEntries.value = metricEntryDao.countAllForMetric(metricId) > 0
            if (metric?.inputType?.isNoteLike == true) refreshFiling()
        }
    }

    // ── Filing (Jim, 2026-10-25: "quickly refile a note's home location
    // without opening it"). Housing is a record fact about the note, so it
    // sits here with the note's other facts: long-press the panel, gear,
    // "Change…" — the note itself never opens. The same File-in picker and
    // the same move as the editor's and a drop onto a door.
    private val _filedIn = MutableStateFlow<String?>(null)
    /** "Work › Invoices", "Unsorted" or "Home" — where the note is housed; null until known. */
    val filedIn: StateFlow<String?> = _filedIn.asStateFlow()

    private val _fileDestinations = MutableStateFlow<List<com.eumeter.ui.cabinet.WindowDestination>?>(null)
    val fileDestinations: StateFlow<List<com.eumeter.ui.cabinet.WindowDestination>?> = _fileDestinations.asStateFlow()

    fun openFileIn() { viewModelScope.launch { _fileDestinations.value = fileNote.destinations(metricId) } }
    fun closeFileIn() { _fileDestinations.value = null }

    fun fileAt(key: String, newDrawerName: String? = null) {
        viewModelScope.launch {
            fileNote.fileAt(metricId, key, newDrawerName)
            _fileDestinations.value = null
            refreshFiling()
        }
    }

    /**
     * Re-read the metric after a refile. save() carries the loaded config
     * forward (buildSharedConfig's existingConfig), so a stale [original]
     * would write the OLD drawerUid back over the move on Save.
     */
    private suspend fun refreshFiling() {
        metricRepository.getMetricById(metricId)?.let { original = it }
        val dests = fileNote.destinations(metricId)
        val byKey = dests.associateBy { it.key }
        _filedIn.value = dests.firstOrNull { it.current }?.let { cur ->
            val path = ArrayDeque<String>()
            var node: com.eumeter.ui.cabinet.WindowDestination? = cur
            var hops = 0
            while (node != null && hops++ < 32) { path.addFirst(node.label); node = node.parentKey?.let { byKey[it] } }
            path.joinToString(" \u203A ")
        } ?: "Home"
    }

    fun update(block: CreateMetricUiState.() -> CreateMetricUiState) {
        _uiState.value = _uiState.value.block()
    }

    fun save() {
        val state = _uiState.value
        // An alarm may be unnamed: cleared, it goes back to "Alarm 07:30".
        val unnamedAlarm = state.inputType == Metric.InputType.ALARM && state.name.isBlank()
        // Its automatic name follows its mode: "Timer" / "Stopwatch".
        val unnamedTimer = state.inputType == Metric.InputType.TIMER &&
            (state.name.isBlank() || com.eumeter.ui.time.isAutoTimerName(state.name))
        if (state.name.isBlank() && !unnamedAlarm && !unnamedTimer && !state.isSingleReminder) {
            _uiState.value = state.copy(error = "Name is required")
            return
        }
        if (state.inputType == Metric.InputType.ALARM) {
            (com.eumeter.ui.util.alarmItemsProblem(state.alarmItems)
                ?: com.eumeter.ui.util.alarmSnoozeProblem(state.alarmSnooze))?.let { why ->
                _uiState.value = state.copy(error = why)
                return
            }
        }
        if (state.inputType == Metric.InputType.TIMER) {
            com.eumeter.ui.time.timerFormProblem(state.timerMode, state.timerLength)?.let { why ->
                _uiState.value = state.copy(error = why)
                return
            }
        }
        viewModelScope.launch {
            _uiState.value = state.copy(isSaving = true, error = null)
            try {
                // A single reminder's name follows its words, every save.
                val state = if (state.isSingleReminder) state.withSingleReminderNamed() else state
                val trimmedName = when {
                    unnamedAlarm -> nameScope.freeName(
                        com.eumeter.ui.time.alarmAutoName(
                            com.eumeter.ui.util.firstAlarmTime(state.alarmItems),
                        ),
                        roomId = nameScope.scopeRoomIdOf(metricId), exceptId = metricId,
                    )
                    unnamedTimer -> nameScope.freeName(
                        com.eumeter.ui.time.timerAutoName(state.timerMode),
                        roomId = nameScope.scopeRoomIdOf(metricId), exceptId = metricId,
                    )
                    state.isSingleReminder -> nameScope.freeName(
                        state.name, roomId = nameScope.scopeRoomIdOf(metricId), exceptId = metricId,
                    )
                    else -> state.name.trim()
                }
                // Unique within this metric's own record (its room, or the
                // personal record), not across the whole device.
                if (nameScope.nameTaken(trimmedName, roomId = nameScope.scopeRoomIdOf(metricId), exceptId = metricId)) {
                    _uiState.value = _uiState.value.copy(isSaving = false, error = "A metric named \"$trimmedName\" already exists here")
                    return@launch
                }
                if (state.inputType == Metric.InputType.REMINDER) {
                    // A single reminder is validated as the one item it shows;
                    // rows hidden by the kind switch must not block the save.
                    com.eumeter.ui.util.reminderItemsProblem(
                        if (state.reminderMode == "manager") state.reminderItems else state.reminderItems.take(1),
                    )?.let { why ->
                        _uiState.value = _uiState.value.copy(isSaving = false, error = why)
                        return@launch
                    }
                }
                // SETTINGS ARE NOT THE MANAGER: a reminder manager's set is
                // whatever the record holds NOW, not this form's snapshot.
                val config = com.eumeter.ui.time.configKeepingStoredReminders(
                    buildConfig(state), metricRepository.getMetricById(metricId)?.config,
                )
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
                    name             = trimmedName,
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
                // An armed alarm just saved wants to ring on time: ask now,
                // not on some later panel tap.
                if (effectiveInputType == Metric.InputType.ALARM && com.eumeter.ui.time.alarmsOn(config)) exactAlarmAsk.requestForAlarm()
                _uiState.value = _uiState.value.copy(isSaving = false, savedSuccessfully = true)
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(isSaving = false, error = "Not saved — " + com.eumeter.app.domain.plainError(e))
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
        // Derive UI fields from the bridge so that both old (stateMode/periodMode)
        // and new (resetMode/entryBehavior) config formats round-trip correctly.
        // WHAT IS STORED IS WHAT IS SHOWN. This used to "auto-correct"
        // rolling to "none" for event metrics AT EDITOR OPEN — and since
        // the editor is the save source, the next save destroyed the
        // stored rolling window (the runtime engine tolerates the
        // combination fine). If a combination is truly invalid, refuse it
        // at selection time — never silently rewrite a stored choice.
        val resolvedResetMode     = effectiveResetMode(cfg, inputType)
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
            tapMode               = cfg.optString("tapMode", "toggle"),
            tapMeans              = cfg.optString("tapMeans", "true"),
            boolGoalValue             = if (cfg.has("goalValue") && effectiveInputType == Metric.InputType.BOOLEAN) cfg.optBoolean("goalValue", true).toString() else "",
            boolGoalType              = boolGoalType,
            boolGoalCount             = boolGoalCount,
            boolGoalFrequencyCount    = boolGoalFrequencyCount,
            boolGoalFrequencyTarget   = boolGoalFrequencyTarget,
            showValue             = cfg.optBoolean("showValue", true),
            tileChannels          = com.eumeter.ui.model.TileChannels.fromJson(cfg.optJSONObject(com.eumeter.ui.model.TileChannels.KEY)),
            goalExprJson          = cfg.optJSONObject("goalExpr")?.toString(),
            exportAsFile          = cfg.optBoolean("exportAsFile", false),
            displayName           = cfg.optString("displayName", ""),
            multipleChoiceOptions = options,
            allowFreeEntry        = cfg.optBoolean("allowFreeEntry", false),
            alarmItems            = if (effectiveInputType == Metric.InputType.ALARM) com.eumeter.ui.util.parseAlarmEditItems(config) else emptyList(),
            reminderItems         = if (effectiveInputType == Metric.InputType.REMINDER) com.eumeter.ui.util.parseReminderEditItems(config) else emptyList(),
            reminderMode          = com.eumeter.ui.time.reminderMode(config),
            reminderClearWhenPassed = com.eumeter.ui.time.reminderClearsWhenPassed(config),
            alarmsOn              = cfg.optBoolean("alarmsOn", true),
            alarmMessage          = cfg.optString("alarmMessage", ""),
            alarmSound            = cfg.optString("alarmSound", ""),
            timerMode             = com.eumeter.ui.time.timerMode(config),
            timerLength           = com.eumeter.ui.time.formatTimerClock(com.eumeter.ui.time.timerSecs(config)),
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

    /** The metric's config JSON — one shared definition, in :ui-core
     *  (MetricForm.toConfigJson). It lived here twice, and the copies
     *  had drifted: this path silently dropped boolean frequency goals. */
    private fun buildConfig(state: CreateMetricUiState): String =
        state.buildSharedConfig(existingConfig = original?.config)


    private fun String.trimOrNull(): String? = trim().ifBlank { null }
}
