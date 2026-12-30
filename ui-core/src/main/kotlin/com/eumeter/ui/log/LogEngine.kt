package com.eumeter.ui.log

import com.eumeter.ui.model.PanelEntry
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.model.PanelMetric
import com.eumeter.ui.util.label
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * The log's computation: a record in, a rendered state out.
 *
 * Ported from the Android LogViewModel's transform, minus its Flow/DI
 * wrapper. Pure over [LogSource], so both platforms share the rules that
 * actually decide what you see — which entries belong in the timeline, what
 * Browse counts, how the grid buckets — instead of each answering them for
 * itself.
 *
 * The room rules are the subtle ones and are ported deliberately: a room's
 * entries live INSIDE the room, so session-linked entries and anything on a
 * room-owned metric stay out of the general timeline. Narrowing to a metric
 * still shows that metric's full history, because then you asked for it.
 */

/** Human day label for a day number from [localDayIndex]; [fmt] must format in UTC, where a day number is a date. */
private fun dayLabel(dayIndex: Long, fmt: SimpleDateFormat): String =
    fmt.format(Date(dayIndex * 86_400_000L))

/**
 * The calendar day an entry falls on, as a number — what the timeline groups
 * by. Grouping by the formatted label built a SimpleDateFormat per entry (a
 * third of the engine's whole cost on a 50k-row record); the label is
 * formatted once per day, from the number.
 *
 * THE DAY IS THE ONE THE ENTRY'S OWN CLOCK SAYS (2026-12-08). Each row prints
 * its time with the offset it was recorded under, and the day header was
 * worked out in the zone the device is in now: an entry made at 23:00 in
 * Tokyo, read in London, stood under the day before with "23:00" beside it.
 * With a recorded offset ([tzOffsetMin]) the entry's local time is the instant
 * plus that offset, and the device's zone is not asked; a row from before
 * offsets were kept is read in [zone]. The day change is then taken off on
 * the clock: it used to be taken off the instant first and the zone read
 * there, which on a day the clocks change read the wrong side of the change.
 */
internal fun localDayIndex(ts: Long, tzOffsetMin: Int?, dayOffsetMs: Long, zone: java.util.TimeZone): Long {
    val local = ts + (tzOffsetMin?.let { it * 60_000L } ?: zone.getOffset(ts).toLong())
    return Math.floorDiv(local - dayOffsetMs, 86_400_000L)
}

/** The offset an entry was recorded under, whatever kind it is; null where none was kept. */
private fun LogEntry.tzOffsetMinOrNull(): Int? = when (this) {
    is LogEntry.NoteLogEntry -> note.tzOffsetMin
    is LogEntry.AudioLogEntry -> audio.tzOffsetMin
    is LogEntry.PulseLogEntry -> pulse.tzOffsetMin
    is LogEntry.HueLogEntry -> hue.tzOffsetMin
    is LogEntry.SessionLogEntry -> session.tzOffsetMin
    is LogEntry.SurveyLogEntry -> response.tzOffsetMin
    is LogEntry.MetricLogEntry -> entry.tzOffsetMin
    is LogEntry.LifecycleLogEntry -> null
}

private fun tagsOf(raw: String?): List<String> = com.eumeter.ui.model.parseTags(raw)

/** Text a search query is matched against, per entry kind. */
private fun LogEntry.searchText(): String = when (this) {
    is LogEntry.NoteLogEntry -> "${note.text} ${note.tags.orEmpty()}"
    is LogEntry.AudioLogEntry -> "${audio.text.orEmpty()} ${audio.tags.orEmpty()}"
    is LogEntry.PulseLogEntry -> "${pulse.note.orEmpty()} ${pulse.tags.orEmpty()}"
    is LogEntry.HueLogEntry -> hue.tags.orEmpty()
    is LogEntry.SessionLogEntry -> "${session.roomName} ${session.note.orEmpty()}"
    is LogEntry.SurveyLogEntry -> response.surveyTitle
    is LogEntry.LifecycleLogEntry -> "$metricName $event ${detail.orEmpty()}"
    is LogEntry.MetricLogEntry ->
        "$metricName ${entry.valueText.orEmpty()} ${entry.note.orEmpty()} ${entry.tags.orEmpty()}"
}

/**
 * The room an entry belongs to, or null for general data.
 *
 * A session names its own room; everything else carries the roomId stamp it
 * was captured under. Getting this wrong in either direction breaks the
 * separation rule — general data appearing inside a room, or a room's data
 * leaking into the general log.
 */
fun LogEntry.roomIdOrNull(): Long? = when (this) {
    is LogEntry.SessionLogEntry -> session.roomId
    is LogEntry.NoteLogEntry -> note.roomId
    is LogEntry.AudioLogEntry -> audio.roomId
    is LogEntry.PulseLogEntry -> pulse.roomId
    is LogEntry.HueLogEntry -> hue.roomId
    is LogEntry.SurveyLogEntry -> response.roomId
    // A metric entry carries no room of its own: it belongs to a room only
    // by way of the SESSION it was recorded during, so callers resolve it
    // through [sessionIdOrNull]. Answering with a room here would have to
    // guess, and guessing is how room data leaks into the general log.
    is LogEntry.MetricLogEntry -> null
    is LogEntry.LifecycleLogEntry -> null
}

/** The session an entry was recorded during, if any. */
fun LogEntry.sessionIdOrNull(): Long? = when (this) {
    is LogEntry.SessionLogEntry -> session.id
    is LogEntry.NoteLogEntry -> note.sessionId
    is LogEntry.AudioLogEntry -> audio.sessionId
    is LogEntry.PulseLogEntry -> pulse.sessionId
    is LogEntry.HueLogEntry -> hue.sessionId
    is LogEntry.MetricLogEntry -> entry.sessionId
    else -> null
}

/** Tags carried by an entry, for the tag filter. */
private fun LogEntry.tags(): List<String> = when (this) {
    is LogEntry.NoteLogEntry -> tagsOf(note.tags)
    is LogEntry.AudioLogEntry -> tagsOf(audio.tags)
    is LogEntry.PulseLogEntry -> tagsOf(pulse.tags)
    is LogEntry.HueLogEntry -> tagsOf(hue.tags)
    is LogEntry.MetricLogEntry -> tagsOf(entry.tags)
    else -> emptyList()
}

private fun LogEntry.kind(): LogEntryKind = when (this) {
    is LogEntry.PulseLogEntry -> LogEntryKind.PULSE
    is LogEntry.HueLogEntry -> LogEntryKind.HUE
    is LogEntry.AudioLogEntry -> LogEntryKind.AUDIO
    is LogEntry.SessionLogEntry -> LogEntryKind.SESSION
    is LogEntry.SurveyLogEntry -> LogEntryKind.SURVEY
    is LogEntry.LifecycleLogEntry -> LogEntryKind.LIFECYCLE
    is LogEntry.MetricLogEntry -> LogEntryKind.METRIC
    is LogEntry.NoteLogEntry -> when (note.type.uppercase()) {
        "WORD" -> LogEntryKind.WORD
        "PERIOD_REPORT" -> LogEntryKind.PERIOD_REPORT
        else -> LogEntryKind.FREE_NOTE
    }
}

/**
 * Build every entry the record contains, before filtering.
 *
 * [roomOwnedMetricIds] are metrics belonging to a room: their entries are
 * the room's business, not the general timeline's.
 */
private fun LogSource.allEntries(
    roomOwnedMetricIds: Set<Long>,
    showSystemEntries: Boolean,
    /** True when the view has been narrowed to something that legitimately
     *  reaches inside rooms: one metric's full history, one room's record, or
     *  one visit. Room entries are hidden from the GENERAL timeline only. */
    metricNarrowed: Boolean,
    /** The one survey the view is narrowed to: its sittings are shown wherever they were taken. */
    surveyNarrow: Long? = null,
): List<LogEntry> {
    val metricsById = metrics.associateBy { it.id }
    return buildList {
        notes.forEach { add(LogEntry.NoteLogEntry(it)) }
        hues.forEach { add(LogEntry.HueLogEntry(it)) }
        audio.forEach { add(LogEntry.AudioLogEntry(it)) }
        pulses.forEach { add(LogEntry.PulseLogEntry(it)) }
        sessions.forEach { add(LogEntry.SessionLogEntry(it)) }
        surveyResponses.forEach {
            // A room's start-survey sittings live with that room's sessions.
            if (it.surveyId in roomStartSurveyIds && it.surveyId != surveyNarrow) return@forEach
            add(LogEntry.SurveyLogEntry(it))
        }

        entries.forEach { e ->
            val metric = metricsById[e.metricId] ?: return@forEach
            // SURVEY companion entries are hidden: the response row below
            // represents the sitting in the timeline.
            if (metric.inputType == PanelInputType.SURVEY) return@forEach
            // Reset boundaries and period summaries are machinery, not logging.
            if ((e.isReset || e.isSummary) && !showSystemEntries) return@forEach
            // A room's entries live INSIDE the room. At this level the ROOM
            // is the entry and its metrics a tier below — but a metric-
            // narrowed view still shows that metric's full history.
            if ((e.sessionId != null || e.metricId in roomOwnedMetricIds) && !metricNarrowed) {
                return@forEach
            }
            add(LogEntry.MetricLogEntry(e, metric.label(), metric))
        }

        metrics.forEach { m ->
            // A room-owned metric's lifecycle belongs to its room, like
            // everything else about it. Without this its created/archived
            // rows surfaced in the GENERAL timeline — the one place a room's
            // existence is not supposed to show.
            if (m.id in roomOwnedMetricIds) return@forEach
            lifecycleEventsOf(m).forEach { add(it) }
        }
    }
}

/**
 * Lifecycle rows parsed from a metric's lifecycleLog JSON.
 *
 * Shape: [{"event":"ARCHIVED","timestamp":123,"from":"Text Entry","to":"Standing Note"}].
 * Malformed logs yield nothing rather than breaking the timeline — a metric
 * with a corrupt history is still a metric.
 */
private fun lifecycleEventsOf(metric: PanelMetric): List<LogEntry.LifecycleLogEntry> {
    val raw = metric.lifecycleLog?.takeIf { it.isNotBlank() } ?: return emptyList()
    return runCatching {
        val arr = org.json.JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val event = obj.optString("event").takeIf { it.isNotBlank() } ?: continue
                val ts = obj.optLong("timestamp", 0L).takeIf { it > 0L } ?: continue
                val detail = obj.optString("from").takeIf { it.isNotBlank() }
                    ?.let { from -> "$from → ${obj.optString("to")}" }
                add(LogEntry.LifecycleLogEntry(metric.id, metric.label(), event, ts, detail))
            }
        }
    }.getOrDefault(emptyList())
}

/**
 * Render the log.
 *
 * [roomOwnedMetricIds] scopes room data out of the general streams;
 * [dayOffsetMs] shifts the day boundary off midnight (the user's day start).
 */
fun buildLogState(
    source: LogSource,
    filter: LogFilter = LogFilter(),
    viewMode: LogViewMode = LogViewMode.BROWSE,
    gridUnit: GridPeriodUnit = GridPeriodUnit.DAY,
    roomOwnedMetricIds: Set<Long> = emptySet(),
    dayOffsetMs: Long = 0L,
    now: Long = System.currentTimeMillis(),
    /** The record's week start (a Calendar.DAY_OF_WEEK constant); null = the device locale's, as before. */
    weekStartDay: Int? = null,
): LogState {
    val all = source.allEntries(
        roomOwnedMetricIds = roomOwnedMetricIds,
        showSystemEntries = filter.showSystemEntries,
        // Narrowing to a room or a visit is asking to look inside it, exactly
        // as narrowing to a metric asks for that metric's full history. Without
        // this a room drill-in would build from a timeline its own entries had
        // already been removed from, and come back empty.
        metricNarrowed = filter.metricIdNarrow.isNotEmpty() ||
            filter.roomIdNarrow != null || filter.sessionIdNarrow != null,
        surveyNarrow = filter.surveyIdNarrow,
    )
    val metricsById = source.metrics.associateBy { it.id }

    val query = filter.query.trim()
    // A metric entry reaches its room only through its session (see
    // roomIdOrNull), so narrowing needs that lookup.
    val sessionRoomOf = source.sessions.associate { it.id to it.roomId }
    val filtered = all.filter { entry ->
        val kind = entry.kind()
        if (kind !in filter.kinds) return@filter false
        filter.from?.let { if (entry.timestamp < it) return@filter false }
        filter.to?.let { if (entry.timestamp > it) return@filter false }

        // Scope and narrowing apply to metric entries only.
        if (entry is LogEntry.MetricLogEntry) {
            val m = metricsById[entry.entry.metricId] ?: return@filter false
            when (filter.metricScope) {
                is MetricScope.Active -> if (m.isArchived) return@filter false
                is MetricScope.Archived -> if (!m.isArchived) return@filter false
                is MetricScope.All -> Unit
            }
            if (filter.metricIdNarrow.isNotEmpty() &&
                entry.entry.metricId !in filter.metricIdNarrow
            ) return@filter false
        }

        // Room / session narrowing: drilling into a room shows that room's
        // record, and drilling into a visit shows what that visit recorded.
        filter.roomIdNarrow?.let { room ->
            val entryRoom = entry.roomIdOrNull()
                ?: entry.sessionIdOrNull()?.let { sessionRoomOf[it] }
            if (entryRoom != room) return@filter false
        }
        filter.sessionIdNarrow?.let { session ->
            if (entry.sessionIdOrNull() != session) return@filter false
        }
        filter.surveyIdNarrow?.let { survey ->
            if ((entry as? LogEntry.SurveyLogEntry)?.response?.surveyId != survey) return@filter false
        }

        if (query.isNotEmpty() && !entry.searchText().contains(query, ignoreCase = true)) {
            return@filter false
        }
        if (filter.tags.isNotEmpty()) {
            val mine = entry.tags().map { it.lowercase() }.toSet()
            if (!filter.tags.all { it.lowercase() in mine }) return@filter false
        }
        true
    }

    // ── Browse index: counts and latest per data type ───────────────────────
    // COUNTED FROM THE GENERAL TIMELINE, whatever the timeline was last narrowed to (2026-12-13): [all] lets a
    // room's own entries in while a metric, room or visit is opened, so "Notes 12" read 15 after a room had been
    // looked into and went back to 12 later. A category's count is what its own tap opens: the general timeline.
    val narrowed = filter.metricIdNarrow.isNotEmpty() || filter.roomIdNarrow != null || filter.sessionIdNarrow != null || filter.surveyIdNarrow != null
    val general = if (!narrowed) all else source.allEntries(
        roomOwnedMetricIds = roomOwnedMetricIds, showSystemEntries = filter.showSystemEntries, metricNarrowed = false,
    )
    val byKind = general.groupBy { it.kind() }
    fun cat(
        kind: LogEntryKind, title: String, desc: String,
        metricRows: List<BrowseMetric> = emptyList(),
        /** The category's own entries where they are not simply [all]'s of that kind. */
        own: List<Long>? = null,
    ) = BrowseCategory(
        kind = kind,
        title = title,
        description = desc,
        count = own?.size ?: byKind[kind]?.size ?: 0,
        latestTs = if (own != null) own.maxOrNull() else byKind[kind]?.maxOfOrNull { it.timestamp },
        metrics = metricRows,
    )

    // A METRIC'S COUNT IN BROWSE IS ONE NUMBER, WITH ONE MEANING (2026-12-08): the entries logged on it. It was
    // counted from the timeline as the filter last left it, so "Water 40" read 46 once Water had been opened (the
    // narrowed timeline lets the entries logged inside rooms in), and with "System entries" on every reset and
    // period-summary row was counted as an entry. Now: every entry of the metric, wherever it was logged, resets
    // and summaries never; that is the history a tap on it opens. The "Metric entries" line counts what ITS tap
    // opens: the general timeline's entries, a room's left inside the room. Neither moves with the filter.
    // (A survey's companion entries stand for sittings shown as survey responses, and are not counted here.)
    val loggedRows = source.entries.filter { e ->
        !e.isReset && !e.isSummary && metricsById[e.metricId]?.let { it.inputType != PanelInputType.SURVEY } == true
    }
    val metricEntryRows = loggedRows.groupBy { it.metricId }
    val generalMetricTimes = loggedRows.filter { it.sessionId == null && it.metricId !in roomOwnedMetricIds }.map { it.timestamp }
    val perMetricRows = source.metrics
        .filter {
            it.inputType != PanelInputType.SPACER && it.inputType != PanelInputType.WIDGET &&
                it.inputType != PanelInputType.ROOM &&
                it.id !in roomOwnedMetricIds
        }
        .map { m ->
            val rows = metricEntryRows[m.id].orEmpty()
            BrowseMetric(
                id = m.id,
                label = m.label(),
                typeName = m.inputType.displayName,
                count = rows.size,
                latestTs = rows.maxOfOrNull { it.timestamp },
            )
        }
        .sortedByDescending { it.latestTs ?: Long.MIN_VALUE }

    val browseRooms = source.roomNames
        .map { (id, name) ->
            val sess = source.sessions.filter { it.roomId == id }
            BrowseRoom(id, name, sess.size, sess.maxOfOrNull { it.startedAt })
        }
        .sortedByDescending { it.latestTs ?: Long.MIN_VALUE }

    // Captures (the button-bar streams) first; system streams after.
    val browse = listOf(
        cat(
            LogEntryKind.METRIC, "Metric entries",
            "Everything logged on your tiles: numbers, yes/nos, text, choices, " +
                "standing-note updates. Tap a metric for just its history.",
            perMetricRows,
            own = generalMetricTimes,
        ),
        cat(LogEntryKind.PULSE, "Pulses", "Quick how-am-I scores logged from the pulse button."),
        cat(LogEntryKind.FREE_NOTE, "Quick notes",
            "Loose notes. The navigator: search, tags, all of them together."),
        cat(LogEntryKind.WORD, "Word notes", "Single words caught as they came."),
        cat(LogEntryKind.AUDIO, "Audio", "Voice recordings, with their notes and tags."),
        cat(LogEntryKind.HUE, "Hues", "Colours you've logged: feeling as colour."),
        cat(LogEntryKind.SESSION, "Sessions", "Room visits across all rooms, in time order."),
        cat(LogEntryKind.PERIOD_REPORT, "Period reports",
            "Automatic end-of-period summaries: your own periods, exactly as you set " +
                "them; each report covers one boundary."),
        cat(LogEntryKind.SURVEY, "Survey responses",
            "Completed surveys, one row per sitting. Tap a row to see the answers."),
        cat(LogEntryKind.LIFECYCLE, "Metric events",
            "When metrics were created, archived or unarchived."),
    ).filter {
        // Core capture streams stay visible at count 0 — the quick-notes
        // navigator and friends must always have a door, not appear only
        // once data exists.
        it.count > 0 || it.kind in setOf(
            LogEntryKind.METRIC, LogEntryKind.PULSE, LogEntryKind.FREE_NOTE,
            LogEntryKind.WORD, LogEntryKind.AUDIO, LogEntryKind.HUE,
        )
    }

    val scopedMetrics = when (filter.metricScope) {
        is MetricScope.Active -> source.metrics.filter { !it.isArchived }
        is MetricScope.Archived -> source.metrics.filter { it.isArchived }
        is MetricScope.All -> source.metrics
    }.filter { it.id !in roomOwnedMetricIds }

    val dayFmt = SimpleDateFormat(com.eumeter.common.EuDate.WITH_LONG_DAY, Locale.getDefault())
        .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
    val zone = java.util.TimeZone.getDefault()
    // Newest first by instant; each entry under the day its own clock says. After a journey a day's entries can
    // sit either side of another day's by instant: they are still one day, placed where its newest entry is.
    val days = filtered
        .sortedByDescending { it.timestamp }
        .groupBy { localDayIndex(it.timestamp, it.tzOffsetMinOrNull(), dayOffsetMs, zone) }
        .map { (day, dayEntries) ->
            LogDay(dateLabel = dayLabel(day, dayFmt), entries = dayEntries)
        }

    val allTags = all.flatMap { it.tags() }
        .map { it.trim() }.filter { it.isNotEmpty() }
        .distinctBy { it.lowercase() }
        .sortedBy { it.lowercase() }

    return LogState(
        days = days,
        metrics = scopedMetrics,
        allMetrics = source.metrics,
        filter = filter,
        viewMode = viewMode,
        grid = buildGrid(
            entries = source.entries.filter { it.metricId !in roomOwnedMetricIds },
            metrics = scopedMetrics,
            gridUnit = gridUnit,
            now = now,
            dayOffsetMs = dayOffsetMs,
            weekStartDay = weekStartDay,
        ),
        gridUnit = gridUnit,
        browse = browse,
        browseRooms = browseRooms,
        annotationCount = source.annotations.size,
        allTags = allTags,
    )
}

// ── Grid ────────────────────────────────────────────────────────────────────

private const val GRID_COLUMNS_MAX = 14

/**
 * Start of the bucket containing [ts], for the given unit. The day turns at
 * the day-change time on the clock (recordDayStart; it was applied as a count
 * of milliseconds, an hour out on the days the clocks change: 2026-12-08).
 */
private fun bucketStart(ts: Long, unit: GridPeriodUnit, dayOffsetMs: Long, weekStartDay: Int? = null): Long {
    val cal = com.eumeter.ui.time.recordDayStart(ts, dayOffsetMs)
    when (unit) {
        GridPeriodUnit.DAY -> Unit
        // The record's week, the same as the data pages cut it (the device locale's first day used to decide here,
        // so a Monday record on a Sunday-locale machine showed weeks no other screen had).
        GridPeriodUnit.WEEK -> {
            val day = cal.timeInMillis
            cal.set(Calendar.DAY_OF_WEEK, weekStartDay ?: cal.firstDayOfWeek)
            if (cal.timeInMillis > day) cal.add(Calendar.DAY_OF_MONTH, -7)
        }
        GridPeriodUnit.MONTH -> cal.set(Calendar.DAY_OF_MONTH, 1)
    }
    return cal.timeInMillis
}

private fun stepBack(start: Long, unit: GridPeriodUnit, steps: Int, dayOffsetMs: Long): Long {
    val cal = Calendar.getInstance().apply { timeInMillis = start }
    when (unit) {
        GridPeriodUnit.DAY -> cal.add(Calendar.DAY_OF_YEAR, -steps)
        GridPeriodUnit.WEEK -> cal.add(Calendar.WEEK_OF_YEAR, -steps)
        GridPeriodUnit.MONTH -> cal.add(Calendar.MONTH, -steps)
    }
    return cal.timeInMillis
}

/** How a column's period is written. One for a whole grid: making one for every cell was half the log's opening time. */
private fun bucketLabels(unit: GridPeriodUnit): SimpleDateFormat = SimpleDateFormat(
    when (unit) {
        GridPeriodUnit.DAY -> "MM/dd"
        GridPeriodUnit.WEEK -> "'w/c' MM/dd"
        GridPeriodUnit.MONTH -> "yyyy/MM"
    },
    Locale.getDefault(),
)

/**
 * The metrics × periods matrix.
 *
 * Columns are positional — "this period, −1, −2…" — because a row bucketed
 * by its own period cannot share absolute dates with rows on other periods.
 */
fun buildGrid(
    entries: List<PanelEntry>,
    metrics: List<PanelMetric>,
    gridUnit: GridPeriodUnit,
    now: Long = System.currentTimeMillis(),
    dayOffsetMs: Long = 0L,
    columns: Int = GRID_COLUMNS_MAX,
    weekStartDay: Int? = null,
): LogGrid {
    // DATA THAT MATTERS FOR A GRID (Jim, 2026-11-09: "showing all notes
    // alphabetical to start is unhinged"): the grid is a habit matrix, so
    // notes and to-dos are not rows, and a metric with nothing in the
    // shown periods is not a row either. Rows order by freshest data.
    val gridMetrics = metrics.filter {
        it.inputType != PanelInputType.SPACER && it.inputType != PanelInputType.WIDGET && it.inputType != PanelInputType.ROOM &&
            !it.inputType.isNoteLike
    }
    if (gridMetrics.isEmpty()) return LogGrid(emptyList(), 0)

    val byMetric = entries
        .filter { !it.isReset && !it.isSummary }
        .groupBy { it.metricId }

    val currentStart = bucketStart(now, gridUnit, dayOffsetMs, weekStartDay)
    val gridZone = java.util.TimeZone.getDefault()
    val labels = bucketLabels(gridUnit)
    val rows = gridMetrics.map { metric ->
        // AN ENTRY IS IN THE PERIOD ITS OWN CLOCK SAYS, as on the data pages (recordedLocalShift) and in the
        // engine (wallClockMs): the columns are this device's days, and an entry is placed in them by the time
        // it was recorded under, so the grid, the timeline's day headers and each row's printed time agree
        // (2026-12-08; only a journey shows the difference). [placed] is the entries so placed, for what stood.
        // (wallClockMs' own arithmetic, with the zone asked once a row instead of a Calendar made per entry)
        val timed = byMetric[metric.id].orEmpty()
            .map { e -> e to (e.tzOffsetMin?.let { e.timestamp + it * 60_000L - gridZone.getOffset(e.timestamp) } ?: e.timestamp) }
            .sortedBy { it.second }
        val placed = timed.map { (e, at) -> if (at == e.timestamp) e else e.copy(timestamp = at) }
        // WHAT THE METRIC IS decides what a cell says (the data pages' own split, MetricData.kt): things that happened
        // are totalled or counted in their period; a value that HOLDS stands in every period it stood in, logged or not.
        val cfg = runCatching { org.json.JSONObject(metric.config ?: "{}") }.getOrDefault(org.json.JSONObject())
        val holds = !com.eumeter.ui.data.readsAsEvents(
            com.eumeter.ui.model.effectiveEntrySemantics(cfg, metric.inputType), com.eumeter.ui.data.isDurationLike(metric.inputType))
        val period = com.eumeter.ui.data.periodInfoOf(metric.config, com.eumeter.ui.model.effectiveResetMode(cfg, metric.inputType))
        val duration = com.eumeter.ui.data.isDurationLike(metric.inputType)
        val cells = (0 until columns).map { back ->
            val start = stepBack(currentStart, gridUnit, back, dayOffsetMs)
            val end = stepBack(currentStart, gridUnit, back - 1, dayOffsetMs) - 1
            val inPeriod = timed.filter { it.second in start..end }.map { it.first }
            val stood = if (holds) com.eumeter.ui.data.stoodBetween(placed, start, minOf(end + 1, maxOf(now, start)), now, period) else emptyList()
            val bools = stood.filter { it.entry.valueBool != null }
            val nums = inPeriod.mapNotNull { com.eumeter.ui.data.numberOf(it) }
            val display: String
            val lit: Boolean
            when {
                holds && bools.isNotEmpty() -> {
                    val yes = bools.filter { it.entry.valueBool == true }.sumOf { it.ms }
                    val all = bools.sumOf { it.ms }.coerceAtLeast(1L)
                    display = when (yes) { all -> "yes"; 0L -> "no"; else -> "${(yes * 100 / all).coerceIn(1, 99)}%" }
                    lit = yes > 0
                }
                holds && stood.isNotEmpty() -> {
                    val last = stood.last().entry
                    display = com.eumeter.ui.data.numberOf(last)?.let { com.eumeter.ui.data.formatMetricValue(it, duration) } ?: last.valueText.orEmpty().ifBlank { "•" }
                    lit = true
                }
                inPeriod.isEmpty() -> { display = ""; lit = false }
                inPeriod.any { it.valueBool != null } -> {
                    val yes = inPeriod.count { it.valueBool == true }
                    display = when { yes == 0 -> "no"; yes == 1 && inPeriod.size == 1 -> "yes"; else -> "$yes×" }
                    lit = yes > 0
                }
                metric.inputType == PanelInputType.ALARM || metric.inputType == PanelInputType.TIMER || metric.inputType == PanelInputType.REMINDER ->
                    { display = if (inPeriod.size == 1) "•" else "${inPeriod.size}×"; lit = true }
                nums.isNotEmpty() -> { display = com.eumeter.ui.data.formatMetricValue(nums.sum(), duration); lit = true }
                else -> { display = if (inPeriod.size == 1) "•" else "${inPeriod.size}×"; lit = true }
            }
            LogGridCell(
                hasData = inPeriod.isNotEmpty(),
                // Goal evaluation belongs to the value engine; the grid
                // reports what the period held, and a caller with goal state can enrich.
                goalMet = false,
                display = display,
                startMs = start,
                endMs = end,
                label = labels.format(Date(start)),
                entries = inPeriod,
                lit = lit,
                carried = inPeriod.isEmpty() && display.isNotEmpty(),
            )
        }
        LogGridRow(metric = metric, cells = cells)
    }
        .filter { row -> row.cells.any { it.hasData } }
        .sortedByDescending { row -> row.cells.flatMap { it.entries }.maxOfOrNull { it.timestamp } ?: Long.MIN_VALUE }
    return LogGrid(rows = rows, columnCount = columns)
}
