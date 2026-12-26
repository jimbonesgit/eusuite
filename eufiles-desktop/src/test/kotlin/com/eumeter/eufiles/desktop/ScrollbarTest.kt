package com.eumeter.eufiles.desktop

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A LIST LONGER THAN ITS WINDOW HAS THE FAMILY'S BAR AT ITS EDGE (Jim, 2026-12-26: a scrollbar missing in eufiles).
 * None of eufiles' lists had one. The bar says nothing that can be read, so it is tried as a mouse uses it: taken
 * hold of at the window's right edge and pulled down, and the list has moved. (That every list goes through the one
 * component is held by rule: scripts/check-family-look.py, kind `scroll`.)
 */
class ScrollbarTest {
    private val names = (0 until 300).map { "f%03d.txt".format(it) }

    @Test fun `a long folder is scrolled by the bar at its right edge`() = Stage.play("Docs", w = 1200, h = 800, set = { home ->
        names.forEach { File(home, "Docs/$it").apply { parentFile.mkdirs(); writeText("x") } } }) {
        val first = place(names[0])
        assertFalse("the last file is below the window", shows(names.last()))
        shot("scrollbar-long")
        // the thumb stands at the top of the list, 8 wide at the window's right edge, over the rows' own right ends
        drag(Offset(1196f, first.top - 8f), Offset(1196f, 790f))
        until("the list has moved to its end") { shows(names.last()) }
        assertFalse("the first file has gone up out of the window", shows(names[0]))
        // the pull was the bar's alone: no box was drawn over the rows under it, nothing is picked
        assertFalse("nothing was selected by pulling the bar: " + words().filter { "elected" in it }, words().any { it.endsWith(" selected") })
        shot("scrollbar-pulled")
        // a press on the bar's track, away from the thumb, is the bar's too
        click(Offset(1196f, 300f))
        assertFalse("nothing was selected by a press on the track", words().any { it.endsWith(" selected") })
    }

    @Test fun `home, when it is longer than the window, is scrolled by the bar too`() = Stage.play(null, w = 1200, h = 300, set = { home ->
        File(home, "Docs").mkdirs() }) {
        until("home is up") { shows("Add a folder") }
        val was = place("Add a folder").top
        shot("scrollbar-home")
        // the thumb stands at the top of what scrolls, under the bar at the top
        drag(Offset(1196f, place("Find a file").bottom + 24f), Offset(1196f, 296f))
        val now = find("Add a folder")?.top
        assertTrue("home has moved up: was $was, now $now", now == null || now < was - 20f)
    }
}
