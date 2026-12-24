package com.eumeter.eubooks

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

class TextPiece(
    override val block: Int,
    override val y: Float,
    val x: Float,
    val layout: TextLayoutResult,
    val fromLine: Int,
    /** Exclusive. */
    val toLine: Int,
    /** Where the paragraph starts in the chapter's text. */
    val blockStart: Int,
    /** A list item's marker, drawn before its first line. */
    val marker: TextLayoutResult?,
    /** The paragraph itself (its links). */
    val para: Para,
) : Piece {
    val top: Float get() = layout.getLineTop(fromLine)
    val height: Float get() = layout.getLineBottom(toLine - 1) - top
    val startOffset: Int get() = blockStart + layout.getLineStart(fromLine)
    val endOffset: Int get() = blockStart + layout.getLineEnd(toLine - 1)
}

class PicturePiece(override val block: Int, override val y: Float, val x: Float, val w: Float, val h: Float, val image: ImageBitmap, val src: String = "") : Piece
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
            val end = cur.filterIsInstance<TextPiece>().maxOfOrNull { it.endOffset } ?: pageStart
            pages += Page(index, pages.size, cur, pageStart, maxOf(end, pageStart))
            cur = ArrayList(); y = spec.marginTop; pageStart = nextStart
        }

        for ((i, block) in chapter.blocks.withIndex()) {
            val blockStart = chapter.starts[i]
            when (block) {
                is Para -> {
                    val (text, style, indent) = styled(block, spec)
                    val layout = measurer.measure(text, style, constraints = Constraints(maxWidth = (spec.textWidth - indent).toInt().coerceAtLeast(40)), density = Density(spec.density))
                    val marker = block.marker.takeIf { it.isNotEmpty() }?.let { measurer.measure(AnnotatedString(it), style.copy(textIndent = null, textAlign = TextAlign.Start), density = Density(spec.density)) }
                    val before = if (cur.isEmpty()) 0f else gap * spaceFactor(block.kind) * (if (block.kind == ParaKind.BODY) spec.paraGap else 1f)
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
                        cur += TextPiece(i, y + space, spec.marginX + indent, layout, line, k, blockStart, if (line == 0) marker else null, block)
                        y += space + (layout.getLineBottom(k - 1) - top0)
                        space = 0f
                        line = k
                        if (line < layout.lineCount) newPage(blockStart + layout.getLineStart(line))
                    }
                }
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
        val text = AnnotatedString.Builder(p.text).apply {
            for (s in p.styles) {
                if (s.start >= s.end || s.end > p.text.length) continue
                addStyle(SpanStyle(
                    fontWeight = if (s.bold) FontWeight.Bold else null,
                    fontStyle = if (s.italic) FontStyle.Italic else null,
                    fontFamily = if (s.mono) FontFamily.Monospace else null,
                    baselineShift = when { s.sup -> BaselineShift.Superscript; s.sub -> BaselineShift.Subscript; else -> null },
                    fontSize = if (s.sup || s.sub) 0.72.em else androidx.compose.ui.unit.TextUnit.Unspecified,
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
