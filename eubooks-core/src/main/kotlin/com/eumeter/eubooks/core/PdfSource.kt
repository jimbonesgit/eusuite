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
    val bold: Boolean = false, val italic: Boolean = false, mono: Boolean = false,
    /** How wide this font's space is, in points; 0 when the font doesn't say. */
    val space: Float = 0f,
    /** Its font holds the signs of mathematics. */
    val math: Boolean = false,
    /** Its font, which knows whether it is a typewriter's once the document's letters have been seen; without one, [mono] is what was said. */
    private val face: PdfFace? = null,
) {
    private val fixed = mono
    /** Every letter of its font has one width: what is written in it stands on a grid, and its spaces count. */
    val mono get() = face?.mono ?: fixed
    /** What it is set in: one thing for one font. */
    val set: Any? get() = face
    /** The same letter at another place, or with more or less room. */
    fun placed(x: Float, w: Float, space: Float = this.space) = Glyph(text, x, y, w, size, bold, italic, fixed, space, math, face)
}

/**
 * WHAT IS FILLED INTO A FIELD stands between its sides, from [left] to [right]. A page shows only as much of a longer text
 * as its field has room for: here all of it is kept, drawn together so that it does not run through what stands beside the field.
 */
fun filled(gs: List<Glyph>, left: Float, right: Float): List<Glyph> {
    val end = gs.maxOfOrNull { it.x + it.w } ?: return gs
    if (end <= right + 1 || right <= left) return gs
    val by = (right - left) / (end - left)
    return gs.map { it.placed(left + (it.x - left) * by, it.w * by, it.space * by) }
}

/**
 * A PDF MAY SAY WHAT SOME OF ITS LETTERS MEAN ("ActualText"): Hindi, whose letters join and change places, a joined pair, a
 * hyphen that only the line's end asked for. What it says then stands where those letters [gs] are drawn, one after
 * another over the same width; letters that already read so, or that stand on several lines, stay as they are.
 */
fun saidText(said: String, gs: List<Glyph>): List<Glyph> {
    if (gs.isEmpty()) return gs
    val text = said.filter { it >= ' ' }; val a = gs.first()
    if (gs.joinToString("") { it.text } == text || gs.any { kotlin.math.abs(it.y - a.y) > a.size * 0.5f }) return gs
    if (text.isEmpty()) return emptyList()
    val x0 = gs.minOf { it.x }; val x1 = gs.maxOf { it.x + it.w }
    // a letter and the signs that belong to it stay together
    val parts = ArrayList<String>(); var i = 0
    while (i < text.length) { val c = text.codePointAt(i); val n = Character.charCount(c); val s = text.substring(i, i + n)
        val on = parts.isNotEmpty() && Character.getType(c).let { it == Character.NON_SPACING_MARK.toInt() || it == Character.COMBINING_SPACING_MARK.toInt() || it == Character.ENCLOSING_MARK.toInt() }
        if (on) parts[parts.size - 1] += s else parts += s; i += n }
    val rtl = text.any { Character.getDirectionality(it).let { d -> d == Character.DIRECTIONALITY_RIGHT_TO_LEFT || d == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC } }
    val w = (x1 - x0) / parts.size
    return parts.mapIndexed { k, s -> Glyph(s, if (rtl) x1 - (k + 1) * w else x0 + k * w, a.y, w, a.size, a.bold, a.italic, a.mono, a.space, a.math) }
}

/**
 * WHAT A FONT SAYS OF ITS LETTERS, asked once for a font and not once for a letter: by its name, and by the marks the file
 * puts on it ([bold], [italic], [fixed]). TeX's fonts of signs number theirs by letters: "b" is a floor's left bracket, "6"
 * the stroke through "=". A file that says nothing better gives those letters, and they are known ([text]).
 */
class PdfFace(font: String, bold: Boolean, italic: Boolean, fixed: Boolean) {
    private val name = font.substringAfter('+').lowercase()
    val bold = bold || BOLD.containsMatchIn(name)
    val italic = italic || ITALIC.containsMatchIn(name)
    /** How wide each of its letters is, against its size. */
    private val widths = FloatArray(128)
    fun saw(t: String, w: Float) { val c = t.singleOrNull() ?: return; if (c in '!'..'~' && w > 0) widths[c.code] = w }
    /**
     * A TYPEWRITER'S LETTERS HAVE ONE WIDTH, an "i" as wide as an "m". The letters say it, whatever the font is called; its name
     * and the file's mark are asked only where the document has too few of them to tell.
     */
    val mono: Boolean by lazy {
        val thin = NARROW.map { widths[it.code] }.filter { it > 0 }; val other = widths.filterIndexed { c, w -> w > 0 && c.toChar().isLetter() && c.toChar() !in NARROW }
        val least = other.minOrNull() ?: 0f; val most = other.maxOrNull() ?: 0f
        // (a Japanese face gives Latin letters one width too, and is no typewriter)
        val wide = "gothic" in name || "mincho" in name
        when {
            thin.isEmpty() || other.size < 3 || most > least * 1.02f && thin.min() > most * 0.75f -> MONO.containsMatchIn(name) || fixed && !wide
            else -> most <= least * 1.02f && thin.all { it in least * 0.98f..most * 1.02f } && !wide
        }
    }
    val math = MATH.containsMatchIn(name)
    /** How much lower than its place a letter stands that is asked for by its number [code]: TeX's tall brackets, sums and roots hang from the place they are given. [body]: how far its strokes reach down and up from there, against its size. */
    fun hangs(code: Int, body: () -> Pair<Float, Float>?): Float = if (!math) 0f else drops.getOrPut(code) {
        val (low, high) = runCatching(body).getOrNull() ?: return@getOrPut 0f; val d = AXIS - (low + high) / 2; if (high < 0.15f && d > 0.4f) d else 0f }
    private val drops = HashMap<Int, Float>()
    /**
     * THE FONT'S OWN RAISED FIGURES (a note's number, in most books set by a press) and its lowered ones are written in the file as
     * plain ones, in the size of the text and on its line: only how they are drawn tells them. For the figure asked for by [code] of [font]
     * (a file may have several fonts of one name): how far over the line it stands and how large it is, both against the letters' size; null where it is an ordinary one.
     */
    fun small(font: Any, code: Int, body: () -> Pair<Float, Float>?): Pair<Float, Float>? = figures.getOrPut(font) { HashMap() }.getOrPut(code) {
        val (low, high) = runCatching(body).getOrNull() ?: return@getOrPut NONE; val tall = high - low
        if (tall in 0.2f..0.55f && (low > 0.18f || low < -0.04f && high < 0.4f)) low to (tall / 0.68f).coerceAtMost(0.75f) else NONE }.takeIf { it !== NONE }
    private val figures = java.util.WeakHashMap<Any, HashMap<Int, Pair<Float, Float>>>()
    private val signs = if (SY.containsMatchIn(name)) SIGNS else if (EX.containsMatchIn(name)) LARGE else null
    fun text(t: String): String = if (signs == null || t.length != 1) t else signs[t[0]] ?: t
}
private val NONE = 0f to 0f
private val BOLD = Regex("bold|black|heavy|semibold|demi|cmbx|cmb10|-bd|sfbx|sfrb|ecbx|-medi(ital)?$|(libertine|biolinum)[a-z]{0,2}b|[.-]bi?(\\+|$)")
private val ITALIC = Regex("italic|oblique|obli?$|slant|cmti|cmsl|cmmi|-ita?$|sfti|sfsl|sfit|ecti|[a-z]-?ital|(libertine|biolinum)[a-z]{0,3}i$|[.-]b?i(\\+|$)")
/** How high over the line the middle of its signs stands. */
private const val AXIS = 0.25f
private const val NARROW = "ijl.,:;'!|"
private val MONO = Regex("courier|mono(?!type)|nimbusmon|consol|cmtt|cmsltt|cmitt|ectt|sltt|menlo|monaco|typewriter|sftt|inconsolata|sourcecode|firacode|lettergothic")
private val MATH = Regex("^(cm|lm)(mi|sy|ex|bsy|mib)|^ms[ab]m|math|^eu(fm|rm|sm|ex)|^rsfs|^mt(mi|sy|ex)|^(tx|px)(sy|mi|ex)|^symbol|stix.*(size|symbol)|^esint|^wasy|^stmary")
private val SY = Regex("^(cm|lm)b?sy[0-9]"); private val EX = Regex("^(cm|lm)ex[0-9]")
private val SIGNS = mapOf('b' to "\u230A", 'c' to "\u230B", 'd' to "\u2308", 'e' to "\u2309", 'f' to "{", 'g' to "}", 'h' to "\u27E8", 'i' to "\u27E9", 'j' to "|", 'k' to "\u2016", '6' to "\u0338", '0' to "\u2032", '1' to "\u221E", '2' to "\u2208", '8' to "\u2200", '9' to "\u2203", ';' to "\u2205", '!' to "\u2192", '^' to "\u2227", '_' to "\u2228", '[' to "\u222A", '\\' to "\u2229", 'p' to "\u221A")
private val LARGE = mapOf('P' to "\u2211", 'X' to "\u2211", 'Q' to "\u220F", 'Y' to "\u220F", 'R' to "\u222B", 'Z' to "\u222B", 'p' to "\u221A", 'q' to "\u221A", 'r' to "\u221A", 's' to "\u221A")

class PdfImage(val x: Float, val y: Float, val w: Float, val h: Float,
    /** The same picture drawn again (a logo on every page) has the same key. */
    val key: String,
    /** It is stored in a way that cannot be read here: where the page is drawn, its place stays empty. */
    val lost: Boolean = false,
    /** JPEG or PNG; null when it can't be read. */
    val bytes: () -> ByteArray?)

class PdfPage(val width: Float, val height: Float, val glyphs: List<Glyph>, val images: List<PdfImage> = emptyList(),
    /** Its letters stand another way than the page is shown (a table printed sideways): [glyphs] are then no places on the page as it is drawn. */
    val turned: Boolean = false,
    /** Its letters are not to be seen: a machine read them off the picture of the page, and they lie under it or are not drawn. */
    val unseen: Boolean = false,
    /** What is drawn on it: rules, frames, the strokes of figures. */
    val ink: List<PdfStroke> = emptyList())

/** One stroke or area drawn on a page, in points from its top left. [plain]: a rule or a frame; [fill]: an area. */
class PdfStroke(val x: Float, val y: Float, val w: Float, val h: Float, val plain: Boolean, val fill: Boolean)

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
