package com.eumeter.ui.filesmanager

import com.eumeter.ui.filesmanager.FolderLayout.Cell
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderLayoutTest {
    private val abc = listOf("a", "b", "c", "d", "e", "f")

    @Test fun `nobody arranged it - it flows four to a row in the folder's order`() {
        val p = FolderLayout.place(abc, emptyMap())
        assertEquals(listOf(Cell(0, 0), Cell(2, 0), Cell(4, 0), Cell(6, 0), Cell(0, 1), Cell(2, 1)), abc.map { p.getValue(it) })
        assertEquals(2, FolderLayout.rows(p))
        assertEquals(0, FolderLayout.rows(FolderLayout.place(emptyList(), emptyMap())))
    }

    @Test fun `arranged tiles keep their cells, the rest fill the free ones from the top`() {
        val p = FolderLayout.place(abc, mapOf("e" to Cell(0, 0), "f" to Cell(4, 3)))
        assertEquals(Cell(0, 0), p["e"]); assertEquals(Cell(4, 3), p["f"])
        assertEquals(listOf(Cell(2, 0), Cell(4, 0), Cell(6, 0), Cell(0, 1)), listOf("a", "b", "c", "d").map { p.getValue(it) })
    }

    @Test fun `a file that appears takes the first free cell, one that goes frees its own - arranged tiles never move`() {
        val arranged = mapOf("c" to Cell(6, 2))
        val before = FolderLayout.place(listOf("a", "b", "c"), arranged)
        val after = FolderLayout.place(listOf("a", "b", "c", "new"), arranged)
        assertEquals(before["c"], after["c"]); assertEquals(Cell(4, 0), after["new"])
        val gone = FolderLayout.place(listOf("b", "c"), arranged)
        assertEquals(Cell(0, 0), gone["b"]); assertEquals(Cell(6, 2), gone["c"])
        // an arrangement entry for a name not there is ignored, not placed
        assertNull(FolderLayout.place(listOf("b"), arranged)["c"])
    }

    @Test fun `a tile dropped back where it stood is no move - nothing to store, nothing to say`() {
        // a flowing tile picked up and put down on its own cell: the stored map would differ, the grid wouldn't
        val back = FolderLayout.move(abc, emptyMap(), "b", Cell(2, 0))
        assertTrue(back.isNotEmpty())
        assertTrue(!FolderLayout.changes(abc, emptyMap(), back))
        // an arranged tile put back on its cell
        val arr = mapOf("f" to Cell(0, 0))
        assertTrue(!FolderLayout.changes(abc, arr, FolderLayout.move(abc, arr, "f", Cell(0, 0))))
        // a real move is one
        assertTrue(FolderLayout.changes(abc, emptyMap(), FolderLayout.move(abc, emptyMap(), "f", Cell(0, 0))))
    }

    @Test fun `moving stores only the mover - unarranged tiles flow around it`() {
        val m = FolderLayout.move(abc, emptyMap(), "f", Cell(0, 0))
        assertEquals(mapOf("f" to Cell(0, 0)), m)
        val p = FolderLayout.place(abc, m)
        assertEquals(Cell(2, 0), p["a"])
    }

    @Test fun `a drop on an arranged tile bumps it to the nearest free cell (eumeter's rule) and stores both`() {
        val m1 = FolderLayout.move(abc, emptyMap(), "a", Cell(2, 1))
        val m2 = FolderLayout.move(abc, m1, "b", Cell(2, 1))
        assertEquals(Cell(2, 1), m2["b"])
        // the nearest free cell among the arranged: straight above
        assertEquals(Cell(2, 0), m2["a"])
    }

    @Test fun `out of the grid is clamped in, half steps allowed as on eumeter's home`() {
        assertEquals(mapOf("a" to Cell(6, 0)), FolderLayout.move(abc, emptyMap(), "a", Cell(9, -3)))
        assertEquals(Cell(3, 0), FolderLayout.move(abc, emptyMap(), "a", Cell(3, 0))["a"])
        // two arranged on the same cell (stored on another width, or by hand): the later one is moved, never stacked
        val p = FolderLayout.place(listOf("a", "b"), mapOf("a" to Cell(0, 0), "b" to Cell(0, 0)))
        assertTrue(p["a"] != p["b"])
    }

    @Test fun `a move tidies names that have gone`() {
        val m = FolderLayout.move(listOf("a", "b"), mapOf("gone" to Cell(0, 3), "b" to Cell(2, 2)), "a", Cell(0, 0))
        assertEquals(setOf("a", "b"), m.keys)
    }

    @Test fun `stored as text and read back - nothing stored for an empty arrangement`() {
        val m = mapOf("a b.txt" to Cell(2, 0), "ü,odd" to Cell(4, 7))
        assertEquals(m, FolderLayout.decode(FolderLayout.encode(m)))
        assertNull(FolderLayout.encode(emptyMap()))
        assertEquals(emptyMap<String, Cell>(), FolderLayout.decode("garbage\n1,x\tname\n"))
    }

    @Test fun `ten thousand photos place quickly`() {
        val names = (0 until 10_000).map { "IMG_%05d.jpg".format(it) }
        val t = System.nanoTime()
        val p = FolderLayout.place(names, mapOf("IMG_09999.jpg" to Cell(0, 0)))
        assertEquals(10_000, p.size)
        assertTrue((System.nanoTime() - t) / 1_000_000 < 2_000)
    }
}
