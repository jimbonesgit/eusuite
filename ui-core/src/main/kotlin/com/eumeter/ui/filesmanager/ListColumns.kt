package com.eumeter.ui.filesmanager

import com.eumeter.look.EuSort
import com.eumeter.ui.files.FileKinds

/**
 * THE LIST WITH COLUMNS (GNOME's list view): Name, Size, Type, Modified as
 * headings over the rows on a wide window. A heading's click sorts by it (a
 * second click turns the order round); the edge of a heading drags to make
 * its column wider or narrower, and the widths are kept on this device.
 * Pure: what a click chooses, the widths as text, and the order of a listing.
 */
internal object ListColumns {
    enum class Col(val label: String, val sort: SortBy, val defaultWidth: Int) {
        NAME("Name", SortBy.NAME, 0), SIZE("Size", SortBy.SIZE, 96), KIND("Type", SortBy.KIND, 140), DATE("Modified", SortBy.DATE, 150),
    }

    /** The columns after Name, which have widths of their own (Name takes what is left). */
    val SIZED = listOf(Col.SIZE, Col.KIND, Col.DATE)
    const val MIN_WIDTH = 56
    const val MAX_WIDTH = 480
    /** Name never gets narrower than this: the other columns stop growing first. */
    const val MIN_NAME = 160

    /**
     * A heading clicked while [now] is the order: the same column turns the order round; another starts in its
     * usual direction (names and types A→Z, sizes and dates biggest / newest first, as the sort control does).
     */
    fun clicked(now: EuSort<SortBy>, col: Col): EuSort<SortBy> =
        if (now.key == col.sort) EuSort(col.sort, ascending = !now.ascending)
        else EuSort(col.sort, ascending = col == Col.NAME || col == Col.KIND)

    /** Widths, in dp, as kept: "SIZE:96,KIND:140,DATE:150". Missing or broken parts are the defaults. */
    fun decode(text: String?): Map<Col, Int> {
        val got = text.orEmpty().split(',').mapNotNull { p ->
            val k = p.substringBefore(':', ""); val v = p.substringAfter(':', "").toIntOrNull()
            SIZED.firstOrNull { it.name == k }?.let { c -> v?.let { c to clamp(it) } }
        }.toMap()
        return SIZED.associateWith { got[it] ?: it.defaultWidth }
    }

    /** Null when every width is the default (nothing need be kept). */
    fun encode(w: Map<Col, Int>): String? =
        if (SIZED.all { (w[it] ?: it.defaultWidth) == it.defaultWidth }) null
        else SIZED.joinToString(",") { "${it.name}:${clamp(w[it] ?: it.defaultWidth)}" }

    fun clamp(w: Int) = w.coerceIn(MIN_WIDTH, MAX_WIDTH)

    /** [col]'s width dragged by [delta] dp, within its limits and leaving Name at least [MIN_NAME] of [total]. */
    fun resized(w: Map<Col, Int>, col: Col, delta: Int, total: Int): Map<Col, Int> {
        val others = SIZED.filter { it != col }.sumOf { w[it] ?: it.defaultWidth }
        val most = (total - MIN_NAME - others).coerceAtLeast(MIN_WIDTH)
        return w + (col to ((w[col] ?: col.defaultWidth) + delta).coerceIn(MIN_WIDTH, minOf(MAX_WIDTH, most)))
    }

    /**
     * A listing in [sort]'s order: folders first, then the chosen order within each. A folder has no size of its
     * own here: under Size folders go by how much is in them, then by name (U119). [SortBy.HOME] keeps the
     * listing's own order (eumeter's places, as home mixes them); [SortBy.CUSTOM] is placed by the arrangement.
     */
    fun ordered(l: List<Item>, sort: SortBy, descending: Boolean): List<Item> {
        val by: Comparator<Item> = when (sort) {
            // (each name lowercased once, not at every comparison: thousands of files sort on the screen's thread)
            // NATURAL ORDER (GNOME's Files, g_utf8_collate_key_for_filename): photo-2 before photo-10, a number read as a number
            SortBy.NAME -> { val low = java.util.IdentityHashMap<Item, String>(l.size * 2).apply { l.forEach { put(it, it.name.lowercase()) } }
                Comparator { a, b -> NaturalNames.compareLower(low[a]!!, low[b]!!) } }
            SortBy.DATE -> compareBy { it.modified }
            SortBy.SIZE -> compareBy<Item> { if (it.isDir) (it.children ?: 0).toLong() else it.size }.then(NaturalNames.ITEMS)
            SortBy.KIND -> compareBy<Item> { FileKinds.of(it.name, it.mime).ordinal }.then(NaturalNames.ITEMS)
            SortBy.HOME, SortBy.CUSTOM -> compareBy { 0 }
        }
        return if (sort == SortBy.HOME) (if (descending) l.reversed() else l)
        else l.sortedWith(compareBy<Item> { !it.isDir }.then(if (descending) by.reversed() else by))
    }
}

/**
 * ZOOM (GNOME's Ctrl+plus / Ctrl+minus / Ctrl+0, Ctrl+wheel): the size things
 * are shown at, kept for the list and for the grid apart, as GNOME keeps one
 * for each view. The grid is eumeter's cells, so its zoom is the size the
 * tiles take (columns × rows) — a tile resized by hand keeps its own size.
 */
internal object Zoom {
    /** The list's picture sizes, in dp; [LIST_USUAL] is the one it starts at. */
    val LIST = listOf(24, 32, 40, 56, 72)
    const val LIST_USUAL = 2
    /** The grid's tile sizes, columns × rows of eumeter's grid (8 columns, 36 dp rows). */
    val GRID = listOf(1 to 2, 2 to 2, 2 to 3, 4 to 4, 4 to 6)
    const val GRID_USUAL = 2

    fun usual(grid: Boolean) = if (grid) GRID_USUAL else LIST_USUAL
    fun levels(grid: Boolean) = if (grid) GRID.size else LIST.size

    /** One step in or out from [level], never past the ends. */
    fun stepped(level: Int, grid: Boolean, by: Int): Int = (level + by).coerceIn(0, levels(grid) - 1)

    fun decode(text: String?, grid: Boolean): Int = text?.toIntOrNull()?.takeIf { it in 0 until levels(grid) } ?: usual(grid)
    fun encode(level: Int, grid: Boolean): String? = if (level == usual(grid)) null else level.toString()
}

/**
 * NAMES IN NATURAL ORDER, as GNOME's Files and every desktop file manager sorts them: case aside, and a run of digits
 * read as the number it is ("photo-2" before "photo-10", "Chapter 9" before "Chapter 10"; "007" and "7" tie on the
 * number and then go by their zeros). No allocation per comparison: twenty thousand names sort on the screen's thread.
 */
internal object NaturalNames {
    val ITEMS: Comparator<Item> = Comparator { a, b -> compare(a.name, b.name) }

    fun compare(a: String, b: String): Int = compareLower(a.lowercase(), b.lowercase()).let { if (it != 0) it else a.compareTo(b) }

    /** [a] and [b] already lowercased. */
    fun compareLower(a: String, b: String): Int {
        var i = 0; var j = 0
        while (i < a.length && j < b.length) {
            val ca = a[i]; val cb = b[j]
            if (ca.isAsciiDigit() && cb.isAsciiDigit()) {
                // the two numbers: past their leading zeros, the longer is bigger, else the first digit that differs decides
                var si = i; while (si < a.length && a[si] == '0') si++
                var sj = j; while (sj < b.length && b[sj] == '0') sj++
                var ei = si; while (ei < a.length && a[ei].isAsciiDigit()) ei++
                var ej = sj; while (ej < b.length && b[ej].isAsciiDigit()) ej++
                val la = ei - si; val lb = ej - sj
                if (la != lb) return la - lb
                for (k in 0 until la) { val d = a[si + k] - b[sj + k]; if (d != 0) return d }
                // the same number: fewer leading zeros first ("7" before "007")
                val za = si - i; val zb = sj - j
                if (za != zb) return za - zb
                i = ei; j = ej
            } else {
                if (ca != cb) return ca - cb
                i++; j++
            }
        }
        return (a.length - i) - (b.length - j)
    }

    private fun Char.isAsciiDigit() = this in '0'..'9'
}
