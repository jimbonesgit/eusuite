package com.eumeter.eubooks.desktop

import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDPageLabelRange
import org.apache.pdfbox.pdmodel.common.PDPageLabels
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory
import org.apache.pdfbox.pdmodel.interactive.action.PDActionGoTo
import org.apache.pdfbox.pdmodel.interactive.action.PDActionURI
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitWidthDestination
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageXYZDestination
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import org.apache.pdfbox.util.Matrix
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.File

/**
 * MADE-UP PDFs FOR THE TESTS, set as real ones are: two columns of justified text with words cut at line ends, a
 * running head and page numbers, footnotes, a drawn figure and a picture, a table, front matter numbered in roman, an
 * outline, links inside and out; a scan with no words; a small book page; slides; a long book; pages of several
 * sizes with one turned on its side. Every word is invented here. `main` writes them into a folder, to open by hand.
 */
object PdfFixtures {
    private val WORDS = ("the harbour was quiet in the hour before the boats came in along the wall nets had been hung to dry and gulls walked between them " +
        "as if they had come to buy Marta counted the lamps there had been nine when she was a child one for every family that fished and now there were four " +
        "extraordinarily unremarkable circumstances notwithstanding the lighthouse keeper considered everything carefully before answering questions about " +
        "weather tides instruments observations measurements and the particular responsibilities belonging to somebody in his position").split(' ')

    private val serif get() = PDType1Font(Standard14Fonts.FontName.TIMES_ROMAN)
    private val bold get() = PDType1Font(Standard14Fonts.FontName.TIMES_BOLD)
    private val italic get() = PDType1Font(Standard14Fonts.FontName.TIMES_ITALIC)
    private val sans get() = PDType1Font(Standard14Fonts.FontName.HELVETICA)

    private fun PDPageContentStream.say(font: PDType1Font, size: Float, x: Float, y: Float, s: String, wordSpace: Float = 0f) {
        beginText(); setFont(font, size); setWordSpacing(wordSpace); newLineAtOffset(x, y); showText(s); endText()
    }
    private fun width(font: PDType1Font, size: Float, s: String) = font.getStringWidth(s) / 1000 * size

    /** A paragraph's lines for a column [wide]: words in order from [from], a long word cut with a hyphen when it does not fit. */
    private fun lines(font: PDType1Font, size: Float, wide: Float, from: Int, count: Int): List<Pair<String, Boolean>> {
        val out = ArrayList<Pair<String, Boolean>>(); var line = ""; var i = from; var carry = ""
        while (out.size < count) {
            val w = carry.ifEmpty { WORDS[i++ % WORDS.size] }; carry = ""
            val tried = if (line.isEmpty()) w else "$line $w"
            if (width(font, size, tried) <= wide) { line = tried; continue }
            // cut a long word where the line still holds its first part
            if (w.length >= 8) {
                var cut = w.length - 3
                while (cut >= 3 && width(font, size, (if (line.isEmpty()) "" else "$line ") + w.substring(0, cut) + "-") > wide) cut--
                if (cut >= 3) { out += ((if (line.isEmpty()) "" else "$line ") + w.substring(0, cut) + "-") to true; line = ""; carry = w.substring(cut); continue }
            }
            out += line to true; line = w
        }
        return out
    }

    private fun PDPageContentStream.column(font: PDType1Font, size: Float, x: Float, top: Float, wide: Float, lead: Float, from: Int, count: Int) {
        for ((n, l) in lines(font, size, wide, from, count).withIndex()) {
            val (s, full) = l; val gaps = s.count { it == ' ' }
            // straight right edge: the room left over goes between the words
            val space = if (full && gaps > 0) (wide - width(font, size, s)) / gaps else 0f
            say(font, size, x, top - n * lead, s, space)
        }
    }

    /** A typeset paper: 3 pages of front matter numbered i..iii, then 9 numbered 1..9. */
    fun typeset(f: File, title: String = "On the Keeping of Lights", author: String = "Ada Example") = PDDocument().use { d ->
        d.documentInformation.title = title; d.documentInformation.author = author
        val pages = ArrayList<PDPage>()
        fun page(body: PDPageContentStream.(PDPage, Int) -> Unit) { val p = PDPage(PDRectangle.A4); d.addPage(p); pages += p; PDPageContentStream(d, p).use { it.body(p, pages.size - 1) } }
        // front matter
        page { _, _ -> say(bold, 28f, 110f, 560f, title); say(serif, 14f, 240f, 520f, author); say(italic, 11f, 205f, 120f, "A made-up paper for the tests") }
        page { _, _ -> say(bold, 16f, 72f, 740f, "Contents"); for (c in 1..3) say(serif, 11f, 72f, 740f - c * 22f, "$c. A chapter about the lamps, part $c  . . . . . . . . . .  ${1 + (c - 1) * 3}"); say(serif, 9f, 290f, 40f, "ii") }
        page { _, _ -> say(bold, 16f, 72f, 740f, "Preface"); column(serif, 11f, 72f, 700f, 450f, 15f, 5, 12); say(serif, 9f, 288f, 40f, "iii") }
        // the body: two columns, a heading over both on a chapter's first page
        for (n in 1..9) page { p, _ ->
            val chapter = (n - 1) / 3 + 1; val first = (n - 1) % 3 == 0
            say(italic, 9f, 72f, 800f, if (n % 2 == 0) author else title); say(serif, 9f, 510f, 800f, "$n")
            setLineWidth(0.4f); moveTo(72f, 794f); lineTo(523f, 794f); stroke()
            var top = 760f
            if (first) { say(bold, 18f, 72f, 750f, "$chapter. A chapter about the lamps, part $chapter"); top = 715f }
            val rows = ((top - 150f) / 13.5f).toInt()
            column(serif, 10.5f, 72f, top, 215f, 13.5f, n * 17, if (n == 2) rows - 14 else rows)
            column(serif, 10.5f, 308f, top, 215f, 13.5f, n * 17 + 300, if (n == 3) rows - 12 else rows)
            if (n == 2) {
                // a drawn figure under the left column, with its caption
                val y0 = top - (rows - 13) * 13.5f - 150f
                setStrokingColor(Color(0x20, 0x50, 0xA0)); setLineWidth(1.2f); addRect(72f, y0, 215f, 140f); stroke()
                setNonStrokingColor(Color(0xD0, 0x40, 0x30)); for (k in 0..5) { addRect(90f + k * 32f, y0 + 12f, 20f, 20f + k * 18f); fill() }
                setNonStrokingColor(Color.BLACK); setStrokingColor(Color.BLACK)
                say(sans, 8f, 72f, y0 - 12f, "Figure 1. Lamps lit each year, drawn for the test.")
            }
            if (n == 3) {
                // a table under the right column
                val y0 = top - (rows - 11) * 13.5f
                say(sans, 8.5f, 308f, y0, "Year"); say(sans, 8.5f, 380f, y0, "Lamps"); say(sans, 8.5f, 450f, y0, "Families")
                setLineWidth(0.5f); moveTo(308f, y0 - 4f); lineTo(523f, y0 - 4f); stroke()
                for (r in 1..6) { say(sans, 8.5f, 308f, y0 - r * 13f, "${1950 + r * 10}"); say(sans, 8.5f, 380f, y0 - r * 13f, "${10 - r}"); say(sans, 8.5f, 450f, y0 - r * 13f, "${12 - r}") }
                say(sans, 8f, 308f, y0 - 7 * 13f - 4f, "Table 1. A made-up count.")
            }
            // footnotes under a short rule
            setLineWidth(0.4f); moveTo(72f, 128f); lineTo(190f, 128f); stroke()
            say(serif, 6f, 72f, 117f, "$n"); say(serif, 8f, 77f, 114f, "A note for page $n, set small at the foot as notes are; see https://example.org/lamps for more.")
            if (n == 1) {
                // a link out, over the address in the note, and a link to the figure's page
                p.annotations = listOf(
                    PDAnnotationLink().apply { rectangle = PDRectangle(300f, 110f, 120f, 12f); action = PDActionURI().apply { uri = "https://example.org/lamps" } },
                    PDAnnotationLink().apply { rectangle = PDRectangle(72f, 740f, 300f, 24f); action = PDActionGoTo().apply { destination = PDPageFitWidthDestination().apply { page = pages[0]; setTop(600) } } })
            }
        }
        // the contents page's lines lead to their chapters
        pages[1].annotations = (1..3).map { c -> PDAnnotationLink().apply { rectangle = PDRectangle(72f, 736f - c * 22f, 450f, 16f); destination = PDPageXYZDestination().apply { page = pages[3 + (c - 1) * 3]; top = 780 } } }
        val outline = PDDocumentOutline(); d.documentCatalog.documentOutline = outline
        outline.addLast(PDOutlineItem().apply { this.title = "Preface"; destination = PDPageXYZDestination().apply { page = pages[2]; top = 760 } })
        for (c in 1..3) {
            val item = PDOutlineItem().apply { this.title = "$c. A chapter about the lamps, part $c"; destination = PDPageXYZDestination().apply { page = pages[3 + (c - 1) * 3]; top = 780 } }
            outline.addLast(item)
            item.addLast(PDOutlineItem().apply { this.title = "The second page of part $c"; destination = PDPageFitWidthDestination().apply { page = pages[4 + (c - 1) * 3]; top = 800 } })
        }
        d.documentCatalog.pageLabels = PDPageLabels(d).apply {
            setLabelItem(0, PDPageLabelRange().apply { style = PDPageLabelRange.STYLE_ROMAN_LOWER })
            setLabelItem(3, PDPageLabelRange().apply { style = PDPageLabelRange.STYLE_DECIMAL; start = 1 })
        }
        d.save(f)
    }

    /** Pictures of pages and no words: a scan, on cream paper with a little dust. */
    fun scan(f: File, pages: Int = 4) = PDDocument().use { d ->
        repeat(pages) { n ->
            val im = BufferedImage(800, 1200, BufferedImage.TYPE_INT_RGB).apply { createGraphics().run {
                color = Color(0xEE, 0xE6, 0xD2); fillRect(0, 0, 800, 1200); color = Color.DARK_GRAY
                for (y in 140..1040 step 40) fillRect(110, y, 580 - (y * (n + 3)) % 130, 12)
                fillRect(20 + n * 3, 30, 2, 2); dispose() } }
            val p = PDPage(PDRectangle(400f, 600f)); d.addPage(p); PDPageContentStream(d, p).use { it.drawImage(LosslessFactory.createFromImage(d, im), 0f, 0f, 400f, 600f) }
        }
        d.save(f)
    }

    /**
     * A page whose one picture is stored as JBIG2, as library scans are: 64 by 64 dots, the left half one tone and the
     * right half the other, written here by hand because nothing on this machine writes JBIG2. The stream is the two
     * segments a PDF holds (a page of 64 by 64, one generic region coded as a fax line is, "MMR"): the first line is
     * a run of none of the one tone and 32 of the other, every line after it "as the line above".
     */
    fun jbig2(f: File) = PDDocument().use { d ->
        val bits = StringBuilder("001" + "00110101" + "000001101010" + "1")      // line 1: horizontal, white 0, black 32; then to the line's end
        repeat(63) { bits.append("111") }                                             // each further line: three "same as above"
        bits.append("000000000001000000000001")                                       // the end of the fax block
        while (bits.length % 8 != 0) bits.append('0')
        val data = ByteArray(bits.length / 8) { k -> bits.substring(k * 8, k * 8 + 8).toInt(2).toByte() }
        val out = java.io.ByteArrayOutputStream(); val w = java.io.DataOutputStream(out)
        // segment 0: what the page is (type 48), 19 bytes
        w.writeInt(0); w.writeByte(48); w.writeByte(0); w.writeByte(1); w.writeInt(19)
        w.writeInt(64); w.writeInt(64); w.writeInt(0); w.writeInt(0); w.writeByte(0); w.writeShort(0)
        // segment 1: one generic region at once (type 38): where it lies (17 bytes), "MMR" (1 byte), the lines
        w.writeInt(1); w.writeByte(38); w.writeByte(0); w.writeByte(1); w.writeInt(18 + data.size)
        w.writeInt(64); w.writeInt(64); w.writeInt(0); w.writeInt(0); w.writeByte(0); w.writeByte(1); w.write(data)
        val im = org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject(d, java.io.ByteArrayInputStream(out.toByteArray()), org.apache.pdfbox.cos.COSName.JBIG2_DECODE, 64, 64, 1, org.apache.pdfbox.pdmodel.graphics.color.PDDeviceGray.INSTANCE)
        val p = PDPage(PDRectangle(300f, 300f)); d.addPage(p)
        PDPageContentStream(d, p).use { it.drawImage(im, 50f, 50f, 200f, 200f); it.say(serif, 10f, 50f, 270f, "A scan stored as JBIG2") }
        d.save(f)
    }

    /** A page whose one picture says it is stored as JPEG 2000 (its bytes are nothing: no reader for them is shipped). */
    fun jpx(f: File) = PDDocument().use { d ->
        val im = org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject(d, java.io.ByteArrayInputStream(ByteArray(64) { it.toByte() }), org.apache.pdfbox.cos.COSName.JPX_DECODE, 64, 64, 8, org.apache.pdfbox.pdmodel.graphics.color.PDDeviceRGB.INSTANCE)
        val p = PDPage(PDRectangle(300f, 300f)); d.addPage(p)
        PDPageContentStream(d, p).use { it.drawImage(im, 50f, 50f, 200f, 200f); it.say(serif, 10f, 50f, 270f, "A scan stored as JPEG 2000") }
        d.save(f)
    }

    /** A novel's page, small, one column, with wide margins. No title in the file: it has only its name. */
    fun book(f: File, pages: Int = 12) = PDDocument().use { d ->
        for (n in 1..pages) { val p = PDPage(PDRectangle(360f, 576f)); d.addPage(p); PDPageContentStream(d, p).use {
            it.column(serif, 10f, 62f, 500f, 236f, 14f, n * 23, 30); it.say(serif, 8f, 176f, 44f, "$n") } }
        d.save(f)
    }

    /** Slides: wide pages, a title and a few lines. */
    fun slides(f: File, pages: Int = 6) = PDDocument().use { d ->
        d.documentInformation.title = "Lamps, in six slides"
        for (n in 1..pages) { val p = PDPage(PDRectangle(960f, 540f)); d.addPage(p); PDPageContentStream(d, p).use {
            it.setNonStrokingColor(Color(0x12, 0x30, 0x55)); it.addRect(0f, 440f, 960f, 100f); it.fill(); it.setNonStrokingColor(Color.WHITE)
            it.say(sans, 34f, 60f, 475f, "Slide $n: what the keeper saw"); it.setNonStrokingColor(Color.BLACK)
            for (k in 1..4) it.say(sans, 22f, 90f, 400f - k * 60f, "Point $k of slide $n, in a few plain words") } }
        d.save(f)
    }

    /** A long book: [pages] pages of one column, an outline entry every 50. */
    fun long(f: File, pages: Int = 600) = PDDocument().use { d ->
        d.documentInformation.title = "The Long Watch"; d.documentInformation.author = "Ada Example"
        val outline = PDDocumentOutline(); d.documentCatalog.documentOutline = outline
        val font = serif
        for (n in 1..pages) {
            val p = PDPage(PDRectangle(420f, 630f)); d.addPage(p)
            PDPageContentStream(d, p).use { it.say(font, 8f, 60f, 596f, "The Long Watch"); it.column(font, 10f, 60f, 560f, 300f, 14f, n * 7, 34); it.say(font, 8f, 205f, 40f, "$n"); it.say(font, 10f, 60f, 70f, "watchword${n}x") }
            if ((n - 1) % 50 == 0) outline.addLast(PDOutlineItem().apply { title = "Watch ${(n - 1) / 50 + 1}"; destination = PDPageXYZDestination().apply { page = p; top = 600 } })
        }
        d.save(f)
    }

    /** Pages of several sizes, and one turned on its side by the file (its words set so that they read upright as shown). */
    fun mixed(f: File) = PDDocument().use { d ->
        d.documentInformation.title = "Odd sizes"
        fun page(box: PDRectangle, body: PDPageContentStream.(PDPage) -> Unit) { val p = PDPage(box); d.addPage(p); PDPageContentStream(d, p).use { it.body(p) } }
        page(PDRectangle.A4) { column(serif, 11f, 72f, 760f, 450f, 15f, 3, 20) }
        page(PDRectangle(300f, 300f)) { say(bold, 14f, 40f, 240f, "A small square page"); column(serif, 9f, 40f, 210f, 220f, 12f, 9, 8) }
        page(PDRectangle(900f, 400f)) { say(bold, 20f, 60f, 330f, "A wide page, as a folded plate is"); column(serif, 11f, 60f, 290f, 780f, 15f, 40, 10) }
        // shown turned a quarter to the right: 400 wide and 600 tall on the screen, its words upright there
        page(PDRectangle(600f, 400f)) { p ->
            p.rotation = 90
            for (k in 0..9) { beginText(); setFont(serif, 11f); setTextMatrix(Matrix.getRotateInstance(Math.toRadians(90.0), 60f + k * 16f, 40f)); showText("Line ${k + 1} of the page turned on its side reads upright"); endText() }
        }
        // a page whose shown part does not begin at the paper's corner
        page(PDRectangle.A4) { p -> p.cropBox = PDRectangle(50f, 60f, 400f, 600f); say(bold, 14f, 80f, 600f, "Only a part of this page is shown"); column(serif, 10f, 80f, 570f, 340f, 14f, 60, 12) }
        d.save(f)
    }

    /**
     * Two pages of a book with a table set smaller than the text, as scholarly books set them: its head row stands apart over it,
     * one row's first cell nearly touches the second, a cell goes on over two lines, and its source is set smaller still under it.
     * Then a page that is all table and notes, where the cells that go on are set in.
     */
    fun smallTable(f: File) = PDDocument().use { d ->
        d.documentInformation.title = "Lamps and Their Keepers"
        for (n in 1..3) { val p = PDPage(PDRectangle(420f, 595f)); d.addPage(p); PDPageContentStream(d, p).use {
            if (n == 1) { it.column(serif, 10f, 42f, 540f, 336f, 12f, 5, 38); return@use }
            if (n == 3) {
                // a page that is all table and its notes: first cells that go on set in, as a list's lines are
                it.say(italic, 9.5f, 42f, 540f, "Table 2 Lamps lit and kept at five made-up harbours.")
                val xs = floatArrayOf(134f, 187f, 240f, 290f, 330f)
                it.say(bold, 9f, 187f, 518f, "Northern")
                for ((k, h) in listOf("Old quay", "harbour", "Mole", "Bar", "Outer wall").withIndex()) it.say(bold, 9f, xs[k], 507f, h)
                var y = 489f
                fun group(name: String) { it.say(bold, 9f, 42f, y, name); y -= 11f }
                fun row(first: String, more: List<String>, vararg cells: String) { it.say(serif, 9f, 42f, y, first); for ((k, c) in cells.withIndex()) it.say(serif, 9f, xs[k], y, c); y -= 11f
                    for (m in more) { it.say(serif, 9f, 51f, y, m); y -= 11f } }
                group("Oil lamps"); row("Lamps lit", listOf("each night"), "14", "9", "3", "/", "None"); row("Lamps kept", listOf("in reserve", "(counted in March)"), "1.59", "1.48", "1.50", "/", "/")
                y -= 3f; group("Gas lamps"); row("Lamps lit", listOf("each night"), "2.23", "1.63", "1.30", "1.36", "1.15")
                y -= 10f; it.say(serif, 8f, 42f, y, "Notes: / = not counted."); y -= 10f
                for (note in listOf("Lamps were counted by the harbour board on the first night of each month, and the" to "figures are made up for this test.",
                    "Reserve lamps are those in the store by the old quay, with their glasses whole, so" to "that a broken one is not counted.")) {
                    it.say(serif, 8f, 42f, y, "\u2022 " + note.first); y -= 10f; it.say(serif, 8f, 50f, y, note.second); y -= 10f }
                return@use
            }
            it.say(italic, 9.5f, 42f, 540f, "Table 1 Lamps kept on the made-up coast, by who keeps them.")
            it.say(bold, 9f, 42f, 518f, "Kind of lamp"); it.say(bold, 9f, 186f, 518f, "Keepers")
            val long = "Harbour lamps of the older kind, in oil"; check(width(serif, 9f, long) in 134f..141f) { "the long cell is ${width(serif, 9f, long)} wide" }
            it.say(serif, 9f, 42f, 500f, long); it.say(serif, 9f, 186f, 500f, "Fishing families, the harbour board, the")
            it.say(serif, 9f, 186f, 489f, "pilots in winter")
            for ((k, r) in listOf("Leading lights" to "The pilots", "Buoy lamps" to "The harbour board", "Wall lamps" to "Fishing families", "Signal lamps" to "Nobody now").withIndex()) {
                it.say(serif, 9f, 42f, 478f - k * 11f, r.first); it.say(serif, 9f, 186f, 478f - k * 11f, r.second) }
            it.say(serif, 8f, 42f, 423f, "Source: counted for the test; no such coast exists.")
            it.column(serif, 10f, 42f, 398f, 336f, 12f, 40, 26)
        } }
        d.save(f)
    }

    /** Three pages of prose, the second written the other way a PDF may begin a new line (the operator '). */
    fun quoteLines(f: File) = PDDocument().use { d ->
        for (k in 0 until 3) {
            val p = PDPage(PDRectangle(400f, 600f)); d.addPage(p)
            p.resources = org.apache.pdfbox.pdmodel.PDResources().apply { put(org.apache.pdfbox.cos.COSName.getPDFName("F1"), serif) }
            val said = lines(serif, 11f, 300f, k * 90, 24).map { it.first }
            val text = if (k == 1) said.joinToString("\n") { "($it) '" } else said.joinToString("\n") { "($it) Tj T*" }
            p.setContents(org.apache.pdfbox.pdmodel.common.PDStream(d, "BT /F1 11 Tf 14 TL 50 540 Td\n$text\nET".byteInputStream(Charsets.ISO_8859_1)))
        }
        d.save(f)
    }

    @JvmStatic fun main(args: Array<String>) {
        val dir = File(args.firstOrNull() ?: "pdf-fixtures").apply { mkdirs() }
        typeset(File(dir, "On the Keeping of Lights.pdf")); scan(File(dir, "An old scan.pdf")); book(File(dir, "a_small_novel_final2.pdf")); slides(File(dir, "Slides.pdf"))
        long(File(dir, "The Long Watch.pdf")); mixed(File(dir, "Odd sizes.pdf")); smallTable(File(dir, "Lamps and Their Keepers.pdf"))
        println("written to $dir")
    }
}
