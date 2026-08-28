package com.eumeter.ui.time

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The timer arithmetic, pinned.
 *
 * Every one of these is really the same assertion from a different angle: a
 * run is derived from wall-clock anchors, never counted. That is what lets a
 * stopwatch survive the app being killed and a countdown record the moment it
 * ACTUALLY finished rather than the moment someone looked.
 */
class TimeRunTest {

    private val t0 = 1_700_000_000_000L
    private val min = 60_000L

    // ── Elapsed ─────────────────────────────────────────────────────────────

    @Test fun `elapsed is measured from the start, not accumulated`() {
        val run = TimeRun.start(metricId = 1, targetMs = null, now = t0)
        assertEquals(0L, run.elapsedMs(t0))
        assertEquals(5 * min, run.elapsedMs(t0 + 5 * min))
        // The jump a sleeping machine produces is not special — it is just a
        // later `now`, which is the whole reason for anchoring.
        assertEquals(8 * 60 * min, run.elapsedMs(t0 + 8 * 60 * min))
    }

    @Test fun `a paused run stops accruing at the moment it paused`() {
        val run = TimeRun.start(1, null, t0).paused(t0 + 3 * min)
        assertEquals(3 * min, run.elapsedMs(t0 + 3 * min))
        assertEquals("time passing while paused is not run time",
            3 * min, run.elapsedMs(t0 + 90 * min))
    }

    @Test fun `resuming counts the pause out, not the wall clock`() {
        val run = TimeRun.start(1, null, t0)
            .paused(t0 + 3 * min)
            .resumed(t0 + 10 * min) // paused for 7 minutes
        assertEquals(3 * min, run.elapsedMs(t0 + 10 * min))
        assertEquals(5 * min, run.elapsedMs(t0 + 12 * min))
    }

    @Test fun `pauses accumulate across several stops`() {
        val run = TimeRun.start(1, null, t0)
            .paused(t0 + 1 * min).resumed(t0 + 3 * min) // paused 2
            .paused(t0 + 4 * min).resumed(t0 + 9 * min) // paused 5
        // At t0+10: 10 wall minutes, 7 paused, so 3 run.
        assertEquals(3 * min, run.elapsedMs(t0 + 10 * min))
    }

    @Test fun `elapsed never goes negative on a clock that moved backwards`() {
        val run = TimeRun.start(1, null, t0)
        assertEquals(0L, run.elapsedMs(t0 - 60 * min))
    }

    @Test fun `pausing twice does not double-count`() {
        val once = TimeRun.start(1, null, t0).paused(t0 + min)
        assertEquals(once, once.paused(t0 + 5 * min))
    }

    @Test fun `resuming a running run does nothing`() {
        val run = TimeRun.start(1, null, t0)
        assertEquals(run, run.resumed(t0 + min))
    }

    // ── Countdowns ──────────────────────────────────────────────────────────

    @Test fun `a countdown is due exactly at its target, not before`() {
        val run = TimeRun.start(1, targetMs = 25 * min, now = t0)
        assertFalse(run.isDue(t0 + 24 * min))
        assertTrue(run.isDue(t0 + 25 * min))
        assertTrue(run.isDue(t0 + 90 * min))
    }

    @Test fun `remaining counts down and stops at zero`() {
        val run = TimeRun.start(1, targetMs = 10 * min, now = t0)
        assertEquals(10 * min, run.remainingMs(t0))
        assertEquals(4 * min, run.remainingMs(t0 + 6 * min))
        assertEquals("a finished countdown is at zero, not negative",
            0L, run.remainingMs(t0 + 30 * min))
    }

    @Test fun `a stopwatch has no remaining time and is never due`() {
        val run = TimeRun.start(1, targetMs = null, now = t0)
        assertNull(run.remainingMs(t0 + min))
        assertNull(run.dueAt)
        assertFalse(run.isDue(t0 + 10_000 * min))
    }

    @Test fun `pausing a countdown pushes its due moment out by the pause`() {
        val run = TimeRun.start(1, targetMs = 10 * min, now = t0)
        assertEquals(t0 + 10 * min, run.dueAt)

        val resumed = run.paused(t0 + 2 * min).resumed(t0 + 12 * min) // paused 10
        assertEquals("ten minutes of pause moves the finish ten minutes later",
            t0 + 20 * min, resumed.dueAt)
        assertFalse(resumed.isDue(t0 + 19 * min))
        assertTrue(resumed.isDue(t0 + 20 * min))
    }

    @Test fun `a paused countdown has no due moment`() {
        // It is not going to arrive at one until it is resumed.
        assertNull(TimeRun.start(1, 10 * min, t0).paused(t0 + min).dueAt)
    }

    @Test fun `due countdowns are found, stopwatches and pending ones are not`() {
        val runs = mapOf(
            1L to TimeRun.start(1, targetMs = 5 * min, now = t0),      // due
            2L to TimeRun.start(2, targetMs = 60 * min, now = t0),     // not yet
            3L to TimeRun.start(3, targetMs = null, now = t0),         // stopwatch
            4L to TimeRun.start(4, 5 * min, t0).paused(t0 + min),      // paused
        )
        assertEquals(listOf(1L), runs.dueCountdowns(t0 + 6 * min).map { it.metricId })
    }

    @Test fun `a countdown that finished unwatched still finished when it did`() {
        // The app was closed for an hour; the countdown was due 55 minutes ago.
        val run = TimeRun.start(1, targetMs = 5 * min, now = t0)
        val noticedAt = t0 + 60 * min
        assertTrue(run.isDue(noticedAt))
        assertEquals("the entry is stamped when it finished, not when we looked",
            t0 + 5 * min, run.dueAt)
    }

    // ── Persistence ─────────────────────────────────────────────────────────

    @Test fun `runs survive the round trip through storage`() {
        val runs = listOf(
            TimeRun.start(1, targetMs = 25 * min, now = t0),
            TimeRun.start(2, targetMs = null, now = t0 - min),
            TimeRun.start(3, targetMs = 10 * min, now = t0).paused(t0 + min),
        )
        val back = decodeTimeRuns(encodeTimeRuns(runs))
        assertEquals(3, back.size)
        assertEquals(runs[0], back.getValue(1))
        assertEquals(runs[1], back.getValue(2))
        assertEquals("a paused run comes back paused", runs[2], back.getValue(3))
    }

    @Test fun `an accumulated pause survives storage`() {
        val run = TimeRun.start(1, null, t0).paused(t0 + min).resumed(t0 + 5 * min)
        val back = decodeTimeRuns(encodeTimeRuns(listOf(run))).getValue(1)
        assertEquals(4 * min, back.pausedAccum)
        assertEquals(run.elapsedMs(t0 + 6 * min), back.elapsedMs(t0 + 6 * min))
    }

    @Test fun `a corrupt or missing store yields no runs rather than throwing`() {
        assertTrue(decodeTimeRuns(null).isEmpty())
        assertTrue(decodeTimeRuns("").isEmpty())
        assertTrue(decodeTimeRuns("not json").isEmpty())
        assertTrue(decodeTimeRuns("""{"not":"an array"}""").isEmpty())
    }

    @Test fun `entries missing their anchors are skipped, the rest survive`() {
        val json = """[{"targetMs":1000},{"metricId":2,"startedAt":$t0}]"""
        val back = decodeTimeRuns(json)
        assertEquals(setOf(2L), back.keys)
    }

    @Test fun `no runs encodes to an empty list, not to junk`() {
        assertTrue(decodeTimeRuns(encodeTimeRuns(emptyList())).isEmpty())
    }
}
