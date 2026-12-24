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
        assertEquals(1, b.added); assertEquals(2, b.twice); assertEquals(0, b.alreadyHere); assertEquals("1 work added, 2 appeared more than once in the file.", b.words())
        // brought in again later, it is a work the person has
        assertEquals("1 already here, unchanged.", s.bringIn(Shelf.gathered("t.bib", one), now).words())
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
        assertEquals(1, s.bringIn(listOf(zotero("CCCC3333", "Salt and Water")), now).alreadyHere)
        // two volumes of one title in different years are two works
        assertEquals(1, s.bringIn(listOf(zotero("DDDD4444", "Salt and water", 2021)), now).added)
    }

    @Test fun whatThePersonChangedIsTheirs() {
        val s = shelf(); s.bringIn(listOf(zotero("AAAA1111", "Salt")), now)
        val i = s.all().single()
        s.keep(i.id, i.work.copy(title = "Salt, corrected"), now)
        val c = s.all().single()
        assertEquals("Salt, corrected", c.csl["title"]); assertEquals("Kept.", c.csl["abstract"])
        // only the title was touched: the day and the particle are still there
        assertEquals(i.csl["issued"], c.csl["issued"]); assertEquals(i.csl["author"], c.csl["author"])
        assertEquals(1, s.bringIn(listOf(zotero("AAAA1111", "Salt")), now).keptYours)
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
