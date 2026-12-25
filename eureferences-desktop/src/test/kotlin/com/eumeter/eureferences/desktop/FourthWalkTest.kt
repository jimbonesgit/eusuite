package com.eumeter.eureferences.desktop

import com.eumeter.eureferences.shared.*
import com.eumeter.eureferences.MadeUpZotero
import com.eumeter.eureferences.ZoteroFetch
import androidx.compose.ui.geometry.Offset
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.event.KeyEvent
import java.io.File
import java.util.concurrent.Executor

/**
 * THE FOURTH WALK OF 2026-12-25, KEPT. Sixteen more things, again mostly beside what was mended before: an Undo that
 * was one deep and deaf where nothing had the keyboard, a reader with no keys, files too large said as a fault of the
 * program's, a shopping list read as works unseen, a PDF that would not open leaving an empty page, asks that left the
 * keyboard in the list behind them. Each is held here on made-up files in a made-up home (the files' own reading is
 * held in the core's WalkFourCoreTest). With EUREFERENCES_SHOTS set, each step leaves its picture there.
 */
@OptIn(androidx.compose.ui.InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
class FourthWalkTest {
    @get:Rule val tmp = TemporaryFolder()
    private val now = Executor { it.run() }
    private val home get() = File(tmp.root, "home")
    private val opened = ArrayList<String>(); private var found: File? = null
    private open inner class Desk(val zotero: File?) : Side {
        override fun pickFiles(title: String, several: Boolean, done: (List<File>) -> Unit) = done(listOfNotNull(found))
        override fun saveFile(title: String, suggested: File, done: (File?) -> Unit) = done(null)
        override fun copy(plain: String, html: String?) {}
        override fun open(address: String) { opened += address }
        override fun openFile(path: String): Boolean { opened += path; return true }
        override fun showInFolder(path: String) {}
        override fun worker(name: String) = now
        override val pdf get() = com.eumeter.eubooks.desktop.DeskPdf
        override val zoteroHome get() = zotero
    }
    private val never = ZoteroFetch { throw AssertionError("asked $it") }
    private val dir get() = File(tmp.root, "data")
    private fun library(extra: Int = 60, folders: Int = 20): Store {
        MadeUpZotero(home).build(extra = extra, extraFolders = folders, extraFiles = 4)
        val st = Store(dir, Desk(home), now, now, never); st.readZotero(); st.brought = null; quiet(st); return st
    }
    private fun empty(): Store = Store(dir, Desk(null), now, now, never)
    private fun quiet(st: Store) = st.chips.notes.toList().forEach { st.chips.dismiss(it.id) }
    private fun said(st: Store) = st.chips.notes.joinToString(" | ") { it.text }
    private fun Screen.snap(name: String) = shot("walk4-$name")
    private fun Screen.rowWords() = words().filter { it.second.top > 150 * k && it.first.contains(", part ") && it.second.left < 900 * k && it.second.left > 240 * k }
    private fun file(name: String, text: String) = File(tmp.root, name).apply { writeText(text) }
    private fun bib(n: Int) = (0 until n).joinToString("\n") { i -> "@article{t$i, author = {Holt, A.}, title = {Paper number $i about silt}, journal = {Journal of Silt}, year = {${1990 + i % 30}}}" }
    private fun paper(f: File, pages: Int = 6, words: Boolean = true): File {
        PDDocument().use { d ->
            val font = PDType1Font(Standard14Fonts.FontName.HELVETICA)
            for (i in 0 until pages) PDPage(PDRectangle.A4).also { p -> d.addPage(p); if (words) PDPageContentStream(d, p).use { c -> c.beginText(); c.setFont(font, 14f); c.newLineAtOffset(72f, 760f); c.showText("Page ${i + 1} of the made-up paper about herons"); c.endText() } }
            d.save(f)
        }
        return f
    }
    private val one = "@article{okafor2019, author = {Okafor, Jane A.}, title = {Tidal memory in estuarine sediments}, journal = {Journal of Coastal Studies}, year = {2019}, volume = {12}, pages = {45--47}}"
    private fun withPaper(pages: Int = 6, words: Boolean = true): Pair<Store, File> {
        val f = paper(File(tmp.root, "okafor-2019.pdf"), pages, words); val st = empty()
        st.fromText(one); st.brought = null; st.link(st.rows[0].id, f.path, f.name); quiet(st); return st to f
    }

    // ── 2: nothing is guessed unseen ─────────────────────────────────────

    @Test fun `lines that do not say what they are, are shown as they were read and added only on the person's word`() {
        val st = empty()
        val list = file("shopping.txt", "Milk, 2 litres (2024). Fresh from the farm.\nEggs, a dozen (2023). Free range, from the market.\n")
        Screen(st, 1200, 800).use {
            st.handed(listOf(list)); pump(); snap("guess")
            assertEquals("nothing was added", 0, st.rows.size); assertNotNull("what was guessed waits", st.guess)
            assertTrue("it is said to be a guess: ${words().map { it.first }}", words().any { it.first.contains("by guess") }); assertTrue(has("Add nothing"))
            press("Add nothing"); pump(); assertNull(st.guess); assertEquals(0, st.rows.size)
            // and with the person's word they come in, with their way back
            st.handed(listOf(list)); pump(); val n = st.guess!!.lines.size; press(if (n == 1) "Add this 1 work" else "Add these $n works"); pump()
            assertEquals(n, st.rows.size); key(KeyEvent.VK_Z, ctrl = true); pump(); assertEquals("Ctrl+Z takes them back", 0, st.rows.size)
        }
        // a file that says what it is comes straight in: an EndNote export
        val st2 = Store(File(tmp.root, "data2"), Desk(null), now, now, never)
        st2.handed(listOf(file("lib.enw", "%0 Journal Article\n%A Okafor, Jane\n%T Tidal memory in estuarine sediments\n%J Journal of Coastal Studies\n%D 2019\n%V 12\n%P 45-67\n\n")))
        assertNull(st2.guess); assertEquals("Tidal memory in estuarine sediments", st2.rows.single().work.title)
    }

    // ── 3, 14: Undo, act by act, wherever the keyboard is ────────────────

    @Test fun `Ctrl+Z takes back act by act and says what, a tag on one work and a folder made with works too, and it is heard where nothing has the keyboard`() {
        val st = library(); val n = st.rows.size
        Screen(st, 1440, 900).use {
            pump(); val five = st.rows.take(5).map { it.id }.toSet(); val last = st.rows.last().id
            st.tag(five, "to read"); pump(); st.remove(setOf(last)); pump(); assertEquals(n - 1, st.rows.size)
            // nothing was pressed: no row, no field. The keys are the window's.
            key(KeyEvent.VK_Z, ctrl = true); pump(); assertEquals("the delete came back", n, st.rows.size)
            assertTrue("it says what it took back: ${said(st)}", st.chips.notes.last().text.startsWith("Taken back: Moved to the bin"))
            key(KeyEvent.VK_Z, ctrl = true); pump(); assertTrue("then the tags, the act before: ${said(st)}", five.none { id -> st.arrangement.of(id).tagged("to read") })
            assertTrue(said(st), st.chips.notes.last().text.startsWith("Taken back: 5 works tagged"))
            // a tag on one work has no chip, and still its way back
            quiet(st); st.tag(setOf(last), "alone"); pump(); assertTrue(st.arrangement.of(last).tagged("alone")); assertTrue("no chip for it: ${said(st)}", st.chips.notes.isEmpty())
            key(KeyEvent.VK_Z, ctrl = true); pump(); assertFalse(st.arrangement.of(last).tagged("alone")); assertEquals("Taken back: The tag “alone”", st.chips.notes.last().text)
            // "New folder with them": one way back for the folder and the filing
            quiet(st); val folders = st.arrangement.folders.size; st.newFolder("Made with works", "", works = five); pump()
            val f = st.arrangement.folders.single { it.name == "Made with works" }; assertTrue(five.all { f.id in st.arrangement.of(it).folders })
            assertEquals("Undo", st.chips.notes.last().action); key(KeyEvent.VK_Z, ctrl = true); pump()
            assertEquals(folders, st.arrangement.folders.size); assertTrue(five.none { f.id in st.arrangement.of(it).folders })
            // on another page, where nothing has the keyboard: Bring in
            quiet(st); st.remove(setOf(last)); pump(); press("Bring in from Zotero or a file"); pump(); assertTrue(has("Bring in"))
            key(KeyEvent.VK_F6); pump(6); assertEquals("F6 puts the keyboard on the chip's Undo", "Undo", focused()?.first)
            key(KeyEvent.VK_ENTER); pump(); assertEquals(n, st.rows.size)
            st.remove(setOf(last)); pump(); quiet(st); key(KeyEvent.VK_Z, ctrl = true); pump(); assertEquals("and Ctrl+Z there", n, st.rows.size)
        }
        // nothing left: said, and nothing changes
        val st2 = Store(File(tmp.root, "data2"), Desk(null), now, now, never); st2.undoLast(); assertEquals("There is nothing to take back.", st2.chips.notes.last().text)
    }

    @Test fun `a file handed to the window that is no library becomes a work with its Undo, and what was not taken is said`() {
        val st = empty(); val pdf = paper(File(tmp.root, "scanned.pdf"), 2)
        st.handed(listOf(pdf))
        assertEquals("a work was made of it", 1, st.rows.size); assertEquals(pdf.path, st.rows[0].about.files.single().path); assertNull("no word about text files: ${st.problem}", st.problem)
        assertEquals("Undo", st.chips.notes.last().action); st.undoLast(); assertEquals(0, st.rows.size); assertTrue("the file stays", pdf.isFile)
        // dropped on the list: the same, with the same way back
        st.dropNew(listOf(pdf), null); assertEquals(1, st.rows.size); st.undoLast(); assertEquals(0, st.rows.size)
        // several documents and a folder: said, not passed over
        quiet(st); val folder = File(tmp.root, "a folder").apply { mkdirs() }
        st.handed(listOf(file("one.docx", "x"), file("two.docx", "x"), folder))
        assertTrue(said(st), said(st).contains("“two.docx” was not opened") && said(st).contains("“a folder” is a folder"))
        assertFalse("said once, in words of its own: ${st.problem}", st.problem.orEmpty().contains("this program can read: this is not"))
    }

    // ── 4: the reader's keys ─────────────────────────────────────────────

    @Test fun `the reader has its keys from the moment it opens, Escape closes the find row before the reader, and Go and Enter agree`() {
        val (st, _) = withPaper(6)
        Screen(st, 1280, 800).use {
            pump(); press("Tidal memory in estuarine sediments"); press("okafor-2019.pdf"); pump(); val r = st.reading!!; assertEquals(0, r.page)
            // nothing was pressed in the reader: the pages have the keyboard
            key(KeyEvent.VK_END); pump(); assertEquals("End is the last page", 5, r.page)
            key(KeyEvent.VK_HOME); pump(); assertEquals("Home the first", 0, r.page)
            repeat(4) { key(KeyEvent.VK_PAGE_DOWN); pump(4) }; assertTrue("Page Down goes on through the pages: ${r.page}", r.page >= 1)
            val at = r.page; repeat(4) { key(KeyEvent.VK_SPACE, shift = true); pump(4) }; assertTrue("Shift+Space goes back: ${r.page}", r.page < at)
            key(KeyEvent.VK_HOME); pump(); key(KeyEvent.VK_RIGHT); pump(); assertEquals("the arrow to the right is the next page", 1, r.page)
            // the size, with its figure
            key(KeyEvent.VK_EQUALS, ctrl = true); pump(); assertTrue("${r.zoom}", r.zoom > 1.2f); assertTrue("the figure is shown: ${words().map { it.first }}", has("125%")); snap("reader-larger")
            key(KeyEvent.VK_0, ctrl = true); pump(); assertEquals(1f, r.zoom); assertFalse(has("125%"))
            // Ctrl+F: the row that finds, with the keyboard in its field
            key(KeyEvent.VK_F, ctrl = true); pump(); assertTrue(r.findOpen); type("herons"); pump(8); Thread.sleep(FIND_PAUSE + 150); pump(60); assertEquals("found as it is typed", "herons", r.query); assertEquals(6, r.hits.size)
            // Escape: the field first, then the row, and only then the reader
            assertTrue(backs.back()); pump(); assertTrue("the field was emptied, the row stays", r.findOpen); assertNotNull(st.reading)
            assertTrue(backs.back()); pump(); assertFalse("the row is closed", r.findOpen); assertNotNull("and the reader is still open", st.reading)
            // the pages have the keyboard again
            key(KeyEvent.VK_END); pump(); assertEquals(5, r.page)
            // Ctrl+G: a number that is no page goes nowhere, by the button and by Enter alike
            key(KeyEvent.VK_G, ctrl = true); pump(); assertTrue(r.goOpen); type("601"); pump(); key(KeyEvent.VK_ENTER); pump()
            assertTrue("the ask stays", r.goOpen); assertEquals(5, r.page); assertTrue(has("This file has 6 pages."))
            repeat(3) { key(KeyEvent.VK_BACK_SPACE) }; type("2"); key(KeyEvent.VK_ENTER); pump(); assertFalse(r.goOpen); assertEquals(1, r.page)
            assertTrue(backs.back()); pump(); assertNull(st.reading)
        }
    }

    @Test fun `a highlight is taken back by Ctrl+Z, and a file of pictures says it has no words to find`() {
        val (st, _) = withPaper(2, words = false)
        Screen(st, 1280, 800).use {
            pump(); press("Tidal memory in estuarine sediments"); press("okafor-2019.pdf"); pump(); val r = st.reading!!
            r.area(0, 60f, 120f, 200f, 100f); pump(); assertEquals(1, r.marks.size); press("Cancel"); pump()
            key(KeyEvent.VK_Z, ctrl = true); pump(); assertEquals("the mark is gone again", 0, r.marks.size); assertTrue(said(st), st.chips.notes.last().text.startsWith("Taken back: The area marked"))
            key(KeyEvent.VK_F, ctrl = true); pump(); type("herons"); pump(8); Thread.sleep(FIND_PAUSE + 150); pump(60); assertTrue("${words().map { it.first }}", has("A scanned file has no words to find"))
        }
    }

    // ── 5: too large, too deep ───────────────────────────────────────────

    @Test fun `a file too large for the memory there is, is said at once with both sizes, and one nested without end is not a fault of the program's`() {
        val st = empty(); st.most = 4L * 1024 * 1024
        // (only what does not say what it is has such a size, and is held whole: a .bib is read entry by entry, however long)
        val big = File(tmp.root, "big.txt").apply { writeText((0 until 60_000).joinToString("\n") { i -> "Holt, A. (${1990 + i % 30}). Paper number $i about silt. Journal of Silt, 4(2), 1-9." }) }; assertTrue(big.length() > st.most!!)
        st.handed(listOf(big))
        assertEquals(0, st.rows.size); assertNull(st.busy)
        val p = st.problem!!; assertTrue(p, p.startsWith("“big.txt” is too large: ") && p.contains("up to 4.0 MB") && p.contains("Nothing was changed"))
        st.problem = null; st.most = 1L * 1024 * 1024; st.handed(listOf(file("large.bib", bib(12_000)))); assertNull(st.problem); assertEquals(12_000, st.rows.size); st.undoLast(); assertEquals(0, st.rows.size); st.most = null
        st.handed(listOf(file("deep.json", "[".repeat(200_000))))
        assertEquals(0, st.rows.size); val q = (st.problem ?: st.brought?.words()).orEmpty()
        assertTrue(q, q.contains("deep") && !q.contains("went wrong"))
    }

    // ── 8: a PDF that will not open ──────────────────────────────────────

    @Test fun `a PDF that cannot be opened is said on the work, with Open outside and Find the file, and found, it opens`() {
        val (st, good) = withPaper(2); val id = st.rows[0].id
        val broken = File(tmp.root, "broken.pdf").apply { writeText("not a pdf at all") }
        st.link(id, broken.path, broken.name); st.unlink(id, good.path); quiet(st)
        Screen(st, 1280, 800).use {
            pump(); press("Tidal memory in estuarine sediments"); pump(); press("Open the PDF"); pump(); snap("pdf-broken")
            assertNull(st.reading); assertTrue("the person is still on the work: ${words().map { it.first }}", has("Open the PDF") && !has("Reading"))
            assertTrue(words().any { it.first.contains("could not be opened here") && it.first.contains("damaged") })
            assertTrue(has("Open outside") && has("Find the file"))
            // found: the link follows, and it opens
            found = good; press("Find the file", 0); pump(); assertEquals(good.path, st.rows[0].about.files.single().path); assertNull(st.readFailed)
            press("Open the PDF"); pump(); assertNotNull(st.reading)
        }
    }

    // ── 10: numbers beside a writing that runs from right to left ────────

    @Test fun `a page range beside an Arabic journal's name is set apart, and a plain line has nothing added`() {
        val plain = listOf("2019", "Journal of Coastal Studies", "12(3)", "45-67").dotted()
        assertEquals("2019 · Journal of Coastal Studies · 12(3) · 45-67", plain)
        val rtl = listOf("2019", "مجلة الدراسات الساحلية", "12", "45-67").dotted()
        assertEquals("each part in its own isolate", 4, rtl.count { it == '\u2068' }); assertTrue(rtl.contains("\u206845-67\u2069"))
        assertEquals("what is read is the same", "2019 · مجلة الدراسات الساحلية · 12 · 45-67", rtl.filter { it != '\u2068' && it != '\u2069' })
    }

    // ── 11, 12: the keyboard's road, the asks, the choosers ──────────────

    @Test fun `the list has the keyboard at the start, Ctrl+F is the search from anywhere, and an ask has the keyboard while it is open`() {
        val st = library(); val n = st.rows.size
        Screen(st, 1440, 900).use {
            pump()
            // nothing was pressed: the arrow goes down the list
            key(KeyEvent.VK_DOWN); pump(); val first = st.rows.firstOrNull { r -> words().any { it.first == r.work.title && it.second.left > 900 * k } }
            assertNotNull("a work is open beside the list after one arrow: the list had the keyboard", first)
            // Tab from the list never lands on a column's heading
            key(KeyEvent.VK_TAB, shift = true); pump(4); assertFalse("${focused()?.first}", focused()?.first in setOf("Title", "Creator", "Year", "Added", "Publication"))
            // Ctrl+F from a page's button
            key(KeyEvent.VK_F, ctrl = true); pump(6); type("zzqq"); pump(8); Thread.sleep(FIND_PAUSE + 150); pump(); assertTrue("typed into the search, which finds no work called that: ${rowWords().size}", rowWords().isEmpty())
            press("Clear search"); pump(8); Thread.sleep(FIND_PAUSE + 150); pump(); assertTrue("the search emptied, the works are there again", rowWords().isNotEmpty())
            // the Delete ask: the keyboard is on its button, and Enter says yes (the bin and Undo are behind it)
            rowWords().first().second.center.let { click(it.x / k, it.y / k) }; pump(); key(KeyEvent.VK_DELETE); pump(8)
            assertTrue(has("Delete this work?")); assertEquals("the keyboard is in the ask", "Delete", focused()?.first)
            key(KeyEvent.VK_ENTER); pump(); assertEquals(n - 1, st.rows.size); assertNull("and the reader did not open behind it", st.reading)
            st.undoLast(); pump(); assertEquals(n, st.rows.size)
            // an ask that cannot be taken back the same way: the keyboard is on the button that changes nothing
            st.remove(setOf(st.rows.last().id)); pump(); quiet(st); press("Bin"); pump(); press("Empty the bin…"); pump(8)
            assertTrue(has("Empty the bin?")); assertEquals("Cancel", focused()?.first); key(KeyEvent.VK_ENTER); pump(); assertEquals("Enter emptied nothing", 1, st.bin.size)
        }
    }

    @Test fun `Enter chooses the one folder left in the chooser, and a second saved search of one name is said`() {
        val st = library(60, 30)
        Screen(st, 1440, 900).use {
            pump(); st.newFolder("Qqunique", ""); pump(); st.place = Place.All; pump(); quiet(st)
            val f = st.arrangement.folders.single { it.name == "Qqunique" }
            rowWords().first().second.center.let { click(it.x / k, it.y / k) }; pump(); val id = st.rows.first { r -> words().any { it.first == r.work.title && it.second.left > 900 * k } }.id
            press(if (st.arrangement.of(id).folders.isEmpty()) "Put in a folder" else "Change"); pump(); type("qquni"); pump(); key(KeyEvent.VK_ENTER); pump()
            assertTrue("Enter put it into the one folder left", f.id in st.arrangement.of(id).folders)
            // two quick presses on the same row are two presses (what an ask says can be selected line by line, and never
            // as one selection of the whole ask, which took the second press for a double click on a word)
            val row = words().last { it.first == "Qqunique" }.second.center / k
            click(row.x, row.y); pump(2); assertFalse("the first press took it out", f.id in st.arrangement.of(id).folders)
            click(row.x, row.y); pump(2); assertTrue("the second, at once after, put it back", f.id in st.arrangement.of(id).folders)
            backs.back(); pump(); backs.back(); pump()
            // a saved search, twice by one name
            st.newFolder("Silt lately", "", com.eumeter.eureferences.Find(words = "silt")); pump(); quiet(st)
            press("New saved search"); pump(); key(KeyEvent.VK_A, ctrl = true); type("Silt lately"); pump(); snap("search-twice")
            assertTrue("${words().map { it.first }.filter { it.contains("already") }}", words().any { it.first.contains("There is a saved search called “Silt lately”") })
        }
    }

    // ── 16: the phone's way in ───────────────────────────────────────────

    @Test fun `the phone takes a library file by the end of its name as plain text or bytes, and still asks for no permission`() {
        val m = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "eureferences/src/main/AndroidManifest.xml") }.first { it.isFile }.readText()
        assertFalse("no permission", m.contains("<uses-permission"))
        val views = m.split("<intent-filter>").filter { it.contains("android.intent.action.VIEW") }
        val byName = views.single { it.contains("text/plain") }
        for (e in listOf("bib", "ris", "rdf", "enw", "nbib")) assertTrue(e, byName.contains("android:pathSuffix=\".$e\"") && byName.contains("android:pathPattern=\".*\\\\.$e\""))
        assertTrue(byName.contains("application/octet-stream") && byName.contains("android:scheme=\"content\"")); assertFalse("never every text file: a name is asked for", views.any { it.contains("text/plain") && !it.contains("pathSuffix") })
    }
}
