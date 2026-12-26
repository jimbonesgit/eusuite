package com.eumeter.eureferences.desktop

import com.eumeter.eureferences.shared.*
import com.eumeter.eureferences.Note
import com.eumeter.eureferences.ZoteroFetch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.Executor

/**
 * THE SIXTH WALK OF 2026-12-26, KEPT, as far as it is seen in the window: what is open holds what it began from, and every
 * question is there until it is answered (the rules themselves: the core's WalkSixCoreTest). Another device is played by the
 * store being told something while the form or the note stands open.
 */
@OptIn(androidx.compose.ui.InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
class SixthWalkTest {
    @get:Rule val tmp = TemporaryFolder()
    private val now = Executor { it.run() }
    private var found: File? = null
    private open inner class Desk(val zotero: File?, override val deviceName: String = "Desk") : Side {
        override fun pickFiles(title: String, several: Boolean, done: (List<File>) -> Unit) = done(listOfNotNull(found))
        override fun saveFile(title: String, suggested: File, done: (File?) -> Unit) = done(found)
        override fun copy(plain: String, html: String?) {}
        override fun open(address: String) {}
        override fun worker(name: String) = now
        override val zoteroHome get() = zotero
    }
    private val never = ZoteroFetch { throw AssertionError("asked $it") }
    private fun store(name: String = "data", zotero: File? = null) = Store(File(tmp.root, name), Desk(zotero, name), now, now, never)
    private fun quiet(st: Store) = st.chips.notes.toList().forEach { st.chips.dismiss(it.id) }
    private fun Screen.snap(name: String) = shot("walk6-$name")
    private fun file(name: String, text: String) = File(tmp.root, name).apply { writeText(text) }
    private fun bib(key: String, title: String, who: String = "Berg, Ada", year: Int = 2019, more: String = "") = "@article{$key, title={$title}, author={$who}, year=$year$more}\n"

    private fun Store.texts() = rows.flatMap { it.about.notes }.map { it.text } + arrangement.loose.map { it.note.text }
    private fun one(): Pair<Store, String> { val st = store(); st.fromFiles(listOf(file("a.bib", bib("k", "Tidal memory in the made-up estuary")))); st.brought = null; quiet(st); return st to st.rows.single().id }
    private fun Screen.field(label: String) { val f = at(label); click(f.x, f.y); pump() }
    private fun Screen.said() = words().joinToString(" | ") { it.first }

    @Test fun `Keep in a work's form leaves what came meanwhile, and shows both where both changed a field`() {
        val (st, id) = one(); st.note(id, null, "MINE")
        Screen(st, 1000, 1400).use {
            pump(); press("Tidal memory in the made-up estuary"); press("Edit"); pump(); field("Volume"); type("7"); pump()
            // the laptop: a DOI and an abstract, and another title
            st.keepCsl(id, st.row(id)!!.item.csl + mapOf("DOI" to "10.5555/t", "abstract" to "From the laptop", "title" to "The laptop's title")) {}; pump()
            snap("form-followed")
            press("Keep"); pump(); assertEquals(listOf("7", "10.5555/t", "From the laptop", "The laptop's title"), listOf("volume", "DOI", "abstract", "title").map { st.row(id)!!.item.csl[it] })
            press("Edit"); pump(); field("Title"); type("Mine, "); pump(); val typed = st.editing!!.texts.getValue("title"); assertTrue(typed, "Mine, " in typed); st.keepCsl(id, st.row(id)!!.item.csl + ("title" to "The laptop's second")) {}; pump(); snap("form-both")
            assertTrue(said(), has("It says elsewhere now: “The laptop's second”")); press("Keep"); pump(); assertEquals("nothing is kept until the person chose", "The laptop's second", st.row(id)!!.work.title)
            press("Keep mine"); pump(); press("Keep"); pump(); assertEquals(typed, st.row(id)!!.work.title); assertEquals("10.5555/t", st.row(id)!!.item.csl["DOI"])
            // deleted meanwhile: said, and put back with all that was on it
            press("Edit"); pump(); field("Volume"); type("8"); pump(); val vol = st.editing!!.texts.getValue("volume"); st.remove(setOf(id)); pump(); snap("form-gone"); assertTrue(said(), has("Keep as a new work") && has("Put it back"))
            press("Put it back"); pump(); press("Keep"); pump(); assertEquals(1, st.rows.size); assertEquals(vol, st.row(id)!!.work.volume); assertEquals(listOf("MINE"), st.texts())
        }
    }

    @Test fun `a note kept while its work or the note itself was changed elsewhere is never lost and never takes the place of another`() {
        val (st, id) = one()
        Screen(st, 1000, 1000).use {
            pump(); st.noting = Store.Noting(id, Note("", "")); pump(); type("written while it went"); pump(); st.remove(setOf(id)); pump(); press("Keep"); pump(); snap("note-gone")
            assertTrue(said(), words().any { it.first.startsWith("The work was deleted while you wrote") }); assertTrue(st.texts().isEmpty()); press("Put the work back, with it"); pump(); assertEquals(listOf("written while it went"), st.texts()); assertEquals(1, st.rows.size); assertNull(st.noting)
            assertTrue(st.undoLast()); pump(); assertEquals(0, st.rows.size); assertTrue(st.texts().isEmpty())
            st.noting = Store.Noting(id, Note("", "")); pump(); type("alone"); pump(); press("Keep"); pump(); press("Keep it as a note on its own"); pump(); assertEquals(listOf("alone"), st.texts()); st.restore(setOf(id)); pump()
            // written on elsewhere: both are shown
            st.note(id, null, "FIRST"); val n = st.row(id)!!.about.notes.single(); st.noting = Store.Noting(id, n); pump(); type(" and half"); pump(); st.note(id, n.id, "FIRST, and the laptop's"); pump(); press("Keep"); pump(); snap("note-both")
            assertTrue(said(), has("FIRST, and the laptop's")); assertTrue(st.noting != null); press("Keep both"); pump(); assertEquals(setOf("alone", "FIRST, and the laptop's", "FIRST and half"), st.texts().toSet()); assertNull(st.noting)
        }
    }

    @Test fun `half a note and half a form reopened after the laptop wrote on are held against what stands now`() {
        val (st, id) = one(); st.note(id, null, "FIRST"); val n = st.row(id)!!.about.notes.single(); val half = File(tmp.root, "data/half.json")
        Screen(st, 1000, 1000).use { pump(); st.noting = Store.Noting(id, n); pump(); type(" and half a word"); pump() }; val note = half.readText(); st.noting = null; st.note(id, n.id, "FIRST and much more from the laptop"); half.writeText(note)
        val b = store(); Screen(b, 1000, 1000).use { pump(); press("Keep"); pump(); assertEquals(listOf("FIRST and much more from the laptop"), b.texts()); assertTrue(said(), has("Only the other")); press("Keep both"); pump(); assertEquals(2, b.texts().size) }
        Screen(b, 1000, 1400).use { pump(); press("Tidal memory in the made-up estuary"); press("Edit"); pump(); field("Volume"); type("7"); pump() }; val form = half.readText(); b.editing = null; b.keepCsl(id, b.row(id)!!.item.csl + mapOf("DOI" to "10.5555/t", "volume" to "12")) {}; half.writeText(form)
        val c = store(); Screen(c, 1000, 1400).use { pump(); assertTrue(said(), has("It says elsewhere now: “12”")); press("Take that"); pump(); field("Title"); type("X"); pump(); press("Keep"); pump() }; assertEquals("12", c.row(id)!!.work.volume); assertEquals("10.5555/t", c.row(id)!!.item.csl["DOI"])
        // the work gone for good: every field is still in the form
        Screen(c, 1000, 1400).use { pump(); press(c.row(id)!!.work.title); press("Edit"); pump(); field("Volume"); type("3"); pump() }; val gone = half.readText(); c.editing = null; c.remove(setOf(id)); c.emptyBin(); half.writeText(gone)
        val d = store(); Screen(d, 1000, 1400).use { pump(); assertTrue(said(), has("Keep as a new work")); press("Keep as a new work"); pump() }; assertEquals("10.5555/t", d.rows.single().item.csl["DOI"]); assertEquals("Berg", d.rows.single().work.authors.single().family)
    }

    @Test fun `a long paste beside half a note, or a library that cannot be read, takes nothing of what is half written`() {
        val (st, id) = one(); val half = File(tmp.root, "data/half.json"); val lib = File(tmp.root, "data/library.json")
        Screen(st, 1000, 1000).use { pump(); st.noting = Store.Noting(id, Note("", "")); pump(); type("half"); pump(); st.pasted = "x".repeat(1_200_000); pump(); assertTrue(half.exists() && "half" in half.readText() && half.length() < 10_000) }
        val good = lib.readText(); lib.writeText("[{ broken"); val was = half.readText(); val b = store(); Screen(b, 1000, 1000).use { pump(); assertTrue(b.damaged != null); pump() }; assertEquals(was, half.readText())
        lib.writeText(good); val c = store(); Screen(c, 1000, 1000).use { pump(); assertEquals(id, c.noting!!.work); press("Keep"); pump() }; assertEquals(listOf("half"), c.texts())
    }

    @Test fun `what a file raised is found under Duplicates after a restart, with the same count, until it is answered`() {
        val st = store(); fun f(y: Int) = file("a.bib", (1..5).joinToString("") { bib("k$it", "On the made-up drift of shore $it", "Author$it, Ada", y) })
        st.fromFiles(listOf(f(2009))); st.fromFiles(listOf(f(2019))); assertEquals(5, st.corrections.size)
        val b = store(); assertEquals(5, b.corrections.size)
        Screen(b, 1200, 1000).use { pump(); press("Duplicates"); pump(); snap("duplicates-asked"); assertTrue(said(), words().any { it.first.startsWith("A file says something else of these 5 works") })
            b.corrections[0].take = true; pump(); press("Put this 1 work right"); pump(); assertEquals(4, b.corrections.size); assertEquals(9, b.rows.size); assertTrue(b.undoLast()); assertEquals(5, b.corrections.size); assertEquals(10, b.rows.size); pump()
            press("Keep all as they are"); pump(); assertTrue(b.corrections.isEmpty()) }
        assertTrue(store().corrections.isEmpty()); assertEquals(10, store().rows.size)
    }

    @Test fun `Undo says it took back only what it took back`() {
        val (st, id) = one(); fun texts() = st.chips.notes.joinToString(" | ") { it.text }
        st.keepForm(id, st.row(id)!!.item.csl, st.row(id)!!.item.csl + ("title" to "Mine"), {}) {}; st.caught { s -> s.keepCsl(id, s.item(id)!!.csl + ("volume" to "12"), "2026-12-26T10:00:00Z") }
        assertTrue(st.undoLast()); assertEquals("Tidal memory in the made-up estuary", st.row(id)!!.work.title); assertEquals("12", st.row(id)!!.work.volume); assertTrue(texts(), "Taken back: Changes kept" in texts())
        assertTrue(st.redoLast()); assertEquals("Mine", st.row(id)!!.work.title); quiet(st); st.caught { s -> s.keepCsl(id, s.item(id)!!.csl + ("title" to "The laptop's"), "2026-12-26T10:00:00Z") }
        assertTrue(st.undoLast()); assertEquals("The laptop's", st.row(id)!!.work.title); assertFalse(texts(), "Taken back" in texts()); assertTrue(texts(), "Nothing was taken back: it was changed again since" in texts())
    }
}
