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
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.font.PDFont
import org.apache.pdfbox.pdmodel.font.PDFontFactory
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName
import org.apache.pdfbox.pdmodel.interactive.action.PDActionURI
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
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
        init { say(roman, 9f, 230f, 30f, "$n") }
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

    private fun <T> made(vararg pages: Sheet.() -> Unit, use: (Book) -> T): T {
        val f = tmp.newFile(); PDDocument().use { d -> d.documentInformation.title = "A Manual of Lamps"; d.documentInformation.author = "Ada Example"; for ((i, p) in pages.withIndex()) Sheet(d, i + 1).use { it.p() }; d.save(f) }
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
}
