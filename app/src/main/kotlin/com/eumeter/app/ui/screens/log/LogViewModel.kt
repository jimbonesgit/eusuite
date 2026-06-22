package com.eumeter.app.ui.screens.log

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eumeter.app.data.local.SettingsDataStore
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.domain.model.Pulse
import com.eumeter.app.data.local.dao.AudioDao
import com.eumeter.app.data.local.dao.HueDao
import com.eumeter.app.data.local.dao.NoteDao
import com.eumeter.app.data.local.entity.AudioEntity
import com.eumeter.app.data.local.entity.HueEntity
import com.eumeter.app.data.local.entity.NoteEntity
import com.eumeter.app.data.local.entity.NoteType
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.PulseRepository
import com.eumeter.app.domain.periodAnchorMs
import com.eumeter.app.domain.repository.TagRepository
import com.eumeter.app.ui.util.label
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Date
import javax.inject.Inject

// ── Filters ───────────────────────────────────────────────────────────────────

/** A single entry kind. Multi-select; the filter shows the union of selected kinds. */
enum class LogEntryKind { METRIC, PULSE, WORD, HUE, AUDIO, FREE_NOTE, LIFECYCLE }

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
    /**
     * A metric lifecycle event: CREATED, ARCHIVED, or UNARCHIVED.
     * Parsed from [Metric.lifecycleLog].
     */
    data class LifecycleLogEntry(
        val metricId  : Long,
        val metricName: String,
        val event     : String,   // "CREATED" | "ARCHIVED" | "UNARCHIVED"
        val timestamp : Long,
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

enum class LogViewMode { TIMELINE, GRID }

/** One cell: a metric's outcome for one of its own periods. */
data class LogGridCell(
    val hasData: Boolean,
    val goalMet: Boolean,
    val display: String,   // "" when no data
    val startMs: Long,     // period start (inclusive) — for drill-down
    val endMs  : Long,     // period end (inclusive)
    val label  : String,   // absolute period label, e.g. "Jun 18" / "Jun 14–20"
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
        val days          : List<LogDay>,
        val metrics       : List<Metric>,   // scoped metric list for per-metric filter chips
        val allMetrics    : List<Metric>,   // full list (active + archived), for scope totals
        val filter        : LogFilter,
        val expandedKey   : String?,        // "$type-$id" of expanded entry
        val pendingLockKey: String?,        // confirmation dialog pending key
        val viewMode      : LogViewMode,    // timeline vs grid
        val grid          : LogGrid,        // habit-matrix data view
    ) : LogUiState()
    data class Error(val message: String) : LogUiState()
}

// ── ViewModel ─────────────────────────────────────────────────────────────────

@HiltViewModel
class LogViewModel @Inject constructor(
    private val pulseRepository : PulseRepository,
    private val metricRepository: MetricRepository,
    private val tagRepository   : TagRepository,
    private val noteDao         : NoteDao,
    private val hueDao          : HueDao,
    private val audioDao        : AudioDao,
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

    val availableTagNames: StateFlow<List<String>> = tagRepository.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun addTag(name: String) {
        viewModelScope.launch { tagRepository.insert(name) }
    }

    private val _uiState = MutableStateFlow<LogUiState>(LogUiState.Loading)
    val uiState: StateFlow<LogUiState> = _uiState.asStateFlow()

    private val _filter = MutableStateFlow(LogFilter())
    private val _viewMode = MutableStateFlow(LogViewMode.TIMELINE)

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
                ) { pulses, notes -> pulses to notes },
                combine(
                    hueDao.observeAll(),
                    audioDao.observeAll(),
                ) { hues, audio -> hues to audio },
                combine(
                    metricRepository.observeAllEntries(),
                    metricRepository.observeAll(),
                ) { entries, metrics -> entries to metrics },
                combine(_filter, dayChangeOffsetMs, _viewMode) { filter, offset, vm -> Triple(filter, offset, vm) },
                _interaction,
            ) { pulsesAndNotes, huesAndAudio, entriesAndMetrics, filterOffsetMode, interaction ->
                val (pulses, notes)            = pulsesAndNotes
                val (hues, audioList)          = huesAndAudio
                val (entries, metrics)         = entriesAndMetrics
                val (filter, dayOffset, viewMode) = filterOffsetMode
                val metricMap = metrics.associateBy { it.id }

                // Tag every entry with its kind so filtering is a single set-membership test.
                // Audio text is now stored directly on AudioEntity.text — no NoteEntity linking needed.

                val tagged: List<Triple<Long, LogEntryKind, LogEntry>> = buildList {
                    // Metric lifecycle events (created / archived / unarchived)
                    metrics.forEach { metric ->
                        val raw = metric.lifecycleLog ?: return@forEach
                        try {
                            val arr = org.json.JSONArray(raw)
                            for (i in 0 until arr.length()) {
                                val obj = arr.getJSONObject(i)
                                val ev  = obj.optString("event").takeIf { it.isNotBlank() } ?: continue
                                val ts  = obj.optLong("timestamp", 0L).takeIf { it > 0L } ?: continue
                                add(Triple(
                                    ts,
                                    LogEntryKind.LIFECYCLE,
                                    LogEntry.LifecycleLogEntry(metric.id, metric.label(), ev, ts),
                                ))
                            }
                        } catch (_: Exception) {}
                    }
                    pulses.forEach {
                        add(Triple(it.timestamp, LogEntryKind.PULSE, LogEntry.PulseLogEntry(it)))
                    }
                    notes.forEach {
                        val kind = when (it.type) {
                            NoteType.FREE_NOTE.name,
                            NoteType.PERIOD_REPORT.name -> LogEntryKind.FREE_NOTE
                            else                        -> LogEntryKind.WORD
                        }
                        add(Triple(it.timestamp, kind, LogEntry.NoteLogEntry(it)))
                    }
                    hues.forEach {
                        add(Triple(it.timestamp, LogEntryKind.HUE, LogEntry.HueLogEntry(it)))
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
                        add(Triple(
                            e.timestamp,
                            LogEntryKind.METRIC,
                            LogEntry.MetricLogEntry(e, metric.label(), metric),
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

                val scopedMetrics = when (filter.metricScope) {
                    is MetricScope.Active   -> metrics.filter { !it.isArchived }
                    is MetricScope.Archived -> metrics.filter {  it.isArchived }
                    is MetricScope.All      -> metrics
                }

                val days = filtered
                    .sortedByDescending { it.first }
                    .groupBy { dayKey(it.first, dayOffset) }
                    .map { (label, dayEntries) ->
                        LogDay(dateLabel = label, entries = dayEntries.map { it.third })
                    }

                LogUiState.Success(
                    days           = days,
                    metrics        = scopedMetrics,
                    allMetrics     = metrics,
                    filter         = filter,
                    expandedKey    = interaction.expandedKey,
                    pendingLockKey = interaction.pendingLockKey,
                    viewMode       = viewMode,
                    grid           = buildGrid(entries, scopedMetrics, filter, System.currentTimeMillis()),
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

    /**
     * Drill into a single grid cell: narrow the timeline to that metric on that
     * logical day and switch to timeline mode, reusing the existing entry editor
     * and lock-confirmation flow.
     */
    fun openGridCell(metricId: Long, startMs: Long, endMs: Long) {
        _filter.value = _filter.value.copy(
            kinds          = setOf(LogEntryKind.METRIC),
            metricIdNarrow = setOf(metricId),
            dateStartMs    = startMs,
            dateEndMs      = endMs,
        )
        _viewMode.value = LogViewMode.TIMELINE
    }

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

    private val cellDateFormat = java.text.SimpleDateFormat("MMM d", java.util.Locale.getDefault())

    /**
     * Build the metrics × periods matrix. Each row is bucketed by its OWN reset
     * period (see [periodWindowsBack]); columns are positional. Rows are the scoped,
     * loggable metrics (honouring the per-metric narrow). The entry-kind chips and
     * the timeline date-range filter are ignored here — both are timeline concepts;
     * the grid always shows the most recent [GRID_MAX_PERIODS] periods up to now.
     */
    private fun buildGrid(
        rawEntries   : List<MetricEntry>,
        scopedMetrics: List<Metric>,
        filter       : LogFilter,
        now          : Long,
    ): LogGrid {
        val rowMetrics = scopedMetrics
            .filter { it.inputType != Metric.InputType.SPACER }
            .let { ms -> if (filter.metricIdNarrow.isNotEmpty()) ms.filter { it.id in filter.metricIdNarrow } else ms }
        if (rowMetrics.isEmpty()) return LogGrid(emptyList(), 0)

        val byMetric = rawEntries.groupBy { it.metricId }
        var maxCells = 0
        val rows = rowMetrics.map { metric ->
            val cfg     = safeGridCfg(metric.config)
            val windows = periodWindowsBack(cfg, now, GRID_MAX_PERIODS)
            val entries = byMetric[metric.id].orEmpty()
            val cells = windows.map { (start, end) ->
                val inPeriod = entries.filter { it.timestamp in start..end }
                cellFor(metric, cfg, inPeriod, start, end)
            }
            maxCells = maxOf(maxCells, cells.size)
            LogGridRow(metric, cells)
        }
        return LogGrid(rows, maxCells)
    }

    /**
     * The [count] most recent period windows for a metric, current period first,
     * each as an inclusive [start, end]. Respects resetMode/periodMode:
     *  - "fixed" (default): anchored periods via [periodAnchorMs] — honours the
     *    reset time-of-day (default 04:00) and weekly/monthly anchors.
     *  - "rolling": fixed-width buckets of periodHours back from now.
     *  - "none"/"never": a single all-time window.
     */
    private fun periodWindowsBack(cfg: org.json.JSONObject, now: Long, count: Int): List<Pair<Long, Long>> {
        val mode = cfg.optString("resetMode", "").ifEmpty { cfg.optString("periodMode", "fixed") }
        return when (mode) {
            "none", "never" -> listOf(0L to now)
            "rolling" -> {
                val w = (cfg.optDouble("periodHours", 24.0) * 3_600_000.0).toLong().coerceAtLeast(1L)
                (0 until count).map { k ->
                    val end = if (k == 0) now else now - k * w - 1
                    (now - (k + 1) * w) to end
                }
            }
            else -> { // fixed
                val anchor = cfg.optString("periodResetAnchor", "04:00")
                val out = ArrayList<Pair<Long, Long>>(count)
                var end = now
                repeat(count) {
                    if (end <= 0) return@repeat
                    val start = periodAnchorMs(anchor, end)
                    out.add(start to end)
                    end = start - 1
                }
                out
            }
        }
    }

    private fun cellFor(
        metric    : Metric,
        cfg       : org.json.JSONObject,
        inPeriod  : List<MetricEntry>,
        startMs   : Long,
        endMs     : Long,
    ): LogGridCell {
        val label = cellDateFormat.format(Date(startMs.coerceAtLeast(0L)))
        if (inPeriod.isEmpty())
            return LogGridCell(hasData = false, goalMet = false, display = "", startMs = startMs, endMs = endMs, label = label)
        val latest = inPeriod.maxByOrNull { it.timestamp }
        val (met, display) = when (metric.inputType) {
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
            else -> { // STRING, MULTIPLE_CHOICE, SURVEY
                val m = if (cfg.has("goalCount")) inPeriod.size >= cfg.optInt("goalCount", 0) else true
                m to (latest?.valueText ?: "").take(8)
            }
        }
        return LogGridCell(hasData = true, goalMet = met, display = display, startMs = startMs, endMs = endMs, label = label)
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

    private companion object {
        const val GRID_MAX_PERIODS = 14
    }
}
