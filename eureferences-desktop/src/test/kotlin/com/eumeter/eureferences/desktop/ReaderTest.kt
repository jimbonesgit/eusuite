package com.eumeter.eureferences.desktop

import androidx.compose.ui.graphics.toComposeImageBitmap
import com.eumeter.eureferences.ZoteroFetch
import com.eumeter.eureferences.shared.Reading
import com.eumeter.eureferences.shared.Side
import com.eumeter.eureferences.shared.Store
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitWidthDestination
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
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

/** A work's PDF read inside the window: a made-up file of three pages, drawn by the family's own PDF reading. Nothing is fetched, and the PDF is never written. */
class ReaderTest {
    @get:Rule val tmp = TemporaryFolder()
    private val now = Executor { it.run() }
    private var files = emptyList<File>()
    private var copied = ""; private var html: String? = null; private val opened = ArrayList<String>()
    private val side = object : Side {
        override fun pickFiles(title: String, several: Boolean, done: (List<File>) -> Unit) = done(emptyList())
        override fun saveFile(title: String, suggested: File, done: (File?) -> Unit) = done(null)
        override fun copy(plain: String, html: String?) { copied = plain; this@ReaderTest.html = html }
        override fun copyFiles(files: List<File>): Boolean { this@ReaderTest.files = files; return true }
        override fun open(address: String) { opened += address }
        override val pdf get() = com.eumeter.eubooks.desktop.DeskPdf
        override fun picture(bytes: ByteArray) = org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap()
        override fun worker(name: String) = now
    }
    private val never = ZoteroFetch { throw AssertionError("asked $it") }
    private val bib = "@article{okafor2019, author = {Okafor, Jane A. and Lindqvist, Bo and Marchetti, Carla}, title = {Tidal memory in estuarine sediments}, journal = {Journal of Coastal Studies}, year = {2019}, volume = {12}, number = {3}, pages = {45--47}}"

    private fun paper(f: File): File {
        PDDocument().use { d ->
            val font = PDType1Font(Standard14Fonts.FontName.HELVETICA)
            val words = listOf(listOf("Tidal memory in estuarine sediments", "Salt keeps what the river forgot."), listOf("Methods", "Twelve cores were taken from one bank."), listOf("Results", "The herons did not mind."))
            val pages = words.map { l -> PDPage(PDRectangle.A4).also { p -> d.addPage(p); PDPageContentStream(d, p).use { c -> c.beginText(); c.setFont(font, 14f); c.newLineAtOffset(72f, 760f); for (s in l) { c.showText(s); c.newLineAtOffset(0f, -24f) }; c.endText() } } }
            val o = PDDocumentOutline(); d.documentCatalog.documentOutline = o
            for ((i, t) in listOf("Opening", "Methods", "Results").withIndex()) o.addLast(PDOutlineItem().apply { title = t; destination = PDPageFitWidthDestination().apply { page = pages[i]; top = 800 } })
            d.save(f)
        }
        return f
    }
    private fun library(dir: File, s: Side = side): Pair<Store, File> {
        val f = paper(File(tmp.root, "okafor-2019.pdf")); val st = Store(dir, s, now, now, never)
        st.fromText(bib); st.brought = null; st.link(st.rows[0].id, f.path, f.name); st.chips.notes.toList().forEach { st.chips.dismiss(it.id) }
        return st to f
    }

    @Test fun `the PDF of a work is what is dragged out and copied, and a work with none has only its words`() {
        val (st, f) = library(File(tmp.root, "data")); st.fromText("@book{berg2020, author = {Berg, Anna}, title = {A second made up work}, year = {2020}}"); st.brought = null
        assertEquals(2, st.rows.size); assertEquals("one file for the two works held", listOf(f), st.pdfsOf(st.rows)); assertTrue(st.pdfsOf(st.rows.filter { it.work.title.startsWith("A second") }).isEmpty())
        Screen(st, 1280, 800).use {
            pump(); val o = at("Tidal memory in estuarine sediments"); right(o.x, o.y); press("Copy the PDF"); assertEquals(listOf(f), files)
            val b = at("A second made up work"); right(b.x, b.y); assertFalse("no such row for a work with no PDF", has("Copy the PDF"))
        }
        assertTrue(f.delete()); assertTrue("a file that is gone is not offered", st.pdfsOf(st.rows).isEmpty())
    }

    @Test fun `a work's PDF opens here, is read, searched, marked and quoted, and the marks are there next time`() {
        val dir = File(tmp.root, "data"); val (st, f) = library(dir); val before = f.readBytes()
        Screen(st, 1280, 800).use {
            pump(); press("Tidal memory in estuarine sediments"); assertTrue("the person's own program stays beside it", has("Open with my default program"))
            press("okafor-2019.pdf"); pump()
            val r = s.reading!!; assertNull(s.problem); assertEquals(3, r.count); assertNotNull("the first page is drawn", r.pictures[0]); assertEquals(listOf("Opening", "Methods", "Results"), r.outline.map { it.title })
            assertTrue(has("1 of 3")); shot("50-reader")
            // dragging over the first line selects its words
            val box = words().first { it.first == "Page 1" }.second; val k = box.width / 595.28f
            fun x(pt: Float) = box.left + pt * k
            fun y(pt: Float) = box.top + pt * k
            drag(x(74f), y(78f), x(160f), y(78f))
            val sel = r.selection!!; assertTrue(sel.text, sel.text.startsWith("Tidal memory") && "Tidal memory in estuarine sediments".startsWith(sel.text)); shot("51-reader-selected")
            press("Copy with citation"); assertEquals("“${sel.text}” (Okafor et al., 2019, p. 45)", copied); assertTrue(html!!.contains("Okafor"))
            press("Highlight"); assertNull(r.selection)
            val m = r.marks.single(); assertEquals("highlight", m.kind); assertEquals(sel.text, m.text); assertEquals("45", m.label)
            assertTrue(File(dir, "annotations.json").readText().contains(sel.text))
            // a press on the highlight opens it; what is written about it is kept
            click(x(80f), y(78f)); pump(150); assertEquals(m.id, r.editing?.id); assertTrue(has("Highlight, page 45")); shot("52-reader-mark"); press("Cancel")
            r.change(m, "the claim the paper stands on", "#4F82B8"); pump()
            // an area of the page
            r.tool = Reading.Tool.AREA; pump(); drag(x(60f), y(120f), x(300f), y(220f)); assertEquals("area", r.editing?.kind); press("Cancel"); assertEquals(2, r.marks.size)
            // the marks as a note on the work
            press("Contents and marks"); assertTrue(has("Methods")); press("Marks 2"); shot("53-reader-marks"); press("Copy them into a note")
            assertEquals("From okafor-2019.pdf\n\n“${sel.text}” (p. 45)\nthe claim the paper stands on", s.rows[0].about.notes.single().text)
            // the file's own contents lead to the page
            press("Contents"); press("Results"); pump(); assertEquals(2, r.page)
            // found, in the whole file
            r.search("HERONS"); pump(); assertEquals(1, r.hits.size); assertEquals(2, r.hits[0].page); assertTrue(r.hits[0].around.contains("herons")); assertFalse(r.searching)
            r.search("twelve cores"); pump(); assertEquals(1, r.page)
            r.zoomBy(1.25f); pump(30); assertNotNull(r.pictures[1]); shot("54-reader-larger")
            assertTrue(backs.back()); pump(); assertNull(s.reading); assertTrue("back on the work", has("okafor-2019.pdf"))
            // the person's own program, when they want it
            press("Open with my default program"); assertEquals(listOf(f.toURI().toString()), opened)
        }
        // next time: the marks, and the page it was left at
        val again = Store(dir, side, now, now, never); again.read(again.rows[0].id, again.rows[0].about.files[0])
        val r = again.reading!!; assertEquals(listOf("highlight", "area"), r.marks.map { it.kind }); assertEquals("the claim the paper stands on", r.marks[0].comment); assertEquals("#4F82B8", r.marks[0].colour); assertEquals(1, r.page)
        r.delete(r.marks[1]); assertEquals(1, r.marks.size); again.chips.take(again.chips.notes.last { it.action != null }.id); assertEquals(2, r.marks.size); again.closeReading()
        assertTrue("the PDF itself is never written", before.contentEquals(f.readBytes()))
    }

    @Test fun `a file that is gone, or is no PDF, is said plainly, and a phone's width reads the same file`() {
        val (st, f) = library(File(tmp.root, "d2"))
        val gone = st.rows[0].about.files[0].copy(path = File(tmp.root, "nowhere.pdf").path); st.read(st.rows[0].id, gone); assertNull(st.reading); assertTrue(st.readFailed?.why, st.readFailed!!.why.startsWith("It is not there any more"))
        val broken = File(tmp.root, "broken.pdf").apply { writeText("not a pdf at all") }; st.read(st.rows[0].id, gone.copy(path = broken.path)); assertNull(st.reading); assertEquals("This PDF could not be opened: it may be damaged, or made in a way eureferences doesn't know.", st.readFailed!!.why)
        val phone = object : Side by side { override val phone = true; override val pdf get() = com.eumeter.eubooks.desktop.DeskPdf }
        val (p, _) = library(File(tmp.root, "d3"), phone)
        Screen(p, 400, 820, 2f).use {
            pump(); press("All works"); press("Tidal memory in estuarine sediments"); press("okafor-2019.pdf"); pump(); val r = s.reading!!; assertNotNull(r.pictures[0]); shot("55-phone-reader")
            // a held word is taken whole
            r.selectFrom(0, 80f, 78f, word = true); assertEquals("Tidal", r.selection?.text); r.selectTo(0, 130f, 78f); assertTrue(r.selection!!.text, r.selection!!.text.startsWith("Tidal mem")); pump(); shot("56-phone-reader-selected")
            press("Highlight and write"); assertNotNull(r.editing); press("Cancel"); assertEquals(1, r.marks.size)
            // half a comment when the program ends: the file, its mark and the words are there again
            r.editing = r.marks.single(); pump(); val c = at("What you think of it"); click(c.x, c.y); type("half a thought"); pump(); assertEquals("half a thought", s.commenting!!.text)
        }
        val again = Store(File(tmp.root, "d3"), phone, now, now, never)
        Screen(again, 400, 820, 2f).use { pump(60); val r = s.reading!!; assertEquals(r.marks.single().id, r.editing?.id); press("Keep"); pump(); assertEquals("half a thought", r.marks.single().comment); assertFalse(File(tmp.root, "d3/half.json").exists())
            // written on elsewhere while it is being written here: both are shown, and neither goes unasked (the sixth walk)
            val m = r.marks.single(); r.editing = m; pump(); val f = at("What you think of it"); click(f.x, f.y); type(" of mine"); pump(); again.caught { x -> x.marks.keep(r.id, r.key, m.copy(comment = "the laptop's thought", changed = "2027-01-01T00:00:00Z")) }
            press("Keep"); pump(60); assertTrue(words().joinToString { it.first }, has("the laptop's thought")); assertEquals("the laptop's thought", again.marksNow(r.id, r.key).single().comment); shot("57-mark-both")
            press("Put both together"); pump(); press("Keep"); pump(60); val said = again.marksNow(r.id, r.key).single().comment; assertTrue(said, said.startsWith("the laptop's thought") && "of mine" in said) }
    }

    @Test fun `a search also looks inside the PDFs when told to, and reads each PDF's words only once`() {
        val dir = File(tmp.root, "data"); val (st, f) = library(dir)
        fun found(q: String) = st.shown(q, com.eumeter.eureferences.shared.SortBy.ADDED, false).map { it.work.title }
        assertEquals("the title says it", 1, found("tidal").size); assertEquals("only page three says herons", 0, found("herons").size)
        st.lookInside("herons"); assertEquals("not unless told to", 0, found("herons").size); assertFalse(File(dir, "words").exists())
        st.searchDeep(true); st.lookInside("herons"); assertEquals(listOf("Tidal memory in estuarine sediments"), found("herons")); assertEquals("", st.deepSaid)
        val hash = st.rows[0].about.files.single().hash; assertTrue(File(dir, "words/$hash.txt").readText().contains(" twelve cores were taken"))
        assertEquals("an answer is for the search it was asked for", 0, found("cores").size)
        st.lookInside("walrus"); assertEquals(0, found("walrus").size)
        // the words are kept: the PDF itself is not needed again
        val before = f.readBytes(); f.delete(); st.lookInside("cores river"); assertEquals(1, found("cores river").size); f.writeBytes(before)
        st.searchDeep(false); assertEquals(0, found("cores river").size)
    }
}
