package com.eumeter.euweather.core

import com.eumeter.ui.filesmanager.FolderLayout
import com.eumeter.ui.filesmanager.FolderLayout.Cell
import com.eumeter.ui.grid.GRID_COLUMNS
import com.eumeter.ui.grid.GridEdit
import kotlin.math.ceil

/**
 * WHAT A PLACE'S PAGE IS MADE OF (Jim, 2026-11-22: "a default grid
 * arrangement by default but let users customise. The elements are already
 * there"): each part of the page is a tile. [title] is its name while
 * arranging; [rows] how tall it stands on the arranging grid (eumeter's 36 dp
 * rows) — on the page itself a tile is as tall as what it says; [minDp] the
 * width under which it is not drawn beside another (a graph squeezed into a
 * quarter of a phone is nonsense).
 *
 * The ORDER HERE IS THE SUGGESTED ARRANGEMENT: the graph-first page of
 * 2026-11-22, every tile the full width.
 */
enum class PageTile(val key: String, val title: String, val rows: Int, val minDp: Int) {
    HEAD("head", "Now", 3, 240),
    GRAPH("graph", "Graph", GRAPH_ROWS, 300),
    SPAN("span", "How far ahead", 2, 220),
    LINES("lines", "Lines and their figures", 2, 220),
    MODELS("models", "Models", 2, 240),
    DAYS("days", "Days", 4, 300),
    EXPLORE("explore", "Explore the past", 2, 240),
    USUAL("usual", "Usual for the date", 2, 240),
    SUN("sun", "Sun", 2, 240),
    BEST("best", "Which model does best here", 2, 240),
    RADAR("radar", "Radar", 2, 240),
    NEARBY("nearby", "Nearby", 2, 240),
    SOURCE("source", "Source", 2, 240);

    companion object {
        fun of(key: String): PageTile? = entries.firstOrNull { it.key == key }
    }
}

/** The graph's height on the arranging grid as suggested; resized, its plot is that much taller or lower. */
const val GRAPH_ROWS = 5
private const val GRAPH_ROWS_MIN = 3
private const val GRAPH_ROWS_MAX = 10

/**
 * THE PAGE'S ARRANGEMENT: which tiles are on it and where, in the cells of
 * eumeter's home grid (8 columns; ui-core's [GridEdit] answers every placement
 * question and [FolderLayout] keeps it, as for eufiles' folders and eutime's
 * tiles). A tile that is not in the map is not on the page — and is listed to
 * be put back. Pure: cells in, cells out.
 *
 * One arrangement for every place, on this device.
 */
object Arrangement {
    /** Every tile, in the suggested order: tile i is box i for the placement rules. */
    val keys: List<String> = PageTile.entries.map { it.key }

    /** The suggested arrangement: every tile, the full width, in the order of the page as it has always been. */
    val suggested: Map<String, Cell> = run {
        var row = 0
        PageTile.entries.associateTo(LinkedHashMap()) { t -> (t.key to Cell(0, row, GRID_COLUMNS, t.rows)).also { row += t.rows } }
    }

    /** How tall [t] may stand on the arranging grid: the graph within its limits, everything else as tall as it is. */
    fun rowsFor(t: PageTile, asked: Int): Int = if (t == PageTile.GRAPH) asked.coerceIn(GRAPH_ROWS_MIN, GRAPH_ROWS_MAX) else t.rows

    /** The fewest columns [t] may take on a grid [widthDp] wide: never narrower than it can be read. */
    fun minCols(t: PageTile, widthDp: Float): Int =
        if (widthDp <= 0f) GRID_COLUMNS else ceil(t.minDp / (widthDp / GRID_COLUMNS)).toInt().coerceIn(1, GRID_COLUMNS)

    /**
     * [cells] made sound: only tiles there are, inside the grid, each as tall
     * as it may be, none on another (the later one goes to the nearest free
     * cell), and no empty rows between them — a gap means nothing on a page
     * whose tiles are as tall as what they say.
     */
    fun normal(cells: Map<String, Cell>): Map<String, Cell> {
        val known = LinkedHashMap<String, Cell>()
        for ((k, c) in cells) {
            val t = PageTile.of(k) ?: continue
            known[k] = FolderLayout.clamp(c.copy(rowSpan = rowsFor(t, c.rowSpan), page = 0))
        }
        val present = keys.filter { it in known }
        val placed = FolderLayout.place(present, known)
        val up = GridEdit.closeEmptyRows(FolderLayout.boxes(present, placed))
        val out = LinkedHashMap<String, Cell>()
        present.forEachIndexed { i, k -> val c = placed.getValue(k); out[k] = up[i.toLong()]?.let { c.copy(row = it) } ?: c }
        return out
    }

    /** [key] dropped at ([col], [row]): eumeter's move, the tiles it covers bumped to the nearest free cells. */
    fun moved(cells: Map<String, Cell>, key: String, col: Int, row: Int): Map<String, Cell> {
        val present = keys.filter { it in cells }
        return normal(FolderLayout.dropped(present, cells, key, col, row))
    }

    /** [key] resized to [colSpan] × [rowSpan], within its limits ([minCols] on a grid [widthDp] wide, [rowsFor]). */
    fun resized(cells: Map<String, Cell>, key: String, colSpan: Int, rowSpan: Int, widthDp: Float): Map<String, Cell> {
        val t = PageTile.of(key) ?: return cells
        val me = cells[key] ?: return cells
        val cs = colSpan.coerceIn(minCols(t, widthDp), GRID_COLUMNS)
        val present = keys.filter { it in cells }
        // Narrower than the grid from a column it no longer fits at: clamp moves it left (FolderLayout.clamp).
        return normal(FolderLayout.resized(present, cells + (key to me.copy(col = me.col.coerceAtMost(GRID_COLUMNS - cs))), key, cs, rowsFor(t, rowSpan)))
    }

    /** [key] taken off the page; what stood under it closes up. */
    fun removed(cells: Map<String, Cell>, key: String): Map<String, Cell> = normal(cells - key)

    /** [key] put back: at the foot of the page, the full width, to be moved from there. */
    fun added(cells: Map<String, Cell>, key: String): Map<String, Cell> {
        val t = PageTile.of(key) ?: return cells
        if (key in cells) return cells
        return normal(cells + (key to Cell(0, FolderLayout.rows(cells), GRID_COLUMNS, t.rows)))
    }

    /** The tiles that are not on the page, in the suggested order. */
    fun off(cells: Map<String, Cell>): List<PageTile> = PageTile.entries.filter { it.key !in cells }

    // ── Kept as one string: nothing at all while the page is the suggested one (so the suggestion can
    // still be bettered for whoever never arranged), "-" for a page with nothing on it, else FolderLayout's lines. ──
    fun encode(cells: Map<String, Cell>): String? = if (cells == suggested) null else FolderLayout.encode(cells) ?: "-"

    fun decode(s: String?): Map<String, Cell> = when {
        s.isNullOrBlank() -> suggested
        s == "-" -> emptyMap()
        else -> normal(FolderLayout.decode(s))
    }

    /**
     * THE PAGE, FROM THE CELLS. Tiles are as tall as what they say, so the
     * page is not drawn on fixed rows: it is BANDS, top to bottom — a band is
     * the tiles whose rows overlap — and in a band, COLUMNS left to right (the
     * tiles whose columns overlap, one under another), each as wide as its
     * share of the eight columns ([Stack.col], [Stack.span]). A band in which
     * some tile would be narrower than it can be read ([PageTile.minDp] on a
     * page [widthDp] wide — a window made narrow) is drawn one tile under
     * another instead, in reading order. The suggested arrangement is thirteen
     * bands of one full-width tile: the page as it has always been.
     */
    class Stack(val col: Int, val span: Int, val tiles: List<PageTile>)

    fun bands(cells: Map<String, Cell>, widthDp: Float): List<List<Stack>> {
        val all = cells.mapNotNull { (k, c) -> PageTile.of(k)?.let { it to c } }.sortedWith(compareBy({ it.second.row }, { it.second.col }))
        val out = ArrayList<List<Stack>>()
        var i = 0
        while (i < all.size) {
            var end = all[i].second.row + all[i].second.rowSpan
            var j = i + 1
            while (j < all.size && all[j].second.row < end) { end = maxOf(end, all[j].second.row + all[j].second.rowSpan); j++ }
            val band = all.subList(i, j)
            val tooNarrow = band.any { (t, c) -> c.colSpan < minCols(t, widthDp) }
            if (tooNarrow) band.forEach { (t, _) -> out += listOf(Stack(0, GRID_COLUMNS, listOf(t))) }
            else {
                val byCol = band.sortedWith(compareBy({ it.second.col }, { it.second.row }))
                val stacks = ArrayList<Stack>()
                var a = 0
                while (a < byCol.size) {
                    val from = byCol[a].second.col
                    var to = from + byCol[a].second.colSpan
                    var b = a + 1
                    while (b < byCol.size && byCol[b].second.col < to) { to = maxOf(to, byCol[b].second.col + byCol[b].second.colSpan); b++ }
                    stacks += Stack(from, to - from, byCol.subList(a, b).sortedBy { it.second.row }.map { it.first })
                    a = b
                }
                out += stacks
            }
            i = j
        }
        return out
    }
}
