package com.eumeter.ui.filesmanager

import com.eumeter.ui.filesmanager.FolderLayout.Cell
import com.eumeter.ui.grid.GridEdit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderLayoutTest {
    private val abc = listOf("a", "b", "c", "d", "e", "f")
    private val R = FolderLayout.ROWS

    @Test fun `nobody arranged it - it flows four to a row in the folder's order, eumeter-sized tiles`() {
        val p = FolderLayout.place(abc, emptyMap())
        assertEquals(listOf(Cell(0, 0), Cell(2, 0), Cell(4, 0), Cell(6, 0), Cell(0, R), Cell(2, R)), abc.map { p.getValue(it) })
        assertEquals(2 * R, FolderLayout.rows(p))
        assertEquals(0, FolderLayout.rows(FolderLayout.place(emptyList(), emptyMap())))
    }

    @Test fun `arranged tiles keep their cells, the rest fill the free ones from the top`() {
        val p = FolderLayout.place(abc, mapOf("e" to Cell(0, 0), "f" to Cell(4, 9)))
        assertEquals(Cell(0, 0), p["e"]); assertEquals(Cell(4, 9), p["f"])
        assertEquals(listOf(Cell(2, 0), Cell(4, 0), Cell(6, 0), Cell(0, R)), listOf("a", "b", "c", "d").map { p.getValue(it) })
    }

    @Test fun `a file that appears takes the first free cell, one that goes frees its own - arranged tiles never move`() {
        val arranged = mapOf("c" to Cell(6, 6))
        val before = FolderLayout.place(listOf("a", "b", "c"), arranged)
        val after = FolderLayout.place(listOf("a", "b", "c", "new"), arranged)
        assertEquals(before["c"], after["c"]); assertEquals(Cell(4, 0), after["new"])
        val gone = FolderLayout.place(listOf("b", "c"), arranged)
        assertEquals(Cell(0, 0), gone["b"]); assertEquals(Cell(6, 6), gone["c"])
        // an arrangement entry for a name not there is ignored, not placed
        assertNull(FolderLayout.place(listOf("b"), arranged)["c"])
    }

    @Test fun `a tile dropped back where it stood is no move - nothing to store, nothing to say`() {
        val shown = FolderLayout.place(abc, emptyMap())
        val back = FolderLayout.dropped(abc, shown, "b", 2, 0)
        assertTrue(back.isNotEmpty())
        assertFalse(FolderLayout.changes(abc, emptyMap(), back))
        // an arranged tile put back on its cell
        val arr = mapOf("f" to Cell(0, 0))
        assertFalse(FolderLayout.changes(abc, arr, FolderLayout.dropped(abc, FolderLayout.place(abc, arr), "f", 0, 0)))
        // a resize to the size it has is none either
        assertFalse(FolderLayout.changes(abc, emptyMap(), FolderLayout.resized(abc, shown, "a", 2, R)))
        // a real move is one
        assertTrue(FolderLayout.changes(abc, emptyMap(), FolderLayout.dropped(abc, shown, "f", 4, 2 * R)))
    }

    @Test fun `the first change pins the folder as it stands - nothing else moves on screen`() {
        val shown = FolderLayout.place(abc, emptyMap())
        // f to an empty cell below: everything else stays exactly where it was showing
        val m = FolderLayout.dropped(abc, shown, "f", 0, 3 * R)
        assertEquals(abc.toSet(), m.keys)
        val p = FolderLayout.place(abc, m)
        abc.filter { it != "f" }.forEach { assertEquals(shown[it], p[it]) }
        assertEquals(Cell(0, 3 * R), p["f"])
    }

    @Test fun `a drop on a tile bumps it as eumeter's grid does - the preview's answer is the drop's`() {
        val shown = FolderLayout.place(abc, emptyMap())
        val m = FolderLayout.dropped(abc, shown, "f", 0, 0)       // onto a
        assertEquals(Cell(0, 0), m["f"])
        // a goes where eumeter's bump preview would show it: GridEdit.displacementsFor over the same boxes
        val boxes = FolderLayout.boxes(abc, shown)
        val (id, c, r) = GridEdit.displacementsFor(abc.indexOf("f").toLong(), 0, 0, 2, R, boxes).single()
        assertEquals("a", abc[id.toInt()])
        assertEquals(Cell(c, r), m["a"])
        // and nothing lands on anything
        val cells = FolderLayout.place(abc, m).values.flatMap { t -> (0 until t.rowSpan).flatMap { dr -> (0 until t.colSpan).map { dc -> (t.col + dc) to (t.row + dr) } } }
        assertEquals(cells.size, cells.toSet().size)
    }

    @Test fun `files never join - every overlap is a bump`() {
        val shown = FolderLayout.place(abc, emptyMap())
        val boxes = FolderLayout.boxes(abc, shown)
        // the centre of b's face: on eumeter's home, a compound; here, a bump
        val s = GridEdit.ghostStateFor(0, 2, 0, 2, R, boxes, 146f, 62f, 50f, 44f, 42f, 36f, 8f)
        assertEquals(GridEdit.GhostState.DISPLACE, s)
    }

    @Test fun `a resize pushes what it now covers, and keeps the size`() {
        val shown = FolderLayout.place(abc, emptyMap())
        val m = FolderLayout.resized(abc, shown, "a", 4, R)
        assertEquals(Cell(0, 0, 4, R), m["a"])
        assertTrue(m.getValue("b").let { it.col >= 4 || it.row >= R })
        // the pick bar's "all one size"
        val all = FolderLayout.resizedAll(abc, shown, listOf("a", "b"), 1, 1)
        assertEquals(1, all.getValue("a").colSpan); assertEquals(1, all.getValue("b").rowSpan)
    }

    @Test fun `out of the grid is clamped in`() {
        val shown = FolderLayout.place(abc, emptyMap())
        assertEquals(Cell(6, 0), FolderLayout.dropped(abc, shown, "a", 9, -3)["a"])
        assertEquals(3, FolderLayout.dropped(abc, shown, "a", 3, 0).getValue("a").col)
        // two arranged on the same cell (stored on another width, or by hand): the later one is moved, never stacked
        val p = FolderLayout.place(listOf("a", "b"), mapOf("a" to Cell(0, 0), "b" to Cell(0, 0)))
        assertTrue(p["a"] != p["b"])
    }

    @Test fun `a change keeps only names that are there`() {
        val order = listOf("a", "b")
        val shown = FolderLayout.place(order, mapOf("gone" to Cell(0, 3), "b" to Cell(2, 6)))
        val m = FolderLayout.dropped(order, shown, "a", 0, 0)
        assertEquals(setOf("a", "b"), m.keys)
    }

    @Test fun `pages - a tile carried to the edge goes to the next page, or a new one, and the pages are where tiles stand`() {
        val shown = FolderLayout.place(abc, emptyMap())
        assertEquals(listOf(0), FolderLayout.pages(shown))
        val right = FolderLayout.movedToPage(abc, shown, "c", +1)
        assertEquals(Cell(0, 0, page = 1), right.getValue("c"))
        assertEquals(listOf(0, 1), FolderLayout.pages(right))
        // a new page to the left of the first, and back right onto the existing page 0's first free cell
        val left = FolderLayout.movedToPage(abc, right, "a", -1)
        assertEquals(-1, left.getValue("a").page)
        assertEquals(listOf(-1, 0, 1), FolderLayout.pages(left))
        val back = FolderLayout.movedToPage(abc, left, "a", +1)
        assertEquals(Cell(0, 0, page = 0), back.getValue("a"))
        // pages keep their own cells: placing keeps both tiles at (0,0) of their pages, and a drop bumps only its own page
        val placed = FolderLayout.place(abc, right)
        assertEquals(Cell(0, 0, page = 1), placed.getValue("c"))
        val dropped = FolderLayout.dropped(abc, placed, "c", 2, 0)
        assertEquals(Cell(2, 0, page = 1), dropped.getValue("c"))
        assertEquals(placed.getValue("b"), dropped.getValue("b"))
        assertEquals(R, FolderLayout.rows(placed, page = 1))
    }

    @Test fun `a page is stored with its tile and read back`() {
        val m = mapOf("a" to Cell(2, 0, page = 1), "b" to Cell(0, 3, 2, 3, page = -2), "c" to Cell(4, 0))
        val text = FolderLayout.encode(m)!!
        assertTrue("page 0 is stored as before: " + text, text.lines().any { it == "4,0,2,3\tc" })
        assertEquals(m, FolderLayout.decode(text))
    }

    @Test fun `stored as text and read back - nothing stored for an empty arrangement - the old one-row cells read`() {
        val m = mapOf("a b.txt" to Cell(2, 0), "ü,odd" to Cell(4, 7, 1, 2))
        assertEquals(m, FolderLayout.decode(FolderLayout.encode(m)))
        assertNull(FolderLayout.encode(emptyMap()))
        assertEquals(emptyMap<String, Cell>(), FolderLayout.decode("garbage\n1,x\tname\n"))
        // before 2026-11-20: "<col>,<row>", a row one tile tall
        assertEquals(mapOf("old" to Cell(4, 2 * R)), FolderLayout.decode("4,2\told"))
    }

    @Test fun `ten thousand photos place quickly, and a bump deep in them lands`() {
        val names = (0 until 10_000).map { "IMG_%05d.jpg".format(it) }
        val t = System.nanoTime()
        val p = FolderLayout.place(names, mapOf("IMG_09999.jpg" to Cell(0, 0)))
        assertEquals(10_000, p.size)
        assertTrue((System.nanoTime() - t) / 1_000_000 < 2_000)
        // a drop far below row 999 (GridEdit's search reaches it)
        val deep = p.getValue("IMG_08000.jpg")
        assertTrue(deep.row > 999)
        val m = FolderLayout.dropped(names, p, "IMG_00001.jpg", deep.col, deep.row)
        val bumped = m.getValue("IMG_08000.jpg")
        assertTrue(bumped != deep)
        assertTrue(bumped.row > 900)
    }
}
