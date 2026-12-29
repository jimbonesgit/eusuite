package com.eumeter.eubooks.desktop

import androidx.compose.ui.input.key.Key
import com.eumeter.eubooks.Store
import com.eumeter.eubooks.TurnStyle
import com.eumeter.eubooks.core.Annotation
import com.eumeter.eubooks.core.BookState
import com.eumeter.eubooks.core.Kind
import com.eumeter.eubooks.core.Placement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * WHAT THE FIRST HOSTILE WALK LEFT, held in the real window with made-up books: the column read without pages keeps
 * its line; two thousand books said at once are one writing; a book read from the right has its contents, its bar and
 * its small words on the right sides; a PDF read as its pages turns by the phone's volume keys and takes a highlight
 * that had no place.
 */
class LeftoversTest {
    private fun Stage.id(title: String = "A Sample") = store.shelf().first { it.title == title }.id
    private fun Stage.open(title: String = "A Sample") {
        store.chooseHinted()
        until("the shelf shows $title") { has(title) }
        press(title)
        until("the book is open", 1500) { store.myPlace(id(title)) != null }
        pump(20)
    }
    private fun Stage.place(title: String = "A Sample") = store.myPlace(id(title))!!.let { it.chapter to it.offset }

    @Test fun theColumnKeepsItsLine() = Stage { Made.epub(File(it, "sample.epub")) }.use {
        store.chooseTurn(TurnStyle.SCROLL)
        open()
        val text = com.eumeter.eubooks.core.Epub.open(File(lib, "sample.epub")).use { it.chapters[0].text }
        repeat(4) { key(Key.DirectionDown) }
        until("the line at the top is kept once the column rests") { place().second > 0 }; pump(40)
        val line = place()
        assertEquals(0, line.first)
        // a line inside a paragraph, not a paragraph's (or a stretch's) first letter: the place is as fine as a line
        repeat(3) { if (text[place().second - 1] == '\n') { key(Key.DirectionDown); pump(40) } }
        val here = place()
        assertNotEquals("the place kept is a line within a paragraph (at ${here.second})", '\n', text[here.second - 1])
        // laid out again at another size: the same line, not the top of whatever stretch held it
        store.chooseTextSize(24f); pump(120)
        // (the line holding that letter: at another size the line begins a few words earlier)
        val larger = place()
        assertTrue("the same line after the text was made larger: $here, then $larger", larger.first == 0 && larger.second <= here.second && here.second - larger.second < 90 && '\n' !in text.substring(larger.second, here.second))
        // left and opened again: the same line
        key(Key.Escape); until("the shelf") { has("Search your books") }
        assertEquals(larger, place())
        press("A Sample"); pump(120)
        assertEquals("opened again at that line, and resting there", larger, place())
        assertEquals("and for a store opened afresh", larger.second, Store(host, "test").myPlace(id())!!.offset)
    }

    /**
     * A KEY PRESSED STRAIGHT AFTER A BOOK OPENS IS THE BOOK'S (Ctrl+L did nothing once in a full run, under load). The
     * book is opened and Ctrl+L pressed in the same breath, forty times, while other threads keep the machine busy.
     */
    @Test fun aKeyStraightAfterOpeningIsTheBooks() {
        fun lostOf(times: Int): Int = Stage { Made.epub(File(it, "sample.epub"), ncxTitle = "A Sample") }.use {
            store.chooseHinted()
            val busy = java.util.concurrent.atomic.AtomicBoolean(true)
            val hogs = List(Runtime.getRuntime().availableProcessors()) { Thread { var x = 0L; while (busy.get()) x += System.nanoTime() % 7 }.apply { isDaemon = true; start() } }
            try {
                var lost = 0
                repeat(times) { i ->
                    until("the shelf ($i)") { has("A Sample") && has("Search your books") }
                    press("A Sample"); until("the book, on its page ($i)", 1500) { !has("Search your books") && !has("A Sample") }
                    key(Key.L, ctrl = true, wait = 12)
                    if (!has("Chapter 3")) lost++ else key(Key.Escape, wait = 6)
                    key(Key.Escape, wait = 6)
                }
                lost
            } finally { busy.set(false); hogs.forEach { it.join(500) } }
        }
        assertEquals("Ctrl+L straight after opening opened Contents every time", 0, lostOf(40))
    }

    @Test fun twoThousandBooksSaidAtOnceAreOneWriting() = Stage { }.use {
        val ids = (1..2000).map { "book-%04d".format(it) }
        var t = System.nanoTime()
        store.markRead(ids, true)
        val together = (System.nanoTime() - t) / 1_000_000
        assertTrue(ids.all { store.stateOf(it)[BookState.READ]?.value == "read" })
        assertEquals("one journal, a row a book", 2000, File(data, "state").listFiles()!!.single().readLines().size)
        // one by one (what a person's own presses are): each is written before the call returns, and none reads the journal again
        t = System.nanoTime()
        for (i in ids) store.say(i, BookState.READING, "on")
        val oneByOne = (System.nanoTime() - t) / 1_000_000
        // into a collection, and out of the undo
        t = System.nanoTime()
        val c = store.makeCollection("Many")!!; store.collect(ids, c, true); store.putRead(ids.associateWith { "" })
        val more = (System.nanoTime() - t) / 1_000_000
        println("eubooks say, 2,000 books: marked read together ${together} ms; said one by one ${oneByOne} ms; a collection and an undo ${more} ms")
        assertTrue("2,000 books marked read in $together ms", together < 1500)
        assertTrue("2,000 words one by one in $oneByOne ms", oneByOne < 20_000)
        assertTrue(ids.all { store.inCollection(it, c) && store.stateOf(it)[BookState.READ]?.value == "" && store.stateOf(it)[BookState.READING]?.value == "on" })
        // what is held in memory is what is on the disk: a store opened afresh says the same
        val fresh = Store(host, "test")
        assertTrue(ids.all { fresh.inCollection(it, c) && fresh.stateOf(it)[BookState.READ]?.value == "" && fresh.stateOf(it)[BookState.READING]?.value == "on" })
        // a word said twice in the same moment still stands in order: the later one wins
        store.sayAll(listOf(Triple("book-0001", BookState.READ, "read"), Triple("book-0001", BookState.READ, "unread")))
        assertEquals("unread", store.stateOf("book-0001")[BookState.READ]!!.value); assertEquals("unread", Store(host, "test").stateOf("book-0001")[BookState.READ]!!.value)
    }

    @Test fun aBookReadFromTheRightHasItsSidesTheOtherWay() {
        fun sides(rtl: Boolean): Triple<Float, Float, Float> = Stage(w = 900, h = 800) { Made.epub(File(it, "sample.epub"), rtl = rtl, ncxTitle = "A Sample") }.use {
            open()
            click(w / 2f, h / 2f); until("the bar") { has("Contents") }
            // the bar's line through the book: how far is said at its end, which is the left in a book read from the right
            val pct = words().first { it.first == "Start" || it.first.endsWith("%") }.second.center.x
            key(Key.L, ctrl = true); until("contents") { has("Chapter 3") }
            val row = words().first { it.first == "Chapter 3" }.second
            if (rtl) shot("rtl-contents")
            press("Chapter 3"); until("at chapter 3") { place().first == 2 }
            assertTrue("the way back is offered", words().any { it.first.startsWith("Back to ") && it.first != "Back to your books" })
            if (rtl) shot("rtl-back-chip")
            val chip = words().first { it.first.startsWith("Back to ") && it.first != "Back to your books" }.second
            assertEquals("the chip stands in the middle either way", w / 2f, chip.center.x, 60f)
            Triple(pct, row.left, row.right)
        }
        val ltr = sides(false); val rtl = sides(true)
        assertTrue("how far is said at the right of the bar in a book read from the left: ${ltr.first}", ltr.first > 450f)
        assertTrue("and at the left in one read from the right: ${rtl.first}", rtl.first < 450f)
        assertTrue("its contents start at the left: $ltr", ltr.second < 30f && ltr.third < 870f)
        assertTrue("and at the right in a book read from the right: $rtl", rtl.third > 870f && rtl.second > ltr.second + 10f)
    }

    @Test fun aPdfTurnsByTheVolumeKeysAndTakesAHighlightWithoutAPlace() = Stage(w = 1000, h = 800) { PdfFixtures.typeset(File(it, "On the Keeping of Lights.pdf")) }.use {
        store.chooseHinted()
        until("the shelf") { has("On the Keeping of Lights") }
        val id = store.shelf().single().id
        // THE VOLUME KEYS, through the host's hook as the phone's activity calls it
        assertNull("no book open: the keys are the phone's", host.volumeKeys)
        press("On the Keeping of Lights"); until("the PDF is open", 1500) { store.myPlace(id) != null && host.volumeKeys != null }; pump(40)
        // (the page's turn is drawn before the next key is heard, as with any book)
        val p0 = store.myPlace(id)!!.let { it.chapter to it.offset }
        host.volumeKeys!!.invoke(true); until("the lower key turned a page on", 600) { store.myPlace(id)!!.let { it.chapter to it.offset } != p0 }; pump(90)
        val p1 = store.myPlace(id)!!.let { it.chapter to it.offset }
        host.volumeKeys!!.invoke(true); until("and another", 600) { store.myPlace(id)!!.let { it.chapter to it.offset } != p1 }; pump(90)
        host.volumeKeys!!.invoke(false); until("the upper key turned back", 600) { store.myPlace(id)!!.let { it.chapter to it.offset } == p1 }; pump(90)
        // with a list over the page the keys are the phone's again
        key(Key.F, ctrl = true); until("find") { has("Find in this book") }
        assertNull("a list is open: the volume keys change the volume", host.volumeKeys)
        key(Key.Escape); pump(20); assertNotNull(host.volumeKeys)
        // switched off in View: never taken
        store.view.chooseVolumeTurns(false); pump(20); assertNull(host.volumeKeys); store.view.chooseVolumeTurns(true); pump(20)
        key(Key.Escape); until("the shelf") { has("Search your books") }
        assertNull(host.volumeKeys)

        // A HIGHLIGHT WITHOUT A PLACE (it came from Kindle): found by the person in the book made of the PDF
        store.write(Annotation(uid = "k1", book = id, kind = Kind.HIGHLIGHT, anchor = null, placement = Placement.UNPLACED, quote = "A chapter about the lamps, part 2", colour = "yellow", source = "kindle-clippings"))
        press("All highlights"); until("the page of all highlights") { hasPart("A chapter about the lamps") }
        press("More for this one"); until("the row's menu") { has("Find its place") }
        press("Find its place"); until("the book, with Find on the highlight's words", 1500) { has("Find its place") && words().count { it.first.contains("chapter about the lamps", true) } >= 2 }
        shot("pdf-find-its-place")
        val hit = words().filter { it.first.contains("chapter about the lamps", true) && !it.first.startsWith("Press the place") }.maxBy { it.second.top }
        click(hit.second.center.x, hit.second.center.y); pump(60)
        val a = store.notes(id).single()
        assertEquals("placed by the person's own press", Placement.PLACED, a.placement)
        assertTrue("in the book, at its words: ${a.anchor}", a.anchor != null && a.anchor!!.exact.contains("chapter about the lamps", true))
        assertFalse("the list is closed and the page is shown", has("Find its place"))
        // and from the book's own list, a row that stands nowhere offers the same
        store.write(Annotation(uid = "k2", book = id, kind = Kind.HIGHLIGHT, anchor = null, placement = Placement.UNPLACED, quote = "Preface", colour = "yellow", source = "kindle-clippings")); pump(30)
        // (the highlight just placed has its own bar on its page, at the foot: Escape lets go of it; then a click shows the bar)
        assertTrue("the highlight just placed has its bar", has("Remove")); key(Key.Escape); pump(20)
        var tries = 0; while (!has("Highlights") && tries++ < 4) click(w / 2f, h * 0.92f)
        until("the bar") { has("Highlights") }
        press("Highlights"); until("its list, with the one that has no place") { has("Not placed in this copy yet. Its menu has Find its place.") }
        press("More for this one", words().count { it.first == "More for this one" } - 1); until("the row's menu") { has("Find its place") }
        shot("pdf-notes-find-its-place")
        press("Find its place"); until("Find, on its words") { hasPart("Press the place where these words stand") && words().count { it.first.contains("Preface") } >= 2 }
        val hit2 = words().filter { it.first.contains("Preface") && !it.first.startsWith("Press the place") && it.first != "Preface" || it.first.contains("Preface") && it.second.top > 200f }.maxBy { it.second.top }
        click(hit2.second.center.x, hit2.second.center.y); pump(60)
        assertEquals(Placement.PLACED, store.notes(id).first { it.uid == "k2" }.placement)
    }
}
