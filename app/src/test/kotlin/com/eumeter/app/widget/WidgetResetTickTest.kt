package com.eumeter.app.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class WidgetResetTickTest {
    private fun at(h: Int, m: Int) = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 9, h, m, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis

    @Test fun `the soonest reset of several, always after now`() {
        val now = at(3, 30)
        assertEquals(at(4, 0), WidgetResetTick.nextReset(listOf("04:00", "12:00", "MON 04:00"), now))
        assertEquals(at(12, 0), WidgetResetTick.nextReset(listOf("04:00", "12:00"), at(4, 0)))        // on the boundary: the one after
        assertTrue(WidgetResetTick.nextReset(listOf("04:00"), at(23, 0))!! > at(23, 0))
    }

    @Test fun `nothing with a fixed reset - nothing set`() {
        assertNull(WidgetResetTick.nextReset(emptyList(), at(3, 30)))
        assertNull(WidgetResetTick.nextReset(listOf("not a time"), at(3, 30)))
    }
}
