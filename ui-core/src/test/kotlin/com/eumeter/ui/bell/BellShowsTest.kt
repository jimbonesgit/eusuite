package com.eumeter.ui.bell

import com.eumeter.common.NotifBell
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The bell takes no space unless something feeds it or it holds something (Jim, 2026-11-22). */
class BellShowsTest {
    private val off = BellState(NotifBell.Settings(), onlyInBell = false, since = 0L, room = "", items = emptyList())
    private val item = BellItem(1, "pkg", "App", "t", "x", 5L)

    @Test fun nothingOnAndNothingHeldTakesNoSpace() {
        assertFalse(off.shows(inUse = false, open = false))
    }

    @Test fun anythingThatFeedsItShowsIt() {
        // a keeping choice, holding always, or a room asking: the hosts' inUse
        assertTrue(off.copy(settings = NotifBell.Settings(keep = NotifBell.KEEP_ALL)).shows(inUse = true, open = false))
        assertTrue(off.shows(inUse = true, open = false))
    }

    @Test fun whatItStillHoldsIsNeverOutOfReach() {
        assertTrue(off.copy(items = listOf(item)).shows(inUse = false, open = false))
    }

    @Test fun itWearsACountOnlyWhereAsked() {
        val held = off.copy(onlyInBell = true, items = listOf(item, item.copy(id = 2, at = 9L)))
        assertEquals(0, held.worn(seenAt = 0L))     // quiet to start with, whatever came
        val asked = held.copy(settings = NotifBell.Settings(orb = true))
        assertEquals(2, asked.worn(seenAt = 0L)); assertEquals(1, asked.worn(seenAt = 5L)); assertEquals(0, asked.worn(seenAt = 9L))
    }

    @Test fun askedOpenItShows() {
        assertTrue(off.shows(inUse = false, open = true))
    }
}
