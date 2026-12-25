package com.eumeter.eubooks.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A TABLE READ FROM A BOOK: its words stay the chapter's paragraphs exactly as before (so no highlight moves), and a
 * shape beside them says which words stand in which cell. Made-up tables: small, with a head, with merged cells, one
 * inside another, written from the right, with paragraphs in its cells, and two that are no tables to draw.
 */
class TableShapesTest {
    private fun read(body: String) = XhtmlReader.read("""<html xmlns="http://www.w3.org/1999/xhtml"><body>$body</body></html>""", "c.xhtml")
    private fun Chapter.words(c: TableCell) = c.parts.joinToString(" / ") { p -> (blocks[p.block] as? Para)?.text?.substring(p.start, p.end) ?: "[picture]" }

    @Test fun aSmallTableKeepsItsWordsAndGainsAShape() {
        val ch = read("<p>Before.</p><table><thead><tr><th>Tree</th><th>Count</th><th>Ground</th></tr></thead><tbody><tr><td>Alder</td><td>12</td><td>wet</td></tr><tr><td>Birch</td><td></td><td>dry</td></tr></tbody></table><p>After.</p>")
        // the chapter's words are what they were before tables were drawn: a row is a line, its cells apart by three spaces
        assertEquals("Before.\nTree   Count   Ground\nAlder   12   wet\nBirch      dry\nAfter.", ch.text)
        val t = ch.tables.single()
        assertEquals(1, t.first); assertEquals(3, t.last); assertFalse(t.rtl)
        assertEquals(listOf(true, false, false), t.rows.map { it.header })
        assertEquals(listOf(listOf("Tree", "Count", "Ground"), listOf("Alder", "12", "wet"), listOf("Birch", "", "dry")), t.rows.map { r -> r.cells.map { ch.words(it) } })
        assertTrue(t.rows[0].cells.all { it.header })
    }

    @Test fun mergedCellsSayHowFarTheyReach() {
        val ch = read("<table><tr><td colspan=\"2\">Both</td><td rowspan=\"2\">Down</td></tr><tr><td>One</td><td>Two</td></tr></table>")
        val t = ch.tables.single()
        assertEquals(listOf(2, 1), t.rows[0].cells.map { it.colSpan }); assertEquals(listOf(1, 2), t.rows[0].cells.map { it.rowSpan })
        assertEquals(listOf("One", "Two"), t.rows[1].cells.map { ch.words(it) })
    }

    @Test fun aCellWithParagraphsHoldsEachOfThem() {
        val ch = read("<table><tr><td><p>First thought.</p><p>Second thought.</p></td><td>Short</td></tr><tr><td>x</td><td>y</td></tr></table>")
        val t = ch.tables.single()
        assertEquals("First thought. / Second thought.", ch.words(t.rows[0].cells[0])); assertEquals("Short", ch.words(t.rows[0].cells[1]))
        assertEquals(0, t.first); assertEquals(ch.blocks.size - 1, t.last)
    }

    @Test fun aTableInsideACellIsLinesOfThatCell() {
        val ch = read("<table><tr><td>Outer</td><td><table><tr><td>in a</td><td>in b</td></tr><tr><td>in c</td><td>in d</td></tr></table></td></tr></table>")
        val t = ch.tables.single()
        assertEquals(1, t.rows.size); assertEquals(2, t.rows[0].cells.size)
        assertEquals("in a   in b / in c   in d", ch.words(t.rows[0].cells[1]))
    }

    @Test fun aTableWrittenFromTheRightSaysSo() {
        assertTrue(read("<table dir=\"rtl\"><tr><td>a</td><td>b</td></tr></table>").tables.single().rtl)
        assertTrue("by its words where nothing says", read("<table><tr><td>\u0634\u062C\u0631\u0629</td><td>\u0639\u062F\u062F</td></tr></table>").tables.single().rtl)
        assertFalse(read("<div dir=\"ltr\"><table><tr><td>\u0634\u062C\u0631\u0629</td><td>b</td></tr></table></div>").tables.single().rtl)
    }

    @Test fun aTableThatSetsAPageOutIsNoTable() {
        // one cell a row: the book used a table to place its words
        assertTrue(read("<table><tr><td>Only this.</td></tr><tr><td>And this.</td></tr></table>").tables.isEmpty())
        // words written between the rows belong to no cell: the table is left as paragraphs, so nothing is lost from sight
        val ch = read("<table><tr><td>a</td><td>b</td></tr><caption>Words in between</caption><tr><td>c</td><td>d</td></tr></table>")
        assertTrue(ch.tables.isEmpty()); assertTrue(ch.text.contains("Words in between"))
        assertNull(read("<p>No table at all.</p>").tables.firstOrNull())
    }

    @Test fun aPictureInACellIsItsWholeBlock() {
        val ch = read("<table><tr><td><img src=\"leaf.png\"/></td><td>A leaf</td></tr></table>")
        val t = ch.tables.single()
        assertEquals("[picture]", ch.words(t.rows[0].cells[0])); assertEquals("A leaf", ch.words(t.rows[0].cells[1]))
    }
}
