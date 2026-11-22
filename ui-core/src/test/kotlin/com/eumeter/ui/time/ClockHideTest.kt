package com.eumeter.ui.time

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Hide the clock (docs/ROUTINES.md §11.4): either reason hides it; by hand it comes back and stays back until the reason ends. */
class ClockHideTest {
    private val s = ClockHide.State()

    @Test fun eitherReasonHides() {
        assertFalse(s.hidden(100))
        assertTrue(s.copy(roomAsks = true).hidden(100))
        assertTrue(s.copy(routineUntil = 200).hidden(100))
        assertFalse(s.copy(routineUntil = 200).hidden(200))
    }

    @Test fun aRoutinesEndIsForgottenOncePassed() {
        assertEquals(0L, s.copy(routineUntil = 200).settled(200).routineUntil)
        assertEquals(200L, s.copy(routineUntil = 200).settled(199).routineUntil)
    }

    @Test fun shownByHandHoldsWhileTheReasonLastsAndNoLonger() {
        val shown = s.copy(roomAsks = true, shownByHand = true)
        assertFalse(shown.hidden(100))
        assertTrue(shown.settled(100).shownByHand)
        // the session ended: the next one hides the clock again
        val after = shown.copy(roomAsks = false).settled(100)
        assertFalse(after.shownByHand)
        assertTrue(after.copy(roomAsks = true).hidden(100))
    }

    @Test fun theOneStateFollowsItsFeeders() {
        var heard = 0
        val l: (Boolean) -> Unit = { heard++ }
        ClockHide.listeners += l
        try {
            ClockHide.update(100) { ClockHide.State(routineUntil = 500) }
            assertTrue(ClockHide.hidden)
            assertEquals("", ClockHide.time("14:05"))
            assertEquals(500L, ClockHide.nextChange(100))
            ClockHide.showAgain(150)
            assertFalse(ClockHide.hidden)
            assertEquals(0L, ClockHide.state.routineUntil)
            assertEquals("14:05", ClockHide.time("14:05"))
            // a new run hides it again
            ClockHide.update(160) { it.copy(routineUntil = 900, shownByHand = false) }
            assertTrue(ClockHide.hidden)
            ClockHide.settle(900)
            assertFalse(ClockHide.hidden)
            assertEquals(4, heard)
        } finally {
            ClockHide.listeners -= l
            ClockHide.update(0) { ClockHide.State() }
        }
    }
}
