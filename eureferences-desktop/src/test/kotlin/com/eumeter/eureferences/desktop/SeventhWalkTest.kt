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
 * THE SEVENTH WALK OF 2026-12-26, KEPT, as far as it is seen in the window: hundreds of questions and what lies below them,
 * and half a note or form whose keeping, disk or work went wrong (the rules themselves: the core's WalkSevenCoreTest).
 */
@OptIn(androidx.compose.ui.InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
class SeventhWalkTest {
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
    private fun Screen.snap(name: String) = shot("walk7-$name")
    private fun file(name: String, text: String) = File(tmp.root, name).apply { writeText(text) }
    private fun bib(key: String, title: String, who: String = "Berg, Ada", year: Int = 2019, more: String = "") = "@article{$key, title={$title}, author={$who}, year=$year$more}\n"

    private fun Store.texts() = rows.flatMap { it.about.notes }.map { it.text } + arrangement.loose.map { it.note.text }
    private fun one(): Pair<Store, String> { val st = store(); st.fromFiles(listOf(file("a.bib", bib("k", "Tidal memory in the made-up estuary")))); st.brought = null; quiet(st); return st to st.rows.single().id }
    private fun Screen.field(label: String) { val f = at(label); click(f.x, f.y); pump() }
    private fun Screen.said() = words().joinToString(" | ") { it.first }

    @Test fun `hundreds of questions - the answers stand above them, the pairs right below a few, and an answer is quick`() {
        val st = store(); val said = ArrayList<String>()
        fun f(y: Int, from: Int) = file("a.bib", (from..4600).joinToString("") { bib("k$it", "On the made-up drift of shore $it", "Author$it, Ada", if (it <= 229) y else 2009, ", journal={Shore Letters}, volume={$it}") })
        st.fromFiles(listOf(f(2009, 1))); st.fromFiles(listOf(file("a.bib", (1..229).joinToString("") { bib("k$it", "On the made-up drift of shore $it", "Author$it, Ada", 2019, ", journal={Shore Letters}, volume={$it}") })))
        assertEquals(229, st.corrections.size)
        st.fromFiles(listOf(file("p.bib", (1..100).joinToString("") { bib("p$it", "Harbour ledgers number $it of the invented port", "Port$it, Ada", 2015, ", journal={Quay}, volume={3}, pages={$it--${it + 9}}") + bib("q$it", "Harbour ledgers number $it of the invented port", "Port$it, Ada", 2016, ", journal={Quay}, volume={4}") })))
        assertEquals(100, st.doubles.count { !it.sure }); st.brought = null; quiet(st)
        Screen(st, 1200, 1400).use { pump(); press("Duplicates"); pump(); snap("many")
            assertTrue(said(), has("Tick all 229, also the 224 not shown")); val act = at("Keep all as they are"); val first = words().first { it.first.startsWith("Author1 2009: On the") }.second
            assertTrue("the answers above the lines", act.y < first.top); assertTrue("the pairs right below: " + said(), has("May be the same work")); assertTrue(said(), words().any { it.first.startsWith("Differs: ") && "2015" in it.first && "Volume “3”" in it.first })
            press("Tick all 229, also the 224 not shown"); pump(); assertEquals(229, st.corrections.count { it.take }); press("Untick all"); pump(); assertEquals(0, st.corrections.count { it.take })
            fun time(what: String, f: () -> Unit) { val l = (1..5).map { val a = System.nanoTime(); f(); (System.nanoTime() - a) / 1e6 }.sorted(); said += "SPEED %-34s median %6.0f worst %6.0f ms".format(what, l[2], l.last()); assertTrue(said.last(), l[2] < 3000) }
            time("one question answered") { st.corrections[0].take = true; st.putRight() }
            time("a pair is two works") { st.different(st.doubles.first { !it.sure }.rows.map { r -> r.id }) }
            time("a pair is one") { val g = st.doubles.first { !it.sure }; st.merge(g.rows[0].id, setOf(g.rows[1].id)) }
        }
        said.forEach(::println); assertEquals(224, st.corrections.size); assertEquals(90, st.doubles.count { !it.sure })
    }

    @Test fun `half a note names its work, and is not kept twice when the program ended between the keeping and the clearing`() {
        val (st, id) = one(); val half = File(tmp.root, "data/half.json")
        Screen(st, 1000, 1000).use { pump(); st.noting = Store.Noting(id, Note("", "")); pump(); type("thought on the shore"); pump(); snap("note-named"); assertTrue(said(), has("On “Tidal memory in the made-up estuary”"))
            val was = half.readText(); press("Keep"); pump(); assertEquals(listOf("thought on the shore"), st.texts()); half.writeText(was) }
        val b = store(); Screen(b, 1000, 1000).use { pump(); if (b.noting != null) { press("Keep"); pump() } }; assertEquals(listOf("thought on the shore"), b.texts()); assertNull(b.noting)
        // the same of a work written by hand
        Screen(b, 1000, 1400).use { pump(); press("Add a work"); pump(); field("Title"); type("By hand"); pump(); val was = half.readText(); press("Keep"); pump(); assertEquals(2, b.rows.size); half.writeText(was) }
        val c = store(); Screen(c, 1000, 1400).use { pump(); if (c.editing != null) { press("Keep"); pump() } }; assertEquals(2, c.rows.size)
    }

    @Test fun `a folder that cannot be written, and a half file cut short, are said`() {
        val (st, id) = one(); val dir = File(tmp.root, "data"); val half = File(dir, "half.json")
        dir.setWritable(false)
        try { Screen(st, 1000, 1000).use { pump(); st.noting = Store.Noting(id, Note("", "")); pump(); type("kept only here"); pump(); snap("unwritable"); assertTrue(said(), words().any { it.first.startsWith("What you are writing cannot be written down on this disk") }) } } finally { dir.setWritable(true) }
        half.writeText("{\"note\": {\"text\": \"cut sho"); val b = store(); Screen(b, 1000, 1000).use { pump(); snap("cut-short"); assertTrue(said(), words().any { "half-unread.json" in it.first }) }
        assertEquals("{\"note\": {\"text\": \"cut sho", File(dir, "half-unread.json").readText()); assertFalse(half.exists())
    }

    @Test fun `half a form of a work that was made one with another meanwhile says where it goes`() {
        val (st, id) = one(); st.fromFiles(listOf(file("b.bib", bib("m", "Tidal memory in the made-up estuary, whole", more = ", journal={Quay}")))); st.brought = null; quiet(st); val other = st.rows.first { it.id != id }.id; val half = File(tmp.root, "data/half.json")
        Screen(st, 1000, 1400).use { pump(); press("Tidal memory in the made-up estuary"); press("Edit"); pump(); field("Volume"); type("7"); pump() }; val was = half.readText(); st.editing = null; st.merge(other, setOf(id)); half.writeText(was)
        val b = store(); Screen(b, 1000, 1400).use { pump(); snap("form-merged"); assertTrue(said(), words().any { "made one with" in it.first && "Tidal memory in the made-up estuary, whole" in it.first }); press("Keep"); pump() }
        assertEquals(1, b.rows.size); assertEquals("7", b.row(other)!!.work.volume); assertEquals("Tidal memory in the made-up estuary, whole", b.row(other)!!.work.title)
    }
}
