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

    @Test fun outsideOnlyWhileHiddenAndOnlyForTheReasonThatSaysSo() {
        // a room that says "and in other apps": no set end
        val room = s.copy(roomAsks = true, roomOutside = true)
        assertTrue(room.outside(100))
        assertEquals(0L, room.outsideUntil(100))
        // the rule alone does nothing while the room isn't asking
        assertFalse(s.copy(roomOutside = true).outside(100))
        // a routine's step: until its end, which the helper is told
        val step = s.copy(routineUntil = 500, routineOutsideUntil = 300)
        assertTrue(step.outside(100))
        assertEquals(300L, step.outsideUntil(100))
        assertFalse(step.outside(300))
        assertTrue(step.hidden(300))
        assertEquals(0L, step.settled(300).routineOutsideUntil)
        // an ordinary "Hide the clock" never reaches other apps
        assertFalse(s.copy(roomAsks = true, routineUntil = 500).outside(100))
        // by hand: back everywhere at once
        assertFalse(room.copy(shownByHand = true).outside(100))
    }

    @Test fun aStepMarkedOutsideIsHeardAndEndsOnItsOwn() {
        var heard = 0
        val l: (Boolean) -> Unit = { heard++ }
        ClockHide.listeners += l
        try {
            ClockHide.hideUntil(500, outside = false, now = 100)
            assertTrue(ClockHide.hidden); assertFalse(ClockHide.outside)
            ClockHide.hideUntil(300, outside = true, now = 110)
            assertTrue(ClockHide.outside)
            assertEquals(300L, ClockHide.nextChange(120))
            ClockHide.settle(300)
            assertTrue(ClockHide.hidden); assertFalse(ClockHide.outside)
            assertEquals(500L, ClockHide.nextChange(300))
            ClockHide.hideUntil(900, outside = true, now = 310)
            ClockHide.showAgain(320)
            assertFalse(ClockHide.hidden); assertFalse(ClockHide.outside)
            assertEquals(0L, ClockHide.state.routineOutsideUntil)
            assertEquals(5, heard)
        } finally {
            ClockHide.listeners -= l
            ClockHide.update(0) { ClockHide.State() }
        }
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
