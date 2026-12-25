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
        override fun worker(name: String) = now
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
        // (the chip of the deleting: every act has one now, so it is found by what it says)
        s.chips.take(s.chips.notes.first { it.action != null && it.text.startsWith("Moved to the bin") }.id); assertEquals(3, s.rows.size)
        s.takeStyle("modern-language-association")
        val again = store(); assertEquals(3, again.rows.size); assertEquals("The slow archive", again.rows.first { it.id == r.id }.work.title); assertEquals("modern-language-association", again.style.id)
    }

    @Test fun `a citation and a list are copied with their italics`() {
        val s = store(); s.fromText(bib); val w = s.rows.map { it.work }
        s.copyCitation(w); assertEquals("(Brandt & Tanaka, 2021; Okafor et al., 2019; Tanaka, 2018)", copied)
        s.copyList(w.filter { it.year == 2018 }); assertEquals("Tanaka, H. (2018). The slow archive: Notes on keeping (2nd ed.). Harbour Lane Press.", copied)
        assertEquals("<p style=\"padding-left:2em;text-indent:-2em\">Tanaka, H. (2018). <i>The slow archive: Notes on keeping</i> (2nd ed.). Harbour Lane Press.</p>", html)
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
        s.openDoc(live); assertEquals(2, s.doc!!.live); s.restyle(s.styles.hand("ieee"))
        assertTrue(WordFile.read(s.docResult!!.file!!.readBytes()).text.contains("remembers [1]")); assertTrue(was.contentEquals(f.readBytes()))
        s.openDoc(File(tmp.root, "x.docx").apply { writeText("no") }); assertNotNull(s.problem); assertNull(s.busy)
    }

    @Test fun `a choice kept under an old name is the style it stood for`() {
        val dir = File(tmp.root, "old").apply { mkdirs() }; File(dir, "settings.json").writeText("""{"style": "VANCOUVER"}"""); assertEquals(com.eumeter.eureferences.Styles.OLD["VANCOUVER"], store(dir = dir).style.id)
    }

    private fun csl(title: String, id: String) = """<?xml version="1.0" encoding="utf-8"?><style xmlns="http://purl.org/net/xbiblio/csl" class="in-text" version="1.0"><info><title>$title</title><id>http://example.org/styles/$id</id><updated>2026-01-01T00:00:00+00:00</updated></info><citation><layout prefix="{" suffix="}"><names variable="author"><name form="short"/></names></layout></citation></style>"""

    @Test fun `a style added from a file is used, taken away and put back`() {
        val s = store(); s.fromText(bib); picks = listOf(File(tmp.root, "braces.csl").apply { writeText(csl("Braces", "braces")) })
        s.addStyle(); assertNull(s.problem); assertEquals("Braces", s.style.label); s.copyCitation(listOf(s.rows.first { it.work.year == 2018 }.work)); assertEquals("{Tanaka}", copied)
        s.copyList(listOf(s.rows[0].work)); assertTrue(s.chips.notes.last().text.contains("has no list"))
        val a = s.styleList.first { it.title == "Braces" }; s.removeStyle(a); assertEquals("apa", s.style.id); assertTrue(s.styleList.none { it.title == "Braces" })
        s.chips.take(s.chips.notes.last { it.action != null }.id); assertTrue(s.styleList.any { it.title == "Braces" })
        picks = listOf(File(tmp.root, "bad.csl").apply { writeText("<style>\n<oops") }); s.addStyle(); assertNotNull(s.problem); assertNull(s.busy)
    }

    @Test fun `the styles of a Zotero folder come over, and the folder is only read`() {
        val z = File(tmp.root, "z/styles").apply { mkdirs() }; File(z, "one.csl").writeText(csl("One", "one")); File(z, "two.csl").writeText(csl("Two", "two")); File(z, "broken.csl").writeText("<x")
        val was = z.walk().filter { it.isFile }.associate { it.name to it.readText() }; val s = store(); s.stylesFromZotero(z)
        assertTrue(s.styleList.map { it.title }.containsAll(listOf("One", "Two"))); assertTrue(s.problem, s.problem!!.contains("broken")); assertEquals(was, z.walk().filter { it.isFile }.associate { it.name to it.readText() })
        s.stylesFromZotero(File(tmp.root, "none")); assertTrue(s.problem!!.contains("not found"))
    }

    @Test fun `a style of one's own, with the mouse`() = Screen(store(), 1280, 800).use {
        s.fromText(bib); s.brought = null; s.chips.notes.toList().forEach { n -> s.chips.dismiss(n.id) }
        pump(); press("Why do archives forget?"); press("With a page or other words…"); shot("s30-cite"); assertTrue(has("Which, such as 14 or 14-16")); backs.back(); pump()
        press(s.style.label); shot("s31-styles"); assertTrue(has("Used lately")); press("ASA Style Guide 6th/7th edition"); assertEquals("american-sociological-association", s.style.id); s.takeStyle("ieee"); pump(); shot("s32-styles-ieee")
        press("Add styles"); shot("s33-add-styles"); press("Make one of my own"); shot("s34-own-style"); assertTrue(has("A style of your own"))
        press("[1]"); shot("s35-own-pick"); press("(1)"); press("Save"); assertEquals("mine", s.styleList.first { it.id == s.style.id }.where)
        s.copyCitation(listOf(s.rows[0].work)); assertEquals("(1)", copied); shot("s36-own-saved")
    }

    @Test fun `styles on a phone's width`() { val was = side; val phone = object : Side by was { override val phone = true }
        Screen(Store(File(tmp.root, "phone-styles"), phone, now, now, never), 400, 820, 2f).use {
            s.fromText(bib); s.brought = null; s.chips.notes.toList().forEach { n -> s.chips.dismiss(n.id) }; pump(); press("All works"); press("Why do archives forget?"); shot("s40-phone-work")
            press("With a page or other words…"); shot("s41-phone-cite"); backs.back(); pump(); press(s.style.label); shot("s42-phone-styles"); press("Add styles"); assertFalse(has("From my Zotero")); press("Make one of my own"); shot("s43-phone-own")
        } }

    @Test fun `the form keeps what it does not show`() {
        val s = store(); s.fromText("""[{"id": "a", "type": "article-journal", "title": "T", "abstract": "kept", "author": [{"literal": "Water Board"}, {"family": "Abe", "given": "Bo"}], "issued": {"date-parts": [[2020, 3, 4]]}}]""")
        val F = com.eumeter.eureferences.Fields; val was = s.rows.single().item.csl
        assertEquals(was, F.keep(was, "article-journal", F.of(was).associateWith { F.show(it, was[it]) }))
        s.keepCsl(s.rows.single().id, F.keep(was, "article-journal", mapOf("title" to "U"))) {}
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
        // (works go by the system's own drag since 2026-12-23, so that the same hold carries them out of the window; that drag has no
        // screen here. What a folder does with works let go on it is this; the pointer's part is seen in the real window, tests/window_play.sh)
        press("All works"); s.file(setOf(s.rows.first { it.work.year == 2014 }.id), s.arrangement.folders.first { it.name == "To read" }.id); pump(); shot("23-dragging")
        assertTrue("dropped on a folder", s.rows.first { it.work.year == 2014 }.about.folders.size == 2)
        val ch = at("Chapter 2: archives"); val top = at("To read"); drag(ch.x, ch.y, top.x, top.y); assertEquals("a folder into another", "To read", s.arrangement.path(s.arrangement.folders.first { it.name.startsWith("Chapter 2") }.id)[0])
        s.chips.take(s.chips.notes.last { it.action != null }.id); pump(); assertEquals("Thesis", s.arrangement.path(s.arrangement.folders.first { it.name.startsWith("Chapter 2") }.id)[0])
        press("Duplicates"); shot("24-doubles"); assertEquals(1, s.doubles.size); press("Keep this one"); assertEquals(n - 1, s.rows.size)
        press("Bin"); shot("25-bin"); press("Put back"); assertEquals(n, s.rows.size)
        press("Since 2020"); shot("26-search"); press("All works"); press("New folder"); shot("27-new-folder"); press("Cancel")
        press("New saved search"); shot("28-new-search"); press("Cancel"); press("All ${s.uses.size} tags"); shot("29-tags"); assertTrue(backs.back()); pump()
    }

    @Test fun `the tags at the side are those of what is shown, narrowed by each one chosen, and two become one`() = Screen(store(), 1280, 800).use {
        arranged(s); pump(); val c2 = s.arrangement.folders.first { it.name.startsWith("Chapter 2") }.id
        assertEquals(mapOf("sediment" to 2, "memory" to 2, "to discuss with Ana" to 1), s.tagsIn(Place.All))
        assertEquals("only the tags of that folder", mapOf("memory" to 2, "to discuss with Ana" to 1), s.tagsIn(Place.In(c2)))
        press("Chapter 2: archives"); assertFalse(has("sediment")); press("memory"); assertEquals(setOf("memory"), s.tags); assertEquals(2, s.shown("", SortBy.ADDED, false, s.place).size)
        press("to discuss with Ana"); assertEquals("both must hold", 1, s.shown("", SortBy.ADDED, false, s.place).size); shot("40-tags-chosen")
        press("Clear"); press("All works"); assertTrue(has("sediment"))
        press("All ${s.uses.size} tags"); press("What can be done with this tag", 0); press("Merge into another…"); shot("41-merge-tag"); press("to discuss with Ana", 1)
        assertEquals(setOf("sediment", "to discuss with Ana"), s.uses.keys); assertEquals(2, s.uses["to discuss with Ana"]); assertEquals("the colour went with it", "#8E6BB0", s.arrangement.colours["to discuss with Ana"])
        s.chips.take(s.chips.notes.last { it.action != null }.id); pump(); assertEquals(2, s.uses["memory"])
    }

    @Test fun `the same on a phone's width`() {
        val phone = object : Side by side { override val phone = true }
        Screen(Store(File(tmp.root, "phone"), phone, now, now, never), 400, 820, 2f).use {
            shot("30-phone-empty"); arranged(s); shot("31-phone-folders"); press("Chapter 1: the river"); shot("32-phone-list"); press("Mud: A short history"); shot("33-phone-work")
            press("Edit"); shot("34-phone-edit"); assertTrue(backs.back()); pump(); assertTrue(backs.back()); pump(); assertTrue(backs.back()); pump()
            // (a folder inside another: Back is first the folder it is in)
            if (!has("Duplicates")) { assertTrue(backs.back()); pump() }; assertTrue("back on the folders", has("Duplicates")); assertFalse(backs.back())
            press("Add a work"); shot("35-phone-add"); assertTrue(backs.back()); pump(); press("Bring in a library or a reference"); shot("36-phone-bring")
        }
    }
}
