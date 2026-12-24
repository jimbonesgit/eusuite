package com.eumeter.eubooks.core

import java.io.File

/**
 * WHAT A PDF LIBRARY GIVES (PDFBox on the computer, its Android port on the
 * phone): the letters where they stand, the pictures, the outline. What they
 * MEAN (lines, columns, paragraphs, chapters, notes) is worked out in
 * [PdfBook], once, for both. Measures are points; y grows downwards from the
 * page's top, and a letter's y is the line it stands on.
 */
class Glyph(
    val text: String, val x: Float, val y: Float, val w: Float, val size: Float,
    val bold: Boolean = false, val italic: Boolean = false, val mono: Boolean = false,
    /** How wide this font's space is, in points; 0 when the font doesn't say. */
    val space: Float = 0f,
)

class PdfImage(val x: Float, val y: Float, val w: Float, val h: Float,
    /** The same picture drawn again (a logo on every page) has the same key. */
    val key: String,
    /** JPEG or PNG; null when it can't be read. */
    val bytes: () -> ByteArray?)

class PdfPage(val width: Float, val height: Float, val glyphs: List<Glyph>, val images: List<PdfImage> = emptyList(),
    /** Its letters stand another way than the page is shown (a table printed sideways): [glyphs] are then no places on the page as it is drawn. */
    val turned: Boolean = false)

class PdfMark(val title: String, val page: Int, /** From the page's top; null when the outline only names the page. */ val y: Float?, val depth: Int)

/** A place on a page that leads somewhere when pressed: to [page] of this PDF (from its top at [top], when the link says), or out to [uri]. In points from the page's top left, as it is shown. */
class PdfLink(val x: Float, val y: Float, val w: Float, val h: Float, val page: Int = -1, val top: Float? = null, val uri: String? = null)

interface PdfSource : AutoCloseable {
    val pageCount: Int
    val title: String
    val author: String
    val language: String
    val outline: List<PdfMark>
    fun page(i: Int): PdfPage
    /** Page [i] drawn as it was printed, [width] pixels wide, as JPEG or PNG. */
    fun picture(i: Int, width: Int): ByteArray?
    /** A part of page [i], in points, drawn [width] pixels wide. */
    fun part(i: Int, x: Float, y: Float, w: Float, h: Float, width: Int): ByteArray? = null
    /** Page [i]'s width and height in points, as it is shown (turned as the file says); its letters are not read for it. */
    fun size(i: Int): Pair<Float, Float> = page(i).let { it.width to it.height }
    /** What can be pressed on page [i]. */
    fun links(i: Int): List<PdfLink> = emptyList()
    /**
     * What on page [i] this platform cannot draw, in words for the person ("a picture stored as JPEG 2000"); null when
     * it can draw all of it. Such a page must say so and never just come out empty.
     */
    fun undrawn(i: Int): String? = null
    /** Each page's number as the PDF itself calls it ("iv", "12", "A-3"), one per page; null when it names none. */
    val labels: List<String>? get() = null
}

/** Opens a PDF; each platform brings its own. Throws [BookException] for a locked or broken one. */
fun interface PdfOpener { fun open(file: File): PdfSource }

/**
 * A PDF'S PAGES AS THEY WERE PRINTED, as a book of pictures: for a scan, which
 * has no words to set anew, and for looking at any PDF's own pages.
 */
class PrintedPages(private val pdf: PdfSource, private val width: Int = 1600) : Book {
    override val title = pdf.title
    override val authors = listOf(pdf.author).filter { it.isNotBlank() }
    override val language = pdf.language
    override val cover = "page/0"
    override val fixed = true
    override val chapters: List<Chapter> = object : AbstractList<Chapter>() {
        override val size = pdf.pageCount
        override fun get(index: Int) = Chapter("page/$index", listOf(Picture("page/$index", "Page ${index + 1}")), emptyMap())
    }
    override val toc by lazy { pdf.outline.map { TocEntry(it.title, it.page.coerceIn(0, (pdf.pageCount - 1).coerceAtLeast(0)), 0, it.depth) } }
    override val pages by lazy { (0 until pdf.pageCount).map { PageMark("${it + 1}", it, 0) } }
    override fun locate(target: String): Pair<Int, Int>? = target.substringAfter("page/", "").toIntOrNull()?.takeIf { it in 0 until pdf.pageCount }?.let { it to 0 }
    override fun resource(path: String): ByteArray? = path.substringAfter("page/", "").let { p ->
        // "page/3" as it is read, "page/3@3200" larger, to look at closely
        val i = p.substringBefore('@').toIntOrNull()?.takeIf { it in 0 until pdf.pageCount } ?: return@let null
        synchronized(pdf) { runCatching { pdf.picture(i, p.substringAfter('@', "").toIntOrNull()?.coerceIn(200, 4000) ?: width) }.getOrNull() }
    }
    override fun close() = synchronized(pdf) { pdf.close() }
}
