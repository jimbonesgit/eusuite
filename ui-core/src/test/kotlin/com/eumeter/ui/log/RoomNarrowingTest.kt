package com.eumeter.ui.log

import com.eumeter.ui.model.PanelEntry
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.model.PanelMetric
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Drilling into a room, and into one visit.
 *
 * The general timeline deliberately hides room content — that is the
 * separation invariant. Narrowing is the door through it, so these pin both
 * halves: what a narrowed view SHOWS, and that the general view still shows
 * none of it. A bug in either direction is a separation bug.
 */
class RoomNarrowingTest {

    private val now = 1_700_000_000_000L
    private val hour = 3_600_000L

    private fun metric(id: Long, name: String = "m$id") =
        PanelMetric(id = id, name = name, inputType = PanelInputType.NUMERIC)

    private fun entry(metricId: Long, ts: Long, text: String, sessionId: Long? = null) =
        PanelEntry(metricId = metricId, timestamp = ts, valueText = text, sessionId = sessionId)

    private fun session(id: Long, roomId: Long, name: String, startedAt: Long) =
        LogSession(id = id, uid = "s$id", roomId = roomId, roomName = name, startedAt = startedAt)

    /** Two rooms, a visit each, plus general data outside both. */
    private fun source() = LogSource(
        metrics = listOf(metric(1, "Reading"), metric(2, "General")),
        entries = listOf(
            entry(2, now, "general thing"),
            entry(1, now - hour, "in study visit", sessionId = 10L),
            entry(1, now - 2 * hour, "in lab visit", sessionId = 20L),
        ),
        sessions = listOf(
            session(10, roomId = 100, name = "Study", startedAt = now - hour),
            session(20, roomId = 200, name = "Lab", startedAt = now - 2 * hour),
        ),
        roomNames = mapOf(100L to "Study", 200L to "Lab"),
    )

    private fun textsOf(state: LogState): List<String?> =
        state.days.flatMap { it.entries }
            .filterIsInstance<LogEntry.MetricLogEntry>()
            .map { it.entry.valueText }

    // ── The general view still hides everything roomed ──────────────────────

    @Test fun `the general timeline shows no room content`() {
        val state = buildLogState(source(), now = now)
        assertEquals(listOf("general thing"), textsOf(state))
    }

    // ── Narrowing to a room ─────────────────────────────────────────────────

    @Test fun `narrowing to a room shows that room's entries`() {
        val state = buildLogState(
            source(), filter = LogFilter(roomIdNarrow = 100L), now = now,
        )
        assertEquals(listOf("in study visit"), textsOf(state))
    }

    @Test fun `narrowing to a room excludes the OTHER room's entries`() {
        val state = buildLogState(
            source(), filter = LogFilter(roomIdNarrow = 100L), now = now,
        )
        assertTrue("the lab's data must not appear in the study's record",
            textsOf(state).none { it == "in lab visit" })
    }

    @Test fun `narrowing to a room excludes general data`() {
        val state = buildLogState(
            source(), filter = LogFilter(roomIdNarrow = 100L), now = now,
        )
        assertTrue("general data is not part of a room's record",
            textsOf(state).none { it == "general thing" })
    }

    @Test fun `a room's own session row appears in its record`() {
        val state = buildLogState(
            source(), filter = LogFilter(roomIdNarrow = 100L), now = now,
        )
        val sessions = state.days.flatMap { it.entries }
            .filterIsInstance<LogEntry.SessionLogEntry>()
        assertEquals(listOf(100L), sessions.map { it.session.roomId })
    }

    // ── Narrowing to one visit ──────────────────────────────────────────────

    @Test fun `narrowing to a session shows only what that visit recorded`() {
        val state = buildLogState(
            source(), filter = LogFilter(sessionIdNarrow = 10L), now = now,
        )
        assertEquals(listOf("in study visit"), textsOf(state))
    }

    @Test fun `narrowing to a session excludes other visits of the same room`() {
        val src = LogSource(
            metrics = listOf(metric(1)),
            entries = listOf(
                entry(1, now, "first visit", sessionId = 10L),
                entry(1, now - hour, "second visit", sessionId = 11L),
            ),
            sessions = listOf(
                session(10, roomId = 100, name = "Study", startedAt = now),
                session(11, roomId = 100, name = "Study", startedAt = now - hour),
            ),
            roomNames = mapOf(100L to "Study"),
        )
        val state = buildLogState(src, filter = LogFilter(sessionIdNarrow = 10L), now = now)
        assertEquals(listOf("first visit"), textsOf(state))
    }

    @Test fun `both visits show when narrowed to the room rather than a visit`() {
        val src = LogSource(
            metrics = listOf(metric(1)),
            entries = listOf(
                entry(1, now, "first visit", sessionId = 10L),
                entry(1, now - hour, "second visit", sessionId = 11L),
            ),
            sessions = listOf(
                session(10, roomId = 100, name = "Study", startedAt = now),
                session(11, roomId = 100, name = "Study", startedAt = now - hour),
            ),
            roomNames = mapOf(100L to "Study"),
        )
        val state = buildLogState(src, filter = LogFilter(roomIdNarrow = 100L), now = now)
        assertEquals(setOf("first visit", "second visit"), textsOf(state).toSet())
    }

    // ── Captures, not just metric entries ───────────────────────────────────

    @Test fun `captures made inside a room follow the same narrowing`() {
        val src = LogSource(
            metrics = emptyList(),
            notes = listOf(
                LogNote(id = 1, uid = "n1", text = "general note", timestamp = now, type = "FREE_NOTE"),
                LogNote(id = 2, uid = "n2", text = "room note", timestamp = now - hour,
                    type = "FREE_NOTE", sessionId = 10L, roomId = 100L),
            ),
            sessions = listOf(session(10, roomId = 100, name = "Study", startedAt = now - hour)),
            roomNames = mapOf(100L to "Study"),
        )
        val narrowed = buildLogState(src, filter = LogFilter(roomIdNarrow = 100L), now = now)
        val shown = narrowed.days.flatMap { it.entries }
            .filterIsInstance<LogEntry.NoteLogEntry>().map { it.note.text }
        assertEquals(listOf("room note"), shown)
    }

    // ── The browse index still lists rooms ──────────────────────────────────

    @Test fun `rooms are listed with their visit counts`() {
        val state = buildLogState(source(), now = now)
        assertEquals(
            mapOf("Study" to 1, "Lab" to 1),
            state.browseRooms.associate { it.name to it.sessionCount },
        )
    }
}
