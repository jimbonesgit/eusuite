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
 * WHAT THE FOURTH HOSTILE WALK FOUND (2026-12-26; docs/EUBOOKS.md, "The fourth walk"), each held here on the real screens
 * in an off-screen window or on the real store of two devices, with made-up books. The numbers are the walk's.
 */
class WalkFourFixesTest {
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

    // 3 ---- a note that comes while the box of a joining is open
    @Test fun aNoteThatComesWhileHighlightsAreJoinedIsKept() = two { a, b, sync ->
        val id = a.s.shelf().single().id; b.s.make(hl(id, "old", 40, "short")); sync()
        // the box opens on b, over the old highlight; meanwhile a writes on that one
        val shown = b.s.mark("old")!!; val fresh = hl(id, "new", 30, "short", "a longer run of words"); a.s.note(a.s.mark("old")!!, "short, and far longer from the phone"); sync()
        b.s.make(fresh.copy(note = "short, typed here"), listOf(shown), merged = "short", over = shown.heads); sync()
        for (s in listOf(a.s, b.s)) { val n = s.notes(id).single { it.kind == Kind.HIGHLIGHT }; assertEquals("new", n.uid); assertTrue(n.note, n.note.contains("short, typed here") && n.note.contains("and far longer from the phone")); assertTrue(n.apart) }
        // 16: the other device writes on the joined one, then Undo: each its own, nothing twice
        b.s.board.undo!!.back(); sync(); for (s in listOf(a.s, b.s)) assertEquals(1, s.notes(id).count { it.kind == Kind.HIGHLIGHT })
        b.s.make(hl(id, "p", 200, "note of p")); b.s.make(hl(id, "q", 230, "note of q")); sync()
        b.s.make(hl(id, "pq", 200, "note of p\nnote of q", "the river ran on past"), listOf(b.s.mark("p")!!, b.s.mark("q")!!)); val undo = b.s.board.undo!!; sync()
        a.s.note(a.s.mark("pq")!!, "note of p\nnote of q\nand the phone's"); sync(); undo.back(); sync()
        for (s in listOf(a.s, b.s)) assertEquals(mapOf("p" to "note of p", "q" to "note of q\nand the phone's"), s.notes(id).filter { it.uid in listOf("p", "q", "pq") }.associate { it.uid to it.note })
    }

    // 3 ---- the same on the screen, half typed over a closing
    @Test fun theBoxOfAJoiningKeepsWhatItNeverShowed() {
        val s = Stage { Made.epub(File(it, "sample.epub")) }
        s.open(); val y = s.wordsAt(keep = true); s.press("Highlight"); s.key(Key.Escape); val old = s.highlights().single()
        s.drag(s.w * 0.3f, y, s.w * 0.62f, y + 3f); s.until("a run over it") { s.has("Note") }; s.press("Note"); s.until("the box") { s.has("Keep") }; s.type("typed on the desk")
        s.comes("notes", s.store.mark(old.uid)!!.let { it.said(it.updatedAt + 5, Fact.NOTE) { r -> r.copy(note = "meanwhile on the phone") } })
        Stage(again = s.leave()).use { until("the shelf says so") { hasPart("A note you were typing") }; press("Go on"); until("the box") { has("Keep") && has("typed on the desk") }; press("Keep"); pump(10)
            val n = highlights().single(); assertNotEquals(old.uid, n.uid); assertTrue(n.note, n.note.contains("typed on the desk") && n.note.contains("meanwhile on the phone")) }
    }

    // 10 ---- a highlight kept for its note, and kept on by the person
    @Test fun aHighlightKeptForItsNoteStaysWhenThePersonKeepsIt() = two { a, b, sync ->
        val id = a.s.shelf().single().id; listOf("x", "y", "z").forEachIndexed { i, u -> a.s.make(hl(id, u, 40 + i * 200)) }; sync()
        a.s.removeMarks(listOf("x", "y", "z").map { a.s.mark(it)!! }, "removed"); for (u in listOf("x", "y", "z")) b.s.note(b.s.mark(u)!!, "written meanwhile"); sync()
        for (s in listOf(a.s, b.s)) assertEquals(3, s.notes(id).count { it.rescued })
        b.s.colour(listOf(b.s.mark("x")!!), Mark.PINK); b.s.note(b.s.mark("x")!!, ""); b.s.note(b.s.mark("y")!!, ""); a.s.settleMark(a.s.mark("z")!!); sync(); a.s.note(a.s.mark("z")!!, ""); sync()
        for (s in listOf(a.s, b.s)) { assertEquals("emptied, and bare, and there", setOf("x", "y", "z"), s.notes(id).map { it.uid }.toSet()); assertTrue(s.notes(id).all { it.note.isEmpty() }); assertEquals("pink", s.mark("x")!!.colour) }
        // a removal takes what was shown, not what came a moment before the press
        val bar = b.s.mark("x")!!; a.s.note(a.s.mark("x")!!, "just now"); sync(); b.s.removeMarks(listOf(bar), "removed"); sync(); assertEquals("just now", a.s.mark("x")!!.note); assertFalse(a.s.mark("x")!!.deleted)
        // and one's own words of a moment ago go with it
        val old = b.s.mark("y")!!; b.s.note(old, "mine"); b.s.removeMarks(listOf(old), "removed"); sync(); assertTrue(a.s.mark("y")!!.deleted)
    }

    // 4 ---- a newer edition goes to the other device, a removed book goes from both
    @Test fun aNewerEditionGoesAcross() { for (tiedFirst in listOf(true, false)) for (who in 0..1) two { a, b, sync ->
        val id = a.s.shelf().single().id; a.s.make(hl(id, "h", 40, "mine")); sync()
        File(a.lib, "sample.epub").delete(); Made.epub(File(a.lib, "sample 2nd.epub"), meta = "<dc:publisher>Some Press</dc:publisher>"); a.old(); if (tiedFirst) a.ready() else a.s.settle(); sync(); sync()
        for (d in listOf(a, b)) { assertEquals("${d.name}, known first: $tiedFirst", listOf("sample 2nd.epub"), d.titles()); assertEquals("mine", d.s.notes(d.s.shelf().single().id).single().note) }
        val now = b.s.shelf().single().id; if (b.names().size > 1) assertEquals("the older file is named on its page", listOf("sample.epub"), b.s.older(now).map { it.name })
        val x = listOf(a, b)[who]; assertTrue(x.s.remove(x.s.shelf().single())); sync(); sync()
        assertEquals("gone from both, and no older one instead", emptyList<String>(), a.names() + b.names())
    } }

    // 4 ---- "It is another book": both stand again, on both
    @Test fun anOlderFileSaidToBeAnotherBookIsOne() = two { a, b, sync ->
        File(a.lib, "sample.epub").delete(); Made.epub(File(a.lib, "sample 2nd.epub"), meta = "<dc:publisher>Some Press</dc:publisher>"); a.old(); a.ready(); sync(); sync()
        assertEquals(listOf("sample 2nd.epub"), b.titles()); val now = b.s.shelf().single().id
        b.s.notSame(b.s.earlier(now).single(), now); sync(); sync(); for (d in listOf(a, b)) assertEquals(d.name, 2, d.titles().size)
        // two files of the very same book: one of them removed is one of them removed
        File(b.lib, "sample.epub").copyTo(File(b.lib, "twin.epub")); b.settle(); assertTrue(b.s.remove(b.s.shelf().first { it.file.name == "twin.epub" })); sync(); assertEquals(2, a.titles().size)
    }

    // 6 ---- the library's disk is away
    @Test fun aLibraryThatIsAwayIsSaidAndLosesNothing() = two({ Made.epub(File(it, "sample.epub")); Made.epub(File(it, "b.epub"), title = "Harbour Nights", chapters = 2) }) { a, b, sync ->
        sync(); val away = File(b.root, "away"); assertTrue(b.lib.renameTo(away)); b.s.settle(); b.s.settle(); assertTrue(b.s.between!!.away); assertFalse("no folder in its place", b.lib.exists()); assertEquals(0, b.s.between!!.coming.size)
        assertTrue(a.s.remove(a.s.shelf().first { it.title == "Harbour Nights" })); a.s.settle(); a.give(b); b.s.settle(); b.give(a); a.settle(); assertEquals(listOf("sample.epub"), a.titles())
        assertTrue(away.renameTo(b.lib)); sync(); assertEquals(listOf("sample.epub"), b.titles()); assertEquals(listOf("sample.epub"), a.titles()); assertTrue("and it is said", b.s.board.word.orEmpty().contains("Harbour Nights"))
    }
    @Test fun anEmptyLibraryIsAskedAbout() { val s = Stage(w = 1000, h = 900) { Made.epub(File(it, "sample.epub")); File(it, "sample.epub").setLastModified(1_760_000_000_000) }; s.until("the shelf") { s.has("A Sample") }; s.store.chooseCarrying(true); s.store.settle(); assertEquals(1, s.store.between!!.here); val root = s.leave(); File(root, "library/sample.epub").delete()
        Stage(w = 1000, h = 900, again = root).use { store.chooseCarrying(true); store.settle(); assertTrue("${store.between!!.let { listOf(it.here, it.coming.size) }} ${File(data, "carried.txt").readText()} ${File(data, "carry/books").listFiles()!!.map { it.name + it.readText() }}", store.between!!.away); until("it is said") { hasPart("There is no book in your library's folder any more") }; shot("w4-away"); press("Bring my books here again"); until("then it is on its way", 900) { store.between!!.let { !it.away && it.coming.size == 1 } } } }

    // 9 ---- "Is one of these your copy?" yes, then Undo
    @Test fun undoOfThisIsMyCopyTakesTheHighlightsOutAgain() = Stage(w = 900, h = 1000) { Made.epub(File(it, "b.epub"), title = "The Lamps of the Harbour") }.use {
        until("the shelf", 900) { has("The Lamps of the Harbour") && store.shelf().single().read != null }; val k = KindleIn(store, host); val id = store.shelf().single().id
        fun clip(w: String, l: Int) = "The Lamps of the Hillside (Nobody)\r\n- Your Highlight on page 3 | Location $l-${l + 1} | Added on Monday, 4 March 2024 22:21:12\r\n\r\n$w\r\n==========\r\n"
        runBlocking { k.receive(listOf("My Clippings.txt" to { (clip("words that stand in neither of them", 22) + clip("and a second one just the same", 32)).byteInputStream() })) }
        val s = k.statuses.single(); assertEquals(com.eumeter.eubooks.core.KindleTransfer.State.TO_CONFIRM, s.state); k.pair(s, id); until("they went in", 900) { store.notes(id).size == 2 }
        store.board.undo!!.back(); until("and out again", 900) { store.notes(id).isEmpty() }; assertEquals(com.eumeter.eubooks.core.KindleTransfer.State.TO_CONFIRM, k.statuses.single().state)
    }

    // 13 ---- what could not be written is no fault of the book's
    @Test fun aBookThatCouldNotBeMadeReadyIsTriedAgain() {
        fun books(l: File) { File(l.parentFile, "data/read").apply { mkdirs(); setWritable(false) }; File(l, "notes from the pier.txt").writeText("The pier at night.\n\n" + "The lamps were lit and nobody came to see them. ".repeat(80)); PdfFixtures.book(File(l, "novel.pdf"), 6) }
        val s = Stage(books = ::books); assumeFalse(File(s.data, "read").canWrite())
        s.until("it was tried", 3000) { s.store.shelf().count { it.waits } == 2 }; s.pump(100); assertTrue("${s.words().map { it.first }}", s.has("Not ready yet")); assertFalse(s.has("Can't be opened")); s.shot("w4-not-ready")
        assertTrue(s.store.shelf().all { it.trouble!!.contains("eubooks tries again by itself") }); assertTrue("nothing of it is kept", File(s.data, "books.jsonl").let { !it.isFile || !it.readText().contains("trouble") })
        File(s.data, "read").setWritable(true)
        // pressed, it is tried there and then
        val b = s.store.shelf().first { it.file.name.endsWith(".txt") }; assertNotNull(s.store.ready(b).read); assertEquals(null, s.store.shelf().first { it.id == b.id }.trouble)
        // a verdict the eubooks before kept is looked at again
        val root = s.leave(); val f = File(root, "data/books.jsonl"); f.writeText(JSONObject().put("id", b.id).put("made", com.eumeter.eubooks.core.EpubWriter.MADE).put("kind", "TXT").put("trouble", "This plain text file is damaged or made in a way eubooks doesn't know (${root.path}/data/read/.${b.id}.making.epub.part (Permission denied)).").toString() + "\n")
        Stage(again = root).use { until("it opens again", 3000) { store.shelf().all { it.read != null && it.trouble == null } } }
    }

    // 14 ---- a highlight that has no place here answers no press
    @Test fun aHighlightWithNoPlaceHereAnswersNoPress() = Stage { Made.epub(File(it, "sample.epub")) }.use {
        open(); val w = "a sentence the new edition took out altogether, every word of it"
        store.write(Annotation("x", id(), Kind.HIGHLIGHT, Anchor(w, chapter = 0, start = 0, end = 2000), Placement.PLACED, quote = w, colour = "yellow", file = "0".repeat(32))); pump(30)
        assertEquals(1, highlights().size); var y = h * 0.3f; while (y < h * 0.7f) { click(w0(), y); assertFalse("its bar at $y", has("Remove")); y += 40f; if (has("View")) key(Key.Escape); if (onShelf()) open() }
    }
    private fun Stage.w0() = w / 2f

    // 15 ---- a chapter as long as a shelf of books
    @Test fun aVeryLongChapterIsNotHeldMeasured() = Stage(w = 800, h = 900) { Made.epub(File(it, "long.epub"), title = "One Long Chapter", chapters = 1, paragraphs = 6_000) }.use {
        store.chooseHinted(); until("the shelf", 3000) { has("One Long Chapter") }; press("One Long Chapter"); until("open", 6000) { store.myPlace(id("One Long Chapter")) != null }; pump(20)
        fun held(what: String) = LaidText.holding.let { n -> println("eubooks, a chapter of 1.1 million letters, $what: $n letters held measured"); assertTrue("$what: $n", n in 1..240_000) }
        held("open"); val at = store.myPlace(id("One Long Chapter"))!!.offset
        for (i in 0 until 3) { key(Key.Equals, ctrl = true); pump(200); held("text size ${store.textSize}") }
        // the pages are all there, and turn
        key(Key.MoveEnd); until("the end", 6000) { store.myPlace(id("One Long Chapter"))!!.percent == 100 }; key(Key.DirectionLeft); key(Key.MoveHome); until("the start", 6000) { store.myPlace(id("One Long Chapter"))!!.offset <= at }
        key(Key.DirectionRight); val y = wordsAt(keep = true); press("Highlight"); assertEquals(1, highlights("One Long Chapter").size); held("after a highlight at $y")
    }
    /** A paragraph with no end is set in stretches, and every letter of it is on some page. */
    @Test fun aParagraphAsLongAsABook() { val t = (1..9_000).joinToString(" ") { "word$it" }; val c = com.eumeter.eubooks.core.Chapter("c", listOf(com.eumeter.eubooks.core.Para(t, listOf(com.eumeter.eubooks.core.Style(11_990, 24_100, bold = true)))), emptyMap())
        val spec = com.eumeter.eubooks.PageSpec(700, 900, 19f, androidx.compose.ui.graphics.Color.White, androidx.compose.ui.graphics.Color.Gray, androidx.compose.ui.graphics.Color.Yellow, 1f)
        val p = com.eumeter.eubooks.Paginator.layout(c, 0, spec, androidx.compose.ui.text.TextMeasurer(androidx.compose.ui.text.font.createFontFamilyResolver(), androidx.compose.ui.unit.Density(1f), androidx.compose.ui.unit.LayoutDirection.Ltr, 0)) { null }.pages
        val pieces = p.flatMap { it.pieces.filterIsInstance<com.eumeter.eubooks.TextPiece>() }; assertEquals(0, pieces.first().startOffset); assertEquals(t.length, pieces.last().endOffset); pieces.zipWithNext { x, y -> assertEquals(x.endOffset, y.startOffset) }
        assertTrue(pieces.maxOf { it.layout.layoutInput.text.length } <= 12_000)
        for (i in listOf(0, 11_995, 16_000, 24_000, t.length - 2)) assertTrue("letter $i is on a page", p.any { i in it.start until it.end })
    }

    // 17, 18 ---- a PDF printed sideways; a note on no highlight
    private fun sideways(f: File) = PDDocument().use { d -> val font = PDType1Font(Standard14Fonts.FontName.TIMES_ROMAN)
        repeat(4) { p -> val page = PDPage(PDRectangle.A4); d.addPage(page); PDPageContentStream(d, page).use { c -> for (k in 0..20) { c.beginText(); c.setFont(font, 11f); c.setTextMatrix(Matrix.getRotateInstance(Math.toRadians(90.0), 60f + k * 16f, 60f)); c.showText("Line ${k + 1} of table ${p + 1}, printed on its side for want of room across the page."); c.endText() } } }; d.save(f) }
    @Test fun aPdfPrintedSidewaysIsNoScan() = Stage(1100, 800) { sideways(File(it, "tables.pdf")) }.use {
        val handed = mutableListOf<List<String>>(); host.eubrowser = { null }; host.start = { handed += it }
        store.chooseHinted(); until("the shelf", 3000) { store.shelf().singleOrNull()?.read != null && has(store.shelf().single().title) }; val b = store.shelf().single(); press(b.title)
        until("it is said, and handed to the PDF reader", 900) { hasPart("printed sideways") && hasPart("handed to your PDF reader") && handed.isNotEmpty() }; shot("w4-sideways")
        assertEquals("the person's own PDF reader, with the file", listOf("xdg-open", b.pdf!!.canonicalPath), handed.single())
        press("Back to your books"); until("the shelf again") { has(b.title) }
    }
    @Test fun aKindleNoteOnNoHighlightStandsWhereItsLocationSays() = Stage(1100, 800) { PdfFixtures.typeset(File(it, "lights.pdf")) }.use {
        store.chooseHinted(); val title = "On the Keeping of Lights"; until("the shelf", 3000) { has(title) && store.shelf().single().read != null }; val pdf = store.shelf().single()
        val t = texts(store, pdf.id); val c = t.indices.last { t[it].length > 200 }
        store.write(Annotation("n", pdf.id, Kind.NOTE, Anchor("", chapter = c, start = 100, end = 100), Placement.CHECK, quote = "my own thought about it", note = "my own thought about it", source = "kindle-clippings", kindleLocation = "40"))
        press(title); until("open") { store.myPlace(pdf.id) != null }; pump(30); move(540f, 420f); move(560f, 400f); until("the bar") { has("View") }; press("Highlights")
        until("on its page", 1500) { hasPart("p. ") && has("my own thought about it") && !has("Not found on this PDF's pages") && !has("Looking for it on the pages") }
    }
    // 2 ---- a few words made in another file of the PDF
    @Test fun aFewWordsKeptByAPdfsPageAreToCheckInTheMadeBook() = Stage(1100, 800) { PdfFixtures.long(File(it, "long.pdf"), 12) }.use {
        store.chooseHinted(); until("the shelf", 3000) { store.shelf().singleOrNull()?.read != null && has(store.shelf().single().title) }; val pdf = store.shelf().single()
        val all = texts(store, pdf.id); val words = all.first { it.length > 400 }.split(Regex("\\W+")).first { x -> x.length in 4..12 && all.sumOf { t -> t.windowed(x.length).count { w -> w == x } } > 6 }
        store.write(Annotation("s", pdf.id, Kind.HIGHLIGHT, Anchor(words, "nothing that stands ", " anywhere near it", PdfPlace.chapter(2), 3, 3 + words.length), Placement.PLACED, quote = words, colour = "yellow", file = "0".repeat(32)))
        press(pdf.title); until("open") { store.myPlace(pdf.id) != null }; pump(30); move(540f, 420f); move(560f, 400f); until("the bar") { has("View") }; press("Highlights"); until("to check", 1500) { has("Placed, to check") }
        press("More for this one"); until("its menu") { has("It is in the right place") }; press("It is in the right place"); until("said") { !has("Placed, to check") }; assertEquals(Placement.PLACED, store.mark("s")!!.placement); assertEquals("", store.mark("s")!!.file)
    }

    // 19 ---- a file that could not be kept is not done with
    @Test fun aKindleFileThatCouldNotBeKeptIsReadLater() = Stage(w = 900, h = 1000) { Made.epub(File(it, "sample.epub")) }.use {
        until("the shelf", 900) { has("A Sample") }; val shut = File(data, "kindle/arrived").apply { mkdirs(); setWritable(false) }; assumeFalse(shut.canWrite())
        File(lib, "From Kindle").mkdirs(); File(lib, "From Kindle/My Clippings.txt").writeText("A Sample (Nobody)\r\n- Your Highlight on page 3 | Location 22-23 | Added on Monday, 4 March 2024 22:21:12\r\n\r\nthe light in the window stayed until morning\r\n==========\r\n")
        runBlocking { KindleIn(store, host).look() }; assertFalse(File(data, "kindle/seen.properties").let { it.isFile && it.readText().contains("Clippings") }); shut.setWritable(true)
        val k = KindleIn(store, host); runBlocking { k.look() }; assertEquals(1, k.statuses.size); assertTrue(File(data, "kindle/seen.properties").readText().contains("Clippings"))
    }

    // 20 ---- a home copied onto a second computer
    @Test fun aCopiedHomeIsADeviceOfItsOwn() { val was = System.getProperty("eubooks.machine"); try {
        val a = Device("one"); Made.epub(File(a.lib, "sample.epub")); File(a.data, "settings.properties").writeText("device=abcd1234\ntextSize=22.0\n")
        System.setProperty("eubooks.machine", "machine one"); a.open(); assertEquals("the update makes no device new", "abcd1234", a.s.deviceId); a.old(); a.ready(); val id = a.s.shelf().single().id
        a.s.make(hl(id, "h", 40, "before the copy")); a.s.savePlace(id, 2, 50, 60, "words"); a.settle(); assertEquals("abcd1234", a.open().deviceId)
        val b = Device("two"); a.root.copyRecursively(b.root, true); System.setProperty("eubooks.machine", "machine two"); b.open(); assertNotEquals("a name of its own", "abcd1234", b.s.deviceId); assertEquals("and only one", b.s.deviceId, b.open().deviceId)
        assertEquals("before the copy", b.s.notes(id).single().note); assertEquals(60, b.s.myPlace(id)!!.percent); assertEquals(22f, b.s.textSize)
        a.s.note(a.s.mark("h")!!, "from one"); b.s.make(hl(id, "k", 90, "from two")); repeat(2) { a.settle(); b.settle(); a.give(b); b.give(a) }; a.settle(); b.settle()
        for (s in listOf(a.s, b.s)) assertEquals(mapOf("h" to "from one", "k" to "from two"), s.notes(id).associate { it.uid to it.note })
        // one home used from both machines in turn: one name on each, never a third
        System.setProperty("eubooks.machine", "machine one"); assertEquals("abcd1234", b.open().deviceId); System.setProperty("eubooks.machine", "machine two"); val two = b.open().deviceId; assertNotEquals("abcd1234", two); assertEquals(two, b.open().deviceId)
        // the id cannot be read: the name stays. It is another (a system put on anew): new, and every old row is there
        System.setProperty("eubooks.machine", ""); assertEquals(two, b.open().deviceId); assertEquals(2, b.s.notes(id).size)
        System.setProperty("eubooks.machine", "machine three"); b.open(); assertNotEquals(two, b.s.deviceId); assertEquals(mapOf("h" to "from one", "k" to "from two"), b.s.notes(id).associate { it.uid to it.note }); assertEquals(60, b.s.myPlace(id)!!.percent)
        b.s.note(b.s.mark("k")!!, "and still mine"); b.s.settle(); assertEquals("and still mine", b.open().mark("k")!!.note)
        // one whose id is another at every start does not become a new device for ever
        val names = (1..20).map { System.setProperty("eubooks.machine", "machine $it of many"); b.open().deviceId }.toSet(); assertTrue("$names", names.size <= 8); assertEquals(2, b.s.notes(id).size)
        // the mark, and the id, are in that one file and nowhere else
        val settings = File(b.data, "settings.properties").readText(); assertFalse(settings.contains("machine")); val marks = Regex("deviceOn\\.([0-9a-f]+)").findAll(settings).map { it.groupValues[1] }.toList(); assertTrue(marks.isNotEmpty())
        for (f in b.root.walkTopDown().filter { it.isFile && it.name != "settings.properties" }) { val t = f.readText(Charsets.ISO_8859_1); assertTrue(f.path, marks.none { it in t } && "machine one" !in t && "machine two" !in t) }
        a.root.deleteRecursively(); b.root.deleteRecursively()
    } finally { if (was == null) System.clearProperty("eubooks.machine") else System.setProperty("eubooks.machine", was) } }

    // 21 ---- words chosen with the keyboard alone
    @Test fun wordsAreChosenWithTheKeyboardAlone() = Stage { Made.epub(File(it, "sample.epub")) }.use {
        open(); val at = place(); key(Key.F7); until("the first word is chosen") { has("Highlight") || has("Look up") }; key(Key.DirectionDown); key(Key.DirectionRight); repeat(3) { key(Key.DirectionRight, shift = true) }; key(Key.DirectionLeft, shift = true); shot("w4-keys"); key(Key.H); pump(10)
        val a = highlights().single(); assertEquals(a.anchor!!.exact, 3, a.anchor!!.exact.trim().split(' ').size); assertEquals("the page stayed", at, place())
        key(Key.Escape); key(Key.F7); repeat(2) { key(Key.DirectionDown, shift = true) }; key(Key.N); until("the box") { has("Keep") }; type("by keys alone"); press("Keep"); pump(10); assertTrue(highlights().any { it.note == "by keys alone" })
        key(Key.Escape); key(Key.F7); repeat(400) { if (place() == at) key(Key.DirectionDown, shift = true, wait = 2) }; until("on over the page's end") { place() != at }; until("the words are still chosen") { has("Look up") }; key(Key.Escape); key(Key.DirectionRight); assertFalse(has("Look up"))
    }
    @Test fun wordsOfAPdfAreChosenWithTheKeyboardAlone() = Stage(1100, 800) { PdfFixtures.typeset(File(it, "lights.pdf")) }.use {
        store.chooseHinted(); val title = "On the Keeping of Lights"; until("the shelf", 3000) { has(title) && store.shelf().single().read != null }; val id = store.shelf().single().id; press(title); until("open") { store.myPlace(id) != null }; pump(60); repeat(3) { key(Key.DirectionRight) }; pump(60)
        key(Key.F7); until("a word is chosen", 900) { has("Look up") }; key(Key.DirectionDown); repeat(4) { key(Key.DirectionRight, shift = true) }; key(Key.H); pump(10); val a = store.notes(id).single { it.kind == Kind.HIGHLIGHT }; assertTrue(a.anchor!!.exact, a.anchor!!.exact.trim().split(Regex("\\s+")).size >= 4)
    }
}
