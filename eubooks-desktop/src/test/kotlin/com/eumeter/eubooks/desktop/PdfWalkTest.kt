package com.eumeter.eubooks.desktop

import androidx.compose.ui.input.key.Key
import com.eumeter.eubooks.core.Kind
import com.eumeter.eubooks.core.PdfPlace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A PDF in the whole window (the shelf, then the book), as somebody hostile to it would use it (the walk of 2026-12-24):
 * the bar says a page and never a percent; a look is not reading; the keys are any book's; Escape closes what is open
 * and never the book under it, and never throws the person back to where they came from; View speaks plainly and fits
 * the width; a double click chooses a word; a note given up leaves nothing; the shelf shows no wait for a PDF.
 */
class PdfWalkTest {
    private val title = "On the Keeping of Lights"
    private fun stage() = Stage(1100, 800) { lib -> PdfFixtures.typeset(File(lib, "lights.pdf")); PdfFixtures.book(File(lib, "a_small_novel.pdf")) }
    private fun Stage.id() = store.shelf().first { it.file.name == "lights.pdf" }.id
    private fun Stage.page() = PdfPlace.page(store.myPlace(id())!!.chapter)
    private fun Stage.open() { until("the shelf shows the PDF", frames = 3000) { has(title) }; press(title); until("the PDF is open") { store.myPlace(id()) != null }; pump(30) }
    private fun Stage.bar() { move(540f, 420f); move(560f, 400f); until("the bar is up") { has("View") } }
    private fun Stage.inTheBook(): Boolean { bar(); return has("Contents") && has("Highlights") }

    @Test fun theShelfWaitsForNoPdfAndALookIsNotReading() = stage().use {
        // from the first frame to the PDFs' names: never a line about making books ready
        var frames = 0
        while (!has(title)) { assertFalse("no wait is shown for a PDF", hasPart("Making")); pump(1); if (frames++ > 600) throw AssertionError("the shelf never showed the PDF") }
        repeat(60) { assertFalse(hasPart("Making")); pump(2) }
        open()
        bar()
        assertTrue("the bar says the page: ${words().map { it.first }}", hasPart("1 of 12"))
        assertFalse("and no percent", words().any { it.first.endsWith("%") })
        // one page on and out again: a look
        key(Key.DirectionRight); assertEquals(1, page())
        key(Key.Escape); until("back on the shelf", frames = 3000) { !has("Contents") && has(title) }
        pump(40)
        assertFalse("a PDF turned once is not put under Go on reading", has("Go on reading"))
        // three pages on: reading, by the same rule as any book
        open(); repeat(3) { key(Key.DirectionRight) }; assertEquals(4, page())
        key(Key.Escape); until("back on the shelf", frames = 3000) { has("Go on reading") }
    }

    @Test fun theKeysAreAnyBooksAndEscapeClosesWhatIsOpen() = stage().use {
        open()
        key(Key.L, ctrl = true); until("Ctrl+L: the contents") { has("1. A chapter about the lamps, part 1") }
        key(Key.Escape); pump(20)
        assertTrue("Escape closed the contents, not the book", inTheBook())
        key(Key.G, ctrl = true); until("Ctrl+G: go to a page") { has("Go to a page") }
        key(Key.Escape); pump(20)
        assertFalse(has("Go to a page")); assertTrue("Escape closed the dialog, not the book", inTheBook())
        // the keyboard is the page's again: the next key works without a click
        key(Key.G, ctrl = true); until("Ctrl+G again") { has("Go to a page") }
        type("5"); press("Go"); pump(30)
        assertEquals("page 5 by its own number is the eighth sheet", 7, page())
        key(Key.F1); until("F1: the keys") { has("Keys") && hasPart("Fit the page") }
        key(Key.Escape); pump(20); assertTrue(inTheBook())
        key(Key.D, ctrl = true); pump(20)
        assertEquals("Ctrl+D bookmarks the page", 1, store.notes(id()).count { it.kind == Kind.BOOKMARK })
        key(Key.D, ctrl = true); pump(20)
        assertEquals("and takes the bookmark off", 0, store.notes(id()).count { it.kind == Kind.BOOKMARK })
        key(Key.Spacebar); assertEquals(8, page()); key(Key.Spacebar, shift = true); assertEquals(7, page())

        // after a jump, three pages on, Escape leaves the book where the person is: never back where they came from
        repeat(3) { key(Key.DirectionRight) }; assertEquals(10, page())
        key(Key.Escape); until("the shelf", frames = 3000) { !has("Contents") && has(title) }
        assertEquals("the place kept is where the person was", 10, page())
    }

    @Test fun viewSpeaksPlainlyAndADoubleClickChoosesAWord() = stage().use {
        open(); repeat(3) { key(Key.DirectionRight) }      // the first page of chapter 1: two columns of words
        bar(); press("View"); until("View is open") { has("Zoom") }
        for (word in listOf("Zoom out", "Zoom in", "Fit page", "Fit width", "Rotate", "Left", "Right")) assertTrue("View says “$word”", has(word))
        for (word in listOf("Closeness", "Further", "Closer", "Fitted", "Turn the pages", "How it looks")) assertFalse("View no longer says “$word”", has(word))
        assertTrue(has("100%"))
        press("Fit width"); pump(20)
        val z = words().map { it.first }.first { it.matches(Regex("\\d+%")) }.dropLast(1).toInt()
        assertTrue("fit width is closer than the whole page in a wide window: $z%", z in 150..260)
        press("Fit page"); pump(20); assertTrue(has("100%"))
        key(Key.Escape); pump(30); assertTrue("Escape closed View, not the book", inTheBook())
        pump(200)                                             // the bar goes
        // a double click on a word chooses it (as in any book) and does not zoom; nothing is written
        clicks(2, 420f, 300f)
        until("the word is chosen") { has("Highlight") && has("Look up") }
        assertTrue("nothing is written by a double click", store.notes(id()).isEmpty())
        // Note on chosen words, then given up with Escape: nothing is left, and the book is still open
        press("Note"); until("the note's dialog, with the words it is about") { has("Keep") && words().any { it.first.startsWith("“") } }
        key(Key.Escape); pump(30)
        assertFalse(has("Keep")); assertTrue("a note given up leaves no highlight: ${store.notes(id())}", store.notes(id()).isEmpty())
        // the words stay chosen (nothing is lost by giving a note up); Escape lets go of them, and the book is still open
        assertTrue(has("Look up")); key(Key.Escape); pump(20)
        assertTrue(inTheBook())
        pump(200)
        // and kept, it is a highlight with its note
        clicks(2, 420f, 300f); until("chosen again") { has("Highlight") }
        press("Note"); until("the dialog") { has("Keep") }
        type("a thought"); press("Keep"); pump(30)
        assertEquals("a thought", store.notes(id()).single().note)
    }
}
