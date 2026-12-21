package com.eumeter.eureferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** A page's words as they are selected, found and quoted, and the file the marks are kept in. Made-up pages only. */
class MarksTest {
    @get:Rule val tmp = TemporaryFolder()

    /** Lines of a page set in a 10-point letter 5 wide, each letter one [Letter], spaces left out as most PDFs leave them. */
    private fun page(vararg lines: Triple<Float, Float, String>): PageText {
        val l = ArrayList<Letter>()
        for ((x, y, s) in lines) { var at = x; for (c in s) { if (c != ' ') l += Letter(c.toString(), at, y, 5f, 10f); at += 5f } }
        return PageText(595f, 842f, l)
    }
    private val two = page(Triple(50f, 100f, "Tidal memory in estu-"), Triple(50f, 112f, "arine sediments keeps"), Triple(50f, 124f, "what the river forgot."),
        // a second column, written after the first as a PDF writes it
        Triple(320f, 100f, "Salt is patient."), Triple(320f, 112f, "Mud is not."))

    @Test fun `the page reads as a person reads it, a word cut at a line's end whole again`() {
        assertEquals("Tidal memory in estuarine sediments keeps what the river forgot. Salt is patient. Mud is not.", two.text)
        assertEquals(5, two.lines)
    }

    @Test fun `dragging from one word to another takes what stands between, line by line`() {
        val a = two.at(52f, 97f); val b = two.at(50f + 5 * 4 + 2, 109f)
        assertEquals("T", two.letters[a].text); assertEquals("Tidal memory in estuarine", two.words(a, b))
        val boxes = two.boxes(a, b); assertEquals(2, boxes.size)
        assertEquals(50f, boxes[0][0], 0.01f); assertEquals(105f, boxes[0][2], 0.01f); assertTrue(boxes[0][1] < 100f && boxes[0][1] + boxes[0][3] > 100f)
        assertEquals("the other way round is the same", two.words(a, b), two.words(b, a))
        // the second column is its own run of lines, not the end of the first column's
        val c = two.at(322f, 98f); val d = two.at(320f + 5 * 15 + 2, 98f); assertEquals("Salt is patient.", two.words(c, d)); assertEquals(1, two.boxes(c, d).size)
        // a press in the margin is on no letter; a press on a word takes the whole word
        assertFalse(two.on(10f, 400f)); assertTrue(two.on(60f, 98f))
        val (s, e) = two.word(two.at(85f, 98f)); assertEquals("memory", two.words(s, e))
    }

    @Test fun `words are found whatever their capitals, also across a line's end`() {
        assertEquals(listOf("…eeps what the river forgot. S…"), two.find("THE RIVER").map { two.around(it, 10) })
        val h = two.find("estuarine sediments").single(); assertEquals(2, two.boxes(h.first, h.second).size)
        assertEquals(2, two.find("is").size.coerceAtMost(2)); assertTrue(two.find("heron").isEmpty()); assertTrue(two.find("  ").isEmpty())
    }

    @Test fun `marks are kept in a plain file beside the library, and read again`() {
        val f = MarkFile(tmp.root) { file, t -> file.writeText(t) }
        val h = Mark("m-1", "highlight", 3, listOf(listOf(50f, 92f, 105f, 10.6f)), "Tidal memory", "the claim", "#4F82B8", "2026-12-21T10:00:00Z", "2026-12-21T10:00:00Z", "48")
        f.keep("w1", "/p/a.pdf", h); f.keep("w1", "/p/a.pdf", Mark("m-2", "area", 1, listOf(listOf(10f, 10f, 100f, 80f)))); f.keep("w1", "/p/a.pdf", h.copy(comment = "the main claim"))
        val again = MarkFile(tmp.root) { file, t -> file.writeText(t) }
        assertEquals(listOf("m-2", "m-1"), again.of("w1", "/p/a.pdf").map { it.id }); assertEquals(h.copy(comment = "the main claim"), again.of("w1", "/p/a.pdf")[1])
        val text = File(tmp.root, "annotations.json").readText(); assertTrue(text, "\"text\":\"Tidal memory\"" in text.replace(": ", ":"))
        again.remove("w1", "/p/a.pdf", "m-2"); again.remove("w1", "/p/a.pdf", "m-1"); assertTrue(MarkFile(tmp.root) { _, _ -> }.works.isEmpty())
        // a file that cannot be read is said, and never written over
        File(tmp.root, "annotations.json").writeText("{ not json"); val bad = MarkFile(tmp.root) { _, _ -> throw AssertionError("written") }
        assertNotNull(bad.damaged); bad.keep("w", "f", h); assertEquals("{ not json", File(tmp.root, "annotations.json").readText())
    }

    @Test fun `the marks of a file as a note, and the number printed on a page`() {
        val l = listOf(Mark("a", "highlight", 0, emptyList(), "Tidal memory", "the claim", label = "45"), Mark("b", "note", 1, emptyList(), "", "check the dates"), Mark("c", "area", 2, emptyList()), Mark("d", "highlight", 2, emptyList(), "what the river forgot"))
        assertEquals("“Tidal memory” (p. 45)\nthe claim\n\ncheck the dates (p. 2)\n\n“what the river forgot” (p. 3)", MarkFile.asNote(l) { it.label.ifEmpty { "${it.page + 1}" } })
        assertEquals("47", PageLabel.of("45–67", 2, 23)); assertEquals("46", PageLabel.of("45-67", 2, 24)); assertEquals("", PageLabel.of("45-67", 0, 24))
        assertEquals("3", PageLabel.of("45–67", 2, 10)); assertEquals("3", PageLabel.of("", 2, 10)); assertEquals("322", PageLabel.of("321-40", 1, 20)); assertEquals("3", PageLabel.of("e1234", 2, 10))
    }
}
