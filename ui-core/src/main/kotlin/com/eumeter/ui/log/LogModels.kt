package com.eumeter.ui.log

import com.eumeter.ui.model.PanelEntry
import com.eumeter.ui.model.PanelMetric

/**
 * The log's shapes, platform-neutral.
 *
 * Mirrors the Android log types field-for-field, with the Room entities
 * (NoteEntity, HueEntity, AudioEntity, RoomSessionEntity) replaced by plain
 * records carrying what the log actually reads. :app keeps its entities and
 * adapts at the edge; :desktop builds these from the export rows. Same
 * arrangement as the home surface, and for the same reason — the two log
 * screens had already diverged into 191 lines against 3,594.
 */

/** A single entry kind. Multi-select; the filter shows the union of selected kinds. */
enum class LogEntryKind { METRIC, SURVEY, SESSION, PULSE, WORD, HUE, AUDIO, FREE_NOTE, PERIOD_REPORT, LIFECYCLE }

/** Which metrics appear as chips in the per-metric sub-row. */
sealed class MetricScope {
    data object Active : MetricScope()
    data object Archived : MetricScope()
    data object All : MetricScope()
}

/**
 * Composable filter:
 *  - [kinds] is the primary classification (multi-select).
 *  - [metricIdNarrow] applies only when [LogEntryKind.METRIC] is selected.
 *    Empty = "all metrics in scope"; non-empty = only those metric ids.
 *  - [from]/[to] are inclusive epoch-millis bounds; null = unbounded that side.
 */
data class LogFilter(
    val kinds: Set<LogEntryKind> = LogEntryKind.entries.toSet(),
    val metricIdNarrow: Set<Long> = emptySet(),
    val metricScope: MetricScope = MetricScope.Active,
    val from: Long? = null,
    val to: Long? = null,
    /** Free-text search over entry text, notes and tags. Blank = no search. */
    val query: String = "",
    /** Only entries carrying ALL of these tags. Empty = no tag filter. */
    val tags: Set<String> = emptySet(),
    /** Machine-written rows (resets, summaries) are hidden unless asked for. */
    val showSystemEntries: Boolean = false,
    /** Narrow to ONE room's record. Null = whatever the record already shows. */
    val roomIdNarrow: Long? = null,
    /** Narrow to one visit. Null = not narrowed to a session. */
    val sessionIdNarrow: Long? = null,
    /** Only the answers given to this one survey. Null = not narrowed to a survey. */
    val surveyIdNarrow: Long? = null,
)

// ── Captures ────────────────────────────────────────────────────────────────
//
// One shape per capture kind, carrying only what the log displays. Every one
// of them can belong to a room, so they all carry the room stamps: a log that
// cannot tell room data from general data cannot honour the separation rule.

/** A free-text capture: quick note, word, or period report. */
data class LogNote(
    val id: Long,
    val uid: String,
    val text: String,
    val timestamp: Long,
    /** "WORD" | "FREE_NOTE" | "PERIOD_REPORT". */
    val type: String,
    val tags: String? = null,
    val tzOffsetMin: Int? = null,
    val sessionId: Long? = null,
    val roomId: Long? = null,
    val inRoomOnly: Boolean = false,
    val periodAnchor: String? = null,
)

/** A colour capture. */
data class LogHue(
    val id: Long,
    val uid: String,
    /** ARGB as stored — rendered via the shared colour helpers. */
    val colorArgb: Int,
    val timestamp: Long,
    val tags: String? = null,
    val tzOffsetMin: Int? = null,
    val sessionId: Long? = null,
    val roomId: Long? = null,
    val inRoomOnly: Boolean = false,
)

/** A recording, with any note typed alongside it. */
data class LogAudio(
    val id: Long,
    val uid: String,
    val filePath: String,
    val durationMs: Long,
    val timestamp: Long,
    val text: String? = null,
    val tags: String? = null,
    val tzOffsetMin: Int? = null,
    val sessionId: Long? = null,
    val roomId: Long? = null,
    val inRoomOnly: Boolean = false,
)

/** A pulse — the instantaneous capture. */
data class LogPulse(
    val id: Long,
    val uid: String,
    val timestamp: Long,
    /** Set once the capture's edit grace window was closed for good. A
     *  locked pulse is never editable again, whatever the window says. */
    val editLockedAt: Long? = null,
    val value: Double? = null,
    val note: String? = null,
    val tags: String? = null,
    val tzOffsetMin: Int? = null,
    val sessionId: Long? = null,
    val roomId: Long? = null,
    val inRoomOnly: Boolean = false,
)

/** One room visit: enter → save-and-end. */
data class LogSession(
    val id: Long,
    val uid: String,
    val roomId: Long,
    val roomName: String,
    val startedAt: Long,
    val endedAt: Long? = null,
    val note: String? = null,
    val tzOffsetMin: Int? = null,
    /** Time the visit spent paused — subtracted from its wall duration, so a
     *  visit that was paused reports the time actually spent in the room. */
    val pausedAccumMs: Long = 0L,
    /** Answers to the room's start prompts, as a JSON object {prompt: answer}.
     *  Shown as the visit's preview line: what this visit was FOR. */
    val paramsJson: String? = null,
    /** Set while the visit is paused — a running visit that is paused says so
     *  rather than counting time it is not spending. */
    val pauseStartedAt: Long? = null,
    /** The finished pauses with their times, as stored (core-sync SessionPauses); null where only the total is known. */
    val pauses: String? = null,
    /** When things were recorded in it: a pause something was recorded in ended there (core-sync SessionLength). */
    val recordedAt: List<Long> = emptyList(),
) {
    /** Its length in words, pauses left out; the time so far while it runs. */
    fun lengthWords(now: Long = System.currentTimeMillis()): String = com.eumeter.app.domain.sync.SessionLength.line(
        com.eumeter.app.domain.sync.SessionLength.of(startedAt, endedAt ?: now, pausedAccumMs, pauseStartedAt, pauses, recordedAt))
}

/** A completed survey sitting. */
data class LogSurveyResponse(
    val id: Long,
    val uid: String,
    val surveyId: Long,
    val surveyTitle: String,
    val timestamp: Long,
    val tzOffsetMin: Int? = null,
    val roomId: Long? = null,
)

/** A free-form note attached to any entry, any time. */
data class LogAnnotation(
    val id: Long,
    val uid: String,
    val targetKind: String,
    val targetId: Long,
    val text: String,
    val timestamp: Long,
)

// ── Timeline ────────────────────────────────────────────────────────────────

sealed class LogEntry {
    abstract val timestamp: Long

    data class PulseLogEntry(val pulse: LogPulse) : LogEntry() {
        override val timestamp get() = pulse.timestamp
    }

    data class NoteLogEntry(val note: LogNote) : LogEntry() {
        override val timestamp get() = note.timestamp
    }

    data class HueLogEntry(val hue: LogHue) : LogEntry() {
        override val timestamp get() = hue.timestamp
    }

    data class SessionLogEntry(val session: LogSession) : LogEntry() {
        override val timestamp get() = session.startedAt
    }

    /** A metric lifecycle event, parsed from the metric's lifecycleLog. */
    data class LifecycleLogEntry(
        val metricId: Long,
        val metricName: String,
        /** "CREATED" | "ARCHIVED" | "UNARCHIVED" | "TYPE_CHANGED". */
        val event: String,
        override val timestamp: Long,
        /** Extra context, e.g. "Text Entry → Standing Note". */
        val detail: String? = null,
    ) : LogEntry()

    data class AudioLogEntry(val audio: LogAudio) : LogEntry() {
        override val timestamp get() = audio.timestamp
    }

    data class MetricLogEntry(
        val entry: PanelEntry,
        val metricName: String,
        /** Needed for the grace window and input type. */
        val metric: PanelMetric,
    ) : LogEntry() {
        override val timestamp get() = entry.timestamp
    }

    data class SurveyLogEntry(val response: LogSurveyResponse) : LogEntry() {
        override val timestamp get() = response.timestamp
    }
}

/** Entries under one date heading, newest first within the day. */
data class LogDay(
    val dateLabel: String,
    val entries: List<LogEntry>,
)

// ── Browse ──────────────────────────────────────────────────────────────────

enum class LogViewMode { BROWSE, TIMELINE, GRID }

/**
 * One card in the Browse index — the "what data do I have and where is it?"
 * answer for a data type: plain-language name and description, how many, how
 * recent, and (for metric entries) a per-metric breakdown.
 */
data class BrowseCategory(
    /** null = informational card (annotations). */
    val kind: LogEntryKind?,
    val title: String,
    val description: String,
    val count: Int,
    val latestTs: Long?,
    val metrics: List<BrowseMetric> = emptyList(),
)

/** A room as a browse FOLDER: the sub-app's front door in the log. */
data class BrowseRoom(
    val id: Long,
    val name: String,
    val sessionCount: Int,
    val latestTs: Long?,
)

data class BrowseMetric(
    val id: Long,
    val label: String,
    val typeName: String,
    val count: Int,
    val latestTs: Long?,
)

// ── Grid ────────────────────────────────────────────────────────────────────
//
// A metrics × periods matrix. Each metric row is bucketed by its OWN reset
// period — the same per-metric model used everywhere else — so a daily metric
// shows day columns and a weekly one shows week columns. Columns are
// positional ("this period, −1, −2…") because absolute dates differ per row
// when intervals differ.

/** Bucket unit for the grid view. Applied uniformly to all metric rows. */
enum class GridPeriodUnit { DAY, WEEK, MONTH }

/** One cell: a metric's logged entries for one calendar period. */
data class LogGridCell(
    val hasData: Boolean,
    val goalMet: Boolean,
    /** "" when no data; "N×" when multiple entries. */
    val display: String,
    /** Period start, inclusive. */
    val startMs: Long,
    /** Period end, inclusive. */
    val endMs: Long,
    /** Human period label, e.g. "Jun 18". */
    val label: String,
    /** Raw entries in this period, for the detail view. */
    val entries: List<PanelEntry>,
    /**
     * Whether the cell is ON: something happened in the period, or a value
     * stood in it. A yes/no is on only for a yes (a "no" used to light the
     * cell like a "yes": the grid drew "an entry exists", audit 2026-12-07).
     */
    val lit: Boolean = hasData,
    /** Nothing was logged in the period: what the cell shows is a held value still standing from before it. */
    val carried: Boolean = false,
)

/** One row: a metric and its cells. cells[0] = current period, ascending age. */
data class LogGridRow(
    val metric: PanelMetric,
    val cells: List<LogGridCell>,
)

data class LogGrid(
    val rows: List<LogGridRow>,
    /** Max cells across rows — the positional header width. */
    val columnCount: Int,
)

// ── Everything the log reads ────────────────────────────────────────────────

/**
 * One snapshot of the record, as the log sees it.
 *
 * The seam between storage and the log: :app fills this from Room, :desktop
 * from the folder's export rows, and everything downstream — filtering,
 * grouping, browse counts, the grid — is pure computation over this.
 */
data class LogSource(
    val metrics: List<PanelMetric> = emptyList(),
    val entries: List<PanelEntry> = emptyList(),
    val notes: List<LogNote> = emptyList(),
    val hues: List<LogHue> = emptyList(),
    val audio: List<LogAudio> = emptyList(),
    val pulses: List<LogPulse> = emptyList(),
    val sessions: List<LogSession> = emptyList(),
    val surveyResponses: List<LogSurveyResponse> = emptyList(),
    val annotations: List<LogAnnotation> = emptyList(),
    /** Room id → name, for session rows and browse folders. */
    val roomNames: Map<Long, String> = emptyMap(),
    /**
     * Surveys serving as some room's START SURVEY.
     *
     * Their sittings are room data — they belong with the room's sessions,
     * not in the general timeline — so they are dropped from the streams the
     * same way a room's metric entries are.
     */
    val roomStartSurveyIds: Set<Long> = emptySet(),
)

/** What the log screen renders. */
data class LogState(
    val days: List<LogDay> = emptyList(),
    /** Scoped metric list, for the per-metric filter chips. */
    val metrics: List<PanelMetric> = emptyList(),
    /** Full list (active + archived), for scope totals. */
    val allMetrics: List<PanelMetric> = emptyList(),
    val filter: LogFilter = LogFilter(),
    val viewMode: LogViewMode = LogViewMode.BROWSE,
    val grid: LogGrid = LogGrid(emptyList(), 0),
    val gridUnit: GridPeriodUnit = GridPeriodUnit.DAY,
    val browse: List<BrowseCategory> = emptyList(),
    val browseRooms: List<BrowseRoom> = emptyList(),
    val annotationCount: Int = 0,
    /** Every tag present in the record, for the tag filter. */
    val allTags: List<String> = emptyList(),
)
