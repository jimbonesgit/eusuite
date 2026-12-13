package com.eumeter.euclock.core

import com.eumeter.common.ClockUse
import com.eumeter.common.FamilyClock
import com.eumeter.common.UseRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rows behind each figure of the data page add up to the figure ([ClockUse.summary] is the page's own arithmetic). */
class BehindTest {
    private val h = 3_600_000L
    // 2026-11-30 is a Monday; rows carry offset 0 so the week-hour is the same wherever the test runs
    private val mon = java.time.LocalDate.parse("2026-11-30").atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
    private fun run(at: Long, secs: Long, tags: String, name: String) = UseRows.Row(ClockUse.RUN, tags, at, at + secs * 1000 + 60_000, 0, null, secs, name)
    private val rows = listOf(
        run(mon + 9 * h, 600, "work; deep", "Reading"),
        UseRows.Row(ClockUse.LAP, "work; deep", mon + 9 * h, mon + 9 * h + 300_000, 0, null, 300, "Reading · lap 1"),
        run(mon + 9 * h + 30 * 60_000, 120, "", "Stopwatch"),
        run(mon + 24 * h + 20 * h, 900, "work", "Email"),
        UseRows.Row(ClockUse.TIMER, "", mon + 2 * h, mon + 2 * h + 60_000, 0, null, 60, "Tea"),
        UseRows.Row(ClockUse.ANSWER, "", mon + 7 * h, mon + 7 * h + 12_000, 0, null, 12, "Up"),
        UseRows.Row(ClockUse.MISSED, "", mon + 8 * 24 * h, mon + 8 * 24 * h, 0, null, 0, "Up"),
        UseRows.Row(ClockUse.SNOOZE, "", mon + 7 * h, mon + 7 * h, 0, null, 1, "Up"),
    )
    private val s = ClockUse.summary(rows)

    @Test fun `the top figures open exactly their rows`() {
        assertEquals(s.runs, Behinds.runs(rows).count)
        assertEquals(s.runSecs, Behinds.onTheWatch(rows).totalSecs)
        assertEquals(s.laps, Behinds.laps(rows).count)
        assertEquals(s.timers, Behinds.timers(rows).count)
        assertEquals(listOf("Email", "Stopwatch", "Reading"), Behinds.runs(rows).rows.map { it.label })   // newest first
    }

    @Test fun `a tag's bar opens the runs counted to it, and they add up to the bar`() {
        for ((tag, secs) in s.perTag) assertEquals("tag '$tag'", secs, Behinds.tag(rows, tag).totalSecs)
        assertEquals(listOf("Stopwatch"), Behinds.tag(rows, "").rows.map { it.label })
        assertEquals("Untagged", Behinds.tag(rows, "").title)
    }

    @Test fun `a square of the week opens the runs started in that hour`() {
        assertEquals(setOf("Reading", "Stopwatch"), Behinds.hour(rows, 0, 9).rows.map { it.label }.toSet())
        assertEquals(listOf("Email"), Behinds.hour(rows, 1, 20).rows.map { it.label })
        assertEquals(0, Behinds.hour(rows, 3, 3).count)
        assertEquals("Mondays, 9:00 to 10:00", Behinds.hour(rows, 0, 9).title)
        assertEquals("Sundays, 23:00 to 0:00", Behinds.hour(rows, 6, 23).title)
        // every run falls in exactly one square
        assertEquals(s.runs, (0..6).sumOf { d -> (0..23).sumOf { hr -> Behinds.hour(rows, d, hr).count } })
    }

    @Test fun `laps of a run are the run and the laps inside it`() {
        val b = Behinds.lapsOf(rows, mon + 9 * h)
        assertEquals(listOf(ClockUse.RUN, ClockUse.LAP), b.rows.map { it.kind })
        assertEquals("Laps of Reading", b.title)
        assertEquals(0, Behinds.lapsOf(rows, 1L).count)
    }

    // 2026-12-08, second pass: two stopwatches going at once; a lap is one run's, never both's
    @Test fun `a lap taken while two stopwatches run is counted to its own run only`() {
        val two = listOf(
            run(mon + 9 * h, 3600, "", "Reading"),
            run(mon + 9 * h + 10 * 60_000, 600, "", "Tea"),
            UseRows.Row(ClockUse.LAP, "", mon + 9 * h, mon + 9 * h + 15 * 60_000, 0, null, 900, "Reading · lap 1"),
            UseRows.Row(ClockUse.LAP, "", mon + 9 * h + 10 * 60_000, mon + 9 * h + 16 * 60_000, 0, null, 360, "Tea · lap 1"),
            UseRows.Row(ClockUse.LAP, "", mon + 9 * h + 15 * 60_000, mon + 9 * h + 40 * 60_000, 0, null, 1500, "Reading · lap 2"),
        )
        val sum = ClockUse.summary(two)
        assertEquals(listOf(mon + 9 * h to 2, mon + 9 * h + 10 * 60_000 to 1), sum.lapsPerRun)
        assertEquals(sum.laps, sum.lapsPerRun.sumOf { it.second })
        assertEquals(listOf("Reading", "Reading · lap 1", "Reading · lap 2"), Behinds.lapsOf(two, mon + 9 * h).rows.map { it.label })
        assertEquals(listOf("Tea", "Tea · lap 1"), Behinds.lapsOf(two, mon + 9 * h + 10 * 60_000).rows.map { it.label })
    }

    @Test fun `the own alarm figures and weeks`() {
        assertEquals(s.answered, Behinds.ownAnswered(rows).count)
        assertEquals(s.missed, Behinds.ownMissed(rows).count)
        assertEquals(s.snoozes, Behinds.ownSnoozes(rows).count)
        assertEquals(null, Behinds.ownAnswered(rows).totalSecs)     // an average, not a sum: no "in all"
        for ((week, t) in s.alarmWeeks) assertEquals("week $week", t.first + t.second + t.third, Behinds.ownWeek(rows, week).count)
        assertTrue(s.alarmWeeks.size == 2)
    }

    @Test fun `eumeter's rings by outcome`() {
        val a = listOf(
            FamilyClock.Answer("a", "Up", 1000, "off", 9, 2), FamilyClock.Answer("a", "Up", 3000, "missed", null, 0),
            FamilyClock.Answer("b", "Pills", 2000, "off", 4, 0), FamilyClock.Answer("b", "Pills", 4000, "did-not-ring", null, 0),
        )
        assertEquals(listOf(3000L, 2000L, 1000L), Behinds.eumeter(a, "rings").answers.map { it.at })
        assertEquals(2, Behinds.eumeter(a, "answered").count)
        assertEquals(1, Behinds.eumeter(a, "missed").count)
        assertEquals(listOf("Up"), Behinds.eumeter(a, "snoozes").answers.map { it.name })
    }
}
