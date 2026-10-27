package com.eumeter.ui.time

import com.eumeter.ui.util.AlarmEditItem
import com.eumeter.ui.util.alarmsToJson
import com.eumeter.ui.util.parseAlarmEditItems
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/** The seeded random alarm (Jim, 2026-10-09): algorithmic, so two devices
 *  that never meet draw the same moment from the same seed. */
class AlarmRandomTest {

    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int): Long = Calendar.getInstance().apply {
        clear(); set(y, mo - 1, d, h, mi, 0)
    }.timeInMillis

    @Test
    fun `the draw is deterministic, inside the window, and moves with its period`() {
        val a = randomDrawMinute("bears", "2026-10-09", 8 * 60, 20 * 60)
        val b = randomDrawMinute("bears", "2026-10-09", 8 * 60, 20 * 60)
        assertEquals(a, b)
        assertTrue(a in 8 * 60..20 * 60)
        // Another day, another seed: different draws (with overwhelming odds on a 721-minute window).
        assertNotEquals(a, randomDrawMinute("bears", "2026-10-10", 8 * 60, 20 * 60))
        assertNotEquals(a, randomDrawMinute("wolves", "2026-10-09", 8 * 60, 20 * 60))
        // A swapped window is the same window; a one-minute window is that minute.
        assertEquals(a, randomDrawMinute("bears", "2026-10-09", 20 * 60, 8 * 60))
        assertEquals(9 * 60, randomDrawMinute("x", "k", 9 * 60, 9 * 60))
    }

    @Test
    fun `period keys follow day, ISO week and month`() {
        val fri = Calendar.getInstance().apply { clear(); set(2026, Calendar.OCTOBER, 9) }
        val mon = Calendar.getInstance().apply { clear(); set(2026, Calendar.OCTOBER, 5) }
        val sun = Calendar.getInstance().apply { clear(); set(2026, Calendar.OCTOBER, 11) }
        assertEquals("2026-10-09", randomPeriodKey(fri, "day"))
        assertEquals("W2026-10-05", randomPeriodKey(fri, "week"))
        assertEquals("W2026-10-05", randomPeriodKey(mon, "week"))
        assertEquals("W2026-10-05", randomPeriodKey(sun, "week"))
        assertEquals("2026-10", randomPeriodKey(fri, "month"))
    }

    /** THE PERSON'S OWN DAY. With a 04:00 day change, 02:00 on 1 October is
     *  still 30 September's day; the day's name — and so the draw — is the
     *  same for a midnight person and a 04:00 person, and each rings inside
     *  their own Oct 1. */
    @Test
    fun `the draw is keyed on the person's day, and lands inside it`() {
        val two = Calendar.getInstance().apply { clear(); set(2026, Calendar.OCTOBER, 1, 2, 0) }
        val noon = Calendar.getInstance().apply { clear(); set(2026, Calendar.OCTOBER, 1, 12, 0) }
        assertEquals("2026-09-30", randomPeriodKey(dayLabelOf(two, 4 * 60), "day"))
        assertEquals("2026-10-01", randomPeriodKey(dayLabelOf(noon, 4 * 60), "day"))
        assertEquals("2026-10-01", randomPeriodKey(dayLabelOf(two, 0), "day"))
        // Same seed and window, same "Oct 1" draw whatever the day change.
        val spec = AlarmSpec.Random(8 * 60, 20 * 60, "s", "day")
        val m = randomDrawMinute("s", "2026-10-01", 8 * 60, 20 * 60)
        assertEquals(at(2026, 10, 1, m / 60, m % 60), nextRandomAt(spec, noon.timeInMillis - 3_600_000L * 5, 0))
        assertEquals(at(2026, 10, 1, m / 60, m % 60), nextRandomAt(spec, noon.timeInMillis - 3_600_000L * 5, 4 * 60))
        // A window in the small hours: the 04:00 person's "Sept 30" draw
        // at 01:xx falls on the calendar 1st — still inside their Sept 30.
        val small = AlarmSpec.Random(0, 3 * 60, "s", "day")
        val m30 = randomDrawMinute("s", "2026-09-30", 0, 3 * 60)
        val expected = if (m30 > 60) at(2026, 10, 1, m30 / 60, m30 % 60) else {
            val m1 = randomDrawMinute("s", "2026-10-01", 0, 3 * 60)
            at(2026, 10, 2, m1 / 60, m1 % 60)
        }
        val oneAm = at(2026, 10, 1, 1, 0)
        assertEquals(expected, nextRandomAt(small, oneAm, 4 * 60))
        // DayStart is what nextAt reads.
        val was = DayStart.minuteOfDay
        try {
            DayStart.set("04:00"); assertEquals(expected, small.nextAt(oneAm))
            DayStart.set("00:00")
            val m1 = randomDrawMinute("s", "2026-10-01", 0, 3 * 60)
            assertEquals(if (m1 > 60) at(2026, 10, 1, m1 / 60, m1 % 60) else null, small.nextAt(oneAm)?.takeIf { it < at(2026, 10, 2, 0, 0) })
        } finally { DayStart.minuteOfDay = was }
    }

    @Test
    fun `nextAt is today's draw while ahead, tomorrow's once passed`() {
        DayStart.set("00:00")
        val spec = AlarmSpec.Random(8 * 60, 20 * 60, "bears", "day")
        val todayMinute = randomDrawMinute("bears", "2026-10-09", 8 * 60, 20 * 60)
        val justBefore = at(2026, 10, 9, todayMinute / 60, todayMinute % 60) - 60_000
        assertEquals(at(2026, 10, 9, todayMinute / 60, todayMinute % 60), spec.nextAt(justBefore))
        val tomorrowMinute = randomDrawMinute("bears", "2026-10-10", 8 * 60, 20 * 60)
        assertEquals(
            at(2026, 10, 10, tomorrowMinute / 60, tomorrowMinute % 60),
            spec.nextAt(at(2026, 10, 9, todayMinute / 60, todayMinute % 60)),
        )
        // Weekly: every day that week rings at the one drawn minute.
        val weekly = AlarmSpec.Random(8 * 60, 20 * 60, "bears", "week")
        val wk = randomDrawMinute("bears", "W2026-10-05", 8 * 60, 20 * 60)
        assertEquals(at(2026, 10, 9, wk / 60, wk % 60), weekly.nextAt(at(2026, 10, 9, 0, 0)))
        assertEquals(at(2026, 10, 10, wk / 60, wk % 60), weekly.nextAt(at(2026, 10, 10, 0, 0)))
    }

    @Test
    fun `round trip through the form and the config, and the dial stays away`() {
        val item = AlarmEditItem(type = "random", randomFrom = "07:30", randomTo = "09:00", randomSeed = "bears", randomEach = "week")
        val cfg = JSONObject().put("alarms", alarmsToJson(listOf(item))).toString()
        assertEquals(listOf(AlarmSpec.Random(450, 540, "bears", "week")), parseAlarmSpecs(cfg))
        assertEquals(listOf(item), parseAlarmEditItems(cfg))
        assertEquals("Random 07:30–09:00, new each week", scheduleSummary(item))
        assertEquals("Random", repeatLabel(item))
        assertNull(alarmFirstTime(cfg))
        assertNull(configWithAlarmTime(cfg, "06:00"))
        // A reminder on a random draw parses the same way.
        val rem = """{"reminders":[{"text":"stretch","random":{"from":"08:00","to":"20:00","seed":"s","each":"day"}}]}"""
        assertEquals(AlarmSpec.Random(480, 1200, "s", "day"), parseReminders(rem).single().spec)
    }
}
