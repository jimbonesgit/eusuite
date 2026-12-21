package com.eumeter.eufiles.desktop

import androidx.compose.ui.geometry.Rect
import com.eumeter.common.EuApps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

/**
 * THE BAR AT THE TOP IS THE FAMILY'S (eu-look `EuTopBar`; Jim, 2026-12-20: "consistent navigation … Things being the
 * same screen two places and looking different"). It was drawn by hand here for the line under the name and for Back
 * and Forward; the shared one has both now, and nothing the bar offered is gone.
 */
class TopBarTest {
    /** The bar's two lines: [name] with [under] straight below it at the same edge, the two within the bar's 48. (Either may be said elsewhere on the screen too.) */
    private fun Stage.lines(name: String, under: String): Pair<Rect, Rect>? = (0..5).mapNotNull { find(under, it) }.firstNotNullOfOrNull { u ->
        (0..5).mapNotNull { find(name, it) }.firstOrNull { abs(it.left - u.left) < 1f && it.bottom <= u.top + 2f && u.bottom - it.top <= 48f }?.let { it to u } }

    @Test fun `home has the name with its line under it, in the bar's 48, and its acts after`() = Stage.play(null, set = { home ->
        File(home, "Docs").mkdirs(); File(home, "Docs/a.txt").writeText("x") }) {
        until("home is up") { shows(EuApps.EUFILES.motto) }
        val bar = lines("eufiles", EuApps.EUFILES.motto)
        assertTrue("the name over its line, within 48: " + words(), bar != null)
        val (name, motto) = bar!!
        // search and More follow the name, in the bar's row
        val find = place("Find a file"); val more = place("More")
        assertTrue("search after the name, More after search", find.left > name.left && more.left > find.left)
        assertEquals("search in the bar's row", (name.top + motto.bottom) / 2, find.center.y, 6f)
    }

    @Test fun `a folder has Back, its name with the count under it, and Search`() = Stage.play("Docs", set = { home ->
        File(home, "Docs").mkdirs(); listOf("a.txt", "b.txt").forEach { File(home, "Docs/$it").writeText("x") } }) {
        until("the count is under the name") { lines("Docs", "2 items") != null }
        val (name, count) = lines("Docs", "2 items")!!
        val back = place("Back"); val search = place("Search")
        assertTrue("Back before the name, Search after it", back.right <= name.left && search.left > name.left)
        assertEquals("Back in the bar's row", (name.top + count.bottom) / 2, back.center.y, 6f)
        assertEquals("Search in the bar's row", (name.top + count.bottom) / 2, search.center.y, 6f)
    }
}
