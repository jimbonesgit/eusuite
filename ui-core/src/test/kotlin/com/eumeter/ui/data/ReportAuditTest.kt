package com.eumeter.ui.data

import com.eumeter.ui.model.PanelEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/**
 * The second pass over "how figures are worked out" (2026-12-08): the data
 * pages' period figures, their shares, the period reports and the session
 * line. Each case is one rule that changed. Invented entries only.
 */
class ReportAuditTest {
    private val hour = 3_600_000L
    private val day = 24 * hour
    private var nextId = 1L

    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int = 0) =
        Calendar.getInstance().apply { clear(); set(y, m, d, h, min, 0) }.timeInMillis

    private fun entry(ts: Long, num: Double? = null, bool: Boolean? = null, int: Long? = null) =
        PanelEntry(id = nextId++, metricId = 1, timestamp = ts, valueNumeric = num, valueInt = int, valueBool = bool)

    private fun ask(kind: FigureKind, input: DataBehindInput) = dataBehind(DataFigure(kind), input)

    // ── The period now running ──────────────────────────────────────────────

    private val now = at(2026, Calendar.JANUARY, 7, 9)
    private fun days(today: Double) = listOf(
        entry(at(2026, Calendar.JANUARY, 5, 12), 4.0), entry(at(2026, Calendar.JANUARY, 6, 12), 6.0), entry(at(2026, Calendar.JANUARY, 7, 8), today),
    )
    private fun byDay(entries: List<PanelEntry>, goal: GoalInfo?, view: DataView = DataView.NUMERIC_BUCKETS) =
        DataBehindInput(view, entries, grouping = DataGrouping.DAY, agg = DataAgg.SUM, goal = goal, now = now)
    private fun figures(input: DataBehindInput) =
        periodFigures(input.view, buildBuckets(input.entries, DataGrouping.DAY, now = input.now), input.agg, input.goal, false)

    @Test fun `today so far is not yet a day that missed the goal, nor one of the days the average is over`() {
        val reach = GoalInfo("≥ 3", threshold = 3.0, over = true)
        val input = byDay(days(today = 1.0), reach)
        val ps = figures(input)
        assertEquals(listOf(4.0, 6.0, 1.0), ps.map { it.value })
        assertEquals(listOf("met goal", "met goal", "not met yet"), ps.map { it.mark })
        // the average is over the two finished days; "met goal" is 2 of 2, not 2 of 3
        assertEquals(listOf(4.0, 6.0), averagedPeriods(input.view, ps).map { it.value })
        assertEquals(2, judgedPeriods(input.view, ps, input.agg, reach).size)
        val per = ask(FigureKind.BUCKET_PER_PERIOD, input)
        assertEquals(5.0, per.figure!!, 1e-9)
        assertEquals("the rows behind are the periods averaged", 5.0, per.groups.map { it.value!! }.average(), 1e-9)
        val met = ask(FigureKind.BUCKET_MET, input)
        assertEquals("2 of 2 periods", met.tally)
        assertEquals(2, met.groups.size)
        assertTrue(met.how.contains("not counted yet"))
        assertTrue(runningPeriodNote(input.view, ps, input.agg, reach) != null)

        // once today has reached the goal it cannot un-reach it: it is counted
        val reached = byDay(days(today = 3.0), reach)
        assertEquals("3 of 3 periods", ask(FigureKind.BUCKET_MET, reached).tally)
        // ... and still no part of the per-day average, being unfinished
        assertEquals(5.0, ask(FigureKind.BUCKET_PER_PERIOD, reached).figure!!, 1e-9)
    }

    @Test fun `a goal to stay under is not met by a day that has only begun, and is missed the moment it is passed`() {
        val under = GoalInfo("≤ 5", threshold = 5.0, over = false)
        val early = byDay(days(today = 1.0), under)
        assertEquals(listOf("met goal", "not met", "met so far"), figures(early).map { it.mark })
        assertEquals("the 4 met it, the 6 did not, today is not in yet", "1 of 2 periods", ask(FigureKind.BUCKET_MET, early).tally)
        val passed = byDay(days(today = 7.0), under)
        assertEquals(listOf("met goal", "not met", "not met"), figures(passed).map { it.mark })
        assertEquals("1 of 3 periods", ask(FigureKind.BUCKET_MET, passed).tally)
    }

    @Test fun `a single period, still running, is the average there is`() {
        val only = DataBehindInput(DataView.NUMERIC_BUCKETS, listOf(entry(at(2026, Calendar.JANUARY, 7, 8), 2.0)),
            grouping = DataGrouping.DAY, agg = DataAgg.SUM, now = now)
        assertEquals(2.0, ask(FigureKind.BUCKET_PER_PERIOD, only).figure!!, 1e-9)
    }

    @Test fun `a yes-no of events - today without a yes yet is not a day without one`() {
        fun input(todayYes: Boolean) = byDay(listOf(
            entry(at(2026, Calendar.JANUARY, 5, 12), bool = true), entry(at(2026, Calendar.JANUARY, 6, 12), bool = false),
            entry(at(2026, Calendar.JANUARY, 7, 8), bool = todayYes),
        ), goal = null, view = DataView.BOOLEAN_BUCKETS)
        assertEquals(listOf("has a yes", "no yes", "no yes yet"), figures(input(false)).map { it.mark })
        val behind = ask(FigureKind.BUCKET_MET, input(false))
        assertEquals("1 of 2 periods", behind.tally)
        assertEquals(1.0, behind.figure!!, 0.0)
        // a yes today is a yes whatever the rest of the day brings
        assertEquals("2 of 3 periods", ask(FigureKind.BUCKET_MET, input(true)).tally)
    }

    @Test fun `a value that holds is still read over what stood so far in the running period`() {
        val input = DataBehindInput(DataView.BOOLEAN_STATE_BUCKETS,
            listOf(entry(at(2026, Calendar.JANUARY, 5, 12), bool = true)), grouping = DataGrouping.DAY, now = now)
        val ps = figures(input)
        assertEquals(3, ps.size)
        assertEquals(3, averagedPeriods(input.view, ps).size)
        assertEquals(3, judgedPeriods(input.view, ps, DataAgg.AVG, null).size)
    }

    // ── Shares ──────────────────────────────────────────────────────────────

    @Test fun `a share is nought only for nothing and a hundred only for everything`() {
        assertEquals("0%", shareText(0L, 10L))
        assertEquals("100%", shareText(10L, 10L))
        assertEquals("<1%", shareText(1L, 1000L))
        assertEquals(">99%", shareText(999L, 1000L))
        assertEquals("33%", shareText(1L, 3L))
        assertEquals("0%", shareText(0L, 0L))
        // two hours of no in a year of yes: the figure and the two-hour row behind it agree
        val t0 = at(2026, Calendar.JANUARY, 5, 12)
        val state = DataBehindInput(DataView.BOOLEAN_STATE_RAW, listOf(
            entry(t0, bool = true), entry(t0 + 300 * day, bool = false), entry(t0 + 300 * day + 2 * hour, bool = true),
        ), now = t0 + 365 * day)
        val no = ask(FigureKind.STATE_TIME_NO, state)
        assertEquals(2 * hour, no.rows.single().heldMs)
        assertTrue(no.tally, no.tally.endsWith("<1%"))
        assertTrue(ask(FigureKind.STATE_TIME_YES, state).tally.endsWith(">99%"))
    }

    @Test fun `a value entered this instant averages to itself, not to nought`() {
        assertEquals(72.0, timeWeightedAverage(listOf(72.0 to 0L))!!, 0.0)
        assertEquals(75.0, timeWeightedAverage(listOf(70.0 to 0L, 80.0 to 0L))!!, 0.0)
        assertEquals(79.0, timeWeightedAverage(listOf(80.0 to 9L, 70.0 to 1L))!!, 1e-9)
        val t = at(2026, Calendar.JANUARY, 5, 12)
        val one = DataBehindInput(DataView.NUMERIC_RAW, listOf(entry(t, 72.0)), now = t)
        assertEquals(72.0, ask(FigureKind.NUM_AVG_OVER_TIME, one).figure!!, 0.0)
    }

    // ── A held value on a metric that resets ────────────────────────────────

    @Test fun `the sentence behind a held view says that a reset leaves periods with no value`() {
        val fixed = MetricPeriodInfo("fixed", "06:00", null)
        val input = DataBehindInput(DataView.BOOLEAN_STATE_BUCKETS, listOf(entry(at(2026, Calendar.JANUARY, 5, 8), bool = true)),
            grouping = DataGrouping.PERIOD, period = fixed, now = at(2026, Calendar.JANUARY, 8, 8))
        val periods = ask(FigureKind.BUCKET_PERIODS, input)
        // four periods went by; the answer stood in one, and the page no longer says the others kept it
        assertEquals(1, periods.groups.size)
        assertTrue(periods.how, periods.how.contains("has no value"))
        assertTrue(!periods.how.contains("is not empty"))
        // with no reset the old sentence stands, and every period has the answer
        val free = ask(FigureKind.BUCKET_PERIODS, input.copy(grouping = DataGrouping.DAY, period = MetricPeriodInfo("none", null, null)))
        assertEquals(4, free.groups.size)
        assertTrue(free.how.contains("is not empty"))
    }

    // ── Period reports ──────────────────────────────────────────────────────

    @Test fun `a report adds lengths of time up and writes them as time`() {
        val reading = ReportMetric(7, "reading", null, "DURATION", "04:00")
        val start = at(2026, Calendar.JANUARY, 5, 4)
        val span = start..(start + day - 1)
        val rows = listOf(entry(start + hour, int = 754), entry(start + 3 * hour, int = 1800))
        assertEquals("Total: 42m 34s", reportFigureText(reading, rows, span.last))
        // a report written before the rule said "2 entries": the page says why, and what the same entries come to
        val b = reportBehind(ReportSection("reading", 3, "2 entries", 2), reading, rows, span, "the period")
        assertEquals("2 entries · Total: 42m 34s", b.tally)
        assertEquals(2554.0, b.figure!!, 0.0)
        assertEquals(listOf("30m 0s", "12m 34s"), b.rows.map { it.extra })
        assertTrue(b.how, b.how.contains("counted as an entry") && !b.how.contains("added, changed or removed"))
        // one written by the rule of today is not said to have moved
        val same = reportBehind(ReportSection("reading", 3, "Total: 42m 34s", 2), reading, rows, span, "the period")
        assertTrue(!same.how.contains("The report says"))
        // a held number whose newest entry carries no number is read at the last one that does
        val weight = ReportMetric(4, "weight", "kg", "NUMERIC", "04:00", holds = true)
        val w = reportBehind(ReportSection("weight (kg)", 3, "Last: 72.4 kg", 2), weight,
            listOf(entry(start + hour, 72.4), entry(start + 2 * hour)), span, "the period")
        assertEquals(72.4, w.figure!!, 0.0)
    }

    // ── The session line ────────────────────────────────────────────────────

    @Test fun `under a minute of screen is said in seconds, not as 0m`() {
        assertEquals(listOf("screen on 40s"), sessionDuringFigures(SessionUse.Summary(40_000, 0, emptyList(), null)).map { it.first })
        assertEquals("1s", sessionDuringDur(300))
        assertEquals("20m", sessionDuringDur(20 * 60_000L))
        assertEquals("1h 05m", sessionDuringDur(65 * 60_000L))
        assertEquals("0m", sessionDuringDur(0))
    }
}
