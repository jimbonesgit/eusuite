package com.eumeter.eubooks.desktop

import com.eumeter.common.CarryLent
import com.eumeter.common.FreshStart
import com.eumeter.eubooks.Shelves
import com.eumeter.eubooks.StartAgain
import com.eumeter.eubooks.Store
import com.eumeter.eubooks.core.Kind
import com.eumeter.eubooks.core.Placement
import com.eumeter.eusync.core.BooksPass
import com.eumeter.eusync.core.CarryFolderTree
import com.eumeter.eusync.core.Digest
import com.eumeter.eusync.core.Endpoint
import com.eumeter.eusync.core.FileState
import com.eumeter.eusync.core.FileTree
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * "Start again with an empty library" (Jim, 2026-12-30), on the real stores of made-up devices, with eusync's own pass
 * between them and one folder standing in for the Drive. What is held here: blank on every device, nothing old ever back,
 * and the same books and the same Kindle file brought in again give everything as on the first day.
 */
class StartAgainTest {
    @get:Rule val tmp = TemporaryFolder()
    private val drive by lazy { tmp.newFolder("drive") }

    private inner class Device(val name: String) {
        val root: File = tmp.newFolder(name); val lib = File(root, "library").apply { mkdirs() }; val data = File(root, "data").apply { mkdirs() }; val carry = File(data, "carry")
        val state = HashMap<String, FileState>(); private val elsewhere = FileTree(File(root, "elsewhere").apply { mkdirs() }); var sent = 0; var got = 0
        lateinit var shelves: Shelves; val s: Store get() = shelves.store
        fun open(carrying: Boolean? = true): Device { System.setProperty("eubooks.library", lib.path); System.setProperty("eubooks.data", data.path)
            shelves = Shelves(object : com.eumeter.eubooks.BooksHost by DeskHost(DeskBack()) { override fun discard(file: File) = file.delete() }, name); carrying?.let { s.chooseCarrying(it) }; ready(); return this }
        fun old() = lib.listFiles().orEmpty().filter { it.isFile && !it.name.startsWith(".") }.forEach { it.setLastModified(System.currentTimeMillis() - 600_000 - it.name.hashCode() % 1000) }
        fun ready() { var i = 0; s.shelf(); while (i++ < 200 && s.shelf().any { b -> b.read == null || !File(data, "prints.jsonl").let { it.isFile && it.readText().contains(b.id) } }) Thread.sleep(30); s.shelf() }
        /** What the window does: settles, and starts again where another device was started again. */
        fun settle() { old(); s.settle(); if (s.againDue) { shelves.again(true); assertFalse(s.againDue) }; ready(); s.settle(); ready() }
        fun pass() { sent = 0; got = 0; val real = Folder(drive); BooksPass.run(CarryFolderTree(carry, CarryLent.From.Folder(lib)), elsewhere, object : Endpoint by real {
            override fun download(ref: String) = real.download(ref).also { got += it.size }
            override fun uploadNew(dirRef: String, name: String, bytes: ByteArray) = real.uploadNew(dirRef, name, bytes).also { sent += bytes.size }
            override fun uploadUpdate(ref: String, bytes: ByteArray) = real.uploadUpdate(ref, bytes).also { sent += bytes.size }
        }, state).pass.error?.let { throw it } }
        fun sync() { settle(); pass(); settle() }
        fun titles() = s.shelf().map { it.title }.sorted()
        fun id(title: String = "A Sample") = s.shelf().first { it.title == title }.id
        fun words() = s.shelf().flatMap { b -> s.notes(b.id).filter { it.kind == Kind.HIGHLIGHT && it.placement == Placement.PLACED }.map { it.quote } }.sorted()
        fun books() { Made.epub(File(lib, "sample.epub")); Made.epub(File(lib, "other.epub"), title = "Another", text = { c, p -> "Line $p of part $c, about boats and the winter harbour." }) }
        fun kindle() = runBlocking { shelves.kindle.receive(listOf("My Clippings.txt" to { CLIPPINGS.byteInputStream() })) }
        fun asides() = FreshStart.asides(lib)
    }
    private class Folder(private val root: File) : Endpoint {
        override val rootRef = ""
        private fun f(ref: String) = if (ref.isEmpty()) root else File(root, ref)
        private fun ref(d: String, n: String) = if (d.isEmpty()) n else "$d/$n"
        override fun list(dirRef: String) = f(dirRef).listFiles().orEmpty().map { Endpoint.Entry(ref(dirRef, it.name), it.name, it.isDirectory, if (it.isDirectory) null else Digest.md5(it.readBytes())) }
        override fun download(ref: String) = f(ref).readBytes()
        override fun uploadNew(dirRef: String, name: String, bytes: ByteArray): Pair<String, String?> { f(ref(dirRef, name)).writeBytes(bytes); return ref(dirRef, name) to Digest.md5(bytes) }
        override fun uploadUpdate(ref: String, bytes: ByteArray): String? { f(ref).writeBytes(bytes); return Digest.md5(bytes) }
        override fun createDir(parentRef: String, name: String) = ref(parentRef, name).also { f(it).mkdirs() }
        override fun delete(ref: String) { f(ref).delete() }
    }
    private fun rounds(vararg d: Device, n: Int = 3) = repeat(n) { d.forEach { it.sync() } }
    private fun blank(d: Device) { assertEquals(d.name, emptyList<String>(), d.titles()); assertTrue(d.name, d.shelves.kindle.statuses.isEmpty()); assertTrue(d.lib.listFiles()!!.none { it.isFile && !it.name.startsWith(".") }) }

    /** Books on the computer, a Kindle file, a highlight taken off, a book taken off everywhere, all of it on the phone too. */
    private fun first(a: Device, b: Device): List<String> {
        a.books(); a.open(); b.open(); a.settle(); a.kindle(); rounds(a, b)
        assertEquals(listOf("A Sample", "Another"), b.titles()); assertEquals(listOf(ONE, TWO), a.words()); assertEquals(a.words(), b.words())
        val was = a.words()
        b.s.removeMarks(b.s.notes(b.id()).filter { it.quote == TWO }, ""); a.s.remove(a.s.shelf().first { it.title == "Another" }); rounds(a, b)
        assertEquals(listOf(ONE), a.words()); assertEquals(listOf("A Sample"), b.titles())
        return was
    }
    private fun asOnTheFirstDay(was: List<String>, a: Device, vararg all: Device) {
        a.books(); a.settle(); a.kindle(); rounds(*all)
        for (d in all) { assertEquals(d.name, listOf("A Sample", "Another"), d.titles()); assertEquals(d.name, was, d.words()) }
    }

    @Test fun blankOnBothAndTheSameBooksAndTheSameKindleFileGiveEverythingAgain() {
        val a = Device("computer"); val b = Device("phone"); val was = first(a, b)
        val own = File(a.lib, "My own folder/kept.epub").apply { parentFile.mkdirs(); writeText("not eubooks'") }; File(a.lib, "list.xlsx").writeText("x")
        val name = a.s.deviceId; val look = a.s.pref("carry")
        a.shelves.again(false); assertEquals(emptyList<String>(), a.titles()); assertNotEquals("a new name among the devices", name, a.s.deviceId); assertEquals(look, a.s.pref("carry")); assertTrue(a.s.carrying)
        assertTrue("${a.s.board.word}", a.s.board.word!!.startsWith("Your library is empty here, and will be on your other devices. What was here is set aside in "))
        // the old is whole in the dated folder, and what was the person's own stands where it stood
        val aside = a.asides().single(); assertTrue(File(aside, "sample.epub").length() > 0); assertTrue(File(aside, "What eubooks kept/notes").walk().any { it.isFile && ONE in it.readText() })
        assertEquals("not eubooks'", own.readText()); assertTrue(File(a.lib, "list.xlsx").isFile); assertTrue(a.s.shelf().isEmpty())
        rounds(a, b); assertEquals(emptyList<String>(), a.titles()); blank(b); assertEquals(1, b.asides().size); assertTrue(b.s.board.word!!.startsWith("eubooks was started again with an empty library on another device"))
        // the carried folder holds nothing of before: no words, no pieces
        assertTrue(File(drive, "eusuite/eubooks").walk().filter { it.isFile }.none { ONE in it.readText() || it.length() > 100_000 })
        rounds(a, b, n = 2); a.sync(); b.sync(); assertEquals("nothing travels for nothing", 0 to 0, b.sent to b.got)
        asOnTheFirstDay(was, a, a, b)
        // and it goes on as any library does: a book taken off is off on both, and brought anew is there again
        b.s.remove(b.s.shelf().first { it.title == "Another" }); rounds(a, b); assertEquals(listOf("A Sample"), a.titles())
        // a second time, begun on the other
        b.shelves.again(false); rounds(b, a); a.settle(); assertEquals(emptyList<String>(), a.titles()); assertEquals(emptyList<String>(), b.titles()); assertEquals(2, a.asides().size)
        asOnTheFirstDay(was, b, a, b)
    }

    @Test fun aDeviceThatWasAwayComesBackBlankAndRefillsNobody() {
        val a = Device("computer"); val b = Device("phone"); val c = Device("tablet"); val was = first(a, b); c.open(); rounds(a, b, c)
        assertEquals(listOf("A Sample"), c.titles())
        // the tablet is away, and goes on being used
        val ann = c.s.notes(c.id()).first(); c.s.write(ann.copy(uid = "made-while-away", quote = "Paragraph 9 of chapter 1")); Made.epub(File(c.lib, "away.epub"), title = "Added while away", text = { x, p -> "Away $x $p" }); c.settle()
        a.shelves.again(false); rounds(a, b); asOnTheFirstDay(was, a, a, b)
        rounds(c, a, b); rounds(c, a, b)
        for (d in listOf(a, b, c)) { assertEquals(d.name, listOf("A Sample", "Another"), d.titles()); assertEquals(d.name, was, d.words()) }
        assertTrue("what it had alone is set aside there", File(c.asides().single(), "away.epub").isFile)
    }

    @Test fun aDeviceThatFirstCarriesAfterwardsKeepsItsBooks() {
        val a = Device("computer"); val b = Device("phone"); first(a, b); a.shelves.again(false); rounds(a, b); Thread.sleep(5)
        val c = Device("tablet"); Made.epub(File(c.lib, "mine.epub"), title = "Mine", text = { x, p -> "Mine $x $p" }); c.open(carrying = false); c.settle(); c.s.chooseCarrying(true)
        rounds(c, a, b); for (d in listOf(a, b, c)) assertEquals(d.name, listOf("Mine"), d.titles()); assertTrue(c.asides().isEmpty())
    }

    @Test fun withNothingCarriedOnlyThisDeviceIsBlank() {
        val a = Device("computer"); a.books(); a.open(carrying = false); a.settle(); a.kindle(); val was = a.words(); assertEquals(2, was.size)
        a.shelves.again(false); assertEquals(emptyList<String>(), a.titles()); assertFalse(a.carry.walk().any { it.isFile }); assertTrue(a.s.board.word!!.startsWith("Your library is empty."))
        asOnTheFirstDay(was, a, a)
        // nothing to set aside: no empty folder is made
        val b = Device("empty").open(carrying = false); b.shelves.again(false); assertTrue(b.asides().isEmpty())
    }

    @Test fun stoppedInTheMiddleItIsFinishedAtTheNextStart() {
        val a = Device("computer"); val b = Device("phone"); val was = first(a, b)
        // asked for and written down, and the program ended with one book moved
        val start = FreshStart.name(a.carry, ""); StartAgain.ask(File(a.data, "settings.properties"), start)
        val into = File(a.lib, "Set aside 2026-12-30").apply { mkdirs() }; File(a.data, "settings.properties").appendText("againInto=${into.name}\n"); File(a.lib, "sample.epub").renameTo(File(into, "sample.epub"))
        a.settle(); assertTrue("half done, nothing is carried", !File(a.carry, "fresh").exists())
        a.open(carrying = null); assertEquals(emptyList<String>(), a.titles()); assertEquals(listOf(into), a.asides()); assertTrue(File(into, "What eubooks kept/notes").isDirectory)
        rounds(a, b); blank(b); asOnTheFirstDay(was, a, a, b)
    }

    /** An eubooks from before this: it reads and writes `notes/`, `places/`, `state/`, `books/` and `files/` themselves, and no folder in them. */
    @Test fun anOlderEubooksOnAnotherDeviceLosesNothingAndGivesNothing() {
        val a = Device("computer"); val b = Device("phone"); val was = first(a, b)
        a.shelves.again(false); a.sync(); a.pass()
        // the phone's eusync is new, its eubooks is not: only the pass runs, and the old lines it knows stay as they are
        val lines = File(b.carry, "notes").listFiles()!!.filter { it.isFile }.associate { it.name to it.readText() }; assertTrue(lines.values.any { ONE in it })
        repeat(3) { b.pass(); a.sync() }
        assertEquals("nothing it had was emptied under it", lines, File(b.carry, "notes").listFiles()!!.filter { it.isFile }.associate { it.name to it.readText() })
        assertEquals(listOf("A Sample"), b.titles()); assertEquals(emptyList<String>(), a.titles())
        // it writes on, in its own way
        val own = File(b.carry, "notes").listFiles()!!.first { it.name.startsWith(b.s.deviceId) }; own.appendText(own.readLines().last() + "\n"); repeat(3) { b.pass(); a.sync() }
        assertEquals(emptyList<String>(), a.titles()); assertTrue(a.words().isEmpty()); b.pass(); a.pass(); b.pass(); assertEquals("and nothing goes round and round", 0 to 0, b.sent to b.got)
        asOnTheFirstDay(was, a, a); b.pass(); assertEquals(listOf("A Sample"), b.titles())
        // updated: blank as the others, then with what they have; what it had is set aside
        rounds(b, a); assertEquals(listOf("A Sample", "Another"), b.titles()); assertEquals(was, b.words()); assertNotNull(b.asides().single())
    }

    @Test fun itIsPressedOnceInSettingsAndAskedOnce() {
        val root = tmp.newFolder("window")
        val lib = File(root, "library").apply { mkdirs() }; Made.epub(File(lib, "sample.epub")); File(root, "data").mkdirs()
        System.setProperty("eubooks.library", lib.path); System.setProperty("eubooks.data", File(root, "data").path); val host = DeskHost(DeskBack()); val shelves = Shelves(host, "test").also { it.store.chooseCarrying(false) }
        val s = Stage(w = 900, h = 1400, again = root, card = { androidx.compose.runtime.CompositionLocalProvider(com.eumeter.eubooks.LocalHost provides host) { androidx.compose.runtime.key(shelves.store) { com.eumeter.eubooks.BooksApp(shelves.store, shelves.kindle, onAgain = shelves::again) } } })
        s.pump(); s.until("the shelf") { s.has("A Sample") }
        s.press("Quick settings"); s.pump(); s.press("Open settings"); s.pump(); s.press("Library"); s.pump()
        s.until("the way to it: ${s.words().map { it.first }}") { s.has("Start again with an empty library") }
        s.press("Start again with an empty library"); s.pump(); assertTrue(s.has("Start again with an empty library?")); s.shot("start-again-asked"); s.press("Cancel"); s.pump(); assertEquals(1, shelves.store.shelf().size)
        s.press("Start again with an empty library"); s.pump(); s.press("Start again", 1); s.until("blank") { shelves.store.shelf().isEmpty() }; s.pump(); s.shot("start-again-done")
        assertEquals(1, FreshStart.asides(lib).size)
    }

    private companion object {
        const val ONE = "Paragraph 3 of chapter 2: the river ran on past the stone"; const val TWO = "Paragraph 7 of chapter 3: the river ran on past the stone"
        val CLIPPINGS = listOf(ONE to 40, TWO to 90).joinToString("") { (q, l) -> "A Sample (Nobody)\r\n- Your Highlight on Location $l | Added on Monday, 4 March 2019 22:21:12\r\n\r\n$q\r\n==========\r\n" }
    }
}
