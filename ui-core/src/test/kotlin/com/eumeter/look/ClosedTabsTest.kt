package com.eumeter.look

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The tabs closed in one window, for Ctrl+Shift+T (docs/SHARED_TABS.md §30): newest first back, each at its place, never a wrong thing. */
class ClosedTabsTest {
    @Test fun `the one closed last comes back first, and the stack forgets its oldest`() {
        val dropped = ArrayList<Any>()
        var changes = 0
        val c = ClosedTabs(cap = 3).apply { this.dropped = { dropped += (it as ClosedTabs.Own).what }; changed = { changes++ } }
        assertNull(c.pop())
        assertEquals("nothing taken, nothing said", 0, changes)
        listOf("a", "b", "c", "d").forEachIndexed { i, w -> c.push(ClosedTabs.Own(i, w)) }
        assertEquals(listOf<Any>("a"), dropped)
        assertEquals(3, c.size)
        assertEquals(listOf("d", "c", "b"), List(3) { (c.pop() as ClosedTabs.Own).what })
        assertTrue(c.isEmpty)
        assertEquals(7, changes)
    }

    @Test fun `an earlier run's stack is taken as it was, without a word`() {
        var changes = 0
        val c = ClosedTabs(cap = 2).apply { changed = { changes++ } }
        c.set(listOf(ClosedTabs.Own(0, "old"), ClosedTabs.Guest(1, "eufiles", "t-1", "eu://eufiles/folder/x", "x"), ClosedTabs.Own(2, "new")))
        assertEquals(0, changes)
        assertEquals("new", (c.pop() as ClosedTabs.Own).what)
        assertEquals("eufiles", (c.pop() as ClosedTabs.Guest).owner)
        assertNull("the oldest was past the cap", c.pop())
    }

    @Test fun `the strip brings back its own, passes over one that cannot come, and hands a guest to the window`() {
        val x = StripExtras()
        val back = ArrayList<String>()
        val asked = ArrayList<ClosedTabs.Entry>()
        x.ownReopen = { e -> (e.what != "gone").also { if (it) back += "${e.what}@${e.at}" } }
        x.guestReopen = { asked += it }
        assertFalse("nothing closed", x.reopenClosed())

        x.closed.push(ClosedTabs.Own(2, "notes"))
        x.closed.push(ClosedTabs.Guest(0, "eufiles", "t-1", "eu://eufiles/folder/x", "x"))
        x.closed.push(ClosedTabs.Own(1, "log"))
        x.closed.push(ClosedTabs.Own(3, "gone"))
        x.shown = "eufiles t-9"

        assertTrue(x.reopenClosed())
        assertEquals("the one that cannot come back is passed over, not replaced by something else", listOf("log@1"), back)
        assertNull("the app's own tab is the one in view", x.shown)

        assertTrue(x.reopenClosed())
        assertEquals(1, asked.size)
        assertEquals("t-1", (asked[0] as ClosedTabs.Guest).tab)
        assertEquals(listOf("log@1"), back)

        assertTrue(x.reopenClosed())
        assertEquals(listOf("log@1", "notes@2"), back)
        assertFalse(x.reopenClosed())
    }
}
