package com.eumeter.eubooks.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** A box on a page, in points from its top left, as the page is shown. */
data class PdfBox(val x: Float, val y: Float, val w: Float, val h: Float) {
    val right get() = x + w
    val bottom get() = y + h
    fun holds(px: Float, py: Float, pad: Float = 0f) = px >= x - pad && px <= right + pad && py >= y - pad && py <= bottom + pad
}

/**
 * THE WORDS OF ONE PDF PAGE, WHERE THEY STAND (docs/EUBOOKS.md, "A PDF is its pages"). The page is shown as
 * the author made it, a picture drawn from the file; this is what lies under that picture so the words can be
 * selected, copied, highlighted and found. Nothing here sets the text anew: every letter keeps the box the PDF
 * gave it.
 *
 * - [text] is the page's words in the order a person reads them: columns one after the other, the lines of a
 *   paragraph joined by a space, a word cut at a line's end joined again ("exam-" + "ple" is "example", so it is
 *   found and copied whole), blocks parted by a line break.
 * - A place in [text] has a box ([rects]); a point on the page has a place ([indexAt]). A highlight is a range of
 *   [text] on a page: it carries its words (core [Anchor]), so another device, which reads the PDF with another
 *   library, finds it again by them.
 *
 * Kept simple on purpose: rows by the line the letters stand on, a row broken where a gap is too wide to be a
 * space, and the pieces put in order by cutting the page at its empty strips (columns first where an upright
 * strip is clear, else at the widest gap between rows). A table is read column by column or row by row as its
 * gaps fall; that changes what a selection across it holds, never what is shown.
 */
class PageText private constructor(
    val width: Float, val height: Float, val text: String,
    private val lineOf: IntArray, private val cx: FloatArray, private val cw: FloatArray,
    private val tops: FloatArray, private val bottoms: FloatArray, private val lefts: FloatArray, private val rights: FloatArray,
    /** The blocks of the page (a column, a heading, the notes at the foot), in reading order. */
    val blocks: List<PdfBox>,
) {
    /** No words on this page: a scan, a picture, an empty page. */
    val empty get() = text.isBlank()

    private val folded by lazy { Fold.fold(text) }

    /** The place in [text] of the letter at a point; with [nearest], of the letter closest to it. Null where there is none. */
    fun indexAt(x: Float, y: Float, nearest: Boolean = false): Int? {
        if (tops.isEmpty()) return null
        var line = -1; var best = Float.MAX_VALUE
        for (l in tops.indices) {
            val pad = (bottoms[l] - tops[l]) * 0.15f
            val dx = when { x < lefts[l] -> lefts[l] - x; x > rights[l] -> x - rights[l]; else -> 0f }
            val dy = when { y < tops[l] - pad -> tops[l] - pad - y; y > bottoms[l] + pad -> y - bottoms[l] - pad; else -> 0f }
            if (!nearest && (dx > pad * 2 || dy > 0f)) continue
            // a line's height counts for more than its length: the line beside the pointer, not the one above its end
            val d = dx + dy * 3
            if (d < best) { best = d; line = l }
        }
        if (line < 0) return null
        var at = -1; var near = Float.MAX_VALUE
        for (i in lineOf.indices) {
            if (lineOf[i] != line) continue
            val d = when { x < cx[i] -> cx[i] - x; x > cx[i] + cw[i] -> x - cx[i] - cw[i]; else -> 0f }
            if (d < near) { near = d; at = i }
        }
        return at.takeIf { it >= 0 }
    }

    /** The word around a place: letters and digits, with the marks that stand inside a word. */
    fun wordAt(i: Int): IntRange? {
        if (i !in text.indices || !wordy(i)) return null
        var a = i; var b = i
        while (a > 0 && wordy(a - 1)) a--
        while (b < text.length - 1 && wordy(b + 1)) b++
        return a..b
    }

    private fun wordy(i: Int): Boolean {
        val c = text[i]
        if (c.isLetterOrDigit()) return true
        return (c == '\'' || c == '’' || c == '-') && i > 0 && i < text.length - 1 && text[i - 1].isLetterOrDigit() && text[i + 1].isLetterOrDigit()
    }

    /** The paragraph (the block's run of lines up to a line break) around a place. */
    fun paragraphAt(i: Int): IntRange? {
        if (i !in text.indices) return null
        val a = text.lastIndexOf('\n', i).let { if (it == i) i else it + 1 }
        val b = text.indexOf('\n', i).let { if (it < 0) text.length else it }
        return if (b > a) a until b else null
    }

    /** The boxes that cover [start, end) of [text]: one for each line it runs over. */
    fun rects(start: Int, end: Int): List<PdfBox> {
        val out = ArrayList<PdfBox>()
        var line = -1; var x0 = 0f; var x1 = 0f
        fun shut() { if (line >= 0 && x1 > x0) out += PdfBox(x0, tops[line], x1 - x0, bottoms[line] - tops[line]) }
        for (i in start.coerceAtLeast(0) until end.coerceAtMost(text.length)) {
            val l = lineOf[i]
            if (l < 0 || cw[i] <= 0f) continue
            if (l != line) { shut(); line = l; x0 = cx[i]; x1 = cx[i] + cw[i] } else { x0 = min(x0, cx[i]); x1 = max(x1, cx[i] + cw[i]) }
        }
        shut()
        return out
    }

    /** Every place these words stand on the page, as ranges of [text]; capitals, accents and kinds of quote are no difference. */
    fun find(words: String, limit: Int = 200): List<IntRange> {
        val q = Fold.key(words)
        if (q.isEmpty()) return emptyList()
        val out = ArrayList<IntRange>()
        var i = folded.text.indexOf(q)
        while (i >= 0 && out.size < limit) {
            val s = folded.start(i); var e = folded.end(i, i + q.length).coerceIn(s, text.length)
            while (e > s && text[e - 1].isWhitespace()) e--
            if (e > s) out += s until e
            i = folded.text.indexOf(q, i + q.length)
        }
        return out
    }

    /**
     * Where a highlight's words are on this page. First where the row says ([start]), then the nearest same words,
     * then the same words whatever their capitals, spaces and hyphens (another device's reading of the PDF, a Kindle
     * export): the place closest to [start] wins. Null when the page does not hold them.
     */
    fun locate(exact: String, start: Int = -1): IntRange? {
        if (exact.isBlank()) return null
        if (start >= 0 && text.regionMatches(start, exact, 0, exact.length)) return start until start + exact.length
        var best: IntRange? = null; var far = Int.MAX_VALUE
        var i = text.indexOf(exact)
        while (i >= 0) { val d = abs(i - start); if (d < far) { far = d; best = i until i + exact.length }; i = text.indexOf(exact, i + 1) }
        if (best != null) return best
        for (r in find(exact)) { val d = abs(r.first - start); if (d < far) { far = d; best = r } }
        return best
    }

    /** The block under a point (a column to look at closely), or the nearest one within [reach] points. */
    fun blockAt(x: Float, y: Float, reach: Float = 24f): PdfBox? =
        blocks.filter { it.holds(x, y) }.minByOrNull { it.w * it.h } ?: blocks.filter { it.holds(x, y, reach) }.minByOrNull { it.w * it.h }

    private class Row(var y: Float, var size: Float) { val glyphs = ArrayList<Glyph>() }
    private class Piece(val glyphs: List<Glyph>, val y: Float, val size: Float) {
        val x = glyphs.minOf { it.x }; val right = glyphs.maxOf { it.x + it.w }
        val top get() = y - size * ASCENT; val bottom get() = y + size * DESCENT
    }

    companion object {
        private const val ASCENT = 0.80f
        private const val DESCENT = 0.24f
        private val NONE = PageText(0f, 0f, "", IntArray(0), FloatArray(0), FloatArray(0), FloatArray(0), FloatArray(0), FloatArray(0), FloatArray(0), emptyList())

        /** A page with no words under it. */
        fun none(width: Float, height: Float) = PageText(width, height, "", NONE.lineOf, NONE.cx, NONE.cw, NONE.tops, NONE.bottoms, NONE.lefts, NONE.rights, emptyList())

        fun of(p: PdfPage): PageText {
            if (p.turned) return none(p.width, p.height)
            val pieces = pieces(p)
            if (pieces.isEmpty()) return none(p.width, p.height)
            val leaves = ArrayList<List<Piece>>()
            cut(pieces, leaves, 0)
            return build(p, leaves)
        }

        private fun pieces(p: PdfPage): List<Piece> {
            // the same letter printed twice a hair apart is a way to look bold: one is enough
            val seen = HashMap<String, MutableList<Glyph>>()
            val gs = ArrayList<Glyph>(p.glyphs.size)
            for (g in p.glyphs) {
                if (g.text.isEmpty() || g.size < 1f || g.y < -5 || g.y > p.height + 5 || g.x < -5 || g.x > p.width + 5) continue
                if (g.text.isNotBlank()) {
                    val same = seen.getOrPut(g.text) { ArrayList() }
                    if (same.any { abs(it.x - g.x) < g.size * 0.12f && abs(it.y - g.y) < g.size * 0.12f }) continue
                    same += g
                }
                gs += g
            }
            // rows: the tall letters first; a small raised or lowered one (a note's number, an index) joins the row it touches
            val rows = ArrayList<Row>()
            val solid = gs.filter { it.text.isNotBlank() }.sortedByDescending { it.size }
            for (g in solid) {
                var into: Row? = null
                for (r in rows) {
                    if (abs(r.y - g.y) <= min(r.size, g.size) * 0.25f && g.size >= r.size * 0.85f) { into = r; break }
                }
                if (into == null && rows.isNotEmpty()) {
                    val mid = g.y - g.size * 0.35f
                    for (r in rows) {
                        if (g.size >= r.size * 0.85f || mid < r.y - r.size * 0.95f || mid > r.y + r.size * 0.3f) continue
                        if (r.glyphs.any { o -> g.x - (o.x + o.w) in -r.size * 0.5f..r.size * 0.7f || o.x - (g.x + g.w) in -r.size * 0.5f..r.size * 0.7f }) { into = r; break }
                    }
                }
                (into ?: Row(g.y, g.size).also { rows += it }).glyphs += g
            }
            for (g in gs) if (g.text.isBlank()) rows.firstOrNull { abs(it.y - g.y) < it.size * 0.25f }?.glyphs?.add(g)
            val out = ArrayList<Piece>()
            for (r in rows) {
                val row = r.glyphs.sortedBy { it.x }
                var cur = ArrayList<Glyph>(); var end = 0f
                for (g in row) {
                    if (g.text.isBlank()) { if (cur.isNotEmpty()) cur += g; continue }
                    if (cur.isNotEmpty() && g.x - end > r.size * 1.1f) { out += Piece(trimmed(cur), r.y, r.size); cur = ArrayList() }
                    end = if (cur.isEmpty()) g.x + g.w else max(end, g.x + g.w)
                    cur += g
                }
                if (cur.isNotEmpty()) out += Piece(trimmed(cur), r.y, r.size)
            }
            return out
        }

        private fun trimmed(g: List<Glyph>): List<Glyph> { var n = g.size; while (n > 0 && g[n - 1].text.isBlank()) n--; return g.subList(0, n).toList() }

        /** The pieces in the order they are read, as blocks: cut at a clear upright strip (columns), else at the widest gap between rows. */
        private fun cut(ps: List<Piece>, out: MutableList<List<Piece>>, deep: Int) {
            if (ps.size <= 1 || deep > 14) { leaf(ps, out); return }
            val size = ps.map { it.size }.sorted()[ps.size / 2]
            // an upright strip nothing crosses, with words in their own right on both sides
            val edges = ps.sortedBy { it.x }
            var reach = edges.first().right; var bestAt = -1f; var bestW = 0f
            for (p in edges) {
                if (p.x - reach > bestW) { bestW = p.x - reach; bestAt = (p.x + reach) / 2 }
                reach = max(reach, p.right)
            }
            if (bestW >= max(5f, size * 0.9f)) {
                val l = ps.filter { it.right <= bestAt }; val r = ps.filter { it.x >= bestAt }
                if (rowCount(l) >= 2 && rowCount(r) >= 2 || deep > 0 && l.isNotEmpty() && r.isNotEmpty() && bestW >= size * 2.5f) { cut(l, out, deep + 1); cut(r, out, deep + 1); return }
            }
            // rows parted by more than the lines' own step: the heading over two columns, the notes under them
            val byY = ps.sortedBy { it.top }
            var low = byY.first().bottom; var gapAt = -1; var gap = 0f; val gaps = ArrayList<Float>()
            for ((i, p) in byY.withIndex()) {
                if (i > 0 && p.top > low) { val g = p.top - low; gaps += g; if (g > gap) { gap = g; gapAt = i } }
                low = max(low, p.bottom)
            }
            val usual = if (gaps.isEmpty()) 0f else gaps.sorted()[gaps.size / 2]
            if (gapAt > 0 && gap > max(usual * 1.5f, size * 0.45f) && gaps.size > 0) {
                cut(byY.subList(0, gapAt), out, deep + 1); cut(byY.subList(gapAt, byY.size), out, deep + 1); return
            }
            leaf(ps, out)
        }

        private fun rowCount(ps: List<Piece>): Int { var n = 0; var last = Float.NaN; for (p in ps.sortedBy { it.y }) if (last.isNaN() || abs(p.y - last) > p.size * 0.3f) { n++; last = p.y }; return n }

        /** Rows by their height on the page; the pieces of one row by their x. */
        private fun leaf(ps: List<Piece>, out: MutableList<List<Piece>>) {
            if (ps.isEmpty()) return
            val key = java.util.IdentityHashMap<Piece, Float>(); var row = Float.NaN; var size = 0f
            for (p in ps.sortedBy { it.y }) { if (row.isNaN() || p.y - row > min(size, p.size) * 0.3f) { row = p.y; size = p.size }; key[p] = row }
            out += ps.sortedWith(compareBy<Piece>({ key[it] }, { it.x }))
        }

        private fun build(p: PdfPage, leaves: List<List<Piece>>): PageText {
            val sb = StringBuilder(); val lineOf = ArrayList<Int>(); val cx = ArrayList<Float>(); val cw = ArrayList<Float>()
            val tops = ArrayList<Float>(); val bottoms = ArrayList<Float>(); val lefts = ArrayList<Float>(); val rights = ArrayList<Float>()
            val blocks = ArrayList<PdfBox>()
            fun put(c: Char, line: Int, x: Float, w: Float) { sb.append(c); lineOf += line; cx += x; cw += w }
            for (leaf in leaves) {
                if (sb.isNotEmpty()) put('\n', -1, 0f, 0f)
                blocks += PdfBox(leaf.minOf { it.x }, leaf.minOf { it.top }, leaf.maxOf { it.right } - leaf.minOf { it.x }, leaf.maxOf { it.bottom } - leaf.minOf { it.top })
                val steps = leaf.zipWithNext { a, b -> b.y - a.y }.filter { it > 0.5f }.sorted()
                val step = if (steps.isEmpty()) 0f else steps[steps.size / 2]
                var before: Piece? = null
                for (piece in leaf) {
                    val line = tops.size
                    tops += piece.top; bottoms += piece.bottom; lefts += piece.x; rights += piece.right
                    val b = before
                    if (b != null) {
                        val sameRow = abs(b.y - piece.y) <= min(b.size, piece.size) * 0.3f
                        val last = sb.length - 1
                        when {
                            sameRow -> put('\t', -1, 0f, 0f)
                            // a word cut at the line's end is one word again; its hyphen stays under the letter before it
                            last > 0 && sb[last] in "-‐­" && sb[last - 1].isLetter() && firstLetter(piece)?.isLowerCase() == true -> {
                                sb.setLength(last); val x = cx.removeAt(last); val w = cw.removeAt(last); lineOf.removeAt(last)
                                if (cw.isNotEmpty() && lineOf[last - 1] == line - 1) cw[last - 1] = x + w - cx[last - 1]
                            }
                            step > 0 && piece.y - b.y > step * 1.6f -> put('\n', -1, 0f, 0f)
                            else -> put(' ', -1, 0f, 0f)
                        }
                    }
                    var prev: Glyph? = null; var space = false
                    for (g in piece.glyphs) {
                        if (g.text.isBlank()) { space = true; continue }
                        val l = prev
                        if (l != null) {
                            val gap = g.x - (l.x + l.w)
                            val need = if (g.space > g.size * 0.1f && g.space < g.size * 0.7f) g.space * 0.5f else g.size * 0.16f
                            if (gap > need) space = true
                            if (space && gap < -g.size * 0.05f) space = false
                            if (space) put(' ', line, l.x + l.w, max(0f, gap))
                        }
                        space = false
                        val t = g.text; val each = g.w / t.length
                        for ((k, c) in t.withIndex()) put(c, line, g.x + each * k, each)
                        prev = g
                    }
                    before = piece
                }
            }
            return PageText(p.width, p.height, sb.toString(), lineOf.toIntArray(), cx.toFloatArray(), cw.toFloatArray(),
                tops.toFloatArray(), bottoms.toFloatArray(), lefts.toFloatArray(), rights.toFloatArray(), blocks)
        }

        private fun firstLetter(p: Piece): Char? = p.glyphs.firstOrNull { it.text.isNotBlank() }?.text?.firstOrNull()
    }
}

/**
 * THE WHITE ROUND A PAGE, found from a small picture of it (so a drawing made of lines counts as much as words do, and
 * a scan's page is measured as any other): the smallest box that holds everything that is not the paper. The paper is
 * the colour of the page's corners; a row or column counts once more than a speck of it differs (a scan's dust is not
 * the text's edge). Given back as shares of the page, 0..1, with a little air; the whole page when nothing is found
 * or when cutting would win less than a twentieth.
 */
object PdfMargins {
    fun of(pixels: IntArray, w: Int, h: Int): PdfBox {
        val whole = PdfBox(0f, 0f, 1f, 1f)
        if (w < 8 || h < 8 || pixels.size < w * h) return whole
        fun lum(p: Int) = (((p shr 16) and 0xFF) * 299 + ((p shr 8) and 0xFF) * 587 + (p and 0xFF) * 114) / 1000
        val corners = listOf(pixels[0], pixels[w - 1], pixels[(h - 1) * w], pixels[h * w - 1], pixels[w / 2], pixels[(h - 1) * w + w / 2]).map(::lum).sorted()
        val paper = corners[corners.size / 2]
        val rows = IntArray(h); val cols = IntArray(w)
        for (y in 0 until h) for (x in 0 until w) if (abs(lum(pixels[y * w + x]) - paper) > 40) { rows[y]++; cols[x]++ }
        val needRow = max(2, w / 100); val needCol = max(2, h / 100)
        val top = rows.indexOfFirst { it >= needRow }; val bottom = rows.indexOfLast { it >= needRow }
        val left = cols.indexOfFirst { it >= needCol }; val right = cols.indexOfLast { it >= needCol }
        if (top < 0 || left < 0 || bottom <= top || right <= left) return whole
        val air = 0.015f
        val x0 = (left.toFloat() / w - air).coerceAtLeast(0f); val x1 = ((right + 1).toFloat() / w + air).coerceAtMost(1f)
        val y0 = (top.toFloat() / h - air).coerceAtLeast(0f); val y1 = ((bottom + 1).toFloat() / h + air).coerceAtMost(1f)
        if ((x1 - x0) > 0.95f && (y1 - y0) > 0.95f) return whole
        return PdfBox(x0, y0, x1 - x0, y1 - y0)
    }

    /** One box for a whole book from some of its pages': what holds them all, so the page does not jump from one to the next. */
    fun together(boxes: List<PdfBox>): PdfBox {
        if (boxes.isEmpty()) return PdfBox(0f, 0f, 1f, 1f)
        val x0 = boxes.minOf { it.x }; val y0 = boxes.minOf { it.y }
        return PdfBox(x0, y0, boxes.maxOf { it.right } - x0, boxes.maxOf { it.bottom } - y0)
    }
}

/**
 * A PLACE OR A HIGHLIGHT IN A PDF IS BY ITS PAGE. Rows keep the family's one shape (core [Anchor], the places'
 * lines): the page is written where a chapter is, raised by [BASE], and the offset is a place in that page's
 * [PageText.text]. A row below [BASE] is from before (or from the PDF read as flowing text): a place in the text
 * eubooks set from the PDF, found again on the pages by its printed page and its words.
 */
object PdfPlace {
    const val BASE = 1_000_000
    fun chapter(page: Int) = BASE + page
    fun isPage(chapter: Int) = chapter >= BASE
    fun page(chapter: Int) = chapter - BASE
    /** Where the PDF's page [page] begins in the book made of it (its parts carry a mark "pg-N" at each page's start): chapter and letter; null when it has none. */
    fun inBook(page: Int, chapters: List<Chapter>): Pair<Int, Int>? { val id = "pg-${page + 1}"
        for ((c, ch) in chapters.withIndex()) ch.ids[id]?.let { return c to it }
        return null
    }
    /** How far a page is through a book of [count] pages: the first 0, the last 100. */
    fun percent(page: Int, count: Int): Int = if (count <= 1) 100 else (page.toLong() * 100 / (count - 1)).toInt().coerceIn(0, 100)
}
