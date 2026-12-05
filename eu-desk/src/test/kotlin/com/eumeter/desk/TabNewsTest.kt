package com.eumeter.desk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The orb on a lent tab: only what came while lent, never twice for the same thing, down when nothing is left. */
class TabNewsTest {
    @Test fun whatWasThereBeforeLendingIsNotNews() {
        val n = TabNews()
        assertNull(n.next(100, lent = false))
        assertNull(n.next(100, lent = true))
    }

    @Test fun newerWhileLentRaisesOnce() {
        val n = TabNews()
        n.next(100, lent = false)
        assertEquals(true, n.next(200, lent = true))
        // the same thing again (another look at the store, the host took the orb down): nothing
        assertNull(n.next(200, lent = true))
        assertEquals(true, n.next(300, lent = true))
    }

    @Test fun nothingLeftTakesItDown() {
        val n = TabNews()
        assertEquals(true, n.next(5, lent = true))
        assertEquals(false, n.next(null, lent = true))
        assertNull(n.next(null, lent = true))
        // read, then the same old thing marked unread again is not new
        assertNull(n.next(5, lent = true))
        assertEquals(true, n.next(6, lent = true))
    }

    @Test fun homeAgainForgetsTheOrbButNotWhatWasSeen() {
        val n = TabNews()
        assertEquals(true, n.next(10, lent = true))
        assertNull(n.next(10, lent = false))
        // lent again: nothing comes down (no orb with the new host), nothing old goes up
        assertNull(n.next(null, lent = true))
        assertNull(n.next(10, lent = true))
        assertEquals(true, n.next(11, lent = true))
    }

    @Test fun firstThingWhileLentWithNothingBefore() {
        val n = TabNews()
        assertNull(n.next(null, lent = false))
        assertEquals(true, n.next(1, lent = true))
    }
}
