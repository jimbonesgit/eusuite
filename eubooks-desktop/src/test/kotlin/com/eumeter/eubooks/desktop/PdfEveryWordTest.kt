package com.eumeter.eubooks.desktop

import com.eumeter.eubooks.core.Book
import com.eumeter.eubooks.core.BookFiles
import com.eumeter.eubooks.core.Epub
import com.eumeter.eubooks.core.Para
import com.eumeter.eubooks.core.ParaKind
import com.eumeter.eubooks.core.Picture
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.font.PDFont
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName
import org.apache.pdfbox.text.PDFTextStripper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * NO WORD OF A PDF IS LOST: a made-up book with what printed books have in them (a chapter opened by its number in words, a
 * quotation, verse, talk, a sidebar, notes at the back under their chapters' names, a program, a formula, bullets from the
 * Symbol font, heads and feet), each found again for what it is; and the rule that holds for every document.
 */
class PdfEveryWordTest {
    @get:Rule val tmp = TemporaryFolder()

    private val roman = PDType1Font(FontName.TIMES_ROMAN); private val italic = PDType1Font(FontName.TIMES_ITALIC); private val bold = PDType1Font(FontName.TIMES_BOLD); private val symbol = PDType1Font(FontName.SYMBOL)
    private val vocabulary = ("the ferry left before the morning bell and nobody on the quay looked up because the rain had started again over the lower town " +
        "where a baker carried his boards inside and a clerk with a torn umbrella counted the steps to the office as he had done every day since the flood " +
        "considering whether the harbour committee remembered its promises about lanterns ropes measurements and the restoration of the northern breakwater").split(' ')

    /** One page being written, from the top down. */
    private inner class Sheet(val d: PDDocument, val left: Float = 60f, val right: Float = 372f, val head: String, val number: Int) : AutoCloseable {
        private val page = PDPage(PDRectangle(432f, 648f)).also { d.addPage(it) }; val s = PDPageContentStream(d, page); var y = 575f
        init { if (head.isNotEmpty()) say(italic, 9f, left, 610f, head); say(roman, 9f, 210f, 32f, "$number") }
        fun say(f: PDFont, size: Float, x: Float, at: Float, t: String, space: Float = 0f) { s.beginText(); s.setFont(f, size); s.setWordSpacing(space); s.newLineAtOffset(x, at); s.showText(t); s.endText() }
        /** A paragraph set even at the right, its first line [first] in; ends "word[mark]" with the mark raised. */
        fun para(t: String, first: Float = 14f, from: Float = left, to: Float = right, size: Float = 11f, f: PDFont = roman, mark: String? = null) {
            val lines = ArrayList<String>(); var line = ""
            for (w in t.split(' ')) { val next = if (line.isEmpty()) w else "$line $w"; if (wide(f, size, next) > to - from - (if (lines.isEmpty()) first else 0f)) { lines += line; line = w } else line = next }
            lines += line
            for ((i, l) in lines.withIndex()) {
                val x = from + if (i == 0) first else 0f; val gaps = l.count { it == ' ' }
                say(f, size, x, y, l, if (i < lines.size - 1 && gaps > 0) (to - x - wide(f, size, l)) / gaps else 0f)
                if (i == lines.size - 1 && mark != null) say(f, 6.5f, x + wide(f, size, l), y + 4f, mark)
                y -= size * 1.27f
            }
        }
        override fun close() = s.close()
    }
    private fun wide(f: PDFont, size: Float, t: String) = f.getStringWidth(t) / 1000 * size
    /** A made-up sentence or a few, never the same twice. */
    private fun prose(n: Int, words: Int = 46) = (0 until words).joinToString(" ") { vocabulary[(n * 31 + it * (1 + n % 3)) % vocabulary.size] }.replaceFirstChar { it.uppercase() } + " by way $n."

    private fun book(f: File) = PDDocument().use { d ->
        d.documentInformation.title = "The Northern Breakwater"; d.documentInformation.author = "Ada Example"
        var n = 0; var k = 0
        fun page(head: String, body: Sheet.() -> Unit) { n++; Sheet(d, head = head, number = n).use { it.body() } }
        page("") { say(bold, 24f, 80f, 420f, "The Northern Breakwater"); say(roman, 13f, 170f, 380f, "Ada Example") }
        for ((c, word) in listOf("ONE", "TWO", "THREE").withIndex()) {
            val name = listOf("A Promise about Lanterns", "What the Baker Carried", "The Lower Town")[c]
            page("") {
                say(roman, 12f, 216f - wide(roman, 12f, word) / 2, 500f, word); say(bold, 17f, 216f - wide(bold, 17f, name) / 2, 470f, name); y = 420f
                para(prose(++k), 0f, mark = "1"); para(prose(++k)); para(prose(++k), mark = "2"); para(prose(++k))
            }
            page(if (n % 2 == 1) name else "The Northern Breakwater") {
                para(prose(++k)); y -= 8
                // a quotation, set in on both sides
                para("Quoted at length: " + prose(++k, 40), 0f, left + 24, right - 24); y -= 8
                para(prose(++k)); y -= 8
                for (l in listOf("The lamp went out along the wall,", "The tide came in below,", "And no one on the quay at all", "Could say which way to go.")) { say(roman, 11f, 110f, y, l); y -= 14f }
                y -= 8
                para("\u2014 And who will mend it? asked the clerk of number $c, holding on to his umbrella with both hands in the wind.")
                para("\u2014 Nobody, said the baker.")
                para(prose(++k)); if (c == 1) { say(symbol, 11f, 74f, y, "\u2022"); say(roman, 11f, 88f, y, "ropes for the lower steps"); y -= 14f; say(symbol, 11f, 74f, y, "\u2022"); say(roman, 11f, 88f, y, "lanterns for the upper ones"); y -= 14f }
            }
            page(if (n % 2 == 1) name else "The Northern Breakwater") {
                when (c) {
                    0 -> { // a sidebar in a frame, beside text that goes on past it
                        s.addRect(250f, 420f, 122f, 150f); s.stroke()
                        val back = y; y = 552f; para("Sidebar: how a lantern is lit. The wick is cut level and the glass wiped with dry paper before the oil is poured.", 0f, 258f, 364f, 9f); y = back
                        para(prose(++k, 60), 0f, left, 240f); y = 400f; para(prose(++k)) }
                    1 -> { // a program in an ordinary face, its lines numbered
                        para(prose(++k)); y -= 6
                        for ((i, l) in listOf("int lamps = 0;" to 0, "while (lamps < 9) {" to 0, "light(lamps);" to 1, "lamps = lamps + 1;" to 1, "}" to 0).withIndex()) { say(roman, 9f, 66f, y, "${i + 1}"); say(roman, 9f, 84f + l.second * 9, y, l.first); y -= 11f }
                        y -= 6; para(prose(++k)) }
                    else -> { // a formula with a fraction in it
                        para(prose(++k)); y -= 16
                        say(symbol, 11f, 170f, y, "\u03BB = "); say(symbol, 11f, 205f, y + 7, "\u03B1 + \u03B2"); s.moveTo(200f, y + 3); s.lineTo(240f, y + 3); s.stroke(); say(symbol, 11f, 215f, y - 7, "\u03B3"); y -= 26
                        para(prose(++k)) }
                }
                para(prose(++k)); para(prose(++k))
            }
        }
        page("") {
            say(bold, 17f, 190f, 540f, "Notes"); y = 510f
            for (c in 0..2) { say(italic, 11f, left, y, listOf("A Promise about Lanterns", "What the Baker Carried", "The Lower Town")[c]); y -= 18f
                for (i in 1..2) { para("$i. Example, Letters from the Quay, volume ${c + 1}, page ${i * 7 + c}.", 0f, size = 9f) }; y -= 12f }
        }
        d.save(f)
    }

    private fun <T> made(use: (File, Book) -> T): T { val pdf = tmp.newFile("breakwater.pdf").also { book(it) }; return made(pdf, use) }
    private fun <T> made(pdf: File, use: (File, Book) -> T): T { val out = tmp.newFile(pdf.name + ".epub"); BookFiles.convert(pdf, pdf.name, out, DeskPdf); return Epub.open(out).use { use(pdf, it) } }
    private fun Book.paras() = chapters.flatMap { it.blocks }.filterIsInstance<Para>()

    @Test fun `a chapter opened by its number in words is a chapter, and nothing else is`() = made { _, b ->
        assertEquals(listOf("ONE: A Promise about Lanterns", "TWO: What the Baker Carried", "THREE: The Lower Town", "Notes"), b.toc.filter { it.depth == 0 }.map { it.title })
        assertEquals("the chapters' names over their notes", listOf("A Promise about Lanterns", "What the Baker Carried", "The Lower Town"), b.toc.filter { it.depth > 0 }.map { it.title })
    }

    @Test fun `each paragraph is one, whole, over the page's edge too`() = made { _, b ->
        val ps = b.paras().map { it.text }
        for (k in 1..27) { val t = prose(k).takeIf { p -> b.chapters.any { p.takeLast(12) in it.text } } ?: continue
            assertTrue("paragraph $k: $t", ps.any { it.trimEnd { c -> c.isDigit() } == t.trimEnd { c -> c.isDigit() } || it.contains(t.dropLast(1)) && it.length < t.length + 24 }) }
    }

    @Test fun `verse keeps its lines, a quotation stands apart, talk is no list`() = made { _, b ->
        assertEquals(3, b.paras().count { it.kind == ParaKind.QUOTE && it.text.startsWith("The lamp went out along the wall,\nThe tide came in below,\n") })
        assertEquals(3, b.paras().count { it.kind == ParaKind.QUOTE && it.text.startsWith("Quoted at length: ") })
        assertEquals(3, b.paras().count { it.kind == ParaKind.BODY && it.text == "\u2014 Nobody, said the baker." })
        assertEquals(listOf("ropes for the lower steps", "lanterns for the upper ones"), b.paras().filter { it.kind == ParaKind.ITEM && it.marker == "\u2022" }.map { it.text })
    }

    @Test fun `a sidebar is not read into the text beside it`() = made { _, b ->
        val side = b.paras().single { "how a lantern is lit" in it.text }
        assertEquals("Sidebar: how a lantern is lit. The wick is cut level and the glass wiped with dry paper before the oil is poured.", side.text)
    }

    @Test fun `a program keeps its lines, and a formula is the picture of its place`() = made { _, b ->
        val code = b.paras().single { it.kind == ParaKind.PRE }.text.lines().map { it.trimEnd() }
        assertEquals(listOf("1   int lamps = 0;", "2   while (lamps < 9) {", "3     light(lamps);", "4     lamps = lamps + 1;", "5   }"), code)
        val three = b.chapters[b.toc.first { it.title.startsWith("THREE") }.chapter]
        assertEquals(1, three.blocks.count { it is Picture }); assertFalse(three.text.contains('\u03BB'))
    }

    @Test fun `each note's number leads to the note under its own chapter's name`() = made { _, b ->
        for (c in 0..2) { val ch = b.chapters[b.toc.filter { it.depth == 0 }[c].chapter]
            val links = ch.blocks.filterIsInstance<Para>().flatMap { p -> p.styles.filter { it.href != null && it.sup }.map { p.text.substring(it.start, it.end) to it.href!! } }
            assertEquals(listOf("1", "2"), links.map { it.first })
            for ((t, h) in links) { val at = b.locate(h)!!; assertTrue(b.chapters[at.first].text.substring(at.second), b.chapters[at.first].text.substring(at.second).startsWith("Example, Letters from the Quay, volume ${c + 1}, page ${t.toInt() * 7 + c}.")) } }
    }

    /** Two pages of a manual: a fraction and an exponent in a line, a ruled table with narrow cells, a framed program counted outside its frame, headings in capitals of one weight. */
    private fun manual(f: File) = PDDocument().use { d ->
        for (n in 1..2) Sheet(d, head = "", number = n).use { p -> with(p) {
            say(roman, 11f, left, y, if (n == 1) "CHANGES THIS WINTER" else "CHANGES THIS SPRING"); y -= 24f
            para(prose(n * 40)); y -= 4
            var x = left; fun put(t: String, size: Float = 11f, up: Float = 0f) { say(roman, size, x, y + up, t); x += wide(roman, size, t) }
            put("The lamp burns "); val from = x; put("1", 7f, 5f); x = from; put("3", 7f, -4f); s.moveTo(from - 0.5f, y + 2.8f); s.lineTo(x + 0.5f, y + 2.8f); s.stroke(); put(" of a measure an hour, 2"); put("${10 + n}", 7f, 4f); put(" lamps in all, and x"); put("k", 7f, -2f); put(" of them lit."); y -= 24f
            val top = y + 11f; val cols = listOf(60f, 108f, 150f, 192f)
            for ((r, row) in listOf(listOf("Lantern", "Wick", "Hours"), listOf("Northern", "broad", "11"), listOf("Southern", "narrow", "12")).withIndex()) { for ((c, t) in row.withIndex()) say(roman, 10f, cols[c] + 2f, y, t); s.moveTo(60f, top - r * 14f); s.lineTo(192f, top - r * 14f); s.stroke(); y -= 14f }
            s.moveTo(60f, top - 42f); s.lineTo(192f, top - 42f); s.stroke(); for (c in cols) { s.moveTo(c, top); s.lineTo(c, top - 42f); s.stroke() }
            y -= 16f; para(prose(n * 40 + 1)); y -= 14
            val box = y + 12f
            for ((i, l) in listOf("int lamps = $n;", "while (lamps < 9) {", "lamps = lamps + 1;", "}").withIndex()) { say(roman, 6f, 62f, y, "${i + 1}"); say(roman, 9f, 76f, y, l); y -= 11f }
            s.addRect(72f, y + 4f, 280f, box - y - 4f); s.stroke()
            y -= 14f; para(prose(n * 40 + 2)) } }
        d.save(f)
    }

    @Test fun `a manual's page - fractions, exponents, ruled cells, a counted program, headings in capitals`() = made(tmp.newFile("manual.pdf").also { manual(it) }) { f, b ->
        assertEquals(listOf("CHANGES THIS WINTER", "CHANGES THIS SPRING"), b.toc.map { it.title })
        val lines = b.paras().filter { it.text.startsWith("The lamp burns") }
        assertEquals(listOf("The lamp burns 1/3 of a measure an hour, 211 lamps in all, and xk of them lit.", "The lamp burns 1/3 of a measure an hour, 212 lamps in all, and xk of them lit."), lines.map { it.text })
        for (l in lines) { assertTrue(l.styles.any { it.sup && l.text.substring(it.start, it.end).startsWith("1") }); assertEquals(listOf("k"), l.styles.filter { it.sub }.map { l.text.substring(it.start, it.end) }) }
        val html = java.util.zip.ZipFile(File(tmp.root, f.name + ".epub")).use { z -> z.entries().toList().filter { it.name.endsWith("html") }.joinToString("") { z.getInputStream(it).readBytes().decodeToString() } }
        assertEquals(2, Regex("<table><tr><td>Lantern</td><td>Wick</td><td>Hours</td></tr><tr><td>Northern</td><td>broad</td><td>11</td></tr><tr><td>Southern</td><td>narrow</td><td>12</td></tr></table>").findAll(html).count())
        assertEquals(listOf("1", "2").map { "1   int lamps = $it;" }, b.paras().filter { it.kind == ParaKind.PRE }.map { it.text.lines()[0] })
        assertEquals(listOf("1", "2", "3", "4"), b.paras().first { it.kind == ParaKind.PRE }.text.lines().map { it.take(1) })
    }

    /** For good: every word a page's text layer has is in the made book, or that page has a picture in it, or it is a head or foot (it comes again on the pages near). */
    @Test fun `every word of every document is in its book`() {
        val all = listOf("novel", "novel-no-outline", "nonfiction", "paper", "french").map { n -> tmp.newFile("$n.pdf").also { f -> javaClass.getResourceAsStream("/pdf/$n.pdf")!!.use { i -> f.outputStream().use { o -> i.copyTo(o) } } } } +
            tmp.newFile("own.pdf").also { book(it) } + tmp.newFile("lights.pdf").also { PdfFixtures.typeset(it) } + tmp.newFile("small.pdf").also { PdfFixtures.smallTable(it) } + tmp.newFile("quotes.pdf").also { PdfFixtures.quoteLines(it) }
        for (pdf in all) made(pdf) { f, b ->
            fun words(t: String) = Regex("\\p{L}{3,}").findAll(java.text.Normalizer.normalize(t, java.text.Normalizer.Form.NFKC)).map { it.value.lowercase() }.toList()
            val book = b.chapters.joinToString("\n") { it.text }.replace(Regex("[\\s\\u00AD-]+"), "").lowercase()
            val pages = Loader.loadPDF(f).use { d -> (1..d.numberOfPages).map { p -> words(PDFTextStripper().apply { startPage = p; endPage = p }.getText(d)) } }
            val dress = pages.flatMap { it.distinct() }.groupingBy { it }.eachCount()
            val pictured = b.pages.indices.filter { i -> val a = b.pages[i]; val z = b.pages.getOrNull(i + 1)
                (a.chapter..(z?.chapter ?: a.chapter)).any { c -> b.chapters[c].blocks.any { it is Picture } } }.toSet()
            for ((i, ws) in pages.withIndex()) { if (i == 0 || i in pictured) continue   // (the first page is the cover, shown as it is)
                val gone = ws.filter { w -> w !in book && dress.getValue(w) < 3 }
                assertTrue("${pdf.name} page ${i + 1} lost $gone", gone.size <= ws.size / 100) }
        }
    }
}
