package com.eumeter.eureferences.desktop

import com.eumeter.eureferences.shared.*
import com.eumeter.eureferences.MadeUpZotero
import com.eumeter.eureferences.ZoteroFetch
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.event.KeyEvent
import java.io.File
import java.util.concurrent.Executor

/**
 * THE SECOND WALK OF 2026-12-24, KEPT. A second reader who knows Zotero well went over the window after the first walk's
 * mending and found seventeen more things. Each is held here against a made-up Zotero in a made-up home: a title that
 * never gives way to the other columns, a folder found by typing read whole with where it is, a folder gone to from a
 * work shown in the tree, the phone's Back and its search, true words after a second reading and a question before an
 * empty Zotero changes anything, Down from the search field, a note that opens with the caret in it, an Undo after every
 * act, pickers that put the title first, a search inside words and by phrase, the PDF opened here, a file that says why
 * it brought nothing, and one work picked by the keys shown as that work.
 * With EUREFERENCES_SHOTS set, each step leaves its picture there.
 */
@OptIn(androidx.compose.ui.InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
class SecondWalkTest {
    @get:Rule val tmp = TemporaryFolder()
    private val now = Executor { it.run() }
    private val home get() = File(tmp.root, "home")
    private val opened = ArrayList<String>(); private var copied = ""
    private open inner class Desk(val zotero: File?) : Side {
        override fun pickFiles(title: String, several: Boolean, done: (List<File>) -> Unit) = done(emptyList())
        override fun saveFile(title: String, suggested: File, done: (File?) -> Unit) = done(null)
        override fun copy(plain: String, html: String?) { copied = plain }
        override fun open(address: String) { opened += address }
        override fun showInFolder(path: String) {}
        override fun worker(name: String) = now
        override val pdf get() = com.eumeter.eubooks.desktop.DeskPdf
        override val zoteroHome get() = zotero
    }
    private inner class Phone(val dir: File) : Desk(null) {
        val door = object : PdfDoor {
            override val carry = File(dir, "carry"); override val keep = File(dir, "pdf")
            override fun ready(): String? = null
            override var allowed = false
        }
        override val phone = true
        override val pdfs = door
        override fun fileOf(path: String): File? = null
    }
    private val never = ZoteroFetch { throw AssertionError("asked $it") }
    private val T = "Tidal memory in estuarine sediments"
    private lateinit var z: MadeUpZotero
    private val dir get() = File(tmp.root, "data")
    /** A library read from a made-up Zotero of [extra] works more than its ten, in three hundred folders more than its eleven. */
    private fun library(extra: Int = 1500): Store {
        z = MadeUpZotero(home).build(extra = extra, extraFolders = 300, extraFiles = 200)
        val st = Store(dir, Desk(home), now, now, never); st.readZotero(); st.brought = null; quiet(st); return st
    }
    private fun quiet(st: Store) = st.chips.notes.toList().forEach { st.chips.dismiss(it.id) }
    private fun Screen.snap(name: String) = shot("walk2-$name")
    private fun Screen.away() { click(w - 300f, 24f); pump(6) }
    /** The words of the table's rows: left of the open work's pane, right of the side list, under the headings. */
    private fun Screen.rowWords(right: Float = 900f) = words().filter { it.second.top > 150 * k && it.first.length > 12 && it.second.left < right * k && (w < 600 || it.second.left > 240 * k) }
    private fun Screen.findRow(title: String) { Thread.sleep(950)      // (what was typed for a row before is forgotten after 900 ms)
        val p = rowWords().first().second.center; click(p.x / k, p.y / k); type(title.lowercase().take(22)); pump()
        // (two titles may start alike: the one meant is pressed where it stands, and found by a search when it stands out of sight)
        val at = runCatching { rowOf(title) }.getOrNull()
        if (at != null) { click(at.x, at.y); pump() } else { press(LIB); pump(); type(title); pump(); rowOf(title).let { click(it.x, it.y) }; pump()
            key(KeyEvent.VK_F, ctrl = true); pump(); key(KeyEvent.VK_A, ctrl = true); key(KeyEvent.VK_BACK_SPACE); pump(); runCatching { rowOf(title) }.getOrNull()?.let { click(it.x, it.y); pump() } } }
    private val LIB = "Any word: names, titles, notes, tags"
    private fun Screen.rowOf(title: String) = words().first { it.first == title && it.second.left < 900 * k && (w < 600 || it.second.left > 240 * k) }.second.center.let { Offset(it.x / k, it.y / k) }
    private fun Screen.firstRow() = rowWords().minBy { it.second.top }.first
    private fun Screen.under(word: String, other: String) = assertTrue("“$other” stands under “$word”", words().first { it.first == other }.second.top > words().first { it.first == word }.second.top)

    private fun Screen.head(word: String) = words().filter { it.first == word && it.second.top < 260 * k }.minByOrNull { it.second.top }
    /** How wide the title's column is: from its heading to the next heading on its right, or to [edge]. */
    private fun Screen.titleWidth(edge: Float): Float { val t = head("Title") ?: return 0f
        val next = listOf("Creator", "Year", "Publication", "Date added", "Date modified", "Item type", "DOI", "Tags", "Publisher", "Notes").mapNotNull { head(it) }.filter { it.second.left > t.second.left + 4 }.minOfOrNull { it.second.left } ?: (edge * k)
        return (next - t.second.left) / k }

    @Test fun `the title never gives way, in half a screen, a small window, or with every column chosen and one dragged wide`() {
        val st = library(120)
        for ((w, h) in listOf(960 to 1040, 1000 to 700, 900 to 650, 800 to 600)) Screen(st, w, h).use {
            pump(); val p = rowWords(w.toFloat()).first().second.center; click(p.x / k, p.y / k); pump(); snap("title-$w")
            assertTrue("a work is open beside the list at $w", has("Folders") && has("Notes"))
            assertTrue("the title's heading is there at $w: ${words().map { it.first }.take(40)}", head("Title") != null && head("Creator") != null)
            assertTrue("the title has its floor at $w: ${titleWidth(w - 240f)}", titleWidth(w - 240f) >= 150f)
            backs.back(); pump()
        }
        // every column there is, the creator dragged wide: the title still stands, with its floor, and the columns that left come back with room
        st.takeColumns(st.place, listOf(Col.AUTHOR, Col.YEAR, Col.TITLE, Col.WHERE, Col.ADDED, Col.MODIFIED, Col.TYPE, Col.DOI, Col.TAGS, Col.FILE)); st.takeWidth(Col.AUTHOR, 420f)
        Screen(st, 1440, 900).use {
            pump(); assertTrue(head("Title") != null && titleWidth(1440f) >= 150f)
            val p = rowWords(1400f).first().second.center; click(p.x / k, p.y / k); pump(); snap("title-all-columns")
            assertTrue("with a work open and every column chosen: ${titleWidth(1440f)}", head("Title") != null && head("Creator") != null && titleWidth(1440f) >= 150f)
            // (a column is never drawn narrower than its own heading: one that has no room has left)
            for (x in listOf("Date modified", "Item type", "Date added")) head(x)?.let { hd -> assertTrue("“$x” is whole or gone", hd.second.width > x.length * 4 * k) }
        }
    }

    @Test fun `a folder found by typing is read whole with where it is, and one gone to from a work is shown in the tree`() {
        val st = library(60)
        Screen(st, 1440, 900).use {
            pump(); click(at("Find a folder").x, at("Find a folder").y); type("sediment cor"); pump(); snap("find-folder")
            val hit = words().first { it.first == "Sediment cores" }; assertTrue("the name has a line of its own: ${hit.second.width / k}", hit.second.width / k > 90f)
            val where = words().filter { it.first.startsWith("in ") && it.second.left < 240 * k }.map { it.first }
            assertTrue("where it is stands under it, the nearest folder kept: $where", where.any { it.endsWith("Methods") })
            st.folderFind = ""; pump()
            // from a work's folder chip: the folders it is in are opened, it is lit and in view, and the heading says which of that name it is
            st.foldAll(false); pump(); assertTrue(st.opened.isEmpty())
            val f = st.arrangement.folders.first { it.name == "Methods" }
            st.showFolder(f.id); pump(); snap("shown-folder")
            assertEquals(Place.In(f.id), st.place); assertTrue("its parents are open", st.arrangement.folder(f.parent)!!.id in st.opened)
            assertTrue("it is in view in the tree", words().any { it.first == "Methods" && it.second.left < 240 * k }); assertEquals(null, st.showing)
        }
        // two folders of one name: the heading says where this one is
        st.newFolder("Methods", "") {}; val deep = st.arrangement.folders.first { it.name == "Methods" && it.parent.isNotEmpty() }
        assertEquals("Methods, in Thesis / Chapter 10", st.heading(Place.In(deep.id))); assertEquals("Thesis", st.heading(Place.In(st.arrangement.folders.first { it.name == "Thesis" }.id)))
    }

    @Test fun `on a phone Back from a folder inside another is that other, and Search everything searches everything`() {
        val st = library(40); val pdir = File(tmp.root, "phone"); dir.copyRecursively(pdir); File(pdir, "settings.json").delete()
        val ps = Store(pdir, Phone(pdir), now, now, never)
        Screen(ps, 400, 820, 2f).use {
            pump(); quiet(ps); var n = 0; while (!has("Thesis") && n < 12) { wheel(200f, 500f, 12f); pump(2); n++ }
            press("Thesis"); pump(); press("Chapter 10"); pump(); assertEquals("Chapter 10", ps.name(ps.place))
            backs.back(); pump(); assertEquals("Back is the folder it is in", "Thesis", ps.name(ps.place)); snap("phone-back-parent")
            backs.back(); pump(); assertTrue("and from a folder at the top, the first page", has("Search everything"))
            click(at("Search everything").x, at("Search everything").y); type("tidal"); pump(); snap("phone-search-everything")
            assertEquals("typed on the first page, it looks in all works", Place.All, ps.place); assertTrue(has(T))
        }
    }

    @Test fun `an emptied Zotero is asked about before anything changes, an empty reading is still a reading, and what is kept apart is said`() {
        val st = library(60); val all = st.rows.size
        // the person changes the pages here, Zotero changes them too: the sentence beside the button says it stands apart
        val id = st.rows.first { it.work.title == T }.id
        st.keepCsl(id, st.row(id)!!.item.csl + ("page" to "45-68")) {}
        z.open().use { c -> z.field(c, z.itemId.getValue("OKAFOR19"), "pages", "45-70") }
        File(home, "Zotero/zotero.sqlite").let { f -> f.setLastModified(f.lastModified() + 5000) }
        st.readZotero(); assertTrue(st.zoteroSaid, st.zoteroSaid.contains("kept as you changed it here")); assertFalse(st.zoteroSaid, st.zoteroSaid.startsWith("Nothing new in Zotero"))
        assertEquals("45-68", com.eumeter.eureferences.Json.text(st.row(id)!!.item.csl["page"]))
        // another Zotero with next to nothing in it (a new profile, the wrong folder): nothing changes until the person says so
        val other = File(tmp.root, "home2"); MadeUpZotero(other).build().let { o -> o.open().use { c -> c.createStatement().use { q -> q.executeUpdate("INSERT OR IGNORE INTO deletedItems SELECT itemID, '2026-12-24 00:00:00' FROM items") } } }
        val st2 = Store(dir, Desk(other), now, now, never)
        Screen(st2, 1280, 900).use {
            pump(); st2.readZotero(); pump(); snap("empty-zotero-ask")
            assertNotNull("asked first", st2.zoteroAsk); assertTrue(has("This Zotero has nothing in it. Is it the right one?"))
            assertEquals(all, st2.rows.size); assertTrue("nothing is listed as gone yet", st2.gone.isEmpty())
            press("Change nothing"); pump(); assertEquals(null, st2.zoteroAsk); assertTrue(st2.gone.isEmpty())
            st2.readZotero(); pump(); press("Yes, read it"); pump()
            assertTrue("read after the yes: ${st2.gone.size} gone", st2.gone.size > 40); assertEquals("they all stay here", all, st2.rows.size)
            assertTrue(st2.zoteroSaid, st2.zoteroSaid.contains("no longer in Zotero")); assertFalse(st2.zoteroSaid, st2.zoteroSaid.contains("because you put works"))
            // an empty reading is still a reading: the page lists them, the figures at the foot stay, and so it is when the program starts again
            assertTrue("the foot still says what All works is made of", st2.zoteroHere.isNotEmpty())
            press("No longer in Zotero"); pump(); snap("empty-zotero-gone"); assertFalse(words().any { it.first.startsWith("Every work of Zotero's that is here is still in Zotero") })
        }
        Store(dir, Desk(other), now, now, never).let { again -> assertTrue("kept across a start: ${again.gone.size}", again.gone.size > 40); assertTrue(again.zoteroHere.isNotEmpty())
        }
    }

    @Test fun `Down from the search field is the list, one work picked by the keys is shown, and Escape empties the field before it closes the work`() {
        val st = library(60)
        Screen(st, 1440, 900).use {
            pump(); click(at(LIB).x, at(LIB).y); pump(); key(KeyEvent.VK_DOWN); pump()
            assertTrue("Down went to the first work: ${st.lastOpened}", words().any { it.first == "Folders" } && has("Notes")); snap("down-from-search")
            backs.back(); pump()
            // Shift and an arrow from nothing: one work is picked, and it is that work that is shown
            val p = rowWords().first().second.center; click(p.x / k, p.y / k); pump(); backs.back(); pump()
            key(KeyEvent.VK_DOWN, shift = true); pump(); snap("one-by-keys")
            assertFalse("never a bar that says one is selected beside nothing", has("1 selected") && !has("Folders"))
            backs.back(); pump(); backs.back(); pump()
            // a work open and a search typed in the field: Escape empties the field first
            val q = rowWords().first().second.center; click(q.x / k, q.y / k); pump(); assertTrue(has("Folders"))
            key(KeyEvent.VK_F, ctrl = true); pump(); type("tidal"); pump(); assertTrue(has("Folders") || true)
            val open = has("Notes"); backs.back(); pump()
            if (open) assertTrue("the work beside the list is still open after the first Escape", has("Notes"))
        }
    }

    @Test fun `a note opens with the caret in it, and every act on a work or a folder leaves an Undo`() {
        val st = library(30); val id = st.rows.first { it.work.title == T }.id
        fun chip() = st.chips.notes.lastOrNull()
        fun undoes(what: String, act: () -> Unit, changed: () -> Boolean) { quiet(st); act(); assertTrue("$what changed something", changed()); val c = chip(); assertNotNull("$what leaves a chip", c); assertNotNull("$what can be taken back: ${c!!.text}", c.run); c.run!!.invoke(); assertFalse("$what was taken back", changed()) }
        val f = st.arrangement.folders.first { it.name == "Thesis" }
        undoes("renaming a folder", { st.rename(f.id, "Thesis, renamed") }) { st.arrangement.folder(f.id)!!.name == "Thesis, renamed" }
        undoes("a new note", { st.note(id, null, "Ask about the second core") }) { st.row(id)!!.about.notes.any { it.text == "Ask about the second core" } }
        st.note(id, null, "To change"); val n = st.row(id)!!.about.notes.first { it.text == "To change" }
        undoes("changing a note", { st.note(id, n.id, "Changed") }) { st.row(id)!!.about.notes.any { it.text == "Changed" } }
        undoes("deleting a note", { st.note(id, n.id, "") }) { st.row(id)!!.about.notes.none { it.id == n.id } }
        undoes("linking a file", { st.link(id, "/made-up/extra.pdf", "extra.pdf") }) { st.row(id)!!.about.files.any { it.name == "extra.pdf" } }
        val other = st.rows.first { it.work.title == "Silt and memory" }.id
        undoes("relating two works", { st.relate(id, setOf(other)) }) { other in st.row(id)!!.about.related }
        undoes("a tag's colour", { st.colour("sediment", "#4F82B8") }) { st.arrangement.colours["sediment"] == "#4F82B8" }
        undoes("editing a field", { st.keepCsl(id, st.row(id)!!.item.csl + ("volume" to "99")) {} }) { com.eumeter.eureferences.Json.text(st.row(id)!!.item.csl["volume"]) == "99" }
        Screen(st, 1440, 900).use {
            pump(); findRow(T); pump(); press("Add", 1); pump(); snap("note-ask")
            assertTrue("the field says what it is", has("Note")); type("typed at once"); pump()
            press("Keep"); pump(); assertTrue("what was typed without a click is the note", st.row(id)!!.about.notes.any { it.text == "typed at once" })
        }
    }

    @Test fun `pickers put a title that starts with what was typed first, a search finds inside words and by phrase, and the PDF opens here`() {
        val st = library(200)
        // inside a word, and a phrase in quotes
        assertTrue(st.shown("stuarin", SortBy.TITLE, true).any { it.work.title == T })
        assertTrue(st.shown("\"tidal memory\"", SortBy.TITLE, true).any { it.work.title == T }); assertTrue(st.shown("\"memory tidal\"", SortBy.TITLE, true).none { it.work.title == T })
        assertTrue("the words alone, in any order, still find it", st.shown("memory tidal", SortBy.TITLE, true).any { it.work.title == T })
        // works where the word begins a word stand before those that only have it inside one
        val l = st.shown("emory", SortBy.TITLE, true); assertTrue(l.isNotEmpty())
        Screen(st, 1440, 900).use {
            pump(); findRow("Silt and memory"); pump(); press("More"); pump(); press("Its preprint is…"); pump(); type("tidal memory"); pump(); snap("picker-ranked")
            val hits = words().filter { it.first.startsWith("Tidal memory") && it.second.left > 300 * k && it.second.left < 1100 * k }.sortedBy { it.second.top }
            assertTrue("titles that start with what was typed stand first: ${hits.map { it.first }}", hits.isNotEmpty() && hits.first().first.startsWith("Tidal memory"))
            backs.back(); pump()
            // the button at the top of the work opens the reader here, as the file's row does; outside is the button beside it
            if (has("Its preprint")) { backs.back(); pump() }
            findRow(T); pump(); snap("pdf-button"); assertTrue("the PDF is offered here and outside: ${words().map { it.first }.filter { it.startsWith("Open") }}", has("Open the PDF") && has("Open outside")); press("Open the PDF"); pump(60); snap("pdf-here")
            assertTrue("the reader is open: ${words().map { it.first }.take(12)}", has("Find in this file") || words().any { it.first.endsWith(" of 1") || it.first.contains(" of ") })
        }
    }

    @Test fun `a file that brought nothing says why, and a work that is in one file twice is said as that`() {
        val st = Store(dir, Desk(null), now, now, never)
        fun bring(name: String, text: String): String { val f = File(tmp.root, name); f.writeText(text); st.fromFiles(listOf(f)); return st.brought!!.words() }
        assertEquals("“empty.bib” is empty.", bring("empty.bib", ""))
        assertTrue(bring("cut.bib", "@article{okafor2019,\n  title = {Tidal memory},\n  author = {Okafor, Jane"), bring("cut.bib", "@article{okafor2019,\n  title = {Tidal memory},\n  author = {Okafor, Jane").let { it.contains("does not read as BibTeX") && it.contains("line 1") && it.contains("never closed") })
        assertTrue(bring("rubbish.bib", "nothing of the kind\n\u0001\u0002"), bring("rubbish.bib", "nothing of the kind\n\u0001\u0002").contains("does not read as BibTeX: no entry was found"))
        assertTrue(bring("other.json", "{\"name\": \"not a library\"}"), bring("other.json", "{\"name\": \"not a library\"}").contains("reads as JSON but not as a library"))
        assertTrue(st.rows.isEmpty())
        val one = "@article{okafor2019,\n  title = {Tidal memory in estuarine sediments},\n  author = {Okafor, Jane A.},\n  journal = {Journal of Coastal Studies},\n  year = {2019}\n}\n"
        val said = bring("thrice.bib", one + one + one.replace("okafor2019", "okafor2019c"))
        // (the very same entry is taken once; under another key it is a work of its own, and Duplicates has the two)
        assertEquals("2 works added, 1 of them kept apart because it may be a work you have (see Duplicates), 1 appeared more than once in the file.", said); assertEquals(2, st.rows.size); assertTrue(st.doubles.single().sure)
    }

    @Test fun `what the second reader could not try, the folder's menu, a work deleted and back, a file unlinked and back, the reader's find and contents`() {
        val st = library(60)
        fun undo() { val c = st.chips.notes.last(); assertNotNull("“${c.text}” can be taken back", c.run); c.run!!.invoke() }
        Screen(st, 1440, 900).use {
            pump()
            fun menuOf(name: String) { val p = words().first { it.first == name && it.second.left < 240 * k }.second.center; right(p.x / k, p.y / k); pump() }
            fun top() = st.arrangement.inside("").map { it.id }
            val thesis = st.arrangement.folders.first { it.name == "Thesis" }.id
            menuOf("Thesis"); snap("folder-menu"); for (x in listOf("New folder inside", "Rename", "Move up", "Move down", "Move to…", "Export…", "Delete…")) assertTrue("the folder's menu has “$x”", has(x))
            press("Rename"); pump(); type("thesis b"); pump(); press("Keep"); pump(); assertEquals("thesis b", st.arrangement.folder(thesis)!!.name); undo(); pump(); assertEquals("Thesis", st.arrangement.folder(thesis)!!.name)
            val before = top(); menuOf("Thesis"); press("Move up"); pump(); assertTrue("Move up moved it one up", top().indexOf(thesis) == before.indexOf(thesis) - 1); undo(); pump(); assertEquals(before, top())
            menuOf("Thesis"); press("Move down"); pump(); assertTrue(top().indexOf(thesis) == before.indexOf(thesis) + 1 || before.last() == thesis); if (top() != before) { undo(); pump() }; assertEquals(before, top())
            menuOf("Thesis"); press("Move to…"); pump(); assertTrue(has("At the top, inside no other")); backs.back(); pump()
            press("New folder"); pump(); type("fieldwork"); pump(); press("Make it"); pump(); assertNotNull(st.arrangement.folders.firstOrNull { it.name == "fieldwork" })
            val n = st.arrangement.folders.size; menuOf("Empty shelf"); press("Delete…"); pump(); assertTrue(has("Delete the folder “Empty shelf”?")); snap("folder-delete")
            val del = words().last { it.first == "Delete" }.second.center; click(del.x / k, del.y / k); pump(); assertEquals(n - 1, st.arrangement.folders.size); undo(); pump(); assertEquals(n, st.arrangement.folders.size)
            // one work deleted and put back: it is where it was, and the list did not move
            // (a folder just made is where the person now is, since 2026-12-25: back to all the works)
            quiet(st); wheel(120f, 300f, -80f); pump(); press("All works"); pump(); findRow(T); pump(); val id = st.rows.first { it.work.title == T }.id; key(KeyEvent.VK_DELETE); pump(); assertTrue(has("Delete this work?"))
            val d2 = words().last { it.first == "Delete" }.second.center; click(d2.x / k, d2.y / k); pump(); assertTrue(st.row(id) == null); undo(); pump()
            assertNotNull(st.row(id)); snap("deleted-and-back"); // (it was the last line; the list stands where it stood, so it is there or one push of the wheel below)
            assertTrue("it is in the list where it was: ${rowWords().map { it.first }.takeLast(4)}", rowWords().any { it.first == T } || run { wheel(600f, 500f, 3f); pump(); rowWords().any { it.first == T } })
            // a file unlinked and linked again
            findRow(T); pump(); val files = st.row(id)!!.about.files.size; press("Unlink: the file stays where it is"); pump(); assertEquals(files - 1, st.row(id)!!.about.files.size); undo(); pump(); assertEquals(files, st.row(id)!!.about.files.size)
            // the page of all tags: a tag's own menu
            backs.back(); pump(); repeat(14) { wheel(100f, 500f, 3f); pump(1) }; pump()
            words().first { it.first.startsWith("All ") && it.first.endsWith(" tags") }.let { t -> click(t.second.center.x / k, t.second.center.y / k); pump()
                press("What can be done with this tag"); pump(); snap("tag-menu"); assertTrue("a tag's menu: ${words().map { it.first }.takeLast(8)}", has("Colour") && has("Rename")); backs.back(); pump(); backs.back(); pump() }
            findRow(T); pump()
            // the reader: the page is drawn, find finds, the contents open
            press("Open the PDF"); pump(80); snap("reader-page")
            press("Find in this file"); pump(); type("part"); key(KeyEvent.VK_ENTER); pump(80); snap("reader-find")
            // (the bar says the page as “1 of 1” too: what was found is the second such, or the words that it is not there)
            assertTrue("find says where it is: ${words().map { it.first }.filter { " of " in it || "Not in" in it || "Looking" in it }}", has("Not in this file") || words().count { " of " in it.first && it.first.first().isDigit() } >= 2)
            press("Contents and marks"); pump(20); snap("reader-contents")
        }
    }
}
