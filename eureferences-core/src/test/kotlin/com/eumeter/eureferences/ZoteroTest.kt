package com.eumeter.eureferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

/**
 * The live Zotero library, without Zotero: every answer here is a fixture written by hand in the shape of
 * Zotero's local API (`format=csljson`: {"items": [ … ]} and a Total-Results header). No test opens a connection
 * to anything, and the works are invented.
 */
class ZoteroTest {
    private fun item(n: Int) = """{"id": "http://zotero.org/users/local/aB3dE9fG/items/ITEM${n.toString().padStart(4, '0')}", "type": "article-journal",
        "title": "Invented paper number $n", "container-title": "Journal of Fixtures", "volume": "$n", "page": "1-9",
        "author": [{"family": "Author$n", "given": "Ada"}], "issued": {"date-parts": [[${2000 + n % 20}]]}}"""

    private val okafor = """{"id": "http://zotero.org/users/local/aB3dE9fG/items/QRST2345", "type": "article-journal", "citation-key": "okafor2019",
        "title": "Tidal memory in estuarine sediments", "container-title": "Journal of Coastal Studies", "volume": "12", "issue": "3", "page": "45-67",
        "DOI": "10.5555/jcs.2019.0345", "author": [{"family": "Okafor", "given": "Jane A."}, {"family": "Lindqvist", "given": "Bo"}, {"family": "Marchetti", "given": "Carla"}],
        "issued": {"date-parts": [[2019, 3]]}}"""
    private val tanaka = """{"id": "http://zotero.org/users/local/aB3dE9fG/items/ABCD2345", "type": "book", "title": "The slow archive: Notes on keeping",
        "publisher": "Harbour Lane Press", "publisher-place": "Leeds", "edition": "2", "author": [{"family": "Tanaka", "given": "Hiro"}], "issued": {"date-parts": [[2018]]}}"""
    // a note standing alone at the top level: Zotero has nothing to cite in it
    private val note = """{"id": "http://zotero.org/users/local/aB3dE9fG/items/NOTE0001", "type": "document"}"""

    /** A pretend Zotero holding [items], answering pages as the API does. */
    private class Pretend(val items: List<String>, val sendTotal: Boolean = true) : ZoteroFetch {
        val asked = ArrayList<String>()
        override fun get(address: String): ZoteroAnswer? {
            asked += address
            assertTrue(address, address.startsWith("http://localhost:23119/api/users/0/items/top?"))
            val q = address.substringAfter('?').split('&').associate { it.substringBefore('=') to it.substringAfter('=') }
            val start = q["start"]?.toInt() ?: 0
            val limit = q["limit"]!!.toInt()
            val page = items.drop(start).take(limit)
            return ZoteroAnswer(200, """{"items": [${page.joinToString(",")}]}""", if (sendTotal) items.size else null)
        }
    }

    @Test fun `a library is read from the local API and answers like any other`() {
        val zotero = Pretend(listOf(okafor, tanaka, note))
        val lib = ZoteroLibrary.open(zotero)
        assertEquals(listOf("http://localhost:23119/api/users/0/items/top?format=json&include=csljson&sort=dateAdded&direction=asc&limit=100&start=0&v=3"), zotero.asked)
        assertEquals(2, lib.works().size)
        assertEquals("Okafor", lib.byKey("okafor2019")!!.authors[0].family)
        assertEquals(2019, lib.byDoi("https://doi.org/10.5555/JCS.2019.0345")!!.year)
        assertEquals("book", lib.search("slow archive tanaka").single().type)
        // an item with no citation key keeps Zotero's own address for it, and is also found by the item key at its end
        assertEquals("http://zotero.org/users/local/aB3dE9fG/items/ABCD2345", lib.search("tanaka").single().key)
        assertEquals("Tanaka", lib.byKey("abcd2345")!!.authors[0].family)
        assertNull(lib.byKey("nobody1999"))
        // and it is a library like any other to the rest of the program
        val text = "Sediment remembers [@okafor2019], says Tanaka (2018).\n"
        val out = Corrections.apply(text, Corrections.propose(text, lib, Style.APA7))
        assertTrue(out, out.startsWith("Sediment remembers (Okafor et al., 2019), says Tanaka (2018).\n"))
        assertTrue(out, out.contains("Tanaka, H. (2018). The slow archive: Notes on keeping (2nd ed.). Harbour Lane Press."))
    }

    @Test fun `the shapes a real Zotero answers in`() {
        // Zotero 10's local API: the CSL is text holding a list of one, and an item with a citation key has lost its address
        fun envelope(key: String, csl: String, type: String = "user") = """{"key": "$key", "version": 3, "library": {"type": "$type", "id": 123}, "csljson": $csl}"""
        val text = Json.write(tanaka.replace("http://zotero.org/users/local/aB3dE9fG/items/ABCD2345", "tanakaArchive").let { "[$it]" })
        val body = "[" + listOf(envelope("ABCD2345", text), envelope("QRST2345", okafor.replace("users/local/aB3dE9fG", "users/123")), envelope("GRPX2345", text.replace("slow archive", "group archive"), "group"), envelope("EMPT2345", "null")).joinToString(",") + "]"
        val lib = ZoteroLibrary.open { ZoteroAnswer(200, body, 4) }
        assertEquals(3, lib.works().size)
        val w = lib.works()[0]
        assertEquals("tanakaArchive", w.key)
        assertEquals("http://zotero.org/users/123/items/ABCD2345", ZoteroAddress.of(w, lib.source(w)))
        assertEquals("http://zotero.org/users/123/items/QRST2345", Json.text(lib.source(lib.byKey("okafor2019")!!)!!["id"]))
        assertEquals("Tanaka", lib.byKey("GRPX2345")!!.authors[0].family)
        assertTrue(lib.works().any { Json.text(lib.source(it)!!["id"]) == "http://zotero.org/groups/123/items/GRPX2345" })
    }

    @Test fun `a long library is read page by page, to the count Zotero gives`() {
        val zotero = Pretend((1..250).map(::item))
        val lib = ZoteroLibrary.open(zotero)
        assertEquals(250, lib.works().size)
        assertEquals(listOf("0", "100", "200"), zotero.asked.map { it.substringAfter("start=").substringBefore('&') })
        assertEquals("Author250", lib.works().last().authors[0].family)
        // exactly two full pages: the count says there is no third to ask for
        val even = Pretend((1..200).map(::item))
        assertEquals(200, ZoteroLibrary.open(even).works().size)
        assertEquals(2, even.asked.size)
    }

    @Test fun `without a count, pages are read until one comes back short`() {
        val zotero = Pretend((1..130).map(::item), sendTotal = false)
        assertEquals(130, ZoteroLibrary.open(zotero).works().size)
        assertEquals(2, zotero.asked.size)
        val even = Pretend((1..200).map(::item), sendTotal = false)
        assertEquals(200, ZoteroLibrary.open(even).works().size)
        // the third page comes back empty, and that ends it
        assertEquals(3, even.asked.size)
        assertEquals(0, ZoteroLibrary.open(Pretend(emptyList())).works().size)
    }

    private fun why(fetch: ZoteroFetch): ZoteroUnavailable =
        try { ZoteroLibrary.open(fetch); throw AssertionError("opened") } catch (e: ZoteroUnavailable) { e }

    @Test fun `Zotero not running, the switch off, an old Zotero, a broken answer - each said plainly`() {
        val closed = why { null }
        assertEquals(ZoteroUnavailable.Why.NOT_RUNNING, closed.why)
        assertTrue(closed.message, closed.message!!.contains("Zotero is not running") && closed.message!!.contains("Open Zotero"))
        val off = why { ZoteroAnswer(403, "Local API is not enabled") }
        assertEquals(ZoteroUnavailable.Why.NOT_ALLOWED, off.why)
        assertTrue(off.message, off.message!!.contains("Allow other applications on this computer to communicate with Zotero"))
        assertEquals(ZoteroUnavailable.Why.NO_LOCAL_API, why { ZoteroAnswer(404, "No endpoint found") }.why)
        assertEquals(ZoteroUnavailable.Why.UNEXPECTED, why { ZoteroAnswer(500, "") }.why)
        assertEquals(ZoteroUnavailable.Why.UNEXPECTED, why { ZoteroAnswer(200, "<html>not json</html>") }.why)
        assertEquals(ZoteroUnavailable.Why.UNEXPECTED, why { throw java.io.IOException("reset") }.why)
        // the question euoffice asks, without reading the library
        assertEquals(ZoteroUnavailable.Why.NOT_ALLOWED, ZoteroLibrary.unavailable { ZoteroAnswer(403, "") }!!.why)
        assertNull(ZoteroLibrary.unavailable { address -> assertEquals("http://localhost:23119/api/users/0/items/top?limit=1&v=3", address); ZoteroAnswer(200, "[]") })
    }

    @Test fun `refresh reads again, and keeps what it had when Zotero has gone`() {
        var items = listOf(okafor)
        var up = true
        val lib = ZoteroLibrary.open { address -> if (up) Pretend(items).get(address) else null }
        assertEquals(1, lib.works().size)
        items = listOf(okafor, tanaka)
        lib.refresh()
        assertEquals(2, lib.works().size)
        up = false
        try { lib.refresh(); fail("refreshed from nothing") } catch (e: ZoteroUnavailable) { assertEquals(ZoteroUnavailable.Why.NOT_RUNNING, e.why) }
        assertEquals(2, lib.works().size)
        assertNotNull(lib.byKey("ABCD2345"))
    }

    @Test fun `the real fetch refuses any address but Zotero's own on this computer`() {
        // (refused before any connection is made: nothing is opened by this test)
        for (bad in listOf("https://api.zotero.org/users/0/items", "http://localhost:23119/connector/ping", "http://example.org/api/", "http://localhost:23119.example.org/api/")) {
            try { ZoteroLocal.get(bad); fail("asked $bad") } catch (e: IllegalArgumentException) { /* refused, as it should be */ }
        }
    }

    // ---- the terminal check ----

    private fun textFile(body: String): String = File.createTempFile("eureferences-check", ".txt").apply { deleteOnExit(); writeText(body) }.path
    private val never = ZoteroFetch { throw AssertionError("the check asked Zotero ($it) without being told to") }

    @Test fun `the check only goes to Zotero when --zotero is passed`() {
        val doc = textFile("Sediment remembers [@okafor2019].\n")
        // no library, a library file, every other option: Zotero is never asked
        assertEquals(0, runCheck(arrayOf(doc), never).code)
        assertEquals(0, runCheck(arrayOf(doc, "--style=ieee", "--numbers=round", "--entries"), never).code)
        val bib = File.createTempFile("eureferences-lib", ".bib").apply { deleteOnExit(); writeText(Samples.BIB) }.path
        val fromFile = runCheck(arrayOf(doc, bib), never)
        assertTrue(fromFile.out, fromFile.out.contains("Library: 7 works."))

        val zotero = Pretend(listOf(okafor, tanaka))
        val live = runCheck(arrayOf(doc, "--zotero"), zotero)
        assertEquals(0, live.code)
        assertEquals(1, zotero.asked.size)
        assertTrue(live.out, live.out.contains("Zotero library: 2 works. Proposed corrections in APA 7 style"))
        assertTrue(live.out, live.out.contains("→  (Okafor et al., 2019)"))
    }

    @Test fun `the check says why Zotero could not be read, and what was mistyped`() {
        val doc = textFile("Sediment remembers [@okafor2019].\n")
        val off = runCheck(arrayOf(doc, "--zotero")) { ZoteroAnswer(403, "") }
        assertEquals(1, off.code); assertEquals("", off.out)
        assertTrue(off.err, off.err.contains("Allow other applications"))
        assertTrue(runCheck(arrayOf(doc, "--zotero")) { null }.err.contains("Zotero is not running"))
        // a library file and --zotero together, an unknown option, an unknown style: refused before anything is read or asked
        assertEquals(2, runCheck(arrayOf(doc, "lib.bib", "--zotero"), never).code)
        assertEquals(2, runCheck(arrayOf(doc, "--zotero=yes"), never).code)
        assertEquals(2, runCheck(arrayOf(doc, "--style=oscola"), never).code)
        assertEquals(2, runCheck(arrayOf(doc, "--numbers=roman"), never).code)
        assertEquals(2, runCheck(arrayOf<String>(), never).code)
        assertFalse(runCheck(arrayOf(doc), never).out.contains("Proposed corrections"))
    }
}
