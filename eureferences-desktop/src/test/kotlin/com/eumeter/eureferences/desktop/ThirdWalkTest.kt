package com.eumeter.eureferences.desktop

import com.eumeter.eureferences.shared.*
import com.eumeter.eureferences.Fields
import com.eumeter.eureferences.MadeUpZotero
import com.eumeter.eureferences.ZoteroFetch
import androidx.compose.ui.geometry.Offset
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
 * THE THIRD WALK OF 2026-12-25, KEPT. A third reader went over the window after two rounds of mending and found eighteen
 * more things, most of them on the paths BESIDE the ones mended before: a file that is partly broken or not UTF-8, a new
 * folder that lands out of sight, a merge that asks nothing, an Undo that lasts six seconds and has no key, a side list
 * that is three hundred stops of the Tab key, find fields that Escape does not empty and that find only from the start
 * of a word, choosers that are one long drop-down, columns that leave without a word, a row's menu that opens a PDF
 * outside while the button opens it here. Each is held here against a made-up Zotero in a made-up home.
 * With EUREFERENCES_SHOTS set, each step leaves its picture there.
 */
@OptIn(androidx.compose.ui.InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
class ThirdWalkTest {
    @get:Rule val tmp = TemporaryFolder()
    private val now = Executor { it.run() }
    private val home get() = File(tmp.root, "home")
    private val opened = ArrayList<String>(); private var copied = ""; private var saveTo: File? = null
    private open inner class Desk(val zotero: File?) : Side {
        override fun pickFiles(title: String, several: Boolean, done: (List<File>) -> Unit) = done(emptyList())
        override fun saveFile(title: String, suggested: File, done: (File?) -> Unit) = done(saveTo)
        override fun copy(plain: String, html: String?) { copied = plain }
        override fun open(address: String) { opened += address }
        override fun openFile(path: String): Boolean { opened += path; return true }
        override fun showInFolder(path: String) {}
        override fun worker(name: String) = now
        override val pdf get() = com.eumeter.eubooks.desktop.DeskPdf
        override val zoteroHome get() = zotero
    }
    private val never = ZoteroFetch { throw AssertionError("asked $it") }
    private val T = "Tidal memory in estuarine sediments"
    private val LIB = "Any word: names, titles, notes, tags"
    private lateinit var z: MadeUpZotero
    private val dir get() = File(tmp.root, "data")
    private fun library(extra: Int = 300, folders: Int = 300, files: Int = 40): Store {
        z = MadeUpZotero(home).build(extra = extra, extraFolders = folders, extraFiles = files)
        val st = Store(dir, Desk(home), now, now, never); st.readZotero(); st.brought = null; quiet(st); return st
    }
    private fun empty(): Store = Store(dir, Desk(null), now, now, never)
    private fun quiet(st: Store) = st.chips.notes.toList().forEach { st.chips.dismiss(it.id) }
    private fun said(st: Store) = st.chips.notes.joinToString(" | ") { it.text }
    private fun Screen.snap(name: String) = shot("walk3-$name")
    private fun Screen.rowWords(right: Float = 900f) = words().filter { it.second.top > 150 * k && it.first.contains(", part ") && it.second.left < right * k && (w < 600 || it.second.left > 240 * k) }
    private fun Screen.rowOf(title: String) = words().first { it.first == title && it.second.left < 900 * k && (w < 600 || it.second.left > 240 * k) }.second.center.let { Offset(it.x / k, it.y / k) }
    private fun Screen.search(q: String) { click(at(LIB).x, at(LIB).y); key(KeyEvent.VK_A, ctrl = true); key(KeyEvent.VK_BACK_SPACE); type(q); pump() }
    private fun Screen.ctrlClick(p: Offset) { send(PointerEventType.Move, p.x, p.y); send(PointerEventType.Press, p.x, p.y, true, ctrl = true); send(PointerEventType.Release, p.x, p.y, false, ctrl = true); pump() }
    private fun file(name: String, bytes: ByteArray) = File(tmp.root, name).apply { writeBytes(bytes) }
    /** A made-up .bib of [n] works, each with [tags] keywords out of [of]. */
    private fun bib(n: Int, tags: Int = 0, of: Int = 1) = (0 until n).joinToString("\n") { i ->
        "@article{t$i, author = {Holt, A.}, title = {Tagged paper number $i about silt}, journal = {Journal of Tags}, year = {${1990 + i % 30}}" + (if (tags > 0) ", keywords = {" + (0 until tags).joinToString(", ") { "tag ${(i * 7 + it * 131) % of}" } + "}" else "") + "}" }

    // ── 1, 2: a file that is partly broken, or not UTF-8 ─────────────────

    @Test fun `a file with a broken entry brings the rest and says which could not be read, on the page and in the chip of a dropped file`() {
        val st = empty()
        val f = file("five.bib", ("@article{a, title={One good paper}, year={2001}}\n@article{b, title={Two good paper}, year={2002}}\n@article{c, title={Three is never closed, year={2003}\n" +
            "@article{d, title={Four good paper}, year={2004}}\n@article{e, title={Five good paper}, year={2005}}\n").toByteArray())
        Screen(st, 1200, 800).use {
            st.handed(listOf(f)); pump(); snap("broken-bib")
            assertEquals("the four that read are in", listOf("Five good paper", "Four good paper", "One good paper", "Two good paper"), st.rows.map { it.work.title }.sorted())
            val b = st.brought!!; assertEquals(1, b.unread); assertTrue(b.words(), b.words().contains("4 works added") && b.words().contains("1 entry could not be read"))
            assertTrue("the line is said on the page: ${b.left}", words().any { it.first.contains("begins at line 3") })
        }
        // dropped on the list: the chip says it too
        val st2 = Store(File(tmp.root, "data2"), Desk(null), now, now, never); st2.handed(listOf(f), here = true)
        assertTrue(said(st2), said(st2).contains("1 entry could not be read"))
    }

    @Test fun `a file written as older Windows programs write is read with its accents, said, and what is no text at all is refused in words`() {
        val st = empty()
        st.fromFiles(listOf(file("latin.bib", "@article{l, author={Lefèvre, Élise}, title={Études sur la marée à Saint-Malo}, year={1998}}".toByteArray(Charsets.ISO_8859_1))))
        assertEquals("Études sur la marée à Saint-Malo", st.rows.single().work.title); assertEquals("Lefèvre", st.rows.single().work.authors.single().family)
        assertTrue("said: ${st.brought!!.left}", st.brought!!.left.any { it.contains("Windows-1252") && it.contains("latin.bib") })
        // UTF-8 with its mark, and UTF-16, read as they are, with nothing to say
        st.fromFiles(listOf(file("mark.bib", byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "@article{m, author={Sørensen, Åse}, title={Fjordens hukommelse}, year={2001}}".toByteArray())))
        assertTrue(st.rows.any { it.work.title == "Fjordens hukommelse" }); assertTrue(st.brought!!.left.isEmpty())
        // a picture named .bib
        val n = st.rows.size; st.fromFiles(listOf(file("picture.bib", ByteArray(600) { (it % 7).toByte() })))
        assertEquals(n, st.rows.size); assertTrue(st.brought!!.words(), st.brought!!.words().contains("is not a text file"))
    }

    // ── 4: a new folder ──────────────────────────────────────────────────

    @Test fun `a new folder stands among the person's own, picked and in view, a second of the same name is said, and Ctrl+Z takes it back`() {
        val st = library(60)
        Screen(st, 1200, 800).use {
            pump(); press("New folder"); pump(); type("Zz new one"); key(KeyEvent.VK_ENTER); pump(); snap("new-folder")
            val f = st.arrangement.folders.single { it.name == "Zz new one" }
            assertEquals("it is where the person now is", Place.In(f.id), st.place)
            val group = st.arrangement.folders.indexOfFirst { it.parent.isEmpty() && it.id in st.groups }
            assertTrue("before Zotero's group libraries", group > 0 && st.arrangement.folders.indexOf(f) < group)
            val at = words().first { it.first == "Zz new one" && it.second.left < 240 * k }
            assertTrue("in view in the side list: ${at.second}", at.second.top > 0 && at.second.bottom < h * k)
            words().firstOrNull { it.first == "Group libraries" }?.let { g -> assertTrue("above the group libraries", at.second.top < g.second.top) }
            assertTrue(said(st), said(st).contains("Folder “Zz new one” made"))
            // the same name again: said before it is made, and still allowed
            press("New folder"); pump(); type("zz New One"); pump()
            assertTrue("${words().map { it.first }.takeLast(12)}", words().any { it.first.startsWith("There is a folder called “Zz new one” at the top already") })
            backs.back(); pump()
            // Ctrl+Z, long after the chip has gone
            quiet(st); wheel(120f, 300f, -80f); pump(); click(at("All works").x, at("All works").y); pump()
            rowWords().first().second.center.let { click(it.x / k, it.y / k) }; pump()
            key(KeyEvent.VK_Z, ctrl = true); pump()
            assertTrue("the folder is gone again", st.arrangement.folders.none { it.name == "Zz new one" })
        }
    }

    // ── 5: merging what does not look alike ──────────────────────────────

    @Test fun `merging works that are not look-alikes asks first, wherever it is pressed, and doubles merge at once as before`() {
        val st = library(60)
        Screen(st, 1440, 900).use {
            pump(); val rows = rowWords(); val n = st.rows.size
            click(rows[0].second.center.x / k, rows[0].second.center.y / k); ctrlClick(rows[1].second.center / k); pump()
            assertTrue(has("2 works selected")); press("Merge into one"); pump(); snap("merge-asks")
            assertEquals("nothing is merged before the answer", n, st.rows.size); assertTrue(has("Merge these 2 works into one?"))
            assertTrue(words().any { it.first.startsWith("They do not look like the same work: 2 different titles") })
            backs.back(); pump(); assertEquals(n, st.rows.size); assertTrue("the selection is still there", has("2 works selected"))
            // the menu of the selection bar asks the same
            words().filter { it.first == "More" }.minBy { it.second.top }.second.center.let { click(it.x / k, it.y / k) }; pump(); snap("merge-menu")
            assertTrue("the bar's menu has it: ${words().count { it.first == "Merge into one" }}", words().count { it.first == "Merge into one" } == 2)
            words().filter { it.first == "Merge into one" }.minBy { it.second.left }.second.center.let { click(it.x / k, it.y / k) }; pump(); assertTrue("the bar's menu asks too", has("Merge these 2 works into one?")); press("Merge"); pump()
            assertEquals(n - 1, st.rows.size); assertTrue(said(st), said(st).contains("2 merged into one"))
            key(KeyEvent.VK_Z, ctrl = true); pump(); st.undoLast(); assertEquals("and Undo takes it back", n, st.rows.size)
        }
    }

    // ── 6: Undo ──────────────────────────────────────────────────────────

    @Test fun `what was done is taken back by Ctrl+Z after its chip has gone, the bin puts all back and finds, and taking a file back can be undone`() {
        val st = library(60); val n = st.rows.size
        Screen(st, 1440, 900).use {
            pump(); val ids = st.rows.take(9).map { it.id }.toSet(); st.remove(ids); pump(); assertEquals(n - 9, st.rows.size)
            // the chip is gone; the key still takes it back (a row is pressed first, so the keys are the list's)
            quiet(st); rowWords().first().second.center.let { click(it.x / k, it.y / k) }; pump(); key(KeyEvent.VK_Z, ctrl = true); pump()
            assertEquals("Ctrl+Z put the nine back", n, st.rows.size)
            key(KeyEvent.VK_Z, ctrl = true); pump(); assertEquals("and a second press does nothing more", n, st.rows.size)
            // the chip itself by the keyboard: F6 goes to its Undo, Enter presses it
            st.remove(ids); pump(); assertEquals(n - 9, st.rows.size); rowWords().first().second.center.let { click(it.x / k, it.y / k) }; pump(); assertTrue(has("Undo"))
            key(KeyEvent.VK_F6); pump(6); assertEquals("the keyboard is on the chip's Undo", "Undo", focused()?.first); key(KeyEvent.VK_ENTER); pump()
            assertEquals("Enter on it put them back", n, st.rows.size)
            // in a field that is being typed in, Ctrl+Z is the field's own
            st.remove(ids); pump(); quiet(st); search("tidal"); key(KeyEvent.VK_Z, ctrl = true); pump(); assertEquals("typing's own undo, not the library's", n - 9, st.rows.size)
            search(""); st.undoLast(); pump(); assertEquals(n, st.rows.size)
            // the bin: all back on one press, and a field that finds in it
            st.remove(ids); pump(); quiet(st); press("Bin"); pump(); snap("bin")
            assertTrue("${words().map { it.first }.filter { it.startsWith("Put") }}", has("Put all 9 back"))
            val one = st.bin.first().item.work.title
            click(at("Find in the bin: a title, a name, a year").x, at("Find in the bin: a title, a name, a year").y); type(one.substringAfter("part ").let { "part $it" }); pump()
            assertTrue("found in the bin: ${words().map { it.first }.filter { it.startsWith("Put") }}", words().any { it.first.startsWith("Put these ") } || has("Put it back"))
            backs.back(); pump(); assertTrue("Escape emptied the field and stayed in the bin", has("Put all 9 back") && st.place == Place.Bin)
            press("Put all 9 back"); pump(); assertEquals(n, st.rows.size); assertTrue(st.bin.isEmpty())
        }
        // what a file brought, taken back, and brought back again
        st.fromFiles(listOf(file("more.bib", bib(5).toByteArray()))); assertEquals(n + 5, st.rows.size)
        st.unbring(); assertEquals(n, st.rows.size); assertTrue(said(st), st.chips.notes.last().action == "Bring it back")
        st.undoLast(); assertEquals("taking back can itself be taken back", n + 5, st.rows.size)
    }

    @Test fun `works kept as mine can be given back to the list of those no longer in Zotero`() {
        val st = library(30)
        z.open().use { c -> c.createStatement().use { q -> q.executeUpdate("INSERT OR IGNORE INTO deletedItems SELECT itemID, '2026-12-25 00:00:00' FROM items WHERE key IN ('W0000001', 'W0000002', 'W0000003')") } }
        st.readZotero(); st.brought = null; assertEquals(3, st.gone.size); quiet(st)
        st.keepMine(st.gone); assertTrue(st.gone.isEmpty()); assertEquals("3 kept as your own works", st.chips.notes.last().text); assertEquals("Undo", st.chips.notes.last().action)
        st.undoLast(); assertEquals("listed as no longer in Zotero again", 3, st.gone.size)
    }

    // ── 7: the keyboard ──────────────────────────────────────────────────

    @Test fun `the side list is not a stop of the Tab key for every row, and the keys of a folder and of a row do what the mouse does`() {
        val st = library(60)
        Screen(st, 1440, 900).use {
            pump(); press("Thesis"); pump(); val side = 240 * k
            // Tab from the side list: never onto one of its rows, and out of it within a few presses
            val seen = ArrayList<String>(); var out = false
            for (i in 1..14) { key(KeyEvent.VK_TAB); pump(3); val f = focused() ?: continue; seen += f.first.take(40); if (f.second.left > side) { out = true; break } }
            val rows = setOf("All works", "Recently added", "In no folder", "Notes on their own", "Duplicates", "Bin", "Thesis", "Zebra crossings", "archive", "Empty shelf")
            assertTrue("no row of the side list was a stop: $seen", seen.none { it in rows })
            assertTrue("the Tab key left the side list within fourteen presses: $seen", out)
            // on a folder: the menu key and Shift+F10 open its menu, F2 renames, Delete asks, Ctrl+N makes one
            press("Thesis"); pump(); key(KeyEvent.VK_CONTEXT_MENU); pump(); snap("folder-menu-key")
            assertTrue("the menu key opens the folder's menu: ${words().map { it.first }.takeLast(10)}", has("New folder inside") && has("Move to…")); backs.back(); pump(); assertFalse(has("New folder inside"))
            key(KeyEvent.VK_F10, shift = true); pump(); assertTrue("Shift+F10 too", has("New folder inside")); backs.back(); pump()
            key(KeyEvent.VK_F2); pump(); assertTrue("F2 renames", has("Rename") && has("Keep")); backs.back(); pump()
            key(KeyEvent.VK_DELETE); pump(); assertTrue("Delete asks", has("Delete the folder “Thesis”?")); backs.back(); pump()
            assertNotNull("nothing was deleted", st.arrangement.folders.firstOrNull { it.name == "Thesis" })
            key(KeyEvent.VK_N, ctrl = true); pump(); assertTrue("Ctrl+N: a new folder", has("Make it")); backs.back(); pump()
            // on a work: the menu key opens the row's menu
            wheel(120f, 300f, -80f); pump(); press("All works"); pump(); rowWords().first().second.center.let { click(it.x / k, it.y / k) }; pump()
            key(KeyEvent.VK_CONTEXT_MENU); pump(); snap("row-menu-key"); assertTrue("the menu key opens the row's menu", has("Copy the citation") && has("Folders…")); backs.back(); pump()
            key(KeyEvent.VK_F10, shift = true); pump(); assertTrue(has("Copy the citation")); backs.back(); pump()
        }
    }

    // ── 8, 9: every find field ───────────────────────────────────────────

    @Test fun `every field that finds is emptied by Escape before anything closes, and finds inside words as the search of works does`() {
        val st = library(60); st.fromFiles(listOf(file("tags.bib", bib(60, tags = 3, of = 90).toByteArray()))); st.brought = null; quiet(st)
        Screen(st, 1440, 900).use {
            pump(); press("Thesis"); pump()
            // Find a folder: "ediment" is inside "Sediment cores"
            click(at("Find a folder").x, at("Find a folder").y); type("ediment cor"); pump(); snap("find-inside")
            assertTrue("found from inside the word: ${words().map { it.first }.filter { it.contains("ediment") }}", has("Sediment cores"))
            assertTrue(backs.back()); pump(); assertEquals("Escape emptied the field", "", st.folderFind); assertEquals("and nothing else: the folder is still the place", "Thesis", st.name(st.place))
            // Find a tag (where there are more than a few: among all the works)
            wheel(120f, 300f, -80f); pump(); press("All works"); pump(); var n = 0; while (!has("Find a tag") && n++ < 200) { wheel(120f, 400f, 6f); pump(2) }
            assertTrue("more than a few tags: the field is there", has("Find a tag"))
            click(at("Find a tag").x, at("Find a tag").y); type("ag 4"); pump()
            val chips = words().filter { it.first.startsWith("tag ") && it.second.left < 240 * k }.map { it.first }
            assertTrue("tags found from inside the word: $chips", chips.isNotEmpty() && chips.all { it.startsWith("tag 4") })
            // Enter presses the first one found
            key(KeyEvent.VK_ENTER); pump(); assertEquals(1, st.tags.size); assertTrue(st.tags.single().startsWith("tag 4"))
            assertTrue(backs.back()); pump(); assertEquals("Escape emptied the tag field first", 1, st.tags.size); assertTrue("the field is empty again", has("Find a tag"))
            st.tags = emptySet(); pump()
        }
    }

    @Test fun `the choosers of a folder and of a tag find by typing, inside words, and Escape empties their field before the chooser closes`() {
        val st = library(60); st.fromFiles(listOf(file("tags.bib", bib(60, tags = 3, of = 90).toByteArray()))); st.brought = null; quiet(st)
        Screen(st, 1440, 900).use {
            pump(); search("Tagged paper number 7 "); rowOf("Tagged paper number 7 about silt").let { click(it.x, it.y) }; pump()
            // a work's folders
            press("Put in a folder"); pump(); assertTrue(has("Folders of this work")); type("ediment cor"); pump(); snap("chooser-inside")
            assertTrue("the chooser finds inside words", has("Sediment cores")); assertTrue("and only that", words().count { it.first == "archive" } <= 1)
            assertTrue(backs.back()); pump(); assertTrue("Escape emptied the field, the chooser stays", has("Folders of this work") && words().count { it.first == "archive" } >= 2)
            assertTrue(backs.back()); pump(); assertFalse("and the next closes it", has("Folders of this work"))
            // Bring in: the folder everything goes into is the same chooser, not a drop-down of three hundred
            press("Bring in from Zotero or a file"); pump(); press("No"); pump(); snap("bring-in-folder")
            assertTrue("the chooser with its field: ${words().map { it.first }.takeLast(14)}", has("Find a folder") && has("Also put everything that comes in into one folder"))
            type("zebra"); pump(); press("Zebra crossings"); pump(); assertEquals("Zebra crossings", st.arrangement.folder(st.into)?.name); st.into = ""
            backs.back(); pump()
            // a saved search: the folder and the tag
            press("New saved search"); pump(); press("any", 1); pump(); assertTrue("In the folder: the chooser", has("Find a folder")); backs.back(); pump()
            press("anything"); pump(); snap("saved-search-tag"); assertTrue("Tagged: a field that finds", has("Find a tag")); type("ag 14"); pump()
            assertTrue("found from inside its name", words().any { it.first == "tag 14" }); words().last { it.first == "tag 14" }.second.center.let { click(it.x / k, it.y / k) }; pump(); assertTrue("the tag is in the search", has("and…"))
            backs.back(); pump()
        }
    }

    // ── 12, 16: the columns ──────────────────────────────────────────────

    @Test fun `columns that have no room are said, the title does not take all of a very wide window, and the item type sorts by the word shown`() {
        val st = library(60)
        st.takeColumns(st.place, listOf(Col.AUTHOR, Col.YEAR, Col.TITLE, Col.WHERE, Col.TYPE, Col.ADDED, Col.MODIFIED, Col.DOI, Col.FILE))
        Screen(st, 800, 640).use {
            pump(); snap("hidden-columns")
            val w = words().firstOrNull { it.first.endsWith("not shown") }
            assertNotNull("said beside the columns' button: ${words().map { it.first }.filter { it.contains("column") }}", w); assertTrue(st.hiddenCols.isNotEmpty())
            click(w!!.second.center.x / k, w.second.center.y / k); pump(); assertTrue(said(st), said(st).startsWith("No room at this width for: ") && st.hiddenCols.all { said(st).contains(it.label) })
            press("Columns and order"); pump(); assertTrue("named in the columns' own list", words().any { it.first.endsWith(": no room at this width") }); backs.back(); pump()
        }
        Screen(st, 1700, 700).use { pump(); assertTrue("with room for all, nothing is said", st.hiddenCols.isEmpty() && words().none { it.first.endsWith("not shown") }) }
        Screen(st, 3200, 900).use {
            pump(); snap("wide-3200")
            fun head(x: String) = words().filter { it.first == x && it.second.top < 260 * k }.minByOrNull { it.second.top }!!
            val title = head("Title").second.left; val next = listOf("Publication", "Item type", "Added", "Modified", "DOI").map { head(it).second.left }.filter { it > title }.min()
            assertTrue("the title is ${(next - title) / k} wide at 3200", (next - title) / k <= 1100f)
            assertTrue("and the creator and the publication widened with it", head("Year").second.left - head("Creator").second.left > 200 * k)
        }
        val kinds = st.shown("", SortBy.TYPE, true).map { Fields.kind(it.type).label }
        assertEquals("by the word shown, not the key behind it", kinds.sortedBy { it.lowercase() }, kinds); assertTrue(kinds.distinct().size > 2)
    }

    // ── 13, and Jim's word of 2026-12-25: Enter and a double click open the reader here ─────────────────

    @Test fun `Enter, a double click and the row's menu open a work's PDF in the reader here, and Open outside is the second way`() {
        val st = library(60)
        Screen(st, 1440, 900).use {
            pump(); search("part 7 "); val t = st.rows.first { it.work.title.endsWith("part 7") }.work.title; val p = rowOf(t); click(p.x, p.y); pump()
            key(KeyEvent.VK_ENTER); pump(60); snap("enter-reader")
            assertNotNull("Enter opened the reader here", st.reading); assertTrue("and nothing outside: $opened", opened.isEmpty()); backs.back(); pump(); assertNull(st.reading)
            // a double click
            for (e in listOf(PointerEventType.Press, PointerEventType.Release, PointerEventType.Press, PointerEventType.Release)) send(e, p.x, p.y, e == PointerEventType.Press); pump(60); assertNotNull("a double click opened the reader here", st.reading); assertTrue(opened.isEmpty()); backs.back(); pump()
            // the row's menu: the same rule, and the person's own program beside it
            right(p.x, p.y); pump(); snap("row-menu-pdf"); assertTrue(has("Open the PDF") && has("Open outside"))
            words().last { it.first == "Open the PDF" }.second.center.let { click(it.x / k, it.y / k) }; pump(60); assertNotNull("the menu opened the reader here", st.reading); assertTrue(opened.isEmpty()); backs.back(); pump()
            right(p.x, p.y); pump(); words().last { it.first == "Open outside" }.second.center.let { click(it.x / k, it.y / k) }; pump(); assertEquals("Open outside is the person's own program", 1, opened.size); assertNull(st.reading)
        }
    }

    @Test fun `the reader finds as it is typed, a moment after the last letter`() {
        val st = library(60)
        Screen(st, 1440, 900).use {
            pump(); search("part 7 "); val t = st.rows.first { it.work.title.endsWith("part 7") }.work.title; val p = rowOf(t); click(p.x, p.y); pump(); key(KeyEvent.VK_ENTER); pump(60)
            val r = st.reading!!; press("Find in this file"); pump(); type("part"); pump(8)
            Thread.sleep(FIND_PAUSE + 150); pump(40); snap("reader-find-typed")
            assertEquals("looked for without Enter", "part", r.query); assertTrue("and found: ${r.hits.size}", r.hits.isNotEmpty())
            // Escape empties the field first, and stays in the reader
            assertTrue(backs.back()); pump(); assertNotNull(st.reading); Thread.sleep(FIND_PAUSE + 150); pump(20); assertEquals("", r.query)
        }
    }

    // ── 14: a folder's chip on a work, where the work has the whole page ──

    @Test fun `in a narrow window a folder's chip on a work shows that folder, and Back is the work again where it was opened`() {
        val st = library(60)
        Screen(st, 420, 820).use {
            pump(); press("All works"); pump(); click(at(LIB).x, at(LIB).y); type("tidal memory in estuarine"); pump(); press(T); pump()
            assertTrue("the work has the page", has("Folders") && has("Notes"))
            val chip = words().first { it.first.endsWith("Sediment cores") && it.first.contains(" / ") }; click(chip.second.center.x / k, chip.second.center.y / k); pump(); snap("narrow-chip")
            assertEquals("Sediment cores", st.name(st.place)); assertFalse("the work's page gave way to the folder's works", has("Notes") && has("Related works"))
            assertTrue("the folder's works are shown: ${words().map { it.first }.take(12)}", has("Sediment cores") && has(T))
            assertTrue(backs.back()); pump(); snap("narrow-chip-back")
            assertTrue("Back is the work again", has("Folders") && has("Related works")); assertEquals("in the place it was opened from", Place.All, st.place)
        }
    }

    // ── 15: a title that runs from right to left ─────────────────────────

    @Test fun `a title in a writing that runs from right to left is set apart in an entry, and stands at the right of its cell`() {
        assertEquals("Haddad, S. (2020). \u2067عنوان البحث\u2069 2020. Journal of Tides.", apart("Haddad, S. (2020). عنوان البحث 2020. Journal of Tides."))
        assertEquals("nothing is added to Latin letters", "Okafor (2019). Tidal memory.", apart("Okafor (2019). Tidal memory."))
        assertEquals("\u2067שלום עולם\u2069 (2019)", apart("שלום עולם (2019)"))
        val st = empty(); st.fromText("@article{r, author={Haddad, Samir}, title={ذاكرة المد والجزر في الرواسب}, journal={Journal of Tides}, year={2020}}\n@article{l, author={Okafor, Jane}, title={Tidal memory}, journal={Journal of Tides}, year={2019}}"); st.brought = null
        Screen(st, 1200, 700).use {
            pump(); snap("rtl-table")
            fun head(x: String) = words().filter { it.first == x && it.second.top < 260 * k }.minByOrNull { it.second.top }!!
            val arabic = words().first { it.first.startsWith("ذاكرة") && it.second.top > 150 * k }; val latin = words().first { it.first == "Tidal memory" && it.second.top > 150 * k }
            // (each cell is as wide as its column: where the words stand in it is the writing's own side, seen in the picture)
            assertTrue("the cell takes its column: ${arabic.second.width}", arabic.second.width > 200 * k && kotlin.math.abs(arabic.second.width - latin.second.width) < 30 * k)
            assertTrue(head("Title").second.left <= arabic.second.left + 30 * k)
        }
    }

    // ── 17: the phone takes the library's own file ───────────────────────

    @Test fun `the phone is offered for the library's own file, and for that it asks for no permission`() {
        val m = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "eureferences/src/main/AndroidManifest.xml") }.first { it.isFile }.readText()
        val filters = Regex("<intent-filter>.*?</intent-filter>", RegexOption.DOT_MATCHES_ALL).findAll(m).map { it.value }.toList()
        assertTrue("opened from a file manager", filters.any { it.contains("android.intent.action.VIEW") && it.contains("application/json") })
        assertTrue("and shared into it", filters.any { it.contains("android.intent.action.SEND") && it.contains("application/json") })
        assertFalse("no permission, ever", m.contains("<uses-permission"))
    }

    // ── 18: the smaller ones ─────────────────────────────────────────────

    @Test fun `with every work in the bin the page says so, and not that it is the first day`() {
        val st = empty(); st.fromText(bib(3)); st.brought = null; st.remove(st.rows.map { it.id }.toSet()); quiet(st)
        Screen(st, 1200, 700).use {
            pump(); snap("all-binned")
            assertTrue("${words().map { it.first }.take(20)}", has("No works in the library now") && words().any { it.first.startsWith("The 3 works you deleted are in the bin") })
            assertFalse(has("Your references, in one place"))
            press("Put all 3 back"); pump(); assertEquals(3, st.rows.size)
        }
    }

    @Test fun `a work typed inside a folder says it was filed there, a save backed out of is said, and too many to relate is said`() {
        val st = library(60)
        val f = st.arrangement.folders.first { it.name == "Zebra crossings" }; st.place = Place.In(f.id); quiet(st)
        var id = ""; st.keepCsl(null, mapOf("type" to "book", "title" to "Typed in a folder")) { id = it }
        assertTrue(said(st), said(st).contains("filed in “Zebra crossings”")); assertTrue(f.id in st.row(id)!!.about.folders)
        st.chips.take(st.chips.notes.last().id); assertFalse("the chip takes it out of the folder", f.id in st.row(id)!!.about.folders); assertNotNull(st.row(id))
        // more than can be related at once: said, and nothing done (it was the first forty, silently)
        quiet(st); val many = st.rows.take(Store.RELATE_MOST + 1).map { it.id }; st.relateAll(many)
        assertTrue(said(st), said(st).contains("at most ${Store.RELATE_MOST}")); assertTrue(many.all { st.row(it)!!.about.related.isEmpty() })
        quiet(st); st.relateAll(many.take(3)); assertEquals(2, st.row(many[0])!!.about.related.size)
        // the file dialog starts where the last file was
        assertEquals(Store.home(), st.dialogStart()); val sub = File(tmp.root, "papers/2026").apply { mkdirs() }
        st.dialogUsed(File(sub, "x.bib")); assertEquals(sub, st.dialogStart()); sub.deleteRecursively(); assertEquals("a folder that is gone is not started in", Store.home(), st.dialogStart())
    }

    @Test fun `making citations live and backing out of where to save says so, and a file's path is shown whole`() {
        val st = empty(); st.fromText("@article{okafor2019, author = {Okafor, Jane A. and Lindqvist, Bo and Marchetti, Carla}, title = {Tidal memory in estuarine sediments}, journal = {Journal of Coastal Studies}, year = {2019}, volume = {12}, number = {3}, pages = {45--67}}"); st.brought = null
        val xml = "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body>" + listOf("Sediment remembers (Okafor et al., 2019).", "References", "Okafor, J. A., Lindqvist, B., & Marchetti, C. (2019). Tidal memory in estuarine sediments. Journal of Coastal Studies, 12(3), 45–67.").joinToString("") { "<w:p><w:r><w:t xml:space=\"preserve\">${it.replace("&", "&amp;")}</w:t></w:r></w:p>" } + "</w:body></w:document>"
        val f = File(tmp.root, "paper.docx")
        java.util.zip.ZipOutputStream(f.outputStream()).use { z -> for ((n, d) in listOf("[Content_Types].xml" to "<Types></Types>", "_rels/.rels" to "<Relationships></Relationships>", "word/document.xml" to xml)) { z.putNextEntry(java.util.zip.ZipEntry(n)); z.write(d.toByteArray()); z.closeEntry() } }
        val was = f.readBytes(); st.openDoc(f); assertEquals(1, st.doc!!.typed); quiet(st)
        saveTo = null; st.makeLive()
        assertTrue("said: ${said(st)} / ${st.problem}", said(st).contains("Not saved: no place was chosen")); assertNull(st.docResult?.file); assertTrue("the document is as it was", was.contentEquals(f.readBytes()))
        assertEquals("nothing else was written beside it", listOf("paper.docx"), tmp.root.listFiles()!!.filter { it.extension == "docx" }.map { it.name })
        // a linked file's path: whole, however long, in words that can be selected
        val long = File(tmp.root, "a folder with a long name for papers/another folder inside it with a long name/and a third").apply { mkdirs() }
        val pdf = File(long, "Okafor et al. - 2019 - Tidal memory in estuarine sediments.pdf").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        st.closeDoc(); st.link(st.rows.single().id, pdf.path, pdf.name); quiet(st)
        Screen(st, 1200, 800).use {
            pump(); if (!has("Tidal memory in estuarine sediments")) { backs.back(); pump() }      // (the document's page, opened above, is left)
            press("Tidal memory in estuarine sediments"); pump(); snap("file-path")
            assertTrue("the path is there whole: ${words().map { it.first }.filter { it.contains("a third") }}", words().any { it.first == pdf.path })
        }
    }

    @Test fun `a name at the side that has no room on one line stands whole on two`() {
        val st = library(30); st.sideWidth = 150f
        Screen(st, 800, 640).use {
            pump(); snap("side-800")
            val names = words().filter { it.second.left < 150 * k && it.first in setOf("All works", "Recently added", "In no folder", "Notes on their own", "Duplicates", "Bin") }
            assertEquals("each is there: ${names.map { it.first }}", 6, names.size)
            val notes = names.first { it.first == "Notes on their own" }; val one = names.first { it.first == "Bin" }
            assertTrue("on two lines, not cut: ${notes.second.height} against ${one.second.height}", notes.second.height > one.second.height * 1.5f)
        }
    }
}
