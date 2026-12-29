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

    private class Span(val text: String, val bold: Boolean, val italic: Boolean, val mono: Boolean, val sup: Boolean)
    private class Line(val page: Int, var x: Float, val right: Float, val y: Float, val size: Float, val spans: List<Span>, val gaps: Int, /** What its wide gaps part it into: each from where to where. */ val cells: List<Pair<Float, Float>> = emptyList()) {
        val text = spans.joinToString("") { it.text }
        val chars = text.count { !it.isWhitespace() }
        val bold = spans.filter { it.bold }.sumOf { it.text.length } > text.length * 0.8
        val italic = spans.filter { it.italic }.sumOf { it.text.length } > text.length * 0.8
        val mono = spans.filter { it.mono }.sumOf { it.text.length } > text.length * 0.8
        /** The column it stands in: left and right edges, found with its neighbours. */
        var left = x; var edge = right; var column = 0
        /** Its column is a list set with hanging indents (a bibliography, an index): what is set in goes on, what stands at the margin begins anew. */
        var hang = false
        /** In such a list: where the lines that go on begin. */
        var deep = 0f
    }

    /** Letters in a row, broken where a gap is too wide to be a space. */
    private class Piece(val glyphs: List<Glyph>, val y: Float, val size: Float) {
        val x = glyphs.first().x; val right = glyphs.maxOf { it.x + it.w }
    }

    /** The drop caps of the page last read by [pieces]: from x to x, from y to y. */
    private val caps = ArrayList<FloatArray>()

    private fun pieces(p: PdfPage): List<List<Piece>> {
        // the same letter printed twice a hair apart is a way to look bold: one is enough
        val seen = HashMap<String, MutableList<Glyph>>()
        val gs = ArrayList<Glyph>(p.glyphs.size)
        for (g in p.glyphs) {
            // (a sign of no width, put after a hyphen to say the line may break there, is no letter and no space)
            if (g.text.isEmpty() || g.text.all { it in "\u200B\u200C\u200D\u2060\uFEFF" } || g.size < 1f || g.y < -5 || g.y > p.height + 5 || g.x < -5 || g.x > p.width + 5) continue
            val same = seen.getOrPut(g.text) { ArrayList() }
            if (g.text.isNotBlank() && same.any { abs(it.x - g.x) < g.size * 0.12f && abs(it.y - g.y) < g.size * 0.12f }) continue
            same += g; gs += g
        }
        // A LARGE FIRST LETTER SET INTO THE LINES BESIDE IT (a drop cap) is its paragraph's first letter and no more:
        // it joins the first of those lines at their size, and they begin where it does
        caps.clear()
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
        // rows: the tall letters first, then raised or lowered small ones join the row they touch
        val rows = ArrayList<MutableList<Glyph>>(); val ys = ArrayList<Float>(); val sizes = ArrayList<Float>()
        val (solid, blank) = gs.partition { it.text.isNotBlank() }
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
            if (best < 0) { rows += mutableListOf(g); ys += g.y; sizes += g.size } else { rows[best] += g; if (g.size > sizes[best]) { sizes[best] = g.size; ys[best] = g.y } }
        }
        for ((g, b) in stands) rows[rowOf.getValue(b)] += g
        val order = rows.indices.sortedByDescending { sizes[it] * 1000 + rows[it].size.coerceAtMost(999) }
        val gone = HashSet<Int>()
        for (i in order) {
            if (i in gone) continue
            for (j in rows.indices) {
                if (j == i || j in gone || sizes[j] > sizes[i] * 0.85f) continue
                val up = ys[i] - ys[j]
                if (up < -sizes[i] * 0.35f || up > sizes[i] * 0.75f) continue
                // it must touch this row's letters: a note's number after a word, not a small line of its own
                val a = rows[j].minOf { it.x }; val b = rows[j].maxOf { it.x + it.w }
                if (rows[j].size <= 24 && b - a < sizes[i] * 12 && rows[i].any { a - (it.x + it.w) in -sizes[i] * 0.5f..sizes[i] * 0.6f || it.x - b in -sizes[i] * 0.3f..sizes[i] * 0.6f }) { rows[i] += rows[j]; gone += j }
            }
        }
        for (g in blank) rows.indices.firstOrNull { it !in gone && abs(ys[it] - g.y) < 1f }?.let { rows[it] += g }
        return rows.indices.filter { it !in gone }.sortedBy { ys[it] }.map { i ->
            val row = rows[i].sortedBy { it.x }
            val out = ArrayList<Piece>(); var cur = ArrayList<Glyph>(); var end = 0f
            for (g in row) {
                if (g.text.isBlank()) { if (cur.isNotEmpty()) cur += g; continue }
                if (cur.isNotEmpty() && g.x - end > sizes[i] * 1.1f) { out += Piece(cur, ys[i], sizes[i]); cur = ArrayList() }
                cur += g; end = max(if (cur.size == 1) -1e9f else end, g.x + g.w)
            }
            if (cur.isNotEmpty()) out += Piece(cur, ys[i], sizes[i])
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
        val x = starts.groupingBy { it.roundToInt() }.eachCount().filter { it.value >= 4 }.keys.minOrNull() ?: return null
        val at = x - 2.5f
        val right = rows.count { r -> r.any { it.x >= at && it.x < x + 40 } }; val cross = rows.count { r -> r.any { it.x < at - 2 && it.right > at + 2 } }
        return if (right >= rows.size * 0.6f && cross <= rows.size * 0.05f) at else null
    }
    private var twos = arrayOfNulls<Float>(0)

    private var columnCount = 0

    /** Rows in the order they are read, as lines of one column each. */
    private fun ordered(page: Int, rows: List<List<Piece>>, from: Float, to: Float, deep: Int = 0): List<Line> {
        val g = (if (deep < 3) gutter(rows, from, to) else null) ?: if (deep == 0) twos.getOrNull(page) else null
        if (g == null) { val c = ++columnCount; return rows.map { line(page, it).also { l -> l.column = c } } }
        val out = ArrayList<Line>()
        var band = ArrayList<List<Piece>>()
        fun shut() {
            if (band.isEmpty()) return
            // (two columns' lines at nearly one height were read as one row: each half has its own height and size again)
            fun half(r: List<Piece>, left: Boolean): List<Piece>? {
                val h = r.filter { ((it.x + it.right) / 2 < g) == left }; if (h.isEmpty() || h.size == r.size) return h.ifEmpty { null }
                val gs = h.flatMap { it.glyphs }.filter { it.text.isNotBlank() }; if (gs.isEmpty()) return h
                val size = gs.groupingBy { it.size }.eachCount().filter { it.value * 3 >= gs.size }.keys.maxOrNull() ?: gs.maxOf { it.size }
                val y = gs.filter { it.size == size }.map { it.y }.sorted().let { it[it.size / 2] }
                return h.map { Piece(it.glyphs, y, size) }
            }
            val l = band.mapNotNull { half(it, true) }; val r = band.mapNotNull { half(it, false) }
            if (l.isNotEmpty()) out += ordered(page, l, from, g, deep + 1); if (r.isNotEmpty()) out += ordered(page, r, g, to, deep + 1)
            band = ArrayList()
        }
        for (r in rows) if (r.any { it.x < g - 4 && it.right > g + 4 }) { shut(); val c = ++columnCount; out += line(page, r).also { it.column = c } } else band += r
        shut()
        // lines that cross the columns and follow each other are one column of their own
        for (i in 1 until out.size) if (out[i].x < g && out[i].right > g && out[i - 1].x < g && out[i - 1].right > g) out[i].column = out[i - 1].column
        return out
    }

    private fun line(page: Int, row: List<Piece>): Line {
        val size = row.maxOf { it.size }; val y = row.maxByOrNull { it.glyphs.size }!!.y
        val spans = ArrayList<Span>(); val sb = StringBuilder(); var last: Glyph? = null; var wide = 0; var least = Float.MAX_VALUE; var most = 0f
        val solid = row.flatMap { it.glyphs }
        // a line that runs from right to left
        val rtl = solid.count { g -> g.text.any { Character.getDirectionality(it) in RTL } } > solid.count { it.text.isNotBlank() } / 2
        fun style(g: Glyph) = listOf(g.bold, g.italic, g.mono, g.size < size * 0.82f && g.y < y - size * 0.12f)
        fun shut() { val l = last; if (l != null && sb.isNotEmpty()) { val (b, i, m, s) = style(l); spans += Span(sb.toString(), b, i, m, s) }; sb.setLength(0) }
        var space = false; var tab = false; var blank = false
        val cells = ArrayList<Pair<Float, Float>>(); var from = Float.NaN; var to = 0f
        val letters = if (rtl) reverse(solid) else accents(solid)
        // letters set apart from each other (spaced capitals): only a gap much wider than the usual one parts two words
        val apart = letters.filter { it.text.isNotBlank() }.zipWithNext { a, b -> b.x - (a.x + a.w) }.let { g -> if (!rtl && g.size >= 3 && g.count { it > size * 0.04f } >= g.size * 0.7f) g.sorted()[g.size / 2] * 1.8f else null }
        for (g in letters) {
            if (g.text.isBlank()) { blank = true; continue }
            val l = last
            if (l != null) {
                val gap = if (rtl) l.x - (g.x + g.w) else g.x - (l.x + l.w)
                val need = apart ?: if (g.space > g.size * 0.1f && g.space < g.size * 0.7f) g.space * 0.5f else g.size * 0.16f
                // (a space that takes no room, after a hyphen where the line may break, parts nothing)
                if (blank && gap > size * 0.05f) space = true
                if (gap > size * 1.6f) { wide++; space = true; tab = true }
                if (gap > need && !(CJK(l.text.last()) && CJK(g.text.first()) && gap < g.size * 0.6f)) space = true
                if (space && gap > 0) { least = min(least, gap); most = max(most, gap) }
                if (space && gap < -g.size * 0.05f && gap > -g.size) space = gap > -g.size * 0.25f
            }
            if (l != null && (style(l) != style(g) || tab && space)) { shut(); if (space) { spans += Span(if (tab) "\t" else " ", false, false, false, false); space = false } }
            if (space && (sb.isNotEmpty() || spans.isNotEmpty()) && !(sb.isEmpty() && spans.last().text.last().isWhitespace())) sb.append(' ')
            if (tab && !from.isNaN()) { cells += from to to; from = Float.NaN }
            space = false; tab = false; blank = false
            if (from.isNaN()) { from = g.x; to = g.x + g.w } else { from = min(from, g.x); to = max(to, g.x + g.w) }
            sb.append(plain(g.text)); last = g
        }
        shut()
        if (!from.isNaN()) cells += from to to
        return Line(page, row.first().x, row.maxOf { it.right }, y, size, spans,
            // a line stretched to the column's edge has wide gaps everywhere; a table's row only between its cells
            if (least > most * 0.55f && cells.size >= 5 && solid.count { it.text.isNotBlank() } > 12) 0 else wide, cells)
    }

    /** An accent drawn as a sign of its own over its letter (old TeX files) goes back onto the letter. */
    private fun accents(gs: List<Glyph>): List<Glyph> {
        if (gs.none { it.text.length == 1 && it.text[0] in ACCENTS }) return gs
        val out = ArrayList(gs)
        var i = 0
        while (i < out.size) {
            val a = out[i]; val sign = a.text.singleOrNull()?.let { ACCENTS[it] }
            if (sign != null) {
                fun over(g: Glyph?) = g != null && g.text.length == 1 && g.text[0].isLetter() && a.x + a.w / 2 > g.x - g.size * 0.05f && a.x + a.w / 2 < g.x + g.w + g.size * 0.05f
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

    private class Pic(val page: Int, val x: Float, val y: Float, val w: Float, val h: Float, /** A page that could not be read: no paragraph goes on past it, for its middle is not known. */ val wall: Boolean = false, val bytes: () -> ByteArray?)
    /** A column that may be a list set with hanging indents: its lines, where the ones that go on begin, and whether it is one for sure. */
    private class Column(val lines: List<Line>, val deep: Float, val sure: Boolean)
    private class Page(val w: Float, val h: Float, var lines: List<Line>, var pics: List<Pic>) { val lists = ArrayList<Column>() }

    private val pages = ArrayList<Page>()
    private var body = 10f
    private val words = HashMap<String, Int>()

    private fun key(l: Line) = Fold.key(l.text).replace(Regex("\\d+"), "#").replace(Regex("\\b[ivxlc]+\\b"), "#")

    /** Heads, feet and page numbers: the same words, or only a number, at the same height of pages near each other. */
    private fun undress() {
        class At(val line: Line, val key: String)
        val edges = pages.map { p ->
            val s = p.lines.sortedBy { it.y }
            (s.take(3).filter { it.y < p.h * 0.17f } to s.takeLast(3).filter { it.y > p.h * 0.83f }).let { (a, b) -> a.map { At(it, key(it)) } + b.map { At(it, key(it)) } }
        }
        val drop = HashSet<Line>()
        for (i in pages.indices) for (a in edges[i]) {
            val near = (maxOf(0, i - 6)..minOf(pages.size - 1, i + 6)).filter { it != i }
            val like = near.count { j -> edges[j].any { b -> b.key == a.key && abs(b.line.y - a.line.y) < 4f } }
            val number = NUMBER.matches(a.line.text.trim())
            if (a.line.size > body * 1.15f) continue                // a chapter's own number, set large
            if (like >= 2 || like >= 1 && (number || a.line.size < body * 0.95f) || number && a.line.text.length < 7 && pages.size > 1 && a.line === pages[i].lines.maxByOrNull { it.y }) drop += a.line
        }
        // a head that changes with every section is known by its place: the page's first line, at the height where the pages beside it have their heads (and so a foot)
        val found = drop.toSet()
        for (i in pages.indices) for (a in listOfNotNull(pages[i].lines.minByOrNull { it.y }, pages[i].lines.maxByOrNull { it.y })) {
            if (a in drop || a.size > body * 1.15f || edges[i].none { it.line === a }) continue
            val like = (maxOf(0, i - 4)..minOf(pages.size - 1, i + 4)).count { j -> j != i && edges[j].any { b -> b.line in found && abs(b.line.y - a.y) < 2.5f && abs(b.line.size - a.size) < 0.6f } }
            if (like >= 2) drop += a
        }
        numbers(edges.map { e -> e.map { it.line } })
        // and the line that carries the page's own number at its end or its start ("xii List of Figures") is its head or foot
        for (i in pages.indices) { val n = printed.getOrNull(i) ?: continue
            for (a in listOfNotNull(pages[i].lines.minByOrNull { it.y }, pages[i].lines.maxByOrNull { it.y })) {
                val t = a.text.trim(); if (a in drop || a.size > body * 1.15f || t.length > 90 || edges[i].none { it.line === a }) continue
                val ws = t.split(Regex("\\s+")); if (ws.first().equals(n, true) || ws.last().equals(n, true)) drop += a
            } }
        for (p in pages) p.lines = p.lines.filter { it !in drop }
    }

    /** The number printed on each page, where its head or foot says one that agrees with the pages beside it; null where none stands. */
    private var printed = arrayOfNulls<String>(0)

    private fun numbers(edges: List<List<Line>>) {
        // what each head and foot offer: a kind (0 figures, 1 small roman, 2 capital roman) and the number
        val offer = edges.map { ls -> ls.flatMap { l -> val t = l.text.trim().split(Regex("\\s+")); listOfNotNull(t.firstOrNull(), t.lastOrNull()).distinct().mapNotNull(::number) } }
        val got = arrayOfNulls<Pair<Int, Int>>(pages.size)
        for (i in pages.indices) got[i] = offer[i].firstOrNull { (k, v) -> intArrayOf(-3, -2, -1, 1, 2, 3).any { d -> offer.getOrNull(i + d)?.any { it.first == k && it.second == v + d } == true } }
        if (got.count { it != null } < 3) return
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

    /** Each line learns its column's edges. */
    private fun edges(p: Page) {
        for (c in p.lines.groupBy { it.column }.values) {
            val lefts = c.filter { it.size > body * 0.8f }.ifEmpty { c }
            // the commonest left edge, and a right edge nearly every full line reaches
            val left = lefts.groupBy { (it.x / 2).roundToInt() }.maxWithOrNull(compareBy({ it.value.size }, { -it.key }))!!.value.minOf { it.x }
            val low = if (lefts.count { it.x < left - 3 } >= max(2, lefts.size / 4)) lefts.minOf { it.x } else left
            val right = lefts.map { it.right }.sorted().let { it[((it.size - 1) * 0.9f).toInt()] }
            for (l in c) { l.left = low; l.edge = max(right, low + 40) }
            // A LIST SET WITH HANGING INDENTS (a bibliography, an index, a list of figures): its lines that go on are set in
            // under a line that was full, and its last lines are short. Prose with first lines set in is the other way
            // round; and where full lines at the margin follow each other, the column is ordinary text with a list in it.
            // (the footnotes under the text are set that way on every page: they say nothing of the text over them)
            var list = 0; var prose = 0; var level = 0
            val text = noteStart(p, c, false)?.let { f -> c.subList(0, c.indexOf(f)) } ?: c
            for ((a, b) in text.zipWithNext()) {
                if (b.y <= a.y || b.y - a.y > a.size * 2.2f) continue
                val full = a.gaps == 0 && (a.right + need(b) > a.edge - 1.5f || a.text.trimEnd().last() in ",;\u2013-")
                if (b.x > a.x + body * 0.5f) { if (full) list++ else prose++ }
                else if (b.x < a.x - body * 0.5f) { if (full) prose++ else list++ }
                else if (full && a.x < low + 1.5f) level++
            }
            val deep = text.groupBy { (it.x / 2).roundToInt() }.filter { it.value.size >= 2 }.maxOfOrNull { it.key }?.times(2f) ?: low
            if (deep > low + body * 0.5f && list > prose && list >= 2) p.lists += Column(c, deep, list >= 4 && list >= prose * 2 && list > level)
        }
    }

    /** The room a line's first word takes: a line before it is full when this would not have fitted on it. */
    private fun need(l: Line): Float { val t = l.text.trim(); return t.substringBefore(' ').substringBefore('\t').length * (l.right - l.x) / t.length.coerceAtLeast(1) + l.size * 0.22f }

    private sealed interface Item { val page: Int }
    private class Text(override val page: Int, val lines: ArrayList<Line>, val kind: Kind, var level: Int = 0, /** A heading's own number ("4.2.1"). */ val number: String? = null) : Item {
        /** Printed pages that begin inside it: (line index, page). */
        val breaks = ArrayList<Pair<Int, Int>>()
        val plain get() = lines.joinToString(" ") { it.text.trim() }
        var id: String? = null
        var html: String? = null
    }
    private class Image(override val page: Int, val pic: Pic) : Item
    private class Grid(override val page: Int, val html: String) : Item

    /** A line of a table: parted by wide gaps, and no line of a list. */
    // (in a column of hanging indents, a list of books or an index, two parts with a gap are an entry and its page; three are a table's row there too)
    private fun row(l: Line) = l.gaps >= 1 && l.cells.size >= 2 && (!l.hang || l.cells.size >= 3) && !BULLET.containsMatchIn(l.text.trim())

    /** A page's tables: the first line of each with what is made of it, and every line they take. */
    private fun tables(pi: Int, p: Page): Pair<Map<Line, Item>, Set<Line>> {
        val first = HashMap<Line, Item>(); val taken = HashSet<Line>()
        for (c in p.lines.groupBy { it.column }.values) {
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

    /** Rows of cells as a table; as that part of the page's picture where its cells do not keep to columns; null where it is no table. */
    private fun grid(pi: Int, block: List<Line>): Item? {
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
        if (cuts.size == 1 && rows.all { PAGE.matches(it[1].toString().replace(Regex("<[^>]+>"), "").trim()) }) return null
        if (across > 0) {
            val l = block.first(); val x = (l.left - 4).coerceAtLeast(0f); val top = l.y - l.size * 1.1f; val h = block.last().y + l.size * 0.45f - top
            val b = runCatching { pdf.part(pi, x, top, l.edge - l.left + 8, h, 1400) }.getOrNull() ?: return null
            return Image(pi, Pic(pi, x, top, l.edge - l.left + 8, h) { b })
        }
        val head = block.first().bold
        return Grid(pi, rows.withIndex().joinToString("", "<table>", "</table>") { (r, cells) -> cells.joinToString("", "<tr>", "</tr>") { c -> if (r == 0 && head) "<th>${c.toString().replace("<b>", "").replace("</b>", "")}</th>" else "<td>$c</td>" } })
    }
    private enum class Kind { PARA, HEAD, ITEM, CODE, CENTER, ROW, NOTE, CAPTION, QUOTE }

    private fun centred(l: Line): Boolean {
        val w = l.edge - l.left
        val a = l.x - l.left; val b = l.edge - l.right
        // a block set in on both sides has its lines one under the other: that is a quotation
        val ls = pages[l.page].lines; val i = ls.indexOf(l)
        if (listOf(i - 1, i + 1).any { j -> ls.getOrNull(j)?.let { o -> o.column == l.column && abs(o.y - l.y) < l.size * 2 && abs(o.x - l.x) < 2 && a > 3 && l.right - l.x > w * 0.4f } == true }) return false
        return a > w * 0.06f && abs(a - b) < max(6f, w * 0.05f)
    }

    private fun headLike(l: Line): Boolean {
        val t = l.text.trim()
        if (t.isEmpty() || t.length > 160 || t.none { it.isLetterOrDigit() } || l.mono || CAPTION.containsMatchIn(t)) return false
        if (l.size >= body * 1.17f) return true
        if (l.size < body * 0.95f) return false
        val short = l.right < l.edge - (l.edge - l.left) * 0.12f || centred(l)
        if (!short || t.endsWith(',') || t.endsWith(';') || t.endsWith('-')) return false
        return (l.bold && !t.endsWith('.')) || HEADWORD.matches(t) && t.length < 60
    }

    private fun items(): List<Item> {
        val out = ArrayList<Item>()
        val leads = pages.flatMap { p -> p.lines.zipWithNext().filter { (a, b) -> a.column == b.column && abs(a.size - b.size) < 0.6f && abs(a.size - body) < 1f }.map { (a, b) -> ((b.y - a.y) * 2).roundToInt() } }.filter { it in 8..120 }
        val lead = leads.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key?.div(2f) ?: (body * 1.25f)
        var cur: Text? = null
        /** The paragraph that went on under a table or a figure at a page's head: its further lines are its own too. */
        var through: Text? = null
        for ((pi, p) in pages.withIndex()) {
            var prev: Line? = null
            val todo = ArrayList<Any>()
            // pictures come in where they stand: before the first line of their column below them
            val pics = p.pics.sortedBy { it.y }.toMutableList()
            for (l in p.lines) {
                val it = pics.iterator()
                while (it.hasNext()) { val c = it.next(); if (c.y + c.h * 0.5f < l.y && c.x < l.edge && c.x + c.w > l.left) { todo += c; it.remove() } }
                todo += l
            }
            todo.addAll(pics)
            val openNote = (out.lastOrNull { it is Text && it.kind == Kind.NOTE } as? Text)?.takeIf { it.page == pi - 1 && it.plain.trimEnd().last() !in ".!?\u201D\")" }
            val tails = p.lines.groupBy { it.column }.mapNotNull { (c, ls) -> noteStart(p, ls, openNote != null)?.let { c to it } }.toMap()
            val inNotes = HashSet<Int>()
            val (tables, inTable) = tables(pi, p)
            for (t in todo) {
                if (t is Pic) { out += Image(pi, t); prev = null; if (t.wall) { cur = null; through = null }; continue }
                val l = t as Line
                tables[l]?.let { out += it; prev = null }
                if (l in inTable) continue
                val text = l.text.trim()
                if (text.isEmpty()) continue
                if (tails[l.column] === l) inNotes += l.column
                if (l.column in inNotes) {
                    val last = out.lastOrNull { it is Text && it.kind == Kind.NOTE } as? Text
                    if (NOTE.containsMatchIn(text) || last == null || last.page != pi && last !== openNote) out += Text(pi, arrayListOf(l), Kind.NOTE) else last.lines += l
                    continue
                }
                val indent = l.x - l.left
                val gap = prev?.takeIf { it.column == l.column }?.let { l.y - it.y }
                // "4.2.1 The Archaeology of…" with room above it is a heading by its number, whatever its type
                val number = SECTION.find(text)?.groupValues?.get(1)?.takeIf { !l.hang && (gap == null || gap > lead * 1.25f) && !text.endsWith('.') && text.length < 160 && l.size >= body * 0.95f && l.gaps == 0 }
                val head = number != null || headLike(l)
                val kind = when {
                    head -> Kind.HEAD
                    l.mono -> Kind.CODE
                    l.gaps >= 1 && !BULLET.containsMatchIn(text) || DOTS.containsMatchIn(text) -> Kind.ROW
                    BULLET.containsMatchIn(text) -> Kind.ITEM
                    CAPTION.find(text)?.let { m -> text.substring(m.range.last + 1).let { it.isBlank() || NAMED.containsMatchIn(it) } } == true && (gap == null || gap > lead * 1.2f || out.lastOrNull() is Image || l.size < body * 0.95f) -> Kind.CAPTION
                    centred(l) -> Kind.CENTER
                    else -> Kind.PARA
                }
                // a paragraph cut by the page's edge goes on under what floats at the next page's head: a figure, a table, their captions and sources
                // a caption's second line is the caption's, whatever is open above
                val caption = cur?.takeIf { it.kind == Kind.CAPTION && kind != Kind.ROW && kind != Kind.HEAD && out.lastOrNull() === it }?.lines?.last()?.let { b ->
                    gap != null && gap > 0 && gap < l.size * 1.6f && abs(b.size - l.size) < 0.3f && b.italic == l.italic && b.bold == l.bold && b.text.trimEnd().last() !in ".!?" } == true
                val open = if (caption) null else (out.lastOrNull { !floats(it, pi) } as? Text)?.takeIf { it !== cur && it.kind == Kind.PARA && it.page < pi && kind == Kind.PARA && l.size >= body * 0.93f && abs(it.lines.last().size - l.size) < 0.6f }
                val c = open ?: cur
                val before = c?.lines?.last()
                val side = if (c?.kind == Kind.QUOTE) max(c.lines.maxOf { it.right }, if (abs(l.x - before!!.x) < 2) l.right else 0f) else before?.edge ?: 0f
                // a line is full when the next line's first word would not have fitted on it
                val full = before != null && before.right + need(l) > side - 1.5f
                val ended = before != null && before.text.trimEnd().lastOrNull().let { it != null && it in ".!?:\u201D\"\u2019)\u3002\u300D\uFF01\uFF1F" }
                val lower = text.first().isLowerCase()
                val join = (if (open != null) null else gap).let { gap -> c != null && before != null && (c === open || c === through || out.lastOrNull { it !is Image && it !is Grid && !(it is Text && it.kind == Kind.NOTE) } === c) && when {
                    c.kind == Kind.HEAD -> (kind == Kind.HEAD || full) && number == null && gap != null && gap > 0 && gap < l.size * 1.75f && abs(before.size - l.size) < 0.6f && before.bold == l.bold && before.italic == l.italic &&
                        c.lines.size < 5 && !LABEL.matches(c.plain)
                    kind == Kind.HEAD -> false
                    caption -> true
                    // a list set with hanging indents: its lines that go on are the ones set in furthest, everything else begins the next
                    l.hang -> l.x > l.deep - 2.5f && (gap == null || gap < max(lead * 1.45f, l.size * 1.7f)) && abs(before.size - l.size) < 0.6f
                    // an index's entry ("frost, 3, 12") and a letter in bold over the entries are whole in their one line
                    c.lines.size == 1 && (ENTRY.matches(c.plain.trim()) && text.first().isLetter() || before.bold && !l.bold) -> false
                    c.kind == Kind.CODE -> kind == Kind.CODE && (gap == null || gap < lead * 2.2f)
                    kind == Kind.CODE || kind == Kind.ITEM || kind == Kind.ROW || c.kind == Kind.ROW -> false
                    kind == Kind.CAPTION -> false
                    abs(before.size - l.size) > body * 0.12f && !(lower && full) -> false
                    // over the page's or the column's edge
                    (c.kind == Kind.QUOTE || c.kind == Kind.ITEM) && (gap == null || gap < 0) -> (full || lower && !ended) && (kind == Kind.PARA || kind == Kind.CENTER) &&
                        indent >= c.lines.first().let { it.x - it.left } - 1.5f && indent > body * 0.5f
                    gap == null || gap < 0 -> c.kind != Kind.CENTER && kind != Kind.CENTER && (lower || before.text.trimEnd().endsWith('-') || full && !ended) && indent < body * 2.5f || full && indent < body * 0.6f && c.kind == Kind.PARA && kind == Kind.PARA
                    gap > max(lead * 1.45f, l.size * 1.7f) -> false
                    c.kind == Kind.CENTER -> kind == Kind.CENTER && false
                    c.kind == Kind.ITEM -> l.x >= c.lines.first().x - 1f && (full || lower || l.x > c.lines.first().x + body * 0.4f)
                    kind == Kind.CENTER -> full && lower
                    c.kind == Kind.QUOTE -> (full || lower && !ended) && abs(l.x - before.x) < body
                    // the first line set in
                    indent > body * 0.7f && before.x - before.left < body * 0.5f -> lower && full && indent < body * 0.9f
                    // the first line set out (a bibliography): a line back at the margin starts the next
                    c.lines.size >= 2 && c.lines[0].x < c.lines[1].x - body * 0.7f && l.x < c.lines[1].x - body * 0.7f -> false
                    !full -> lower && !ended
                    else -> true
                } }
                if (join) { if (c!!.lines.last().page != pi) c.breaks += c.lines.size to pi; c.lines += l; cur = c; if (open != null) through = c }
                else { cur = Text(pi, arrayListOf(l), if (kind == Kind.PARA && quoted(l, p)) Kind.QUOTE else kind, number = number); out += cur; through = null }
                prev = l
            }
        }
        return out
    }

    /** What stands at a page's head without being its text: pictures, tables, captions, and small print on this page (a source under a figure). */
    private fun floats(it: Item, page: Int) = it is Image && !it.pic.wall || it is Grid || it is Text && (it.kind == Kind.NOTE || it.kind == Kind.CAPTION || it.page == page && it.lines.first().size < body * 0.93f)

    /** Set in on both sides: a quotation. */
    private fun quoted(l: Line, p: Page): Boolean {
        val i = p.lines.indexOf(l); val n = p.lines.getOrNull(i + 1) ?: return false
        return n.column == l.column && l.x - l.left > body * 1.3f && abs(n.x - l.x) < 2f && l.right < l.edge - body && n.right < l.edge - body && abs(n.right - l.right) < body * 4
    }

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
        return first?.takeIf { f -> (i > 0 || p.lines.any { it.y < f.y && it.size >= body * 0.93f }) }
    }

    // ── words ───────────────────────────────────────────────────────────────

    private fun mark(s: Span, t: String): String {
        var h = esc(t)
        if (s.mono) h = "<code>$h</code>"; if (s.bold) h = "<b>$h</b>"; if (s.italic) h = "<i>$h</i>"; if (s.sup) h = "<sup>$h</sup>"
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
                    if (cut) { val last = spans.indexOfLast { it.text.isNotBlank() }; spans = spans.take(last) + spans[last].let { Span(it.text.trimEnd().dropLast(1), it.bold, it.italic, it.mono, it.sup) } }
                    else { val last = spans.indexOfLast { it.text.isNotBlank() }; spans = spans.take(last) + spans[last].let { Span(it.text.trimEnd(), it.bold, it.italic, it.mono, it.sup) } }
                }
            }
            for (s in spans) sb.append(mark(if (plainBold) Span(s.text, false, s.italic, s.mono, s.sup) else s, s.text))
            sb.append(glue)
        }
        return sb.toString().replace("</b><b>", "").replace("</i><i>", "").replace("</b> <b>", " ").replace("</i> <i>", " ").replace(Regex(" *\t[ \t]*"), "\t").replace(Regex(" {2,}"), " ").trim()
    }

    private fun trimStart(s: List<Span>): List<Span> { val i = s.indexOfFirst { it.text.isNotBlank() }; return if (i < 0) s else listOf(Span(s[i].text.trimStart(), s[i].bold, s[i].italic, s[i].mono, s[i].sup)) + s.drop(i + 1) }

    // ── putting it together ─────────────────────────────────────────────────

    private fun make(): Result {
        val n = pdf.pageCount
        if (n == 0) throw BookException("This PDF has no pages.")
        var letters = 0; var scans = 0
        val sizes = HashMap<Int, Int>(); val drawn = HashMap<String, Int>()
        val raws = ArrayList<List<PdfImage>>()
        // a page that cannot be read is shown as it looks: never an empty one, never left out in silence
        val unread = HashSet<Int>()
        val read = (0 until n).map { i -> runCatching { pdf.page(i) }.getOrElse { unread += i; val (w, h) = runCatching { pdf.size(i) }.getOrDefault(612f to 792f); PdfPage(w, h, emptyList(), turned = true) } }
        // letters that stand another way than the page is shown (a table printed sideways) are not set anew: the page's picture stands in the text
        val capsOf = ArrayList<List<FloatArray>>()
        val rowsOf = read.map { p -> (if (p.turned) emptyList() else pieces(p)).also { capsOf += if (p.turned) emptyList() else caps.toList() } }
        val alone = rowsOf.map(::second)
        // measured from where the page's lines begin: left and right pages have other margins
        val margin = rowsOf.map { r -> r.minOfOrNull { it.first().x } ?: 0f }
        twos = Array(n) { i -> alone[i]?.takeIf { x -> listOf(i - 1, i + 1).any { j -> alone.getOrNull(j)?.let { abs((it - margin[j]) - (x - margin[i])) < 10f } == true } } }
        for (i in 0 until n) {
            val p = read[i]
            val rows = rowsOf[i]
            val lines = ordered(i, rows, 0f, p.width)
            for (c in capsOf[i]) for (l in lines) if (l.y > c[2] + 1f && l.y < c[3] && l.x > c[0] && l.x < c[1]) l.x = c[0]
            for (l in lines) { letters += l.chars; sizes.merge((l.size * 2).roundToInt(), l.chars, Int::plus) }
            if (p.images.any { it.w * it.h > p.width * p.height * 0.75f }) scans++
            for (k in p.images.map { it.key }.distinct()) drawn.merge(k, 1, Int::plus)
            raws += if (i in unread || p.turned && p.glyphs.count { it.text.isNotBlank() } > 20) listOf(PdfImage(0f, 0f, p.width, p.height, "page $i") { pdf.picture(i, 1400) }) else together(i, p.images)
            pages += Page(p.width, p.height, lines, emptyList())
        }
        about()
        w.file("img/cover.jpg", cover() ?: ByteArray(0)).let { if (w.has(it)) w.cover = it }
        if (letters < n * 25) { scan(); return Result.SCAN }
        body = (sizes.maxByOrNull { it.value }?.key ?: 20) / 2f
        // pictures: never the page itself (a scan with its words laid over it), never what stands on every page
        val whole = scans > n / 2
        for ((i, p) in pages.withIndex()) p.pics = raws[i].filter { im -> im.key == "page $i" || !(whole && im.w * im.h > p.w * p.h * 0.6f) && (drawn[im.key] ?: 0) <= max(3, n / 8) }
            .map { im ->
                if (i in unread) return@map Pic(i, im.x, im.y, im.w, im.h, true, im.bytes)
                // words set over a picture belong to it: the two are taken from the page as it looks
                val on = if (im.w * im.h > p.w * p.h * 0.6f) emptyList() else p.lines.filter { l -> l.y > im.y + 2 && l.y - l.size * 0.3f < im.y + im.h - 2 && (l.x + l.right) / 2 in im.x..im.x + im.w && l.x > im.x - 6 && l.right < im.x + im.w + 6 }
                if (on.isEmpty()) Pic(i, im.x, im.y, im.w, im.h, false, im.bytes)
                else { p.lines = p.lines - on.toSet(); Pic(i, im.x, im.y, im.w, im.h) { pdf.part(i, im.x, im.y, im.w, im.h, 1400) ?: im.bytes() } }
            }
        undress()
        for (p in pages) edges(p)
        // a list runs over pages: a column that looks like one, between pages that surely hold one, is one too
        val sure = pages.map { p -> p.lists.any { it.sure } }
        for ((i, p) in pages.withIndex()) for (c in p.lists) {
            if (!c.sure && !((sure.getOrElse(i - 1) { false } || sure.getOrElse(i - 2) { false }) && (i + 2 >= pages.size || sure[i + 1] || sure[i + 2]))) continue
            for (l in c.lines) { l.hang = true; l.deep = c.deep }
        }
        for (p in pages) for (l in p.lines) for (x in WORD.findAll(l.text)) words.merge(x.value.lowercase(), 1, Int::plus)
        for ((i, p) in pages.withIndex()) p.pics += figures(i, p)
        // a first page that is only the title is the cover, and the cover is shown
        val front = pages[0].lines.sumOf { it.chars } < 350 && n > 3
        val all = items().let { l -> if (front) l.filter { it.page > 0 } else l }
        build(all, front)
        return Result.BOOK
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
            .ifEmpty { listOfNotNull(writer()) }
        w.language = pdf.language
    }

    /** The largest words of the first pages: what a title page says loudest. */
    private fun bigWords(): String? {
        val p = titlePage() ?: return null
        val top = p.lines.filter { it.chars >= 2 }.maxOfOrNull { it.size } ?: return null
        val others = p.lines.filter { it.size < top * 0.85f }
        if (others.isEmpty() && p.lines.size > 6) return null
        return p.lines.filter { it.size > top * 0.92f }.sortedBy { it.y }.take(4).joinToString(" ") { it.text.trim() }.replace(Regex("\\s+"), " ").trim().takeIf { it.length in 3..200 && it.any { c -> c.isLetter() } }
    }

    /** Among the first pages, the one with few words and the largest of them: the title page. */
    private fun titlePage(): Page? = pages.take(8).filter { p -> p.lines.sumOf { it.chars } in 9..349 && p.lines.any { it.chars >= 2 } }
        .maxByOrNull { p -> p.lines.filter { it.chars >= 2 }.maxOf { it.size } }

    /** The first line under the title, when it reads as a person's name. */
    private fun writer(): String? {
        val p = titlePage() ?: return null
        val top = p.lines.filter { it.chars >= 2 }.maxOf { it.size }
        val under = p.lines.filter { it.size > top * 0.92f }.maxOf { it.y }
        val t = p.lines.filter { it.y > under && it.chars >= 2 }.minByOrNull { it.y }?.text?.trim()?.replace(Regex("\\s+"), " ") ?: return null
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

    /** A drawn figure (lines, not a picture): the empty place over its caption, taken from the page as it looks. */
    private fun figures(i: Int, p: Page): List<Pic> {
        val out = ArrayList<Pic>()
        for ((k, l) in p.lines.withIndex()) {
            if (!FIGURE.containsMatchIn(l.text.trim())) continue
            val above = p.lines.take(k).lastOrNull { it.column == l.column && it.y < l.y && it.chars > 25 && it.right - it.x > (l.edge - l.left) * 0.5f && it.gaps == 0 && it.size >= min(body * 0.93f, l.size) }
            val top = (above?.y ?: (p.h * 0.06f)) + body * 0.5f; val bottom = l.y - l.size * 1.1f
            if (bottom - top < 60) continue
            // a picture stands there already: it is the figure, unless words are set around it (a chart's scale and legend),
            // and then the figure is that place of the page as it looks, the picture and its words together
            val inside = p.pics.filter { it.y < bottom && it.y + it.h > top && it.w > 60 }
            val words = p.lines.count { it !== l && it.column == l.column && it.y > top && it.y < bottom }
            if (inside.isNotEmpty() && words < 2) continue
            val x = min(l.left - 4, inside.minOfOrNull { it.x } ?: Float.MAX_VALUE).coerceAtLeast(0f)
            val wide = (max(l.edge + 4, inside.maxOfOrNull { it.x + it.w } ?: 0f) - x).coerceAtMost(p.w - x)
            p.pics = p.pics - inside.toSet()
            val b = runCatching { pdf.part(i, x, top, wide, bottom - top, 1400) }.getOrNull() ?: continue
            // the words inside the drawing are in the picture now
            p.lines = p.lines.filter { it === l || !(it.column == l.column && it.y > top && it.y < bottom) }
            out += Pic(i, x, top, wide, bottom - top) { b }
            break                                  // one to a page: the lines have moved
        }
        return out
    }

    private class Chap(val title: String?, val items: ArrayList<Item> = ArrayList())

    private fun build(all: List<Item>, front: Boolean) {
        val texts = all.filterIsInstance<Text>()
        // how loud each kind of heading is: larger first, then bold
        val heads = texts.filter { it.kind == Kind.HEAD }
        fun loud(t: Text) = (t.lines.maxOf { it.size } * 2).roundToInt() * 2 + (if (t.lines.all { it.bold }) 1 else 0)
        val steps = heads.map { loud(it) }.distinct().sortedDescending()
        // sizes a hair apart are one kind of heading
        val rank = HashMap<Int, Int>(); var r = 0; var lastStep = -100
        for (s in steps) { if (lastStep - s > 2 || lastStep == -100) r++; rank[s] = r; lastStep = s }
        for (h in heads) h.level = rank.getValue(loud(h)).coerceIn(1, 5)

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
                val hit = here.firstOrNull { (all[it] as Text).let { t -> t.kind == Kind.HEAD && fits(t) } } ?: here.firstOrNull { fits(all[it] as Text) }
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
                if (t == null || t.kind != Kind.HEAD) { i++; continue }
                // "Chapter 3" or a bare "3" and, under it, "The Whale": one entry, as loud as the louder of them; a line in italics under a chapter's name is its second half
                var title = t.plain.trim(); var j = i + 1; var level = t.level
                var named = !LABEL.matches(title); var halves = false; var slanted = t.lines.all { it.italic }
                while (t.number == null && j < all.size && j < i + 4) {
                    val u = all[j] as? Text ?: break
                    if (u.kind != Kind.HEAD || u.page != t.page || u.number != null) break
                    if (!named) { title = if (title.any { it.isLetter() } && !ROMAN_ONLY.matches(title)) title.trimEnd('.', ':') + ": " + u.plain.trim() else title.trimEnd('.') + " " + u.plain.trim(); named = true; if (ROMAN_ONLY.matches(t.plain.trim()) || u.level < level) level = u.level; slanted = u.lines.all { it.italic } }
                    else if (!halves && !slanted && u.lines.all { it.italic }) { title += ": " + u.plain.trim(); halves = true }
                    else break
                    j++
                }
                for (k in i until j) (all[k] as Text).level = if (k == j - 1 && halves) (level + 1).coerceAtMost(6) else level
                cuts += Cut(i, title, level - 1, t); i = j
            }
            // the title page's big words are the book's name, not a chapter
            val name = Fold.key(w.title)
            if (name.isNotEmpty()) cuts.filter { all[it.at].page < 8 && similar(Fold.key(it.title), name) }.let { if (it.size < cuts.size) cuts.removeAll(it.toSet()) }
            // a numbered section lies as deep under its chapter as its number has points
            var chapter = cuts.filter { it.item?.number == null }.minOfOrNull { it.depth } ?: 0
            for (c in cuts) {
                val n = c.item?.number
                if (n == null) { if (CHAPTER.containsMatchIn(c.title)) chapter = c.depth else if (MATTER.matches(c.title) && c.depth > chapter) { c.depth = chapter; c.item?.level = chapter + 1 } }
                else { c.depth = chapter + n.count { it == '.' }; c.item.level = (c.depth + 1).coerceIn(1, 6) }
            }
        }
        // the level chapters are cut at: the highest that is there at least twice
        val counts = cuts.groupingBy { it.depth }.eachCount()
        val level = counts.keys.sorted().firstOrNull { (counts[it] ?: 0) >= 2 } ?: counts.keys.minOrNull() ?: 0
        val floor = cuts.minOfOrNull { it.depth } ?: 0
        val chapterAt = cuts.filter { it.depth <= level }.map { it.at }.toSortedSet()
        // nothing to cut by: pages in twenties, so a chapter is never the whole book
        val byPages = chapterAt.size < 2 && pages.size > 40
        if (byPages) { var next = 0; for ((i, it) in all.withIndex()) if (it.page >= next) { chapterAt += i; next = (it.page / 20 + 1) * 20 } }
        val chaps = ArrayList<Chap>()
        for ((i, it) in all.withIndex()) { if (i in chapterAt || chaps.isEmpty()) chaps += Chap(null); chaps.last().items += it }

        val path = HashMap<Item, String>()
        chaps.forEachIndexed { k, c -> c.items.forEach { path[it] = "part${k + 1}.xhtml" } }
        for ((k, c) in cuts.withIndex()) if (c.page == null) (all[c.at] as? Text)?.let { if (it.id == null) it.id = "c$k" }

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
            fun linked(t: Text, h: String) = if (noteKey.isEmpty()) h else Regex("<sup>([0-9]{1,3}|[*\u2020\u2021\u00A7]+)</sup>").replace(h) { m ->
                val pgs = t.lines.map { it.page }.distinct()
                val id = pgs.firstNotNullOfOrNull { noteKey[it to m.groupValues[1]] }
                if (id == null) m.value else """<a ${if (used.add(id)) "id=\"b$id\" " else ""}href="#$id">${m.value}</a>"""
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
                val head = it.level > 0 && it.lines.size <= 5 && (it.kind == Kind.HEAD || it.id != null && it.plain.length < 160)
                val h = linked(it, html(it, plainBold = head))
                when {
                    head -> sb.append("<h${it.level}$id>$h</h${it.level}>")
                    it.kind == Kind.HEAD -> sb.append("<p$id><b>$h</b></p>")
                    it.kind == Kind.CODE -> sb.append("<pre$id>").append(it.lines.joinToString("\n") { l -> " ".repeat(((l.x - l.left) / (l.size * 0.6f)).roundToInt().coerceIn(0, 40)) + esc(l.text) }).append("</pre>")
                    it.kind == Kind.ITEM -> { val m = BULLET.find(it.plain.trim())!!; val sign = m.groupValues[1]; val t = dropStart(h, sign)
                        val num = sign.trimEnd('.', ')').toIntOrNull()
                        sb.append(if (num != null) "<ol$id start=\"$num\"><li>$t</li></ol>" else if (sign.length == 1 && !sign[0].isLetterOrDigit()) "<ul$id><li>$t</li></ul>" else "<p$id>$h</p>") }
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

    /** A line of the printed contents: its dots go, and it leads to the chapter it names. */
    private fun contentsLine(t: Text, h: String, cuts: List<Pair<String, Int>>, all: List<Item>, path: Map<Item, String>): String {
        val m = LEADER.find(t.plain.trim()) ?: return h
        val name = m.groupValues[1].trim(); val k = Fold.key(name)
        val hit = cuts.firstOrNull { (n, at) -> all[at].page > t.page && Fold.key(n).let { it == k || similar(it, k) } }?.second?.let { all[it] } as? Text
        return if (hit == null) esc(name) + "   " + m.groupValues[2] else """<a href="${path[hit]}#${hit.id}">${esc(name)}</a>   ${m.groupValues[2]}"""
    }

    private fun dropStart(h: String, sign: String): String {
        if (sign.isEmpty()) return h
        val s = esc(sign); val i = h.indexOf(s)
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
        private val BULLET = Regex("""^([\u2022\u25CF\u25AA\u25E6\u2023\u25A0\u25BA\u2013\u2014\u00B7\-*](?=\s)|\(?[0-9]{1,3}[.)](?=\s)|\(?[a-z][.)](?=\s))""")
        private val CAPTION = Regex("""^(fig(ure|\.)?|table|tab\.|chart|plate|map|box|abb(ildung|\.)?|tabelle|tableau|figura|tabla|\u56F3|\u8868)\s*[0-9IVX]+""", RegexOption.IGNORE_CASE)
        private val FIGURE = Regex("""^(fig(ure|\.)?|chart|plate|map|abb(ildung|\.)?|figura|\u56F3)\s*[0-9IVX]+([.:)\s\u2013\u2014-]|$)""", RegexOption.IGNORE_CASE)
        private val HEADWORD = Regex("""^(chapter|part|book|appendix|act|canto|kapitel|teil|chapitre|partie|cap\u00EDtulo|parte|capitolo)\s+([0-9]+|[ivxlc]+|[a-z]+)\.?:?$|^\u7B2C.{1,6}[\u7AE0\u56DE\u90E8\u8A71\u7DE8].{0,24}$|^(prologue|epilogue|preface|foreword|introduction|afterword|acknowledge?ments|contents|bibliography|references|index|glossary|vorwort|inhalt|literatur|pr\u00E9face|avant-propos|abstract|conclusion|notes)$""", RegexOption.IGNORE_CASE)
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
        private val ENTRY = Regex("^(?=.{4,50}$)[^.!?;:()0-9][^.!?;:()]*?,( [0-9]{1,4}([\\u2013-][0-9]{1,4})?,?)+$")
        private val PAGE = Regex("^(page\\s+)?([0-9]{1,4}|[ivxlc]{1,7})$", RegexOption.IGNORE_CASE)
        private val RULE = Regex("""^[\s*\u2217\u2022\u00B7~#\u2014_\-]{1,12}$""")
        private val LEADER = Regex("""^(.*?)(?:\t|[\s.\u00B7\u2026_]{3,})\s*(?:page\s+)?([0-9]{1,4}|[ivxlc]{1,7})$""")
        private val ROMAN = mapOf('i' to 1, 'v' to 5, 'x' to 10, 'l' to 50, 'c' to 100, 'd' to 500, 'm' to 1000)
        private val ROMANS = listOf(1000 to "m", 900 to "cm", 500 to "d", 400 to "cd", 100 to "c", 90 to "xc", 50 to "l", 40 to "xl", 10 to "x", 9 to "ix", 5 to "v", 4 to "iv", 1 to "i")
        private val NOT_A_NAME = Regex("(?i)\\b(edition|press|university|volume|publish\\w*|books?|novel|stories|ltd|inc)\\b")
        private val PARTICLES = setOf("de", "van", "von", "der", "den", "da", "di", "du", "la", "le", "and", "&", "y", "e", "et", "und")
        private val WORD = Regex("""\p{L}+(-\p{L}+)*""")
        private fun CJK(c: Char) = c in '\u3000'..'\u30FF' || c in '\u3400'..'\u9FFF' || c in '\uF900'..'\uFAFF' || c in '\uFF00'..'\uFFEF'
        private val ACCENTS = mapOf('\u00B4' to '\u0301', '`' to '\u0300', '\u02CB' to '\u0300', '\u00A8' to '\u0308', '\u02C6' to '\u0302', '^' to '\u0302', '\u02DC' to '\u0303', '\u02C7' to '\u030C', '\u02D8' to '\u0306', '\u02DA' to '\u030A', '\u00B8' to '\u0327', '\u02DD' to '\u030B', '\u02DB' to '\u0328', '\u02D9' to '\u0307', '\u00AF' to '\u0304')
        private val LIGATURES = mapOf('\uFB00' to "ff", '\uFB01' to "fi", '\uFB02' to "fl", '\uFB03' to "ffi", '\uFB04' to "ffl", '\uFB05' to "st", '\uFB06' to "st")
        private fun plain(s: String): String = if (s.none { it in LIGATURES || it < ' ' }) s else s.map { LIGATURES[it] ?: if (it < ' ') "" else it.toString() }.joinToString("")

        /** Writes [pdf] into [w]. [name]: what to call it when it doesn't say (the file's name). */
        fun write(pdf: PdfSource, name: String, w: EpubWriter): Result = PdfBook(pdf, w, name).make()
    }
}
