package com.eumeter.eureferences.desktop

import com.eumeter.eureferences.shared.*

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.ImageComposeScene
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
        s.keep(r.id, Form.of(r.work).copy(title = "The slow archive").work(r.work)) {}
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
        val t = store({ ZoteroAnswer(200, "[$item]", 1) }); t.fromZotero()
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
        val w = s.rows.single().work; assertEquals(w, Form.of(w).work(w))
        s.keep("a", Form.of(w).copy(title = "U").work(w)) {}
        val csl = s.rows.single().item.csl; assertEquals("kept", csl["abstract"]); assertTrue(csl["issued"].toString(), csl["issued"].toString().contains("4"))
        assertNotNull(Form.of(w).copy(year = "19").wrong); assertNotNull(Form.of(w).copy(title = "", authors = "").wrong)
    }

    @Test fun `every screen draws, and a click opens a work`() {
        val shots = System.getenv("EUREFERENCES_SHOTS")?.let { File(it).apply { mkdirs() } }
        val s = store(); val backs = DeskBack()
        val scene = ImageComposeScene(1100, 760, Density(1f)) { EuFamily(true) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { ReferencesApp(s, backs) } } }
        var t = 0L
        fun pump(n: Int = 40) = repeat(n) { scene.render(t * 1_000_000); Thread.sleep(4); t += 16 }
        fun shot(name: String) { pump(); val i = scene.render(t * 1_000_000); shots?.let { File(it, "$name.png").writeBytes(i.encodeToData(EncodedImageFormat.PNG)!!.bytes) } }
        fun click(x: Float, y: Float) { for (e in listOf(PointerEventType.Move, PointerEventType.Press, PointerEventType.Release)) scene.sendPointerEvent(e, Offset(x, y), type = PointerType.Mouse); pump() }
        try {
            shot("1-empty"); s.fromText(bib); s.brought = null; shot("2-library")
            click(300f, 175f); shot("3-work"); assertTrue("a work did not open", backs.back()); pump(); assertFalse(backs.back())
            click(996f, 24f); shot("4-bring-in"); s.fromText(bib); shot("5-brought"); assertTrue(backs.back()); pump()
            click(956f, 24f); shot("6-add"); assertTrue(backs.back()); pump()
            s.handed(listOf(paper())); shot("7-document"); s.makeLive(); shot("8-made-live"); assertTrue(backs.back()); pump()
            assertNull(s.doc)
        } finally { scene.close() }
    }
}
