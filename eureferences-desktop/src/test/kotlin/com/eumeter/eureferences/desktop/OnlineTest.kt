package com.eumeter.eureferences.desktop

import com.eumeter.eureferences.CrossrefSource
import com.eumeter.eureferences.RecordSource
import com.eumeter.eureferences.ZoteroFetch
import com.eumeter.eureferences.shared.Side
import com.eumeter.eureferences.shared.Store
import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.Executor

/**
 * "Check online" against a STAND-IN ON THIS COMPUTER (127.0.0.1) that answers in the shape of Crossref's REST API with
 * made-up records. No test here, or anywhere, asks the real Crossref or any other public service.
 */
class OnlineTest {
    @get:Rule val tmp = TemporaryFolder()
    private val now = Executor { it.run() }
    private lateinit var server: HttpServer
    private lateinit var base: String
    /** Every request the stand-in got: its address as asked, and its headers. */
    private val got = ArrayList<Pair<String, Map<String, List<String>>>>()
    private var down = false

    private val record = """{"DOI": "10.5555/jcs.2019.0345", "type": "journal-article", "publisher": "Coastal Studies Society",
        "title": ["Tidal memory in estuarine sediments"], "container-title": ["Journal of Coastal Studies"], "volume": "12", "issue": "3", "page": "45-67",
        "author": [{"given": "Jane A.", "family": "Okafor"}, {"given": "Bo", "family": "Lindqvist"}, {"given": "Carla", "family": "Marchetti"}],
        "published-print": {"date-parts": [[2019, 3]]}}"""
    private val book = """{"DOI": "10.5555/hlp.2018.77", "type": "book", "publisher": "Harbour Lane Press", "title": ["Archives of salt"],
        "author": [{"given": "Mireille", "family": "Dubois"}], "issued": {"date-parts": [[2018]]}}"""

    @Before fun start() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/works") { x ->
            synchronized(got) { got += x.requestURI.toString() to x.requestHeaders.toMap() }
            val path = x.requestURI.path; val q = x.requestURI.rawQuery.orEmpty()
            val (code, body) = when {
                down -> 503 to "busy"
                path == "/works/10.5555/jcs.2019.0345" -> 200 to """{"status": "ok", "message-type": "work", "message": $record}"""
                path == "/works" && q.contains("Archives%20of%20salt") -> 200 to """{"status": "ok", "message-type": "work-list", "message": {"items": [$book]}}"""
                path == "/works" -> 200 to """{"status": "ok", "message-type": "work-list", "message": {"items": []}}"""
                else -> 404 to "Resource not found."
            }
            val bytes = body.toByteArray(); x.sendResponseHeaders(code, bytes.size.toLong()); x.responseBody.use { it.write(bytes) }
        }
        server.start(); base = "http://127.0.0.1:${server.address.port}/works"
    }
    @After fun stop() { server.stop(0) }

    private fun side(records: List<RecordSource>) = object : Side {
        override fun pickFiles(title: String, several: Boolean, done: (List<File>) -> Unit) = done(emptyList())
        override fun saveFile(title: String, suggested: File, done: (File?) -> Unit) = done(null)
        override fun copy(plain: String, html: String?) {}
        override fun open(address: String) {}
        override val records = records
        override fun worker(name: String) = now
        override fun pause() {}
    }
    private val never = ZoteroFetch { throw AssertionError("asked $it") }
    private val bib = """
        @article{okafor2018, author = {Okafor, Jane A. and Lindqvist, Bo and Marchetti, Carla}, title = {Tidal memory in estuarine sediments}, journal = {Journal of Coastal Studies}, year = {2018}, volume = {12}, number = {3}, pages = {45--47}, doi = {10.5555/JCS.2019.0345}, note = {read twice}}
        @book{dubois2018, author = {Dubois, Mireille}, title = {Archives of salt}, year = {2018}, publisher = {Harbour Lane Press}}
        @book{tanaka2011, author = {Tanaka, Yuki}, title = {A book no record has}, year = {2011}}
    """.trimIndent()
    private fun store(records: List<RecordSource>) = Store(File(tmp.root, "data"), side(records), now, now, never).also { it.fromText(bib); it.brought = null }
    private fun Screen.says(part: String) = words().any { it.first.contains(part) }

    @Test fun `nothing is sent before Ask, what is sent is what was shown, and a field is changed only when taken`() {
        val st = store(listOf(CrossrefSource(base)))
        val okafor = st.rows.first { it.work.title.startsWith("Tidal") }
        Screen(st, 1280, 900).use {
            pump(); press("Tidal memory in estuarine sediments"); pump()
            val o = at("More", words().count { it.first == "More" } - 1); click(o.x, o.y)
            press("Check online…"); pump()
            // the page before anything leaves: to whom, what, the very addresses
            assertTrue(has("Nothing has been sent yet.")); assertTrue(says("Crossref, at 127.0.0.1:${server.address.port}")); assertTrue(says("No name, no account, no cookie"))
            val shown = words().map { it.first }.filter { it.startsWith(base) }
            assertEquals(listOf("$base/10.5555/jcs.2019.0345", "$base?query.bibliographic=Tidal%20memory%20in%20estuarine%20sediments&query.author=Okafor&filter=from-pub-date:2018,until-pub-date:2018&rows=5"), shown)
            assertEquals("opening the page asked no one", 0, got.size); shot("60-online-before")
            press("Ask Crossref"); pump()
            // one request, the first address shown, and nothing with it that names the person
            assertEquals(listOf("/works/10.5555/jcs.2019.0345"), got.map { it.first })
            val h = got[0].second.mapKeys { it.key.lowercase() }
            assertEquals(listOf("eureferences"), h["user-agent"]); for (k in listOf("cookie", "authorization", "referer", "from")) assertNull(k, h[k])
            assertTrue(says("Sent: $base/10.5555/jcs.2019.0345"))
            // field by field: the year and the pages differ, and nothing has changed yet
            assertTrue(has("Year: year differs")); assertTrue(has("Yours: 2018")); assertTrue(has("The record: 2019")); assertTrue(has("Pages: pages differs")); assertTrue(has("The record: 45–67"))
            assertEquals(2018, st.row(okafor.id)!!.work.year); shot("61-online-answer")
            press("Take it"); pump()
            val w = st.row(okafor.id)!!.work; assertEquals(2019, w.year); assertEquals("only the field taken", "45–47", w.pages.replace("-", "–").replace("––", "–"))
            assertEquals("what the form does not show stays", "read twice", st.row(okafor.id)!!.item.csl["note"])
            assertFalse(has("Year: year differs")); assertTrue(has("Pages: pages differs")); assertEquals("taking a field asks no one", 1, got.size)
            press("Take it"); pump(); assertTrue(has("The record says the same as you have.")); shot("62-online-taken")
        }
    }

    @Test fun `several works are asked one after another, a work no record has is said so, and a record that cannot be reached is said plainly`() {
        val st = store(listOf(CrossrefSource(base))); val source = st.side.records[0]
        val ids = st.rows.map { it.id }; val by = st.rows.associateBy { it.work.authors[0].family }
        val plan = st.planOnline(ids, source); assertEquals(3, plan.size); assertEquals(0, got.size)
        st.checkOnline(ids, source); assertNull(st.checking)
        // the DOI for the one that has one; title, first name and year for the others, and never more than was planned
        assertEquals(3, got.size); assertTrue(plan.flatMap { it.second }.containsAll(got.map { "http://127.0.0.1:${server.address.port}" + it.first }))
        assertEquals(listOf("year", "pages"), st.checked[by.getValue("Okafor").id]!!.corrections.map { it.field })
        val dubois = st.checked[by.getValue("Dubois").id]!!; assertEquals(listOf("doi"), dubois.corrections.map { it.field }); assertEquals("10.5555/hlp.2018.77", dubois.corrections[0].new)
        val tanaka = st.checked[by.getValue("Tanaka").id]!!; assertNull(tanaka.record); assertNull(tanaka.failed)
        st.acceptOnline(by.getValue("Dubois").id, dubois.corrections[0]); assertEquals("10.5555/hlp.2018.77", st.row(by.getValue("Dubois").id)!!.work.doi)
        // it answers badly: said, nothing changed
        down = true; st.checkOnline(listOf(by.getValue("Okafor").id), source)
        val bad = st.checked[by.getValue("Okafor").id]!!; assertTrue(bad.failed, bad.failed!!.contains("Crossref")); assertEquals(2018, st.row(by.getValue("Okafor").id)!!.work.year)
        // it is not there at all
        server.stop(0); st.checkOnline(listOf(by.getValue("Okafor").id), source)
        assertEquals("Crossref could not be reached. Is this computer online?", st.checked[by.getValue("Okafor").id]!!.failed)
    }

    @Test fun `a typed DOI is asked for when the button is pressed, shown, and added only then`() {
        val st = store(listOf(CrossrefSource(base))); val source = st.side.records[0]
        assertNull("not a DOI: nothing to ask", st.doiAddress("tidal memory", source)); st.askDoi("tidal memory", source); assertEquals(0, got.size)
        assertEquals("$base/10.5555/hlp.1999.1", st.doiAddress("https://doi.org/10.5555/HLP.1999.1", source)); assertEquals("typing asks no one", 0, got.size)
        st.askDoi("10.5555/hlp.1999.1", source); assertEquals(listOf("/works/10.5555/hlp.1999.1"), got.map { it.first }); assertNull(st.doiFound!!.record); assertNull(st.doiFound!!.failed)
        got.clear(); val before = st.rows.size
        st.remove(setOf(st.rows.first { it.work.title.startsWith("Tidal") }.id))
        st.askDoi("doi:10.5555/JCS.2019.0345", source); assertEquals(listOf("/works/10.5555/jcs.2019.0345"), got.map { it.first })
        val w = st.doiFound!!.record!!; assertEquals("Tidal memory in estuarine sediments", w.title); assertEquals(before - 1, st.rows.size)
        st.addFound(); assertNull(st.doiFound); assertEquals(before, st.rows.size)
        val r = st.rows.first { it.work.title.startsWith("Tidal") }; assertEquals(2019, r.work.year); assertEquals("45–67", r.work.pages); assertEquals("10.5555/jcs.2019.0345", r.work.doi); assertEquals("Lindqvist", r.work.authors[1].family)
    }

    @Test fun `where there is no record to ask, as on a phone, nothing offers to`() {
        val st = store(emptyList())
        Screen(st, 1280, 900).use {
            pump(); press("Tidal memory in estuarine sediments"); pump()
            val o = at("More", words().count { it.first == "More" } - 1); click(o.x, o.y)
            assertTrue(has("Export…")); assertFalse(has("Check online…"))
        }
        assertEquals(0, got.size)
    }
}
