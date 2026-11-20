package com.eumeter.ui.filesmanager

import com.eumeter.ui.grid.GRID_COLUMNS
import com.eumeter.ui.grid.GridEdit

/**
 * A FOLDER, ARRANGED (Jim, 2026-11-18: "eufiles should let you arrange ALL
 * your files and folders in a grid like eumeter … spatial analogies";
 * 2026-11-20: "match eumeter" means the SAME code).
 *
 * The grid is eumeter's home grid: [GRID_COLUMNS] columns of 36 dp rows with
 * 8 dp gaps, and it is arranged in eumeter's own edit mode (:ui-core
 * grid/EditTileGrid). A file or folder is a tile [SPAN] columns wide and
 * [ROWS] rows tall until someone resizes it, so four sit to a row; every
 * placement question is answered by eumeter's rules ([GridEdit]).
 *
 * Nothing is stored for a folder nobody arranged: it flows, in its sort
 * order, into the cells in reading order. The first change in edit mode
 * PINS the folder as it stands — every tile keeps the cell it was showing
 * in, as every tile on eumeter's home has its cell — and the change is
 * made to that. Stored by name, in eufiles' own settings on this device,
 * never in the folder. A file that appears afterwards takes the first free
 * cell; one that goes leaves its cell free; the arranged tiles never move
 * by themselves. "Put back in order" forgets the arrangement.
 *
 * Pure: names in, cells out.
 */
internal object FolderLayout {
    /** A tile's width, in columns, until resized. */
    const val SPAN = 2
    /** A tile's height, in eumeter's 36 dp rows, until resized. */
    const val ROWS = 3
    /** Tiles per row, at the usual size. */
    const val PER_ROW = GRID_COLUMNS / SPAN

    data class Cell(val col: Int, val row: Int, val colSpan: Int = SPAN, val rowSpan: Int = ROWS)

    /** Clamped into the grid: at least 1×1, at most the grid's width and 16 rows (eumeter's resize limit). */
    fun clamp(c: Cell): Cell {
        val cs = c.colSpan.coerceIn(1, GRID_COLUMNS)
        val rs = c.rowSpan.coerceIn(1, 16)
        return Cell(c.col.coerceIn(0, GRID_COLUMNS - cs), c.row.coerceAtLeast(0), cs, rs)
    }

    /**
     * Where every one of [order] goes: the arranged ones at their cells (in
     * reading order; one that would overlap an earlier one goes to the nearest
     * free cell), then the rest, in order, into the first free cells.
     * Duplicate names (possible in eumeter's cabinet views) keep the first's
     * cell; later twins flow.
     */
    fun place(order: List<String>, arranged: Map<String, Cell>): Map<String, Cell> {
        val out = LinkedHashMap<String, Cell>(order.size * 2)
        val occupied = HashSet<Pair<Int, Int>>()
        fun take(name: String, c: Cell) {
            out[name] = c
            for (dr in 0 until c.rowSpan) for (dc in 0 until c.colSpan) occupied += (c.col + dc) to (c.row + dr)
        }
        fun free(c: Cell) = (0 until c.rowSpan).all { dr -> (0 until c.colSpan).all { dc -> ((c.col + dc) to (c.row + dr)) !in occupied } }
        val present = order.toHashSet()
        arranged.entries.filter { it.key in present }
            .map { it.key to clamp(it.value) }
            .sortedWith(compareBy({ it.second.row }, { it.second.col }, { it.first }))
            .forEach { (name, c) ->
                if (free(c)) take(name, c)
                else { val (fc, fr) = GridEdit.nearestFreeCell(c.colSpan, c.rowSpan, c.col, c.row, occupied); take(name, c.copy(col = fc, row = fr)) }
            }
        // the flow: a cursor in reading order, steps of SPAN (GridEdit.firstFreeCell's rule, without rescanning from the top)
        var row = 0; var col = 0
        for (name in order) {
            if (name in out) continue
            while (!free(Cell(col, row))) { col += SPAN; if (col > GRID_COLUMNS - SPAN) { col = 0; row++ } }
            take(name, Cell(col, row))
            col += SPAN; if (col > GRID_COLUMNS - SPAN) { col = 0; row++ }
        }
        return out
    }

    /** The placement as eumeter's placement rules see it: tile i of [order] is box i. Files never join
     *  (no compound, no door): every overlap is a bump. */
    fun boxes(order: List<String>, placed: Map<String, Cell>): List<GridEdit.Box> =
        order.mapIndexedNotNull { i, n -> placed[n]?.let { c -> GridEdit.Box(i.toLong(), c.col, c.row, c.colSpan, c.rowSpan, isSpacer = true) } }

    /**
     * [name] dropped at ([col],[row]) — eumeter's move, or its bump: every tile its footprint covers goes to
     * the nearest free cell (GridEdit.displacementsFor, the bump preview's own answer). Returns what is
     * stored afterwards: the folder pinned as [placed] showed it, with the drop made.
     */
    fun dropped(order: List<String>, placed: Map<String, Cell>, name: String, col: Int, row: Int): Map<String, Cell> {
        val id = order.indexOf(name).takeIf { it >= 0 } ?: return placed
        val me = placed[name] ?: return placed
        val to = clamp(me.copy(col = col, row = row))
        val pushes = GridEdit.displacementsFor(id.toLong(), to.col, to.row, to.colSpan, to.rowSpan, boxes(order, placed))
        return apply(order, placed, name, to, pushes)
    }

    /** [name] resized in place to [colSpan]×[rowSpan], the tiles it now covers pushed aside ([pushes], as the
     *  edit grid worked them out — or worked out here when null). */
    fun resized(order: List<String>, placed: Map<String, Cell>, name: String, colSpan: Int, rowSpan: Int,
                pushes: List<Triple<Long, Int, Int>>? = null): Map<String, Cell> {
        val id = order.indexOf(name).takeIf { it >= 0 } ?: return placed
        val me = placed[name] ?: return placed
        val to = clamp(me.copy(colSpan = colSpan, rowSpan = rowSpan))
        val p = pushes ?: GridEdit.resizePushesFor(id.toLong(), to.col, to.row, to.colSpan, to.rowSpan, boxes(order, placed))
        return apply(order, placed, name, to, p)
    }

    /** Every one of [names] to one size, in reading order — eumeter's pick bar ("make all 2x2"). */
    fun resizedAll(order: List<String>, placed: Map<String, Cell>, names: Collection<String>, colSpan: Int, rowSpan: Int): Map<String, Cell> {
        var now = placed
        names.mapNotNull { n -> placed[n]?.let { n to it } }
            .sortedWith(compareBy({ it.second.row }, { it.second.col }))
            .forEach { (n, _) -> now = resized(order, now, n, colSpan, rowSpan) }
        return now
    }

    private fun apply(order: List<String>, placed: Map<String, Cell>, name: String, to: Cell,
                      pushes: List<Triple<Long, Int, Int>>): Map<String, Cell> {
        val out = LinkedHashMap<String, Cell>(placed.size * 2)
        placed.forEach { (n, c) -> out[n] = c }
        pushes.forEach { (id, c, r) -> order.getOrNull(id.toInt())?.let { n -> out[n]?.let { out[n] = it.copy(col = c, row = r) } } }
        out[name] = to
        return out
    }

    /** Does going from arrangement [before] to [after] move anything on screen? (A drop back on its own cell doesn't.) */
    fun changes(order: List<String>, before: Map<String, Cell>, after: Map<String, Cell>): Boolean =
        place(order, before) != place(order, after)

    /** Rows the placement takes (0 for an empty folder). */
    fun rows(placed: Map<String, Cell>): Int = placed.values.maxOfOrNull { it.row + it.rowSpan } ?: 0

    /**
     * The placement cut into BANDS of rows no tile crosses, top to bottom — what the folder's
     * ordinary (not editing) grid draws one lazy item at a time, so a folder of thousands of
     * photos scrolls like a list. Every row up to [rows] is in exactly one band.
     */
    fun bands(placed: Map<String, Cell>): List<IntRange> {
        val total = rows(placed)
        if (total == 0) return emptyList()
        val reach = IntArray(total) { it }      // the lowest row a tile starting on row r reaches
        placed.values.forEach { c -> if (c.row < total) reach[c.row] = maxOf(reach[c.row], c.row + c.rowSpan - 1) }
        val out = ArrayList<IntRange>()
        var r = 0
        while (r < total) {
            var end = reach[r]; var k = r + 1
            while (k <= end && k < total) { end = maxOf(end, reach[k]); k++ }
            out += r..end
            r = end + 1
        }
        return out
    }

    // ── stored as one line per tile: "<col>,<row>,<colSpan>,<rowSpan>\t<name>" ──
    // (before 2026-11-20 "<col>,<row>\t<name>", a row then being one tile tall: read as the default size, rows × ROWS)
    fun encode(m: Map<String, Cell>): String? =
        m.filterKeys { '\n' !in it }.takeIf { it.isNotEmpty() }?.entries?.joinToString("\n") { (n, c) -> "${c.col},${c.row},${c.colSpan},${c.rowSpan}\t$n" }

    fun decode(s: String?): Map<String, Cell> {
        if (s.isNullOrBlank()) return emptyMap()
        val out = LinkedHashMap<String, Cell>()
        for (line in s.split('\n')) {
            val tab = line.indexOf('\t'); if (tab <= 0) continue
            val nums = line.substring(0, tab).split(',').map { it.toIntOrNull() ?: Int.MIN_VALUE }
            if (nums.any { it == Int.MIN_VALUE }) continue
            val cell = when (nums.size) {
                2 -> Cell(nums[0], nums[1] * ROWS)
                4 -> Cell(nums[0], nums[1], nums[2], nums[3])
                else -> continue
            }
            val name = line.substring(tab + 1)
            if (name.isEmpty()) continue
            out[name] = clamp(cell)
        }
        return out
    }
}
