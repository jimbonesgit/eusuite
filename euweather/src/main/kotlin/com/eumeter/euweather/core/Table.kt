package com.eumeter.euweather.core

import java.util.Locale
import kotlin.math.abs

/**
 * EVERY TABLE OF FIGURES in euweather, as data (Jim, 2026-11-20: "all
 * data tables should be able to like sort by x or y"): its columns and its
 * cells, and what the person has done to it — sorted by a column, columns
 * put away, rows filtered. The drawing is DataTable (Android side); this is
 * the part that can be tested.
 *
 * A cell carries the text shown AND the number behind it, in the units
 * shown — so sorting and "High > 25" act on what is read, and the CSV gets
 * plain numbers rather than "25.3°".
 */
class TableCol(
    val id: String,
    val title: String,
    /** Said once in the CSV header ("High (°C)"); the cells' own text may carry it too. */
    val unit: String = "",
    /** Figures read right-aligned and sort by number; a label column sorts as text. */
    val numeric: Boolean = true,
)

class TableCell(val text: String, val value: Double = Double.NaN) {
    val known: Boolean get() = !value.isNaN()

    companion object {
        /** A label cell (sorts by its text). */
        fun label(s: String) = TableCell(s)
        /** A figure: [shown] as read, [v] the number behind it (NaN = unknown, shown as given). */
        fun num(shown: String, v: Float) = TableCell(shown, v.toDouble())
        fun num(shown: String, v: Double) = TableCell(shown, v)
    }
}

/** What the person has done to a table: the column sorted by (null = the table's own order), its direction, columns put away, and the filter typed. */
data class TableView(
    val sortBy: String? = null,
    val descending: Boolean = false,
    val hidden: Set<String> = emptySet(),
    val filter: String = "",
) {
    /** A tap on a column's header: sort by it (largest first for figures, A first for labels), again the other way, a third time back to the table's own order. */
    fun tapped(col: TableCol): TableView = when {
        sortBy != col.id -> copy(sortBy = col.id, descending = col.numeric)
        descending == col.numeric -> copy(descending = !descending)
        else -> copy(sortBy = null, descending = false)
    }
}

/** One condition of a filter: a word anywhere in the row, or a column against a number ("High > 25"). */
sealed class RowTest {
    data class Words(val text: String) : RowTest()
    data class Compare(val col: Int, val op: String, val value: Double) : RowTest()
}

private val COMPARE = Regex("""^\s*(.+?)\s*(>=|<=|≥|≤|>|<|=)\s*(-?\d+(?:\.\d+)?)\s*$""")

/**
 * Reads a filter as typed: conditions separated by commas, all of which a
 * row must meet. "High > 25, Rain >= 1" compares columns by number (a column
 * is named by the start of its title, any case); anything else is a word the
 * row must contain somewhere. Unknown figures fail every comparison.
 */
fun parseFilter(text: String, cols: List<TableCol>): List<RowTest> = text.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }.map { term ->
    val m = COMPARE.matchEntire(term)
    val col = m?.let { mm ->
        val name = mm.groupValues[1].lowercase(Locale.ROOT)
        cols.indexOfFirst { it.title.lowercase(Locale.ROOT) == name }.takeIf { it >= 0 }
            ?: cols.indexOfFirst { it.title.lowercase(Locale.ROOT).startsWith(name) }.takeIf { it >= 0 }
    }
    if (m != null && col != null) {
        val op = when (m.groupValues[2]) { "≥" -> ">="; "≤" -> "<="; else -> m.groupValues[2] }
        RowTest.Compare(col, op, m.groupValues[3].toDouble())
    } else RowTest.Words(term.lowercase(Locale.ROOT))
}

fun RowTest.holds(row: List<TableCell>): Boolean = when (this) {
    is RowTest.Words -> row.any { it.text.lowercase(Locale.ROOT).contains(text) }
    is RowTest.Compare -> row.getOrNull(col)?.takeIf { it.known }?.value?.let { v ->
        when (op) {
            ">" -> v > value; "<" -> v < value; ">=" -> v >= value; "<=" -> v <= value
            else -> abs(v - value) < 1e-9 || String.format(Locale.ROOT, "%.1f", v) == String.format(Locale.ROOT, "%.1f", value)
        }
    } ?: false
}

/**
 * The rows of a table as shown: the indices of [rows] that pass [view]'s
 * filter, in [view]'s order. Rows marked in [pinned] (a forecast row over the
 * past years, say) stay first whatever the sort. The sort is stable, and
 * unknown figures go last either way.
 */
fun arrangeRows(cols: List<TableCol>, rows: List<List<TableCell>>, view: TableView, pinned: Set<Int> = emptySet()): List<Int> {
    val tests = parseFilter(view.filter, cols)
    val kept = rows.indices.filter { i -> tests.all { it.holds(rows[i]) } }
    val c = cols.indexOfFirst { it.id == view.sortBy }
    val sorted = if (c < 0) kept else {
        val numeric = cols[c].numeric
        val known = kept.filter { if (numeric) rows[it].getOrNull(c)?.known == true else rows[it].getOrNull(c)?.text?.isNotEmpty() == true }
        val unknown = kept.filterNot { it in known.toSet() }
        val cmp: Comparator<Int> = if (numeric) compareBy { rows[it][c].value } else compareBy(String.CASE_INSENSITIVE_ORDER) { rows[it][c].text }
        (if (view.descending) known.sortedWith(cmp.reversed()) else known.sortedWith(cmp)) + unknown
    }
    return sorted.filter { it in pinned } + sorted.filterNot { it in pinned }
}

/** A figure for a CSV: plain, a point for the decimals, no unit; trailing zeros dropped. */
fun csvNumber(v: Double): String {
    if (v.isNaN()) return ""
    val s = String.format(Locale.ROOT, "%.3f", v).trimEnd('0').trimEnd('.')
    return if (s == "-0") "0" else s
}

/**
 * The table as CSV rows, exactly as shown — the columns not put away, the
 * rows the filter keeps, in the order shown. Headers carry the unit; figures
 * are plain numbers; [about] lines (where it is from) come first, each as a
 * one-field "# …" row so a spreadsheet keeps them out of the way.
 */
fun tableCsvRows(cols: List<TableCol>, rows: List<List<TableCell>>, order: List<Int>, view: TableView, about: List<String> = emptyList()): List<List<String>> {
    val shown = cols.indices.filter { cols[it].id !in view.hidden }
    return about.map { listOf("# $it") } +
        listOf(shown.map { cols[it].title + if (cols[it].unit.isNotEmpty()) " (${cols[it].unit})" else "" }) +
        order.map { r -> shown.map { c -> rows[r].getOrNull(c)?.let { cell -> if (cols[c].numeric && cell.known) csvNumber(cell.value) else cell.text }.orEmpty() } }
}
