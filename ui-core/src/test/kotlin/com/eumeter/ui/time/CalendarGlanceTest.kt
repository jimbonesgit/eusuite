package com.eumeter.ui.time

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Calendar

class CalendarGlanceTest {

    /** September 2026 starts on a Tuesday and has 30 days. */
    @Test
    fun `a month is laid out from the chosen first weekday`() {
        val mon = monthGrid(2026, Calendar.SEPTEMBER, Calendar.MONDAY)
        assertEquals(listOf(null, 1, 2, 3, 4, 5, 6), mon[0])
        assertEquals(listOf(28, 29, 30, null, null, null, null), mon.last())
        assertEquals(5, mon.size)

        val sun = monthGrid(2026, Calendar.SEPTEMBER, Calendar.SUNDAY)
        assertEquals(listOf(null, null, 1, 2, 3, 4, 5), sun[0])
        assertEquals(30, sun.flatten().filterNotNull().size)
    }

    /** February 2026 starts on a Sunday: with Monday weeks it needs a lone last slot. */
    @Test
    fun `a month starting on the last weekday still fits`() {
        val feb = monthGrid(2026, Calendar.FEBRUARY, Calendar.MONDAY)
        assertNull(feb[0][5]); assertEquals(1, feb[0][6])
        assertEquals(28, feb.flatten().filterNotNull().size)
        assertEquals(true, feb.all { it.size == 7 })
    }

    /** A 31-day month starting late spills into a sixth week. */
    @Test
    fun `six weeks when a long month starts late`() {
        val aug = monthGrid(2026, Calendar.AUGUST, Calendar.MONDAY)   // Aug 1 2026 is a Saturday
        assertEquals(6, aug.size)
        assertEquals(31, aug.flatten().filterNotNull().last())
    }
}
