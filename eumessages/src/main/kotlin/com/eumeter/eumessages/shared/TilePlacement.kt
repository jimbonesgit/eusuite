package com.eumeter.eumessages

import com.eumeter.ui.grid.GRID_COLUMNS
import com.eumeter.ui.grid.GridEdit

/**
 * A tile on the grid the person arranges: a conversation, or one of their groups. It stands on eumeter's home grid
 * (TilePlacement): [col], [row] and its span in that grid's cells, on [page] (eumeter's pages); [col] < 0 = not placed yet
 * (it takes the first free place).
 */
data class Tile(val id: Long, val kind: String, val ref: String, val col: Int = -1, val row: Int = 0, val colSpan: Int = TilePlacement.SPAN, val rowSpan: Int = TilePlacement.ROWS, val page: Int = 0)

/**
 * WHERE THE GRID'S TILES STAND (Jim, 2026-11-20: "why the hell is
 * eumessages grid yet another bespoke different grid organization system??
 * … the whole point is its a familiar interface"). The grid is eumeter's
 * home grid — [GRID_COLUMNS] columns of 36 dp rows, 8 dp gaps — arranged
 * with eumeter's own edit grid and answered by eumeter's placement rules
 * ([GridEdit]); this is only what eumessages keeps: each tile's cell, and
 * the page it stands on — eumeter's pages: a drag held at the edge carries a
 * tile to the next page (or a new one), and the pages are the distinct pages
 * tiles stand on. Every placement question is asked within one page.
 *
 * Pure: tiles in, cells out.
 */
object TilePlacement {
    /** A new tile: two columns by three rows — four to a row, as eufiles' tiles and eumeter's usual panels. */
    const val SPAN = 2
    const val ROWS = 3

    data class Cell(val col: Int, val row: Int, val colSpan: Int = SPAN, val rowSpan: Int = ROWS, val page: Int = 0)

    /** The old grid's sizes (1 = a cell, 2 = two wide, 4 = two by two) on the old 4-column grid, as cells of eumeter's 8. */
    private fun legacySpan(size: Int): Pair<Int, Int> = when (size) { 2 -> 2 to 1; 4 -> 2 to 2; else -> 1 to 1 }

    /**
     * The old arrangement, carried over cell for cell (database v9): the old
     * grid set each tile, in its order, in the first free place of 4 columns
     * whose cells were 1.2× as tall as wide. One old column is two of
     * eumeter's columns, one old row three of its rows (about the same
     * height on a phone), so every tile keeps its place and its size.
     */
    fun legacy(sizes: List<Int>): List<Cell> {
        val old = 4
        val rows = ArrayList<BooleanArray>()
        fun free(r: Int, c: Int, w: Int, h: Int): Boolean {
            if (c + w > old) return false
            for (y in r until r + h) for (x in c until c + w) if (rows.getOrNull(y)?.get(x) == true) return false
            return true
        }
        return sizes.map { size ->
            val (w, h) = legacySpan(size)
            var r = 0; var c: Int
            search@ while (true) { c = 0; while (c < old) { if (free(r, c, w, h)) break@search; c++ }; r++ }
            while (rows.size < r + h) rows.add(BooleanArray(old))
            for (y in r until r + h) for (x in c until c + w) rows[y][x] = true
            Cell(c * 2, r * 3, w * 2, h * 3)
        }
    }

    /** Where a tile arriving on [page] goes: its first free place in reading order (eumeter's rule for an arrival). */
    fun arrival(placed: Collection<Cell>, colSpan: Int = SPAN, rowSpan: Int = ROWS, page: Int = 0): Cell {
        val (c, r) = GridEdit.firstFreeCell(colSpan, rowSpan, occupied(placed.filter { it.page == page }))
        return Cell(c, r, colSpan, rowSpan, page)
    }

    /** The pages tiles stand on, in order (eumeter's pagesOf); page 0 alone for an empty grid. */
    fun pages(placed: Map<Long, Cell>): List<Int> = placed.values.map { it.page }.distinct().sorted().ifEmpty { listOf(0) }

    /** Every tile's cell: the stored ones as they are; any without one (col < 0) into the first free place, in order. */
    fun place(tiles: List<Tile>): Map<Long, Cell> {
        val out = LinkedHashMap<Long, Cell>()
        val byPage = HashMap<Int, HashSet<Pair<Int, Int>>>()
        fun taken(page: Int) = byPage.getOrPut(page) { HashSet() }
        fun take(id: Long, c: Cell) { out[id] = c; val t = taken(c.page); for (dr in 0 until c.rowSpan) for (dc in 0 until c.colSpan) t += (c.col + dc) to (c.row + dr) }
        fun free(c: Cell): Boolean { val t = taken(c.page); return (0 until c.rowSpan).all { dr -> (0 until c.colSpan).all { dc -> ((c.col + dc) to (c.row + dr)) !in t } } }
        // the stored, in reading order; one that would overlap an earlier one (a tile hidden while others moved) goes to the nearest free cell
        tiles.filter { it.col >= 0 }.map { it.id to clamp(Cell(it.col, it.row, it.colSpan, it.rowSpan, it.page)) }
            .sortedWith(compareBy({ it.second.page }, { it.second.row }, { it.second.col }, { it.first }))
            .forEach { (id, c) ->
                if (free(c)) take(id, c)
                else { val (fc, fr) = GridEdit.nearestFreeCell(c.colSpan, c.rowSpan, c.col, c.row, taken(c.page)); take(id, c.copy(col = fc, row = fr)) }
            }
        for (t in tiles) if (t.col < 0) take(t.id, arrival(out.values))
        return out
    }

    fun clamp(c: Cell): Cell {
        val cs = c.colSpan.coerceIn(1, GRID_COLUMNS)
        val rs = c.rowSpan.coerceIn(1, 16)
        return Cell(c.col.coerceIn(0, GRID_COLUMNS - cs), c.row.coerceAtLeast(0), cs, rs, c.page)
    }

    /** The placement as eumeter's rules see it. Tiles never join (no drawers here): every overlap is a bump. */
    fun boxes(placed: Map<Long, Cell>, page: Int? = null): List<GridEdit.Box> =
        placed.filter { page == null || it.value.page == page }.map { (id, c) -> GridEdit.Box(id, c.col, c.row, c.colSpan, c.rowSpan, isSpacer = true) }

    /** [id] dropped at ([col],[row]) at its span: the tiles its footprint covers go to the nearest free cells. What changes. */
    fun dropped(placed: Map<Long, Cell>, id: Long, col: Int, row: Int): Map<Long, Cell> {
        val me = placed[id] ?: return emptyMap()
        val to = clamp(me.copy(col = col, row = row))
        return changes(placed, id, to, GridEdit.displacementsFor(id, to.col, to.row, to.colSpan, to.rowSpan, boxes(placed, me.page)))
    }

    /** [id] resized in place, the tiles it now covers pushed aside ([pushes] as the edit grid worked them out, or here). */
    fun resized(placed: Map<Long, Cell>, id: Long, colSpan: Int, rowSpan: Int, pushes: List<Triple<Long, Int, Int>>? = null): Map<Long, Cell> {
        val me = placed[id] ?: return emptyMap()
        val to = clamp(me.copy(colSpan = colSpan, rowSpan = rowSpan))
        return changes(placed, id, to, pushes ?: GridEdit.resizePushesFor(id, to.col, to.row, to.colSpan, to.rowSpan, boxes(placed, me.page)))
    }

    /** All of [ids] to one size, in reading order — the pick bar's "make all 2×2". */
    fun resizedAll(placed: Map<Long, Cell>, ids: Collection<Long>, colSpan: Int, rowSpan: Int): Map<Long, Cell> {
        val now = LinkedHashMap(placed)
        val changed = LinkedHashMap<Long, Cell>()
        ids.mapNotNull { id -> placed[id]?.let { id to it } }.sortedWith(compareBy({ it.second.row }, { it.second.col })).forEach { (id, _) ->
            val ch = resized(now, id, colSpan, rowSpan)
            now.putAll(ch); changed.putAll(ch)
        }
        return changed
    }

    /** [id] carried to the next page in [direction] (eumeter's edge-dwell: the next page there, or a new one) into its
     *  first free place. What changes. */
    fun movedToPage(placed: Map<Long, Cell>, id: Long, direction: Int): Map<Long, Cell> {
        val me = placed[id] ?: return emptyMap()
        val target = com.eumeter.ui.grid.adjacentPage(pages(placed), me.page, direction)
        val at = arrival(placed.filterKeys { it != id }.values, me.colSpan, me.rowSpan, target)
        return mapOf(id to at)
    }

    private fun changes(placed: Map<Long, Cell>, id: Long, to: Cell, pushes: List<Triple<Long, Int, Int>>): Map<Long, Cell> {
        val out = LinkedHashMap<Long, Cell>()
        for ((pid, c, r) in pushes) placed[pid]?.let { out[pid] = it.copy(col = c, row = r) }
        out[id] = to
        return out.filter { (k, v) -> placed[k] != v }
    }

    private fun occupied(placed: Collection<Cell>): Set<Pair<Int, Int>> {
        val o = HashSet<Pair<Int, Int>>()
        for (c in placed) for (dr in 0 until c.rowSpan) for (dc in 0 until c.colSpan) o += (c.col + dc) to (c.row + dr)
        return o
    }
}
