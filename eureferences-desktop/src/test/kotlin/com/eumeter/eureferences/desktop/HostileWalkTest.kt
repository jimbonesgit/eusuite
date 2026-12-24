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
 * THE WALK OF 2026-12-24, KEPT. A frustrated Zotero expert walked the window with 5,010 made-up works in 311 folders and
 * said: not yet something to pilot. What he found is held here, finding by finding, against a made-up Zotero in a
 * made-up home (never anybody's own): where the list and the tree stand after a page was visited, a tree that starts
 * closed, folders found by typing, Escape closing the menu and not the work, the words of a second reading, the page of
 * what Zotero no longer has, figures that can be held against Zotero's, one order everywhere, edges that are dragged,
 * what the pane says when several are picked, and the phone's bar, folders and file button.
 * With EUREFERENCES_SHOTS set, each step leaves its picture there.
 */
@OptIn(androidx.compose.ui.InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
class HostileWalkTest {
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
    private fun Screen.snap(name: String) = shot("walk-$name")
    private fun Screen.away() { click(w - 300f, 24f); pump(6) }
    /** The words of the table's rows: left of the open work's pane, right of the side list, under the headings. */
    private fun Screen.rowWords(right: Float = 900f) = words().filter { it.second.top > 150 * k && it.first.length > 12 && it.second.left < right * k && (w < 600 || it.second.left > 240 * k) }
    private fun Screen.findRow(title: String) { val p = rowWords().first().second.center; click(p.x / k, p.y / k); type(title.lowercase().take(22)); pump()
        // (two titles may start alike: the one meant is pressed where it stands)
        runCatching { rowOf(title) }.getOrNull()?.let { click(it.x, it.y); pump() } }
    private val LIB = "Any word: names, titles, notes, tags"
    private fun Screen.rowOf(title: String) = words().first { it.first == title && it.second.left < 900 * k && (w < 600 || it.second.left > 240 * k) }.second.center.let { Offset(it.x / k, it.y / k) }
    private fun Screen.firstRow() = rowWords().minBy { it.second.top }.first
    private fun Screen.under(word: String, other: String) = assertTrue("“$other” stands under “$word”", words().first { it.first == other }.second.top > words().first { it.first == word }.second.top)

    @Test fun `the list, the open work and the tree are where they were after any page was visited`() {
        val st = library(); st.foldAll(true)
        Screen(st, 1440, 900).use {
            pump()
            // scrolled well down the list and the side list (every folder open, so it is long), a work picked there
            val head = at("Title"); repeat(40) { wheel(head.x, head.y + 250, 3f); pump(1) }; pump()
            repeat(12) { wheel(100f, 500f, 3f); pump(1) }; pump()
            val side = words().filter { it.second.left < 230 * k && it.second.top > 300 * k }.map { it.first }
            val w0 = rowWords().first { it.second.top > 400 * k }; click(w0.second.center.x / k, w0.second.center.y / k)
            val top = firstRow(); val picked = w0.first; snap("place-1-before")
            assertTrue("well down the list", st.listState("table.all").firstVisibleItemIndex > 50)
            for ((what, go) in listOf<Pair<String, Screen.() -> Unit>>(
                "Edit" to { press("Edit"); pump() }, "Bring in" to { press("Bring in from Zotero or a file"); pump() }, "A Word document" to { press("A Word document"); pump() },
                "Settings" to { press("Quick settings"); press("Open settings"); pump() }, "Cite" to { val p = rowOf(picked); right(p.x, p.y); press("Cite with pages or other words…"); pump() })) {
                go(); assertFalse("$what is a page of its own", has(LIB) && rowWords().any { it.first == picked })
                repeat(3) { if (!(has(LIB) && rowWords().any { it.first == picked })) { backs.back(); pump() } }
                assertEquals("after $what the list starts where it did", top, firstRow())
                assertTrue("after $what the open work is still in view", rowWords().any { it.first == picked }); assertTrue("and still open", has("Folders") && has("Tags"))
                assertEquals("after $what the side list is where it was", side, words().filter { it.second.left < 230 * k && it.second.top > 300 * k }.map { it.first })
            }
            snap("place-2-after")
            // a work the list had gone away from is brought back into view when the list returns
            repeat(30) { wheel(head.x, head.y + 250, 3f); pump(1) }; pump(); assertFalse(rowWords().any { it.first == picked })
            press("Edit"); pump(); backs.back(); pump()
            assertTrue("the open work is in view again", rowWords().any { it.first == picked })
        }
        // the phone: back from a work, the list is where it was, and the work is marked
        val pdir = File(tmp.root, "phone"); dir.copyRecursively(pdir); File(pdir, "settings.json").delete()
        val ps = Store(pdir, Phone(pdir), now, now, never)
        Screen(ps, 400, 820, 2f).use {
            pump(); quiet(ps); press("All works"); repeat(30) { wheel(200f, 500f, 3f); pump(1) }; pump()
            val before = words().filter { it.second.top > 300 * k && it.first.length > 20 }.map { it.first }
            val w0 = words().first { it.second.top > 380 * k && it.second.top < 560 * k && it.first.length > 20 }; click(w0.second.center.x / k, w0.second.center.y / k)
            assertTrue("the work is open", has("Folders")); backs.back(); pump(); snap("place-3-phone-back")
            assertEquals("back from a work, the phone's list is where it was", before, words().filter { it.second.top > 300 * k && it.first.length > 20 }.map { it.first })
            assertEquals(w0.first, ps.row(ps.lastOpened!!)!!.work.title)
        }
    }

    @Test fun `the tree starts closed, opens by the arrow and the keys, is found in by typing, and stays as it was left`() {
        val st = library(60)
        val top = st.arrangement.inside("").size
        Screen(st, 1440, 900).use {
            pump(); snap("tree-1-closed")
            fun folders() = st.arrangement.folders.count { f -> has(f.name) }
            assertTrue("only the top folders are shown at first: ${folders()} of ${st.arrangement.folders.size}", folders() <= top + 2 && st.opened.isEmpty())
            assertTrue("Thesis is on the first screen, with nothing to scroll", has("Thesis")); assertFalse(has("Chapter 10"))
            // the keys: Right opens, Right again goes in, Left closes and goes out
            fun id(n: String) = st.arrangement.folders.first { it.name == n }.id
            // (what is opened is asked of the library: a folder near the foot of the side list opens below what is seen, and the next key brings it into view)
            press("Thesis"); pump(); key(KeyEvent.VK_RIGHT); pump(); assertTrue("Right opened Thesis", id("Thesis") in st.opened); assertEquals(Place.In(st.arrangement.folders.first { it.name == "Thesis" }.id), st.place)
            key(KeyEvent.VK_RIGHT); pump(); assertEquals("Chapter 2", st.name(st.place)); key(KeyEvent.VK_DOWN); pump(); assertEquals("Chapter 10", st.name(st.place))
            key(KeyEvent.VK_RIGHT); pump(); key(KeyEvent.VK_RIGHT); pump(); assertEquals("Methods", st.name(st.place)); assertTrue("Methods is seen", has("Methods")); assertFalse("Methods is closed until it is opened", id("Methods") in st.opened); key(KeyEvent.VK_RIGHT); pump(); assertTrue("Right opened Methods", id("Methods") in st.opened)
            key(KeyEvent.VK_DOWN); pump(); assertEquals("Sediment cores", st.name(st.place)); key(KeyEvent.VK_UP); pump(); assertEquals("Methods", st.name(st.place))
            key(KeyEvent.VK_LEFT); pump(); assertFalse("Left closes it", id("Methods") in st.opened); key(KeyEvent.VK_LEFT); pump(); assertEquals("Left again goes to the one it is in", "Chapter 10", st.name(st.place))
            snap("tree-2-keys")
            // every folder closed, every folder open
            repeat(12) { wheel(100f, 400f, -3f); pump(1) }; press("All works"); pump(); press("Collapse all folders"); pump(); assertTrue(st.opened.isEmpty()); assertFalse(has("Chapter 10"))
            press("Expand all folders"); pump(); assertTrue("every folder that holds another is open", id("Thesis") in st.opened && id("Methods") in st.opened && st.opened.size > 10); press("Collapse all folders"); pump(); assertTrue(st.opened.isEmpty())
            // typed: found wherever it is, with where that is
            click(at("Find a folder").x, at("Find a folder").y); type("sediment cor"); pump(); snap("tree-3-find")
            assertTrue(has("Sediment cores")); assertTrue("it says where it is: ${words().map { it.first }.filter { it.startsWith("in ") }}", words().any { it.first.startsWith("in ") && it.first.endsWith("Methods") })
            press("Sediment cores"); pump(); assertEquals("Sediment cores", st.name(st.place))
            st.folderFind = ""; pump(); assertTrue("pressed in the search, it is seen in the tree afterwards", has("Sediment cores") && has("Methods"))
        }
        // what was opened stays open when the program is started again
        val again = Store(dir, Desk(home), now, now, never)
        assertTrue(again.opened.isNotEmpty()); assertEquals(st.opened, again.opened)
        // the phone: a folder's page shows the folders inside it
        val pdir = File(tmp.root, "phone"); dir.copyRecursively(pdir); File(pdir, "settings.json").delete()
        val ps = Store(pdir, Phone(pdir), now, now, never)
        Screen(ps, 400, 820, 2f).use {
            pump(); quiet(ps); assertTrue("on the phone Thesis is a few pushes away, not fifty-nine", run { var n = 0; while (!has("Thesis") && n < 12) { wheel(200f, 500f, 12f); pump(2); n++ }; has("Thesis") })
            press("Thesis"); pump(); snap("tree-4-phone-folder")
            assertTrue("the folders inside it are on its page", has("Chapter 10") && has("Chapter 2")); press("Chapter 10"); pump(); assertEquals("Chapter 10", ps.name(ps.place)); assertTrue(has("Methods"))
        }
    }

    @Test fun `folders are chosen from a list that is searched, with the work's own first and each with where it is`() {
        val st = library(60)
        Screen(st, 1440, 900).use {
            pump(); findRow(T); assertTrue(has("Open the PDF"))
            press("Change"); pump(); snap("folders-1-ask")
            assertTrue(has("Find a folder")); assertTrue(has("It is in")); assertTrue(has("All folders"))
            under("It is in", "Sediment cores"); under("Sediment cores", "All folders"); assertTrue("each says where it is", words().any { it.first.startsWith("in ") && it.first.endsWith("Methods") })
            type("zebra"); pump(); assertTrue(has("Zebra crossings")); assertFalse(has("All folders"))
            val before = st.row(st.rows.first { it.work.title == T }.id)!!.about.folders.size
            press("Zebra crossings", words().count { it.first == "Zebra crossings" } - 1); pump()
            assertEquals(before + 1, st.rows.first { it.work.title == T }.about.folders.size)
            // Escape closes the dialog, and the work behind it stays open
            backs.back(); pump(); assertFalse(has("Find a folder") && has("All folders")); assertTrue(has("Open the PDF"))
            // the folder used last is offered first the next time, for another work
            rowWords().first { it.first != T }.second.center.let { click(it.x / k, it.y / k) }; pump(); pressAny("Put in a folder", "Change"); pump(); assertTrue("the folders used lately are offered: ${words().map { it.first }.takeLast(30)}", has("Used lately")); under("Used lately", "Zebra crossings"); snap("folders-2-lately")
            backs.back(); pump()
            // moving: the same list, to press one of
            val p = at("Thesis"); right(p.x, p.y); press("Move to…"); pump(); assertTrue(has("Find a folder") && has("At the top, inside no other")); snap("folders-3-move"); backs.back(); pump()
        }
    }
    private fun Screen.pressAny(vararg w: String) { for (x in w) if (has(x)) { press(x); return }; throw AssertionError("none of ${w.toList()} there") }

    @Test fun `Escape closes the menu that is open, whichever it is, and the work behind it stays`() {
        val st = library(60)
        Screen(st, 1440, 900).use {
            pump(); findRow(T)
            val menus = listOf<Triple<String, Screen.() -> Unit, String>>(
                Triple("the row's", { val p = rowOf(T); right(p.x, p.y) }, "Copy the entry"),
                Triple("the columns'", { press("Columns and order") }, "Date modified"),
                Triple("the gear's", { press("Quick settings") }, "Open settings"),
                Triple("the open work's More", { press("More") }, "Its preprint is…"),
                Triple("a folder's", { val p = at("Thesis"); right(p.x, p.y) }, "New folder inside"),
                Triple("the tags'", { repeat(14) { wheel(100f, 500f, 3f); pump(1) }; pump(); press("What the tags here show") }, "Tags that came from Zotero"),
            )
            for ((name, open, item) in menus) {
                open(); pump(); assertTrue("$name menu is open: ${words().map { it.first }.takeLast(12)}", has(item))
                backs.back(); pump()
                assertFalse("Escape closed $name menu", has(item)); assertTrue("and left the work open behind $name menu: ${st.place} ${words().map { it.first }.takeLast(40)}", has("Open the PDF") && st.place == Place.All)
            }
            // several picked: the selection's More
            val r = rowWords().distinctBy { it.second.top }; click(r[2].second.center.x / k, r[2].second.center.y / k); repeat(3) { key(KeyEvent.VK_DOWN, shift = true) }; pump()
            assertTrue("four are picked with Shift and the arrows: ${words().map { it.first }.filter { it.contains("selected") }}", has("4 works selected"))
            press("More"); pump(); fun menu() = words().any { it.first.startsWith("Select all ") }
            assertTrue("the selection's menu: ${words().map { it.first }.takeLast(14)}", menu()); backs.back(); pump(); assertFalse("the menu went", menu()); assertTrue("the selection stayed", has("4 works selected"))
            snap("escape-several")
            // what the pane says of several: how many, and what can be done with them
            assertTrue(has("Copy as one citation") && has("Folders…") && has("Tags…") && has("Delete…"))
            backs.back(); pump(); assertFalse(has("4 works selected"))
        }
    }

    @Test fun `a second reading says what changed in Zotero by name, lists it, and the gone works have a page that says what to do`() {
        val st = library(60)
        z.open().use { c -> c.createStatement().use { q ->
            q.executeUpdate("INSERT INTO deletedItems VALUES (${z.itemId.getValue("THESIS22")}, '2026-12-24 00:00:00')")
            q.executeUpdate("UPDATE collections SET collectionName = 'Chapter 2 renamed in Zotero' WHERE key = 'CHAP0002'") } }
        File(home, "Zotero/zotero.sqlite").let { f -> f.setLastModified(f.lastModified() + 5000) }
        Screen(st, 1440, 900).use {
            pump(); press("Read again"); pump()
            assertTrue(st.zoteroSaid, st.zoteroSaid.startsWith("1 folder renamed, 1 work no longer in Zotero, ")); assertFalse(st.zoteroSaid, st.zoteroSaid.contains("Nothing new"))
            press("Bring in from Zotero or a file"); pump(); snap("reread-1-bring-in")
            assertTrue(has("Folder renamed: “Chapter 2” is now “Chapter 2 renamed in Zotero”")); assertTrue(has("No longer in Zotero: Lindqvist, 2022, Silt and memory"))
            // the figures, to hold against Zotero's own
            assertTrue(st.zoteroCounted, st.zoteroCounted.startsWith("As Zotero counts them, without its trash: My Library: ")); assertTrue(st.zoteroCounted, st.zoteroCounted.contains("Group library “Estuary reading group”: 1"))
            assertTrue(words().any { it.first.startsWith("As Zotero counts them") } && has("Here, All works is ${st.rows.size}:"))
            backs.back(); pump()
            assertTrue("the foot of the side list says what All works is made of", words().any { it.first.startsWith("My Library: ") } && words().any { it.first.startsWith("Group library “Estuary reading group”: ") })
            // the page of what Zotero no longer has
            press("No longer in Zotero"); pump(); snap("reread-2-gone")
            assertTrue(words().any { it.first.startsWith("These were in your Zotero library and are not any more") }); assertTrue(has("Remove it here too…") && has("Keep it as mine"))
            press("Remove it here too…"); pump(); assertTrue("a removal always asks", has("Remove this work here too?")); backs.back(); pump(); assertEquals(1, st.gone.size)
            press("Keep it as mine"); pump(); assertTrue(st.gone.isEmpty()); assertNotNull("it is still a work here", st.rows.firstOrNull { it.work.title == "Silt and memory" })
            // read again with nothing new: said so, and the kept one is not listed again
            st.readZotero(); pump(); assertEquals("Nothing new in Zotero since the last reading.", st.zoteroSaid); assertTrue(st.gone.isEmpty())
            // a group library is told from a folder
            assertTrue(has("Group libraries") || run { wheel(100f, 500f, 30f); pump(); has("Group libraries") }); assertTrue(has("A group library of Zotero's"))
        }
    }

    @Test fun `one order and one set of columns everywhere, the order always shown, edges that are dragged, and a cut cell read whole`() {
        val st = library(60)
        Screen(st, 1440, 900).use {
            pump()
            // the order the list starts in is a column that is shown, with its arrow
            assertTrue("Added is among the columns", has("Added")); assertTrue("and carries the arrow", has("descending"))
            press("Title"); pump(); val first = firstRow()
            press("Thesis"); pump(); press("archive"); pump(); press("All works"); pump()
            assertEquals("the order is the same after other folders were visited", first, firstRow())
            // a folder set apart keeps its own
            press("archive"); pump(); press("Columns and order"); press("Own columns and order for “archive”"); pump(); away()
            press("Year"); pump(); press("All works"); pump(); assertEquals(first, firstRow()); assertTrue(st.apart(st.arrangement.folders.first { it.name == "archive" }.let { Place.In(it.id) }))
            // a column taken off the list: the order is said in the bar instead
            press("Year"); pump(); press("Columns and order"); press("Year", words().count { it.first == "Year" } - 1); pump(); away(); snap("order-1-said-in-bar")
            assertEquals("the bar says the order when no column does", 1, words().count { it.first == "Year" }); press("Columns and order"); press("Year", words().count { it.first == "Year" } - 1); pump(); away()
            // the edges between the side list, the list and the open work
            findRow(T); val edges = words(); val s0 = st.sideWidth
            val sp = at("Title"); drag(236f + 3f, 400f, 300f, 400f); pump()
            assertTrue("the side list was dragged wider: ${st.sideWidth}", st.sideWidth > 280f); assertTrue(at("Title").x > sp.x + 40)
            val again = Store(dir, Desk(home), now, now, never); assertEquals("and stays so", st.sideWidth, again.sideWidth, 0.5f); assertTrue(s0 == 0f && edges.isNotEmpty())
            snap("order-2-wider-side")
            // a cut title, after the pointer rests on it
            val long = rowWords(700f).maxBy { it.first.length }; // (the pointer comes onto the list, then moves on it and rests)
            send(PointerEventType.Move, long.second.center.x / k - 6, long.second.center.y / k); pump(2); send(PointerEventType.Move, long.second.center.x / k, long.second.center.y / k); pump(8)
            assertEquals("not at once", 1, words().count { it.first == long.first }); pump(700)
            snap("order-3-whole-cell"); assertEquals("the whole of “${long.first}” is shown beside the cut cell", 2, words().count { it.first == long.first })
        }
    }

    @Test fun `the open work reads title, authors, year and journal, abstract, then its file, and sixty authors are not sixty lines`() {
        val st = library(60)
        val many = (1..60).joinToString(" and ") { "Verylongfamilyname$it, Given Middle" }
        st.fromText("@article{longone, author = {$many}, title = {An extraordinarily long made-up title about tidal sediment memory}, journal = {The Journal of Extremely Long Journal Names}, year = {2025}, abstract = {${"A made-up abstract sentence about nothing in particular. ".repeat(40)}}}")
        st.brought = null; quiet(st)
        Screen(st, 1440, 900).use {
            pump(); findRow(T); snap("pane-1-order")
            val y = { w: String -> words().filter { it.first == w || it.first.startsWith(w) }.maxBy { it.second.left }.second.top }
            assertTrue(y(T) < y("Okafor, Jane A.")); assertTrue(y("Okafor, Jane A.") < y("2019 · Journal of Coastal Studies")); assertTrue(y("2019 · Journal of Coastal Studies") < y("A made-up abstract."))
            assertTrue(y("A made-up abstract.") < y("Open the PDF")); assertTrue(y("Open the PDF") < y("Folders")); // (0 is what is below the fold of the pane: not drawn at all)
            assertTrue("the ways to cite it stand lower: ${y("Folders")} ${y("In the text")}", y("In the text").let { it == 0f || it > y("Folders") })
            findRow("An extraordinarily long"); pump(); snap("pane-2-sixty")
            assertTrue(has("All 60 authors")); assertTrue("sixty authors are a few lines, and the rest of the work is on the first screen", has("The whole abstract") && has("Folders"))
            press("All 60 authors"); pump(); assertTrue(has("Fewer"))
        }
    }

    @Test fun `on a phone a search leaves the bar one line high and offers nothing that cannot be done there`() {
        val st = library(300)
        val pdir = File(tmp.root, "phone"); dir.copyRecursively(pdir); File(pdir, "settings.json").delete()
        val ps = Store(pdir, Phone(pdir), now, now, never)
        Screen(ps, 400, 820, 2f).use {
            pump(); quiet(ps); press("All works"); pump(); press("Any word: names, titles, notes, tags"); type("tidal"); pump(); snap("phone-1-search")
            val count = words().first { Regex("""\d+ of \d+""").matches(it.first) }
            assertTrue("“${count.first}” stands on one line: ${count.second}", count.second.width > count.second.height * 2 && count.second.height < 24 * k)
            assertFalse("a phone that holds no PDF is not offered a look inside them", has("Also inside the PDFs")); assertTrue(has("Save this search"))
        }
        assertTrue(st.rows.size > 300)
    }

    @Test fun `the pages nobody had walked are seen, Ctrl picks one by one, Tab goes somewhere, and a dense screen is the same window`() {
        val st = library(60)
        Screen(st, 1440, 900).use {
            pump()
            // Settings: its first page, and each of its groups
            press("Quick settings"); pump(); snap("more-1-gear"); press("Open settings"); pump(); snap("more-2-settings")
            for (g in listOf("Look", "Writing", "Your library")) if (has(g)) { press(g); pump(); snap("more-3-settings-" + g.lowercase().replace(' ', '-')); if (!has("Quick settings")) { backs.back(); pump() } }
            repeat(3) { if (!has(LIB)) { backs.back(); pump() } }; assertTrue("Escape leads back out of Settings", has(LIB))
            // Ctrl and a press pick one by one, and say how many
            val r = rowWords().distinctBy { it.second.top }
            click(r[1].second.center.x / k, r[1].second.center.y / k); pump()
            for (i in listOf(3, 6)) { send(PointerEventType.Press, r[i].second.center.x / k, r[i].second.center.y / k, ctrl = true); send(PointerEventType.Release, r[i].second.center.x / k, r[i].second.center.y / k, ctrl = true); pump() }
            snap("more-4-ctrl"); assertTrue("three picked with Ctrl: ${words().map { it.first }.filter { it.contains("selected") }}", has("3 works selected"))
            // export, of those
            press("Export…"); pump(); snap("more-5-export"); backs.back(); pump(); assertTrue("Escape closed the question and kept the selection", has("3 works selected")); backs.back(); pump()
            // Tab: six presses, and something has the keyboard that shows it
            repeat(6) { key(KeyEvent.VK_TAB); pump(1) }; snap("more-6-tab")
        }
        // a dense screen: the same window at twice the dots
        Screen(st, 1440, 900, 2f).use { pump(); findRow(T); snap("more-7-dense"); assertTrue(has("Open the PDF") && has("Folders")) }
    }

    @Test fun `a library file dropped on the list is brought in where the person is, and said there with the way back`() {
        val st = library(60); val n = st.rows.size
        val bib = File(tmp.root, "more.bib").apply { writeText("@book{made2020, author = {Madeup, Ada}, title = {A made-up book dropped on the list}, year = {2020}, publisher = {Quay Books}}") }
        Screen(st, 1440, 900).use {
            pump(); st.dropNew(listOf(bib), null); pump(); snap("drop-1-here")
            assertEquals(n + 1, st.rows.size); assertTrue("still on the library", has("All works") && has("Title")); assertTrue(has("1 work added")); assertTrue(has("Take it back"))
            press("Take it back"); pump(); assertEquals(n, st.rows.size)
        }
    }
}
