package com.eumeter.ui.filesmanager

import com.eumeter.look.EuSort
import com.eumeter.ui.files.FileKinds

/**
 * THE LIST WITH COLUMNS (GNOME's list view): Name, Size, Type, Modified as
 * headings over the rows on a wide window. A heading's click sorts by it (a
 * second click turns the order round); the edge of a heading drags to make
 * its column as wide or as narrow as wanted, and the widths are kept on this device.
 * Pure: what a click chooses, the widths as text, and the order of a listing.
 */
internal object ListColumns {
    enum class Col(val label: String, val sort: SortBy, val defaultWidth: Int) {
        NAME("Name", SortBy.NAME, 0), WHERE("Where", SortBy.WHERE, 200), USED("Used", SortBy.USED, 150),
        SIZE("Size", SortBy.SIZE, 96), KIND("Type", SortBy.KIND, 140), DATE("Modified", SortBy.DATE, 150),
    }

    /** The columns after Name, which always have widths of their own. */
    val SIZED = Col.entries - Col.NAME
    /** A folder's columns, in order. */
    val FOLDER = listOf(Col.NAME, Col.SIZE, Col.KIND, Col.DATE)
    /** What was found below a folder, or in many: where each is comes after its name. */
    val FOUND = listOf(Col.NAME, Col.WHERE, Col.SIZE, Col.KIND, Col.DATE)
    /** No column gets narrower than this: its heading can still be read and its edge still be taken hold of. */
    const val MIN_WIDTH = 56
    /** Not a limit anyone reaches (Jim, 2026-12-17: "cant resize column more than a limited amount"): only a broken setting's. */
    const val MAX_WIDTH = 10_000
    /** What Name has where the others leave it less (a narrow window), unless it was dragged narrower itself. */
    const val NAME_ROOM = 160

    /**
     * A heading clicked while [now] is the order: the same column turns the order round; another starts in its
     * usual direction (names and types A→Z, sizes and dates biggest / newest first, as the sort control does).
     */
    fun clicked(now: EuSort<SortBy>, col: Col): EuSort<SortBy> =
        if (now.key == col.sort) EuSort(col.sort, ascending = !now.ascending)
        else EuSort(col.sort, ascending = col == Col.NAME || col == Col.KIND || col == Col.WHERE)

    /**
     * Widths, in dp, as kept: "SIZE:96,KIND:140,DATE:150". Missing or broken parts are the defaults. Name's is kept only
     * where it was dragged to something of its own (wider than the window has room for, or very narrow); without one it
     * takes what the others leave, and [NAME_ROOM] where they leave less.
     */
    fun decode(text: String?): Map<Col, Int> {
        val got = text.orEmpty().split(',').mapNotNull { p ->
            val k = p.substringBefore(':', ""); val v = p.substringAfter(':', "").toIntOrNull()
            Col.entries.firstOrNull { it.name == k }?.let { c -> v?.let { c to clamp(it) } }
        }.toMap()
        return SIZED.associateWith { got[it] ?: it.defaultWidth } + (got[Col.NAME]?.let { mapOf(Col.NAME to it) } ?: emptyMap())
    }

    /** Null when every width is the default (nothing need be kept). */
    fun encode(w: Map<Col, Int>): String? {
        val kept = Col.entries.filter { it != Col.NAME || (w[it] ?: 0) > 0 }
        return if (kept.all { (w[it] ?: it.defaultWidth) == it.defaultWidth }) null
            else kept.joinToString(",") { "${it.name}:${clamp(w[it] ?: it.defaultWidth)}" }
    }

    fun clamp(w: Int) = w.coerceIn(MIN_WIDTH, MAX_WIDTH)

    /**
     * Every one of [cols]' widths as drawn where there is [room] for them all: Name as dragged, or what is left, whichever is
     * more. Where Name was never dragged and little is left of it, the others give way a little so it can be read.
     */
    fun drawn(w: Map<Col, Int>, room: Int, cols: List<Col> = FOLDER): Map<Col, Int> {
        val wanted = (cols - Col.NAME).associateWith { clamp(w[it] ?: it.defaultWidth) }
        val short = if (Col.NAME in w) 0 else maxOf(0, wanted.values.sum() - (room - NAME_ROOM))
        val give = wanted.values.sumOf { it - MIN_WIDTH }
        val sized = if (short == 0 || give == 0) wanted else wanted.mapValues { (_, v) -> v - ((v - MIN_WIDTH).toLong() * minOf(short, give) / give).toInt() }
        return mapOf(Col.NAME to maxOf(clamp(w[Col.NAME] ?: NAME_ROOM), room - sized.values.sum())) + sized
    }

    /**
     * The edge at the right of [col] dragged by [delta] dp (rightwards more), where there is [room] for the columns: the edge
     * stays under the pointer. Rightwards, [col] gets as wide as it is dragged; the next one gives way down to its least
     * while they all still fit, and past that the list is wider than the window and scrolls sideways. Leftwards, [col] gets
     * narrower, then the ones before it; what is over the window goes first, then the next one takes the room.
     */
    fun resized(w: Map<Col, Int>, col: Col, delta: Int, room: Int, cols: List<Col> = FOLDER): Map<Col, Int> {
        val now = drawn(w, room, cols).toMutableMap()
        val over = maxOf(0, now.values.sum() - room)
        val at = cols.indexOf(col)
        val next = cols.getOrNull(at + 1)
        if (delta > 0) {
            now[col] = clamp(now[col]!! + delta)
            if (next != null && over == 0) now[next] = maxOf(MIN_WIDTH, now[next]!! - delta)
        } else {
            var left = -delta
            for (c in cols.take(at + 1).reversed()) { val give = minOf(left, now[c]!! - MIN_WIDTH); now[c] = now[c]!! - give; left -= give }
            val freed = -delta - left
            if (next != null) now[next] = clamp(now[next]!! + maxOf(0, freed - over))
        }
        // else Name goes on taking what is left; the columns not shown here keep theirs
        return (w - Col.NAME) + if (now.values.sum() > room || now[Col.NAME]!! < NAME_ROOM) now else now - Col.NAME
    }

    /** The columns on both sides of the edge at the right of [col] at their usual widths again (a double click on it). */
    fun reset(w: Map<Col, Int>, col: Col, room: Int, cols: List<Col> = FOLDER): Map<Col, Int> {
        val out = w.toMutableMap()
        listOfNotNull(col, cols.getOrNull(cols.indexOf(col) + 1)).forEach { if (it == Col.NAME) out.remove(it) else out[it] = it.defaultWidth }
        // Name goes back to taking what is left, unless it was dragged to more than that, or to very little
        val left = room - (cols - Col.NAME).sumOf { out[it] ?: it.defaultWidth }
        if ((out[Col.NAME] ?: 0) in NAME_ROOM..left) out.remove(Col.NAME)
        return out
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
            SortBy.WHERE -> compareBy<Item> { (it.where ?: parentOf(it.loc)?.path).orEmpty().lowercase() }.then(NaturalNames.ITEMS)
            SortBy.USED -> compareBy { it.used }
            SortBy.HOME, SortBy.CUSTOM -> compareBy { 0 }
        }
        // by when things were used (or deleted): nothing but that, folders among the files
        return if (sort == SortBy.USED) l.sortedWith(if (descending) by.reversed() else by)
        else if (sort == SortBy.HOME) (if (descending) l.reversed() else l)
        else l.sortedWith(compareBy<Item> { !it.isDir }.then(if (descending) by.reversed() else by))
    }
}

/** The columns a list shows, in order, with their widths as drawn (dp): by value, so a row is drawn again only when they change. */
@androidx.compose.runtime.Immutable
internal data class ColumnsDrawn(val cols: List<ListColumns.Col>, val widths: List<Int>) {
    constructor(w: Map<ListColumns.Col, Int>, room: Int, cols: List<ListColumns.Col>) : this(cols, ListColumns.drawn(w, room, cols).let { d -> cols.map { d[it]!! } })
    val sum get() = widths.sum()
    fun of(c: ListColumns.Col) = widths[cols.indexOf(c)]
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
