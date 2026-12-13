package com.eumeter.ui.data

import com.eumeter.ui.model.PanelEntry
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.panel.compoundFrontValueStr
import com.eumeter.ui.panel.faceLitOf
import com.eumeter.ui.panel.formatWaitShort
import com.eumeter.ui.panel.ringDayWord
import com.eumeter.ui.panel.typedDurationSecs
import com.eumeter.ui.time.alarmSetNotice
import com.eumeter.ui.time.parseTimerLength
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/**
 * The faults the second pass (2026-12-08) found on the tile faces and the
 * phone's widgets, each held by one case.
 */
class TileFaceAuditTest {
    private fun <T> inZone(id: String, block: () -> T): T {
        val was = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone(id))
        try { return block() } finally { TimeZone.setDefault(was) }
    }

    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int = 0, s: Int = 0) =
        Calendar.getInstance().apply { clear(); set(y, m, d, h, min, s) }.timeInMillis

    @Test fun `a typed duration is the nearest second, not cut off`() {
        // 4.1 * 60 is 245.99999999999997 as a double: it was logged as 245 s (04:05)
        assertEquals(246L, typedDurationSecs("4.1", "min"))
        assertEquals(123L, typedDurationSecs("2.05", "min"))
        assertEquals(150L, typedDurationSecs("2,5", "min"))
        assertEquals(5_400L, typedDurationSecs("1.5", "hr"))
        assertEquals(45L, typedDurationSecs("45", "sec"))
        assertNull(typedDurationSecs("0", "min"))
        assertNull(typedDurationSecs("soon", "min"))
    }

    @Test fun `a typed timer length is the nearest second, not cut off`() {
        assertEquals(246L, parseTimerLength("4.1"))
        assertEquals(246L, parseTimerLength("4.1m"))
        assertEquals(492L, parseTimerLength("8.2 min"))
        // what was right stays right
        assertEquals(150L, parseTimerLength("2.5"))
        assertEquals(5_400L, parseTimerLength("1h 30m"))
    }

    @Test fun `the wait until a reminder agrees with the clock`() {
        val h = 3_600_000L; val m = 60_000L
        // at 23:28:30 the clock reads 23:28 and 07:00 is 7h 32m on from it; cut off, the wait read 7h 31m
        assertEquals("7h 32m", formatWaitShort(7 * h + 31 * m + 30_000L))
        assertEquals("5m", formatWaitShort(5 * m))
        assertEquals("1m", formatWaitShort(m))
        assertEquals("under a minute", formatWaitShort(30_000L))
        assertEquals("1d 0h", formatWaitShort(24 * h))
    }

    @Test fun `the wait in an alarm's set notice agrees with the clock`() = inZone("UTC") {
        val now = at(2026, Calendar.JANUARY, 5, 23, 28, 30)
        val notice = alarmSetNotice("""{"alarms":[{"anchor":"07:00","once":true}]}""", now)!!
        assertTrue(notice, notice.endsWith("07:00 · in 7 h 32 min"))
        // on the minute nothing is added
        assertEquals("Rings at 07:32 · in 1 h 32 min",
            alarmSetNotice("""{"alarms":[{"anchor":"07:32","once":true}]}""", at(2026, Calendar.JANUARY, 5, 6)))
    }

    @Test fun `a ring a week or more away is named by its date, not a weekday`() = inZone("UTC") {
        val now = at(2026, Calendar.JANUARY, 5, 8) // a Monday
        assertNull(ringDayWord(at(2026, Calendar.JANUARY, 5, 23, 59), now))
        assertEquals("Tue", ringDayWord(at(2026, Calendar.JANUARY, 6, 7, 30), now))
        assertEquals("Sun", ringDayWord(at(2026, Calendar.JANUARY, 11, 7, 30), now))
        // the same weekday a week on, and three weeks on, would both have read "Mon"
        assertEquals("12 Jan", ringDayWord(at(2026, Calendar.JANUARY, 12, 7, 30), now))
        assertEquals("26 Jan", ringDayWord(at(2026, Calendar.JANUARY, 26, 7, 30), now))
        // the calendar's days, not 7 times 24 hours: late at night, the sixth day after is still a weekday
        val late = at(2026, Calendar.JANUARY, 5, 23, 55)
        assertEquals("Sun", ringDayWord(at(2026, Calendar.JANUARY, 11, 0, 5), late))
        assertEquals("12 Jan", ringDayWord(at(2026, Calendar.JANUARY, 12, 0, 5), late))
    }

    @Test fun `a duration's row on a compound face is a length, and what its own tile leads with`() {
        val last = PanelEntry(id = 1, metricId = 1, timestamp = 0, valueInt = 3_725)
        // it printed "3725"
        assertEquals("1:02:05", compoundFrontValueStr(last, PanelInputType.DURATION, null))
        assertEquals("1:02:05", compoundFrontValueStr(last, PanelInputType.DURATION, 0.0))
        // the period's total when there is one, as on its own tile
        assertEquals("1:30:00", compoundFrontValueStr(last, PanelInputType.DURATION, 5_400.0))
        assertNull(compoundFrontValueStr(null, PanelInputType.DURATION, null))
        // a timer's last run
        assertEquals("5:00", compoundFrontValueStr(PanelEntry(id = 2, metricId = 2, timestamp = 0, valueInt = 300, valueText = "finished"), PanelInputType.TIMER))
        // every other kind as before
        assertEquals("7", compoundFrontValueStr(PanelEntry(id = 3, metricId = 3, timestamp = 0, valueInt = 7), PanelInputType.INTEGER))
        assertEquals("walked", compoundFrontValueStr(PanelEntry(id = 4, metricId = 4, timestamp = 0, valueText = "walked"), PanelInputType.STRING))
    }

    @Test fun `the kinds whose colour is not the goal's are lit by their own tile's rule`() {
        // an alarm: armed or not, whatever was logged
        assertEquals(1f, faceLitOf("ALARM", """{"alarms":[{"anchor":"07:30"}]}""", null))
        assertEquals(0f, faceLitOf("ALARM", """{"alarmsOn":false,"alarms":[{"anchor":"07:30"}]}""", null, goalLevel = 1f))
        // a reminder: while one of its reminders is armed
        assertEquals(1f, faceLitOf("REMINDER", """{"reminders":[{"text":"a","anchor":"18:00","armed":false},{"text":"b","anchor":"19:00","armed":true}]}""", null))
        assertEquals(0f, faceLitOf("REMINDER", """{"reminders":[{"text":"a","anchor":"18:00","armed":false}]}""", null))
        assertEquals(0f, faceLitOf("REMINDER", "{}", null))
        // a timer at rest
        assertEquals(0f, faceLitOf("TIMER", "{}", null))
        assertEquals(1f, faceLitOf("TIMER", "{}", null, running = true))
        // a to-do list: by its ticks; with none, by its goal, else unlit
        assertEquals(0.5f, faceLitOf("TODO", "{}", "- [x] a\n- [ ] b"))
        assertEquals(0f, faceLitOf("TODO", """{"noteColourMode":"checkDone"}""", "- [x] a\n- [ ] b"))
        assertEquals(1f, faceLitOf("TODO", """{"noteColourMode":"checkDone"}""", "- [x] a\n- [x] b"))
        assertEquals(0f, faceLitOf("TODO", "{}", null))
        assertEquals(0.4f, faceLitOf("TODO", "{}", "", goalLevel = 0.4f))
        // a note: while it has words, or as its person pinned it
        assertEquals(1f, faceLitOf("NOTE", "{}", "words"))
        assertEquals(0f, faceLitOf("NOTE", "{}", null))
        assertEquals(0f, faceLitOf("NOTE", """{"noteColourMode":"unlit"}""", "words"))
        assertEquals(0.5f, faceLitOf("NOTE", """{"noteColourMode":"length","noteLengthFull":10}""", "## page\nabcde"))
        // every other kind keeps the ordinary rule
        assertNull(faceLitOf("NUMERIC", "{}", null))
        assertNull(faceLitOf("BOOLEAN", "{}", null, goalLevel = 0.3f))
    }
}
