package com.eumeter.eureferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * ONE LIBRARY ON THE COMPUTER AND THE PHONE (Jim, 2026-12-23: "its one library. the phone just can see whats synced even
 * if pdfs live on the computer still"). The computer's library is read from a made-up Zotero folder; the phone is a
 * second made-up home; the carrier is stood in for by copying each device's own files to the other, which is all eusync
 * does to them. Nothing is fetched and nobody's library is read.
 */
class OneLibraryTest {
    @get:Rule val tmp = TemporaryFolder()
    private var time = 1_800_000_000_000L
    private val uri = "http://zotero.org/users/1234567/items/"

    private inner class Dev(val name: String) {
        val home = File(tmp.root, name); val carry = File(home, "carry")
        var s = Shelf(home) { f, t -> f.parentFile.mkdirs(); f.writeText(t) }
        var sync = LibrarySync(s, home, carry, { f, t -> f.parentFile.mkdirs(); f.writeText(t) }, name, { "2026-12-23T10:00:00Z" }, { time })
        fun did(act: (Shelf) -> Unit) { time += 1000; act(s); sync.note() }
        fun step(): LibrarySync.News? { time += 1000; return sync.step() }
        fun own(): List<File> = File(carry, "log").listFiles { f -> f.name.startsWith(sync.me + ".") }.orEmpty().sortedBy { it.name }
        fun key(k: String) = s.all().single { it.work.key == k }.id
        fun paths(id: String) = s.arrangement.of(id).folders.map { s.arrangement.path(it).joinToString(" / ") }.toSet()
    }
    private fun carry(a: Dev, b: Dev) { for ((x, y) in listOf(a to b, b to a)) { val to = File(y.carry, "log").apply { mkdirs() }; for (f in x.own()) File(to, f.name).let { t -> if (!t.exists() || t.length() != f.length()) f.copyTo(t, overwrite = true) } } }
    private fun settle(a: Dev, b: Dev) = repeat(4) { carry(a, b); a.step(); b.step() }
    private fun zotero(): MadeUpZotero = MadeUpZotero(File(tmp.root, "zotero-home")).build()
    private fun read(z: MadeUpZotero) = ZoteroData.read(ZoteroData.places(z.home).first(), File(tmp.root, "scratch")).gathered

    @Test fun `the phone sees the computer's library whole - collections as they nest, tags, notes, files and where they are - and changes go both ways`() {
        val z = zotero(); val c = Dev("Computer"); val p = Dev("Phone")
        c.did { it.bringIn(read(z), "2026-12-23T10:00:00Z") }
        c.step(); carry(c, p); val n = p.step()!!; settle(c, p)
        assertEquals(listOf("This device now holds the library your other devices carry: 10 works came."), n.lines)
        assertEquals(10, p.s.size)
        // the collections, nested as in Zotero, and in the same order as on the computer
        assertEquals(c.s.arrangement.tree().map { c.s.arrangement.path(it.first.id) }, p.s.arrangement.tree().map { p.s.arrangement.path(it.first.id) })
        assertEquals(setOf("Thesis / Chapter 2", "Thesis / Chapter 10 / Methods / Sediment cores"), p.paths(uri + "OKAFOR19"))
        val x = p.s.arrangement.of(uri + "OKAFOR19")
        assertEquals(listOf("sediment", "tides"), x.tags.map { it.name }); assertEquals("The second core is the clear one.\n\n• check depth", x.notes.single().text); assertEquals(listOf(uri + "TANAKA18"), x.related)
        // its files are named on the phone, with where they are on the computer: seen, never taken for being here
        assertEquals(c.s.arrangement.of(uri + "OKAFOR19").files.map { it.path }, x.files.map { it.path }); assertTrue(x.files[0].path.contains("/storage/ATTPDF01/"))
        // the day Zotero added it and Zotero's own marks travel with the work
        assertEquals("2024-02-01T09:00:00Z", p.s.item(uri + "OKAFOR19")!!.added)
        assertEquals(Json.line(c.s.item(uri + "OKAFOR19")!!.csl["custom"]), Json.line(p.s.item(uri + "OKAFOR19")!!.csl["custom"]))
        // the phone files a work, tags it and writes a note: on the computer a moment later
        val zebra = p.s.arrangement.folders.first { it.name == "Zebra crossings" }.id
        p.did { it.arrange { a -> a.each(listOf(uri + "TANAKA18")) { o -> o.copy(folders = o.folders + zebra, tags = o.tags + Tag("on the train"), notes = o.notes + Note("n-phone", "Read chapter 3 again")) } } }
        settle(c, p)
        assertTrue("Zebra crossings" in c.paths(uri + "TANAKA18")); assertTrue(c.s.arrangement.of(uri + "TANAKA18").let { o -> o.tags.any { it.name == "on the train" } && o.notes.any { it.text == "Read chapter 3 again" } })
        // Zotero read again on the computer: what the phone did stays, on both, and nothing is there twice
        val again = c.s.bringIn(read(z), "2026-12-24T10:00:00Z"); c.sync.note(); settle(c, p)
        assertNull(again.words(), again.change); assertEquals(10, c.s.size); assertEquals(10, p.s.size)
        assertTrue("Zebra crossings" in p.paths(uri + "TANAKA18")); assertTrue(p.s.arrangement.of(uri + "TANAKA18").notes.any { it.text == "Read chapter 3 again" })
        // a new work in Zotero, read on the computer, is on the phone in its collection
        z.open().use { k -> z.item(k, "NEWWORK1", "book", mapOf("title" to "A new arrival", "date" to "2026-00-00 2026"), listOf(Triple("author", "Haddad", "Rima")), added = "2026-12-23 12:00:00"); z.put(k, "NEWWORK1", "CHAP0002") }
        c.did { it.bringIn(read(z), "2026-12-25T10:00:00Z") }; settle(c, p)
        assertEquals(setOf("Thesis / Chapter 2"), p.paths(uri + "NEWWORK1")); assertEquals(11, p.s.size)
        // and a quiet round writes nothing
        val files = c.own().map { it.length() } + p.own().map { it.length() }; settle(c, p); assertEquals(files, c.own().map { it.length() } + p.own().map { it.length() })
    }

    /** The phone's copy as somebody would have made it before: a BibTeX file out of Zotero, under citation keys, opened on the phone. */
    private val phoneBib = """
        @article{okafor2019, author = {Okafor, Jane A. and Lindqvist, Bo and Marchetti, Carla}, title = {Tidal memory in estuarine sediments}, journal = {Journal of Coastal Studies}, year = {2019}, volume = {12}, number = {3}, pages = {45--67}, doi = {10.5555/jcs.2019.0345}}
        @book{tanaka2018, author = {Tanaka, Hiro}, title = {The slow archive: Notes on keeping}, year = {2018}, publisher = {Harbour Lane Press}, address = {Leeds}, edition = {2}, isbn = {9780306406157}}
        @incollection{brandt2021, author = {Brandt, Mila}, title = {Ledgers of the shore}, booktitle = {Keeping accounts of water}, year = {2021}, publisher = {Quay Books}, pages = {201--230}}
        @phdthesis{lindqvist2022, author = {Lindqvist, Bo}, title = {Silt and memory}, school = {University of Somewhere}, year = {2022}}
        @book{own2001, author = {Self, My}, title = {A book only the phone has}, year = {2001}, publisher = {Pocket Press}}
    """.trimIndent()

    @Test fun `a phone that had made a copy of its own from a file joins the one library with nothing twice, and what it changed is kept`() {
        val z = zotero(); val c = Dev("Computer"); val p = Dev("Phone")
        c.did { it.bringIn(read(z), "2026-12-23T10:00:00Z") }; c.step()
        // the phone's own copy, with things done to it there
        p.s.bringIn(Shelf.gathered("My Library.bib", phoneBib), "2026-12-20T10:00:00Z"); assertEquals(5, p.s.size)
        val mine = p.s.newFolder("Phone reading").first
        p.s.arrange { a -> a.each(listOf(p.key("okafor2019"))) { o -> o.copy(folders = o.folders + mine.id, tags = o.tags + Tag("on the train"), notes = o.notes + Note("n-phone", "Compare with the preprint")) } }
        p.s.keepCsl(p.key("brandt2021"), p.s.item(p.key("brandt2021"))!!.csl + ("edition" to "2"), "2026-12-20T11:00:00Z")
        // sync switched on, on the phone
        carry(c, p); val n = p.step()!!; settle(c, p)
        // one library: Zotero's ten and the one only the phone had; not fourteen
        assertEquals(n.lines.toString(), 11, p.s.size); assertEquals(11, c.s.size)
        for (d in listOf(c, p)) {
            assertEquals(d.name, 1, d.s.all().count { it.work.title == "Tidal memory in estuarine sediments" }); assertEquals(1, d.s.all().count { it.work.title.startsWith("The slow archive") })
            assertEquals(1, d.s.all().count { it.work.title == "Ledgers of the shore" }); assertEquals(1, d.s.all().count { it.work.title.equals("Silt and memory", true) })
            assertNotNull(d.s.all().firstOrNull { it.work.title == "A book only the phone has" })
            // by its DOI: what the phone did to it is on the one work, with its collections from Zotero
            val o = d.s.all().single { it.work.title == "Tidal memory in estuarine sediments" }; val x = d.s.arrangement.of(o.id)
            assertEquals(d.name, setOf("Thesis / Chapter 2", "Thesis / Chapter 10 / Methods / Sediment cores", "Phone reading"), d.paths(o.id))
            assertTrue(x.tags.any { it.name == "on the train" }); assertTrue(x.notes.any { it.text == "Compare with the preprint" }); assertEquals(2, x.files.size)
            // by title, year and first name (it has no DOI): the field the phone changed is kept
            assertEquals("2", d.s.all().single { it.work.title == "Ledgers of the shore" }.csl["edition"])
        }
        // it is said, in words, on the phone
        assertTrue(n.lines.toString(), n.lines.any { it.startsWith("This device now holds the library your other devices carry") })
        assertTrue(n.lines.toString(), n.lines.any { it.contains("4 works that two devices each had are one now") })
        // and nothing more moves
        val files = c.own().map { it.length() } + p.own().map { it.length() }; settle(c, p); assertEquals(files, c.own().map { it.length() } + p.own().map { it.length() })
    }

    @Test fun `a phone whose copy came from the computer's own export joins as the same works, and its changes stand`() {
        val z = zotero(); val c = Dev("Computer"); val p = Dev("Phone")
        c.did { it.bringIn(read(z), "2026-12-23T10:00:00Z") }; c.step()
        // the same ids as the computer's (its own export): brought in on the phone days ago, then a tag added there
        p.s.bringIn(c.s.all().map { it.csl }, "2026-12-20T10:00:00Z"); p.s.arrange { a -> a.each(listOf(uri + "OKAFOR19")) { o -> o.copy(tags = o.tags + Tag("on the train")) } }
        carry(c, p); val n = p.step()!!; settle(c, p)
        assertEquals(n.lines.toString(), 10, p.s.size); assertEquals(10, c.s.size)
        assertEquals(setOf("sediment", "tides", "on the train"), c.s.arrangement.of(uri + "OKAFOR19").tags.map { it.name }.toSet())
        assertEquals(setOf("Thesis / Chapter 2", "Thesis / Chapter 10 / Methods / Sediment cores"), p.paths(uri + "OKAFOR19"))
    }
}
