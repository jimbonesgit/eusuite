package com.eumeter.eubooks.desktop

import java.util.concurrent.TimeUnit
import androidx.compose.ui.graphics.ImageBitmap
import com.eumeter.eubooks.PagePainter
import com.eumeter.eubooks.core.PageText
import com.eumeter.eubooks.core.PdfBox
import com.eumeter.eubooks.core.PdfMargins
import com.eumeter.eubooks.core.PdfSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.math.roundToInt

/**
 * A PDF's pages as the computer reads and draws them (PdfDesk.kt), on made-up PDFs set as real ones are
 * (PdfFixtures): the words lie where the ink is, turned and cut pages included; the PDF's own page numbers, its
 * contents and its links are read; a part of a page is drawn as that part and no more.
 */
class PdfPagesTest {
    private fun inTemp(body: (File) -> Unit) { val dir = Files.createTempDirectory("eubooks-pdf").toFile(); try { body(dir) } finally { dir.deleteRecursively() } }

    private class Ink(im: ImageBitmap, private val per: Float) {
        val w = im.width; val h = im.height
        private val px = IntArray(w * h).also { im.readPixels(it, 0, 0, w, h) }
        /** The share of dark pixels in a box given in points. */
        fun dark(x: Float, y: Float, bw: Float, bh: Float): Float {
            val x0 = (x * per).roundToInt().coerceIn(0, w - 1); val x1 = ((x + bw) * per).roundToInt().coerceIn(x0 + 1, w)
            val y0 = (y * per).roundToInt().coerceIn(0, h - 1); val y1 = ((y + bh) * per).roundToInt().coerceIn(y0 + 1, h)
            var n = 0
            for (yy in y0 until y1) for (xx in x0 until x1) { val p = px[yy * w + xx]; if (((p shr 16) and 0xFF) + ((p shr 8) and 0xFF) + (p and 0xFF) < 384) n++ }
            return n.toFloat() / ((x1 - x0) * (y1 - y0))
        }
    }

    /** Every word of some length on the page: ink in its box, none in the gap before it, none in the strip over its line. */
    private fun wordsOnInk(src: PdfSource, i: Int, least: Int) {
        val (w, h) = src.size(i); val per = 3f
        val t = PageText.of(src.page(i))
        assertTrue("page ${i + 1} has words", t.text.length > 40)
        assertEquals("the words' page is the page shown", w, t.width, 0.5f); assertEquals(h, t.height, 0.5f)
        val ink = Ink((src as PagePainter).paint(i, 0f, 0f, w, h, (w * per).roundToInt(), (h * per).roundToInt())!!, per)
        var checked = 0
        for (m in Regex("""(?<= )[A-Za-z]{5,}""").findAll(t.text)) {
            val b = t.rects(m.range.first, m.range.last + 1).singleOrNull() ?: continue
            assertTrue("page ${i + 1}: “${m.value}” has ink in its box $b", ink.dark(b.x, b.y, b.w, b.h) > 0.03f)
            val why = { val f = m.range.first; "after “${t.text.substring(maxOf(0, f - 14), f)}” ${t.rects(maxOf(0, f - 6), f - 1)} strips ${(-6..6).map { k -> (ink.dark(b.x + k * 0.5f, b.y, 0.5f, b.h) * 100).roundToInt() }}" }
            assertTrue("page ${i + 1}: nothing in the gap before “${m.value}” $b ${why()}", ink.dark(b.x - 1.4f, b.y + b.h * 0.3f, 1.0f, b.h * 0.4f) < 0.02f)
            assertTrue("page ${i + 1}: nothing just over the line of “${m.value}” $b", ink.dark(b.x, b.y - 1.6f, b.w, 1.2f) < 0.02f)
            checked++
        }
        assertTrue("page ${i + 1}: $checked words looked at", checked >= least)
    }

    @Test fun theWordsLieWhereTheInkIs() = inTemp { dir ->
        val f = File(dir, "lights.pdf"); PdfFixtures.typeset(f)
        DeskPdf.open(f).use { src -> for (i in listOf(2, 3, 5, 7)) wordsOnInk(src, i, 60) }
        val m = File(dir, "mixed.pdf"); PdfFixtures.mixed(m)
        DeskPdf.open(m).use { src ->
            assertEquals(listOf(595f to 842f, 300f to 300f, 900f to 400f, 400f to 600f, 400f to 600f), (0 until 5).map { src.size(it).let { (w, h) -> w.roundToInt().toFloat() to h.roundToInt().toFloat() } })
            wordsOnInk(src, 1, 10); wordsOnInk(src, 2, 30)
            wordsOnInk(src, 3, 20)     // turned on its side by the file
            wordsOnInk(src, 4, 20)     // only a part of the paper shown
        }
    }

    /** The second walk's log: "Parameter must be 1-based, but is 0" from the library at every PDF opened. */
    @Test fun thePdfLibraryIsAskedForAPageAsItExpects() = inTemp { dir ->
        val said = java.util.Collections.synchronizedList(ArrayList<String>())
        val ear = object : java.util.logging.Handler() { override fun publish(r: java.util.logging.LogRecord) { said += "${r.level} ${r.loggerName}: ${r.message}" }; override fun flush() {}; override fun close() {} }
        val root = java.util.logging.Logger.getLogger("org.apache.pdfbox"); root.addHandler(ear)
        try {
            val f = File(dir, "typeset.pdf"); PdfFixtures.typeset(f)
            val src = DeskPdf.open(f)
            try { for (i in 0 until src.pageCount) assertTrue("page ${i + 1} is read", PageText.of(src.page(i)).text.isNotBlank()) } finally { src.close() }
        } finally { root.removeHandler(ear) }
        // what it says of the fonts of the computer it runs on is not about how we ask (an emoji font it cannot read, here)
        val ours = said.filter { (it.startsWith("WARNING") || it.startsWith("SEVERE")) && "FileSystemFontProvider" !in it }
        assertTrue("the library warned: $ours", ours.isEmpty())
    }

    @Test fun twoColumnsAreReadOneAfterTheOther() = inTemp { dir ->
        val f = File(dir, "lights.pdf"); PdfFixtures.typeset(f)
        DeskPdf.open(f).use { src ->
            val t = PageText.of(src.page(5))
            // the page's left column ends before its right one begins: a selection down the left column holds none of the right
            val left = t.indexAt(100f, 842f - 700f, nearest = true)!!; val leftEnd = t.indexAt(250f, 842f - 300f, nearest = true)!!
            val boxes = t.rects(minOf(left, leftEnd), maxOf(left, leftEnd) + 1)
            assertTrue("a run of lines: ${boxes.size}", boxes.size > 20)
            assertTrue("all of them in the left column", boxes.all { it.right < 300f })
            // a word cut at a line's end is whole in the text, and found
            assertTrue(t.text, Regex("[a-z]-\\s").find(t.text) == null)
            assertTrue(t.find("lighthouse keeper").isNotEmpty() || PageText.of(src.page(6)).find("lighthouse keeper").isNotEmpty())
            // the running head and the page's number are words of the page too, where they stand, and not mixed into the columns
            assertTrue(t.text.startsWith("On the Keeping of Lights") || t.text.startsWith("Ada Example"))
            // the column under a point, to look at closely
            val col = t.blockAt(150f, 842f - 500f)!!
            assertTrue("$col", col.x > 70f && col.right < 292f && col.h > 300f)
        }
    }

    @Test fun pageNumbersContentsAndLinks() = inTemp { dir ->
        val f = File(dir, "lights.pdf"); PdfFixtures.typeset(f)
        DeskPdf.open(f).use { src ->
            assertEquals(listOf("i", "ii", "iii") + (1..9).map { "$it" }, src.labels)
            assertEquals(listOf("Preface" to 2, "1. A chapter about the lamps, part 1" to 3, "The second page of part 1" to 4, "2. A chapter about the lamps, part 2" to 6), src.outline.take(4).map { it.title to it.page })
            assertEquals(listOf(0, 0, 1, 0), src.outline.take(4).map { it.depth })
            assertEquals("from the page's top", 842f - 780f, src.outline[1].y!!, 0.5f)
            val links = src.links(3)
            val out = links.single { it.uri != null }
            assertEquals("https://example.org/lamps", out.uri); assertEquals(300f, out.x, 0.5f); assertEquals(842f - 122f, out.y, 0.5f); assertEquals(120f, out.w, 0.5f); assertEquals(12f, out.h, 0.5f)
            val inside = links.single { it.uri == null }
            assertEquals(0, inside.page); assertEquals(842f - 600f, inside.top!!, 0.5f)
            assertEquals(listOf(3, 6, 9), src.links(1).map { it.page })
            assertTrue(src.links(7).isEmpty())
        }
        val b = File(dir, "novel.pdf"); PdfFixtures.book(b)
        DeskPdf.open(b).use { src -> assertNull("a PDF that numbers its pages 1, 2, 3 has no labels of its own", src.labels); assertTrue(src.outline.isEmpty()); assertEquals("", src.title) }
    }

    @Test fun aScanStoredAsJbig2IsDrawnAndJpeg2000IsSaid() = inTemp { dir ->
        val j = File(dir, "jbig2.pdf"); PdfFixtures.jbig2(j)
        DeskPdf.open(j).use { src ->
            assertNull("JBIG2 is read by the library beside PDFBox", src.undrawn(0))
            val ink = Ink((src as PagePainter).paint(0, 0f, 0f, 300f, 300f, 300, 300)!!, 1f)
            // the picture lies 50 to 250 across and down: one half dark, the other light, whichever way round
            val left = ink.dark(60f, 60f, 80f, 180f); val right = ink.dark(160f, 60f, 80f, 180f)
            assertTrue("the JBIG2 picture is drawn: left $left, right $right", kotlin.math.abs(left - right) > 0.9f)
            assertTrue("and the paper round it is white", ink.dark(5f, 100f, 30f, 100f) < 0.01f)
        }
        val x = File(dir, "jpx.pdf"); PdfFixtures.jpx(x)
        DeskPdf.open(x).use { src ->
            assertEquals("a picture stored as JPEG 2000", src.undrawn(0))
            assertNotNull("the rest of the page is still drawn", (src as PagePainter).paint(0, 0f, 0f, 300f, 300f, 300, 300))
            assertTrue("with its words", PageText.of(src.page(0)).text.contains("JPEG 2000"))
        }
    }

    @Test fun aPartIsDrawnAsThatPart() = inTemp { dir ->
        val f = File(dir, "lights.pdf"); PdfFixtures.typeset(f)
        DeskPdf.open(f).use { src ->
            val p = src as PagePainter
            val whole = Ink(p.paint(4, 0f, 0f, 595f, 842f, 1190, 1684)!!, 2f)
            // the figure's red bars, looked at closely: 8 pixels a point, only that part held
            val part = p.paint(4, 72f, 842f - 420f, 215f, 150f, 1720, 1200)!!
            assertEquals(1720, part.width); assertEquals(1200, part.height)
            val close = Ink(part, 8f)
            // the same ink in the same places: each fifth of the part, at both sizes
            for (k in 0 until 5) for (j in 0 until 3) {
                val a = whole.dark(72f + k * 43f, 842f - 420f + j * 50f, 43f, 50f); val b = close.dark(k * 43f, j * 50f, 43f, 50f)
                assertEquals("part $k,$j", a, b, 0.03f)
            }
            // a scan is drawn too, though it has no words
            val s = File(dir, "scan.pdf"); PdfFixtures.scan(s)
            DeskPdf.open(s).use { scan ->
                assertTrue(PageText.of(scan.page(0)).empty)
                val im = (scan as PagePainter).paint(0, 0f, 0f, 400f, 600f, 200, 300)!!
                val px = IntArray(200 * 300); im.readPixels(px, 0, 0, 200, 300)
                val box = PdfMargins.of(px, 200, 300)
                assertTrue("the white round a scan's lines is found, its dust not taken for them: $box", box.x in 0.08f..0.14f && box.y in 0.07f..0.12f && box.right in 0.84f..0.90f && box.bottom in 0.86f..0.92f)
            }
        }
    }
}
