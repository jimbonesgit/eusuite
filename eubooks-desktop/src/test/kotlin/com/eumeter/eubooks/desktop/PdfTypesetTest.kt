package com.eumeter.eubooks.desktop

import com.eumeter.eubooks.core.Book
import com.eumeter.eubooks.core.BookFiles
import com.eumeter.eubooks.core.Epub
import com.eumeter.eubooks.core.Para
import com.eumeter.eubooks.core.ParaKind
import com.eumeter.eubooks.core.Picture
import org.apache.pdfbox.cos.COSArray
import org.apache.pdfbox.cos.COSDictionary
import org.apache.pdfbox.cos.COSInteger
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.PDResources
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.font.PDFont
import org.apache.pdfbox.pdmodel.font.PDFontFactory
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName
import org.apache.pdfbox.pdmodel.interactive.action.PDActionURI
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import org.apache.pdfbox.pdmodel.interactive.form.PDAcroForm
import org.apache.pdfbox.pdmodel.interactive.form.PDTextField
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * WHAT A TYPESET MANUAL HAS IN IT (independent test of 2026-12-29: none of eight such papers came out as a good book): programs
 * and printed tables in a typewriter's letters, plots drawn of level and upright strokes, signs over letters, lists whose
 * lines go on set in, notes at the foot of a page, addresses, compounds cut at a line's end. Every page here is made up.
 */
class PdfTypesetTest {
    @get:Rule val tmp = TemporaryFolder()
    private val roman = PDType1Font(FontName.TIMES_ROMAN); private val bold = PDType1Font(FontName.TIMES_BOLD); private val sans = PDType1Font(FontName.HELVETICA); private val courier = PDType1Font(FontName.COURIER)

    /** A typewriter's letters under a name that says nothing of it, as many files have them; slanted, as programs often are. */
    private fun unnamed(): PDFont = PDFontFactory.createFont(COSDictionary().apply {
        setItem(COSName.TYPE, COSName.FONT); setItem(COSName.SUBTYPE, COSName.TYPE1); setItem(COSName.BASE_FONT, COSName.getPDFName("ADAEXA+SFXY1000")); setItem(COSName.ENCODING, COSName.WIN_ANSI_ENCODING)
        setInt(COSName.FIRST_CHAR, 32); setInt(COSName.LAST_CHAR, 126); setItem(COSName.WIDTHS, COSArray().also { a -> repeat(95) { a.add(COSInteger.get(525)) } })
        setItem(COSName.FONT_DESC, COSDictionary().apply { setItem(COSName.TYPE, COSName.FONT_DESC); setItem(COSName.FONT_NAME, COSName.getPDFName("ADAEXA+SFXY1000")); setInt(COSName.FLAGS, 32); setInt(COSName.ITALIC_ANGLE, -9) }) })

    private inner class Sheet(val d: PDDocument, val n: Int) : AutoCloseable {
        val page = PDPage(PDRectangle(468f, 648f)).also { d.addPage(it) }; val s = PDPageContentStream(d, page); val left = 72f; val right = 396f; var y = 580f
        init { if (numbered) say(roman, 9f, 230f, 30f, "$n") }
        fun say(f: PDFont, size: Float, x: Float, at: Float, t: String, space: Float = 0f) { s.beginText(); s.setFont(f, size); s.setWordSpacing(space); s.newLineAtOffset(x, at); s.showText(t); s.endText() }
        /** One line stretched to the right edge. */
        fun full(t: String, x: Float = left, size: Float = 10f, f: PDFont = roman, to: Float = right) { val w = wide(f, size, t)
            if (w > to - x) s.setHorizontalScaling((to - x) / w * 100)
            say(f, size, x, y, t, ((to - x - w) / t.count { it == ' ' }.coerceAtLeast(1)).coerceAtLeast(0f)); s.setHorizontalScaling(100f); y -= size * 1.2f }
        fun line(t: String, x: Float = left, size: Float = 10f, f: PDFont = roman) { say(f, size, x, y, t); y -= size * 1.2f }
        fun para(k: Int, words: Int = 50, end: String = "") { val ws = prose(k, words).split(' '); var l = ""
            for (w in ws) { val t = if (l.isEmpty()) w else "$l $w"; if (wide(roman, 10f, t) > right - left) { full(l); l = w } else l = t }; line(l + end) }
        fun rule(x0: Float, y0: Float, x1: Float, y1: Float) { s.moveTo(x0, y0); s.lineTo(x1, y1); s.stroke() }
        override fun close() = s.close()
    }
    private fun wide(f: PDFont, size: Float, t: String) = f.getStringWidth(t) / 1000 * size
    private val vocabulary = "the ferry left before the morning bell and nobody on the quay looked up because rain had started again over the lower town where a baker carried his boards inside and a clerk with a torn umbrella counted the steps to the office".split(' ')
    private fun prose(k: Int, words: Int) = (0 until words).joinToString(" ") { vocabulary[(k * 7 + it * (1 + k % 3)) % vocabulary.size] }.replaceFirstChar { it.uppercase() } + " by way $k."

    private var nameless = false; private var numbered = true
    private fun <T> made(vararg pages: Sheet.() -> Unit, use: (Book) -> T): T {
        val f = tmp.newFile(); PDDocument().use { d -> d.documentInformation.title = "A Manual of Lamps"; d.documentInformation.author = "Ada Example"; for ((i, p) in pages.withIndex()) Sheet(d, i + 1).use { it.p() }; d.save(f) }
        // (a font whose table of meanings was left out of the file, as some makers do)
        if (nameless) org.apache.pdfbox.Loader.loadPDF(f.readBytes()).use { d -> for (p in d.pages) for (n in p.resources.fontNames) p.resources.getFont(n).cosObject.removeItem(COSName.TO_UNICODE); d.save(f) }
        val out = tmp.newFile(); BookFiles.convert(f, "lamps.pdf", out, DeskPdf); return Epub.open(out).use(use) }
    private fun Book.paras() = chapters.flatMap { it.blocks }.filterIsInstance<Para>()
    private fun Book.pictures() = chapters.sumOf { c -> c.blocks.count { it is Picture } }

    @Test fun `a printed table keeps its numbers apart`() = made({
        para(1); y -= 8
        for (l in listOf("   id time1 time2 status", "1 392     0   258      1", "3 180   365     0      3 1", "4   1    50     1      5", "A B C D")) line(l, 90f, f = courier)
        y -= 8; para(2)
    }) { b -> assertEquals("   id time1 time2 status\n1 392     0   258      1\n3 180   365     0      3 1\n4   1    50     1      5\nA B C D", b.paras().single { it.kind == ParaKind.PRE }.text) }

    @Test fun `a program is one listing whatever its font is called`() = made({
        val f = unnamed(); para(1); y -= 8
        for (l in listOf("> lamps <- function(n) {", "+     if (n > 9)", "+         stop(\"too many\")", "+     lit(n,  wick = 2)", "+ }")) line(l, 90f, f = f)
        y -= 8; para(2)
    }) { b -> assertEquals("> lamps <- function(n) {\n+     if (n > 9)\n+         stop(\"too many\")\n+     lit(n,  wick = 2)\n+ }", b.paras().single { it.kind == ParaKind.PRE }.text) }

    @Test fun `paragraphs stay whole on a page whose program runs past the margin`() = made(*Array(3) { p -> {
        val f = unnamed(); para(p * 5 + 1); y -= 8
        for (i in 1..26) line("lamps$i <- with(harbour, light(wick = $i, hours = 12, oil = \"clean\", keeper = NULL, glass = 4, rope = 2))", size = 8f, f = f)
        y -= 8; para(p * 5 + 2, 60); y -= 8; para(p * 5 + 3, 70)
    } }) { b -> for (p in 0..2) { assertTrue(b.paras().any { it.text == prose(p * 5 + 2, 60) }); assertTrue(b.paras().any { it.text == prose(p * 5 + 3, 70) }) } }

    /** A frame with its strokes to the numbers, the numbers and a name under them. */
    private fun Sheet.axes(x: Float, low: Float, w: Float, h: Float, name: String) {
        s.addRect(x, low, w, h); s.stroke()
        for (i in 0..4) { val a = x + 10 + i * (w - 20) / 4; rule(a, low, a, low - 5); say(sans, 8f, a - 4, low - 16, "${i * 50}"); val c = low + 8 + i * (h - 16) / 4; rule(x, c, x - 5, c); say(sans, 8f, x - 20, c - 3, "0.$i") }
        say(sans, 9f, x + w / 2 - 20, low - 32, name); say(sans, 11f, x + w / 2 - 30, low + h + 10, "Lamps lit")
    }
    private fun plot(draw: Sheet.() -> Unit) = made({ line("1  The Lamps", size = 16f, f = bold); y -= 10; para(1); y = 180f; para(2); axes(130f, 260f, 200f, 160f, "Nights"); draw() }) { b ->
        assertEquals("one picture", 1, b.pictures()); assertEquals(listOf(prose(1, 50), prose(2, 50)), b.paras().filter { it.kind == ParaKind.BODY && it.text != "1" }.map { it.text }); assertEquals(1, b.toc.size) }
    @Test fun `a curve that falls in steps is a figure`() = plot { s.moveTo(140f, 410f); for (i in 1..9) { s.lineTo(140f + i * 18, 420f - i * 12); s.lineTo(140f + i * 18, 408f - i * 12) }; s.stroke() }
    @Test fun `a box plot is a figure`() = plot { for (i in 0..3) { val x = 150f + i * 42; s.addRect(x, 300f + i * 8, 26f, 40f); s.stroke(); rule(x, 322f + i * 8, x + 26, 322f + i * 8); rule(x + 13, 340f + i * 8, x + 13, 380f); rule(x + 13, 300f + i * 8, x + 13, 280f); rule(x + 6, 380f, x + 20, 380f); rule(x + 6, 280f, x + 20, 280f) } }
    @Test fun `bars are a figure`() = plot { for (i in 0..5) { s.addRect(140f + i * 30, 260f, 22f, 30f + i * 18); s.fill() } }
    @Test fun `points in a frame are a figure`() = plot { for (i in 0..19) { val x = 140f + i * 9; val y = 280f + i * 37 % 120; s.moveTo(x + 2, y); s.curveTo(x + 2, y + 2.6f, x - 2, y + 2.6f, x - 2, y); s.curveTo(x - 2, y - 2.6f, x + 2, y - 2.6f, x + 2, y); s.stroke() } }
    @Test fun `a map of small squares is a figure`() = plot { for (i in 0..39) { s.addRect(140f + i % 20 * 8, 280f + i * 13 % 14 * 9, 6f, 6f); s.fill() } }

    @Test fun `lines set in under a full one are the item's`() = made({
        para(1); y -= 8
        for (k in 1..3) { full("lamp$k(wick, oil, hours): lights lamp number $k on the quay. Its value is a", 77f); full("record that is passed to the next lamp, and it can be mended by the keeper of", 97f); line("the upper steps when number $k is out.", 97f); y -= 8 }
        para(2); y -= 8
        full("Example A (1984). Letters from the Quay, first of the two volumes. Northern"); line("Press, page 7.", 82f); y -= 8; line("Example B (1991). The Lower Town."); y -= 8
    }, { para(3) }) { b ->
        for (k in 1..3) assertTrue(b.paras().any { it.text == "lamp$k(wick, oil, hours): lights lamp number $k on the quay. Its value is a record that is passed to the next lamp, and it can be mended by the keeper of the upper steps when number $k is out." })
        assertTrue(b.paras().any { it.text == "Example A (1984). Letters from the Quay, first of the two volumes. Northern Press, page 7." }) }

    @Test fun `a note stays out of the sentence that crosses the page, whatever it begins with`() = made({
        for (k in 1..9) { para(k); y -= 6 }
        full("The keepers of the harbour have long asked for more lamps along the wall and"); say(roman, 6f, 120f, y + 16, "1")
        rule(72f, 62f, 150f, 62f); say(roman, 6f, 80f, 53f, "1"); say(courier, 8f, 83.5f, 50f, "https://lamps.example")
    }, { line("have been given none."); y -= 6; for (k in 11..14) { para(k); y -= 6 } }) { b ->
        assertTrue(b.paras().any { it.text.replace("1", "") == "The keepers of the harbour have long asked for more lamps along the wall and have been given none." })
        assertTrue(b.paras().any { it.text == "1 https://lamps.example" }) }

    @Test fun `a first page with text on it is read`() = made({
        line("A Manual of Lamps", 150f, 17f, bold); y -= 10; line("Ada Example", 200f, 12f); y -= 14; full("This page shows a lamp and how it is lit on the wall of the lower town by"); line("the keeper."); axes(130f, 260f, 200f, 100f, "Nights"); s.moveTo(140f, 300f); s.lineTo(300f, 330f); s.stroke()
    }, { para(1) }, { para(2) }, { para(3) }, { para(4) }) { b -> assertTrue(b.paras().any { it.text == "This page shows a lamp and how it is lit on the wall of the lower town by the keeper." }) }

    @Test fun `words of the printed contents stay apart`() = made({
        line("Contents", size = 16f, f = bold); y -= 10
        for ((i, t) in listOf("The Generalized Lamp Index", "Keeping of the Northern Wall", "Oil and Wicks").withIndex()) { say(roman, 10f, 88f, y, "${i + 1}.1"); var x = 110f; for (w in t.split(' ')) { say(roman, 10f, x, y, w); x += wide(roman, 10f, w) + 2.6f }; x += 5f; while (x < 376f) { say(roman, 10f, x, y, "."); x += 7.8f }; say(roman, 10f, 390f, y, "${i + 2}"); y -= 12 }
    }, { para(1) }, { para(2) }) { b -> for (t in listOf("The Generalized Lamp Index", "Keeping of the Northern Wall", "Oil and Wicks")) assertTrue(t, b.paras().any { t in it.text }) }

    @Test fun `an address leads to the web, over the line's end too`() = made({
        full("The keepers of the harbour have long asked for more lamps along the wall. See https://la"); line("mps.example/wall for them.")
        for ((x, up, w) in listOf(Triple(355f, 0f, 41f), Triple(72f, 12f, 72f))) page.annotations.add(PDAnnotationLink().apply { rectangle = PDRectangle(x, 577f - up, w, 11f); action = PDActionURI().apply { uri = "https://lamps.example/wall" } })
    }) { b -> val p = b.paras().single { "See" in it.text }; assertTrue(p.text, "See https://lamps.example/wall for them." in p.text); assertTrue(p.styles.any { it.href == "https://lamps.example/wall" }) }

    @Test fun `a compound keeps its hyphen at the line's end, a cut word does not`() = made({
        line("A high lamp of good quality, an end and a point, a baker."); y -= 6
        full("It is said along the whole of the northern wall that this is a lamp of high-"); full("quality glass and that the keeper knows at which hour the ferry of the ba-"); full("ker leaves the quay; the wall is numbered by UTF-"); full("8 and the lamp stands at the end-"); line("point of it.")
    }, { para(3) }) { b -> val t = b.paras().first { "It is said" in it.text }.text; for (w in listOf("high-quality", "baker leaves", "UTF-8", "end-point")) assertTrue("$w: $t", w in t) }

    @Test fun `a bar over a letter and a root over a sum stay with their letters`() = made({
        val symbol = PDType1Font(FontName.SYMBOL); para(1); y -= 6
        var x = 72f; fun put(t: String, f: PDFont = roman, up: Float = 0f, step: Boolean = true) { say(f, 10f, x, y + up, t); if (step) x += wide(f, 10f, t) }
        put("The mean "); x += 1.5f; put("\u00AF", up = 3.2f, step = false); x -= 1.5f; put("N"); put(" of the lamps is "); put("\u221A", symbol); val from = x; put("33"); put(" + ", symbol); put("a"); rule(from, y + 8.5f, x, y + 8.5f); put(" on every night of the year.")
        y -= 18; para(2)
    }) { b -> assertEquals("The mean N\u0304 of the lamps is \u221A(33 + a) on every night of the year.", b.paras().single { it.text.startsWith("The mean") }.text) }

    // ── what stands beside the text, tables, notes, lists in lists (independent test of made books, 2026-12-29) ──

    /** Every table: its rows, each cell's words and how many columns it runs over. */
    private fun Book.tables() = chapters.flatMap { c -> c.tables.map { t -> t.rows.map { r -> r.cells.map { it.parts.joinToString(" ") { p -> (c.blocks[p.block] as Para).text.substring(p.start, p.end).trim() } to it.colSpan } } } }

    @Test fun `words pulled out of the text stand by themselves and the text goes on round them`() = made({
        line("1  The Lamps", size = 16f, f = bold); y -= 10
        full("The keepers of the harbour have long asked for more lamps along the wall and the")
        val top = y; var at = y - 6
        for (t in listOf("Nobody on the quay", "looked up at them", "before the rain")) { say(bold, 14f, 250f, at - 6, t); at -= 17f }
        for (t in listOf("council said that it would think of it when", "the winter was over and the boats were", "back at the lower steps where the baker", "keeps his boards and where a clerk with a", "torn umbrella counts them on his way to")) full(t, to = 236f)
        full("the office before the morning bell, and the ferry leaves whether they are lit or not in"); line("the end."); y -= 8; para(2)
        check(top > at)
    }, { para(3) }) { b ->
        assertEquals(1, b.toc.size)
        assertTrue(b.paras().any { it.text == "Nobody on the quay looked up at them before the rain" })
        assertTrue(b.paras().any { it.text.startsWith("The keepers of the harbour have long asked for more lamps along the wall and the council said that it would think of it when the winter was over and the boats were back at") && it.text.endsWith("lit or not in the end.") }) }

    @Test fun `a table whose cells go on over several lines is one table, a row between two rules`() = made({
        para(1); y -= 14; val xs = listOf(74f, 150f, 200f, 270f); rule(72f, y + 12, 396f, y + 12)
        fun row(vararg c: List<String>) { for (k in 0 until c.maxOf { it.size }) { for ((i, l) in c.withIndex()) l.getOrNull(k)?.let { say(if (y > 500 && c[0][0] == "Lamp") bold else roman, 9f, xs[i], y, it) }; y -= 10.5f }; rule(72f, y + 5, 396f, y + 5); y -= 6 }
        row(listOf("Lamp"), listOf("Oil"), listOf("Hours"), listOf("Remark"))
        row(listOf("North"), listOf("471"), listOf("12"), listOf("Lit before the bell,", "mended twice by the", "keeper's brother"))
        row(listOf("Lower town", "steps"), listOf("202"), listOf("8"), listOf("Put out twice,", "well-documented"))
        row(listOf("Quay"), listOf("89"), listOf("10"), listOf("Put out by the rain", "on the first night"))
        y -= 8; para(2)
    }) { b -> assertEquals(listOf(listOf("Lamp", "Oil", "Hours", "Remark"), listOf("North", "471", "12", "Lit before the bell, mended twice by the keeper's brother"), listOf("Lower town steps", "202", "8", "Put out twice, well-documented"), listOf("Quay", "89", "10", "Put out by the rain on the first night")),
        b.tables().single().map { r -> r.map { it.first } }) }

    @Test fun `a head over two columns is one cell as wide as both`() = made({
        para(1); y -= 14; rule(72f, y + 12, 396f, y + 12); say(roman, 9f, 190f, y, "Lamps lit in the winter along the wall"); y -= 14; rule(72f, y + 10, 396f, y + 10)
        for (r in listOf(listOf("Year", "Wall", "Quay"), listOf("1901", "12", "40"), listOf("1902", "14", "41"), listOf("1903", "19", "44"))) { for ((i, t) in r.withIndex()) say(roman, 9f, 76f + i * 130, y, t); y -= 12 }
        rule(72f, y + 9, 396f, y + 9); y -= 8; para(2)
    }) { b -> val t = b.tables().single(); assertEquals(2, t[0].maxOf { it.second }); assertEquals(listOf("1902", "14", "41"), t[3].map { it.first }) }

    @Test fun `each raised number leads to its own note, and a note that found no room to the next page`() = made({
        para(1); y -= 6; full("The keepers of the harbour have long asked for more lamps along the wall and"); say(roman, 6f, 396f, y + 16, "2"); line("they have been given none."); say(roman, 6f, 186f, y + 16, "2"); y -= 6; para(2); y -= 6; full("There is one lamp more, and nobody on the quay knows who has the keeping of it"); say(roman, 6f, 396f, y + 16, "3"); line("now.")
        rule(72f, 96f, 150f, 96f); say(roman, 6f, 72f, 88f, "2"); say(roman, 8f, 76f, 85f, "The first of the two, in which it is said that along the northern wall there were"); say(roman, 8f, 72f, 75f, "68 lamps and no more."); say(roman, 6f, 72f, 68f, "2"); say(roman, 8f, 76f, 65f, "\u00ABThe second of them\u00BB, page 107.")
    }, { para(3); para(4); rule(72f, 96f, 150f, 96f); say(roman, 6f, 72f, 88f, "3"); say(roman, 8f, 76f, 85f, "The third, on the next page.") }) { b ->
        val all = b.paras(); val notes = all.filter { it.text.startsWith("2 ") || it.text.startsWith("3 ") }.map { it.text }
        assertEquals(listOf("2 The first of the two, in which it is said that along the northern wall there were 68 lamps and no more.", "2 \u00ABThe second of them\u00BB, page 107.", "3 The third, on the next page."), notes)
        assertEquals(6, all.sumOf { p -> p.styles.count { it.href?.contains("#") == true } }) }

    @Test fun `a list within a list keeps its items, though its signs are drawn`() = made({
        para(1); y -= 8; line("1. Light the first lamp on the wall.", 82f); line("2. Then light these:", 82f); line("a. the lamp at the steps", 102f); line("b. the lamps of the quay, that is", 102f)
        for (t in listOf("the one at the ferry", "the one at the baker's")) { s.moveTo(125f, y + 3); s.curveTo(125f, y + 5, 122f, y + 5, 122f, y + 3); s.curveTo(122f, y + 1, 125f, y + 1, 125f, y + 3); s.stroke(); line(t, 133f) }
        line("c. the lamp of the office", 102f); line("3. Go home.", 82f); y -= 8; para(2)
    }) { b -> for (t in listOf("the lamps of the quay, that is", "the one at the ferry", "the one at the baker's", "the lamp of the office", "Go home.")) assertTrue(t, b.paras().any { it.text.endsWith(t) && it.text.length < t.length + 5 }) }

    @Test fun `verse keeps its lines though some begin small`() = made({
        para(1); y -= 8; for ((i, t) in listOf("The lamps along the wall,", "The boats beneath the rain,", "and all the night that would not end.").withIndex()) line(t, 120f + i % 2 * 12)
        y -= 8; para(2); para(3)
    }, { para(4); para(5) }) { b -> assertTrue(b.paras().any { it.text.replace("\u2003", "") == "The lamps along the wall,\nThe boats beneath the rain,\nand all the night that would not end." }) }

    @Test fun `text over a list of books on one page stays whole`() = made({
        full("This passage was remembered more than once. Nothing about the lamps is"); full("simple; the baker knew that, and so did the clerk. Why should the keeper have"); full("counted the half of a wall at all? If the rain had been a matter of numbers, the"); full("ferry would have settled it more or less by"); line("accident."); y -= 14; line("References", f = bold)
        for (k in 1..6) { full("Example $k (19${80 + k}). Letters from the Quay, first of the two volumes. Northern"); line("Press, page $k.", 82f) }
    }, { para(2) }) { b -> assertTrue(b.paras().any { it.text.startsWith("This passage") && it.text.endsWith("by accident.") }); assertTrue(b.paras().any { it.text.endsWith("Northern Press, page 4.") }) }

    @Test fun `a scan whose words were misread is said to be pictures`() {
        fun scan(words: List<String>) = made(*Array(4) { p -> {
            val im = java.awt.image.BufferedImage(200, 280, java.awt.image.BufferedImage.TYPE_INT_RGB); for (i in 0 until 5600) im.setRGB(i * 37 % 200, i * 11 % 280, 0xFFFFFF)
            s.drawImage(org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory.createFromImage(d, im), 0f, 0f, 468f, 648f); for (i in 0 until 30) line((0 until 10).joinToString(" ") { words[(i * 3 + it + p) % words.size] }) } }) { it.fixed }
        assertTrue(scan(listOf("T1e", "f;rry", "l~ft", "be*ore", "the", "mo|ning", "bell", "an^", "nobody", "lo:ked", "up", "becau5e")))
        assertEquals(false, scan(listOf("The", "ferry", "left", "before", "the", "rnorning", "bell", "and", "n0body", "looked", "up", "(because", "rain,", "had;"))) }

    @Test fun `a frame with a thick bar down its side is a frame`() = made({
        para(1); y -= 20; val top = y + 14
        s.setNonStrokingColor(0.9f, 0.95f, 1f); s.moveTo(72f, top); s.lineTo(394f, top); s.lineTo(396f, top - 2); s.lineTo(396f, top - 60); s.lineTo(72f, top - 60); s.closePath(); s.fill(); s.setNonStrokingColor(0.2f, 0.3f, 0.6f); s.moveTo(72f, top); s.lineTo(72f, top - 60); s.lineTo(76.5f, top - 59); s.lineTo(76.5f, top - 1); s.closePath(); s.fill(); s.setNonStrokingColor(0f, 0f, 0f)
        line("Note", 84f, f = bold); full("Do not light a lamp by hand from the second boat, for the wall is wet when", 84f, to = 384f); line("the rain has begun.", 84f); y -= 30; para(2)
    }) { b -> assertEquals(0, b.pictures()); assertTrue(b.paras().any { it.text.endsWith("for the wall is wet when the rain has begun.") }) }

    @Test fun `a shape printed behind the text parts nothing`() = made({
        line("Contents", size = 16f, f = bold); y -= 6; s.setNonStrokingColor(0.93f, 0.93f, 0.93f); s.moveTo(110f, 560f); s.lineTo(380f, 420f); s.lineTo(300f, 380f); s.lineTo(150f, 500f); s.closePath(); s.fill(); s.moveTo(230f, 560f); s.curveTo(300f, 540f, 330f, 480f, 340f, 400f); s.lineTo(260f, 380f); s.closePath(); s.fill(); s.setNonStrokingColor(0f, 0f, 0f)
        for (i in 1..9) { say(roman, 10f, 72f, y, "$i The lamps of the northern"); say(roman, 10f, 386f, y, "${i + 9}"); y -= 15 }
    }, { para(1) }, { para(2) }) { b -> for (i in 1..9) assertTrue(b.paras().any { it.text.startsWith("$i The lamps of the northern") }) }

    @Test fun `a word that has a hyphen already keeps the next one`() = made({ full("Il a compt\u00E9 les lampes du port, c'est-\u00E0-"); full("dire toutes les lampes, et le gardien aussi a-t-"); line("il dit."); y -= 6; para(1) }) { b -> val t = b.paras().first { "lampes" in it.text }.text; assertTrue(t, "c'est-\u00E0-dire" in t && "a-t-il" in t) }

    @Test fun `a sentence after a short last item is a paragraph of its own`() = made({
        para(1); for (t in listOf("The lamps of the quay.", "The lamps of the wall.", "Two of the hill.")) { say(roman, 10f, 78f, y, "\u2022"); line(t, 90f) }
        line("Every keeper has a list of these, and the clerk another.", 86f); para(2)
    }) { b -> assertTrue(b.paras().any { it.text.endsWith("Two of the hill.") }); assertTrue(b.paras().any { it.text.startsWith("Every keeper") }) }

    // ── what stands beside what, and what cannot be read (independent test of made books, 2026-12-29, third round) ──

    /** [t] over as many lines as it needs between [x] and [to], stretched but for the last; how far down it came. */
    private fun Sheet.block(t: String, x: Float, to: Float, at: Float, size: Float = 9f, stretch: Boolean = true, first: Float = 0f): Float { y = at; var l = ""; var x0 = x + first
        for (w in t.split(' ')) { val n = if (l.isEmpty()) w else "$l $w"; if (wide(roman, size, n) > to - x0) { if (stretch) full(l, x0, size, to = to) else line(l, x0, size); l = w; x0 = x } else l = n }; line(l, x0, size); return y }
    private fun Book.texts() = paras().map { it.text.replace(Regex("\\s+"), " ").trim() }
    private fun Book.whole(vararg t: String) { val all = texts(); for (x in t) assertTrue("not one paragraph: $x\n  but: " + all.joinToString("\n  "), all.any { it == x }) }

    @Test fun `plain text between a rule at the head and one at the foot is text`() = made(*Array(3) { p -> {
        y = 604f; line("The Keeping of Lamps", size = 8f); rule(72f, 600f, 396f, 600f); rule(72f, 60f, 396f, 60f); y = 580f
        for (k in 1..14) { say(roman, 10f, 72f, y, if (k % 3 == 1) "Marta" else "The clerk"); line(prose(p * 14 + k, 5 + k % 3), 130f); if (k % 3 == 0) line("Nobody answers, and it rains."); y -= 5 }; para(p + 1) } }) { b -> assertEquals(0, b.pictures()); assertEquals(0, b.tables().size); assertTrue(b.texts().any { it.startsWith("Marta") && it.endsWith("by way 4.") }) }

    @Test fun `a tint behind some words of a line is no drawing`() = made({
        para(1); y -= 6; fun tint(x: Float, w: Float) { s.setNonStrokingColor(0.9f, 0.9f, 0.9f); s.moveTo(x + 2, y - 3); s.lineTo(x + w - 2, y - 3); s.curveTo(x + w, y - 3, x + w, y - 3, x + w, y - 1); s.lineTo(x + w, y + 8); s.lineTo(x, y + 8); s.lineTo(x, y - 1); s.curveTo(x, y - 3, x, y - 3, x + 2, y - 3); s.fill(); s.setNonStrokingColor(0f, 0f, 0f) }
        for ((c, t) in listOf("lamp.light" to "is said before the first boat comes in, and the others", "lamp.snuff" to "when the last of them has gone out again, and then the", "lamp.count" to "in the evening, so that the keeper knows them all.")) { tint(72f, 64f); say(courier, 10f, 74f, y, c); line(t, 142f) }; y -= 6; para(2)
    }) { b -> assertEquals(0, b.pictures()); b.whole("lamp.light is said before the first boat comes in, and the others lamp.snuff when the last of them has gone out again, and then the lamp.count in the evening, so that the keeper knows them all.") }

    @Test fun `three narrow columns whose lines stand at the same heights are read one after the other`() { val t = List(9) { prose(it + 2, 44) }
        made({ line("News of the Quay", size = 16f, f = bold); for (c in 0..2) { var at = 540f; for (k in 0..2) at = block(t[c * 3 + k], 72f + c * 111, 174f + c * 111, at, first = 8f) } }, { line("Later", size = 16f, f = bold); para(1) }) { b -> b.whole(*t.toTypedArray()) } }

    @Test fun `a text and its translation beside it are read piece by piece`() { val a = List(5) { prose(it + 2, 24 + it % 3 * 8) }; val o = List(5) { "Il " + prose(it + 11, 40 - it % 2 * 14).lowercase() }
        made({ line("The Same Twice", size = 16f, f = bold); var at = 540f; for (k in 0..4) { val l = block(a[k], 72f, 226f, at); val r = block(o[k], 242f, 396f, at); at = minOf(l, r) - 6 } }, { para(1) }) { b ->
            b.whole(*a.toTypedArray(), *o.toTypedArray()); val all = b.texts(); for (k in 0..4) assertTrue(all.indexOf(o[k]) == all.indexOf(a[k]) + 1) } }

    @Test fun `each word at the left is with the text that says what it is`() { val names = listOf("lamp", "lamp.oil", "lamp.wick", "bell", "bell.rope", "rope.of.the.bell"); val t = List(6) { prose(it + 3, 14 + it * 5) }
        made({ para(1); var at = y - 8; for ((k, n) in names.withIndex()) { say(roman, 10f, 72f, at, n); at = block(t[k], 144f, 396f, at, 10f, stretch = false) - 6 }; y = at; para(2) }) { b -> b.whole(*names.indices.map { "${names[it]} ${t[it]}" }.toTypedArray()) } }

    @Test fun `a word at the right edge does not part the line it stands on from the next`() = made({
        para(1); for (k in 1..5) { y -= 8; say(roman, 10f, 352f, y, "[Function]"); line("int lamp_light_$k (struct lamp *lamp, unsigned long lamp_hours,"); line("const char *keeper)", 100f); block("Lights the lamp of kind $k for as many hours as it is told, and says how many of them were left when the oil ran out before it.", 90f, 396f, y, 10f) }
    }) { b -> for (k in 1..5) assertTrue(b.texts().joinToString("\n"), b.texts().any { "int lamp_light_$k (struct lamp *lamp, unsigned long lamp_hours, const char *keeper)" in it }) }

    @Test fun `two tables under each other stay two`() = made({
        para(1); y -= 12
        for ((xs, rows) in listOf(listOf(74f, 180f, 300f) to listOf(listOf("Lamp", "Oil", "Hours"), listOf("North", "471", "12"), listOf("Steps", "202", "8"), listOf("Quay", "89", "10")), listOf(74f, 130f, 240f, 350f) to listOf(listOf("Year", "Keeper", "Boat", "Nets"), listOf("1901", "Marta", "Ferry", "4"), listOf("1902", "The clerk", "Heron", "9"), listOf("1903", "The baker", "Gull", "7")))) {
            rule(72f, y + 11, 396f, y + 11); for ((k, r) in rows.withIndex()) { for ((i, c) in r.withIndex()) say(roman, 9f, xs[i], y, c); y -= 12; if (k == 0) rule(72f, y + 9, 396f, y + 9) }; rule(72f, y + 9, 396f, y + 9); y -= 6; if (xs.size == 3) line("Who kept them", f = bold); y -= 8 }
        para(2)
    }) { b -> assertEquals(listOf(listOf(3, 3, 3, 3), listOf(4, 4, 4, 4)), b.tables().map { t -> t.map { it.size } }) }

    @Test fun `a line with letters the file does not name is shown as it is printed`() { nameless = true; made({
        val ttf = org.apache.pdfbox.pdmodel.font.PDType0Font.load(d, PDType1Font::class.java.getResourceAsStream("/org/apache/pdfbox/resources/ttf/LiberationSans-Regular.ttf"), true)
        para(1); y -= 8; say(roman, 10f, 72f, y, "Light the lamp when the bell has"); say(ttf, 10f, 212f, y, "not"); line("been rung.", 230f); y -= 8; para(2)
    }) { b -> assertEquals(1, b.pictures()); assertTrue(b.texts().none { it.startsWith("Light the lamp") }) } }

    @Test fun `underscores drawn as strokes are in their words`() = made({
        para(1); y -= 8; val x = 72f + wide(roman, 10f, "Call lamp"); say(roman, 10f, 72f, y, "Call lamp"); s.setLineWidth(0.4f); rule(x + 0.5f, y - 0.6f, x + 4.5f, y - 0.6f); line("light before the bell, and then the others.", x + 5); y -= 8; para(2)
    }) { b -> assertTrue(b.texts().any { it.startsWith("Call lamp_light before") }) }

    @Test fun `a number alone at a page's head is not always its own`() { numbered = false; made({ para(1); y = 60f; full("The council met on the quay and gave the keeper another lamp in the winter of", to = 396f) }, { y = 600f; line("1935."); y -= 20; para(2) }, { para(3) }) { b -> assertTrue(b.texts().any { "1935." in it }) } }

    @Test fun `the last rows of a tinted table are rows too`() = made({
        para(1); y -= 14; val xs = listOf(74f, 150f, 210f, 360f); val rows = List(7) { listOf(if (it == 0) "Lamp" else "Lamp $it", if (it == 0) "Kind" else "old", if (it == 0) "What was said" else prose(it, 4 + it), if (it == 0) "Year" else "190$it") }
        for ((k, r) in rows.withIndex()) { val h = 12f * maxOf(1, Math.ceil((wide(roman, 9f, r[2]) / 140).toDouble()).toInt()); if (k % 2 == 1) { s.setNonStrokingColor(0.92f, 0.92f, 0.92f); s.addRect(72f, y - h + 9, 324f, h); s.fill(); s.setNonStrokingColor(0f, 0f, 0f) }
            for (i in listOf(0, 1, 3)) say(roman, 9f, xs[i], y, r[i]); val at = block(r[2], 210f, 352f, y, stretch = false); y = at - 1.5f }
        y -= 12; para(2)
    }) { b -> val t = b.tables().single(); assertEquals(7, t.size); assertEquals("1906", t[6].last().first) }

    @Test fun `a box at the head of a column is read in that column`() { val t = List(4) { prose(it + 3, 30) }
        made({ para(1); y -= 20; val top = y; rule(246f, top + 14, 396f, top + 14); rule(246f, top + 14, 246f, top - 50); rule(396f, top + 14, 396f, top - 50); rule(246f, top - 50, 396f, top - 50)
            y = top; line("Kept in a box", 252f, 9f, bold); line("and by itself.", 252f, 9f)
            y = top - 6; line("The Lower Town", 72f, 12f, bold); val l = y - 4; block(t[0], 72f, 226f, l); var at = top - 74; for (k in 1..2) at = block(t[k], 240f, 396f, at) - 4 }, { para(2) }) { b ->
            b.whole(t[0], t[1], t[2]); val all = b.texts(); val at = listOf("The Lower Town", t[0], "Kept in a box", t[1], t[2]).map { x -> all.indexOfFirst { it.startsWith(x) } }; assertEquals(all.toString(), at.sorted(), at) } }

    @Test fun `chapters two levels under a part stand beside each other in the contents`() { val f = tmp.newFile()
        com.eumeter.eubooks.core.EpubWriter(f.outputStream()).use { w -> w.title = "Lamps"; w.part("a.xhtml", (0..5).joinToString("") { "<p id=\"c$it\">Lamp $it</p>" }); for ((i, d) in listOf(0, 2, 2, 4, 2, 0).withIndex()) w.contents += com.eumeter.eubooks.core.EpubWriter.Entry("Lamp $i", "a.xhtml#c$i", d) }
        Epub.open(f).use { b -> assertEquals(listOf(0, 1, 1, 2, 1, 0), b.toc.map { it.depth }) } }

    @Test fun `things counted out are one a line`() = made({ para(1); y -= 8; for (t in listOf("2 tbsp lamp oil, warm", "150 g wick, cut in short", "3 lamps from the lower", "1 bell")) line(t, 84f); y -= 8; para(2) }, { para(3) }) { b -> b.whole("2 tbsp lamp oil, warm", "150 g wick, cut in short", "3 lamps from the lower", "1 bell") }

    @Test fun `lines that begin at one place are not centred`() = made({ para(1); y -= 8; for (t in listOf("lamp=value The keeper(3) will light it, value.", "bell=value The boy(3) will ring it, value.", "rope=value The baker of the town(3) will hold it, value.")) { line(t, 120f); y -= 8 }; para(2) }, { para(3) }) { b -> assertTrue(b.paras().filter { "=value" in it.text }.also { assertEquals(3, it.size) }.none { it.center }) }

    @Test fun `an index in two columns is read one column after the other though no comma stands before the numbers`() { val names = "anchor baker bell boat bread candle clerk council door ferry glass harbour keeper ladder lamp market mirror night oil paper quay rain rope sail steps storm tower town umbrella wall".split(' ')
        val at = names.withIndex().map { (i, n) -> "$n ${i + 3}\u2013${i + 5}${if (i % 3 == 0) " ${i + 40}" else ""}" }
        made({ para(1) }, { line("Index", size = 16f, f = bold); val top = y - 10; for ((i, t) in at.withIndex()) say(roman, 9f, if (i < 15) 72f else 246f, top - i % 15 * 12, t) }) { b -> val all = b.texts().joinToString(" ").substringAfter("Index "); assertEquals(at.joinToString(" "), all) } }

    @Test fun `a quotation whose paragraphs begin set in is no verse`() { val t = List(3) { (if (it == 1) "[A]nd so it was: " else "") + prose(it + 4, 34) }
        made({ para(1); y -= 8; for ((k, q) in t.withIndex()) y = block(q, 92f, 376f, y, first = if (k == 0) 0f else 12f); y -= 8; para(2); para(3) }, { para(6); para(7) }) { b -> b.whole(*t.toTypedArray()) } }

    @Test fun `two notes raised at one place are two`() = made({
        para(1); say(roman, 10f, 72f, y, "Nobody had lit it before."); say(roman, 6f, 72f + wide(roman, 10f, "Nobody had lit it before."), y + 4, "1,2"); y -= 12; y -= 8; para(2)
        y = 90f; rule(72f, 100f, 150f, 100f); for (k in 1..2) { say(roman, 5f, 72f, y + 3, "$k"); line("Said by keeper number $k of the northern wall.", 77f, 8f) }
    }, { para(3) }) { b -> val p = b.paras().single { it.text.startsWith("Nobody had") }; assertEquals(listOf("1", "2"), p.styles.filter { it.sup && it.href != null }.map { p.text.substring(it.start, it.end) }) }

    @Test fun `blanks written under the letters part no word`() = made({
        fun small(t: String, x0: Float, at: Float) { var x = x0; for (w in t.split(' ')) { say(bold, 16f, x, at, w.take(1)); x += wide(bold, 16f, w.take(1)); val rest = w.drop(1); say(bold, 11f, x, at, rest); for (i in 1 until rest.length step 2) say(bold, 16f, x + wide(bold, 11f, rest.take(i)), at, " "); x += wide(bold, 11f, rest) + 5 } }
        small("LAMPS UPON WATER", 72f, y); y -= 30; para(1); para(2)
    }, { para(3) }) { b -> assertEquals("LAMPS UPON WATER", b.texts().first()) }

    @Test fun `a letter whose meaning is only a sign for the machine is shown as printed`() {
        val f = tmp.newFile(); PDDocument().use { d -> Sheet(d, 1).use { it.para(1); it.y -= 8
            val ttf = org.apache.pdfbox.pdmodel.font.PDType0Font.load(d, PDType1Font::class.java.getResourceAsStream("/org/apache/pdfbox/resources/ttf/LiberationSans-Regular.ttf"), true)
            it.say(roman, 10f, 72f, it.y, "Light the lamp when the bell has"); it.say(ttf, 10f, 212f, it.y, "Q"); it.line("been rung.", 230f); it.y -= 8; it.para(2) }; d.save(f) }
        org.apache.pdfbox.Loader.loadPDF(f.readBytes()).use { d -> for (n in d.getPage(0).resources.fontNames) d.getPage(0).resources.getFont(n).cosObject.let { o -> (o.getDictionaryObject(COSName.TO_UNICODE) as? org.apache.pdfbox.cos.COSStream)?.let { c ->
            val said = c.createInputStream().use { it.readBytes().toString(Charsets.ISO_8859_1) }; c.createOutputStream().use { it.write(said.replace("<0051>", "<0002>").toByteArray(Charsets.ISO_8859_1)) } } }; d.save(f) }
        val out = tmp.newFile(); BookFiles.convert(f, "lamps.pdf", out, DeskPdf); Epub.open(out).use { b -> assertEquals(1, b.pictures()); assertTrue(b.texts().none { it.startsWith("Light the lamp") }) } }

    @Test fun `an index keeps each entry with its pages and nothing else`() { val at = ("acid lamps see oil|baker 107, 165, 191, 219, 235|boats 1, 4, 24, 30\u201341, 57, 70, 103, 118, #126, 140, 146, 155\u2013163, 171, 197, #199, 204\u2013239|bell 27, 66\u201389|>see also rope; tower|clerk 3, 100\u2013101, 133, 153|council 37|" +
            "Example, A. 3, 9, 47|ferry 180|glass 4, 79|harbour 90, 96|keeper 3, 4|>of the northern wall, lower #tower and quay 35, 98|ladder 7|market 5, 12|night 6, 206").split('|')
        made({ para(1) }, { line("Index", size = 16f, f = bold); y -= 10; for (t in at) for ((k, l) in t.split('#').withIndex()) line(l.removePrefix(">").trim(), if (k > 0) 96f else if (t[0] == '>') 84f else 72f, 9f) }) { b -> b.whole(*at.map { it.replace("#", "").removePrefix(">") }.toTypedArray()) } }

    @Test fun `a note that goes on over the page after a full stop is no text`() = made({
        para(1); full("The keeper said it again to the clerk, but nobody on the quay had looked at the"); y = 90f; rule(72f, 104f, 150f, 104f); say(roman, 5f, 72f, y + 3, "1"); full("Said by the keeper of the northern wall, who had counted the lamps in the winter of", 77f, 8f); line("that year with the boy.", 72f, 8f)
        say(roman, 6f, 72f + wide(roman, 10f, "x"), 584f, "1")
    }, { y = 560f; full("lamps before the bell. And so the ferry left without him, and the baker carried the"); full("boards inside; it was the clerk who found the lamp and brought it back to the"); y = 90f; full("For the clerk it was another lamp, with another wick, and he had lit it by himself the", 72f, 8f); line("evening before.", 72f, 8f) },
        { full("tower, where the keeper took it."); y -= 6; para(3) }) { b -> val t = b.texts(); assertTrue(t.joinToString("\n"), t.any { "brought it back to the tower, where the keeper took it." in it }); assertTrue(t.any { "with the boy. For the clerk it was another lamp" in it }) }

    @Test fun `a quotation in smaller letters is one though it is not set in`() { val q = prose(9, 60)
        made({ para(1); full("The keeper said more than that, and the clerk has written all of it in the book"); line("of the harbour. He writes:"); y -= 4; y = block(q, 72f, 396f, y, 9f); y -= 6; para(2); para(3) }, { para(4); para(5) }) { b -> b.whole(q); assertEquals(ParaKind.QUOTE, b.paras().single { it.text == q }.kind) } }

    @Test fun `a foot close under the text is a foot when the pages near have the same`() { numbered = false; made(*Array<Sheet.() -> Unit>(9) { p -> {
        val short = p % 3 != 1; if (short) { para(p + 1); y -= 30 } else { y = 150f; para(p + 1, 60); para(p + 20, 40) }
        say(sans, 8f, 72f, 26f, "lamps.example/quay.html"); say(sans, 8f, 370f, 26f, "${p + 1}/9"); if (!short) { y = 38f; full("The keeper looked at the lamp once more and then he went down to the quay where the") } } }) { b -> assertTrue(b.texts().joinToString("\n"), b.texts().none { "quay.html" in it }) } }

    @Test fun `what is slanted or bold is known by the end of a font's name too`() { fun named(n: String): PDFont = PDFontFactory.createFont(COSDictionary().apply { setItem(COSName.TYPE, COSName.FONT); setItem(COSName.SUBTYPE, COSName.TYPE1); setItem(COSName.BASE_FONT, COSName.getPDFName("ADAEXA+$n")); setItem(COSName.ENCODING, COSName.WIN_ANSI_ENCODING)
            setInt(COSName.FIRST_CHAR, 32); setInt(COSName.LAST_CHAR, 255); setItem(COSName.WIDTHS, COSArray().also { a -> for (c in 32..255) a.add(COSInteger.get(runCatching { roman.getStringWidth(c.toChar().toString()).toLong() }.getOrDefault(500L))) })
            setItem(COSName.FONT_DESC, COSDictionary().apply { setItem(COSName.TYPE, COSName.FONT_DESC); setItem(COSName.FONT_NAME, COSName.getPDFName("ADAEXA+$n")); setInt(COSName.FLAGS, 34) }) })
        made({ for ((k, n) in listOf("AdvOT7d6df7ab.I", "AdvOT7d6df7ab.I+20", "AdvTim-i", "LampsOldStyle-Ita", "HarbourStd-Obl", "AdvOT7d6df7ab.B").withIndex()) { say(roman, 10f, 72f, y, "Read number $k,"); say(named(n), 10f, 142f, y, "Letters"); line("from the quay, before the bell.", 176f); y -= 8 }; val own = named("AdvP4C4E59"); val slant = named("AdvOT7d6df7ab.I"); say(roman, 10f, 72f, y, "The older"); say(slant, 10f, 118f, y, "Soci"); say(own, 10f, 118f + wide(roman, 10f, "Soci"), y, "\u00E9"); say(slant, 10f, 118f + wide(roman, 10f, "Soci\u00E9"), y, "t"); line("of the quay.", 150f); y -= 8; para(1) }) { b ->
            b.paras().single { it.text.startsWith("The older") }.let { p -> assertTrue("${p.styles}", p.styles.any { it.italic && p.text.substring(it.start, it.end).trim() == "Soci\u00E9t" }) }
            for (k in 0..5) { val p = b.paras().single { it.text.startsWith("Read number $k") }; assertTrue("$k ${p.styles}", p.styles.any { p.text.substring(it.start, it.end).trim() == "Letters" && if (k < 5) it.italic else it.bold }) } } }

    @Test fun `letters that older TeX files give only a number are read`() = made({
        val f = PDFontFactory.createFont(COSDictionary().apply { setItem(COSName.TYPE, COSName.FONT); setItem(COSName.SUBTYPE, COSName.TYPE1); setItem(COSName.BASE_FONT, COSName.getPDFName("Times-Roman"))
            setItem(COSName.ENCODING, COSDictionary().apply { setItem(COSName.TYPE, COSName.ENCODING); setItem(COSName.DIFFERENCES, COSArray().apply { add(COSInteger.get(28)); add(COSName.getPDFName("a28")) }) }) })
        para(1); y -= 8; say(roman, 10f, 72f, y, "The keeper was"); s.beginText(); s.setFont(f, 10f); s.newLineAtOffset(140f, y); @Suppress("DEPRECATION") s.appendRawCommands("<1C> Tj\n"); s.endText()
        val x = 140f + f.getWidth(28) / 100; line("xing lamps before the bell.", x); y -= 8; para(2)
    }) { b -> assertTrue(b.texts().joinToString("\n"), "The keeper was fixing lamps before the bell." in b.texts()) }

    /** Six pages, one of which cannot be read, whatever step of the reading fails. */
    @Test fun `a page whose reading fails is its picture and the book goes on`() {
        val pages = Array<Sheet.() -> Unit>(6) { p -> { line("${p + 1}  Lamps", size = 16f, f = bold); y -= 10; para(p * 2 + 1); say(roman, 6f, 200f, y + 16, "${p + 1}"); para(p * 2 + 2); y -= 30; for (r in 1..3) { line("wick $r"); y += 12; line("oil $r", 200f); y += 12; line("night $r", 300f) }; y = 90f; rule(72f, 100f, 150f, 100f); say(roman, 5f, 72f, y + 3, "${p + 1}"); line("Said by keeper number ${p + 1}.", 77f, 8f) } }
        var steps = 0
        try { for (fail in 1..40) { var asked = 0; val hook = { p: Int -> if (p == 3 && ++asked == fail) throw IllegalStateException("made to fail") }
            com.eumeter.eubooks.core.PdfBook.TRIED = hook
            made(*pages) { b -> val t = b.paras().map { it.text }
                for (p in listOf(0, 1, 2, 4, 5)) for (k in 1..2) assertTrue("step $fail: page ${p + 1}", t.any { it.startsWith(prose(p * 2 + k, 50).take(60)) })
                if (asked >= fail) { steps++; assertTrue("step $fail: page 4 is there, as text or as its picture", b.pictures() >= 1 || (1..2).all { k -> t.any { it.startsWith(prose(6 + k, 50).take(60)) } }) } }
            if (asked < fail) break }
        } finally { com.eumeter.eubooks.core.PdfBook.TRIED = null }
        assertTrue("$steps steps", steps >= 6)
    }

    @Test fun `a picture between two columns that are told by their depths fells no page`() = made({
        para(1); y -= 10; val top = y
        for (i in 0..15) { say(roman, 10f, if (i % 3 == 0) 72f else 84f, top - i * 14, "lamp $i of ${i * 7}"); if (i !in 5..10) say(roman, 10f, if (i % 4 == 0) 246f else 258f, top - i * 14, "oil $i of ${i * 5}") }
        for (k in 0..4) { s.moveTo(250f, top - 122); s.curveTo(260f + k * 5, top - 94, 290f, top - 120 + k * 4, 320f, top - 94); s.stroke() }
    }, { para(3) }) { b -> assertTrue(b.paras().any { prose(3, 50) in it.text }); assertTrue(b.paras().any { "lamp 3 of 21" in it.text }) }

    /** resources/pdf/raised-figures.pdf (raised.py there): the file writes these numbers as plain figures on the line of the text. */
    @Test fun `a note's number drawn small and high by its font is a note's number`() {
        val f = tmp.newFile().apply { writeBytes(PdfTypesetTest::class.java.getResourceAsStream("/pdf/raised-figures.pdf")!!.readBytes()) }
        val out = tmp.newFile(); BookFiles.convert(f, "notes.pdf", out, DeskPdf); Epub.open(out).use { b ->
            val on = b.paras().flatMap { p -> p.styles.filter { it.sup && it.href != null }.map { p.text.substring(it.start, it.end) } }
            assertEquals((1..18).map { "$it" }, on); val t = b.paras().map { it.text }
            for (n in 1..18) { assertTrue("the text by note $n: " + t.joinToString("\n"), t.any { " in 18${n + 10},$n and " in it && it.endsWith("by way ${n + 40}.") })
                assertTrue("note $n", t.any { it.trim() == "$n " + (when (n % 3) { 1 -> "Said by the keeper of lamp $n, who had counted all of them twice before the winter and once after it."; 2 -> "Lamp $n."; else -> "The second book, p. $n." }) }) }
        } }

    @Test fun `text as wide as the book's is not set in though its page stands on the other side`() = made(*Array<Sheet.() -> Unit>(20) { p -> {
        // (from the fifteenth page on the left pages stand where the right ones stood)
        val x = if ((p + (if (p >= 14) 1 else 0)) % 2 == 0) 60f else 84f; for (k in 1..3) y = block(prose(p * 3 + k, 70), x, x + 300f, y, first = 14f) } }) { b ->
        assertEquals(0, b.paras().count { it.kind == ParaKind.QUOTE }) }

    @Test fun `a chapter's first note is no page number though the notes count on as the pages do`() = made(*Array<Sheet.() -> Unit>(12) { p -> { numbered = false
        if (p !in 4..5) say(roman, 9f, 230f, 610f, "${p + 40}") else say(bold, 16f, 72f, 600f, "The Second Part")
        para(p * 2 + 1); say(roman, 6f, 330f, 560f, "${if (p < 5) p + 1 else p - 4}"); para(p * 2 + 2); y = 60f; rule(72f, 72f, 150f, 72f)
        say(roman, 5f, 72f, y + 3, "${if (p < 5) p + 1 else p - 4}"); line("Said by the keeper of the lamp of page ${p + 40}.", 77f, 8f) } }) { b ->
        val t = b.paras().map { it.text }; for (p in 0..11) assertTrue("page ${p + 40}: ${t.joinToString("\n")}", t.any { it.endsWith("of the lamp of page ${p + 40}.") }) }

    /** A field of a form with what is filled into it; [bare]: the file leaves its looks to the program that shows it. */
    private fun Sheet.field(value: String, x: Float, w: Float, bare: Boolean = false, hidden: Boolean = false) {
        val form = d.documentCatalog.getAcroForm(null) ?: PDAcroForm(d).also { it.defaultResources = PDResources().apply { put(COSName.getPDFName("Lamp"), roman) }; it.defaultAppearance = "/Lamp 10 Tf 0 g"; d.documentCatalog.acroForm = it }
        val f = PDTextField(form); f.partialName = "f${form.fields.size}"; f.defaultAppearance = "/Lamp 10 Tf 0 g"; val seen = f.widgets[0]
        seen.rectangle = PDRectangle(x, y - 4, w, 14f); seen.page = page; seen.isHidden = hidden; page.annotations.add(seen); form.fields = form.fields + f; f.value = value
        if (bare) { seen.cosObject.removeItem(COSName.AP); form.setNeedAppearances(true) }
    }
    private fun Sheet.contract(bare: Boolean) { para(1); y -= 8
        say(roman, 10f, 72f, y, "This is agreed between"); field("Ada Example", 172f, 60f, bare); say(roman, 10f, 234f, y, "and the keeper, who lights"); field("seventeen", 349f, 46f, bare); y -= 13
        line("lamps on the wall."); y -= 8; say(roman, 10f, 72f, y, "Quay:"); field("the long quay of the lower town and its wall", 100f, 90f, bare); field("not to be seen", 100f, 90f, bare, true); line("in the harbour.", 200f); y -= 8; para(2) }
    @Test fun `what is filled into a form is read where it stands`() { for (bare in listOf(false, true)) made({ contract(bare) }) { b ->
        val t = b.texts(); assertTrue(t.joinToString("\n"), "This is agreed between Ada Example and the keeper, who lights seventeen lamps on the wall." in t)
        // (longer than its field is wide: all of it, and not through the words beside it)
        assertTrue(t.joinToString("\n"), "Quay: the long quay of the lower town and its wall in the harbour." in t); assertTrue(t.none { "not to be seen" in it }) } }

    /** Words of code with a line round them, its corners round, as web pages print them; where it ends. */
    private fun Sheet.boxed(l: Float, code: String): Float { val r = l + wide(courier, 9f, code) + 8; say(courier, 9f, l + 4, y + 0.4f, code); val low = y - 2.5f; val top = y + 8.5f; s.moveTo(l + 3, low); s.lineTo(r - 3, low); s.curveTo(r, low, r, low, r, low + 3); s.lineTo(r, top - 3); s.curveTo(r, top, r, top, r - 3, top); s.lineTo(l + 3, top); s.curveTo(l, top, l, top, l, top - 3); s.lineTo(l, low + 3); s.curveTo(l, low, l, low, l + 3, low); s.stroke(); return r }
    @Test fun `words with a line drawn round them stay in their sentence`() = made({ para(1); y -= 8; y = 480f
        for ((a, code, z) in listOf(Triple("The keeper looks first for", "wick>=1.0", "and then he looks for the oil"), Triple("of the lamp, and only with", "wick>=1.2", "can he light all of the wall"), Triple("before the night, or with", "glass9.x", "when there is no wind at all."))) {
            say(roman, 10f, 72f, y, a); say(roman, 10f, boxed(72f + wide(roman, 10f, a) + 8, code) + 5, y, z); y -= 12 }
        y -= 8; say(roman, 10f, 72f, y, "Both of"); say(roman, 10f, boxed(boxed(110f, "wick") + 3, "oil") + 5, y, "are the keeper's."); y -= 20
        para(2) }) { b -> assertEquals(0, b.pictures()); assertTrue(b.texts().joinToString("\n"), "Both of wick oil are the keeper's." in b.texts())
        assertTrue(b.texts().joinToString("\n"), "The keeper looks first for wick>=1.0 and then he looks for the oil of the lamp, and only with wick>=1.2 can he light all of the wall before the night, or with glass9.x when there is no wind at all." in b.texts()) }

    /** A page as a scanner's program writes it: its picture, and over it the words it read, each where it stands and as large as it was measured. */
    private fun Sheet.scanned(text: String, size: (Int) -> Float, split: (Int) -> Boolean) {
        val ws = text.split(' '); var i = 0; var n = 0
        s.drawImage(org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory.createFromImage(d, java.awt.image.BufferedImage(8, 8, java.awt.image.BufferedImage.TYPE_BYTE_GRAY).apply { for (x in 0..7) for (z in 0..7) setRGB(x, z, 0xFFFFFF) }), 0f, 0f, 468f, 648f)
        fun part(from: Float, to: Float) { val f = size(n); val on = ArrayList<String>(); var w = 0f
            while (i < ws.size && w + wide(roman, 9f, ws[i]) + on.size * 7.4f <= to - from) { w += wide(roman, 9f, ws[i]); on += ws[i++] }
            // (each word is as wide as it was found to be, the gaps are alike)
            val by = if (i == ws.size) 1f else (to - from - (on.size - 1) * 7.8f) / w; var x = from
            for (t in on) { s.setHorizontalScaling(900f / f * by); say(roman, f, x, y, t); x += wide(roman, 9f, t) * by + 7.8f }; s.setHorizontalScaling(100f) }
        while (i < ws.size) { if (split(n)) { part(72f, 320f); part(328f, 396f) } else part(72f, 396f); y -= 13; n++ }
    }
    @Test fun `gaps that stand under each other by chance part no line of a scan`() { numbered = false; made(*Array<Sheet.() -> Unit>(4) { p -> { for (k in 1..9) { scanned(prose(p * 9 + k, 28), { 9f }) { it == 1 }; y -= 6 } } }) { b -> val t = b.texts().joinToString(" "); for (k in 1..36) assertTrue("$k: $t", prose(k, 28) in t) } }
    @Test fun `a scan's text is one text though its letters were measured line by line`() { numbered = false; made(*Array<Sheet.() -> Unit>(4) { p -> { scanned(prose(p + 1, 300), { listOf(9f, 8.8f, 7.6f, 8.9f, 8.6f, 9f, 8.2f)[it % 7] }) { false } } }) { b ->
        b.whole(*Array(4) { prose(it + 1, 300) }); assertEquals(0, b.paras().count { it.kind == ParaKind.QUOTE }) } }

    @Test fun `lines of small letters beside a large one are lines`() = made({ para(1); y -= 20; val top = y
        val small = listOf("the lamp of the northern wall as", "it is lit before every long night", "by the keeper and by his old clerk"); for ((k, t) in small.withIndex()) say(roman, 7f, 180f - wide(roman, 7f, t), top + 5 - k * 8.4f, t)
        say(roman, 11f, 183f, top, "Lamp"); y -= 40; para(2) }) { b -> val t = b.texts().joinToString("\n"); for (l in listOf("the northern wall as", "every long night", "his old clerk")) assertTrue(t, l in t) }

    @Test fun `a hyphen for a line's end only, printed nowhere, is not in the word`() = made({ para(1); y -= 8
        val w = wide(roman, 10f, "It was a high-"); say(roman, 10f, 72f, y, "It was a high-"); say(roman, 10f, 72f + w, y, "\u00AD"); say(roman, 10f, 72f + w, y, "density lamp on the wall."); y -= 20; para(2) }) { b ->
        assertTrue(b.texts().joinToString("\n"), "It was a high-density lamp on the wall." in b.texts()) }

    // ---- books with and without an outline: chapters, and the notes at the back

    /** A book made of [write], once as it is and once with an outline of its chapters; [write] says where each begins. */
    private fun volume(title: String, write: Volume.() -> Unit, check: (Book, Boolean) -> Unit) { for (outlined in listOf(false, true)) {
        val f = tmp.newFile(); PDDocument().use { d -> d.documentInformation.title = title; d.documentInformation.author = "Ada Example"; val v = Volume(d); v.leaf { y = 420f; mid(title, 24f, bold); y -= 10; mid("Ada Example", 12f) }; v.write(); v.close()
            if (outlined) d.documentCatalog.documentOutline = PDDocumentOutline().also { o -> for ((t, p) in v.marks) o.addLast(PDOutlineItem().also { i -> i.title = t; i.setDestination(p) }) }; d.save(f) }
        val out = tmp.newFile(); BookFiles.convert(f, "lamps.pdf", out, DeskPdf); Epub.open(out).use { check(it, outlined) } } }
    private inner class Volume(val d: PDDocument) { var on: Sheet? = null; var n = 0; val marks = ArrayList<Pair<String, PDPage>>()
        fun close() { on?.close(); on = null }
        fun leaf(w: Sheet.() -> Unit) { close(); on = Sheet(d, ++n).also { it.w() } }
        /** Goes on under what stands there, or on the next page. */
        fun more(room: Float = 80f, w: Sheet.() -> Unit) { val o = on; if (o == null || o.y < 60 + room) leaf(w) else o.w() }
        fun chapter(name: String, w: Sheet.() -> Unit) = leaf { marks += name to page; w(); y -= 12 } }
    private fun Sheet.mid(t: String, size: Float, f: PDFont = roman) = line(t, 234f - wide(f, size, t) / 2, size, f)
    private fun Sheet.noted(k: Int, n: Int) { val a = prose(k, 9).removeSuffix("."); line("$a,"); val x = 72f + wide(roman, 10f, "$a,"); say(roman, 6f, x, y + 15.5f, "$n"); para(k + 50) }
    private fun Book.heads() = toc.map { it.title }
    private val names = listOf("Introduction", "The Lower Town", "Rope and Rain", "The Long Quay", "Afterwards")
    private val slanted = PDType1Font(FontName.TIMES_ITALIC)

    @Test fun `chapters headed by a number and a stop are chapters, and lists that count are lists`() {
        val prints = listOf<Pair<String, Sheet.(String) -> Unit>>("bold" to { t -> line(t, size = 16f, f = bold) }, "large" to { t -> line(t, size = 17f) }, "in the middle" to { t -> mid(t, 17f) }, "as small as the text, in the middle" to { t -> mid(t, 10f) }, "slanted" to { t -> mid(t, 14f, slanted) },
            "a bold line at once under it" to { t -> line(t, size = 16f, f = bold); y -= 6; line("Where it stands", size = 12f, f = bold) })
        for ((how, print) in prints) volume("The Dotted Line", { var k = 0
            for ((c, t) in names.withIndex()) { chapter("${c + 1}. $t") { print("${c + 1}. $t") }; for (p in 1..3) { more { para(++k); y -= 6 }; if (p == 2) more { for (i in 1..4) line("$i. " + prose(k * 9 + i, 5), 84f); y -= 8 } } }
        }) { b, o -> val at = "$how, outline $o: ${b.heads()}"; assertEquals(at, names.mapIndexed { i, t -> "${i + 1}. $t" }, b.heads().filter { h -> names.any { it in h } })
            assertEquals(at, 20, b.paras().count { it.kind == ParaKind.ITEM }); assertTrue(at, b.heads().none { "by way" in it }) }
    }

    @Test fun `a chapter's numbered name over two lines is one name`() = volume("The Dotted Line", { for ((c, t) in names.withIndex()) { chapter("${c + 1}. $t and what the keeper of the lamps said of it") { line("${c + 1}. $t and what the keeper", size = 16f, f = bold); line("of the lamps said of it", size = 16f, f = bold) }; more { para(c * 2 + 1); y -= 6; para(c * 2 + 2) } } }) { b, o ->
        assertEquals("outline $o", names.mapIndexed { i, t -> "${i + 1}. $t and what the keeper of the lamps said of it" }, b.heads()) }

    @Test fun `a manual's numbered steps are no chapters`() { for (f in listOf(roman, bold)) volume("A Manual of Lamps", { var k = 0
        for (t in listOf("Lighting", "Cleaning", "Putting Out")) { chapter(t) { line(t, size = 16f, f = bold) }; more { para(++k) }
            for ((i, s) in listOf("Open the glass", "Turn the wick up", "Hold the match to it", "Close the glass again").withIndex()) more { y -= 10; line("${i + 1}. $s", f = f); if (f === bold) para(++k, 25) } } }) { b, o ->
        assertEquals("outline $o", listOf("Lighting", "Cleaning", "Putting Out"), b.heads()); assertEquals("outline $o", 12, b.paras().count { it.kind == ParaKind.ITEM }) } }

    @Test fun `notes at the back that begin at 1 for each chapter are led to, whatever the chapter is called`() {
        val subs = listOf<Pair<String, Sheet.(String) -> Unit>>("bold" to { t -> line(t, f = bold) }, "slanted" to { t -> line(t, f = slanted) }, "in the middle" to { t -> mid(t, 10f) }, "larger" to { t -> line(t, size = 12.5f, f = bold) })
        for (counted in listOf(false, true)) for ((how, sub) in subs) volume("The Dotted Line", { var k = 0; val called = names.mapIndexed { i, t -> if (counted) "${i + 1}. $t" else t }
            for (t in called) { chapter(t) { line(t, size = 16f, f = bold) }; for (n in 1..4) more { noted(++k, n); y -= 6 } }
            chapter("Notes") { line("Notes", size = 16f, f = bold) }
            for ((c, t) in called.withIndex()) { more { y -= 8; sub(t); y -= 4 }; for (n in 1..4) more(20f) { line("$n. See the harbour book, where lamp ${c + 1} of night $n is.", size = 8.5f) } }
        }) { b, o -> val at = "$how, counted $counted, outline $o"; val led = b.paras().flatMap { p -> p.styles.filter { it.sup && it.href != null } }
            assertEquals("$at: ${b.heads()}", 20, led.size); assertEquals(at, 20, led.map { it.href }.distinct().size)
            // (each to its own chapter's: they are led to in the order they stand in)
            val ids = b.chapters.flatMap { c -> c.blocks }.filterIsInstance<Para>().filter { "See the harbour book" in it.text }; assertEquals(at, 20, ids.size)
            assertEquals(at, 1, b.heads().count { it == "Notes" }) } }

    @Test fun `a raised number as large as a browser prints it is a note's`() = made(*Array<Sheet.() -> Unit>(5) { p -> { para(p * 2 + 1); y -= 6
        if (p < 4) { val a = prose(p + 20, 9).removeSuffix("."); line("$a,"); val x = 72f + wide(roman, 10f, "$a,"); say(roman, 8.33f, x, y + 15.7f, "${p + 1}"); para(p + 60) }
        else { line("Notes", size = 14f, f = bold); y -= 6; for (n in 1..4) line("$n. See the harbour book, where lamp $n is.") } } }) { b ->
        assertEquals(listOf("1", "2", "3", "4"), b.paras().flatMap { p -> p.styles.filter { it.sup && it.href != null }.map { p.text.substring(it.start, it.end) } }) }

    @Test fun `a chapter named with words of the book's title is in the contents`() { for ((title, first) in listOf("The Dotted Ferry" to "The Ferry", "The Harbour" to "The Harbour Master", "The Lamp" to "The Lamp"))
        volume(title, { for ((c, t) in (listOf(first) + names.drop(1)).withIndex()) { chapter(t) { line(t, size = 16f, f = bold) }; more { para(c * 2 + 1); y -= 6; para(c * 2 + 2) } } }) { b, o -> assertEquals("outline $o", listOf(first) + names.drop(1), b.heads()) } }

    // ---- what cannot be read is said, and nothing else is

    private val byMachine = "This book is a scan, and its words were read by a machine. Some may be wrong, and pictures may be missing. The original pages shows it as printed."
    private val unread = "A picture here could not be read."
    private fun Sheet.whole() = s.drawImage(org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory.createFromImage(d, java.awt.image.BufferedImage(8, 8, java.awt.image.BufferedImage.TYPE_BYTE_GRAY).apply { for (x in 0..7) for (z in 0..7) setRGB(x, z, 0xFFFFFF) }), 0f, 0f, 468f, 648f)
    private fun Sheet.jpeg2000(x: Float, at: Float, w: Float, h: Float) = s.drawImage(org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject(d, java.io.ByteArrayInputStream(ByteArray(64) { it.toByte() }), COSName.JPX_DECODE, 64, 64, 8, org.apache.pdfbox.pdmodel.graphics.color.PDDeviceRGB.INSTANCE), x, at, w, h)

    @Test fun `a scan read by a machine says so once, and no other book does`() {
        val words: Sheet.(Int) -> Unit = { p -> for (k in 1..3) { para(p * 3 + k); y -= 6 } }
        for ((how, scan, page) in listOf<Triple<String, Boolean, Sheet.(Int) -> Unit>>(
            Triple("its words not drawn", true) { p -> whole(); @Suppress("DEPRECATION") s.appendRawCommands("3 Tr\n"); words(p); @Suppress("DEPRECATION") s.appendRawCommands("0 Tr\n") },
            Triple("its words under the picture", true) { p -> words(p); whole() },
            Triple("words printed on a picture", false) { p -> whole(); words(p) },
            Triple("no picture", false) { p -> words(p) }))
            made(*Array<Sheet.() -> Unit>(4) { p -> { page(p) } }) { b -> assertEquals(how, if (scan) 1 else 0, b.texts().count { it == byMachine }); if (scan) assertEquals(how, byMachine, b.texts().first()); for (k in 1..12) assertTrue(how, prose(k, 50) in b.texts()) }
    }

    @Test fun `a picture that cannot be read is said at its place`() {
        made({ para(1); y -= 110; jpeg2000(120f, y, 200f, 100f); y -= 30; para(2) }, { para(3) }) { b -> val t = b.texts(); assertEquals(t.joinToString("\n"), 1, t.count { it == unread }); assertEquals(0, b.pictures())
            assertTrue(t.indexOf(prose(1, 50)) < t.indexOf(unread) && t.indexOf(unread) < t.indexOf(prose(2, 50))) }
        // (what is drawn over it is there, and shown)
        made({ para(1); y -= 110; jpeg2000(120f, y, 200f, 100f); for (k in 0..4) { s.moveTo(130f, y + 10); s.curveTo(150f + k * 5, y + 70, 200f, y + 10 + k * 4, 300f, y + 80); s.stroke() }; y -= 30; para(2) }) { b -> assertEquals(b.texts().joinToString("|") + b.pictures(), 1, b.texts().count { it == unread }); assertEquals("PICS", 1, b.pictures()) }
        made({ para(1); y -= 110; s.drawImage(org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory.createFromImage(d, java.awt.image.BufferedImage(80, 40, java.awt.image.BufferedImage.TYPE_INT_RGB)), 120f, y, 200f, 100f); y -= 30; para(2) }) { b -> assertEquals(0, b.texts().count { it == unread }); assertEquals(1, b.pictures()) }
    }
}
