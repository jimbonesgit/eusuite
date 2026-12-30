package com.eumeter.ui.log

import com.eumeter.ui.model.PanelEntry
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.model.PanelMetric
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The log's rules, pinned. The room ones matter most: room content staying
 * out of the general streams is the separation invariant, and a log that
 * leaks it would break the same rule the record itself upholds.
 */
class LogEngineTest {

    private val now = 1_700_000_000_000L
    private val hour = 3_600_000L

    private fun metric(
        id: Long, name: String = "m$id",
        type: PanelInputType = PanelInputType.NUMERIC,
        archived: Boolean = false, lifecycle: String? = null,
    ) = PanelMetric(id = id, name = name, inputType = type,
        isArchived = archived, lifecycleLog = lifecycle)

    private fun entry(
        metricId: Long, ts: Long, text: String? = null, tags: String? = null,
        reset: Boolean = false, summary: Boolean = false, sessionId: Long? = null,
    ) = PanelEntry(metricId = metricId, timestamp = ts, valueText = text, tags = tags,
        isReset = reset, isSummary = summary, sessionId = sessionId)

    private fun note(id: Long, ts: Long, text: String, type: String = "FREE_NOTE", tags: String? = null) =
        LogNote(id = id, uid = "n$id", text = text, timestamp = ts, type = type, tags = tags)

    // ── Room separation ─────────────────────────────────────────────────────

    @Test fun `entries on a room-owned metric stay out of the general timeline`() {
        val source = LogSource(
            metrics = listOf(metric(1, "General"), metric(2, "In a room")),
            entries = listOf(entry(1, now, "general"), entry(2, now, "room business")),
        )
        val state = buildLogState(source, roomOwnedMetricIds = setOf(2L), now = now)
        val shown = state.days.flatMap { it.entries }
            .filterIsInstance<LogEntry.MetricLogEntry>()
            .map { it.entry.valueText }
        assertEquals(listOf("general"), shown)
    }

    @Test fun `session-linked entries stay out of the general timeline`() {
        val source = LogSource(
            metrics = listOf(metric(1)),
            entries = listOf(entry(1, now, "general"), entry(1, now - hour, "in session", sessionId = 9L)),
        )
        val state = buildLogState(source, now = now)
        val shown = state.days.flatMap { it.entries }
            .filterIsInstance<LogEntry.MetricLogEntry>()
            .map { it.entry.valueText }
        assertEquals(listOf("general"), shown)
    }

    @Test fun `narrowing to a metric shows its full history, room included`() {
        // Asking for one metric IS asking for its room entries too.
        val source = LogSource(
            metrics = listOf(metric(2, "In a room")),
            entries = listOf(entry(2, now, "room business", sessionId = 9L)),
        )
        val state = buildLogState(
            source,
            filter = LogFilter(metricIdNarrow = setOf(2L)),
            roomOwnedMetricIds = setOf(2L),
            now = now,
        )
        assertEquals(1, state.days.flatMap { it.entries }.size)
    }

    // ── System entries ──────────────────────────────────────────────────────

    @Test fun `resets and summaries are hidden unless asked for`() {
        val source = LogSource(
            metrics = listOf(metric(1)),
            entries = listOf(
                entry(1, now, "real"),
                entry(1, now - hour, reset = true),
                entry(1, now - 2 * hour, summary = true),
            ),
        )
        assertEquals(1, buildLogState(source, now = now).days.flatMap { it.entries }.size)
        val withSystem = buildLogState(
            source, filter = LogFilter(showSystemEntries = true), now = now,
        )
        assertEquals(3, withSystem.days.flatMap { it.entries }.size)
    }

    @Test fun `survey companion entries never appear as metric rows`() {
        val source = LogSource(
            metrics = listOf(metric(1, "Survey", type = PanelInputType.SURVEY)),
            entries = listOf(entry(1, now, "survey entered")),
        )
        assertTrue(buildLogState(source, now = now).days.isEmpty())
    }

    // ── Filters ─────────────────────────────────────────────────────────────

    @Test fun `kind filter selects streams`() {
        val source = LogSource(
            metrics = listOf(metric(1)),
            entries = listOf(entry(1, now, "metric")),
            notes = listOf(note(1, now, "a note")),
        )
        val onlyNotes = buildLogState(
            source, filter = LogFilter(kinds = setOf(LogEntryKind.FREE_NOTE)), now = now,
        )
        assertEquals(1, onlyNotes.days.flatMap { it.entries }.size)
        assertTrue(onlyNotes.days.flatMap { it.entries }.first() is LogEntry.NoteLogEntry)
    }

    @Test fun `date window is inclusive on both bounds`() {
        val source = LogSource(notes = listOf(
            note(1, 100L, "before"), note(2, 200L, "inside"), note(3, 300L, "after"),
        ))
        val state = buildLogState(source, filter = LogFilter(from = 200L, to = 200L), now = now)
        assertEquals(
            listOf("inside"),
            state.days.flatMap { it.entries }.filterIsInstance<LogEntry.NoteLogEntry>()
                .map { it.note.text },
        )
    }

    @Test fun `search matches text and tags, case-insensitively`() {
        val source = LogSource(notes = listOf(
            note(1, now, "Dentist appointment"),
            note(2, now, "unrelated", tags = "health"),
            note(3, now, "nothing here"),
        ))
        assertEquals(1, buildLogState(source, filter = LogFilter(query = "DENTIST"), now = now)
            .days.flatMap { it.entries }.size)
        assertEquals(1, buildLogState(source, filter = LogFilter(query = "health"), now = now)
            .days.flatMap { it.entries }.size)
    }

    @Test fun `tag filter requires every selected tag`() {
        val source = LogSource(notes = listOf(
            note(1, now, "both", tags = "health, urgent"),
            note(2, now, "one", tags = "health"),
        ))
        val state = buildLogState(
            source, filter = LogFilter(tags = setOf("health", "urgent")), now = now,
        )
        assertEquals(
            listOf("both"),
            state.days.flatMap { it.entries }.filterIsInstance<LogEntry.NoteLogEntry>()
                .map { it.note.text },
        )
    }

    /** Manage surveys, a tap on one: only the answers given to that survey, nothing else of the log. */
    @Test fun `a survey narrow shows that survey's answers alone`() {
        val source = LogSource(
            notes = listOf(note(1, now, "a note")),
            surveyResponses = listOf(
                LogSurveyResponse(id = 1, uid = "r1", surveyId = 7, surveyTitle = "Sleep", timestamp = now),
                LogSurveyResponse(id = 2, uid = "r2", surveyId = 8, surveyTitle = "Mood", timestamp = now),
                LogSurveyResponse(id = 3, uid = "r3", surveyId = 7, surveyTitle = "Sleep", timestamp = now - hour),
            ),
        )
        val shown = buildLogState(source, filter = LogFilter(surveyIdNarrow = 7L), now = now).days.flatMap { it.entries }
        assertEquals(listOf(1L, 3L), shown.map { (it as LogEntry.SurveyLogEntry).response.id })
        assertEquals(4, buildLogState(source, filter = LogFilter(), now = now).days.flatMap { it.entries }.size)
        // a survey that starts a room's visits: its answers are kept out of the general log, and are here all the same
        val starts = buildLogState(source.copy(roomStartSurveyIds = setOf(7L)), filter = LogFilter(surveyIdNarrow = 7L), now = now)
        assertEquals(2, starts.days.flatMap { it.entries }.size)
    }

    @Test fun `metric scope separates active from archived`() {
        val source = LogSource(
            metrics = listOf(metric(1, "Live"), metric(2, "Old", archived = true)),
            entries = listOf(entry(1, now, "live"), entry(2, now, "old")),
        )
        fun texts(scope: MetricScope) = buildLogState(
            source, filter = LogFilter(metricScope = scope), now = now,
        ).days.flatMap { it.entries }.filterIsInstance<LogEntry.MetricLogEntry>()
            .map { it.entry.valueText }

        assertEquals(listOf("live"), texts(MetricScope.Active))
        assertEquals(listOf("old"), texts(MetricScope.Archived))
        assertEquals(setOf("live", "old"), texts(MetricScope.All).toSet())
    }

    // ── Tags ────────────────────────────────────────────────────────────────

    @Test fun `every tag in the record is offered, deduped and sorted`() {
        val source = LogSource(
            metrics = listOf(metric(1)),
            entries = listOf(entry(1, now, "x", tags = "Work")),
            notes = listOf(note(1, now, "n", tags = "health, work")),
        )
        // "Work" and "work" are ONE tag — which casing survives depends on
        // collection order and is not something the user should depend on;
        // that it appears exactly once, sorted, is.
        val tags = buildLogState(source, now = now).allTags
        assertEquals(2, tags.size)
        assertEquals(listOf("health", "work"), tags.map { it.lowercase() })
    }

    // ── Browse ──────────────────────────────────────────────────────────────

    @Test fun `browse counts each stream and keeps capture doors at zero`() {
        val source = LogSource(
            metrics = listOf(metric(1)),
            entries = listOf(entry(1, now, "one"), entry(1, now - hour, "two")),
        )
        val browse = buildLogState(source, now = now).browse
        assertEquals(2, browse.first { it.kind == LogEntryKind.METRIC }.count)
        // Empty capture streams still have a door.
        assertTrue(browse.any { it.kind == LogEntryKind.PULSE })
        assertTrue(browse.any { it.kind == LogEntryKind.HUE })
        // Empty system streams do not.
        assertFalse(browse.any { it.kind == LogEntryKind.LIFECYCLE })
    }

    @Test fun `browse breaks metric entries down per metric, newest first`() {
        val source = LogSource(
            metrics = listOf(metric(1, "Older"), metric(2, "Newer")),
            entries = listOf(entry(1, now - 5 * hour, "a"), entry(2, now, "b")),
        )
        val rows = buildLogState(source, now = now).browse
            .first { it.kind == LogEntryKind.METRIC }.metrics
        assertEquals(listOf("Newer", "Older"), rows.map { it.label })
    }

    @Test fun `rooms are listed as browse folders with their session counts`() {
        val source = LogSource(
            sessions = listOf(
                LogSession(1, "s1", roomId = 7, roomName = "Study", startedAt = now),
                LogSession(2, "s2", roomId = 7, roomName = "Study", startedAt = now - hour),
            ),
            roomNames = mapOf(7L to "Study"),
        )
        val rooms = buildLogState(source, now = now).browseRooms
        assertEquals(1, rooms.size)
        assertEquals(2, rooms[0].sessionCount)
    }

    // ── Lifecycle ───────────────────────────────────────────────────────────

    @Test fun `lifecycle events become timeline rows`() {
        val source = LogSource(
            metrics = listOf(metric(1, "Tracked", lifecycle =
                """[{"event":"CREATED","timestamp":${now - hour}}]""")),
        )
        val rows = buildLogState(source, now = now).days.flatMap { it.entries }
            .filterIsInstance<LogEntry.LifecycleLogEntry>()
        assertEquals(1, rows.size)
        assertEquals("CREATED", rows[0].event)
    }

    @Test fun `a type change carries its from-to detail`() {
        val source = LogSource(
            metrics = listOf(metric(1, "Tracked", lifecycle =
                """[{"event":"TYPE_CHANGED","timestamp":${now - hour},"from":"Text Entry","to":"Standing Note"}]""")),
        )
        val row = buildLogState(source, now = now).days.flatMap { it.entries }
            .filterIsInstance<LogEntry.LifecycleLogEntry>().first()
        assertEquals("Text Entry → Standing Note", row.detail)
    }

    @Test fun `a corrupt lifecycle log does not break the timeline`() {
        val source = LogSource(
            metrics = listOf(metric(1, lifecycle = "{not json")),
            entries = listOf(entry(1, now, "still here")),
        )
        assertEquals(1, buildLogState(source, now = now).days.flatMap { it.entries }.size)
    }

    // ── Grouping and grid ───────────────────────────────────────────────────

    @Test fun `entries group by day, newest day first`() {
        val day = 24 * hour
        val source = LogSource(notes = listOf(
            note(1, now, "today"), note(2, now - day, "yesterday"),
        ))
        val days = buildLogState(source, now = now).days
        assertEquals(2, days.size)
        assertEquals("today",
            (days[0].entries[0] as LogEntry.NoteLogEntry).note.text)
    }

    @Test fun `the grid buckets entries into periods and counts repeats`() {
        val source = LogSource(
            metrics = listOf(metric(1)),
            entries = listOf(entry(1, now, "a"), entry(1, now - 60_000L, "b")),
        )
        val grid = buildLogState(source, gridUnit = GridPeriodUnit.DAY, now = now).grid
        assertEquals(1, grid.rows.size)
        val current = grid.rows[0].cells[0]
        assertTrue(current.hasData)
        assertEquals("2×", current.display)
    }

    // DATA THAT MATTERS FOR A GRID (Jim, 2026-11-09): notes and to-dos are
    // not rows, nor is a metric with nothing in the shown periods; rows
    // order by freshest data.
    @Test fun `the grid excludes spacers, room panels, notes and metrics without data`() {
        val source = LogSource(
            metrics = listOf(
                metric(1, type = PanelInputType.SPACER),
                metric(2, type = PanelInputType.ROOM),
                metric(3, type = PanelInputType.NUMERIC),
                metric(4, type = PanelInputType.NOTE),
                metric(5, type = PanelInputType.NUMERIC),
            ),
            entries = listOf(entry(3, now, "a"), entry(4, now, "a note")),
        )
        val rows = buildLogState(source, now = now).grid.rows
        assertEquals(listOf(3L), rows.map { it.metric.id })
    }

    @Test fun `the grid orders rows by freshest data`() {
        val source = LogSource(
            metrics = listOf(metric(1), metric(2), metric(3)),
            entries = listOf(entry(1, now - 3 * hour, "old"), entry(2, now, "fresh"), entry(3, now - hour, "mid")),
        )
        assertEquals(listOf(2L, 3L, 1L), buildLogState(source, now = now).grid.rows.map { it.metric.id })
    }

    @Test fun `the grid ignores system entries`() {
        val source = LogSource(
            metrics = listOf(metric(1)),
            entries = listOf(entry(1, now, reset = true), entry(1, now, summary = true)),
        )
        // Only system entries: nothing to show, so no row.
        assertTrue(buildLogState(source, now = now).grid.rows.isEmpty())
    }

    @Test fun `an empty record still renders`() {
        val state = buildLogState(LogSource(), now = now)
        assertTrue(state.days.isEmpty())
        assertTrue(state.grid.rows.isEmpty())
        assertTrue(state.browse.isNotEmpty())   // the capture doors remain
    }

    // ── Room separation, continued ──────────────────────────────────────────
    //
    // Two leaks the desktop had that the phone did not. Both are the same
    // rule as the tests above: a room's existence does not show in the
    // general record.

    @Test fun `a room-owned metric's lifecycle stays out of the general timeline`() {
        val lifecycle = """[{"event":"CREATED","timestamp":$now}]"""
        val source = LogSource(
            metrics = listOf(
                metric(1, "General", lifecycle = lifecycle),
                metric(2, "In a room", lifecycle = lifecycle),
            ),
        )
        val state = buildLogState(source, roomOwnedMetricIds = setOf(2L), now = now)
        val named = state.days.flatMap { it.entries }
            .filterIsInstance<LogEntry.LifecycleLogEntry>()
            .map { it.metricName }
        assertEquals(listOf("General"), named)
    }

    @Test fun `a room's start-survey sittings stay out of the general timeline`() {
        val source = LogSource(
            surveyResponses = listOf(
                LogSurveyResponse(id = 1, uid = "r1", surveyId = 10,
                    surveyTitle = "Evening", timestamp = now),
                LogSurveyResponse(id = 2, uid = "r2", surveyId = 20,
                    surveyTitle = "Entering the studio", timestamp = now),
            ),
            // Survey 20 is some room's start survey: its sittings belong with
            // that room's sessions, not in the general streams.
            roomStartSurveyIds = setOf(20L),
        )
        val state = buildLogState(source, now = now)
        val titles = state.days.flatMap { it.entries }
            .filterIsInstance<LogEntry.SurveyLogEntry>()
            .map { it.response.surveyTitle }
        assertEquals(listOf("Evening"), titles)
    }

    @Test fun `a start-survey sitting is not counted in the browse index either`() {
        val source = LogSource(
            surveyResponses = listOf(
                LogSurveyResponse(id = 1, uid = "r1", surveyId = 20,
                    surveyTitle = "Entering the studio", timestamp = now),
            ),
            roomStartSurveyIds = setOf(20L),
        )
        val state = buildLogState(source, now = now)
        val surveys = state.browse.firstOrNull { it.kind == LogEntryKind.SURVEY }
        // Counting it here would announce the room in the one index that is
        // supposed to be blind to it.
        assertEquals(0, surveys?.count ?: 0)
    }

}
