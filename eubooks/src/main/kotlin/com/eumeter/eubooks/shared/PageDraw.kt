package com.eumeter.eubooks

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize

/** A highlight to draw: a range of the chapter's text in a colour. */
data class Marked(val start: Int, val end: Int, val color: Color)

/** What a page is drawn with. */
data class PageLook(val paper: Color, val ink: Color, val muted: Color)

/**
 * DRAWS ONE PAGE from its measured lines: highlights behind the words, the
 * words, pictures, rules, and the place line at the foot. Used for the page
 * at rest and, unchanged, for both sides of a page in mid-turn (Turn.kt).
 */
fun DrawScope.drawPage(page: Page?, look: PageLook, marks: List<Marked>, selection: IntRange?, selColor: Color, foot: TextLayoutResult?,
                       /** Small words in the top margin, at its start and its end (the chapter's name; the time, the battery): the person's choice, off unless asked. */
                       head: TextLayoutResult? = null, headEnd: TextLayoutResult? = null) {
    drawRect(look.paper)
    if (page == null) return
    for (piece in page.pieces) when (piece) {
        is TextPiece -> {
            val top = piece.top
            val bottom = piece.layout.getLineBottom(piece.toLine - 1)
            translate(piece.x, piece.y - top) {
                // only this page's lines of the paragraph; a marker may sit left of the text
                clipRect(left = -piece.x, top = top, right = size.width, bottom = bottom) {
                    val a = piece.startOffset; val b = piece.endOffset
                    for (m in marks) if (m.end > a && m.start < b) {
                        val s = (m.start - piece.blockStart).coerceIn(0, piece.layout.layoutInput.text.length)
                        val e = (m.end - piece.blockStart).coerceIn(0, piece.layout.layoutInput.text.length)
                        if (e > s) drawPath(piece.layout.getPathForRange(s, e), m.color)
                    }
                    if (selection != null && selection.last >= a && selection.first < b) {
                        val s = (selection.first - piece.blockStart).coerceIn(0, piece.layout.layoutInput.text.length)
                        val e = (selection.last + 1 - piece.blockStart).coerceIn(0, piece.layout.layoutInput.text.length)
                        if (e > s) drawPath(piece.layout.getPathForRange(s, e), selColor)
                    }
                    drawText(piece.layout)
                    piece.marker?.let { mk -> drawText(mk, topLeft = Offset(-mk.size.width - 8f * density, piece.layout.getLineTop(0))) }
                }
            }
        }
        is PicturePiece -> drawImage(piece.image, dstOffset = IntOffset(piece.x.toInt(), piece.y.toInt()), dstSize = IntSize(piece.w.toInt(), piece.h.toInt()))
        is RulePiece -> drawLine(look.muted.copy(alpha = 0.5f), Offset(size.width * 0.4f, piece.y), Offset(size.width * 0.6f, piece.y), strokeWidth = 1.2f * density)
    }
    foot?.let { drawText(it, topLeft = Offset((size.width - it.size.width) / 2, size.height - 28f * density)) }
    head?.let { drawText(it, topLeft = Offset(20f * density, 8f * density)) }
    headEnd?.let { drawText(it, topLeft = Offset(size.width - it.size.width - 20f * density, 8f * density)) }
}

/** The chapter offset under a point of the page, or null when the point is on no words. */
fun Page.offsetAt(p: Offset, nearest: Boolean = false): Int? {
    val texts = pieces.filterIsInstance<TextPiece>()
    val hit = texts.firstOrNull { p.y >= it.y && p.y <= it.y + it.height }
        ?: if (nearest) texts.minByOrNull { minOf(kotlin.math.abs(p.y - it.y), kotlin.math.abs(p.y - (it.y + it.height))) } else null
    hit ?: return null
    val local = Offset(p.x - hit.x, (p.y - hit.y + hit.top).coerceIn(hit.top, hit.top + hit.height - 0.5f))
    val o = hit.layout.getOffsetForPosition(local)
    return (hit.blockStart + o).coerceIn(hit.startOffset, hit.endOffset)
}

/** Whether a point lies on the book's words (a drag from there selects them; from anywhere else it turns the page). */
fun Page.onWords(p: Offset): Boolean {
    val piece = pieces.filterIsInstance<TextPiece>().firstOrNull { p.y >= it.y && p.y <= it.y + it.height } ?: return false
    return p.x >= piece.x - 6f && p.x <= piece.x + piece.layout.size.width + 6f
}

/** Where the letter at chapter offset [o] stands on this page; null when it is on another. */
fun Page.boxOf(o: Int): androidx.compose.ui.geometry.Rect? {
    val piece = pieces.filterIsInstance<TextPiece>().firstOrNull { o >= it.startOffset && o < it.endOffset } ?: return null
    val len = piece.layout.layoutInput.text.length
    if (len == 0) return null
    return piece.layout.getBoundingBox((o - piece.blockStart).coerceIn(0, len - 1)).translate(piece.x, piece.y - piece.top)
}

/** The word around chapter offset [o] on this page, as a chapter range (end exclusive). */
fun Page.wordAt(o: Int): IntRange? {
    val piece = pieces.filterIsInstance<TextPiece>().firstOrNull { o >= it.startOffset && o <= it.endOffset } ?: return null
    val r = piece.layout.getWordBoundary((o - piece.blockStart).coerceIn(0, piece.layout.layoutInput.text.length))
    if (r.collapsed) return null
    return (piece.blockStart + r.start) until (piece.blockStart + r.end)
}

/** The link under a point, if any: its target as resolved in the book ("text/ch2.xhtml#n3", or an outside https://…). */
fun Page.linkAt(p: Offset, slack: Float = 12f): String? = linkStyleAt(p, slack)?.first?.href

/**
 * The link under a point with its own words (a footnote's mark is "3", "*", raised small). [slack]: how far beside the
 * words a press still counts, in pixels: a raised figure is a small thing to hit with a finger.
 */
fun Page.linkStyleAt(p: Offset, slack: Float = 12f): Pair<com.eumeter.eubooks.core.Style, String>? {
    val piece = pieces.filterIsInstance<TextPiece>().firstOrNull { p.y >= it.y && p.y <= it.y + it.height } ?: return null
    val at = Offset(p.x - piece.x, p.y - piece.y + piece.top)
    val local = piece.layout.getOffsetForPosition(at)
    val text = piece.layout.layoutInput.text
    if (text.isEmpty()) return null
    // the words must really be under the finger, not merely the nearest on the line
    val box = piece.layout.getBoundingBox(local.coerceIn(0, text.length - 1))
    if (at.x < box.left - slack || at.x > box.right + slack) return null
    // a link right at the press, or (for a small raised mark) within a letter of it
    val st = piece.para.styles.firstOrNull { it.href != null && local >= it.start && local <= it.end }
        ?: piece.para.styles.firstOrNull { it.href != null && it.sup && local >= it.start - 1 && local <= it.end + 1 } ?: return null
    return st to piece.para.text.substring(st.start.coerceIn(0, piece.para.text.length), st.end.coerceIn(0, piece.para.text.length))
}

/** The picture under a point, by its path in the book. */
fun Page.pictureAt(p: Offset): String? =
    pieces.filterIsInstance<PicturePiece>().firstOrNull { p.x in it.x..it.x + it.w && p.y in it.y..it.y + it.h }?.src
