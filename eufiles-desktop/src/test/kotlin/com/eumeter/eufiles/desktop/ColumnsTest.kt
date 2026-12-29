package com.eumeter.eufiles.desktop

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * THE LIST'S COLUMNS, with a real pointer (Jim, 2026-12-17: "cant resize column more than a limited amount, and while
 * dragging its also holding left click like draggin a highlight box which it shouldnt").
 */
class ColumnsTest {
    private val files = listOf("a.txt", "b.txt", "c.txt", "d.txt", "e.txt")
    private fun stage(act: suspend Stage.() -> Unit) = Stage.play("Docs", w = 1200, set = { home -> files.forEach { File(home, "Docs/$it").apply { parentFile.mkdirs(); writeText("x") } } }, act = act)
    /** The line between Size and Type: where the Type heading's column starts (its words stand 8 in). */
    private fun Stage.edge() = place("Type").let { Offset(it.left - 8, it.center.y) }
    private fun Stage.width(c: String) = lib.pref("list.columns").orEmpty().split(',').firstOrNull { it.startsWith("$c:") }?.substringAfter(':')?.toInt()

    @Test fun `a column gets as wide as it is dragged, again and again, and the rest is a scroll away`() = stage {
        val from = edge()
        drag(from, Offset(1_190f, from.y))
        assertEquals("as far as the pointer went", 96 + (1_190 - from.x).toInt(), width("SIZE"))
        assertEquals("the edge is under the pointer", 1_190f, edge().x, 2f)
        // wider than the window now: taken again further left, it goes on getting wider
        val name = place("Size").left
        drag(Offset(1_190f, from.y), Offset(800f, from.y)); drag(Offset(800f, from.y), Offset(1_190f, from.y))
        assertEquals(96 + (1_190 - from.x).toInt(), width("SIZE")); assertEquals(name, place("Size").left, 1f)
        assertFalse("Modified is past the window's edge", shows("Modified"))
        // the bar under the list brings it in, headings and rows together
        drag(Offset(300f, 793f), Offset(1_100f, 793f))
        assertTrue("now it is seen: " + place("Modified"), place("Modified").right < 1_200f)
        assertEquals("the rows went with it", place("Type").left - 16, place("1 B").right, 2f)
    }

    /** Opened maximised, the window is made large while its folder is first drawn: the rows' columns stayed as narrow as the window had been. */
    @Test fun `the rows keep to their headings when the window grows, whenever it does`() {
        for (at in 0..40 step 2) Stage.play("Docs", w = 1600, h = 968, grows = androidx.compose.ui.unit.IntSize(1100, 820) to at,
            set = { home -> repeat(60) { File(home, "Docs/file %02d.txt".format(it)).apply { parentFile.mkdirs(); writeText("x") } } }) {
            assertEquals("grown after $at pictures", place("Type").left - 16, place("1 B").right, 2f)
        }
    }

    @Test fun `a double click on an edge gives the usual widths back`() = stage {
        val from = edge(); drag(from, from + Offset(120f, 0f)); assertEquals(216, width("SIZE"))
        val e = edge(); click(e); click(e, soon = true); assertEquals(null, lib.pref("list.columns"))
    }

    @Test fun `while an edge is dragged nothing else takes the press`() = stage {
        // one thing picked: a press that is the edge's leaves it as it is, and no box is drawn over the rows
        click(place("b.txt").center, ctrl = true); until("one is selected") { shows("1 selected") }
        val from = edge()
        drag(from, Offset(from.x + 200, place("e.txt").center.y), hold = true)
        assertTrue("no box over the rows: " + words(), shows("1 selected"))
        at(androidx.compose.ui.input.pointer.PointerEventType.Release, Offset(from.x + 200, place("e.txt").center.y), androidx.compose.ui.input.pointer.PointerButton.Primary); settle(200)
        assertTrue("the selection stays: " + words(), shows("1 selected"))
        assertEquals(296, width("SIZE"))
        assertEquals("nothing was sorted", null, lib.pref("browse.sort"))
        // an edge only pressed: the same
        click(edge()); assertTrue(shows("1 selected")); assertEquals(null, lib.pref("browse.sort"))
        // a heading's click sorts, and only sorts
        click("Type"); assertEquals("KIND", lib.pref("browse.sort")); assertTrue("a heading puts nothing down", shows("1 selected"))
        assertFalse(shows("5 selected"))
    }

    @Test fun `a drag on empty space still draws its box, and a click there puts the selection down`() = stage {
        val below = Offset(600f, 700f)
        drag(below, place("d.txt").center)
        until("d and e are picked") { shows("2 selected") }
        click(below); assertFalse(shows("2 selected"))
    }
}
