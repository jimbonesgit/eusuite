package com.eumeter.eubooks.desktop

import androidx.compose.ui.input.key.Key
import com.eumeter.eubooks.Backlog
import com.eumeter.eubooks.Place
import com.eumeter.eubooks.READ_MARK
import com.eumeter.eubooks.Shelved
import com.eumeter.eubooks.core.BookState
import com.eumeter.eubooks.core.Reading.Stand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Jim, 2026-12-27 and 28. THE BOOKS LAST OPENED ARE AT THE SHELF'S FOOT, newest first, the newest larger at the left
 * ("its just history of last opened"): every opened book, finished or not. And A READ BOOK SHOWS IT ON ITS COVER.
 * On the real screens with no window under them, at a computer's width and a phone's; made-up books only.
 */
class ShelfFootTest {
    private fun Stage.ready() { val s = store.shelf(); s.forEach { store.ready(it) }; store.chooseHinted() }
    private fun three(lib: File) { Made.epub(File(lib, "sample.epub")); Made.epub(File(lib, "other.epub"), title = "Another Book", author = "Some One"); Made.epub(File(lib, "third.epub"), title = "Third Thing", author = "No One") }
    private fun Stage.id(title: String) = store.shelf().first { it.title == title }.id
    private fun Stage.onShelf() = until("the shelf again", frames = 3000) { has("Search your books") && has("Third Thing") }
    /** Opens a book from the shelf's own cover (the first place its name stands), turns [pages] on and comes back. */
    private fun Stage.read(title: String, pages: Int) {
        val had = store.myPlace(id(title))?.at
        press(title); until("$title is open") { store.myPlace(id(title))?.at != had && !has("Search your books") }; pump(40)
        repeat(pages) { if (touch) click(w * 0.9f, h / 2f) else key(Key.DirectionRight) }
        key(Key.Escape); pump(20); if (!has("Search your books")) key(Key.Escape)
        onShelf(); pump(20)
    }
    private fun Stage.behind() = words().filter { it.first.endsWith(", opened before") }.map { it.first.substringBefore(", opened") }
    private fun b(id: String) = Shelved(File(id), id, id.uppercase(), emptyList(), null)
    private fun p(id: String, at: Long) = id to Place(id, 0, 0, 0, at, "d", "D")

    @Test fun everyOpenedBookNewestFirstAndNoOther() {
        val books = ('a'..'m').map { b(it.toString()) }
        assertEquals("nothing opened: nothing there", emptyList<String>(), Backlog.of(books, emptyMap()).map { it.first.id })
        val places = mapOf(p("c", 30), p("a", 50), p("k", 40), p("b", 10), p("d", 9), p("e", 8), p("f", 7), p("g", 6), p("h", 5), p("i", 4), p("j", 3), p("gone", 99))
        assertEquals(listOf("a", "k", "c", "b", "d", "e", "f", "g", "h", "i", "j"), Backlog.of(books, places).map { it.first.id })
    }

    @Test fun onAComputerTheLastOpenedIsLargerAtTheLeftAndReadBooksStay() = Stage(w = 1100, h = 800) { three(it) }.use {
        ready(); onShelf()
        assertFalse("no book opened yet: no row", has(Backlog.LAST))
        read("A Sample", 4); read("Another Book", 1)
        val last = words().first { it.first == Backlog.LAST }.second; val covers = words().filter { it.first == "Third Thing" }.map { it.second }
        assertTrue("at the foot, under every cover: $last", last.top > h - 120 && covers.all { it.bottom < last.top })
        val name = words().last { it.first == "Another Book" }.second; val behind = words().first { it.first == "A Sample, opened before" }.second
        assertTrue("the newest's name beside it, the one before after it, smaller: $name $behind", name.top > h - 120 && behind.left > name.right && behind.height < 70f && behind.bottom <= h)
        assertEquals("a book never opened is not in the row", listOf("A Sample"), behind())
        // marked as read: it stays, in the same order
        store.markRead(listOf(id("Another Book")), true); pump(30)
        assertEquals(Stand.READ, store.stand(id("Another Book"), store.myPlace(id("Another Book"))))
        assertTrue("${words().map { it.first }}", words().last { it.first == "Another Book" }.second.top > h - 120); assertEquals(listOf("A Sample"), behind())
        shot("foot-1-computer")
        // a press on one after the first opens that book where it was left, and it is the first now
        val at = store.myPlace(id("A Sample"))!!
        press("A Sample, opened before"); until("it opens") { !has("Search your books") }; pump(40)
        assertEquals(at.chapter to at.offset, store.myPlace(id("A Sample"))!!.let { it.chapter to it.offset })
        key(Key.Escape); onShelf(); pump(20)
        assertEquals(listOf("Another Book"), behind())
        read("Third Thing", 0)
        assertEquals(listOf("A Sample", "Another Book"), behind()); shot("foot-2-computer-three")
    }

    @Test fun onAPhoneItIsAtTheThumbAndGivesWayToTheKeyboard() = Stage(w = 412, h = 892, touch = true) { three(it) }.use {
        ready(); onShelf()
        read("A Sample", 4); read("Another Book", 1); read("Third Thing", 1)
        val last = words().first { it.first == Backlog.LAST }.second
        assertTrue("at the foot: $last", last.top > h - 120 && last.left < 120)
        assertEquals("newest first", listOf("Another Book", "A Sample"), behind())
        assertEquals("how far it is, said once: ${words().map { it.first }}", 1, words().count { it.first.endsWith("%") && it.second.top > h - 120 && !it.first.contains("Last opened") })
        assertTrue("all of it on the screen", words().filter { it.first.endsWith(", opened before") }.all { it.second.right <= w && it.second.bottom <= h })
        shot("foot-3-phone")
        press("Search your books"); pump(30)
        assertFalse("not while a search is open", has(Backlog.LAST)); shot("foot-4-phone-search")
    }

    @Test fun manyOpenedBooksScrollSideways() = Stage(w = 412, h = 892, touch = true) { lib -> repeat(14) { Made.epub(File(lib, "b$it.epub"), title = "Book number $it", author = "Some One", chapters = 1, paragraphs = 3) } }.use {
        ready(); until("the shelf", frames = 3000) { has("Search your books") && has("Book number 13") }
        // (opened as the app does, a moment apart; the row reads the same places)
        for (i in 0 until 14) { store.shelf().first { it.title == "Book number $i" }.let { store.savePlace(it.id, 0, 0, 0) }; Thread.sleep(3) }
        // (the shelf reads the places again when a book is left)
        press("Book number 13"); until("open") { !has("Search your books") }; pump(40); key(Key.Escape); pump(20); if (!has("Search your books")) key(Key.Escape)
        until("the row", frames = 3000) { has(Backlog.LAST) }; pump(30)
        assertEquals("Book number 12", behind().first()); assertFalse("the oldest is off the edge", "Book number 0" in behind())
        val y = words().first { it.first == Backlog.LAST }.second.center.y
        repeat(6) { drag(w - 40f, y, 40f, y) }; pump(60)
        assertTrue("reached by a finger along the row: ${behind()}", "Book number 0" in behind()); shot("foot-5-phone-many")
    }

    @Test fun onAPhoneOnItsSideItIsLowAndTheShelfKeepsItsRoom() = Stage(w = 892, h = 412, touch = true) { three(it) }.use {
        ready(); onShelf()
        read("A Sample", 4); read("Another Book", 1)
        val last = words().first { it.first == Backlog.LAST }.second; val cover = words().first { it.first == "Third Thing" }.second
        assertTrue("the row takes less than a quarter of the height: $last", last.top > h * 0.78f)
        assertTrue("and the covers are over it: $cover", cover.top < last.top)
        shot("foot-6-phone-side")
    }

    @Test fun aReadBookWearsItOnItsCoverAndInTheList() = Stage(w = 1100, h = 800) { three(it) }.use {
        ready(); onShelf()
        assertEquals("nothing is read", 0, tagged(READ_MARK).size)
        val o = at("Another Book"); rightClick(o.x, o.y); press("Mark as read"); pump(30)
        val tick = tagged(READ_MARK).single(); val name = words().first { it.first == "Another Book" }.second
        assertTrue("on that book's cover, at its corner: $tick $name", tick.top < name.top && tick.left > name.center.x && tick.left < name.right + 60 && tick.width <= 24f)
        assertEquals(Stand.READ, store.stand(id("Another Book"), null))
        shot("read-1-covers")
        store.chooseShelfList(true); pump(30)
        assertEquals("in the list too", 1, tagged(READ_MARK).size); shot("read-2-list")
        store.chooseShelfList(false); pump(30)
        rightClick(o.x, o.y); press("Mark as unread"); pump(30)
        assertEquals("unread again: no mark", 0, tagged(READ_MARK).size)
    }
}
