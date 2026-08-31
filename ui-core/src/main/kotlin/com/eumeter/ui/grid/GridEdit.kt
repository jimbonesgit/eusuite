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

    private fun overlapping(
        movingId: Long, col: Int, row: Int, colSpan: Int, rowSpan: Int,
        boxes: List<Box>,
    ): List<Box> = boxes.filter { p ->
        if (p.id == movingId) return@filter false
        val cp = col < p.col + p.colSpan && col + colSpan > p.col
        val rp = row < p.row + p.rowSpan && row + rowSpan > p.row
        cp && rp
    }

    /**
     * The drop state for a panel dragged to (col, row) at the given span —
     * the phone's rules verbatim:
     *  VALID    — unoccupied and in-bounds;
     *  COMPOUND — overlaps exactly one panel AND the pointer sits near the
     *             target's pixel centre (the deliberate "merge us" drop);
     *  DISPLACE — overlaps exactly one panel at an edge; bump it aside;
     *  INVALID  — out of bounds, or overlaps two or more.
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
        if (over.size > 1) return GhostState.INVALID
        if (over.isEmpty()) return GhostState.VALID
        val moving = boxes.firstOrNull { it.id == movingId }
        val movingIsSpacer = moving?.isSpacer ?: false
        if (movingIsSpacer || over[0].isSpacer) return GhostState.DISPLACE
        // Meaning lives at the CENTRE; an edge overlap always just bumps
        // the neighbour aside. Without pointer info the safe reading is
        // DISPLACE.
        if (pointerX < 0f || colStride <= 0f) return GhostState.DISPLACE
        val tgt = over[0]
        val tgtW = tgt.colSpan * cellWidthPx + (tgt.colSpan - 1) * gapPx
        val tgtH = tgt.rowSpan * cellHeightPx + (tgt.rowSpan - 1) * gapPx
        val cx = tgt.col * colStride + tgtW / 2f
        val cy = tgt.row * rowStride + tgtH / 2f
        val dx = pointerX - cx
        val dy = pointerY - cy
        val threshold = minOf(cellWidthPx, cellHeightPx) * 0.3f
        if (dx * dx + dy * dy > threshold * threshold) return GhostState.DISPLACE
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
        for (row in 0..999) {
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
     * resize-push rules verbatim.
     */
    fun resizePushesFor(
        resizeId: Long,
        pcol: Int, prow: Int,
        finCs: Int, finRs: Int,
        boxes: List<Box>,
    ): List<Triple<Long, Int, Int>> {
        val over = overlapping(resizeId, pcol, prow, finCs, finRs, boxes)
        if (over.isEmpty()) return emptyList()
        val occupied = occupiedCells(
            boxes,
            except = setOf(resizeId) + over.map { it.id },
        )
        for (r in 0 until finRs) for (c in 0 until finCs) occupied.add((pcol + c) to (prow + r))
        val result = mutableListOf<Triple<Long, Int, Int>>()
        over.forEach { p ->
            val (fc, fr) = nearestFreeCell(p.colSpan, p.rowSpan, p.col, p.row, occupied)
            result += Triple(p.id, fc, fr)
            for (r in 0 until p.rowSpan) for (c in 0 until p.colSpan) occupied.add((fc + c) to (fr + r))
        }
        return result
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
