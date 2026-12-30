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
class PdfBook private constructor(private val pdf: PdfSource, private val w: EpubWriter, private val name: String, private val given: List<PdfPage>, /** The pages whose reading failed ([onPage]). */ private val failed: MutableSet<Int>) {
    enum class Result { BOOK, SCAN }

    /**
     * A PAGE WHOSE READING FAILS IS SHOWN AS IT LOOKS, and the rest of the book goes on. Every step that asks something of one
     * page asks it in here; where it fails the page is noted, and the book is laid out again with that page's picture ([write]).
     */
    private fun <T> onPage(page: Int, read: () -> T): T? = try { TRIED?.invoke(page); read() } catch (e: OutOfMemoryError) { throw e } catch (e: Throwable) { failed += page; null }

    // ── lines ───────────────────────────────────────────────────────────────

    private class Span(val text: String, val bold: Boolean, val italic: Boolean, val mono: Boolean, val sup: Boolean, val sub: Boolean = false, /** Where it leads on the web. */ val web: String? = null) {
        fun with(t: String) = Span(t, bold, italic, mono, sup, sub, web)
    }
    private class Line(val page: Int, var x: Float, val right: Float, val y: Float, var size: Float, val spans: List<Span>, val gaps: Int, /** What its wide gaps part it into: each from where to where. */ val cells: List<Pair<Float, Float>> = emptyList(), val area: PdfAreas.Area? = null) {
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
        /** Its column is an index: entries that end with their pages. */
        var entry = false
        /** Whether the next line goes on with it, where that is known by more than the two lines' looks. */
        var goes: Boolean? = null
        /** How wide a typewriter's letters are in it. */
        var pitch = 0f
        /** In such a list: where the lines that go on begin. */
        var deep = 0f
        /** Its letters, kept where it may be a table's row. */
        var row: List<Piece> = emptyList()
    }

    /** Letters in a row, broken where a gap is too wide to be a space. */
    private class Piece(val glyphs: List<Glyph>, val y: Float, val size: Float, /** Not letters: a part of the page that stands apart ([PdfAreas]), at its place among the rows. */ val area: PdfAreas.Area? = null, /** An upright rule parts it from the letters before it: a table's cell. */ val cell: Boolean = false) {
        /** (A frame stands a little out to the left of the text it is in line with.) */
        val starts get() = if (area == null) x else x + min(12f, (right - x) * 0.1f)
        val x = area?.x ?: glyphs.first().x; val right = area?.r ?: glyphs.maxOf { it.x + it.w }
    }

    /** What leads out to the web on each page. */
    private var webs: List<List<PdfLink>> = emptyList()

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
        // (a hyphen for a line's end only, the next letter standing in its room, is not printed and no letter)
        gs.removeAll(gs.filter { h -> h.text == "\u00AD" && gs.any { it !== h && it.text.isNotBlank() && abs(it.y - h.y) < 0.5f && it.x - h.x in -h.size * 0.02f..h.w * 0.6f } }.toSet())
        // a letter without a meaning that stands by itself before a line is the sign of an item
        for ((i, g) in gs.withIndex()) if (g.text == "\uFFFD") { val row = gs.filter { it !== g && it.text.isNotBlank() && abs(it.y - g.y) < g.size * 0.4f }; val next = row.filter { it.x > g.x }.minByOrNull { it.x } ?: continue
            if (next.text != "\uFFFD" && next.x - g.x - g.w in g.size * 0.25f..g.size * 3f && row.none { it.x < g.x && it.x > g.x - g.size * 3 }) gs[i] = g.with("\u2022") }
        // a small mark drawn before a line, with nothing before it, is the sign of an item
        for (s in p.ink) { if (s.w !in 1.5f..7f || abs(s.w - s.h) > max(0.7f, s.w * 0.35f)) continue; val mid = s.y + s.h / 2
            val next = gs.filter { it.text.isNotBlank() && it.y > mid && it.y - mid in it.size * 0.15f..it.size * 0.55f && it.x > s.x + s.w && it.x - s.x < it.size * 2.6f && s.h < it.size * 0.65f }.minByOrNull { it.x } ?: continue
            if (gs.none { it.text.isNotBlank() && abs(it.y - next.y) < next.size * 0.4f && it.x < s.x + s.w && it.x > s.x - next.size * 3 }) gs += Glyph("\u2022", s.x, next.y, s.w, next.size, false, false, false, next.space) }
        // a short stroke at the letters' foot that fills the room between two of them is an underscore (TeX draws it)
        for (s in p.ink) { if (!s.plain || s.h > 1.5f || s.w !in 1.5f..9f) continue
            fun near(g: Glyph, gap: Float) = g.text.isNotBlank() && s.w in g.size * 0.2f..g.size * 0.7f && s.y - g.y in -g.size * 0.1f..g.size * 0.3f && abs(gap) < g.size * 0.15f
            val a = gs.firstOrNull { near(it, s.x - it.x - it.w) } ?: continue; if (gs.any { near(it, it.x - s.x - s.w) }) gs.add(gs.indexOf(a) + 1, Glyph("_", s.x, a.y, s.w, a.size, a.bold, a.italic, a.mono, a.space)) }
        // (the room between tinted words and their tint's edge is theirs: it is no gap in the line)
        val room = java.util.IdentityHashMap<Glyph, Float>()
        for ((s, on) in PdfAreas.tinted(p.ink, gs)) { val a = on.minBy { it.x }; val z = on.maxBy { it.x + it.w }; val beside = gs.filter { it.text.isNotBlank() && abs(it.y - a.y) < a.size * 0.4f }
            fun wider(g: Glyph?, by: Float) { if (g != null && by in 0f..g.size) room.merge(g, by, Float::plus) }
            wider(beside.filter { it.x + it.w / 2 < s.x }.maxByOrNull { it.x }, a.x - s.x); if (beside.any { it.x + it.w / 2 > s.x + s.w }) wider(z, s.x + s.w - z.x - z.w) }
        if (room.isNotEmpty()) gs.replaceAll { g -> room[g]?.let { g.placed(g.x, g.w + it) } ?: g }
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
            // (an opening quotation mark, or another letter, as large before it)
            var next = g; var at = first - w
            while (true) { val k = gs.indices.firstOrNull { k -> val o = gs[k]; o.size == g.size && o.text.isNotBlank() && abs(o.y - g.y) < 1f && abs(o.x + o.w - next.x) < g.size * 0.25f && o.x < next.x } ?: break
                val o = gs[k]; val ow = o.w * top.size / g.size; at -= ow; gs[k] = Glyph(o.text, at, top.y, ow, top.size, top.bold, top.italic, top.mono, top.space); caps.last()[0] = o.x; next = o }
        }
        return gs
    }

    /**
     * WHAT IS WRITTEN OVER LETTERS BELONGS TO THEM and is no line of its own: an accent, the hat or bar of a mean (both drawn
     * as signs by themselves), a stroke drawn over a letter, a root's stroke over all that the root is taken of.
     */
    private fun over(gs: List<Glyph>): List<Glyph> {
        val out = ArrayList<Glyph?>(gs)
        fun put(i: Int, t: String) { val g = out[i]!!; out[i] = Glyph(java.text.Normalizer.normalize(t, java.text.Normalizer.Form.NFC), g.x, g.y, g.w, g.size, g.bold, g.italic, g.mono, g.space, g.math) }
        for ((i, a) in gs.withIndex()) {
            val sign = a.text.singleOrNull()?.let { ACCENTS[it] } ?: continue; val mid = a.x + a.w / 2; if (a.mono) continue
            val j = out.indices.filter { k -> val g = out[k]; g != null && k != i && g.text.isNotEmpty() && (g.text[0].isLetter() || sign == '\u0338' && g.text.isNotBlank()) && abs(g.y - a.y) < max(g.size, a.size) * 0.75f && g.y > a.y - a.size * 0.3f && mid > g.x - g.size * 0.05f && mid < g.x + g.w + g.size * 0.05f }
                .minByOrNull { abs(out[it]!!.y - a.y) } ?: continue
            put(j, (when (val t = out[j]!!.text) { "\u0131" -> "i"; "\u0237" -> "j"; else -> t }) + sign); out[i] = null
        }
        for ((y, from, to) in bars.map { Triple(it[0], it[1], it[2]) }) {
            fun held(k: Int, low: Float, high: Float) = out[k]?.let { it.text.isNotBlank() && it.x + it.w / 2 in from - 0.5f..to + 0.5f && it.y - y in it.size * low..it.size * high } == true
            val root = gs.indices.firstOrNull { gs[it].text == "\u221A" && abs(gs[it].x + gs[it].w - from) < gs[it].size * 0.2f && gs[it].y - y in gs[it].size * 0.3f..gs[it].size * 2f }
            val mine = out.indices.filter { held(it, 0.5f, if (root != null) 1.4f else 0.95f) }.ifEmpty { null } ?: continue
            if (root != null) { if (mine.size > 1) { put(mine.first(), "(" + out[mine.first()]!!.text); put(mine.last(), out[mine.last()]!!.text + ")") } } else if (mine.any { out[it]!!.math } && out.indices.none { held(it, -0.45f, 0.1f) } && mine.minOf { out[it]!!.x } < from + 3 && mine.maxOf { out[it]!!.let { g -> g.x + g.w } } > to - 3)
                for (k in mine) put(k, out[k]!!.text + "\u0305")
        }
        return out.filterNotNull()
    }

    /**
     * A FRACTION WITHIN A LINE, small letters over a short stroke and small letters under it, is written with a slash: p/q.
     * The stroke stands a little over the foot of the letters beside it: theirs is the line. What is raised in it stays raised.
     */
    private fun fractions(gs: List<Glyph>): List<Glyph> {
        if (bars.isEmpty()) return gs
        var out: List<Glyph> = gs; val usual = gs.map { it.size }.filter { it > 0 }.sorted().let { if (it.isEmpty()) return gs else it[it.size / 2] }
        for ((y, from, to) in bars.map { Triple(it[0], it[1], it[2]) }) {
            fun away(g: Glyph) = if (g.x >= to) g.x - to else from - g.x - g.w
            val near = out.filter { it.text.isNotBlank() && abs(it.y - y) < it.size * 1.6f && it.x + it.w > from - 40 && it.x < to + 40 }
            val beside = near.filter { it.y - y in it.size * 0.1f..it.size * 0.45f && away(it) in -it.size * 0.2f..it.size * 2.5f }
            // (by itself, in a table's cell, it is told by its stroke, no longer than its letters, and by their being smaller than the page's)
            val lone = near.filter { it.size < usual * 0.85f && it.x > from - 1.5f && it.x + it.w < to + 1.5f && it.y - y in -it.size * 0.6f..it.size * 1.2f }
            val a = beside.maxOfOrNull { it.size }?.let { large -> beside.filter { it.size > large * 0.95f }.minByOrNull(::away)!! } ?:
                lone.takeIf { l -> l.size in 2..8 && near.none { it !in l && away(it) < 1f && abs(it.y - y) < it.size * 1.3f } && l.maxOf { it.x + it.w } - l.minOf { it.x } > to - from - 2.5f }?.let { l -> Glyph("", to, y + usual * 0.25f, 0f, usual, false, false, false, l[0].space) } ?: continue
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
        val (solid, blank) = fractions(over(gs)).partition { it.text.isNotBlank() }
        val rows = ArrayList<MutableList<Glyph>>(); val ys = FloatArray(solid.size); val sizes = FloatArray(solid.size)
        // a small raised letter belongs to the letter written just before it, whatever else stands at its height (the next column's line)
        val stands = java.util.IdentityHashMap<Glyph, Glyph>(); var before: Glyph? = null; val most = solid.maxOfOrNull { it.size } ?: 0f
        for (g in solid) {
            val b = before; val base = b?.let { stands[it] ?: it }
            if (b != null && base != null && g.size < base.size * 0.85f && g.x - (b.x + b.w) in -base.size * 0.4f..base.size * 0.6f && base.y - g.y in -base.size * 0.35f..base.size * 0.75f && abs(base.y - g.y) > base.size * 0.08f) stands[g] = base
            before = g
        }
        // (one that begins something, a note's own number, belongs to the letter written after it)
        for (i in solid.indices.reversed()) { val g = solid[i]; if (g in stands || g.size >= most * 0.85f || !(g.text[0].isLetterOrDigit() || g.text[0] in "*\u2020\u2021\u00A7\u00B6()[]")) continue
            // (it is short: a word, a line of small letters is none)
            var k = i; while (k > 0 && i - k < 3 && solid[k - 1].let { it.size == g.size && abs(it.y - g.y) < 0.5f && solid[k].x - it.x - it.w in -g.size * 0.2f..g.size * 0.6f }) k--
            if (i - k == 3) continue
            fun over(n: Glyph?): Glyph? { val base = n?.let { stands[it] ?: it } ?: return null
                return base.takeIf { n !== g && it !== g && g.size < it.size * 0.85f && n.x - (g.x + g.w) in -it.size * 0.1f..it.size * 0.9f && it.y - g.y in it.size * 0.08f..it.size * 0.75f } }
            (over(solid.getOrNull(i + 1)) ?: solid.firstNotNullOfOrNull(::over))?.let { stands[g] = it } }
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
            // a dot or stroke raised or lowered between two letters ("paral\u00B7lel") is no line; nor is a letter let down between two others (TeX)
            if (rows[j].size <= 2) { val far = if (rows[j].none { it.text.any { c -> c.isLetterOrDigit() } }) 0.6f else 0.35f
                val g = rows[j][0]
                val i = rows.indices.firstOrNull { it != j && !gone[it] && abs(ys[it] - ys[j]) < sizes[it] * far && rows[it].size > 3 && rows[it].any { a -> g.x - (a.x + a.w) in -a.size * 0.4f..a.size * 0.6f } && rows[it].any { b -> b.x - (g.x + g.w) in -b.size * 0.4f..b.size * 0.6f } }
                if (i != null) { rows[i] += rows[j].map { Glyph(it.text, it.x, ys[i], it.w, it.size, it.bold, it.italic, it.mono, it.space, it.math) }; gone.set(j); continue }
            }
        }
        for (g in blank) rows.indices.firstOrNull { !gone[it] && abs(ys[it] - g.y) < 1f }?.let { rows[it] += g }
        val left = rows.indices.filter { !gone[it] }.sortedBy { ys[it] }
        // where something begins, or ends, in line after line with room beside it: a column's edge, or the text beside labels
        val begin = HashMap<Int, Int>()
        for (i in left) { val on = rows[i].filter { it.text.isNotBlank() && !it.mono }.sortedBy { it.x }; if (on.isEmpty()) continue
            begin.merge(on[0].x.roundToInt(), 1, Int::plus)
            for ((a, b) in on.zipWithNext()) if (b.x - a.x - a.w > sizes[i] * 1.1f) begin.merge(b.x.roundToInt(), 1, Int::plus) }
        // (two columns' edges may stand nearer than that: then both are at one place in line after line)
        // (in a line stretched to its column's edge, and in a scan's, every gap is wide: one of them parts nothing)
        fun usual(i: Int): Float { val gaps = rows[i].filter { it.text.isNotBlank() }.sortedBy { it.x }.zipWithNext { a, b -> b.x - a.x - a.w }.filter { it > sizes[i] * 0.16f }.sorted()
            return if (gaps.size < 4) 0f else gaps[gaps.size / 2].takeIf { it < sizes[i] * 1.1f } ?: 0f }
        val edges = left.flatMap { i -> rows[i].filter { it.text.isNotBlank() && !it.mono }.sortedBy { it.x }.zipWithNext().filter { (a, b) -> b.x - a.x - a.w > sizes[i] * 0.7f }.map { (a, b) -> Triple(a.x + a.w, b.x, ys[i]) } }; val ends = edges.groupingBy { it.first.roundToInt() }.eachCount()
        // (and few lines go across there: in many lines with wide gaps some stand under each other by chance)
        val across = HashMap<Pair<Int, Int>, Boolean>()
        fun gutter(from: Float, to: Float) = edges.filter { abs(it.first - from) < 1f && abs(it.second - to) < 1f }.let { on -> on.size >= 5 && across.getOrPut(from.roundToInt() to to.roundToInt()) { left.count { i -> ys[i] > on.first().third && ys[i] < on.last().third && rows[i].any { it.text.isNotBlank() && it.x + it.w > from + 1.5f && it.x < to - 1.5f } } * 3 <= on.size } }
        fun many(of: Map<Int, Int>, x: Float) = x.roundToInt().let { k -> (-1..1).sumOf { of[k + it] ?: 0 } } >= 4
        return left.map { i ->
            val row = rows[i].sortedBy { it.x }
            val out = ArrayList<Piece>(); var cur = ArrayList<Glyph>(); var end = 0f; var cell = false; var size = 0f
            val by = posts.filter { it[1] < ys[i] - sizes[i] * 0.3f && it[2] > ys[i] - sizes[i] * 0.3f }
            val usual = usual(i)
            for (g in row) {
                if (g.text.isBlank()) { if (cur.isNotEmpty()) cur += g; continue }
                val post = cur.isNotEmpty() && by.any { it[0] > end - 1f && it[0] < g.x + 1f }
                val gap = g.x - end; val wide = gap > (if (size > g.size * 1.2f || g.size > size * 1.2f) min(size, g.size) else sizes[i]) * 1.1f
                if (cur.isNotEmpty() && (post || wide && (gap > usual * 2.5f || many(begin, g.x) || many(ends, end)) || !wide && !g.mono && gap > sizes[i] * 0.35f && (gap > usual * 1.6f && usual > 0f && many(begin, g.x) || gap > max(sizes[i] * 0.7f, usual * 1.1f) && gutter(end, g.x)))) { out += Piece(cur, ys[i], sizes[i], cell = cell); cur = ArrayList(); cell = post }
                cur += g; end = max(if (cur.size == 1) -1e9f else end, g.x + g.w); size = g.size
            }
            if (cur.isNotEmpty()) out += Piece(cur, ys[i], sizes[i], cell = cell)
            out
        }.filter { it.isNotEmpty() }
    }

    private var columnCount = 0

    // ── the order of reading ────────────────────────────────────────────────

    /** An upright strip that a run of rows leaves empty: the rows, where what stands right of it begins, and what the two sides are to each other. */
    private class Strip(val from: Int, val to: Int, val x: Float, val sides: Sides, /** Where its pairs begin. */ val pairs: List<Int> = emptyList())
    private enum class Sides { COLUMNS, PAIRS, ROWS, LABELS, TAGS }

    /**
     * THE ORDER IN WHICH A PAGE IS READ. The tallest strip that rows leave empty between them is looked for first: what
     * stands on its two sides is either
     * - two columns, each read by itself, when their lines stand at heights of their own, or when both are running text; or
     * - two texts that belong together paragraph by paragraph (a translation beside its original), read pair by pair; or
     * - rows, when what stands left has its partner at the same height right: a table, or labels (a list's signs, terms) with
     *   the text that belongs to each. A label and its text are one, and the lines that have no label go on with the one above.
     * What is above and below the strip, and in each side of it, is read the same way.
     */
    private fun ordered(page: Int, rows: List<List<Piece>>, column: Int = ++columnCount, starts: Map<Int, Int> = starts(rows)): List<Line> {
        if (rows.isEmpty()) return emptyList()
        val s = strip(rows, starts) ?: return rows.map { r -> line(page, r).also { it.column = column } }
        val out = ArrayList<Line>(); val band = rows.subList(s.from, s.to + 1)
        out += ordered(page, rows.subList(0, s.from), column, starts)
        fun left(r: List<Piece>) = r.filter { it.starts < s.x - 1.5f }
        fun right(r: List<Piece>) = r.filter { it.starts >= s.x - 1.5f }
        when (s.sides) {
            Sides.ROWS -> for (r in band) out += line(page, r).also { it.column = column }
            Sides.COLUMNS -> { out += ordered(page, side(band.map(::left)), starts = starts); out += ordered(page, side(band.map(::right)), starts = starts) }
            Sides.PAIRS -> for ((f, t) in s.pairs.zipWithNext()) { for (half in listOf<(List<Piece>) -> List<Piece>>(::left, ::right)) { out += ordered(page, side(band.subList(f, t).map(half)), starts = starts); if (t < band.size) out.last().goes = false } }
            Sides.LABELS -> { var i = 0
                while (i < band.size) { var j = i + 1; while (j < band.size && left(band[j]).isEmpty()) j++
                    // (what stands before the first label goes on from the page before)
                    val first = if (left(band[i]).isEmpty()) null else line(page, bulleted(band[i]), true).also { it.column = column }
                    val rest = ordered(page, band.subList(if (first == null) i else i + 1, j), column, starts)
                    // (what stands deeper than the text beside its label, a list or a text within it, is read as anywhere)
                    for (l in listOfNotNull(first) + rest) { if (!l.hang && (l === first || l.x < s.x + l.size)) { l.hang = true; l.deep = s.x }; out += l }
                    i = j; if (i < band.size) out.last().goes = false } }
            // a word at the right edge that says what the lines left of it are stands after the last of them
            Sides.TAGS -> { var tag: List<Piece>? = null
                for ((i, r) in band.withIndex()) { val l = left(r); right(r).ifEmpty { null }?.let { tag = it }
                    val goes = i + 1 < band.size && right(band[i + 1]).isEmpty() && follows(l, left(band[i + 1]), s.x - l[0].size * 1.5f)
                    out += line(page, if (goes || tag == null) l else l + tag!!.map { if (it.area != null) it else Piece(it.glyphs, l[0].y, l[0].size) }, true).also { it.column = column; if (tag != null) it.goes = goes }; if (!goes) tag = null } }
        }
        return out + ordered(page, rows.subList(s.to + 1, rows.size), if (s.sides == Sides.COLUMNS || s.sides == Sides.PAIRS) ++columnCount else column, starts)
    }

    /** A small "o" as a label is the sign of an item, as plain pages write it. */
    private fun bulleted(r: List<Piece>) = if (r.size < 2 || r[0].glyphs.singleOrNull { it.text.isNotBlank() }?.text != "o") r else listOf(Piece(r[0].glyphs.map { it.with(if (it.text == "o") "\u2022" else it.text) }, r[0].y, r[0].size)) + r.drop(1)

    /** One side's rows by themselves: two columns' lines at nearly one height were read as one row, and each has its own height and size again. */
    private fun side(rows: List<List<Piece>>): List<List<Piece>> = rows.filter { it.isNotEmpty() }.map { r -> if (r[0].area != null) return@map r
        val gs = r.flatMap { it.glyphs }.filter { it.text.isNotBlank() }; if (gs.isEmpty()) return@map r
        val size = gs.groupingBy { it.size }.eachCount().filter { it.value * 3 >= gs.size }.keys.maxOrNull() ?: gs.maxOf { it.size }
        val y = gs.filter { it.size == size }.map { it.y }.sorted().let { it[it.size / 2] }
        r.map { Piece(it.glyphs, y, size, cell = it.cell) } }.sortedBy { it[0].y }

    /** The line [b] goes on where [a] ended: [a] is full, for b's first word would not have fitted between it and [edge]. */
    private fun follows(a: List<Piece>, b: List<Piece>, edge: Float): Boolean { if (a.isEmpty() || b.isEmpty() || a[0].area != null || b[0].area != null) return false
        val gs = b[0].glyphs; var w = gs[0].x + gs[0].w
        for (g in gs.drop(1)) { if (g.text.isBlank() || g.x - w > g.size * 0.16f) break; w = g.x + g.w }
        return b[0].y - a[0].y in 1f..a[0].size * 1.7f && a.last().right + (w - gs[0].x) + a[0].size * 0.2f > edge }

    /** Where something begins that has room before it, or begins a line, and in how many rows. */
    private fun starts(rows: List<List<Piece>>) = rows.flatMap { r -> r.filter { it.area == null }.map { (it.x).roundToInt() } }.groupingBy { it }.eachCount()

    /** [at]: where things begin on the whole page (one of them left alone among the last rows is known by the others). */
    private fun strip(rows: List<List<Piece>>, at: Map<Int, Int>): Strip? {
        val found = ArrayList<Strip>(); val tried = HashSet<Int>()
        for (x in rows.flatMap { r -> r.filter { it.area == null }.map { (it.x).roundToInt() } }.distinct().sorted()) {
            if (tried.any { abs(it - x) < 2 } || (-1..1).sumOf { at[x + it] ?: 0 } < 2) continue
            val best = (-1..1).maxByOrNull { at[x + it] ?: 0 }!! + x; if (!tried.add(best)) continue
            // (a picture or a frame in the column stands anywhere across it)
            fun here(p: Piece) = if (p.area == null) abs(p.x - best) < 1.6f else p.x > best - 1.6f
            var i = 0
            while (i < rows.size) {
                fun crossed(r: List<Piece>) = r.any { it.starts < best - 1.6f && it.right > best - 2f }
                if (crossed(rows[i])) { i++; continue }
                var j = i; while (j + 1 < rows.size && !crossed(rows[j + 1])) j++
                val a = (i..j).firstOrNull { k -> rows[k].any(::here) }; val b = (i..j).lastOrNull { k -> rows[k].any(::here) }
                if (a != null && b != null && (a..b).any { k -> rows[k][0].starts < best - 1.6f }) sides(rows, i, a, b, j, best.toFloat())?.let { found += it }
                i = j + 1
            }
        }
        return found.maxWithOrNull(compareBy({ rows[it.to][0].y - rows[it.from][0].y }, { -it.x }))
    }

    /** What stands left and right of [x] in the rows [a] to [b], which nothing crosses from [low] to [high]. */
    private fun sides(rows: List<List<Piece>>, low: Int, a: Int, b: Int, high: Int, x: Float): Strip? {
        class Half(val of: List<List<Piece>>, beside: (List<Piece>) -> Piece) {
            val at = of.indices.filter { of[it].isNotEmpty() }; val n = at.size
            val edge = at.map { of[it].last().right }.sorted().let { it[((it.size - 1) * 0.9f).toInt()] }
            private fun first(r: List<Piece>) = plainOf(r[0]).substringBefore(' ')
            /** The column of it that stands right beside the strip. */
            private val near = at.map { beside(of[it]) }.let { ps -> val x0 = ps.filter { it.area == null }.groupingBy { (it.x / 2).roundToInt() }.eachCount().maxByOrNull { it.value }?.key?.times(2f) ?: 0f
                at.zip(ps).filter { (_, p) -> p.x > x0 - 3 && p.x < x0 + p.size * 4 }.map { (i, p) -> i to listOf(p) } }
            /** Its lines that go on with the one before them (names that begin alike are a list). */
            val goes = if (near.isEmpty()) emptyList() else near.map { it.second[0].right }.sorted().let { it[((it.size - 1) * 0.9f).toInt()] }.let { edge ->
                near.zipWithNext().filter { (a, b) -> a.second[0].glyphs.size >= 12 && follows(a.second, b.second, edge) && first(a.second) != first(b.second) }.map { it.second.first } }
            val single = at.count { of[it].size == 1 } >= n * 0.8f
            /** It is running text. */
            val text = goes.size >= 2 && goes.size * 10 >= near.size * 3
            val wide = edge - at.minOf { of[it][0].x }
            /** Its lines follow each other as a column's do (the numbers beside equations do not). */
            val close = at.zipWithNext().let { ps -> ps.count { (i, j) -> of[i][0].area != null || of[j][0].area != null || of[j][0].y - of[i][0].y < of[i][0].size * 2.6f } * 2 >= ps.size }
            /** It has words. */
            val says = at.count { i -> of[i].any { p -> p.area != null || p.glyphs.any { it.text.any(Char::isLetter) } } } * 6 > n
            /** How many depths its lines begin at. */
            fun depths() = at.filter { of[it][0].glyphs.firstOrNull()?.text?.firstOrNull()?.isLetter() == true }.groupBy { (of[it][0].x / 3).roundToInt() }.count { it.value.size >= 2 }
        }
        val band = rows.subList(a, b + 1)
        val l = Half(band.map { r -> r.filter { it.starts < x - 1.6f } }) { it.last() }; val r = Half(band.map { q -> q.filter { it.starts >= x - 1.6f } }) { it.first() }
        if (l.n == 0 || r.n == 0) return null
        // whose lines have a partner at their own height: asked of the side with fewer lines, where both sides stand
        val few = if (l.n <= r.n) l else r; val other = if (few === l) r else l
        val within = few.at.filter { it in other.at.first()..other.at.last() }
        val pairs = within.count { i -> other.of[i].isNotEmpty() && abs(foot(few.of[i]) - foot(other.of[i])) < 0.15f * few.of[i][0].size }
        val even = within.isNotEmpty() && pairs >= within.size * 0.8f
        // (a column goes on past the last line of the one beside it)
        // (numbers alone, a note's at its left or a sum's at its right, are no column)
        fun columns(): Strip? { if (!l.close || !r.close || !l.says || !r.says) return null; var f = a; var t = b
            fun on(i: Int?, j: Int?) = i != null && j != null && rows[i][0].area == null && rows[j][0].area == null && rows[j][0].y - rows[i][0].y < rows[i][0].size * 2.2f
            fun text(of: IntProgression) = of.firstOrNull { rows[it][0].area == null }
            while (t < high && on(text(t downTo f), t + 1)) t++; while (f > low && on(f - 1, text(f..t))) f--
            return Strip(f, t, x, Sides.COLUMNS) }
        // the last lines of a column beside one that goes on: running text, longer than they are
        var end = b; while (end < high && rows[end + 1][0].let { it.area == null && it.y - rows[end][0].y < it.size * 2.2f }) end++
        val on = Half(rows.subList(a, end + 1).map { q -> q.filter { it.starts < x - 1.6f } }) { it.last() }
        fun ends(few: Half, other: Half) = few.n >= 2 && other.n >= few.n + 2 && few.single && other.single && other.text && few.at.last() - few.at.first() < few.n && few.at.maxOf { few.of[it].last().right - few.of[it][0].x } > other.wide * 0.6f
        if (ends(r, on) || ends(l, r)) columns()?.let { return it }
        // (labels beside text that wraps meet it at most of their heights; two texts at few)
        if (!even && (l.text && r.text || within.isEmpty() || pairs < within.size * 0.6f)) return if (l.n >= 3 && r.n >= 3) columns() else null
        if (l.text && r.text) {
            // two texts whose paragraphs begin together all the way down, the shorter one waiting for the longer, belong together piece by piece
            val ls = l.at.drop(1).filter { it !in l.goes }; val rs = r.at.drop(1).filter { it !in r.goes }; val both = ls.filter { it in rs }
            return if (both.count { l.of[it - 1].isEmpty() || r.of[it - 1].isEmpty() } * 2 >= max(both.size, 1) && both.size * 10 >= max(ls.size, rs.size) * 6) Strip(a, b, x, Sides.PAIRS, listOf(0) + both + (b + 1 - a)) else columns()
        }
        val mono = band.sumOf { q -> q.sumOf { p -> p.glyphs.count { it.mono } } } * 2 > band.sumOf { q -> q.sumOf { it.glyphs.size } }
        val alone = l.at.count { r.of[it].isNotEmpty() } >= l.n * 0.75f
        val signs = l.at.all { i -> l.of[i].size == 1 && l.of[i][0].glyphs.count { it.text.isNotBlank() } <= 4 } &&
            // (a program's lines are counted at its left: those are rows)
            l.at.any { i -> l.of[i][0].glyphs.any { g -> g.text.isNotBlank() && !g.text[0].isDigit() } }
        val goes = r.goes.count { l.of[it].isEmpty() }
        // (a bold name over each side, and none under it: a table's head)
        fun bold(h: Half, i: Int) = h.of[i].flatMap { it.glyphs }.filter { it.text.isNotBlank() }.let { gs -> gs.isNotEmpty() && gs.all { it.bold } }
        val headed = band.size >= 3 && bold(l, 0) && bold(r, 0) && r.at.drop(1).none { bold(r, it) }
        if (!mono && alone && l.single && r.single && l.wide < r.wide * 0.8f && !headed && (goes >= 1 && goes * 2 >= r.n - l.n || signs && r.n >= l.n)) return Strip(a, high.let { b }, x, Sides.LABELS)
        if (!mono && r.at.all { l.of[it].isNotEmpty() } && r.wide < l.wide * 0.4f && l.single && r.single && (l.at.zipWithNext().any { (i, j) -> r.of[i].isNotEmpty() && r.of[j].isEmpty() && follows(l.of[i], l.of[j], x - l.wide * 0.12f) } ||
            b < high && follows(l.of.last(), rows[b + 1], x - rows[b][0].size * 1.5f))) {
            var t = b; while (t < high && follows(rows[t].filter { it.x < x - 1.6f }, rows[t + 1], x - rows[t][0].size * 1.5f)) t++
            return Strip(a, t, x, Sides.TAGS) }
        // two columns of short lines on one grid (an index): each has its own depths, or its lines read as entries
        fun entries(h: Half) = h.at.count { i -> h.of[i].joinToString(" ") { p -> plainOf(p) }.trim().let { PAGED_ENTRY.containsMatchIn(it) || DOTS.containsMatchIn(it) } } * 2 > h.n
        if (l.single && r.single && l.n >= 6 && r.n >= 6 && (l.depths() >= 2 && r.depths() >= 2 || entries(l) && entries(r))) return columns()
        return if (l.n >= 2 && r.n >= 2) Strip(a, b, x, Sides.ROWS) else null
    }

    /** The height its letters stand on. */
    private fun foot(r: List<Piece>): Float { val gs = r.flatMap { it.glyphs }.filter { it.text.isNotBlank() }; val s = gs.maxOfOrNull { it.size } ?: return r[0].y; return gs.filter { it.size > s * 0.95f }.map { it.y }.sorted().let { it[it.size / 2] } }

    /** A piece's words, its spaces guessed at. */
    private fun plainOf(p: Piece) = buildString { var end = Float.NaN; for (g in p.glyphs) { if (g.text.isNotBlank()) { if (g.x - end > g.size * 0.16f) append(' '); append(g.text); end = g.x + g.w } } }

    /** One line of its pieces; [whole]: the room between them is no table's (a label and its text). */
    private fun line(page: Int, row: List<Piece>, whole: Boolean = false): Line {
        row[0].area?.let { a -> return Line(page, a.x, a.r, row[0].y, 1f, emptyList(), 0, emptyList(), a) }
        val size = row.maxOf { it.size }; val y = row.maxByOrNull { it.glyphs.size }!!.y
        val spans = ArrayList<Span>(); val sb = StringBuilder(); var last: Glyph? = null; var wide = 0; var least = Float.MAX_VALUE; var most = 0f
        val solid = row.flatMap { it.glyphs }; val cellAt = row.filter { it.cell }.map { it.glyphs.first() }
        // a line that runs from right to left
        val rtl = solid.count { g -> g.text.any { Character.getDirectionality(it) in RTL } } > solid.count { it.text.isNotBlank() } / 2
        val near = webs[page].filter { it.y < y + 1 && it.y + it.h > y - size * 0.6f }
        // (a small letter pushed in between two others, over both, is one of the word's: the A of LaTeX)
        val tucked = solid.windowed(3).filter { (a, g, b) -> g.size < size * 0.82f && a.x + a.w > g.x + size * 0.05f && b.x < g.x + g.w - size * 0.05f && listOf(a, g, b).all { it.text.all(Char::isUpperCase) && it.text.isNotEmpty() } }.map { it[1] }
        // (what stands apart and has no larger letter in it is raised or lowered nowhere: words beside a large number)
        val own = java.util.IdentityHashMap<Glyph, Boolean>(); if (row.size > 1) for (p in row) if (p.glyphs.size >= 6 && p.glyphs.all { it.size < size * 0.82f }) p.glyphs.forEach { own[it] = true }
        // (a letter with an accent from a font of its own, whose name says nothing, looks as the letters of its word do)
        val lent = java.util.IdentityHashMap<Glyph, Glyph>(); solid.withIndex().forEach { (i, g) -> if (g.text.isNotEmpty() && g.text[0].isLetter() && g.text[0] > '\u007F' && !g.math) {
            fun by(o: Glyph?) = o?.takeIf { it.text.isNotBlank() && it.text[0].isLetter() && it.text[0] <= '\u007F' && !it.math && it.set !== g.set && min(abs(it.x + it.w - g.x), abs(g.x + g.w - it.x)) < size * 0.15f }
            (by(solid.getOrNull(i - 1)) ?: by(solid.getOrNull(i + 1)))?.let { lent[g] = it } } }
        fun style(g: Glyph) = Span("", (lent[g] ?: g).bold, (lent[g] ?: g).italic, g.mono, g.size < size * 0.85f && g !in own && g.y < y - size * 0.12f && tucked.none { it === g }, g.size < size * 0.82f && g !in own && g.y > y + size * 0.08f, near.firstOrNull { g.x + g.w / 2 in it.x..it.x + it.w }?.uri)
        fun alike(x: Span, o: Span) = x.bold == o.bold && x.italic == o.italic && x.mono == o.mono && x.sup == o.sup && x.sub == o.sub && x.web == o.web
        var was: Span? = null
        fun shut() { was?.let { if (sb.isNotEmpty()) spans += it.with(sb.toString()) }; sb.setLength(0) }
        var space = false; var tab = false; var blank = false; var second = Float.NaN
        val cells = ArrayList<Pair<Float, Float>>(); var from = Float.NaN; var to = 0f
        val letters = if (rtl) reverse(solid) else solid
        // (a space written where a letter stands parts nothing: small capitals set letter by letter have them)
        val under = HashSet<Glyph>(); for (way in listOf(letters, letters.asReversed())) { var o: Glyph? = null
            for (g in way) if (g.text.isNotBlank()) o = g else if (o != null && o.x < g.x + g.w * 0.2f && o.x + o.w > g.x + g.w * 0.8f) under += g }
        // letters set apart from each other (spaced capitals): only a gap much wider than the usual one parts two words
        val apart = letters.filter { it.text.isNotBlank() }.zipWithNext().filter { (a, b) -> a.text[0] !in DOT && b.text[0] !in DOT }.map { (a, b) -> b.x - (a.x + a.w) }.let { g -> if (!rtl && g.size >= 3 && letters.none { it.mono } && g.count { it > size * 0.04f } >= g.size * 0.7f) g.sorted()[g.size / 2] * 1.8f else null }
        // a line whose spaces are written as letters needs hardly be guessed at; and letters set a little apart ask for a wider gap
        val blanks = letters.count { it.text.isBlank() } * 12 > letters.size
        val loose = letters.filter { it.text.isNotBlank() }.zipWithNext().filter { (a, b) -> !a.mono && !b.mono && a.text[0] !in DOT && b.text[0] !in DOT }.map { (a, b) -> (b.x - (a.x + a.w)) / b.size }.let { g -> if (g.size < 8) 0f else g.sorted()[g.size / 2] * 2.6f }
        // from letter to letter in a typewriter's word: as wide as the letters, or a little more where they are set apart
        val step = letters.filter { it.text.isNotBlank() && it.mono }.let { m -> m.zipWithNext { a, b -> b.x - a.x to a.w }.filter { it.first > it.second * 0.8f && it.first < it.second * 1.5f }.map { it.first }.sorted().let { if (it.isEmpty()) m.firstOrNull()?.w ?: 1f else it[it.size / 2] } }.coerceAtLeast(1f)
        for (g in letters) {
            if (g.text.isBlank()) { if (g !in under) blank = true; continue }
            val l = last; val now = style(g)
            if (l != null) {
                val gap = if (rtl) l.x - (g.x + g.w) else g.x - (l.x + l.w)
                // A TYPEWRITER'S LETTERS STAND ON A GRID: the room between two of them is so many spaces, in a program and in a printed table alike
                if (!rtl && l.mono && g.mono && cellAt.none { it === g }) {
                    val n = ((g.x - l.x) / step - 1 + if (blank) 0.25f else 0f).roundToInt().coerceIn(0, 200)
                    if (n > 0 && second.isNaN()) second = g.x
                    if (!alike(was!!, now)) { shut(); if (n > 0) spans += Span(" ".repeat(n), false, false, true, false) } else sb.append(" ".repeat(n))
                    sb.append(plain(g.text)); blank = false; to = max(to, g.x + g.w); last = g; was = now; continue
                }
                // half a space of the narrower of the two letters' fonts; a font of signs often says a wide one, and tight lines have narrow gaps
                val spaces = listOf(l.space / l.size, g.space / g.size).filter { it in 0.1f..0.7f }
                val need = apart ?: (g.size * if (blanks) 0.24f else max(loose, (spaces.minOrNull()?.times(0.5f) ?: 0.16f).coerceIn(0.1f, 0.17f)))
                // (a space that takes no room, after a hyphen where the line may break, parts nothing)
                if (blank && gap > size * 0.05f) space = true
                if (gap > size * 1.6f && row.any { it.glyphs[0] === g } || cellAt.any { it === g }) { space = true; if (!whole) { wide++; tab = true } }
                if (gap > need && !(CJK(l.text.last()) && CJK(g.text.first()) && gap < g.size * 0.6f)) space = true
                if (space && gap > 0) { least = min(least, gap); most = max(most, gap) }
                if (space && gap < -g.size * 0.05f && gap > -g.size) space = gap > -g.size * 0.25f
            }
            if (space && second.isNaN()) second = g.x
            if (l != null && (!alike(was!!, now) || tab && space)) { shut(); if (space) { spans += Span(if (tab) "\t" else " ", false, false, false, false); space = false } }
            if (space && (sb.isNotEmpty() || spans.isNotEmpty()) && !(sb.isEmpty() && spans.last().text.last().isWhitespace())) sb.append(' ')
            if (tab && !from.isNaN()) { cells += from to to; from = Float.NaN }
            space = false; tab = false; blank = false
            if (from.isNaN()) { from = g.x; to = g.x + g.w } else { from = min(from, g.x); to = max(to, g.x + g.w) }
            sb.append(plain(g.text)); last = g; was = now
        }
        shut()
        // "O N E": single capitals and nothing else are one word
        val whole = spans.joinToString("") { it.text }.trim()
        if (SPACED.matches(whole) && solid.none { it.mono }) { val s = spans.first { it.text.isNotBlank() }; spans.clear(); spans += Span(whole.replace(" ", ""), s.bold, s.italic, s.mono, s.sup) }
        if (!from.isNaN()) cells += from to to
        return Line(page, row.first().x, row.maxOf { it.right }, y, size, spans,
            // a line stretched to the column's edge has wide gaps everywhere; a table's row only between its cells
            if (cellAt.isEmpty() && (least > most * 0.55f && cells.size >= 5 || least > most * 0.95f && cells.size >= 3 && solid.none { it.text.any(Char::isDigit) }) && solid.count { it.text.isNotBlank() } > 12) 0 else wide, cells).also { if (row.size > 1 || solid.filter { g -> g.text.isNotBlank() }.zipWithNext().any { (a, b) -> b.x - a.x - a.w > size * 0.32f }) it.row = row; if (!second.isNaN()) it.second = second; it.signs = solid.count { g -> g.math && g.text.isNotBlank() }; it.words = wordy(solid, size); it.pitch = if (solid.any { g -> g.mono }) step else 0f; if (!rtl) it.tangled = letters.filter { g -> g.text.isNotBlank() && !g.math && g.text[0].isLetterOrDigit() && g.w > size * 0.15f }.zipWithNext().count { (a, b) -> a.x + a.w - b.x > min(a.w, b.w) * 0.55f && a.text != b.text } }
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

    private fun reverse(gs: List<Glyph>): List<Glyph> {
        val out = ArrayList<Glyph>(); var run = ArrayList<Glyph>()
        // figures and Latin words keep their own direction inside the line
        for (g in gs.sortedByDescending { it.x }) if (g.text.any { it.isLetterOrDigit() && Character.getDirectionality(it) !in RTL }) run += g else { out += run.reversed(); run = ArrayList(); out += g }
        out += run.reversed(); return out
    }

    // ── the whole book, page after page ─────────────────────────────────────

    private class Pic(val page: Int, val x: Float, val y: Float, val w: Float, val h: Float, /** No paragraph goes on past it: a page that could not be read, for its middle is not known; a formula, for what follows it is said after it. */ val wall: Boolean = false, /** Something in it cannot be read. */ val lost: Boolean = false, val bytes: () -> ByteArray?)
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
            val ws = t.split(Regex("[\\s|\u00B7\u2022]+")); return if (ws.first().trim('.', '-', '[', ']', '(', ')').equals(n, true)) ws.drop(1).joinToString(" ") else if (OF.replace(ws.last().trim('-', '[', ']', '(', ')'), "$1").equals(n, true)) ws.dropLast(1).joinToString(" ") else null }
        for (i in pages.indices) onPage(i) { for (e in listOf(edges[i].top, edges[i].foot)) {
            val head = e === edges[i].top
            for (l in e) {
                val r = rest(i, l)
                if (r != null && (r.isEmpty() && (l === e.first() || l === e.last() || off(i, l, head)) || (l === (if (head) e.first() else e.last())) && (off(i, l, head) ||
                    // (the same words with their own numbers on the pages near: then it may stand close to the text)
                    !r.isNullOrEmpty() && (maxOf(0, i - 6)..minOf(pages.size - 1, i + 6)).count { j -> j != i && edges[j].all.any { abs(it.y - l.y) < 2f && rest(j, it) == r } } >= 4))) { drop += l; continue }
                if (l.size > body * 1.15f || l.mono) continue
                val k = Fold.key(l.text); if (k.isEmpty()) continue
                val like = (maxOf(0, i - 6)..minOf(pages.size - 1, i + 6)).count { j -> j != i && edges[j].all.any { abs(it.y - l.y) < 4f && Fold.key(it.text) == k } }
                // (on most of the pages near: then it may stand close to the text, or be a head of two lines)
                if (like >= (if (pages.size < 6) 1 else 2) && (like >= 8 || off(i, l, head))) drop += l
                // "Page 12 of 40", where no count was found
                else if (r == null && NUMBER.matches(l.text.trim()) && l.text.any { it.isLetter() || it == '/' } && l === (if (head) e.first() else e.last()) && printed.none { it != null } && pages.size > 1 && off(i, l, head)) drop += l
            }
        } }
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
        // a number that does not count on from the page before that has one, where that page and the next that has one do, is a chapter's or a note's
        val first = got.copyOf(); fun on(a: Int, b: Int) = first[a].let { x -> first[b].let { y -> x != null && y != null && x.first == y.first && y.second - x.second == b - a } }
        for (i in 1 until pages.size - 1) if (first[i] != null) { val a = (i - 1 downTo 0).firstOrNull { first[it] != null } ?: continue; val z = (i + 1 until pages.size).firstOrNull { first[it] != null } ?: continue; if (on(a, z) && !on(a, i)) got[i] = null }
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
        val t = OF.replace(word.trim('.', ',', '|', '-', '\u2013', '\u2014', '[', ']', '(', ')'), "$1")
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
                Col(i, c.filter { it.size > body * 0.8f && it.beside == 0 && !it.mono }.ifEmpty { c.filter { it.beside == 0 } }.ifEmpty { c }, c, true)
            } + p.apart.values.flatMap { ls -> ls.filter { it.area == null }.groupBy { it.column }.values.map { Col(i, it, it, false) } }
        }
        for (c in cols) {
            c.left = c.lines.groupBy { (it.x / 2).roundToInt() }.maxWithOrNull(compareBy({ it.value.size }, { -it.key }))!!.value.minOf { it.x }
            if (c.flow) for (l in c.lines) if (abs(l.size - body) < 0.6f) lefts[c.page % 2].merge(l.x.roundToInt(), 1, Int::plus)
        }
        fun near(t: Map<Int, Int>, x: Int) = (t[x - 1] ?: 0) + (t[x] ?: 0) + (t[x + 1] ?: 0)
        val rights = HashMap<Pair<Int, Int>, ArrayList<Float>>()
        fun out(c: Col) = c.lines.map { it.right }.sorted().let { it[((it.size - 1) * 0.9f).toInt()] }
        // how wide the book's text is. (A column as wide is not set in, wherever on the page it stands: left and right pages may change places)
        val measure = cols.filter { it.flow && it.lines.size >= 10 }.groupingBy { (out(it) - it.left).roundToInt() }.eachCount().maxByOrNull { it.value }?.takeIf { it.value >= 4 }?.key ?: Int.MAX_VALUE
        for (c in cols) {
            if (c.flow) {
                val t = lefts[c.page % 2]; val m = c.left.roundToInt(); val here = near(t, m)
                val x = (m - (body * 4.2f).roundToInt()..m - (body * 0.6f).roundToInt()).maxByOrNull { near(t, it) }
                val firm = c.lines.count { it.x < c.left - 3 }
                if (x != null && near(t, x) > here * 1.2f && near(t, x) >= 6 && c.lines.none { it.x < x - 2 } && !(c.lines.none { it.x < x + 2.5f } && abs(out(c) - c.left - measure) < 3)) c.left = c.lines.filter { it.x < x + 2.5f }.minOfOrNull { it.x } ?: x.toFloat()
                else if (firm >= max(2, c.lines.size / 4)) c.left = c.lines.minOf { it.x }
            }
            c.right = out(c)
            if (c.flow) rights.getOrPut(c.page % 2 to (c.left / 3).roundToInt()) { ArrayList() } += c.lines.filter { it.right - it.x > (c.right - c.left) * 0.7f }.map { it.right }
        }
        val ends = HashMap<Pair<Int, Int>, Float?>(); val besides = cols.filter { it.flow }.groupBy { it.page }
        // (a narrow column under or over text as wide as the page begins where that does, and ends before the column beside it)
        fun next(c: Col, r: Float) = besides[c.page].orEmpty().any { o -> o !== c && o.left > c.right - 3 && o.left < r && o.all.any { it.y > c.all.first().y - 2 && it.y < c.all.last().y + 2 } }
        for (c in cols) onPage(c.page) {
            if (c.flow) { val at = c.page % 2 to (c.left / 3).roundToInt()
                ends.getOrPut(at) { (-1..1).flatMap { rights[at.first to at.second + it].orEmpty() }.sorted().let { if (it.size >= 30) it[((it.size - 1) * 0.9f).toInt()] else null } }?.let { r -> if (c.right < r - 2 && !next(c, r) && (c.lines.size < 15 || c.right > r - body * 3) && c.lines.any { it.right - it.x > (r - c.left) * 0.45f }) c.right = r } }
            val right = max(c.right, c.left + 40)
            for (l in c.all) { l.left = c.left; l.edge = right }
            // beside a box: the lines there have the edge they keep to themselves
            for (side in listOf(1, -1)) { val b = c.all.filter { it.beside == side }; if (b.isEmpty()) continue
                for (a in pages[c.page].stands) { val ls = b.filter { a.y - 2 < it.y && a.b + 3 > it.y - it.size * 0.7f }; if (ls.isEmpty()) continue
                    if (side == 1) { val r = ls.maxOf { it.right }; for (l in ls) l.edge = max(r, min(right, a.x - body)) } else { val x = ls.minOf { it.x }; for (l in ls) l.left = x } } }
            for (l in c.all) { l.margin = l.left; l.side = l.edge }
            c.all.filter { it.gaps == 0 && it.area == null && !DOTS.containsMatchIn(it.text) }.let { ls -> if (ls.size > 7 && ls.count { PAGED_ENTRY.containsMatchIn(it.text.trim()) } * 2 > ls.size) for (l in ls) l.entry = true }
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
        for (c in cols) onPage(c.page) { blocks(c.all) }
    }
    private var indent = 0f
    /** The size of a quotation that the column before ended in; less than nothing where it ended with a colon. */
    private var quoted = 0f
    /** The numbers that sections of the book begin with ("2.1" says that there is a chapter 2). */
    private var chaptered: Set<String> = emptySet()
    /** The lines "4. Overview" that are headings by their print ([named]). */
    private var named: Set<Line> = emptySet()
    /** From line to line of the text, and from how much on there is room between two paragraphs. */
    private var lead = 12f; private var apartFrom = 17f
    /** Its lines are set even at the right, at a page's foot too: only a paragraph's last one stops short of the edge. */
    private var even = false
    /** How many of its paragraphs are parted by a little room, and how many by a first line set in. */
    private var roomy = 0; private var setIn = 0

    /** From line to line within a paragraph, for what is set in another size than the text: the least distance that is common there. */
    private val tight = HashMap<Int, Float>()
    /** The most room over a line that goes on. */
    private fun reach(l: Line) = max(l.size * 1.3f, tight[(l.size * 2).roundToInt()]?.let { min(it * 1.2f, apartFrom) } ?: apartFrom)

    private fun leads() {
        val of = pages.flatMap { p -> p.lines + p.apart.values.flatten() }.filter { it.area == null && !it.mono }.zipWithNext().filter { (a, b) -> a.page == b.page && a.column == b.column && abs(a.size - b.size) < 0.1f && abs(a.size - body) > 0.3f && b.y - a.y in a.size * 0.9f..a.size * 2.5f }.groupBy({ (it.first.size * 2).roundToInt() }, { it.second.y - it.first.y })
        for ((s, g) in of) { val by = g.groupingBy { it.roundToInt() }.eachCount(); val least = max(3, g.size / 40)
            by.keys.sorted().firstOrNull { (by[it] ?: 0) + (by[it + 1] ?: 0) >= least }?.let { tight[s] = g.filter { x -> x.roundToInt() in it..it + 1 }.average().toFloat() } }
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
        val notes = noteStart(p, c, false)?.let { f -> c.subList(0, c.indexOf(f)) } ?: c
        var item = Float.NaN
        val text = notes.filter { l -> if (BULLET.containsMatchIn(l.text.trim())) { item = l.x; false } else if (!item.isNaN() && l.x > item + 2) false else { item = Float.NaN; !l.hang && l.beside == 0 && !l.mono && l.code == null } }
        // what each line says of the one before it: 1 as in a list, -1 as in prose, 0 nothing; and which lines are not one text
        val goes = arrayOfNulls<Int>(text.size); val says = IntArray(text.size); val stop = BooleanArray(text.size); var flat = 0; var flats = 0
        for (i in 1 until text.size) { val a = text[i - 1]; val b = text[i]
            stop[i] = b.y <= a.y || b.y - a.y > max(apartFrom, a.size * 1.5f) || abs(a.size - b.size) > 0.6f || a.bold != b.bold
            if (b.y <= a.y || b.y - a.y > a.size * 2.2f) continue
            val full = a.gaps == 0 && (a.right + need(b) > a.edge - 1.5f || a.text.trimEnd().last() in ",;\u2013-")
            if (b.x > a.x + body * 0.5f) { says[i] = if (full) 1 else -1; if (full) goes[i] = (b.x / 2).roundToInt() }
            else if (b.x < a.x - body * 0.5f) says[i] = if (full) -1 else 1
            else if (full && a.x < low + 1.5f) { says[i] = -1; flat++; flats = max(flats, flat); continue }
            flat = 0
        }
        // a page may be text above and a list below: the stretch that speaks most for a list, and the short entries before and after it
        var from = 0; var to = 0; var best = 0; var sum = 0; var at = 1
        for (i in 1 until text.size) { if (sum <= 0) { sum = 0; at = i }; sum += says[i]; if (sum > best) { best = sum; from = at - 1; to = i } }
        // (no two full lines at the margin after each other anywhere: there is no text in it, it is one list)
        if (flats < 2 && goes.filterNotNull().groupingBy { it }.eachCount().any { it.value >= 2 } && says.count { it == 1 }.let { it >= 2 && it > says.count { s -> s == -1 } }) { from = 0; to = text.size - 1 } else if (best < 2) return
        while (from > 0 && says[from] == 0 && !stop[from]) from--
        while (to + 1 < text.size && says[to + 1] >= 0) to++
        val list = (from + 1..to).count { says[it] == 1 }; val prose = (from + 1..to).count { says[it] == -1 }
        val sure = goes.toList().subList(from, to + 1).filterNotNull().groupingBy { it }.eachCount()
        val deep = (sure.filter { it.value >= 2 }.keys.ifEmpty { text.subList(from, to + 1).groupBy { (it.x / 2).roundToInt() }.filter { it.value.size >= 2 }.keys }).maxOrNull()?.times(2f) ?: low
        if (deep > low + body * 0.5f && list > prose) p.lists += Column(text.subList(from, to + 1), deep, list >= 4 && list >= prose * 2)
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
            fun inside(l: Line) = !l.hang && !l.entry && !l.mono && l.code == null && l.gaps == 0 && l.x > l.margin + body * 0.9f && l.x < l.margin + (l.side - l.margin) * 0.6f && !marked(l) && l.size < body * 1.17f && l.chars > 1
            if (!inside(c[i])) { i++; continue }
            var j = i
            while (j + 1 < c.size && inside(c[j + 1]) && c[j + 1].y > c[j].y && c[j + 1].y - c[j].y < max(apartFrom, c[j].size * 1.4f) && abs(c[j + 1].size - c[j].size) < 0.6f && c[j + 1].margin == c[j].margin && c[j + 1].side == c[j].side) j++
            val b = c.subList(i, j + 1); val before = c.getOrNull(i - 1); i = j + 1
            // (under an item with a sign its lines that go on are the item's)
            if (before != null && marked(before) && before.x < b[0].x - 2 && b[0].y - before.y < before.size * 1.7f) continue
            // (nor is what goes on under one full line at the margin: that is an item too, its sign a word or a name)
            if (before != null && hung(c.getOrNull(c.indexOf(before) - 1), before, b[0])) continue
            if (b.size < 2) continue
            // (two lines of a verse may stand by themselves at a page's edge)
            val cut = i == c.size || i - b.size == 0
            val left = b.minOf { it.x }; val right = b.maxOf { it.right }; val side = b[0].side
            val ended = b.count { ENDED(it.text) }
            // (every line begins with a capital; or, where it is much narrower than the text, the first and half of them)
            val upper = b.map { it.text.trim().first().let { x -> x.isUpperCase() || x in "\u201C\u2018\"'(" } }
            // (or its lines step in and out; a line that begins small then shows why the one before it ended there: a stop, or room for more)
            // a quotation goes on at its own left edge under lines that are full to its own right edge
            val goes = b.zipWithNext().count { (x, y) -> y.x < left + 1.5f && x.right + need(y) > right - 2f }
            // (a verse's lines end where they like: not at one edge with the next back at the left)
            val steps = goes * 3 < b.size && b.none { it.x > left + body * 6 } && b.count { it.x < left + 1.5f } >= 2 && b.count { it.x > left + body * 0.5f } >= 2 && b.zipWithNext().count { (x, y) -> abs(x.x - y.x) > body * 0.5f } * 3 > (b.size - 1) * 2
            val capital = upper.all { it } || (upper[0] || cut) && (steps || right < side - body * 2.5f) && (steps || upper.count { it } * 2 >= b.size) &&
                (1 until b.size).all { upper[it] || steps || b[it - 1].text.trim().last() in ",;:\u2014.!?" || b[it - 1].right + need(b[it]) < right }
            val loose = b.zipWithNext().count { (x, y) -> x.right + need(y) < side - 1f }
            val asFirst = indent > 0 && abs(left - b[0].margin - indent) < 2.5f
            // lines that all begin where a paragraph does and end as sentences do are talk
            if (asFirst && b.all { abs(it.x - left) < 2.5f } && ended >= b.size * 0.6f) continue
            if ((b.size >= 3 || cut && !asFirst && ended == 0) && capital && ended < b.size * 0.7f && (steps || loose == b.size - 1 && right < side - body * 0.5f) && b.none { it.bold } && b.sumOf { it.chars } > b.size * 8) { for (l in b) { l.setIn = 2 }; continue }
            if (goes == 0 || goes * 3 < b.size - 1 || asFirst && right > side - body * 0.7f && b.size < 3) continue
            for (l in b) { l.setIn = 1; l.left = left; l.edge = right }
        }
        // set in smaller letters between lines of the text, and not set in: a quotation too
        i = 0
        val notes = noteStart(pages[c.firstOrNull()?.page ?: return], c, false)?.let { c.indexOf(it) } ?: c.size
        while (i < notes) {
            fun small(l: Line) = l.setIn == 0 && l.size < body - 0.4f && l.size > body * 0.8f && !l.hang && !l.entry && !l.mono && l.code == null && l.gaps == 0 && !l.bold && !marked(l) && !CAPTION.containsMatchIn(l.text.trim())
            if (!small(c[i])) { i++; continue }
            var j = i; while (j + 1 < notes && small(c[j + 1]) && c[j + 1].y > c[j].y && abs(c[j + 1].size - c[j].size) < 0.3f) j++
            val b = c.subList(i, j + 1); val over = c.getOrNull(i - 1); val under = c.getOrNull(j + 1); i = j + 1
            fun text(l: Line?) = l != null && abs(l.size - body) < 0.4f && (l.chars > 15 || l.text.trimEnd().last() in ".:?") && !l.bold && !l.hang && l.gaps == 0
            // (over the page's edge it goes on under nothing, and ends over nothing)
            val goes = over == null && (quoted == b[0].size || quoted < 0); if (j + 1 == notes) quoted = 0f
            if (b.minOf { it.x - it.margin } > body * 0.9f && over?.text?.trimEnd()?.endsWith(':') != true || !goes && b.sumOf { it.chars } < 60 || !(goes && (under == null || text(under)) || text(over) && (text(under) || over!!.text.trimEnd().endsWith(':') || j + 1 == notes && !ENDED(over.text)))) continue
            if (j + 1 == notes) quoted = b[0].size
            val left = b.minOf { it.x }; val right = b.maxOf { it.right }; for (l in b) { l.setIn = 1; l.left = max(l.left, left); l.edge = min(l.edge, right) }
        }
        c.getOrNull(notes - 1).let { if (it?.setIn != 1) quoted = if (it != null && it.text.trimEnd().endsWith(':')) -1f else 0f }
    }

    /** One line at the margin, full, with no line of its own paragraph over it, and [l] set in close under it: an item (a term, a book in a list) that goes on. */
    private fun hung(over: Line?, a: Line, l: Line) = l.x > a.x + body * 0.5f && l.x < a.x + body * 6 && l.y - a.y in 1f..max(apartFrom, a.size * 1.3f) - 0.01f && a.right + need(l) > a.edge - 1.5f && abs(a.size - l.size) < 0.6f && a.gaps == 0 &&
        (over == null || over.column != a.column || over.x > a.x + body * 0.5f || a.y - over.y !in 0f..apartFrom || over.right + need(a) < over.edge - 1.5f)

    /** A PROGRAM SET IN AN ORDINARY FACE keeps its lines too: they are numbered one after another, or most end as a program's lines do. */
    private fun listings(c: List<Line>) {
        fun number(l: Line) = COUNT.find(l.text.trim())?.value?.toIntOrNull()
        fun like(l: Line) = l.text.trim().let { t -> t.isNotEmpty() && (t.last() in ";{}" || t.startsWith("//") || t.startsWith("#include") || t.startsWith("/*")) }
        fun step(a: Line, b: Line) = b.y > a.y && b.y - a.y < max(lead, a.size * 1.2f) * 1.6f && abs(a.size - b.size) < 1.1f
        var i = 0
        while (i < c.size) {
            if (c[i].mono) { i++; continue }
            // names with a colon, each step in under a line that ends with one (YAML): how far in a line stands is what it says
            var y = i; while (y + 1 < c.size && !c[y + 1].mono && step(c[y], c[y + 1]) && KEYED.matches(c[y + 1].text.trim()) && (c[y + 1].x < c[y].x + 2 || c[y].text.trim().last() in ":-|")) y++
            val keys = c.subList(i, y + 1); val steps = keys.zipWithNext { a, b -> b.x - a.x }.filter { it > 2 }
            if (steps.isNotEmpty() && KEYED.matches(c[i].text.trim())) { val left = keys.minOf { it.x }; val unit = steps.min()
                for (l in keys) l.code = "  ".repeat(((l.x - left) / unit).roundToInt().coerceIn(0, 20)) + l.text.trim()
                i = y + 1; continue }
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
    private fun row(l: Line) = !l.mono && l.code == null && l.gaps >= 1 && l.cells.size >= 2 && (!l.hang || l.cells.size >= 3) && !BULLET.containsMatchIn(l.text.trim()) && !(l.signs > 0 && l.cells.size == 2 && COUNTED.containsMatchIn(l.text))

    /** A page's tables: the first line of each with what is made of it, and every line they take. */
    private fun tables(pi: Int, lines: List<Line>): Pair<Map<Line, Item>, Set<Line>> {
        val first = HashMap<Line, Item>(); val taken = HashSet<Line>()
        for ((ls, im) in formulas(pi, lines)) { first[ls.first()] = im; taken += ls }
        for (c in lines.filter { it !in taken }.groupBy { it.column }.values) {
            var i = 0; var done = 0
            while (i < c.size) {
                if (!row(c[i])) { i++; continue }
                // rows that follow each other, with up to three lines among them that have no gap (a cell that goes on, a group's name), none
                // of them out to the left of the rows (a head may have nothing over the first column)
                fun left(k: Int) = c.subList(k, min(k + 3, c.size)).filter { row(it) }.fold(c[i].x) { x, l -> min(x, l.x) }
                // (a line of text right across the place where the columns part is none of its rows)
                fun across(l: Line) = !row(l) && l.chars > 40 && c[i].cells[1].first.let { l.x < it - body && l.right > it + body }
                var j = i; var k = i + 1
                while (k < c.size && k <= j + 3 && c[k].y > c[k - 1].y && c[k].y - c[k - 1].y < c[k].size * 2.6f && abs(c[k].size - c[i].size) < 1.1f && (row(c[k]) || c[k].x > left(k) - body * 1.5f && !across(c[k]))) { if (row(c[k])) j = k; k++ }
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
     * its letters are put in a row: it is the picture of its place, as wide as its column. So is one with a sum, an integral or a
     * root, whose limits and reach are said by where they stand. One that keeps to a line stays text.
     */
    private fun formulas(pi: Int, lines: List<Line>): List<Pair<List<Line>, Image>> {
        val out = ArrayList<Pair<List<Line>, Image>>()
        // A LINE WITH A LETTER THE FILE GIVES NO MEANING is its picture: it would read as whole and is not
        fun lost(l: Line) = '\uFFFD' in l.text
        for (c in lines.groupBy { it.column }.values) {
            fun shown(block: List<Line>, over: Line?, below: Line?) {
                val l = block.first(); val x = (min(l.left, block.minOf { it.x }) - 2).coerceAtLeast(0f); val r = min(max(l.edge, block.maxOf { it.right }) + 2, pages[pi].w)
                val top = max(block.minOf { it.y - it.size * 1.6f }, over?.let { it.y + it.size * 0.28f } ?: 0f); val b = min(block.maxOf { it.y + it.size * 0.8f }, below?.let { it.y - it.size * 0.85f } ?: pages[pi].h)
                val bytes = if (b > top + 4) runCatching { pdf.part(pi, x, top, r - x, b - top, 1400) }.getOrNull() else null
                if (bytes != null) { pages[pi].pictured += block.sumOf { it.solid }; out += ArrayList(block) to Image(pi, Pic(pi, x, top, r - x, b - top, true) { bytes }) }
            }
            // a chart's labels in a font that names its letters wrongly: signs for letters, line after line
            fun strange(l: Line) = l.chars >= 6 && l.signs == 0 && !l.mono && l.code == null && l.text.count { it.isLetter() } * 2 < l.chars && l.text.filter { it in "<>?@/#\$%&*+:;=!" }.toSet().size >= 3
            fun prose(l: Line) = !strange(l) && l.words >= 4 && l.signs * 3 < l.chars || !strange(l) && l.signs == 0 && l.chars > 8 || l.words >= 2 && l.x < l.left + 2 && l.right > l.edge - body * 3
            // (what stands small over or under a sum is further from it than one line from the next)
            fun close(a: Line, b: Line) = b.y - a.y < lead * (if (min(a.size, b.size) < max(a.size, b.size) * 0.8f && !prose(a) && !prose(b)) 1.35f else 0.86f)
            var i = 0
            while (i < c.size) {
                if (lost(c[i])) { var j = i; while (j + 1 < c.size && c[j + 1].y > c[j].y && (lost(c[j + 1]) || !prose(c[j + 1]) && close(c[j], c[j + 1]))) j++
                    shown(c.subList(i, j + 1), c.getOrNull(i - 1)?.takeIf { it.y < c[i].y - 1 }, c.getOrNull(j + 1)?.takeIf { it.y > c[j].y + 1 }); i = j + 1; continue }
                if (prose(c[i]) || c[i].hang || c[i].mono || c[i].code != null) { i++; continue }
                var j = i
                while (j + 1 < c.size && !lost(c[j + 1]) && !prose(c[j + 1]) && !c[j + 1].mono && c[j + 1].code == null && c[j + 1].y >= c[j].y && c[j + 1].y - c[j].y < lead * 2.4f) j++
                // ("if", "and thus": the text's own short lines before and after it stay text)
                val end = j
                while (i < j && c[i].words >= 1 && c[i].x < c[i].left + body * 1.6f && !close(c[i], c[i + 1])) i++
                while (j > i && c[j].words >= 1 && c[j].x < c[j].left + body * 1.6f && !close(c[j - 1], c[j])) j--
                val block = c.subList(i, j + 1)
                val stacked = block.zipWithNext().count { (a, b) -> close(a, b) }
                val signs = block.sumOf { it.signs }; val chars = block.sumOf { it.chars }
                val over = c.getOrNull(i - 1)?.takeIf { it.y < block.first().y }; val below = c.getOrNull(j + 1)?.takeIf { it.y > block.last().y }
                // (a small part of the text's own line, left under or over it, is no formula of its own)
                val large = block.any { l -> l.text.any { it in LARGE } }
                if (((stacked >= 1 || large) && signs * 5 >= chars && chars >= 4 || block.count { strange(it) }.let { it >= 4 && it * 2 > block.size }) && (large && block.size > 1 || (over == null || !close(over, block.first())) && (below == null || !close(block.last(), below)))) {
                    shown(block, over, below)
                }
                i = end + 1
            }
        }
        return out
    }

    /**
     * Rows of cells as a table; as that part of the page's picture where its cells do not keep to columns; null where it is
     * no table. The columns are the upright strips that the rows leave free. Two cells that nearly touch are parted there
     * where the second begins or ends as its column does; one that runs over several columns is a cell as wide as they are.
     */
    private fun grid(pi: Int, block: List<Line>, area: PdfAreas.Area? = null): Item? {
        if (block.isEmpty()) return null
        val from = block.minOf { it.x }; val to = block.maxOf { it.right }; val n = ((to - from) / 2).toInt() + 1; val most = block.maxOf { it.cells.size }
        val cover = IntArray(n + 1); val main = block.filter { it.cells.size * 2 >= most }; val mains = IntArray(n + 1)
        // (finer than a line's cells: a table's columns may stand as near as two wide spaces)
        val fine = block.associateWith { l -> val out = ArrayList<Pair<Float, Float>>()
            for (g in l.row.flatMap { it.glyphs }.filter { it.text.isNotBlank() }.sortedBy { it.x }) { val e = out.lastOrNull(); if (e != null && g.x - e.second < l.size * 0.6f && l.cells.none { it.first > e.second - 0.5f && abs(it.first - g.x) < 0.5f }) out[out.size - 1] = e.first to max(e.second, g.x + g.w) else out += g.x to g.x + g.w }
            out.ifEmpty { l.cells } }
        fun lay(on: IntArray, l: Line) { for ((a, b) in fine.getValue(l)) for (k in ((a - from) / 2).toInt().coerceIn(0, n)..((b - from) / 2).toInt().coerceIn(0, n)) on[k]++ }
        for (l in block) lay(cover, l); for (l in main) lay(mains, l)
        val allow = if (main.size >= 4) max(1, main.size / 6) else 0; val cuts = ArrayList<Float>(); val strips = ArrayList<Pair<Float, Float>>()
        var k = 0
        while (k <= n) {
            if (mains[k] > allow) { k++; continue }
            var e = k; while (e <= n && mains[e] <= allow) e++
            // (two words' space over another by chance is no column: some lines have a wide gap there, or many have one)
            val both = main.mapNotNull { l -> val c = fine.getValue(l); val a = c.filter { it.second < from + e * 2 + 1 }.maxOfOrNull { it.second }; val b = c.filter { it.first > from + k * 2 - 1 }.minOfOrNull { it.first }; if (a == null || b == null) null else (b - a) / l.size }
            if (k > 0 && e <= n && (e - k) * 2 >= block[0].size * 0.6f && (both.size >= 4 && both.count { it >= 0.6f } >= both.size - allow || both.isEmpty() || both.count { it >= 1.1f } * 3 >= both.size)) {
                // inside it, the widest strip that no line covers at all
                var a = k; var z = k; var i = k
                while (i < e) { if (cover[i] > 0) { i++; continue }; var j = i; while (j < e && cover[j] == 0) j++; if (j - i > z - a) { a = i; z = j }; i = j }
                cuts += if ((z - a) * 2 >= block[0].size * 0.6f) from + (a + z) else from + (k + e)
                strips += from + k * 2 to from + e * 2
            }
            k = e
        }
        // (an upright rule between the cells is a column's edge, however near they stand to it)
        val top = block.minOf { it.y - it.size }; val foot = block.maxOf { it.y }
        for (p in PdfAreas.upright(pages[pi].ink)) { if (area == null || p[0] < from + 3 || p[0] > to - 3 || min(p[2], foot) - max(p[1], top) < (foot - top) * 0.6f || block.count { l -> l.cells.any { (a, b) -> a < p[0] - 1 && b > p[0] + 1 } } * 4 > block.size) continue
            if (strips.any { p[0] in it.first - 2f..it.second + 2f }) continue
            val at = cuts.count { it < p[0] }; cuts.add(at, p[0]); strips.add(at, p[0] - 1 to p[0] + 1) }
        if (cuts.isEmpty() && area == null) return null
        // where the cells of each column begin and end
        val sides = main.flatMap { fine.getValue(it) }.filter { (a, b) -> cuts.none { it > a + 1 && it < b - 1 } }.groupBy { (a, _) -> cuts.count { it < a + 1 } }
        fun fits(col: Int, a: Float, b: Float) = sides[col].orEmpty().let { s -> s.count { abs(it.first - a) < 1.5f } >= 2 || s.count { abs(it.second - b) < 1.5f } >= 2 }
        /** A line's cells: from where to where, and in which columns. */
        class Cell(val from: Int, var to: Int, val line: Line)
        fun cells(l: Line): List<Cell> {
            val gs = l.row.flatMap { it.glyphs }; val out = ArrayList<Cell>()
            // (a cell parted from its neighbour at a strip ends there, wherever in the strip the cut is drawn)
            fun part(a: Float, b: Float, least: Int, most: Int = cuts.size) { val col = max(least, cuts.count { it < a + 1 })
                // (a head set over the middle of its columns begins where none of them does, and ends anywhere in the last)
                var last = cuts.count { it < b - 1 }.coerceAtLeast(col); if (sides[col].orEmpty().none { abs(it.first - a) < 1.5f }) while (last < strips.size && b - strips[last].first > (strips[last].second - strips[last].first) * 0.5f) last++
                last = last.coerceIn(col, max(col, most))
                out += Cell(col, last, if (gs.isEmpty() || a <= l.x + 1 && b >= l.right - 1) l else line(pi, listOf(Piece(gs.filter { it.x + it.w / 2 in a - 0.5f..b + 0.5f }, l.y, l.size)))) }
            val own = ArrayList<Pair<Float, Float>>()
            for (c in fine.getValue(l)) { val e = own.lastOrNull(); if (e != null && cuts.none { it > e.second - 1 && it < c.first + 1 }) own[own.size - 1] = e.first to c.second else own += c }
            for ((a0, b) in own) { var a = a0; var least = 0
                val solid = gs.filter { it.text.isNotBlank() && it.x + it.w / 2 in a..b }.sortedBy { it.x }
                for ((c, s) in strips.withIndex()) { if (cuts[c] < a + 1 || cuts[c] > b - 1) continue
                    var end = a; for (g in solid) { if (end > a && g.x - end > l.size * 0.2f && g.x > s.first - 1 && end < s.second + 1 && (fits(c + 1, g.x, strips.drop(c + 1).firstOrNull { it.first > g.x }?.let { x -> solid.filter { it.x + it.w < x.second }.maxOfOrNull { it.x + it.w } } ?: b))) { part(a, end, least, c); a = g.x; least = c + 1; break }; end = max(end, g.x + g.w) } }
                part(a, b, least) }
            return out
        }
        val parts = block.map { it to cells(it) }
        // THE ROWS. Where a rule stands between every two of them, it says so; else a line that has nothing in the first column and is not
        // nearly full goes on with the row above, and so does one that is only the first cell going on, set in, and the head's names
        // under the first line of those that take two
        fun band(l: Line) = area?.rules?.count { it < l.y - l.size * 0.3f } ?: 0
        val bands = parts.groupBy { band(it.first) }.values.map { b -> val m = b.maxOf { it.second.size }; b.count { it.second.size == m } to b.size }.sortedBy { it.first }
        val ruled = bands.size >= 3 && (bands[bands.size * 2 / 3].first == 1 || bands.size >= 5 && bands.map { it.second }.sorted()[bands.size / 2] <= 3)
        val pitch = parts.filter { p -> p.second.any { it.from == 0 } }.zipWithNext { a, b -> b.first.y - a.first.y }.filter { it > 0 }.sorted().let { if (it.isEmpty()) 0f else it[it.size / 2] }
        class Row(val cells: ArrayList<Pair<Cell, ArrayList<Line>>> = ArrayList())
        val rows = ArrayList<Row>(); var last: Line? = null; var over: List<Cell> = emptyList()
        for ((l, cs) in parts) {
            val before = last; last = l; val up = over; over = cs
            val same = before != null && band(before) == band(l)
            val on = before != null && if (ruled) same else (same || area == null) && (cs.none { it.from == 0 } && (cs.size < max(2, cuts.size) || l.y - before.y < pitch * 0.85f || up.none { it.from == 0 || it.to > it.from }) || cs.size == 1 && l.x > from + l.size * 0.5f)
            if (!on) rows += Row()
            for (c in cs) { val r = rows.last().cells; val at = r.firstOrNull { it.first.from <= c.to && it.first.to >= c.from }
                if (at != null && c.from >= at.first.from && c.to <= at.first.to) at.second += c.line else if (at == null) r += c to arrayListOf(c.line) else { at.first.to = max(at.first.to, c.to); at.second += c.line } }
        }
        val spans = parts.count { p -> p.second.any { it.to > it.from } }
        if (rows.size < 2 && area == null) return null
        // a printed contents (a name and its page) stays the lines it is
        fun words(r: Row, c: Int) = r.cells.firstOrNull { it.first.from == c }?.second?.joinToString(" ") { it.text.trim() }.orEmpty()
        if (area == null && rows.count { PAGE.matches(words(it, cuts.size)) } * 5 >= rows.size * 4 && rows.none { r -> (1 until cuts.size).any { PAGE.matches(words(r, it)) } } && cuts.size <= 2) return null
        if (cuts.isEmpty() || rows.size < 2 && cuts.size < 2 || spans > max(1, parts.size / 4) || block.any { '\uFFFD' in it.text }) {
            // the place its own lines take, and its rules: not the column's
            val l = block.first(); val x = (min(area?.x ?: from, min(from, l.left)) - 4).coerceAtLeast(0f); val top = min(area?.y ?: 1e9f, block.minOf { it.y - it.size * 1.1f }) - 1; val h = max(area?.b ?: 0f, block.maxOf { it.y + it.size * 0.45f }) + 1 - top
            val wide = min(max(area?.r ?: to, max(to, l.edge)) + 4, pages[pi].w) - x
            val b = runCatching { pdf.part(pi, x, top, wide, h, 1400) }.getOrNull() ?: return null
            pages[pi].pictured += block.sumOf { it.solid }
            return Image(pi, Pic(pi, x, top, wide, h) { b })
        }
        val head = block.first().bold
        return Grid(pi, rows.withIndex().joinToString("", "<table>", "</table>") { (i, r) -> val tag = if (i == 0 && head) "th" else "td"; val sb = StringBuilder("<tr>"); var c = 0
            for ((cell, ls) in r.cells.sortedBy { it.first.from }) { while (c < cell.from) { sb.append("<$tag></$tag>"); c++ }
                sb.append(if (cell.to > cell.from) "<$tag colspan=\"${cell.to - cell.from + 1}\">" else "<$tag>").append(html(Text(pi, ls, Kind.PARA), plainBold = tag == "th")).append("</$tag>"); c = cell.to + 1 }
            while (c <= cuts.size) { sb.append("<$tag></$tag>"); c++ }
            sb.append("</tr>").toString() }, block.sumOf { it.solid })
    }
    private enum class Kind { PARA, HEAD, ITEM, CODE, CENTER, ROW, NOTE, CAPTION, QUOTE, VERSE }

    private fun centred(l: Line, next: Line?, before: Line? = null): Boolean {
        val w = l.side - l.margin
        val a = l.x - l.margin; val b = l.side - l.right
        if (!(a > w * 0.06f && abs(a - b) < max(6f, w * 0.05f))) return false
        // lines that begin at one place and end at others are set in, not centred
        if (listOfNotNull(before, next).any { it.column == l.column && abs(it.x - l.x) < 1 && abs(it.right - l.right) > 12 }) return false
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
        if (short && t.length in 4..60 && t.count { it.isLetter() } * 2 >= t.length && t.none { it.isLowerCase() || it == '_' } && t.any { it.isUpperCase() } && l.gaps == 0 && !l.hang && l.signs == 0 && next != null && next.column == l.column && (gap ?: (next.y - l.y)) > lead * 1.25f) return true
        if (!short || t.last() in ",;-:") return false
        if (l.bold && !t.endsWith('.')) return true
        val room = gap == null || gap > lead * 1.25f
        if (HEADWORD.matches(t) && t.length < 60) return room || t.length > 5 && prev?.let { it.right < it.edge - body } == true
        // a line in italics by itself, with room over it, at the margin or in the middle, over a text that is not
        return l.italic && room && next != null && next.column == l.column && !next.italic && next.y - l.y < lead * 2.6f && (next.right - next.x > (next.edge - next.left) * 0.6f || marked(next)) && t.length in 3..90 && t.first().let { it.isUpperCase() || it.isDigit() } && !ENDED(t) &&
            (l.x < l.margin + 1.5f || centred(l, next)) && t.split(' ').size <= 14 && !t.startsWith("\u201C") && !l.hang
    }

    /**
     * "4. OVERVIEW" IS A HEADING BY ITS PRINT: larger than the text, bold or in the middle, with room over it, and by itself. Where 5 follows
     * it at once in the same type, the two are a list's. Those in bold and no larger than the text that begin at 1 again and again, several to
     * a page, are the steps of a manual.
     */
    private fun named(): Set<Line> {
        class One(val l: Line, val n: Int, val page: Int)
        fun count(l: Line) = NUMBERED_NAME.find(l.text.trim())?.groupValues?.get(1)?.toIntOrNull()
        fun alike(a: Line, b: Line) = abs(a.size - b.size) < 0.6f && a.bold == b.bold && a.italic == b.italic
        val out = ArrayList<One>()
        for ((pi, p) in pages.withIndex()) for (c in p.lines.groupBy { it.column }.values) for ((k, l) in c.withIndex()) {
            val n = count(l) ?: continue; val before = c.getOrNull(k - 1); val below = c.getOrNull(k + 1); val gap = before?.let { l.y - it.y }
            if (l.hang || l.gaps > 0 || gap != null && gap <= lead * 1.25f) continue
            // (its number out in the margin, in the text's own type: a list, its items set in)
            if (l.x < l.margin - body * 0.5f && l.size < body * 1.17f && !l.bold) continue
            if (below != null && alike(l, below) && l.size < body * 1.17f && l.bold) continue
            if (!headLike(l, before, below, gap) && !(l.size > body * 0.95f && below != null && below.y - l.y > lead * 1.25f && !ENDED(l.text) && centred(l, below))) continue
            fun near(ls: List<Line>) = ls.take(3).takeWhile { alike(l, it) }.firstNotNullOfOrNull { count(it) }
            if (near(c.drop(k + 1)) == n + 1 || near(c.take(k).asReversed()) == n - 1) continue
            out += One(l, n, pi)
        }
        val steps = out.filter { it.l.size < body * 1.17f && it.l.bold }.let { s -> val on = s.zipWithNext(); if (on.any { (a, b) -> b.n == 1 && a.n > 1 } && on.count { (a, b) -> b.n == a.n + 1 && b.page == a.page } * 2 > on.count { (a, b) -> b.n == a.n + 1 }) s.toSet() else emptySet() }
        return out.filter { it !in steps }.map { it.l }.toSet()
    }

    private fun marked(l: Line) = BULLET.find(l.text.trim())?.let { it.value[0] !in "\u2013\u2014-*" } == true

    /** The sign an item of a list begins with, when the line is one: not a dash or a number that the sentence before runs into. */
    private fun sign(l: Line, before: Line?, near: List<Line>): String? {
        val m = BULLET.find(l.text.trim())?.groupValues?.get(1) ?: return null
        if (m[0] == '\u2014') return null
        val runs = before != null && before.x < l.x + 1.5f && !ENDED(before.text) && before.right + need(l) > before.edge - 1.5f && before.setIn == l.setIn
        if (m[0] in "\u2013-*" && near.none { it !== l && it.column == l.column && abs(it.x - l.x) < 1.5f && it.text.trim().startsWith(m) }) return null
        // (a letter with a stop is an item's where the ones beside it count on: else it is a word cut short, "v. Berg", "p. 12")
        if (m.length == 2 && m[0].isLetter() && m[1] == '.' && m[0] !in "ai" && near.none { it !== l && it.text.trim().let { t -> t.length > 2 && t[1] == '.' && abs(t[0] - m[0]) == 1 } }) return null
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
        fun boxes() { while (waiting.isNotEmpty()) { val (pi, ls) = waiting.removeAt(0); onPage(pi) { val f = Flow(ArrayList(), true); val (tables, taken) = tables(pi, ls)
            for ((k, l) in ls.withIndex()) { tables[l]?.let { f.out += it; f.prev = null; if (it is Image && it.pic.wall) f.cur = null }; if (l !in taken) feed(l, ls.getOrNull(k + 1), pi, f, ls) {} }
            for (t in f.out) (t as? Text)?.boxed = true
            // a box cut by the page's edge goes on in the box at the next page's head
            val a = out.lastOrNull { it is Text && it.boxed } as? Text; val b = f.out.firstOrNull() as? Text
            if (a != null && b != null && a.kind == b.kind && b.kind in setOf(Kind.PARA, Kind.QUOTE) && a.lines.last().page == pi - 1 && !ENDED(a.plain) && b.plain.trim().first().isLowerCase()) {
                a.breaks += a.lines.size to pi; a.lines += b.lines; f.out.removeAt(0) }
            out += f.out } } }
        for ((pi, p) in pages.withIndex()) onPage(pi) {
            main.prev = null
            var counted = 0
            val lastNote = (out.lastOrNull { it is Text && it.kind == Kind.NOTE } as? Text)?.takeIf { it.page == pi - 1 }; val openNote = lastNote?.takeIf { it.plain.trimEnd().last() !in ".!?\u201D\")" }
            val tails = p.lines.groupBy { it.column }.mapNotNull { (c, ls) -> noteStart(p, ls, openNote != null, lastNote?.lines?.last()?.size)?.let { c to it } }.toMap()
            val inNotes = HashSet<Int>()
            val (tables, inTable) = tables(pi, p.lines.let { all -> if (tails.isEmpty()) all else { val on = HashSet<Int>(); all.filter { l -> if (tails[l.column] === l) on += l.column; l.column !in on } } })
            val at = p.lines.withIndex().associate { (k, l) -> l to k }
            for (l in p.order) {
                val a = l.area
                if (a != null) { when (a.kind) {
                    PdfAreas.Kind.FIGURE -> { val pic = p.pic[a] ?: continue; out += Image(pi, pic); main.prev = null; if (pic.wall) { main.cur = null; main.through = null } }
                    PdfAreas.Kind.FRAME -> { if (main.cur?.plain?.trimEnd()?.endsWith(':') == true) main.cur = null; waiting += pi to p.apart.getValue(a); main.prev = null }
                    PdfAreas.Kind.TABLE -> { val ls = p.apart.getValue(a); val g = grid(pi, ls, a); if (g != null) out += g else waiting += pi to ls; main.prev = null } }
                    continue }
                val k = at[l] ?: continue
                tables[l]?.let { out += it; main.prev = null; if (it is Image && it.pic.wall) { main.cur = null; main.through = null } }
                if (l in inTable) continue
                if (tails[l.column] === l) inNotes += l.column
                if (l.column in inNotes) { for (l in severally(l)) {
                    if (l.text.isBlank()) continue
                    val last = out.lastOrNull { it is Text && it.kind == Kind.NOTE } as? Text
                    // (a line within a note may begin with a year or a page: a number that is not raised must count on)
                    val sign = note(l)?.takeIf { l.x < l.margin + l.size * 3 || tails[l.column] === l }; val n = sign?.toIntOrNull()
                    if (sign != null && (n == null || raised(l) || counted == 0 || n == counted + 1 || last != null && last.page == pi && last.lines.last().let { b -> ENDED(b.text) && b.right + need(l) < b.edge - 1.5f }) || last == null || last.page != pi && last !== lastNote) { out += Text(pi, arrayListOf(l), Kind.NOTE); if (n != null) counted = n } else last.lines += l }
                    continue
                }
                feed(l, p.lines.getOrNull(k + 1)?.takeIf { it.column !in inNotes && tails[it.column] !== it }, pi, main, p.lines, ::boxes)
            }
        }
        boxes()
        return out
    }

    private fun Char.isDigitLike() = isDigit() || category == CharCategory.OTHER_NUMBER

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
            // ("2. The specifics of Sections", in bold, where the book has sections 2.1, 2.2: chapter 2, not a list's item)
            ?: CHAPTERED.find(text)?.groupValues?.get(1)?.takeIf { it in chaptered && l.bold && text.length < 160 && !text.endsWith('.') && !DOTS.containsMatchIn(text) && l.gaps == 0 }
        // an item that counts on from the open one is the next, however the line before it ended
        val counts = cur?.takeIf { it.kind == Kind.ITEM }?.sign?.let { a -> val b = BULLET.find(text)?.groupValues?.get(1); val n = a.filter { it.isDigit() }.toIntOrNull(); if (b != null && n != null && b.filter { it.isDigit() }.toIntOrNull() == n + 1 && b.last() == a.last()) b else null }
        val sign = counts ?: sign(l, f.prev?.takeIf { gap != null && gap < lead * 1.45f }, lines)
        val named = sign != null && l in named
        // one line in typewriter letters that the paragraph before runs into (an address in a list of books) is that paragraph's
        val within = l.mono && l.gaps == 0 && below?.mono != true && f.prev?.let { p -> !p.mono && p.code == null && gap != null && gap > 0 && gap < lead * 1.3f && !ENDED(p.text) && p.right + need(l) > p.edge - 1.5f } == true
        val kind = when {
            !f.inBox && (number != null || named || sign == null && headLike(l, f.prev?.takeIf { it.column == l.column }, below, gap)) -> Kind.HEAD
            l.code != null || l.mono && !within -> Kind.CODE
            l.gaps >= 1 && (sign == null || PAGE.matches(l.text.substringAfterLast('\t').trim())) || DOTS.containsMatchIn(text) -> Kind.ROW
            sign != null -> Kind.ITEM
            CAPTION.find(text)?.let { m -> text.substring(m.range.last + 1).let { it.isBlank() || NAMED.containsMatchIn(it) } } == true && (gap == null || gap > lead * 1.2f || out.lastOrNull() is Image || l.size < body * 0.95f) -> Kind.CAPTION
            l.setIn == 2 -> Kind.VERSE
            l.setIn == 1 -> Kind.QUOTE
            centred(l, below, f.prev) -> Kind.CENTER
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
            before.goes != null && kind != Kind.CODE -> before.goes!!
            c.kind == Kind.HEAD -> (kind == Kind.HEAD || full) && number == null && gapNow != null && gapNow > 0 && gapNow < l.size * 1.75f && abs(before.size - l.size) < 0.6f && before.bold == l.bold && before.italic == l.italic &&
                c.lines.size < 5 && !LABEL.matches(c.plain)
            kind == Kind.HEAD -> false
            caption -> true
            kind == Kind.CAPTION || c.kind == Kind.CAPTION && (gapNow == null || gapNow < 0) -> false
            c.kind == Kind.CODE -> kind == Kind.CODE && (gapNow == null || gapNow < lead * 2.2f)
            // in an index only pages go on ("138, 141"), and what broke off before them
            l.entry && before.entry && kind != Kind.HEAD && c.kind != Kind.HEAD -> { val e = before.text.trimEnd().last(); val deeper = l.column == before.column && l.x > c.lines[0].x + body * 0.5f
                if (text.first().isDigit()) e in ",;\u2013" || deeper else deeper && !e.isDigit() && !ended && (full || e in ",;") }
            // an index's entry ("frost, 3, 12") is whole when a name follows it; so is a letter in bold over the entries
            ENTRY.matches(c.plain.trim()) && text.first().isLetter() || c.lines.size == 1 && before.bold && !l.bold && before.chars < 3 -> false
            // so is a line that begins with a figure under one that did ("2 tbsp oil", "150 g flour"): things counted out, one a line
            c.lines.size == 1 && c.kind != Kind.ITEM && c.plain.trim().first().isDigitLike() && text.first().isDigitLike() && before.text.trimEnd().last() !in ",;" -> false
            // a line set to the right (a date, a signature) stands by itself
            c.lines.size == 1 && before.x - before.margin > (before.side - before.margin) * 0.3f && l.x < before.x - body || !l.hang && l.x - l.margin > (l.side - l.margin) * 0.3f && l.right > l.edge - 3 && l.x > before.x + body -> false
            // a line of the printed contents ends with its page
            DOTS.containsMatchIn(before.text.trim()) -> false
            // a list set with hanging indents: its lines that go on are the ones set in furthest, everything else begins the next
            l.hang -> (l.x > l.deep - 2.5f || full && !ended && indent > body * 0.5f && abs(before.x - l.x) < 2) && (gapNow == null || gapNow < reach(l)) && abs(before.size - l.size) < 0.6f
            c.kind == Kind.VERSE || kind == Kind.VERSE -> c.kind == kind && (if (gapNow == null || gapNow < 0) !ended else gapNow < apartFrom)
            kind == Kind.CODE || kind == Kind.ITEM || kind == Kind.ROW || c.kind == Kind.ROW -> false
            abs(before.size - l.size) > body * 0.12f && !(lower && full) -> false
            c.kind == Kind.ITEM -> { val first = c.lines.first(); val hung = c.lines.getOrNull(1)?.takeIf { it.x > first.x + 2 }?.x
                if (gapNow == null || gapNow < 0) (full || lower && !ended) && (kind == Kind.PARA || kind == Kind.QUOTE || kind == Kind.CENTER) && (indent > body * 0.5f || first.x < first.left + 2 && !ended)
                else gapNow < reach(l) && l.x >= first.x - 1f && (if (hung != null) l.x > hung - 3 else l.x > first.x + body * 0.4f && (full || lower || !ended || abs(l.x - first.second) < 2.5f) || full && (lower || !ended || first.second < first.x + body * 0.4f)) }
            c.kind == Kind.QUOTE && kind != Kind.QUOTE || kind == Kind.QUOTE && c.kind != Kind.QUOTE -> (gapNow == null || gapNow < 0) && !ended && (full || lower) && abs((before.x - before.margin) - (l.x - l.margin)) < 2.5f
            // over the page's or the column's edge
            gapNow == null || gapNow < 0 -> c.kind != Kind.CENTER && kind != Kind.CENTER && (lower || before.text.trimEnd().endsWith('-') || full && !ended) && indent < body * 2.5f || full && (!even || roomy <= setIn || !ended || before.right > before.edge - 2.5f) && indent < body * 0.6f && c.kind == kind
            // (a raised number, a tall sign can push a line down: a sentence that is not ended goes on over a little room)
            gapNow > reach(l) -> gapNow < lead * 1.8f && full && lower && !ended && kind == Kind.PARA && abs(l.x - (if (c.lines.size > 1) before.x else l.left)) < 1.5f
            c.kind == Kind.CENTER -> false
            kind == Kind.CENTER -> full && lower
            // an item goes on set in, unless the line under it is back at the margin: then a paragraph of the text begins here
            c.lines.size == 1 && !l.hang && hung(null, before, l) && !(below != null && below.y - l.y < apartFrom && below.x < l.x - body * 0.5f && ended) || c.lines.size > 1 && hung(null, c.lines[0], c.lines[1]) && c.lines.drop(1).all { abs(it.x - l.x) < 2 } -> true
            // the first line set in: a paragraph begins, unless the whole one stands there
            indent > body * 0.7f -> full && (lower && indent < body * 0.9f && before.x - before.left < body * 0.5f || abs(before.x - l.x) < 2 && (c.lines.size >= 2 && c.lines.all { abs(it.x - l.x) < 2 } || !ended || abs(indent - this.indent) > 2.5f))
            // the first line set out (a bibliography): a line back at the margin starts the next
            c.lines.size >= 2 && c.lines[0].x < c.lines[1].x - body * 0.7f && l.x < c.lines[1].x - body * 0.7f -> false
            !full -> lower && !ended
            else -> true
        }
        if (join) { if (c!!.lines.last().page != pi) c.breaks += c.lines.size to pi; c.lines += l; f.cur = c; if (open != null) f.through = c }
        else { boxes(); f.cur = Text(pi, arrayListOf(l), kind, number = number, sign = sign?.takeIf { kind == Kind.ITEM }).also { it.room = gap != null && gap > lead * 1.7f && kind == Kind.PARA && cur?.kind == Kind.PARA }; out += f.cur!!; f.through = null }
        f.prev = l
    }

    /** Short notes printed one after another on one line ("3 Nagel.   4 Levine."): a raised number after a wide gap begins the next. */
    private fun severally(l: Line): List<Line> {
        val at = l.spans.indices.filter { i -> i > 0 && l.spans[i].sup && NOTED.matches(l.spans[i].text.trim()) && l.spans.take(i).last { it.text.isNotEmpty() }.text.endsWith('\t') }
        if (at.isEmpty() || !raised(l)) return listOf(l)
        return (listOf(0) + at + l.spans.size).zipWithNext { a, z -> Line(l.page, l.x, l.right, l.y, l.size, l.spans.subList(a, z), 0).also { it.left = l.left; it.edge = l.edge; it.column = l.column; it.margin = l.margin; it.side = l.side } }
    }

    /** What stands at a page's head without being its text: pictures, tables, captions, and small print on this page (a source under a figure). */
    private fun floats(it: Item, page: Int) = it is Image && !it.pic.wall || it is Grid || it is Text && (it.kind == Kind.NOTE || it.kind == Kind.CAPTION || it.page == page && it.lines.first().size < body * 0.93f)

    /** The number or star a note begins with; whatever follows one that is raised. */
    private fun note(l: Line): String? = l.spans.firstOrNull { it.text.isNotBlank() }?.takeIf { it.sup }?.let { NOTED.find(it.text.trim())?.value } ?: NOTE.find(l.text.trim())?.groupValues?.get(1)
    private fun raised(l: Line) = l.spans.firstOrNull { it.text.isNotBlank() }?.sup == true

    /**
     * The first line of a column's footnotes: small letters to its foot, beginning with a number or a star,
     * or ([goesOn]) the rest of the note the page before broke off.
     */
    private fun noteStart(p: Page, ls: List<Line>, goesOn: Boolean, /** The size of a note on the page before. */ like: Float? = null): Line? {
        var i = ls.size; var first: Line? = null
        // of one size to the column's foot (a small table above them is no note), and begun at the column's margin (a line
        // set in the middle under the writers' names says where they work)
        val small = ls.lastOrNull()?.size ?: return null
        while (i > 0 && ls[i - 1].size < body * 0.93f && abs(ls[i - 1].size - small) < 0.6f) { i--; if (note(ls[i]) != null && (ls[i].x < ls[i].left + ls[i].size * 3 || i == ls.size - 1 && raised(ls[i])) && (raised(ls[i]) || !row(ls[i]))) first = ls[i] }
        // small lines under a sentence that breaks off are none of the text: the note of the page before goes on, though it had ended a sentence there
        val goesOn = goesOn || first == null && like != null && abs(small - like) < 0.3f && i in 1 until ls.size && ls[i - 1].let { it.size >= body * 0.93f && it.chars > 25 && !it.bold && it.text.trimEnd().last().let { e -> e.isLetterOrDigit() || e in ",-" } } && ls[i].y - ls[i - 1].y > lead * 1.1f
        if (goesOn && i < ls.size && first !== ls[i] && ls[i].column == p.lines.first { it.size < body * 0.93f }.column) first = ls[i]
        // something of the body's size stands above them: in this column, or over notes that run across all columns
        // a footnote has its number raised in the text of its page, or a short rule over it; a chapter of notes has neither
        if (first != null && !goesOn) { val n = note(first)
            val ruled = PdfAreas.level(p.ink).any { it[0] < first.y && it[0] > first.y - first.size * 3f && it[2] > first.x && it[1] < first.x + 20 }
            if (!ruled && p.order.none { l -> l.area == null && l.y < first.y + 1 && l.spans.any { it.sup && n in it.text.trim().split(',', ';').map(String::trim) } }) return null }
        return first?.takeIf { f -> (i > 0 || p.lines.any { it.y < f.y && it.size >= body * 0.93f }) }
    }

    // ── words ───────────────────────────────────────────────────────────────

    private fun mark(s: Span, t: String): String {
        var h = esc(t)
        if (s.mono) h = "<code>$h</code>"; if (s.bold) h = "<b>$h</b>"; if (s.italic) h = "<i>$h</i>"; if (s.sup) h = if (TWO_NOTES.matches(t.trim())) t.trim().replace(Regex("[^,; ]+|[,;] ?")) { "<sup>${it.value}</sup>" } else "<sup>$h</sup>"; if (s.sub) h = "<sub>$h</sub>"
        if (s.web != null) h = "<a href=\"${esc(s.web)}\">$h</a>"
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
            // an address goes on where the line ended; a dash that touches its word touches the next one too
            else if (l.spans.lastOrNull { it.text.isNotBlank() }?.web?.let { w -> w == next.spans.firstOrNull { it.text.isNotBlank() }?.web && end.takeLastWhile { !it.isWhitespace() }.let { it.length > 3 && it in w } } == true) glue = ""
            else if (next.text.trimStart().let { it.length > 1 && it[0] == '\u2014' && !it[1].isWhitespace() } || end.length > 1 && !end[end.length - 2].isWhitespace() && (end.last() == '\u2014' || end.last() in "-\u2010\u2013" && (!end[end.length - 2].isLetter() || next.text.trimStart().firstOrNull()?.isDigit() == true))) glue = ""
            else if (end.length > 1 && end.last() in "-\u2010\u00AD" && end.trimEnd('-', '\u2010', '\u00AD').lastOrNull()?.isLetter() == true) {
                val b = next.text.trimStart()
                if (b.isNotEmpty() && b.first().isLetter()) {
                    glue = ""
                    val a = end.trimEnd('-', '\u2010', '\u00AD').takeLastWhile { it.isLetter() }; val z = b.takeWhile { it.isLetter() }
                    val whole = words[(a + z).lowercase()] ?: 0; val parted = words[("$a-$z").lowercase()] ?: 0
                    // the book itself says how it writes the word; unsaid, one of two whole words keeps its hyphen, and any other was only cut
                    val two = a.length > 2 && z.length > 2 && a.lowercase() in words && z.lowercase() in words
                    val with = whole == 0 && z in AND && (z.length > 2 || a.lowercase() in words)
                    // ("c'est-à-dire", "t-il": the word had a hyphen before this one already)
                    val chain = whole == 0 && end.trimEnd('-', '\u2010', '\u00AD').dropLast(a.length).lastOrNull() == '-' && (a.length < 3 || z.lowercase() in words)
                    val cut = end.last() == '\u00AD' || '\u00AD' in end.takeLast(2) || whole > parted || whole == parted && z.first().isLowerCase() && !two && !with && !chain
                    // ("Ein- und Ausfuhr")
                    if (!cut && with) glue = " "
                    if (cut) { val last = spans.indexOfLast { it.text.isNotBlank() }; spans = spans.take(last) + spans[last].let { it.with(it.text.trimEnd().trimEnd('-', '\u2010', '\u00AD')) } }
                    else { val last = spans.indexOfLast { it.text.isNotBlank() }; spans = spans.take(last) + spans[last].let { it.with(it.text.trimEnd()) } }
                }
            }
            for (s in spans) sb.append(mark(if (plainBold) Span(s.text, false, s.italic, s.mono, s.sup, s.sub, s.web) else s, s.text))
            sb.append(glue)
        }
        return sb.toString().replace("</b><b>", "").replace("</i><i>", "").replace("</b> <b>", " ").replace("</i> <i>", " ").replace(Regex(" *\t[ \t]*"), "\t").replace(Regex(" {2,}"), " ").trim()
    }

    private fun trimStart(s: List<Span>): List<Span> { val i = s.indexOfFirst { it.text.isNotBlank() }; return if (i < 0) s else listOf(s[i].with(s[i].text.trimStart())) + s.drop(i + 1) }

    // ── putting it together ─────────────────────────────────────────────────

    /** Null where the reading of more pages failed than were known to: it is to be done again without them. Nothing is written before that is known. */
    private fun make(): Result? {
        val n = given.size; val known = failed.size
        var letters = 0
        val sizes = HashMap<Int, Int>()
        // a page that cannot be read is shown as it looks: never an empty one, never left out in silence
        val unread = HashSet(failed)
        val read = given.mapIndexed { i, p -> if (i in unread) PdfPage(p.width, p.height, emptyList(), turned = true) else p }
        webs = List(n) { i -> runCatching { pdf.links(i) }.getOrDefault(emptyList()).filter { it.uri?.let { u -> WEB.containsMatchIn(u) } == true } }
        val drawnOn = read.flatMap { p -> p.images.map { it.key }.distinct() }.groupingBy { it }.eachCount()
        val scanned = read.count { p -> p.images.any { it.w * it.h > p.width * p.height * 0.75f } }
        // letters that stand another way than the page is shown (a table printed sideways) are not set anew: the page's picture stands in the text
        val gone = read.withIndex().map { (i, p) -> i in unread || p.turned && p.glyphs.count { it.text.isNotBlank() } > 20 }.toMutableList()
        val body0 = read.flatMap { p -> p.glyphs.filter { it.text.isNotBlank() } }.groupingBy { it.size }.eachCount().maxByOrNull { it.value }?.key ?: 10f
        val capsOf = ArrayList<List<FloatArray>>(); val had = IntArray(n); val hidden = IntArray(n)
        val apartOf = ArrayList<Map<PdfAreas.Area, List<List<Piece>>>>(); val picsOf = ArrayList<Map<PdfAreas.Area, PdfImage?>>()
        val rowsOf = read.withIndex().map { (i, p) -> onPage(i) {
            if (p.turned) { capsOf += emptyList<FloatArray>(); picsOf += emptyMap<PdfAreas.Area, PdfImage?>()
                apartOf += emptyMap<PdfAreas.Area, List<List<Piece>>>()
                return@onPage if (gone[i]) listOf(listOf(Piece(emptyList(), 0f, 1f, PdfAreas.Area(PdfAreas.Kind.FIGURE, 0f, 0f, p.width, p.height)))) else emptyList() }
            var gs = clean(p); capsOf += caps.toList(); had[i] = gs.sumOf { g -> g.text.count { it.isLetterOrDigit() } }
            // pictures: never the page itself (a scan with its words laid over it), never what stands on every page
            val pics = together(i, p.images).filter { im -> im.w * im.h < p.width * p.height * (if (scanned > n / 2 || had[i] > 200) 0.6f else 2f) && (drawnOn[im.key] ?: 0) <= max(3, n / 8) }
            val areas = PdfAreas.find(p, gs, pics); val parts = LinkedHashMap<PdfAreas.Area, List<List<Piece>>>(); val own = HashMap<PdfAreas.Area, PdfImage?>()
            for (a in areas) {
                val (mine, rest) = gs.partition { a.holds(it) }; gs = rest
                pics.filter { it.x + it.w / 2 in a.x..a.r && it.y + it.h / 2 in a.y..a.b }.let { on -> a.lost = on.any { it.lost }; a.bare = a.lost && on.all { it.lost } && mine.all { it.text.isBlank() } && p.ink.none { it.x + it.w / 2 in a.x..a.r && it.y + it.h / 2 in a.y..a.b } }
                if (a.kind == PdfAreas.Kind.FIGURE) { hidden[i] += mine.sumOf { g -> g.text.count { it.isLetterOrDigit() } }
                    // one picture with no words on it is taken as it lies in the file
                    own[a] = pics.firstOrNull { !it.lost && mine.none { g -> g.text.isNotBlank() } && abs(it.x - a.x) < 2 && abs(it.y - a.y) < 2 && abs(it.x + it.w - a.r) < 2 && abs(it.y + it.h - a.b) < 2 } }
                else parts[a] = rows(mine)
            }
            apartOf += parts; picsOf += own
            // each stands among the rows where it begins
            (rows(gs) + areas.map { a -> listOf(Piece(emptyList(), a.y + body0 * 0.4f, 1f, a)) }).sortedBy { it[0].y }
        }.orEmpty() }
        if (failed.size > known) return null
        for (i in 0 until n) onPage(i) {
            val p = read[i]
            var lines = ordered(i, rowsOf[i])
            var inside: Map<PdfAreas.Area, List<Line>> = apartOf[i].mapValues { (a, r) -> if (a.kind == PdfAreas.Kind.TABLE) { val c = ++columnCount; r.map { line(i, it).also { l -> l.column = c; l.row = it } } } else ordered(i, r) }
            for (c in capsOf[i]) for (l in lines) if (l.y > c[2] + 1f && l.y < c[3] && l.x > c[0] && l.x < c[1]) l.x = c[0]
            // letters that say nothing (the file names them wrongly) are not a text: the page is its picture
            if (!gone[i] && nonsense(lines + inside.values.flatten())) { gone[i] = true; unread += i; had[i] = 0; hidden[i] = 0; inside = emptyMap()
                lines = ordered(i, listOf(listOf(Piece(emptyList(), 0f, 1f, PdfAreas.Area(PdfAreas.Kind.FIGURE, 0f, 0f, p.width, p.height))))) }
            for (l in lines + inside.values.flatten()) { letters += l.chars; sizes.merge((l.size * 2).roundToInt(), l.chars, Int::plus) }
            pages += Page(p.width, p.height, lines, inside, p.ink).also { q -> q.had = had[i]; q.pictured = hidden[i]
                for (l in lines) l.area?.takeIf { it.kind == PdfAreas.Kind.FIGURE }?.let { a -> val im = picsOf[i][a]
                    q.pic[a] = when { gone[i] -> Pic(i, 0f, 0f, p.width, p.height, i in unread, given[i].images.any { it.lost && it.w * it.h > p.width * p.height * 0.02f }) { pdf.picture(i, 1400) }
                        a.bare -> Pic(i, a.x, a.y, a.r - a.x, a.b - a.y) { null }
                        im != null -> Pic(i, a.x, a.y, a.r - a.x, a.b - a.y, bytes = im.bytes)
                        else -> { val x = (a.x - 3).coerceAtLeast(0f); val y = (a.y - 3).coerceAtLeast(0f); val w = min(a.r + 3, p.width) - x; val h = min(a.b + 3, p.height) - y; Pic(i, x, y, w, h, lost = a.lost) { pdf.part(i, x, y, w, h, 1400) } } } } }
        }
        if (failed.size > known) return null
        body = (sizes.maxByOrNull { it.value }?.key ?: 20) / 2f
        about()
        // few words are still words: only where most pages are pictures, drawings or not to be read is there no book in it
        val bare = read.withIndex().count { (i, p) -> gone[i] || p.ink.size > 40 || p.images.any { it.w * it.h > p.width * p.height * 0.4f } }
        if (letters == 0 || letters < n * 25 && bare * 2 >= n) { scan(); return Result.SCAN }
        // a scan whose words were read off its pictures so badly that they cannot be read again: its pages say more
        if (scanned * 2 > n && misread()) { scan(); return Result.SCAN }
        // (how large a scan's letters are was measured, line by line and never quite alike: a line has the size most lines close round it have, and what is near the text's size is the text's)
        if (scanned * 2 > n) for (p in pages) for (c in p.lines.groupBy { it.column }.values + p.apart.values) c.map { l -> c.filter { it.area == null && abs(it.y - l.y) < body * 8 && abs(it.size - l.size) < l.size * 0.25f }.map { it.size }.sorted().let { if (it.isEmpty()) l.size else it[it.size / 2] } }
            .forEachIndexed { i, s -> c[i].size = if (s in body * 0.8f..body * 1.12f) body else s }
        undress()
        leads()
        edges()
        chaptered = pages.flatMap { it.lines }.filter { it.bold || it.size > body * 1.05f }.mapNotNull { SECTION.find(it.text.trim())?.groupValues?.get(1)?.substringBefore('.') }.toSet()
        named = named()
        // (the two halves of a word cut at a line's end are no words)
        for ((i, p) in pages.withIndex()) onPage(i) { var half = false; for (l in p.lines + p.apart.values.flatten()) { val t = l.text.trim(); val cut = t.lastOrNull()?.let { it in "-\u2010\u00AD" } == true
            val all = WORD.findAll(t).toList(); for ((k, x) in all.withIndex()) if (!(half && k == 0 || cut && k == all.size - 1)) x.value.lowercase().let { t -> words.merge(t, 1, Int::plus); if ('-' in t) words.merge(t.substringAfterLast('-'), 1, Int::plus) }; half = cut } }
        // a first page that is only the title is the cover, and the cover is shown
        val front = pages[0].had < 350 && pages[0].lines.none { it.mono || it.chars > 50 } && n > 3
        val all = whole(items()).let { l -> if (front) l.filter { it.page > 0 } else l }
        if (failed.size > known) return null
        cover()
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
    /**
     * Whether a scan's words are mostly guesses. Where the machine that read it was not sure, it put signs that no
     * language writes within a word or before one ("~hand", "Lor:e", "w1t~ou1"). That asks for no list of words, and a book in
     * any script reads well by it: a good scan has one word in fifty like that, one that cannot be read has one in three.
     */
    private fun misread(): Boolean {
        var all = 0; var bad = 0
        for (p in pages) for (l in p.lines) for (w in l.text.split(' ', '\t')) { if (w.none { it.isLetter() }) continue; all++
            if (w.indices.any { i -> i < w.length - 1 && w[i + 1].isLetter() && (w[i] in GUESSED && !(i == 0 && w[i] in "([{\"") || i > 0 && w[i].isDigit() && w[i - 1].isLetter()) }) bad++ }
        return all > 100 && bad * 5 > all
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
                PdfImage(x, y, w, h, s.joinToString { it.key }, s.all { it.lost }) { pdf.part(page, x, y, w, h, 1400) ?: s.maxByOrNull { it.w * it.h }!!.bytes() }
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
    private fun titlePage(): Page? = pages.take(8).filter { p -> p.lines.sumOf { it.chars } in 9..349 && p.lines.any { it.chars >= 2 } && p.lines.none { MATTER.matches(it.text.trim()) } }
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

    private fun cover() { w.file("img/cover.jpg", runCatching { pdf.picture(0, 900) }.getOrNull()?.takeIf { EpubWriter.extOf(it) != null } ?: ByteArray(0)).let { if (w.has(it)) w.cover = it } }

    private fun scan() {
        // nothing to set anew: the reader shows the pages themselves; this copy only carries the name, the cover and the contents
        cover(); w.fixed = true
        for (i in pages.indices) { w.part("part${i + 1}.xhtml", ""); w.pages += "${i + 1}" to "part${i + 1}.xhtml" }
        for (m in pdf.outline) if (m.title.isNotBlank() && m.page in pages.indices) w.contents += EpubWriter.Entry(m.title, "part${m.page + 1}.xhtml", m.depth)
    }

    private class Chap(val title: String?, val items: ArrayList<Item> = ArrayList())

    private fun build(all: List<Item>, front: Boolean) {
        val texts = all.filterIsInstance<Text>()
        // among the notes at the back, the line over each chapter's first note is a heading: the chapter's name
        var notes: Text? = null; val noteHeads = HashMap<Text, Text>()
        for ((i, t) in texts.withIndex()) {
            if (t.kind == Kind.HEAD && NOTES.matches(Fold.key(t.plain))) { notes = t; continue }
            val first = texts.getOrNull(i + 1)?.let { n -> n.sign ?: START.find(n.plain.trim())?.value }?.filter { it.isDigit() } == "1"
            // (a heading as large as the notes' own ends them)
            if (t.kind == Kind.HEAD && t.lines.maxOf { it.size } >= body * 1.17f && !(first && notes != null && t.lines.maxOf { it.size } < notes.lines.maxOf { it.size } * 0.95f)) { notes = null; continue }
            if (notes == null || !first || t.lines.size > 2 || t.plain.length > 120 || t.kind != Kind.HEAD && t.kind != Kind.CENTER && t.lines.any { !it.italic && !it.bold && it.size < body * 1.1f }) continue
            t.kind = Kind.HEAD; noteHeads[t] = notes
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
                fun fits(t: Text): Boolean { val k = Fold.key(t.plain); return k.isNotEmpty() && key.isNotEmpty() && t.plain.length < m.title.length * 2 + 30 && (k == key || k.contains(key) || k.length >= 4 && (key.endsWith(k) || t.kind == Kind.HEAD && t.page == m.page && key.startsWith("$k ")) || similar(k, key)) }
                val here = all.indices.filter { it >= from && all[it].page in m.page..m.page + 1 && all[it] is Text }
                // (a name with a formula in it is written another way in the outline: most of its words are enough for a heading)
                fun close(t: Text): Double { val x = key.split(' ').filter { it.length > 1 }.toSet(); val y = Fold.key(t.plain).split(' ').filter { it.length > 1 }.toSet(); return if (x.isEmpty()) 0.0 else x.intersect(y).size * 2.0 / (x.size + y.size) }
                // (an entry that says a chapter's number, name and writer in one begins where the first of them stands)
                val hit = here.firstOrNull { (all[it] as Text).let { t -> t.kind == Kind.HEAD && Fold.key(t.plain) == key } } ?: here.firstOrNull { (all[it] as Text).let { t -> t.kind == Kind.HEAD && fits(t) } } ?: here.firstOrNull { fits(all[it] as Text) } ?: here.filter { (all[it] as Text).let { t -> t.kind == Kind.HEAD && close(t) >= 0.5 } }.maxByOrNull { close(all[it] as Text) }
                val over = if (hit == null && all.none { it.page == m.page }) all.indexOfLast { t -> t is Text && t.breaks.any { it.second == m.page } }.takeIf { it >= from } else null
                val at = hit ?: over ?: here.firstOrNull { i -> all[i].page == m.page && m.y != null && (all[i] as Text).lines.first().y >= m.y - 2 } ?: all.indexOfFirst { it.page >= m.page }.let { if (it < 0) all.size - 1 else it }
                if (at < 0) continue
                cuts += Cut(at, m.title.replace(Regex("\\s+"), " ").trim(), m.depth, hit?.let { all[it] as Text }, m.page.takeIf { at == over }); from = at
            }
            for (c in cuts) c.item?.let { it.level = (c.depth + 1).coerceAtMost(5)
                // ("Chapter 3" and under it the chapter's name: one entry, one height)
                var j = c.at + 1; while (true) { val n = all.getOrNull(j++) as? Text ?: break; if (n.kind != Kind.HEAD || n.page != it.page || !" ${Fold.key(c.title)} ".contains(" ${Fold.key(n.plain)} ")) break; n.level = it.level } }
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
            val often = cuts.groupingBy { Fold.key(it.title) }.eachCount(); val top = cuts.filter { often.getValue(Fold.key(it.title)) < 3 }.minOfOrNull { it.depth }
            for (c in cuts) if (often.getValue(Fold.key(c.title)) >= 3 && c.depth == top) { c.depth++; c.item?.let { it.level = (it.level + 1).coerceAtMost(6) } }
            // the title page's big words are the book's name, not a chapter; nor is the writer's name
            val name = Fold.key(w.title); val by = w.authors.map { Fold.key(it) }
            cuts.filter { c -> all[c.at].page < 8 && Fold.key(c.title) in by }.let { if (it.size < cuts.size) cuts.removeAll(it.toSet()) }
            // the letters over an index's entries are no chapters
            cuts.filter { c -> c.title.length == 1 && c.title[0].isLetter() }.let { if (it.size > 2 && it.size < cuts.size) { cuts.removeAll(it.toSet()); for (c in it) c.item?.level = 0 } }
            // (but a chapter may be called as its book is, or nearly: the title has been said on a page before it, no louder one follows it, and its text begins under it)
            val said = name()?.get(0)?.page ?: if (front) 0 else Int.MAX_VALUE
            fun opened(at: Int) = all[at].page > said && all.drop(at + 1).takeWhile { it.page == all[at].page }.any { it is Text && it.kind == Kind.PARA && it.lines.size > 2 }
            if (name.isNotEmpty()) cuts.filter { all[it.at].page < 8 && similar(Fold.key(it.title), name) && !(opened(it.at) && (cuts.drop(cuts.indexOf(it) + 1).firstOrNull { o -> !MATTER.matches(o.title) }?.depth ?: it.depth) >= it.depth) }.let { if (it.size < cuts.size) cuts.removeAll(it.toSet()) }
            // a numbered section lies as deep under its chapter as its number has points
            var chapter = cuts.filter { it.item?.number == null }.minOfOrNull { it.depth } ?: 0
            for (c in cuts) {
                val n = c.item?.number
                if (n == null) { if (CHAPTER.containsMatchIn(c.title)) chapter = c.depth else if (MATTER.matches(c.title) && c.item !in noteHeads && c.depth > chapter && often.getValue(Fold.key(c.title)) < 3) { c.depth = chapter; c.item?.level = chapter + 1 } }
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
        // a page's notes stand after its text, so where a chapter begins on that page they are in the next chapter's file
        val used = HashMap<String, String>()
        /** A page and a number, and for every time it stands raised in that page's text: the note it means. */
        val meant = HashMap<Pair<Int, String>, List<String>>(); val met = HashMap<Pair<Int, String>, Int>()
        fun raisedIn(t: Text, h: String, each: (Pair<Int, String>, MatchResult) -> String) = RAISED.replace(h) { m -> each((PAGED.findAll(h.substring(0, m.range.first)).lastOrNull()?.groupValues?.get(1)?.toInt()?.minus(1) ?: t.page) to m.groupValues[1], m) }
        run {
            val notes = HashMap<Pair<Int, String>, ArrayList<String>>(); val asked = HashMap<Pair<Int, String>, Int>()
            chaps.forEachIndexed { k, c -> c.items.filterIsInstance<Text>().filter { it.kind == Kind.NOTE }.forEachIndexed { j, t -> note(t.lines[0])?.let { notes.getOrPut(t.page to it) { ArrayList() } += "n${k + 1}-${j + 1}" } } }
            if (notes.isNotEmpty()) for (t in texts) if (t.kind != Kind.NOTE && t.lines.any { l -> l.spans.any { it.sup } }) onPage(t.page) { raisedIn(t, html(t)) { on, m -> asked.merge(on, 1, Int::plus); m.value } }
            // in the order they stand in; a note that found no room on its page is the first of its number on the next
            for ((on, n) in asked) { val here = notes[on].orEmpty(); val over = (on.first + 1) to on.second; val next = notes[over].orEmpty()
                val before = asked[(on.first - 1) to on.second]?.let { it - (notes[(on.first - 1) to on.second]?.size ?: 0) }?.coerceIn(0, max(0, here.size - n)) ?: 0
                val mine = here.drop(before)
                meant[on] = if (mine.size == 1) List(n) { mine[0] } else mine + (if (mine.size < n) next.take(max(0, next.size - (asked[over] ?: 0)).coerceAtMost(n - mine.size)) else emptyList()) }
        }
        val shown = HashSet<Int>()
        chaps.forEachIndexed { k, c ->
            val sb = StringBuilder(if (k == 0 && given.count { it.unseen } * 2 > pages.size) "<p>$BY_MACHINE</p>" else ""); val notes = StringBuilder(); val here = "part${k + 1}.xhtml"
            val noteText = c.items.filterIsInstance<Text>().filter { it.kind == Kind.NOTE }
            fun linked(t: Text, h: String) = if (meant.isEmpty() && t !in ends) h else raisedIn(t, h) { on, m ->
                val id = meant[on]?.getOrNull(met.merge(on, 1, Int::plus)!! - 1)
                val end = if (id == null) ends[t]?.get(m.groupValues[1]) else null
                if (end != null) """<a href="${path.getValue(end)}#${end.id}">${m.value}</a>""" else if (id == null) m.value else { val first = id !in used; if (first) used[id] = here
                    """<a ${if (first) "id=\"b$id\" " else ""}href="${id.substringAfter('n').substringBefore('-').let { f -> if (f == "${k + 1}") "" else "part$f.xhtml" }}#$id">${m.value}</a>""" }
            }
            for (it in c.items) {
                if (it is Text && it.kind == Kind.NOTE) continue
                while (lastPage < it.page) { lastPage++; sb.append("<span id=\"pg-${lastPage + 1}\"></span>"); pagePath[lastPage] = "$here#pg-${lastPage + 1}" }
                if (it is Image) {
                    val b = runCatching { it.pic.bytes() }.getOrNull(); val ext = b?.let { EpubWriter.extOf(it) }
                    if (b != null && ext != null) sb.append("""<img src="${w.file("img/i${++pic}.$ext", b)}"/>""")
                    // (what is not there is said, and never left out in silence)
                    if (ext == null || it.pic.lost) sb.append("<p>$UNREAD</p>")
                    continue
                }
                if (it is Grid) { sb.append(it.html); continue }
                it as Text
                for ((_, p) in it.breaks) if (p > lastPage) { lastPage = p; pagePath[p] = "$here#pg-${p + 1}" }
                val id = it.id?.let { i -> " id=\"$i\"" }.orEmpty()
                if (it.room && breaksByRoom) sb.append("<hr/>")
                val head = it.level > 0 && it.lines.size <= 5 && (it.kind == Kind.HEAD || it.id != null && it.plain.length < 160)
                val from = sb.length
                onPage(it.page) { val h = linked(it, html(it, plainBold = head))
                when {
                    it.boxed && it.kind in setOf(Kind.PARA, Kind.QUOTE, Kind.CENTER, Kind.HEAD) -> sb.append("<blockquote$id><p>$h</p></blockquote>")
                    head -> sb.append("<h${it.level}$id>$h</h${it.level}>")
                    it.kind == Kind.HEAD -> sb.append("<p$id><b>$h</b></p>")
                    it.kind == Kind.CODE -> { val from = it.lines.minOf { l -> l.x }; val lead = it.lines.zipWithNext { a, b -> b.y - a.y }.filter { d -> d > 0 }.minOrNull() ?: 0f
                        sb.append("<pre$id>")
                        for ((k, l) in it.lines.withIndex()) {
                            if (k > 0) sb.append(if (l.y - it.lines[k - 1].y > lead * 1.6f) "\n\n" else "\n")
                            it.breaks.firstOrNull { b -> b.first == k }?.let { b -> sb.append("<span id=\"pg-${b.second + 1}\"></span>") }
                            sb.append(" ".repeat(if (l.code != null) 0 else ((l.x - from) / (if (l.pitch > 0) l.pitch else l.size * 0.6f)).roundToInt().coerceIn(0, 200))).append(esc((l.code ?: l.text).replace("\t", "  ")))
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
                } } ?: run { sb.setLength(from); if (shown.add(it.page)) runCatching { pdf.picture(it.page, 1400) }.getOrNull()?.let { b -> EpubWriter.extOf(b)?.let { ext -> sb.append("<p$id></p><img src=\"${w.file("img/i${++pic}.$ext", b)}\"/>") } } }
            }
            noteText.forEachIndexed { j, t ->
                val nid = "n${k + 1}-${j + 1}"; val sign = note(t.lines[0]).orEmpty()
                val h = html(t); val rest = dropStart(h.replace(Regex("^<sup>([^<]*)</sup>"), "$1"), sign).replace(Regex("^[.)]\\s*"), "")
                notes.append("<p id=\"$nid\">").append(if (nid in used) "<a href=\"${used.getValue(nid).let { if (it == here) "" else it }}#b$nid\">${esc(sign.ifEmpty { "*" })}</a> " else esc(sign) + " ").append(rest).append("</p>")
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
        // (the contents stand before what they name, or at the book's end)
        val hit = cuts.filter { (n, at) -> all[at].page != t.page && bare(n).let { it == k || similar(it, k) } }.let { h -> h.firstOrNull { all[it.second].page > t.page } ?: h.firstOrNull() }?.second?.let { all[it] } as? Text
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
        /** A formula's number at the edge. */
        private val COUNTED = Regex("\\t\\(?[0-9]{1,3}([.\\u2013-][0-9]{1,3})*[a-z]?\\)\\s*$")
        private const val LARGE = "\u2211\u220F\u222B\u222C\u222E\u221A\u22C3\u22C2"
        private const val DOT = ".\u2026\u00B7"
        private val WEB = Regex("^(https?|mailto|ftp):", RegexOption.IGNORE_CASE)
        private val NOTE = Regex("""^([0-9]{1,3}|[*\u2217\u2020\u2021\u00A7\u00B6]{1,3})(?=[\s.)\u00A0\p{Lu}\u201C\u201E\u00AB\u2018"(])""")
        private val NOTED = Regex("^([0-9]{1,3}|[*\u2217\u2020\u2021\u00A7\u00B6]{1,3})$")
        private val BULLET = Regex("""^([\u2022\u25CF\u25AA\u2751\u25A1\u2713\u25E6\u2023\u25A0\u25BA\u2013\u2014\u00B7\-*](?=\s)|\(?[0-9]{1,3}[.)](?=\s)|\(?[a-z][.)](?=\s)(?!\s\p{L}{1,2}\.)|\([ivx]{1,5}\)|\[(?=[^\]]*[0-9+*])[0-9A-Za-z+*]{1,8}\](?=\s))""")
        private val CAPTION = Regex("""^(fig(ure|\.)?|table|tab\.|chart|plate|map|box|abb(ildung|\.)?|tabelle|tableau|figura|tabla|\u56F3|\u8868)\s*[0-9IVX]+""", RegexOption.IGNORE_CASE)
        private val FIGURE = Regex("""^(fig(ure|\.)?|chart|plate|map|abb(ildung|\.)?|figura|\u56F3)\s*[0-9IVX]+([.:)\s\u2013\u2014-]|$)""", RegexOption.IGNORE_CASE)
        private val HEADWORD = Regex("""^(chapter|part|book|appendix|act|canto|kapitel|teil|chapitre|partie|cap\u00EDtulo|parte|capitolo)\s+([0-9]+|[ivxlc]+|[a-z]+)\.?:?$|^(one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|thirteen|fourteen|fifteen|sixteen|seventeen|eighteen|nineteen|(twenty|thirty|forty|fifty)([- ](one|two|three|four|five|six|seven|eight|nine))?)$|^\u7B2C.{1,6}[\u7AE0\u56DE\u90E8\u8A71\u7DE8].{0,24}$|^(prologue|epilogue|preface|foreword|introduction|afterword|acknowledge?ments|contents|bibliography|references|index|glossary|vorwort|inhalt|literatur|pr\u00E9face|avant-propos|abstract|conclusion|notes)$""", RegexOption.IGNORE_CASE)
        /** A heading that is only a label for the name under it: "Chapter 3", "Part Two", "3", "IV". */
        /** The parts every book names the same way: never below a chapter. */
        private val MATTER = Regex("^(" + HEADWORD.pattern.substringAfterLast("|^(").substringBefore(")$") + ")$", RegexOption.IGNORE_CASE)
        private val ROMAN_ONLY = Regex("^[0-9]{1,3}\\.?$|^[IVXLC]{1,7}\\.?$")
        private val LABEL = Regex(HEADWORD.pattern.substringBefore("|^\\u7B2C") + "|" + ROMAN_ONLY.pattern, RegexOption.IGNORE_CASE)
        private val CHAPTER = Regex("^([0-9]{1,3}\\.?\\s|[IVXLC]{1,7}\\.?\\s|(chapter|kapitel|chapitre|cap\\u00EDtulo|capitolo)\\s)", RegexOption.IGNORE_CASE)
        /** "7/96", as a browser prints it: page 7 of 96. */
        private val OF = Regex("^([0-9]{1,4})/[0-9]{1,4}$")
        private val KEYED = Regex("^([\\w./*\"'-]+:( ([\\[{\"'|>&#].*|\\S+( \\S+){0,2}))?|- .+|#.*|\\[\\.\\.\\.\\])$")
        private val CHAPTERED = Regex("^([0-9]{1,2})\\.?\\s+\\p{Lu}")
        private val NUMBERED_NAME = Regex("^([0-9]{1,2})\\.\\s+(?=.*\\p{L})")
        private val SECTION = Regex("^([0-9]{1,2}(?:\\.[0-9]{1,2}){1,4})\\.?\\s+\\p{Lu}")
        /** A printed contents' line: dots that lead to a page's number. */
        private val DOTS = Regex("(?:[.\\u2026\\u00B7] ?){4,}\\s*([0-9]{1,4}|[ivxlc]{1,7})$")
        /** What follows "Figure 3" in a caption, and not in a sentence that begins with those words: its name. */
        private val NAMED = Regex("^(\\.[0-9]+)*[.:)]?\\s+[\\p{Lu}\\u2018\\u201C\"(0-9]|^(\\.[0-9]+)*[.:]?\\s*$")
        private val NUMBERED = Regex("^[0-9IVX]{1,4}[.)]?\\s+\\p{L}")
        private val NOTES = Regex("^(end ?notes?|notes?( and references| on sources| to the text)?|anmerkungen|endnoten|notas|note)$")
        /** Signs that never stand between two letters of a word. */
        private const val STRANGE = "\u00AB\u00BB\"\u00A4\u00A6\u00A7\u00B6\u00AE\u00A9\u00B1\u00AC<>~^#%\$\u2020\u2021"
        private const val GUESSED = "~^|*;:,!?<>=_\\#%\$+{}[]()\"@&"
        private val COUNT = Regex("^[0-9]{1,4}(?=\\s|$)")
        /** A note's number in the text: raised by itself, not a figure within an exponent. */
        private val RAISED = Regex("(?<![0-9*]</sup>)<sup>([0-9]{1,3}|[*\u2217\u2020\u2021\u00A7]+)</sup>(?!<sup>[0-9*])")
        /** "12,13" raised: two notes at one place. */
        private val TWO_NOTES = Regex("[0-9]{1,3}([,;] ?[0-9]{1,3})+")
        private val PAGED = Regex("<span id=\"pg-([0-9]+)\">")
        private val START = Regex("^[0-9]{1,3}(?=[.)\\s])")
        private val SPACED = Regex("^\\p{Lu}( \\p{Lu}){2,}$")
        /** The end of a line in an index: words or pages before it, a page number last. */
        private val PAGED_ENTRY = Regex("[\\p{L})\\u2019.,0-9][ \\u2013-]n?\\.?[0-9]{1,4},?$")
        private val ENTRY = Regex("^(?=.{4,120}$)(?:[^.!?;:()0-9]|\\.(?=,))+?,( [0-9]{1,4}([\\u2013-] ?[0-9]{1,4})?,?)+$")
        private val PAGE = Regex("^(page\\s+)?([0-9]{1,4}|[ivxlc]{1,7})$", RegexOption.IGNORE_CASE)
        private val RULE = Regex("""^[\s*\u2217\u2022\u00B7~#\u2014_\-]{1,12}$""")
        private val LEADER = Regex("""^(.*?)(?:\t|[\s.\u00B7\u2026_]{3,})\s*(?:page\s+)?([0-9]{1,4}|[ivxlc]{1,7})$""")
        private val ROMAN = mapOf('i' to 1, 'v' to 5, 'x' to 10, 'l' to 50, 'c' to 100, 'd' to 500, 'm' to 1000)
        private val ROMANS = listOf(1000 to "m", 900 to "cm", 500 to "d", 400 to "cd", 100 to "c", 90 to "xc", 50 to "l", 40 to "xl", 10 to "x", 9 to "ix", 5 to "v", 4 to "iv", 1 to "i")
        private val NOT_A_NAME = Regex("(?i)\\b(edition|press|university|volume|publish\\w*|books?|novel|stories|ltd|inc)\\b")
        private val PARTICLES = setOf("de", "van", "von", "der", "den", "da", "di", "du", "la", "le", "and", "&", "y", "e", "et", "und")
        private val AND = setOf("and", "or", "to", "und", "oder", "bis")
        private val WORD = Regex("""\p{L}+(-\p{L}+)*""")
        private fun ENDED(t: String): Boolean { val s = t.trimEnd().trimEnd { it.isDigit() || it in "*\u2020\u2021" }.ifEmpty { t.trimEnd() }; return s.isNotEmpty() && s.last() in ".!?:\u2026\u201D\"\u2019)\u00BB\u3002\u300D\uFF01\uFF1F" }
        private fun CJK(c: Char) = c in '\u3000'..'\u30FF' || c in '\u3400'..'\u9FFF' || c in '\uF900'..'\uFAFF' || c in '\uFF00'..'\uFFEF'
        private val ACCENTS = mapOf('\u0338' to '\u0338', '\u00B4' to '\u0301', '`' to '\u0300', '\u02CB' to '\u0300', '\u00A8' to '\u0308', '\u02C6' to '\u0302', '^' to '\u0302', '\u02DC' to '\u0303', '\u02C7' to '\u030C', '\u02D8' to '\u0306', '\u02DA' to '\u030A', '\u00B8' to '\u0327', '\u02DD' to '\u030B', '\u02DB' to '\u0328', '\u02D9' to '\u0307', '\u00AF' to '\u0304')
        /** Whether a letter that has only a number is one that is known by it, in the fonts of older TeX files and in Word's Symbol. */
        fun known(c: Char) = c in CODES
        private val CODES = mapOf('\u000B' to "ff", '\u000C' to "fi", '\u000D' to "fl", '\u000E' to "ffi", '\u000F' to "ffl", '\u0010' to "\u201C", '\u0011' to "\u201D", '\u0012' to "\u201E", '\u0013' to "\u00AB", '\u0014' to "\u00BB",
            '\u0015' to "\u2013", '\u0016' to "\u2014", '\u0019' to "\u0131", '\u001B' to "ff", '\u001C' to "fi", '\u001D' to "fl", '\u001E' to "ffi", '\u001F' to "ffl", '\u0088' to "\u2022", '\u009F' to "\u00A7",
            '\uF0B7' to "\u2022", '\uF0A7' to "\u25AA", '\uF0A8' to "\u25AA", '\uF0D8' to "\u2022", '\uF076' to "\u2022", '\uF06E' to "\u25AA", '\uF075' to "\u2022", '\uF071' to "\u2751", '\uF06F' to "\u25A1", '\uF0FC' to "\u2713",
            '\uF02D' to "\u2212", '\uF02B' to "+", '\uF03D' to "=", '\uF061' to "\u03B1", '\uF062' to "\u03B2", '\uF06D' to "\u03BC", '\uF044' to "\u0394", '\uF0B0' to "\u00B0", '\uF0B1' to "\u00B1", '\uF0B4' to "\u00D7", '\uF0A3' to "\u2264", '\uF0B3' to "\u2265", '\uF0AE' to "\u2192", '\uF0DE' to "\u21D2")
        private fun Glyph.with(t: String) = Glyph(t, x, y, w, size, bold, italic, mono, space, math)
        private val LIGATURES = mapOf('\uFB00' to "ff", '\uFB01' to "fi", '\uFB02' to "fl", '\uFB03' to "ffi", '\uFB04' to "ffl", '\uFB05' to "st", '\uFB06' to "st")
        private fun plain(s: String): String = if (s.none { it in LIGATURES || it < ' ' }) s else s.map { LIGATURES[it] ?: if (it < ' ') "" else it.toString() }.joinToString("")

        private const val UNREAD = "A picture here could not be read."
        private const val BY_MACHINE = "This book is a scan, and its words were read by a machine. Some may be wrong, and pictures may be missing. The original pages shows it as printed."
        /** For the tests: asked before every step of a page's reading. */
        var TRIED: ((Int) -> Unit)? = null
        /** For the tests: the pages that did not come out whole. */
        internal var LOST: ((List<Int>) -> Unit)? = null

        /** Writes [pdf] into [w]. [name]: what to call it when it doesn't say (the file's name). */
        fun write(pdf: PdfSource, name: String, w: EpubWriter): Result {
            if (pdf.pageCount == 0) throw BookException("This PDF has no pages.")
            val failed = HashSet<Int>()
            val given = (0 until pdf.pageCount).map { i -> runCatching { pdf.page(i) }.getOrElse { failed += i; val (x, y) = runCatching { pdf.size(i) }.getOrDefault(612f to 792f); PdfPage(x, y, emptyList(), turned = true) } }
            while (true) PdfBook(pdf, w, name, given, failed).make()?.let { return it }
        }
    }
}
