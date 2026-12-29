package com.eumeter.eubooks.desktop

import androidx.compose.ui.input.key.Key
import com.eumeter.eubooks.Paper
import com.eumeter.eubooks.ShelfOrder
import com.eumeter.eubooks.Store
import com.eumeter.eubooks.core.Kind
import com.eumeter.eubooks.core.Reading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A PERSON WITH YEARS OF BOOKS (Jim, 2026-12-23: "manage big amounts of books … highlights coherently and
 * intuitively"): 300 made-up books and 3,000 made-up highlights on the real screens, with no window under them. Every
 * way in and out of a book, finding a book, finding a highlight across books, dealing with many at once. A picture of
 * each step goes to EUBOOKS_SHOTS when set, to be looked at.
 */
class BigLibraryWalkTest {
    private fun Stage.ready() { val s = store.shelf(); s.forEach { store.ready(it) }; store.chooseHinted() }

    @Test fun theShelfOfThreeHundred() = Stage(w = 1100, h = 900) { Big.books(it, 300) }.use {
        ready()
        until("the shelf is there") { has("300 books") }
        shot("big-1-shelf")
        assertTrue("the filters stand over the shelf: ${words().map { it.first }.take(30)}", has("All") && has("Unread") && has("Reading") && has("Read"))
        // names that came in badly are counted, and put right in a row
        val doubtful = words().first { it.first.startsWith("Check details") }.first
        assertTrue(doubtful, doubtful.substringAfter("· ").toInt() >= 16)
        press(doubtful); until("the list of doubtful names") { has("Names eubooks is not sure of. What you write stays yours.") }
        shot("big-2-check-details")
        assertTrue(hasPart("is a leftover word") || hasPart("The file's own title is")); assertTrue(has("All are right"))
        assertFalse("capitals already put right are not asked about", hasPart("The file writes it"))
        key(Key.Escape); until("back on the shelf") { has("300 books") }
        // nothing was opened: no row at the foot, no percent anywhere
        assertFalse(has("Last opened")); assertFalse(words().any { it.first.endsWith("%") })
        // finding a book: by words of its title or author
        press("Search your books"); pump(10)
        val sought = Regex("[A-Za-z]{5,}").find(Big.title(40))!!.value.lowercase() + " " + Big.author(40).substringAfterLast(' ').lowercase()
        type(sought); pump(40)
        shot("big-3-search")
        assertFalse("the count gives way to what was found", has("300 books"))
        assertTrue("every letter typed arrived in the field: ${words().map { it.first }.take(8)}", has(sought))
        assertTrue("found by a word of its title and its author's name ($sought): ${words().map { it.first }.take(12)}", hasPart(Big.author(40)))
        // (Escape with words in the search empties it; the next one closes it)
        key(Key.Escape); pump(6); assertTrue("one Escape only emptied the search", has("Close search") && !has(sought))
        key(Key.Escape); until("the search is closed") { has("300 books") }
        // a list, by author
        store.chooseShelfList(true); store.chooseOrder(ShelfOrder.AUTHOR); pump(40); shot("big-4-list-by-author")
        store.chooseShelfList(false); store.chooseOrder(ShelfOrder.READ); pump(30)
        // marking many as read at once: pick one from its menu, the rest by clicks, then one action
        val first = store.shelf().maxBy { it.file.lastModified() }
        rightClick(at(first.title).x, at(first.title).y - 60f); press("Select")
        assertTrue("picking: ${words().map { it.first }.take(12)}", has("Mark as read"))
        shot("big-5-picking")
        press("More"); press("Select all shown"); press("Mark as read")
        assertEquals(300, store.shelf().count { store.stand(it.id, null) == Reading.Stand.READ })
        press("Read"); pump(20); assertTrue("all of them are read: ${words().map { it.first }.take(12)}", has("300 of 300 books")); shot("big-6-read")
        press("Unread"); pump(20); assertTrue(has("No unread books."))
        press("All"); pump(20)
    }

    @Test fun threeThousandHighlightsInOnePlace() = Stage(w = 1100, h = 900) { Big.books(it, 120) }.use {
        ready()
        val made = Big.highlights(store, 100, 30)
        assertEquals(3000, made)
        until("the shelf is there") { has("120 books") }
        press("All highlights")
        until("the page of all highlights") { hasPart("3000 in 100 books") }
        shot("big-7-all-highlights")
        // narrowed: by colour, to notes, by words
        press("Blue"); until("only the blue ones") { hasPart(" of 3000") }; shot("big-8-blue")
        press("All"); press("With a note"); until("only those with a note") { hasPart(" of 3000") }
        val notes = words().first { it.first.endsWith(" of 3000") }.first.substringBefore(" of").toInt()
        assertEquals(store.allNotes().count { it.note.isNotBlank() }, notes)
        press("All"); pump(10)
        // a hundred books: folded, they are a list of books with their counts; newest first, one list
        // (with so many books the page opened folded: the second walk)
        assertTrue(hasPart("folded away")); shot("big-8b-folded")
        press("Open all"); pump(10); assertFalse(hasPart("folded away"))
        press("Newest first"); pump(20); assertFalse(has("Fold all")); shot("big-8c-newest-first")
        press("Newest first"); pump(10)
        press("Words in a highlight, a note, a book's name"); type("orchard winter"); until("found by its words") { hasPart(" of 3000") }
        shot("big-9-found")
        // out to the book at that place, and back to where one was
        val before = words().first { it.first.endsWith(" of 3000") }.first
        val row = words().first { it.first.contains("orchard", true) && it.first.contains("winter", true) && it.second.top > 180f }
        click(row.second.center.x, row.second.center.y)
        until("the book opened at the highlight") { !hasPart(" of 3000") && !has("Search your books") }
        shot("big-10-book-at-highlight")
        key(Key.Escape); until("back among the highlights, as left: $before") { has(before) }
        // many at once: everything shown, removed and brought back
        val shown = before.substringBefore(" of").toInt()
        val (x, y) = row.second.center.let { it.x to it.y }
        drag(x, y, x, y, hold = 70, steps = 1); shot("big-10b-held"); assertTrue("a hold picks: ${words().map { it.first }.take(40)}", has("Select all shown") || has("More"))
        press("More"); press("Select all shown"); shot("big-11-picked")
        press("Remove"); until("removed, with the way back") { has("Undo") }
        assertEquals(3000 - shown, store.allNotes().size); shot("big-12-removed")
        press("Undo"); until("all back") { store.allNotes().size == 3000 }; until("and written") { store.board.busy == null }
        assertEquals("kept for a store opened afresh", 3000, Store(host, "test").allNotes().size)
    }

    @Test fun theViewOfAPage() = Stage(w = 1100, h = 900) { Made.epub(File(it, "sample.epub")) }.use {
        ready()
        until("the shelf") { has("A Sample") }; press("A Sample"); until("open") { store.myPlace(store.shelf().single().id) != null }
        key(Key.DirectionRight); key(Key.DirectionRight)
        if (!has("View")) click(w / 2f, h / 2f)
        shot("view-1-bar")
        press("View"); until("the view's choices") { has("Typeface") && has("Paper") && has("Shown while reading") }
        shot("view-2-choices")
        store.view.choosePaper(Paper.SEPIA); store.view.chooseWeight(com.eumeter.eubooks.Weight.MEDIUM); store.view.chooseIndent(com.eumeter.eubooks.Indent.SMALL); store.view.chooseParaGap(com.eumeter.eubooks.ParaGap.NONE); pump(10)
        shot("view-2b-sample-follows")
        press("Save this view"); press("A name for it"); type("Evening"); press("Save"); pump(10)
        assertEquals(listOf("Evening"), store.view.presets); assertTrue(store.view.isPreset("Evening"))
        store.view.chooseShow("showChapter", true); store.view.chooseShow("showClock", true); store.view.chooseShow("showPageOf", true)
        key(Key.Escape); pump(60); shot("view-3-sepia-page")
        assertEquals("kept", Paper.SEPIA, Store(host, "test").view.paper)
        // the place is kept through all of it
        val place = store.myPlace(store.shelf().single().id)!!
        assertTrue(place.offset > 0)
        store.view.choosePaper(Paper.BLACK); store.view.chooseDim(0.3f); pump(30); shot("view-4-black-dimmed")
        store.view.usePreset("Evening"); pump(30); assertEquals(Paper.SEPIA, store.view.paper)
        // contents: where one is, marked
        key(Key.L, ctrl = true); until("contents, made from the headings of a book that brings none") { has("You are here") && has("Chapter 3") && hasPart("brings no list of contents") }; shot("view-5-contents")
        key(Key.Escape)
        // go to: how far through
        key(Key.G, ctrl = true); until("go to") { has("Go") }; press("How far through, as in 40"); type("50"); press("Go"); pump(60)
        assertTrue("half way: ${store.myPlace(store.shelf().single().id)}", store.myPlace(store.shelf().single().id)!!.percent in 45..55)
        // fade and slide turn as the curl does
        for (t in listOf(com.eumeter.eubooks.TurnStyle.FADE, com.eumeter.eubooks.TurnStyle.SLIDE)) {
            store.chooseTurn(t); pump(10); val at = store.myPlace(store.shelf().single().id)!!.let { it.chapter to it.offset }
            key(Key.DirectionRight); assertTrue("$t turned", store.myPlace(store.shelf().single().id)!!.let { it.chapter to it.offset } != at)
        }
    }

    /** The same walk on a screen the size of a phone's, by finger: taps, holds, no mouse and no keys but Back. */
    @Test fun onAPhoneSizedScreenByFinger() = Stage(w = 412, h = 892, touch = true) { Big.books(it, 60) }.use {
        ready()
        assertEquals(200, Big.highlights(store, 20, 10))
        until("the shelf is there") { has("60 books") }
        shot("phone-1-shelf")
        // a hold on a book: its menu
        val first = store.shelf().maxBy { it.file.lastModified() }
        val t = at(first.title); drag(t.x, t.y, t.x, t.y, hold = 70, steps = 1)
        assertTrue("a hold on a book opens its menu: ${words().map { it.first }.takeLast(12)}", has("Mark as read") && has("About this book") && has("Select"))
        shot("phone-2-book-menu")
        press("About this book"); until("the book's page") { has("Edit details") }; shot("phone-3-about")
        key(Key.Escape); until("the shelf again") { has("60 books") }
        // every highlight of every book
        press("All highlights"); until("the page of all highlights") { hasPart("200 in 20 books") }; shot("phone-4-all-highlights")
        assertTrue("twenty books: folded at opening", hasPart("folded away")); shot("phone-4b-folded")
        key(Key.Escape); until("the shelf again") { has("60 books") }
        // into a book: a tap in the middle brings the bar with the way back, and puts it away
        press(first.title); until("the book is open") { store.myPlace(first.id) != null }; pump(20)
        click(w / 2f, h / 2f)
        assertTrue("the bar at a tap in the middle: ${words().map { it.first }}", has("Contents") && has("Back"))
        shot("phone-5-open")
        click(w / 2f, h / 2f); val shown = has("Contents"); click(w / 2f, h / 2f); assertNotEquals("a tap in the middle shows or hides the bar", shown, has("Contents"))
        if (has("Contents")) click(w / 2f, h / 2f)
        // taps at the edges turn; a tap makes nothing
        val at0 = store.myPlace(first.id)!!.let { it.chapter to it.offset }
        click(w - 20f, h / 2f, wait = 60); val at1 = store.myPlace(first.id)!!.let { it.chapter to it.offset }
        assertNotEquals("a tap at the right edge turned the page", at0, at1)
        click(20f, h / 2f, wait = 60); assertEquals(at0, store.myPlace(first.id)!!.let { it.chapter to it.offset })
        assertEquals("taps made nothing", 0, store.notes(first.id).size)
        // a word held is chosen; only Highlight makes one; a tap on it offers Remove
        var y = h * 0.3f
        while (y < h * 0.75f) { drag(w * 0.5f, y, w * 0.5f, y, hold = 70, steps = 1); if (has("Highlight")) break; y += 22f }
        assertTrue("a held word is chosen, with its menu: ${words().map { it.first }}", has("Highlight") && has("Look up"))
        shot("phone-6-chosen")
        assertEquals("choosing makes nothing", 0, store.notes(first.id).size)
        press("Highlight"); assertEquals(1, store.notes(first.id).size)
        click(w / 2f, h * 0.9f); click(w * 0.5f, y); assertTrue("a tap on a highlight opens its menu: ${words().map { it.first }}", has("Remove"))
        press("Remove"); assertEquals(0, store.notes(first.id).size); assertTrue(has("Undo"))
        // how it reads
        pump(250)
        if (!has("View")) click(w / 2f, h * 0.9f)
        if (!has("View")) click(w / 2f, h * 0.9f)
        shot("phone-7-bar")
        press("View"); until("the view's choices") { has("Typeface") && has("Paper") }; shot("phone-8-view")
        key(Key.Escape); key(Key.Escape); until("the shelf again") { has("60 books") }
        assertTrue("the book just looked into is the first at the foot", has("Last opened"))
    }

    @Test fun anOpenedBookIsBeingReadAndSaysHowFar() = Stage { Made.epub(File(it, "sample.epub")); Made.epub(File(it, "other.epub"), title = "Another Book", author = "Some One") }.use {
        ready()
        until("the shelf") { has("A Sample") }
        press("A Sample"); until("open") { store.myPlace(store.shelf().first { it.title == "A Sample" }.id) != null }
        repeat(6) { key(Key.DirectionRight) }
        key(Key.Escape); until("the shelf again") { has("Another Book") }
        assertTrue("it says how far it is: ${words().map { it.first }}", words().any { it.first.endsWith("%") })
        shot("reading-1-go-on")
        press("Reading"); pump(20); assertFalse(has("Another Book")); assertTrue(has("A Sample")); press("All"); pump(20)
        assertFalse("nothing judges whether that was reading", has("Not reading this"))
        // by the person's word: read, with the place untouched
        val id = store.shelf().first { it.title == "A Sample" }.id; val place = store.myPlace(id)
        store.markRead(listOf(id), true); pump(20)
        assertTrue(has("Read")); assertEquals(place, store.myPlace(id))
        assertEquals(Reading.Stand.READ, Store(host, "test").stand(id, place))
        // unread by the person's word, until it is opened again
        store.markRead(listOf(id), false); pump(20); assertEquals(Reading.Stand.UNREAD, store.stand(id, store.myPlace(id)))
        press("A Sample"); pump(40); key(Key.DirectionRight); key(Key.Escape); until("the shelf again") { has("Another Book") }
        assertEquals(Reading.Stand.READING, store.stand(id, store.myPlace(id)))
    }
}
