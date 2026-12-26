package com.eumeter.eureferences.desktop

import com.eumeter.eureferences.shared.*
import com.eumeter.eureferences.MadeUpZotero
import com.eumeter.eureferences.ZoteroFetch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.event.KeyEvent
import java.io.File
import java.util.concurrent.Executor

/**
 * THE FIFTH WALK OF 2026-12-25, KEPT, as far as it is seen in the window (what a work is, and who said what of it, is held
 * in the core's WalkFiveCoreTest and RoundTripTest). Made-up files in a made-up home. With EUREFERENCES_SHOTS set, each
 * step leaves its picture there.
 */
@OptIn(androidx.compose.ui.InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
class FifthWalkTest {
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
    private fun Screen.snap(name: String) = shot("walk5-$name")
    private fun file(name: String, text: String) = File(tmp.root, name).apply { writeText(text) }
    private fun bib(key: String, title: String, who: String = "Berg, Ada", year: Int = 2019, more: String = "") = "@article{$key, title={$title}, author={$who}, year=$year$more}\n"

    @Test fun `what is only likely one work stands apart in Duplicates, is not taken by Merge all, and can be said to be two`() {
        val st = store()
        // three pairs that are certainly one work (a careless file with a key for each), and one that only may be
        st.fromFiles(listOf(file("a.bib", (1..2).joinToString("") { n -> bib("a$n", "The made-up estuary, study number $n of its kind") + bib("b$n", "The made-up estuary, study number $n of its kind", more = ", volume={3}") } + bib("k", "Effects of drought on made-up rats") + bib("m", "Effects of drought on made-up cats"))))
        assertEquals(6, st.rows.size); assertEquals(2, st.doubles.count { it.sure }); assertEquals(1, st.doubles.count { !it.sure }); st.brought = null; quiet(st)
        Screen(st, 1200, 800).use {
            pump(); press("Duplicates"); snap("duplicates"); assertTrue(has("May be the same work")); assertTrue(has("Merge all 2…"))
            press("Merge all 2…"); press("Merge"); assertEquals("the pair that only may be one is left", 4, st.rows.size); assertEquals(1, st.doubles.size); quiet(st); pump()
            press("These are two works"); pump(); assertTrue(st.doubles.isEmpty()); assertEquals(4, st.rows.size); snap("duplicates-none")
            assertTrue(st.undoLast()); pump(); assertEquals("and that can be taken back", 1, st.doubles.size)
        }
        // said once, it holds when the program is opened again
        st.different(st.doubles.single().rows.map { it.id }); assertTrue(store().doubles.isEmpty())
    }

    @Test fun `a file that brings works up to date names each, with its fields, and what stands as it was made here`() {
        val st = store(); st.fromFiles(listOf(file("a.bib", bib("k", "Tidal memory in the made-up estuary", more = ", publisher={Hull Press}") + bib("m", "Counting gulls by ear", "Lee, Bo"))))
        val id = st.rows.single { it.work.key == "k" }.id; st.keepCsl(id, st.row(id)!!.item.csl + ("publisher" to "My own press")) {}
        st.fromFiles(listOf(file("a2.bib", bib("k", "Tidal memory in the made-up estuary", more = ", publisher={Quay Books}, volume={9}") + bib("m", "Counting gulls by ear", "Lee, Bo", more = ", doi={10.5555/gulls}") + bib("n", "Counting gulls by eye", "Lee, Bo"))))
        Screen(st, 1200, 800).use {
            quiet(st); pump(); press("Bring in from Zotero or a file"); snap("brought"); assertTrue("above what was changed", at("See the library").y < words().first { it.first.startsWith("Brought up to date") }.second.top); val all = words().joinToString("\n") { it.first }
            assertTrue(all, "Brought up to date: Berg, 2019, Tidal memory in the made-up estuary: Volume" in all); assertTrue(all, "Counting gulls by ear: DOI" in all)
            assertTrue(all, "A file says something else of this work" in all && "My own press" in all && "Quay Books" in all); assertTrue(all, "May be a work you have, kept apart (see Duplicates): Lee, 2019, Counting gulls by eye" in all)
        }
        assertEquals("My own press", st.row(id)!!.work.publisher); assertEquals("9", st.row(id)!!.work.volume)
    }

    @Test fun `an entry that may be a work put right in the file is kept beside it until I say so on the page`() {
        val st = store(); fun f(n: String, a: String, b: String) = file(n, bib("k", a) + bib("m", b, "Lee, Bo"))
        st.fromFiles(listOf(f("a.bib", "Tidal memory in the made-up estuery", "Counting gulls by eer")))
        val k = st.rows.single { it.work.key == "k" }.id; val m = st.rows.single { it.work.key == "m" }.id; st.note(k, null, "MINE")
        st.fromFiles(listOf(f("a.bib", "Tidal memory in the made-up estuary", "Counting gulls by ear"))); assertEquals(4, st.rows.size); assertEquals(2, st.corrections.size); assertEquals("Tidal memory in the made-up estuery", st.row(k)!!.work.title)
        Screen(st, 1200, 900).use {
            quiet(st); pump(); press("Bring in from Zotero or a file"); assertTrue(has("Put the ticked ones right")); press("Put the ticked ones right"); assertEquals("nothing ticked, nothing done", 4, st.rows.size)
            st.corrections.single { c -> c.it.old == k }.take = true; pump(); snap("corrections"); assertTrue(words().any { "the file says “Tidal memory in the made-up estuary”" in it.first }); press("Put this 1 work right"); pump()
        }
        assertEquals(3, st.rows.size); assertEquals("Tidal memory in the made-up estuary", st.row(k)!!.work.title); assertEquals("MINE", st.row(k)!!.about.notes.single().text); assertEquals("Counting gulls by eer", st.row(m)!!.work.title); assertEquals("the one not ticked is asked still", m, st.corrections.single().it.old)
        assertTrue(st.undoLast()); assertEquals(4, st.rows.size); assertEquals("Tidal memory in the made-up estuery", st.row(k)!!.work.title)
    }

    @Test fun `what is half written stays when the phone is turned, and is there again after the program was ended`() {
        val st = store(); st.fromFiles(listOf(file("a.bib", bib("k", "Tidal memory in the made-up estuary")))); st.brought = null; quiet(st); val id = st.rows.single().id; val half = File(tmp.root, "data/half.json")
        /** The program ends as it stands and is started again: a store and a screen of its own. */
        fun again(w: Int = 400, then: Screen.(Store) -> Unit) { val b = store(); Screen(b, w, 900).use { pump(); then(b) } }
        Screen(st, 1000, 1600).use {
            turn(400, 900); press("All works"); press("Tidal memory in the made-up estuary"); val y = at("Notes").y; val n = words().filter { it.first == "Add" }.indexOfFirst { kotlin.math.abs(it.second.center.y - y) < 12 }; press("Add", n); type("half a note"); pump(); assertEquals("half a note", st.noting!!.text.text)
            turn(1000, 700); assertTrue(words().joinToString { it.first }, has("Keep")); assertEquals("half a note", st.noting!!.text.text); turn(400, 900); assertTrue(has("Keep")); pump()
        }
        again { b -> assertTrue(words().joinToString { it.first }, has("A note")); press("Keep"); pump(); assertEquals("half a note", b.row(id)!!.about.notes.single().text); assertFalse(half.exists()) }
        // a work's form, begun and left standing; left on purpose, it is gone
        again(1000) { press("Add a work"); val f = at("Title"); click(f.x, f.y); type("half a work"); pump(); assertTrue(half.exists()) }
        again { b -> assertTrue(words().joinToString { it.first }, has("Add a work")); assertEquals("half a work", b.editing!!.texts["title"]); backs.back(); pump(); press("Leave"); pump(); assertFalse(half.exists()) }
        // what was pasted, a line put right, and a style's text that does not read yet
        again { b -> b.pasted = "Okafor, J. A. (2019). Tidal memory. Journal of Coastal Studies, 12(3), 345-367."; pump(); b.fromText(b.pasted); pump(); b.guess!!.lines[0].right(mapOf("title" to "Put right by me")); pump() }
        again { b -> assertEquals("Put right by me", b.guess!!.lines.single().work.title); assertTrue(has("Add this 1 work")); press("Add this 1 work"); pump(); assertEquals(2, b.rows.size); b.pasted = ""; b.styling = Store.Styling("apa", false, "Mine", "<style half"); pump() }
        again { b -> assertTrue(words().joinToString { it.first }, has("A style of your own")); assertEquals("<style half", b.styling!!.text); backs.back(); pump(); press("Leave"); pump(); assertFalse(half.exists()) }
    }

    @Test fun `a note of mine that came by my own export is not said to be Zotero's`() {
        val a = store("one"); a.fromFiles(listOf(file("a.bib", bib("k", "Tidal memory in the made-up estuary")))); a.note(a.rows.single().id, null, "MY NOTE"); found = File(tmp.root, "library.json"); a.export(null); found = null
        val b = store("two"); b.fromFiles(listOf(File(tmp.root, "library.json"))); b.brought = null; assertTrue("it says where it came from", b.rows.single().about.notes.single().from.isNotEmpty())
        Screen(b, 400, 1600).use { quiet(b); pump(); press("All works"); press("Tidal memory in the made-up estuary"); pump(); assertTrue(words().joinToString { it.first }, has("MY NOTE")); assertFalse(words().any { it.first.startsWith("From Zotero") }) }
    }

    @Test fun `my own export on a second computer with the same Zotero, the program closed and opened, keeps my notes and my folder`() {
        val home = File(tmp.root, "home"); MadeUpZotero(home).build(extra = 60, extraFolders = 10)
        val a = store("one", home); a.readZotero(); a.brought = null; val ids = a.rows.take(10).map { it.id }.toSet(); a.newFolder("My folder", "", works = ids); for (i in ids) a.note(i, null, "MY NOTE")
        found = File(tmp.root, "library.json"); a.export(null); found = null
        var b = store("two", home); b.fromFiles(listOf(File(tmp.root, "library.json"))); assertEquals(a.rows.size, b.rows.size)
        repeat(2) { b = store("two", home); assertEquals(a.rows.size, b.rows.size); assertEquals(10, b.rows.sumOf { r -> r.about.notes.count { it.text == "MY NOTE" } }); val f = b.arrangement.folders.single { it.name == "My folder" }.id; assertEquals(10, b.counts[f]); assertNull(b.zoteroProblem) }
        assertFalse(b.zoteroSaid.isEmpty())
    }

    @Test fun `Ctrl+Z takes back the reading of Zotero in its turn, Ctrl+Y does it again, act by act, until something else is done`() {
        val home = File(tmp.root, "home"); val z = MadeUpZotero(home).build(); val st = store("data", home); st.readZotero(); st.brought = null; val n = st.rows.size; val folders = st.arrangement.folders.size
        fun texts() = st.chips.notes.joinToString(" | ") { it.text }
        val id = st.rows[0].id; st.tag(setOf(id), "mine"); st.note(id, null, "A note")
        z.open().use { c -> z.item(c, "NEWWORK1", "book", mapOf("title" to "A new arrival"), listOf(Triple("author", "Haddad", "Rima"))) }; st.readZotero(); st.brought = null; assertEquals(n + 1, st.rows.size)
        Screen(st, 1200, 800).use {
            fun ctrl(k: Int, shift: Boolean = false) { key(k, ctrl = true, shift = shift); pump() }
            pump(); ctrl(KeyEvent.VK_Z); assertEquals("the reading, which was last", n, st.rows.size); assertTrue(texts(), "Taken back: Zotero was read again" in texts()); assertEquals(1, st.row(id)!!.about.notes.size)
            ctrl(KeyEvent.VK_Z); assertEquals(0, st.row(id)!!.about.notes.size); ctrl(KeyEvent.VK_Z); assertFalse(st.row(id)!!.about.tagged("mine"))
            // the first reading is where it ends: one press too many never empties the library
            ctrl(KeyEvent.VK_Z); ctrl(KeyEvent.VK_Z); assertTrue(texts(), "There is nothing to take back." in texts()); assertEquals(n, st.rows.size); assertEquals(folders, st.arrangement.folders.size)
            ctrl(KeyEvent.VK_Z, shift = true); assertTrue(st.row(id)!!.about.tagged("mine")); assertTrue(texts(), "Done again: The tag “mine”" in texts())
            // done again, it can be taken back again
            ctrl(KeyEvent.VK_Z); assertFalse(st.row(id)!!.about.tagged("mine")); ctrl(KeyEvent.VK_Y); ctrl(KeyEvent.VK_Y); assertEquals("A note", st.row(id)!!.about.notes.single().text); ctrl(KeyEvent.VK_Y); assertEquals(n + 1, st.rows.size)
            ctrl(KeyEvent.VK_Y); assertTrue(texts(), "There is nothing to do again." in texts())
            // something else done: what was taken back is not done again over it
            ctrl(KeyEvent.VK_Z); st.tag(setOf(id), "later"); ctrl(KeyEvent.VK_Y); assertEquals(n, st.rows.size)
            // the search field, with nothing typed in it: Undo is the library's, and Escape gives the keyboard back to the list
            key(KeyEvent.VK_F, ctrl = true); pump(); assertTrue(st.inSearch); ctrl(KeyEvent.VK_Z); assertFalse(st.row(id)!!.about.tagged("later")); ctrl(KeyEvent.VK_Y); assertTrue(st.row(id)!!.about.tagged("later"))
            type("ab"); pump(); assertTrue(st.inSearch); backs.back(); pump(); assertTrue(st.inSearch); backs.back(); pump(); assertFalse("out of the field", st.inSearch)
        }
    }

    @Test fun `a guessed line can be left out or put right before anything is added`() {
        val st = store(); val list = file("list.txt", "Buy milk, eggs and 2 loaves before 2024 (Tuesday).\nMartin, P. et Bernard, L. (dir.) (2012). Estuaires imaginaires. Presses de l'Estuaire.\nOkafor, J. A., & Lindqvist, P. (2019). Tidal memory in estuarine sediments.\n    Journal of Coastal Studies, 12(3), 345-367.\n")
        st.handed(listOf(list)); val g = st.guess!!; val milk = g.lines.indexOfFirst { "milk" in it.said }; val wrong = g.lines.indexOfFirst { "Estuaires" in it.said }
        assertTrue("an entry over two lines is one", g.lines.single { "Okafor" in it.said }.said.endsWith("345-367."))
        Screen(st, 1200, 900).use {
            pump(); snap("guess"); if (milk >= 0) { val row = words().first { it.first.startsWith("Read from: Buy milk") }.second; click(row.left - 24, row.top - 18) ; if (g.lines[milk].take) g.lines[milk].take = false }
            press("Put right", wrong); pump(); snap("guess-right"); assertTrue(has("Authors, one a line: Family, Given")); g.lines[wrong].right(mapOf("title" to "Estuaires imaginaires", "author" to "Martin, P.\nBernard, L.")); pump()
            assertTrue(words().joinToString { it.first }, has("Add these ${g.taken} works")); press("Add these ${g.taken} works"); pump()
        }
        assertTrue(st.rows.none { "milk" in it.work.title.lowercase() }); val e = st.rows.single { it.work.title == "Estuaires imaginaires" }; assertEquals(listOf("Martin", "Bernard"), e.work.authors.map { it.family }); assertEquals(2012, e.work.year)
        // a program's own table, and Better BibTeX's own JSON, are said for what they are
        st.handed(listOf(file("zotero.csv.txt", "\"Key\",\"Item Type\",\"Publication Year\",\"Author\",\"Title\"\n\"ABCD2345\",\"journalArticle\",\"2019\",\"Okafor, Jane A.\",\"Tidal memory in estuarine sediments\"\n"))); assertNull(st.guess); assertTrue(st.brought!!.words(), "it is a table" in st.brought!!.words())
        st.handed(listOf(file("better.json", """{"config":{},"items":[{"itemType":"journalArticle","title":"BBT","creators":[{"lastName":"Okafor"}],"itemKey":"ABCD"}]}"""))); assertTrue(st.brought!!.words(), "Better BibTeX" in st.brought!!.words())
    }
}
