package com.eumeter.eusync.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WalkScheduleTest {

    private val now = 1_000_000_000_000L
    private fun ago(h: Long) = now - h * 60 * 60_000L

    @Test
    fun `under a day old is never due`() {
        assertFalse(WalkSchedule.due(ago(23), now, hourOfDay = 3))
        assertFalse(WalkSchedule.due(ago(1), now, hourOfDay = 14))
    }

    @Test
    fun `a day overdue waits for the night window`() {
        assertFalse(WalkSchedule.due(ago(30), now, hourOfDay = 14))
        assertFalse(WalkSchedule.due(ago(30), now, hourOfDay = 22))
        assertTrue(WalkSchedule.due(ago(30), now, hourOfDay = 2))
        assertTrue(WalkSchedule.due(ago(30), now, hourOfDay = 5))
        assertFalse(WalkSchedule.due(ago(30), now, hourOfDay = 6))
    }

    @Test
    fun `well overdue walks whatever the hour — a phone off at night must still reconcile`() {
        assertTrue(WalkSchedule.due(ago(41), now, hourOfDay = 14))
        assertTrue(WalkSchedule.due(ago(200), now, hourOfDay = 12))
    }
}
