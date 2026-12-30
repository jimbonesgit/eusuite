package com.eumeter.eubooks

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.eumeter.eubooks.core.Chapter
import com.eumeter.eubooks.core.Para
import com.eumeter.eubooks.core.ParaKind
import com.eumeter.eubooks.core.Picture
import com.eumeter.eubooks.core.Rule
import com.eumeter.eubooks.core.TableCell
import com.eumeter.eubooks.core.TableShape

/** The page's measure: its size in pixels and the reader's choices. */
data class PageSpec(
    val width: Int,
    val height: Int,
    val textSize: Float,
    val ink: Color,
    val muted: Color,
    val link: Color,
    val density: Float,
    /** Continuous reading: no margin at top or foot, so one page's text runs straight on into the next. */
    val flow: Boolean = false,
    /** The reader's own page: typeface, room between lines, margins, straight right edge. */
    val sans: Boolean = false,
    val line: Float = 1.5f,
    val margins: Float = 1f,
    val justify: Boolean = true,
    /** Whole pages as pictures (a comic, a scan, a PDF's own pages): edge to edge, as large as they fit. */
    val full: Boolean = false,
    /** The reader's own page, further (View.kt): the typeface (null: serif, or sans by [sans]), how heavy, the room between paragraphs, the first line set in, the longest a line may be, long words broken. */
    val face: FontFamily? = null,
    val weight: Int = 400,
    val paraGap: Float = 1f,
    val indentEm: Float = 0f,
    /** In pixels; 0: as wide as the page allows. */
    val maxText: Float = 0f,
    val hyphens: Boolean = false,
    /** The book's language, for where a word may be broken. */
    val language: String = "",
) {
    private val sideX: Float get() = (if (width > 900 * density) 56f else 24f) * density * margins
    val marginX: Float get() = if (full) 0f else if (maxText > 0f && width - 2 * sideX > maxText) (width - maxText) / 2 else sideX
    val marginTop: Float get() = if (flow || full) 0f else 28f * density
    /** Room at the foot for the place line. */
    val marginBottom: Float get() = if (flow) 0f else if (full) 34f * density else 40f * density
    val textWidth: Int get() = (width - 2 * marginX).toInt().coerceAtLeast(50)
    val bottom: Float get() = height - marginBottom
}

/** A piece of a page: part of a paragraph (some of its lines), a picture, or a rule. */
sealed interface Piece { val block: Int; val y: Float }

/**
 * A TABLE'S BOX ON A PAGE: where it stands, and how far it has been moved sideways when it is wider than the page.
 * What is in it (its words, its lines) is laid out over [full] and drawn through the box, moved by [shift]; the page
 * around it stays where it is.
 */
class TableBox(val x: Float, val y: Float, val w: Float, val full: Float, val rtl: Boolean) {
    var h: Float = 0f
    /** How far it has been moved from where it starts (its first column in view): 0 until [max]. */
    var scroll by androidx.compose.runtime.mutableFloatStateOf(0f)
    val max: Float get() = (full - w).coerceAtLeast(0f)
    /** How far its content is drawn to the left of where it was laid: a table written from the right starts at its right end. */
    val shift: Float get() = if (rtl) max - scroll else scroll
    fun holds(p: androidx.compose.ui.geometry.Offset): Boolean = p.x >= x && p.x <= x + w && p.y >= y && p.y <= y + h
    /** Moved by a drag of [dx] pixels (to the left is negative); false when it is already at that end. */
    fun drag(dx: Float): Boolean {
        val was = scroll
        scroll = (scroll + if (rtl) dx else -dx).coerceIn(0f, max)
        return scroll != was
    }
}

/**
 * MEASURED WORDS TAKE FAR MORE ROOM THAN THE WORDS (some four hundred bytes a letter), and on the computer outside Java's
 * own memory, where nothing tidies until Java has a reason to: a chapter of a million and a half letters took 0.7 GB, and
 * each other text size as much again, until the program was ended (the fourth walk). So only [LETTERS] of them are held
 * measured, those last looked at, over all chapters and settings; a page keeps where its lines begin and end, and its
 * paragraphs are measured again when it is drawn. What was let go is given back every [TIDY] letters.
 */
class LaidText(first: TextLayoutResult, private val again: () -> TextLayoutResult) {
    val letters = first.layoutInput.text.length + 40
    init { put(this, first) }
    fun get(): TextLayoutResult { synchronized(held) { held[this] }?.let { return it }; return again().also { put(this, it) } }

    companion object {
        const val LETTERS = 220_000
        private const val TIDY = 500_000
        private val held = LinkedHashMap<LaidText, TextLayoutResult>(256, 0.75f, true)
        private var letters = 0; private var gone = 0
        /** Letters held measured now. */
        val holding: Int get() = synchronized(held) { letters }
        private val phone = System.getProperty("java.vm.name").orEmpty().contains("Dalvik", true)
        private fun put(l: LaidText, r: TextLayoutResult) {
            var tidy = false
            synchronized(held) {
                if (held.put(l, r) == null) letters += l.letters
                val it = held.entries.iterator()
                // (what one page may show at once always stays)
                while (letters > LETTERS && held.size > 24 && it.hasNext()) { val e = it.next(); if (e.key === l) break; it.remove(); letters -= e.key.letters; gone += e.key.letters }
                if (gone > TIDY) { gone = 0; tidy = !phone }
            }
            if (tidy) System.gc()
        }
        /** The book is closed. */
        fun clear() = synchronized(held) { if (letters > LETTERS / 4) gone += letters; held.clear(); letters = 0 }
    }
}

/** A reading drawn small over the words from [start] until [end] of its paragraph (core Ruby), measured once. */
class RubyMark(val layout: TextLayoutResult, val start: Int, val end: Int)

/** The least room between the lines of a paragraph that carries readings over its words, in em. */
internal const val RUBY_LINE = 1.75f

/** The small raised figures 0 to 9, as every typeface for books has them. */
private const val RAISED = "\u2070\u00B9\u00B2\u00B3\u2074\u2075\u2076\u2077\u2078\u2079"

class TextPiece(
    override val block: Int,
    override val y: Float,
    private val x0: Float,
    private val laid: LaidText,
    val fromLine: Int,
    /** Exclusive. */
    val toLine: Int,
    /** Where the paragraph starts in the chapter's text. */
    val blockStart: Int,
    /** A list item's marker, drawn before its first line. */
    val marker: TextLayoutResult?,
    /** The paragraph itself (its links). */
    val para: Para,
    /** In a table's cell: the table's box, and the cell's own left and right edges as laid out. */
    val box: TableBox? = null,
    private val cellLeft0: Float = 0f,
    private val cellRight0: Float = 0f,
    /** A head row shown again at the top of a later page: the same words as on the table's first page. */
    val repeat: Boolean = false,
) : Piece {
    /** Its paragraph's words, measured: held while they are looked at, else measured again ([LaidText]). */
    val layout: TextLayoutResult get() = laid.get()
    /** The readings over this paragraph's words; each is drawn by the piece that holds its line. */
    var rubies: List<RubyMark> = emptyList()
    val x: Float get() = x0 - (box?.shift ?: 0f)
    /** Its words are written from the right (Arabic, Hebrew): what stands before them stands at their right. */
    val fromRight: Boolean
    val cellLeft: Float get() = cellLeft0 - (box?.shift ?: 0f)
    val cellRight: Float get() = cellRight0 - (box?.shift ?: 0f)
    val top: Float
    val height: Float
    val startOffset: Int
    val endOffset: Int
    init { val l = laid.get()
        fromRight = l.layoutInput.text.isNotEmpty() && l.getParagraphDirection(0) == androidx.compose.ui.text.style.ResolvedTextDirection.Rtl
        top = l.getLineTop(fromLine); height = l.getLineBottom(toLine - 1) - top
        startOffset = blockStart + l.getLineStart(fromLine); endOffset = blockStart + l.getLineEnd(toLine - 1) }
}

class PicturePiece(override val block: Int, override val y: Float, private val x0: Float, val w: Float, val h: Float, val image: ImageBitmap, val src: String = "", val box: TableBox? = null) : Piece {
    val x: Float get() = x0 - (box?.shift ?: 0f)
}
/** A table's lines on one page: each is x1, x2, y and how strong (1: an edge or under the head; less: between rows), as laid out. */
class GridPiece(override val block: Int, override val y: Float, val box: TableBox, val lines: FloatArray) : Piece
class RulePiece(override val block: Int, override val y: Float) : Piece

/** One page of a chapter. [start]..[end] is the chapter text it shows. */
class Page(val chapter: Int, val index: Int, val pieces: List<Piece>, val start: Int, val end: Int)

class ChapterPages(val chapter: Int, val pages: List<Page>) {
    /** The page showing chapter offset [offset]. */
    fun pageOf(offset: Int): Int {
        if (pages.isEmpty()) return 0
        val i = pages.indexOfFirst { offset < it.end || (it.start == it.end && offset <= it.start) }
        return if (i < 0) pages.size - 1 else i
    }
}

/**
 * LAYING A CHAPTER OUT IN PAGES. Each paragraph is measured once at the page's
 * width; its lines go onto the page while they fit, the rest carry to the next
 * page. A page is then drawn straight from those measured lines (PageDraw), so
 * the curl bends real, crisp text and highlights are ranges of the same text.
 */
object Paginator {

    fun layout(chapter: Chapter, index: Int, spec: PageSpec, measurer: TextMeasurer, images: (String) -> ImageBitmap?): ChapterPages {
        val pages = ArrayList<Page>()
        var cur = ArrayList<Piece>()
        var y = spec.marginTop
        var pageStart = 0
        val body = spec.textSize
        val gap = body * 0.55f * spec.density

        fun newPage(nextStart: Int) {
            val end = cur.filterIsInstance<TextPiece>().filter { !it.repeat }.maxOfOrNull { it.endOffset } ?: pageStart
            pages += Page(index, pages.size, cur, pageStart, maxOf(end, pageStart))
            cur = ArrayList(); y = spec.marginTop; pageStart = nextStart
        }

        fun para(i: Int, block: Para, from: Int = 0) {
            val blockStart = chapter.starts[i] + from
                    // A PARAGRAPH AS LONG AS A BOOK (a text with no line's end in it) is set in stretches, each measured by itself
                    if (block.text.length > LONG) {
                        var a = 0
                        while (a < block.text.length) {
                            val e = if (block.text.length - a <= LONG) block.text.length else block.text.lastIndexOf(' ', a + LONG * 2 / 3).let { if (it > a + LONG / 3) it + 1 else (a + LONG * 2 / 3).let { x -> if (block.text[x].isLowSurrogate()) x + 1 else x } }
                            fun cut(s: Int, z: Int): IntRange? { val x = (s - a).coerceIn(0, e - a); val y0 = (z - a).coerceIn(0, e - a); return if (y0 > x) x..y0 else null }
                            para(i, block.copy(text = block.text.substring(a, e), styles = block.styles.mapNotNull { s -> cut(s.start, s.end)?.let { s.copy(start = it.first, end = it.last) } },
                                marker = if (a == 0) block.marker else "", rubies = block.rubies.filter { it.start >= a && it.end <= e }.map { it.copy(start = it.start - a, end = it.end - a) }), a)
                            a = e
                        }
                        return
                    }
                    val (text, styleA, indent) = styled(block, spec)
                    val style0 = if (from > 0) styleA.copy(textIndent = null) else styleA
                    // READINGS OVER WORDS (ruby) need room over the line: a paragraph that has them is set a little wider apart
                    val style = if (block.rubies.isNotEmpty() && style0.lineHeight.isEm && style0.lineHeight.value < RUBY_LINE) style0.copy(lineHeight = RUBY_LINE.em) else style0
                    val readings = block.rubies.filter { it.end <= text.length }.map { r ->
                        RubyMark(measurer.measure(AnnotatedString(r.text), style.copy(fontSize = style.fontSize * 0.5f, textIndent = null, textAlign = TextAlign.Start, lineHeight = androidx.compose.ui.unit.TextUnit.Unspecified), softWrap = false, maxLines = 1, density = Density(spec.density)), r.start, r.end) }
                    fun measure() = measurer.measure(text, style, constraints = Constraints(maxWidth = (spec.textWidth - indent).toInt().coerceAtLeast(40)), density = Density(spec.density))
                    val layout = measure(); val laid = LaidText(layout, ::measure)
                    val marker = block.marker.takeIf { it.isNotEmpty() }?.let { measurer.measure(AnnotatedString(it), style.copy(textIndent = null, textAlign = TextAlign.Start), density = Density(spec.density)) }
                    val before = if (cur.isEmpty() || from > 0) 0f else gap * spaceFactor(block.kind) * (if (block.kind == ParaKind.BODY) spec.paraGap else 1f)
                    val fromRight = indent > 0f && text.isNotEmpty() && layout.getParagraphDirection(0) == androidx.compose.ui.text.style.ResolvedTextDirection.Rtl
                    var line = 0
                    var space = before
                    while (line < layout.lineCount) {
                        val top0 = layout.getLineTop(line)
                        val avail = spec.bottom - (y + space)
                        var k = line
                        while (k < layout.lineCount && layout.getLineBottom(k) - top0 <= avail) k++
                        // a heading never ends a page alone: its paragraph's first line follows it over
                        if (k == layout.lineCount && block.kind in HEADINGS && line == 0 && spec.bottom - (y + space + layout.getLineBottom(k - 1)) < body * 3 * spec.density && cur.isNotEmpty()) k = line
                        if (k == line) {
                            if (cur.isEmpty()) k = line + 1 else { newPage(blockStart + layout.getLineStart(line)); space = 0f; continue }
                        }
                        // a list or a quote is set in from the side its words start at
                        cur += TextPiece(i, y + space, spec.marginX + (if (fromRight) 0f else indent), laid, line, k, blockStart, if (line == 0) marker else null, block).also { it.rubies = readings }
                        y += space + (layout.getLineBottom(k - 1) - top0)
                        space = 0f
                        line = k
                        if (line < layout.lineCount) newPage(blockStart + layout.getLineStart(line))
                    }
        }

        // ---- A TABLE: columns side by side, each cell's words wrapping in its own column ----
        fun table(t: TableShape) {
            val d = spec.density
            val padX = body * 0.5f * d; val padY = body * 0.3f * d
            val nRows = t.rows.size
            class Placed(val cell: TableCell, val row: Int, val col: Int, val cs: Int, val rs: Int, val head: Boolean)
            val placed = ArrayList<Placed>(); val taken = HashSet<Int>(); var nCols = 0
            for ((r, row) in t.rows.withIndex()) {
                var c = 0
                for (cell in row.cells) {
                    while (r * 4096 + c in taken) c++
                    val cs = cell.colSpan.coerceIn(1, 64); val rs = cell.rowSpan.coerceIn(1, nRows - r)
                    for (rr in r until r + rs) for (cc in c until c + cs) taken += rr * 4096 + cc
                    placed += Placed(cell, r, c, cs, rs, row.header || cell.header); c += cs; nCols = maxOf(nCols, c)
                }
            }
            // each cell's words as paragraphs of their own, in the table's hand: a little smaller, from the line's start,
            // a head's heavier
            class Part(val block: Int, val start: Int, val para: Para?, val text: AnnotatedString?, val style: TextStyle?, val indent: Float, val image: ImageBitmap?, val src: String)
            fun partsOf(p: Placed): List<Part> = p.cell.parts.mapNotNull { cp ->
                when (val b = chapter.blocks[cp.block]) {
                    is Para -> {
                        val a = cp.start.coerceIn(0, b.text.length); val e = cp.end.coerceIn(a, b.text.length)
                        val own = Para(b.text.substring(a, e), b.styles.mapNotNull { s -> val x = (s.start - a).coerceIn(0, e - a); val y2 = (s.end - a).coerceIn(0, e - a); if (y2 > x) s.copy(start = x, end = y2) else null },
                            if (b.kind == ParaKind.PRE || b.kind == ParaKind.ITEM) b.kind else ParaKind.BODY, if (b.kind == ParaKind.ITEM) (b.depth - 1).coerceAtLeast(0) else 0, b.center, if (a == 0) b.marker else "")
                        val (text, style, indent) = styled(own, spec)
                        val st = style.copy(fontSize = (spec.textSize * 0.92f).sp, textAlign = if (own.center) TextAlign.Center else TextAlign.Start, textIndent = null,
                            fontWeight = if (p.head) FontWeight(maxOf(600, spec.weight + 200).coerceAtMost(900)) else style.fontWeight,
                            lineHeight = minOf(1.35f, spec.line).em,
                            hyphens = androidx.compose.ui.text.style.Hyphens.None, lineBreak = androidx.compose.ui.text.style.LineBreak.Simple)
                        Part(cp.block, a, own, text, st, indent + if (own.marker.isNotEmpty()) body * 1.2f * d else 0f, null, "")
                    }
                    is Picture -> images(b.src)?.let { Part(cp.block, 0, null, null, null, 0f, it, b.src) }
                    else -> null
                }
            }
            val parts = placed.map { partsOf(it) }
            // HOW WIDE EACH COLUMN: as wide as its longest cell where the page has room for all; otherwise the columns
            // with little in them keep their width and the others share what is left, none narrower than its longest word
            // or some nine letters' worth. A table that still does not fit is wider than the page and moves sideways.
            val em = body * d
            val nat = FloatArray(nCols); val least = FloatArray(nCols)
            val cellNat = FloatArray(placed.size); val cellLeast = FloatArray(placed.size)
            for ((k, p) in placed.withIndex()) {
                var n = 0f; var l = 0f
                for (part in parts[k]) {
                    if (part.text != null) {
                        val w = measurer.measure(part.text, part.style!!, density = Density(d)).size.width + part.indent
                        val len = part.text.length.coerceAtLeast(1)
                        val word = part.text.text.split(' ', '\n', '\u00AD', '-').maxOfOrNull { it.length } ?: 0
                        n = maxOf(n, w); l = maxOf(l, minOf(w, (w - part.indent) * (word + 1) / len + part.indent))
                    } else if (part.image != null) { val w = minOf(part.image.width * 1.5f * d, em * 12); n = maxOf(n, w); l = maxOf(l, minOf(w, em * 4)) }
                }
                cellNat[k] = n + 2 * padX + 1; cellLeast[k] = l + 2 * padX + 1
                if (p.cs == 1) { nat[p.col] = maxOf(nat[p.col], cellNat[k]); least[p.col] = maxOf(least[p.col], cellLeast[k]) }
            }
            for (c in 0 until nCols) { if (nat[c] == 0f) nat[c] = 2 * padX + em; if (least[c] == 0f) least[c] = nat[c] }
            for ((k, p) in placed.withIndex()) if (p.cs > 1) {
                val has = (p.col until p.col + p.cs).sumOf { nat[it].toDouble() }.toFloat()
                if (cellNat[k] > has) for (c in p.col until p.col + p.cs) nat[c] += (cellNat[k] - has) / p.cs
            }
            val avail = spec.textWidth.toFloat()
            val widths = FloatArray(nCols)
            if (nat.sum() <= avail) {
                // a table that nearly fills the line fills it; a small one stays small
                val k = if (nat.sum() > avail * 0.6f) avail / nat.sum() else 1f
                for (c in 0 until nCols) widths[c] = nat[c] * k
            } else {
                val floor = FloatArray(nCols) { minOf(nat[it], maxOf(least[it], em * 5f + 2 * padX)) }
                val left = avail - floor.sum()
                val want = (0 until nCols).sumOf { (nat[it] - floor[it]).toDouble() }.toFloat()
                for (c in 0 until nCols) widths[c] = floor[c] + if (left > 0f && want > 0f) left * (nat[c] - floor[c]) / want else 0f
            }
            val full = widths.sum()
            val colX = FloatArray(nCols + 1); for (c in 0 until nCols) colX[c + 1] = colX[c] + widths[c]
            // where the table starts on the line: at the words' own start
            val base = spec.marginX + if (t.rtl && full < avail) avail - full else 0f
            fun leftOf(p: Placed): Float = if (t.rtl) base + full - colX[p.col + p.cs] else base + colX[p.col]
            fun widthOf(p: Placed): Float = colX[p.col + p.cs] - colX[p.col]
            // every cell's words measured in its column
            class Laid(val part: Part, val laid: LaidText?, val layout: TextLayoutResult?, val marker: TextLayoutResult?, val h: Float, val w: Float)
            val laid = placed.mapIndexed { k, p ->
                val inner = (widthOf(p) - 2 * padX).coerceAtLeast(20f)
                parts[k].map { part ->
                    if (part.text != null) {
                        fun measure() = measurer.measure(part.text, part.style!!, constraints = Constraints.fixedWidth((inner - part.indent).toInt().coerceAtLeast(20)), density = Density(d))
                        val lay = measure()
                        val mk = part.para!!.marker.takeIf { it.isNotEmpty() }?.let { measurer.measure(AnnotatedString(it), part.style!!.copy(textAlign = TextAlign.Start), density = Density(d)) }
                        Laid(part, LaidText(lay, ::measure), lay, mk, lay.size.height.toFloat(), inner)
                    } else {
                        val img = part.image!!
                        val k2 = minOf(1.5f * d, inner / img.width, (spec.bottom - spec.marginTop) * 0.5f / img.height)
                        Laid(part, null, null, null, img.height * k2, img.width * k2)
                    }
                }
            }
            val partGap = body * 0.25f * d
            val cellH = FloatArray(placed.size) { k -> laid[k].sumOf { it.h.toDouble() }.toFloat() + partGap * (laid[k].size - 1).coerceAtLeast(0) + 2 * padY }
            val rowH = FloatArray(nRows) { em * 0.6f + 2 * padY }
            for ((k, p) in placed.withIndex()) if (p.rs == 1) rowH[p.row] = maxOf(rowH[p.row], cellH[k])
            for ((k, p) in placed.withIndex()) if (p.rs > 1) {
                val has = (p.row until p.row + p.rs).sumOf { rowH[it].toDouble() }.toFloat()
                if (cellH[k] > has) rowH[p.row + p.rs - 1] += cellH[k] - has
            }
            // rows that a cell runs down through stay together on a page; the head's rows are one such group
            val groupEnd = IntArray(nRows) { it }
            for (p in placed) if (p.rs > 1) groupEnd[p.row] = maxOf(groupEnd[p.row], p.row + p.rs - 1)
            val heads = t.rows.indexOfFirst { !it.header }.let { if (it < 0) 0 else it }
            if (heads > 0) groupEnd[0] = maxOf(groupEnd[0], heads - 1)
            val headH = (0 until heads).sumOf { rowH[it].toDouble() }.toFloat()
            val pageH = spec.bottom - spec.marginTop
            val repeatHead = heads in 1 until nRows && headH <= pageH * 0.3f

            var box: TableBox? = null
            var lines = ArrayList<Float>()
            fun line(yy: Float, strong: Float) { lines += base; lines += base + full; lines += yy; lines += strong }
            fun open() {
                if (cur.isNotEmpty()) y += gap * 1.2f
                box = TableBox(spec.marginX, y, minOf(full, avail), full, t.rtl); lines = ArrayList()
                line(y, 1f)
            }
            fun close() {
                val b = box ?: return
                b.h = y - b.y
                line(y, 1f)
                cur += GridPiece(t.first, b.y, b, lines.toFloatArray())
                box = null
            }
            fun put(r0: Int, r1: Int, again: Boolean) {
                val b = box!!
                var top = y
                val tops = FloatArray(nRows)
                for (r in r0..r1) { tops[r] = top; top += rowH[r] }
                for ((k, p) in placed.withIndex()) if (p.row in r0..r1) {
                    var yy = tops[p.row] + padY
                    val left = leftOf(p)
                    for (l in laid[k]) {
                        if (l.layout != null) cur += TextPiece(l.part.block, yy, left + padX + (if (l.layout.layoutInput.text.isNotEmpty() && l.layout.getParagraphDirection(0) == androidx.compose.ui.text.style.ResolvedTextDirection.Rtl) 0f else l.part.indent), l.laid!!, 0, l.layout.lineCount, chapter.starts[l.part.block] + l.part.start, l.marker, l.part.para!!, b, left, left + widthOf(p), again)
                        else cur += PicturePiece(l.part.block, yy, left + padX, l.w, l.h, l.part.image!!, l.part.src, b)
                        yy += l.h + partGap
                    }
                }
                // a line under each row that no cell runs down through; under the head a strong one
                for (row in r0..r1) if (row < nRows - 1 && placed.none { it.row <= row && it.row + it.rs - 1 > row }) line(tops[row] + rowH[row], if (row == heads - 1) 1f else 0.35f)
                y = top
            }
            fun firstOffset(r0: Int, r1: Int): Int? = placed.filter { it.row in r0..r1 }.flatMap { it.cell.parts }.minOfOrNull { chapter.starts[it.block] + it.start }

            var r = 0
            var lastOffset = chapter.starts[t.first]
            while (r < nRows) {
                var end = groupEnd[r]
                var q = r
                while (q <= end) { end = maxOf(end, groupEnd[q]); q++ }
                val h = (r..end).sumOf { rowH[it].toDouble() }.toFloat()
                val from = firstOffset(r, end) ?: lastOffset
                lastOffset = from
                val needsHead = repeatHead && r >= heads
                val b0 = box
                if (b0 == null || y + h > spec.bottom) {
                    // the table's start, its going on over a page, or after rows that were set as plain paragraphs
                    val headAgain = needsHead && (b0 != null || r > heads)
                    val need = h + if (headAgain) headH else 0f
                    close()
                    if (need > pageH) {
                        // rows taller than a whole page cannot stand side by side: their words are set as paragraphs, one cell under another
                        for (i in placed.filter { it.row in r..end }.flatMap { it.cell.parts }.map { it.block }.distinct().sorted()) (chapter.blocks[i] as? Para)?.let { para(i, it) }
                        r = end + 1; continue
                    }
                    if (cur.isNotEmpty() && (b0 != null || y + gap * 1.2f + need > spec.bottom)) newPage(from)
                    open()
                    if (headAgain) put(0, heads - 1, true)
                }
                put(r, end, false)
                r = end + 1
            }
            close()
        }

        val tableAt = chapter.tables.associateBy { it.first }
        var skipTo = -1
        for ((i, block) in chapter.blocks.withIndex()) {
            if (i <= skipTo) continue
            val blockStart = chapter.starts[i]
            val t = tableAt[i]
            if (t != null) { table(t); skipTo = t.last; continue }
            when (block) {
                is Para -> para(i, block)
                is Picture -> {
                    val img = images(block.src) ?: continue
                    val maxW = spec.textWidth.toFloat()
                    val maxH = spec.bottom - spec.marginTop
                    // pictures never drawn larger than they are (at 1.5× for a dense screen), always inside the page
                    val natural = if (spec.full) minOf(maxW / img.width, maxH / img.height) else minOf(1.5f * spec.density, maxW / img.width, maxH / img.height)
                    val w = img.width * natural; val h = img.height * natural
                    val before = if (cur.isEmpty()) 0f else gap
                    if (y + before + h > spec.bottom && cur.isNotEmpty()) newPage(blockStart)
                    val top = if (spec.full && cur.isEmpty()) (maxH - h) / 2 else y + (if (cur.isEmpty()) 0f else gap)
                    cur += PicturePiece(i, top, spec.marginX + (maxW - w) / 2, w, h, img, block.src)
                    y = top + h
                }
                is Rule -> {
                    if (y + gap * 2 > spec.bottom && cur.isNotEmpty()) newPage(blockStart)
                    cur += RulePiece(i, y + gap)
                    y += gap * 2
                }
            }
        }
        if (cur.isNotEmpty() || pages.isEmpty()) newPage(chapter.text.length)
        return ChapterPages(index, pages)
    }

    /** Longer than this, a paragraph is measured in stretches. */
    private const val LONG = 12_000

    private val HEADINGS = setOf(ParaKind.H1, ParaKind.H2, ParaKind.H3, ParaKind.H4, ParaKind.H5, ParaKind.H6)

    private fun spaceFactor(k: ParaKind) = when (k) { in HEADINGS -> 2.2f; ParaKind.ITEM -> 0.4f; else -> 1f }

    /** A paragraph as styled text, its paragraph style, and its left indent in pixels. */
    fun styled(p: Para, spec: PageSpec): Triple<AnnotatedString, TextStyle, Float> {
        val size = when (p.kind) {
            ParaKind.H1 -> 1.55f; ParaKind.H2 -> 1.35f; ParaKind.H3 -> 1.18f; ParaKind.H4, ParaKind.H5, ParaKind.H6 -> 1.05f
            ParaKind.PRE -> 0.88f; ParaKind.CAPTION -> 0.86f; else -> 1f
        }
        val heading = p.kind in HEADINGS
        val indentDp = when (p.kind) { ParaKind.ITEM -> 22f * p.depth; ParaKind.QUOTE -> 20f * p.depth; else -> 0f }
        val style = TextStyle(
            color = if (p.kind == ParaKind.CAPTION) spec.muted else spec.ink,
            fontSize = (spec.textSize * size).sp,
            fontWeight = if (heading) FontWeight(maxOf(600, spec.weight + 200).coerceAtMost(900)) else FontWeight(spec.weight),
            fontStyle = if (p.kind == ParaKind.CAPTION) FontStyle.Italic else FontStyle.Normal,
            fontFamily = if (p.kind == ParaKind.PRE) FontFamily.Monospace else spec.face ?: if (spec.sans) FontFamily.SansSerif else FontFamily.Serif,
            lineHeight = (if (heading) minOf(1.3f, spec.line) else spec.line).em,
            lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
            textAlign = when {
                p.center || heading -> TextAlign.Center
                spec.justify && (p.kind == ParaKind.BODY || p.kind == ParaKind.QUOTE) -> TextAlign.Justify
                else -> TextAlign.Start
            },
            // the words' own direction decides where a line starts: an Arabic or Hebrew paragraph begins at the right, and
            // its last line (which a straight right edge leaves short) ends at the left, not the other way round
            textDirection = androidx.compose.ui.text.style.TextDirection.Content,
            // a paragraph's first line set in, as printed books do; never a heading, a centred line, a list or a quote
            textIndent = if (spec.indentEm > 0f && p.kind == ParaKind.BODY && !p.center) androidx.compose.ui.text.style.TextIndent(firstLine = (spec.textSize * spec.indentEm).sp) else null,
            hyphens = if (spec.hyphens && !heading) androidx.compose.ui.text.style.Hyphens.Auto else androidx.compose.ui.text.style.Hyphens.None,
            lineBreak = if (spec.hyphens && !heading) androidx.compose.ui.text.style.LineBreak.Paragraph else androidx.compose.ui.text.style.LineBreak.Simple,
            localeList = if (spec.language.isNotBlank()) androidx.compose.ui.text.intl.LocaleList(spec.language) else null,
        )
        // A NOTE'S NUMBER is drawn with the typeface's own small raised figures, letter for letter: a letter shifted up pushed
        // its whole line away from the one above it
        fun figures(s: com.eumeter.eubooks.core.Style) = s.sup && p.text.substring(s.start, s.end).all { it in '0'..'9' || it == ',' }
        val shown = StringBuilder(p.text); for (s in p.styles) if (s.start < s.end && s.end <= p.text.length && figures(s)) for (i in s.start until s.end) if (p.text[i] in '0'..'9') shown.setCharAt(i, RAISED[p.text[i] - '0'])
        val text = AnnotatedString.Builder(shown.toString()).apply {
            for (s in p.styles) {
                if (s.start >= s.end || s.end > p.text.length) continue
                val figures = figures(s)
                addStyle(SpanStyle(
                    fontWeight = if (s.bold) FontWeight.Bold else null,
                    fontStyle = if (s.italic) FontStyle.Italic else null,
                    fontFamily = if (s.mono) FontFamily.Monospace else null,
                    baselineShift = when { figures -> null; s.sup -> BaselineShift.Superscript; s.sub -> BaselineShift.Subscript; else -> null },
                    fontSize = if (!figures && (s.sup || s.sub)) 0.72.em else androidx.compose.ui.unit.TextUnit.Unspecified,
                    textDecoration = when {
                        s.underline && s.strike -> TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough))
                        s.underline || s.href != null -> TextDecoration.Underline
                        s.strike -> TextDecoration.LineThrough
                        else -> null
                    },
                    color = if (s.href != null) spec.link else Color.Unspecified,
                ), s.start, s.end)
            }
        }.toAnnotatedString()
        return Triple(text, style, indentDp * spec.density)
    }
}
