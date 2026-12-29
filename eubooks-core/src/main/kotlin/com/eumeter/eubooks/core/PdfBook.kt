package com.eumeter.eubooks.core

import com.eumeter.eubooks.core.EpubWriter.Companion.esc
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A PDF MADE INTO A BOOK (docs/EUBOOKS.md §6; Jim, 2026-12-20: "please make
 * smart to put together book cover and contents etc into eubooks consistent
 * style for reading"). A PDF says only where each letter stands. From that:
 *
 * - letters → words → lines, in the order a person reads them, columns included;
 * - what only dresses the page goes: running heads and feet, page numbers;
 * - lines → paragraphs, by indents, gaps and short last lines; a word cut at a
 *   line's end is joined again; a paragraph goes on over the page's edge;
 * - headings by their size and weight against the book's own body text;
 * - chapters from the PDF's outline, or from its headings when it has none;
 * - footnotes out of the page's foot to the chapter's end, linked both ways;
 * - pictures at their place, a drawn figure over its caption as a picture;
 * - the first page as the cover; every printed page remembered, so its number
 *   can be shown and the page itself looked at.
 *
 * A PDF with no words in it (a scan) is said to be one ([Result.SCAN]) and is
 * read as its pages.
 */
class PdfBook private constructor(private val pdf: PdfSource, private val w: EpubWriter, private val name: String) {
    enum class Result { BOOK, SCAN }

    // ── lines ───────────────────────────────────────────────────────────────

    private class Span(val text: String, val bold: Boolean, val italic: Boolean, val mono: Boolean, val sup: Boolean, val sub: Boolean = false) {
        fun with(t: String) = Span(t, bold, italic, mono, sup, sub)
    }
    private class Line(val page: Int, var x: Float, val right: Float, val y: Float, val size: Float, val spans: List<Span>, val gaps: Int, /** What its wide gaps part it into: each from where to where. */ val cells: List<Pair<Float, Float>> = emptyList(), val area: PdfAreas.Area? = null) {
        val text = spans.joinToString("") { it.text }
        val chars = text.count { !it.isWhitespace() }
        val solid = text.count { it.isLetterOrDigit() }
        val bold = spans.filter { it.bold }.sumOf { it.text.length } > text.length * 0.8
        val italic = spans.filter { it.italic }.sumOf { it.text.length } > text.length * 0.8
        val mono = spans.filter { it.mono }.sumOf { it.text.length } > text.length * 0.8
        /** The column it stands in: left and right edges, found with its neighbours. */
        var left = x; var edge = right; var column = 0
        /** Its column's edges on the page, whatever block it stands in. */
        var margin = x; var side = right
        /** A box or picture stands to its right (1) or its left (-1). */
        var beside = 0
        /** In a block set in as a whole: 1 a quotation or a letter, 2 verse. */
        var setIn = 0
        /** How many of its letters are set in a font of mathematics; and the words among the rest. */
        var signs = 0; var words = 0
        /** How many of its letters lie over the one before them. */
        var tangled = 0
        /** A line of a program set in an ordinary face: its words with the room before them ([listings]). */
        var code: String? = null
        /** Where its second word begins: under it stand the lines of an item that go on. */
        var second = x
        /** Its column is a list set with hanging indents (a bibliography, an index): what is set in goes on, what stands at the margin begins anew. */
        var hang = false
        /** In such a list: where the lines that go on begin. */
        var deep = 0f
    }

    /** Letters in a row, broken where a gap is too wide to be a space. */
    private class Piece(val glyphs: List<Glyph>, val y: Float, val size: Float, /** Not letters: a part of the page that stands apart ([PdfAreas]), at its place among the rows. */ val area: PdfAreas.Area? = null, /** An upright rule parts it from the letters before it: a table's cell. */ val cell: Boolean = false) {
        val x = area?.x ?: glyphs.first().x; val right = area?.r ?: glyphs.maxOf { it.x + it.w }
    }

    /** The drop caps of the page last read by [pieces]: from x to x, from y to y. */
    private val caps = ArrayList<FloatArray>()

    /** The short level strokes of the page being read, (y, from, to): a fraction has one between its parts. */
    private var bars: List<FloatArray> = emptyList()
    /** The upright rules of the page being read, (x, from, to). */
    private var posts: List<FloatArray> = emptyList()

    /** The page's letters, each once, a drop cap at its paragraph's size. */
    private fun clean(p: PdfPage): List<Glyph> {
        // the same letter printed twice a hair apart is a way to look bold: one is enough
        val seen = HashMap<String, MutableList<Glyph>>()
        val gs = ArrayList<Glyph>(p.glyphs.size)
        for (g0 in p.glyphs) {
            // (older TeX files and Word's Symbol font give some letters only a number: it is known which are meant)
            val g = if (g0.text.length == 1 && (g0.text[0] < ' ' || g0.text[0] in '\u007F'..'\u009F' || g0.text[0] in '\uF020'..'\uF0FF')) CODES[g0.text[0]]?.let { g0.with(it) } ?: g0 else g0
            // (a sign of no width, put after a hyphen to say the line may break there, is no letter and no space)
            if (g.text.isEmpty() || g.text.all { it in "\u200B\u200C\u200D\u2060\uFEFF" } || g.size < 1f || g.y < -5 || g.y > p.height + 5 || g.x < -5 || g.x > p.width + 5) continue
            val same = seen.getOrPut(g.text) { ArrayList() }
            if (g.text.isNotBlank() && same.any { abs(it.x - g.x) < g.size * 0.12f && abs(it.y - g.y) < g.size * 0.12f }) continue
            same += g; gs += g
        }
        // A LARGE FIRST LETTER SET INTO THE LINES BESIDE IT (a drop cap) is its paragraph's first letter and no more:
        // it joins the first of those lines at their size, and they begin where it does
        caps.clear(); posts = PdfAreas.upright(p.ink); bars = p.ink.filter { it.plain && it.h < 2.5f && it.w in 2f..90f }.map { floatArrayOf(it.y + it.h / 2, it.x, it.x + it.w) }
        val usual = gs.filter { it.text.isNotBlank() }.map { it.size }.sorted().let { if (it.isEmpty()) 0f else it[it.size / 2] }
        for ((i, g) in gs.withIndex()) {
            if (g.text.isBlank() || g.size < usual * 1.6f) continue
            val beside = gs.filter { o -> o.text.isNotBlank() && o.size < g.size * 0.62f && o.x > g.x + g.w - 1f && o.x < g.x + g.w + g.size * 0.6f && o.y > g.y - g.size * 0.85f && o.y < g.y + o.size * 0.5f }
            val top = beside.minByOrNull { it.y } ?: continue
            if (beside.map { (it.y / 2).roundToInt() }.distinct().size < 2) continue
            caps += floatArrayOf(g.x, g.x + g.w + g.size * 0.6f, top.y, g.y + top.size * 0.5f)
            val first = beside.filter { abs(it.y - top.y) < 1f }.minOf { it.x }; val w = g.w * top.size / g.size
            gs[i] = Glyph(g.text, first - w, top.y, w, top.size, top.bold, top.italic, top.mono, top.space)
        }
        return gs
    }

    /**
     * A FRACTION WITHIN A LINE, small letters over a short stroke and small letters under it, is written with a slash: p/q.
     * The stroke stands a little over the foot of the letters beside it: theirs is the line. What is raised in it stays raised.
     */
    private fun fractions(gs: List<Glyph>): List<Glyph> {
        if (bars.isEmpty()) return gs
        var out: List<Glyph> = gs
        for ((y, from, to) in bars.map { Triple(it[0], it[1], it[2]) }) {
            fun away(g: Glyph) = if (g.x >= to) g.x - to else from - g.x - g.w
            val near = out.filter { it.text.isNotBlank() && abs(it.y - y) < it.size * 1.6f && it.x + it.w > from - 40 && it.x < to + 40 }
            val beside = near.filter { it.y - y in it.size * 0.1f..it.size * 0.45f && away(it) in -it.size * 0.2f..it.size * 2.5f }
            val large = beside.maxOfOrNull { it.size } ?: continue; val a = beside.filter { it.size > large * 0.95f }.minByOrNull(::away)!!
            val mine = near.filter { it.size < a.size * 0.82f && it.x + it.w / 2 > from - 1 && it.x + it.w / 2 < to + 1 }
            val over = mine.filter { it.y < y && y - it.y < it.size * 0.9f }; val under = mine.filter { it.y > y && it.y - y < it.size * 1.4f }
            if (over.isEmpty() || under.isEmpty()) continue
            val all = ArrayList<Triple<String, Glyph, Int>>()
            fun part(p: List<Glyph>, hold: Boolean) { val s = p.maxOf { it.size }; val foot = p.filter { it.size > s * 0.95f }.groupingBy { it.y }.eachCount().maxByOrNull { it.value }!!.key
                val plain = p.filter { abs(it.y - foot) < s * 0.12f }; val held = plain.size > 1 && (plain.any { it.text in "+\u2212-\u00B1" } || hold && plain.any { g -> g.text.none { it.isDigit() } })
                if (held) all += Triple("(", p[0], 0); for (g in p) all += Triple(g.text, g, if (g.y < foot - s * 0.12f) 1 else if (g.y > foot + s * 0.12f) -1 else 0); if (held) all += Triple(")", p[0], 0) }
            part(over.sortedBy { it.x }, false); all += Triple("/", over[0], 0); part(under.sortedBy { it.x }, true)
            val w = (to - from) / all.size
            val now = all.mapIndexed { k, (t, g, up) -> Glyph(t, from + k * w, a.y - up * a.size * (if (up > 0) 0.35f else 0.15f), w, if (up == 0) a.size else a.size * 0.7f, g.bold, g.italic && t == g.text && up == 0, g.mono, a.space, true) }
            val gone = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Glyph, Boolean>()).also { it += over; it += under }
            val at = out.indexOfFirst { it in gone }; val new = ArrayList<Glyph>(out.size)
            for ((k, g) in out.withIndex()) { if (k == at) new += now; if (g !in gone) new += g }
            out = new
        }
        return out
    }

    private fun rows(gs: List<Glyph>): List<List<Piece>> {
        // rows: the tall letters first, then raised or lowered small ones join the row they touch
        val (solid, blank) = fractions(gs).partition { it.text.isNotBlank() }
        val rows = ArrayList<MutableList<Glyph>>(); val ys = FloatArray(solid.size); val sizes = FloatArray(solid.size)
        // a small raised letter belongs to the letter written just before it, whatever else stands at its height (the next column's line)
        val stands = java.util.IdentityHashMap<Glyph, Glyph>(); var before: Glyph? = null
        for (g in solid) {
            val b = before; val base = b?.let { stands[it] ?: it }
            if (b != null && base != null && g.size < base.size * 0.85f && g.x - (b.x + b.w) in -base.size * 0.4f..base.size * 0.6f && base.y - g.y in -base.size * 0.35f..base.size * 0.75f && abs(base.y - g.y) > base.size * 0.08f) stands[g] = base
            before = g
        }
        val by = solid.filter { it !in stands }.sortedWith(compareBy({ it.y }, { it.x }))
        val rowOf = java.util.IdentityHashMap<Glyph, Int>()
        for (g in by) {
            var best = -1
            for (i in rows.indices.reversed()) {
                if (ys[i] < g.y - 60) break
                if (abs(ys[i] - g.y) <= min(sizes[i], g.size) * 0.25f) { best = i; break }
            }
            rowOf[g] = if (best < 0) rows.size else best
            if (best < 0) { ys[rows.size] = g.y; sizes[rows.size] = g.size; rows += mutableListOf(g) } else { rows[best] += g; if (g.size > sizes[best]) { sizes[best] = g.size; ys[best] = g.y } }
        }
        for (g in solid) stands[g]?.let { b -> rows[rowOf.getValue(b)] += g }
        val order = rows.indices.sortedByDescending { sizes[it] * 1000 + rows[it].size.coerceAtMost(999) }
        val gone = java.util.BitSet()
        // (a cell's letters are not raised or lowered ones of the cell beside it)
        fun post(from: Float, to: Float, y: Float) = posts.any { it[0] > from - 1f && it[0] < to + 1f && it[1] < y && it[2] > y - 6f }
        for (i in order) {
            if (gone[i]) continue
            for (j in rows.indices) {
                if (j == i || gone[j] || sizes[j] > sizes[i] * 0.85f) continue
                val up = ys[i] - ys[j]
                if (up < -sizes[i] * 0.35f || up > sizes[i] * 0.75f) continue
                // it must touch this row's letters: a note's number after a word, not a small line of its own
                val a = rows[j].minOf { it.x }; val b = rows[j].maxOf { it.x + it.w }
                // (and it stands beside them, never over or under a word: that is a line of its own)
                val over = rows[j].count { g -> val m = g.x + g.w / 2; rows[i].any { it.size > sizes[j] * 1.1f && m > it.x && m < it.x + it.w } }
                if (over * 3 <= rows[j].size && rows[j].size <= 24 && b - a < sizes[i] * 12 && rows[i].any { a - (it.x + it.w) in -sizes[i] * 0.5f..sizes[i] * 0.6f && !post(it.x + it.w, a, ys[i]) || it.x - b in -sizes[i] * 0.3f..sizes[i] * 0.6f && !post(b, it.x, ys[i]) }) { rows[i] += rows[j]; gone.set(j) }
            }
        }
        for (j in rows.indices) {
            if (gone[j] || rows[j].size > 40) continue
            // a dot or stroke raised or lowered between two letters ("paral\u00B7lel") is no line
            if (rows[j].size <= 2 && rows[j].none { it.text.any { c -> c.isLetterOrDigit() } }) {
                val g = rows[j][0]
                val i = rows.indices.firstOrNull { it != j && !gone[it] && abs(ys[it] - ys[j]) < sizes[it] * 0.6f && rows[it].size > 3 && rows[it].any { a -> g.x - (a.x + a.w) in -a.size * 0.4f..a.size * 0.6f } && rows[it].any { b -> b.x - (g.x + g.w) in -b.size * 0.4f..b.size * 0.6f } }
                if (i != null) { rows[i] += rows[j].map { Glyph(it.text, it.x, ys[i], it.w, it.size, it.bold, it.italic, it.mono, it.space, it.math) }; gone.set(j); continue }
            }
            val left = rows[j].minOf { it.x }; val right = rows[j].maxOf { it.x + it.w }
            // TALL BRACKETS AND ROOTS hang from their own line, over the one whose words they hold: they go to it
            if (rows[j].all { it.math && it.text.length == 1 && it.text[0] in TALL }) {
                val i = rows.indices.filter { it != j && !gone[it] && ys[it] - ys[j] in 0.5f..sizes[j] * 1.35f && rows[it].size > 2 && rows[it].minOf { g -> g.x } < right + sizes[j] && rows[it].maxOf { g -> g.x + g.w } > left - sizes[j] }.maxByOrNull { rows[it].size * 100 - (ys[it] - ys[j]).toInt() } ?: continue
                rows[i] += rows[j].map { Glyph(it.text, it.x, ys[i], it.w, min(it.size, sizes[i]), it.bold, it.italic, it.mono, it.space, true) }; gone.set(j); continue
            }
        }
        for (g in blank) rows.indices.firstOrNull { !gone[it] && abs(ys[it] - g.y) < 1f }?.let { rows[it] += g }
        return rows.indices.filter { !gone[it] }.sortedBy { ys[it] }.map { i ->
            val row = rows[i].sortedBy { it.x }
            val out = ArrayList<Piece>(); var cur = ArrayList<Glyph>(); var end = 0f; var cell = false
            val by = posts.filter { it[1] < ys[i] - sizes[i] * 0.3f && it[2] > ys[i] - sizes[i] * 0.3f }
            for (g in row) {
                if (g.text.isBlank()) { if (cur.isNotEmpty()) cur += g; continue }
                val post = cur.isNotEmpty() && by.any { it[0] > end - 1f && it[0] < g.x + 1f }
                if (cur.isNotEmpty() && (post || g.x - end > sizes[i] * 1.1f)) { out += Piece(cur, ys[i], sizes[i], cell = cell); cur = ArrayList(); cell = post }
                cur += g; end = max(if (cur.size == 1) -1e9f else end, g.x + g.w)
            }
            if (cur.isNotEmpty()) out += Piece(cur, ys[i], sizes[i], cell = cell)
            out
        }.filter { it.isNotEmpty() }
    }

    /** The empty upright strip that parts a page into columns: its middle, or null. */
    private fun gutter(rows: List<List<Piece>>, from: Float, to: Float): Float? {
        if (rows.size < 6 || to - from < 150) return null
        val n = ((to - from) / 2).toInt(); val full = IntArray(n + 1)
        for (r in rows) {
            val hit = BooleanArray(n + 1)
            for (p in r) for (k in ((p.x - from) / 2).toInt().coerceIn(0, n)..((p.right - from) / 2).toInt().coerceIn(0, n)) hit[k] = true
            for (k in hit.indices) if (hit[k]) full[k]++
        }
        var best: Float? = null; var bestScore = 0f
        var k = (n * 0.2f).toInt()
        while (k < n * 0.8f) {
            val limit = rows.size * 0.25f
            if (full[k] > limit) { k++; continue }
            var e = k; while (e < n * 0.85f && full[e] <= limit) e++
            // the emptiest run inside: where a column has few lines, its own width looks nearly empty too
            val low = (k until e).minOf { full[it] } + max(if (rows.size >= 12) 1 else 0, rows.size / 40); var a = k; var z = k
            run { var i = k; while (i < e) { if (full[i] > low) { i++; continue }; var j = i; while (j < e && full[j] <= low) j++; if (j - i > z - a) { a = i; z = j }; i = j } }
            val mid = from + (a + z)
            if ((z - a) * 2 >= 7) {
                val left = rows.count { r -> r.any { it.right <= mid } }; val right = rows.count { r -> r.any { it.x >= mid } }
                val both = rows.count { r -> r.any { it.right <= mid } && r.any { it.x >= mid } }
                val cross = rows.count { r -> r.any { it.x < mid && it.right > mid } }
                // both sides are text in their own right, not a margin's few words or a table's figures
                val lw = rows.flatten().filter { it.right <= mid }.sumOf { (it.right - it.x).toDouble() }; val rw = rows.flatten().filter { it.x >= mid }.sumOf { (it.right - it.x).toDouble() }
                val lines = min(left, right)
                if (lines >= 3 && cross <= rows.size * 0.4f && (lw > 0.45 * left * (mid - from) && rw > 0.45 * right * (to - mid) || lines >= 8 && both * 2 < lines) && (both >= 3 || lines >= 8 || straight(rows, mid))) {
                    val score = (z - a) * 2f + lines
                    if (score > bestScore) { bestScore = score; best = mid }
                }
            }
            k = e + 1
        }
        return best
    }

    /** What stands right of [mid] begins at one left edge, as a column does. */
    private fun straight(rows: List<List<Piece>>, mid: Float): Boolean {
        val xs = rows.mapNotNull { r -> r.firstOrNull { it.x >= mid }?.x }
        return xs.groupingBy { (it / 3).roundToInt() }.eachCount().values.max() >= xs.size * 0.6f
    }

    /**
     * Two columns of short lines (an index): where the right one begins, when most rows have a piece that begins there
     * and nothing runs across. A table looks the same on one page; so it counts only where the next page or the one
     * before has the same ([twos]).
     */
    private fun second(rows: List<List<Piece>>): Float? {
        if (rows.size < 12 || rows.count { it.size >= 3 } > rows.size * 0.2f) return null
        val starts = rows.flatMap { r -> r.drop(1).map { it.x } }
        if (starts.size < rows.size * 0.5f) return null
        // (the numbers beside a program's lines are no column)
        if (rows.count { r -> r[0].glyphs.any { g -> g.text.any { it.isLetter() } } } * 2 < rows.size) return null
        val x = starts.groupingBy { it.roundToInt() }.eachCount().filter { it.value >= 4 }.keys.minOrNull() ?: return null
        val at = x - 2.5f
        val right = rows.count { r -> r.any { it.x >= at && it.x < x + 40 } }; val cross = rows.count { r -> r.any { it.x < at - 2 && it.right > at + 2 } }
        return if (right >= rows.size * 0.6f && cross <= rows.size * 0.05f) at else null
    }
    private var twos = arrayOfNulls<Float>(0)

    /** Where the document's own columns lie, on left and on right pages: the gap's middle, and where the right column begins. */
    private class Gap(val x: Float, val from: Float, val odd: Int) { var pages = 1 }
    private val gaps = ArrayList<Gap>()

    /** Pages that are clearly in columns say where a page that is not so clear (a figure over it, a table, a few lines) has them. */
    private fun learn(rowsOf: List<List<List<Piece>>>, widths: List<Float>) {
        gaps.clear()
        for ((i, r) in rowsOf.withIndex()) {
            val rs = r.filter { it[0].area == null }; val g = gutter(rs, 0f, widths[i]) ?: continue
            val xs = rs.mapNotNull { row -> row.firstOrNull { it.x >= g - 1 }?.x }; val from = xs.groupingBy { it.roundToInt() }.eachCount().maxByOrNull { it.value }?.key?.toFloat() ?: g
            gaps.firstOrNull { it.odd == i % 2 && abs(it.x - g) < 9 && abs(it.from - from) < 4 }?.let { it.pages++ } ?: run { gaps += Gap(g, from, i % 2) }
        }
        // left and right pages often have the same: they speak for each other
        for (g in gaps.toList()) gaps.filter { it.odd != g.odd && abs(it.x - g.x) < 9 && abs(it.from - g.from) < 4 }.let { if (it.isEmpty()) gaps += Gap(g.x, g.from, 1 - g.odd).also { n -> n.pages = g.pages } }
        gaps.removeAll { it.pages < 2 && rowsOf.size > 4 || it.pages < rowsOf.size * 0.08f }
    }

    private var columnCount = 0

    /** A band of rows that nothing crosses at [g]: columns of text, or a table whose cells happen to leave [g] free? */
    private fun apart(band: List<List<Piece>>, g: Float, right: Float?): Boolean {
        val rs = band.filter { it[0].area == null }; if (rs.isEmpty()) return true
        val l = rs.mapNotNull { r -> r.filter { (it.x + it.right) / 2 < g }.ifEmpty { null } }; val r = rs.mapNotNull { x -> x.filter { (it.x + it.right) / 2 >= g }.ifEmpty { null } }
        if (l.isEmpty() || r.isEmpty()) return true
        if (right != null && r.count { it[0].x >= right - 2.5f } < r.size * 0.6f) return false
        fun full(side: List<List<Piece>>): Int { val a = side.minOf { it[0].x }; val b = side.maxOf { it.last().right }; return side.count { it.size == 1 && it[0].right - it[0].x > (b - a) * 0.8f && it[0].glyphs.size >= 20 } }
        val both = rs.count { x -> x.any { (it.x + it.right) / 2 < g } && x.any { (it.x + it.right) / 2 >= g } }
        val cells = rs.count { it.size >= 3 }
        return !(both >= 2 && cells * 2 >= rs.size && full(l) * 4 < l.size && full(r) * 4 < r.size)
    }

    /** Rows in the order they are read, as lines of one column each. */
    private fun ordered(page: Int, rows: List<List<Piece>>, from: Float, to: Float, deep: Int = 0): List<Line> {
        val plain = rows.filter { it[0].area == null }
        val own = if (deep < 3) gutter(plain, from, to) else null
        var g = own; var right: Float? = null
        if (deep == 0) {
            // which of the gaps, its own or one the document has, does most of the page keep to?
            fun kept(x: Float) = plain.count { r -> r.none { it.x < x - 3 && it.right > x + 3 } && r.any { it.right <= x + 3 } || r.none { it.x < x - 3 } }
            fun side(x: Float, f: Float) = plain.count { r -> r.any { abs(it.x - f) < 2.5f } && r.none { it.x < x - 3 && it.right > x + 3 } }
            val best = gaps.filter { it.odd == page % 2 }.filter { side(it.x, it.from) >= max(3, plain.size / 12) }.maxByOrNull { kept(it.x) * 100 + it.pages }
            if (best != null && (own == null || abs(own - best.x) > 9 && kept(best.x) >= kept(own) || abs(own - best.x) <= 9)) { g = best.x; right = best.from }
            if (g == null) g = twos.getOrNull(page)
        }
        if (g == null) { val c = ++columnCount; return rows.map { line(page, it).also { l -> l.column = c } } }
        val gap = g
        val out = ArrayList<Line>()
        var band = ArrayList<List<Piece>>()
        fun shut() {
            if (band.isEmpty()) return
            // (two columns' lines at nearly one height were read as one row: each half has its own height and size again)
            fun half(r: List<Piece>, left: Boolean): List<Piece>? {
                val h = r.filter { ((it.x + it.right) / 2 < gap) == left }; if (h.isEmpty() || h.size == r.size || h[0].area != null) return h.ifEmpty { null }
                val gs = h.flatMap { it.glyphs }.filter { it.text.isNotBlank() }; if (gs.isEmpty()) return h
                val size = gs.groupingBy { it.size }.eachCount().filter { it.value * 3 >= gs.size }.keys.maxOrNull() ?: gs.maxOf { it.size }
                val y = gs.filter { it.size == size }.map { it.y }.sorted().let { it[it.size / 2] }
                return h.map { Piece(it.glyphs, y, size, cell = it.cell) }
            }
            // a table right across, its cells free at the gap, is told by its rows, stretch by stretch between wide spaces
            val parts = ArrayList<ArrayList<List<Piece>>>()
            for (r in band) { val b = parts.lastOrNull(); if (b != null && r[0].y - b.last()[0].y < r[0].size * 1.9f) b += r else parts += arrayListOf(r) }
            val text = ArrayList<List<Piece>>()
            fun columns() { if (text.isEmpty()) return
                val l = text.mapNotNull { half(it, true) }; val r = text.mapNotNull { half(it, false) }
                if (l.isNotEmpty()) out += ordered(page, l, from, gap, deep + 1); if (r.isNotEmpty()) out += ordered(page, r, gap, to, deep + 1); text.clear() }
            var across = 0   // (a table's head row with room under it is the same table's)
            for (q in parts) if (deep > 0 || apart(q, gap, right)) { text += q; across = 0 } else { columns(); val c = if (across > 0) across else ++columnCount; across = c; for (r in q) out += line(page, r).also { it.column = c } }
            columns()
            band = ArrayList()
        }
        for (r in rows) if (r.any { it.x < gap - 4 && it.right > gap + 4 }) { shut(); val c = ++columnCount; out += line(page, r).also { it.column = c } } else band += r
        shut()
        // lines that cross the columns and follow each other are one column of their own
        for (i in 1 until out.size) if (out[i].x < gap && out[i].right > gap && out[i - 1].x < gap && out[i - 1].right > gap) out[i].column = out[i - 1].column
        return out
    }

    private fun line(page: Int, row: List<Piece>): Line {
        row[0].area?.let { a -> return Line(page, a.x, a.r, row[0].y, 1f, emptyList(), 0, emptyList(), a) }
        val size = row.maxOf { it.size }; val y = row.maxByOrNull { it.glyphs.size }!!.y
        val spans = ArrayList<Span>(); val sb = StringBuilder(); var last: Glyph? = null; var wide = 0; var least = Float.MAX_VALUE; var most = 0f
        val solid = row.flatMap { it.glyphs }; val cellAt = row.filter { it.cell }.map { it.glyphs.first() }
        // a line that runs from right to left
        val rtl = solid.count { g -> g.text.any { Character.getDirectionality(it) in RTL } } > solid.count { it.text.isNotBlank() } / 2
        fun style(g: Glyph) = listOf(g.bold, g.italic, g.mono, g.size < size * 0.82f && g.y < y - size * 0.12f, g.size < size * 0.82f && g.y > y + size * 0.08f)
        fun shut() { val l = last; if (l != null && sb.isNotEmpty()) { val (b, i, m, s, under) = style(l); spans += Span(sb.toString(), b, i, m, s, under) }; sb.setLength(0) }
        var space = false; var tab = false; var blank = false; var second = Float.NaN
        val cells = ArrayList<Pair<Float, Float>>(); var from = Float.NaN; var to = 0f
        val letters = if (rtl) reverse(solid) else accents(solid)
        // letters set apart from each other (spaced capitals): only a gap much wider than the usual one parts two words
        val apart = letters.filter { it.text.isNotBlank() }.zipWithNext { a, b -> b.x - (a.x + a.w) }.let { g -> if (!rtl && g.size >= 3 && g.count { it > size * 0.04f } >= g.size * 0.7f) g.sorted()[g.size / 2] * 1.8f else null }
        // a line whose spaces are written as letters needs hardly be guessed at; and letters set a little apart ask for a wider gap
        val blanks = letters.count { it.text.isBlank() } * 12 > letters.size
        val loose = letters.filter { it.text.isNotBlank() }.zipWithNext { a, b -> (b.x - (a.x + a.w)) / b.size }.let { g -> if (g.size < 8) 0f else g.sorted()[g.size / 2] * 2.6f }
        for (g in letters) {
            if (g.text.isBlank()) { blank = true; continue }
            val l = last
            if (l != null) {
                val gap = if (rtl) l.x - (g.x + g.w) else g.x - (l.x + l.w)
                // half a space of the narrower of the two letters' fonts; a font of signs often says a wide one, and tight lines have narrow gaps
                val spaces = listOf(l.space / l.size, g.space / g.size).filter { it in 0.1f..0.7f }
                val need = apart ?: (g.size * if (blanks) 0.24f else max(loose, (spaces.minOrNull()?.times(0.5f) ?: 0.16f).coerceIn(0.1f, 0.17f)))
                // (a space that takes no room, after a hyphen where the line may break, parts nothing)
                if (blank && gap > size * 0.05f) space = true
                if (gap > size * 1.6f || cellAt.any { it === g }) { wide++; space = true; tab = true }
                if (gap > need && !(CJK(l.text.last()) && CJK(g.text.first()) && gap < g.size * 0.6f)) space = true
                if (space && gap > 0) { least = min(least, gap); most = max(most, gap) }
                if (space && gap < -g.size * 0.05f && gap > -g.size) space = gap > -g.size * 0.25f
            }
            if (space && second.isNaN()) second = g.x
            // in code a wide gap is so many spaces, and what stands after it belongs to the same line
            if (tab && l != null && l.mono && g.mono) { wide--; tab = false; val n = ((g.x - (l.x + l.w)) / (g.w.coerceAtLeast(1f))).roundToInt().coerceIn(1, 40); if (style(l) != style(g)) { shut(); spans += Span(" ".repeat(n), false, false, true, false) } else sb.append(" ".repeat(n)); sb.append(plain(g.text)); space = false; blank = false; to = max(to, g.x + g.w); last = g; continue }
            if (l != null && (style(l) != style(g) || tab && space)) { shut(); if (space) { spans += Span(if (tab) "\t" else " ", false, false, false, false); space = false } }
            if (space && (sb.isNotEmpty() || spans.isNotEmpty()) && !(sb.isEmpty() && spans.last().text.last().isWhitespace())) sb.append(' ')
            if (tab && !from.isNaN()) { cells += from to to; from = Float.NaN }
            space = false; tab = false; blank = false
            if (from.isNaN()) { from = g.x; to = g.x + g.w } else { from = min(from, g.x); to = max(to, g.x + g.w) }
            sb.append(plain(g.text)); last = g
        }
        shut()
        // "O N E": single capitals and nothing else are one word
        val whole = spans.joinToString("") { it.text }.trim()
        if (SPACED.matches(whole)) { val s = spans.first { it.text.isNotBlank() }; spans.clear(); spans += Span(whole.replace(" ", ""), s.bold, s.italic, s.mono, s.sup) }
        if (!from.isNaN()) cells += from to to
        return Line(page, row.first().x, row.maxOf { it.right }, y, size, spans,
            // a line stretched to the column's edge has wide gaps everywhere; a table's row only between its cells
            if (cellAt.isEmpty() && least > most * 0.55f && cells.size >= 5 && solid.count { it.text.isNotBlank() } > 12) 0 else wide, cells).also { if (!second.isNaN()) it.second = second; it.signs = solid.count { g -> g.math && g.text.isNotBlank() }; it.words = wordy(solid, size); if (!rtl) it.tangled = letters.filter { g -> g.text.isNotBlank() && !g.math && g.text[0].isLetterOrDigit() && g.w > size * 0.15f }.zipWithNext().count { (a, b) -> a.x + a.w - b.x > min(a.w, b.w) * 0.55f && a.text != b.text } }
    }

    /** How many words of three letters and more stand among a line's signs. */
    private fun wordy(gs: List<Glyph>, size: Float): Int {
        if (gs.none { it.math }) return 0
        var n = 0; var run = 0; var last: Glyph? = null
        for (g in gs) {
            if (g.math || g.size < size * 0.82f || !g.text.all { it.isLetter() } || g.text.isEmpty()) { run = 0; last = null; continue }
            if (last != null && g.x - (last.x + last.w) > size * 0.15f) run = 0
            val was = run; run += g.text.length; if (was < 3 && run >= 3) n++
            last = g
        }
        return n
    }

    /** An accent drawn as a sign of its own over its letter (old TeX files) goes back onto the letter. */
    private fun accents(gs: List<Glyph>): List<Glyph> {
        if (gs.none { it.text.length == 1 && it.text[0] in ACCENTS }) return gs
        val out = ArrayList(gs)
        var i = 0
        while (i < out.size) {
            val a = out[i]; val sign = a.text.singleOrNull()?.let { ACCENTS[it] }
            if (sign != null) {
                fun over(g: Glyph?) = g != null && g.text.length == 1 && (g.text[0].isLetter() || sign == '\u0338' && g.text.isNotBlank()) && a.x + a.w / 2 > g.x - g.size * 0.05f && a.x + a.w / 2 < g.x + g.w + g.size * 0.05f
                val j = listOf(i + 1, i - 1).firstOrNull { over(out.getOrNull(it)) }
                if (j != null) {
                    val g = out[j]; val base = when (g.text) { "\u0131" -> "i"; "\u0237" -> "j"; else -> g.text }
                    out[j] = Glyph(java.text.Normalizer.normalize(base + sign, java.text.Normalizer.Form.NFC), g.x, g.y, g.w, g.size, g.bold, g.italic, g.mono, g.space)
                    out.removeAt(i); continue
                }
            }
            i++
        }
        return out
    }

    private fun reverse(gs: List<Glyph>): List<Glyph> {
        val out = ArrayList<Glyph>(); var run = ArrayList<Glyph>()
        // figures and Latin words keep their own direction inside the line
        for (g in gs.sortedByDescending { it.x }) if (g.text.any { it.isLetterOrDigit() && Character.getDirectionality(it) !in RTL }) run += g else { out += run.reversed(); run = ArrayList(); out += g }
        out += run.reversed(); return out
    }

    // ── the whole book, page after page ─────────────────────────────────────

    private class Pic(val page: Int, val x: Float, val y: Float, val w: Float, val h: Float, /** No paragraph goes on past it: a page that could not be read, for its middle is not known; a formula, for what follows it is said after it. */ val wall: Boolean = false, val bytes: () -> ByteArray?)
    /** A column that may be a list set with hanging indents: its lines, where the ones that go on begin, and whether it is one for sure. */
    private class Column(val lines: List<Line>, val deep: Float, val sure: Boolean)
    private class Page(val w: Float, val h: Float, /** Its lines and, at their places, what stands apart. */ val order: List<Line>, val apart: Map<PdfAreas.Area, List<Line>>, val ink: List<PdfStroke> = emptyList()) { var lines = order.filter { it.area == null }; val stands = order.mapNotNull { it.area }; val pic = HashMap<PdfAreas.Area, Pic>(); val lists = ArrayList<Column>(); /** Its letters and figures as the PDF has them; those of the heads and feet taken off it; those that are in a picture now. */ var had = 0; var dressed = 0; var pictured = 0 }

    private val pages = ArrayList<Page>()
    private var body = 10f
    private val words = HashMap<String, Int>()

    /**
     * HEADS, FEET AND PAGE NUMBERS, and nothing else, go. Until 2026-12-29 a line at the page's edge went when a line like
     * it, its figures aside, stood at that height on a page near: "Ibid., 80." and "Ibid., 41." are such lines, and so were
     * notes, a table's heads and lines of code. A line dresses the page only if
     * - it is the page's number, or carries it at its start or end: the number the pages near count with it ([numbers]); or
     * - the very same words stand at the same place of pages near, and it stands off from the text; or
     * - it is the page's first line, stands off from the text, and the pages near have their heads at that height.
     */
    private fun undress() {
        class Edge(val top: List<Line>, val foot: List<Line>) { val all = top + foot }
        val edges = pages.map { p -> val s = p.lines.sortedBy { it.y }; Edge(s.take(3).filter { it.y < p.h * 0.17f }, s.takeLast(3).filter { it.y > p.h * 0.83f }) }
        // how far it stands from the text next to it, against how far lines stand from each other
        val leads = pages.flatMap { p -> p.lines.zipWithNext().filter { (a, b) -> a.column == b.column && b.y > a.y }.map { (a, b) -> ((b.y - a.y) * 2).roundToInt() } }.filter { it in 8..80 }
        val lead = (leads.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: (body * 2.5f).roundToInt()) / 2f
        fun off(i: Int, l: Line, head: Boolean): Boolean {
            val near = pages[i].lines.filter { it !== l && (if (head) it.y > l.y + 2 else it.y < l.y - 2) && it !in edges[i].all.filter { e -> abs(e.y - l.y) < 2 } }
            val d = (if (head) near.minOfOrNull { it.y } else near.maxOfOrNull { it.y })?.let { abs(it - l.y) } ?: return true
            return d > max(lead * 1.25f, l.size * 1.5f)
        }
        numbers(edges.map { it.top.take(2) + it.foot.takeLast(2) })
        val drop = HashSet<Line>()
        fun rest(i: Int, l: Line): String? { val n = printed[i] ?: return null; val t = l.text.trim(); if (l.size > body * 1.15f || t.length > 120) return null
            if (NUMBER.matches(t) && t.split(Regex("[^0-9A-Za-z]+")).any { it.equals(n, true) }) return ""
            val ws = t.split(Regex("[\\s|\u00B7\u2022]+")); return if (ws.first().trim('.', '-', '[', ']', '(', ')').equals(n, true)) ws.drop(1).joinToString(" ") else if (ws.last().trim('-', '[', ']', '(', ')').equals(n, true)) ws.dropLast(1).joinToString(" ") else null }
        for (i in pages.indices) for (e in listOf(edges[i].top, edges[i].foot)) {
            val head = e === edges[i].top
            for (l in e) {
                val r = rest(i, l)
                if (r != null && (r.isEmpty() && (l === e.first() || l === e.last() || off(i, l, head)) || (l === (if (head) e.first() else e.last())) && off(i, l, head))) { drop += l; continue }
                if (l.size > body * 1.15f || l.mono) continue
                val k = Fold.key(l.text); if (k.isEmpty()) continue
                val like = (maxOf(0, i - 6)..minOf(pages.size - 1, i + 6)).count { j -> j != i && edges[j].all.any { abs(it.y - l.y) < 4f && Fold.key(it.text) == k } }
                if (like >= (if (pages.size < 6) 1 else 2) && off(i, l, head)) drop += l
                // "Page 12 of 40", where no count was found
                else if (r == null && NUMBER.matches(l.text.trim()) && l === (if (head) e.first() else e.last()) && printed.none { it != null } && pages.size > 1 && off(i, l, head)) drop += l
            }
        }
        // a head that changes with every section and carries no number: the page's first line, at the height where the pages near have their heads
        val found = drop.toSet()
        for (i in pages.indices) { val l = edges[i].top.firstOrNull() ?: continue
            if (l in drop || l.size > body * 1.15f || l.mono || !off(i, l, true)) continue
            val like = (maxOf(0, i - 4)..minOf(pages.size - 1, i + 4)).count { j -> j != i && edges[j].top.any { it in found && abs(it.y - l.y) < 2.5f && abs(it.size - l.size) < 0.6f } }
            if (like >= 2) drop += l
        }
        for ((i, p) in pages.withIndex()) { p.dressed = p.lines.filter { it in drop }.sumOf { it.solid }; p.lines = p.lines.filter { it !in drop } }
    }

    /** The number printed on each page, where its head or foot says one that agrees with the pages near it; null where none stands. */
    private var printed = arrayOfNulls<String>(0)

    private fun numbers(edges: List<List<Line>>) {
        printed = arrayOfNulls(pages.size)
        // what each head and foot offer: a kind (0 figures, 1 small roman, 2 capital roman) and the number
        val offer = edges.map { ls -> ls.flatMap { l -> val t = l.text.trim().split(Regex("\\s+")); (if (NUMBER.matches(l.text.trim())) l.text.split(Regex("[^0-9A-Za-z]+")) else listOfNotNull(t.firstOrNull(), t.lastOrNull())).distinct().mapNotNull(::number) }.distinct() }
        // the pages near that count on with it say which of them is the page's number: a section's "6." has none, a contents line's hardly
        fun with(i: Int, k: Int, v: Int) = (maxOf(0, i - 12)..minOf(pages.size - 1, i + 12)).count { j -> j != i && offer[j].any { it.first == k && it.second == v + j - i } }
        val got = arrayOfNulls<Pair<Int, Int>>(pages.size); val least = if (pages.size < 6) 1 else 2
        for (i in pages.indices) got[i] = offer[i].map { it to with(i, it.first, it.second) }.filter { it.second >= least }.maxByOrNull { it.second }?.first
        // a number that counts on with neither page beside it, where those two count on with each other, is a chapter's or a note's
        val first = got.copyOf(); fun on(a: Int, b: Int) = first[a].let { x -> first[b].let { y -> x != null && y != null && x.first == y.first && y.second - x.second == b - a } }
        for (i in 1 until pages.size - 1) if (first[i] != null && on(i - 1, i + 1) && !on(i - 1, i)) got[i] = null
        if (got.count { it != null } < min(3, pages.size)) return
        // a page between two that agree (a chapter's first page, an empty one) has the number between; so have the pages before the first and after the last
        var last = -1
        for (i in pages.indices) {
            val g = got[i] ?: continue
            if (last < 0) { var j = i - 1; while (j >= 0 && g.second - (i - j) >= 1) { got[j] = g.first to g.second - (i - j); j-- } }
            else { val a = got[last]!!; if (a.first == g.first && g.second - a.second == i - last) for (j in last + 1 until i) got[j] = a.first to a.second + (j - last) }
            last = i
        }
        if (last >= 0) for (j in last + 1 until pages.size) got[j] = got[last]!!.let { it.first to it.second + (j - last) }
        printed = Array(pages.size) { i -> got[i]?.let { (k, v) -> if (k == 0) "$v" else roman(v).let { r -> if (k == 2) r.uppercase() else r } } }
    }

    private fun number(word: String): Pair<Int, Int>? {
        val t = word.trim('.', ',', '|', '-', '\u2013', '\u2014', '[', ']', '(', ')')
        if (t.length in 1..4 && t.all { it in '0'..'9' }) return t.toInt().takeIf { it > 0 }?.let { 0 to it }
        if (t.length !in 1..7 || !(t.all { it in "ivxlcdm" } || t.all { it in "IVXLCDM" })) return null
        var v = 0; val low = t.lowercase()
        for ((i, c) in low.withIndex()) { val a = ROMAN.getValue(c); v += if (i + 1 < low.length && ROMAN.getValue(low[i + 1]) > a) -a else a }
        return if (v in 1..3999 && roman(v) == low) (if (t[0].isLowerCase()) 1 else 2) to v else null
    }

    private fun roman(n: Int): String { var v = n; val sb = StringBuilder(); for ((a, r) in ROMANS) while (v >= a) { sb.append(r); v -= a }; return sb.toString() }

    /**
     * EACH LINE LEARNS ITS COLUMN'S EDGES. A page of talk has nearly every line set in, a page with a box beside it has
     * short ones: so the document says where its columns begin and end, and a page or a part of one is measured against
     * that ([lefts], [rights]: how many lines of the book's text begin and end at a place, on left and on right pages).
     */
    private fun edges() {
        class Col(val page: Int, val lines: List<Line>, val all: List<Line>, val flow: Boolean) { var left = 0f; var right = 0f }
        val lefts = Array(2) { HashMap<Int, Int>() }
        val cols = pages.withIndex().flatMap { (i, p) ->
            p.lines.groupBy { it.column }.values.map { c ->
                // (lines beside a box or a picture have edges of their own)
                val span = c.minOf { it.x }..c.maxOf { it.right }
                for (l in c) for (a in p.stands) if (a.y - 2 < l.y && a.b + 3 > l.y - l.size * 0.7f && a.x < span.endInclusive && a.r > span.start) { if (l.right <= a.x + 3) l.beside = 1 else if (l.x >= a.r - 3) l.beside = -1 }
                Col(i, c.filter { it.size > body * 0.8f && it.beside == 0 }.ifEmpty { c.filter { it.beside == 0 } }.ifEmpty { c }, c, true)
            } + p.apart.values.flatMap { ls -> ls.filter { it.area == null }.groupBy { it.column }.values.map { Col(i, it, it, false) } }
        }
        for (c in cols) {
            c.left = c.lines.groupBy { (it.x / 2).roundToInt() }.maxWithOrNull(compareBy({ it.value.size }, { -it.key }))!!.value.minOf { it.x }
            if (c.flow) for (l in c.lines) if (abs(l.size - body) < 0.6f) lefts[c.page % 2].merge(l.x.roundToInt(), 1, Int::plus)
        }
        fun near(t: Map<Int, Int>, x: Int) = (t[x - 1] ?: 0) + (t[x] ?: 0) + (t[x + 1] ?: 0)
        val rights = HashMap<Pair<Int, Int>, ArrayList<Float>>()
        for (c in cols) {
            if (c.flow) {
                val t = lefts[c.page % 2]; val m = c.left.roundToInt(); val here = near(t, m)
                val x = (m - (body * 4.2f).roundToInt()..m - (body * 0.6f).roundToInt()).maxByOrNull { near(t, it) }
                val firm = c.lines.count { it.x < c.left - 3 }
                if (x != null && near(t, x) > here * 1.2f && near(t, x) >= 6 && c.lines.none { it.x < x - 2 }) c.left = c.lines.filter { it.x < x + 2.5f }.minOfOrNull { it.x } ?: x.toFloat()
                else if (firm >= max(2, c.lines.size / 4)) c.left = c.lines.minOf { it.x }
            }
            c.right = c.lines.map { it.right }.sorted().let { it[((it.size - 1) * 0.9f).toInt()] }
            if (c.flow) rights.getOrPut(c.page % 2 to (c.left / 3).roundToInt()) { ArrayList() } += c.lines.filter { it.right - it.x > (c.right - c.left) * 0.7f }.map { it.right }
        }
        val ends = HashMap<Pair<Int, Int>, Float?>()
        for (c in cols) {
            if (c.flow) { val at = c.page % 2 to (c.left / 3).roundToInt()
                ends.getOrPut(at) { (-1..1).flatMap { rights[at.first to at.second + it].orEmpty() }.sorted().let { if (it.size >= 30) it[((it.size - 1) * 0.9f).toInt()] else null } }?.let { r -> if (c.right < r - 2 && (c.lines.size < 15 || c.right > r - body * 3) && c.lines.any { it.right - it.x > (r - c.left) * 0.45f }) c.right = r } }
            val right = max(c.right, c.left + 40)
            for (l in c.all) { l.left = c.left; l.edge = right }
            // beside a box: the lines there have the edge they keep to themselves
            for (side in listOf(1, -1)) { val b = c.all.filter { it.beside == side }; if (b.isEmpty()) continue
                for (a in pages[c.page].stands) { val ls = b.filter { a.y - 2 < it.y && a.b + 3 > it.y - it.size * 0.7f }; if (ls.isEmpty()) continue
                    if (side == 1) { val r = ls.maxOf { it.right }; for (l in ls) l.edge = max(r, min(right, a.x - body)) } else { val x = ls.minOf { it.x }; for (l in ls) l.left = x } } }
            for (l in c.all) { l.margin = l.left; l.side = l.edge }
            if (c.flow || c.all.size > 6) { hanging(pages[c.page], c.all, c.left) }
        }
        // a list runs over pages: a column that looks like one, between pages that surely hold one, is one too
        val sure = pages.map { p -> p.lists.any { it.sure } }
        for ((i, p) in pages.withIndex()) for (c in p.lists) {
            if (!c.sure && !((sure.getOrElse(i - 1) { false } || sure.getOrElse(i - 2) { false }) && (i + 2 >= pages.size || sure[i + 1] || sure[i + 2]))) continue
            for (l in c.lines) { l.hang = true; l.deep = c.deep }
        }
        // how far a paragraph's first line is set in, where the book does that
        val set = HashMap<Int, Int>()
        for (c in cols) if (c.flow) for ((a, b) in c.all.zipWithNext()) if (!a.hang && a.x - a.left in body * 0.6f..body * 4f && abs(b.x - b.left) < 1.5f && abs(a.size - body) < 0.6f && b.y > a.y) set.merge((a.x - a.left).roundToInt(), 1, Int::plus)
        indent = set.maxByOrNull { near(set, it.key) }?.takeIf { near(set, it.key) >= max(3, pages.size / 6) }?.key?.toFloat() ?: 0f
        setIn = set.values.sum()
        // set even at the right? the lines a page or a column ends on in the middle of a sentence say it, for just those are asked
        val cut = cols.filter { it.flow }.zipWithNext().filter { (a, b) -> a.page + 1 >= b.page && b.lines.first().text.trim().firstOrNull()?.isLowerCase() == true && abs(b.lines.first().size - body) < 1f }
            .map { it.first.lines.last() }.filter { !it.hang && !it.mono && it.gaps == 0 && it.chars > 25 && abs(it.size - body) < 1f && !ENDED(it.text) }
        even = cut.size >= 4 && cut.count { it.right > it.edge - 2.5f } >= cut.size * 0.8f
        for (c in cols) blocks(c.all)
    }
    private var indent = 0f
    /** From line to line of the text, and from how much on there is room between two paragraphs. */
    private var lead = 12f; private var apartFrom = 17f
    /** Its lines are set even at the right, at a page's foot too: only a paragraph's last one stops short of the edge. */
    private var even = false
    /** How many of its paragraphs are parted by a little room, and how many by a first line set in. */
    private var roomy = 0; private var setIn = 0

    private fun leads() {
        val g = pages.flatMap { p -> p.lines.zipWithNext().filter { (a, b) -> a.column == b.column && abs(a.size - b.size) < 0.6f && abs(a.size - body) < 1f }.map { (a, b) -> ((b.y - a.y) * 2).roundToInt() } }.filter { it in 8..120 }.groupingBy { it }.eachCount()
        lead = g.maxByOrNull { it.value }?.key?.div(2f) ?: (body * 1.25f)
        apartFrom = max(lead * 1.45f, body * 1.7f)
        // a book that parts its paragraphs by a little room: few lines stand between the usual distance and that one
        val wide = g.filter { it.key / 2f > lead * 1.14f && it.key / 2f < lead * 1.6f }; val all = g.values.sum()
        val at = wide.maxByOrNull { it.value }?.key?.div(2f) ?: return
        val near = wide.filter { abs(it.key / 2f - at) < 1.1f }.values.sum()
        val mid = ((lead * 2).roundToInt() + 2 until (at * 2).roundToInt()).minByOrNull { t -> (t - 1..t + 1).sumOf { g[it] ?: 0 } * 100 + abs(t - (lead + at)).roundToInt() } ?: return
        if (near > all * 0.03f && (mid - 1..mid + 1).sumOf { g[it] ?: 0 } < near * 0.3f) { apartFrom = min(apartFrom, mid / 2f); roomy = near }
    }

    /**
     * A LIST SET WITH HANGING INDENTS (a bibliography, an index, a list of figures): its lines that go on are set in under a
     * line that was full, and its last lines are short. Prose with first lines set in is the other way round; and where full
     * lines at the margin follow each other, the column is ordinary text with a list in it. The footnotes under the text are
     * set that way on every page, and so are items with a sign of their own: they say nothing of the text.
     */
    private fun hanging(p: Page, c: List<Line>, low: Float) {
        var list = 0; var prose = 0; var level = 0
        val notes = noteStart(p, c, false)?.let { f -> c.subList(0, c.indexOf(f)) } ?: c
        var item = Float.NaN
        val text = notes.filter { l -> if (BULLET.containsMatchIn(l.text.trim())) { item = l.x; false } else if (!item.isNaN() && l.x > item + 2) false else { item = Float.NaN; l.beside == 0 } }
        val goes = HashMap<Int, Int>()
        for ((a, b) in text.zipWithNext()) {
            if (b.y <= a.y || b.y - a.y > a.size * 2.2f) continue
            val full = a.gaps == 0 && (a.right + need(b) > a.edge - 1.5f || a.text.trimEnd().last() in ",;\u2013-")
            if (b.x > a.x + body * 0.5f) { if (full) { list++; goes.merge((b.x / 2).roundToInt(), 1, Int::plus) } else prose++ }
            else if (b.x < a.x - body * 0.5f) { if (full) prose++ else list++ }
            else if (full && a.x < low + 1.5f) level++
        }
        val deep = (goes.filter { it.value >= 2 }.ifEmpty { text.groupBy { (it.x / 2).roundToInt() }.mapValues { it.value.size }.filter { it.value >= 2 } }).keys.maxOrNull()?.times(2f) ?: low
        if (deep > low + body * 0.5f && list > prose && list >= 2) p.lists += Column(c, deep, list >= 4 && list >= prose * 2 && list > level)
    }

    /**
     * WHAT IS SET IN AS A WHOLE among the lines of a column: a quotation, a letter, verse. Its lines are measured from its own
     * edges, so its paragraphs are found as the text's are; a run of short lines that begin with capitals and are never full is
     * verse and keeps its lines.
     */
    private fun blocks(c: List<Line>) {
        listings(c)
        var i = 0
        while (i < c.size) {
            fun inside(l: Line) = !l.hang && !l.mono && l.code == null && l.gaps == 0 && l.x > l.margin + body * 0.9f && l.x < l.margin + (l.side - l.margin) * 0.6f && !marked(l) && l.size < body * 1.17f && l.chars > 1
            if (!inside(c[i])) { i++; continue }
            var j = i
            while (j + 1 < c.size && inside(c[j + 1]) && c[j + 1].y > c[j].y && c[j + 1].y - c[j].y < max(apartFrom, c[j].size * 1.4f) && abs(c[j + 1].size - c[j].size) < 0.6f && c[j + 1].margin == c[j].margin && c[j + 1].side == c[j].side) j++
            val b = c.subList(i, j + 1); val before = c.getOrNull(i - 1); i = j + 1
            // (under an item with a sign its lines that go on are the item's)
            if (before != null && marked(before) && before.x < b[0].x - 2 && b[0].y - before.y < before.size * 1.7f) continue
            if (b.size < 2) continue
            // (two lines of a verse may stand by themselves at a page's edge)
            val cut = i == c.size || i - b.size == 0
            val left = b.minOf { it.x }; val right = b.maxOf { it.right }; val side = b[0].side
            val ended = b.count { ENDED(it.text) }
            val capital = b.all { it.text.trim().first().let { x -> x.isUpperCase() || x in "\u201C\u2018\"'(" } }
            val loose = b.zipWithNext().count { (x, y) -> x.right + need(y) < side - 1f }
            val asFirst = indent > 0 && abs(left - b[0].margin - indent) < 2.5f
            // lines that all begin where a paragraph does and end as sentences do are talk
            if (asFirst && b.all { abs(it.x - left) < 2.5f } && ended >= b.size * 0.6f) continue
            if ((b.size >= 3 || cut && !asFirst && ended == 0) && capital && loose == b.size - 1 && ended < b.size * 0.7f && right < side - body * 0.5f && b.none { it.bold } && b.sumOf { it.chars } > b.size * 8) { for (l in b) { l.setIn = 2 }; continue }
            // a quotation goes on at its own left edge under lines that are full to its own right edge
            val goes = b.zipWithNext().count { (x, y) -> y.x < left + 1.5f && x.right + need(y) > right - 2f }
            if (goes == 0 || goes * 3 < b.size - 1 || asFirst && right > side - body * 0.7f && b.size < 3) continue
            for (l in b) { l.setIn = 1; l.left = left; l.edge = right }
        }
    }

    /** A PROGRAM SET IN AN ORDINARY FACE keeps its lines too: they are numbered one after another, or most end as a program's lines do. */
    private fun listings(c: List<Line>) {
        fun number(l: Line) = COUNT.find(l.text.trim())?.value?.toIntOrNull()
        fun like(l: Line) = l.text.trim().let { t -> t.isNotEmpty() && (t.last() in ";{}" || t.startsWith("//") || t.startsWith("#include") || t.startsWith("/*")) }
        fun step(a: Line, b: Line) = b.y > a.y && b.y - a.y < max(lead, a.size * 1.2f) * 1.6f && abs(a.size - b.size) < 1.1f
        var i = 0
        while (i < c.size) {
            if (c[i].mono) { i++; continue }
            var j = i; val n = number(c[i])
            if (n != null) while (j + 1 < c.size && step(c[j], c[j + 1]) && number(c[j + 1]) == n + (j + 1 - i)) j++
            var b = c.subList(i, j + 1); val counted = b.size >= 4 && b.count(::like) * 3 > b.size
            if (!counted) {
                j = i; while (j + 1 < c.size && !c[j + 1].mono && step(c[j], c[j + 1]) && (like(c[j + 1]) || c.getOrNull(j + 2)?.let { like(it) && step(c[j + 1], it) } == true)) j++
                b = c.subList(i, j + 1)
                if (!like(c[i]) || b.size < 3 || b.count { like(it) } * 5 < b.size * 3 || b.none { it.text.any { x -> x in "{}()=" } }) { i++; continue }
            }
            val from = b.minOf { if (counted) it.second else it.x }
            for (l in b) { val t = l.text.trim(); val k = if (counted) number(l).toString().length else 0
                l.code = (if (counted) t.take(k).padEnd(4) else "") + " ".repeat((((if (counted) l.second else l.x) - from) / (l.size * 0.5f)).roundToInt().coerceIn(0, 40)) + t.drop(k).trimStart() }
            i = j + 1
        }
    }

    /** The room a line's first word takes: a line before it is full when this would not have fitted on it. */
    private fun need(l: Line): Float = if (l.second > l.x + 1f) l.second - l.x else l.right - l.x + l.size * 0.22f

    private sealed interface Item { val page: Int }
    private class Text(override val page: Int, val lines: ArrayList<Line>, var kind: Kind, var level: Int = 0, /** A heading's own number ("4.2.1"). */ val number: String? = null, /** The sign an item of a list begins with. */ val sign: String? = null) : Item {
        /** It stands in a box beside or between the text. */
        var boxed = false
        /** There is a line's room over it, where paragraphs have none. */
        var room = false
        /** Printed pages that begin inside it: (line index, page). */
        val breaks = ArrayList<Pair<Int, Int>>()
        val plain get() = lines.joinToString(" ") { it.text.trim() }
        var id: String? = null
        var html: String? = null
    }
    private class Image(override val page: Int, val pic: Pic) : Item
    private class Grid(override val page: Int, val html: String, val solid: Int) : Item

    /** A line of a table: parted by wide gaps, and no line of a list. */
    // (in a column of hanging indents, a list of books or an index, two parts with a gap are an entry and its page; three are a table's row there too)
    private fun row(l: Line) = !l.mono && l.code == null && l.gaps >= 1 && l.cells.size >= 2 && (!l.hang || l.cells.size >= 3) && !BULLET.containsMatchIn(l.text.trim())

    /** A page's tables: the first line of each with what is made of it, and every line they take. */
    private fun tables(pi: Int, lines: List<Line>): Pair<Map<Line, Item>, Set<Line>> {
        val first = HashMap<Line, Item>(); val taken = HashSet<Line>()
        for ((ls, im) in formulas(pi, lines)) { first[ls.first()] = im; taken += ls }
        for (c in lines.filter { it !in taken }.groupBy { it.column }.values) {
            var i = 0; var done = 0
            while (i < c.size) {
                if (!row(c[i])) { i++; continue }
                // rows that follow each other, with up to three lines among them that have no gap (a cell that goes on)
                var j = i; var k = i + 1
                while (k < c.size && k <= j + 3 && c[k].y > c[k - 1].y && c[k].y - c[k - 1].y < c[k].size * 2.6f && abs(c[k].size - c[i].size) < 1.1f) { if (row(c[k])) j = k; k++ }
                // and the last row's cells may go on under it
                while (j + 1 < c.size && c[j + 1].y - c[j].y in 0.1f..c[j].size * 1.5f && abs(c[j + 1].size - c[j].size) < 0.6f && !row(c[j + 1]) &&
                    c[j + 1].x > c[i].left + c[i].size * 2 && c[j + 1].right - c[j + 1].x < (c[i].edge - c[i].left) * 0.5f) j++
                // a table set smaller than the text is all the lines of its size that stand together: a head row apart over it, rows whose
                // cells nearly touch, what a last cell goes on with. (Read as rows where they keep to the columns, else shown as the page's picture.)
                var a = i; var b = j
                if (c[i].size < body * 0.95f) {
                    fun own(l: Line) = abs(l.size - c[i].size) < 0.3f && CAPTION.find(l.text.trim()) == null
                    while (a > done && own(c[a - 1]) && c[a].y - c[a - 1].y in 0.1f..c[a].size * 2.6f) a--
                    val pitch = (i + 1..j).maxOfOrNull { c[it].y - c[it - 1].y } ?: (c[i].size * 1.3f)
                    while (b + 1 < c.size && own(c[b + 1]) && c[b + 1].y - c[b].y in 0.1f..pitch * 1.15f) b++
                    // (but not a page of small type in which two lines happen to have gaps: at least a line in four is a row)
                    if (c.subList(a, b + 1).count { row(it) } * 4 < b + 1 - a) { a = i; b = j }
                }
                val block = c.subList(a, b + 1)
                val made = if (block.count { row(it) } >= 2) grid(pi, block) else null
                if (made != null) { first[block.first()] = made; taken += block; done = b + 1; i = b + 1 } else i = j + 1
            }
        }
        return first to taken
    }

    /**
     * A FORMULA SET APART whose parts stand over one another (a fraction, a sum with its limits, a matrix) says nothing when
     * its letters are put in a row: it is the picture of its place, as wide as its column. One that keeps to a line stays text.
     */
    private fun formulas(pi: Int, lines: List<Line>): List<Pair<List<Line>, Image>> {
        val out = ArrayList<Pair<List<Line>, Image>>()
        for (c in lines.groupBy { it.column }.values) {
            // a chart's labels in a font that names its letters wrongly: signs for letters, line after line
            fun strange(l: Line) = l.chars >= 6 && l.signs == 0 && !l.mono && l.code == null && l.text.count { it.isLetter() } * 2 < l.chars && l.text.filter { it in "<>?@/#\$%&*+:;=!" }.toSet().size >= 3
            fun prose(l: Line) = !strange(l) && l.words >= 4 && l.signs * 3 < l.chars || !strange(l) && l.signs == 0 && l.chars > 8 || l.words >= 2 && l.x < l.left + 2 && l.right > l.edge - body * 3
            fun close(a: Line, b: Line) = b.y - a.y < lead * 0.86f
            var i = 0
            while (i < c.size) {
                if (prose(c[i]) || c[i].hang || c[i].mono || c[i].code != null) { i++; continue }
                var j = i
                while (j + 1 < c.size && !prose(c[j + 1]) && !c[j + 1].mono && c[j + 1].code == null && c[j + 1].y >= c[j].y && c[j + 1].y - c[j].y < lead * 2.4f) j++
                // ("if", "and thus": the text's own short lines before and after it stay text)
                val end = j
                while (i < j && c[i].words >= 1 && c[i].x < c[i].left + body * 1.6f && !close(c[i], c[i + 1])) i++
                while (j > i && c[j].words >= 1 && c[j].x < c[j].left + body * 1.6f && !close(c[j - 1], c[j])) j--
                val block = c.subList(i, j + 1)
                val stacked = block.zipWithNext().count { (a, b) -> close(a, b) }
                val signs = block.sumOf { it.signs }; val chars = block.sumOf { it.chars }
                val over = c.getOrNull(i - 1)?.takeIf { it.y < block.first().y }; val below = c.getOrNull(j + 1)?.takeIf { it.y > block.last().y }
                // (a small part of the text's own line, left under or over it, is no formula of its own)
                if ((stacked >= 1 && signs * 5 >= chars && chars >= 4 || block.count { strange(it) }.let { it >= 4 && it * 2 > block.size }) && (over == null || !close(over, block.first())) && (below == null || !close(block.last(), below))) {
                    val l = block.first(); val x = (min(l.left, block.minOf { it.x }) - 2).coerceAtLeast(0f); val r = min(max(l.edge, block.maxOf { it.right }) + 2, pages[pi].w)
                    val top = max(block.minOf { it.y - it.size * 1.6f }, over?.let { it.y + it.size * 0.28f } ?: 0f); val b = min(block.maxOf { it.y + it.size * 0.8f }, below?.let { it.y - it.size * 0.85f } ?: pages[pi].h)
                    val bytes = if (b > top + 4) runCatching { pdf.part(pi, x, top, r - x, b - top, 1400) }.getOrNull() else null
                    if (bytes != null) { pages[pi].pictured += block.sumOf { it.solid }; out += ArrayList(block) to Image(pi, Pic(pi, x, top, r - x, b - top, true) { bytes }) }
                }
                i = end + 1
            }
        }
        return out
    }

    /** Rows of cells as a table; as that part of the page's picture where its cells do not keep to columns; null where it is no table. */
    private fun grid(pi: Int, block: List<Line>, area: PdfAreas.Area? = null): Item? {
        if (block.isEmpty()) return null
        val from = block.minOf { it.x }; val to = block.maxOf { it.right }; val n = ((to - from) / 2).toInt() + 1
        // the columns: upright strips that hardly a line's cell covers
        val cover = IntArray(n + 1)
        for (l in block) for ((a, b) in l.cells) for (k in ((a - from) / 2).toInt().coerceIn(0, n)..((b - from) / 2).toInt().coerceIn(0, n)) cover[k]++
        val allow = if (block.size >= 5) block.size / 6 else 0; val cuts = ArrayList<Float>()
        var k = 0
        while (k <= n) {
            if (cover[k] > allow) { k++; continue }
            var e = k; while (e <= n && cover[e] <= allow) e++
            if (k > 0 && e <= n && (e - k) * 2 >= block[0].size * 0.8f) {
                // inside it, the widest strip that no line covers at all
                var a = k; var z = k; var i = k
                while (i < e) { if (cover[i] > 0) { i++; continue }; var j = i; while (j < e && cover[j] == 0) j++; if (j - i > z - a) { a = i; z = j }; i = j }
                cuts += if ((z - a) * 2 >= block[0].size * 0.6f) from + (a + z) else from + (k + e)
            }
            k = e
        }
        if (cuts.isEmpty()) return null
        val rows = ArrayList<Array<StringBuilder>>(); var across = 0
        for (l in block) {
            val words = ArrayList<StringBuilder>().apply { add(StringBuilder()) }
            for (s in l.spans) if (s.text == "\t") words += StringBuilder() else words.last().append(mark(s, s.text))
            val at = l.cells.map { (a, _) -> cuts.count { it < a + 1 } }
            across += l.cells.count { (a, b) -> cuts.any { it > a + 1 && it < b - 2 } }
            // a line with nothing in the first column goes on with the row above it; so does one that is only the first cell going on, set in
            val on = rows.isNotEmpty() && (0 !in at || l.cells.size == 1 && l.x > from + l.size * 0.5f)
            if (!on) rows += Array(cuts.size + 1) { StringBuilder() }
            for ((c, w) in at.zip(words)) rows.last()[c].let { if (it.isNotEmpty()) it.append(' '); it.append(w.toString().trim()) }
        }
        if (rows.size < 2) return null
        // a printed contents (a name and its page) stays the lines it is
        if (area == null && rows.count { PAGE.matches(it.last().toString().replace(Regex("<[^>]+>"), "").trim()) } * 5 >= rows.size * 4 && rows.none { r -> (1 until cuts.size).any { PAGE.matches(r[it].toString().trim()) } } && cuts.size <= 2) return null
        if (across > 0) {
            // the place its own lines take, and its rules: not the column's
            val l = block.first(); val x = (min(area?.x ?: from, min(from, l.left)) - 4).coerceAtLeast(0f); val top = min(area?.y ?: 1e9f, block.minOf { it.y - it.size * 1.1f }) - 1; val h = max(area?.b ?: 0f, block.maxOf { it.y + it.size * 0.45f }) + 1 - top
            val wide = min(max(area?.r ?: to, max(to, l.edge)) + 4, pages[pi].w) - x
            val b = runCatching { pdf.part(pi, x, top, wide, h, 1400) }.getOrNull() ?: return null
            pages[pi].pictured += block.sumOf { it.solid }
            return Image(pi, Pic(pi, x, top, wide, h) { b })
        }
        val head = block.first().bold
        return Grid(pi, rows.withIndex().joinToString("", "<table>", "</table>") { (r, cells) -> cells.joinToString("", "<tr>", "</tr>") { c -> if (r == 0 && head) "<th>${c.toString().replace("<b>", "").replace("</b>", "")}</th>" else "<td>$c</td>" } }, block.sumOf { it.solid })
    }
    private enum class Kind { PARA, HEAD, ITEM, CODE, CENTER, ROW, NOTE, CAPTION, QUOTE, VERSE }

    private fun centred(l: Line, next: Line?): Boolean {
        val w = l.side - l.margin
        val a = l.x - l.margin; val b = l.side - l.right
        if (!(a > w * 0.06f && abs(a - b) < max(6f, w * 0.05f))) return false
        // a paragraph's first line, set in, may end as far from the edge by chance: the line under it says so
        return next == null || next.column != l.column || next.y - l.y > l.size * 2 || abs((next.x - next.margin) - (next.side - next.right)) < max(6f, w * 0.05f) && next.x > next.margin + w * 0.06f || l.right + need(next) < l.side - body
    }

    private fun headLike(l: Line, prev: Line?, next: Line?, gap: Float?): Boolean {
        val t = l.text.trim()
        if (t.isEmpty() || t.length > 160 || t.none { it.isLetterOrDigit() } || l.mono || l.code != null || CAPTION.containsMatchIn(t) || l.setIn != 0 && l.size < body * 1.1f) return false
        if (l.size >= body * 1.17f) return !(l.size < body * 1.35f && next != null && next.column == l.column && abs(next.size - l.size) < 0.3f && l.right + need(next) > l.edge && t.first().isLowerCase())
        if (l.size < body * 0.95f) return false
        val short = l.right < l.edge - (l.edge - l.left) * 0.12f || centred(l, next)
        // capitals and nothing else, by themselves with room over them (at a page's head: under them)
        if (short && t.length in 4..60 && t.count { it.isLetter() } * 2 >= t.length && t.none { it.isLowerCase() } && t.any { it.isUpperCase() } && l.gaps == 0 && !l.hang && l.signs == 0 && next != null && next.column == l.column && (gap ?: (next.y - l.y)) > lead * 1.25f) return true
        if (!short || t.last() in ",;-:") return false
        if (l.bold && !t.endsWith('.')) return true
        val room = gap == null || gap > lead * 1.25f
        if (HEADWORD.matches(t) && t.length < 60) return room || t.length > 5 && prev?.let { it.right < it.edge - body } == true
        // a line in italics by itself, with room over it, at the margin or in the middle, over a text that is not
        return l.italic && room && next != null && next.column == l.column && !next.italic && next.y - l.y < lead * 2.6f && (next.right - next.x > (next.edge - next.left) * 0.6f || marked(next)) && t.length in 3..90 && t.first().let { it.isUpperCase() || it.isDigit() } && !ENDED(t) &&
            (l.x < l.margin + 1.5f || centred(l, next)) && t.split(' ').size <= 14 && !t.startsWith("\u201C") && !l.hang
    }

    private fun marked(l: Line) = BULLET.find(l.text.trim())?.let { it.value[0] !in "\u2013\u2014-*" } == true

    /** The sign an item of a list begins with, when the line is one: not a dash or a number that the sentence before runs into. */
    private fun sign(l: Line, before: Line?, near: List<Line>): String? {
        val m = BULLET.find(l.text.trim())?.groupValues?.get(1) ?: return null
        if (m[0] == '\u2014') return null
        val runs = before != null && before.x < l.x + 1.5f && !ENDED(before.text) && before.right + need(l) > before.edge - 1.5f && before.setIn == l.setIn
        if (m[0] in "\u2013-*" && near.none { it !== l && it.column == l.column && abs(it.x - l.x) < 1.5f && it.text.trim().startsWith(m) }) return null
        if (runs && (m[0] in "\u2013-*\u00B7" || m[0].isLetterOrDigit() || m[0] == '(' || m[0] == '[')) return null
        return m
    }

    /** Where the reading stands: the open paragraph, the line before, the one that went on under what floats. */
    private class Flow(val out: ArrayList<Item>, val inBox: Boolean) { var cur: Text? = null; var through: Text? = null; var prev: Line? = null }

    private fun items(): List<Item> {
        val out = ArrayList<Item>()
        val main = Flow(out, false)
        /** Boxes met in the middle of a paragraph: they come in when it has ended. */
        val waiting = ArrayList<Pair<Int, List<Line>>>()
        fun boxes() { while (waiting.isNotEmpty()) { val (pi, ls) = waiting.removeAt(0); val f = Flow(ArrayList(), true); val (tables, taken) = tables(pi, ls)
            for ((k, l) in ls.withIndex()) { tables[l]?.let { f.out += it; f.prev = null; if (it is Image && it.pic.wall) f.cur = null }; if (l !in taken) feed(l, ls.getOrNull(k + 1), pi, f, ls) {} }
            for (t in f.out) (t as? Text)?.boxed = true
            // a box cut by the page's edge goes on in the box at the next page's head
            val a = out.lastOrNull { it is Text && it.boxed } as? Text; val b = f.out.firstOrNull() as? Text
            if (a != null && b != null && a.kind == b.kind && b.kind in setOf(Kind.PARA, Kind.QUOTE) && a.lines.last().page == pi - 1 && !ENDED(a.plain) && b.plain.trim().first().isLowerCase()) {
                a.breaks += a.lines.size to pi; a.lines += b.lines; f.out.removeAt(0) }
            out += f.out } }
        for ((pi, p) in pages.withIndex()) {
            main.prev = null
            val openNote = (out.lastOrNull { it is Text && it.kind == Kind.NOTE } as? Text)?.takeIf { it.page == pi - 1 && it.plain.trimEnd().last() !in ".!?\u201D\")" }
            val tails = p.lines.groupBy { it.column }.mapNotNull { (c, ls) -> noteStart(p, ls, openNote != null)?.let { c to it } }.toMap()
            val inNotes = HashSet<Int>()
            val (tables, inTable) = tables(pi, p.lines)
            val at = p.lines.withIndex().associate { (k, l) -> l to k }
            for (l in p.order) {
                val a = l.area
                if (a != null) { when (a.kind) {
                    PdfAreas.Kind.FIGURE -> { val pic = p.pic[a] ?: continue; out += Image(pi, pic); main.prev = null; if (pic.wall) { main.cur = null; main.through = null } }
                    PdfAreas.Kind.FRAME -> { waiting += pi to p.apart.getValue(a); main.prev = null }
                    PdfAreas.Kind.TABLE -> { val ls = p.apart.getValue(a); val g = grid(pi, ls, a); if (g != null) out += g else waiting += pi to ls; main.prev = null } }
                    continue }
                val k = at[l] ?: continue
                tables[l]?.let { out += it; main.prev = null; if (it is Image && it.pic.wall) { main.cur = null; main.through = null } }
                if (l in inTable) continue
                if (tails[l.column] === l) inNotes += l.column
                if (l.column in inNotes) {
                    if (l.text.isBlank()) continue
                    val last = out.lastOrNull { it is Text && it.kind == Kind.NOTE } as? Text
                    if (NOTE.containsMatchIn(l.text.trim()) && l.x < l.margin + l.size * 3 || last == null || last.page != pi && last !== openNote) out += Text(pi, arrayListOf(l), Kind.NOTE) else last.lines += l
                    continue
                }
                feed(l, p.lines.getOrNull(k + 1)?.takeIf { it.column !in inNotes && tails[it.column] !== it }, pi, main, p.lines, ::boxes)
            }
        }
        boxes()
        return out
    }

    /** One line more: it goes on with the open paragraph or begins the next. [boxes] is called where one has ended. */
    private fun feed(l: Line, next: Line?, pi: Int, f: Flow, lines: List<Line>, boxes: () -> Unit) {
        val out = f.out; val cur = f.cur
        val text = l.text.trim()
        if (text.isEmpty()) return
        val below = next?.takeIf { it.column == l.column && it.y > l.y }
        val indent = l.x - l.left
        val gap = f.prev?.takeIf { it.column == l.column }?.let { l.y - it.y }
        // "4.2.1 The Archaeology of…" with room above it is a heading by its number, whatever its type
        val number = SECTION.find(text)?.groupValues?.get(1)?.takeIf { !l.hang && (gap == null || gap > lead * 1.25f) && !text.endsWith('.') && !DOTS.containsMatchIn(text) && text.length < 160 && l.size >= body * 0.95f && l.gaps == 0 }
        // an item that counts on from the open one is the next, however the line before it ended
        val counts = cur?.takeIf { it.kind == Kind.ITEM }?.sign?.let { a -> val b = BULLET.find(text)?.groupValues?.get(1); val n = a.filter { it.isDigit() }.toIntOrNull(); if (b != null && n != null && b.filter { it.isDigit() }.toIntOrNull() == n + 1 && b.last() == a.last()) b else null }
        val sign = counts ?: sign(l, f.prev?.takeIf { gap != null && gap < lead * 1.45f }, lines)
        // "4. Overview" in bold with room over it, and no bold line under it: a heading, not a list's item
        val named = sign != null && l.bold && sign.last() == '.' && sign[0].isDigit() && (gap == null || gap > lead * 1.25f) && below?.bold != true && !l.hang
        // one line in typewriter letters that the paragraph before runs into (an address in a list of books) is that paragraph's
        val within = l.mono && l.gaps == 0 && below?.mono != true && f.prev?.let { p -> !p.mono && p.code == null && gap != null && gap > 0 && gap < lead * 1.3f && !ENDED(p.text) && p.right + need(l) > p.edge - 1.5f } == true
        val kind = when {
            !f.inBox && (number != null || (sign == null || named) && headLike(l, f.prev?.takeIf { it.column == l.column }, below, gap)) -> Kind.HEAD
            l.code != null || l.mono && !within -> Kind.CODE
            l.gaps >= 1 && sign == null || DOTS.containsMatchIn(text) -> Kind.ROW
            sign != null -> Kind.ITEM
            CAPTION.find(text)?.let { m -> text.substring(m.range.last + 1).let { it.isBlank() || NAMED.containsMatchIn(it) } } == true && (gap == null || gap > lead * 1.2f || out.lastOrNull() is Image || l.size < body * 0.95f) -> Kind.CAPTION
            l.setIn == 2 -> Kind.VERSE
            l.setIn == 1 -> Kind.QUOTE
            centred(l, below) -> Kind.CENTER
            else -> Kind.PARA
        }
        // a caption's second line is the caption's, whatever is open above
        val caption = cur?.takeIf { it.kind == Kind.CAPTION && kind != Kind.ROW && kind != Kind.HEAD && out.lastOrNull() === it }?.lines?.last()?.let { b ->
            gap != null && gap > 0 && gap < l.size * 1.6f && abs(b.size - l.size) < 0.3f && b.italic == l.italic && b.bold == l.bold && b.text.trimEnd().last() !in ".!?" } == true
        // a paragraph cut by the page's edge goes on under what floats at the next page's head: a figure, a table, their captions and sources
        val open = if (caption) null else (out.lastOrNull { !floats(it, pi) } as? Text)?.takeIf { it !== cur && it.kind == Kind.PARA && it.page < pi && kind == Kind.PARA && l.size >= body * 0.93f && abs(it.lines.last().size - l.size) < 0.6f }
        val c = open ?: cur
        val before = c?.lines?.last()
        // a line is full when the next line's first word would not have fitted on it
        val full = before != null && before.right + need(l) > before.edge - 1.5f
        val ended = before != null && ENDED(before.text)
        val lower = text.first().isLowerCase()
        val gapNow = if (open != null) null else gap
        val join = c != null && before != null && (c === open || c === f.through || out.lastOrNull { it !is Image && it !is Grid && !(it is Text && it.kind == Kind.NOTE) } === c) && when {
            c.kind == Kind.HEAD -> (kind == Kind.HEAD || full) && number == null && gapNow != null && gapNow > 0 && gapNow < l.size * 1.75f && abs(before.size - l.size) < 0.6f && before.bold == l.bold && before.italic == l.italic &&
                c.lines.size < 5 && !LABEL.matches(c.plain)
            kind == Kind.HEAD -> false
            caption -> true
            kind == Kind.CAPTION || c.kind == Kind.CAPTION && (gapNow == null || gapNow < 0) -> false
            c.kind == Kind.CODE -> kind == Kind.CODE && (gapNow == null || gapNow < lead * 2.2f)
            // an index's entry ("frost, 3, 12") is whole when a name follows it; so is a letter in bold over the entries
            ENTRY.matches(c.plain.trim()) && text.first().isLetter() || c.lines.size == 1 && before.bold && !l.bold && before.chars < 3 -> false
            // a line set to the right (a date, a signature) stands by itself
            c.lines.size == 1 && before.x - before.margin > (before.side - before.margin) * 0.3f && l.x < before.x - body || l.x - l.margin > (l.side - l.margin) * 0.3f && l.right > l.edge - 3 && l.x > before.x + body -> false
            // a list set with hanging indents: its lines that go on are the ones set in furthest, everything else begins the next
            l.hang -> l.x > l.deep - 2.5f && (gapNow == null || gapNow < max(apartFrom, l.size * 1.3f)) && abs(before.size - l.size) < 0.6f
            c.kind == Kind.VERSE || kind == Kind.VERSE -> c.kind == kind && (if (gapNow == null || gapNow < 0) !ended else gapNow < apartFrom)
            kind == Kind.CODE || kind == Kind.ITEM || kind == Kind.ROW || c.kind == Kind.ROW -> false
            abs(before.size - l.size) > body * 0.12f && !(lower && full) -> false
            c.kind == Kind.ITEM -> { val first = c.lines.first(); val hung = c.lines.getOrNull(1)?.takeIf { it.x > first.x + 2 }?.x
                if (gapNow == null || gapNow < 0) (full || lower && !ended) && (kind == Kind.PARA || kind == Kind.QUOTE || kind == Kind.CENTER) && (indent > body * 0.5f || first.x < first.left + 2 && !ended)
                else gapNow < max(apartFrom, l.size * 1.3f) && l.x >= first.x - 1f && (if (hung != null) l.x > hung - 3 else l.x > first.x + body * 0.4f || full && (lower || !ended || first.second < first.x + body * 0.4f)) }
            c.kind == Kind.QUOTE && kind != Kind.QUOTE || kind == Kind.QUOTE && c.kind != Kind.QUOTE -> (gapNow == null || gapNow < 0) && !ended && (full || lower) && abs((before.x - before.margin) - (l.x - l.margin)) < 2.5f
            // over the page's or the column's edge
            gapNow == null || gapNow < 0 -> c.kind != Kind.CENTER && kind != Kind.CENTER && (lower || before.text.trimEnd().endsWith('-') || full && !ended) && indent < body * 2.5f || full && (!even || roomy <= setIn || !ended || before.right > before.edge - 2.5f) && indent < body * 0.6f && c.kind == kind
            gapNow > max(apartFrom, l.size * 1.3f) -> false
            c.kind == Kind.CENTER -> false
            kind == Kind.CENTER -> full && lower
            // the first line set in: a paragraph begins, unless the whole one stands there
            indent > body * 0.7f -> full && (lower && indent < body * 0.9f && before.x - before.left < body * 0.5f || c.lines.size >= 2 && c.lines.all { abs(it.x - l.x) < 2 } || c.lines.size == 1 && abs(before.x - l.x) < 2 && abs(indent - this.indent) > 2.5f && !ended)
            // the first line set out (a bibliography): a line back at the margin starts the next
            c.lines.size >= 2 && c.lines[0].x < c.lines[1].x - body * 0.7f && l.x < c.lines[1].x - body * 0.7f -> false
            !full -> lower && !ended
            else -> true
        }
        if (join) { if (c!!.lines.last().page != pi) c.breaks += c.lines.size to pi; c.lines += l; f.cur = c; if (open != null) f.through = c }
        else { boxes(); f.cur = Text(pi, arrayListOf(l), kind, number = number, sign = sign?.takeIf { kind == Kind.ITEM }).also { it.room = gap != null && gap > lead * 1.7f && kind == Kind.PARA && cur?.kind == Kind.PARA }; out += f.cur!!; f.through = null }
        f.prev = l
    }

    /** What stands at a page's head without being its text: pictures, tables, captions, and small print on this page (a source under a figure). */
    private fun floats(it: Item, page: Int) = it is Image && !it.pic.wall || it is Grid || it is Text && (it.kind == Kind.NOTE || it.kind == Kind.CAPTION || it.page == page && it.lines.first().size < body * 0.93f)

    /**
     * The first line of a column's footnotes: small letters to its foot, beginning with a number or a star,
     * or ([goesOn]) the rest of the note the page before broke off.
     */
    private fun noteStart(p: Page, ls: List<Line>, goesOn: Boolean): Line? {
        var i = ls.size; var first: Line? = null
        // of one size to the column's foot (a small table above them is no note), and begun at the column's margin (a line
        // set in the middle under the writers' names says where they work)
        val small = ls.lastOrNull()?.size ?: return null
        while (i > 0 && ls[i - 1].size < body * 0.93f && abs(ls[i - 1].size - small) < 0.6f) { i--; if (NOTE.containsMatchIn(ls[i].text.trim()) && ls[i].x < ls[i].left + ls[i].size * 3) first = ls[i] }
        if (goesOn && i < ls.size && first !== ls[i] && ls[i].column == p.lines.first { it.size < body * 0.93f }.column) first = ls[i]
        // something of the body's size stands above them: in this column, or over notes that run across all columns
        // a footnote has its number raised in the text of its page, or a short rule over it; a chapter of notes has neither
        if (first != null && !goesOn) { val n = NOTE.find(first.text.trim())!!.groupValues[1]
            val ruled = PdfAreas.level(p.ink).any { it[0] < first.y && it[0] > first.y - first.size * 3f && it[2] > first.x && it[1] < first.x + 20 }
            if (!ruled && p.order.none { l -> l.area == null && l.y < first.y + 1 && l.spans.any { it.sup && it.text.trim() == n } }) return null }
        return first?.takeIf { f -> (i > 0 || p.lines.any { it.y < f.y && it.size >= body * 0.93f }) }
    }

    // ── words ───────────────────────────────────────────────────────────────

    private fun mark(s: Span, t: String): String {
        var h = esc(t)
        if (s.mono) h = "<code>$h</code>"; if (s.bold) h = "<b>$h</b>"; if (s.italic) h = "<i>$h</i>"; if (s.sup) h = "<sup>$h</sup>"; if (s.sub) h = "<sub>$h</sub>"
        return h
    }

    /** One paragraph's lines as html; a word cut at a line's end is whole again. */
    private fun html(t: Text, plainBold: Boolean = false): String {
        val sb = StringBuilder()
        for ((i, l) in t.lines.withIndex()) {
            t.breaks.firstOrNull { it.first == i }?.let { sb.append("<span id=\"pg-${it.second + 1}\"></span>") }
            val next = t.lines.getOrNull(i + 1)
            var spans = l.spans
            if (i == 0) spans = trimStart(spans)
            var glue = " "
            val end = l.text.trimEnd()
            if (next == null) glue = ""
            else if (end.isNotEmpty() && CJK(end.last()) && next.text.trimStart().firstOrNull()?.let { CJK(it) } == true) glue = ""
            else if (end.length > 1 && end.last() in "-\u2010\u00AD" && end[end.length - 2].isLetter()) {
                val b = next.text.trimStart()
                if (b.isNotEmpty() && b.first().isLetter()) {
                    glue = ""
                    val a = end.dropLast(1).takeLastWhile { it.isLetter() }; val z = b.takeWhile { it.isLetter() }
                    val whole = words[(a + z).lowercase()] ?: 0; val parted = words[("$a-$z").lowercase()] ?: 0
                    // the book itself says how it writes the word; unsaid, a small letter after means it was only cut
                    val cut = end.last() == '\u00AD' || whole > parted || whole == parted && z.first().isLowerCase()
                    if (cut) { val last = spans.indexOfLast { it.text.isNotBlank() }; spans = spans.take(last) + spans[last].let { it.with(it.text.trimEnd().dropLast(1)) } }
                    else { val last = spans.indexOfLast { it.text.isNotBlank() }; spans = spans.take(last) + spans[last].let { it.with(it.text.trimEnd()) } }
                }
            }
            for (s in spans) sb.append(mark(if (plainBold) Span(s.text, false, s.italic, s.mono, s.sup, s.sub) else s, s.text))
            sb.append(glue)
        }
        return sb.toString().replace("</b><b>", "").replace("</i><i>", "").replace("</b> <b>", " ").replace("</i> <i>", " ").replace(Regex(" *\t[ \t]*"), "\t").replace(Regex(" {2,}"), " ").trim()
    }

    private fun trimStart(s: List<Span>): List<Span> { val i = s.indexOfFirst { it.text.isNotBlank() }; return if (i < 0) s else listOf(s[i].with(s[i].text.trimStart())) + s.drop(i + 1) }

    // ── putting it together ─────────────────────────────────────────────────

    private fun make(): Result {
        val n = pdf.pageCount
        if (n == 0) throw BookException("This PDF has no pages.")
        var letters = 0
        val sizes = HashMap<Int, Int>()
        // a page that cannot be read is shown as it looks: never an empty one, never left out in silence
        val unread = HashSet<Int>()
        val read = (0 until n).map { i -> runCatching { pdf.page(i) }.getOrElse { unread += i; val (w, h) = runCatching { pdf.size(i) }.getOrDefault(612f to 792f); PdfPage(w, h, emptyList(), turned = true) } }
        val drawnOn = read.flatMap { p -> p.images.map { it.key }.distinct() }.groupingBy { it }.eachCount()
        val scanned = read.count { p -> p.images.any { it.w * it.h > p.width * p.height * 0.75f } }
        // letters that stand another way than the page is shown (a table printed sideways) are not set anew: the page's picture stands in the text
        val gone = read.withIndex().map { (i, p) -> i in unread || p.turned && p.glyphs.count { it.text.isNotBlank() } > 20 }.toMutableList()
        val body0 = read.flatMap { p -> p.glyphs.filter { it.text.isNotBlank() } }.groupingBy { it.size }.eachCount().maxByOrNull { it.value }?.key ?: 10f
        val capsOf = ArrayList<List<FloatArray>>(); val had = IntArray(n); val hidden = IntArray(n)
        val apartOf = ArrayList<Map<PdfAreas.Area, List<List<Piece>>>>(); val picsOf = ArrayList<Map<PdfAreas.Area, PdfImage?>>()
        val rowsOf = read.withIndex().map { (i, p) ->
            if (p.turned) { capsOf += emptyList<FloatArray>(); picsOf += emptyMap<PdfAreas.Area, PdfImage?>()
                apartOf += emptyMap<PdfAreas.Area, List<List<Piece>>>()
                return@map if (gone[i]) listOf(listOf(Piece(emptyList(), 0f, 1f, PdfAreas.Area(PdfAreas.Kind.FIGURE, 0f, 0f, p.width, p.height)))) else emptyList() }
            var gs = clean(p); capsOf += caps.toList(); had[i] = gs.sumOf { g -> g.text.count { it.isLetterOrDigit() } }
            // pictures: never the page itself (a scan with its words laid over it), never what stands on every page
            val pics = together(i, p.images).filter { im -> im.w * im.h < p.width * p.height * (if (scanned > n / 2 || had[i] > 200) 0.6f else 2f) && (drawnOn[im.key] ?: 0) <= max(3, n / 8) }
            val areas = PdfAreas.find(p, gs, pics); val parts = LinkedHashMap<PdfAreas.Area, List<List<Piece>>>(); val own = HashMap<PdfAreas.Area, PdfImage?>()
            for (a in areas) {
                val (mine, rest) = gs.partition { a.holds(it) }; gs = rest
                if (a.kind == PdfAreas.Kind.FIGURE) { hidden[i] += mine.sumOf { g -> g.text.count { it.isLetterOrDigit() } }
                    // one picture with no words on it is taken as it lies in the file
                    own[a] = pics.firstOrNull { mine.none { g -> g.text.isNotBlank() } && abs(it.x - a.x) < 2 && abs(it.y - a.y) < 2 && abs(it.x + it.w - a.r) < 2 && abs(it.y + it.h - a.b) < 2 } }
                else parts[a] = rows(mine)
            }
            apartOf += parts; picsOf += own
            // each stands among the rows where it begins
            (rows(gs) + areas.map { a -> listOf(Piece(emptyList(), a.y + body0 * 0.4f, 1f, a)) }).sortedBy { it[0].y }
        }
        val alone = rowsOf.map { r -> second(r.filter { it[0].area == null }) }
        learn(rowsOf, read.map { it.width })
        // measured from where the page's lines begin: left and right pages have other margins
        val margin = rowsOf.map { r -> r.minOfOrNull { it.first().x } ?: 0f }
        twos = Array(n) { i -> alone[i]?.takeIf { x -> listOf(i - 1, i + 1).any { j -> alone.getOrNull(j)?.let { abs((it - margin[j]) - (x - margin[i])) < 10f } == true } } }
        for (i in 0 until n) {
            val p = read[i]
            var lines = ordered(i, rowsOf[i], 0f, p.width)
            var inside: Map<PdfAreas.Area, List<Line>> = apartOf[i].mapValues { (a, r) -> if (a.kind == PdfAreas.Kind.TABLE) { val c = ++columnCount; r.map { line(i, it).also { l -> l.column = c } } } else ordered(i, r, a.x, a.r, 1) }
            for (c in capsOf[i]) for (l in lines) if (l.y > c[2] + 1f && l.y < c[3] && l.x > c[0] && l.x < c[1]) l.x = c[0]
            // letters that say nothing (the file names them wrongly) are not a text: the page is its picture
            if (!gone[i] && nonsense(lines + inside.values.flatten())) { gone[i] = true; unread += i; had[i] = 0; hidden[i] = 0; inside = emptyMap()
                lines = ordered(i, listOf(listOf(Piece(emptyList(), 0f, 1f, PdfAreas.Area(PdfAreas.Kind.FIGURE, 0f, 0f, p.width, p.height)))), 0f, p.width) }
            for (l in lines + inside.values.flatten()) { letters += l.chars; sizes.merge((l.size * 2).roundToInt(), l.chars, Int::plus) }
            pages += Page(p.width, p.height, lines, inside, p.ink).also { q -> q.had = had[i]; q.pictured = hidden[i]
                for (l in lines) l.area?.takeIf { it.kind == PdfAreas.Kind.FIGURE }?.let { a -> val im = picsOf[i][a]
                    q.pic[a] = when { gone[i] -> Pic(i, 0f, 0f, p.width, p.height, i in unread) { pdf.picture(i, 1400) }
                        im != null -> Pic(i, a.x, a.y, a.r - a.x, a.b - a.y, false, im.bytes)
                        else -> { val x = (a.x - 3).coerceAtLeast(0f); val y = (a.y - 3).coerceAtLeast(0f); val w = min(a.r + 3, p.width) - x; val h = min(a.b + 3, p.height) - y; Pic(i, x, y, w, h) { pdf.part(i, x, y, w, h, 1400) } } } } }
        }
        body = (sizes.maxByOrNull { it.value }?.key ?: 20) / 2f
        about()
        w.file("img/cover.jpg", cover() ?: ByteArray(0)).let { if (w.has(it)) w.cover = it }
        // few words are still words: only where most pages are pictures, drawings or not to be read is there no book in it
        val bare = read.withIndex().count { (i, p) -> gone[i] || p.ink.size > 40 || p.images.any { it.w * it.h > p.width * p.height * 0.4f } }
        if (letters == 0 || letters < n * 25 && bare * 2 >= n) { scan(); return Result.SCAN }
        undress()
        leads()
        edges()
        for (p in pages) for (l in p.lines + p.apart.values.flatten()) for (x in WORD.findAll(l.text)) words.merge(x.value.lowercase(), 1, Int::plus)
        // a first page that is only the title is the cover, and the cover is shown
        val front = pages[0].lines.sumOf { it.chars } < 350 && n > 3
        val all = whole(items()).let { l -> if (front) l.filter { it.page > 0 } else l }
        build(all, front)
        return Result.BOOK
    }

    /** Whether a page's letters come out as no language is written: signs inside its words, letters of two scripts in one, or letters lying over each other. */
    private fun nonsense(lines: List<Line>): Boolean {
        val all = lines.filter { it.area == null && !it.mono }
        if (all.sumOf { it.tangled } > max(12, all.sumOf { it.chars } / 12)) return true
        val words = all.flatMap { it.text.split(' ', '\t') }.filter { w -> w.count { it.isLetter() } >= 3 }
        if (words.size < 8) return false
        val bad = words.count { w -> val latin = w.count { it in 'A'..'Z' || it in 'a'..'z' }
            w.any { it == '\uFFFD' || it in '\uE000'..'\uF8FF' || it in '\u0482'..'\u0489' } ||
            w.indices.any { i -> i > 0 && i < w.length - 1 && letter(w[i - 1]) && letter(w[i + 1]) && (w[i] in STRANGE || latin < w.count { it.isLetter() } / 2 && w.any { it > '\u0370' && it.isLetter() } && (w[i] in 'a'..'z' || w[i] in 'A'..'Z' || w[i] in '0'..'9')) } }
        return bad * 10 > words.size
    }
    private fun letter(c: Char) = c.isLetter() || Character.getType(c).let { it == Character.NON_SPACING_MARK.toInt() || it == Character.COMBINING_SPACING_MARK.toInt() }

    /**
     * NOTHING IS LOST IN SILENCE: every letter the PDF has on a page is in the book's text, in a picture there, or in a head
     * or foot known for one. A page where that does not come out right is shown as its picture as well, after what was read of it.
     */
    private fun whole(all: List<Item>): List<Item> {
        val got = IntArray(pages.size)
        for (t in all) when (t) { is Text -> for (l in t.lines) got[l.page] += l.solid; is Grid -> got[t.page] += t.solid; is Image -> {} }
        val short = pages.indices.filter { i -> pages[i].let { it.had - it.dressed - it.pictured - got[i] }.let { it > 12 && it > pages[i].had * 0.02f } }
        LOST?.invoke(short.map { it + 1 })
        if (short.isEmpty()) return all
        val out = ArrayList(all)
        for (i in short) { val p = pages[i]; val at = out.indexOfLast { it.page <= i } + 1; out.add(at, Image(i, Pic(i, 0f, 0f, p.w, p.h) { pdf.picture(i, 1400) })) }
        return out
    }

    /** A picture drawn in strips or tiles is one picture. */
    private fun together(page: Int, all: List<PdfImage>): List<PdfImage> {
        if (all.size < 2) return all.filter { it.w > 30 && it.h > 30 }
        val sets = ArrayList<MutableList<PdfImage>>()
        for (im in all.take(400)) {
            fun touch(o: PdfImage) = im.x < o.x + o.w + 1 && o.x < im.x + im.w + 1 && im.y < o.y + o.h + 1 && o.y < im.y + im.h + 1 && (abs(im.x - o.x) < 1.5f && abs(im.w - o.w) < 1.5f || abs(im.y - o.y) < 1.5f && abs(im.h - o.h) < 1.5f)
            val mine = sets.filter { s -> s.any { touch(it) } }
            val into = mine.firstOrNull() ?: ArrayList<PdfImage>().also { sets += it }
            for (m in mine.drop(1)) { into += m; sets -= m }
            into += im
        }
        return sets.map { s ->
            if (s.size == 1) s[0] else {
                val x = s.minOf { it.x }; val y = s.minOf { it.y }; val w = s.maxOf { it.x + it.w } - x; val h = s.maxOf { it.y + it.h } - y
                PdfImage(x, y, w, h, s.joinToString { it.key }) { pdf.part(page, x, y, w, h, 1400) ?: s.maxByOrNull { it.w * it.h }!!.bytes() }
            }
        }.filter { it.w > 30 && it.h > 30 }
    }

    private fun about() {
        fun good(t: String) = t.length in 3..300 && t.any { it.isLetter() } && !Regex("""(?i)^(microsoft (word|powerpoint)|untitled|document\d*$|.*\.(docx?|pdf|indd|tex|dvi|qxd|ps|rtf)$)""").containsMatchIn(t)
        val t = pdf.title.replace(Regex("\\s+"), " ").trim()
        w.title = if (good(t) && !(' ' !in t && t.any { it == '_' || it.isDigit() })) t else bigWords() ?: name
        w.authors = pdf.author.split(';', '|').map { it.trim() }.filter { it.isNotEmpty() && it.any { c -> c.isLetter() } && !Regex("(?i)^(admin|user|owner|unknown|author)$").matches(it) }
            .ifEmpty { writers() }
        w.language = pdf.language
    }

    /** The largest words of the first pages: what a title page says loudest, or what stands largest over a paper's first page. */
    private fun bigWords(): String? {
        val lines = name() ?: return null
        return lines.joinToString(" ") { it.text.trim() }.replace(Regex("\\s+"), " ").trim().takeIf { it.length in 3..200 && it.any { c -> c.isLetter() } }
    }
    private fun name(): List<Line>? {
        val p = titlePage()
        if (p != null) { val top = p.lines.filter { it.chars >= 2 }.maxOfOrNull { it.size } ?: return null
            if (p.lines.none { it.size < top * 0.85f } && p.lines.size > 6) return null
            return p.lines.filter { it.size > top * 0.92f }.sortedBy { it.y }.take(4) }
        val f = pages.firstOrNull() ?: return null
        val top = f.lines.filter { it.y < f.h * 0.5f && it.chars >= 4 }.maxOfOrNull { it.size } ?: return null
        val ls = f.lines.filter { it.y < f.h * 0.5f && it.size > top * 0.92f }.sortedBy { it.y }
        return ls.takeIf { top > body * 1.25f && it.size <= 4 && it.zipWithNext().all { (a, b) -> b.y - a.y < top * 2 } }
    }

    /** Among the first pages, the one with few words and the largest of them: the title page. */
    private fun titlePage(): Page? = pages.take(8).filter { p -> p.lines.sumOf { it.chars } in 9..349 && p.lines.any { it.chars >= 2 } }
        .maxByOrNull { p -> p.lines.filter { it.chars >= 2 }.maxOf { it.size } }

    /** The first line under the title, when it reads as a person's name or as several. */
    private fun writers(): List<String> {
        val name = name() ?: return emptyList(); val p = pages[name[0].page]; val under = name.maxOf { it.y }
        val t = p.lines.filter { it.y > under && it.chars >= 2 }.minByOrNull { it.y }?.takeIf { p === titlePage() || it.y - under < name[0].size * 4 }?.spans?.filter { !it.sup }?.joinToString("") { it.text }?.trim()?.replace(Regex("\\s+"), " ") ?: return emptyList()
        val all = t.split(Regex(",| and | & |\\band\\b")).map { it.trim(' ', '*', '\u2020') }.filter { it.isNotEmpty() }
        // (a head that says the book's name again is nobody)
        if (t.substringBefore(' ').equals(name[0].text.trim().substringBefore(' '), true)) return emptyList()
        return all.map { person(it) ?: return emptyList() }.takeIf { it.size <= 8 } ?: emptyList()
    }

    private fun person(t: String): String? {
        val words = t.split(' ')
        if (t.length !in 4..40 || words.size !in 2..5 || t.any { it.isDigit() } || NOT_A_NAME.containsMatchIn(t)) return null
        if (!words.all { it.first().isUpperCase() || it in PARTICLES }) return null
        return if (t.none { it.isLowerCase() }) words.joinToString(" ") { x -> x.lowercase().replaceFirstChar { it.uppercase() } } else t
    }

    private fun cover(): ByteArray? = runCatching { pdf.picture(0, 900) }.getOrNull()?.takeIf { EpubWriter.extOf(it) != null }

    private fun scan() {
        // nothing to set anew: the reader shows the pages themselves; this copy only carries the name, the cover and the contents
        w.fixed = true
        for (i in pages.indices) { w.part("part${i + 1}.xhtml", ""); w.pages += "${i + 1}" to "part${i + 1}.xhtml" }
        for (m in pdf.outline) if (m.title.isNotBlank() && m.page in pages.indices) w.contents += EpubWriter.Entry(m.title, "part${m.page + 1}.xhtml", m.depth)
    }

    private class Chap(val title: String?, val items: ArrayList<Item> = ArrayList())

    private fun build(all: List<Item>, front: Boolean) {
        val texts = all.filterIsInstance<Text>()
        // among the notes at the back, the line over each chapter's first note is a heading: the chapter's name
        var notes: Text? = null; val noteHeads = HashMap<Text, Text>()
        for ((i, t) in texts.withIndex()) {
            if (t.kind == Kind.HEAD) { if (NOTES.matches(Fold.key(t.plain))) { notes = t; continue }; if (t.lines.maxOf { it.size } >= body * 1.17f) { notes = null; continue } }
            if (notes == null || t === notes || t.lines.size > 2 || t.plain.length > 120 || t.lines.any { !it.italic && !it.bold && it.size < body * 1.1f }) continue
            val n = texts.getOrNull(i + 1) ?: continue
            if ((n.sign ?: START.find(n.plain.trim())?.value)?.filter { it.isDigit() } == "1") { t.kind = Kind.HEAD; noteHeads[t] = notes }
        }
        // how loud each kind of heading is: larger first, then bold
        val heads = texts.filter { it.kind == Kind.HEAD }
        fun loud(t: Text) = (t.lines.maxOf { it.size } * 2).roundToInt() * 2 + (if (t.lines.all { it.bold }) 1 else 0)
        val steps = heads.map { loud(it) }.distinct().sortedDescending()
        // sizes a hair apart are one kind of heading
        val rank = HashMap<Int, Int>(); var r = 0; var lastStep = -100
        for (s in steps) { if (lastStep - s > 2 || lastStep == -100) r++; rank[s] = r; lastStep = s }
        for (h in heads) h.level = rank.getValue(loud(h)).coerceIn(1, 5)
        for ((t, n) in noteHeads) t.level = (n.level + 1).coerceAtMost(5)
        // under the name of a paper stand its writers, their places and the date, large or bold as they may be: no headings
        val paper = if (titlePage() == null) name() else null
        val under = HashSet<Text>()
        if (paper != null) { val from = texts.indexOfFirst { t -> t.lines.any { it in paper } }
            if (from >= 0) for (t in texts.drop(from)) { if (t.page > paper[0].page || t.plain.length > 220 || t.number != null || MATTER.matches(t.plain.trim()) || t.kind == Kind.HEAD && NUMBERED.containsMatchIn(t.plain)) break
                if (t.lines.none { it in paper }) { under += t; t.level = 0 } } }

        /** [page]: nothing begins on the page the outline names (a paragraph runs over it), so the entry leads to that page's mark inside the paragraph. */
        class Cut(val at: Int, val title: String, var depth: Int, val item: Text?, val page: Int? = null)
        val cuts = ArrayList<Cut>()
        val marks = pdf.outline.filter { it.title.isNotBlank() && it.page in pages.indices }
        if (marks.size >= 2) {
            var from = 0
            for (m in marks) {
                val key = Fold.key(m.title)
                // where its words stand on its page (or the next); else the height it names; else the page's start
                fun fits(t: Text): Boolean { val k = Fold.key(t.plain); return k.isNotEmpty() && key.isNotEmpty() && t.plain.length < m.title.length * 2 + 30 && (k == key || k.contains(key) || k.length >= 4 && key.endsWith(k) || similar(k, key)) }
                val here = all.indices.filter { it >= from && all[it].page in m.page..m.page + 1 && all[it] is Text }
                // (a name with a formula in it is written another way in the outline: most of its words are enough for a heading)
                fun close(t: Text): Double { val x = key.split(' ').filter { it.length > 1 }.toSet(); val y = Fold.key(t.plain).split(' ').filter { it.length > 1 }.toSet(); return if (x.isEmpty()) 0.0 else x.intersect(y).size * 2.0 / (x.size + y.size) }
                val hit = here.firstOrNull { (all[it] as Text).let { t -> t.kind == Kind.HEAD && fits(t) } } ?: here.firstOrNull { fits(all[it] as Text) } ?: here.filter { (all[it] as Text).let { t -> t.kind == Kind.HEAD && close(t) >= 0.5 } }.maxByOrNull { close(all[it] as Text) }
                val over = if (hit == null && all.none { it.page == m.page }) all.indexOfLast { t -> t is Text && t.breaks.any { it.second == m.page } }.takeIf { it >= from } else null
                val at = hit ?: over ?: here.firstOrNull { i -> all[i].page == m.page && m.y != null && (all[i] as Text).lines.first().y >= m.y - 2 } ?: all.indexOfFirst { it.page >= m.page }.let { if (it < 0) all.size - 1 else it }
                if (at < 0) continue
                cuts += Cut(at, m.title.replace(Regex("\\s+"), " ").trim(), m.depth, hit?.let { all[it] as Text }, m.page.takeIf { at == over }); from = at
            }
            for (c in cuts) c.item?.let { it.level = (c.depth + 1).coerceAtMost(5) }
        } else {
            var i = 0
            while (i < all.size) {
                val t = all[i] as? Text
                if (t == null || t.kind != Kind.HEAD || t in under) { i++; continue }
                // "Chapter 3" or a bare "3" and, under it, "The Whale": one entry, as loud as the louder of them; a line in italics under a chapter's name is its second half
                var title = t.plain.trim(); var j = i + 1; var level = t.level
                var named = !LABEL.matches(title); var halves = false; var slanted = t.lines.all { it.italic }
                while (t.number == null && j < all.size && j < i + 4) {
                    val u = all[j] as? Text ?: break
                    if (u.kind != Kind.HEAD || u.page != t.page || u.number != null) break
                    if (!named) { title = if (title.any { it.isLetter() } && !ROMAN_ONLY.matches(title)) title.trimEnd('.', ':') + ": " + u.plain.trim() else title.trimEnd('.') + " " + u.plain.trim(); named = true; if (ROMAN_ONLY.matches(t.plain.trim()) || u.level < level) level = u.level; slanted = u.lines.all { it.italic } }
                    else if (!halves && !slanted && u !in noteHeads && u.lines.all { it.italic }) { title += ": " + u.plain.trim(); halves = true }
                    else break
                    j++
                }
                for (k in i until j) (all[k] as Text).level = if (k == j - 1 && halves) (level + 1).coerceAtMost(6) else level
                cuts += Cut(i, title, level - 1, t); i = j
            }
            // a paper's name over two lines far apart is still one name
            if (paper != null) cuts.filter { c -> c.item != null && c.item.lines.all { it in paper } }.drop(1).let { if (it.size < cuts.size - 1) cuts.removeAll(it.toSet()) }
            // a name that comes again and again ("Bug fixes", "Exercises") is a part of what stands over it, never a chapter
            val often = cuts.groupingBy { Fold.key(it.title) }.eachCount(); val once = cuts.filter { often.getValue(Fold.key(it.title)) < 3 }.map { it.depth }.toSet()
            for (c in cuts) if (often.getValue(Fold.key(c.title)) >= 3 && c.depth in once) { c.depth++; c.item?.let { it.level = (it.level + 1).coerceAtMost(6) } }
            // the title page's big words are the book's name, not a chapter; nor is the writer's name
            val name = Fold.key(w.title); val by = w.authors.map { Fold.key(it) }
            cuts.filter { c -> all[c.at].page < 8 && Fold.key(c.title) in by }.let { if (it.size < cuts.size) cuts.removeAll(it.toSet()) }
            // the letters over an index's entries are no chapters
            cuts.filter { c -> c.title.length == 1 && c.title[0].isLetter() }.let { if (it.size > 2 && it.size < cuts.size) { cuts.removeAll(it.toSet()); for (c in it) c.item?.level = 0 } }
            if (name.isNotEmpty()) cuts.filter { all[it.at].page < 8 && similar(Fold.key(it.title), name) }.let { if (it.size < cuts.size) cuts.removeAll(it.toSet()) }
            // a numbered section lies as deep under its chapter as its number has points
            var chapter = cuts.filter { it.item?.number == null }.minOfOrNull { it.depth } ?: 0
            for (c in cuts) {
                val n = c.item?.number
                if (n == null) { if (CHAPTER.containsMatchIn(c.title)) chapter = c.depth else if (MATTER.matches(c.title) && c.depth > chapter) { c.depth = chapter; c.item?.level = chapter + 1 } }
                else { c.depth = chapter + n.count { it == '.' }; c.item.level = (c.depth + 1).coerceIn(1, 6) }
            }
        }
        // the level chapters are cut at: the highest that is there at least twice; under parts, the chapters, which begin a page each
        val counts = cuts.groupingBy { it.depth }.eachCount()
        var level = counts.keys.sorted().firstOrNull { (counts[it] ?: 0) >= 2 } ?: counts.keys.minOrNull() ?: 0
        val floor = cuts.minOfOrNull { it.depth } ?: 0
        fun first(at: Int): Int { val b = (all.getOrNull(at - 1) as? Text)?.takeIf { it.page == all[at].page && it.lines.size == 1 && LABEL.matches(it.plain.trim()) && it.kind in setOf(Kind.HEAD, Kind.CENTER, Kind.PARA) }; return if (b != null) at - 1 else at }
        fun opens(c: Cut) = first(c.at).let { it == 0 || all[it - 1].page < all[it].page }
        while (pages.size > 40) { val next = cuts.filter { it.depth == level + 1 }; val upper = cuts.count { it.depth <= level }
            if (next.size > upper / 2 && next.size >= 3 && next.count { opens(it) } * 10 >= next.size * 8 && pages.size / upper.coerceAtLeast(1) > 12) level++ else break }
        // "ONE" over a chapter's name belongs to that chapter
        val chapterAt = cuts.filter { it.depth <= level }.map { first(it.at) }.toSortedSet()
        // nothing to cut by: pages in twenties, so a chapter is never the whole book
        val byPages = chapterAt.size < 2 && pages.size > 40
        if (byPages) { var next = 0; for ((i, it) in all.withIndex()) if (it.page >= next) { chapterAt += i; next = (it.page / 20 + 1) * 20 } }
        val chaps = ArrayList<Chap>()
        for ((i, it) in all.withIndex()) { if (i in chapterAt || chaps.isEmpty()) chaps += Chap(null); chaps.last().items += it }

        val path = HashMap<Item, String>()
        chaps.forEachIndexed { k, c -> c.items.forEach { path[it] = "part${k + 1}.xhtml" } }
        for ((k, c) in cuts.withIndex()) if (c.page == null) (all[c.at] as? Text)?.let { if (it.id == null) it.id = "c$k" }

        // a line left empty between two paragraphs, in a book whose paragraphs have no room between them, is a break in the story
        val paras = texts.filter { it.kind == Kind.PARA }; val breaksByRoom = indent > 0 && paras.count { it.room } * 12 < paras.size
        val ends = endnotes(all, chaps)
        val pagePath = arrayOfNulls<String>(pages.size)
        if (front) { w.part("front.xhtml", """<img src="img/cover.jpg" alt="${esc(w.title)}"/><span id="pg-1"></span>"""); pagePath[0] = "front.xhtml#pg-1" }
        var lastPage = if (front) 0 else -1
        var pic = 0
        chaps.forEachIndexed { k, c ->
            val sb = StringBuilder(); val notes = StringBuilder(); val here = "part${k + 1}.xhtml"
            val noteText = c.items.filterIsInstance<Text>().filter { it.kind == Kind.NOTE }
            val noteKey = HashMap<Pair<Int, String>, String>()
            noteText.forEachIndexed { j, t -> NOTE.find(t.plain.trim())?.groupValues?.get(1)?.let { noteKey.putIfAbsent(t.page to it, "n${k + 1}-${j + 1}") } }
            val used = HashSet<String>()
            fun linked(t: Text, h: String) = if (noteKey.isEmpty() && t !in ends) h else RAISED.replace(h) { m ->
                val pgs = t.lines.map { it.page }.distinct()
                val id = pgs.firstNotNullOfOrNull { noteKey[it to m.groupValues[1]] }
                val end = if (id == null) ends[t]?.get(m.groupValues[1]) else null
                if (end != null) """<a href="${path.getValue(end)}#${end.id}">${m.value}</a>""" else if (id == null) m.value else """<a ${if (used.add(id)) "id=\"b$id\" " else ""}href="#$id">${m.value}</a>"""
            }
            for (it in c.items) {
                if (it is Text && it.kind == Kind.NOTE) continue
                while (lastPage < it.page) { lastPage++; sb.append("<span id=\"pg-${lastPage + 1}\"></span>"); pagePath[lastPage] = "$here#pg-${lastPage + 1}" }
                if (it is Image) {
                    val b = runCatching { it.pic.bytes() }.getOrNull() ?: continue
                    val ext = EpubWriter.extOf(b) ?: continue
                    sb.append("""<img src="${w.file("img/i${++pic}.$ext", b)}"/>"""); continue
                }
                if (it is Grid) { sb.append(it.html); continue }
                it as Text
                for ((_, p) in it.breaks) if (p > lastPage) { lastPage = p; pagePath[p] = "$here#pg-${p + 1}" }
                val id = it.id?.let { i -> " id=\"$i\"" }.orEmpty()
                if (it.room && breaksByRoom) sb.append("<hr/>")
                val head = it.level > 0 && it.lines.size <= 5 && (it.kind == Kind.HEAD || it.id != null && it.plain.length < 160)
                val h = linked(it, html(it, plainBold = head))
                when {
                    it.boxed && it.kind in setOf(Kind.PARA, Kind.QUOTE, Kind.CENTER, Kind.HEAD) -> sb.append("<blockquote$id><p>$h</p></blockquote>")
                    head -> sb.append("<h${it.level}$id>$h</h${it.level}>")
                    it.kind == Kind.HEAD -> sb.append("<p$id><b>$h</b></p>")
                    it.kind == Kind.CODE -> { val from = it.lines.minOf { l -> l.x }; val lead = it.lines.zipWithNext { a, b -> b.y - a.y }.filter { d -> d > 0 }.minOrNull() ?: 0f
                        sb.append("<pre$id>")
                        for ((k, l) in it.lines.withIndex()) {
                            if (k > 0) sb.append(if (l.y - it.lines[k - 1].y > lead * 1.6f) "\n\n" else "\n")
                            it.breaks.firstOrNull { b -> b.first == k }?.let { b -> sb.append("<span id=\"pg-${b.second + 1}\"></span>") }
                            sb.append(" ".repeat(if (l.code != null) 0 else ((l.x - from) / (l.size * 0.6f)).roundToInt().coerceIn(0, 40))).append(esc((l.code ?: l.text).replace("\t", "  ")))
                        }
                        sb.append("</pre>") }
                    it.kind == Kind.VERSE -> sb.append("<blockquote$id><p>").append(it.lines.joinToString("<br/>") { l -> val k = it.lines.indexOf(l); html(Text(l.page, arrayListOf(l), Kind.VERSE)).let { h -> it.breaks.firstOrNull { b -> b.first == k }?.let { b -> "<span id=\"pg-${b.second + 1}\"></span>" }.orEmpty() + (if (k > 0 && l.x > it.lines.minOf { o -> o.x } + body * 0.8f) "\u2003" else "") + h } }).append("</p></blockquote>")
                    it.kind == Kind.ITEM -> { val sign = it.sign!!; val t = dropStart(h, sign)
                        val num = sign.trimEnd('.', ')').toIntOrNull()
                        sb.append(if (num != null) "<ol start=\"$num\"><li$id>$t</li></ol>" else if (sign.length == 1 && !sign[0].isLetterOrDigit()) "<ul><li$id>$t</li></ul>" else "<p$id>$h</p>") }
                    it.kind == Kind.CENTER -> sb.append(if (RULE.matches(it.plain.trim())) "<hr/>" else "<p$id style=\"text-align:center\">$h</p>")
                    it.kind == Kind.ROW -> sb.append("<p$id>${contentsLine(it, h, cuts.map { c -> c.title to c.at }, all, path)}</p>")
                    it.kind == Kind.CAPTION -> sb.append("<figcaption$id>$h</figcaption>")
                    it.kind == Kind.QUOTE -> sb.append("<blockquote$id><p>$h</p></blockquote>")
                    else -> sb.append("<p$id>$h</p>")
                }
            }
            noteText.forEachIndexed { j, t ->
                val nid = "n${k + 1}-${j + 1}"; val sign = NOTE.find(t.plain.trim())?.groupValues?.get(1).orEmpty()
                val h = html(t); val rest = dropStart(h.replace(Regex("^<sup>([^<]*)</sup>"), "$1"), sign).replace(Regex("^[.)]\\s*"), "")
                notes.append("<p id=\"$nid\">").append(if (nid in used) "<a href=\"#b$nid\">${esc(sign.ifEmpty { "*" })}</a> " else esc(sign) + " ").append(rest).append("</p>")
            }
            if (notes.isNotEmpty()) sb.append("<hr/>").append(notes)
            w.part(here, sb.toString())
        }
        for (c in cuts) all.getOrNull(c.at)?.let { i -> w.contents += EpubWriter.Entry(c.title, c.page?.let { pagePath[it] } ?: (path.getValue(i) + ((i as? Text)?.id?.let { "#$it" } ?: "")), (c.depth - floor).coerceAtLeast(0)) }
        if (byPages) chapterAt.forEach { i -> val p = all[i].page; w.contents += EpubWriter.Entry("Page ${p + 1}", path.getValue(all[i]), 0) }
        // the printed page's own number where the pages say one, so that "go to page" and a citation mean the printed page
        val own = if (printed.count { it != null } * 2 >= pages.size) printed else pdf.labels?.takeIf { it.size == pages.size }?.toTypedArray<String?>()
        pagePath.forEachIndexed { i, t -> if (t != null) (if (own != null) own[i] else "${i + 1}")?.let { w.pages += it to t } }
    }

    /**
     * NOTES AT THE BACK (of the book or of each chapter): a run of paragraphs numbered 1, 2, 3 under a heading that says Notes.
     * Each chapter's raised numbers lead to the run that stands under the chapter's name, or that comes in its turn.
     * Gives, for a paragraph, which note each of its raised numbers means; the notes get ids.
     */
    private fun endnotes(all: List<Item>, chaps: List<Chap>): Map<Text, Map<String, Text>> {
        class Run(val head: String, val at: Int) { val notes = HashMap<Int, Text>(); var last = 0 }
        class Marks(val title: String, val at: Int) { val on = ArrayList<Pair<Text, Int>>(); var last = 0 }
        val runs = ArrayList<Run>(); val marks = ArrayList<Marks>(); var inNotes = false; var under = ""; var level = 9
        var at = 0
        for (c in chaps) {
            val title = c.items.take(3).filterIsInstance<Text>().filter { it.kind == Kind.HEAD }.joinToString(" ") { it.plain }
            var fresh = true
            for (t in c.items) { at++; if (t !is Text || t.kind == Kind.NOTE) continue
                if (t.kind == Kind.HEAD) { val k = Fold.key(t.plain); if (NOTES.matches(k)) { inNotes = true; level = t.level; under = "" } else { if (inNotes && t.level in 1..level) inNotes = false; under = k }; continue }
                if (inNotes) {
                    val n = (t.sign ?: START.find(t.plain.trim())?.value)?.filter { it.isDigit() }?.toIntOrNull()
                    if (n == null) { if (t.lines.size <= 2 && t.lines.all { it.italic || it.bold || it.size > body * 0.97f } && t.plain.length < 120) under = Fold.key(t.plain); continue }
                    val r = runs.lastOrNull(); if (r != null && n > r.last && n <= r.last + 3) { r.notes[n] = t; r.last = n } else if (n == 1) runs += Run(under, at).also { it.notes[1] = t; it.last = 1 }
                    continue
                }
                for (l in t.lines) for (s in l.spans) if (s.sup) { val n = s.text.trim().toIntOrNull() ?: continue
                    val m = marks.lastOrNull(); if (m == null || n < m.last || fresh && n == 1) marks += Marks(Fold.key(title), at)
                    fresh = false; marks.last().let { it.on += t to n; it.last = n } }
            }
        }
        if (runs.isEmpty() || marks.isEmpty()) return emptyMap()
        val out = HashMap<Text, HashMap<String, Text>>(); val free = runs.toMutableList()
        for ((k, m) in marks.withIndex()) {
            val most = m.on.maxOf { it.second }
            val r = free.firstOrNull { it.head.length > 3 && m.title.isNotEmpty() && (similar(it.head, m.title) || m.title.endsWith(it.head) || it.head.endsWith(m.title)) }
                ?: (if (runs.size == marks.size) runs[k].takeIf { it in free } else free.firstOrNull { it.at > m.at && it.last >= most }) ?: continue
            free -= r
            for ((t, n) in m.on) r.notes[n]?.let { note -> if (note.id == null) note.id = "e${runs.indexOf(r) + 1}-$n"; out.getOrPut(t) { HashMap() }["$n"] = note }
        }
        return out
    }

    /** A line of the printed contents: its dots go, and it leads to the chapter it names. */
    private fun contentsLine(t: Text, h: String, cuts: List<Pair<String, Int>>, all: List<Item>, path: Map<Item, String>): String {
        val m = LEADER.find(t.plain.trim()) ?: return h
        fun bare(s: String) = Fold.key(s.map { c -> if (c.isLetterOrDigit() || c in "'\u2019.") c else ' ' }.joinToString(""))
        val name = m.groupValues[1].trim()
        val k = bare(name)
        // (the book may write "ONE: The Pilot" for its "One The Pilot")
        val hit = cuts.firstOrNull { (n, at) -> all[at].page > t.page && bare(n).let { it == k || similar(it, k) } }?.second?.let { all[it] } as? Text
        return if (hit == null) esc(name) + "   " + m.groupValues[2] else """<a href="${path[hit]}#${hit.id}">${esc(name)}</a>   ${m.groupValues[2]}"""
    }

    private fun dropStart(h: String, sign: String): String {
        if (sign.isEmpty()) return h
        val s = esc(sign); val i = h.indexOf(s)
        // the sign in type of its own: that goes with it
        Regex("^(<[a-z]+>)+" + Regex.escape(s) + "\\s*(</[a-z]+>)+\\s*").find(h)?.let { m -> return h.substring(m.range.last + 1).trimStart() }
        return if (i in 0..20 && h.substring(0, i).let { it.isEmpty() || it.startsWith("<") }) (h.substring(0, i) + h.substring(i + s.length).trimStart()).let { it.replace(Regex("^(<[bi]>)\\s+"), "$1") } else h
    }

    private fun similar(a: String, b: String): Boolean {
        if (a == b) return true
        val x = a.split(' ').filter { it.length > 1 }.toSet(); val y = b.split(' ').filter { it.length > 1 }.toSet()
        if (x.isEmpty() || y.isEmpty()) return false
        return x.intersect(y).size * 2.0 / (x.size + y.size) >= 0.8
    }

    companion object {
        private val RTL = setOf(Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC)
        private val NUMBER = Regex("""^[\s\-\u2013\u2014|.]*(page|seite|p\.)?\s*([0-9]{1,4}|[ivxlcIVXLC]{1,7})(\s*(of|/|von|sur)\s*[0-9]{1,4})?[\s\-\u2013\u2014|.]*$""", RegexOption.IGNORE_CASE)
        private val NOTE = Regex("""^([0-9]{1,3}|[*\u2020\u2021\u00A7]{1,3})(?=[\s.)\u00A0A-Z\u201C"(])""")
        private val BULLET = Regex("""^([\u2022\u25CF\u25AA\u2751\u25A1\u2713\u25E6\u2023\u25A0\u25BA\u2013\u2014\u00B7\-*](?=\s)|\(?[0-9]{1,3}[.)](?=\s)|\(?[a-z][.)](?=\s)|\([ivx]{1,5}\)|\[[0-9A-Za-z+*]{1,8}\](?=\s))""")
        private val CAPTION = Regex("""^(fig(ure|\.)?|table|tab\.|chart|plate|map|box|abb(ildung|\.)?|tabelle|tableau|figura|tabla|\u56F3|\u8868)\s*[0-9IVX]+""", RegexOption.IGNORE_CASE)
        private val FIGURE = Regex("""^(fig(ure|\.)?|chart|plate|map|abb(ildung|\.)?|figura|\u56F3)\s*[0-9IVX]+([.:)\s\u2013\u2014-]|$)""", RegexOption.IGNORE_CASE)
        private val HEADWORD = Regex("""^(chapter|part|book|appendix|act|canto|kapitel|teil|chapitre|partie|cap\u00EDtulo|parte|capitolo)\s+([0-9]+|[ivxlc]+|[a-z]+)\.?:?$|^(one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|thirteen|fourteen|fifteen|sixteen|seventeen|eighteen|nineteen|(twenty|thirty|forty|fifty)([- ](one|two|three|four|five|six|seven|eight|nine))?)$|^\u7B2C.{1,6}[\u7AE0\u56DE\u90E8\u8A71\u7DE8].{0,24}$|^(prologue|epilogue|preface|foreword|introduction|afterword|acknowledge?ments|contents|bibliography|references|index|glossary|vorwort|inhalt|literatur|pr\u00E9face|avant-propos|abstract|conclusion|notes)$""", RegexOption.IGNORE_CASE)
        /** A heading that is only a label for the name under it: "Chapter 3", "Part Two", "3", "IV". */
        /** The parts every book names the same way: never below a chapter. */
        private val MATTER = Regex("^(" + HEADWORD.pattern.substringAfterLast("|^(").substringBefore(")$") + ")$", RegexOption.IGNORE_CASE)
        private val ROMAN_ONLY = Regex("^[0-9]{1,3}\\.?$|^[IVXLC]{1,7}\\.?$")
        private val LABEL = Regex(HEADWORD.pattern.substringBefore("|^\\u7B2C") + "|" + ROMAN_ONLY.pattern, RegexOption.IGNORE_CASE)
        private val CHAPTER = Regex("^([0-9]{1,3}\\.?\\s|[IVXLC]{1,7}\\.?\\s|(chapter|kapitel|chapitre|cap\\u00EDtulo|capitolo)\\s)", RegexOption.IGNORE_CASE)
        private val SECTION = Regex("^([0-9]{1,2}(?:\\.[0-9]{1,2}){1,4})\\.?\\s+\\p{Lu}")
        /** A printed contents' line: dots that lead to a page's number. */
        private val DOTS = Regex("(?:[.\\u2026\\u00B7] ?){4,}\\s*([0-9]{1,4}|[ivxlc]{1,7})$")
        /** What follows "Figure 3" in a caption, and not in a sentence that begins with those words: its name. */
        private val NAMED = Regex("^(\\.[0-9]+)*[.:)]?\\s+[\\p{Lu}\\u2018\\u201C\"(0-9]|^(\\.[0-9]+)*[.:]?\\s*$")
        private val NUMBERED = Regex("^[0-9IVX]{1,4}[.)]?\\s+\\p{L}")
        private val NOTES = Regex("^(end ?notes?|notes?( and references| on sources| to the text)?|anmerkungen|endnoten|notas|note)$")
        /** Signs drawn as tall as what they hold. */
        private const val TALL = "\u230A\u230B\u2308\u2309()[]{}|\u2016\u221A\u27E8\u27E9"
        /** Signs that never stand between two letters of a word. */
        private const val STRANGE = "\u00AB\u00BB\"\u00A4\u00A6\u00A7\u00B6\u00AE\u00A9\u00B1\u00AC<>~^#%\$\u2020\u2021"
        private val COUNT = Regex("^[0-9]{1,4}(?=\\s|$)")
        /** A note's number in the text: raised by itself, not a figure within an exponent. */
        private val RAISED = Regex("(?<!</sup>)<sup>([0-9]{1,3}|[*\u2020\u2021\u00A7]+)</sup>(?!<sup>)")
        private val START = Regex("^[0-9]{1,3}(?=[.)\\s])")
        private val SPACED = Regex("^\\p{Lu}( \\p{Lu}){2,}$")
        private val ENTRY = Regex("^(?=.{4,120}$)[^.!?;:()0-9][^.!?;:()]*?,( [0-9]{1,4}([\\u2013-][0-9]{1,4})?,?)+$")
        private val PAGE = Regex("^(page\\s+)?([0-9]{1,4}|[ivxlc]{1,7})$", RegexOption.IGNORE_CASE)
        private val RULE = Regex("""^[\s*\u2217\u2022\u00B7~#\u2014_\-]{1,12}$""")
        private val LEADER = Regex("""^(.*?)(?:\t|[\s.\u00B7\u2026_]{3,})\s*(?:page\s+)?([0-9]{1,4}|[ivxlc]{1,7})$""")
        private val ROMAN = mapOf('i' to 1, 'v' to 5, 'x' to 10, 'l' to 50, 'c' to 100, 'd' to 500, 'm' to 1000)
        private val ROMANS = listOf(1000 to "m", 900 to "cm", 500 to "d", 400 to "cd", 100 to "c", 90 to "xc", 50 to "l", 40 to "xl", 10 to "x", 9 to "ix", 5 to "v", 4 to "iv", 1 to "i")
        private val NOT_A_NAME = Regex("(?i)\\b(edition|press|university|volume|publish\\w*|books?|novel|stories|ltd|inc)\\b")
        private val PARTICLES = setOf("de", "van", "von", "der", "den", "da", "di", "du", "la", "le", "and", "&", "y", "e", "et", "und")
        private val WORD = Regex("""\p{L}+(-\p{L}+)*""")
        private fun ENDED(t: String): Boolean { val s = t.trimEnd().trimEnd { it.isDigit() || it in "*\u2020\u2021" }.ifEmpty { t.trimEnd() }; return s.isNotEmpty() && s.last() in ".!?:\u2026\u201D\"\u2019)\u00BB\u3002\u300D\uFF01\uFF1F" }
        private fun CJK(c: Char) = c in '\u3000'..'\u30FF' || c in '\u3400'..'\u9FFF' || c in '\uF900'..'\uFAFF' || c in '\uFF00'..'\uFFEF'
        private val ACCENTS = mapOf('\u0338' to '\u0338', '\u00B4' to '\u0301', '`' to '\u0300', '\u02CB' to '\u0300', '\u00A8' to '\u0308', '\u02C6' to '\u0302', '^' to '\u0302', '\u02DC' to '\u0303', '\u02C7' to '\u030C', '\u02D8' to '\u0306', '\u02DA' to '\u030A', '\u00B8' to '\u0327', '\u02DD' to '\u030B', '\u02DB' to '\u0328', '\u02D9' to '\u0307', '\u00AF' to '\u0304')
        private val CODES = mapOf('\u000B' to "ff", '\u000C' to "fi", '\u000D' to "fl", '\u000E' to "ffi", '\u000F' to "ffl", '\u0010' to "\u201C", '\u0011' to "\u201D", '\u0012' to "\u201E", '\u0013' to "\u00AB", '\u0014' to "\u00BB",
            '\u0015' to "\u2013", '\u0016' to "\u2014", '\u0019' to "\u0131", '\u001B' to "ff", '\u001C' to "fi", '\u001D' to "fl", '\u001E' to "ffi", '\u001F' to "ffl", '\u0088' to "\u2022", '\u009F' to "\u00A7",
            '\uF0B7' to "\u2022", '\uF0A7' to "\u25AA", '\uF0A8' to "\u25AA", '\uF0D8' to "\u2022", '\uF076' to "\u2022", '\uF06E' to "\u25AA", '\uF075' to "\u2022", '\uF071' to "\u2751", '\uF06F' to "\u25A1", '\uF0FC' to "\u2713",
            '\uF02D' to "\u2212", '\uF02B' to "+", '\uF03D' to "=", '\uF061' to "\u03B1", '\uF062' to "\u03B2", '\uF06D' to "\u03BC", '\uF044' to "\u0394", '\uF0B0' to "\u00B0", '\uF0B1' to "\u00B1", '\uF0B4' to "\u00D7", '\uF0A3' to "\u2264", '\uF0B3' to "\u2265", '\uF0AE' to "\u2192", '\uF0DE' to "\u21D2")
        private fun Glyph.with(t: String) = Glyph(t, x, y, w, size, bold, italic, mono, space, math)
        private val LIGATURES = mapOf('\uFB00' to "ff", '\uFB01' to "fi", '\uFB02' to "fl", '\uFB03' to "ffi", '\uFB04' to "ffl", '\uFB05' to "st", '\uFB06' to "st")
        private fun plain(s: String): String = if (s.none { it in LIGATURES || it < ' ' }) s else s.map { LIGATURES[it] ?: if (it < ' ') "" else it.toString() }.joinToString("")

        /** For the tests: the pages that did not come out whole. */
        internal var LOST: ((List<Int>) -> Unit)? = null

        /** Writes [pdf] into [w]. [name]: what to call it when it doesn't say (the file's name). */
        fun write(pdf: PdfSource, name: String, w: EpubWriter): Result = PdfBook(pdf, w, name).make()
    }
}
