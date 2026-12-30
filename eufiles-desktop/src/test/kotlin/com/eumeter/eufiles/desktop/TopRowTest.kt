package com.eumeter.eufiles.desktop

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.datatransfer.Clipboard
import java.io.File
import kotlin.math.abs

/** THE ROWS OVER A FOLDER'S LIST (Jim, 2026-12-29): the everyday buttons, the circle that ticks all, the path clicked into text. */
class TopRowTest {
    private val names = listOf("a.txt", "b.txt", "c.txt")
    private fun stage(w: Int = 1400, board: Clipboard? = null, act: suspend Stage.() -> Unit) = Stage.play("Docs/Inner", w = w, board = board, set = { home ->
        File(home, "Docs/Inner").mkdirs(); names.forEach { File(home, "Docs/Inner/$it").writeText("x") } }, act = act)

    @Test fun `New folder, New file and Copy location stand in the row of Arrange, and make a folder`() = stage {
        val row = place("Arrange tiles").center.y
        for (n in listOf("New folder", "New file", "Copy location")) assertEquals("$n is in Arrange's row", row, place(n).center.y, 4f)
        shot("top-row")
        click("New folder"); until("the name is asked") { shows("Make") }
        write("Made here"); click("Make"); until("it is made") { File(home, "Docs/Inner/Made here").isDirectory }
    }

    @Test fun `a narrow window's row stays as it was`() = stage(w = 700) { assertFalse(words().toString(), shows("New folder") || shows("Copy location")) }

    @Test fun `the circle over the circles ticks all, and lets all go`() = stage {
        val all = place("Select all"); val one = place("Select a.txt")
        assertTrue("over the rows' circles: $all $one", abs(all.center.x - one.center.x) < 1.5f && all.bottom <= one.top)
        click(all.center); until("all are ticked") { shows("3 selected") }
        shot("all-ticked")
        click(Offset(all.center.x, place("Selected").center.y)); until("none is ticked") { shows("Select a.txt") && shows("Select b.txt") && !shows("3 selected") }
        // one let go by itself: the one above is empty again, and ticks the rest
        click(place("Select all").center); until("all again") { shows("3 selected") }
        click(place("Selected", 1).center); until("two") { shows("2 selected") }
        assertTrue(shows("Select a.txt"))
        assertEquals(emptyList<String>(), opened)
    }

    @Test fun `a click on the place you are in gives its path, all picked, and Escape the crumbs back`() = stage {
        val top = place("eufiles' top").center.y
        val here = (0..5).mapNotNull { find("Inner", it) }.first { abs(it.center.y - top) < 6f }
        click(here.center)
        val path = File(home, "Docs/Inner").absolutePath
        until("the whole path is picked") { selection() == (0 to path.length) }
        key(Key.Escape); until("the crumbs are back") { selection() == null && shows("eufiles' top") }
        // the empty end beside it does the same, and a press on the folder puts it away
        click(Offset(1350f, top)); until("picked again") { selection() == (0 to path.length) }
        click(Offset(900f, 700f)); until("away") { selection() == null }
    }

    /** An empty folder's page: its own buttons, under its "Nothing here.", take the press (the list lay over them and took it). */
    @Test fun `an empty folder's New folder makes one, and Show hidden files shows them`() = Stage.play("Docs/Empty", w = 700, set = { File(it, "Docs/Empty").mkdirs(); File(it, "Docs/Empty/.quiet").writeText("x") }) {
        until("it says so") { shows("New folder") }
        click("New folder"); until("the name is asked") { shows("Make") }
        key(Key.Escape); until("away") { !shows("Make") }
        click("Show hidden files"); until("the hidden one is there") { shows(".quiet") }
    }
}
