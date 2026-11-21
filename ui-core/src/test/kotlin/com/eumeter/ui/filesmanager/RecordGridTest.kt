package com.eumeter.ui.filesmanager

import com.eumeter.ui.files.core.RecordMap
import com.eumeter.ui.files.core.RecordNav
import com.eumeter.ui.grid.GRID_COLUMNS
import org.junit.Assert.assertEquals
import org.junit.Test

/** eufiles' record navigator as a grid, and eumeter's places in home's order. Fixture records only. */
class RecordGridTest {

    private fun row(key: String, kind: RecordNav.RowKind = RecordNav.RowKind.THING) = RecordNav.Row(key, kind, key, emptyList())

    /** The grid is the house with what's inside (§7.4): large tiles, two to a row; a kind's header on its own row. */
    @Test fun rowsFlowTwoToARowAndEachKindsHeaderTakesARowOfItsOwn() {
        val rows = listOf(row("Cabinets", RecordNav.RowKind.SECTION), row("a", RecordNav.RowKind.CABINET), row("b", RecordNav.RowKind.CABINET),
            row("c", RecordNav.RowKind.CABINET), row("Notes", RecordNav.RowKind.SECTION), row("d"), row("On home only", RecordNav.RowKind.GROUP), row("e"))
        val boxes = recordGridBoxes(rows)
        assertEquals(rows.indices.map { it.toLong() }, boxes.map { it.id })
        // the header: the grid's width, one row
        assertEquals(listOf(0, 0, GRID_COLUMNS, 1), boxes[0].let { listOf(it.col, it.row, it.colSpan, it.rowSpan) })
        // two large tiles to a row, in order
        assertEquals(listOf(0 to 1, TILE_SPAN to 1, 0 to 1 + TILE_ROWS), boxes.subList(1, 4).map { it.col to it.row })
        assertEquals(TILE_SPAN to TILE_ROWS, boxes[1].colSpan to boxes[1].rowSpan)
        assertEquals(GRID_COLUMNS, 2 * TILE_SPAN)
        // the next kind starts a fresh line after the half-filled one
        assertEquals(0 to 1 + 2 * TILE_ROWS, boxes[4].col to boxes[4].row)
        assertEquals(0 to 2 + 2 * TILE_ROWS, boxes[5].col to boxes[5].row)
        // the folded controls' header, then its tile
        assertEquals(GRID_COLUMNS, boxes[6].colSpan)
        assertEquals(0, boxes[7].col)
        // nothing overlaps
        val cells = boxes.flatMap { b -> (b.col until b.col + b.colSpan).flatMap { c -> (b.row until b.row + b.rowSpan).map { c to it } } }
        assertEquals(cells.size, cells.toSet().size)
    }

    private fun thing(uid: String, name: String, drawer: String? = null, record: String = "") =
        RecordMap.Thing(uid, name, "NOTE", false, drawer, 1, 1, 1, 1, false, record)

    private fun spot(page: Int, row: Int, col: Int) = RecordMap.Spot(page, row, col, 1)

    @Test fun eumetersPlacesComeInHomesOrderNotByName() {
        val m = RecordMap.Model(
            things = listOf(thing("t-zebra", "Zebra"), thing("t-apple", "Apple"), thing("t-mid", "Mid: plan")),
            cabinets = listOf(RecordMap.Cabinet("c-work", "Work", null, "", 1)),
            rooms = listOf(RecordMap.Room("r-band", "Band", "rooms/Band", false, false, null, 1)),
            removed = emptyList(),
            tiles = mapOf(
                "t-zebra" to mapOf("home" to spot(0, 0, 0)),
                "t-mid" to mapOf("home" to spot(0, 4, 0)),
                "t-apple" to mapOf("home" to spot(1, 0, 0)),
            ),
            cabinetDoors = mapOf("c-work" to spot(0, 2, 0)),
            roomDoors = mapOf("r-band" to spot(0, 0, 4)),
        )
        fun note(name: String) = Item(Loc("note:", "home/$name"), name, false)
        val listed = listOf(
            note("Apple.md"),
            note("Mid plan-tmid.md"),                // "Mid: plan" made safe, with its uid's suffix (a twin's name)
            note("Orphan.md"),                       // no note of that name: after, as listed
            Item(Loc("eumeter:", "c-work"), "Work", true),
            Item(Loc("eumeter:Band", ""), "Band", true),
            note("Zebra.md"),
        )
        val ordered = Virtual.homeOrder(m, "", null, listed).map { it.name }
        // by kind since 2026-11-21 (the ways deeper first: cabinets, rooms), home's order inside each kind
        assertEquals(listOf("Work", "Band", "Zebra.md", "Mid plan-tmid.md", "Apple.md", "Orphan.md"), ordered)
    }
}
