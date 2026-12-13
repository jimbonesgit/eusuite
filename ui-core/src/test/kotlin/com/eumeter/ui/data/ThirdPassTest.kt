package com.eumeter.ui.data

import com.eumeter.ui.model.PanelEntry
import com.eumeter.ui.time.intervalHint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

/** The third pass (2026-12-13): what the first two found and left. */
class ThirdPassTest {
    @Test fun `one measured length keeps its seconds past the hour`() {
        assertEquals("1h 2m 3s", formatExactSecs(3723))
        assertEquals("1h 2m", formatExactSecs(3720))          // nought seconds are not written
        assertEquals("2m 5s", formatExactSecs(125))
        assertEquals("7s", formatExactSecs(7))
        assertEquals("1h 2m", formatDurationSecs(3723))        // a sum or an average stays round
        assertEquals("1h 2m 3s", formatEntryValue(3723.0, duration = true))
        assertEquals(formatMetricValue(72.45, false), formatEntryValue(72.45, duration = false))
    }

    @Test fun `a report takes an entry by the clock where it was made`() {
        val zone = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
            val day = 86_400_000L
            val start = 20_000L * day
            val span = start..(start + day - 1)
            val lateEve = start - 30 * 60_000L                  // 23:30 the evening before, on this device's clock
            assertFalse(inReportSpan(lateEve, 0, span))         // made here: yesterday
            assertTrue(inReportSpan(lateEve, 60, span))         // made an hour ahead: 00:30 of the day itself there
            assertFalse(inReportSpan(lateEve, null, span))      // no recorded clock: the instant
            assertTrue(inReportSpan(start + 3 * 3_600_000L, 0, span))
            assertFalse(inReportSpan(start + 30 * 60_000L, -60, span))   // made an hour behind: still the evening before there
        } finally { TimeZone.setDefault(zone) }
    }

    @Test fun `an older report whose figure is the instant reading is shown as written`() {
        val zone = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
            val day = 86_400_000L
            val start = 20_000L * day
            val span = start..(start + day - 1)
            val m = ReportMetric(1, "Water", null, "INTEGER", "00:00", holds = false)
            fun e(id: Long, ts: Long, off: Int?, v: Long) = PanelEntry(id = id, metricId = 1, timestamp = ts, valueInt = v, tzOffsetMin = off)
            val home = e(1, start + 3_600_000L, 0, 2)
            val abroad = e(2, start + day - 1_800_000L, 120, 5)   // 23:30 here, 01:30 next day on its own clock
            // by the clock: the entry abroad belongs to the next day
            val now = reportBehind(ReportSection(heading = "Water", figureLine = 0, figure = "Total: 2", listed = 1), m, listOf(home, abroad), span, "that day")
            assertEquals(1, now.groups.sumOf { it.rows.size })
            // a report written by instant said 7: read as it was written, and said so
            val old = reportBehind(ReportSection(heading = "Water", figureLine = 0, figure = "Total: 7", listed = 2), m, listOf(home, abroad), span, "that day")
            assertEquals(2, old.groups.sumOf { it.rows.size })
            assertTrue(old.how.contains("before 2026-12-13"))
            assertFalse(now.how.contains("before 2026-12-13"))
        } finally { TimeZone.setDefault(zone) }
    }

    @Test fun `the interval hint tells the truth for a step that does not fit the day`() {
        assertTrue(intervalHint("2", "hours", "rings").startsWith("Repeats through the day from midnight"))
        assertTrue(intervalHint("30", "minutes", "rings").startsWith("Repeats through the day from midnight"))
        val seven = intervalHint("7", "hours", "rings")
        assertTrue(seven, seven.startsWith("Does not fit a day evenly") && Regex("Next: \\d\\d:\\d\\d\\.").containsMatchIn(seven))
        assertTrue(intervalHint("50", "minutes", "rings").startsWith("Does not fit"))
    }
}
