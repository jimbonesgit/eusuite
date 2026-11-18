package com.eumeter.ui.filesmanager

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavStackTest {
    private fun nav(vararg start: String) = NavStack(start.toList())

    @Test fun `back returns to each screen visited, in reverse`() {
        val n = nav("home")
        n.go("a"); n.go("a/b"); n.go("settings")
        assertTrue(n.back()); assertEquals("a/b", n.top)
        assertTrue(n.back()); assertEquals("a", n.top)
        assertTrue(n.back()); assertEquals("home", n.top)
    }

    @Test fun `at the first screen back does nothing here - the app is left`() {
        val n = nav("home")
        assertFalse(n.canBack)
        assertFalse(n.back())
        assertEquals(listOf("home"), n.stack)
    }

    @Test fun `going where you are is not a step`() {
        val n = nav("home")
        n.go("a"); n.go("a")
        assertEquals(listOf("home", "a"), n.stack)
    }

    @Test fun `sub-folders are steps, so back walks out one at a time`() {
        // the old bug: these replaced the top, and Back from a/b/c went straight home
        val n = nav("home")
        n.go("a"); n.go("a/b"); n.go("a/b/c")
        n.back()
        assertEquals("a/b", n.top)
    }

    @Test fun `up to the folder you came from is a back`() {
        val n = nav("home")
        n.go("a"); n.go("a/b")
        n.up("a")
        assertEquals(listOf("home", "a"), n.stack)
        assertEquals(listOf("a/b"), n.ahead)
    }

    @Test fun `up to a parent you never visited is a step, and back returns to the child`() {
        val n = nav("home")
        n.go("recent"); n.go("a/b/c")      // "show in its folder" from Recent
        n.up("a/b")
        assertEquals(listOf("home", "recent", "a/b/c", "a/b"), n.stack)
        n.back()
        assertEquals("a/b/c", n.top)
        n.back()
        assertEquals("recent", n.top)
    }

    @Test fun `a crumb far up is one step, and back returns to where it was tapped`() {
        val n = nav("home")
        n.go("a"); n.go("a/b"); n.go("a/b/c")
        n.up("a")                           // the crumb "a": not the previous screen, so a step
        assertEquals("a", n.top)
        n.back()
        assertEquals("a/b/c", n.top)
    }

    @Test fun `home is a step too`() {
        val n = nav("home")
        n.go("a"); n.go("a/b")
        n.go("home")
        n.back()
        assertEquals("a/b", n.top)
    }

    @Test fun `forward retraces back, and a new step forgets it`() {
        val n = nav("home")
        n.go("a"); n.go("b")
        n.back(); n.back()
        n.forward()
        assertEquals("a", n.top)
        n.go("c")
        assertEquals(emptyList<String>(), n.ahead)
        n.forward()
        assertEquals("c", n.top)
    }

    @Test fun `a finished chooser leaves the history whole`() {
        val n = nav("home")
        n.go("folder"); n.go("pick:"); n.go("pick:x"); n.go("pick:x/y")
        n.finish { it.startsWith("pick:") }
        assertEquals(listOf("home", "folder"), n.stack)
        n.forward()
        assertEquals("never forward into a finished chooser", "folder", n.top)
    }

    @Test fun `finishing never empties the stack`() {
        val n = nav("pick:")
        n.finish { true }
        assertEquals(listOf("pick:"), n.stack)
    }

    @Test fun `a started-at-a-place stack leaves the app on the first back`() {
        // opened by another app on a folder: that folder is the first screen
        val n = nav("a/b")
        assertFalse(n.canBack)
        n.up("a")
        assertTrue(n.canBack)
        n.back()
        assertEquals("a/b", n.top)
    }

    @Test fun `entering a screen afresh forgets what was remembered of it, returning does not`() {
        val forgotten = mutableListOf<String>()
        val n = object : NavStack<String>(listOf("home")) { override fun forget(s: String) { forgotten += s } }
        n.go("a"); n.go("b"); n.back()
        assertEquals(listOf("a", "b"), forgotten)
    }

    @Test fun `the history is bounded`() {
        val n = nav("home")
        repeat(500) { n.go("f$it") }
        assertEquals(200, n.stack.size)
        assertEquals("f499", n.top)
    }

    // ── the rule ──

    @Test fun `back closes what lies over the screen first`() {
        assertEquals(BackStep.CLOSE_OVERLAY, backStep(overlay = true, selecting = true, searching = true, canPop = true, extraTab = true))
    }

    @Test fun `then leaves selection, then search`() {
        assertEquals(BackStep.LEAVE_SELECTION, backStep(selecting = true, searching = true, canPop = true))
        assertEquals(BackStep.LEAVE_SEARCH, backStep(searching = true, canPop = true))
    }

    @Test fun `then the previous screen`() {
        assertEquals(BackStep.PREVIOUS_SCREEN, backStep(canPop = true, extraTab = true))
    }

    @Test fun `at a tab's first screen a second tab closes, the only tab leaves the app`() {
        assertEquals(BackStep.CLOSE_TAB, backStep(extraTab = true))
        assertEquals(BackStep.LEAVE_APP, backStep())
    }

    @Test fun `a second tab closes only once its own history is used up`() {
        // Jim, 2026-11-17: Back at the first screen of a second tab closes that tab.
        val tab = nav("home")
        tab.go("a")
        assertEquals(BackStep.PREVIOUS_SCREEN, backStep(canPop = tab.canBack, extraTab = true))
        assertTrue(tab.back())
        assertEquals(BackStep.CLOSE_TAB, backStep(canPop = tab.canBack, extraTab = true))
        // whatever lies over the screen, a selection and a search are put away before the tab goes
        assertEquals(BackStep.CLOSE_OVERLAY, backStep(overlay = true, extraTab = true))
        assertEquals(BackStep.LEAVE_SELECTION, backStep(selecting = true, extraTab = true))
        assertEquals(BackStep.LEAVE_SEARCH, backStep(searching = true, extraTab = true))
        // the tab that is left is the only one: Back there leaves the app
        assertEquals(BackStep.LEAVE_APP, backStep(canPop = tab.canBack, extraTab = false))
    }

    @Test fun `a screen settles only its own steps`() {
        assertTrue(BackStep.CLOSE_OVERLAY.isLocal && BackStep.LEAVE_SELECTION.isLocal && BackStep.LEAVE_SEARCH.isLocal)
        assertFalse(BackStep.PREVIOUS_SCREEN.isLocal || BackStep.CLOSE_TAB.isLocal || BackStep.LEAVE_APP.isLocal)
    }

    // Jim, 2026-11-18: "go into a room, press back and nothing happens, back again snaps to top of eufiles home …
    // same for subfolder and out of it. Every time." The dead press was Compose taking Back as "move focus out"
    // (fixed in the activity); these pin the history half: one Back is one level, and the screen returned to keeps
    // what it remembered (its scroll), while a screen entered afresh starts clean.
    private class Remembering(start: List<String>) : NavStack<String>(start) {
        val forgotten = mutableListOf<String>()
        override fun forget(s: String) { forgotten += s }
    }

    @Test fun `home, a room, a folder in it - each Back is exactly one level, home's place kept`() {
        val n = Remembering(listOf("home"))
        n.go("eumeter:Band"); n.go("eumeter:Band/Songs")
        assertTrue(n.back()); assertEquals("eumeter:Band", n.top)
        assertTrue(n.back()); assertEquals("home", n.top)
        assertFalse(n.back())
        assertEquals("returning never wipes what home remembered", emptyList<String>(), n.forgotten.filter { it == "home" })
        n.go("eumeter:Band")
        assertEquals(listOf("eumeter:Band", "eumeter:Band/Songs", "eumeter:Band"), n.forgotten)
    }

    @Test fun `in and out of a sub-folder by the bar's arrow is the same as Back`() {
        val n = Remembering(listOf("home"))
        n.go("/x"); n.go("/x/y")
        n.up("/x")
        assertEquals(listOf("home", "/x"), n.stack)
        assertTrue(n.back()); assertEquals("home", n.top)
    }
}
