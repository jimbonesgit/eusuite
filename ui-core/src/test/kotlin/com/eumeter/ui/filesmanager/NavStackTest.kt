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

    @Test fun `a crumb you walked down from is a return, not a step`() {
        val n = nav("home")
        n.go("storage"); n.go("storage/DCIM"); n.go("storage/DCIM/Camera")
        n.upTo("storage")
        assertEquals(listOf("home", "storage"), n.stack)
        // and Back from there is eufiles' top, not back down into Camera
        n.back()
        assertEquals("home", n.top)
    }

    @Test fun `a crumb never visited is a step, and the crumb you are on is nothing`() {
        val n = nav("home")
        n.go("Pictures"); n.go("Pictures/2024")
        n.upTo("Pictures/2024")
        assertEquals(listOf("home", "Pictures", "Pictures/2024"), n.stack)
        n.upTo("storage")
        assertEquals("storage", n.top)
        n.back()
        assertEquals("Pictures/2024", n.top)
    }

    /** Jim, 2026-11-21: the drawer's Pictures, then Back once → eufiles' top. */
    @Test fun `a jump from the drawer and one back is eufiles' top`() {
        val n = nav("home")
        n.go("record"); n.go("record/cab"); n.go("home")           // wandered, then home
        n.go("Pictures")                                            // the drawer: one jump
        n.go("Pictures/2024")
        n.back()
        assertEquals("Pictures", n.top)
        n.back()
        assertEquals("home", n.top)
    }

    @Test fun `opened at a place from outside, back is eufiles' top before it leaves`() {
        // FilesManager seeds [top, place]: a home tile or the widget no longer leaves on the first Back
        val n = nav("home", "Downloads")
        assertTrue(n.canBack)
        assertEquals(BackStep.PREVIOUS_SCREEN, backStep(canPop = n.canBack))
        n.back()
        assertEquals("home", n.top)
        assertEquals(BackStep.LEAVE_APP, backStep(canPop = n.canBack))
    }

    // ── the crumbs ──

    @Test fun `a jump's crumbs start where it landed, the rest folded`() {
        val full = listOf("Storage" to "/s", "0" to "/s/0", "Pictures" to "/s/0/Pictures", "2024" to "/s/0/Pictures/2024")
        assertEquals(listOf(Crumb.Top, Crumb.More, Crumb.At("Pictures", "/s/0/Pictures"), Crumb.At("2024", "/s/0/Pictures/2024")),
            anchoredCrumbs(full, "/s/0/Pictures", expanded = false))
        // asked for: the whole path
        assertEquals(listOf<Crumb<String>>(Crumb.Top) + full.map { Crumb.At(it.first, it.second) }, anchoredCrumbs(full, "/s/0/Pictures", expanded = true))
        // landed at the root, or somewhere not on this path: the whole path, nothing folded
        assertEquals(5, anchoredCrumbs(full, "/s", expanded = false).size)
        assertEquals(5, anchoredCrumbs(full, "/elsewhere", expanded = false).size)
        assertEquals(Crumb.Top, anchoredCrumbs(emptyList<Pair<String, String>>(), null, false).single())
    }

    /**
     * ONE BACK HANDLER (2026-11-21). Six handlers whose priority was their composition order
     * became one, in FilesManager; screens only tell it what they hold (ScreenBack). Pinned on
     * the source so a screen can't quietly register its own again.
     */
    @Test fun `there is exactly one back handler, the app's`() {
        val dir = java.io.File("src/main/kotlin/com/eumeter/ui/filesmanager")
        val calls = dir.listFiles()!!.filter { it.name.endsWith(".kt") }.flatMap { f ->
            f.readLines().filter { "lib.BackHandler(" in it && !it.trimStart().startsWith("//") && !it.trimStart().startsWith("*") }.map { f.name } }
        assertEquals(listOf("ManagerUi.kt"), calls)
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

    /** Jim, 2026-12-01: a folder, then home; Back returns to the folder, Forward to home again. */
    @Test fun `home is a step, so back and forward jump between it and where you were`() {
        val n = nav("home")
        n.go("Pictures"); n.go("Pictures/2024")
        n.go("home")                                    // the Home crumb, the sidebar, Alt+Home
        assertTrue(n.canBack)
        n.back(); assertEquals("Pictures/2024", n.top)
        n.forward(); assertEquals("home", n.top)
        n.back(); n.back(); assertEquals("Pictures", n.top)
    }

    @Test fun `forward after a crumb retraces the folders nearest first`() {
        val n = nav("home")
        n.go("storage"); n.go("storage/DCIM"); n.go("storage/DCIM/Camera")
        n.upTo("storage")
        n.forward(); assertEquals("storage/DCIM", n.top)
        n.forward(); assertEquals("storage/DCIM/Camera", n.top)
    }
}
