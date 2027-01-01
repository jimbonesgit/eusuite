package com.eumeter.app.ui.screens.log

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eumeter.app.data.local.SettingsDataStore
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.domain.model.Pulse
import com.eumeter.app.data.local.dao.AudioDao
import com.eumeter.app.data.local.dao.HueDao
import com.eumeter.app.data.local.dao.AnnotationDao
import com.eumeter.app.data.local.dao.NoteDao
import com.eumeter.app.data.local.dao.RoomDao
import com.eumeter.app.data.local.entity.AudioEntity
import com.eumeter.app.data.local.entity.HueEntity
import com.eumeter.app.data.local.entity.AnnotatedKind
import com.eumeter.app.data.local.entity.AnnotationEntity
import com.eumeter.app.data.local.entity.NoteEntity
import com.eumeter.app.data.local.entity.RoomSessionEntity
import com.eumeter.app.data.local.entity.NoteType
import com.eumeter.ui.survey.SurveyResponse
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.PulseRepository
import com.eumeter.ui.time.periodAnchorMs
import com.eumeter.app.domain.repository.SurveyRepository
import com.eumeter.app.domain.repository.TagRepository
import com.eumeter.app.ui.label
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import com.eumeter.app.ui.toLogAudios
import com.eumeter.app.ui.toLogEntries
import com.eumeter.app.ui.toLogHues
import com.eumeter.app.ui.toLogNotes
import com.eumeter.app.ui.toLogPulses
import com.eumeter.app.ui.toLogSession
import com.eumeter.app.ui.toLogSurveyResponse
import com.eumeter.app.ui.toPanelMetrics
import com.eumeter.ui.model.PanelEntry
import com.eumeter.ui.model.PanelMetric
import com.eumeter.ui.log.BrowseCategory
import com.eumeter.ui.log.BrowseMetric
import com.eumeter.ui.log.BrowseRoom
import com.eumeter.ui.log.GridPeriodUnit
import com.eumeter.ui.log.LogDay
import com.eumeter.ui.log.LogEntry
import com.eumeter.ui.log.LogEntryKind
import com.eumeter.ui.log.LogFilter
import com.eumeter.ui.log.LogGrid
import com.eumeter.ui.log.LogGridCell
import com.eumeter.ui.log.LogGridRow
import com.eumeter.ui.log.LogHue
import com.eumeter.ui.log.LogPulse
import com.eumeter.ui.log.LogSource
import com.eumeter.ui.log.LogState
import com.eumeter.ui.log.LogViewMode
import com.eumeter.ui.log.MetricScope
import com.eumeter.ui.log.buildLogState
import javax.inject.Inject
// ── Log models ────────────────────────────────────────────────────────────────
//
// The log's models and rules live in :ui-core (com.eumeter.ui.log) and are
// shared with the desktop — see LogAdapters.kt for the Room-entity edge, and
// ui-core/build.gradle.kts for why the sharing is at source level.
//
// They used to be declared HERE as well, against Room entities, with the same
// names on both sides: two implementations of one set of rules, free to drift
// into disagreeing about what the record says. Re-exporting them keeps every
// existing `LogEntryKind.PULSE` reference in this package working while there
// is now only one definition of what that means.

// ── Filters ───────────────────────────────────────────────────────────────────

/**
 * What the log screen renders, plus the two pieces of state that are the
 * SCREEN's and not the record's.
 *
 * [LogState] is the shared engine's output — days, browse index, grid, and
 * the filter that produced them. [expandedKey] and [pendingLockKey] are
 * interaction state: which row is open, and which delete is awaiting
 * confirmation. Those belong to this screen alone, so they stay here rather
 * than being pushed into a model the desktop also has to carry.
 */
sealed class LogUiState {
    data object Loading : LogUiState()
    data class Success(
        val state: LogState,
        /** "$type-$id" of the expanded entry, if one is open. */
        val expandedKey: String?,
        /** Key of the entry whose lock confirmation is pending. */
        val pendingLockKey: String?,
        /** True while the metric rows are the LIGHT projection (no note or
         *  to-do text, no tags, no lock stamps) — enough for Browse, not for
         *  a timeline or grid, which wait for the full rows. */
        val entriesPartial: Boolean = false,
    ) : LogUiState() {
        // Reading through to the state keeps every existing `state.days`,
        // `state.filter`, `state.browse` call site in LogScreen unchanged.
        val days get() = state.days
        val metrics get() = state.metrics
        val allMetrics get() = state.allMetrics
        val filter get() = state.filter
        val viewMode get() = state.viewMode
        val grid get() = state.grid
        val gridUnit get() = state.gridUnit
        val browse get() = state.browse
        val browseRooms get() = state.browseRooms
        val annotationCount get() = state.annotationCount
    }
    data class Error(val message: String) : LogUiState()
}


// ── ViewModel ─────────────────────────────────────────────────────────────────

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@HiltViewModel
class LogViewModel @Inject constructor(
    private val pulseRepository : PulseRepository,
    private val metricRepository: MetricRepository,
    private val tagRepository   : TagRepository,
    private val surveyRepository: SurveyRepository,
    private val noteDao         : NoteDao,
    private val hueDao          : HueDao,
    private val audioDao        : AudioDao,
    private val annotationDao   : AnnotationDao,
    private val panelDao        : com.eumeter.app.data.local.dao.PanelDao,
    private val roomDao         : RoomDao,
    private val settings        : SettingsDataStore,
    private val undoStore       : com.eumeter.app.ui.EntryUndoStore,
    private val routineCatalog  : com.eumeter.app.data.routine.RoutineCatalog,
    private val logMetricEntry  : com.eumeter.app.domain.usecase.LogMetricEntryUseCase,
) : ViewModel() {

    /** A word after an act, in the family's chip stack (EntryUndoStore.say; docs/FAMILY_UI.md §14). */
    fun say(text: String) { undoStore.say(text) }

    /** Every general metric with WHERE IT LIVES ("Home · page 1", a cabinet,
     *  "No tile"), in that order — the routine picker's order (never A–Z),
     *  reused by "Add past entry". */
    suspend fun metricPlaces(): List<Pair<Long, String>> =
        runCatching { routineCatalog.choices().map { it.id to it.place } }.getOrDefault(emptyList())

    // Expose pulse grace window as a StateFlow so LogScreen can use the live setting.
    val pulseGraceMs: StateFlow<Long> = settings.pulseGraceMinutes
        .map { it.toLong() * 60_000L }
        .stateIn(viewModelScope, SharingStarted.Eagerly, 5 * 60_000L)

    // Milliseconds before midnight that define the "start" of a logical day.
    // e.g. "04:00" → 14_400_000 ms. Entries before this time are grouped with the previous day.
    private val dayChangeOffsetMs: StateFlow<Long> = settings.dayChangeTime
        .map { time ->
            val parts = time.trim().split(":")
            val h = parts.getOrNull(0)?.toIntOrNull() ?: 4
            val m = parts.getOrNull(1)?.toIntOrNull() ?: 0
            (h * 60L + m) * 60_000L
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, 4 * 3_600_000L)

    /** Global week-start ("MON".."SUN") — one consistent calendar everywhere. */
    private val weekStartDay: StateFlow<String> = settings.weekStartDay
        .stateIn(viewModelScope, SharingStarted.Eagerly, "MON")

    val availableTagNames: StateFlow<List<String>> = tagRepository.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Each survey's title, for the line that says which survey's answers are shown. */
    val surveyTitles: StateFlow<Map<Long, String>> = surveyRepository.observeAllSurveys()
        .map { all -> all.associate { it.id to it.title } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    fun addTag(name: String) {
        viewModelScope.launch { tagRepository.insert(name) }
    }

    private val _uiState = MutableStateFlow<LogUiState>(LogUiState.Loading)
    val uiState: StateFlow<LogUiState> = _uiState.asStateFlow()

    private val _filter = MutableStateFlow(LogFilter())
    // The log LANDS on Browse: orientation first ("what do I have, where is
    // it"), timeline one tap away — the answer to "users can't navigate their
    // recordings".
    private val _viewMode = MutableStateFlow(LogViewMode.BROWSE)
    private val _gridUnit = MutableStateFlow(GridPeriodUnit.DAY)

    /** Single state for expanded/pending-lock to eliminate the race between combine and a
     *  separate patch coroutine. Both are now driven by the same combine flow. */
    private data class Interaction(val expandedKey: String?, val pendingLockKey: String?)
    private val _interaction = MutableStateFlow(Interaction(null, null))

    /**
     * WHICH ENTRY FEED. The log opens on Browse, which needs every row's
     * metric, time and flags and none of its writing — yet it observed the
     * FULL table: every saved version of every standing note and to-do,
     * megabytes of text hauled through Room and the heap before a single
     * count could be shown (Jim, 2026-09-23: "really really slow to
     * load"). Browse now reads the home pipeline's light projection; the
     * full rows are fetched the first time a timeline or grid is asked for
     * — those show text, tags and lock state — and kept from then on, so
     * flipping back and forth never re-reads.
     */
    private val _fullEntries = MutableStateFlow(false)
    private fun wantFullEntries() { _fullEntries.value = true }


    init {
        viewModelScope.launch {
            combine(
                combine(
                    pulseRepository.observeAll(),
                    noteDao.observeAll(),
                    roomDao.observeSessions(),
                    // every room with a row: a deleted room still owns its content (RoomSyncSupport.scopeRooms)
                    roomDao.observeAllRooms(),
                ) { pulses, notes, sessions, roomList ->
                    (pulses to notes) to (sessions to roomList)
                },
                combine(
                    hueDao.observeAll(),
                    audioDao.observeAll(),
                    surveyRepository.observeAllResponses(),
                    surveyRepository.observeAllSurveys(),
                ) { hues, audio, responses, surveys ->
                    Triple(hues, audio, responses to surveys.associate { it.id to it.title })
                },
                combine(
                    _fullEntries.flatMapLatest { full ->
                        if (full) metricRepository.observeAllEntries().map { it to false }
                        else metricRepository.observeAllEntriesLite().map { it to true }
                    },
                    metricRepository.observeAll(),
                    panelDao.observeAll(),
                    panelDao.observeAllPanelMetrics(),
                ) { entries, metrics, panels, panelMetrics ->
                    (entries to metrics) to (panels to panelMetrics)
                },
                combine(_filter, dayChangeOffsetMs, _viewMode, _gridUnit) { filter, offset, vm, gu -> (filter to offset) to (vm to gu) },
                _interaction,
            ) { pulsesNotesSessions, huesAudioSurveys, entriesAndMetrics, filterOffsetMode, interaction ->
                val (pulsesAndNotes, sessionData) = pulsesNotesSessions
                // Room-scoped captures (sessionId set by a room's "keep
                // captures in this room" toggle) belong to their session, not
                // the general timeline — they surface with the room's data.
                val (pulsesAll, notesAll)      = pulsesAndNotes
                // Room-ONLY captures stay out of the general streams; "both"
                // captures (roomId set, inRoomOnly false) appear here too.
                val pulses = pulsesAll.filter { !it.inRoomOnly }
                val notes  = notesAll.filter { !it.inRoomOnly }
                val (allSessions, roomList)    = sessionData
                // A DELETED room's sessions are the room's: they are not
                // rows of the general log, and come back with the room.
                val deadRoomIds = roomList.filter { it.deletedAt != null }.map { it.id }.toSet()
                val roomSessions = if (deadRoomIds.isEmpty()) allSessions else allSessions.filter { it.roomId !in deadRoomIds }
                val roomNames = roomList.filter { it.deletedAt == null }.associate { it.id to it.name }
                // A survey serving as a room's START SURVEY is room data: its
                // sittings belong to the room's sessions, and its (legacy
                // auto-created) metric must never pose as a general one. A
                // deleted room's start survey is still that room's.
                val roomStartSurveyIds: Set<Long> = roomList
                    .mapNotNull { r ->
                        runCatching { org.json.JSONObject(r.config).optLong("startSurveyId", -1L) }
                            .getOrDefault(-1L).takeIf { it > 0 }
                    }.toSet()
                val (huesAll, audioAll, surveyData) = huesAudioSurveys
                val hues      = huesAll.filter { !it.inRoomOnly }
                val audioList = audioAll.filter { !it.inRoomOnly }
                val (surveyResponses, surveyTitles) = surveyData
                val (entriesMetrics, panelData) = entriesAndMetrics
                val (entryFeed, metrics)        = entriesMetrics
                val (entries, entriesPartial)   = entryFeed
                val (panelList, panelMetricLinks) = panelData
                val (filterAndOffset, modeAndUnit) = filterOffsetMode
                val (filter, dayOffset)        = filterAndOffset
                val (viewMode, gridUnit)       = modeAndUnit
                val metricMap = metrics.associateBy { it.id }

                // ROOMS ARE SECTIONED OFF. A metric is room-owned when every
                // panel it sits on resolves (through compound parents) to the
                // same room. Room-owned data never blends into the general
                // timeline, browse lists or grid — the room is its own data
                // context, reached through its door and its session rows.
                val panelById = panelList.associateBy { it.id }
                fun roomOfPanel(panelId: Long): Long? {
                    var next = panelById[panelId]
                    var hops = 0
                    while (true) {
                        val cur = next ?: return null
                        if (hops++ >= 12) return null
                        // Super-room panels are WINDOWS out of the room — the
                        // panel renders inside, the metric stays general.
                        val superWindow = runCatching {
                            org.json.JSONObject(cur.displayConfig).optBoolean("superRoom")
                        }.getOrDefault(false)
                        if (superWindow) return null
                        cur.roomId?.let { return it }
                        next = cur.parentPanelId?.let { panelById[it] }
                    }
                }
                // ALL metrics within a room are WITHIN the room: ANY panel
                // placement inside a room claims the metric for that room.
                val roomOwnedMetricIds: Set<Long> = panelMetricLinks
                    .filter { roomOfPanel(it.panelId) != null }
                    .map { it.metricId }
                    .toSet() + metrics
                    .filter { m -> m.surveyId?.let { it in roomStartSurveyIds } == true }
                    .map { it.id }
                // Everything the log reads, in the shared engine's shape.
                // The filtering, grouping, browse counts and grid are all
                // computed by :ui-core's buildLogState — the SAME code the
                // desktop runs, so the two cannot drift.
                val recordedIn = HashMap<Long, MutableList<Long>>()
                fun rec(session: Long?, at: Long) { if (session != null) recordedIn.getOrPut(session) { ArrayList() } += at }
                entries.forEach { if (!it.isBackfill && !it.isReset && !it.isSummary) rec(it.sessionId, it.timestamp) }
                notes.forEach { rec(it.sessionId, it.timestamp) }; hues.forEach { rec(it.sessionId, it.timestamp) }
                audioList.forEach { rec(it.sessionId, it.timestamp) }; pulses.forEach { rec(it.sessionId, it.timestamp) }
                val source = LogSource(
                    metrics = metrics.toPanelMetrics(),
                    entries = entries.toLogEntries(),
                    notes = notes.toLogNotes(),
                    hues = hues.toLogHues(),
                    audio = audioList.toLogAudios(),
                    pulses = pulses.toLogPulses(),
                    sessions = roomSessions.map {
                        it.toLogSession(roomNames[it.roomId] ?: "Room", recordedIn[it.id].orEmpty())
                    },
                    surveyResponses = surveyResponses.map {
                        it.toLogSurveyResponse(surveyTitles[it.surveyId] ?: "Survey")
                    },
                    annotations = emptyList(),
                    // Deleted and archived rooms are not browse folders.
                    roomNames = roomList
                        .filter { it.deletedAt == null && !it.isArchived }
                        .associate { it.id to it.name },
                    roomStartSurveyIds = roomStartSurveyIds,
                )

                val state = buildLogState(
                    source = source,
                    filter = filter,
                    viewMode = viewMode,
                    gridUnit = gridUnit,
                    roomOwnedMetricIds = roomOwnedMetricIds,
                    dayOffsetMs = dayOffset,
                    // the record's week start was collected here and never handed on
                    weekStartDay = when (weekStartDay.value) {
                        "SUN" -> java.util.Calendar.SUNDAY; "TUE" -> java.util.Calendar.TUESDAY; "WED" -> java.util.Calendar.WEDNESDAY
                        "THU" -> java.util.Calendar.THURSDAY; "FRI" -> java.util.Calendar.FRIDAY; "SAT" -> java.util.Calendar.SATURDAY
                        else -> java.util.Calendar.MONDAY
                    },
                ).copy(
                    // The annotation count is a COUNT of rows this screen
                    // already observes separately; the source above leaves
                    // the list empty rather than duplicating that flow.
                    annotationCount = annotations.value.size,
                )

                LogUiState.Success(
                    state = state,
                    expandedKey = interaction.expandedKey,
                    pendingLockKey = interaction.pendingLockKey,
                    entriesPartial = entriesPartial,
                )
            }
                // OFF MAIN. A combine's transform runs in its collector's
                // context, and this one is collected in viewModelScope: the
                // whole log — every entry, note, hue and pulse converted and
                // grouped by buildLogState — was rebuilt on the main thread
                // on every database write while the log was open. The same
                // fix the home grid's use case already carries.
                .flowOn(kotlinx.coroutines.Dispatchers.Default)
                .collect { state -> _uiState.value = state }
        }
    }

    // ── Filter mutators ───────────────────────────────────────────────────────

    fun toggleKind(kind: LogEntryKind) {
        _filter.value = _filter.value.let {
            val all = LogEntryKind.entries.toSet()
            val next = when {
                // "All" is conceptually an alternative to the specific chips. Tapping a
                // specific chip while "All" is active switches the selection FROM all TO
                // just that one kind — what you tap is what you see — instead of the
                // counter-intuitive behaviour of deselecting that single kind.
                it.kinds == all   -> setOf(kind)
                kind in it.kinds  -> it.kinds - kind
                else              -> it.kinds + kind
            }
            // Clear metric narrow if METRIC is no longer selected.
            val nextNarrow = if (LogEntryKind.METRIC !in next) emptySet() else it.metricIdNarrow
            it.copy(kinds = next, metricIdNarrow = nextNarrow)
        }
    }

    /** Toggle the "All" master: if every kind is selected, clear to empty; otherwise select every kind. */
    fun toggleAllKinds() {
        _filter.value = _filter.value.let {
            val all = LogEntryKind.entries.toSet()
            if (it.kinds == all) it.copy(kinds = emptySet(), metricIdNarrow = emptySet())
            else it.copy(kinds = all)
        }
    }

    /** Jump-from-home: reset filters and show only this metric's entries. */
    fun focusMetric(metricId: Long) {
        _filter.value = LogFilter(
            kinds          = setOf(LogEntryKind.METRIC),
            metricIdNarrow = setOf(metricId),
        )
        _viewMode.value = LogViewMode.TIMELINE
        wantFullEntries()
    }

    /** Opened from Manage on one tag or one survey: once, so coming Back from an entry keeps the log as it was left. */
    fun openOn(tag: String?, surveyId: Long?) {
        if (openedOn) return
        openedOn = true
        if (tag != null) focusTag(tag) else if (surveyId != null) focusSurvey(surveyId)
    }
    private var openedOn = false

    /** From Manage tags: every entry that carries [tag], of archived metrics too (what the tag holds). */
    private fun focusTag(tag: String) {
        _filter.value = LogFilter(tags = setOf(tag), metricScope = MetricScope.All)
        _viewMode.value = LogViewMode.TIMELINE
        wantFullEntries()
    }

    /** From Manage surveys: the answers given to this one survey. */
    private fun focusSurvey(surveyId: Long) {
        _filter.value = LogFilter(kinds = setOf(LogEntryKind.SURVEY), surveyIdNarrow = surveyId)
        _viewMode.value = LogViewMode.TIMELINE
        wantFullEntries()
    }

    /** The × of the tag or survey the log was opened on: the whole log again. */
    fun clearFocus() { _filter.value = LogFilter() }

    /** Browse card tap: focus the timeline on one data type. */
    fun browseTo(kind: LogEntryKind) {
        _filter.value = LogFilter(kinds = setOf(kind))
        _viewMode.value = LogViewMode.TIMELINE
        wantFullEntries()
    }

    /** Toggle a specific metric in the per-metric narrow sub-filter (only meaningful when METRIC kind is on). */
    fun toggleMetricNarrow(metricId: Long) {
        _filter.value = _filter.value.let {
            val next = if (metricId in it.metricIdNarrow) it.metricIdNarrow - metricId else it.metricIdNarrow + metricId
            // When narrowing to specific metrics, focus to METRIC kind only.
            // When the narrow set is cleared, restore all kinds.
            val nextKinds = if (next.isNotEmpty()) setOf(LogEntryKind.METRIC)
                            else LogEntryKind.entries.toSet()
            it.copy(metricIdNarrow = next, kinds = nextKinds)
        }
    }

    fun clearMetricNarrow() {
        _filter.value = _filter.value.copy(metricIdNarrow = emptySet())
    }

    fun setMetricScope(scope: MetricScope) {
        _filter.value = _filter.value.copy(metricScope = scope, metricIdNarrow = emptySet())
    }

    fun toggleSystemEntries() {
        _filter.value = _filter.value.copy(showSystemEntries = !_filter.value.showSystemEntries)
    }

    /** Latest entry timestamp for a metric — lets the backfill sheet warn when
     *  the chosen time would make the new entry the metric's CURRENT state. */
    suspend fun latestEntryTimestamp(metricId: Long): Long? =
        metricRepository.getLatestEntry(metricId)?.timestamp

    /**
     * Insert a past-dated entry from the "add past entry" flow. Flagged
     * [MetricEntry.isBackfill] so analysis can tell backfilled data from
     * live-at-the-time logging.
     *
     * Semantics decisions (deliberate — see the backfill sheet's warning):
     *  - No hidden state-restoring entries are fabricated. For reset-mode
     *    metrics the existing period-boundary reset rows already expire a
     *    backfilled value; for until-changed metrics "latest entry = current
     *    state" is the type's definition, and the sheet warns the user when
     *    their backfill will become that latest entry.
     *  - Period summaries are derived data and are invalidated: any summary
     *    row for this metric covering the backfilled time or later is deleted
     *    so LogPeriodSummariesUseCase regenerates it including the new entry —
     *    otherwise already-summarized periods would keep stale totals forever.
     */
    fun addBackfillEntry(
        metricId    : Long,
        timestampMs : Long,
        valueNumeric: Double? = null,
        valueInt    : Long?   = null,
        valueBool   : Boolean? = null,
        valueText   : String?  = null,
        note        : String?  = null,
    ) {
        viewModelScope.launch {
            metricRepository.insertEntry(
                MetricEntry(
                    metricId     = metricId,
                    timestamp    = timestampMs,
                    valueNumeric = valueNumeric,
                    valueInt     = valueInt,
                    valueBool    = valueBool,
                    valueText    = valueText,
                    note         = note?.trim()?.ifBlank { null },
                    isBackfill   = true,
                    // The offset AT THE BACKFILLED MOMENT, not now's — the
                    // default stamps today's offset, which is an hour off
                    // across a DST boundary and skews the recorded-time
                    // editor's wheel face for that entry.
                    tzOffsetMin  = com.eumeter.app.domain.currentTzOffsetMin(timestampMs),
                )
            )
            // Invalidate summaries made stale by the new historical entry.
            // (Summary rows are stamped at their period's END, so any summary
            // whose period contains timestampMs has timestamp >= timestampMs.)
            metricRepository.observeAllEntries().first()
                .filter { it.metricId == metricId && it.isSummary && it.timestamp >= timestampMs }
                .forEach { metricRepository.deleteEntry(it) }
        }
    }

    /**
     * Set the time window for visible entries. Pass `null` on either side
     * for an open-ended bound; pass both `null` to clear the filter.
     */
    fun setDateRange(startMs: Long?, endMs: Long?) {
        _filter.value = _filter.value.copy(from = startMs, to = endMs)
    }

    fun clearDateRange() {
        _filter.value = _filter.value.copy(from = null, to = null)
    }

    fun setViewMode(mode: LogViewMode) {
        _viewMode.value = mode
        if (mode != LogViewMode.BROWSE) wantFullEntries()
    }
    fun setGridUnit(unit: GridPeriodUnit) { _gridUnit.value = unit }

    fun toggleExpanded(key: String) {
        _interaction.value = _interaction.value.let {
            it.copy(expandedKey = if (it.expandedKey == key) null else key)
        }
    }

    // Grace window check: returns true if the entry can be edited without confirmation
    /** Whether an entry is still editable — the log's projections, since
     *  that is what the screen now renders. Same rule as before. */
    fun isEditable(entry: PanelEntry, metric: PanelMetric): Boolean {
        if (metric.editLockMode == Metric.EditLockMode.ALWAYS_EDITABLE.name) return true
        if (entry.editLockedAt != null) return false
        val graceMs = (metric.editGraceMinutes ?: 5) * 60_000L
        return System.currentTimeMillis() - entry.timestamp <= graceMs
    }

    /**
     * Whether a pulse is still within its edit grace window.
     *
     * Takes the LOG's projection rather than the domain Pulse: the log
     * renders shared models now, and a lock is decided by the timestamp and
     * the grace window, both of which the projection carries.
     */
    fun isPulseEditable(pulse: LogPulse, graceMs: Long = pulseGraceMs.value): Boolean {
        if (pulse.editLockedAt != null) return false
        return System.currentTimeMillis() - pulse.timestamp <= graceMs
    }

    fun requestEdit(key: String, isLocked: Boolean) {
        if (isLocked) {
            _interaction.value = _interaction.value.copy(pendingLockKey = key)
        } else {
            _interaction.value = _interaction.value.copy(expandedKey = key)
        }
    }

    fun confirmLockedEdit() {
        val key = _interaction.value.pendingLockKey ?: return
        _interaction.value = _interaction.value.copy(expandedKey = key, pendingLockKey = null)
    }

    fun dismissLockedEdit() {
        _interaction.value = _interaction.value.copy(pendingLockKey = null)
    }

    // ── Edit operations ───────────────────────────────────────────────────────

    /**
     * Save an edit to one entry.
     *
     * [mutate] is applied to the row as it stands in the database, not to the
     * projection the screen is holding: the projection deliberately drops the
     * sync stamps, and writing a reconstructed row back would erase them.
     */
    fun saveMetricEntry(entryId: Long, mutate: (MetricEntry) -> MetricEntry) {
        viewModelScope.launch {
            val entry = metricRepository.getEntryById(entryId) ?: return@launch
            logMetricEntry.edited(mutate(entry))
            _interaction.value = _interaction.value.copy(expandedKey = null)
        }
    }

    fun savePulse(pulseId: Long, score: Int, note: String?) {
        viewModelScope.launch {
            val pulse = pulseRepository.getById(pulseId) ?: return@launch
            pulseRepository.update(pulse.copy(score = score, note = note))
            _interaction.value = _interaction.value.copy(expandedKey = null)
        }
    }

    /**
     * Update the text note attached to an audio entry.
     * Text is stored directly on AudioEntity — no NoteEntity involved.
     */
    fun updateAudioText(audioId: Long, text: String) {
        viewModelScope.launch {
            val audio = audioDao.getById(audioId) ?: return@launch
            val trimmed = text.trim()
            audioDao.update(audio.copy(text = trimmed.ifBlank { null }))
        }
    }

    // ── The annotation REGISTRY ─────────────────────────────────────────────
    // Open-ended annotations attachable to ANY observation, any kind, any time
    // — never gated by edit locks or grace windows. Distinct from the
    // in-the-moment annotator view (which links companion entities at capture
    // time and writes the entities' own note fields): the registry lives in
    // its own table so future analyses can use annotations however users want.
    // Tags accompany the annotation but live on the ENTRY's own tags column
    // where one exists (queryability); survey responses keep tags on the
    // registry row since their table has none.

    /** (entryKind, entryId) → live annotation, for row display and dialog prefill. */
    val annotations: StateFlow<Map<Pair<String, Long>, AnnotationEntity>> =
        annotationDao.observeAll()
            .map { list -> list.associateBy { it.entryKind to it.entryId } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    // The annotate/delete family takes ROW IDS, not entities. The log renders
    // the shared projections now, which deliberately do not carry the sync
    // stamps an update has to preserve — so the row is re-read here, where
    // the DAOs already are, rather than being reconstructed from a view model.

    fun annotatePulse(pulseId: Long, text: String, tags: String?) {
        viewModelScope.launch {
            annotationDao.setFor(AnnotatedKind.PULSE.name, pulseId, text, null, System.currentTimeMillis())
            val pulse = pulseRepository.getById(pulseId) ?: return@launch
            if (tags != pulse.tags) pulseRepository.update(pulse.copy(tags = tags))
        }
    }

    fun annotateMetricEntry(entryId: Long, text: String, tags: String?) {
        viewModelScope.launch {
            annotationDao.setFor(AnnotatedKind.METRIC_ENTRY.name, entryId, text, null, System.currentTimeMillis())
            val entry = metricRepository.getEntryById(entryId) ?: return@launch
            if (tags != entry.tags) metricRepository.updateEntry(entry.copy(tags = tags))
        }
    }

    /**
     * Re-date a pulse — and everything captured in the same breath.
     *
     * The capture patch could correct a recorded time; the Log could not, so
     * once the patch's few seconds were up the correction was gone with it
     * (Jim). A pulse, its word, its hue and its audio are one moment joined
     * only by sharing a timestamp (PulseViewModel's same-timestamp linking),
     * so moving one and leaving the others would SPLIT that moment into
     * unrelated rows. They move together here exactly as they do there.
     *
     * Grace-gated like every other pulse edit, and re-checked off the stored
     * row rather than the projection the UI happened to be holding.
     */
    fun retimePulse(pulseId: Long, newTimestamp: Long) {
        viewModelScope.launch {
            val pulse = pulseRepository.getById(pulseId) ?: return@launch
            if (pulse.editLockedAt != null) return@launch
            if (System.currentTimeMillis() - pulse.timestamp > pulseGraceMs.value) return@launch
            val was = pulse.timestamp
            if (was == newTimestamp) return@launch
            pulseRepository.update(pulse.copy(timestamp = newTimestamp))
            // The companions of that moment, found the way they were linked.
            noteDao.getAtTimestamp(was).forEach { noteDao.update(it.copy(timestamp = newTimestamp)) }
            hueDao.getAtTimestamp(was).forEach { hueDao.update(it.copy(timestamp = newTimestamp)) }
            audioDao.getAtTimestamp(was).forEach { audioDao.update(it.copy(timestamp = newTimestamp)) }
        }
    }

    /**
     * Is this hue still within its grace window?
     *
     * The same window a pulse gets, and the same reason: a colour picked in a
     * hurry is exactly the kind of capture you notice was wrong seconds
     * later. LogHue carries no editLockedAt — a hue has no separate lock row
     * — so the timestamp and the window decide it alone.
     */
    fun isHueEditable(hue: LogHue, graceMs: Long = pulseGraceMs.value): Boolean =
        System.currentTimeMillis() - hue.timestamp <= graceMs

    /**
     * Correct a hue's colour inside the grace window.
     *
     * The Log could annotate a hue (note and tags) but never change the one
     * thing a hue actually IS, so a mis-picked colour was permanent the
     * moment the capture patch vanished — even with minutes of grace left
     * (Jim). Re-checked here as well as in the UI: the window can lapse
     * between the picker opening and the choice being made.
     */
    fun recolourHue(hueId: Long, colorArgb: Int) {
        viewModelScope.launch {
            val hue = hueDao.getById(hueId) ?: return@launch
            if (System.currentTimeMillis() - hue.timestamp > pulseGraceMs.value) return@launch
            if (hue.colorArgb == colorArgb) return@launch
            hueDao.update(hue.copy(colorArgb = colorArgb))
        }
    }

    fun annotateHueEntry(hueId: Long, text: String, tags: String?) {
        viewModelScope.launch {
            annotationDao.setFor(AnnotatedKind.HUE.name, hueId, text, null, System.currentTimeMillis())
            val hue = hueDao.getById(hueId) ?: return@launch
            if (tags != hue.tags) hueDao.update(hue.copy(tags = tags))
        }
    }

    fun annotateNote(noteId: Long, text: String, tags: String?) {
        viewModelScope.launch {
            annotationDao.setFor(AnnotatedKind.NOTE.name, noteId, text, null, System.currentTimeMillis())
            val note = noteDao.getById(noteId) ?: return@launch
            if (tags != note.tags) noteDao.update(note.copy(tags = tags))
        }
    }

    fun annotateAudio(audioId: Long, text: String, tags: String?) {
        viewModelScope.launch {
            annotationDao.setFor(AnnotatedKind.AUDIO.name, audioId, text, null, System.currentTimeMillis())
            val audio = audioDao.getById(audioId) ?: return@launch
            if (tags != audio.tags) audioDao.update(audio.copy(tags = tags))
        }
    }

    fun annotateSurveyResponse(responseId: Long, text: String, tags: String?) {
        viewModelScope.launch {
            annotationDao.setFor(AnnotatedKind.SURVEY_RESPONSE.name, responseId, text, tags, System.currentTimeMillis())
        }
    }

    fun annotateSession(sessionId: Long, text: String, tags: String?) {
        viewModelScope.launch {
            annotationDao.setFor(AnnotatedKind.ROOM_SESSION.name, sessionId, text, tags, System.currentTimeMillis())
        }
    }

    fun saveNoteTags(noteId: Long, tags: String?) {
        viewModelScope.launch {
            val note = noteDao.getById(noteId) ?: return@launch
            noteDao.update(note.copy(tags = tags?.ifBlank { null }))
        }
    }

    fun saveAudioTags(audioId: Long, tags: String?) {
        viewModelScope.launch {
            val audio = audioDao.getById(audioId) ?: return@launch
            audioDao.update(audio.copy(tags = tags?.ifBlank { null }))
        }
    }

    // ── Delete operations ─────────────────────────────────────────────────────

    fun deleteEntry(entryId: Long) {
        viewModelScope.launch {
            val entry = metricRepository.getEntryById(entryId) ?: return@launch
            metricRepository.deleteEntry(entry)
            // Deletes are tombstones: offer the row back.
            val label = metricRepository.getMetricById(entry.metricId)?.name.orEmpty()
            undoStore.deleted(entry.metricId, label, entry)
        }
    }

    fun deletePulse(pulseId: Long) {
        viewModelScope.launch {
            pulseRepository.getById(pulseId)?.let { pulseRepository.delete(it) }
        }
    }

}

