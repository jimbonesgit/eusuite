package com.eumeter.ui.filesmanager

import com.eumeter.ui.files.core.RecordMap
import com.eumeter.ui.files.core.RecordNav
import com.eumeter.ui.grid.GRID_COLUMNS
import org.junit.Assert.assertEquals
import org.junit.Test

/** eufiles' record navigator as a grid, and eumeter's places in home's order. Fixture records only. */
class RecordGridTest {

    private fun row(key: String, kind: RecordNav.RowKind = RecordNav.RowKind.THING) = RecordNav.Row(key, kind, key, emptyList())

    @Test fun rowsFlowFourToARowAndAFoldTakesARowOfItsOwn() {
        val rows = listOf(row("a"), row("b"), row("c"), row("d"), row("e"), row("g", RecordNav.RowKind.GROUP), row("f"))
        val boxes = recordGridBoxes(rows)
        assertEquals(rows.indices.map { it.toLong() }, boxes.map { it.id })
        // four 2×3 tiles to a row, in order
        assertEquals(listOf(0 to 0, 2 to 0, 4 to 0, 6 to 0, 0 to 3), boxes.take(5).map { it.col to it.row })
        assertEquals(FolderLayout.SPAN to FolderLayout.ROWS, boxes[0].colSpan to boxes[0].rowSpan)
        // the fold's header: a fresh line, the grid's width, one row
        assertEquals(listOf(0, 6, GRID_COLUMNS, 1), boxes[5].let { listOf(it.col, it.row, it.colSpan, it.rowSpan) })
        // after it, the flow starts again at the left
        assertEquals(0 to 7, boxes[6].col to boxes[6].row)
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
        assertEquals(listOf("Zebra.md", "Band", "Work", "Mid plan-tmid.md", "Apple.md", "Orphan.md"), ordered)
    }
}
