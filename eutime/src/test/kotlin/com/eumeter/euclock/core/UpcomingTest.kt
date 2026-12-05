package com.eumeter.euclock.core

import com.eumeter.common.FamilyClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.TimeZone

/** "Next:" names the thing that will happen, never a container (Jim, 2026-11-21). */
class UpcomingTest {
    private val utc = TimeZone.getTimeZone("UTC")
    private val h = 3_600_000L

    private val appointments = FamilyClock.Item(
        uid = "mgr", kind = FamilyClock.Kind.REMINDER, name = "Appointments", armed = true, next = 18 * h,
        rings = listOf(18 * h, 20 * h), manager = true,
        lines = listOf(
            FamilyClock.Line(0, "Dentist", armed = false, next = 17 * h),
            FamilyClock.Line(1, "Take pills", armed = true, next = 18 * h, time = FamilyClock.Time(18, 0)),
            FamilyClock.Line(2, "Call mum", armed = true, next = 20 * h, time = FamilyClock.Time(20, 0)),
        ),
    )
    private val wake = FamilyClock.Item("a", FamilyClock.Kind.ALARM, "Wake", true, next = 31 * h, rings = listOf(31 * h))
    private val off = FamilyClock.Item("b", FamilyClock.Kind.ALARM, "Off one", false, next = null)

    @Test fun nextNamesTheReminderNotItsManager() {
        val n = Upcoming.next(FamilyClock.Listing(0, listOf(wake, appointments, off)), now = 10 * h)!!
        assertEquals("Take pills", n.title)
        assertEquals(18 * h, n.at)
        assertEquals(1, n.line)
    }

    @Test fun anOffLineAndAPastOneAreNotNext() {
        // the dentist line is off (and earlier): never next; at 19:00 the next is the 20:00 line
        assertEquals("Call mum", Upcoming.next(FamilyClock.Listing(0, listOf(appointments)), now = 19 * h)!!.title)
        assertEquals("Wake", Upcoming.next(FamilyClock.Listing(0, listOf(appointments, wake)), now = 21 * h)!!.title)
        assertNull(Upcoming.next(FamilyClock.Listing(0, listOf(off)), now = 0))
        assertNull(Upcoming.next(null, now = 0))
    }

    @Test fun aRunningTimerIsNextWhenItIsSoonest() {
        val pasta = FamilyClock.Item("t", FamilyClock.Kind.TIMER, "Pasta", true, next = 11 * h)
        assertEquals("Pasta", Upcoming.next(FamilyClock.Listing(0, listOf(appointments, pasta)), now = 10 * h)!!.title)
    }

    @Test fun theStripNamesLinesToo() {
        val strip = Upcoming.strip(FamilyClock.Listing(0, listOf(appointments, wake)), from = 0, to = 24 * h, zone = utc)
        assertEquals(listOf("Take pills", "Call mum"), strip.map { it.title })
        // a ring found by its time of day, when the line's next is a later one
        val later = appointments.copy(lines = appointments.lines.map { if (it.index == 1) it.copy(next = 42 * h) else it })
        assertEquals("Take pills", Upcoming.strip(FamilyClock.Listing(0, listOf(later)), 0, 24 * h, utc).first().title)
    }

    @Test fun aSingleReminderIsItsWords() {
        val one = FamilyClock.Item("s", FamilyClock.Kind.REMINDER, "Reminders", true, next = 12 * h, rings = listOf(12 * h),
            lines = listOf(FamilyClock.Line(0, "Water the plants", true, 12 * h)))
        assertEquals("Water the plants", Upcoming.next(FamilyClock.Listing(0, listOf(one)), 0)!!.title)
        assertEquals("Water the plants", Upcoming.strip(FamilyClock.Listing(0, listOf(one)), 0, 24 * h, utc).single().title)
    }

    /** A passed dated one-off is overdue, never "in 364 days" (Jim, 2026-11-30). */
    @Test fun aPassedDatedOneOffIsOverdue() {
        val due = java.util.Calendar.getInstance(utc).apply { clear(); set(2026, 10, 29, 17, 0, 0) }.timeInMillis
        val t = FamilyClock.Time(17, 0, once = true, date = "2026-11-29")
        assertEquals(due, Upcoming.overdueAt(t, due + 16 * h, utc))
        assertNull(Upcoming.overdueAt(t, due - h, utc))
        assertNull(Upcoming.overdueAt(FamilyClock.Time(17, 0, once = true), due + h, utc))
        assertNull(Upcoming.overdueAt(FamilyClock.Time(17, 0), due + h, utc))
    }
}
