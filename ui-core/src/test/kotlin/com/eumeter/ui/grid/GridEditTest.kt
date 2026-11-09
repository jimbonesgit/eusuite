package com.eumeter.ui.grid

import com.eumeter.ui.grid.GridEdit.Box
import com.eumeter.ui.grid.GridEdit.GhostState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The placement rules both platforms' edit modes share. Each case mirrors a
 * drop someone actually makes; the phone's behaviour is the spec.
 */
class GridEditTest {

    private val a = Box(1, col = 0, row = 0, colSpan = 2, rowSpan = 2)
    private val b = Box(2, col = 4, row = 0, colSpan = 2, rowSpan = 2)
    private val boxes = listOf(a, b)

    @Test
    fun `empty in-bounds cell is valid`() {
        assertEquals(
            GhostState.VALID,
            GridEdit.ghostStateFor(1, 0, 4, 2, 2, boxes),
        )
    }

    @Test
    fun `out of bounds is invalid`() {
        assertEquals(GhostState.INVALID, GridEdit.ghostStateFor(1, 7, 0, 2, 2, boxes))
        assertEquals(GhostState.INVALID, GridEdit.ghostStateFor(1, -1, 0, 2, 2, boxes))
    }

    @Test
    fun `edge overlap with one panel displaces`() {
        // Overlapping b, but with no pointer info — the safe reading.
        assertEquals(GhostState.DISPLACE, GridEdit.ghostStateFor(1, 3, 0, 2, 2, boxes))
        assertEquals(2L, GridEdit.displaceTargetFor(1, 3, 0, 2, 2, boxes))
    }

    @Test
    fun `a centre drop on one panel is a compound`() {
        // b spans cols 4-5, rows 0-1. Strides: cell 100px + 8 gap.
        val cx = 4 * 108f + (2 * 100f + 8f) / 2f
        val cy = 0 * 108f + (2 * 100f + 8f) / 2f
        assertEquals(
            GhostState.COMPOUND,
            GridEdit.ghostStateFor(
                1, 4, 0, 2, 2, boxes,
                pointerX = cx, pointerY = cy,
                colStride = 108f, rowStride = 108f,
                cellWidthPx = 100f, cellHeightPx = 100f, gapPx = 8f,
            ),
        )
    }

    @Test
    fun `spacers never compound — they displace`() {
        val spacer = Box(3, 4, 0, 2, 2, isSpacer = true)
        val cx = 4 * 108f + 104f
        assertEquals(
            GhostState.DISPLACE,
            GridEdit.ghostStateFor(
                1, 4, 0, 2, 2, listOf(a, spacer),
                pointerX = cx, pointerY = 104f,
                colStride = 108f, rowStride = 108f,
                cellWidthPx = 100f, cellHeightPx = 100f, gapPx = 8f,
            ),
        )
    }

    @Test
    fun `a one-cell tile set on a one-cell tile joins it even when the finger is off it`() {
        // Target b at (1,0); mover a (1x1) is held by its corner, so the
        // FINGER sits just outside b's box — but the TILE sits on b. The
        // drop reads the tile's centre (Jim, 2026-11-06), and that is b's.
        val boxes = listOf(
            GridEdit.Box(1L, 0, 0, 1, 1),
            GridEdit.Box(2L, 1, 0, 1, 1),
        )
        val cw = 100f; val ch = 100f; val gap = 10f; val cs = cw + gap; val rs = ch + gap
        // Grabbed 3 px in from the top-left; the finger is 3 px into the tile.
        val (px, py) = GridEdit.tileCentre(fingerX = cs * 1 + 3f, fingerY = 3f, grabX = 3f, grabY = 3f, colSpan = 1, rowSpan = 1, cellWidthPx = cw, cellHeightPx = ch, gapPx = gap)
        assertEquals(cs + cw / 2f, px)
        assertEquals(ch / 2f, py)
        val gs = GridEdit.ghostStateFor(1L, 1, 0, 1, 1, boxes, pointerX = px, pointerY = py, colStride = cs, rowStride = rs, cellWidthPx = cw, cellHeightPx = ch, gapPx = gap)
        assertEquals(GridEdit.GhostState.COMPOUND, gs)
        assertEquals(2L, GridEdit.dropTargetFor(1L, 1, 0, 1, 1, boxes, px, py, cs, rs, cw, ch, gap))
    }

    @Test
    fun `a finger on the target does not join when the tile's centre is off it`() {
        // The reverse: a 2x1 tile grabbed by its far-right edge is dragged
        // until the FINGER is over b, yet the tile's centre is left of b,
        // over free space — a brush past, not a drop on. It displaces.
        val boxes = listOf(
            GridEdit.Box(1L, 0, 2, 2, 1),
            GridEdit.Box(2L, 2, 0, 1, 1),
        )
        val cw = 100f; val ch = 100f; val gap = 10f; val cs = cw + gap; val rs = ch + gap
        val tileW = 2 * cw + gap
        // Finger at b's centre, holding the tile 5 px from its right edge.
        val (px, py) = GridEdit.tileCentre(fingerX = 2 * cs + cw / 2f, fingerY = ch / 2f, grabX = tileW - 5f, grabY = ch / 2f, colSpan = 2, rowSpan = 1, cellWidthPx = cw, cellHeightPx = ch, gapPx = gap)
        // The snapped landing footprint (cols 1-2) still overlaps b.
        val gs = GridEdit.ghostStateFor(1L, 1, 0, 2, 1, boxes, pointerX = px, pointerY = py, colStride = cs, rowStride = rs, cellWidthPx = cw, cellHeightPx = ch, gapPx = gap)
        assertEquals(GridEdit.GhostState.DISPLACE, gs)
    }

    @Test
    fun `two overlaps displace both — each to its own free cell`() {
        // Jim, 2026-10-29: "if it's over other they won't each displace".
        val c = Box(3, 2, 0, 2, 2)
        val mover = Box(9, 0, 4, 4, 2)
        val all = boxes + c + mover
        assertEquals(GhostState.DISPLACE, GridEdit.ghostStateFor(9, 1, 0, 4, 2, all))
        assertNull(GridEdit.displaceTargetFor(9, 1, 0, 4, 2, all))
        val pushes = GridEdit.displacementsFor(9, 1, 0, 4, 2, all)
        // Cols 1-4 at rows 0-1 touch a, c AND b's left column: all three go.
        assertEquals(listOf(1L, 2L, 3L), pushes.map { it.first })
        // Nobody lands under the mover or on each other.
        val taken = mutableSetOf<Pair<Int, Int>>()
        for (r in 0 until 2) for (cc in 1 until 5) taken += cc to r
        pushes.forEach { (_, col, row) ->
            for (r in 0 until 2) for (cc in 0 until 2) {
                assertEquals(false, (col + cc) to (row + r) in taken)
                taken += (col + cc) to (row + r)
            }
        }
    }

    @Test
    fun `a big panel dropped with its centre on a small drawer joins it`() {
        // The footprint covers b AND a 1x1 beside it; what the tile's
        // centre (the probe point) is on decides (Jim, 2026-10-29: "can't drop to drawer if not same
        // size already").
        val small = Box(4, col = 3, row = 0, colSpan = 1, rowSpan = 1)
        val mover = Box(9, col = 0, row = 4, colSpan = 4, rowSpan = 2)
        val all = boxes + small + mover
        val cx = 3 * 108f + 50f
        val cy = 50f
        assertEquals(
            GhostState.COMPOUND,
            GridEdit.ghostStateFor(
                9, 2, 0, 4, 2, all,
                pointerX = cx, pointerY = cy,
                colStride = 108f, rowStride = 108f,
                cellWidthPx = 100f, cellHeightPx = 100f, gapPx = 8f,
            ),
        )
        assertEquals(
            4L,
            GridEdit.dropTargetFor(
                9, 2, 0, 4, 2, all, cx, cy, 108f, 108f, 100f, 100f, 8f,
            ),
        )
    }

    @Test
    fun `a displaced panel lands on the nearest free cell`() {
        // Move a (2x2) onto b's spot: b must find the closest free cell.
        val landing = GridEdit.displacementFor(1, 4, 0, 2, 2, 2, boxes)
        // b was at (4,0); (4,0)..(5,1) now reserved by the mover; a's old
        // home is free. Nearest by Manhattan distance from (4,0):
        assertEquals(2 to 0, landing)
    }

    @Test
    fun `a displaced landing is geometry alone, so a preview and the drop agree`() {
        // The live bump preview asks from the VIEW's boxes, which carry the
        // door/spacer flags; the phone's release asks from the database's,
        // which carry none. The landing must not depend on the difference.
        val c = Box(3, col = 2, row = 0, colSpan = 2, rowSpan = 2)
        val plain = listOf(a, b, c)
        val flagged = listOf(
            a.copy(isDoor = true),
            b.copy(isSpacer = true),
            c.copy(doorInside = true),
        )
        for (col in 0..GRID_COLUMNS - 2) for (row in 0..3) {
            val tgt = GridEdit.displaceTargetFor(1, col, row, 2, 2, plain) ?: continue
            assertEquals(tgt, GridEdit.displaceTargetFor(1, col, row, 2, 2, flagged))
            val landing = GridEdit.displacementFor(1, col, row, 2, 2, tgt, plain)!!
            assertEquals(landing, GridEdit.displacementFor(1, col, row, 2, 2, tgt, flagged))
            // Asked again, the same answer: nothing in it but the boxes.
            assertEquals(landing, GridEdit.displacementFor(1, col, row, 2, 2, tgt, plain))
            // And the bumped panel never lands under the mover or on a bystander.
            val taken = GridEdit.occupiedCells(plain, except = setOf(1L, tgt))
            for (r in 0 until 2) for (cc in 0 until 2) taken.add((col + cc) to (row + r))
            val bumped = plain.first { it.id == tgt }
            for (r in 0 until bumped.rowSpan) for (cc in 0 until bumped.colSpan) {
                assertEquals(false, ((landing.first + cc) to (landing.second + r)) in taken)
            }
        }
    }

    @Test
    fun `resize pushes every overlapped panel to a free cell, in order`() {
        val c = Box(3, 2, 0, 2, 2)
        // Grow a from (0,0,2x2) to 4x2 — swallows c's columns.
        val pushes = GridEdit.resizePushesFor(1, 0, 0, 4, 2, listOf(a, b, c))
        assertEquals(1, pushes.size)
        val (id, col, row) = pushes[0]
        assertEquals(3L, id)
        // (4,0) is taken by b; nearest free for a 2x2 from (2,0) is below or
        // beside — must not overlap a's new footprint or b.
        val bad = (0 until 2).any { r ->
            (0 until 2).any { cc ->
                val cell = (col + cc) to (row + r)
                cell in GridEdit.occupiedCells(listOf(b)) ||
                    (col + cc) < 4 && (row + r) < 2
            }
        }
        assertEquals(false, bad)
    }

    @Test
    fun `a centre drop on a door is ambiguous — the UI asks`() {
        val door = Box(7, 4, 0, 2, 2, isDoor = true)
        val cx = 4 * 108f + 104f
        assertEquals(
            GhostState.ROOM_DROP,
            GridEdit.ghostStateFor(
                1, 4, 0, 2, 2, listOf(a, door),
                pointerX = cx, pointerY = 104f,
                colStride = 108f, rowStride = 108f,
                cellWidthPx = 100f, cellHeightPx = 100f, gapPx = 8f,
            ),
        )
        // An EDGE overlap bumps the door aside like any neighbour.
        assertEquals(
            GhostState.DISPLACE,
            GridEdit.ghostStateFor(1, 3, 0, 2, 2, listOf(a, door)),
        )
        // A door dropped on another door means nothing — displace.
        val door2 = Box(8, 0, 4, 2, 2, isDoor = true)
        assertEquals(
            GhostState.DISPLACE,
            GridEdit.ghostStateFor(
                7, 0, 4, 2, 2, listOf(door, door2),
                pointerX = 104f, pointerY = 4 * 108f + 104f,
                colStride = 108f, rowStride = 108f,
                cellWidthPx = 100f, cellHeightPx = 100f, gapPx = 8f,
            ),
        )
    }

    @Test
    fun `anywhere on a door's face puts the panel in — only its rim displaces`() {
        // The real geometry: 36dp rows, ~58dp cells, 8dp gaps. The old
        // centre-radius rule left an ~11dp target on an 80dp-tall door.
        val cw = 58f; val chh = 36f; val g = 8f
        val door = Box(7, 4, 0, 2, 2, isDoor = true)
        val left = 4 * (cw + g); val top = 0f
        val w = 2 * cw + g; val h = 2 * chh + g
        fun state(px: Float, py: Float) = GridEdit.ghostStateFor(
            1, 4, 0, 2, 2, listOf(a, door),
            pointerX = px, pointerY = py,
            colStride = cw + g, rowStride = chh + g,
            cellWidthPx = cw, cellHeightPx = chh, gapPx = g,
        )
        // Well off centre but clearly on the face: in.
        assertEquals(GhostState.ROOM_DROP, state(left + w * 0.3f, top + h * 0.7f))
        assertEquals(GhostState.ROOM_DROP, state(left + w * 0.75f, top + h * 0.25f))
        // The rim: a brush past the door's edge still bumps it aside.
        assertEquals(GhostState.DISPLACE, state(left + w * 0.05f, top + h * 0.5f))
        assertEquals(GhostState.DISPLACE, state(left + w * 0.5f, top + h * 0.95f))
        // A compound keeps the deliberate centre rule: the same off-centre
        // point on a plain panel is a displacement, not a merge.
        assertEquals(
            GhostState.DISPLACE,
            GridEdit.ghostStateFor(
                1, 4, 0, 2, 2, listOf(a, b),
                pointerX = left + w * 0.3f, pointerY = top + h * 0.7f,
                colStride = cw + g, rowStride = chh + g,
                cellWidthPx = cw, cellHeightPx = chh, gapPx = g,
            ),
        )
    }

    @Test
    fun `closing empty rows pulls stranded panels up and keeps columns`() {
        val stranded = listOf(
            Box(1, 0, 0, 2, 2), Box(2, 2, 0, 2, 2),
            Box(3, 4, 1, 2, 2),           // rows 1-2 overlap the first band
            Box(4, 0, 9, 2, 2),           // rows 3-8 empty
            Box(5, 6, 30, 1, 1),          // rows 11-29 empty
        )
        val moved = GridEdit.closeEmptyRows(stranded)
        assertEquals(mapOf(4L to 3, 5L to 5), moved)
        // Already tight: nothing to do.
        assertEquals(emptyMap<Long, Int>(), GridEdit.closeEmptyRows(listOf(a, b, Box(3, 0, 2, 2, 2))))
        assertEquals(emptyMap<Long, Int>(), GridEdit.closeEmptyRows(emptyList()))
    }

    @Test
    fun `first free cell reads left to right then down, two-wide on even columns`() {
        val occ = GridEdit.occupiedCells(listOf(a, b))       // cols 0-1 and 4-5, rows 0-1
        assertEquals(2 to 0, GridEdit.firstFreeCell(2, 2, occ))
        assertEquals(6 to 0, GridEdit.firstFreeCell(2, 2, occ + setOf(2 to 0, 3 to 1)))
        assertEquals(0 to 2, GridEdit.firstFreeCell(4, 1, occ + setOf(2 to 0, 6 to 0)))
        assertEquals(2 to 0, GridEdit.firstFreeCell(1, 1, occ))
    }

    @Test
    fun `a door dropped on a panel joins it as a nested child`() {
        val door = Box(7, 4, 4, 2, 2, isDoor = true)
        // Centre of a (cols 0-1, rows 0-1): cx = cy = 104f.
        assertEquals(
            GhostState.COMPOUND,
            GridEdit.ghostStateFor(
                7, 0, 0, 2, 2, listOf(a, door),
                pointerX = 104f, pointerY = 104f,
                colStride = 108f, rowStride = 108f,
                cellWidthPx = 100f, cellHeightPx = 100f, gapPx = 8f,
            ),
        )
    }

    @Test
    fun `a compound holding a nested door offers the room too`() {
        val comp = Box(9, 4, 0, 2, 2, doorInside = true)
        val cx = 4 * 108f + 104f
        assertEquals(
            GhostState.ROOM_DROP,
            GridEdit.ghostStateFor(
                1, 4, 0, 2, 2, listOf(a, comp),
                pointerX = cx, pointerY = 104f,
                colStride = 108f, rowStride = 108f,
                cellWidthPx = 100f, cellHeightPx = 100f, gapPx = 8f,
            ),
        )
        // At the edge it still just displaces.
        assertEquals(
            GhostState.DISPLACE,
            GridEdit.ghostStateFor(1, 3, 0, 2, 2, listOf(a, comp)),
        )
    }

    @Test
    fun `landing cell snaps and clamps to the grid`() {
        assertEquals(0 to 0, GridEdit.landingCell(-50f, -50f, 108f, 108f, 2))
        assertEquals(
            GRID_COLUMNS - 2 to 3,
            GridEdit.landingCell(10_000f, 3 * 108f, 108f, 108f, 2),
        )
    }
}
