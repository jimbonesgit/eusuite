package com.eumeter.eumessages

import com.eumeter.eumessages.TilePlacement.Cell
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TilePlacementTest {
    private fun overlap(a: Cell, b: Cell) =
        a.col < b.col + b.colSpan && a.col + a.colSpan > b.col && a.row < b.row + b.rowSpan && a.row + a.rowSpan > b.row

    @Test fun theOldGridCarriesOverPlaceForPlace() {
        // old 4 columns: [1][1][2 wide] / [2x2][1][1] / under the 2x2's second row: [1][1]
        val cells = TilePlacement.legacy(listOf(1, 1, 2, 4, 1, 1, 1, 1))
        assertEquals(Cell(0, 0, 2, 3), cells[0])
        assertEquals(Cell(2, 0, 2, 3), cells[1])
        assertEquals(Cell(4, 0, 4, 3), cells[2])
        assertEquals(Cell(0, 3, 4, 6), cells[3])
        assertEquals(Cell(4, 3, 2, 3), cells[4])
        assertEquals(Cell(6, 3, 2, 3), cells[5])
        assertEquals(Cell(4, 6, 2, 3), cells[6])
        assertEquals(Cell(6, 6, 2, 3), cells[7])
        for (i in cells.indices) for (j in i + 1 until cells.size) assertFalse("$i/$j overlap", overlap(cells[i], cells[j]))
    }

    @Test fun anArrivalTakesTheFirstFreePlace() {
        val placed = listOf(Cell(0, 0), Cell(4, 0))
        assertEquals(Cell(2, 0), TilePlacement.arrival(placed))
        assertEquals(Cell(0, 3), TilePlacement.arrival(listOf(Cell(0, 0), Cell(2, 0), Cell(4, 0), Cell(6, 0))))
    }

    @Test fun unplacedTilesFlowAndOverlapsAreResolved() {
        val tiles = listOf(
            Tile(1, "conv", "1", 0, 0), Tile(2, "conv", "2", 0, 0),   // the same cell (one was hidden while the other moved)
            Tile(3, "conv", "3"),                                      // no cell yet
        )
        val p = TilePlacement.place(tiles)
        assertEquals(Cell(0, 0), p[1])
        val all = p.values.toList()
        for (i in all.indices) for (j in i + 1 until all.size) assertFalse(overlap(all[i], all[j]))
    }

    @Test fun aDropBumpsWhatItCovers() {
        val placed = mapOf(1L to Cell(0, 0), 2L to Cell(2, 0))
        val ch = TilePlacement.dropped(placed, 1, 2, 0)
        assertEquals(Cell(2, 0), ch[1])
        val moved = ch[2]!!
        assertFalse(overlap(moved, ch[1]!!))
    }

    @Test fun pickedResizeTogetherWithoutOverlap() {
        val placed = mapOf(1L to Cell(0, 0), 2L to Cell(2, 0), 3L to Cell(4, 0))
        val ch = TilePlacement.resizedAll(placed, listOf(1L, 2L), 4, 6)
        val after = placed + ch
        assertEquals(4, after.getValue(1).colSpan); assertEquals(6, after.getValue(2).rowSpan)
        val all = after.values.toList()
        for (i in all.indices) for (j in i + 1 until all.size) assertFalse(overlap(all[i], all[j]))
    }

    @Test fun aDropOnItsOwnCellChangesNothing() {
        assertTrue(TilePlacement.dropped(mapOf(1L to Cell(0, 0)), 1, 0, 0).isEmpty())
    }

    @Test fun pagesAreEumetersEachTileOnItsOwnAndTheEdgeCarriesToTheNext() {
        val placed = mapOf(1L to Cell(0, 0), 2L to Cell(2, 0))
        assertEquals(listOf(0), TilePlacement.pages(placed))
        // carried right: a new page, its first free place
        val ch = TilePlacement.movedToPage(placed, 2, +1)
        assertEquals(mapOf(2L to Cell(0, 0, page = 1)), ch)
        val after = placed + ch
        assertEquals(listOf(0, 1), TilePlacement.pages(after))
        // the same cell on two pages is no overlap; a drop bumps only its own page
        val p = TilePlacement.place(listOf(Tile(1, "conv", "1", 0, 0), Tile(2, "conv", "2", 0, 0, page = 1)))
        assertEquals(Cell(0, 0), p[1]); assertEquals(Cell(0, 0, page = 1), p[2])
        assertEquals(mapOf(2L to Cell(2, 0, page = 1)), TilePlacement.dropped(p, 2, 2, 0))
        // an arrival lands on the page it is given; carried left past the first page: a new page before it
        assertEquals(Cell(2, 0, page = 1), TilePlacement.arrival(p.values, page = 1))
        assertEquals(-1, TilePlacement.movedToPage(after, 1, -1).getValue(1).page)
    }
}
