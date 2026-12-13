package com.eumeter.ui.time

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * A REMINDER'S SIGNAL THAT IS LATE IS NOT A REMINDER DROPPED (2026-12-13).
 * Without exact alarms, or while the phone dozes, a signal lands minutes
 * after its moment. Two ways that silently cost a firing of a repeating
 * reminder (a dated one-off was already caught up on):
 *  - anything arming the schedules again in that gap (a save, a sync, a tap
 *    on a reminder tile) moved the signal on to the next time;
 *  - the late signal, once handled, looked for the next time from NOW, past
 *    whatever else of the set had come due while it was on its way.
 */
class ReminderLateSignalTest {
    private val zone = ZoneId.systemDefault()
    private fun at(h: Int, m: Int, s: Int = 0) =
        ZonedDateTime.of(LocalDate.parse("2026-12-14"), LocalTime.of(h, m, s), zone).toInstant().toEpochMilli()
    private val booted = at(6, 0)

    @Test
    fun `a signal whose moment has come is awaited, not replaced by the next time`() {
        assertTrue(reminderSignalAwaited(at(9, 0), now = at(9, 0, 20), bootedAt = booted))
        assertTrue(reminderSignalAwaited(at(9, 0), now = at(9, 8), bootedAt = booted))
        // still to come: armed as ever
        assertFalse(reminderSignalAwaited(at(9, 0), now = at(8, 59), bootedAt = booted))
        // nothing armed
        assertFalse(reminderSignalAwaited(0L, now = at(9, 0), bootedAt = booted))
    }

    @Test
    fun `long gone, or the phone was off then - it is not sent again`() {
        assertFalse(reminderSignalAwaited(at(9, 0), now = at(9, 11), bootedAt = booted))
        assertFalse(reminderSignalAwaited(at(9, 0), now = at(9, 3), bootedAt = at(9, 2)))
    }

    @Test
    fun `a late signal does not skip the time that came due while it was on its way`() {
        // one reminder at 09:00 and one at 09:05, every day; the 09:00 signal lands at 09:07
        val items = parseReminders("""{"reminders":[{"text":"pills","anchor":"09:00"},{"text":"water","anchor":"09:05"}]}""")
        assertEquals(2, items.size)
        val floor = reminderRearmFloor(scheduledAt = at(9, 0), now = at(9, 7))
        assertEquals(at(9, 5), nextReminderAt(items, floor)?.first)
        // from NOW, as it was looked for before, 09:05 was passed over until tomorrow
        assertTrue(nextReminderAt(items, at(9, 7))!!.first > at(23, 59))
    }

    @Test
    fun `on time, the floor is a minute past the moment handled, as before`() {
        assertEquals(at(9, 1), reminderRearmFloor(at(9, 0), now = at(9, 0, 2)))
        // nothing recorded: the engine passes now for both
        assertEquals(at(9, 1), reminderRearmFloor(at(9, 0), now = at(9, 0)))
    }

    @Test
    fun `hours late, it does not bring a run of stale nudges`() {
        assertEquals(at(12, 50), reminderRearmFloor(at(9, 0), now = at(13, 0)))
    }
}
