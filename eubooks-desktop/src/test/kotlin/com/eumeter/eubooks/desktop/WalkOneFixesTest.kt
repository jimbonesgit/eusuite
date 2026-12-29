package com.eumeter.eubooks.desktop

import androidx.compose.ui.input.key.Key
import com.eumeter.eubooks.Store
import com.eumeter.eubooks.TurnStyle
import com.eumeter.eubooks.core.Anchor
import com.eumeter.eubooks.core.Annotation
import com.eumeter.eubooks.core.Kind
import com.eumeter.eubooks.core.Placement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * WHAT A HOSTILE WALK OF EUBOOKS FOUND (2026-12-24), each held here with the real screens in an off-screen window and
 * made-up books: the place is never lost after a jump; Escape closes what is on top and nothing more; "Select all" means
 * the books shown; a highlight is on the disk the moment it is made, proved by a program ended right after; a book read
 * as one column answers its keys; collections and series; a highlight without a place is given one by the person.
 */
class WalkOneFixesTest {
    private fun Stage.id() = store.shelf().first { it.title == "A Sample" }.id
    private fun Stage.open(title: String = "A Sample") {
        store.chooseHinted()
        until("the shelf shows $title") { has(title) }
        press(title)
        until("the book is open") { store.myPlace(id()) != null }
        pump(20)
    }
    private fun Stage.place() = store.myPlace(id())!!.let { it.chapter to it.offset }
    private fun Stage.highlights() = store.notes(id()).filter { it.kind == Kind.HIGHLIGHT }
    private fun Stage.onShelf() = has("Search your books")
    private fun Stage.wordsAt(x: Float = w / 2f): Float {
        var y = h * 0.42f
        while (y < h * 0.7f) { clicks(2, x, y); if (has("Look up")) { key(Key.Escape); return y }; y += 9f }
        throw AssertionError("no words found in the middle of the page")
    }

    @Test fun thePlaceIsKeptAfterAJump() = Stage { Made.epub(File(it, "sample.epub"), ncxTitle = "A Sample") }.use {
        open()
        key(Key.DirectionRight); key(Key.DirectionRight)
        val before = place(); assertEquals(0, before.first); assertTrue(before.second > 0)
        fun chip() = words().firstOrNull { it.first.startsWith("Back to ") && it.first != "Back to your books" }
        // a jump by the contents: the way back is a chip
        key(Key.L, ctrl = true); until("contents") { has("Chapter 3") }
        press("Chapter 3"); until("at chapter 3") { place().first == 2 }
        assertTrue("the way back to where one was is offered: ${words().map { it.first }}", chip() != null)
        shot("walk-1-back-chip")
        // WHILE THE CHIP IS THERE, Escape is the way back and not the way out (the second walk: with "Back to 8%" in
        // sight, Escape left the book). It goes back once; the next Escape leaves, and the place kept is where one is.
        key(Key.Escape); until("back where one was, still in the book") { place() == before }
        assertFalse("the book is still open", onShelf()); assertTrue("the offer is used up", chip() == null)
        key(Key.Escape); until("the shelf, at the next Escape") { onShelf() }
        assertEquals("the place kept is where the person was when they left", before, store.myPlace(id())!!.let { it.chapter to it.offset })
        assertEquals("and for a store opened afresh", before, Store(host, "test").myPlace(id())!!.let { it.chapter to it.offset })
        // the chip itself goes back
        press("A Sample"); until("the book again") { !onShelf() && store.myPlace(id()) != null }; pump(20)
        key(Key.L, ctrl = true); until("contents") { has("Chapter 3") }
        press("Chapter 3"); until("at chapter 3") { place().first == 2 }
        val c = chip()!!
        // (this press failed one run in three: the bar, brought by the mouse, went after its time while the chip stood
        // over it, and the chip dropped to the page's foot from under the press. The bar now stays while a chip does.)
        pump(10)
        click(c.second.center.x, c.second.center.y); until("back in chapter 1") { place() == before }
        // it is gone at the first page turned, and Escape then leaves the book where one is (it never jumps unseen);
        // the place jumped from is still kept, at the head of Contents, until it is used
        key(Key.L, ctrl = true); until("contents") { has("Chapter 2") }
        press("Chapter 2"); until("at chapter 2") { place().first == 1 }
        assertTrue(chip() != null)
        key(Key.DirectionRight); pump(20)
        assertFalse("a page turned: the chip is gone", chip() != null)
        key(Key.L, ctrl = true); until("contents, with where one was") { hasPart("Where you were") }
        shot("walk2-4-where-you-were")
        press(words().first { it.first.startsWith("Where you were") }.first); until("back where the jump was made from") { place() == before }
        key(Key.L, ctrl = true); until("contents") { has("Chapter 2") }
        assertFalse("used: it is not offered twice", hasPart("Where you were"))
        press("Chapter 2"); until("at chapter 2") { place().first == 1 }
        key(Key.DirectionRight); pump(20)
        key(Key.Escape); until("the shelf") { onShelf() }
        assertEquals(1, store.myPlace(id())!!.chapter)
    }

    @Test fun escapeClosesWhatIsOnTopAndNothingMore() = Stage { Made.epub(File(it, "sample.epub")) }.use {
        open()
        key(Key.DirectionRight); val here = place()
        val y = wordsAt()
        // a note on chosen words: the box has the keys, shows the words, and makes nothing until Keep
        drag(w * 0.3f, y, w * 0.56f, y + 4f); assertTrue(has("Note"))
        press("Note"); until("the note's box") { has("Keep") && has("Cancel") }
        assertTrue("the words the note is about are shown: ${words().map { it.first }}", words().any { it.first.startsWith("“") && it.first.length > 3 })
        assertEquals("nothing is made by opening the box", 0, store.notes(id()).size)
        // with nothing typed, Escape closes the box and nothing is made
        key(Key.Escape); pump(20)
        assertFalse("Escape closed the box", has("Keep")); assertFalse("and did not leave the book", onShelf())
        assertEquals("an empty note given up leaves no highlight behind", 0, store.notes(id()).size)
        assertTrue("the words stay chosen", has("Note"))
        // typed and given up by Cancel, which says what it does: nothing is made
        press("Note"); until("the note's box") { has("Keep") && has("Cancel") }
        type("typed at once"); assertTrue("the field had the keys with no click: ${words().map { it.first }}", has("typed at once"))
        shot("walk-3-note")
        press("Cancel"); pump(20)
        assertFalse("Cancel closed the box", has("Keep")); assertFalse("and did not leave the book", onShelf())
        assertEquals("a note given up leaves no highlight behind", 0, store.notes(id()).size)
        assertEquals(here, place())
        assertTrue("the words stay chosen: ${words().map { it.first }}", has("Highlight") && has("Note"))
        // again, and kept this time
        press("Note"); until("the note's box") { has("Keep") }; type("a thought"); press("Keep"); pump(20)
        assertEquals("a thought", store.notes(id()).single().note)
        key(Key.Escape); pump(10); assertFalse(onShelf())      // lets go of the highlight's menu
        // Go to a page: Escape closes it, the book stays
        key(Key.G, ctrl = true); until("go to a page") { has("Go to a page") && has("Go") }
        type("5"); assertTrue("its field had the keys", has("5"))
        key(Key.Escape); pump(20); assertFalse(has("Go")); assertFalse(onShelf()); assertEquals(here, place())
        // the bar's More menu
        if (!has("More")) { move(w / 2f, 30f); move(w / 2f + 20f, 20f) }
        until("the bar") { has("More") }
        press("More"); until("the menu") { has("Go to a page") }
        key(Key.Escape); pump(20); assertFalse("Escape closed the menu", has("Go to a page")); assertFalse(onShelf())
        // only now does Escape leave the book
        key(Key.Escape); until("the shelf") { onShelf() }
        assertEquals(here.first, store.myPlace(id())!!.chapter)
    }

    @Test fun selectAllMeansTheBooksShown() = Stage(w = 1000, h = 800) {
        Made.epub(File(it, "sample.epub")); Made.epub(File(it, "b.epub"), title = "Harbour Nights", author = "Some One"); Made.epub(File(it, "c.epub"), title = "Harbour Days", author = "Some One")
        Made.epub(File(it, "d.epub"), title = "Orchard", author = "An Other")
    }.use {
        until("four books") { has("Orchard") && has("A Sample") }
        val ids = store.shelf().associate { it.title to it.id }
        fun read() = store.readWords(ids.values).filterValues { it == "read" }.keys
        // a search leaves two; Select all shown takes those two
        press("Search your books"); type("harbour"); until("two shown") { has("Harbour Nights") && !has("Orchard") }
        val t = at("Harbour Nights"); drag(t.x, t.y, t.x, t.y, hold = 70, steps = 1)
        until("a hold opens the book's menu") { has("Select") && has("Collections") }
        press("Select"); until("picking") { has("More") }
        press("More"); press("Select all shown"); pump(10)
        shot("walk-2-select-shown")
        press("Mark as read"); pump(20)
        assertEquals("only the books shown were taken, never the library behind the search", setOf(ids["Harbour Nights"], ids["Harbour Days"]), read())
        // and it can be undone
        assertTrue("what was done is said, with its Undo: ${words().map { it.first }}", has("2 books marked as read") && has("Undo"))
        press("Undo"); pump(20); assertEquals(emptySet<String?>(), read())
        key(Key.Escape); pump(10)
        until("the whole shelf again") { has("Orchard") && has("A Sample") }
        // Shift and a click: from the last one picked to this one, as the shelf shows them
        val order = words().filter { it.first in ids.keys }.sortedWith(compareBy({ it.second.top }, { it.second.left })).map { it.first }.distinct()
        assertEquals(4, order.size)
        val first = at(order[0]); drag(first.x, first.y, first.x, first.y, hold = 70, steps = 1); press("Select"); until("picking") { has("More") }
        val third = at(order[2]); click(third.x, third.y, shift = true); pump(10)
        press("Mark as read"); pump(20)
        assertEquals("a range of three", order.take(3).map { ids[it] }.toSet(), read())
    }

    @Test fun aHighlightIsOnTheDiskAtOnce() {
        val root = Files.createTempDirectory("eubooks-kill").toFile()
        try {
            val lib = File(root, "library").apply { mkdirs() }; val data = File(root, "data").apply { mkdirs() }
            Made.epub(File(lib, "sample.epub"))
            // another program writes one highlight and is ended in the same breath: no close, no flush of its own, no shutdown hook
            val bin = File(System.getProperty("java.home"), "bin/java").path
            val p = ProcessBuilder(bin, "-Djava.awt.headless=true", "-Duser.home=${System.getProperty("user.home")}", "-Deubooks.library=${lib.path}", "-Deubooks.data=${data.path}",
                "-cp", System.getProperty("java.class.path"), "com.eumeter.eubooks.desktop.WritesAndDies").redirectErrorStream(true).start()
            val said = p.inputStream.bufferedReader().readText()
            assertTrue("the program ended in time", p.waitFor(120, java.util.concurrent.TimeUnit.SECONDS).also { if (!it) p.destroyForcibly() })
            assertEquals("it was ended, it did not finish: $said", 137, p.exitValue())
            System.setProperty("eubooks.library", lib.path); System.setProperty("eubooks.data", data.path)
            val s = Store(DeskHost(DeskBack()), "test")
            val all = s.allNotes()
            assertEquals("the highlight written the moment before the end is there: $said", listOf("made and gone"), all.map { it.quote })
            assertEquals("with its note", "kept", all.single().note)
        } finally { root.deleteRecursively() }
    }

    @Test fun aBookReadAsOneColumnAnswersItsKeys() = Stage(w = 900, h = 800) { Made.epub(File(it, "sample.epub")) }.use {
        store.chooseTurn(TurnStyle.SCROLL)
        open()
        val start = place()
        // (the place kept in a column is the page at its top: two screens down is surely another)
        key(Key.PageDown); pump(40); key(Key.Spacebar); pump(40); val two = place()
        assertTrue("Page Down and Space moved the column: $start then $two", two.first > start.first || two.second > start.second)
        key(Key.DirectionDown); key(Key.DirectionDown); key(Key.DirectionDown); pump(40)
        key(Key.PageUp); key(Key.PageUp); key(Key.PageUp); pump(40)
        assertEquals("and back up to the top", start, place())
        // the bar does not speak of pages of a chapter here
        move(w / 2f, h - 20f); move(w / 2f + 30f, h - 12f); pump(10)
        assertFalse("no page of a chapter where there are no pages: ${words().map { it.first }}", hasPart("in this chapter"))
        // a drag chooses words, a double click a word
        var y = h * 0.4f; var chosen = false
        while (y < h * 0.7f && !chosen) { clicks(2, w / 2f, y); chosen = has("Look up"); if (!chosen) y += 11f }
        assertTrue("a double click chooses a word in the column", chosen)
        key(Key.Escape); pump(10)
        drag(w * 0.35f, y, w * 0.6f, y + 3f); assertTrue("a drag chooses words in the column: ${words().map { it.first }}", has("Highlight") && has("Copy"))
        press("Highlight"); pump(20); assertEquals(1, highlights().size)
        shot("walk-6-column")
    }

    @Test fun collectionsAndSeries() = Stage(w = 1000, h = 800) {
        Made.epub(File(it, "sample.epub"))
        Made.epub(File(it, "b.epub"), title = "The Second Tide", author = "Some One", meta = """<meta name="calibre:series" content="Tides"/><meta name="calibre:series_index" content="2"/>""")
        Made.epub(File(it, "c.epub"), title = "The First Tide", author = "Some One", meta = """<meta property="belongs-to-collection" id="s1">Tides</meta><meta refines="#s1" property="group-position">1</meta>""")
        Made.epub(File(it, "d.epub"), title = "Orchard", author = "An Other")
    }.use {
        until("four books") { has("Orchard") && has("A Sample") }
        store.shelf().forEach { store.ready(it) }
        val by = store.shelf().associateBy { it.title }
        assertEquals("Tides", by["The Second Tide"]!!.series); assertEquals("2", by["The Second Tide"]!!.seriesIndex)
        assertEquals("Tides", by["The First Tide"]!!.series); assertEquals("1", by["The First Tide"]!!.seriesIndex)
        assertEquals("", by["Orchard"]!!.series)
        // a collection made from the shelf, two books put in it together
        press("New collection"); until("its name is asked") { has("Its name") && has("Keep") }
        type("For the train"); pump(5)
        press("Keep"); pump(20)
        val id = store.collections().single().also { assertEquals("For the train", it.second) }.first
        // its chip is there, and the shelf stays as it stood: the books to put in are right here
        until("its chip") { has("For the train") }; assertTrue(has("Orchard") && has("A Sample"))
        // shown while still empty, it says how books come into it
        press("For the train"); until("the new collection, empty") { hasPart("No book is in this collection yet") }
        shot("walk-15-empty-collection")
        press("For the train"); until("every book again") { has("Orchard") && has("A Sample") }
        val t = at("Orchard"); drag(t.x, t.y, t.x, t.y, hold = 70, steps = 1); press("Select"); until("picking") { has("More") }
        val u = at("A Sample"); click(u.x, u.y); pump(10)
        press("More"); press("Add to collection"); until("which one") { words().count { it.first == "For the train" } >= 2 }
        shot("walk-15-add-to")
        val row = words().filter { it.first == "For the train" }.maxBy { it.second.top }
        click(row.second.center.x, row.second.center.y); pump(20)
        press("Done"); pump(10)
        assertTrue(store.inCollection(by["Orchard"]!!.id, id) && store.inCollection(by["A Sample"]!!.id, id))
        assertFalse(store.inCollection(by["The First Tide"]!!.id, id))
        key(Key.Escape); pump(10)
        // the shelf shows that one, and every book again
        press("For the train"); until("only its books") { !has("The First Tide") && has("Orchard") && has("A Sample") }
        shot("walk-15-collection")
        // a book can be in several
        val other = store.makeCollection("Winter")!!; store.collect(listOf(by["Orchard"]!!.id), other, true)
        assertTrue(store.inCollection(by["Orchard"]!!.id, id) && store.inCollection(by["Orchard"]!!.id, other))
        // renamed and removed; the books stay
        press("Rename"); until("its name") { has("Rename the collection") }
        key(Key.A, ctrl = true); type("Journeys"); press("Keep"); pump(20)
        assertEquals("Journeys", store.collections().first { it.first == id }.second)
        // kept for a store opened afresh: it is the shelf's own data, written as the rest is
        val again = Store(host, "test")
        assertEquals(listOf("Journeys", "Winter"), again.collections().map { it.second }); assertTrue(again.inCollection(by["A Sample"]!!.id, id))
        store.removeCollection(id); pump(30)
        until("every book again") { has("The First Tide") && has("Orchard") }
        assertEquals(listOf("Winter"), store.collections().map { it.second }); assertEquals(4, store.shelf().size)
        // a series: named under its books, and shown alone in its own order
        assertTrue("the series is said under its books: ${words().map { it.first }}", hasPart("Tides"))
        // the cover size is a choice, and kept
        store.chooseCoverSize(2); pump(20); shot("walk-15-large-covers")
        assertEquals(2, Store(host, "test").coverSize)
    }

    @Test fun aHighlightWithoutAPlaceIsGivenOne() = Stage(w = 1000, h = 800) { Made.epub(File(it, "sample.epub")) }.use {
        val id = store.shelf().single().id
        val text = com.eumeter.eubooks.core.Epub.open(File(lib, "sample.epub")).use { it.chapters[1].text }
        val quote = text.substring(text.indexOf("Paragraph 7 of chapter 2"), text.indexOf("Paragraph 7 of chapter 2") + 60)
        store.write(Annotation(uid = "k1", book = id, kind = Kind.HIGHLIGHT, anchor = null, placement = Placement.UNPLACED, quote = quote, colour = "yellow", source = "kindle-clippings"))
        until("the shelf") { has("A Sample") }
        press("All highlights"); until("the page of all highlights") { hasPart(quote.take(30)) }
        assertTrue("where it is from is said, and that Kindle gave no date: ${words().map { it.first }}", words().any { it.first.contains("no date from Kindle") })
        assertTrue("its filters are there", has("From Kindle") && has("Not placed"))
        shot("walk-4-all-highlights")
        // nothing goes at one press: removal is in the row's own menu
        assertFalse(has("Remove"))
        press("More for this one"); until("the row's menu") { has("Find its place") && has("Remove") }
        press("Find its place"); until("the book, with Find on its words") { has("Find its place") && hasPart("Paragraph 7 of chapter 2") }
        shot("walk-4-find-its-place")
        val hit = words().filter { it.first.contains("Paragraph 7 of chapter 2") }.maxBy { it.second.top }
        click(hit.second.center.x, hit.second.center.y); pump(40)
        val a = store.notes(id).single()
        assertEquals("placed by the person's own press", Placement.PLACED, a.placement)
        assertEquals(1, a.anchor!!.chapter); assertTrue(a.anchor!!.exact.startsWith("Paragraph 7 of chapter 2"))
    }

    /** A note in another file of the book ([sameFile] false) or at the foot of the chapter's own file, linked as a bare "#n3". */
    private fun aFootnote(sameFile: Boolean, picture: String) = Stage(w = 900, h = 800) {
        Made.epub(File(it, "sample.epub"), text = { c, p -> when {
            c == 1 && p <= 14 -> (1..14).joinToString(" ") { "harbour<a id=\"r3\" href=\"${if (sameFile) "" else "ch4.xhtml"}#n3\"><sup>3</sup></a> winter" }
            c == (if (sameFile) 1 else 4) && p >= 28 -> "<span id=\"n${p - 27}\">${p - 27}. The note itself, number ${p - 27}: nobody who had seen the harbour in winter believed the stories told of it in summer.</span> <a href=\"${if (sameFile) "" else "ch1.xhtml"}#r3\">back</a>"
            else -> "Plain paragraph $p of chapter $c." } })
    }.use {
        open()
        val start = place()
        // a click on a note's small figure (found by trying along a line of them; a miss only shows or hides the bar)
        var shown = false
        var y = h * 0.3f
        while (!shown && y < h * 0.6f) { var x = w * 0.28f
            while (!shown && x < w * 0.56f) { click(x, y, wait = 30); shown = has("Go to the note"); x += 7f }
            y += 13f }
        assertTrue("a click on a note's figure shows the note: ${words().map { it.first }.takeLast(12)}", shown)
        assertTrue("its words, right here: ${words().map { it.first }.takeLast(6)}", hasPart("3. The note itself, number 3") && has("Note 3"))
        assertEquals("and the page has not moved", start, place())
        shot(picture)
        key(Key.Escape); pump(20); assertFalse("Escape closes it", has("Go to the note")); assertFalse(onShelf()); assertEquals(start, place())
        // and the book itself knows both ways: to the note, and from the note back to its number
        com.eumeter.eubooks.core.Epub.open(store.shelf().single().read!!).use { b ->
            val to = b.locate(if (sameFile) "ch1.xhtml#n3" else "ch4.xhtml#n3"); val back = b.locate("ch1.xhtml#r3")
            assertEquals(if (sameFile) 0 else 3, to!!.first); assertTrue("the note is not the chapter's start: $to", to.second > 0); assertEquals(0, back!!.first)
            val links = b.chapters.flatMap { it.blocks }.filterIsInstance<com.eumeter.eubooks.core.Para>().flatMap { it.styles }.mapNotNull { it.href }.toSet()
            assertTrue("every link names its file and is found: $links", links.isNotEmpty() && links.all { b.locate(it) != null && !it.startsWith("#") })
        }
    }
    @Test fun aFootnoteIsShownWhereOneReads() = aFootnote(sameFile = false, "walk-13-footnote")
    @Test fun aFootnoteAtTheFootOfItsOwnFileIsShownToo() = aFootnote(sameFile = true, "walk-13b-footnote-same-file")

    @Test fun theMarkdownOfHighlights() {
        val b = com.eumeter.eubooks.Shelved(File("a.epub"), "id1", "A Sample", listOf("Nobody"), null)
        val rows = listOf(
            Annotation(uid = "a", book = "id1", kind = Kind.HIGHLIGHT, anchor = Anchor.of(0, "the river ran on past the stone", 4, 13), placement = Placement.PLACED, quote = "river ran", colour = "yellow", source = "eubooks"),
            Annotation(uid = "b", book = "id1", kind = Kind.HIGHLIGHT, anchor = null, placement = Placement.UNPLACED, quote = "a line from Kindle", note = "my thought", colour = "blue", source = "kindle-clippings", kindlePage = "12"))
        val md = com.eumeter.eubooks.marksMarkdown(listOf(b to rows)) { "2026/12/24" }
        assertTrue(md, md.startsWith("# Highlights and notes\n\n2 in 1 book, from eubooks.\n"))
        assertTrue(md, md.contains("\n## A Sample\n*Nobody*\n"))
        assertTrue(md, md.contains("\n> river ran\n")); assertTrue(md, md.contains("\n> a line from Kindle\n\nmy thought\n"))
        assertTrue(md, md.contains("p. 12")); assertTrue(md, md.contains("not placed in the book"))
        assertFalse("no long dash in what is written", md.contains('—'))
        assertNotEquals(-1, md.indexOf("river ran"))
    }
}

/** A program of its own for [WalkOneFixesTest.aHighlightIsOnTheDiskAtOnce]: one highlight written, then ended at once as a kill ends it. */
internal object WritesAndDies {
    @JvmStatic fun main(args: Array<String>) {
        val s = Store(DeskHost(DeskBack()), "test")
        val id = s.shelf().single().id
        s.write(Annotation(uid = "gone1", book = id, kind = Kind.HIGHLIGHT, anchor = null, placement = Placement.UNPLACED, quote = "made and gone", note = "kept", colour = "yellow", source = "eubooks"))
        Runtime.getRuntime().halt(137)
    }
}
