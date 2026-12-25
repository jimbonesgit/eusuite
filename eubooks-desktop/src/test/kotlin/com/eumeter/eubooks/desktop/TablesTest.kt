package com.eumeter.eubooks.desktop

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.eumeter.eubooks.ChapterPages
import com.eumeter.eubooks.GridPiece
import com.eumeter.eubooks.PageSpec
import com.eumeter.eubooks.Paginator
import com.eumeter.eubooks.TextPiece
import com.eumeter.eubooks.boxOf
import com.eumeter.eubooks.lineAt
import com.eumeter.eubooks.lineTop
import com.eumeter.eubooks.offsetAt
import com.eumeter.eubooks.onWords
import com.eumeter.eubooks.wideTableAt
import com.eumeter.eubooks.wordAt
import com.eumeter.eubooks.core.Chapter
import com.eumeter.eubooks.core.Epub
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * TABLES SET AS TABLES, with made-up ones: a small one (columns side by side, the head heavier), a wide one (wider than
 * the page: it moves sideways in its own box), a long one (it breaks between rows and its head stands again on each
 * page), one inside another, merged cells, one written from the right, and a row too tall for any page. In each the
 * words under a point, the word around them and where a letter stands are still found, so choosing and highlighting
 * work in a cell as anywhere. Then the real window: a drag sideways on a wide table moves the table and turns no page.
 */
class TablesTest {
    private val measurer = TextMeasurer(createFontFamilyResolver(), Density(1f), LayoutDirection.Ltr)
    private fun spec(w: Int = 720, h: Int = 1000) = PageSpec(w, h, 19f, Color.White, Color.Gray, Color.Yellow, 1f)
    private fun chapter(body: String): Chapter {
        val dir = Files.createTempDirectory("eubooks-table").toFile()
        try { val f = File(dir, "t.epub"); Made.epub(f, chapters = 1, body = { body }); return Epub.open(f).use { it.chapters[0] } } finally { dir.deleteRecursively() }
    }
    private fun lay(ch: Chapter, s: PageSpec = spec()): ChapterPages = Paginator.layout(ch, 0, s, measurer) { null }
    private fun TextPiece.words() = layout.layoutInput.text.text
    private fun ChapterPages.texts() = pages.flatMap { it.pieces.filterIsInstance<TextPiece>() }
    private fun rows(n: Int, cell: (Int, Int) -> String, cols: Int = 3) = (1..n).joinToString("") { r -> "<tr>" + (1..cols).joinToString("") { c -> "<td>${cell(r, c)}</td>" } + "</tr>" }
    private val head = "<thead><tr><th>Tree</th><th>Count</th><th>Ground</th></tr></thead>"

    @Test fun aSmallTableStandsInColumns() {
        val ch = chapter("<p>Before the table.</p><table>$head<tr><td>Alder</td><td>12</td><td>wet ground by the river, where the old path ran down to the ford and the reeds stood higher than a child, all the way along to the mill and on beyond it to the place where the two streams meet</td></tr><tr><td>Birch</td><td>7</td><td>dry</td></tr></table><p>After the table.</p>")
        val pages = lay(ch); val page = pages.pages.single(); val t = pages.texts()
        fun piece(w: String) = t.single { it.words() == w }
        val alder = piece("Alder"); val twelve = piece("12"); val wet = t.single { it.words().startsWith("wet ground") }; val birch = piece("Birch")
        assertEquals("a row's cells stand at one height", alder.y, twelve.y, 0.5f); assertEquals(alder.y, wet.y, 0.5f)
        assertTrue("side by side, in the order written", alder.x < twelve.x && twelve.x < wet.x)
        assertEquals("a column is one line down the page", alder.x, birch.x, 0.5f); assertEquals(twelve.x, piece("7").x, 0.5f)
        assertTrue("the next row is under the first", birch.y > alder.y)
        assertTrue("the head is heavier", piece("Tree").layout.layoutInput.style.fontWeight!!.weight >= 600 && alder.layout.layoutInput.style.fontWeight!!.weight < 600)
        assertTrue("the words around it are where they were", piece("Before the table.").y < piece("Tree").y && piece("After the table.").y > birch.y)
        val grid = page.pieces.filterIsInstance<GridPiece>().single()
        assertEquals("it fits: nothing to move", 0f, grid.box.max, 0.01f); assertNull(page.wideTableAt(Offset(alder.x + 2, alder.y + 2)))
        // the words under a point, the word around it, where a letter stands: in a cell as in any paragraph
        val o = page.offsetAt(Offset(twelve.x + 3, twelve.y + 5))!!
        assertEquals("12", ch.text.substring(page.wordAt(o)!!.first, page.wordAt(o)!!.last + 1))
        assertTrue(page.onWords(Offset(wet.x + 10, wet.y + 5)))
        assertTrue("the long cell wraps in its column", wet.layout.lineCount >= 2)
        assertNull("beside the long cell's second line, under the short cell's words, is no word", page.offsetAt(Offset(twelve.x + 3, wet.y + wet.height - 4)))
        val box = page.boxOf(ch.text.indexOf("Birch") + 1)!!
        assertTrue("a letter of Birch stands in Birch's cell", box.left >= birch.x - 1 && box.top >= birch.y - 1 && box.bottom <= birch.y + birch.height + 1)
        // a highlight over two cells of a row is a range of the chapter's words as ever: both ends are found on the page
        assertNotNull(page.boxOf(ch.text.indexOf("Alder"))); assertNotNull(page.boxOf(ch.text.indexOf("12")))
    }

    @Test fun aWideTableMovesSidewaysInItsOwnBox() {
        val ch = chapter("<p>Before.</p><table><tr>" + (1..9).joinToString("") { "<th>Heading$it</th>" } + "</tr>" + rows(4, { r, c -> "unbreakableword${r}x$c" }, cols = 9) + "</table><p>After the wide table, a line of plain words.</p>")
        val s = spec(); val page = lay(ch, s).pages.single()
        val grid = page.pieces.filterIsInstance<GridPiece>().single(); val box = grid.box
        assertTrue("wider than the page", box.max > 100f); assertTrue("its box is the text's width, not the table's", box.w <= s.textWidth + 0.5f && box.x >= s.marginX - 0.5f)
        val at = Offset(box.x + 30f, box.y + box.h - 12f)
        assertNotNull(page.wideTableAt(at)); assertNull("the words after it are no table", page.wideTableAt(Offset(at.x, box.y + box.h + 60f)))
        val first = ch.text.substring(page.wordAt(page.offsetAt(at)!!)!!.let { it.first..it.last })
        assertTrue(first, first.endsWith("x1"))
        assertFalse("at its start it goes one way only", box.drag(40f))
        assertTrue(box.drag(-box.max / 2))
        val then = ch.text.substring(page.wordAt(page.offsetAt(at, nearest = true)!!)!!.let { it.first..it.last })
        assertTrue("other columns stand under the same point now: $then", !then.endsWith("x1"))
        // what has gone out of the box is not found beside it
        val lastCol = page.pieces.filterIsInstance<TextPiece>().first { it.words().endsWith("x9") }
        assertTrue("the last column is laid out beyond the box", lastCol.cellRight > box.x + box.w)
        assertNull(page.offsetAt(Offset(box.x + box.w + 8f, lastCol.y + 4f)))
        // pushed to its end, and once more straight after: still the table's, so the page does not turn by accident
        assertTrue(box.drag(-box.max * 2)); assertEquals(box.max, box.scroll, 0.01f); assertFalse(box.drag(-50f))
        assertTrue("the last column is in the box now", lastCol.cellRight <= box.x + box.w + 1f)
    }

    @Test fun aLongTableBreaksBetweenRowsAndKeepsItsHead() {
        val ch = chapter("<table>$head" + rows(90, { r, c -> if (c == 3) "ground number $r, said in enough words to wrap on to a second line in its column" else "row$r col$c" }) + "</table><p>After.</p>")
        val s = spec(); val pages = lay(ch, s)
        assertTrue("several pages: ${pages.pages.size}", pages.pages.size >= 3)
        for (p in pages.pages) {
            val t = p.pieces.filterIsInstance<TextPiece>()
            assertTrue("nothing runs under the page's foot", t.all { it.y + it.height <= s.bottom + 0.5f })
            if (p.index > 0 && p.pieces.any { it is GridPiece }) assertEquals("the head stands again on page ${p.index + 1}", listOf("Count", "Ground", "Tree"), t.filter { it.repeat }.map { it.words() }.sorted())
            // a row is whole on its page: its three cells together
            for (r in 1..90) { val n = t.count { !it.repeat && (it.words() == "row$r col1" || it.words() == "row$r col2" || it.words().startsWith("ground number $r,")) }; assertTrue("row $r is on one page whole (page ${p.index + 1}: $n)", n == 0 || n == 3) }
        }
        val all = pages.texts().filter { !it.repeat }.map { it.words() }
        for (r in 1..90) assertEquals("row $r is there once", 1, all.count { it == "row$r col1" })
        assertEquals(1, all.count { it == "After." })
        // the pages follow one another through the chapter's words, and a place in the table finds its page
        assertEquals(pages.pages.map { it.start }, pages.pages.map { it.start }.sorted().distinct())
        val o = ch.text.indexOf("row60 col2")
        assertTrue(pages.pages[pages.pageOf(o)].pieces.filterIsInstance<TextPiece>().any { it.words() == "row60 col2" })
    }

    @Test fun mergedCellsReachOverTheirColumnsAndRows() {
        val ch = chapter("<table><tr><td colspan=\"2\">Both of the first two</td><td rowspan=\"2\">Down two rows</td></tr><tr><td>One</td><td>Two</td></tr><tr><td>a</td><td>b</td><td>c</td></tr></table>")
        val t = lay(ch).texts(); fun piece(w: String) = t.single { it.words() == w }
        val both = piece("Both of the first two"); val one = piece("One"); val two = piece("Two"); val down = piece("Down two rows")
        assertEquals("the merged cell starts where the first column does", one.cellLeft, both.cellLeft, 0.5f)
        assertEquals("and ends where the second does", two.cellRight, both.cellRight, 0.5f)
        assertEquals("the cell that runs down is the third column", piece("c").cellLeft, down.cellLeft, 0.5f)
        assertTrue("the second row's cells are the first two columns", two.cellRight <= down.cellLeft + 0.5f && one.y > both.y)
    }

    @Test fun aTableInsideACellIsThatCellsLines() {
        val ch = chapter("<table><tr><td>Outer</td><td><table><tr><td>in a</td><td>in b</td></tr><tr><td>in c</td><td>in d</td></tr></table></td></tr><tr><td>x</td><td>y</td></tr></table>")
        val t = lay(ch).texts()
        val a = t.single { it.words().startsWith("in a") }; val c = t.single { it.words().startsWith("in c") }
        assertEquals(a.cellLeft, c.cellLeft, 0.5f); assertTrue(c.y > a.y); assertEquals(a.cellLeft, t.single { it.words() == "y" }.cellLeft, 0.5f)
    }

    @Test fun aTableWrittenFromTheRightIsItsMirror() {
        val ch = chapter("<table dir=\"rtl\"><tr><td>first</td><td>second</td><td>third</td></tr><tr><td>a</td><td>b</td><td>c</td></tr></table>")
        val s = spec(); val t = lay(ch, s).texts(); fun piece(w: String) = t.single { it.words() == w }
        assertTrue("the first column is at the right", piece("first").cellLeft > piece("second").cellLeft && piece("second").cellLeft > piece("third").cellLeft)
        assertEquals("and the table stands at the right edge of the text", s.marginX + s.textWidth, piece("first").cellRight, 1.5f)
        // a wide one starts at its right end, and moves the other way
        val wide = lay(chapter("<table dir=\"rtl\">" + rows(3, { r, c -> "unbreakableword${r}x$c" }, cols = 9) + "</table>"), s).pages.single()
        val box = wide.pieces.filterIsInstance<GridPiece>().single().box
        val firstCol = wide.pieces.filterIsInstance<TextPiece>().first { it.words().endsWith("x1") }
        assertTrue("its first column is in view at the start", firstCol.cellRight <= box.x + box.w + 1f && firstCol.cellLeft >= box.x - 1f)
        assertFalse(box.drag(-40f)); assertTrue(box.drag(120f)); assertTrue(firstCol.cellRight > box.x + box.w)
    }

    @Test fun aRowTooTallForAnyPageIsSetAsParagraphs() {
        val long = (1..900).joinToString(" ") { "word$it" }
        val ch = chapter("<table><tr><td>Short one</td><td>beside it</td></tr><tr><td>Tall</td><td>$long</td></tr><tr><td>Last</td><td>row</td></tr></table>")
        val pages = lay(ch); val t = pages.texts()
        assertTrue(pages.pages.size >= 2)
        assertNotNull("the rows around it are still a table", t.single { it.words() == "beside it" }.box); assertNotNull(t.single { it.words() == "Last" }.box)
        val tall = t.filter { it.box == null && it.para.kind == com.eumeter.eubooks.core.ParaKind.BODY }
        assertTrue("the tall row's words run down the pages as a paragraph", tall.size >= 2 && tall.all { it.para.text.contains("word1 word2") })
        val shown = tall.sumOf { it.endOffset - it.startOffset }
        assertTrue("all of them: $shown", shown >= long.length)
    }

    @Test fun anArabicParagraphsLastLineStartsAtTheRight() {
        val arabic = (1..60).joinToString(" ") { "\u0627\u0644\u0646\u0647\u0631 \u064A\u062C\u0631\u064A \u0628\u064A\u0646 \u0627\u0644\u062D\u062C\u0627\u0631\u0629" }
        val ch = chapter("<p>$arabic</p><ul><li>\u0627\u0644\u0646\u0647\u0631 \u064A\u062C\u0631\u064A</li></ul><ul><li>A plain item</li></ul>")
        val s = spec(); val t = lay(ch, s).texts()
        val p = t.first { it.words().startsWith("\u0627\u0644\u0646\u0647\u0631") && it.marker == null }; val last = p.layout.lineCount - 1
        assertTrue("several lines", last >= 2)
        assertEquals("its last line ends its reading at the left and starts at the right edge", p.layout.size.width.toFloat(), p.layout.getLineRight(last), 2f)
        assertTrue("and is short of the left edge", p.layout.getLineLeft(last) > 20f)
        assertEquals("a full line reaches both edges", 0f, p.layout.getLineLeft(0), 3f)
        // a list written from the right is set in from the right, its mark at the right of its words
        val item = t.single { it.marker != null && it.fromRight }; val plain = t.single { it.marker != null && !it.fromRight }
        assertEquals(s.marginX, item.x, 0.5f); assertTrue(plain.x > s.marginX + 5f)
        assertTrue(item.x + item.layout.size.width < s.marginX + s.textWidth - 5f)
    }

    @Test fun aPlaceInTheColumnIsALine() {
        val ch = chapter((1..6).joinToString("") { "<p>Paragraph $it: the river ran on past the stone, and the light in the window stayed until morning, when the letter came at last and was read aloud in the garden by the one who had waited for it longest.</p>" })
        val page = lay(ch, spec().copy(flow = true)).pages.first()
        val third = page.pieces.filterIsInstance<TextPiece>()[3]
        assertTrue(third.layout.lineCount >= 3)
        val y = third.y + third.layout.getLineTop(1) - third.top + 2f
        val o = page.lineAt(y)
        assertEquals("the line at the window's top is the place, also when the top cuts a little off it: nothing read is passed over", third.blockStart + third.layout.getLineStart(1), o)
        assertEquals("and that line's top is where the column is put again", third.y + third.layout.getLineTop(1) - third.top, page.lineTop(o), 0.5f)
        assertEquals("any letter of a line says that line", page.lineTop(o), page.lineTop(o + 5), 0.01f)
        assertEquals(page.start, page.lineAt(0f))
    }

    // ---- the real window ----

    private val wideBook = "<table><tr>" + (1..9).joinToString("") { "<th>Heading$it</th>" } + "</tr>" + rows(12, { r, c -> "unbreakableword${r}x$c" }, cols = 9) + "</table>" +
        (1..40).joinToString("") { "<p>Paragraph $it after the table: the river ran on past the stone, and the light in the window stayed until morning.</p>" }

    @Test fun aDragSidewaysOnAWideTableMovesTheTableAndTurnsNoPage() = Stage(w = 420, h = 800, touch = true) { Made.epub(File(it, "sample.epub"), body = { c -> if (c == 1) wideBook else null }) }.use {
        store.chooseHinted()
        until("the shelf") { has("A Sample") }; press("A Sample")
        val id = store.shelf().single().id
        until("the book is open") { store.myPlace(id) != null }; pump(260)   // the bar goes
        val start = store.myPlace(id)!!.let { it.chapter to it.offset }
        val before = picture()
        drag(w * 0.7f, 260f, w * 0.25f, 264f)
        assertEquals("the page did not turn", start, store.myPlace(id)!!.let { it.chapter to it.offset })
        val moved = picture()
        assertFalse("the table moved under the finger", before.contentEquals(moved))
        shot("table-wide-moved")
        // again and again to its end, and on after it has stopped: still no page turned
        repeat(8) { drag(w * 0.8f, 260f, w * 0.1f, 262f, steps = 6) }
        assertEquals(start, store.myPlace(id)!!.let { it.chapter to it.offset })
        // words in a cell are chosen by a hold, as anywhere
        var y = 250f
        while (y < 300f && !has("Highlight")) { drag(w * 0.5f, y, w * 0.5f, y, hold = 70); y += 7f }
        assertTrue("a hold on a cell chooses its word: ${words().map { it.first }}", has("Highlight") && has("Copy"))
        press("Highlight"); pump(20)
        assertTrue(store.notes(id).single().anchor!!.exact.startsWith("unbreakableword"))
        // the same drag under the table turns the page
        drag(w * 0.8f, 640f, w * 0.2f, 644f)
        until("the page turned by a drag on plain words") { store.myPlace(id)!!.offset > start.second }
    }
}
