package com.eumeter.ui.panel

import com.eumeter.ui.time.PendingFire
import com.eumeter.ui.time.snoozeEndsAt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** What the alarm panel's face says: snoozed or ringing, and which day. */
class AlarmPanelFaceTest {

    private fun at(dayOffset: Int, hour: Int, minute: Int): Long =
        Calendar.getInstance().apply {
            set(2026, Calendar.SEPTEMBER, 30, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_YEAR, dayOffset)
        }.timeInMillis

    @Test
    fun `a fire is snoozed only until its snooze time`() {
        val fire = PendingFire(metricId = 1, firedAt = 1_000L, timeLabel = "07:30", snoozedUntil = 5_000L)
        assertEquals(5_000L, fire.snoozeEndsAt(now = 4_999L))
        // The moment it is due it is a ring again, whether or not the engine
        // has cleared the snooze yet.
        assertNull(fire.snoozeEndsAt(now = 5_000L))
        assertNull(fire.snoozeEndsAt(now = 9_000L))
    }

    @Test
    fun `a fire that was never snoozed is ringing`() {
        val fire = PendingFire(metricId = 1, firedAt = 1_000L, timeLabel = "07:30")
        assertNull(fire.snoozedUntil)
        assertNull(fire.snoozeEndsAt(now = 0L))
    }

    @Test
    fun `a ring later today shows no day`() {
        assertNull(alarmFaceDay(at = at(0, 23, 59), now = at(0, 0, 0)))
        assertNull(alarmFaceDay(at = at(0, 7, 30), now = at(0, 7, 29)))
    }

    @Test
    fun `a ring on another day names it`() {
        val tomorrow = at(1, 7, 30)
        val expected = SimpleDateFormat("EEE", Locale.US).format(Date(tomorrow))
        // Minutes away, but across midnight: the date decides, not the gap.
        assertEquals(expected, alarmFaceDay(at = at(1, 0, 5), now = at(0, 23, 55)))
        assertEquals(expected, alarmFaceDay(at = tomorrow, now = at(0, 8, 0)))
        // 2026-09-30 is a Wednesday.
        assertEquals("Thu", expected)
    }

    @Test
    fun `the same weekday next week is named by its date`() {
        // a weekday alone reads as the coming one (2026-12-08, second pass): six days on is still "Tue", a week on is the date
        assertEquals("Tue", alarmFaceDay(at = at(6, 7, 30), now = at(0, 8, 0)))
        assertEquals("10/07", alarmFaceDay(at = at(7, 7, 30), now = at(0, 8, 0)))
    }
}
