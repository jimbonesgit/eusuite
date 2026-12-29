package com.eumeter.eubooks.desktop

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.PointerEventType
import com.eumeter.common.SafeFile
import com.eumeter.eubooks.KindleIn
import com.eumeter.eubooks.Mark
import com.eumeter.eubooks.Store
import com.eumeter.eubooks.core.Anchor
import com.eumeter.eubooks.core.Annotation
import com.eumeter.eubooks.core.Epub
import com.eumeter.eubooks.core.Fact
import com.eumeter.eubooks.core.Kind
import com.eumeter.eubooks.core.Placement
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

/**
 * WHAT THE THIRD HOSTILE WALK FOUND (2026-12-26; docs/EUBOOKS.md, "Nothing written, marked or placed is lost"), each held
 * here on the real screens in an off-screen window, with made-up books. The numbers are the walk's.
 */
class WalkThreeFixesTest {
    @After fun noFaults() { SafeFile.faults = null }
    private class Disk(@Volatile var full: Boolean = false) : SafeFile.Faults { @Volatile var syncs = 0
        override fun before(step: String, file: File) { if (step == "sync") syncs++; if (full && step == "write") throw IOException("No space left on device") } }

    private fun Stage.id(title: String = "A Sample") = store.shelf().first { it.title == title }.id
    private fun Stage.open(title: String = "A Sample") {
        store.chooseHinted(); until("the shelf shows $title") { has(title) }
        press(title); until("the book is open") { store.myPlace(id(title)) != null && !has("Search your books") }; pump(20)
    }
    private fun Stage.place() = store.myPlace(id())!!.let { it.chapter to it.offset }
    private fun Stage.highlights(title: String = "A Sample") = store.notes(id(title)).filter { it.kind == Kind.HIGHLIGHT }
    private fun Stage.onShelf() = has("Search your books")
    private fun Stage.right(n: Int = 1) = repeat(n) { key(Key.DirectionRight) }
    private fun Stage.wordsAt(x: Float = w / 2f, keep: Boolean = false): Float { var y = h * 0.42f
        while (y < h * 0.7f) { clicks(2, x, y); if (has("Look up")) { if (!keep) key(Key.Escape); return y }; y += 9f }; throw AssertionError("no words in the middle of the page: ${words().map { it.first }}") }
    private fun Stage.bar() { if (has("Remove")) { key(Key.Escape); pump(6) }; if (!has("View")) { move(w / 2f, h * 0.5f); move(w / 2f + 20f, 20f) }; until("the bar") { has("View") } }
    /** Presses the line that holds [part] (a short highlight is shown in the words it stands in). */
    private fun Stage.pressPart(part: String) { val r = words().first { it.first.contains(part) }.second.center; click(r.x, r.y) }
    private fun Stage.about() { bar(); press("More"); press("About this book"); until("about") { has("Edit details") } }
    private fun texts(store: Store, id: String) = Epub.open(store.shelf().first { it.id == id }.read!!).use { e -> e.chapters.map { it.text } }
    /** A highlight at [words] of the made-up book, as if made there. */
    private fun Stage.mark(uid: String, words: String, chapter: Int = 0, note: String = "", colour: String = "yellow", source: String = "eubooks", more: (Annotation) -> Annotation = { it }): Annotation {
        val t = texts(store, id())[chapter]; val s = t.indexOf(words); assertTrue("“$words” is in the book", s >= 0)
        store.write(more(Annotation(uid, id(), Kind.HIGHLIGHT, Anchor.of(chapter, t, s, s + words.length), Placement.PLACED, quote = words, note = note, colour = colour, source = source))); return store.mark(uid)!! }
    /** What another device wrote, brought by eusync: rows into the carry folder, and taken in. */
    private fun Stage.comes(dir: String, vararg rows: JSONObject) { store.chooseCarrying(true)
        File(data, "carry/$dir").mkdirs(); File(data, "carry/$dir/phone.000.jsonl").appendText(rows.joinToString("\n", postfix = "\n")); store.settle(); pump(20) }
    private fun Annotation.said(at: Long, vararg f: Fact, change: (Annotation) -> Annotation) = change(this).copy(says = f.toSet(), over = heads, updatedAt = at, writer = "phone", by = "").toJson()

    // 1 ---- a full disk: told once, read on, nothing lost
    @Test fun aFullDiskEndsNothing() {
        val disk = Disk(); val s = Stage { Made.epub(File(it, "sample.epub"), paragraphs = 90) }
        s.run {
            open(); right(); SafeFile.faults = disk; disk.full = true
            val a = place(); right(); val b = place(); assertNotEquals("the arrows turn pages", a, b); right(); assertNotEquals(b, place())
            assertTrue("it is said, on the page one is on: ${words().map { it.first }}", hasPart("eubooks can't write on this computer: there is no room left."))
            shot("walk3-1-full-disk"); press("Close this"); pump(6); right(); assertFalse("once", hasPart("can't write"))
            wordsAt(keep = true); press("Highlight"); pump(6); assertEquals(1, highlights().size)
            key(Key.Escape); wordsAt(w * 0.3f, keep = true); press("Note")
            until("the box") { has("Keep") }; type("kept all the same"); press("Keep"); pump(10)
            assertTrue(highlights().any { it.note == "kept all the same" })
            key(Key.L, ctrl = true); until("Contents opens") { has("Contents") }; key(Key.Escape); pump(6)
            assertFalse("nothing of it is on the disk", File(data, "notes/${store.deviceId}.jsonl").let { it.isFile && it.readText().contains("kept all the same") })
            assertFalse("closing says what would be lost", store.keepAll())
            val at = place(); val made = highlights().map { it.uid }.toSet()
            disk.full = false; until("room again: said, and written", 600) { has("Everything is kept again.") && store.keeper.waiting == 0 }
            SafeFile.faults = null
            Stage(again = leave()).use { assertEquals("a window opened after has all of it", made, highlights().map { it.uid }.toSet()); assertEquals(at, place()); assertTrue(highlights().any { it.note == "kept all the same" }) }
        }
    }

    @Test fun aFullDiskWhileBooksAndKindleFilesComeIsSaid() = Stage { Made.epub(File(it, "sample.epub")) }.use {
        until("the shelf") { has("A Sample") }
        val disk = Disk(true); val from = File(root, "from").apply { mkdirs() }; Made.epub(File(from, "b.epub"), title = "Harbour Nights")
        val kindle = KindleIn(store, host); SafeFile.faults = disk
        val said = runBlocking { kindle.receive(listOf("My Clippings.txt" to { "A Sample (Nobody)\n- Your Highlight on Location 7 | Added on Monday, 3 March 2025 21:04:11\n\nthe river ran on past the stone\n==========\n".byteInputStream() })) }
        assertTrue("$said", said.single().startsWith("My Clippings.txt couldn't be added: there is no room left."))
        assertEquals("nothing half taken", 0, kindle.transfer.arrivals().size)
        disk.full = false; runBlocking { kindle.receive(listOf("My Clippings.txt" to { "A Sample (Nobody)\n- Your Highlight on Location 7 | Added on Monday, 3 March 2025 21:04:11\n\nthe river ran on past the stone\n==========\n".byteInputStream() })) }
        assertEquals("given again, it goes in", 1, highlights().size)
    }

    // 2 ---- Back from About returns to the page one was on
    @Test fun aboutReturnsToThePageOneWasOn() = Stage { Made.epub(File(it, "sample.epub")) }.use {
        open(); right(2); key(Key.Escape); until("the shelf") { onShelf() }
        mark("far", "Paragraph 12 of chapter 3", chapter = 2)
        press("All highlights"); until("the list") { hasPart("Paragraph 12 of chapter 3") }; pressPart("Paragraph 12 of chapter 3"); until("open there") { !has("Highlights and notes") }; pump(30)
        right(4); val at = place(); assertTrue(at.first >= 2)
        about(); key(Key.Escape); until("back in the book") { !has("Edit details") }; pump(60)
        assertEquals("where one had read on to, not where it was opened", at, place())
        right(); assertTrue("and on from there", place().let { it.first > at.first || it.first == at.first && it.second > at.second })
    }

    // 10, 2 ---- a place given by hand: taken back, given again, Kindle's words in sight; About does not ask for it again
    @Test fun aPlaceGivenByHandCanBeTakenBackAndGivenAgain() = Stage { Made.epub(File(it, "sample.epub")) }.use {
        until("the shelf") { has("A Sample") }
        store.write(Annotation("k", id(), Kind.HIGHLIGHT, null, Placement.UNPLACED, quote = "the letter came at last", source = "kindle-notebook"))
        open(); bar(); press("Highlights"); until("the list") { hasPart("Not placed in this copy yet") }
        press("the letter came at last"); until("Find its place") { has("Find its place") && hasPart(" places") }
        fun pick(n: Int) { val r = words().filter { it.first.contains("the letter came at last") && !it.first.contains("Press the place") && it.second.top > 330 }[n]; click(r.second.center.x, r.second.center.y); pump(30) }
        pick(2); until("placed, with its way back") { has("The highlight is placed here") && has("Undo") }
        val wrong = store.mark("k")!!.anchor!!.start; assertEquals(Placement.PLACED, store.mark("k")!!.placement)
        press("Undo"); pump(10); assertEquals("taken back", Placement.UNPLACED, store.mark("k")!!.placement)
        bar(); press("Highlights"); until("the list") { hasPart("Not placed in this copy yet") }; press("the letter came at last"); until("again") { hasPart(" places") }; pick(0); pump(20)
        assertNotEquals(wrong, store.mark("k")!!.anchor!!.start)
        key(Key.Escape); about(); key(Key.Escape); pump(40); assertFalse("About and back does not ask for the place again", has("Find its place"))
        // on other words than Kindle's: those are shown under it, and another place can be given at any time
        val t = texts(store, id())[0]; store.place(store.mark("k")!!, Anchor.of(0, t, t.indexOf("Paragraph 3"), t.indexOf("Paragraph 3") + 23), id())
        bar(); press("Highlights"); until("Kindle's own words are in sight") { has("Kindle's words: “the letter came at last”") }
        press("More for this one"); until("its menu") { has("Give it another place") }
    }

    // 3 ---- the book's file changed: the same book
    private fun changed(again: Boolean, change: Stage.(File) -> Unit, before: Stage.() -> Unit = {}) {
        val s = Stage { Made.epub(File(it, "sample.epub"), meta = "") }
        s.open(); s.right(5); s.mark("h", "Paragraph 7 of chapter 2", 1, note = "remember this"); s.mark("k", "Paragraph 9 of chapter 3", 2)
        s.store.say(s.id(), com.eumeter.eubooks.core.BookState.READING, "on"); s.pump(10)
        val old = s.id(); val at = s.place(); val words = texts(s.store, old)[at.first].substring(at.second, at.second + 40)
        s.key(Key.Escape); s.until("its text is known") { File(s.data, "prints.jsonl").let { it.isFile && it.readText().contains(old) } }
        s.before()
        val t = if (again) Stage(again = s.leave()) {} else s
        t.use {
            change(lib); store.look()
            until("the shelf reads the changed file and knows it") { store.shelf().let { l -> l.any { it.id != old && it.read != null } && store.nowOf(old) != old } }; pump(30)
            val now = store.nowOf(old); assertNotEquals(old, now)
            assertEquals(setOf("h", "k"), store.notes(now).map { it.uid }.toSet()); assertTrue("it is still the book last opened", has("Last opened"))
            press("All highlights"); until("listed") { hasPart("Paragraph 7 of chapter 2") && has("remember this") }; assertFalse(hasPart("its file is not here"))
            pressPart("Paragraph 7 of chapter 2"); until("opened at it") { !has("Highlights and notes") }; pump(30)
            val p = store.places(now).first(); val text = texts(store, now)
            assertTrue("open where its words stand now", p.book == now)
            key(Key.Escape); key(Key.Escape); until("the shelf") { onShelf() }
            // the place: where the same words stand
            val b = store.shelf().first { it.id == now }; press(b.title); until("open") { !onShelf() }; pump(30)
            val here = store.myPlace(now)!!; assertTrue("at the line one was at: ${text[here.chapter].drop(here.offset).take(40)}", kotlin.math.abs(text[here.chapter].indexOf(words) - here.offset) < 5)
        }
    }
    @Test fun oneMoreDetailWrittenIntoTheFile() = changed(false, { Made.epub(File(it, "sample.epub"), meta = "<dc:publisher>Some Press</dc:publisher>") })
    @Test fun aNewerEditionUnderAnotherName() = changed(false, { lib -> File(lib, "sample.epub").delete()
        Made.epub(File(lib, "second edition.epub"), title = "A Sample, Second Edition", chapters = 5, text = { c, p -> if (c == 1) "A foreword, paragraph $p, that was not there before and says a little of this and a little of that." else "Paragraph $p of chapter ${c - 1}: the river ran on past the stone, and the light in the window stayed until morning, when the letter came at last and was read aloud in the garden." }) })
    /** What someone with a library from before the update has: no mark of any text. The words highlighted say which book it is. */
    @Test fun aFileChangedAcrossTheUpdateIsKnownByItsHighlights() = changed(true, { Made.epub(File(it, "sample.epub"), meta = "<dc:publisher>Some Press</dc:publisher>") }) { File(data, "prints.jsonl").delete() }

    @Test fun aBookWhoseFileIsNotHereKeepsItsHighlightsInSight() = Stage(w = 1000, h = 900) { Made.epub(File(it, "sample.epub")); Made.epub(File(it, "b.epub"), title = "Harbour Nights", text = { c, p -> "Nobody lit lantern $p on pier $c that winter, whatever was said of it later in the town." }) }.use {
        until("the shelf") { has("Harbour Nights") }; mark("h", "Paragraph 7 of chapter 2", 1, note = "remember this"); File(lib, "sample.epub").delete(); store.look(); pump(30)
        press("All highlights"); until("its book is there, and says so") { has("A Sample") && hasPart("its file is not here") && hasPart("Paragraph 7 of chapter 2") }
        pressPart("Paragraph 7 of chapter 2"); until("a press says why it can't be opened") { hasPart("The file of “A Sample” is not here") }
        host.askWhere = { File(root, "out.md") }; press("Export all"); press("Save as a Markdown file"); until("saved") { File(root, "out.md").isFile }
        File(root, "out.md").readText().let { assertTrue(it, it.contains("Paragraph 7 of chapter 2") && it.contains("remember this") && it.contains("Its file is not on this device.")) }
        key(Key.Escape); until("the shelf") { onShelf() }; key(Key.F, ctrl = true); type("remember"); until("the shelf's search finds it") { hasPart("A Sample · its file is not here") }
        key(Key.Escape); key(Key.Escape); press("All highlights"); until("there") { has("It is one of my books") }; press("It is one of my books"); until("which") { has("Which book is “A Sample” now?") }
        press("Harbour Nights", words().count { it.first == "Harbour Nights" } - 1); pump(30); assertEquals(1, store.notes(id("Harbour Nights")).size)
        // and said not to be so after all, on the book's page
        store.notSame(store.earlier(id("Harbour Nights")).single(), id("Harbour Nights")); assertEquals(0, store.notes(id("Harbour Nights")).size); assertEquals(1, store.missing().size)
    }

    // 4d ---- "Not my copy" asks, has Undo, and loses no word
    @Test fun notMyCopyAsksAndCanBeTakenBack() = Stage(w = 900, h = 1000) { Made.epub(File(it, "sample.epub")) }.use {
        until("the shelf") { has("A Sample") }
        val k = KindleIn(store, host); runBlocking { k.receive(listOf("My Clippings.txt" to { "A Sample (Nobody)\n- Your Highlight on Location 7 | Added on Monday, 3 March 2025 21:04:11\n\nParagraph 4 of chapter 1: the river ran on past the stone\n==========\n".byteInputStream() })) }
        store.note(highlights().single(), "mine")
        press("Bring your Kindle"); until("the page") { has("What has come over") }; press("What has come over"); until("its book") { has("What came from Kindle") }
        if (!has("Not my copy")) { if (!has("A Sample")) press(words().first { it.first.startsWith("In your") }.first); press("A Sample") }
        press("Not my copy"); until("asked first") { has("Not your copy?") }; assertEquals(1, highlights().size)
        press("Not my copy", words().count { it.first == "Not my copy" } - 1); until("out of it, with a way back") { highlights().isEmpty() && has("Undo") }
        press("Undo"); until("back, with the note") { highlights().singleOrNull()?.note == "mine" }
    }

    // 5, 6, 7 ---- another device's word, while the bar is open; a clock ahead
    @Test fun aNoteThatComesWhileTheBarIsOpenStays() = Stage { Made.epub(File(it, "sample.epub")) }.use {
        open(); wordsAt(keep = true); press("Highlight"); until("its bar") { has("Remove") }
        val a = highlights().single()
        comes("notes", a.said(a.updatedAt + 5, Fact.NOTE) { it.copy(note = "from the phone") })
        until("the bar shows it") { has("from the phone") }
        // (the bar as it was a moment ago: the colour pressed says the colour and nothing else)
        store.colour(listOf(a), Mark.BLUE); pump(6)
        highlights().single().let { assertEquals("from the phone", it.note); assertEquals("blue", it.colour) }
        // the box open on it, and the phone writes on: both are there
        press("Edit note"); until("the box") { has("Keep") }; type(" and the desk")
        val b = store.mark(a.uid)!!; comes("notes", b.said(b.updatedAt + 5, Fact.NOTE) { it.copy(note = "from the phone\nand once more") })
        press("Keep"); pump(10); highlights().single().note.let { n -> assertTrue(n, n.contains("from the phone and the desk") && n.contains("and once more")) }
        // a phone an hour ahead: removed is removed
        val c = store.mark(a.uid)!!; comes("notes", c.said(System.currentTimeMillis() + 3_600_000, Fact.COLOUR) { it.copy(colour = "pink") })
        until("its bar") { has("Remove") }; press("Remove"); pump(10); assertEquals("gone, whatever the phone's clock says", 0, highlights().size)
        press("Undo"); pump(10); assertEquals(1, highlights().size)
    }

    // 8 ---- a note half typed is there again
    @Test fun aNoteBeingTypedOutlivesTheWindow() {
        for (kept in listOf(true, false)) {
            val s = Stage { Made.epub(File(it, "sample.epub")) }
            s.open(); s.right(); s.wordsAt(keep = true); s.press("Note"); s.until("the box") { s.has("Keep") }; s.type("not lost by closing"); if (!kept) s.pump(60)
            Stage(again = s.leave(kept)).use {
                until("the shelf says so") { has("A note you were typing in “A Sample” is kept") && has("not lost by closing") }; assertEquals("nothing is made yet", 0, highlights().size)
                press("Go on"); until("the box, with what was typed") { has("Keep") && has("not lost by closing") }
                type(", nor by a kill"); press("Keep"); pump(10); assertEquals("not lost by closing, nor by a kill", highlights().single().note)
                key(Key.Escape); key(Key.Escape); until("the shelf") { onShelf() }; assertFalse(hasPart("A note you were typing"))
            }
        }
    }

    // 9 ---- "Not wanted" asks first
    @Test fun notWantedAsksFirst() = Stage(w = 1000, h = 900) { Made.epub(File(it, "sample.epub")) }.use {
        until("the shelf") { has("A Sample") }; store.chooseCarrying(true)
        val id = "0123456789abcdef0123456789abcdef"; File(data, "carry/books").mkdirs(); File(data, "carry/books/phone.jsonl").writeText(JSONObject().put("id", id).put("name", "far.epub").put("size", 900_000).put("title", "Far Away").put("at", 5L).put("gone", false).toString() + "\n"); store.settle()
        press("Quick settings"); until("its menu") { has("Open settings") }; press("Open settings"); until("settings") { has("Your devices") }; press("Your devices"); until("on its way") { hasPart("Far Away") }
        fun gone() = File(data, "carry/books/${store.deviceId}.jsonl").let { it.isFile && it.readLines().any { l -> l.contains(id) && l.contains("\"gone\":true") } }
        press("Not wanted"); until("asked") { has("Take “Far Away” off all your devices?") }; assertFalse(gone())
        press("Cancel"); pump(6); assertFalse(gone())
        press("Not wanted"); press("Off all devices"); until("then it goes") { gone() }
    }

    // 11 ---- joining: Kindle's date stays, and Undo outlives leaving the book
    @Test fun joiningHasAWayBackAndKeepsWhereItCameFrom() = Stage { Made.epub(File(it, "sample.epub")) }.use {
        open(); val y = wordsAt(keep = true); press("Highlight"); key(Key.Escape); val first = highlights().single()
        store.write(first.copy(uid = "k", source = "kindle-clippings", made = "Monday, 3 March 2025", madeAt = 1_741_035_851_000, kindleLocation = "7-9", colour = "pink", note = "from the e-reader")); store.removeMarks(listOf(first), "x"); store.board.done(); pump(10)
        drag(w * 0.3f, y, w * 0.62f, y + 3f); until("a run over it") { has("Highlight") }; press("Highlight"); pump(10)
        val one = highlights().single(); assertNotEquals("k", one.uid)
        assertEquals(listOf("kindle-clippings", "Monday, 3 March 2025", "7-9", "from the e-reader"), listOf(one.source, one.made, one.kindleLocation, one.note)); assertEquals(1_741_035_851_000, one.madeAt)
        assertTrue(has("Joined with the highlight that was there"))
        key(Key.Escape); key(Key.Escape); until("the shelf") { onShelf() }
        assertTrue("the way back is still there: ${words().map { it.first }}", has("Undo")); press("Undo"); pump(10)
        assertEquals(listOf("k"), highlights().map { it.uid }); assertEquals("pink", highlights().single().colour)
        // the same for one removed
        open(); store.removeMarks(highlights(), "Highlight removed"); key(Key.Escape); until("the shelf") { onShelf() }; press("Undo"); pump(10); assertEquals(1, highlights().size)
    }

    // 12 ---- the keys are the book's from the first click
    @Test fun theArrowsWorkAfterTheHint() = Stage { Made.epub(File(it, "sample.epub")) }.use {
        until("the shelf") { has("A Sample") }; press("A Sample"); until("the hint") { has("Click anywhere to begin") }; pump(20)
        press("Click anywhere to begin"); pump(20); val at = place(); right(); until("the arrow turns the page") { place() != at }
        key(Key.F, ctrl = true); type("garden"); until("places") { hasPart(" places") }; val r = words().first { it.first.contains("garden") && it.second.top > 300 }.second.center; click(r.x, r.y); until("gone there") { has("Done with these places") }
        press("Done with these places"); pump(10); val b = place(); right(); until("and after these places") { place() != b }
    }

    // 13 ---- five thousand at once
    @Test fun aColourAndARemovalOnFiveThousand() = Stage(w = 1000, h = 900) { Big.books(it, 15) }.use {
        store.shelf().forEach { store.ready(it) }; val n = Big.highlights(store, 15, 334)
        until("the shelf") { has("All highlights") }; press("All highlights"); until("the page") { has("Open all") }; press("Open all"); pump(20)
        fun all() { val m = words().first { it.first == "More for this one" }.second.center; drag(m.x - 300f, m.y, m.x - 300f, m.y, hold = 70, steps = 1); press("More"); press("Select all shown"); until("all picked") { hasPart("$n") } }
        val colours = store.allNotes().filter { it.kind == Kind.HIGHLIGHT }.associate { it.uid to it.colour }
        val disk = Disk(); SafeFile.faults = disk
        fun held(what: String, act: () -> Unit) { val ms = cost(act); println("eubooks, $what on $n: the window was held $ms ms"); assertTrue("$what held the window $ms ms", ms < 400); assertNotNull("$what goes on beside the window, and it is said", store.board.busy) }
        all(); press("Colour"); val blue = at("Blue", words().count { it.first == "Blue" } - 1); disk.syncs = 0
        held("Colour") { tap(blue.x, blue.y) }; until("coloured, with a way back", 4000) { hasPart("coloured blue") && has("Undo") }
        assertTrue("written in one go, not a flush a row: ${disk.syncs}", disk.syncs <= 3); assertTrue(store.allNotes().filter { it.kind == Kind.HIGHLIGHT }.all { it.colour == "blue" })
        pump(30); val u = at("Undo"); held("Undo") { tap(u.x, u.y) }; until("as they were", 4000) { store.board.busy == null && store.allNotes().filter { it.kind == Kind.HIGHLIGHT }.associate { it.uid to it.colour } == colours }
        all(); val r = at("Remove"); held("Remove") { tap(r.x, r.y) }; until("removed", 4000) { store.allNotes().isEmpty() && has("Undo") }
        pump(30); val v = at("Undo"); held("Undo") { tap(v.x, v.y) }; until("back", 4000) { store.board.busy == null && store.allNotes().size == n }
    }

    // 14 ---- the bar stays while a finger is on its slider, and its menu while it is open
    @Test fun theBarStaysUnderAFinger() = Stage(touch = true) { Made.epub(File(it, "sample.epub"), chapters = 8) }.use {
        store.chooseHinted(); until("the shelf") { has("A Sample") }; press("A Sample"); until("open") { store.myPlace(id()) != null }; pump(20)
        if (!has("View")) click(w / 2f, h / 2f); until("the bar") { has("View") }
        val y = at("Contents").y - 48f; send(PointerEventType.Press, 30f, y, true); pump(3)
        for (i in 1..320) { send(PointerEventType.Move, 30f + i * 1.4f, y, true); pump(1) }
        assertTrue("still there after four seconds", has("View")); assertEquals("and the book has not jumped under it", 0, store.myPlace(id())!!.percent)
        send(PointerEventType.Release, 478f, y, false); until("it goes where the finger let go") { store.myPlace(id())!!.percent > 50 }
        bar0(); press("More"); pump(350); assertTrue("the menu stays while it is read", has("About this book"))
    }
    private fun Stage.bar0() { if (!has("View")) click(w / 2f, h / 2f); until("the bar") { has("View") } }

    // 15, 16 ---- what was said of books brought in
    @Test fun whatWasSaidOfBooksStaysAndCanBeClosed() = Stage { Made.epub(File(it, "sample.epub")) }.use {
        assertEquals(listOf("40 were in your library already.", "x.epub: This file is damaged."), com.eumeter.eubooks.gathered((1..40).map { "Already in your library (book $it.epub)." } + "x.epub: This file is damaged."))
        until("the shelf") { has("A Sample") }
        val from = File(root, "from").apply { mkdirs() }; for (i in 1..30) File(from, "torn $i.epub").writeText("no book $i")
        host.folder = { com.eumeter.eubooks.FileFolder(from) }
        press("Quick settings"); until("its menu") { has("Add a folder of books") }; press("Add a folder of books")
        until("each is named") { hasPart("torn 1.epub") }; assertTrue("Close is in reach", at("Close").y < h * 0.5f); assertTrue("and the shelf is in sight", at("A Sample").y < h)
        press("All highlights"); until("another page") { has("Highlights and notes") }; key(Key.Escape); until("back") { onShelf() }
        assertTrue("still said", hasPart("torn 1.epub")); key(Key.Escape); pump(6); assertFalse("Escape puts it away", hasPart("torn 1.epub")); assertTrue(onShelf())
    }

    // 17 ---- a file that cannot be saved says so
    @Test fun aSaveThatFailsSaysSo() = Stage(w = 1000, h = 900) { Made.epub(File(it, "sample.epub")) }.use {
        until("the shelf") { has("A Sample") }; mark("h", "Paragraph 7 of chapter 2", 1)
        press("All highlights"); until("the list") { has("Export all") }; host.askWhere = { File(root, "library/sample.epub/x.md") }
        press("Export all"); press("Save as a Markdown file"); until("said") { hasPart("It couldn't be saved there:") }
    }

    // 18 ---- what was kept by a PDF's page (while eubooks showed a PDF's pages itself) is found in the book made of it by its words
    @Test fun whatWasKeptByAPdfsPageIsFoundInTheMadeBookByItsWords() = Stage(1100, 800) { PdfFixtures.typeset(File(it, "lights.pdf")) }.use {
        store.chooseHinted(); val title = "On the Keeping of Lights"; until("the shelf", 3000) { has(title) && store.shelf().single().read != null }
        val pdf = store.shelf().single(); val t = texts(store, pdf.id); val c = t.indices.last { t[it].length > 400 }; val from = t[c].indexOf(' ', 200) + 1; val said = t[c].substring(from, t[c].indexOf(' ', from + 50))
        fun byPage(uid: String, w: String) = Annotation(uid, pdf.id, Kind.HIGHLIGHT, Anchor(w, "", "", com.eumeter.eubooks.core.PdfPlace.chapter(7), 40, 40 + w.length), Placement.PLACED, quote = w, colour = "yellow")
        store.write(byPage("there", said)); store.write(byPage("gone", "words that stand nowhere in this paper at all"))
        store.savePlace(pdf.id, com.eumeter.eubooks.core.PdfPlace.chapter(6), 0, 58)
        press(title); until("open, as far through as the page was") { store.myPlace(pdf.id)?.let { !com.eumeter.eubooks.core.PdfPlace.isPage(it.chapter) && it.chapter in t.indices } == true }
        pump(30); click(540f, 420f); until("the bar") { has("View") }; press("Highlights")
        until("one found, one listed without a place: ${words().map { it.first }}", 1500) { has(said) && has("words that stand nowhere in this paper at all") && has("Not placed in this copy yet. Its menu has Find its place.") && words().count { it.first.startsWith("Not placed") } == 1 }
        shot("w3-by-page-in-the-made-book")
        assertEquals("no row is rewritten or dropped by opening", setOf("there", "gone"), store.notes(pdf.id).map { it.uid }.toSet())
    }

    // 18b ---- what an earlier eubooks kept in a PDF is found again: a bookmark and a place by the page where that page begins,
    // a place in an earlier making of the book by its words, else as far through
    @Test fun whatAnEarlierPdfKeptIsFoundAgain() = Stage(1100, 800) { PdfFixtures.typeset(File(it, "lights.pdf")) }.use {
        store.chooseHinted(); val title = "On the Keeping of Lights"; until("the shelf", 3000) { has(title) && store.shelf().single().read != null }
        val pdf = store.shelf().single(); val P = com.eumeter.eubooks.core.PdfPlace
        fun row(c: Int, o: Int, percent: Int, words: String = "") = com.eumeter.eubooks.Place(pdf.id, c, o, percent, 1L, "d", "D", words)
        val sixth = com.eumeter.eubooks.core.Epub.open(pdf.read!!).use { e -> val ch = e.chapters; val t = ch.map { it.text }; val total = t.sumOf { it.length }
            fun far(p: com.eumeter.eubooks.Place) = (t.take(p.chapter).sumOf { it.length } + p.offset) * 100 / total
            val at = P.inBook(5, ch); assertTrue("the sixth page begins somewhere past the front: $at", at != null && (at.first > 0 || at.second > 0))
            assertEquals("a place by the page is where the page begins", at, store.within(row(P.chapter(5), 0, 40), pdf.id, ch)!!.let { it.chapter to it.offset })
            val c = t.indices.last { t[it].length > 400 }; val from = t[c].indexOf(' ', 200) + 1; val words = t[c].substring(from, from + 60)
            val good = row(c, from, 1, words); assertTrue("a place whose words stand there is left as it is", store.within(good, pdf.id, ch) === good)
            assertEquals("its words say where it is now, the letters having moved", c to from, store.within(row(c, from + 90, 30, words), pdf.id, ch)!!.let { it.chapter to it.offset })
            for (old in listOf(row(0, 50_000_000, 30), row(40, 10, 50))) { val now = store.within(old, pdf.id, ch)!!
                assertTrue("as far through as it was: ${old.percent}% is now ${far(now)}%", now.chapter in t.indices && kotlin.math.abs(far(now) - old.percent) <= 1) }
            at!! }
        store.write(Annotation("mark", pdf.id, Kind.BOOKMARK, Anchor("", "", "", P.chapter(5), 0, 0), Placement.PLACED, quote = ""))
        store.savePlace(pdf.id, 40, 10, 50)
        press(title); until("open, half way through") { store.myPlace(pdf.id)?.let { it.chapter < 40 && it.percent in 45..55 } == true }
        shot("w3-earlier-place-half-way")
        pump(30); click(540f, 420f); until("the bar") { has("View") }; press("Highlights"); pump(30)
        assertFalse("the bookmark has its place: ${words().map { it.first }.takeLast(12)}", hasPart("Not placed"))
        shot("w3-earlier-bookmark-listed")
        assertEquals("no row is rewritten by opening", P.chapter(5), store.notes(pdf.id).single().anchor!!.chapter)
        assertTrue("page 6 begins at $sixth", sixth.first >= 0)
    }

    // 20 ---- a note is seen on the page and read at a press
    @Test fun aNoteIsReadAtAPress() = Stage { Made.epub(File(it, "sample.epub")) }.use {
        open(); val y = wordsAt(keep = true); press("Highlight"); key(Key.Escape); pump(10); val plain = picture()
        store.note(highlights().single(), "what I thought of it"); pump(40); assertFalse("the page shows that there is a note", plain.contentEquals(picture())); shot("walk3-20-note-mark")
        click(w / 2f, y); until("and a press reads it") { has("what I thought of it") }; shot("walk3-20-note-read")
    }

    // 21 ---- two copies of one name are told apart
    @Test fun twoCopiesOfOneNameAreToldApart() = Stage(w = 900, h = 1000) { Made.epub(File(it, "first.epub")); Made.epub(File(it, "second.epub"), chapters = 6) }.use {
        until("the shelf") { words().count { it.first == "A Sample" } == 2 }
        KindleIn(store, host).let { k -> runBlocking { k.receive(listOf("My Clippings.txt" to { "A Sample (Nobody)\n- Your Highlight on Location 7 | Added on Monday, 3 March 2025 21:04:11\n\na line that stands in neither\n==========\n".byteInputStream() })) } }
        press("Bring your Kindle"); until("the page") { has("What has come over") }; press("What has come over"); until("which one, with the files' names") { hasPart("first.epub, ") && hasPart("second.epub, ") }
    }

    // 22 ---- the order and the words of what is exported
    @Test fun theOrderOfWhatHasNoPlace() {
        fun k(uid: String, loc: String) = Annotation(uid, "b", Kind.HIGHLIGHT, null, Placement.UNPLACED, quote = "words $loc", colour = "pink", source = "kindle-clippings", kindleLocation = loc)
        val placed = Annotation("p", "b", Kind.HIGHLIGHT, Anchor("w", chapter = 2, start = 4, end = 5), Placement.PLACED, quote = "w", colour = "blue")
        val rows = listOf(k("c", "300"), k("a", "20-22"), placed, k("b", "150")).sortedWith(com.eumeter.eubooks.IN_BOOK); assertEquals(listOf("p", "a", "b", "c"), rows.map { it.uid })
        val md = com.eumeter.eubooks.marksMarkdown(listOf(com.eumeter.eubooks.Shelved(File("a.epub"), "b", "A", emptyList(), null) to rows), { _, a -> if (a.uid == "p") "Chapter 3" else null }) { "2026/12/26" }
        assertTrue(md, md.contains("*Chapter 3 · blue")); assertTrue(md, md.contains("*pink · location 20-22"))
    }

    // 24 ---- another device's place: news once
    @Test fun anotherDevicesPlaceIsOfferedWhileItIsNews() = Stage { Made.epub(File(it, "sample.epub")) }.use {
        open(); right(3); key(Key.Escape); until("the shelf") { onShelf() }; val now = System.currentTimeMillis()
        fun phone(at: Long, ch: Int) = JSONObject().put("book", id()).put("chapter", ch).put("offset", 0).put("percent", ch * 25).put("at", at).put("device", "phone").put("name", "Phone")
        comes("places", phone(now - 90L * 86_400_000, 3)); open(); pump(10); assertFalse("three months old: not offered", hasPart("Phone: ")); key(Key.Escape); until("the shelf") { onShelf() }
        comes("places", phone(now + 60_000, 2)); open(); until("news: offered") { hasPart("Phone: 50%") }; press("Stay"); key(Key.Escape); until("the shelf") { onShelf() }
        open(); pump(10); assertFalse("answered: not again", hasPart("Phone: ")); key(Key.Escape); until("the shelf") { onShelf() }
        comes("places", phone(now + 7_200_000, 3)); open(); until("read on there: news again") { hasPart("Phone: 75%") }
    }

    // 25 ---- continuous reading: the way back is the line left
    @Test fun theWayBackInContinuousReadingIsTheLineLeft() = Stage { Made.epub(File(it, "sample.epub"), paragraphs = 60) }.use {
        store.chooseTurn(com.eumeter.eubooks.TurnStyle.SCROLL); open(); repeat(3) { key(Key.PageDown, wait = 60) }; key(Key.DirectionDown, wait = 40); pump(60)      // (into the middle of a page: at a page's own start the line left and the page's start are one)
        val at = place(); assertTrue(at.second > 0); key(Key.MoveEnd, wait = 60); until("gone") { place() != at }
        val chip = words().first { it.first.startsWith("Back to ") && it.first != "Back to your books" }.second.center
        click(chip.x, chip.y, wait = 80); until("back at the very line: ${place()} for $at") { place().let { it.first == at.first && kotlin.math.abs(it.second - at.second) < 90 } }
    }

    // 26 ---- half a book under a hidden name is cleared away
    @Test fun aHalfCopiedFileIsClearedAway() = Stage { File(it, ".6a.part").apply { writeText("half"); setLastModified(1_000_000) }; File(it, ".kept").writeText("x"); Made.epub(File(it, "sample.epub")) }.use {
        assertFalse(File(lib, ".6a.part").exists()); assertTrue("nothing else hidden is touched", File(lib, ".kept").exists())
    }

    // (found on the phone) ---- a library that stands there is not said to be on its way at every start
    @Test fun aLibraryThatStandsIsHereFromTheStart() {
        val s = Stage { Made.epub(File(it, "sample.epub")); File(it, "sample.epub").setLastModified(1_760_000_000_000) }; s.until("the shelf") { s.has("A Sample") }; s.store.chooseCarrying(true); s.store.settle()
        assertEquals(1, s.store.between!!.here); val id = s.id(); val root = s.leave()
        // taken away on another device while eubooks was closed: gone here too at the next start, and not sent back
        Stage(again = root).use { store.chooseCarrying(true); store.settle(); assertEquals(1, store.between!!.here); assertEquals(0, store.between!!.coming.size); assertTrue(File(data, "carried.txt").readText().contains(id)) }
    }

    /** As low as a phone on its side leaves it over its keyboard (122 dp); that the box is no higher than that: LowBoxTest. */
    @Test fun theNotesBoxKeepsItsButtonsInSightWhereThereIsLittleHeight() = Stage(w = 1000, h = 122) { Made.epub(File(it, "sample.epub")) }.use {
        store.chooseHinted(); until("the book is read") { store.shelf().any { it.title == "A Sample" && it.read != null } }; mark("h", "Paragraph 2 of chapter 1", 0)
        val a = store.mark("h")!!; store.typing(com.eumeter.eubooks.Draft(id(), a, "a thought", a.heads, false, emptyList())); pump(20); press("Go on"); until("the box") { has("Keep") }; shot("walk3-low-note-box")
        val keep = words().first { it.first == "Keep" }.second; assertTrue("Keep is whole and in sight: $keep", keep.bottom <= h && keep.top >= 0 && keep.height >= 16); press("Keep"); pump(10); assertEquals("pressed, it keeps", null, store.draft(id())); assertEquals("a thought", store.mark("h")!!.note)
    }

    // 27 ---- books wait for Kindle's work, and it is said
    @Test fun booksThatWaitAreSaidToWait() = Stage { Made.epub(File(it, "sample.epub")) }.use {
        val k = KindleIn(store, host); val gate = java.util.concurrent.CountDownLatch(1); val from = File(root, "b.epub"); Made.epub(from, title = "Harbour Nights")
        runBlocking { val one = async(kotlinx.coroutines.Dispatchers.IO) { k.receive(listOf("slow.txt" to { gate.await(); "x".byteInputStream() })) }
            while (!k.busy) Thread.sleep(5)
            val two = async(kotlinx.coroutines.Dispatchers.IO) { k.receive(listOf("b.epub" to { from.inputStream() }), forKindle = false) }
            var t = 0; while (k.waitingTurn == 0 && t++ < 400) Thread.sleep(5); val waited = k.waitingTurn
            // (let go before anything is held against it: a failure here waited for the gate for ever)
            gate.countDown(); one.await(); two.await(); assertEquals(1, waited); assertEquals(0, k.waitingTurn) }
        assertNotNull(store.shelf().firstOrNull { it.title == "Harbour Nights" })
    }

    /** The two real stores, through the real carry folder, as eusync carries it: a library from a phone and this one. */
    @Test fun twoStoresThroughTheCarryFolder() {
        fun device(n: String): Pair<File, () -> Store> { val r = Files.createTempDirectory("eubooks-$n").toFile(); val l = File(r, "library").apply { mkdirs() }; Made.epub(File(l, "sample.epub"))
            return r to { System.setProperty("eubooks.library", l.path); System.setProperty("eubooks.data", File(r, "data").apply { mkdirs() }.path); Store(DeskHost(DeskBack()), n).apply { chooseCarrying(true) } } }
        val (ra, sa) = device("phone"); val (rb, sb) = device("laptop")
        try {
            val a = sa(); val b = sb(); val id = a.shelf().single().id; assertEquals(id, b.shelf().single().id)
            fun pass() { a.settle(); b.settle(); for (d in listOf("notes", "places", "state")) for ((from, to) in listOf(ra to rb, rb to ra)) File(from, "data/carry/$d").listFiles().orEmpty().forEach { f -> val t = File(to, "data/carry/$d/${f.name}"); if (!t.isFile || f.name.startsWith((if (from == ra) a else b).deviceId)) { t.parentFile.mkdirs(); f.copyTo(t, true) } }; a.settle(); b.settle() }
            a.make(Annotation("x", id, Kind.HIGHLIGHT, Anchor("the river", chapter = 0, start = 40, end = 49), Placement.PLACED, quote = "the river", colour = "yellow")); pass(); assertEquals(1, b.notes(id).size)
            a.clock = { System.currentTimeMillis() + 3_000_000 }
            a.note(a.notes(id).single(), "on the phone"); b.colour(b.notes(id), Mark.PINK); pass()
            for (s in listOf(a, b)) s.notes(id).single().let { assertEquals("on the phone", it.note); assertEquals("pink", it.colour) }
            b.removeMarks(b.notes(id), "x"); pass(); assertEquals("removed knowing it, by the clock behind", 0, a.notes(id).size)
            b.board.undo!!.back(); pass(); assertEquals("on the phone", a.notes(id).single().note)
        } finally { ra.deleteRecursively(); rb.deleteRecursively() }
    }

}
