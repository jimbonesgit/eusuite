package com.eumeter.ui.data

import com.eumeter.ui.model.PanelEntry
import com.eumeter.ui.model.PanelInputType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/**
 * Bucketing a metric's history.
 *
 * The load-bearing claim is that "by period" uses the SAME anchor function the
 * reset engine uses, so a data view and a reset boundary can never disagree
 * about where a period starts — a chart that splits a day differently from the
 * metric itself would quietly misreport every total.
 */
class MetricDataTest {

    private val day = 86_400_000L
    private val hour = 3_600_000L

    /** A fixed instant with a known local calendar, so day maths is checkable. */
    private fun at(year: Int, month: Int, dayOfMonth: Int, hour: Int = 12, minute: Int = 0): Long =
        Calendar.getInstance().apply {
            timeZone = TimeZone.getDefault()
            clear()
            set(year, month, dayOfMonth, hour, minute, 0)
        }.timeInMillis

    private fun entry(ts: Long, value: Double? = null, bool: Boolean? = null, tzOffset: Int? = null) =
        PanelEntry(metricId = 1, timestamp = ts, valueNumeric = value, valueBool = bool,
            tzOffsetMin = tzOffset)

    /** The periods up to the newest entry's own: what these tests about FILING read. The run on to now has its own tests below. */
    private fun bucketsTo(
        entries: List<PanelEntry>, grouping: DataGrouping, weekStartDay: Int = Calendar.MONDAY,
        period: MetricPeriodInfo = MetricPeriodInfo("none", null, null),
    ) = buildBuckets(entries, grouping, 0L, weekStartDay, period, now = entries.maxOf { it.timestamp })

    // ── Grouping ────────────────────────────────────────────────────────────

    @Test fun `raw grouping buckets nothing — each entry stands alone`() {
        val entries = listOf(entry(at(2026, 0, 5), 1.0), entry(at(2026, 0, 6), 2.0))
        assertTrue(bucketsTo(entries, DataGrouping.RAW).isEmpty())
    }

    @Test fun `entries on the same day land in one bucket`() {
        val entries = listOf(
            entry(at(2026, 0, 5, hour = 9), 1.0),
            entry(at(2026, 0, 5, hour = 21), 2.0),
        )
        val buckets = bucketsTo(entries, DataGrouping.DAY)
        assertEquals(1, buckets.size)
        assertEquals(2, buckets.single().count)
        assertEquals(listOf(1.0, 2.0), buckets.single().values)
    }

    @Test fun `entries on different days land in different buckets, in order`() {
        val entries = listOf(
            entry(at(2026, 0, 7), 3.0),
            entry(at(2026, 0, 5), 1.0),
            entry(at(2026, 0, 6), 2.0),
        )
        val buckets = bucketsTo(entries, DataGrouping.DAY)
        assertEquals(3, buckets.size)
        assertEquals("buckets come back oldest first",
            listOf(1.0, 2.0, 3.0), buckets.map { it.values.single() })
    }

    @Test fun `a month grouping collects a whole month`() {
        val entries = listOf(
            entry(at(2026, 0, 1), 1.0),
            entry(at(2026, 0, 20), 2.0),
            entry(at(2026, 1, 3), 3.0),
        )
        val buckets = bucketsTo(entries, DataGrouping.MONTH)
        assertEquals(2, buckets.size)
        assertEquals(listOf(2, 1), buckets.map { it.count })
    }

    @Test fun `a week grouping starts on the configured day`() {
        // Mon 5 Jan 2026 through Sun 11 Jan is one week; Mon 12 starts another.
        val entries = listOf(
            entry(at(2026, 0, 5), 1.0),
            entry(at(2026, 0, 11), 2.0),
            entry(at(2026, 0, 12), 3.0),
        )
        val buckets = bucketsTo(entries, DataGrouping.WEEK, weekStartDay = Calendar.MONDAY)
        assertEquals(2, buckets.size)
        assertEquals(2, buckets.first().count)
        assertEquals(1, buckets.last().count)
    }

    // ── Periods: the claim that matters ─────────────────────────────────────

    @Test fun `by-period uses the metric's own anchor, not the calendar day`() {
        // A day that begins at 06:00. An entry at 02:00 belongs to the
        // PREVIOUS period, even though the calendar calls it a new day.
        val period = MetricPeriodInfo("fixed", "06:00", null)
        val entries = listOf(
            entry(at(2026, 0, 5, hour = 8)),   // in the 5th's period
            entry(at(2026, 0, 6, hour = 2)),   // still the 5th's period
            entry(at(2026, 0, 6, hour = 9)),   // the 6th's period
        )
        val buckets = bucketsTo(entries, DataGrouping.PERIOD, period = period)
        assertEquals(2, buckets.size)
        assertEquals("the 2am entry belongs to the night before", 2, buckets.first().count)
        assertEquals(1, buckets.last().count)
    }

    @Test fun `a rolling window is counted back from now, by its exact width`() {
        // "The last 6 hours" is what the metric holds; its periods are that window and the ones before it.
        val period = MetricPeriodInfo("rolling", null, 6 * hour)
        val now = at(2026, 0, 5, hour = 14, minute = 30)
        val entries = listOf(
            entry(now - 13 * hour),                          // two windows back
            entry(now - 7 * hour), entry(now - 6 * hour),    // the window before this one (6 h ago exactly is outside the last 6 h)
            entry(now - 1 * hour), entry(now),               // the last 6 hours
        )
        val buckets = buildBuckets(entries, DataGrouping.PERIOD, period = period, now = now)
        assertEquals(listOf(1, 2, 2), buckets.map { it.count })
        assertEquals(now, buckets.last().endMs)
        assertEquals(6 * hour, buckets.last().endMs + 1 - buckets.last().startMs)
        buckets.zipWithNext().forEach { (a, b) -> assertEquals(6 * hour, b.startMs - a.startMs) }
        assertTrue(buckets.last().running && buckets.dropLast(1).none { it.running })
    }

    @Test fun `the middle of times of day goes round midnight`() {
        assertEquals(0, meanMinuteOfDay(listOf(23 * 60 + 50, 10)))
        assertEquals(7 * 60, meanMinuteOfDay(listOf(6 * 60 + 30, 7 * 60 + 30)))
        assertNull(meanMinuteOfDay(emptyList()))
        assertNull("opposite times have no middle", meanMinuteOfDay(listOf(6 * 60, 18 * 60)))
    }

    @Test fun `a goal is judged only where a bar is the goal's own period`() {
        val weekly = MetricPeriodInfo("fixed", "MON 06:00", null)
        val goal = GoalInfo("3 per period", countTarget = 3)
        assertNull("a weekly 3 is not judged day by day", goalJudgedIn(goal, isEvent = true, DataGrouping.DAY, weekly))
        assertEquals(goal, goalJudgedIn(goal, isEvent = true, DataGrouping.PERIOD, weekly))
        assertNull(goalJudgedIn(goal, isEvent = true, DataGrouping.PERIOD, MetricPeriodInfo("none", null, null)))
        // a value that holds is at its goal or not at every moment, whatever the bars are cut by
        val level = GoalInfo("≥ 80", threshold = 80.0)
        assertEquals(level, goalJudgedIn(level, isEvent = false, DataGrouping.DAY, weekly))
        // a yes/no target is a goal too
        assertEquals(true, goalInfoOf("""{"goalValue":true}""")!!.answer)
        assertEquals(80.0, goalInfoOf("""{"goalValue":80}""")!!.threshold!!, 0.0)
    }

    @Test fun `the period now running says so far and is not called a miss yet`() {
        val goal = GoalInfo("3 per period", countTarget = 3)
        val entries = listOf(entry(at(2026, 0, 5), bool = true), entry(at(2026, 0, 6), bool = true))
        val buckets = buildBuckets(entries, DataGrouping.DAY, now = at(2026, 0, 6, hour = 13))
        val figures = periodFigures(DataView.COUNT_BUCKETS, buckets, DataAgg.SUM, goal, false)
        assertEquals(listOf("not met", "not met yet"), figures.map { it.mark })
        assertTrue(figures.last().note.endsWith("so far") && !figures.first().note.contains("so far"))
    }

    @Test fun `a metric with no period falls back to calendar days`() {
        val none = MetricPeriodInfo("none", null, null)
        val entries = listOf(entry(at(2026, 0, 5, hour = 9)), entry(at(2026, 0, 5, hour = 22)))
        assertEquals(1, bucketsTo(entries, DataGrouping.PERIOD, period = none).size)
    }

    @Test fun `period info is read out of the metric's config`() {
        val fixed = periodInfoOf("""{"resetMode":"fixed","periodResetAnchor":"06:00"}""")
        assertEquals("fixed", fixed.resetMode)
        assertEquals("06:00", fixed.anchor)
        assertTrue(fixed.hasPeriod)

        val rolling = periodInfoOf("""{"resetMode":"rolling","periodHours":6}""")
        assertEquals(6 * hour, rolling.rollingWindowMs)

        val none = periodInfoOf("""{"resetMode":"none"}""")
        assertFalse(none.hasPeriod)
        assertNull(none.describe())
    }

    @Test fun `a malformed config yields no period rather than throwing`() {
        assertFalse(periodInfoOf("not json").hasPeriod)
        assertFalse(periodInfoOf(null).hasPeriod)
    }

    // ── Travel ──────────────────────────────────────────────────────────────

    @Test fun `an entry stays on the day it was actually experienced`() {
        // Recorded at 23:00 somewhere 9 hours ahead. Read back here it must
        // still be that day, not the day before.
        val hereOffsetMin = TimeZone.getDefault().getOffset(at(2026, 0, 5)) / 60_000
        val ts = at(2026, 0, 5, hour = 23)
        val shifted = recordedLocalShift(ts, hereOffsetMin + 540)
        assertTrue("the shift moves it forward by the offset difference", shifted > ts)
    }

    @Test fun `an entry with no recorded offset is left where it is`() {
        val ts = at(2026, 0, 5)
        assertEquals(ts, recordedLocalShift(ts, null))
    }

    // ── Aggregation ─────────────────────────────────────────────────────────

    @Test fun `each aggregation says what it means`() {
        val b = DataBucket(0, "b", listOf(2.0, 4.0, 6.0), count = 3, yesCount = 0)
        assertEquals(12.0, aggregate(b, DataAgg.SUM)!!, 0.001)
        assertEquals(4.0, aggregate(b, DataAgg.AVG)!!, 0.001)
        assertEquals(6.0, aggregate(b, DataAgg.LAST)!!, 0.001)
        assertEquals(2.0, aggregate(b, DataAgg.MIN)!!, 0.001)
        assertEquals(6.0, aggregate(b, DataAgg.MAX)!!, 0.001)
    }

    @Test fun `a bucket with nothing numeric aggregates to nothing`() {
        val b = DataBucket(0, "b", emptyList(), count = 3, yesCount = 3)
        DataAgg.entries.forEach { assertNull(aggregate(b, it)) }
    }

    @Test fun `yes-counts are tallied for boolean metrics`() {
        val entries = listOf(
            entry(at(2026, 0, 5, hour = 9), bool = true),
            entry(at(2026, 0, 5, hour = 10), bool = false),
            entry(at(2026, 0, 5, hour = 11), bool = true),
        )
        assertEquals(2, bucketsTo(entries, DataGrouping.DAY).single().yesCount)
    }

    // ── Every period exists, and a held value stands through the ones nothing was logged in ──

    @Test fun `days nothing was logged in are still days, up to now`() {
        val entries = listOf(entry(at(2026, 0, 5), 1.0), entry(at(2026, 0, 8), 2.0))
        val buckets = buildBuckets(entries, DataGrouping.DAY, now = at(2026, 0, 10, hour = 15))
        assertEquals("the 5th to the 10th", 6, buckets.size)
        assertEquals(listOf(1, 0, 0, 1, 0, 0), buckets.map { it.count })
        // each period ends where the next begins; the one now running ends now
        buckets.zipWithNext().forEach { (a, b) -> assertEquals(b.startMs, a.endMs) }
        assertEquals(at(2026, 0, 10, hour = 15), buckets.last().endMs)
    }

    @Test fun `a no left untouched for a month is a month of days at no`() {
        // James, 2026-12-07: a yes/no that holds stood at no for over a month; the days read "115/124 periods with a yes".
        val entries = listOf(
            entry(at(2026, 0, 5, hour = 12), bool = true),
            entry(at(2026, 0, 7, hour = 12), bool = false),
        )
        val now = at(2026, 1, 10, hour = 12)
        val buckets = buildBuckets(entries, DataGrouping.DAY, now = now)
        assertEquals("5 Jan to 10 Feb", 37, buckets.size)
        val figures = periodFigures(DataView.BOOLEAN_STATE_BUCKETS, buckets, DataAgg.AVG, null, false)
        assertEquals("every day has a figure", 37, figures.size)
        // 5 Jan: yes from noon. 6 Jan: yes all day. 7 Jan: yes until noon. Every day after: no.
        assertEquals(100.0, figures[0].value, 1e-9)
        assertEquals(100.0, figures[1].value, 1e-9)
        assertEquals(50.0, figures[2].value, 1e-9)
        assertTrue(figures.drop(3).all { it.value == 0.0 && it.mark == "all no" })
        assertEquals(34, figures.count { it.value == 0.0 })
        assertEquals(2, figures.count { it.value == 100.0 })
        // the day with no entry says whose answer it carries
        assertTrue(buckets[1].stood.single().carried)
        assertEquals(day, buckets[1].stood.single().ms)
        // the time the periods hold adds up to the whole time since the first entry
        assertEquals(now - at(2026, 0, 5, hour = 12), buckets.sumOf { b -> b.stood.sumOf { it.ms } })
    }

    @Test fun `a held number is read over the time it stood, in days with no entry too`() {
        val entries = listOf(entry(at(2026, 0, 5, hour = 0), 10.0), entry(at(2026, 0, 6, hour = 18), 20.0))
        val buckets = buildBuckets(entries, DataGrouping.DAY, now = at(2026, 0, 8, hour = 12))
        assertEquals(4, buckets.size)
        assertEquals(listOf(10.0, 12.5, 20.0, 20.0), buckets.map { heldAggregate(it, DataAgg.AVG)!! })
        assertEquals(listOf(10.0, 20.0, 20.0, 20.0), buckets.map { heldAggregate(it, DataAgg.LAST)!! })
        assertEquals(listOf(10.0, 10.0, 20.0, 20.0), buckets.map { heldAggregate(it, DataAgg.MIN)!! })
        assertEquals(listOf(10.0, 20.0, 20.0, 20.0), buckets.map { heldAggregate(it, DataAgg.MAX)!! })
        // as an event the same rows are amounts: nothing logged adds up to 0 and has no average
        val event = periodFigures(DataView.NUMERIC_BUCKETS, buckets, DataAgg.SUM, null, false)
        assertEquals(listOf(10.0, 20.0, 0.0, 0.0), event.map { it.value })
        assertEquals(2, periodFigures(DataView.NUMERIC_BUCKETS, buckets, DataAgg.AVG, null, false).size)
    }

    @Test fun `weeks, months and the metric's own periods run on to now as well`() {
        val one = listOf(entry(at(2026, 0, 5), 1.0))
        assertEquals(3, buildBuckets(one, DataGrouping.MONTH, now = at(2026, 2, 3)).size)
        assertEquals(3, buildBuckets(one, DataGrouping.WEEK, now = at(2026, 0, 20)).size)
        val fixed = MetricPeriodInfo("fixed", "06:00", null)
        assertEquals(3, buildBuckets(listOf(entry(at(2026, 0, 5, hour = 8))), DataGrouping.PERIOD, period = fixed, now = at(2026, 0, 7, hour = 8)).size)
        val rolling = MetricPeriodInfo("rolling", null, 6 * hour)
        val base = at(2026, 0, 5, hour = 0)
        assertEquals(4, buildBuckets(listOf(entry(base + hour)), DataGrouping.PERIOD, period = rolling, now = base + 19 * hour).size)
    }

    @Test fun `a reset clears a held value - it does not stand past it`() {
        // A yes/no that resets at 06:00: yes at 08:00 on the 5th stands to 06:00 on the 6th, then nothing stands.
        val fixed = MetricPeriodInfo("fixed", "06:00", null)
        val entries = listOf(entry(at(2026, 0, 5, hour = 8), bool = true))
        val now = at(2026, 0, 8, hour = 8)
        assertEquals(listOf(22 * hour), holds(entries.map { it.timestamp }, now, fixed))
        assertEquals(22 * hour, timeWeights(listOf(entries[0].timestamp to true), now, fixed)[true])
        val buckets = buildBuckets(entries, DataGrouping.PERIOD, period = fixed, now = now)
        assertEquals(4, buckets.size)
        assertEquals(22 * hour, buckets[0].stood.single().ms)
        assertTrue("after the reset nothing stands", buckets.drop(1).all { it.stood.isEmpty() })
        // only the period it stood in has a figure; the unset ones are not called yes or no
        assertEquals(1, periodFigures(DataView.BOOLEAN_STATE_BUCKETS, buckets, DataAgg.AVG, null, false).size)
        // with no reset it stands to now
        assertEquals(listOf(3 * day), holds(entries.map { it.timestamp }, now, MetricPeriodInfo("none", null, null)))
    }

    @Test fun `by period follows what the metric is`() {
        assertEquals(DataView.BOOLEAN_STATE_BUCKETS, dataViewFor(isAlarm = false, isNumeric = false, isBool = true, isTextual = false, grouping = DataGrouping.DAY, isEvent = false))
        assertEquals(DataView.BOOLEAN_BUCKETS, dataViewFor(isAlarm = false, isNumeric = false, isBool = true, isTextual = false, grouping = DataGrouping.DAY, isEvent = true))
    }

    // ── Summary ─────────────────────────────────────────────────────────────

    @Test fun `a summary reports the whole history`() {
        val entries = listOf(
            entry(at(2026, 0, 5), 2.0),
            entry(at(2026, 0, 6), 8.0),
            entry(at(2026, 0, 7), 5.0),
        )
        val s = summarise(entries)
        assertEquals(3, s.entryCount)
        assertEquals(15.0, s.total!!, 0.001)
        assertEquals(5.0, s.average!!, 0.001)
        assertEquals(2.0, s.min!!, 0.001)
        assertEquals(8.0, s.max!!, 0.001)
        assertEquals(at(2026, 0, 5), s.firstAt)
        assertEquals(at(2026, 0, 7), s.lastAt)
    }

    @Test fun `a summary of nothing is empty rather than zero`() {
        val s = summarise(emptyList())
        assertEquals(0, s.entryCount)
        assertNull("no entries is not the same as a total of zero", s.total)
        assertNull(s.firstAt)
    }

    // ── Formatting ──────────────────────────────────────────────────────────

    @Test fun `whole numbers do not read with a decimal tail`() {
        assertEquals("7", trimNum(7.0))
        assertEquals("7.50", trimNum(7.5))
        assertEquals("-3", trimNum(-3.0))
    }

    @Test fun `durations read as durations`() {
        assertEquals("45s", formatDurationSecs(45))
        assertEquals("1m 30s", formatDurationSecs(90))
        assertEquals("1h 1m", formatDurationSecs(3660))
        assertEquals("0s", formatDurationSecs(-5))
    }

    @Test fun `duration-family metrics are formatted as time, others as numbers`() {
        assertTrue(isDurationLike(PanelInputType.DURATION))
        assertTrue(isDurationLike(PanelInputType.ALARM))
        assertFalse(isDurationLike(PanelInputType.NUMERIC))
        assertEquals("1m 30s", formatMetricValue(90.0, duration = true))
        assertEquals("90", formatMetricValue(90.0, duration = false))
    }

    @Test fun `spans read in the largest clean unit`() {
        assertEquals("30m", formatSpan(30 * 60_000L))
        assertEquals("6h", formatSpan(6 * hour))
        assertEquals("2d", formatSpan(2 * day))
        assertEquals("90m", formatSpan(90 * 60_000L))
    }

    @Test fun `a period describes how it splits`() {
        assertEquals("periods split at 06:00",
            MetricPeriodInfo("fixed", "06:00", null).describe())
        assertEquals("rolling 6h windows",
            MetricPeriodInfo("rolling", null, 6 * hour).describe())
    }
}
