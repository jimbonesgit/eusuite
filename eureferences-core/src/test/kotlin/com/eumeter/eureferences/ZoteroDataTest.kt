package com.eumeter.eureferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Zotero's own folder read into the library ([ZoteroData], [Shelf.bringIn]), against a MADE-UP Zotero folder
 * ([MadeUpZotero]) in a home of the test's own. Nobody's Zotero is read, and nothing asks Zotero's servers anything.
 */
class ZoteroDataTest {
    private val home: File = Files.createTempDirectory("euref-zotero").toFile()
    @org.junit.After fun tidy() { home.deleteRecursively() }
    private val scratch = File(home, "scratch")
    private fun shelf(dir: File = File(home, "library")) = Shelf(dir) { f, t -> f.parentFile.mkdirs(); f.writeText(t) }
    private fun read(z: MadeUpZotero) = ZoteroData.read(ZoteroData.places(home).first(), scratch)
    private val uri = "http://zotero.org/users/1234567/items/"
    private fun Shelf.path(folder: String) = arrangement.path(folder).joinToString(" / ")
    private fun Shelf.foldersOf(id: String) = arrangement.of(id).folders.map { path(it) }.toSet()
    /** Everything in Zotero's folder, with its size and time: what must be the same after any reading. */
    private fun state(dir: File) = dir.walkTopDown().filter { it.isFile }.map { "${it.relativeTo(dir)} ${it.length()} ${it.lastModified()}" }.sorted().toList()

    @Test fun `the folder is found by rule, and a folder with no library in it is not offered`() {
        assertEquals(emptyList<String>(), ZoteroData.places(home).map { it.dir.path })
        MadeUpZotero(home).build()
        val p = ZoteroData.places(home)
        assertEquals(listOf(File(home, "Zotero").canonicalPath), p.map { it.dir.path })
        assertEquals(File(home, "Papers").path, p[0].base)
        // a data folder of the person's own choosing, named in the profile's settings, comes first
        val other = File(home, "Research/zotero-data")
        MadeUpZotero(home, other).build()
        assertEquals(listOf(other.canonicalPath, File(home, "Zotero").canonicalPath), ZoteroData.places(home).map { it.dir.path })
        assertTrue(ZoteroData.places(home)[0].how, ZoteroData.places(home)[0].how.startsWith("Zotero's own settings name this folder"))
        // the Flatpak's and the Snap's
        val h2 = File(home, "h2"); MadeUpZotero(h2, File(h2, ".var/app/org.zotero.Zotero/Zotero")).build(profile = false); MadeUpZotero(h2, File(h2, "snap/zotero-snap/common/Zotero")).build(profile = false)
        assertEquals(listOf("Zotero's usual folder (Flatpak)", "Zotero's usual folder (Snap)"), ZoteroData.places(h2).map { it.how })
    }

    @Test fun `a made-up book is a book as Zotero holds one, and is written as a book and not as a chapter of a journal`() {
        // (a walk of 2026-12-25 saw "part 585" in the form of a chapter, "In Journal of Shorelines (Vol. 46, pp. 186-197)": the made-up library
        // itself had given every ninth work, a book, a journal's fields. What a book with a journal in it is written as is the style's own rule.)
        val z = MadeUpZotero(home).build(extra = 600); val s = shelf(); s.bringIn(read(z).gathered, "2026-12-23T10:00:00Z")
        val books = s.all().filter { Json.text(it.csl["type"]) == "book" && Json.text(it.csl["title"]).contains(", part ") }
        assertTrue(books.size > 60)
        assertTrue(books.none { it.csl.containsKey("container-title") || it.csl.containsKey("volume") || it.csl.containsKey("page") })
        val one = books.first { Json.text(it.csl["title"]).endsWith("part 585") }
        val entry = Formatter.entry(one.work, Style.APA7)
        assertFalse(entry, entry.contains("In Journal") || entry.contains("pp."))
        assertTrue(entry, entry.contains("Press"))
    }

    @Test fun `collections come as they nest and in the order Zotero shows them, and each work is in every one it is in`() {
        val z = MadeUpZotero(home).build(); val r = read(z); val s = shelf(); val b = s.bringIn(r.gathered, "2026-12-23T10:00:00Z")
        val a = s.arrangement
        // by name whatever the case, a number by its value, children under their parent; a group library as a root of its own; the trashed one left out
        // (the person's own collections first, then each group library, as Zotero's side pane has them)
        assertEquals(listOf("archive", "Empty shelf", "Thesis", "Thesis / Chapter 2", "Thesis / Chapter 10", "Thesis / Chapter 10 / Methods", "Thesis / Chapter 10 / Methods / Sediment cores", "Zebra crossings",
            "Estuary reading group", "Estuary reading group / Shared readings", "Estuary reading group / Shared readings / Week 1"), a.tree().map { s.path(it.first.id) })
        assertEquals(11, b.folders)
        val okafor = uri + "OKAFOR19"
        assertEquals(setOf("Thesis / Chapter 2", "Thesis / Chapter 10 / Methods / Sediment cores"), s.foldersOf(okafor))
        assertEquals(setOf("Thesis"), s.foldersOf(uri + "TANAKA18"))
        // in no collection there, in no folder here: a view, not a folder
        assertEquals(emptySet<String>(), s.foldersOf(uri + "MARCH20A"))
        // a work that was only in a trashed collection is in none
        assertEquals(emptySet<String>(), s.foldersOf(uri + "WEBPAGE1"))
        assertEquals(setOf("Estuary reading group", "Estuary reading group / Shared readings / Week 1"), s.foldersOf("http://zotero.org/groups/4711/items/GRPITEM1"))
        // the trash and the saved search are said, the feed is nobody's
        assertNull(s.item(uri + "TRASHED1")); assertNull(s.item(uri + "FEEDITM1")); assertTrue(s.all().none { it.work.title.contains("feed") })
        assertTrue(r.left().toString(), r.left().any { it.startsWith("1 item is in Zotero's trash") })
        assertTrue(r.left().toString(), r.left().any { it.contains("1 saved search of Zotero's was not brought (“Unread 2024”)") })
        assertEquals(listOf("Estuary reading group"), r.groups); assertEquals(122, r.schema)
    }

    @Test fun `every field, tag, note, related work and date of a work comes with it`() {
        val z = MadeUpZotero(home).build(); val s = shelf(); s.bringIn(read(z).gathered, "2026-12-23T10:00:00Z")
        val o = s.item(uri + "OKAFOR19")!!
        assertEquals("article-journal", o.csl["type"]); assertEquals("Tidal memory in estuarine sediments", o.work.title); assertEquals(listOf("Okafor", "Lindqvist", "Marchetti"), o.work.authors.map { it.family })
        assertEquals("Jane A.", o.work.authors[0].given); assertEquals(2019, o.work.year); assertEquals(3, o.work.month); assertEquals("Journal of Coastal Studies", o.work.container)
        assertEquals("12", o.work.volume); assertEquals("3", o.work.issue); assertEquals("45–67", o.work.pages); assertEquals("10.5555/jcs.2019.0345", o.work.doi)
        assertEquals("J. Coast. Stud.", o.csl["container-title-short"]); assertEquals("PMID: 99999999", o.csl["note"]); assertEquals("A made-up abstract.", o.csl["abstract"])
        assertEquals(mapOf("date-parts" to listOf(listOf(2026, 1, 5))), o.csl["accessed"])
        // the day Zotero added it, not the day it came here, and the day it was changed there
        assertEquals("2024-02-01T09:00:00Z", o.added); assertEquals("2025-05-05T12:00:00Z", Json.text(Json.obj(Json.obj(o.csl["custom"])!!["eureferences"])!!["modified"]))
        val x = s.arrangement.of(o.id)
        assertEquals(listOf(Tag("sediment", true), Tag("tides", true)), x.tags)
        assertEquals("The second core is the clear one.\n\n• check depth", x.notes.single().text); assertEquals("zotero/NOTE0001", x.notes.single().from)
        assertEquals(listOf(uri + "TANAKA18"), x.related); assertEquals(listOf(uri + "OKAFOR19"), s.arrangement.of(uri + "TANAKA18").related)
        assertEquals(mapOf("sediment" to "#FF6666", "to read" to "#5FB236"), s.arrangement.colours)
        // a book, a chapter with its editor and the book's author, an institution as one name, a thesis, a report, a web page, a preprint
        val t = s.item(uri + "TANAKA18")!!; assertEquals("book", t.csl["type"]); assertEquals("Harbour Lane Press", t.work.publisher); assertEquals("Leeds", t.work.place); assertEquals("978-0-306-40615-7", t.csl["ISBN"]); assertEquals(2018, t.work.year)
        val br = s.item(uri + "BRANDT21")!!; assertEquals("chapter", br.csl["type"]); assertEquals("Keeping accounts of water", br.work.container); assertEquals("Ferreira", br.work.editors.single().family); assertNotNull(br.csl["container-author"])
        val m = s.item(uri + "MARCH20A")!!; assertEquals("paper-conference", m.csl["type"]); assertEquals("Northern Rivers Health Organization", m.work.authors.single().family); assertTrue(m.work.authors.single().literal); assertEquals("Made-up Shore Meeting", m.csl["event-title"])
        assertEquals("thesis", s.item(uri + "THESIS22")!!.csl["type"]); assertEquals("University of Somewhere", s.item(uri + "THESIS22")!!.csl["publisher"]); assertEquals("PhD thesis", s.item(uri + "THESIS22")!!.csl["genre"])
        assertEquals("17", s.item(uri + "REPORT23")!!.csl["number"]); assertEquals("webpage", s.item(uri + "WEBPAGE1")!!.csl["type"]); assertEquals("article", s.item(uri + "PREPRNT1")!!.csl["type"])
        // a note standing alone, in its collection and with its tag
        val l = s.arrangement.loose.single(); assertEquals("Reading list for the spring\nStart with Tanaka.", l.note.text); assertEquals(listOf("Thesis"), l.folders.map { s.path(it) }); assertEquals(listOf("to read"), l.tags)
    }

    @Test fun `files of every kind are on their works with where they are, and one that is not on this computer is still listed`() {
        val z = MadeUpZotero(home).build(); val r = read(z); val s = shelf(); s.bringIn(r.gathered, "2026-12-23T10:00:00Z")
        fun files(k: String) = s.arrangement.of(uri + k).files
        // a stored PDF first (what a double click opens), then the snapshot
        val o = files("OKAFOR19"); assertEquals(2, o.size)
        assertEquals(File(z.dir, "storage/ATTPDF01/Okafor et al. - 2019 - Tidal memory.pdf").path, o[0].path); assertTrue(File(o[0].path).isFile); assertEquals("zotero/ATTPDF01", o[0].from); assertEquals("Full Text PDF", o[0].title)
        assertEquals(File(z.dir, "storage/ATTSNAP1/okafor2019.html").path, o[1].path); assertTrue(File(o[1].path).isFile)
        // linked files: by Zotero's base folder, and by a whole path
        val t = files("TANAKA18"); assertEquals(setOf(File(home, "Papers/papers/Tanaka 2018.pdf").path, File(home, "Elsewhere/Tanaka notes.pdf").path), t.map { it.path }.toSet()); assertTrue(t.all { File(it.path).isFile })
        // a stored file Zotero has not downloaded: named where it would be, and a link to a page as its address
        val b = files("BRANDT21"); assertEquals(File(z.dir, "storage/ATTMISS1/Brandt - 2021 - Ledgers of the shore.pdf").path, b[0].path); assertFalse(File(b[0].path).exists()); assertEquals("https://example.org/brandt2021", b[1].path)
        assertTrue(r.left().toString(), r.left().any { it.startsWith("1 file that Zotero names is not on this computer") }); assertEquals(1, r.filesAway)
        // a PDF dropped into Zotero by itself is a work here, with itself as its file, in its collection
        val solo = s.item(uri + "SOLOPDF1")!!; assertEquals("Scanned field notes.pdf", solo.work.title); assertEquals(setOf("archive"), s.foldersOf(solo.id)); assertTrue(File(files("SOLOPDF1").single().path).isFile)
        // the group's
        assertTrue(File(s.arrangement.of("http://zotero.org/groups/4711/items/GRPITEM1").files.single().path).isFile)
        // what was marked in Zotero's reader comes as marks of that file, shown and never changed
        val marks = s.marks.of(uri + "OKAFOR19", MarkFile.key(o[0])); assertEquals(1, marks.size); assertEquals("sediment remembers", marks[0].text); assertEquals(2, marks[0].page); assertTrue(marks[0].theirs)
    }

    @Test fun `Zotero running with its database locked and a change half written is read all the same, and nothing in its folder is touched`() {
        val z = MadeUpZotero(home).build(); val before = state(z.dir)
        z.open().use { held ->
            // as Zotero holds it: an exclusive lock for as long as it runs, and a change begun and not finished (a hot journal on disk)
            held.createStatement().use { it.execute("PRAGMA locking_mode = EXCLUSIVE") }; held.autoCommit = false
            z.item(held, "HALFWAY1", "journalArticle", mapOf("title" to "Half written"), emptyList())
            assertTrue("the test's own lock is not held", File(z.dir, "zotero.sqlite-journal").isFile)
            val locked = state(z.dir)
            val started = System.currentTimeMillis()
            val r = read(z)
            assertTrue("reading waited for the lock", System.currentTimeMillis() - started < 8000)
            // what was committed is there; the half-written item is not
            assertTrue(r.gathered.works.any { Json.text(it.csl["id"]) == uri + "OKAFOR19" }); assertTrue(r.gathered.works.none { Json.text(it.csl["title"]) == "Half written" })
            // nothing made, changed or removed in Zotero's folder, and no file of ours beside its database
            assertEquals(locked, state(z.dir))
            // and Zotero was not kept from finishing what it was doing
            held.commit()
        }
        assertFalse(scratch.resolve("zotero-copy").exists())
        // the next reading sees what Zotero finished
        assertTrue(read(z).gathered.works.any { Json.text(it.csl["title"]) == "Half written" })
        assertEquals(before.size, state(z.dir).size)
    }

    @Test fun `a database that is not as expected is said in one sentence, and nothing is brought in`() {
        val z = MadeUpZotero(home).build()
        z.open().use { c -> c.createStatement().use { it.executeUpdate("ALTER TABLE itemAttachments RENAME COLUMN linkMode TO linkKind") } }
        val e = try { read(z); fail("it was read"); null } catch (x: ZoteroData.Unreadable) { x }!!
        assertEquals("Zotero's database is not as eureferences expects (the attachments: no such column: linkMode; Zotero's database is in its form 122). Nothing was read and nothing was changed, in Zotero or here. Please pass this sentence on.", e.message)
        // a part Zotero has not always had is left out and said, and the rest comes
        val z2 = MadeUpZotero(File(home, "two")).build(); z2.open().use { c -> c.createStatement().use { it.executeUpdate("DROP TABLE itemAnnotations"); it.executeUpdate("DROP TABLE deletedCollections"); it.executeUpdate("DROP TABLE fieldsCombined"); it.executeUpdate("DROP TABLE itemTypesCombined") } }
        val r = ZoteroData.read(ZoteroData.places(File(home, "two")).first(), scratch)
        assertTrue(r.left().toString(), r.left().any { it.startsWith("This Zotero keeps no table of what was marked in PDFs") }); assertEquals(10, r.works)
        // not a Zotero library at all
        val h3 = File(home, "three"); File(h3, "Zotero").mkdirs(); File(h3, "Zotero/zotero.sqlite").writeText("not a database")
        val e3 = try { ZoteroData.read(ZoteroData.places(h3).first(), scratch); null } catch (x: ZoteroData.Unreadable) { x }
        assertNotNull(e3); assertTrue(e3!!.message, e3.message!!.contains("Nothing was read"))
    }

    @Test fun `read again and again, nothing is there twice and nothing changes`() {
        val z = MadeUpZotero(home).build(extra = 300, extraFolders = 30, extraFiles = 60); val s = shelf()
        val first = s.bringIn(read(z).gathered, "2026-12-23T10:00:00Z")
        assertEquals(310, first.added); assertEquals(310, s.size)
        val works = File(home, "library/library.json").readText(); val arranged = File(home, "library/arrangement.json").readText()
        for (n in 1..3) {
            val b = s.bringIn(read(z).gathered, "2026-12-2${3 + n}T10:00:00Z")
            assertEquals("round $n: ${b.words()}", 0, b.added); assertEquals(0, b.updated); assertEquals(0, b.folders); assertEquals(0, b.rearranged); assertEquals(310, b.same); assertNull(b.change)
        }
        assertEquals(310, s.size); assertEquals(works, File(home, "library/library.json").readText()); assertEquals(arranged, File(home, "library/arrangement.json").readText())
        // and a library opened again reads Zotero the same
        val again = shelf(); assertNull(again.bringIn(read(z).gathered, "2026-12-30T10:00:00Z").change)
    }

    /** A library as the window of 2026-12-16 left it: works only, under Zotero's addresses, with the day they were brought in; no folders, no files. */
    private fun oldLibrary(ids: (String) -> String = { uri + it }, extra: String = "") {
        File(home, "library").mkdirs()
        File(home, "library/library.json").writeText("""[
          {"id": "${ids("OKAFOR19")}", "type": "article-journal", "title": "Tidal memory in estuarine sediments", "container-title": "Journal of Coastal Studies", "volume": "12", "issue": "3", "page": "45-67",
           "DOI": "10.5555/jcs.2019.0345", "author": [{"family": "Okafor", "given": "Jane A."}, {"family": "Lindqvist", "given": "Bo"}, {"family": "Marchetti", "given": "Carla"}], "issued": {"date-parts": [[2019, 3, 4]]},
           "custom": {"eureferences": {"added": "2026-12-16T18:00:00Z"}}},
          {"id": "${ids("TANAKA18")}", "type": "book", "title": "The slow archive: Notes on keeping", "publisher": "Harbour Lane Press", "publisher-place": "Leeds", "edition": "2", "ISBN": "9780306406157",
           "author": [{"family": "Tanaka", "given": "Hiro"}], "issued": {"date-parts": [[2018]]}, "custom": {"eureferences": {"added": "2026-12-16T18:00:00Z"}}},
          {"id": "${ids("BRANDT21")}", "type": "chapter", "title": "Ledgers of the shore", "container-title": "Keeping accounts of water", "page": "201-230", "author": [{"family": "Brandt", "given": "Mila"}],
           "issued": {"date-parts": [[2021]]}, "custom": {"eureferences": {"added": "2026-12-16T18:00:00Z"}}}$extra
        ]""")
        File(home, "library/removed.json").writeText("[]")
    }

    @Test fun `a library brought in by an older build gets its folders, files, tags and notes, and no work twice`() {
        val z = MadeUpZotero(home).build(); oldLibrary()
        val s = shelf(); assertEquals(3, s.size); assertTrue(s.arrangement.folders.isEmpty())
        val b = s.bringIn(read(z).gathered, "2026-12-23T10:00:00Z")
        assertEquals(b.words(), 7, b.added); assertEquals(10, s.size); assertEquals(11, b.folders)
        assertEquals(setOf("Thesis / Chapter 2", "Thesis / Chapter 10 / Methods / Sediment cores"), s.foldersOf(uri + "OKAFOR19"))
        assertEquals(2, s.arrangement.of(uri + "OKAFOR19").files.size); assertEquals(1, s.arrangement.of(uri + "OKAFOR19").notes.size); assertEquals(2, s.arrangement.of(uri + "TANAKA18").files.size)
        // the day Zotero added it stands in the place of the day of that first bringing in, and what only Zotero's reading has is there
        assertEquals("2024-02-01T09:00:00Z", s.item(uri + "OKAFOR19")!!.added); assertEquals("J. Coast. Stud.", s.item(uri + "OKAFOR19")!!.csl["container-title-short"])
        // again: nothing
        assertNull(s.bringIn(read(z).gathered, "2026-12-24T10:00:00Z").change); assertEquals(10, s.size)
    }

    @Test fun `works of an old library that stand under other names are known for Zotero's by key, DOI, ISBN, or title with year and first name`() {
        val z = MadeUpZotero(home).build()
        // one under another account's address (the same key), one under a citation key (its DOI), one by its ISBN, one by title, year and name; and one Zotero does not have
        oldLibrary({ k -> when (k) { "OKAFOR19" -> "okafor2019"; "TANAKA18" -> "tanaka-slow"; else -> "http://zotero.org/users/local/aB3dE9fG/items/$k" } },
            """, {"id": "lindqvist2022", "type": "thesis", "title": "Silt and Memory", "author": [{"family": "Lindqvist", "given": "B."}], "issued": {"date-parts": [[2022]]}, "custom": {"eureferences": {"added": "2026-12-16T18:00:00Z"}}},
               {"id": "mine-only", "type": "book", "title": "A book only I have", "author": [{"family": "Self", "given": "My"}], "issued": {"date-parts": [[2001]]}}""")
        val s = shelf(); s.arrange { a -> a.with("okafor2019", About(notes = listOf(Note("n-1", "my own note")))) }
        val b = s.bringIn(read(z).gathered, "2026-12-23T10:00:00Z")
        assertEquals(b.words(), 4, b.adopted); assertEquals(6, b.added); assertEquals(11, s.size)
        // each keeps the id it had (what documents and the other devices know it by) and carries Zotero's address
        fun zotero(id: String) = Json.text(Json.obj(Json.obj(s.item(id)!!.csl["custom"])!!["eureferences"])!!["zotero"])
        assertEquals(uri + "OKAFOR19", zotero("okafor2019")); assertEquals(uri + "TANAKA18", zotero("tanaka-slow")); assertEquals(uri + "THESIS22", zotero("lindqvist2022")); assertEquals(uri + "BRANDT21", zotero("http://zotero.org/users/local/aB3dE9fG/items/BRANDT21"))
        assertNull(s.item(uri + "OKAFOR19")); assertNull(s.item(uri + "TANAKA18"))
        assertEquals(setOf("Thesis / Chapter 2", "Thesis / Chapter 10 / Methods / Sediment cores"), s.foldersOf("okafor2019")); assertEquals(2, s.arrangement.of("okafor2019").files.size)
        assertEquals(listOf("my own note", "The second core is the clear one.\n\n• check depth"), s.arrangement.of("okafor2019").notes.map { it.text })
        // related works point at the works as they are called here
        assertEquals(listOf("tanaka-slow"), s.arrangement.of("okafor2019").related)
        // what Zotero does not have is left as it is, and can be listed
        assertEquals("A book only I have", s.item("mine-only")!!.work.title); assertEquals(listOf("mine-only"), s.notInZotero().map { it.id }); assertEquals(emptyList<String>(), s.goneFromZotero().map { it.id })
        // again, and again after the library is opened anew: nothing twice
        assertNull(s.bringIn(read(z).gathered, "2026-12-24T10:00:00Z").change); assertEquals(11, s.size)
        val s2 = shelf(); val b2 = s2.bringIn(read(z).gathered, "2026-12-25T10:00:00Z"); assertNull(b2.words(), b2.change); assertEquals(0, b2.adopted); assertEquals(11, s2.size)
    }

    @Test fun `what the person changed here stays, what Zotero changed comes, and where both changed a field it is said`() {
        val z = MadeUpZotero(home).build(); val s = shelf(); s.bringIn(read(z).gathered, "2026-12-23T10:00:00Z")
        val id = uri + "OKAFOR19"
        // here: the title put right, the pages changed, the work put into a folder of the person's own and into one of Zotero's, one of Zotero's tags taken off, a file linked
        s.keepCsl(id, s.item(id)!!.csl + ("title" to "Tidal memory in estuarine sediment") + ("page" to "45-68"), "2026-12-23T11:00:00Z")
        val (mine, _) = s.newFolder("To cite"); val zebra = s.arrangement.folders.first { it.name == "Zebra crossings" }.id
        s.arrange { a -> a.each(listOf(id)) { it.copy(folders = it.folders + mine.id + zebra, tags = it.tags.filter { t -> t.name != "tides" } + Tag("mine"), files = it.files + Linked("/somewhere/my copy.pdf")) } }
        s.remove(listOf(uri + "REPORT23"), "2026-12-23T11:05:00Z")
        // there: the volume and the pages changed, a new work, one deleted, a collection renamed, the work taken out of a collection
        z.open().use { c -> z.field(c, z.itemId.getValue("OKAFOR19"), "volume", "13"); z.field(c, z.itemId.getValue("OKAFOR19"), "pages", "45-70")
            z.item(c, "NEWWORK1", "book", mapOf("title" to "A new arrival", "date" to "2026-00-00 2026"), listOf(Triple("author", "Haddad", "Rima")), added = "2026-12-23 12:00:00")
            z.exec(c, "INSERT INTO deletedItems VALUES (?, '2026-12-23 12:00:00')", z.itemId.getValue("THESIS22"))
            z.exec(c, "UPDATE collections SET collectionName = 'Chapter two' WHERE key = 'CHAP0002'"); z.exec(c, "DELETE FROM collectionItems WHERE itemID = ? AND collectionID = ?", z.itemId.getValue("OKAFOR19"), z.collId.getValue("CORE0001")) }
        val b = s.bringIn(read(z).gathered, "2026-12-24T10:00:00Z")
        val o = s.item(id)!!
        assertEquals("Tidal memory in estuarine sediment", o.work.title)      // his, untouched by Zotero
        assertEquals("13", o.work.volume)                                       // Zotero's, untouched by him
        assertEquals("45–68", o.work.pages)                                     // both changed it: his stands
        assertEquals(1, b.keptYours); assertEquals(listOf("“Tidal memory in estuarine sediment”: Pages stays “45-68” as you changed it, Zotero now says “45-70”."), b.yours)
        assertEquals(1, b.added); assertNotNull(s.item(uri + "NEWWORK1"))
        // his own arranging survives the reading; what Zotero took away there goes here; the rename follows
        assertEquals(setOf("To cite", "Zebra crossings", "Thesis / Chapter two"), s.foldersOf(id))
        assertEquals(listOf("sediment", "mine"), s.arrangement.of(id).tags.map { it.name }); assertTrue(s.arrangement.of(id).files.any { it.path == "/somewhere/my copy.pdf" }); assertEquals(3, s.arrangement.of(id).files.size)
        // deleted here: it stays out. Deleted there: it stays here, and is listed as no longer in Zotero
        assertNull(s.item(uri + "REPORT23")); assertEquals(1, b.removedBefore)
        assertNotNull(s.item(uri + "THESIS22")); assertEquals(listOf(uri + "THESIS22"), s.goneFromZotero().map { it.id })
        // Zotero says the same again: nothing more is said, and his fields still stand
        val c = s.bringIn(read(z).gathered, "2026-12-25T10:00:00Z"); assertEquals(1, c.keptYours); assertNull(c.change); assertEquals("45–68", s.item(id)!!.work.pages)
        // he takes Zotero's pages by typing them: no longer a difference
        s.keepCsl(id, s.item(id)!!.csl + ("page" to "45-70"), "2026-12-25T11:00:00Z"); assertEquals(0, s.bringIn(read(z).gathered, "2026-12-26T10:00:00Z").keptYours)
        // back in Zotero: no longer listed
        z.open().use { c2 -> z.exec(c2, "DELETE FROM deletedItems WHERE itemID = ?", z.itemId.getValue("THESIS22")) }
        s.bringIn(read(z).gathered, "2026-12-27T10:00:00Z"); assertEquals(emptyList<String>(), s.goneFromZotero().map { it.id })
        // a reading taken back is taken back whole: the next one finds the same news again
        z.open().use { c3 -> z.field(c3, z.itemId.getValue("TANAKA18"), "edition", "3") }
        val d = s.bringIn(read(z).gathered, "2026-12-28T10:00:00Z"); assertEquals(1, d.updated); s.undo(d.change!!); assertEquals("2", s.item(uri + "TANAKA18")!!.work.edition)
        assertEquals(1, s.bringIn(read(z).gathered, "2026-12-29T10:00:00Z").updated); assertEquals("3", s.item(uri + "TANAKA18")!!.work.edition)
    }

    @Test fun `five thousand works with three hundred collections and three thousand files are read in seconds`() {
        val z = MadeUpZotero(home).build(extra = 5000, extraFolders = 300, extraFiles = 3000)
        var t = System.nanoTime(); val r = read(z); val readMs = (System.nanoTime() - t) / 1_000_000
        assertEquals(5010, r.works); assertEquals(311, r.folders); assertEquals(3008, r.files)
        val s = shelf(); t = System.nanoTime(); val b = s.bringIn(r.gathered, "2026-12-23T10:00:00Z"); val inMs = (System.nanoTime() - t) / 1_000_000
        assertEquals(5010, b.added)
        t = System.nanoTime(); val again = s.bringIn(read(z).gathered, "2026-12-24T10:00:00Z"); val againMs = (System.nanoTime() - t) / 1_000_000
        assertNull(again.change)
        println("ZOTERO-SPEED read ${readMs} ms, first bringing in ${inMs} ms, read and bring in again with nothing new ${againMs} ms (database ${z.database.length() / 1024} KB)")
        assertTrue("reading took $readMs ms", readMs < 20_000); assertTrue("bringing in took $inMs ms", inMs < 20_000)
    }

    /**
     * THE LINE THE TRUST RESTS ON (a walk of 2026-12-24: after a collection was renamed and a work trashed in Zotero,
     * "Read again" said "5009 already here, unchanged." though both were applied). Every kind of change Zotero can make,
     * one at a time: the words name it, the list names the thing, and nothing is ever called unchanged that changed.
     */
    @Test fun `every kind of change in Zotero is said by name when it is read again`() {
        val z = MadeUpZotero(home).build(); val s = shelf()
        val first = s.bringIn(read(z).gathered, "2026-12-23T10:00:00Z")
        assertTrue("a first reading names nothing thing by thing: ${first.details}", first.details.isEmpty()); assertEquals(10, first.added)
        var day = 10
        fun sql(vararg q: String) = z.open().use { c -> c.createStatement().use { st -> for (x in q) st.executeUpdate(x) } }
        fun again(): Shelf.Brought = s.bringIn(read(z).gathered, "2026-12-${++day}T10:00:00Z")
        fun quiet() { val b = again(); assertTrue("after it, nothing: ${b.words()} ${b.details}", Regex("""\d+ already here, unchanged\.""").matches(b.words())); assertNull(b.change); assertFalse(b.news); assertTrue(b.details.isEmpty()) }
        quiet()

        // a collection renamed
        sql("UPDATE collections SET collectionName = 'Chapter 2, rewritten' WHERE key = 'CHAP0002'")
        var b = again()
        assertEquals(1, b.foldersRenamed); assertTrue(b.words(), b.words().startsWith("1 folder renamed, ")); assertTrue(b.words(), b.words().endsWith("10 already here, unchanged."))
        assertEquals(listOf("Folder renamed: “Chapter 2” is now “Chapter 2, rewritten”"), b.details); assertNotNull(b.change)
        assertTrue(s.arrangement.folders.any { it.name == "Chapter 2, rewritten" }); quiet()

        // a collection moved under another, and one moved to the top
        sql("UPDATE collections SET parentCollectionID = ${z.collId.getValue("ZEBR0001")} WHERE key = 'CHAP0002'", "UPDATE collections SET parentCollectionID = NULL WHERE key = 'METH0001'")
        b = again()
        assertEquals(2, b.foldersMoved); assertTrue(b.words(), b.words().startsWith("2 folders moved, "))
        assertEquals(setOf("Folder moved: “Chapter 2, rewritten” is now in “Zebra crossings”", "Folder moved: “Methods” is now at the top"), b.details.toSet())
        assertEquals("Zebra crossings / Chapter 2, rewritten", s.path(s.arrangement.folders.first { it.name == "Chapter 2, rewritten" }.id)); quiet()

        // a collection made
        z.open().use { c -> z.coll(c, "NEWC0001", "Fieldwork 2027", "THESIS01") }
        b = again()
        assertEquals(1, b.folders); assertTrue(b.words(), b.words().startsWith("1 folder added, ")); assertEquals(listOf("Folder added: “Thesis / Fieldwork 2027”"), b.details); quiet()

        // a collection deleted there (its trash, and for good): an empty one goes here too
        sql("INSERT INTO deletedCollections VALUES (${z.collId.getValue("EMPT0001")}, '2026-12-24 00:00:00')", "DELETE FROM collections WHERE key = 'NEWC0001'")
        b = again()
        assertEquals(2, b.foldersGone); assertTrue(b.words(), b.words().startsWith("2 folders no longer in Zotero, gone here too, "))
        assertEquals(setOf("Folder no longer in Zotero, gone here too: “Empty shelf”", "Folder no longer in Zotero, gone here too: “Fieldwork 2027”"), b.details.toSet())
        assertTrue(s.arrangement.folders.none { it.name == "Empty shelf" || it.name == "Fieldwork 2027" }); quiet()

        // one deleted there that holds a work the person put in it here: kept, and said why; the works Zotero had in it are out of it
        val arch = s.arrangement.folders.first { it.name == "archive" }.id
        s.arrange { a -> a.with(uri + "TANAKA18", a.of(uri + "TANAKA18").let { it.copy(folders = it.folders + arch) }) }
        sql("INSERT INTO deletedCollections VALUES (${z.collId.getValue("ARCH0001")}, '2026-12-24 00:00:00')")
        b = again()
        assertEquals(1, b.foldersKept); assertEquals(0, b.foldersGone); assertTrue(b.words(), b.words().contains("1 folder no longer in Zotero, kept here because it is not empty"))
        assertTrue(b.details.toString(), "Folder no longer in Zotero, kept here because it is not empty: “archive”" in b.details)
        assertTrue(arch in s.arrangement.of(uri + "TANAKA18").folders); quiet()

        // a work put in Zotero's trash: it stays here, is listed as gone, and is not "unchanged"
        sql("INSERT INTO deletedItems VALUES (${z.itemId.getValue("THESIS22")}, '2026-12-24 00:00:00')")
        b = again()
        assertEquals(1, b.worksGone); assertEquals("1 work no longer in Zotero, 9 already here, unchanged.", b.words()); assertEquals(listOf("No longer in Zotero: Lindqvist, 2022, Silt and memory"), b.details)
        assertTrue(b.news); assertEquals(listOf(uri + "THESIS22"), s.goneFromZotero().map { it.id }); assertNotNull(s.item(uri + "THESIS22")); quiet()

        // out of the trash again
        sql("DELETE FROM deletedItems WHERE itemID = ${z.itemId.getValue("THESIS22")}")
        b = again()
        assertEquals(1, b.worksBack); assertTrue(b.words(), b.words().startsWith("1 work back in Zotero, ")); assertEquals(listOf("Back in Zotero: Lindqvist, 2022, Silt and memory"), b.details.filter { it.startsWith("Back") })
        assertTrue(s.goneFromZotero().isEmpty()); quiet()

        // a work deleted there for good; kept here as the person's own, it is no longer listed, and counts no longer among Zotero's
        sql("DELETE FROM items WHERE key = 'REPORT23'", "DELETE FROM collectionItems WHERE itemID = ${z.itemId.getValue("REPORT23")}")
        b = again()
        assertEquals(1, b.worksGone); assertEquals(listOf("No longer in Zotero: Marchetti, 2023, The state of the made-up estuary"), b.details)
        s.keepAsMine(setOf(uri + "REPORT23")); assertTrue(s.goneFromZotero().isEmpty()); assertNotNull(s.item(uri + "REPORT23")); assertEquals(setOf(uri + "REPORT23"), shelf().keptAsMine()); quiet()

        // a field changed
        z.open().use { c -> z.field(c, z.itemId.getValue("BRANDT21"), "title", "Ledgers of the shore, revised") }
        b = again()
        assertEquals(1, b.updated); assertTrue(b.words(), b.words().startsWith("1 updated, ")); assertEquals(listOf("Changed in Zotero: Brandt, 2021, Ledgers of the shore, revised"), b.details); quiet()

        // a work added
        z.open().use { c -> z.item(c, "NEWWORK1", "journalArticle", mapOf("title" to "A made-up paper that is new", "date" to "2026-00-00 2026"), listOf(Triple("author", "Haddad", "Ada")), added = "2026-12-24 09:00:00") }
        b = again()
        assertEquals(1, b.added); assertTrue(b.words(), b.words().startsWith("1 work added, ")); assertEquals(listOf("Added: Haddad, 2026, A made-up paper that is new"), b.details); quiet()

        // a work put into a collection, and one taken out of one: each is said, and neither is counted as unchanged
        val before = again().same
        z.open().use { c -> z.put(c, "NEWWORK1", "THESIS01") }; sql("DELETE FROM collectionItems WHERE itemID = ${z.itemId.getValue("BRANDT21")}")
        b = again()
        assertEquals(2, b.rearranged); assertEquals(before - 2, b.same); assertTrue(b.words(), b.words().startsWith("2 works' folders, tags, notes or files brought up to date") || b.words().contains(", 2 works' folders, tags, notes or files brought up to date"))
        assertEquals(setOf("Folders, tags, notes or files brought up to date: Haddad, 2026, A made-up paper that is new", "Folders, tags, notes or files brought up to date: Brandt, 2021, Ledgers of the shore, revised"), b.details.toSet()); quiet()

        // a tag, a note and a file, each on another work
        z.open().use { c -> z.tag(c, "TANAKA18", "new in Zotero", 0); z.note(c, "NOTENEW1", "MARCH20A", "<p>A note made later in Zotero.</p>")
            z.attach(c, "ATTNEW01", "WEBPAGE1", 0, "application/pdf", "storage:Tides.pdf", "Full Text PDF"); z.stored("ATTNEW01", "Tides.pdf", MadeUpZotero.pdf("Tide tables")) }
        b = again()
        assertEquals(b.details.toString(), 3, b.rearranged); assertEquals(3, b.details.size); quiet()
        // and each taken away again
        sql("DELETE FROM itemTags WHERE itemID = ${z.itemId.getValue("TANAKA18")} AND tagID = (SELECT tagID FROM tags WHERE name = 'new in Zotero')", "DELETE FROM itemNotes WHERE itemID = ${z.itemId.getValue("NOTENEW1")}", "DELETE FROM items WHERE key = 'NOTENEW1'",
            "DELETE FROM itemAttachments WHERE itemID = ${z.itemId.getValue("ATTNEW01")}", "DELETE FROM items WHERE key = 'ATTNEW01'")
        b = again()
        assertEquals(b.details.toString(), 3, b.rearranged); assertNotNull(b.change); quiet()

        // a note that stands alone
        z.open().use { c -> z.note(c, "NOTESOL2", null, "<p>A second list of things to read.</p>") }
        b = again()
        assertEquals(1, b.notes); assertTrue(b.words(), b.words().contains("1 note of its own brought in")); quiet()

        // several at once, as the walk did it: every one of them is in the one sentence
        sql("INSERT INTO deletedItems VALUES (${z.itemId.getValue("WEBPAGE1")}, '2026-12-25 00:00:00')", "UPDATE collections SET collectionName = 'Thesis (final)' WHERE key = 'THESIS01'")
        b = again()
        assertTrue(b.words(), b.words().startsWith("1 folder renamed, 1 work no longer in Zotero, ")); assertFalse(b.words(), b.words().contains("Nothing"))
        // taken back, the folder has its old name again, and the reading was never heard: the next one says the same again
        s.undo(b.change!!); assertTrue(s.arrangement.folders.any { it.name == "Thesis" })
        val once = again(); assertEquals(b.words(), once.words())
    }
}
