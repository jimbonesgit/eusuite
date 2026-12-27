package com.eumeter.eubooks.desktop

import androidx.compose.ui.input.key.Key
import com.eumeter.eubooks.LaidText
import com.eumeter.eubooks.KindleIn
import com.eumeter.eubooks.Mark
import com.eumeter.eubooks.Store
import com.eumeter.eubooks.core.Anchor
import com.eumeter.eubooks.core.Annotation
import com.eumeter.eubooks.core.Epub
import com.eumeter.eubooks.core.Fact
import com.eumeter.eubooks.core.Kind
import com.eumeter.eubooks.core.PdfPlace
import com.eumeter.eubooks.core.Placement
import com.eumeter.common.CarryLent
import kotlinx.coroutines.runBlocking
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts
import org.apache.pdfbox.util.Matrix
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * WHAT THE FIFTH HOSTILE WALK FOUND (2026-12-26; docs/EUBOOKS.md, "The fifth walk"), each held here on the real screens
 * in an off-screen window or on the real store of two devices, with made-up books. The numbers are the walk's.
 */
class WalkFiveFixesTest {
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

    // ── two devices, their real stores and carry folders ────────────────────

    private class Device(val name: String, val machine: String? = null) { val root: File = Files.createTempDirectory("eubooks-$name").toFile(); val lib = File(root, "library").apply { mkdirs() }; val data = File(root, "data").apply { mkdirs() }
        lateinit var s: Store
        fun open(): Store { System.setProperty("eubooks.library", lib.path); System.setProperty("eubooks.data", data.path); s = Store(object : com.eumeter.eubooks.BooksHost by DeskHost(DeskBack()) { override fun discard(file: File) = file.delete() }, name); s.chooseCarrying(true); return s }
        /** Every file has stood there for a while. */
        fun old() = lib.listFiles().orEmpty().filter { !it.name.startsWith(".") }.forEach { it.setLastModified(System.currentTimeMillis() - 600_000 - it.name.hashCode() % 1000) }
        fun ready() { var i = 0; s.shelf(); while (i++ < 200 && s.shelf().any { b -> b.read == null || !File(data, "prints.jsonl").let { it.isFile && it.readText().contains(b.id) } }) Thread.sleep(30); s.shelf() }
        fun settle() { old(); s.settle(); ready(); s.settle(); ready() }
        fun names() = lib.list().orEmpty().filter { !it.startsWith(".") }.sorted()
        fun titles() = s.shelf().map { it.file.name }.sorted()
        fun give(to: Device) { for (d in listOf("notes", "places", "state", "books")) File(data, "carry/$d").listFiles().orEmpty().filter { it.name.startsWith(s.deviceId) }.forEach { f -> File(to.data, "carry/$d/${f.name}").apply { parentFile.mkdirs() }.writeBytes(f.readBytes()) }
            val lends = CarryLent.From.Folder(lib); for ((p, _) in CarryLent.list(File(data, "carry"), lends)) CarryLent.bytes(File(data, "carry"), p, lends)?.let { b -> File(to.data, "carry/$p").apply { parentFile.mkdirs() }.writeBytes(b) } } }
    private fun two(book: (File) -> Unit = { Made.epub(File(it, "sample.epub")) }, body: (Device, Device, () -> Unit) -> Unit) { val a = Device("phone"); val b = Device("laptop"); try { book(a.lib); a.lib.copyRecursively(b.lib, true); for (d in listOf(a, b)) { d.open(); d.old(); d.ready() }
        body(a, b) { repeat(3) { a.settle(); b.settle(); a.give(b); b.give(a) }; a.settle(); b.settle() } } finally { a.root.deleteRecursively(); b.root.deleteRecursively() } }
    private fun hl(id: String, uid: String, from: Int, note: String = "", words: String = "the river ran") = Annotation(uid, id, Kind.HIGHLIGHT, Anchor(words, chapter = 0, start = from, end = from + words.length), Placement.PLACED, quote = words, note = note, colour = "yellow")

    // 4 ---- Undo of a joining: what the other wrote on one of them is on that one alone
    @Test fun undoOfAJoiningCopiesNothing() = two { a, b, sync ->
        val id = a.s.shelf().single().id; a.s.make(hl(id, "h1", 40, "one")); a.s.make(hl(id, "h2", 70, "two")); sync()
        a.s.make(hl(id, "j", 40, "one\ntwo", "the river ran on past the stone, and the light"), listOf(a.s.mark("h1")!!, a.s.mark("h2")!!)); val undo = a.s.board.undo!!; b.s.note(b.s.mark("h1")!!, "one\nmore from B"); sync(); a.s.note(a.s.mark("j")!!, a.s.mark("j")!!.note + "\nafterwards"); undo.back(); sync()
        for (s in listOf(a.s, b.s)) { val n = s.notes(id).associate { it.uid to it.note }; assertEquals(setOf("h1", "h2"), n.keys); val all = n.values.flatMap { it.lines() }; assertEquals("each line once: $n", listOf("afterwards", "more from B", "one", "two"), all.sorted()); assertTrue("$n", n["h1"]!!.contains("more from B")) }
    }
    // 5 ---- longer on both; a removal taken back after the other made it longer
    @Test fun longerOnBothDevicesIsOne() = two { a, b, sync ->
        val id = a.s.shelf().single().id; val t = texts(a.s, id)[0]; fun on(u: String, s: Int, e: Int, n: String = "") = Annotation(u, id, Kind.HIGHLIGHT, Anchor.of(0, t, s, e), Placement.PLACED, quote = t.substring(s, e), note = n, colour = "yellow")
        a.s.make(on("h", 40, 60, "a thought")); sync(); a.s.make(on("a1", 30, 70, "a thought"), listOf(a.s.mark("h")!!)); b.s.make(on("b1", 40, 90, "a thought"), listOf(b.s.mark("h")!!)); sync()
        for (s in listOf(a.s, b.s)) { val n = s.notes(id).single(); assertEquals("a thought", n.note); assertEquals(t.substring(30, 90), n.anchor!!.exact) }
        a.s.make(on("k", 300, 320, "another")); sync(); a.s.removeMarks(listOf(a.s.mark("k")!!), "removed"); val undo = a.s.board.undo!!; b.s.make(on("k2", 290, 340, "another"), listOf(b.s.mark("k")!!)); sync(); undo.back(); sync()
        for (s in listOf(a.s, b.s)) assertEquals(listOf("another"), s.notes(id).filter { it.anchor!!.start >= 200 }.map { it.note })
    }
    // 7 ---- a book given while the library is away
    @Test fun aBookIsNotAddedToALibraryThatIsAway() = two { a, b, sync ->
        sync(); val from = File(b.root, "new.epub"); Made.epub(from, title = "Harbour Nights"); val away = File(b.root, "away"); assertTrue(b.lib.renameTo(away)); val said = b.s.add("new.epub") { from.inputStream() }
        assertTrue(said, said.contains("was not added") && said.contains(b.lib.path)); assertFalse(b.lib.exists()); assertTrue(b.s.away); b.s.settle(); assertEquals(0, b.s.between!!.coming.size)
        assertTrue(away.renameTo(b.lib)); b.s.look(); b.s.settle(); assertFalse(b.s.away); assertTrue(b.s.add("new.epub") { from.inputStream() }.startsWith("Added")); assertEquals(2, b.s.shelf().size)
        // all books taken off by the person: the folder is there and empty, and takes a book
        for (x in b.s.shelf()) assertTrue(b.s.remove(x)); assertTrue(b.s.add("new.epub") { from.inputStream() }.startsWith("Added"))
    }
    // 8 ---- the note's box by keys alone
    @Test fun tabGoesOnFromTheNote() = Stage { Made.epub(File(it, "sample.epub")) }.use {
        open(); wordsAt(keep = true); press("Note"); until("the box") { has("Keep") }; type("typed"); key(Key.Tab); key(Key.Enter); pump(10); if (has("Keep")) { key(Key.Tab); key(Key.Enter); pump(10) }
        assertFalse("a button took the key", has("Keep")); assertTrue("no tab was written", highlights().none { '\t' in it.note })
    }
    /** Books being made ready say so at the shelf's foot and move nothing: a press on what stands above the books, in that moment, was lost once in four (seen in the quiet run, 2026-12-26). */
    @Test fun whatGoesOnBehindTheShelfMovesNothing() = Stage(w = 1100, h = 900) { Big.books(it, 80) }.use {
        until("the shelf, read", 3000) { hasPart("Check details") && store.preparing == 0 }; pump(30)
        fun at() = words().first { it.first.startsWith("Check details") }.second.top
        val was = at()
        val id = "0123456789abcdef0123456789abcdef"; store.chooseCarrying(true); File(data, "carry/books").mkdirs(); File(data, "carry/books/phone.jsonl").writeText(JSONObject().put("id", id).put("name", "far.epub").put("size", 900_000).put("title", "Far Away").put("at", 5L).put("gone", false).toString() + "\n"); store.settle()
        until("it is said") { has("1 book on its way here") }; assertEquals("the shelf stands still", was, at()); store.dropComing(id); until("and is over") { !hasPart("on its way here") }; assertEquals(was, at())
    }
    /** "Check details" opened while books are still being read: those that come after join its list. */
    @Test fun checkDetailsOpenedEarlyHasThemAll() { for (n in 0 until 3) Stage(w = 1100, h = 900) { Big.books(it, 80) }.use {
        until("the shelf", 900) { hasPart("Check details") }; press(words().first { it.first.startsWith("Check details") }.first); until("all of them", 3000) { store.preparing == 0 && has("All are right") }; assertTrue("${words().map { it.first }.filter { it.contains("to look at") }}", hasPart("4 of 4 to look at")) } }
    // selectable words given a weight lost it, and what stood after them went off the page (eu-look EuSelectable, 2026-12-26)
    @Test fun notWantedStandsAtTheRowsEndAfterAnyTitle() = Stage(w = 700, h = 900) { Made.epub(File(it, "sample.epub")) }.use {
        until("the shelf") { has("A Sample") }; store.chooseCarrying(true); File(data, "carry/books").mkdirs()
        File(data, "carry/books/phone.jsonl").writeText(listOf("Short" to "0", "A title that is a good deal longer than the row is wide, as those of old books are, with every thing the reader may expect in it" to "1").joinToString("") { (t, n) -> JSONObject().put("id", n.repeat(32)).put("name", "$n.epub").put("size", 900_000).put("title", t).put("at", 5L).put("gone", false).toString() + "\n" }); store.settle()
        press("Quick settings"); until("its menu") { has("Open settings") }; press("Open settings"); until("settings") { has("Your devices") }; press("Your devices"); until("on their way") { has("Short") }
        val b = words().filter { it.first == "Not wanted" }.map { it.second }; assertEquals("$b", 2, b.size); for (r in b) assertTrue("whole and on the page: $r", r.width > 40f && r.right <= w); assertEquals("under each other, at the row's end", b[0].right, b[1].right, 1f)
    }
    @Test fun whatCameLeavesItsButtonsOnTheCard() { for (n in listOf(1, 80)) Stage(w = 400, h = 700, card = { com.eumeter.eubooks.ArrivedCard((1..n).map { "Book number $it: 3 highlights, in your copy." }, {}, {}) }).use {
        pump(10); for (t in listOf("Open eubooks", "Next book")) { val r = words().first { it.first == t }.second; assertTrue("$t with $n lines: $r", r.height > 8f && r.width > 40f && r.bottom <= h && r.right <= w) } } }

    // ── the sixth walk (docs/EUBOOKS.md, "The sixth walk") ──────────────────

    // (three books of different words: with the same words they are one book in three files)
    private val boats = { c: Int, p: Int -> "Section $p of part $c: nobody at the harbour had seen the grey boat leave, and the nets were still wet when the bell rang for the second time that week." }
    private val trees = { c: Int, p: Int -> "Entry $p of year $c: the orchard gave little fruit and the well was low, yet the children learned their letters by the stove all winter long." }

    /** B's books deleted in the file manager, and one added through eubooks: the folder is there, and takes it; books are carried again. */
    @Test fun aFolderEmptiedByHandTakesABook() = two({ Made.epub(File(it, "sample.epub")); Made.epub(File(it, "other.epub"), title = "Another Book", text = boats) }) { a, b, sync ->
        sync(); val from = File(b.root, "new.epub"); Made.epub(from, title = "Harbour Nights", text = trees); b.lib.listFiles()!!.filter { !it.name.startsWith(".") }.forEach { assertTrue(it.delete()) }
        b.s.settle(); assertTrue(b.s.away); assertEquals("nothing is brought into it by itself", 0, b.names().size); val said = b.s.add("new.epub") { from.inputStream() }; assertTrue(said, said.startsWith("Added")); sync(); sync()
        assertFalse(b.s.away); for (d in listOf(a, b)) assertTrue("${d.name}: ${d.titles()}", "new.epub" in d.titles() && d.titles().size == 3)
    }
    /** Books that are not carried are said on the shelf that has books on it. */
    @Test fun anotherFolderIsSaidOverTheBooks() = Stage { Made.epub(File(it, "sample.epub")); Made.epub(File(it, "other.epub"), title = "Another Book", text = boats) }.use {
        until("both") { has("A Sample") && has("Another Book") }; for (f in lib.listFiles()!!) f.setLastModified(System.currentTimeMillis() - 600_000); store.chooseCarrying(true); store.settle(); assertFalse(store.away)
        assertTrue(lib.renameTo(File(root, "before"))); lib.mkdirs(); Made.epub(File(lib, "third.epub"), title = "Harbour Nights", text = trees); File(lib, "third.epub").setLastModified(System.currentTimeMillis() - 600_000); store.settle()
        until("the book that is there") { has("Harbour Nights") }; assertTrue(store.away); assertTrue("${words().map { it.first }}", hasPart("not the one your books stood in") && has("Bring my books here again")); shot("walk6-another-folder")
        press("Bring my books here again"); until("over") { !store.away && !has("Bring my books here again") }; assertTrue(has("Harbour Nights"))
    }
    /** Longer on both devices, met, then one's own lengthening taken back: the other device's words stay marked, one's own go. */
    @Test fun undoOfALengtheningLeavesTheOthersWords() { for (longer in listOf(false, true)) two { a, b, sync ->
        val id = a.s.shelf().single().id; val t = texts(a.s, id)[0]; fun on(u: String, s: Int, e: Int) = Annotation(u, id, Kind.HIGHLIGHT, Anchor.of(0, t, s, e), Placement.PLACED, quote = t.substring(s, e), note = "a thought", colour = "yellow")
        a.s.make(on("h", 40, 60)); sync(); a.s.make(on("a1", if (longer) 10 else 35, 60), listOf(a.s.mark("h")!!)); val undo = a.s.board.undo!!; b.s.make(on("b1", 40, 75), listOf(b.s.mark("h")!!)); sync()
        assertEquals(if (longer) 10 to 75 else 35 to 75, a.s.notes(id).single().anchor!!.let { it.start to it.end }); undo.back(); sync()
        for (d in listOf(a, b)) { val n = d.s.notes(id).single(); assertEquals("${d.name}, own the longer: $longer", 40 to 75, n.anchor!!.let { it.start to it.end }); assertEquals("a thought", n.note) } } }
    /** A finger up or down the page turns nothing; to the side, and by the corner, it does. */
    @Test fun aSwipeUpOrDownTurnsNothing() = Stage(w = 420, h = 900, touch = true) { Made.epub(File(it, "sample.epub"), chapters = 4) }.use {
        store.chooseHinted(); until("the shelf") { has("A Sample") }; press("A Sample"); until("open") { store.myPlace(id()) != null && !has("Search your books") }; pump(20); drag(380f, 450f, 60f, 450f); drag(380f, 450f, 60f, 450f); val was = place(); assertNotEquals(0 to 0, was)
        for ((y, y2) in listOf(250f to 650f, 650f to 250f)) for (dx in listOf(0f, 20f, -20f)) { drag(210f, y, 210f + dx, y2); assertEquals("from $y to $y2, $dx to the side", was, place()) }
        drag(390f, 860f, 60f, 440f); val on = place(); assertNotEquals("the corner, slantwise", was, on); drag(60f, 450f, 380f, 470f); assertEquals("and back", was, place())
    }
    /** The reading page's code is loaded behind the shelf, never on the window's thread: half of what the first book's press cost. */
    @Test fun theReadingPageIsReadyBehindTheShelf() = Stage { Made.epub(File(it, "sample.epub")) }.use {
        until("the reading page's code") { com.eumeter.eubooks.readerReady != null }; assertNotEquals("on the window's thread", Thread.currentThread(), com.eumeter.eubooks.readerReady); assertTrue(onShelf())
    }
    /** A volume key held down is one press. */
    @Test fun aHeldVolumeKeyIsOnePage() { val h = DeskHost(DeskBack()); assertFalse("the volume's, with no book open", h.volumeKey(true, true, 0)); var on = 0; var back = 0; h.volumeKeys = { if (it) on++ else back++ }
        for (n in 0..12) assertTrue(h.volumeKey(true, true, n)); assertTrue(h.volumeKey(true, false, 0)); assertEquals(1, on); assertTrue(h.volumeKey(false, true, 0)); assertEquals(1, back) }
}
