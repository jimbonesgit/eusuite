package com.eumeter.app.ui.screens.manage

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eumeter.app.data.local.SettingsDataStore
import com.eumeter.app.data.local.dao.RoomDao
import com.eumeter.app.data.local.entity.RoomEntity
import com.eumeter.app.ui.ActiveRoomStore
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.Panel
import com.eumeter.ui.survey.Survey
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.PanelRepository
import com.eumeter.app.domain.repository.SurveyRepository
import com.eumeter.app.domain.repository.TagRepository
import com.eumeter.ui.util.TimerEditItem
import com.eumeter.ui.util.timerOptionsToJson
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject

data class CreateMetricUiState(
    val name: String = "",
    val inputType: Metric.InputType = Metric.InputType.BOOLEAN,
    /** SURVEY type: id of the survey this metric launches; -1 = not chosen yet. */
    val surveyId: Long = -1L,
    val unit: String = "",
    val icon: String = "",
    // Two-slot colour model (see docs/design-system/COLOUR.md).
    // `completeColorHex` defaults to amber; `incompleteColorHex` is opt-in via the
    // "+ add incomplete colour" button and defaults to warm grey when not set.
    val completeColorHex: String = "",
    val incompleteColorHex: String = "",
    val description: String = "",
    val groupTag: String = "",
    val tags: String = "",
    val tapIncrement: String = "1",
    val accumulate: Boolean = true,        // NUMERIC: whether entries accumulate over the period
    val allowDecimals: Boolean = false,    // NUMERIC: false = integer-only values (saves as INTEGER)
    val entryMethod: String = "slider",   // "tap", "slider", "free"
    val sliderMin: String = "0",
    val sliderMax: String = "100",
    val sliderScale: String = "linear", // "linear" | "log"
    val goalValue: String = "",
    val goalDirection: String = "over",
    val goalCheckMode: String = "latest",
    val satisfactionCount: String = "",
    val resetMode: String = "fixed",       // "fixed" | "rolling" | "none"
    val resetValue: String = "",           // power-user: value metric resets to; empty = type default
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
    /** ROOM type only: an imported definition (file) overrides the form on save. */
    val roomImportCode: String = "",
    /** ROOM type only: start prompts, one per line ("label: a|b|c" = forced choice). */
    val roomPrompts: String = "",
    // ROOM: sessions required to record, or a free organisation space.
    // OFF by default (Jim: "defaults should not be requiring sessions"):
    // a new room is a space first; sessions are opted into. Written
    // explicitly either way — an ABSENT key still reads as required, so
    // rooms made before this default keep their meaning.
    val roomRequireSession: Boolean = false,
    /** ROOM: per-kind capture scope ("general"|"room"|"both"); absent = super-room. */
    val roomCaptureScopes: Map<String, String> = emptyMap(),
    /** ROOM: new sessions start as a blank slate (reset rows for every metric). */
    val roomCleanSlate: Boolean = true,
    /** ROOM: explicit opt-in to ALSO keep this room's data in the personal
     *  record. SECTIONED OFF IS THE DEFAULT — and a shared room can never
     *  opt in (the sync engine enforces it even if this flag lingers). */
    val roomStoreInPersonal: Boolean = false,
    /** Name of the room this one is being created INSIDE, when the form was
     *  opened from within a room — null at the main home. A room created
     *  here is contained by that room. */
    val parentRoomName: String? = null,
    val editGraceMinutes: String = "5",
    val timerMode: String = "none",        // NUMERIC: "none" | "stopwatch" | "countdown"
    val countdownMinutes: String = "5",
    val timerPresets: List<TimerEditItem> = emptyList(), // TIMER type: preset list
    val timerSound: String = "none",                   // TIMER type: completion sound
    val alarmItems: List<com.eumeter.ui.util.AlarmEditItem> = emptyList(), // alarm entry method
    val alarmsOn: Boolean = true,                      // alarm armed switch (home-panel tap toggles it)
    val alarmMessage: String = "",                     // optional message shown on ring
    val alarmSound: String = "",                       // ring sound URI ("" = system default alarm)
    val alarmSnooze: String = "10",                    // snooze choices, comma-separated minutes ("" = none)
    val reminderItems: List<com.eumeter.ui.util.ReminderEditItem> = emptyList(), // REMINDER: the managed list
    val reminderMode: String = "single",               // REMINDER: "single" (the panel IS one reminder) | "manager" (a set behind a door)
    val noteColourMode: String = "auto",               // NOTE panel colour: "auto" | "lit" | "unlit" | "length" (lerp by content length) | "checkDone" (bright when all tasks ticked) | "checkProgress" (lerp by tasks done)
    val noteLengthFull: String = "500",                // NOTE "length" mode: characters at which the panel is fully lit
    val todoCleanup: String = "reset",                 // TODO: finished-task sweep cadence: "reset" (with the reset) | "daily" | "weekly" | "monthly" | "never"
    val tapMode: String = "toggle",        // BOOLEAN: "toggle" | "split"
    val entryBehavior: String = "until-changed", // "until-changed" | "timestamped"; only when resetMode == "none"
    val tapMeans: String = "true",         // BOOLEAN (entryBehavior=timestamped, tapMode=toggle): "true" | "false"
    // BOOLEAN goal
    val boolGoalType: String = "",              // "" = none | "target" = on/off target | "count" = X times per period | "frequency" = N sub-periods with target state
    val boolGoalValue: String = "",             // for boolGoalType=="target": "true" | "false"
    val boolGoalCount: String = "",             // for boolGoalType=="count": int
    val boolGoalFrequencyCount: String = "",    // for boolGoalType=="frequency": required qualifying sub-periods
    val boolGoalFrequencyTarget: String = "true", // for boolGoalType=="frequency": "true"|"false"
    val displayName: String = "",         // optional display name, stored in config JSON
    val multipleChoiceOptions: List<String> = emptyList(),
    val allowFreeEntry: Boolean = false,
    val showValue: Boolean = true,
    /** Backup writes this metric's history as a readable exports/ file (NOTE metrics always export). */
    val exportAsFile: Boolean = false,
    // Goal period (separate from reset period — "same" = tied to reset period)
    val goalPeriodMode: String = "same",                    // "same" | "rolling" | "fixed"
    val goalPeriodValue: String = "48",
    val goalPeriodUnit: String = "hours",
    val goalPeriodFixedType: String = "daily",
    val goalPeriodFixedTime: String = "04:00",
    val goalPeriodFixedWeekdays: List<String> = listOf("MON"),
    val goalPeriodFixedDaysOfMonth: List<Int> = listOf(1),
    val isSaving: Boolean = false,
    val savedSuccessfully: Boolean = false,
    val error: String? = null,
    /** -1 = create standalone panel; >0 = add into the given compound panel. */
    val targetPanelId: Long = -1L,
)

/**
 * Apply sensible per-type defaults when the user switches input types.
 * Called from the type-picker dropdown onClick in both Create and Edit screens.
 *
 * - BOOLEAN / NUMERIC : reset resetMode from "none" back to "fixed" when switching
 *   from a type that defaults to no-reset.
 * - BOOLEAN           : preserve "timestamped" entry behavior when switching back;
 *   only until-changed (the non-BOOLEAN default) is bumped to fixed-reset.
 */
internal fun CreateMetricUiState.withTypeDefaults(): CreateMetricUiState = when (inputType) {
    Metric.InputType.BOOLEAN ->
        // NO COERCION. This used to bump "until-changed + no reset" to
        // resetMode "fixed", on the theory the two were the same thing
        // stored differently — they are NOT: "fixed" writes a reset-to-
        // false row every period, "none" never does. The bump silently
        // turned "this stays yes until I say otherwise" into "this turns
        // itself off daily" — the user's stated semantics inverted (a
        // backfilled past yes then flipped off within the minute, Jim).
        // Until-changed with no reset is the canonical persistent boolean
        // and stands exactly as configured.
        this
    Metric.InputType.NUMERIC, Metric.InputType.INTEGER ->
        copy(resetMode = if (resetMode == "none") "fixed" else resetMode)
    // Standing notes are always editable; the edit-lock UI is hidden for them.
    // Reset defaults to "none" (never) — log-and-clear periods are opt-in.
    Metric.InputType.NOTE ->
        copy(editLockMode = Metric.EditLockMode.ALWAYS_EDITABLE, resetMode = "none")
    // To-do lists: same editability; progress colour is their point.
    Metric.InputType.TODO ->
        copy(editLockMode = Metric.EditLockMode.ALWAYS_EDITABLE, resetMode = "none",
             noteColourMode = "checkProgress")
    // Durations add up per period by default (time spent is naturally an event stream).
    // Durations start with NO clocks — typed entry only; stopwatch and
    // countdown are opt-in toggles.
    Metric.InputType.DURATION ->
        copy(accumulate = true, resetMode = if (resetMode == "none") "fixed" else resetMode)
    // Alarms start with one daily ring so the form is never a blank wall.
    Metric.InputType.ALARM ->
        copy(alarmItems = alarmItems.ifEmpty { listOf(com.eumeter.ui.util.AlarmEditItem()) })
    // Reminders likewise start with one item ready to fill in.
    Metric.InputType.REMINDER ->
        copy(reminderItems = reminderItems.ifEmpty { listOf(com.eumeter.ui.util.ReminderEditItem()) })
    else -> this
}

@HiltViewModel
class CreateMetricViewModel @Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext private val appContext: android.content.Context,
    private val metricRepository: MetricRepository,
    private val panelRepository : PanelRepository,
    private val settings        : SettingsDataStore,
    private val tagRepository   : TagRepository,
    private val roomDao         : RoomDao,
    private val activeRoomStore : ActiveRoomStore,
    private val surveyRepository: SurveyRepository,
    private val repairCabinets  : com.eumeter.app.domain.usecase.RepairCabinetsUseCase,
    private val nameScope       : com.eumeter.app.domain.usecase.MetricNameScopeUseCase,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val targetPanelId: Long = savedStateHandle["targetPanelId"] ?: -1L

    private val _uiState = MutableStateFlow(CreateMetricUiState())
    val uiState: StateFlow<CreateMetricUiState> = _uiState.asStateFlow()

    /** The colour of the room this metric is being made in (null on home) — every picker offers it. */
    private val _roomColorHex = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val roomColorHex: kotlinx.coroutines.flow.StateFlow<String?> = _roomColorHex.asStateFlow()

    init {
        // Metrics born inside a room wear the room's colour by default —
        // customizable like always, but the room feels coherent for free.
        // On home the THEME colour plays the same part (Settings ›
        // Appearance): home is treated exactly as a room in that colour.
        viewModelScope.launch {
            val roomId = activeRoomStore.activeRoomId.value ?: run {
                val theme = settings.themeColorHex.first() ?: return@launch
                _uiState.value = _uiState.value.let {
                    if (it.completeColorHex.isBlank()) it.copy(completeColorHex = theme) else it
                }
                return@launch
            }
            val room   = roomDao.getRoomById(roomId) ?: return@launch
            // A room created in here will be CONTAINED by this room — the
            // form says so, since it changes who can reach it.
            _uiState.value = _uiState.value.copy(parentRoomName = room.name)
            val colour = runCatching {
                org.json.JSONObject(room.config).optString("bannerColorHex").takeIf { it.isNotBlank() }
            }.getOrNull() ?: return@launch
            _roomColorHex.value = colour
            _uiState.value = _uiState.value.let {
                if (it.completeColorHex.isBlank()) it.copy(completeColorHex = colour) else it
            }
        }
    }

    /**
     * New rooms default to the next colour in a dedicated sequence (hues
     * distinct from the standard metric presets) — visual distinction with
     * zero fuss; fully changeable.
     */
    /** New alarm metrics default to the calmest-sounding system alarm tone we
     *  can find by title — peaceful beats jarring; users can always change it. */
    fun prefillAlarmSound() {
        if (_uiState.value.alarmSound.isNotBlank()) return
        // Dvořák first (Jim's pick), then anything calm-sounding by title.
        val calm = listOf("dvorak", "dvořák", "sunrise", "dawn", "gentle", "calm", "peace", "soft",
                          "morning", "breeze", "ocean", "stream", "flutter", "awaken", "serene", "chime")
        val pick = runCatching {
            val mgr = android.media.RingtoneManager(appContext).apply {
                setType(android.media.RingtoneManager.TYPE_ALARM)
            }
            val cursor = mgr.cursor
            val titles = buildList {
                while (cursor.moveToNext()) {
                    add(cursor.getString(android.media.RingtoneManager.TITLE_COLUMN_INDEX) to cursor.position)
                }
            }
            // Keyword priority order, not device order — "dvorak" wins if present.
            calm.firstNotNullOfOrNull { kw ->
                titles.firstOrNull { it.first.lowercase().contains(kw) }
            }?.let { mgr.getRingtoneUri(it.second).toString() }
        }.getOrNull()
        if (pick != null) update { copy(alarmSound = pick) }
    }

    fun prefillRoomColour() {
        viewModelScope.launch {
            if (_uiState.value.completeColorHex.isNotBlank()) return@launch
            val count = roomDao.observeRooms().first().size
            val next  = com.eumeter.ui.util.ROOM_COLOUR_SEQUENCE[count % com.eumeter.ui.util.ROOM_COLOUR_SEQUENCE.size]
            _uiState.value = _uiState.value.let {
                if (it.completeColorHex.isBlank()) it.copy(completeColorHex = next) else it
            }
        }
    }

    val availableTagNames: StateFlow<List<String>> = tagRepository.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Surveys offered in the SURVEY-type picker. */
    val availableSurveys: StateFlow<List<Survey>> = surveyRepository.observeActiveSurveys()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun addTag(name: String) {
        viewModelScope.launch { tagRepository.insert(name) }
    }

    init {
        viewModelScope.launch {
            val raw = settings.defaultEditLockMode.first()
            val mode = when (raw.uppercase()) {
                "ALWAYS_EDITABLE" -> Metric.EditLockMode.ALWAYS_EDITABLE
                else              -> Metric.EditLockMode.GRACE_WINDOW
            }
            _uiState.value = _uiState.value.copy(editLockMode = mode, targetPanelId = targetPanelId)
        }
    }

    fun update(block: CreateMetricUiState.() -> CreateMetricUiState) {
        _uiState.value = _uiState.value.block()
    }

    fun save() {
        // Alarms don't need names — "just an alarm at that time". Auto-name
        // from the first configured time when left blank, BEFORE snapshotting.
        _uiState.value.let { s0 ->
            if (s0.inputType == Metric.InputType.ALARM && s0.name.isBlank()) {
                val t = s0.alarmItems.firstOrNull()?.time?.trim().orEmpty().ifBlank { "alarm" }
                _uiState.value = s0.copy(name = "Alarm $t")
            }
        }
        val state = _uiState.value
        val importedRoomCode = state.inputType == Metric.InputType.ROOM && state.roomImportCode.isNotBlank()
        if (state.inputType != Metric.InputType.SPACER && !importedRoomCode && state.name.isBlank()) {
            _uiState.value = state.copy(error = "Name is required")
            return
        }
        viewModelScope.launch {
            _uiState.value = state.copy(isSaving = true, error = null)
            try {
                // Spacer: no metric record, just a panel with colour stored in displayConfig.
                if (state.inputType == Metric.InputType.SPACER) {
                    val color = state.completeColorHex.trimOrNull() ?: ""
                    val displayConfig = org.json.JSONObject()
                        .put("spacer", true)
                        .run { if (color.isNotBlank()) put("spacerColor", color) else this }
                        .toString()
                    val (col, row) = nextFreeCell()
                    panelRepository.insertPanel(
                        panel     = Panel(gridCol = col, gridRow = row, gridColSpan = 2, gridRowSpan = 2, displayConfig = displayConfig,
                                          gridPage = activeRoomStore.currentPage.value,
                                          roomId = activeRoomStore.activeRoomId.value,
                                          drawerUid = activeRoomStore.activeDrawerUid.value),
                        metricIds = emptyList(),
                    )
                    _uiState.value = _uiState.value.copy(isSaving = false, savedSuccessfully = true)
                    return@launch
                }

                // ROOM: no metric record — create the room itself plus its
                // door panel on the current surface. The door's displayConfig
                // carries the room id; the room's own panels come later,
                // created from inside the room.
                if (state.inputType == Metric.InputType.ROOM) {
                    // A pasted room code (shared definition) wins over the form.
                    val imported = state.roomImportCode.takeIf { it.isNotBlank() }
                        ?.let { com.eumeter.ui.room.RoomCodec.decode(it) }
                    if (state.roomImportCode.isNotBlank() && imported == null) {
                        _uiState.value = _uiState.value.copy(isSaving = false, error = "That doesn't look like a room code")
                        return@launch
                    }
                    // A room file can carry its own start survey — create it
                    // locally first so the config can reference the new id.
                    val importedSurveyId = imported?.startSurveyJson
                        ?.let { com.eumeter.ui.survey.SurveyCodec.decode(it) }
                        ?.let { surveyRepository.saveSurvey(it) }
                    val importedConfig = imported?.config?.let { raw ->
                        org.json.JSONObject(raw).apply {
                            importedSurveyId?.let { put("startSurveyId", it) }
                        }.toString()
                    }
                    val defaultRoomColour = if (state.completeColorHex.isBlank()) {
                        val count = roomDao.observeRooms().first().size
                        com.eumeter.ui.util.ROOM_COLOUR_SEQUENCE[count % com.eumeter.ui.util.ROOM_COLOUR_SEQUENCE.size]
                    } else null
                    // CONTAINMENT: a room created while you are inside
                    // another room lives INSIDE it — its folder nests in the
                    // parent's, so whoever can reach the parent reaches this
                    // too. Captured here because this is the only moment the
                    // "created inside A" context is unambiguous.
                    val parentUid = activeRoomStore.activeRoomId.value
                        ?.let { pid -> roomDao.getRoomById(pid) }
                        ?.takeIf { it.deletedAt == null }
                        ?.uid?.takeIf { it.isNotBlank() }
                    val roomId = roomDao.insertRoom(
                        RoomEntity(
                            parentRoomUid = parentUid,
                            name      = imported?.name ?: state.name.trim(),
                            config    = importedConfig ?: org.json.JSONObject()
                                .apply {
                                    (state.completeColorHex.trimOrNull() ?: defaultRoomColour)
                                        ?.let { put("bannerColorHex", it) }
                                    val prompts = state.roomPrompts.lines()
                                        .map { it.trim() }.filter { it.isNotEmpty() }
                                    if (prompts.isNotEmpty()) {
                                        put("prompts", org.json.JSONArray().apply { prompts.forEach { put(it) } })
                                    }
                                    state.tags.trimOrNull()?.let { put("tags", it) }
                                    if (state.surveyId > 0L) put("startSurveyId", state.surveyId)
                                    put("requireSession", state.roomRequireSession)
                                    if (!state.roomCleanSlate) put("sessionCleanSlate", false)
                                    if (state.roomStoreInPersonal) put("personalRecord", true)
                                    val scoped = state.roomCaptureScopes.filterValues { it != "general" }
                                    if (scoped.isNotEmpty()) {
                                        put("captureScope", org.json.JSONObject().apply {
                                            scoped.forEach { (k, v) -> put(k, v) }
                                        })
                                    }
                                }
                                .toString(),
                            createdAt = System.currentTimeMillis(),
                        )
                    )
                    val (col, row) = nextFreeCell()
                    panelRepository.insertPanel(
                        panel     = Panel(
                            gridCol = col, gridRow = row, gridColSpan = 2, gridRowSpan = 2,
                            displayConfig = org.json.JSONObject()
                                .put("roomDoorFor", roomId)
                                .put("panelName", imported?.name ?: state.name.trim())
                                .toString(),
                            gridPage = activeRoomStore.currentPage.value,
                            roomId  = activeRoomStore.activeRoomId.value,
                            drawerUid = activeRoomStore.activeDrawerUid.value,
                        ),
                        metricIds = emptyList(),
                    )
                    _uiState.value = _uiState.value.copy(isSaving = false, savedSuccessfully = true)
                    return@launch
                }

                // SURVEY: a survey IS a metric (1:1). If the chosen survey
                // already has its metric, add a home panel for it instead of
                // duplicating the metric.
                if (state.inputType == Metric.InputType.SURVEY) {
                    if (state.surveyId <= 0L) {
                        _uiState.value = _uiState.value.copy(isSaving = false, error = "Choose a survey, or create a new one")
                        return@launch
                    }
                    val surveyMetric = metricRepository.getMetricBySurveyId(state.surveyId)
                    if (surveyMetric != null) {
                        val (col, row) = nextFreeCell()
                        panelRepository.insertPanel(
                            panel     = Panel(gridCol = col, gridRow = row, gridColSpan = 2, gridRowSpan = 2,
                                              gridPage = activeRoomStore.currentPage.value,
                                              roomId = activeRoomStore.activeRoomId.value,
                                          drawerUid = activeRoomStore.activeDrawerUid.value),
                            metricIds = listOf(surveyMetric.id),
                        )
                        _uiState.value = _uiState.value.copy(isSaving = false, savedSuccessfully = true)
                        return@launch
                    }
                }

                val trimmedName = state.name.trim()
                // Unique within the record it is being made in — this room,
                // or the personal record — not across the whole device.
                if (nameScope.nameTaken(trimmedName, roomId = activeRoomStore.activeRoomId.value)) {
                    _uiState.value = _uiState.value.copy(isSaving = false, error = "A metric named \"$trimmedName\" already exists here")
                    return@launch
                }

                val (col, row) = nextFreeCell()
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
                val builtConfig = buildConfig(state)
                // FILING (FILING_CABINET_SPEC.md §3, §16): a standing note
                // made inside a drawer is filed there; one made on home (or
                // a room's home) is filed AT HOME — the panel created below
                // is its filing panel either way. Home is the top of the
                // tree; no forced cabinet.
                val config = if (state.inputType.isNoteLike) {
                    val drawer = activeRoomStore.activeDrawerUid.value
                    if (drawer != null) com.eumeter.app.domain.model.Filing.file(builtConfig, drawer)
                    else com.eumeter.app.domain.model.Filing.fileAtHome(builtConfig)
                } else builtConfig
                // INTEGER = no decimal precision; NUMERIC = allows decimals.
                // accumulate is now stored separately in config, orthogonal to storage type.
                val effectiveInputType = if (
                    state.inputType == Metric.InputType.NUMERIC && !state.allowDecimals
                ) Metric.InputType.INTEGER else state.inputType
                val metric = Metric(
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
                    editLockMode     = if (state.inputType.isNoteLike)
                                           Metric.EditLockMode.ALWAYS_EDITABLE
                                       else state.editLockMode,
                    editGraceMinutes = state.editGraceMinutes.toIntOrNull() ?: 5,
                    createdAt        = System.currentTimeMillis(),
                )
                val metricId = metricRepository.insertMetric(metric)

                if (targetPanelId > 0L) {
                    // Add directly into the existing compound panel
                    val existing = panelRepository.observePanelsWithMetrics().first()
                        .firstOrNull { it.panel.id == targetPanelId }
                        ?.metrics?.map { it.id } ?: emptyList()
                    panelRepository.updatePanelMetrics(targetPanelId, existing + metricId)
                } else {
                    // Create a default 1×1 panel alongside the metric
                    val (col, row) = nextFreeCell()
                    panelRepository.insertPanel(
                        panel     = Panel(gridCol = col, gridRow = row, gridColSpan = 2, gridRowSpan = 2,
                                          gridPage = activeRoomStore.currentPage.value,
                                          roomId = activeRoomStore.activeRoomId.value,
                                          drawerUid = activeRoomStore.activeDrawerUid.value),
                        metricIds = listOf(metricId),
                    )
                }

                if (state.inputType.isNoteLike && activeRoomStore.activeDrawerUid.value == null) {
                    runCatching { repairCabinets() }
                }
                _uiState.value = _uiState.value.copy(isSaving = false, savedSuccessfully = true)
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(isSaving = false, error = e.message)
            }
        }
    }

    private suspend fun nextFreeCell(): Pair<Int, Int> {
        // New panels land on the PAGE the user is looking at, on the surface
        // they're looking at (main home or a room) — tapping empty space on
        // page 3 creates the panel on page 3, visibly, never on a page the
        // user isn't watching.
        val page = activeRoomStore.currentPage.value
        val existing = panelRepository.observePanelsWithMetrics().first()
            .filter {
                it.panel.gridPage == page && it.panel.roomId == activeRoomStore.activeRoomId.value &&
                    it.panel.drawerUid == activeRoomStore.activeDrawerUid.value
            }
        val occupied = buildSet<Pair<Int, Int>> {
            existing.forEach { pwm ->
                for (r in 0 until pwm.panel.gridRowSpan)
                    for (c in 0 until pwm.panel.gridColSpan)
                        add((pwm.panel.gridCol + c) to (pwm.panel.gridRow + r))
            }
        }
        repeat(1000) { row ->
            for (col in 0 until com.eumeter.ui.grid.GRID_COLUMNS step 2) {
                if ((col to row) !in occupied && (col + 1 to row) !in occupied
                    && (col to row + 1) !in occupied && (col + 1 to row + 1) !in occupied
                ) return Pair(col, row)
            }
        }
        return Pair(0, 0)
    }

    /** The metric's config JSON — one shared definition, in :ui-core
     *  (MetricForm.toConfigJson). It lived here twice, and the copies
     *  had drifted: this path silently dropped boolean frequency goals. */
    private fun buildConfig(state: CreateMetricUiState): String = state.buildSharedConfig()


    private fun String.trimOrNull(): String? = trim().ifBlank { null }
}
