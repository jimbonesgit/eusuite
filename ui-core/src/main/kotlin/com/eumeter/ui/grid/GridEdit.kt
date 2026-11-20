package com.eumeter.ui.grid

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * THE GRID-EDIT ARITHMETIC — one implementation for every device.
 *
 * The phone's edit mode (drag to move, bump a neighbour aside, drop on a
 * panel's centre to make a compound, resize with pushes, carry to the next
 * page) is the interaction spec for the whole app. These are its RULES,
 * pulled out of the phone screen so the desktop's edit mode answers every
 * placement question identically — a drop that displaces on the phone must
 * displace on the desktop, or the two grids stop being the same grid.
 *
 * Pure arithmetic over [Box]es: no UI, no platform, fully testable.
 */
object GridEdit {

    /** A panel as the placement rules see it. */
    data class Box(
        val id: Long,
        val col: Int,
        val row: Int,
        val colSpan: Int,
        val rowSpan: Int,
        /** Spacers can never join a compound — always displaced instead. */
        val isSpacer: Boolean = false,
        /** A room door panel (nothing but the door). A centre drop ON one
         *  is AMBIGUOUS — compound with it, or into the room? — so it
         *  resolves to [GhostState.ROOM_DROP] and the UI asks. */
        val isDoor: Boolean = false,
        /** A compound holding a nested door child: its centre drop carries
         *  the same ambiguity, so it also resolves to ROOM_DROP. */
        val doorInside: Boolean = false,
    )

    enum class GhostState { VALID, DISPLACE, COMPOUND, INVALID, ROOM_DROP }

    /** The part of a door's face, per side, that still reads as its edge. */
    const val DOOR_FACE_MARGIN = 0.2f

    private fun overlapping(
        movingId: Long, col: Int, row: Int, colSpan: Int, rowSpan: Int,
        boxes: List<Box>,
    ): List<Box> = boxes.filter { p ->
        if (p.id == movingId) return@filter false
        val cp = col < p.col + p.colSpan && col + colSpan > p.col
        val rp = row < p.row + p.rowSpan && row + rowSpan > p.row
        cp && rp
    }

    /** The part of a panel's face, per side, that reads as "join me" for a
     *  centre drop: the inner third. A 1×1 target keeps the ~12 dp centre
     *  it always had; a bigger target offers a bigger centre, so a merge
     *  no longer needs the pixel hunt (Jim, 2026-10-29: "finicky"). */
    const val COMPOUND_FACE_MARGIN = 0.33f

    /** The box whose face the pointer is over, among [boxes] (never [except]). */
    fun boxAt(
        pointerX: Float, pointerY: Float,
        boxes: List<Box>,
        colStride: Float, rowStride: Float,
        cellWidthPx: Float, cellHeightPx: Float, gapPx: Float,
        except: Long = -1L,
    ): Box? {
        if (pointerX < 0f || colStride <= 0f) return null
        return boxes.firstOrNull { b ->
            if (b.id == except) return@firstOrNull false
            val w = b.colSpan * cellWidthPx + (b.colSpan - 1) * gapPx
            val h = b.rowSpan * cellHeightPx + (b.rowSpan - 1) * gapPx
            val left = b.col * colStride
            val top = b.row * rowStride
            pointerX >= left && pointerX <= left + w && pointerY >= top && pointerY <= top + h
        }
    }

    /**
     * The drop state for a panel dragged to (col, row) at the given span —
     * the phone's rules verbatim:
     *  VALID     — unoccupied and in-bounds;
     *  COMPOUND  — the dragged TILE'S CENTRE (pointerX/Y, see [tileCentre])
     *              sits on a panel's face centre (the deliberate "merge us"
     *              drop) — whatever else the footprint covers, and whatever
     *              the two sizes are;
     *  ROOM_DROP — the tile's centre sits on a door's face;
     *  DISPLACE  — otherwise, every panel the footprint covers is bumped
     *              aside ([displacementsFor]);
     *  INVALID   — out of bounds.
     *
     * Until 2026-10-29 a footprint over two panels was INVALID and the
     * target was the one overlapped panel, so a big panel could never be
     * dropped onto a small drawer and only one neighbour ever moved
     * (Jim: "can't drop to drawer if not same size already … only one
     * thing will move displace").
     */
    fun ghostStateFor(
        movingId: Long,
        col: Int, row: Int,
        colSpan: Int, rowSpan: Int,
        boxes: List<Box>,
        pointerX: Float = -1f,
        pointerY: Float = -1f,
        colStride: Float = 0f,
        rowStride: Float = 0f,
        cellWidthPx: Float = 0f,
        cellHeightPx: Float = 0f,
        gapPx: Float = 0f,
    ): GhostState {
        if (col < 0 || col + colSpan > GRID_COLUMNS || row < 0) return GhostState.INVALID
        val over = overlapping(movingId, col, row, colSpan, rowSpan, boxes)
        if (over.isEmpty()) return GhostState.VALID
        val moving = boxes.firstOrNull { it.id == movingId }
        val movingIsSpacer = moving?.isSpacer ?: false
        // Meaning lives under the TILE'S CENTRE; the footprint only bumps.
        // Without geometry the safe reading is DISPLACE.
        val probe = probePoint(pointerX, pointerY, col, row, colSpan, rowSpan, over, colStride, rowStride, cellWidthPx, cellHeightPx, gapPx)
            ?: return GhostState.DISPLACE
        val (probeX, probeY) = probe
        val tgt = boxAt(probeX, probeY, over, colStride, rowStride, cellWidthPx, cellHeightPx, gapPx)
            ?: return GhostState.DISPLACE
        if (movingIsSpacer || tgt.isSpacer) return GhostState.DISPLACE
        val tgtW = tgt.colSpan * cellWidthPx + (tgt.colSpan - 1) * gapPx
        val tgtH = tgt.rowSpan * cellHeightPx + (tgt.rowSpan - 1) * gapPx
        val left = tgt.col * colStride
        val top = tgt.row * rowStride
        fun onFace(margin: Float): Boolean {
            val mx = tgtW * margin
            val my = tgtH * margin
            return probeX >= left + mx && probeX <= left + tgtW - mx &&
                probeY >= top + my && probeY <= top + tgtH - my
        }
        // A DOOR has one meaning for anything that is not itself a door:
        // "put this in". Pointing anywhere inside the door's face — its
        // footprint less a margin, so an edge brush still bumps it aside —
        // is that drop.
        if (moving?.isDoor != true && tgt.isDoor) {
            return if (onFace(DOOR_FACE_MARGIN)) GhostState.ROOM_DROP else GhostState.DISPLACE
        }
        if (!onFace(COMPOUND_FACE_MARGIN)) return GhostState.DISPLACE
        // A centre drop. Doors give it three meanings instead of one:
        //  · a panel dropped on a door — or on a compound HOLDING a door —
        //    is ambiguous (join it, or into the room?): ROOM_DROP, and the
        //    UI asks instead of guessing;
        //  · a door dropped on a panel JOINS it, nesting in as a child —
        //    that is how a door gets into a compound;
        //  · a door dropped on another door means nothing: doors never
        //    merge (nesting into a door would hide it behind its own face).
        return when {
            moving?.isDoor == true ->
                if (tgt.isDoor) GhostState.DISPLACE else GhostState.COMPOUND
            tgt.isDoor || tgt.doorInside -> GhostState.ROOM_DROP
            else -> GhostState.COMPOUND
        }
    }

    /** The panel a COMPOUND / ROOM_DROP drop means: the one under the
     *  tile's centre; with no point, the single overlapped panel. */
    fun dropTargetFor(
        movingId: Long,
        col: Int, row: Int,
        colSpan: Int, rowSpan: Int,
        boxes: List<Box>,
        pointerX: Float = -1f, pointerY: Float = -1f,
        colStride: Float = 0f, rowStride: Float = 0f,
        cellWidthPx: Float = 0f, cellHeightPx: Float = 0f, gapPx: Float = 0f,
    ): Long? {
        val over = overlapping(movingId, col, row, colSpan, rowSpan, boxes)
        val probe = probePoint(pointerX, pointerY, col, row, colSpan, rowSpan, over, colStride, rowStride, cellWidthPx, cellHeightPx, gapPx)
        return probe?.let { (x, y) -> boxAt(x, y, over, colStride, rowStride, cellWidthPx, cellHeightPx, gapPx)?.id }
            ?: over.singleOrNull()?.id
    }

    /** The point a drop's meaning is read at: the DRAGGED TILE'S CENTRE
     *  ([tileCentre]) when the caller has it, else the snapped footprint's
     *  centre; null without geometry. Until 2026-11-06 the finger decided
     *  where it sat on a covered panel — but the finger holds the tile
     *  wherever it was grabbed, so a tile plainly set on another missed, and
     *  one brushing past joined (Jim: "harder for users"). What the eye
     *  judges is where the tile is, so that is what the drop reads. */
    private fun probePoint(
        pointerX: Float, pointerY: Float,
        col: Int, row: Int, colSpan: Int, rowSpan: Int,
        @Suppress("UNUSED_PARAMETER") over: List<Box>,
        colStride: Float, rowStride: Float, cellWidthPx: Float, cellHeightPx: Float, gapPx: Float,
    ): Pair<Float, Float>? {
        if (colStride <= 0f || rowStride <= 0f) return null
        if (pointerX >= 0f && pointerY >= 0f) return pointerX to pointerY
        val cx = col * colStride + (colSpan * cellWidthPx + (colSpan - 1) * gapPx) / 2f
        val cy = row * rowStride + (rowSpan * cellHeightPx + (rowSpan - 1) * gapPx) / 2f
        return cx to cy
    }

    /** The live centre of a tile held at ([fingerX], [fingerY]) by the point
     *  ([grabX], [grabY]) from its top-left — the probe point every drop
     *  rule reads ([ghostStateFor], [dropTargetFor]). */
    fun tileCentre(
        fingerX: Float, fingerY: Float,
        grabX: Float, grabY: Float,
        colSpan: Int, rowSpan: Int,
        cellWidthPx: Float, cellHeightPx: Float, gapPx: Float,
    ): Pair<Float, Float> {
        val w = colSpan * cellWidthPx + (colSpan - 1) * gapPx
        val h = rowSpan * cellHeightPx + (rowSpan - 1) * gapPx
        return (fingerX - grabX + w / 2f) to (fingerY - grabY + h / 2f)
    }

    /**
     * Where EVERY panel a drop covers lands: each to the free cell nearest
     * its own spot once the mover's new footprint is reserved, in order, so
     * no two land on each other — the preview's question and the drop's.
     */
    fun displacementsFor(
        movingId: Long, newCol: Int, newRow: Int, newColSpan: Int, newRowSpan: Int,
        boxes: List<Box>,
    ): List<Triple<Long, Int, Int>> = pushesFor(movingId, newCol, newRow, newColSpan, newRowSpan, boxes)

    private fun pushesFor(
        exceptId: Long,
        col: Int, row: Int, colSpan: Int, rowSpan: Int,
        boxes: List<Box>,
    ): List<Triple<Long, Int, Int>> {
        val over = overlapping(exceptId, col, row, colSpan, rowSpan, boxes)
        if (over.isEmpty()) return emptyList()
        val occupied = occupiedCells(boxes, except = setOf(exceptId) + over.map { it.id })
        for (r in 0 until rowSpan) for (c in 0 until colSpan) occupied.add((col + c) to (row + r))
        val result = mutableListOf<Triple<Long, Int, Int>>()
        over.forEach { p ->
            val (fc, fr) = nearestFreeCell(p.colSpan, p.rowSpan, p.col, p.row, occupied)
            result += Triple(p.id, fc, fr)
            for (r in 0 until p.rowSpan) for (c in 0 until p.colSpan) occupied.add((fc + c) to (fr + r))
        }
        return result
    }

    /** The single panel a drop overlaps, or null when it isn't exactly one. */
    fun displaceTargetFor(
        movingId: Long,
        col: Int, row: Int,
        colSpan: Int, rowSpan: Int,
        boxes: List<Box>,
    ): Long? = overlapping(movingId, col, row, colSpan, rowSpan, boxes)
        .singleOrNull()?.id

    /**
     * The free cell nearest to (fromCol, fromRow) that fits a colSpan×rowSpan
     * panel given [occupied] cells — where a displaced panel lands, and the
     * phone's search order verbatim (Manhattan distance, scanning down).
     */
    fun nearestFreeCell(
        colSpan: Int, rowSpan: Int,
        fromCol: Int, fromRow: Int,
        occupied: Set<Pair<Int, Int>>,
    ): Pair<Int, Int> {
        var bestDist = Int.MAX_VALUE
        var freeCol = 0
        var freeRow = 0
        // Down to the first row past everything occupied (there is always
        // room there), and never fewer than eumeter's 1,000 rows: its pages
        // never reach row 999, so its search is as it always was — but a
        // folder of thousands of files in eufiles' arranged grid does.
        val lastRow = maxOf(999, fromRow, (occupied.maxOfOrNull { it.second } ?: 0) + 1)
        for (row in 0..lastRow) {
            for (col in 0..(GRID_COLUMNS - colSpan)) {
                val fits = (0 until rowSpan).all { dr ->
                    (0 until colSpan).all { dc -> ((col + dc) to (row + dr)) !in occupied }
                }
                if (fits) {
                    val dist = abs(col - fromCol) + abs(row - fromRow)
                    if (dist < bestDist) { bestDist = dist; freeCol = col; freeRow = row }
                    if (row - fromRow > bestDist) break
                }
            }
            if (row - fromRow > bestDist) break
        }
        return freeCol to freeRow
    }

    /** Every cell the given boxes cover, minus [except] ids. */
    fun occupiedCells(boxes: List<Box>, except: Set<Long> = emptySet()): MutableSet<Pair<Int, Int>> {
        val out = mutableSetOf<Pair<Int, Int>>()
        boxes.forEach { p ->
            if (p.id in except) return@forEach
            for (r in 0 until p.rowSpan)
                for (c in 0 until p.colSpan)
                    out.add((p.col + c) to (p.row + r))
        }
        return out
    }

    /**
     * Where the panel a drop displaced should land: the free cell nearest
     * its current spot, after the mover's new footprint is reserved.
     */
    fun displacementFor(
        movingId: Long, newCol: Int, newRow: Int, newColSpan: Int, newRowSpan: Int,
        displacedId: Long,
        boxes: List<Box>,
    ): Pair<Int, Int>? {
        val displaced = boxes.firstOrNull { it.id == displacedId } ?: return null
        val occupied = occupiedCells(boxes, except = setOf(movingId, displacedId))
        for (r in 0 until newRowSpan)
            for (c in 0 until newColSpan)
                occupied.add((newCol + c) to (newRow + r))
        return nearestFreeCell(
            displaced.colSpan, displaced.rowSpan, displaced.col, displaced.row, occupied,
        )
    }

    /**
     * For a panel resized to (finCs, finRs) at (pcol, prow): every panel
     * that must move to make room, each with its landing cell — the phone's
     * resize-push rules verbatim (and a move's, since 2026-10-29).
     */
    fun resizePushesFor(
        resizeId: Long,
        pcol: Int, prow: Int,
        finCs: Int, finRs: Int,
        boxes: List<Box>,
    ): List<Triple<Long, Int, Int>> = pushesFor(resizeId, pcol, prow, finCs, finRs, boxes)

    /**
     * The first free colSpan×rowSpan slot in reading order — left to right,
     * then down — on a surface whose [occupied] cells are given. Two-wide
     * panels step by two so they line up with every other auto-placed
     * panel (SurfacePlacement.claim2x2 / PanelOps.freeSlot). Where a panel
     * lands when it arrives on a surface from elsewhere.
     */
    fun firstFreeCell(colSpan: Int, rowSpan: Int, occupied: Set<Pair<Int, Int>>): Pair<Int, Int> {
        val step = if (colSpan >= 2) 2 else 1
        for (row in 0..9999) {
            for (col in 0..(GRID_COLUMNS - colSpan) step step) {
                val fits = (0 until rowSpan).all { dr ->
                    (0 until colSpan).all { dc -> ((col + dc) to (row + dr)) !in occupied }
                }
                if (fits) return col to row
            }
        }
        return 0 to 0
    }

    /**
     * Close the fully empty rows of one surface: every panel keeps its
     * column and its order, and only the vertical gaps nobody occupies go.
     * Returns the new row for each panel that moves — nothing else changes.
     *
     * A repair, not a rule: displacement used to count every surface's
     * panels as this surface's occupancy, so a bumped panel in a cabinet
     * landed rows below the last real one, and each arrival went below
     * THAT. This pulls what that left behind back up.
     */
    fun closeEmptyRows(boxes: List<Box>): Map<Long, Int> {
        if (boxes.isEmpty()) return emptyMap()
        val covered = HashSet<Int>()
        boxes.forEach { b -> for (r in 0 until b.rowSpan) covered += b.row + r }
        val maxRow = boxes.maxOf { it.row + it.rowSpan - 1 }
        // newRow[r] = r minus the empty rows above it.
        val shift = IntArray(maxRow + 1)
        var empties = 0
        for (r in 0..maxRow) {
            if (r !in covered) empties++
            shift[r] = empties
        }
        return boxes
            .filter { it.row >= 0 && shift[it.row] > 0 }
            .associate { it.id to (it.row - shift[it.row]) }
    }

    /** Snap a pixel drop position to the landing cell for a span. */
    fun landingCell(
        worldX: Float, worldY: Float,
        colStride: Float, rowStride: Float,
        colSpan: Int,
    ): Pair<Int, Int> {
        val col = (worldX / colStride).roundToInt().coerceIn(0, GRID_COLUMNS - colSpan)
        val row = (worldY / rowStride).roundToInt().coerceAtLeast(0)
        return col to row
    }
}
