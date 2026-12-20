package com.eumeter.eureferences.desktop

import com.eumeter.eureferences.shared.*

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.graphics.asComposeCanvas
import androidx.compose.ui.platform.PlatformContext
import androidx.compose.ui.scene.CanvasLayersComposeScene
import androidx.compose.ui.scene.ComposeSceneContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import com.eumeter.eureferences.Style
import com.eumeter.eureferences.WordFile
import com.eumeter.eureferences.ZoteroAnswer
import com.eumeter.eureferences.ZoteroFetch
import com.eumeter.look.EuFamily
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.Executor

/** The store and the screens, off screen and on made-up works. Nothing here opens a connection or touches the person's library. Pictures go to EUREFERENCES_SHOTS when set. */
class WindowTest {
    @get:Rule val tmp = TemporaryFolder()
    private val now = Executor { it.run() }
    private var picks = emptyList<File>(); private var saveAs: File? = null; private var copied = ""; private var html: String? = null
    private val side = object : Side {
        override fun pickFiles(title: String, several: Boolean, done: (List<File>) -> Unit) = done(picks)
        override fun saveFile(title: String, suggested: File, done: (File?) -> Unit) = done(saveAs ?: suggested)
        override fun copy(plain: String, html: String?) { copied = plain; this@WindowTest.html = html }
        override fun open(address: String) { throw AssertionError("opened $address") }
    }
    private val never = ZoteroFetch { throw AssertionError("asked $it") }
    private fun store(z: ZoteroFetch = never, dir: File = File(tmp.root, "data")) = Store(dir, side, now, now, z)

    private val bib = """
        @article{okafor2019, author = {Okafor, Jane A. and Lindqvist, Bo and Marchetti, Carla}, title = {Tidal memory in estuarine sediments}, journal = {Journal of Coastal Studies}, year = {2019}, volume = {12}, number = {3}, pages = {45--67}, doi = {10.5555/jcs.2019.0345}}
        @book{tanaka2018, author = {Tanaka, Hiro}, title = {The slow archive: Notes on keeping}, year = {2018}, publisher = {Harbour Lane Press}, address = {Leeds}, edition = {2}}
        @article{brandt2021, author = {Brandt, Eva and Tanaka, Hiro}, title = {Why do archives forget?}, journal = {Memory Quarterly}, year = {2021}, volume = {8}, number = {1}, pages = {3--19}}
    """.trimIndent()

    @Test fun `brought in, found, changed, deleted and put back, and all of it there next time`() {
        val s = store(); s.fromText(bib)
        assertEquals("3 works added.", s.brought!!.words()); assertEquals(3, s.rows.size); assertNull(s.problem)
        assertEquals(listOf("Why do archives forget?"), s.shown("tanaka memory", SortBy.ADDED, false).map { it.work.title })
        assertEquals(listOf(2018, 2019, 2021), s.shown("", SortBy.YEAR, true).map { it.work.year })
        assertEquals(listOf("Brandt", "Okafor", "Tanaka"), s.shown("", SortBy.AUTHOR, true).map { it.work.authors[0].family })
        val r = s.rows.first { it.work.year == 2018 }
        s.keepCsl(r.id, com.eumeter.eureferences.Fields.keep(r.item.csl, "book", mapOf("title" to "The slow archive"))) {}
        assertTrue(s.rows.first { it.id == r.id }.item.edited)
        s.remove(setOf(r.id)); assertEquals(2, s.rows.size)
        s.fromText(bib); assertEquals(2, s.rows.size); assertEquals(1, s.brought!!.removedBefore)
        s.chips.take(s.chips.notes.first { it.action != null }.id); assertEquals(3, s.rows.size)
        s.takeStyle(Style.MLA)
        val again = store(); assertEquals(3, again.rows.size); assertEquals("The slow archive", again.rows.first { it.id == r.id }.work.title); assertEquals(Style.MLA, again.style)
    }

    @Test fun `a citation and a list are copied with their italics`() {
        val s = store(); s.fromText(bib); val w = s.rows.map { it.work }
        s.copyCitation(w); assertEquals("(Brandt & Tanaka, 2021; Okafor et al., 2019; Tanaka, 2018)", copied)
        s.copyList(w.filter { it.year == 2018 }); assertEquals("Tanaka, H. (2018). The slow archive: Notes on keeping (2nd ed.). Harbour Lane Press.", copied)
        assertEquals("<p>Tanaka, H. (2018). <i>The slow archive: Notes on keeping</i> (2nd ed.). Harbour Lane Press.</p>", html)
    }

    @Test fun `Zotero is asked only when it is pressed, and a closed one is said plainly`() {
        val s = store({ null }); s.fromZotero(); assertTrue(s.problem, s.problem!!.contains("not running")); assertNull(s.busy)
        val item = """{"key": "ABCD2345", "library": {"type": "user", "id": 12}, "csljson": "[{\"id\": \"tanaka\", \"type\": \"book\", \"title\": \"The slow archive\", \"author\": [{\"family\": \"Tanaka\"}]}]"}"""
        val t = store({ a -> if ("/items/top" in a) ZoteroAnswer(200, "[$item]", 1) else ZoteroAnswer(200, "[]", 0) }); t.fromZotero()
        assertEquals("http://zotero.org/users/12/items/ABCD2345", t.rows.single().id)
        t.fromZotero(); assertEquals(1, t.brought!!.same)
    }

    @Test fun `a library that cannot be read is never written over`() {
        val dir = File(tmp.root, "broken").apply { mkdirs() }; val f = File(dir, "library.json").apply { writeText("[{\"id\": ") }
        val s = store(dir = dir); assertNotNull(s.damaged); s.fromText(bib); assertNotNull(s.problem)
        assertEquals("[{\"id\": ", f.readText())
    }

    @Test fun `exported where asked, never into its own folder`() {
        val s = store(); s.fromText(bib); saveAs = File(tmp.root, "mine.bib"); s.export(null)
        assertTrue(saveAs!!.readText().contains("Okafor, Jane A."))
        val own = File(tmp.root, "data/library.json"); val was = own.readText(); saveAs = own; s.export(null)
        assertNotNull(s.problem); assertEquals(was, own.readText())
        saveAs = File(tmp.root, "plain"); s.export(setOf(s.rows[0].id)); assertTrue(File(tmp.root, "plain.json").exists())
    }

    private fun docx(vararg p: String): File {
        val xml = "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body>" + p.joinToString("") { "<w:p><w:r><w:t xml:space=\"preserve\">${it.replace("&", "&amp;")}</w:t></w:r></w:p>" } + "</w:body></w:document>"
        val f = File(tmp.root, "paper.docx")
        java.util.zip.ZipOutputStream(f.outputStream()).use { z -> for ((n, d) in listOf("[Content_Types].xml" to "<Types></Types>", "_rels/.rels" to "<Relationships></Relationships>", "word/document.xml" to xml)) { z.putNextEntry(java.util.zip.ZipEntry(n)); z.write(d.toByteArray()); z.closeEntry() } }
        return f
    }
    private fun paper() = docx("Sediment remembers (Okafor et al., 2019).", "Archives forget (Brandt & Tanaka, 2021).", "References", "Brandt, E., & Tanaka, H. (2021). Why do archives forget? Memory Quarterly, 8(1), 3–19.",
        "Okafor, J. A., Lindqvist, B., & Marchetti, C. (2019). Tidal memory in estuarine sediments. Journal of Coastal Studies, 12(3), 45–67. https://doi.org/10.5555/jcs.2019.0345")

    @Test fun `a document is made live and restyled into new files, and is itself never touched`() {
        val s = store(); s.fromText(bib); val f = paper(); val was = f.readBytes()
        s.handed(listOf(f)); assertEquals(1, s.docAsked); assertEquals(2, s.doc!!.typed); assertEquals(0, s.doc!!.live)
        saveAs = f; s.makeLive(); assertTrue(s.problem!!.contains("never written over")); assertTrue(was.contentEquals(f.readBytes()))
        saveAs = null; s.makeLive(); val live = s.docResult!!.file!!
        assertEquals("paper live.docx", live.name); assertEquals(2, WordFile.read(live.readBytes()).citations.count { it.live != null })
        s.openDoc(live); assertEquals(2, s.doc!!.live); s.restyle(Style.IEEE)
        assertTrue(WordFile.read(s.docResult!!.file!!.readBytes()).text.contains("remembers [1]")); assertTrue(was.contentEquals(f.readBytes()))
        s.openDoc(File(tmp.root, "x.docx").apply { writeText("no") }); assertNotNull(s.problem); assertNull(s.busy)
    }

    @Test fun `the form keeps what it does not show`() {
        val s = store(); s.fromText("""[{"id": "a", "type": "article-journal", "title": "T", "abstract": "kept", "author": [{"literal": "Water Board"}, {"family": "Abe", "given": "Bo"}], "issued": {"date-parts": [[2020, 3, 4]]}}]""")
        val F = com.eumeter.eureferences.Fields; val was = s.rows.single().item.csl
        assertEquals(was, F.keep(was, "article-journal", F.of(was).associateWith { F.show(it, was[it]) }))
        s.keepCsl("a", F.keep(was, "article-journal", mapOf("title" to "U"))) {}
        val csl = s.rows.single().item.csl; assertEquals("kept", csl["abstract"]); assertTrue(csl["issued"].toString(), csl["issued"].toString().contains("4"))
        assertEquals("Water Board\nAbe, Bo", F.show("author", csl["author"])); assertNotNull(F.wrong(mapOf("title" to "", "author" to "")))
    }

    @Test fun `every screen draws, and a press opens a work`() = Screen(store(), 1100, 760).use {
        shot("1-empty"); s.fromText(bib); s.brought = null; shot("2-library")
        press("Why do archives forget?"); shot("3-work"); assertTrue("a work did not open", has("Related works")); assertTrue(backs.back()); pump(); assertFalse(has("Related works")); assertFalse(backs.back())
        press("Bring in from Zotero or a file"); shot("4-bring-in"); s.fromText(bib); shot("5-brought"); assertTrue(backs.back()); pump()
        press("Add a work"); shot("6-add"); assertTrue(has("Kind of work")); assertTrue(backs.back()); pump()
        s.handed(listOf(paper())); shot("7-document"); s.makeLive(); shot("8-made-live"); assertTrue(backs.back()); pump()
        assertNull(s.doc)
    }

    /** A library someone has worked in for a while: folders in folders, tags with colours, notes, a file, a related work. */
    private fun arranged(s: Store) {
        s.fromText(bib + "\n" + more); s.brought = null
        // typed in by hand a second time: bringing it in would have known it for the same work
        s.keepCsl(null, linkedMapOf("type" to "article-journal", "title" to "The Ferry Timetable as a Diary", "author" to listOf(mapOf("family" to "Holt", "given" to "M.")), "issued" to mapOf("date-parts" to listOf(listOf(2017L))), "page" to "77")) {}
        s.newFolder("Thesis", ""); val t = s.arrangement.folders[0].id; s.newFolder("Chapter 1: the river", t); s.newFolder("Chapter 2: archives", t); s.newFolder("To read", "")
        fun id(y: Int) = s.rows.first { it.work.year == y }.id
        val (c1, c2, r) = s.arrangement.folders.drop(1).map { it.id }
        s.file(setOf(id(2019), id(2016), id(2014)), c1); s.file(setOf(id(2018), id(2021)), c2); s.file(setOf(id(2021), id(2023)), r)
        s.tag(setOf(id(2019), id(2014)), "sediment"); s.tag(setOf(id(2021), id(2018)), "memory"); s.tag(setOf(id(2021)), "to discuss with Ana"); s.colour("memory", "#8E6BB0"); s.colour("sediment", "#D4860A")
        s.note(id(2021), null, "The argument on page 7 is the one chapter 2 answers: forgetting as housekeeping, not as loss."); s.relate(id(2021), setOf(id(2018)))
        s.link(id(2021), "/home/someone/papers/brandt-tanaka-2021.pdf", "brandt-tanaka-2021.pdf")
        s.newFolder("Since 2020", "", com.eumeter.eureferences.Find(from = 2020)); s.chips.notes.toList().forEach { n -> s.chips.dismiss(n.id) }
    }
    private val more = """
        @article{d, author = {Moreau, Ines}, title = {Walking a river in eleven maps}, journal = {Cartographic Essays}, year = {2016}, volume = {4}, number = {2}, pages = {101--128}}
        @incollection{e, author = {Adeyemi, Tunde and Holt, Mary}, title = {Footpaths as common knowledge}, booktitle = {Ways of Going}, editor = {Holt, Mary}, year = {2020}, publisher = {Harbour Lane Press}, pages = {55--80}}
        @article{f, author = {Sato, Yuki and Brandt, Eva}, title = {Counting herons: Twelve winters on one bank}, journal = {Journal of Patient Observation}, year = {2022}, volume = {15}, number = {4}, pages = {210--233}}
        @book{g, author = {Lindqvist, Bo}, title = {Mud: A short history}, year = {2014}, publisher = {Estuary Books}, address = {Lund}}
        @phdthesis{h, author = {Pereira, Ana}, title = {Who names a bend in the river?}, school = {University of Harbour}, year = {2023}}
        @article{i, author = {Holt, Mary}, title = {The ferry timetable as a diary}, journal = {Memory Quarterly}, year = {2017}, volume = {4}, number = {3}, pages = {77--92}}
    """.trimIndent()

    @Test fun `folders, tags, the bin and the doubles, with a mouse`() = Screen(store(), 1280, 800).use {
        arranged(s); shot("20-folders"); val n = s.rows.size
        press("Why do archives forget?"); shot("21-work-arranged"); assertTrue(has("brandt-tanaka-2021.pdf")); assertTrue(backs.back()); pump()
        press("Chapter 2: archives"); assertEquals(2, s.shown("", SortBy.ADDED, false, s.place).size); shot("22-in-a-folder")
        press("All works"); val from = at("Mud: A short history"); val to = at("To read")
        drag(from.x, from.y, to.x, to.y) { shot("23-dragging") }
        assertTrue("dropped on a folder", s.rows.first { it.work.year == 2014 }.about.folders.size == 2)
        val ch = at("Chapter 2: archives"); val top = at("To read"); drag(ch.x, ch.y, top.x, top.y); assertEquals("a folder into another", "To read", s.arrangement.path(s.arrangement.folders.first { it.name.startsWith("Chapter 2") }.id)[0])
        s.chips.take(s.chips.notes.last { it.action != null }.id); pump(); assertEquals("Thesis", s.arrangement.path(s.arrangement.folders.first { it.name.startsWith("Chapter 2") }.id)[0])
        press("Duplicates"); shot("24-doubles"); assertEquals(1, s.doubles.size); press("Keep this one"); assertEquals(n - 1, s.rows.size)
        press("Bin"); shot("25-bin"); press("Put back"); assertEquals(n, s.rows.size)
        press("Since 2020"); shot("26-search"); press("All works"); press("New folder"); shot("27-new-folder"); press("Cancel")
        press("New saved search"); shot("28-new-search"); press("Cancel"); press("All ${s.uses.size} tags"); shot("29-tags"); assertTrue(backs.back()); pump()
    }

    @Test fun `the same on a phone's width`() {
        val phone = object : Side by side { override val phone = true }
        Screen(Store(File(tmp.root, "phone"), phone, now, now, never), 400, 820, 2f).use {
            shot("30-phone-empty"); arranged(s); shot("31-phone-folders"); press("Chapter 1: the river"); shot("32-phone-list"); press("Mud: A short history"); shot("33-phone-work")
            press("Edit"); shot("34-phone-edit"); assertTrue(backs.back()); pump(); assertTrue(backs.back()); pump(); assertTrue(backs.back()); pump(); assertTrue("back on the folders", has("Duplicates")); assertFalse(backs.back())
            press("Add a work"); shot("35-phone-add"); assertTrue(backs.back()); pump(); press("Bring in a library or a reference"); shot("36-phone-bring")
        }
    }
}
