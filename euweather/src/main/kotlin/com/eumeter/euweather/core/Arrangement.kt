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
 * How many rows taller than suggested a tile may be made (Jim, 2026-11-23:
 * "give the lines their figures an extra row of grid and shift everything
 * else down"). The room is the tile's to use: a tile of chips sets them on
 * that many more lines ([chipLines]); any other tile stands that much taller.
 */
const val EXTRA_ROWS_MAX = 6

/**
 * THE PAGE'S ARRANGEMENT: which tiles are on it and where, in the cells of
 * eumeter's home grid (8 columns; ui-core's [GridEdit] answers every placement
 * question and [FolderLayout] keeps it, as for eufiles' folders and eutime's
 * tiles). A tile that is not in the map is not on the page — and is listed to
 * be put back. Pure: cells in, cells out.
 *
 * EVERY TILE HAS ITS PLACE (Jim, 2026-12-03: "each tile to be for its own
 * location … current location graph big center than like other fav places
 * just current temp or other metrics as a grid below it"). A tile is kept
 * under its kind's key ("graph") while it shows the page's own place — every
 * arrangement made before is that, unchanged — or under the kind's key and a
 * saved place's page id ("head@52.52_13.40", "graph@here": [keyOf]) while it
 * shows that place, on whichever page it stands. So one page may hold tiles
 * of several places, each kind at most once per place. Kept in the very
 * lines it always was (FolderLayout's, the name after the tab): nothing to
 * migrate; an older euweather reading a tile of another place skips it.
 *
 * The functions here know nothing of the saved places: the store keeps one
 * arrangement for every place and, where the person asked, one for a page
 * of its own, and takes a removed place's tiles off them (shared/Store.kt).
 */
object Arrangement {
    /** Between a tile's kind and the page id of the place it shows. */
    const val AT = '@'

    /** The tile kept as [key]: its kind, or null for none there is. */
    fun tileOf(key: String): PageTile? = PageTile.of(key.substringBefore(AT))

    /** The page id of the place the tile kept as [key] shows; null = the page's own place. */
    fun placeOf(key: String): String? = key.substringAfter(AT, "").ifEmpty { null }

    /** The key of [t] showing the place of page [page] (null: the page's own place). */
    fun keyOf(t: PageTile, page: String?): String = if (page == null) t.key else "${t.key}$AT$page"

    /** A tile's id on the grids (the edit grid, the page's layout): the same for the same tile, whatever else is on the page. */
    fun idOf(key: String): Long = key.hashCode().toLong() and 0x7fffffffL

    /** The tiles of [cells] in a fixed order (the kinds in the suggested order, the page's own place first): the placement rules' order. */
    fun order(cells: Map<String, Cell>): List<String> =
        cells.keys.filter { tileOf(it) != null }.sortedWith(compareBy({ tileOf(it)!!.ordinal }, { placeOf(it) ?: "" }))

    /** The suggested arrangement: every tile, the full width, in the order of the page as it has always been. */
    val suggested: Map<String, Cell> = run {
        var row = 0
        PageTile.entries.associateTo(LinkedHashMap()) { t -> (t.key to Cell(0, row, GRID_COLUMNS, t.rows)).also { row += t.rows } }
    }

    /**
     * How tall [t] may stand on the arranging grid: the graph within its limits (its plot grows and shrinks with
     * it); every other tile never lower than it is suggested (it is as tall as what it says) and up to
     * [EXTRA_ROWS_MAX] rows taller.
     */
    fun rowsFor(t: PageTile, asked: Int): Int =
        if (t == PageTile.GRAPH) asked.coerceIn(GRAPH_ROWS_MIN, GRAPH_ROWS_MAX) else asked.coerceIn(t.rows, t.rows + EXTRA_ROWS_MAX)

    /** The rows the person has given the tile [key] beyond the suggested ones (none for the graph: its rows are its plot's height). */
    fun extraRows(cells: Map<String, Cell>, key: String): Int {
        val t = tileOf(key) ?: return 0
        return if (t == PageTile.GRAPH) 0 else ((cells[key]?.rowSpan ?: t.rows) - t.rows).coerceIn(0, EXTRA_ROWS_MAX)
    }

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
            val t = tileOf(k) ?: continue
            known[k] = FolderLayout.clamp(c.copy(rowSpan = rowsFor(t, c.rowSpan), page = 0))
        }
        val present = order(known)
        val placed = FolderLayout.place(present, known)
        val up = GridEdit.closeEmptyRows(FolderLayout.boxes(present, placed))
        val out = LinkedHashMap<String, Cell>()
        present.forEachIndexed { i, k -> val c = placed.getValue(k); out[k] = up[i.toLong()]?.let { c.copy(row = it) } ?: c }
        return out
    }

    /** [key] dropped at ([col], [row]): eumeter's move, the tiles it covers bumped to the nearest free cells. */
    fun moved(cells: Map<String, Cell>, key: String, col: Int, row: Int): Map<String, Cell> {
        return normal(FolderLayout.dropped(order(cells), cells, key, col, row))
    }

    /** [key] resized to [colSpan] × [rowSpan], within its limits ([minCols] on a grid [widthDp] wide, [rowsFor]). */
    fun resized(cells: Map<String, Cell>, key: String, colSpan: Int, rowSpan: Int, widthDp: Float): Map<String, Cell> {
        val t = tileOf(key) ?: return cells
        val me = cells[key] ?: return cells
        val cs = colSpan.coerceIn(minCols(t, widthDp), GRID_COLUMNS)
        val present = order(cells)
        // Narrower than the grid from a column it no longer fits at: clamp moves it left (FolderLayout.clamp).
        return normal(FolderLayout.resized(present, cells + (key to me.copy(col = me.col.coerceAtMost(GRID_COLUMNS - cs))), key, cs, rowsFor(t, rowSpan)))
    }

    /** [key] taken off the page; what stood under it closes up. */
    fun removed(cells: Map<String, Cell>, key: String): Map<String, Cell> = normal(cells - key)

    /** [key] put back (or added: a tile of another place): at the foot of the page, the full width, to be moved from there. */
    fun added(cells: Map<String, Cell>, key: String): Map<String, Cell> {
        val t = tileOf(key) ?: return cells
        if (key in cells) return cells
        return normal(cells + (key to Cell(0, FolderLayout.rows(cells), GRID_COLUMNS, t.rows)))
    }

    /**
     * The tile [key] made to show the place of page [page] instead (null: the page's own place), where it stands and
     * at its size. Unchanged when that place already has a tile of that kind here.
     */
    fun retargeted(cells: Map<String, Cell>, key: String, page: String?): Map<String, Cell> {
        val t = tileOf(key) ?: return cells
        val c = cells[key] ?: return cells
        val to = keyOf(t, page)
        if (to == key || to in cells) return cells
        val out = LinkedHashMap<String, Cell>()
        for ((k, v) in cells) if (k == key) out[to] = c else out[k] = v
        return normal(out)
    }

    /** [cells] without the tiles showing the place of page [page] (the place was removed); what stood under them closes up. */
    fun withoutPlace(cells: Map<String, Cell>, page: String): Map<String, Cell> =
        if (cells.keys.none { placeOf(it) == page }) cells else normal(cells.filterKeys { placeOf(it) != page })

    /** The tiles of the page's own place that are not on the page, in the suggested order. */
    fun off(cells: Map<String, Cell>): List<PageTile> = offFor(cells, null)

    /** The tiles of the place of page [page] (null: the page's own) that are not on the page, in the suggested order. */
    fun offFor(cells: Map<String, Cell>, page: String?): List<PageTile> = PageTile.entries.filter { keyOf(it, page) !in cells }

    // ── Kept as one string: nothing at all while the page is the suggested one (so the suggestion can
    // still be bettered for whoever never arranged), "-" for a page with nothing on it, else FolderLayout's lines. ──
    fun encode(cells: Map<String, Cell>): String? = if (cells == suggested) null else FolderLayout.encode(cells) ?: "-"

    fun decode(s: String?): Map<String, Cell> = when {
        s.isNullOrBlank() -> suggested
        s == "-" -> emptyMap()
        else -> normal(FolderLayout.decode(s))
    }

    /**
     * THE PAGE, FROM THE CELLS, as the shared grid is to draw it (ui-core's
     * PanelGridLayout with content rows: a tile keeps its columns and is as
     * tall as what it says). The cells as they are — but a BAND (the tiles
     * whose rows overlap) in which some tile would be narrower than it can be
     * read ([PageTile.minDp] on a page [widthDp] wide: a window made narrow)
     * is taken apart, its tiles the full width one under another in reading
     * order; they are side by side again when the window widens. The
     * suggested arrangement comes back as it is at any width: the page as it
     * has always been. In reading order.
     */
    fun drawn(cells: Map<String, Cell>, widthDp: Float): Map<String, Cell> {
        val all = cells.mapNotNull { (k, c) -> tileOf(k)?.let { k to c } }.sortedWith(compareBy({ it.second.row }, { it.second.col }))
        val out = LinkedHashMap<String, Cell>()
        var shift = 0       // the rows that bands taken apart above have added
        var i = 0
        while (i < all.size) {
            var end = all[i].second.row + all[i].second.rowSpan
            var j = i + 1
            while (j < all.size && all[j].second.row < end) { end = maxOf(end, all[j].second.row + all[j].second.rowSpan); j++ }
            val band = all.subList(i, j)
            if (band.any { (k, c) -> c.colSpan < minCols(tileOf(k)!!, widthDp) }) {
                var row = all[i].second.row + shift
                for ((k, c) in band) { out[k] = Cell(0, row, GRID_COLUMNS, c.rowSpan); row += c.rowSpan }
                shift = row - end
            } else for ((k, c) in band) out[k] = c.copy(row = c.row + shift)
            i = j
        }
        return out
    }
}

/**
 * CHIPS ON SEVERAL LINES (Jim, 2026-11-23: the chips "should … go onto
 * multiple lines if box for them is big enough"). Chips [widths] wide with
 * [gap] between them are set on at most [lines] lines, each line filled
 * before the next is begun, in a strip [avail] wide — or, when they do not
 * fit in that, in the narrowest strip wider than it in which they do (the
 * strip then scrolls sideways: a chip is never squeezed and never lost).
 * Returns the strip's width and, for each chip, the line it stands on.
 */
fun chipLines(widths: List<Int>, gap: Int, avail: Int, lines: Int): Pair<Int, List<Int>> {
    fun wrap(w: Int): List<Int> {
        val out = ArrayList<Int>(widths.size)
        var line = 0
        var x = 0
        for (cw in widths) {
            if (x > 0 && x + gap + cw > w) { line++; x = 0 }
            x += (if (x > 0) gap else 0) + cw
            out += line
        }
        return out
    }
    if (widths.isEmpty()) return avail.coerceAtLeast(0) to emptyList()
    val n = lines.coerceAtLeast(1)
    var lo = maxOf(avail, widths.max())
    if ((wrap(lo).last() + 1) <= n) return lo to wrap(lo)
    var hi = widths.sum() + gap * (widths.size - 1)     // everything on one line
    while (lo + 1 < hi) {
        val mid = (lo + hi) / 2
        if (wrap(mid).last() + 1 <= n) hi = mid else lo = mid
    }
    return hi to wrap(hi)
}

/**
 * THE PERSON'S ORDER OF A SET OF CHIPS, as kept ([kept]: their keys, comma
 * separated): those named, in that order, then any the list does not name
 * (a line added to the app since) in the app's own order. Nothing kept is
 * the app's order.
 */
fun <T> orderOf(kept: String?, all: List<T>, key: (T) -> String): List<T> {
    if (kept.isNullOrBlank()) return all
    val named = kept.split(',').mapNotNull { k -> all.firstOrNull { key(it) == k } }.distinct()
    return named + all.filter { it !in named }
}

/** [order] as it is kept: nothing at all while it is the app's own order ([all]). */
fun <T> keptOrder(order: List<T>, all: List<T>, key: (T) -> String): String? =
    if (order == all) null else order.joinToString(",") { key(it) }
