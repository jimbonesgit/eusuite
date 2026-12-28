package com.eumeter.eubooks.desktop

import androidx.compose.ui.input.key.Key
import com.eumeter.eubooks.core.Annotation
import com.eumeter.eubooks.core.Kind
import com.eumeter.eubooks.core.PdfPlace
import com.eumeter.eubooks.core.Placement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The PDF's share of the second hostile walk (2026-12-24), in the whole window: a removed highlight has its Undo, on
 * the page and in the list; the sides of the page are any book's, and a mouse's click there turns at once; a note
 * typed is never lost by Escape; the same words highlighted twice are one highlight; a page's number typed straight
 * after Ctrl+G is whole; while the way back is offered Escape takes it, and Contents keeps it after.
 */
class PdfWalkTwoTest {
    private val title = "On the Keeping of Lights"
    private fun stage() = Stage(1100, 800) { lib -> PdfFixtures.typeset(File(lib, "lights.pdf")) }
    private fun Stage.id() = store.shelf().first { it.file.name == "lights.pdf" }.id
    private fun Stage.page() = PdfPlace.page(store.myPlace(id())!!.chapter)
    private fun Stage.open() { until("the shelf shows the PDF", frames = 3000) { has(title) }; press(title); until("the PDF is open") { store.myPlace(id()) != null }; pump(30) }
    private fun Stage.bar() { move(540f, 420f); move(560f, 400f); until("the bar is up") { has("View") } }
    private fun Stage.highlights() = store.notes(id()).filter { it.kind == Kind.HIGHLIGHT }
    /** The first page of chapter 1 (two columns of words), a word of it chosen by a double click. */
    private fun Stage.toWords() { repeat(3) { key(Key.DirectionRight) }; assertEquals(3, page()); pump(220) }
    /** The bar of the highlight on that word: it stands already after a note is kept; else a click on the words brings it. */
    private fun Stage.itsBar() { if (!has("Remove")) click(420f, 300f); until("the highlight's bar") { has("Remove") } }
    /** Whether a word stands in the window itself (a list keeps rows that have left it). */
    private fun Stage.seen(word: String) = words().any { it.first == word && it.second.top >= 0f && it.second.bottom <= h }
    private fun Stage.chooseWord() { clicks(2, 420f, 300f); until("a word is chosen") { has("Highlight") && has("Look up") } }

    /**
     * The window's picture, kept beside the test's throwaway home (build/eu-test/…/pictures) to be looked at: what the
     * small chips look like over the bar and without it is not something a word on the screen can say.
     */
    private fun Stage.keep(name: String) {
        val px = picture(); val img = java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB)
        for (y in 0 until h) for (x in 0 until w) { val i = (y * w + x) * 4; img.setRGB(x, y, ((px[i + 2].toInt() and 255) shl 16) or ((px[i + 1].toInt() and 255) shl 8) or (px[i].toInt() and 255)) }
        val dir = File(File(System.getProperty("eu.test.home") ?: return).parentFile, "pictures").apply { mkdirs() }
        javax.imageio.ImageIO.write(img, "png", File(dir, "$name.png"))
    }

    // 1 ---- Look up from a PDF asks before another app is opened, as from any book
    @Test fun lookUpFromAPdfAsksFirst() = stage().use {
        val started = ArrayList<List<String>>()
        host.programs = { it == "goldendict" }; host.start = { started += it }
        open(); toWords(); chooseWord()
        press("Look up"); until("the question, before anything is opened") { has("Look up opens another app") }
        assertTrue("the app is named, and that it may use the internet: ${words().map { it.first }}", hasPart("Look up opens GoldenDict, which is not eubooks and may use the internet"))
        assertTrue("nothing was started by asking", started.isEmpty())
        keep("pdf-look-up-asks")
        press("Not now"); pump(20)
        assertTrue("not now: nothing is started", started.isEmpty()); assertEquals(null, host.handOver.agreed("Look up"))
        if (!has("Look up")) chooseWord()
        press("Look up"); until("asked again") { has("Look up opens another app") }
        press("Go on"); until("the word is handed over") { started.size == 1 }
        assertTrue("the word chosen, and no more: ${started[0]}", started[0][0] == "goldendict" && started[0][1].isNotBlank() && started[0][1].length <= 80)
    }

    // 18 ---- the places found are a press away: which of how many, the next and the one before, F3
    @Test fun thePlacesFoundAreAPressAway() = stage().use {
        open()
        key(Key.F, ctrl = true); until("Find") { has("Find in this book") }
        type("lamps"); until("places found") { hasPart(" places") }
        val many = words().map { it.first }.first { it.endsWith(" places") }.substringBefore(' ').toInt()
        key(Key.Escape); pump(20)
        key(Key.F3); until("the first place, said as one of them") { has("Place 1 of $many") }
        val first = page()
        keep("pdf-place-of-places")
        key(Key.F3); until("the next") { has("Place 2 of $many") }
        press("The place before"); until("and back, by its button") { has("Place 1 of $many") }
        assertEquals(first, page())
        key(Key.F3, shift = true); until("before the first there is none, said") { has("That was the first place with those words.") }
        // Find opens where it was left
        key(Key.F, ctrl = true); until("Find again, with the words") { has("lamps") && hasPart(" places") }
        key(Key.Escape); pump(20)
        press("Done with these places"); pump(20); assertFalse(hasPart("Place 1 of"))
    }

    // the bar stays while a chip stands over it, and the chips are looked at
    @Test fun theBarStaysWhileAChipStandsOverIt() = stage().use {
        open(); toWords()
        bar(); key(Key.MoveEnd, wait = 20)
        until("the way back, over the bar") { has("Back to p. 1") && has("View") }
        keep("pdf-chip-over-the-bar")
        pump(260)        // over four seconds: the bar's own time is long past
        assertTrue("the bar has not gone from under the chip", has("Back to p. 1") && has("View"))
        until("the chip goes after its seconds, and then the bar", frames = 900) { !hasPart("Back to p.") && !has("View") }
        // Undo over the page with no bar
        key(Key.G, ctrl = true); until("go to a page") { has("Go to a page") }
        type("1"); press("Go"); pump(40); assertEquals(3, page()); pump(220)
        chooseWord(); press("Highlight"); pump(30)
        click(420f, 300f); until("its bar") { has("Remove") }
        press("Remove"); until("removed, with Undo") { has("Highlight removed") && has("Undo") }
        keep("pdf-chip-undo")
    }

    // every sheet's list answers the keys: End and Home in the list of keys, in a low window
    @Test fun aSheetAnswersTheKeys() = Stage(1100, 420) { lib -> PdfFixtures.typeset(File(lib, "lights.pdf")) }.use {
        open()
        key(Key.F1); until("the keys") { seen("Esc, Alt+Left") }
        assertFalse("the list is longer than the window", seen("A double click"))
        // (told by the picture: a row that has left the list keeps, in the tree of words, the place it last stood at)
        val top = picture()
        key(Key.MoveEnd); val end = picture(); assertFalse("End goes to its end", top.contentEquals(end))
        key(Key.MoveEnd); assertTrue("there it stays", end.contentEquals(picture()))
        key(Key.MoveHome); assertTrue("Home goes to its top", top.contentEquals(picture()))
        key(Key.PageDown); assertFalse("Page Down moves it a screen", top.contentEquals(picture()))
        keep("pdf-sheet-keys")
        key(Key.PageUp); assertTrue("and Page Up back", top.contentEquals(picture()))
        key(Key.Escape); pump(20); assertFalse("Escape closes the sheet", has("F1 or ?"))
    }

    // while "This is the last page" stands in the way back's place Escape still goes back; a highlight pressed in the list has its bar
    @Test fun theWayBackHoldsAtTheBooksEndAndAListedHighlightHasItsBar() = stage().use {
        open(); toWords(); chooseWord(); press("Highlight"); pump(30)
        key(Key.MoveEnd); pump(20); assertEquals(11, page())
        key(Key.DirectionRight, wait = 6); until("the end, said") { has("This is the last page") }
        key(Key.Escape); pump(40)
        assertEquals("Escape went back and did not leave the book", 3, page()); assertFalse(has(title) && !has("View"))
        key(Key.MoveEnd); pump(20); assertEquals(11, page())
        bar(); press("Highlights"); until("the list") { has("Highlights, notes and bookmarks") && has("p. 1") }
        press(highlights().single().anchor!!.exact); pump(40)
        assertEquals(3, page()); assertTrue("the highlight gone to has its bar", has("Remove"))
        // a page turned: its bar goes, and so does the bar of the places found
        key(Key.DirectionRight); pump(40); assertFalse(has("Remove"))
        key(Key.F, ctrl = true); until("Find") { has("Find in this book") }
        type("lamps"); until("places found") { hasPart(" places") }
        key(Key.Escape); pump(20); key(Key.F3); until("a place") { hasPart("Place 1 of") }
        key(Key.DirectionRight); pump(40); assertFalse("reading on puts the places away", hasPart("Place 1 of"))
        key(Key.F3); until("and F3 goes on from there") { hasPart("Place 2 of") }
    }

    // 7 ---- taps (touch on the computer, whose back side is a fifth; a phone's quarter is not reached from here)
    @Test fun tapsTurnAtTheSidesToo() = Stage(1100, 800, touch = true) { lib -> PdfFixtures.typeset(File(lib, "lights.pdf")) }.use {
        until("the shelf shows the PDF", frames = 3000) { has(title) }; val o = at(title); tap(o.x, o.y); until("the PDF is open") { store.myPlace(id()) != null }; pump(40)
        // 64% across: the next page; 18%: back a page; 40%: the bar
        tap(700f, 400f); pump(60); assertEquals(1, page())
        tap(700f, 400f); pump(60); assertEquals(2, page())
        tap(200f, 400f); pump(60); assertEquals(1, page())
        tap(440f, 400f); until("the middle shows the bar") { has("View") }
        assertEquals(1, page())
    }

    // 5 ---- a removed highlight has its Undo, on the page and in the list
    @Test fun aRemovedHighlightHasItsUndo() = stage().use {
        until("the shelf", frames = 3000) { has(title) }
        // one that stands nowhere on these pages (as from another copy), to be removed from the list
        store.write(Annotation(uid = "nowhere", book = id(), kind = Kind.HIGHLIGHT, anchor = null, placement = Placement.UNPLACED, quote = "words that no page of this file holds at all", source = "eubooks"))
        open(); toWords()
        chooseWord(); press("Highlight"); pump(30)
        assertEquals(2, highlights().size)
        click(420f, 300f); until("the highlight's own bar") { has("Remove") }
        press("Remove"); until("it says so, with a way back") { has("Highlight removed") && has("Undo") }
        assertEquals(1, highlights().size)
        shot("pdf-walk2-removed-undo")
        press("Undo"); pump(30)
        assertEquals("Undo brings it back", 2, highlights().size)
        assertFalse(has("Highlight removed"))
        click(420f, 300f); until("it is on the page again") { has("Remove") }
        key(Key.Escape); pump(20)
        // the list
        bar(); press("Highlights"); until("the list") { has("Not found on this PDF's pages") }
        press("Remove"); until("removed, with a way back") { has("Highlight removed") && has("Undo") }
        assertEquals(1, highlights().size)
        press("Undo"); until("back in the list") { has("Not found on this PDF's pages") }
        assertEquals(2, highlights().size)
    }

    // 7 ---- one set of sides for every book, and a mouse's click there turns at once
    @Test fun theSidesOfThePageAreAnyBooks() = stage().use {
        open(); toWords()
        // 64% across: the next page's side in any book (it was the middle of a PDF, which only showed the bar)
        click(700f, 400f); assertEquals(4, page())
        // two quick clicks there are two pages, not a word chosen
        clicks(2, 700f, 400f); assertEquals(6, page())
        assertFalse("no word is chosen by two clicks at the side", has("Look up"))
        // 15% across: back a page; 30% is the middle
        click(160f, 400f); assertEquals(5, page())
        click(330f, 400f); assertEquals(5, page())
    }

    // 3 ---- a typed note is never lost by Escape; Cancel alone lets it go
    @Test fun aTypedNoteIsKeptByEscape() = stage().use {
        open(); toWords()
        chooseWord(); press("Note"); until("the note's box") { has("Keep") }
        type("a thought"); key(Key.Escape); until("it says the note is kept") { has("Note kept.") }
        assertEquals("a thought", highlights().single().note)
        assertTrue("and the book is still open", store.myPlace(id()) != null && !has(title))
        // more is typed into it and Escape pressed: kept
        itsBar()
        press("Edit note"); until("its box, with the note") { has("Keep") && has("a thought") }
        type(" more"); key(Key.Escape); pump(30)
        assertEquals("a thought more", highlights().single().note)
        // Cancel says what it does: what was typed goes
        itsBar()
        press("Edit note"); until("its box") { has("Keep") }
        type(" never"); press("Cancel"); pump(30)
        assertEquals("a thought more", highlights().single().note)
        // nothing typed, Escape: nothing is made
        itsBar(); press("Remove"); pump(20); assertEquals(0, highlights().size)
        chooseWord(); press("Note"); until("the box") { has("Keep") }
        key(Key.Escape); pump(30)
        assertEquals("a note given up makes no highlight", 0, highlights().size)
    }

    // 13 ---- the same words highlighted twice are one highlight, and words run over one join it
    @Test fun theSameWordsTwiceAreOneHighlight() = stage().use {
        open(); toWords()
        chooseWord(); press("Highlight"); pump(30)
        val one = highlights().single().anchor!!
        chooseWord(); press("Highlight"); pump(30)
        assertEquals("the same words again are the same highlight", 1, highlights().size)
        // a run that starts on it and goes on along the line joins it
        drag(420f, 300f, 520f, 300f); until("words chosen") { has("Look up") }
        press("Highlight"); pump(30)
        val all = highlights()
        assertEquals("one highlight: ${all.map { it.anchor?.exact }}", 1, all.size)
        val an = all.single().anchor!!
        assertTrue("from the first word of either to the last: ${one.exact} | ${an.exact}", an.start <= one.start && an.end >= one.end && an.end - an.start > one.end - one.start)
        // and Remove leaves the words unmarked
        click(420f, 300f); until("its bar") { has("Remove") }
        press("Remove"); pump(20); assertEquals(0, highlights().size)
    }

    // 17 ---- a page's number typed straight after Ctrl+G is whole; so is a note typed as its box opens
    @Test fun whatIsTypedBeforeTheBoxHasTheKeysIsKept() = stage().use {
        open()
        repeat(8) {
            key(Key.G, ctrl = true, wait = 0); type("12", between = 0)
            until("go to a page") { has("Go to a page") }
            assertTrue("both digits are in the field (the first was lost): ${words().map { it.first }}", has("12"))
            key(Key.Escape); pump(12)
        }
        toWords(); chooseWord()
        val n = at("Note"); click(n.x, n.y, wait = 1); type("quick", between = 0)
        until("the note's box") { has("Keep") }
        assertTrue("every letter is there: ${words().map { it.first }}", has("quick"))
    }

    // 4 ---- while the way back is offered Escape takes it; Contents keeps the place after
    @Test fun theWayBackIsTakenByEscapeAndKeptInContents() = stage().use {
        open(); repeat(2) { key(Key.DirectionRight) }; assertEquals(2, page())
        // End straight after a turn: the way back is to the page turned to
        key(Key.DirectionRight, wait = 0); key(Key.MoveEnd); pump(30)
        assertEquals(11, page())
        until("the way back is offered") { has("Back to p. 1") }      // the fourth sheet is the PDF's own page 1
        key(Key.Escape); pump(40)
        assertEquals("Escape took the way back, and the book is open", 3, page())
        assertFalse("and it is used up", hasPart("Back to p."))
        // a jump, then a page turned: the chip goes, Escape would leave, and Contents still has the place
        key(Key.MoveEnd); pump(30); assertEquals(11, page())
        key(Key.DirectionLeft); pump(30); assertEquals(10, page())
        assertFalse("the chip went with the page turned", hasPart("Back to p."))
        key(Key.L, ctrl = true); until("Contents, with where one was") { has("Where you were: p. 1") }
        shot("pdf-walk2-where-you-were")
        press("Where you were: p. 1"); pump(40)
        assertEquals(3, page())
        key(Key.L, ctrl = true); until("Contents") { has("1. A chapter about the lamps, part 1") }
        assertFalse("used, it is gone", hasPart("Where you were"))
        key(Key.Escape); pump(20)
        // with no way back offered, Escape leaves the book where the person is
        key(Key.Escape); until("the shelf", frames = 3000) { has(title) && !has("Contents") }
        assertEquals(3, page())
    }
}
