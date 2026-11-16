package com.eumeter.ui.time

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimersTest {

    // ── Typed lengths ───────────────────────────────────────────────────────

    @Test fun `a bare number is minutes`() {
        assertEquals(600L, parseTimerLength("10"))
        assertEquals(150L, parseTimerLength("2.5"))
        assertEquals(150L, parseTimerLength("2,5"))
    }

    @Test fun `a clock is read as a clock`() {
        assertEquals(90L, parseTimerLength("1:30"))
        assertEquals(3_600L, parseTimerLength("1:00:00"))
        assertEquals(600L, parseTimerLength("10:00"))
    }

    @Test fun `units say themselves`() {
        assertEquals(90L, parseTimerLength("90s"))
        assertEquals(7_200L, parseTimerLength("2h"))
        assertEquals(5_400L, parseTimerLength("1h 30m"))
        assertEquals(1_200L, parseTimerLength("20 min"))
        assertEquals(45L, parseTimerLength("45 sec"))
    }

    @Test fun `what is not a length is null`() {
        assertNull(parseTimerLength(""))
        assertNull(parseTimerLength("soon"))
        assertNull(parseTimerLength("0"))
        assertNull(parseTimerLength("1:2:3:4"))
        assertNull(parseTimerLength("10 parsecs"))
    }

    @Test fun `the face's own text reads back as the same length`() {
        listOf(45L, 300L, 600L, 5_400L, 36_000L).forEach { secs ->
            assertEquals(secs, parseTimerLength(formatTimerClock(secs)))
        }
    }

    // The number pad has no ":" — the field's own key types it.
    @Test fun `the colon key types at the caret and over a selection`() {
        assertEquals("1:" to 2, withColonTyped("1", 1, 1))
        assertEquals("1:30" to 2, withColonTyped("130", 1, 1))
        assertEquals("2:" to 2, withColonTyped("2500", 1, 4))
        assertEquals(":" to 1, withColonTyped("", 0, 0))
        assertEquals("5:" to 2, withColonTyped("5", 9, 9))
    }

    @Test fun `what the number pad and the colon key can type is a length`() {
        assertEquals(90L, parseTimerLength(withColonTyped("130", 1, 1).first))
        assertEquals(20L, parseTimerLength("0:20"))
        assertEquals(300L, parseTimerLength("5"))
        assertEquals(90L, parseTimerLength("1.5"))
        assertNull(parseTimerLength("1:"))
    }

    // ── Config ──────────────────────────────────────────────────────────────

    @Test fun `a new timer is a five minute countdown`() {
        assertEquals(TIMER_MODE_COUNTDOWN, timerMode(null))
        assertEquals(300L, timerSecs(null))
        assertTrue(timerPresets(null).isEmpty())
        assertNull(timerLink(null))
    }

    @Test fun `setting the timer keeps every other key`() {
        val c = configWithTimer("""{"colorHex":"#fff","alarmSound":"x"}""", TIMER_MODE_COUNTDOWN, 1_500L)
        assertEquals(1_500L, timerSecs(c))
        assertTrue(c.contains("colorHex") && c.contains("alarmSound"))
        val linked = configWithTimerLink(configWithTimerPresets(c, listOf(300L, 300L, 600L)), "abc")
        assertEquals(listOf(300L, 600L), timerPresets(linked))
        assertEquals("abc", timerLink(linked))
        assertEquals(1_500L, timerSecs(linked))
        assertNull(timerLink(configWithTimerLink(linked, null)))
    }

    @Test fun `automatic names are recognised, given ones are not`() {
        assertTrue(isAutoTimerName("Timer"))
        assertTrue(isAutoTimerName("Stopwatch (2)"))
        assertFalse(isAutoTimerName("Tea"))
        assertFalse(isAutoTimerName("Timer for tea"))
    }

    // ── Runs ────────────────────────────────────────────────────────────────

    @Test fun `a countdown is due at its length, pauses pushed out`() {
        val run = TimerRun.start(1, 600_000L, now = 1_000L)
        assertEquals(601_000L, run.dueAt)
        assertEquals(540_000L, run.remainingMs(61_000L))
        val paused = run.paused(61_000L)
        assertNull("a paused countdown has no due moment", paused.dueAt)
        assertEquals(540_000L, paused.remainingMs(999_000L))
        val resumed = paused.resumed(161_000L)
        assertEquals(701_000L, resumed.dueAt)
        assertFalse(resumed.isDue(700_999L))
        assertTrue(resumed.isDue(701_000L))
    }

    @Test fun `a stopwatch counts up and is never due`() {
        val run = TimerRun.start(1, null, now = 0L)
        assertNull(run.dueAt)
        assertNull(run.remainingMs(5_000L))
        assertEquals(5_000L, run.elapsedMs(5_000L))
    }

    @Test fun `adding time moves the due moment`() {
        val run = TimerRun.start(1, 60_000L, now = 0L).extended(60_000L)
        assertEquals(120_000L, run.dueAt)
        assertEquals(TimerRun.start(1, null, 0L), TimerRun.start(1, null, 0L).extended(60_000L))
    }

    @Test fun `runs survive being stored`() {
        val runs = listOf(
            TimerRun(1, 600_000L, 10L, pausedAccum = 5L, pauseStartedAt = 20L, link = "abc"),
            TimerRun(2, null, 30L, link = ""),
            TimerRun(3, 60_000L, 40L, finishedAt = 60_040L),
        )
        assertEquals(runs.associateBy { it.metricId }, decodeTimerRuns(encodeTimerRuns(runs)))
        assertTrue(decodeTimerRuns("not json").isEmpty())
        assertTrue(decodeTimerRuns(null).isEmpty())
    }

    // ── What a run records ──────────────────────────────────────────────────

    @Test fun `a finished countdown records its whole length`() {
        val run = TimerRun.start(1, 600_000L, now = 0L).copy(finishedAt = 600_000L)
        val rec = timerRunRecord(run, endedAt = 600_000L, offAt = 612_000L, linkName = "Focus")
        assertEquals(600L, rec.ranSecs)
        assertEquals(TIMER_END_FINISHED, rec.ending)
        assertEquals(0L, rec.startedAt)
        assertTrue(rec.note, rec.note.contains("off after 0:12"))
        assertTrue(rec.note, rec.note.endsWith("→ Focus"))
    }

    @Test fun `a countdown stopped early records what actually ran`() {
        val run = TimerRun.start(1, 600_000L, now = 0L).paused(100_000L).resumed(160_000L)
        val rec = timerRunRecord(run, endedAt = 260_000L)
        assertEquals("paused time never counts", 200L, rec.ranSecs)
        assertEquals(TIMER_END_STOPPED, rec.ending)
        assertTrue(rec.note, rec.note.contains("paused 1:00"))
    }

    @Test fun `a stopwatch records its elapsed time`() {
        val rec = timerRunRecord(TimerRun.start(1, null, now = 0L), endedAt = 95_000L)
        assertEquals(95L, rec.ranSecs)
        assertEquals(TIMER_END_STOPWATCH, rec.ending)
    }
}
