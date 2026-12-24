package com.eumeter.eubooks.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The words under a PDF's page (PdfText.kt): a made-up page of letters where they stand, as a PDF library gives
 * them. Two columns under a heading that runs over both, a running head, a page number, a note's raised number, a
 * word cut at a line's end.
 */
class PdfTextTest {
    private val glyphs = ArrayList<Glyph>()

    /** A line of letters 5 points wide at size 10, from [x], standing on [y]. Spaces are gaps, as in most PDFs. */
    private fun line(x: Float, y: Float, s: String, size: Float = 10f) {
        var at = x
        for (c in s) { if (c != ' ') glyphs += Glyph(c.toString(), at, y, size * 0.5f, size, space = size * 0.25f); at += size * 0.5f }
    }

    private fun page(): PageText {
        glyphs.clear()
        line(60f, 40f, "A RUNNING HEAD", 8f)
        line(520f, 40f, "17", 8f)
        line(150f, 90f, "The Heading Over Both Columns", 16f)
        // left column: x 60..280; right column: x 320..540; lines 14 points apart
        val left = listOf("The harbour was quiet in the hour before", "the boats came in and the nets were hung", "along the wall to dry while gulls exam-", "ined them one by one as buyers do.")
        val right = listOf("Marta counted the lamps as she had done", "when she was a child and found only four", "where nine had been and one of those was", "lit from habit alone.")
        for ((i, s) in left.withIndex()) line(60f, 140f + 14 * i, s)
        for ((i, s) in right.withIndex()) line(320f, 140f + 14 * i, s)
        // a note's number, raised and small, after the left column's last word
        glyphs += Glyph("3", 60f + "ined them one by one as buyers do.".length * 5f + 0.5f, 140f + 14 * 3 - 4f, 3f, 6f)
        return PageText.of(PdfPage(600f, 800f, glyphs.toList()))
    }

    @Test fun readInTheOrderAPersonReads() {
        val t = page().text
        val head = t.indexOf("A RUNNING HEAD"); val title = t.indexOf("The Heading Over Both Columns")
        val l = t.indexOf("The harbour was quiet"); val r = t.indexOf("Marta counted the lamps")
        assertTrue("all of it is there: $t", head >= 0 && title > head && l > title && r > l)
        // the left column whole before the right one begins: no line of one between two of the other
        assertTrue(t, t.indexOf("as buyers do.") in l until r)
        assertTrue("a paragraph's lines are joined by a space: $t", "in the hour before the boats came in" in t)
    }

    @Test fun aWordCutAtALinesEndIsOneWordAgain() {
        val p = page()
        assertTrue(p.text, "gulls examined them" in p.text)
        assertFalse(p.text, "exam-" in p.text)
        // and it is found whole, with its boxes on both lines
        val hit = p.find("examined").single()
        assertEquals("examined", p.text.substring(hit.first, hit.last + 1))
        val boxes = p.rects(hit.first, hit.last + 1)
        assertEquals("one box on each of its two lines: $boxes", 2, boxes.size)
        assertTrue("the first box ends with the hyphen it was cut by", boxes[0].right > 60f + "along the wall to dry while gulls exam".length * 5f)
        assertEquals(60f, boxes[1].x, 0.01f)
    }

    @Test fun aPointHasAPlaceAndAPlaceHasABox() {
        val p = page()
        // on the "h" of "harbour" in the left column's first line
        val i = p.indexAt(60f + 4 * 5f + 2f, 136f)
        assertNotNull(i); assertEquals('h', p.text[i!!])
        assertEquals("harbour", p.wordAt(i)!!.let { p.text.substring(it.first, it.last + 1) })
        // in the gutter between the columns there is no letter; with nearest there is the closest one
        assertNull(p.indexAt(300f, 136f))
        assertNotNull(p.indexAt(300f, 136f, nearest = true))
        // off the words altogether
        assertNull(p.indexAt(300f, 600f))
        val b = p.rects(i, i + 7).single()
        assertEquals(80f, b.x, 0.01f); assertEquals(35f, b.w, 0.01f)
        assertTrue("the box stands round the line: $b", b.y < 136f && b.bottom > 140f)
    }

    @Test fun aSelectionFromOnePointToAnotherIsItsWordsAndItsBoxes() {
        val p = page()
        // from "quiet" on the first line to "nets" on the second, as a drag does
        val a = p.indexAt(60f + "The harbour was ".length * 5f + 1f, 138f)!!
        val z = p.indexAt(60f + "the boats came in and the nets".length * 5f - 2f, 152f, nearest = true)!!
        val words = p.text.substring(a, z + 1)
        assertEquals("quiet in the hour before the boats came in and the nets", words)
        val boxes = p.rects(a, z + 1)
        assertEquals(2, boxes.size)
        assertTrue("only the left column is marked", boxes.all { it.right <= 285f })
        // the same words are found again where the row says, and by their words when it does not
        val anchor = Anchor.of(PdfPlace.chapter(4), p.text, a, z + 1)
        assertEquals(a..z, p.locate(anchor.exact, anchor.start))
        assertEquals(a..z, p.locate(anchor.exact, 3))
        assertEquals("another reading of the PDF: capitals and spaces apart", a..z, p.locate("Quiet  in the hour before the boats came in and the NETS"))
        assertNull(p.locate("words that are not on this page at all"))
        assertTrue(PdfPlace.isPage(anchor.chapter)); assertEquals(4, PdfPlace.page(anchor.chapter))
    }

    @Test fun findMarksEveryPlace() {
        val p = page()
        val hits = p.find("THE")
        assertTrue("capitals are no difference: ${hits.size}", hits.size >= 5)
        for (h in hits) assertEquals("the", p.text.substring(h.first, h.last + 1).lowercase())
        assertTrue(hits.all { p.rects(it.first, it.last + 1).isNotEmpty() })
        assertTrue(p.find("zebra").isEmpty())
    }

    @Test fun aNotesNumberStaysWithItsLine() {
        val p = page()
        assertTrue("the raised 3 follows the word it stands by: ${p.text}", "as buyers do.3" in p.text.replace(" 3", "3"))
    }

    @Test fun theColumnUnderAPoint() {
        val p = page()
        val b = p.blockAt(100f, 150f)!!
        assertTrue("the left column, not the page: $b", b.x >= 59f && b.right <= 285f)
        val r = p.blockAt(400f, 150f)!!
        assertTrue("the right column: $r", r.x >= 319f)
    }

    @Test fun aScanHasNoWords() {
        val p = PageText.of(PdfPage(400f, 600f, emptyList()))
        assertTrue(p.empty); assertNull(p.indexAt(10f, 10f, nearest = true)); assertTrue(p.find("anything").isEmpty()); assertTrue(p.rects(0, 10).isEmpty())
        assertTrue("letters that stand another way than the page is shown are not laid over it", PageText.of(PdfPage(400f, 600f, listOf(Glyph("a", 10f, 10f, 5f, 10f)), turned = true)).empty)
    }

    @Test fun theWhiteRoundAPage() {
        val w = 200; val h = 300
        val px = IntArray(w * h) { 0xFFFFFFFF.toInt() }
        for (y in 40 until 250) for (x in 30 until 170) if ((x + y) % 3 == 0) px[y * w + x] = 0xFF000000.toInt()
        px[5 * w + 5] = 0xFF000000.toInt()     // a speck of dust in the margin is not the content's edge
        val b = PdfMargins.of(px, w, h)
        assertEquals(30f / w - 0.015f, b.x, 0.012f); assertEquals(40f / h - 0.015f, b.y, 0.012f)
        assertEquals(170f / w + 0.015f, b.right, 0.012f); assertEquals(250f / h + 0.015f, b.bottom, 0.012f)
        // a page filled to its edges, and an empty one, stay whole
        assertEquals(PdfBox(0f, 0f, 1f, 1f), PdfMargins.of(IntArray(w * h) { if (it % 2 == 0) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }, w, h))
        assertEquals(PdfBox(0f, 0f, 1f, 1f), PdfMargins.of(IntArray(w * h) { 0xFFFFFFFF.toInt() }, w, h))
        // a scan's paper is not white: its corners say what paper is
        val cream = IntArray(w * h) { 0xFFEEE6D2.toInt() }
        for (y in 60 until 200) for (x in 50 until 150) cream[y * w + x] = 0xFF333333.toInt()
        val c = PdfMargins.of(cream, w, h)
        assertTrue("$c", c.x > 0.2f && c.right < 0.8f && c.y > 0.15f && c.bottom < 0.7f)
        // a whole book: what holds every page's content
        val all = PdfMargins.together(listOf(PdfBox(0.1f, 0.1f, 0.7f, 0.8f), PdfBox(0.2f, 0.05f, 0.7f, 0.8f)))
        assertEquals(0.1f, all.x, 1e-6f); assertEquals(0.05f, all.y, 1e-6f); assertEquals(0.9f, all.right, 1e-6f); assertEquals(0.9f, all.bottom, 1e-6f)
    }

    @Test fun aPlaceByThePage() {
        assertEquals(0, PdfPlace.percent(0, 600)); assertEquals(100, PdfPlace.percent(599, 600)); assertEquals(50, PdfPlace.percent(300, 601)); assertEquals(100, PdfPlace.percent(0, 1))
        assertFalse(PdfPlace.isPage(12)); assertTrue(PdfPlace.isPage(PdfPlace.chapter(0)))
    }
}
