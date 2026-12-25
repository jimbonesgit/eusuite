package com.eumeter.eureferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** The library of our own, on made-up works. */
class ShelfTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun shelf() = Shelf(tmp.root) { f, t -> f.writeText(t) }
    private val now = "2026-12-15T10:00:00Z"
    private fun zotero(key: String, title: String, year: Int = 2019, more: Map<String, Any?> = emptyMap()) = mapOf<String, Any?>("id" to "http://zotero.org/users/5/items/$key", "type" to "article-journal", "title" to title,
        "author" to listOf(mapOf("family" to "Berg", "given" to "Ada", "non-dropping-particle" to "van den")), "issued" to mapOf("date-parts" to listOf(listOf(year.toDouble(), 3.0, 4.0))), "abstract" to "Kept.") + more

    @Test fun aSearchFindsInsideWordsAndAPhraseInQuotes() {
        val p = Placed(zotero("AAAA1111", "Tidal memory in estuarine sediments"), CslJson.sourced(listOf(zotero("AAAA1111", "Tidal memory in estuarine sediments"))).first().first, About())
        assertTrue(p.says(Placed.split("tidal")) && p.says(Placed.split("stuarin")) && p.says(Placed.split("memory tidal")))
        assertTrue("a single letter must begin a word", p.says(Placed.split("t")) && !p.says(Placed.split("x")))
        assertEquals(listOf("sediments", "tidal memory"), Placed.split("\"Tidal memory\" sediments")); assertEquals(listOf("tidal memory"), Placed.split("“Tidal memory”"))
        assertTrue(p.says(Placed.split("\"tidal memory\""))); assertFalse("a phrase is those words in that order", p.says(Placed.split("\"memory tidal\"")))
        assertTrue(p.starts(Placed.split("tid mem"))); assertFalse(p.starts(Placed.split("stuarin")))
    }

    @Test fun aFileThatBroughtNothingSaysWhyAndAWorkTwiceInOneFileIsSaidAsThat() {
        assertEquals("“a.bib” is empty.", Shelf.whyNothing("a.bib", "  \n"))
        assertEquals("“cut.bib” does not read as BibTeX: the entry that begins at line 3 is never closed (the file stops at line 5).", Shelf.whyNothing("cut.bib", "% made up\n\n@article{k,\n  title = {Mud},\n  author = {Berg"))
        assertTrue(Shelf.whyNothing("x.bib", "no entry here")!!.contains("no entry was found")); assertTrue(Shelf.whyNothing("x.json", "{\"a\": 1}")!!.contains("reads as JSON but not as a library"))
        assertTrue(Shelf.whyNothing("", "just some words")!!.startsWith("No reference was recognised in it"))
        val one = "@article{k1,\n  title = {Mud and silt in the made-up estuary},\n  author = {Berg, Ada},\n  year = {2019}\n}\n"
        val s = shelf(); val b = s.bringIn(Shelf.gathered("t.bib", one + one.replace("k1", "k2") + one), now)
        assertEquals(2, b.added); assertEquals(1, b.twice); assertEquals(0, b.alreadyHere)
        // the very same entry again is taken once; the same words under another key are a work of their own, for Duplicates to show
        assertTrue(b.words(), b.words().startsWith("2 works added, 1 of them kept apart because it may be a work you have (see Duplicates), 1 appeared more than once in the file")); assertTrue(Doubles.groups(s.placed()).single().sure)
        // brought in again later, it is a work the person has
        assertEquals("1 already here, unchanged.", s.bringIn(Shelf.gathered("t.bib", one), now).words())
    }

    // ── the third reader: what a file could not give is said, in every format ──

    private fun bib(k: String, title: String, close: Boolean = true) = "@article{$k,\n  title = {$title},\n  author = {Berg, Ada},\n  year = {2019}\n" + (if (close) "}\n" else "\n")

    @Test fun aBibWithABrokenEntryBringsTheRestAndSaysWhichCouldNotBeRead() {
        // five entries, the third never closes its brace: the two after it are read all the same, and the third is said with its line
        val text = bib("a", "Mud of the made-up estuary") + bib("b", "Silt of the made-up estuary") + bib("c", "Broken of the made-up estuary", close = false) + bib("d", "Reed beds of the made-up estuary") + bib("e", "Tide of the made-up estuary")
        val g = Shelf.gathered("five.bib", text)
        assertEquals(listOf("a", "b", "d", "e"), g.works.map { it.key }); assertEquals(1, g.unread); assertEquals(listOf(11), BibTex.unreadLines(text))
        assertTrue(g.left.single(), g.left.single().startsWith("1 entry could not be read: the one that begins at line 11 is never closed"))
        val b = shelf().bringIn(g, now); assertEquals("4 works added, 1 entry could not be read.", b.words()); assertEquals(g.left, b.left)
        // a } missing inside a field closes the entry with the next one's brace: that one is not swallowed
        val inner = bib("a", "Mud of the made-up estuary") + "@article{c,\n  title = {Broken of the made-up estuary,\n  year = {2019}\n}\n" + bib("d", "Salt of the made-up estuary")
        Shelf.gathered("inner.bib", inner).let { assertEquals(listOf("a", "d"), it.works.map { w -> w.key }); assertEquals(1, it.unread) }
        // the last entry cut off: the ones before it come, and it is said
        Shelf.gathered("cut.bib", bib("a", "Mud of the made-up estuary") + bib("c", "Cut of the made-up estuary", close = false)).let { assertEquals(1, it.works.size); assertEquals(1, it.unread) }
        // a whole file is said nothing of
        Shelf.gathered("whole.bib", bib("a", "Mud of the made-up estuary") + "@comment{jabref-meta: x}\n" + bib("b", "Silt of the made-up estuary")).let { assertEquals(2, it.works.size); assertEquals(0, it.unread); assertTrue(it.left.isEmpty()) }
    }

    @Test fun aCutRisAListWithWhatIsNoWorkAndLinesThatAreNoReferenceAreSaid() {
        val ris = "TY  - JOUR\nAU  - Berg, Ada\nTI  - Mud of the made-up estuary\nPY  - 2019\nER  - \nTY  - JOUR\nAU  - Berg, Ada\nTI  - Silt of the made-up estuary\nPY  - 2020\nER  - \nTY  - JOUR\nAU  - Berg, Ada\nTI  - Half a ti"
        val g = Shelf.gathered("cut.ris", ris)
        assertEquals(3, g.works.size); assertTrue(g.left.single(), g.left.single().startsWith("The last entry (it begins at line 11) has no end (ER)"))
        assertTrue(Shelf.gathered("ok.ris", ris.substringBeforeLast("TY  -")).left.isEmpty())
        // two entries run together: the first has no ER
        assertTrue(Shelf.gathered("run.ris", "TY  - JOUR\nTI  - Mud of the made-up estuary\nTY  - JOUR\nTI  - Silt of the made-up estuary\nER  - \n").left.single().contains("begins at line 1 has no end"))
        // CSL-JSON: what stands in the list and is no work
        val j = Shelf.gathered("l.json", """[{"id": "a", "type": "book", "title": "Mud of the made-up estuary"}, "not a work", 7]""")
        assertEquals(1, j.works.size); assertEquals(2, j.unread); assertTrue(j.left.single().startsWith("2 entries of the list are not works"))
        // a pasted list: the lines that are no reference
        val t = Shelf.gathered("", "Berg, A. (2019). Mud of the made-up estuary. Journal of Made-up Things, 3, 1-9.\nthis line is only some words with nothing of a reference in it\n")
        assertEquals(1, t.works.size); assertEquals(1, t.unread); assertTrue(t.left.single().startsWith("1 line was not recognised as a reference"))
    }

    @Test fun aFileThatIsNotUtf8IsReadAsWindowsWroteItAndSaidAndWhatIsNoTextIsRefused() {
        val text = "@article{l,\n  title = {Études sur la marée à Saint-Malo},\n  author = {Lefèvre, Zoë},\n  year = {1998}\n}\n"
        val plain = FileText.read(text.toByteArray(Charsets.UTF_8), "u.bib"); assertEquals(text, plain.text); assertNull(plain.said)
        assertEquals(text, FileText.read(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + text.toByteArray(Charsets.UTF_8), "bom.bib").text)
        assertEquals(text, FileText.read(byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + text.toByteArray(Charsets.UTF_16LE), "w.bib").text)
        val latin = FileText.read(text.toByteArray(Charsets.ISO_8859_1), "latin.bib")
        assertEquals(text, latin.text); assertTrue(latin.said!!, latin.said!!.startsWith("“latin.bib” is not written in UTF-8: it was read as Windows-1252"))
        // Windows' own quotes and dash, which Latin-1 has not
        assertEquals("“Mud” – it’s here", FileText.read("“Mud” – it’s here".toByteArray(charset("windows-1252")), "q.bib").text)
        assertEquals("Lefèvre", Shelf.gathered("latin.bib", latin.text).works.single().let { CslJson.sourced(listOf(it.csl)).first().first.authors[0].family })
        try { FileText.read(byteArrayOf(0x50, 0x4B, 3, 4, 0, 0, 0, 0, 1, 2), "a.zip"); fail("a file that is no text was read") } catch (e: FileText.NotText) { assertTrue(e.message!!.startsWith("“a.zip” is not a text file")) }
    }

    @Test fun theLibrarysOwnFileCarriesTheDayEachWorkWasAdded() {
        val s = shelf(); s.bringIn(listOf(zotero("AAAA1111", "Salt")), "2024-03-01T09:00:00Z"); s.bringIn(listOf(zotero("BBBB2222", "Tides")), "2025-07-09T09:00:00Z")
        val file = s.export(Out.EVERYTHING); assertTrue("the file says when", file.contains("2024-03-01T09:00:00Z") && file.contains("2025-07-09T09:00:00Z"))
        val other = Shelf(tmp.newFolder("phone")) { f, t -> f.writeText(t) }; other.bringIn(Shelf.gathered("library.json", file), now)
        assertEquals(mapOf("Salt" to "2024-03-01T09:00:00Z", "Tides" to "2025-07-09T09:00:00Z"), other.all().associate { it.work.title to it.added })
        // the file for other programs carries nothing of ours
        assertFalse(s.export(Out.CSL).contains("2024-03-01T09:00:00Z"))
    }

    @Test fun theDatabasesWordsAreSaidWithoutItsCodeAndAWorksLabelHasNoLongDash() {
        assertEquals("file is not a database", ZoteroData.plain(java.sql.SQLException("[SQLITE_NOTADB] File opened that is not a database file (file is not a database)")))
        assertEquals("no such table: items", ZoteroData.plain(java.sql.SQLException("[SQLITE_ERROR] SQL error or missing database (no such table: items)")))
        assertEquals("disk is full", ZoteroData.plain(java.sql.SQLException("disk is full")))
        assertFalse(CslJson.sourced(listOf(zotero("AAAA1111", "Salt"))).first().first.label().contains("—"))
    }

    @Test fun whatComesInIsKeptWholeAndReadBack() {
        val b = shelf().bringIn(listOf(zotero("AAAA1111", "Salt"), zotero("BBBB2222", "Tides"), mapOf("id" to "n", "type" to "document")), now)
        assertEquals(2, b.added); assertEquals(1, b.notWorks)
        val s = shelf()
        assertEquals(listOf("Tides", "Salt"), s.all().map { it.work.title })
        assertEquals("Kept.", s.all()[0].csl["abstract"]); assertEquals(now, s.all()[0].added)
        // the file is plain CSL-JSON
        assertEquals(2, CslJson.parse(File(tmp.root, "library.json").readText()).size)
    }

    @Test fun bringingInAgainUpdatesAndNeverDoubles() {
        val s = shelf(); s.bringIn(listOf(zotero("AAAA1111", "Salt")), now)
        assertEquals(1, s.bringIn(listOf(zotero("AAAA1111", "Salt")), "later").same)
        assertEquals(1, s.bringIn(listOf(zotero("AAAA1111", "Salt and water")), "later").updated)
        assertEquals("Salt and water", s.all().single().work.title); assertEquals(now, s.all().single().added)
        // the same work under another id (a file exported elsewhere)
        assertEquals(1, s.bringIn(listOf(zotero("", "Salt and Water") + ("id" to "berg2019")), now).alreadyHere)
        // two volumes of one title in different years are two works
        assertEquals(1, s.bringIn(listOf(zotero("DDDD4444", "Salt and water", 2021)), now).added)
        // and two items of Zotero's are two works whatever they share: Duplicates shows them
        assertEquals(1, s.bringIn(listOf(zotero("CCCC3333", "Salt and Water")), now).added); assertEquals(3, s.size)
    }

    @Test fun whatThePersonChangedIsTheirs() {
        val s = shelf(); s.bringIn(listOf(zotero("AAAA1111", "Salt")), now)
        val i = s.all().single()
        s.keep(i.id, i.work.copy(title = "Salt, corrected"), now)
        val c = s.all().single()
        assertEquals("Salt, corrected", c.csl["title"]); assertEquals("Kept.", c.csl["abstract"])
        // only the title was touched: the day and the particle are still there
        assertEquals(i.csl["issued"], c.csl["issued"]); assertEquals(i.csl["author"], c.csl["author"])
        // Zotero's file says what it said before: nothing is news. When it says something new of the same field, theirs stands and is said
        assertEquals(1, s.bringIn(listOf(zotero("AAAA1111", "Salt")), now).same)
        assertEquals(1, s.bringIn(listOf(zotero("AAAA1111", "Salt and tides")), now).keptYours)
        assertEquals("Salt, corrected", shelf().all().single().work.title)
    }

    @Test fun whatWasDeletedStaysDeletedUntilAsked() {
        val s = shelf(); val both = listOf(zotero("AAAA1111", "Salt"), zotero("BBBB2222", "Tides")); s.bringIn(both, now)
        val before = s.remove(listOf(both[0]["id"] as String))
        assertEquals(1, shelf().size); assertEquals(1, shelf().bringIn(both, now).removedBefore)
        s.putBack(before); assertEquals(listOf("Tides", "Salt"), shelf().all().map { it.work.title }); assertEquals(0, shelf().bringIn(both, now).removedBefore)
        s.remove(listOf(both[0]["id"] as String)); assertEquals(1, s.bringIn(both, now, again = true).added)
    }

    @Test fun aTypedWorkGetsAnIdOfOursAndTwoAlikeAreTwo() {
        val s = shelf(); val w = Work(type = "book", authors = listOf(Person("Tanaka", "Hiro")), year = 2018, title = "The slow archive")
        val a = s.keep(null, w, now); val b = s.keep(null, w, now)
        assertTrue(a.id.startsWith("eureferences/")); assertFalse(a.id == b.id); assertEquals(2, shelf().size); assertFalse(a.edited)
        assertEquals(w.title, s.library().source(s.library().works()[0])!!["title"])
    }

    @Test fun aDamagedLibraryIsNeverWrittenOver() {
        File(tmp.root, "library.json").writeText("[{\"id\":\"a\",")
        try { shelf(); fail() } catch (e: Shelf.Damaged) { }
        File(tmp.root, "library.json").writeText("[{\"id\":\"a\",\"title\":\"x\"},{\"id\":\"a\",\"title\":\"y\"}]")
        try { shelf(); fail() } catch (e: Shelf.Damaged) { }
        assertEquals("[{\"id\":\"a\",\"title\":\"x\"},{\"id\":\"a\",\"title\":\"y\"}]", File(tmp.root, "library.json").readText())
    }

    @Test fun exportsAreReadByOthers() {
        val s = shelf(); s.bringIn(listOf(zotero("AAAA1111", "Salt", more = mapOf("custom" to mapOf("x" to 1.0)))), now)
        val json = CslJson.items(s.export("a.json")).single() as Map<*, *>
        assertEquals(mapOf("x" to 1.0), json["custom"]); assertEquals("Kept.", json["abstract"])
        val bib = BibTex.parse(s.export("a.bib")).single(); assertEquals("Salt", bib.title); assertFalse("zotero.org" in bib.key)
        assertNull(s.item("nothing"))
    }

    @Test fun `a file or pasted text of any kind gives items`() {
        assertEquals(7, Shelf.itemsOf("mine.bib", Samples.BIB).size)
        assertEquals("okafor2019", Json.text(Shelf.itemsOf("", Samples.BIB)[0]["id"]))
        assertEquals(1, Shelf.itemsOf("", "[{\"id\": \"x\", \"type\": \"book\", \"title\": \"T\", \"abstract\": \"kept\"}]").also { assertEquals("kept", it[0]["abstract"]) }.size)
        assertEquals("Ris title", Json.text(Shelf.itemsOf("", "TY  - BOOK\nTI  - Ris title\nAU  - Abe, Bo\nER  - \n")[0]["title"]))
        val typed = Shelf.itemsOf("", "[1] Okafor, J. A. (2019). Tidal memory in estuarine sediments. Journal of Coastal Studies, 12(3), 45–67.\n\nTanaka, H. (2018). The slow archive: Notes on keeping (2nd ed.). Harbour Lane Press.\n")
        assertEquals(listOf("Tidal memory in estuarine sediments", "The slow archive: Notes on keeping"), typed.map { Json.text(it["title"]) })
        assertEquals(null, typed[0]["id"])
        assertEquals(0, Shelf.itemsOf("", "hello there, nothing to see in this line").size)
    }
}
