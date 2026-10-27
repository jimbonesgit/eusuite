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

/** Human day label; [dayOffsetMs] shifts the boundary off midnight. */
private fun dayLabel(ts: Long, dayOffsetMs: Long, fmt: SimpleDateFormat): String =
    fmt.format(Date(ts - dayOffsetMs))

/**
 * The LOCAL calendar day an instant falls on, as a number — what the
 * timeline groups by. Grouping by the formatted label built a
 * SimpleDateFormat per entry (a third of the engine's whole cost on a
 * 50k-row record); the label is now formatted once per day, from its
 * first entry. The zone offset is read per instant, so a DST change
 * moves the boundary exactly as the formatter would.
 */
private fun localDayIndex(ts: Long, dayOffsetMs: Long, zone: java.util.TimeZone): Long {
    val shifted = ts - dayOffsetMs
    return Math.floorDiv(shifted + zone.getOffset(shifted), 86_400_000L)
}

private fun PanelInputType.displayName(): String = when (this) {
    PanelInputType.BOOLEAN -> "Yes / No"
    PanelInputType.NUMERIC, PanelInputType.INTEGER -> "Number"
    PanelInputType.STRING -> "Text Entry"
    PanelInputType.MULTIPLE_CHOICE -> "Multiple Choice"
    PanelInputType.SURVEY -> "Survey"
    PanelInputType.SPACER -> "Spacer"
    PanelInputType.WIDGET -> "Widget"
    PanelInputType.NOTE -> "Standing Note"
    PanelInputType.TODO -> "To-do list"
    PanelInputType.ROOM -> "Room"
    PanelInputType.REMINDER -> "Reminder"
    PanelInputType.DURATION -> "Duration"
    PanelInputType.ALARM -> "Alarm"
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
            if (it.surveyId in roomStartSurveyIds) return@forEach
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
    val byKind = all.groupBy { it.kind() }
    fun cat(
        kind: LogEntryKind, title: String, desc: String,
        metricRows: List<BrowseMetric> = emptyList(),
    ) = BrowseCategory(
        kind = kind,
        title = title,
        description = desc,
        count = byKind[kind]?.size ?: 0,
        latestTs = byKind[kind]?.maxOfOrNull { it.timestamp },
        metrics = metricRows,
    )

    val metricEntryRows = byKind[LogEntryKind.METRIC].orEmpty()
        .filterIsInstance<LogEntry.MetricLogEntry>()
        .groupBy { it.entry.metricId }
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
                typeName = m.inputType.displayName(),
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
            "Everything logged on your panels — numbers, yes/nos, text, choices, " +
                "standing-note updates. Tap a metric for just its history.",
            perMetricRows,
        ),
        cat(LogEntryKind.PULSE, "Pulses", "Quick how-am-I scores logged from the pulse button."),
        cat(LogEntryKind.FREE_NOTE, "Quick notes",
            "Loose notes — the navigator: search, tags, all of them together."),
        cat(LogEntryKind.WORD, "Word notes", "Single words caught as they came."),
        cat(LogEntryKind.AUDIO, "Audio", "Voice recordings, with their notes and tags."),
        cat(LogEntryKind.HUE, "Hues", "Colours you've logged — feeling as colour."),
        cat(LogEntryKind.SESSION, "Sessions", "Room visits across all rooms, in time order."),
        cat(LogEntryKind.PERIOD_REPORT, "Period reports",
            "Automatic end-of-period summaries — your own periods, exactly as you set " +
                "them; each report covers one boundary."),
        cat(LogEntryKind.SURVEY, "Survey responses",
            "Completed surveys, one row per sitting — tap a row to see the answers."),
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

    val dayFmt = SimpleDateFormat("EEEE d MMMM yyyy", Locale.getDefault())
    val zone = java.util.TimeZone.getDefault()
    val days = filtered
        .sortedByDescending { it.timestamp }
        .groupBy { localDayIndex(it.timestamp, dayOffsetMs, zone) }
        .map { (_, dayEntries) ->
            LogDay(dateLabel = dayLabel(dayEntries.first().timestamp, dayOffsetMs, dayFmt), entries = dayEntries)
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

/** Start of the bucket containing [ts], for the given unit. */
private fun bucketStart(ts: Long, unit: GridPeriodUnit, dayOffsetMs: Long): Long {
    val cal = Calendar.getInstance().apply {
        timeInMillis = ts - dayOffsetMs
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }
    when (unit) {
        GridPeriodUnit.DAY -> Unit
        GridPeriodUnit.WEEK -> cal.set(Calendar.DAY_OF_WEEK, cal.firstDayOfWeek)
        GridPeriodUnit.MONTH -> cal.set(Calendar.DAY_OF_MONTH, 1)
    }
    return cal.timeInMillis + dayOffsetMs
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

private fun bucketLabel(start: Long, unit: GridPeriodUnit): String {
    val pattern = when (unit) {
        GridPeriodUnit.DAY -> "MMM d"
        GridPeriodUnit.WEEK -> "'w/c' MMM d"
        GridPeriodUnit.MONTH -> "MMM yyyy"
    }
    return SimpleDateFormat(pattern, Locale.getDefault()).format(Date(start))
}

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
): LogGrid {
    val gridMetrics = metrics.filter {
        it.inputType != PanelInputType.SPACER && it.inputType != PanelInputType.WIDGET && it.inputType != PanelInputType.ROOM
    }
    if (gridMetrics.isEmpty()) return LogGrid(emptyList(), 0)

    val byMetric = entries
        .filter { !it.isReset && !it.isSummary }
        .groupBy { it.metricId }

    val currentStart = bucketStart(now, gridUnit, dayOffsetMs)
    val rows = gridMetrics.map { metric ->
        val mine = byMetric[metric.id].orEmpty()
        val cells = (0 until columns).map { back ->
            val start = stepBack(currentStart, gridUnit, back, dayOffsetMs)
            val end = stepBack(currentStart, gridUnit, back - 1, dayOffsetMs) - 1
            val inPeriod = mine.filter { it.timestamp in start..end }
            LogGridCell(
                hasData = inPeriod.isNotEmpty(),
                // Goal evaluation belongs to the value engine; the grid
                // reports presence, and a caller with goal state can enrich.
                goalMet = false,
                display = when {
                    inPeriod.isEmpty() -> ""
                    inPeriod.size == 1 -> "•"
                    else -> "${inPeriod.size}×"
                },
                startMs = start,
                endMs = end,
                label = bucketLabel(start, gridUnit),
                entries = inPeriod,
            )
        }
        LogGridRow(metric = metric, cells = cells)
    }
    return LogGrid(rows = rows, columnCount = columns)
}
