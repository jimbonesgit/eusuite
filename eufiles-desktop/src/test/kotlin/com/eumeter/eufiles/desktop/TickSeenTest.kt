package com.eumeter.eufiles.desktop

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * WHERE A THING IS TICKED CAN BE SEEN (Jim, 2026-12-21: "the tickbox area to select items needs to be visibly there. i
 * found it, but there no visual to tell me i can do that"): an empty circle on every row and tile before anything is
 * ticked and before the pointer is anywhere near; a press on it ticks, and the rest of the row still opens.
 */
class TickSeenTest {
    private fun stage(prefs: Map<String, String> = emptyMap(), w: Int = 1200, act: suspend Stage.() -> Unit) = Stage.play("Docs", w = w, prefs = prefs, set = { home ->
        File(home, "Docs/Folder").mkdirs(); listOf("a.txt", "b.txt", "c.txt").forEach { File(home, "Docs/$it").writeText("x") }
    }, act = act)

    @Test fun `every row of the list shows its empty circle at once, and a press on it ticks`() = stage {
        move(Offset(100f, 700f))   // the pointer far from every row
        for (n in listOf("Folder", "a.txt", "b.txt", "c.txt")) {
            val c = place("Select $n"); val name = place(n)
            assertTrue("$n's circle is left of its name, on its row: $c / $name", c.right <= name.left && c.center.y in name.top - 12..name.bottom + 12 && c.width >= 16f)
            assertTrue("$n's circle is drawn: " + ink(c), ink(c) > 20)
        }
        shot("tick-seen-list")
        click(place("Select b.txt").center); until("b is ticked") { shows("1 selected") }
        assertFalse("ticked, it is no longer an empty circle", shows("Select b.txt")); assertTrue(shows("Select a.txt"))
        click(place("Select Folder").center); assertTrue(words().toString(), shows("2 selected")); assertEquals(emptyList<String>(), opened)
        // the rest of the row is as it was: the name opens
        key(androidx.compose.ui.input.key.Key.Escape); click("a.txt"); until("a's name opens it") { opened == listOf("a.txt") }
    }

    @Test fun `every tile of the grid shows its circle in its corner, and a press on it ticks`() = stage(mapOf("browse.view" to "grid")) {
        move(Offset(100f, 700f))
        for (n in listOf("Folder", "a.txt", "b.txt")) assertTrue("$n's circle is drawn", ink(place("Select $n")) > 20)
        shot("tick-seen-grid")
        click(place("Select a.txt").center); until("a is ticked") { shows("1 selected") }
        click(place("Select Folder").center); assertTrue(shows("2 selected")); assertEquals(emptyList<String>(), opened)
    }

    @Test fun `a narrow window's rows, as a phone's, show it too`() = stage(w = 520) {
        assertTrue(ink(place("Select a.txt")) > 20)
        click(place("Select a.txt").center); until("a is ticked") { shows("1 selected") }; assertEquals(emptyList<String>(), opened)
    }
}
