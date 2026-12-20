package com.eumeter.eufiles.desktop

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** "ARRANGE" IN PLAIN SIGHT, with a real pointer (Jim, 2026-12-17: "dont see an obvious "arrange" button as if like in grid mode to visually sort and order"). */
class ArrangeTest {
    private fun stage(prefs: Map<String, String> = emptyMap(), act: suspend Stage.() -> Unit) = Stage.play("Docs", w = 1200, prefs = prefs, set = { home ->
        File(home, "Docs").mkdirs(); listOf("a.txt", "b.txt", "c.txt").forEach { File(home, "Docs/$it").writeText("x") } }, act = act)
    private fun Stage.kept() = lib.pref("arr:fs|" + File(home, "Docs").absolutePath)

    @Test fun `from the list, Arrange goes to the grid, a tile is dragged, and its place is kept`() = stage {
        assertTrue("it is a list: " + words(), shows("Size"))
        click("Arrange tiles"); until("eumeter's Done") { shows("Done") }; shot("arranging"); assertFalse("the grid", shows("Size"))
        val from = place("a.txt").center; drag(from, from + Offset(0f, 300f)); settle(400)
        val there = place("a.txt"); assertTrue("it went down: " + there, there.top > from.y + 100); assertNotNull(kept())
        click("Done"); assertFalse(shows("Done")); assertTrue("Arrange is there again", shows("Arrange tiles"))
        assertEquals("it stays where it was put", there.top, place("a.txt").top, 12f)
        // an order one tap away, and back to the arrangement as it was left
        val arrangement = kept()
        click("Custom"); click("Name"); until("sorted") { place("a.txt").top < there.top - 100 }; assertEquals(arrangement, kept())
        click("Name"); click("Custom"); until("arranged again") { kotlin.math.abs(place("a.txt").top - there.top) < 12 }
    }

    @Test fun `in the grid it is there too, and the menu still has it`() = stage(mapOf("browse.view" to "grid")) {
        click("Arrange tiles"); assertTrue(shows("Done")); click("Done")
        click(Offset(600f, 700f), button = androidx.compose.ui.input.pointer.PointerButton.Secondary); click("More…"); assertTrue(words().toString(), shows("Arrange tiles"))
    }
}
