package com.eumeter.ui.filesmanager

import com.eumeter.ui.filesmanager.FolderLayout.Cell
import com.eumeter.ui.grid.GRID_COLUMNS
import com.eumeter.ui.grid.GridEdit
import kotlin.math.ceil

/**
 * EUFILES' HOME IS THE PERSON'S (Jim, 2026-11-23: "the home for eufiles is
 * just that a home for eufiles so users can customise as much as they like,
 * current is a good baseline to suggest to them"; docs/GRID_PRINCIPLE.md).
 *
 * Home is tiles on the family's grid. The PARTS it has always had ([Part]:
 * Recent, this device, eumeter's record, the other devices…) in the order it
 * has always had them, each the full width, are the SUGGESTED arrangement;
 * beside them the person's own SHORTCUTS, a tile for any folder or file
 * ([pinKey]). Every tile can be moved, made narrower or wider, taken off and
 * put back, and the suggestion is always one tap away.
 *
 * The same arithmetic as euweather's place page (its core/Arrangement.kt):
 * cells of eumeter's 8-column grid, every placement question answered by
 * ui-core's [GridEdit] through [FolderLayout]. Pure: keys and cells in,
 * cells out.
 */
object HomeLayout {
    /**
     * A part of home as it was designed. [rows]: how tall it stands on the arranging grid (on home itself a
     * part is as tall as what it says); [minDp]: the width under which it is not drawn beside another tile.
     */
    enum class Part(val key: String, val title: String, val rows: Int, val minDp: Int = 240) {
        RECENT("recent", "Recent", 3),
        DEVICE("device", "This device", 5),
        KINDS("kinds", "By kind", 3),
        STARRED("starred", "Starred", 1),
        BOOKMARKS("bookmarks", "Bookmarks", 2),
        RECORD("record", "eumeter", 2),
        OTHERS("others", "Your other devices", 3);

        companion object { fun of(key: String): Part? = entries.firstOrNull { it.key == key } }
    }

    /** A shortcut's key: the folder or file it opens. */
    const val PIN = "pin:"
    fun pinKey(loc: Loc) = PIN + loc.root + "|" + loc.path
    fun isPin(key: String) = key.startsWith(PIN)

    /** A shortcut as it lands: a quarter of the width, two rows; it may be made 1 to 4 rows tall. */
    const val PIN_COLS = 2
    const val PIN_ROWS = 2
    private const val PIN_MAX_ROWS = 4
    private const val PIN_MIN_DP = 64

    /** Home as designed: [parts] in their order, each the full width. */
    fun suggested(parts: List<Part>): Map<String, Cell> {
        var row = 0
        return parts.sortedBy { it.ordinal }.associateTo(LinkedHashMap()) { p -> (p.key to Cell(0, row, GRID_COLUMNS, p.rows)).also { row += p.rows } }
    }

    /** The tiles in one fixed order (the parts as designed, then the shortcuts as added): tile i is box i for the placement rules. */
    fun order(cells: Map<String, Cell>): List<String> =
        Part.entries.map { it.key }.filter { it in cells } + cells.keys.filter(::isPin)

    internal fun rowsFor(key: String, asked: Int): Int = Part.of(key)?.rows ?: asked.coerceIn(1, PIN_MAX_ROWS)

    /** The fewest columns [key] may take on a grid [widthDp] wide: never narrower than it can be read. */
    fun minCols(key: String, widthDp: Float): Int {
        val min = Part.of(key)?.minDp ?: PIN_MIN_DP
        return if (widthDp <= 0f) (if (isPin(key)) 1 else GRID_COLUMNS) else ceil(min / (widthDp / GRID_COLUMNS)).toInt().coerceIn(1, GRID_COLUMNS)
    }

    /**
     * [cells] made sound: only the parts this device has ([parts]) and shortcuts, inside the grid, each as
     * tall as it may be, none on another (the later goes to the nearest free cell), no empty rows between.
     */
    fun normal(cells: Map<String, Cell>, parts: List<Part>): Map<String, Cell> {
        val has = parts.mapTo(HashSet()) { it.key }
        val known = LinkedHashMap<String, Cell>()
        for ((k, c) in cells) if (k in has || isPin(k)) known[k] = FolderLayout.clamp(c.copy(rowSpan = rowsFor(k, c.rowSpan), page = 0))
        val present = order(known)
        val placed = FolderLayout.place(present, known)
        val up = GridEdit.closeEmptyRows(FolderLayout.boxes(present, placed))
        val out = LinkedHashMap<String, Cell>()
        present.forEachIndexed { i, k -> val c = placed.getValue(k); out[k] = up[i.toLong()]?.let { c.copy(row = it) } ?: c }
        return out
    }

    /** [key] dropped at ([col], [row]): eumeter's move, what it covers bumped to the nearest free cells. */
    fun moved(cells: Map<String, Cell>, parts: List<Part>, key: String, col: Int, row: Int): Map<String, Cell> =
        normal(FolderLayout.dropped(order(cells), cells, key, col, row), parts)

    /** [key] resized to [colSpan] × [rowSpan], within its limits ([minCols] on a grid [widthDp] wide). */
    fun resized(cells: Map<String, Cell>, parts: List<Part>, key: String, colSpan: Int, rowSpan: Int, widthDp: Float): Map<String, Cell> {
        val me = cells[key] ?: return cells
        val cs = colSpan.coerceIn(minCols(key, widthDp), GRID_COLUMNS)
        return normal(FolderLayout.resized(order(cells), cells + (key to me.copy(col = me.col.coerceAtMost(GRID_COLUMNS - cs))), key, cs, rowsFor(key, rowSpan)), parts)
    }

    /** [key] taken off home; what stood under it closes up. */
    fun removed(cells: Map<String, Cell>, parts: List<Part>, key: String): Map<String, Cell> = normal(cells - key, parts)

    /** [key] put on home: a part at the foot, the full width; a shortcut in the first free cell after the last tile's row begins. */
    fun added(cells: Map<String, Cell>, parts: List<Part>, key: String): Map<String, Cell> {
        if (key in cells) return cells
        val part = Part.of(key)
        if (part != null) return normal(cells + (key to Cell(0, FolderLayout.rows(cells), GRID_COLUMNS, part.rows)), parts)
        if (!isPin(key)) return cells
        // beside the last shortcut when there is room on its row, else on a new row at the foot
        val occupied = HashSet<Pair<Int, Int>>()
        cells.values.forEach { c -> for (dr in 0 until c.rowSpan) for (dc in 0 until c.colSpan) occupied += (c.col + dc) to (c.row + dr) }
        val from = cells.entries.filter { isPin(it.key) }.maxOfOrNull { it.value.row } ?: FolderLayout.rows(cells)
        var row = from
        while (true) {
            for (col in 0..GRID_COLUMNS - PIN_COLS)
                if ((0 until PIN_ROWS).all { dr -> (0 until PIN_COLS).all { dc -> ((col + dc) to (row + dr)) !in occupied } })
                    return normal(cells + (key to Cell(col, row, PIN_COLS, PIN_ROWS)), parts)
            row++
        }
    }

    /**
     * HOME, FROM WHAT IS KEPT: nothing kept ([stored] null) is the suggestion. Otherwise the kept cells, and
     * any part this device has since gained (eumeter's folder connected) that the person did not take off
     * ([off]) at the foot — a part never goes missing because it arrived after home was arranged.
     */
    fun cells(stored: Map<String, Cell>?, off: Set<String>, parts: List<Part>): Map<String, Cell> {
        if (stored == null) return suggested(parts)
        var now = normal(stored, parts)
        for (p in parts.sortedBy { it.ordinal }) if (p.key !in now && p.key !in off) now = added(now, parts, p.key)
        return now
    }

    /** The parts taken off home, in their order: to be put back. */
    fun off(cells: Map<String, Cell>, parts: List<Part>): List<Part> = parts.sortedBy { it.ordinal }.filter { it.key !in cells }

    /**
     * HOME AS DRAWN on a page [widthDp] wide (ui-core's PanelGridLayout with content rows: a tile keeps its
     * columns and is as tall as what it says). A BAND (tiles whose rows overlap) in which some tile would be
     * narrower than it can be read is taken apart, its tiles one under another in reading order — a part the
     * full width, shortcuts keeping their own width side by side where they fit; they stand as arranged again
     * when the window widens. The suggested arrangement is the same at any width. In reading order.
     */
    fun drawn(cells: Map<String, Cell>, widthDp: Float): Map<String, Cell> {
        val all = cells.entries.map { it.key to it.value }.sortedWith(compareBy({ it.second.row }, { it.second.col }))
        val out = LinkedHashMap<String, Cell>()
        var shift = 0
        var i = 0
        while (i < all.size) {
            var end = all[i].second.row + all[i].second.rowSpan
            var j = i + 1
            while (j < all.size && all[j].second.row < end) { end = maxOf(end, all[j].second.row + all[j].second.rowSpan); j++ }
            val band = all.subList(i, j)
            if (band.any { (k, c) -> c.colSpan < minCols(k, widthDp) }) {
                var row = all[i].second.row + shift
                var col = 0; var lineRows = 0
                for ((k, c) in band) {
                    val cs = if (isPin(k)) maxOf(c.colSpan, minCols(k, widthDp)) else GRID_COLUMNS
                    if (col + cs > GRID_COLUMNS) { row += lineRows; col = 0; lineRows = 0 }
                    out[k] = Cell(col, row, cs, c.rowSpan)
                    col += cs; lineRows = maxOf(lineRows, c.rowSpan)
                }
                row += lineRows
                shift = row - end
            } else for ((k, c) in band) out[k] = c.copy(row = c.row + shift)
            i = j
        }
        return out
    }
}
