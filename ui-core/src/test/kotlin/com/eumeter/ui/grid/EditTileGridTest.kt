package com.eumeter.ui.grid

import org.junit.Assert.assertEquals
import org.junit.Test

/** The pure parts of the shared edit grid (EditTileGrid) — eumeter's rules, as they were in its HomeScreen. */
class EditTileGridTest {
    @Test fun `pills by tile shape - corners only when both spans are bigger than one`() {
        assertEquals(EditPills.CORNERS, editPillsFor(2, 2))
        assertEquals(EditPills.CORNERS, editPillsFor(4, 3))
        assertEquals(EditPills.ROW, editPillsFor(2, 1))
        assertEquals(EditPills.COLUMN, editPillsFor(1, 2))
        assertEquals(EditPills.NONE, editPillsFor(1, 1))
    }

    @Test fun `the bump preview is the drop's own displacement`() {
        val boxes = listOf(
            GridEdit.Box(1, 0, 0, 2, 2),
            GridEdit.Box(2, 2, 0, 2, 2),
            GridEdit.Box(3, 4, 0, 2, 2),
        )
        val bump = bumpFor(3, 0, 0, 2, 2, boxes)
        assertEquals(
            GridEdit.displacementsFor(3, 0, 0, 2, 2, boxes).map { (id, c, r) -> GridBump(id, c, r) },
            bump,
        )
        assertEquals(listOf(1L), bump.map { it.id })
        assertEquals(emptyList<GridBump>(), bumpFor(3, 0, 4, 2, 2, boxes))
    }

    @Test fun `the pick hold is eumeter's`() = assertEquals(450L, PICK_HOLD_MS)
}
