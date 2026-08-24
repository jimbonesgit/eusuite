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
import com.eumeter.app.domain.model.SurveyResponse
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.PulseRepository
import com.eumeter.app.domain.periodAnchorMs
import com.eumeter.app.domain.repository.SurveyRepository
import com.eumeter.app.domain.repository.TagRepository
import com.eumeter.app.ui.util.label
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Date
import javax.inject.Inject

// ── Filters ───────────────────────────────────────────────────────────────────

/** A single entry kind. Multi-select; the filter shows the union of selected kinds. */
enum class LogEntryKind { METRIC, SURVEY, SESSION, PULSE, WORD, HUE, AUDIO, FREE_NOTE, PERIOD_REPORT, LIFECYCLE }

/**
 * Composable filter:
 *  - [kinds] is the primary classification (multi-select).
 *  - [metricIdNarrow] is a sub-filter that only applies when [LogEntryKind.METRIC] is selected.
 *    Empty set = "all metrics in scope". Non-empty = only those metric IDs.
 *  - [metricScope] controls which metrics appear as chips in the per-metric sub-row.
 */
data class LogFilter(
    val kinds         : Set<LogEntryKind> = LogEntryKind.entries.toSet(),
    val metricIdNarrow: Set<Long>         = emptySet(),
    val metricScope   : MetricScope       = MetricScope.Active,
    /**
     * Optional time window. Both bounds inclusive in epoch-millis. `null` on
     * either side means "unbounded on that side". Both null = no date filter.
     */
    val dateStartMs   : Long?             = null,
    val dateEndMs     : Long?             = null,
    /**
     * System bookkeeping rows — period-reset boundaries and period summaries
     * written automatically for metrics with resets/illumination configured
     * (compound panel members included). Hidden by default: the log shows what
     * the user logged, not what the machinery wrote.
     */
    val showSystemEntries: Boolean        = false,
)

/** Controls which metrics appear in the per-metric filter chip row. */
sealed class MetricScope {
    data object Active   : MetricScope()
    data object Archived : MetricScope()
    data object All      : MetricScope()
}

// ── Log entry types ───────────────────────────────────────────────────────────

sealed class LogEntry {
    data class PulseLogEntry(val pulse: Pulse) : LogEntry()
    data class NoteLogEntry(val note: NoteEntity) : LogEntry()
    data class HueLogEntry(val hue: HueEntity) : LogEntry()
    /** One room session — a data point from an enter→save-&-end visit. */
    data class SessionLogEntry(val session: RoomSessionEntity, val roomName: String) : LogEntry()
    /**
     * A metric lifecycle event: CREATED, ARCHIVED, or UNARCHIVED.
     * Parsed from [Metric.lifecycleLog].
     */
    data class LifecycleLogEntry(
        val metricId  : Long,
        val metricName: String,
        val event     : String,   // "CREATED" | "ARCHIVED" | "UNARCHIVED" | "TYPE_CHANGED"
        val timestamp : Long,
        /** Extra context, e.g. "Text Entry → Standing Note" for TYPE_CHANGED. */
        val detail    : String? = null,
    ) : LogEntry()
    data class AudioLogEntry(
        val audio: AudioEntity,
        /** Note typed alongside the recording (or later from the log), if any.
         *  Sourced directly from [AudioEntity.text]. */
        val noteText: String? = null,
    ) : LogEntry()
    data class MetricLogEntry(
        val entry      : MetricEntry,
        val metricName : String,
        val metric     : Metric,        // needed for grace window + input type
    ) : LogEntry()
    /** A completed survey sitting. Tapping opens the read-only response viewer. */
    data class SurveyLogEntry(
        val response   : SurveyResponse,
        val surveyTitle: String,
    ) : LogEntry()
}

data class LogDay(
    val dateLabel: String,
    val entries: List<LogEntry>,
)

// ── Habit-grid (data view) ──────────────────────────────────────────────────────
//
// A metrics × periods matrix. Crucially, each metric row is bucketed by its OWN
// reset period — the same per-metric model used everywhere else (resetMode /
// periodMode + periodResetAnchor, defaulting to a daily 04:00 reset; rolling
// periodHours; or "none"). A daily metric therefore shows day columns, a weekly
// metric shows week columns, etc. Columns are positional ("this period, −1, −2…"),
// because absolute dates differ per row when intervals differ. Goal-met is
// evaluated over each metric's actual period window.

enum class LogViewMode { BROWSE, TIMELINE, GRID }

/**
 * One card in the Browse index — the "what data do I have and where is it?"
 * answer for a data type: plain-language name + description, how many, how
 * recent, and (for metric entries) a per-metric breakdown.
 */
data class BrowseCategory(
    val kind       : LogEntryKind?,          // null = informational card (annotations)
    val title      : String,
    val description: String,
    val count      : Int,
    val latestTs   : Long?,
    val metrics    : List<BrowseMetric> = emptyList(),
)

/** A room as a browse FOLDER: the sub-app's front door in the log. */
data class BrowseRoom(
    val id          : Long,
    val name        : String,
    val sessionCount: Int,
    val latestTs    : Long?,
)

data class BrowseMetric(
    val id      : Long,
    val label   : String,
    val typeName: String,
    val count   : Int,
    val latestTs: Long?,
)

/** Bucket unit for the grid view. Applied uniformly to all metric rows. */
enum class GridPeriodUnit { DAY, WEEK, MONTH }

/** One cell: a metric's logged entries for one calendar period. */
data class LogGridCell(
    val hasData : Boolean,
    val goalMet : Boolean,
    val display : String,              // "" when no data; "N×" when multiple entries
    val startMs : Long,                // period start (inclusive)
    val endMs   : Long,                // period end (inclusive)
    val label   : String,              // human period label, e.g. "Jun 18"
    val entries : List<MetricEntry>,   // raw entries in this period, for detail view
)

/** One row: a metric and its cells. cells[0] = current period, ascending age. */
data class LogGridRow(
    val metric: Metric,
    val cells : List<LogGridCell>,
)

data class LogGrid(
    val rows       : List<LogGridRow>,
    val columnCount: Int,   // max cells across rows (positional header width)
)

sealed class LogUiState {
    data object Loading : LogUiState()
    data class Success(
        val browseRooms: List<BrowseRoom> = emptyList(),
        val days          : List<LogDay>,
        val metrics       : List<Metric>,   // scoped metric list for per-metric filter chips
        val allMetrics    : List<Metric>,   // full list (active + archived), for scope totals
        val filter        : LogFilter,
        val expandedKey   : String?,        // "$type-$id" of expanded entry
        val pendingLockKey: String?,        // confirmation dialog pending key
        val viewMode      : LogViewMode,    // timeline vs grid
        val grid          : LogGrid,        // habit-matrix data view
        val gridUnit      : GridPeriodUnit, // bucket unit for grid columns
        val browse        : List<BrowseCategory> = emptyList(),
        val annotationCount: Int = 0,
    ) : LogUiState()
    data class Error(val message: String) : LogUiState()
}

// ── ViewModel ─────────────────────────────────────────────────────────────────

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
) : ViewModel() {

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

    private val dateFormat = com.eumeter.app.ui.util.DateFormatting.dayFormat()

    init {
        viewModelScope.launch {
            combine(
                combine(
                    pulseRepository.observeAll(),
                    noteDao.observeAll(),
                    roomDao.observeSessions(),
                    roomDao.observeRooms(),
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
                    metricRepository.observeAllEntries(),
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
                val (roomSessions, roomList)   = sessionData
                val roomNames = roomList.associate { it.id to it.name }
                // A survey serving as a room's START SURVEY is room data: its
                // sittings belong to the room's sessions, and its (legacy
                // auto-created) metric must never pose as a general one.
                val roomStartSurveyIds: Set<Long> = roomList
                    .filter { it.deletedAt == null }
                    .mapNotNull { r ->
                        runCatching { org.json.JSONObject(r.config).optLong("startSurveyId", -1L) }
                            .getOrDefault(-1L).takeIf { it > 0 }
                    }.toSet()
                val (huesAll, audioAll, surveyData) = huesAudioSurveys
                val hues      = huesAll.filter { !it.inRoomOnly }
                val audioList = audioAll.filter { !it.inRoomOnly }
                val (surveyResponses, surveyTitles) = surveyData
                val (entriesMetrics, panelData) = entriesAndMetrics
                val (entries, metrics)          = entriesMetrics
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

                // Tag every entry with its kind so filtering is a single set-membership test.
                // Audio text is now stored directly on AudioEntity.text — no NoteEntity linking needed.

                val tagged: List<Triple<Long, LogEntryKind, LogEntry>> = buildList {
                    // Metric lifecycle events (created / archived / unarchived)
                    metrics.forEach { metric ->
                        if (metric.id in roomOwnedMetricIds) return@forEach
                        val raw = metric.lifecycleLog ?: return@forEach
                        try {
                            val arr = org.json.JSONArray(raw)
                            for (i in 0 until arr.length()) {
                                val obj = arr.getJSONObject(i)
                                val ev  = obj.optString("event").takeIf { it.isNotBlank() } ?: continue
                                val ts  = obj.optLong("timestamp", 0L).takeIf { it > 0L } ?: continue
                                val detail = obj.optString("from").takeIf { it.isNotBlank() }?.let { from ->
                                    "$from → ${obj.optString("to")}"
                                }
                                add(Triple(
                                    ts,
                                    LogEntryKind.LIFECYCLE,
                                    LogEntry.LifecycleLogEntry(metric.id, metric.label(), ev, ts, detail),
                                ))
                            }
                        } catch (_: Exception) {}
                    }
                    pulses.forEach {
                        add(Triple(it.timestamp, LogEntryKind.PULSE, LogEntry.PulseLogEntry(it)))
                    }
                    notes.forEach {
                        // Period reports are their OWN entity — machine-written
                        // summaries of YOUR periods. They share a table with
                        // notes (storage convenience) and nothing else.
                        val kind = when (it.type) {
                            NoteType.FREE_NOTE.name     -> LogEntryKind.FREE_NOTE
                            NoteType.PERIOD_REPORT.name -> LogEntryKind.PERIOD_REPORT
                            else                        -> LogEntryKind.WORD
                        }
                        add(Triple(it.timestamp, kind, LogEntry.NoteLogEntry(it)))
                    }
                    hues.forEach {
                        add(Triple(it.timestamp, LogEntryKind.HUE, LogEntry.HueLogEntry(it)))
                    }
                    roomSessions.forEach { sess ->
                        add(Triple(
                            sess.startedAt,
                            LogEntryKind.SESSION,
                            LogEntry.SessionLogEntry(sess, roomNames[sess.roomId] ?: "Room"),
                        ))
                    }
                    audioList.forEach {
                        add(Triple(
                            it.timestamp,
                            LogEntryKind.AUDIO,
                            LogEntry.AudioLogEntry(it, it.text),
                        ))
                    }
                    entries.forEach { e ->
                        val metric = metricMap[e.metricId] ?: return@forEach
                        // SURVEY companion entries ("survey entered") are hidden: the
                        // SurveyResponse row below represents the sitting in the timeline.
                        if (metric.inputType == Metric.InputType.SURVEY) return@forEach
                        // Reset boundaries / period summaries are machinery, not logging.
                        if ((e.isReset || e.isSummary) && !filter.showSystemEntries) return@forEach
                        // A room's entries live INSIDE the room — session-
                        // linked ones under their session row, and everything
                        // recorded on a room-owned metric stays out of the
                        // general timeline entirely. At this level the ROOM is
                        // the entry, its metrics a tier below. A metric-
                        // narrowed view still shows that metric's full history.
                        if ((e.sessionId != null || e.metricId in roomOwnedMetricIds) &&
                            filter.metricIdNarrow.isEmpty()
                        ) return@forEach
                        add(Triple(
                            e.timestamp,
                            LogEntryKind.METRIC,
                            LogEntry.MetricLogEntry(e, metric.label(), metric),
                        ))
                    }
                    surveyResponses.forEach { r ->
                        // Start-survey sittings live with their room's
                        // sessions, not in the general timeline.
                        if (r.surveyId in roomStartSurveyIds) return@forEach
                        add(Triple(
                            r.completedAt,
                            LogEntryKind.SURVEY,
                            LogEntry.SurveyLogEntry(r, surveyTitles[r.surveyId] ?: "Survey"),
                        ))
                    }
                }

                val filtered = tagged.filter { (ts, kind, entry) ->
                    if (kind !in filter.kinds) return@filter false
                    // Date window (both bounds inclusive when set).
                    filter.dateStartMs?.let { if (ts < it)  return@filter false }
                    filter.dateEndMs  ?.let { if (ts > it)  return@filter false }
                    // Metric scope + narrow only apply to METRIC entries.
                    if (kind == LogEntryKind.METRIC) {
                        val mid = (entry as LogEntry.MetricLogEntry).entry.metricId
                        val m   = metricMap[mid] ?: return@filter false
                        when (filter.metricScope) {
                            is MetricScope.Active   -> if ( m.isArchived) return@filter false
                            is MetricScope.Archived -> if (!m.isArchived) return@filter false
                            is MetricScope.All      -> Unit
                        }
                        if (filter.metricIdNarrow.isNotEmpty()) {
                            return@filter mid in filter.metricIdNarrow
                        }
                    }
                    true
                }

                // ── Browse index: counts + latest per data type ──────────
                val byKind = tagged.groupBy { it.second }
                fun cat(kind: LogEntryKind, title: String, desc: String, metricRows: List<BrowseMetric> = emptyList()) =
                    BrowseCategory(
                        kind        = kind,
                        title       = title,
                        description = desc,
                        count       = byKind[kind]?.size ?: 0,
                        latestTs    = byKind[kind]?.maxOfOrNull { it.first },
                        metrics     = metricRows,
                    )
                val metricEntryRows = (byKind[LogEntryKind.METRIC] ?: emptyList())
                    .groupBy { (it.third as LogEntry.MetricLogEntry).entry.metricId }
                val perMetricRows = metrics
                    .filter {
                        it.inputType != Metric.InputType.SPACER &&
                            it.inputType != Metric.InputType.ROOM &&
                            it.id !in roomOwnedMetricIds
                    }
                    .map { m ->
                        val rows = metricEntryRows[m.id].orEmpty()
                        BrowseMetric(
                            id       = m.id,
                            label    = m.label(),
                            typeName = m.inputType.displayName,
                            count    = rows.size,
                            latestTs = rows.maxOfOrNull { it.first },
                        )
                    }
                    .sortedWith(compareByDescending<BrowseMetric> { it.latestTs ?: Long.MIN_VALUE })
                val browseRooms = roomList
                    .filter { it.deletedAt == null && !it.isArchived }
                    .map { r ->
                        val sess = roomSessions.filter { it.roomId == r.id && it.deletedAt == null }
                        BrowseRoom(r.id, r.name, sess.size, sess.maxOfOrNull { it.startedAt })
                    }
                    .sortedByDescending { it.latestTs ?: Long.MIN_VALUE }
                // Captures (the button-bar streams) first; system streams
                // (sessions, survey sittings, lifecycle) after.
                val browse = listOf(
                    cat(LogEntryKind.METRIC, "Metric entries",
                        "Everything logged on your panels — numbers, yes/nos, text, choices, standing-note updates. Tap a metric for just its history.",
                        perMetricRows),
                    cat(LogEntryKind.PULSE, "Pulses",
                        "Quick how-am-I scores logged from the pulse button."),
                    cat(LogEntryKind.FREE_NOTE, "Quick notes",
                        "Loose notes — the navigator: search, tags, all of them together."),
                    cat(LogEntryKind.WORD, "Word notes",
                        "Single words caught as they came."),
                    cat(LogEntryKind.AUDIO, "Audio",
                        "Voice recordings, with their notes and tags."),
                    cat(LogEntryKind.HUE, "Hues",
                        "Colours you've logged — feeling as colour."),
                    cat(LogEntryKind.SESSION, "Sessions",
                        "Room visits across all rooms, in time order."),
                    cat(LogEntryKind.PERIOD_REPORT, "Period reports",
                        "Automatic end-of-period summaries — your own periods, exactly as you set them; each report covers one boundary."),
                    cat(LogEntryKind.SURVEY, "Survey responses",
                        "Completed surveys, one row per sitting — tap a row to see the answers."),
                    cat(LogEntryKind.LIFECYCLE, "Metric events",
                        "When metrics were created, archived or unarchived."),
                ).filter {
                    // Core capture streams stay visible at count 0 — the
                    // quick-notes navigator and friends must always have a
                    // door, not appear only once data exists.
                    it.count > 0 || it.kind in setOf(
                        LogEntryKind.METRIC, LogEntryKind.PULSE, LogEntryKind.FREE_NOTE,
                        LogEntryKind.WORD, LogEntryKind.AUDIO, LogEntryKind.HUE,
                    )
                }

                val scopedMetrics = when (filter.metricScope) {
                    is MetricScope.Active   -> metrics.filter { !it.isArchived }
                    is MetricScope.Archived -> metrics.filter {  it.isArchived }
                    is MetricScope.All      -> metrics
                }.filter { it.id !in roomOwnedMetricIds }

                val days = filtered
                    .sortedByDescending { it.first }
                    .groupBy { dayKey(it.first, dayOffset) }
                    .map { (label, dayEntries) ->
                        LogDay(dateLabel = label, entries = dayEntries.map { it.third })
                    }

                LogUiState.Success(
                    browseRooms    = browseRooms,
                    days           = days,
                    metrics        = scopedMetrics,
                    allMetrics     = metrics,
                    filter         = filter,
                    expandedKey    = interaction.expandedKey,
                    pendingLockKey = interaction.pendingLockKey,
                    viewMode       = viewMode,
                    browse         = browse,
                    annotationCount = annotations.value.size,
                    grid           = buildGrid(
                        entries.filter { it.metricId !in roomOwnedMetricIds },
                        scopedMetrics, filter, System.currentTimeMillis(), gridUnit, dayOffset,
                    ),
                    gridUnit       = gridUnit,
                )
            }.collect { state -> _uiState.value = state }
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
    }

    /** Browse card tap: focus the timeline on one data type. */
    fun browseTo(kind: LogEntryKind) {
        _filter.value = LogFilter(kinds = setOf(kind))
        _viewMode.value = LogViewMode.TIMELINE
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
        _filter.value = _filter.value.copy(dateStartMs = startMs, dateEndMs = endMs)
    }

    fun clearDateRange() {
        _filter.value = _filter.value.copy(dateStartMs = null, dateEndMs = null)
    }

    fun setViewMode(mode: LogViewMode) { _viewMode.value = mode }
    fun setGridUnit(unit: GridPeriodUnit) { _gridUnit.value = unit }

    fun toggleExpanded(key: String) {
        _interaction.value = _interaction.value.let {
            it.copy(expandedKey = if (it.expandedKey == key) null else key)
        }
    }

    // Grace window check: returns true if the entry can be edited without confirmation
    fun isEditable(entry: MetricEntry, metric: Metric): Boolean {
        if (metric.editLockMode == Metric.EditLockMode.ALWAYS_EDITABLE) return true
        if (entry.editLockedAt != null) return false
        val graceMs = (metric.editGraceMinutes ?: 5) * 60_000L
        return System.currentTimeMillis() - entry.timestamp <= graceMs
    }

    fun isPulseEditable(pulse: Pulse, graceMs: Long = pulseGraceMs.value): Boolean {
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

    fun saveMetricEntry(entry: MetricEntry) {
        viewModelScope.launch {
            metricRepository.updateEntry(entry)
            _interaction.value = _interaction.value.copy(expandedKey = null)
        }
    }

    fun savePulse(pulse: Pulse) {
        viewModelScope.launch {
            pulseRepository.update(pulse)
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

    fun annotatePulse(pulse: Pulse, text: String, tags: String?) {
        viewModelScope.launch {
            annotationDao.setFor(AnnotatedKind.PULSE.name, pulse.id, text, null, System.currentTimeMillis())
            if (tags != pulse.tags) pulseRepository.update(pulse.copy(tags = tags))
        }
    }

    fun annotateMetricEntry(entry: MetricEntry, text: String, tags: String?) {
        viewModelScope.launch {
            annotationDao.setFor(AnnotatedKind.METRIC_ENTRY.name, entry.id, text, null, System.currentTimeMillis())
            if (tags != entry.tags) metricRepository.updateEntry(entry.copy(tags = tags))
        }
    }

    fun annotateHueEntry(hue: HueEntity, text: String, tags: String?) {
        viewModelScope.launch {
            annotationDao.setFor(AnnotatedKind.HUE.name, hue.id, text, null, System.currentTimeMillis())
            if (tags != hue.tags) hueDao.update(hue.copy(tags = tags))
        }
    }

    fun annotateNote(note: NoteEntity, text: String, tags: String?) {
        viewModelScope.launch {
            annotationDao.setFor(AnnotatedKind.NOTE.name, note.id, text, null, System.currentTimeMillis())
            if (tags != note.tags) noteDao.update(note.copy(tags = tags))
        }
    }

    fun annotateAudio(audio: AudioEntity, text: String, tags: String?) {
        viewModelScope.launch {
            annotationDao.setFor(AnnotatedKind.AUDIO.name, audio.id, text, null, System.currentTimeMillis())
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

    fun deleteEntry(entry: MetricEntry) {
        viewModelScope.launch {
            metricRepository.deleteEntry(entry)
        }
    }

    fun deletePulse(pulse: Pulse) {
        viewModelScope.launch {
            pulseRepository.delete(pulse)
        }
    }

    private fun dayKey(timestampMs: Long, offsetMs: Long): String =
        dateFormat.format(Date(timestampMs - offsetMs))

    // ── Habit-grid construction ─────────────────────────────────────────────────

    /**
     * Build the metrics × periods matrix. Columns are bucketed by [unit] (DAY/WEEK/MONTH)
     * uniformly for all rows — the user controls this via the toggle in the grid view.
     * Per-metric reset config is used only for goal evaluation, not for column boundaries.
     */
    private fun buildGrid(
        rawEntries   : List<MetricEntry>,
        scopedMetrics: List<Metric>,
        filter       : LogFilter,
        now          : Long,
        unit         : GridPeriodUnit,
        dayOffsetMs  : Long,
    ): LogGrid {
        val rowMetrics = scopedMetrics
            .filter { it.inputType != Metric.InputType.SPACER }
            .let { ms -> if (filter.metricIdNarrow.isNotEmpty()) ms.filter { it.id in filter.metricIdNarrow } else ms }
        if (rowMetrics.isEmpty()) return LogGrid(emptyList(), 0)

        val labelFmt = when (unit) {
            GridPeriodUnit.DAY, GridPeriodUnit.WEEK -> java.text.SimpleDateFormat("MMM d", java.util.Locale.getDefault())
            // Month name only — "MMM yy" rendered e.g. "Jul 26", which reads as
            // a day-of-month cutoff. 12 columns never repeat a month name.
            GridPeriodUnit.MONTH                    -> java.text.SimpleDateFormat("MMMM", java.util.Locale.getDefault())
        }
        val windows  = unitWindowsBack(unit, now, dayOffsetMs)
        val byMetric = rawEntries.groupBy { it.metricId }
        val rows = rowMetrics.map { metric ->
            val cfg     = safeGridCfg(metric.config)
            val entries = byMetric[metric.id].orEmpty()
            val cells = windows.map { (start, end) ->
                val inPeriod = entries.filter { it.timestamp in start..end && !it.isReset && !it.isSummary }
                cellFor(metric, cfg, inPeriod, start, end, labelFmt)
            }
            LogGridRow(metric, cells)
        }
        return LogGrid(rows, windows.size)
    }

    /**
     * Calendar-aligned period windows back from [now], based on [unit].
     * All rows share the same windows — the unit is a view-level setting, not per-metric.
     * Window counts: DAY=30, WEEK=12, MONTH=12.
     */
    private fun unitWindowsBack(unit: GridPeriodUnit, now: Long, dayOffsetMs: Long): List<Pair<Long, Long>> {
        val h = (dayOffsetMs / 3_600_000L).toInt()
        val m = ((dayOffsetMs % 3_600_000L) / 60_000L).toInt()
        val timeStr = "%02d:%02d".format(h, m)
        val (anchor, count) = when (unit) {
            GridPeriodUnit.DAY   -> timeStr                          to 30
            GridPeriodUnit.WEEK  -> "${weekStartDay.value} $timeStr" to 12
            GridPeriodUnit.MONTH -> "1 $timeStr"                     to 12
        }
        val out = ArrayList<Pair<Long, Long>>(count)
        var end = now
        repeat(count) {
            if (end <= 0) return@repeat
            val start = periodAnchorMs(anchor, end)
            out.add(start to end)
            end = start - 1
        }
        return out
    }

    private fun cellFor(
        metric   : Metric,
        cfg      : org.json.JSONObject,
        inPeriod : List<MetricEntry>,
        startMs  : Long,
        endMs    : Long,
        labelFmt : java.text.SimpleDateFormat,
    ): LogGridCell {
        val label = labelFmt.format(Date(startMs.coerceAtLeast(0L)))
        if (inPeriod.isEmpty())
            return LogGridCell(hasData = false, goalMet = false, display = "", startMs = startMs, endMs = endMs, label = label, entries = emptyList())
        val latest = inPeriod.maxByOrNull { it.timestamp }
        val (met, singleDisplay) = when (metric.inputType) {
            Metric.InputType.BOOLEAN -> {
                val goalBool = if (cfg.has("goalValue")) cfg.optBoolean("goalValue", true) else true
                val m = if (cfg.has("goalCount"))
                    inPeriod.count { it.valueBool == goalBool } >= cfg.optInt("goalCount", 0)
                else
                    inPeriod.any { it.valueBool == goalBool }
                m to if (inPeriod.any { it.valueBool == true }) "✓" else "·"
            }
            Metric.InputType.NUMERIC, Metric.InputType.INTEGER -> {
                val isAccum = cfg.optBoolean("accumulate", metric.inputType == Metric.InputType.INTEGER) ||
                    cfg.optString("goalCheckMode", "") == "total"
                val value = if (isAccum)
                    inPeriod.sumOf { it.valueNumeric ?: it.valueInt?.toDouble() ?: 0.0 }
                else
                    (latest?.valueNumeric ?: latest?.valueInt?.toDouble() ?: 0.0)
                goalMetNumeric(cfg, value, inPeriod.size) to formatGridNum(value, metric.inputType == Metric.InputType.INTEGER)
            }
            Metric.InputType.SURVEY -> {
                // Binary "survey entered" companion entries; goal = completions ≥ satisfactionCount.
                val required = cfg.optInt("satisfactionCount", 0)
                val m = if (required > 0) inPeriod.size >= required else true
                m to "✓"
            }
            else -> { // STRING, MULTIPLE_CHOICE
                val m = if (cfg.has("goalCount")) inPeriod.size >= cfg.optInt("goalCount", 0) else true
                m to (latest?.valueText ?: "").take(8)
            }
        }
        val display = if (inPeriod.size > 1) "${inPeriod.size}×" else singleDisplay
        return LogGridCell(hasData = true, goalMet = met, display = display, startMs = startMs, endMs = endMs, label = label, entries = inPeriod)
    }

    private fun goalMetNumeric(cfg: org.json.JSONObject, value: Double, count: Int): Boolean = when {
        cfg.has("goalValue") -> {
            val gv = cfg.optDouble("goalValue", Double.NaN)
            if (gv.isNaN()) true
            else if (cfg.optString("goalDirection", "over") == "under") value <= gv else value >= gv
        }
        cfg.has("goalCount") -> count >= cfg.optInt("goalCount", 0)
        else                 -> true   // no goal configured → any logging counts as done
    }

    private fun formatGridNum(v: Double, isInt: Boolean): String =
        if (isInt || v == v.toLong().toDouble()) v.toLong().toString() else "%.1f".format(v)

    private fun safeGridCfg(config: String?): org.json.JSONObject =
        try { org.json.JSONObject(config ?: "{}") } catch (_: Exception) { org.json.JSONObject() }

}

