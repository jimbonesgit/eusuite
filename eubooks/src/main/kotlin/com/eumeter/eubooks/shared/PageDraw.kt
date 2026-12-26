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
data class Marked(val start: Int, val end: Int, val color: Color, /** It has a note: a small mark stands at its end, in the ink. */ val note: Boolean = false)

/** What a page is drawn with. */
data class PageLook(val paper: Color, val ink: Color, val muted: Color)

/**
 * DRAWS ONE PAGE from its measured lines: highlights behind the words, the
 * words, pictures, rules, and the place line at the foot. Used for the page
 * at rest and, unchanged, for both sides of a page in mid-turn (Turn.kt).
 */
fun DrawScope.drawPage(page: Page?, look: PageLook, marks: List<Marked>, selection: IntRange?, selColor: Color, foot: TextLayoutResult?,
                       /** Small words in the top margin, at its start and its end (the chapter's name; the time, the battery): the person's choice, off unless asked. */
                       head: TextLayoutResult? = null, headEnd: TextLayoutResult? = null,
                       /** A book read from the right: the small words in the top margin change sides. */ rtl: Boolean = false) {
    drawRect(look.paper)
    if (page == null) return
    for (piece in page.pieces) when (piece) {
        is TextPiece -> inBox(piece.box) {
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
                    // a highlight with a note says so on the page: a small dot after its last letter, at the letters' top
                    for (m in marks) if (m.note && m.end > a && m.end <= b) {
                        val last = (m.end - 1 - piece.blockStart).coerceIn(0, (piece.layout.layoutInput.text.length - 1).coerceAtLeast(0))
                        if (piece.layout.layoutInput.text.isNotEmpty()) piece.layout.getBoundingBox(last).let { r -> drawCircle(look.ink, NOTE_DOT * density, Offset(if (piece.fromRight) r.left else r.right, r.top + NOTE_DOT * 1.6f * density)) }
                    }
                    // a list's mark stands before its words: at their right when they are written from the right
                    piece.marker?.let { mk -> drawText(mk, topLeft = Offset(if (piece.fromRight) piece.layout.size.width + 8f * density else -mk.size.width - 8f * density, piece.layout.getLineTop(0))) }
                }
                // READINGS OVER WORDS (ruby): small, over the middle of the words they are of, on that line (outside the
                // clip: over a page's first line they stand in the margin). A reading wider than its words lies over
                // their neighbours' room; vertical writing is not set.
                for (r in piece.rubies) {
                    val ln = piece.layout.getLineForOffset(r.start)
                    if (ln < piece.fromLine || ln >= piece.toLine) continue
                    val last = minOf(r.end, piece.layout.getLineEnd(ln, visibleEnd = true)).coerceAtLeast(r.start + 1)
                    val a = piece.layout.getBoundingBox(r.start); val b = piece.layout.getBoundingBox(last - 1)
                    val mid = (minOf(a.left, b.left) + maxOf(a.right, b.right)) / 2
                    val glyph = piece.layout.layoutInput.style.fontSize.toPx()
                    drawText(r.layout, topLeft = Offset(mid - r.layout.size.width / 2f, piece.layout.getLineBaseline(ln) - glyph * 0.9f - r.layout.size.height * 0.92f))
                }
            }
        }
        is PicturePiece -> inBox(piece.box) { drawImage(piece.image, dstOffset = IntOffset(piece.x.toInt(), piece.y.toInt()), dstSize = IntSize(piece.w.toInt(), piece.h.toInt())) }
        is GridPiece -> {
            val b = piece.box
            inBox(b) {
                var i = 0
                while (i + 3 < piece.lines.size) {
                    val l = piece.lines
                    drawLine(look.muted.copy(alpha = 0.25f + 0.45f * l[i + 3]), Offset(l[i] - b.shift, l[i + 2]), Offset(l[i + 1] - b.shift, l[i + 2]), strokeWidth = (if (l[i + 3] >= 1f) 1.2f else 0.8f) * density)
                    i += 4
                }
            }
            // wider than the page: a small bar under it says there is more to the side, and how far along it stands
            if (b.max > 0f) {
                val at = b.y + b.h + 4f * density; val thick = 2.5f * density
                drawLine(look.muted.copy(alpha = 0.2f), Offset(b.x, at), Offset(b.x + b.w, at), strokeWidth = thick, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                val len = b.w * b.w / b.full; val from = b.x + b.shift / b.full * b.w
                drawLine(look.muted.copy(alpha = 0.75f), Offset(from, at), Offset(from + len, at), strokeWidth = thick, cap = androidx.compose.ui.graphics.StrokeCap.Round)
            }
        }
        is RulePiece -> drawLine(look.muted.copy(alpha = 0.5f), Offset(size.width * 0.4f, piece.y), Offset(size.width * 0.6f, piece.y), strokeWidth = 1.2f * density)
    }
    foot?.let { drawText(it, topLeft = Offset((size.width - it.size.width) / 2, size.height - 28f * density)) }
    (if (rtl) headEnd else head)?.let { drawText(it, topLeft = Offset(20f * density, 8f * density)) }
    (if (rtl) head else headEnd)?.let { drawText(it, topLeft = Offset(size.width - it.size.width - 20f * density, 8f * density)) }
}

/** The mark of a note at its highlight's end: its half width, in dp. */
internal const val NOTE_DOT = 2.6f

/** What is in a table is drawn through the table's box: a table wider than the page shows only what the box holds. */
private inline fun DrawScope.inBox(box: TableBox?, draw: DrawScope.() -> Unit) {
    if (box == null) draw() else clipRect(box.x, box.y - density, box.x + box.w, box.y + box.h + density) { draw() }
}

/**
 * The words under a point: a paragraph's lines by their height on the page; in a table, the cell the point is in (cells
 * stand side by side, so the height alone does not say which). [nearest]: when the point is on none, the nearest.
 */
private fun Page.textAt(p: Offset, nearest: Boolean = false): TextPiece? {
    val texts = pieces.filterIsInstance<TextPiece>()
    val level = texts.filter { p.y >= it.y && p.y <= it.y + it.height }
    level.firstOrNull { it.box == null }?.let { return it }
    level.firstOrNull { it.box!!.holds(p) && p.x >= it.cellLeft && p.x <= it.cellRight }?.let { return it }
    if (!nearest) return null
    return texts.minByOrNull { t ->
        val dy = if (p.y < t.y) t.y - p.y else if (p.y > t.y + t.height) p.y - (t.y + t.height) else 0f
        val dx = if (t.box == null) 0f else if (p.x < t.cellLeft) t.cellLeft - p.x else if (p.x > t.cellRight) p.x - t.cellRight else 0f
        dy + dx
    }
}

/** The table wider than the page that a point is on, if any: a drag sideways there moves the table, not the page. */
fun Page.wideTableAt(p: Offset): TableBox? = pieces.firstNotNullOfOrNull { (it as? GridPiece)?.box?.takeIf { b -> b.max > 0f && p.x >= b.x && p.x <= b.x + b.w && p.y >= b.y && p.y <= b.y + b.h + 12f } }

/** How far down this page the line holding chapter offset [o] begins (continuous reading: the line to bring to the top). */
fun Page.lineTop(o: Int): Float {
    val texts = pieces.filterIsInstance<TextPiece>().filter { !it.repeat }
    val piece = texts.firstOrNull { o >= it.startOffset && o < it.endOffset } ?: texts.filter { it.endOffset > o }.minByOrNull { it.startOffset } ?: return 0f
    val line = piece.layout.getLineForOffset((o - piece.blockStart).coerceIn(0, piece.layout.layoutInput.text.length)).coerceIn(piece.fromLine, piece.toLine - 1)
    return (piece.y + piece.layout.getLineTop(line) - piece.top).coerceAtLeast(0f)
}

/** The chapter offset at which the first line begins that still shows when the page is cut off [y] pixels down (continuous reading). */
fun Page.lineAt(y: Float): Int {
    if (y <= 0f) return start
    val piece = pieces.filterIsInstance<TextPiece>().filter { !it.repeat && it.y + it.height > y + 1f }.minByOrNull { it.startOffset } ?: return start
    for (l in piece.fromLine until piece.toLine) if (piece.y + piece.layout.getLineBottom(l) - piece.top > y + 1f) return (piece.blockStart + piece.layout.getLineStart(l)).coerceIn(start, maxOf(start, end - 1))
    return piece.startOffset.coerceIn(start, maxOf(start, end - 1))
}

/** The chapter offset under a point of the page, or null when the point is on no words. */
fun Page.offsetAt(p: Offset, nearest: Boolean = false): Int? {
    val hit = textAt(p, nearest) ?: return null
    val local = Offset(p.x - hit.x, (p.y - hit.y + hit.top).coerceIn(hit.top, hit.top + hit.height - 0.5f))
    val o = hit.layout.getOffsetForPosition(local)
    return (hit.blockStart + o).coerceIn(hit.startOffset, hit.endOffset)
}

/** Whether a point lies on the book's words (a drag from there selects them; from anywhere else it turns the page). */
fun Page.onWords(p: Offset): Boolean {
    val piece = textAt(p) ?: return false
    return p.x >= piece.x - 6f && p.x <= piece.x + piece.layout.size.width + 6f
}

/** Where the letter at chapter offset [o] stands on this page; null when it is on another. */
fun Page.boxOf(o: Int): androidx.compose.ui.geometry.Rect? {
    val piece = pieces.filterIsInstance<TextPiece>().let { all -> all.firstOrNull { !it.repeat && o >= it.startOffset && o < it.endOffset } ?: all.firstOrNull { o >= it.startOffset && o < it.endOffset } } ?: return null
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
    val piece = textAt(p) ?: return null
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
