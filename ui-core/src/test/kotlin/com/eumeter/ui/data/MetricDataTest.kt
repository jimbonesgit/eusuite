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

    // ── Grouping ────────────────────────────────────────────────────────────

    @Test fun `raw grouping buckets nothing — each entry stands alone`() {
        val entries = listOf(entry(at(2026, 0, 5), 1.0), entry(at(2026, 0, 6), 2.0))
        assertTrue(buildBuckets(entries, DataGrouping.RAW).isEmpty())
    }

    @Test fun `entries on the same day land in one bucket`() {
        val entries = listOf(
            entry(at(2026, 0, 5, hour = 9), 1.0),
            entry(at(2026, 0, 5, hour = 21), 2.0),
        )
        val buckets = buildBuckets(entries, DataGrouping.DAY)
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
        val buckets = buildBuckets(entries, DataGrouping.DAY)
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
        val buckets = buildBuckets(entries, DataGrouping.MONTH)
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
        val buckets = buildBuckets(entries, DataGrouping.WEEK, weekStartDay = Calendar.MONDAY)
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
        val buckets = buildBuckets(entries, DataGrouping.PERIOD, period = period)
        assertEquals(2, buckets.size)
        assertEquals("the 2am entry belongs to the night before", 2, buckets.first().count)
        assertEquals(1, buckets.last().count)
    }

    @Test fun `a rolling window buckets by its exact width`() {
        val period = MetricPeriodInfo("rolling", null, 6 * hour)
        val base = at(2026, 0, 5, hour = 0)
        val entries = listOf(
            entry(base + 1 * hour), entry(base + 2 * hour),   // window 0
            entry(base + 7 * hour),                            // window 1
            entry(base + 13 * hour),                           // window 2
        )
        val buckets = buildBuckets(entries, DataGrouping.PERIOD, period = period)
        assertEquals(3, buckets.size)
        assertEquals(listOf(2, 1, 1), buckets.map { it.count })
    }

    @Test fun `a metric with no period falls back to calendar days`() {
        val none = MetricPeriodInfo("none", null, null)
        val entries = listOf(entry(at(2026, 0, 5, hour = 9)), entry(at(2026, 0, 5, hour = 22)))
        assertEquals(1, buildBuckets(entries, DataGrouping.PERIOD, period = none).size)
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
        assertEquals(2, buildBuckets(entries, DataGrouping.DAY).single().yesCount)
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
