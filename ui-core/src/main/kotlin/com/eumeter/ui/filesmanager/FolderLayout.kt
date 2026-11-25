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
 * PAGES, as eumeter's home has them (2026-11-20): a tile stands on a page
 * ([Cell.page]); a drag held at the grid's edge carries it to the next page
 * (or a new one), and the pages are simply the distinct pages tiles stand on
 * ([pages]). Tiles nobody arranged flow on page 0. Every placement question
 * is asked within one page.
 *
 * Pure: names in, cells out.
 */
object FolderLayout {
    /** A tile's width, in columns, until resized. */
    const val SPAN = 2
    /** A tile's height, in eumeter's 36 dp rows, until resized. */
    const val ROWS = 3
    /** Tiles per row, at the usual size. */
    const val PER_ROW = GRID_COLUMNS / SPAN

    data class Cell(val col: Int, val row: Int, val colSpan: Int = SPAN, val rowSpan: Int = ROWS, val page: Int = 0)

    /** Clamped into the grid: at least 1×1, at most the grid's width and 16 rows (eumeter's resize limit). */
    fun clamp(c: Cell): Cell {
        val cs = c.colSpan.coerceIn(1, GRID_COLUMNS)
        val rs = c.rowSpan.coerceIn(1, 16)
        return Cell(c.col.coerceIn(0, GRID_COLUMNS - cs), c.row.coerceAtLeast(0), cs, rs, c.page)
    }

    /** The pages the placement stands on, in order (eumeter's pagesOf); page 0 alone for an empty folder. */
    fun pages(placed: Map<String, Cell>): List<Int> = placed.values.map { it.page }.distinct().sorted().ifEmpty { listOf(0) }

    /**
     * Where every one of [order] goes: the arranged ones at their cells (in
     * reading order; one that would overlap an earlier one goes to the nearest
     * free cell), then the rest, in order, into the first free cells.
     * Duplicate names (possible in eumeter's cabinet views) keep the first's
     * cell; later twins flow.
     */
    fun place(order: List<String>, arranged: Map<String, Cell>,
              /** The size the flowing tiles take (the grid's zoom, [Zoom.GRID]): columns, rows. */
              span: Int = SPAN, rows: Int = ROWS): Map<String, Cell> {
        val w = span.coerceIn(1, GRID_COLUMNS); val h = rows.coerceIn(1, 16)
        val out = LinkedHashMap<String, Cell>(order.size * 2)
        val byPage = HashMap<Int, HashSet<Pair<Int, Int>>>()
        fun occupiedOn(page: Int) = byPage.getOrPut(page) { HashSet() }
        fun take(name: String, c: Cell) {
            out[name] = c
            val occupied = occupiedOn(c.page)
            for (dr in 0 until c.rowSpan) for (dc in 0 until c.colSpan) occupied += (c.col + dc) to (c.row + dr)
        }
        fun free(c: Cell): Boolean {
            val occupied = occupiedOn(c.page)
            return (0 until c.rowSpan).all { dr -> (0 until c.colSpan).all { dc -> ((c.col + dc) to (c.row + dr)) !in occupied } }
        }
        val present = order.toHashSet()
        arranged.entries.filter { it.key in present }
            .map { it.key to clamp(it.value) }
            .sortedWith(compareBy({ it.second.page }, { it.second.row }, { it.second.col }, { it.first }))
            .forEach { (name, c) ->
                if (free(c)) take(name, c)
                else { val (fc, fr) = GridEdit.nearestFreeCell(c.colSpan, c.rowSpan, c.col, c.row, occupiedOn(c.page)); take(name, c.copy(col = fc, row = fr)) }
            }
        // the flow: a cursor in reading order, steps of SPAN (GridEdit.firstFreeCell's rule, without rescanning from the top)
        var row = 0; var col = 0
        for (name in order) {
            if (name in out) continue
            while (!free(Cell(col, row, w, h))) { col += w; if (col > GRID_COLUMNS - w) { col = 0; row++ } }
            take(name, Cell(col, row, w, h))
            col += w; if (col > GRID_COLUMNS - w) { col = 0; row++ }
        }
        return out
    }

    /** The placement as eumeter's placement rules see it: tile i of [order] is box i. Files never join
     *  (no compound, no door): every overlap is a bump. [page]: only that page's tiles (null: all). */
    fun boxes(order: List<String>, placed: Map<String, Cell>, page: Int? = null): List<GridEdit.Box> =
        order.mapIndexedNotNull { i, n -> placed[n]?.takeIf { page == null || it.page == page }?.let { c -> GridEdit.Box(i.toLong(), c.col, c.row, c.colSpan, c.rowSpan, isSpacer = true) } }

    /**
     * [name] dropped at ([col],[row]) — eumeter's move, or its bump: every tile its footprint covers goes to
     * the nearest free cell (GridEdit.displacementsFor, the bump preview's own answer). Returns what is
     * stored afterwards: the folder pinned as [placed] showed it, with the drop made.
     */
    fun dropped(order: List<String>, placed: Map<String, Cell>, name: String, col: Int, row: Int): Map<String, Cell> {
        val id = order.indexOf(name).takeIf { it >= 0 } ?: return placed
        val me = placed[name] ?: return placed
        val to = clamp(me.copy(col = col, row = row))
        val pushes = GridEdit.displacementsFor(id.toLong(), to.col, to.row, to.colSpan, to.rowSpan, boxes(order, placed, me.page))
        return apply(order, placed, name, to, pushes)
    }

    /** [name] resized in place to [colSpan]×[rowSpan], the tiles it now covers pushed aside ([pushes], as the
     *  edit grid worked them out — or worked out here when null). */
    fun resized(order: List<String>, placed: Map<String, Cell>, name: String, colSpan: Int, rowSpan: Int,
                pushes: List<Triple<Long, Int, Int>>? = null): Map<String, Cell> {
        val id = order.indexOf(name).takeIf { it >= 0 } ?: return placed
        val me = placed[name] ?: return placed
        val to = clamp(me.copy(colSpan = colSpan, rowSpan = rowSpan))
        val p = pushes ?: GridEdit.resizePushesFor(id.toLong(), to.col, to.row, to.colSpan, to.rowSpan, boxes(order, placed, me.page))
        return apply(order, placed, name, to, p)
    }

    /** Every one of [names] to one size, in reading order — eumeter's pick bar ("make all 2x2"). */
    fun resizedAll(order: List<String>, placed: Map<String, Cell>, names: Collection<String>, colSpan: Int, rowSpan: Int): Map<String, Cell> {
        var now = placed
        names.mapNotNull { n -> placed[n]?.let { n to it } }
            .sortedWith(compareBy({ it.second.page }, { it.second.row }, { it.second.col }))
            .forEach { (n, _) -> now = resized(order, now, n, colSpan, rowSpan) }
        return now
    }

    /** [name] carried to the next page in [direction] (eumeter's edge-dwell: the next page there, or a new one,
     *  [adjacentPage]) into its first free cell. */
    fun movedToPage(order: List<String>, placed: Map<String, Cell>, name: String, direction: Int): Map<String, Cell> {
        val me = placed[name] ?: return placed
        val target = com.eumeter.ui.grid.adjacentPage(pages(placed), me.page, direction)
        val occupied = HashSet<Pair<Int, Int>>()
        placed.forEach { (n, c) -> if (n != name && c.page == target) for (dr in 0 until c.rowSpan) for (dc in 0 until c.colSpan) occupied += (c.col + dc) to (c.row + dr) }
        val (fc, fr) = GridEdit.firstFreeCell(me.colSpan, me.rowSpan, occupied)
        val out = LinkedHashMap(placed)
        out[name] = me.copy(col = fc, row = fr, page = target)
        return out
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

    /** Rows the placement takes on [page] (0 for an empty folder). */
    fun rows(placed: Map<String, Cell>, page: Int = 0): Int = placed.values.filter { it.page == page }.maxOfOrNull { it.row + it.rowSpan } ?: 0

    // ── stored as one line per tile: "<col>,<row>,<colSpan>,<rowSpan>\t<name>", ",<page>" after the span off page 0 ──
    // (before 2026-11-20 "<col>,<row>\t<name>", a row then being one tile tall: read as the default size, rows × ROWS)
    fun encode(m: Map<String, Cell>): String? =
        m.filterKeys { '\n' !in it }.takeIf { it.isNotEmpty() }?.entries?.joinToString("\n") { (n, c) ->
            "${c.col},${c.row},${c.colSpan},${c.rowSpan}" + (if (c.page != 0) ",${c.page}" else "") + "\t$n"
        }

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
                5 -> Cell(nums[0], nums[1], nums[2], nums[3], nums[4])
                else -> continue
            }
            val name = line.substring(tab + 1)
            if (name.isEmpty()) continue
            out[name] = clamp(cell)
        }
        return out
    }
}
