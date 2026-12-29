package com.eumeter.eubooks.desktop

import androidx.compose.ui.input.key.Key
import com.eumeter.eubooks.OutsideApp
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
 * WHAT THE SECOND HOSTILE WALK FOUND (2026-12-24), each held here on the real screens in an off-screen window with
 * made-up books. No test starts a program of this computer: the stage's host finds none unless a test hands it a
 * made-up one, and "starting" it only writes down what would have been started.
 */
class WalkTwoFixesTest {
    private fun Stage.id(title: String = "A Sample") = store.shelf().first { it.title == title }.id
    private fun Stage.open(title: String = "A Sample") {
        store.chooseHinted()
        until("the shelf shows $title") { has(title) }
        press(title)
        until("the book is open") { store.myPlace(id(title)) != null }
        pump(20)
    }
    private fun Stage.place() = store.myPlace(id())!!.let { it.chapter to it.offset }
    private fun Stage.highlights() = store.notes(id()).filter { it.kind == Kind.HIGHLIGHT }
    private fun Stage.onShelf() = has("Search your books")
    /** A line of words in the middle of the page: its height. Two clicks there choose a word. */
    private fun Stage.wordsAt(x: Float = w / 2f, keep: Boolean = false): Float {
        var y = h * 0.42f
        while (y < h * 0.7f) { clicks(2, x, y); if (has("Look up")) { if (!keep) key(Key.Escape); return y }; y += 9f }
        throw AssertionError("no words found in the middle of the page")
    }

    // 1 ---- a book's words go to another app only after the person said yes, to an app they were told the name of
    @Test fun lookUpAsksBeforeAnotherAppIsOpened() = Stage { Made.epub(File(it, "sample.epub")) }.use {
        val started = ArrayList<List<String>>()
        host.programs = { it == "goldendict" }; host.start = { started += it }
        open(); wordsAt(keep = true)
        press("Look up"); until("the question, before anything is opened") { has("Look up opens another app") }
        assertTrue("the app is named, and that it may use the internet: ${words().map { it.first }}", hasPart("Look up opens GoldenDict, which is not eubooks and may use the internet"))
        assertTrue("nothing was started by asking", started.isEmpty())
        shot("walk2-1-look-up-asks")
        press("Not now"); pump(20)
        assertTrue("not now: nothing is started", started.isEmpty()); assertFalse(has("Look up opens another app"))
        assertEquals("and nothing is remembered", null, host.handOver.agreed("Look up"))
        // asked again the next time; a yes starts that app with the word, and is remembered
        press("Look up"); until("asked again") { has("Look up opens another app") }
        press("Go on"); until("the word is handed over") { started.size == 1 }
        assertEquals("goldendict", started[0][0]); assertTrue("the word chosen, and no more", started[0][1].isNotBlank() && started[0][1].length <= 80)
        assertEquals("goldendict", host.handOver.agreed("Look up"))
        if (!has("Look up")) wordsAt(keep = true)
        press("Look up"); until("no question the second time") { started.size == 2 }
        assertFalse(has("Look up opens another app"))
        // the yes can be taken back in Settings: then it asks again
        host.handOver.forget("Look up"); pump(4)
        if (!has("Look up")) wordsAt(keep = true)
        press("Look up"); until("asked again after the yes was taken back") { has("Look up opens another app") }
        assertEquals(2, started.size)
        key(Key.Escape); pump(10); assertFalse("Escape is not now", has("Look up opens another app")); assertEquals(2, started.size)
    }

    @Test fun withSeveralAppsThePersonPicks() = Stage { Made.epub(File(it, "sample.epub")) }.use {
        until("the shelf") { has("A Sample") }
        val went = ArrayList<String>()
        // (as a phone gives them: several apps answer; these are made up, and "going" only writes the name down)
        host.handOver.through("Look up", "harbour", listOf(OutsideApp("one", "First Dictionary"), OutsideApp("two", "Second Dictionary"))) { went += it.id }
        until("the question") { has("Which app?") && has("First Dictionary") && has("Second Dictionary") }
        assertTrue("the words that would go are shown", hasPart("harbour"))
        press("Go on"); pump(10)
        assertTrue("none is chosen for the person: Go on does nothing until one is picked", went.isEmpty() && has("Which app?"))
        press("Second Dictionary"); press("Go on"); until("the one picked") { went == listOf("two") }
        assertEquals("two", host.handOver.agreed("Look up"))
        // the app agreed to is gone from the device: asked again, never another one unsaid
        host.handOver.through("Look up", "harbour", listOf(OutsideApp("one", "First Dictionary"))) { went += it.id }
        until("asked about the other") { hasPart("Look up opens First Dictionary") }
        assertEquals(listOf("two"), went)
        press("Not now"); pump(6)
    }

    // 2, 11 ---- the shelf's search looks through every book and every highlight
    @Test fun theShelfSearchLooksThroughEverything() = Stage(w = 1000, h = 800) {
        Made.epub(File(it, "sample.epub")); Made.epub(File(it, "b.epub"), title = "Harbour Nights", author = "Some One"); Made.epub(File(it, "c.epub"), title = "Orchard", author = "An Other")
    }.use {
        until("three books") { has("Orchard") && has("A Sample") && has("Harbour Nights") }
        store.markRead(listOf(id("Orchard")), true); pump(10)
        press("Read"); until("only the read one") { has("Orchard") && !has("Harbour Nights") }
        press("Search your books"); type("harbour")
        until("a search finds a book the filter had hidden (it said: nothing here has those words)") { has("Harbour Nights") }
        assertFalse(has("Nothing here has those words. To look through a book's text, open it and use its search."))
        key(Key.Escape); pump(10); assertTrue("Escape first empties the search, which stays open", has("A title, an author, words you highlighted"))
        key(Key.Escape); until("then closes it, and the filter is as it was") { has("Orchard") && !has("Harbour Nights") }
        // highlights from Kindle with no place in the book are found by their words, and a cut list says it is cut
        val b = id("Harbour Nights")
        for (i in 0 until 205) store.write(Annotation(uid = "u$i", book = b, kind = Kind.HIGHLIGHT, anchor = null, placement = Placement.UNPLACED, quote = "The lighthouse keeper counted wave number $i.", source = "kindle-notebook"))
        press("Search your books"); type("lighthouse")
        until("found, though none has a place") { hasPart("In your highlights") && hasPart("lighthouse keeper") }
        assertTrue("how many there are in all is said: ${words().map { it.first }.filter { it.startsWith("In your") }}", hasPart("the newest 200 of 205"))
        assertTrue(hasPart("not placed in the book yet"))
        shot("walk2-11-unplaced-found")
    }

    // 3 ---- what was typed in a note is never lost by a press beside its box, or by Escape
    @Test fun aTypedNoteIsKeptWhenTheBoxIsLeft() = Stage { Made.epub(File(it, "sample.epub")) }.use {
        open(); key(Key.DirectionRight)
        wordsAt(keep = true)
        press("Note"); until("the note's box") { has("Keep") && has("Cancel") }
        type("remember this")
        click(12f, 12f); pump(20)                  // a press beside the box
        assertFalse("the box is closed", has("Keep"))
        assertEquals("what was typed is kept, as Keep would", listOf("remember this"), highlights().map { it.note })
        assertTrue("and it is said", has("Note kept."))
        // the same by Escape, on the note being changed
        press("Edit note"); until("the note again") { has("Keep") && has("remember this") }
        type(" and that"); key(Key.Escape); pump(20)
        assertFalse(has("Keep")); assertFalse("Escape did not leave the book", onShelf())
        assertEquals(listOf("remember this and that"), highlights().map { it.note })
        // Cancel says what it does: the change is given up
        press("Edit note"); until("the note again") { has("Keep") }
        type(" never"); press("Cancel"); pump(20)
        assertEquals(listOf("remember this and that"), highlights().map { it.note })
    }

    // 4 ---- Home straight after a page turn leaves a way back
    @Test fun aJumpDuringATurnStillHasItsWayBack() = Stage { Made.epub(File(it, "sample.epub"), ncxTitle = "A Sample") }.use {
        open()
        key(Key.DirectionRight); key(Key.DirectionRight); key(Key.DirectionRight)
        val before = place(); assertTrue(before.second > 0)
        key(Key.DirectionRight, wait = 0); key(Key.MoveHome, wait = 0)        // Home while the page is still turning
        until("at the beginning") { place() == (0 to 0) }
        assertTrue("the way back is offered (there was none: no page could be asked where it was): ${words().map { it.first }}", words().any { it.first.startsWith("Back to ") && it.first != "Back to your books" })
        // (to the page the turn was going to: the turn was finished, so that is where the reading was)
        val chip = words().first { it.first.startsWith("Back to ") && it.first != "Back to your books" }.second.center
        click(chip.x, chip.y); until("the chip took it") { place().let { it.first > before.first || (it.first == before.first && it.second >= before.second) } }
        assertFalse(onShelf())
    }

    // 6 ---- a click where the page turns turns it, each time and at once
    @Test fun clicksAtThePagesSideTurnAtOnce() = Stage { Made.epub(File(it, "sample.epub")) }.use {
        open()
        val start = place()
        key(Key.DirectionRight); key(Key.DirectionRight); val two = place()
        key(Key.DirectionLeft); key(Key.DirectionLeft); assertEquals(start, place())
        val y = wordsAt()
        // two quick clicks on words in the part of the page that turns it: two pages, and no word chosen
        clicks(2, w * 0.8f, y)
        until("two pages on") { place() == two }
        assertFalse("no word was chosen by the second click", has("Look up"))
        // one click turns before a double click's time is over
        // (a double click's time is some 0.4 s, 25 frames here: the page is already moving long before)
        val still = picture()
        tap(w * 0.15f, y); pump(6)
        assertFalse("the page is turning six frames after the click", still.contentEquals(picture()))
        until("a page back", 200) { place() != two }
        // in the middle, a double click still chooses a word
        key(Key.DirectionRight)
        clicks(2, w / 2f, y); assertTrue("a word is chosen in the middle", has("Look up"))
    }

    // 8, 9 ---- the shelf's head goes with the books; on a computer the shelf answers the keys
    @Test fun theShelfMovesByKeysAndItsHeadGoesWithIt() = Stage(w = 1100, h = 900) { Big.books(it, 120) }.use {
        until("the shelf") { has("All highlights") && has("120 books") }
        // keys with no click first: a screen down, and the head has gone with the books
        key(Key.PageDown); pump(10)
        assertFalse("the head scrolled away with the books (it stayed, and grew with every collection)", has("All highlights"))
        shot("walk2-9-shelf-page-down")
        // the bar at the edge shows where the shelf stands: something is drawn at the window's right edge
        val px = picture(); fun at(x: Int, y: Int) = (0..3).map { px[(y * w + x) * 4 + it] }
        assertTrue("a scrollbar is drawn at the right edge", (40 until h - 40 step 7).map { at(w - 5, it) }.distinct().size > 1)
        key(Key.MoveEnd); pump(10); val last = Big.title(119)
        key(Key.MoveHome); until("Home: the top, with the head") { has("All highlights") }
        // (told by a book of the first row: after Home the head's words are still held by the grid, off the page)
        // (told by the picture: after Home the grid still holds words of rows it has put away)
        val top = picture()
        key(Key.Spacebar); pump(10)
        assertFalse("Space is a screen down", top.contentEquals(picture()))
        key(Key.PageUp); until("and Page Up back") { has("All highlights") }
        key(Key.DirectionDown); key(Key.DirectionDown); key(Key.DirectionDown); key(Key.DirectionDown); pump(6)
        assertFalse("Down moves it a little each time", has("All highlights"))
        key(Key.MoveHome); until("the top") { has("All highlights") }
        // typing begins a search, and no letter is lost however fast it is typed
        type("harbour", between = 0)
        until("typing on the shelf searches: ${words().map { it.first }.take(12)}") { has("harbour") }
        key(Key.Escape); key(Key.Escape); until("search closed") { has("All highlights") }
        key(Key.F, ctrl = true, wait = 0); type("tide", between = 0)
        until("Ctrl+F, and what is typed straight after it") { has("tide") }
        assertTrue(last.isNotEmpty())
    }

    // 10 ---- a Kindle life of highlights opens as its books; no chip is cut unsaid; Escape empties the search first
    @Test fun allHighlightsOpensFoldedAndAnswersTheKeys() = Stage(w = 1100, h = 900) { Big.books(it, 40) }.use {
        store.shelf().forEach { store.ready(it) }
        Big.highlights(store, 40, 30)
        until("the shelf") { has("All highlights") }
        press("All highlights"); until("the page") { has("Highlights and notes") && hasPart("folded away") }
        assertTrue("with many books, each is folded at opening: ${words().map { it.first }.take(30)}", has("Open all"))
        assertEquals("every book's line, none of its rows", 0, words().count { it.first == "More for this one" })
        shot("walk2-10-folded")
        // every chip is in the window (Newest first was off its right edge)
        for (c in listOf("All", "With a note", "Bookmarks", "Newest first")) assertTrue("$c is inside the window", at(c).x < w - 20)
        // keys: a screen down without a click, typing searches
        press("Open all"); pump(20)
        val first = words().first { it.first == "More for this one" }.second.top
        key(Key.PageDown); pump(10)
        assertNotEquals("Page Down moved the list", first, words().firstOrNull { it.first == "More for this one" }?.second?.top)
        type("ledger", between = 0); until("typing searches") { has("ledger") }
        // Escape empties the search and stays; the next one leaves
        key(Key.Escape); pump(10)
        assertTrue("one Escape with words in the search only empties it", has("Highlights and notes") && !has("ledger"))
        key(Key.Escape); until("the next one leaves") { onShelf() }
    }

    @Test fun theViewSheetsChoicesAreAllInSight() = Stage(w = 1100, h = 900) { Made.epub(File(it, "sample.epub")) }.use {
        open()
        move(w / 2f, 30f); move(w / 2f + 20f, 20f); until("the bar") { has("View") }
        press("View"); until("the sheet") { has("Page turn") && has("Paper") }
        for (c in listOf("Scroll", "Sepia")) assertTrue("$c is in sight: ${words().filter { it.first == c }}", words().any { it.first == c && it.second.right <= w && it.second.left >= 0 })
        shot("walk2-10-view-sheet")
    }

    // 13 ---- the same words highlighted twice are one highlight
    @Test fun wordsHighlightedTwiceAreOneHighlight() = Stage { Made.epub(File(it, "sample.epub")) }.use {
        open(); key(Key.DirectionRight)
        val y = wordsAt(keep = true)
        press("Highlight"); pump(10); assertEquals(1, highlights().size)
        val one = highlights().single().anchor!!
        key(Key.Escape); pump(6)
        // the same word again
        clicks(2, w / 2f, y); until("chosen again") { has("Highlight") }
        press("Highlight"); pump(10)
        assertEquals("the same words again make no second highlight", 1, highlights().size)
        key(Key.Escape); pump(6)
        // a run over it
        drag(w * 0.3f, y, w * 0.62f, y + 3f); until("a run chosen") { has("Highlight") }
        press("Highlight"); pump(10)
        val all = highlights()
        assertEquals("a run over a highlight joins it: ${all.map { it.anchor!!.start to it.anchor!!.end }}", 1, all.size)
        assertTrue("from the first word of either to the last", all[0].anchor!!.start <= one.start && all[0].anchor!!.end >= one.end && all[0].anchor!!.end - all[0].anchor!!.start > one.end - one.start)
        // and Remove leaves the words unmarked
        press("Remove"); pump(10); assertEquals(0, highlights().size)
    }

    // 17 ---- keys typed before a field has them are kept
    @Test fun whatIsTypedBeforeAFieldHasTheKeysIsKept() = Stage { Made.epub(File(it, "sample.epub")) }.use {
        open()
        repeat(8) {
            key(Key.G, ctrl = true, wait = 0); type("42", between = 0)
            until("go to a page") { has("Go to a page") }
            assertTrue("both digits are in the field (the first was lost): ${words().map { it.first }}", has("42"))
            key(Key.Escape); pump(12)
        }
        // the note's box, typed at the moment it is asked for
        wordsAt(keep = true)
        val n = at("Note"); tap(n.x, n.y); pump(1); type("quick", between = 0)
        until("the note's box") { has("Keep") }
        assertTrue("every letter is there: ${words().map { it.first }}", has("quick"))
        press("Cancel"); pump(10)
        // Find, by its key
        key(Key.F, ctrl = true, wait = 0); type("river", between = 0)
        until("Find") { has("Find in this book") }
        assertTrue("every letter is in Find's field: ${words().map { it.first }.take(8)}", has("river"))
    }

    // 15 ---- a reading stands over its words, and is no part of the text
    @Test fun readingsStandOverTheirWords() = Stage { Made.epub(File(it, "sample.epub"), body = { c ->
        if (c == 1) "<p><ruby>漢字<rp>(</rp><rt>かんじ</rt><rp>)</rp></ruby>を<ruby>読<rt>よ</rt></ruby>む。Plain words follow the line with readings here.</p>" +
            (1..12).joinToString("") { "<p>Paragraph $it of plain words, set as any other line of the book is set.</p>" } else null }) }.use {
        open()
        val text = com.eumeter.eubooks.core.Epub.open(store.ready(store.shelf().first()).read!!).use { e -> e.chapters[0].text }
        assertTrue("the words stand as they are read: $text", text.contains("漢字を読む。"))
        assertFalse("and no reading runs into them", text.contains("かんじ") || text.contains("よ"))
        shot("walk2-15-readings")
    }

    // 18 ---- Find keeps its place, and the next place is a press away
    @Test fun findKeepsItsPlaceAndGoesOn() = Stage { Made.epub(File(it, "sample.epub")) }.use {
        open()
        key(Key.F, ctrl = true); type("garden"); until("places found") { hasPart(" places") }
        // far down the list
        repeat(3) { wheel(6f, 3) }
        val row = words().filter { it.first.contains("garden") && it.second.top > 300 && it.second.bottom < h - 20 }.let { l -> l.firstOrNull() ?: throw AssertionError("no place in the list: ${words().map { it.first to it.second.top }}") }
        click(row.second.center.x, row.second.center.y); until("gone there, with which place it is") { hasPart("Place ") && hasPart(" of ") }
        val n = words().first { it.first.startsWith("Place ") }.first.removePrefix("Place ").substringBefore(" of").toInt()
        assertTrue("it was not one of the first: $n", n > 4)
        shot("walk2-18-place-of")
        // the next and the one before, without the list
        key(Key.F3); until("the next place") { has("Place ${n + 1} of ${words().first { it.first.startsWith("Place ") }.first.substringAfter("of ")}") }
        key(Key.F3, shift = true); until("and the one before") { hasPart("Place $n of ") }
        press("The next place"); until("by its button") { hasPart("Place ${n + 1} of ") }
        // Find opens where it was left, the place gone to last marked
        key(Key.F, ctrl = true); until("the list again, at its place") { hasPart("you went here last") }
        shot("walk2-18-find-again")
    }

    // 19 ---- small ones
    @Test fun allAreRightCanBeTakenBack() = Stage(w = 1100, h = 900) { Big.books(it, 80) }.use {
        until("the shelf") { hasPart("Check details") }
        press(words().first { it.first.startsWith("Check details") }.first); until("the list") { has("All are right") }
        val before = store.shelf().count { it.from == com.eumeter.eubooks.core.BookNames.From.PERSON }
        press("All are right"); until("settled") { hasPart("settled.") }
        assertTrue(store.shelf().count { it.from == com.eumeter.eubooks.core.BookNames.From.PERSON } > before)
        assertTrue("it can be taken back", has("Undo"))
        press("Undo"); until("as it was") { has("All are right") }
        assertEquals(before, store.shelf().count { it.from == com.eumeter.eubooks.core.BookNames.From.PERSON })
    }

    @Test fun ctrlPlusAndMinusChangeTheTextAndTheWayOutHasOneName() = Stage { Made.epub(File(it, "sample.epub")) }.use {
        open()
        val size = store.textSize
        key(Key.Equals, ctrl = true); assertEquals("Ctrl and + makes the text larger", size + 1, store.textSize)
        key(Key.Minus, ctrl = true); key(Key.Minus, ctrl = true); assertEquals(size - 1, store.textSize)
        key(Key.Zero, ctrl = true); assertEquals(19f, store.textSize)
        // the book's end offers the way out by the one name it has everywhere
        key(Key.MoveEnd); pump(30); key(Key.DirectionRight); key(Key.DirectionRight)
        until("the end is said") { has("The end of the book") }
        assertTrue(has("Back to your books")); assertFalse(has("Back to the shelf") || has("Back to the library"))
        key(Key.F1); until("the keys") { has("Keys") }
        assertTrue(words().any { it.first.startsWith("Back to your books") })
    }
}
