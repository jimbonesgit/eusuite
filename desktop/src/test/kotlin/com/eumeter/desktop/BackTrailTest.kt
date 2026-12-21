package com.eumeter.desktop

import com.eumeter.desktop.ui.BackTrail
import com.eumeter.desktop.ui.Tab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Back must land you where you actually came from.
 *
 * Every test here is a reported symptom, not an abstract property — the
 * phone learned these one complaint at a time, and the desktop is now
 * expected to know them without being told again.
 */
class BackTrailTest {

    private fun main(tab: Tab) = BackTrail.Place(tab, null)
    private fun inRoom(tab: Tab, key: String) = BackTrail.Place(tab, key)

    /** THE REPORTED BUG: enter a room from the Rooms list, leave it, and
     *  you must be back at the Rooms list — not dropped on the main home. */
    @Test
    fun `leaving a room returns to the screen the door was on`() {
        val t = BackTrail()
        t.push(main(Tab.HOME), main(Tab.ROOMS))
        t.push(main(Tab.ROOMS), inRoom(Tab.HOME, "/rooms/study"))

        assertEquals(main(Tab.ROOMS), t.popOutOfRoom())
    }

    /** Tab-hopping INSIDE a room leaves entries of its own. Popping one at
     *  a time would leave you in the room on a different tab, still inside
     *  a place you asked to leave. */
    @Test
    fun `leaving a room skips every place that was inside it`() {
        val t = BackTrail()
        t.push(main(Tab.HOME), main(Tab.ROOMS))
        t.push(main(Tab.ROOMS), inRoom(Tab.HOME, "/rooms/study"))
        t.push(inRoom(Tab.HOME, "/rooms/study"), inRoom(Tab.LOG, "/rooms/study"))
        t.push(inRoom(Tab.LOG, "/rooms/study"), inRoom(Tab.METRICS, "/rooms/study"))

        assertEquals(main(Tab.ROOMS), t.popOutOfRoom())
        // And nothing from inside the room is left behind to walk back into.
        assertTrue(t.places().none { it.roomKey != null })
    }

    /** Entering a room from a home grid that carried the door returns to
     *  that grid — the general point: back is about where you WERE. */
    @Test
    fun `leaving a room entered from home returns to home`() {
        val t = BackTrail()
        t.push(main(Tab.HOME), inRoom(Tab.HOME, "/rooms/study"))

        assertEquals(main(Tab.HOME), t.popOutOfRoom())
    }

    /** A session that began inside a room has nowhere outside to return to;
     *  the caller falls back to the main home rather than being stuck. */
    @Test
    fun `leaving a room with no outside history reports nothing`() {
        val t = BackTrail()
        t.push(inRoom(Tab.HOME, "/rooms/study"), inRoom(Tab.LOG, "/rooms/study"))

        assertNull(t.popOutOfRoom())
    }

    /** A room is identified by FOLDER, not by object identity — re-entering
     *  the same room must read as the same place. */
    @Test
    fun `the same room folder is the same place`() {
        val t = BackTrail()
        val a = inRoom(Tab.HOME, "/rooms/study")
        val b = inRoom(Tab.HOME, "/rooms/study")
        assertFalse("re-entering the same room is not a move", t.push(a, b))
        assertEquals(0, t.size)
    }

    /** Re-selecting the tab you are on must not grow the trail, or the
     *  first back press appears to do nothing. */
    @Test
    fun `going nowhere is not a move`() {
        val t = BackTrail()
        assertFalse(t.push(main(Tab.LOG), main(Tab.LOG)))
        assertEquals(0, t.size)
    }

    /** The same tab inside a room and outside it are DIFFERENT screens, so
     *  moving between them is a real move worth recording. */
    @Test
    fun `same tab inside and outside a room are different places`() {
        val t = BackTrail()
        assertTrue(t.push(main(Tab.HOME), inRoom(Tab.HOME, "/rooms/study")))
        assertEquals(1, t.size)
    }

    /** Back walks the trail it came by, one step at a time. */
    @Test
    fun `back retraces the route it came by`() {
        val t = BackTrail()
        t.push(main(Tab.HOME), main(Tab.METRICS))
        t.push(main(Tab.METRICS), main(Tab.STANDING))
        t.push(main(Tab.STANDING), main(Tab.LOG))

        assertEquals(main(Tab.STANDING), t.pop())
        assertEquals(main(Tab.METRICS), t.pop())
        assertEquals(main(Tab.HOME), t.pop())
        assertNull("nothing behind the first screen", t.pop())
    }

    /** The trail is bounded — it must not grow with a long session. */
    @Test
    fun `the trail is capped and drops the oldest first`() {
        val t = BackTrail(limit = 3)
        t.push(main(Tab.HOME), main(Tab.LOG))
        t.push(main(Tab.LOG), main(Tab.METRICS))
        t.push(main(Tab.METRICS), main(Tab.STANDING))
        t.push(main(Tab.STANDING), main(Tab.TAGS))

        assertEquals(3, t.size)
        assertEquals(
            listOf(main(Tab.LOG), main(Tab.METRICS), main(Tab.STANDING)),
            t.places(),
        )
    }

    /** Two different rooms are different places: leaving one must not be
     *  satisfied by an entry belonging to the other. */
    @Test
    fun `leaving one room does not land inside another`() {
        val t = BackTrail()
        t.push(main(Tab.ROOMS), inRoom(Tab.HOME, "/rooms/study"))
        t.push(inRoom(Tab.HOME, "/rooms/study"), inRoom(Tab.HOME, "/rooms/kitchen"))

        val landed = t.popOutOfRoom()
        assertEquals(main(Tab.ROOMS), landed)
        assertNull(landed!!.roomKey)
    }
}

/**
 * Escape steps back as Back does on the phone (docs/SWEEP_2026-12-20.md A3): inner view, the place
 * before, home; never past home; never out from under a field being typed in.
 */
class EscapeBackTest {
    private fun step(typing: Boolean = false, inner: Boolean = false, behind: Boolean = false, atHome: Boolean = false) =
        com.eumeter.desktop.ui.EscapeBack.step(typing, inner, behind, atHome)

    @Test
    fun `an inner view is left first, also on home`() {
        assertEquals(com.eumeter.desktop.ui.EscapeBack.Step.BACK, step(inner = true, behind = true))
        assertEquals(com.eumeter.desktop.ui.EscapeBack.Step.BACK, step(inner = true, atHome = true))
    }

    @Test
    fun `a page goes to the place before it, and home when there is none`() {
        assertEquals(com.eumeter.desktop.ui.EscapeBack.Step.BACK, step(behind = true))
        assertEquals(com.eumeter.desktop.ui.EscapeBack.Step.HOME, step())
    }

    @Test
    fun `home is never left, whatever lies behind it`() {
        assertEquals(com.eumeter.desktop.ui.EscapeBack.Step.NOTHING, step(atHome = true, behind = true))
        assertEquals(com.eumeter.desktop.ui.EscapeBack.Step.NOTHING, step(atHome = true))
    }

    @Test
    fun `a field being typed in is only let go of`() {
        assertEquals(com.eumeter.desktop.ui.EscapeBack.Step.LEAVE_FIELD, step(typing = true, inner = true, behind = true))
        assertEquals(com.eumeter.desktop.ui.EscapeBack.Step.LEAVE_FIELD, step(typing = true, atHome = true))
    }
}
