package com.eumeter.eubooks.desktop

import androidx.compose.ui.input.key.Key
import com.eumeter.eubooks.Store
import com.eumeter.eubooks.core.Anchor
import com.eumeter.eubooks.core.Annotation
import com.eumeter.eubooks.core.BookState
import com.eumeter.eubooks.core.Kind
import com.eumeter.eubooks.core.Placement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * WHAT A HAND DOES IN AN OPEN BOOK (Jim, 2026-12-23), on the real screens with no window under them:
 * a click never highlights; the page's edges turn it and its middle shows the bar; words are chosen on purpose and only
 * Highlight makes a highlight; every highlight can be removed, and stays removed; the book's two ends are hard, for
 * every way of turning. Made-up books only.
 */
class ReaderHandsTest {
    private fun Stage.id() = store.shelf().single().id
    private fun Stage.open(title: String = "A Sample", hinted: Boolean = true) {
        if (hinted) store.chooseHinted()
        until("the shelf shows $title") { has(title) }
        press(title)
        until("the book is open") { store.myPlace(id()) != null }
        pump(20)
    }
    private fun Stage.place() = store.myPlace(id())!!.let { it.chapter to it.offset }
    private fun Stage.highlights() = store.notes(id()).filter { it.kind == Kind.HIGHLIGHT }
    /** A height at which the middle of the page has words: found with a double click, which chooses a word and makes nothing. */
    private fun Stage.wordsAt(x: Float = w / 2f): Float {
        var y = h * 0.42f
        while (y < h * 0.7f) { clicks(2, x, y); if (has("Look up")) { key(Key.Escape); assertFalse("Escape lets go of the chosen word", has("Look up")); return y }; y += 9f }
        throw AssertionError("no words found in the middle of the page")
    }

    @Test fun aClickNeverHighlightsAndTheEdgesTurn() = Stage { Made.epub(File(it, "sample.epub")) }.use {
        open()
        assertFalse("a book opens on its page, without the bar", has("Contents"))
        click(w / 2f, h / 2f); assertTrue("a click in the middle shows the bar: the way back, the contents", has("Contents") && has("Back")); click(w / 2f, h / 2f)
        val y = wordsAt()
        assertEquals("a double click and Escape made nothing", 0, highlights().size)
        // single clicks on words, again and again: never a highlight, never a selection; the bar goes and comes
        click(w / 2f, y); val shown = has("Contents")
        click(w / 2f, y); assertNotEquals("a click in the middle shows or hides the bar", shown, has("Contents"))
        click(w / 2f, y); assertEquals(shown, has("Contents"))
        repeat(3) { click(w * 0.4f, y + 30f, wait = 30) }
        assertFalse("a click chooses nothing", has("Look up"))
        assertEquals("a click on a word never makes a highlight", 0, highlights().size)
        assertEquals("a click in the middle turns nothing", 0 to 0, place())
        // the edges turn
        click(w - 30f, h / 2f); val second = place()
        assertTrue("a click at the right edge turned the page: $second", second.second > 0)
        // (over words a click waits a moment to be sure it is not the first of two, so this one takes a little longer)
        click(w * 0.85f, y, wait = 90); assertTrue("the outer fifth turns even over words", place().second > second.second)
        click(30f, h / 2f); assertEquals(second, place())
        click(30f, h / 2f); assertEquals(0 to 0, place())
        assertEquals(0, highlights().size)
        shot("hands-1-page")
    }

    @Test fun wordsAreChosenOnPurposeAndOnlyHighlightMakesOne() = Stage { Made.epub(File(it, "sample.epub")) }.use {
        open()
        val y = wordsAt()
        // a drag over words chooses them: the small menu by them, and nothing made
        drag(w * 0.3f, y, w * 0.62f, y + 4f)
        assertTrue("the menu of what is chosen: ${words().map { it.first }}", has("Highlight") && has("Note") && has("Copy") && has("Look up") && has("Search"))
        assertEquals("choosing makes nothing", 0, highlights().size)
        assertEquals("a drag over words turns no page", 0 to 0, place())
        shot("hands-2-chosen")
        // a click elsewhere lets go
        click(w / 2f, h * 0.3f); assertFalse(has("Look up")); assertEquals(0, highlights().size)
        // Look up says plainly what it found or that there is no dictionary here; it makes nothing
        clicks(2, w / 2f, y); assertTrue(has("Look up"))
        // chosen again, and Highlight: now there is one
        press("Highlight")
        val made = highlights().single()
        assertFalse("a double click chose one word: “${made.quote}”", made.quote.trim().contains(' '))
        assertTrue("the highlight's own menu: ${words().map { it.first }}", has("Remove"))
        shot("hands-3-highlighted")
        click(w / 2f, h * 0.3f); assertFalse(has("Remove"))
        // a click on the highlight opens its menu; Remove takes it away at once, Undo brings it back
        click(w / 2f, y); assertTrue("a click on a highlight opens its menu", has("Remove"))
        press("Remove")
        assertEquals(0, highlights().size); assertTrue(has("Undo"))
        assertEquals("gone for a store opened afresh too", 0, Store(host, "test").notes(id()).size)
        press("Undo"); assertEquals(made.uid, highlights().single().uid)
        click(w / 2f, y); press("Remove"); assertEquals(0, highlights().size)
        // a third click chooses the paragraph
        clicks(3, w / 2f, y); press("Highlight")
        assertTrue("three clicks chose the paragraph: “${highlights().single().quote.take(40)}”", highlights().single().quote.startsWith("Paragraph"))
        // Shift and a click reach further; Escape lets go
        click(w / 2f, h * 0.3f)
        clicks(2, w * 0.3f, y); click(w * 0.6f, y + 60f, shift = true); assertTrue(has("Look up")); key(Key.Escape); assertFalse(has("Look up"))
        assertEquals(1, highlights().size)
    }

    @Test fun anOldAccidentalHighlightCanBeRemovedFromTheList() = Stage { Made.epub(File(it, "sample.epub")) }.use {
        // the rows a click used to leave behind: one word each
        val id = store.shelf().single().id
        val text = com.eumeter.eubooks.core.Epub.open(File(lib, "sample.epub")).use { it.chapters[0].text }
        val at = text.indexOf("river")
        for ((i, word) in listOf("river", "stone", "window").withIndex()) { val s = text.indexOf(word, at + i)
            store.write(Annotation(uid = "old$i", book = id, kind = Kind.HIGHLIGHT, anchor = Anchor.of(0, text, s, s + word.length), placement = Placement.PLACED, quote = word, colour = "yellow", source = "eubooks")) }
        open()
        if (!has("Highlights")) click(w / 2f, h * 0.3f)
        press("Highlights")
        assertTrue(has("river") && has("stone") && has("window"))
        assertFalse("nothing goes at one press: Remove is in the row's menu", has("Remove"))
        press("More for this one", 0); press("Remove")
        assertEquals(2, highlights().size); assertTrue(has("Undo"))
        shot("hands-4-list")
        // the rest, picked together
        val row = at(highlights().first().quote); drag(row.x, row.y, row.x, row.y, hold = 70, steps = 1)
        assertTrue("a hold picks: ${words().map { it.first }}", has("Remove these"))
        press(highlights().last().quote); press("Remove these")
        assertEquals(0, highlights().size)
        assertEquals("and they stay gone", 0, Store(host, "test").notes(id).size)
        assertTrue(Store(host, "test").rowsWithRemoved(id).values.all { it.deleted })
    }

    @Test fun theBooksTwoEndsAreHard() = Stage { Made.epub(File(it, "sample.epub")) }.use {
        open()
        assertEquals(0 to 0, place())
        // the first page: nothing goes back, however it is asked
        repeat(3) { click(30f, h / 2f, wait = 20) }
        assertTrue("said quietly: ${words().map { it.first }}", has("The beginning of the book"))
        hold(Key.DirectionLeft, 14); hold(Key.PageUp, 6); key(Key.Spacebar, shift = true)
        wheel(-1f, n = 9); wheel(-1f, n = 9)
        drag(40f, h * 0.9f, w * 0.7f, h * 0.85f)
        assertEquals("still the first page", 0 to 0, place())
        // forward one page and all the way back: the first page again, and no further
        key(Key.DirectionRight); val second = place(); assertTrue(second.second > 0)
        hold(Key.DirectionLeft, 14); assertEquals(0 to 0, place())
        // one push of the wheel, however many events it is, is one page
        wheel(1f, n = 11); assertEquals("a burst is one page", second, place())
        wheel(1f, n = 7); val third = place(); assertTrue(third.second > second.second)
        key(Key.DirectionLeft); assertEquals(second, place())
        wheel(-1f, n = 9); assertEquals(0 to 0, place())
        // over a chapter's end and back
        var n = 0; while (place().first == 0 && n++ < 60) key(Key.DirectionRight, wait = 45)
        assertEquals("the next chapter follows the last page of this one", 1 to 0, place())
        key(Key.DirectionLeft); assertTrue("back to the last page of the first chapter: ${place()}", place().let { it.first == 0 && it.second > third.second })
        // the last page: nothing goes on
        key(Key.MoveEnd, wait = 80); key(Key.DirectionLeft); key(Key.DirectionRight); val end = place()   // the last page, as a turn arrives on it
        assertEquals(3, end.first)
        hold(Key.DirectionRight, 14); hold(Key.PageDown, 6); key(Key.Spacebar)
        repeat(3) { click(w - 30f, h / 2f, wait = 20) }
        wheel(1f, n = 9); wheel(1f, n = 9)
        drag(w - 40f, h * 0.9f, w * 0.3f, h * 0.85f)
        assertEquals("still the last page", end, place())
        assertTrue("the end, said quietly: ${words().map { it.first }}", has("The end of the book") && has("Mark as read") && has("Back to your books"))
        shot("hands-5-the-end")
        press("Mark as read")
        assertEquals("read", store.stateOf(id())[BookState.READ]?.value)
        key(Key.DirectionLeft); assertNotEquals(end, place()); key(Key.DirectionRight); assertEquals(end, place())
        key(Key.MoveHome, wait = 80); assertEquals(0 to 0, place())
    }

    @Test fun aBookOfOnePageTurnsNowhere() = Stage { Made.epub(File(it, "one.epub"), title = "One Page", chapters = 1, paragraphs = 1) }.use {
        open("One Page")
        hold(Key.DirectionRight, 8); hold(Key.DirectionLeft, 8); wheel(1f, n = 6); wheel(-1f, n = 6)
        click(w - 30f, h / 2f); click(30f, h / 2f); drag(w - 40f, h * 0.9f, w * 0.3f, h * 0.85f); drag(40f, h * 0.9f, w * 0.7f, h * 0.85f)
        assertEquals(0 to 0, place())
        key(Key.DirectionRight); assertTrue(has("The end of the book"))
    }

    @Test fun aBookReadRightToLeftTurnsTheOtherWay() = Stage { Made.epub(File(it, "rtl.epub"), title = "Right To Left", rtl = true) }.use {
        open("Right To Left")
        click(w - 30f, h / 2f); assertEquals("its right edge is the way back: nothing before the first page", 0 to 0, place())
        assertTrue(has("The beginning of the book"))
        click(30f, h / 2f); val second = place(); assertTrue("its left edge goes on", second.second > 0)
        key(Key.DirectionLeft); assertTrue(place().second > second.second)
        key(Key.DirectionRight); assertEquals(second, place())
        key(Key.PageDown); key(Key.PageUp); assertEquals("Page Down is always on", second, place())
        hold(Key.DirectionRight, 10); assertEquals(0 to 0, place())
    }

    @Test fun aFingerTapsTurnsAndHoldsToChoose() = Stage(touch = true) { Made.epub(File(it, "sample.epub")) }.use {
        open(hinted = false)
        assertTrue("the first time, where a tap does what: ${words().map { it.first }}", (has("Tap in the middle") || has("Click in the middle")))
        shot("hands-6-hint")
        click(w / 2f, h / 2f); assertFalse("any tap puts it away", (has("Tap in the middle") || has("Click in the middle"))); assertTrue(store.hinted)
        assertEquals(0 to 0, place())
        repeat(4) { click(w / 2f, h * 0.5f + it * 11f, wait = 12) }
        assertEquals("a tap on a word never makes a highlight", 0, highlights().size); assertFalse(has("Look up"))
        click(w - 40f, h / 2f); assertTrue("a tap at the edge turns", place().second > 0)
        click(40f, h / 2f); assertEquals(0 to 0, place())
        click(40f, h / 2f); assertEquals(0 to 0, place()); assertTrue(has("The beginning of the book"))
        // held: a word is chosen, with its menu; still nothing made until Highlight
        var y = h * 0.42f
        while (y < h * 0.7f && !has("Look up")) { drag(w / 2f, y, w / 2f, y, hold = 70, steps = 1); y += 9f }
        assertTrue("a hold chooses a word: ${words().map { it.first }}", has("Look up")); assertEquals(0, highlights().size)
        press("Highlight"); assertEquals(1, highlights().size)
        press("Remove"); assertEquals(0, highlights().size)
    }
}
