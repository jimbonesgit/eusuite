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
            quiet(st); pump(); press("Bring in from Zotero or a file"); snap("brought"); val all = words().joinToString("\n") { it.first }
            assertTrue(all, "Brought up to date: Berg, 2019, Tidal memory in the made-up estuary: Volume" in all); assertTrue(all, "Counting gulls by ear: DOI" in all)
            assertTrue(all, "What stands as you have it here:" in all && "My own press" in all && "Quay Books" in all); assertTrue(all, "May be a work you have, kept apart (see Duplicates): Lee, 2019, Counting gulls by eye" in all)
        }
        assertEquals("My own press", st.row(id)!!.work.publisher); assertEquals("9", st.row(id)!!.work.volume)
    }

    @Test fun `my own export on a second computer with the same Zotero, the program closed and opened, keeps my notes and my folder`() {
        val home = File(tmp.root, "home"); MadeUpZotero(home).build(extra = 60, extraFolders = 10)
        val a = store("one", home); a.readZotero(); a.brought = null; val ids = a.rows.take(10).map { it.id }.toSet(); a.newFolder("My folder", "", works = ids); for (i in ids) a.note(i, null, "MY NOTE")
        found = File(tmp.root, "library.json"); a.export(null); found = null
        var b = store("two", home); b.fromFiles(listOf(File(tmp.root, "library.json"))); assertEquals(a.rows.size, b.rows.size)
        repeat(2) { b = store("two", home); assertEquals(a.rows.size, b.rows.size); assertEquals(10, b.rows.sumOf { r -> r.about.notes.count { it.text == "MY NOTE" } }); val f = b.arrangement.folders.single { it.name == "My folder" }.id; assertEquals(10, b.counts[f]); assertNull(b.zoteroProblem) }
        assertFalse(b.zoteroSaid.isEmpty())
    }
}
