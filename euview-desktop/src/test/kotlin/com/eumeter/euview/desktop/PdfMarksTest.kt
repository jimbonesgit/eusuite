package com.eumeter.euview.desktop

import kotlinx.coroutines.runBlocking
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.encryption.AccessPermission
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files

/** Annotations written into real PDFs and looked at through the tool that draws them: they must be where they were put, whichever way the page lies. */
class PdfMarksTest {
    private val tmp: File = Files.createTempDirectory("euview-marks").toFile()
    private fun poppler() = assumeTrue("poppler-utils isn't installed on this machine", PopplerRun.has(PopplerCmd.INFO) && PopplerRun.has(PopplerCmd.RENDER) && PopplerRun.has(PopplerCmd.TEXT))
    private fun open(bytes: ByteArray, password: String? = null): PopplerDoc = PopplerDoc.open(PathSource(File.createTempFile("mark", ".pdf", tmp).apply { writeBytes(bytes) }), password, tmp)
    private fun write(d: PopplerDoc, c: PdfChanges) = PdfMarkWriter.proven(PdfMarkWriter.write(d.file, d.info, d.password, c), d.info, d.password, tmp)

    private class Page(val px: IntArray, val w: Int, val h: Int, val k: Float) {
        fun at(x: Float, y: Float): Int = px[(y * k).toInt().coerceIn(0, h - 1) * w + (x * k).toInt().coerceIn(0, w - 1)] and 0xFFFFFF
        /** How many pixels in [b] are nearly [rgb]. */
        fun count(b: PdfBox, rgb: Int): Int {
            var n = 0
            for (y in (b.y0 * k).toInt().coerceAtLeast(0) until (b.y1 * k).toInt().coerceAtMost(h)) for (x in (b.x0 * k).toInt().coerceAtLeast(0) until (b.x1 * k).toInt().coerceAtMost(w)) if (near(px[y * w + x], rgb)) n++
            return n
        }
        companion object { fun near(a: Int, b: Int) = listOf(16, 8, 0).all { kotlin.math.abs((a shr it and 255) - (b shr it and 255)) < 24 } }
    }
    private fun drawn(d: PopplerDoc, i: Int): Page = runBlocking {
        val b = d.page(i, (d.info.size(i).w * 2).toInt()); val px = IntArray(b.width * b.height); b.readPixels(px); Page(px, b.width, b.height, b.width / d.info.size(i).w)
    }

    private val png: ByteArray by lazy {
        val img = java.awt.image.BufferedImage(40, 20, java.awt.image.BufferedImage.TYPE_INT_RGB)
        for (x in 0 until 40) for (y in 0 until 20) img.setRGB(x, y, if (x < 20) 0x00AA00 else 0x0000FF)
        ByteArrayOutputStream().also { javax.imageio.ImageIO.write(img, "png", it) }.toByteArray()
    }

    @Test fun marksLieWhereTheyWerePutOnPagesTurnedAndCropped() = runBlocking {
        poppler()
        for (turn in listOf(0, 90, 180, 270)) {
            val before = tinyPdf("Amber words here", box = "/MediaBox [0 0 700 900] /CropBox [50 60 650 860] /Rotate $turn")
            val d = open(before)
            val page = d.info.size(0)
            assertEquals(if (turn % 180 == 0) 600f else 800f, page.w, 0.5f)
            val word = d.words(0).first { it.text == "words" }
            val mid = PdfSpot((word.x0 + word.x1) / 2, (word.y0 + word.y1) / 2)
            val marks = listOf(
                PdfMark.Highlight("h", 0, PdfPick.lines(d.words(0), mid, mid), 0xFFFF98),
                PdfMark.Ink("i", 0, listOf(PdfSpot(300f, 400f), PdfSpot(400f, 400f)), 0xD7301F, 7f),
                PdfMark.Text("t", 0, PdfSpot(300f, 450f), "Hxx\n日本", 0x1E5FD0, 40f),
                PdfMark.Picture("p", 0, PdfBox(300f, 300f, 380f, 340f), png),
            )
            val after = write(d, PdfChanges(marks))
            assertTrue("turned $turn: the file as it was, then the annotations", after.copyOf(before.size).contentEquals(before))
            val e = open(after); val p = drawn(e, 0)
            assertEquals("turned $turn: the words are still there", listOf("Amber", "words", "here"), e.words(0).map { it.text }.filter { it in setOf("Amber", "words", "here") })
            assertTrue("turned $turn: highlighted", p.count(PdfBox(word.x0, word.y0, word.x1, word.y1), 0xFFFF98) > 100)
            assertEquals("turned $turn: and no other word", 0, d.words(0).first { it.text == "here" }.let { p.count(PdfBox(it.x0, it.y0, it.x1, it.y1), 0xFFFF98) })
            assertTrue("turned $turn: the stroke", Page.near(p.at(350f, 400f), 0xD7301F) && Page.near(p.at(350f, 402f), 0xD7301F) && Page.near(p.at(350f, 408f), 0xFFFFFF))
            // upright as read: green on the left, blue on the right
            assertTrue("turned $turn: the picture", Page.near(p.at(310f, 320f), 0x00AA00) && Page.near(p.at(370f, 320f), 0x0000FF) && Page.near(p.at(310f, 345f), 0xFFFFFF))
            // the H's two posts and its bar; the second line in Japanese under it
            val t = marks[2].box
            val ink = p.count(t, 0x1E5FD0)
            assertTrue("turned $turn: the words written, $ink", ink > 800)
            assertEquals("turned $turn: nowhere else", ink, p.count(PdfBox(0f, 345f, page.w, page.h), 0x1E5FD0))
            assertTrue("turned $turn: the second line", p.count(PdfBox(t.x0, t.y0 + 52, t.x1, t.y1 + 4), 0x1E5FD0) > 300)
            assertTrue("turned $turn: the first stands first", p.count(PdfBox(t.x0, t.y0, t.x0 + 12, t.y0 + 45), 0x1E5FD0) > 100)
            // what the file holds is read back where it lies, and taken off alone
            val held = PdfMarkWriter.held(e.file, e.info, null)
            assertEquals(listOf("Highlight", "Ink", "FreeText", "Stamp"), held.map { it.kind })
            held.zip(marks).forEach { (h, m) -> assertEquals("turned $turn ${h.kind}", m.box.x0, h.box.x0, 0.2f); assertEquals(m.box.y0, h.box.y0, 0.2f); assertEquals(m.box.x1, h.box.x1, 0.2f); assertEquals(m.box.y1, h.box.y1, 0.2f) }
            val less = open(write(e, PdfChanges(removed = listOf(held[1]))))
            assertEquals(listOf("Highlight", "FreeText", "Stamp"), PdfMarkWriter.held(less.file, less.info, null).map { it.kind })
            assertTrue(Page.near(drawn(less, 0).at(350f, 400f), 0xFFFFFF))
        }
    }

    @Test fun aLockedPdfStaysLockedAndAPackedOneIsWrittenToo() = runBlocking {
        poppler()
        fun remade(how: (org.apache.pdfbox.pdmodel.PDDocument) -> Unit): ByteArray = Loader.loadPDF(tinyPdf("One", "Two")).use { doc -> how(doc); ByteArrayOutputStream().also { doc.save(it) }.toByteArray() }      // (its objects packed in streams, as most PDFs made today)
        val mark = PdfChanges(listOf(PdfMark.Highlight("h", 1, listOf(PdfBox(100f, 100f, 200f, 130f)), 0x80EBFF), PdfMark.Text("t", 1, PdfSpot(100f, 200f), "note", 0, 20f)))
        val packed = open(write(open(remade {}), mark))
        assertTrue(Page.near(drawn(packed, 1).at(150f, 115f), 0x80EBFF))
        val locked = remade { it.protect(StandardProtectionPolicy("owner", "open", AccessPermission()).apply { encryptionKeyLength = 256 }) }
        val d = open(write(open(locked, "open"), mark), "open")
        assertTrue(Page.near(drawn(d, 1).at(150f, 115f), 0x80EBFF))
        assertTrue(drawn(d, 1).count(PdfBox(100f, 200f, 160f, 230f), 0) > 100)
        assertTrue(runCatching { PopplerDoc.open(PathSource(d.file), null, tmp) }.exceptionOrNull() is PdfProblem.Locked)
        assertEquals(2, PdfMarkWriter.held(d.file, d.info, "open").size)
        // once more on top of itself
        assertEquals(4, open(write(d, mark), "open").let { PdfMarkWriter.held(it.file, it.info, "open").size })
    }

    @Test fun aDragTakesWholeWordsInReadingOrderAndARectangleWhereThereAreNone() {
        fun w(t: String, x: Float, y: Float) = PdfFind.Word(t, x, y, x + 40, y + 10)
        val words = listOf(w("a", 10f, 10f), w("b", 55f, 10f), w("c", 100f, 10f), w("d", 10f, 25f), w("e", 55f, 25f))
        val two = PdfPick.lines(words, PdfSpot(60f, 15f), PdfSpot(20f, 30f))
        assertEquals(listOf(PdfBox(55f, 10f, 140f, 20f), PdfBox(10f, 25f, 50f, 35f)), two)
        assertEquals(two, PdfPick.lines(words, PdfSpot(20f, 30f), PdfSpot(60f, 15f)))                     // backwards is the same
        assertEquals(listOf(PdfBox(10f, 100f, 60f, 140f)), PdfPick.lines(words, PdfSpot(60f, 140f), PdfSpot(10f, 100f)))
        assertTrue(PdfPick.lines(words, PdfSpot(60f, 140f), PdfSpot(60f, 140f)).isEmpty())
    }

    @Test fun whatIsParkedComesBackAndOnlyToTheSameFile() {
        val c = PdfChanges(listOf(
            PdfMark.Highlight("h", 0, listOf(PdfBox(1f, 2f, 3f, 4f), PdfBox(5f, 6f, 7.5f, 8f)), 0xFF4F5F), PdfMark.Ink("i", 1, listOf(PdfSpot(1.25f, 2f), PdfSpot(3f, 4f)), 0, 1.5f),
            PdfMark.Text("t", 2, PdfSpot(9f, 8f), "two\n\"lines\"", 0xD4860A, 18f), PdfMark.Picture("p", 0, PdfBox(1f, 1f, 2f, 2f), png)), listOf(PdfHeld(3, "Ink", PdfBox(0f, 0f, 1f, 1f), listOf(0f, 1f, 2f, 3f))))
        val b = PdfMarksJson.write(c, 1234)
        assertEquals(c, PdfMarksJson.read(b, 1234))
        assertNull(PdfMarksJson.read(b, 1235)); assertNull(PdfMarksJson.read("{".toByteArray(), 1234))
        assertTrue((PdfMarksJson.read(b, 1234)!!.marks[3] as PdfMark.Picture).bytes.contentEquals(png))
        assertNull(PdfWords.undrawable("Grüße, ça va — 日本")); assertNotNull(PdfWords.undrawable("􏿽"))
    }
}
