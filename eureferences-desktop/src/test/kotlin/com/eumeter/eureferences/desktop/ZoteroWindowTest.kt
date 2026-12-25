package com.eumeter.eureferences.desktop

import com.eumeter.eureferences.shared.*

import com.eumeter.eureferences.MadeUpZotero
import com.eumeter.eureferences.ZoteroFetch
import androidx.compose.ui.input.pointer.PointerEventType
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
 * Zotero's own folder and the window: a made-up Zotero in a made-up home (never anybody's own), read by the store as the
 * program reads it, and the table of works pressed, double clicked and gone through by the keys. Nothing is fetched,
 * nothing in the made-up Zotero folder is written, and every "open" is caught, not done.
 */
class ZoteroWindowTest {
    @get:Rule val tmp = TemporaryFolder()
    private val now = Executor { it.run() }
    private val opened = ArrayList<String>(); private val shownIn = ArrayList<String>(); private var copied = ""; private var picks = emptyList<File>()
    private val home get() = File(tmp.root, "home")
    private val uri = "http://zotero.org/users/1234567/items/"
    private fun side(zotero: File? = home) = object : Side {
        override fun pickFiles(title: String, several: Boolean, done: (List<File>) -> Unit) = done(picks)
        override fun saveFile(title: String, suggested: File, done: (File?) -> Unit) = done(null)
        override fun copy(plain: String, html: String?) { copied = plain }
        override fun open(address: String) { opened += address }
        override fun showInFolder(path: String) { shownIn += path }
        override fun worker(name: String) = now
        override val pdf get() = com.eumeter.eubooks.desktop.DeskPdf
        override val zoteroHome = zotero
    }
    private val never = ZoteroFetch { throw AssertionError("asked $it") }
    private fun store(dir: File = File(tmp.root, "data"), s: Side = side()) = Store(dir, s, now, now, never)
    private fun folderState() = File(home, "Zotero").walkTopDown().filter { it.isFile }.map { "${it.relativeTo(home)} ${it.length()} ${it.lastModified()}" }.sorted().toList()

    /** The library as the window of 2026-12-16 left it: three works under Zotero's addresses, no folders, no files. */
    private fun oldLibrary(dir: File) {
        dir.mkdirs()
        File(dir, "library.json").writeText("""[
          {"id": "${uri}OKAFOR19", "type": "article-journal", "title": "Tidal memory in estuarine sediments", "container-title": "Journal of Coastal Studies", "volume": "12", "issue": "3", "page": "45-67", "DOI": "10.5555/jcs.2019.0345",
           "author": [{"family": "Okafor", "given": "Jane A."}, {"family": "Lindqvist", "given": "Bo"}, {"family": "Marchetti", "given": "Carla"}], "issued": {"date-parts": [[2019, 3, 4]]}, "custom": {"eureferences": {"added": "2026-12-16T18:00:00Z"}}},
          {"id": "${uri}TANAKA18", "type": "book", "title": "The slow archive: Notes on keeping", "publisher": "Harbour Lane Press", "author": [{"family": "Tanaka", "given": "Hiro"}], "issued": {"date-parts": [[2018]]}, "custom": {"eureferences": {"added": "2026-12-16T18:00:00Z"}}},
          {"id": "${uri}BRANDT21", "type": "chapter", "title": "Ledgers of the shore", "container-title": "Keeping accounts of water", "author": [{"family": "Brandt", "given": "Mila"}], "issued": {"date-parts": [[2021]]}, "custom": {"eureferences": {"added": "2026-12-16T18:00:00Z"}}}
        ]""")
    }

    @Test fun `a library an older build brought in is put right by opening the program, and reading again adds nothing`() {
        MadeUpZotero(home).build(); val before = folderState(); val dir = File(tmp.root, "data"); oldLibrary(dir)
        val s = store(dir)
        // nobody pressed anything: the library held Zotero's works, so Zotero's folder was read as the program opened
        assertNull(s.zoteroProblem, s.zoteroProblem); assertEquals(10, s.rows.size); assertEquals(11, s.arrangement.folders.size); assertTrue(s.zoteroReadAt.isNotEmpty())
        assertTrue(s.chips.notes.map { it.text }.toString(), s.chips.notes.any { it.text.startsWith("Zotero was read again: 7 works added, 11 folders added") })
        val o = s.row(uri + "OKAFOR19")!!
        assertEquals(setOf("Thesis / Chapter 2", "Thesis / Chapter 10 / Methods / Sediment cores"), o.about.folders.map { s.arrangement.path(it).joinToString(" / ") }.toSet())
        assertEquals(2, o.about.files.size); assertTrue(o.about.files[0].path.endsWith("Zotero/storage/ATTPDF01/Okafor et al. - 2019 - Tidal memory.pdf")); assertTrue(File(o.about.files[0].path).isFile)
        assertEquals("nothing in Zotero's folder was written, and nothing left beside it", before, folderState()); assertFalse(File(dir, "zotero-read").exists() && File(dir, "zotero-read").list()!!.isNotEmpty())
        // the file that Zotero's sync has not brought to this computer is known as that
        val miss = s.row(uri + "BRANDT21")!!.about.files.first { it.pdf }
        assertTrue(miss.path in s.away); assertEquals("This file has not been downloaded from Zotero's sync onto this computer. In Zotero, open the work's file once (or Sync), then read Zotero again here.", s.whyAway(miss))
        // opened again with nothing new in Zotero: its database is not read at all; pressed, it is, and nothing comes twice
        val again = store(dir); assertEquals(10, again.rows.size); assertTrue(again.chips.notes.none { it.text.startsWith("Zotero was read") })
        again.readZotero(); assertEquals(10, again.rows.size); assertEquals(11, again.arrangement.folders.size); assertEquals("Nothing new in Zotero since the last reading.", again.zoteroSaid); assertNull(again.brought?.change)
        // switched off, nothing is read at the start even when Zotero changed
        again.zoteroAuto(false); File(home, "Zotero/zotero.sqlite").let { f -> f.setLastModified(f.lastModified() + 5000) }
        val off = store(dir); assertTrue(off.chips.notes.none { it.text.startsWith("Zotero was read") }); assertNotNull(off.zoteroPlace)
    }

    @Test fun `a new library reads nothing by itself, shows Zotero's folder first, and brings it in on the press`() {
        MadeUpZotero(home).build()
        val st = Store(File(tmp.root, "fresh"), side(), now, now, never)
        assertEquals(0, st.rows.size); assertEquals(File(home, "Zotero").canonicalPath, st.zoteroPlace!!.dir.path); assertEquals("", st.zoteroReadAt)
        Screen(st, 1280, 800).use {
            // the first page already says where Zotero's library is, before anything is read
            pump(); shot("z1-first")
            assertTrue(has("Your Zotero library is on this computer")); assertTrue(words().map { it.first }.toString(), words().any { it.first.startsWith("In " + File(home, "Zotero").canonicalPath) }); assertEquals(0, st.rows.size)
            press("Read my Zotero library"); pump(); shot("z2-brought"); assertTrue(has("Choose another folder…"))
            assertEquals(10, st.rows.size); assertTrue(has("10 works added, 11 folders added, 1 note of its own brought in.") || words().any { it.first.startsWith("10 works added, 11 folders added") })
            assertTrue("what was left where it is, is said", words().any { it.first.contains("in Zotero's trash") })
            press("See the library"); pump(); shot("z3-library")
            // the collections: the top ones as Zotero shows them at first, and every one once they are opened
            for (f in listOf("Thesis", "archive", "Empty shelf", "Zebra crossings")) assertTrue(f, has(f)); assertFalse("the tree starts closed below its top", has("Chapter 10") || has("Sediment cores"))
            st.foldAll(true); pump()
            for (f in listOf("Thesis", "Chapter 2", "Chapter 10", "Methods", "Sediment cores", "archive", "Empty shelf", "Zebra crossings", "Estuary reading group", "Shared readings", "Week 1")) assertTrue(f, has(f))
            assertTrue(has("Zotero read")); assertTrue(has("Read again"))
            press("Read again"); pump(); assertEquals(10, st.rows.size); assertEquals(11, st.arrangement.folders.size)
        }
    }

    @Test fun `the table - a press selects at once, a double click and Enter open the PDF in the reader here, Open outside in the person's own program, the keys move, Delete asks`() {
        MadeUpZotero(home).build(); val st = Store(File(tmp.root, "data"), side(), now, now, never); st.readZotero(); st.brought = null
        st.chips.notes.toList().forEach { n -> st.chips.dismiss(n.id) }
        Screen(st, 1280, 800).use {
            pump(); press("Title"); pump()      // sorted by title, A first
            val titles = st.shown("", SortBy.TITLE, true).map { it.work.title }
            // a press alone (no release yet) already shows the work beside the list
            val p = at("Tidal memory in estuarine sediments"); send(PointerEventType.Move, p.x, p.y); send(PointerEventType.Press, p.x, p.y, true); pump(3)
            shot("z4-pressed"); assertTrue("selected on the press: " + words().map { it.first }, has("Open the PDF")); send(PointerEventType.Release, p.x, p.y, false); pump(); shot("z4-table-work")
            assertTrue(has("Show in its folder")); assertTrue(has("Open in the browser")); assertTrue(opened.isEmpty())
            // a double click opens the stored PDF itself, straight from Zotero's storage
            for (e in listOf(PointerEventType.Press, PointerEventType.Release, PointerEventType.Press, PointerEventType.Release)) send(e, p.x, p.y, e == PointerEventType.Press); pump()
            val pdf = File(home, "Zotero/storage/ATTPDF01/Okafor et al. - 2019 - Tidal memory.pdf").canonicalFile
            // (in the reader here since 2026-12-25, Jim's word; the person's own program is "Open outside")
            assertTrue("the reader here: nothing outside", st.reading != null && opened.isEmpty()); backs.back(); pump(); assertTrue(st.reading == null)
            // Enter does the same; "Open outside" is the person's own program; "Show in its folder" names the file
            key(KeyEvent.VK_ENTER); pump(); assertTrue(st.reading != null && opened.isEmpty()); backs.back(); pump()
            press("Open outside"); pump(); assertEquals(listOf(pdf.toURI().toString()), opened.map { File(java.net.URI(it)).canonicalFile.toURI().toString() }); opened.clear()
            press("Show in its folder"); assertEquals(1, shownIn.size); assertTrue(shownIn[0].endsWith("Tidal memory.pdf"))
            // down and up go through the list as it is sorted, and the work beside it follows: also straight after a button of
            // the open work was pressed (the arrows are handed to the list from anywhere in the window)
            val i = titles.indexOf("Tidal memory in estuarine sediments")
            key(KeyEvent.VK_DOWN); pump(); assertTrue(titles[i + 1], words().count { it.first == titles[i + 1] } >= 2)
            key(KeyEvent.VK_UP); key(KeyEvent.VK_UP); pump(); assertTrue(words().count { it.first == titles[i - 1] } >= 2)
            key(KeyEvent.VK_HOME); pump(); assertTrue(words().count { it.first == titles[0] } >= 2)
            key(KeyEvent.VK_END); pump(); assertTrue(words().count { it.first == titles.last() } >= 2)
            // typing goes to the work whose title starts so
            type("led"); pump(); assertTrue(words().count { it.first == "Ledgers of the shore" } >= 2); shot("z5-away")
            // its PDF is not on this computer: said, and nothing is opened
            assertTrue(words().map { it.first }.toString(), words().any { it.first.startsWith("This file has not been downloaded from Zotero's sync onto this computer.") })
            key(KeyEvent.VK_ENTER); pump(); assertTrue(opened.isEmpty())
            // Shift with the arrows selects a run; Delete asks before anything goes
            key(KeyEvent.VK_DOWN, shift = true); key(KeyEvent.VK_DOWN, shift = true); pump(); assertTrue(has("3 selected") || words().any { it.first.startsWith("3 ") })
            key(KeyEvent.VK_DELETE); pump(); shot("z6-delete-asks"); assertEquals(10, st.rows.size); assertTrue(words().any { it.first.contains("Delete") && it.first.contains("3") })
            press("Cancel"); pump(); assertEquals(10, st.rows.size)
            // the right button on a work: its menu, the file first; choosing there opens it
            key(KeyEvent.VK_ESCAPE); pump(); key(KeyEvent.VK_HOME); pump()
            val q = at("Tidal memory in estuarine sediments"); right(q.x, q.y); shot("z6b-menu")
            assertTrue(words().map { it.first }.toString(), has("Copy the citation") && has("Folders…") && has("Show in its folder"))
            opened.clear(); press("Open the PDF", words().count { it.first == "Open the PDF" } - 1); pump(); assertTrue("the menu's PDF is read here too", st.reading != null && opened.isEmpty()); backs.back(); pump(); assertFalse(has("Copy the citation"))
            right(q.x, q.y); press("Open outside", words().count { it.first == "Open outside" } - 1); pump(); assertEquals("and Open outside in the menu is the person's own program", 1, opened.size)
            click(q.x, q.y)
            // Ctrl+A takes all that is shown
            key(KeyEvent.VK_A, ctrl = true); pump(); assertTrue(words().any { it.first.startsWith("10 ") })
        }
    }

    @Test fun `Ctrl+F goes to the search field, and what is typed there narrows the list`() {
        MadeUpZotero(home).build(); val st = Store(File(tmp.root, "data"), side(), now, now, never); st.readZotero(); st.brought = null
        Screen(st, 1280, 800).use {
            pump(); press("Counting gulls by ear"); pump(); key(KeyEvent.VK_F, ctrl = true); pump(); type("tanaka"); pump(60)
            shot("z8-searched"); assertFalse("narrowed: " + words().map { it.first }, has("Silt and memory")); assertTrue(has("The slow archive: Notes on keeping"))
            // looked for inside a folder that has none of it: the whole library is offered at once, with how many it has there
            press("Empty shelf"); pump(60); shot("z9-not-in-folder")
            assertTrue(words().map { it.first }.toString(), has("Nothing in “Empty shelf” has all of that."))
            val offer = words().first { it.first.startsWith("Look in all works: ") }.first; press(offer); pump(60)
            assertEquals(Place.All, st.place); assertTrue(has("The slow archive: Notes on keeping")); assertFalse(has("Silt and memory"))
        }
    }

    @Test fun `a file dropped on a work is linked where it stands, one dropped on the list is a new work, a library file is brought in`() {
        MadeUpZotero(home).build(); val st = Store(File(tmp.root, "data"), side(), now, now, never); st.readZotero(); st.brought = null
        val mine = File(tmp.root, "Downloads/Okafor 2019 supplement.pdf").apply { parentFile.mkdirs(); writeBytes(MadeUpZotero.pdf("Supplement")) }
        st.dropOn(uri + "OKAFOR19", listOf(mine))
        assertTrue(st.row(uri + "OKAFOR19")!!.about.files.any { it.path == mine.absolutePath }); assertTrue("it stays where it is", mine.isFile)
        // a PDF that names itself and prints a DOI: a new work by what it says, in the folder it was dropped on
        val paper = File(tmp.root, "Downloads/haddad_2024_salt.pdf").apply { writeBytes(MadeUpZotero.pdf("Salt and the ledger doi 10.5555/made.up.999")) }
        val zebra = st.arrangement.folders.first { it.name == "Zebra crossings" }.id
        st.dropNew(listOf(paper), zebra)
        val made = st.rows.first { r -> r.about.files.any { it.path == paper.absolutePath } }
        assertEquals("10.5555/made.up.999", made.work.doi); assertEquals(2024, made.work.year); assertEquals(listOf(zebra), made.about.folders); assertEquals(11, st.rows.size)
        assertEquals(made.id, st.droppedNew)
        // a .bib dropped the same way is brought in as a library file
        val bib = File(tmp.root, "Downloads/more.bib").apply { writeText("@article{d, author = {Moreau, Ines}, title = {Walking a river in eleven maps}, journal = {Cartographic Essays}, year = {2016}}") }
        st.dropNew(listOf(bib), null); assertEquals(12, st.rows.size); assertTrue(st.rows.any { it.work.title == "Walking a river in eleven maps" })
        // read again: what was arranged here stays, and Zotero's works are not there twice
        st.readZotero(); assertEquals(12, st.rows.size); assertTrue(st.row(uri + "OKAFOR19")!!.about.files.any { it.path == mine.absolutePath })
    }

    @Test fun `a database that is not as expected says so in the window, and the library is as it was`() {
        val z = MadeUpZotero(home).build(); z.open().use { c -> c.createStatement().use { it.executeUpdate("ALTER TABLE items RENAME COLUMN key TO itemKey") } }
        val st = Store(File(tmp.root, "data"), side(), now, now, never); st.readZotero()
        assertEquals(0, st.rows.size); assertTrue(st.zoteroProblem, st.zoteroProblem!!.startsWith("Zotero's database is not as eureferences expects (")); assertTrue(st.zoteroProblem!!.endsWith("Nothing was read and nothing was changed, in Zotero or here. Please pass this sentence on."))
        assertNull(st.busy); assertFalse(st.zoteroReading)
        Screen(st, 1280, 800).use { pump(); shot("z7-not-as-expected"); assertTrue(words().any { it.first.startsWith("Zotero's database is not as eureferences expects") })
            press("Another folder, a file, or a pasted list"); pump(); shot("z7b-not-as-expected"); assertTrue(words().any { it.first.startsWith("Zotero's database is not as eureferences expects") }) }
    }
}
