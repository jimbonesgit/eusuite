package com.eumeter.euhome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The cover follows the lock screen while it comes in, not once it has come to rest (T74). */
class ClockLooksTest {
    /** Looks made, when the screen changes at [changes]; stepped ms by ms as a handler would. */
    private fun looks(changes: List<Long>, until: Long): List<Long> {
        val l = ClockLooks(); val out = ArrayList<Long>(); var due: Long? = null
        for (t in 0..until) {
            if (t in changes) { l.changed(t); due = l.next(t)?.let { t + it } }
            if (due == t) { out += t; l.ran(t); due = l.next(t)?.let { t + it } }
        }
        return out
    }

    @Test fun `the first change is looked at at once`() { assertEquals(100L, looks(listOf(100L), 200).first()) }

    @Test fun `a burst of changes never puts a look off`() {
        val at = looks((0L..1500L step 10).toList(), 1500)
        assertTrue(at.zipWithNext().all { (a, b) -> b - a == ClockLooks.STEP })
    }

    @Test fun `the last look is after all has come to rest, and then none`() {
        val at = looks(listOf(0L), 5000)
        assertTrue(at.last() in ClockLooks.SETTLE..ClockLooks.SETTLE + ClockLooks.STEP)
        val l = ClockLooks(); l.changed(0); l.ran(ClockLooks.SETTLE); assertNull(l.next(5000))
    }
}
