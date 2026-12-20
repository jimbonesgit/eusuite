package com.eumeter.eufiles.desktop

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * SOMEWHERE TO CLICK THAT ONLY SELECTS, with a real pointer (Jim, 2026-12-17: "there should be somewhere to click once that
 * doesnt open as select, like anormal file browser, i like the one click open for clicking on filename or whatever direct").
 */
class SelectTest {
    private fun stage(prefs: Map<String, String> = emptyMap(), act: suspend Stage.() -> Unit) = Stage.play("Docs", w = 1200, prefs = prefs, set = { home ->
        File(home, "Docs/Folder").mkdirs(); File(home, "Docs/Folder/inside.txt").writeText("x")
        listOf("a.txt", "b.txt", "c.txt", "d.txt").forEach { File(home, "Docs/$it").writeText("x") }
    }, act = act)
    /** On [name]'s row, under the Size heading; or the empty part of the Name column. */
    private fun Stage.rest(name: String, x: Float = place("Size").center.x) = Offset(x, place(name).center.y)

    @Test fun `in a list a click on the name opens, and one anywhere else on the row only selects`() = stage {
        click(rest("a.txt")); until("a is selected") { shows("1 selected") }; assertEquals(emptyList<String>(), opened)
        // the empty part of the Name column, the type, the date: each selects that row alone, and the rows stay where they are
        val y = place("c.txt").top
        for (x in listOf(place("Size").left - 60, place("Type").center.x, place("Modified").center.x)) {
            click(rest("b.txt", x)); assertTrue(words().toString(), shows("1 selected")) }
        assertEquals("selecting moves nothing under the pointer", y, place("c.txt").top, 0f)
        // the folder's row: selected, not entered; its name enters it
        click(rest("Folder")); assertTrue(shows("1 selected")); assertFalse(shows("inside.txt"))
        click("b.txt"); until("b opens") { opened == listOf("b.txt") }
        click("Folder"); until("the folder opens") { shows("inside.txt") }
    }

    @Test fun `Ctrl adds and takes away, Shift takes a run, a plain click starts over`() = stage {
        click(rest("a.txt")); click(rest("c.txt"), ctrl = true); assertTrue(shows("2 selected"))
        click(rest("c.txt"), ctrl = true); assertTrue(shows("1 selected"))
        click(rest("a.txt")); click(rest("d.txt"), shift = true); assertTrue(words().toString(), shows("4 selected"))
        click(rest("b.txt")); assertTrue("it alone: " + words(), shows("1 selected"))
        assertEquals(emptyList<String>(), opened)
        // the arrows take the one selected with them, Enter opens it, and its details are reachable
        key(Key.DirectionDown); assertTrue(shows("1 selected")); key(Key.Enter); settle(300); assertEquals(listOf("c.txt"), opened)
        key(Key.I, ctrl = true); until("c's details") { words().any { it.endsWith("/c.txt") } }
    }

    /** Jim, 2026-12-20: "make the area on the left tickable instead of click to open". */
    @Test fun `the left side of a row ticks it, one after another, with no Select first`() = stage {
        fun left(n: String) = Offset(place(n).left - 24, place(n).center.y)
        click(left("a.txt")); until("a") { shows("1 selected") }; shot("tick-list")
        click(left("c.txt")); assertTrue(words().toString(), shows("2 selected"))
        // the very edge of the row ticks as well; a folder is ticked, not entered; a second click takes the tick away
        click(Offset(place("Folder").left - 44, place("Folder").center.y)); assertTrue(shows("3 selected")); assertFalse(shows("inside.txt"))
        click(left("c.txt")); assertTrue(shows("2 selected"))
        // Shift takes the run from the last one ticked, Ctrl on the name itself only ticks
        click(left("a.txt")); click(left("a.txt")); click(left("c.txt"), shift = true); assertTrue(words().toString(), shows("4 selected"))
        click(place("d.txt").center, ctrl = true); assertTrue(shows("5 selected"))
        click(place("Folder").center, ctrl = true); assertTrue(shows("4 selected")); assertFalse(shows("inside.txt"))
        assertEquals("nothing was opened", emptyList<String>(), opened)
        key(Key.Escape); click("a.txt"); until("its name opens it") { opened == listOf("a.txt") }
    }

    @Test fun `a narrow list ticks on the left too, and a tile by its circle`() {
        Stage.play("Docs", w = 520, set = { h -> File(h, "Docs").mkdirs(); listOf("a.txt", "b.txt").forEach { File(h, "Docs/$it").writeText("x") } }) {
            click(Offset(place("a.txt").left - 30, place("a.txt").center.y + 8)); until("a") { shows("1 selected") }
            click(Offset(8f, place("b.txt").center.y)); assertTrue(words().toString(), shows("2 selected")); assertEquals(emptyList<String>(), opened)
        }
        stage(mapOf("browse.view" to "grid")) {
            // the tile's top left: found from its picture, which stands over the name
            val n = place("a.txt"); move(n.center); settle(200); shot("tick-grid")
            val circle = generateSequence(n.center.x) { it - 6 }.takeWhile { it > 0 }.firstNotNullOfOrNull { x ->
                var hit: Offset? = null; for (dy in 20..110 step 10) { val p = Offset(x, n.top - dy); click(p); if (shows("1 selected") && opened.isEmpty()) { hit = p; break }; if (opened.isNotEmpty()) (opened as java.util.concurrent.CopyOnWriteArrayList<String>).clear() }; hit }
            assertTrue("the circle or the margin ticks", circle != null)
        }
    }

    @Test fun `two clicks beside the name open it, once`() = stage {
        val p = rest("a.txt"); click(p); click(p, soon = true); until("a opens") { opened == listOf("a.txt") }; settle(500); assertEquals(1, opened.size)
    }

    @Test fun `a drag beside the names draws the box, one from a name or from what is selected does not`() = stage {
        drag(rest("a.txt"), rest("c.txt") + Offset(40f, 0f)); until("a to c") { shows("3 selected") }; assertEquals(emptyList<String>(), opened)
        // from what is selected, the files are what is dragged: the selection stays
        drag(rest("b.txt"), rest("d.txt") + Offset(40f, 0f)); assertTrue(words().toString(), shows("3 selected"))
        key(Key.Escape); drag(place("a.txt").center, rest("c.txt")); assertFalse(words().toString(), words().any { it.endsWith(" selected") })
    }

    @Test fun `a button on the row is only itself`() = stage {
        click(rest("a.txt")); val dots = place("More for c.txt").center
        // dragged from the ⋮: no box, no file, and the menu isn't opened by it either
        drag(dots, Offset(700f, 700f)); assertTrue(words().toString(), shows("1 selected"))
        assertEquals(emptyList<String>(), opened)
    }

    @Test fun `the pointer says which is which`() = stage {
        move(place("a.txt").center); assertEquals(PointerIcon.Hand, pointer)
        move(rest("a.txt")); assertFalse(pointer == PointerIcon.Hand)
    }

    @Test fun `a mouse button held a while before it lets go is still one click`() = stage {
        val p = place("a.txt").center
        at(PointerEventType.Move, p); at(PointerEventType.Press, p, PointerButton.Primary, true); settle(900)
        at(PointerEventType.Release, p, PointerButton.Primary); settle(200)
        assertEquals(listOf("a.txt"), opened); assertFalse(words().any { it.endsWith(" selected") })
    }

    @Test fun `in the grid a tile's margin selects and its name or picture opens`() = stage(mapOf("browse.view" to "grid")) {
        fun margin(n: String) = place(n).let { Offset(it.center.x - 110, it.center.y) }
        click(margin("a.txt")); until("a is selected") { shows("1 selected") }
        click(margin("c.txt"), ctrl = true); assertTrue(shows("2 selected")); assertEquals(emptyList<String>(), opened)
        click(margin("b.txt")); assertTrue(shows("1 selected"))
        key(Key.Escape); click("a.txt"); until("a opens") { opened == listOf("a.txt") }
        click(place("c.txt").let { Offset(it.center.x, it.top - 30) }); until("c's picture opens it") { opened == listOf("a.txt", "c.txt") }
        // from one tile's margin, the box
        drag(margin("a.txt"), margin("b.txt") + Offset(30f, 4f)); until("a and b") { words().any { it.endsWith(" selected") } }
        click("Folder"); until("the folder opens or is ticked") { shows("inside.txt") || words().any { it.endsWith(" selected") } }
    }

    @Test fun `where opening takes two clicks, one on the name selects as it did`() = stage(mapOf("click.files" to "2", "click.folders" to "2")) {
        click("a.txt"); assertTrue(shows("1 selected")); assertEquals(emptyList<String>(), opened)
        move(place("b.txt").center); assertFalse("no hand where it doesn't open", pointer == PointerIcon.Hand)
        click("b.txt"); click(place("b.txt").center, soon = true); until("b opens") { opened == listOf("b.txt") }
    }
}
