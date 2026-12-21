package com.eumeter.eureferences.desktop

import com.eumeter.eureferences.CrossrefSource
import com.eumeter.eureferences.OpenLibrarySource
import com.eumeter.eureferences.PubMedSource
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
    private lateinit var pubmed: String
    private lateinit var books: String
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
        // PubMed's two steps, in its shape: made-up numbers, made-up works
        server.createContext("/eutils") { x ->
            synchronized(got) { got += x.requestURI.toString() to x.requestHeaders.toMap() }
            val path = x.requestURI.path; val q = x.requestURI.rawQuery.orEmpty()
            fun list(vararg ids: String) = """{"header": {"type": "esearch"}, "esearchresult": {"count": "${ids.size}", "idlist": [${ids.joinToString(",") { "\"$it\"" }}]}}"""
            val (code, body) = when {
                down -> 503 to "busy"
                path.endsWith("/esearch.fcgi") && q.contains("10.5555%2Fjcs.2019.0345%5Bdoi%5D") -> 200 to list("30000002")
                path.endsWith("/esearch.fcgi") -> 200 to list()
                path.endsWith("/esummary.fcgi") && q.contains("id=30000001&") -> 200 to """{"result": {"uids": ["30000001"], "30000001": {"uid": "30000001", "pubdate": "2021 Jun 4", "source": "Estuar Res", "fulljournalname": "Estuarine Research",
                    "authors": [{"name": "Dubois M", "authtype": "Author"}, {"name": "The Tidal Consortium", "authtype": "CollectiveName"}], "title": "Salt marsh pulse.", "volume": "8", "issue": "2", "pages": "101-9",
                    "articleids": [{"idtype": "pubmed", "value": "30000001"}, {"idtype": "doi", "value": "10.5555/er.2021.8.101"}], "pubtype": ["Journal Article"]}}}"""
                path.endsWith("/esummary.fcgi") && q.contains("id=30000002&") -> 200 to """{"result": {"uids": ["30000002"], "30000002": {"uid": "30000002", "pubdate": "2019 Mar", "source": "J Coast Stud", "fulljournalname": "Journal of Coastal Studies",
                    "authors": [{"name": "Okafor JA", "authtype": "Author"}, {"name": "Lindqvist B", "authtype": "Author"}, {"name": "Marchetti C", "authtype": "Author"}], "title": "Tidal memory in estuarine sediments.", "volume": "12", "issue": "3", "pages": "45-67",
                    "articleids": [{"idtype": "pubmed", "value": "30000002"}, {"idtype": "doi", "value": "10.5555/jcs.2019.0345"}], "pubtype": ["Journal Article"]}}}"""
                path.endsWith("/esummary.fcgi") -> 200 to """{"result": {"uids": ["39999999"], "39999999": {"uid": "39999999", "error": "cannot get document summary"}}}"""
                else -> 404 to "not found"
            }
            val bytes = body.toByteArray(); x.sendResponseHeaders(code, bytes.size.toLong()); x.responseBody.use { it.write(bytes) }
        }
        // Open Library's one address for a book by ISBN, in its shape: two made-up editions of one made-up book
        server.createContext("/api/books") { x ->
            synchronized(got) { got += x.requestURI.toString() to x.requestHeaders.toMap() }
            val q = x.requestURI.rawQuery.orEmpty()
            fun edition(isbn: String, date: String, publisher: String) = """{"ISBN:$isbn": {"title": "Archives of salt", "authors": [{"name": "Mireille Dubois"}], "publishers": [{"name": "$publisher"}], "publish_places": [{"name": "Leeds"}], "publish_date": "$date", "number_of_pages": 312}}"""
            val (code, body) = when {
                down -> 503 to "busy"
                q.contains("ISBN:9780555000014&") -> 200 to edition("9780555000014", "March 2018", "Harbour Lane Press")
                q.contains("ISBN:9780555000021&") -> 200 to edition("9780555000021", "2021", "Harbour Lane Press")
                else -> 200 to "{}"
            }
            val bytes = body.toByteArray(); x.sendResponseHeaders(code, bytes.size.toLong()); x.responseBody.use { it.write(bytes) }
        }
        server.start(); base = "http://127.0.0.1:${server.address.port}/works"; pubmed = "http://127.0.0.1:${server.address.port}/eutils"; books = "http://127.0.0.1:${server.address.port}"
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

    @Test fun `a typed DOI or PubMed number is asked for when the button is pressed, shown, and added only then`() {
        val st = store(listOf(CrossrefSource(base), PubMedSource(pubmed)))
        assertNull("no number of any record: nothing to ask", st.idAsk("tidal memory")); st.askId("tidal memory"); assertEquals(0, got.size)
        assertEquals("$base/10.5555/hlp.1999.1", st.idAsk("https://doi.org/10.5555/HLP.1999.1")!!.second); assertEquals("typing asks no one", 0, got.size)
        st.askId("10.5555/hlp.1999.1"); assertEquals(listOf("/works/10.5555/hlp.1999.1"), got.map { it.first }); assertNull(st.idFound!!.record); assertNull(st.idFound!!.failed)
        got.clear(); val before = st.rows.size
        st.remove(setOf(st.rows.first { it.work.title.startsWith("Tidal") }.id))
        st.askId("doi:10.5555/JCS.2019.0345"); assertEquals(listOf("/works/10.5555/jcs.2019.0345"), got.map { it.first })
        val w = st.idFound!!.record!!; assertEquals("Tidal memory in estuarine sediments", w.title); assertEquals(before - 1, st.rows.size)
        st.addFound(); assertNull(st.idFound); assertEquals(before, st.rows.size)
        val r = st.rows.first { it.work.title.startsWith("Tidal") }; assertEquals(2019, r.work.year); assertEquals("45–67", r.work.pages); assertEquals("10.5555/jcs.2019.0345", r.work.doi); assertEquals("Lindqvist", r.work.authors[1].family)
        // a PubMed number goes to PubMed, in one request, and the number is kept with the work
        got.clear(); val (who, address) = st.idAsk("PMID: 30000001")!!; assertEquals("PubMed", who.name); assertEquals("$pubmed/esummary.fcgi?db=pubmed&retmode=json&id=30000001&tool=eureferences", address)
        st.askId("PMID: 30000001"); assertEquals(listOf(address.removePrefix("http://127.0.0.1:${server.address.port}")), got.map { it.first })
        assertEquals("Salt marsh pulse", st.idFound!!.record!!.title); st.addFound()
        val m = st.rows.first { it.work.title == "Salt marsh pulse" }; assertEquals("30000001", m.item.csl["PMID"]); assertEquals(listOf("Dubois", "The Tidal Consortium"), m.work.authors.map { it.family }); assertEquals(2021, m.work.year)
        st.askId("39999999"); assertNull(st.idFound!!.record); assertNull(st.idFound!!.failed)
    }

    @Test fun `PubMed is asked in two steps that the page says first, with the program's name and nothing of the person`() {
        val st = store(listOf(CrossrefSource(base), PubMedSource(pubmed))); val source = st.side.records[1]
        val okafor = st.rows.first { it.work.title.startsWith("Tidal") }; val dubois = st.rows.first { it.work.title.startsWith("Archives") }
        val plan = st.planOnline(listOf(okafor.id), source).single().second
        assertEquals(listOf("$pubmed/esearch.fcgi?db=pubmed&retmode=json&retmax=5&term=10.5555%2Fjcs.2019.0345%5Bdoi%5D&tool=eureferences",
            "$pubmed/esearch.fcgi?db=pubmed&retmode=json&retmax=5&term=Tidal%20memory%20in%20estuarine%20sediments%5BTitle%5D%20AND%20Okafor%5BAuthor%5D%20AND%202018%5Bpdat%5D&tool=eureferences",
            "$pubmed/esummary.fcgi?db=pubmed&retmode=json&id=(the numbers it answered)&tool=eureferences"), plan)
        assertTrue(source.steps.contains("two steps")); assertEquals(0, got.size)
        st.checkOnline(listOf(okafor.id, dubois.id), source)
        // the DOI's search, then the summary of the number it answered; for the book a search that finds nothing, and no summary
        assertEquals(listOf(plan[0].removePrefix("http://127.0.0.1:${server.address.port}"), "/eutils/esummary.fcgi?db=pubmed&retmode=json&id=30000002&tool=eureferences"), got.take(2).map { it.first })
        assertEquals(3, got.size); assertTrue(got[2].first.contains("Archives%20of%20salt%5BTitle%5D"))
        for ((_, h) in got) { val l = h.mapKeys { it.key.lowercase() }; assertEquals(listOf("eureferences"), l["user-agent"]); for (k in listOf("cookie", "authorization", "referer", "from")) assertNull(k, l[k]) }
        for ((a, _) in got) assertFalse("no address of the person, no key", a.contains("email=") || a.contains("api_key="))
        val res = st.checked[okafor.id]!!; assertNull(res.failed); assertEquals(listOf("year", "pages"), res.corrections.map { it.field }); assertEquals("45–67", res.corrections[1].new)
        assertNull(st.checked[dubois.id]!!.record)
        down = true; st.checkOnline(listOf(okafor.id), source); assertTrue(st.checked[okafor.id]!!.failed!!.contains("PubMed answered 503"))
    }

    @Test fun `a book is fetched by its ISBN and checked by it, and two editions are never taken for one`() {
        val st = store(listOf(CrossrefSource(base), PubMedSource(pubmed), OpenLibrarySource(books))); val ol = st.side.records[2]
        // typed in any form: it goes to the record of books, one address; a wrong check digit is no ISBN and asks no one
        assertNull(st.idAsk("0-555-00001-1")); val (who, address) = st.idAsk("ISBN 0-555-00001-X")!!; assertEquals("Open Library", who.name); assertEquals("$books/api/books?bibkeys=ISBN:9780555000014&format=json&jscmd=data", address); assertEquals(0, got.size)
        st.askId("ISBN 0-555-00001-X"); assertEquals(listOf("/api/books?bibkeys=ISBN:9780555000014&format=json&jscmd=data"), got.map { it.first })
        val h = got[0].second.mapKeys { it.key.lowercase() }; assertEquals(listOf("eureferences"), h["user-agent"]); for (k in listOf("cookie", "authorization", "referer", "from")) assertNull(k, h[k])
        assertEquals("Archives of salt", st.idFound!!.record!!.title); st.addFound()
        val one = st.rows.first { it.item.csl["ISBN"] == "9780555000014" }; assertEquals(2018, one.work.year); assertEquals("Harbour Lane Press", one.work.publisher); assertEquals("312", one.item.csl["number-of-pages"])
        st.askId("9780140328721"); assertNull(st.idFound!!.record); assertNull(st.idFound!!.failed)
        // the later edition, kept here with a wrong year: asked by ITS ISBN, put right from ITS record, the first edition untouched
        var two = ""; st.keepCsl(null, mapOf("type" to "book", "title" to "Archives of salt", "author" to listOf(mapOf("family" to "Dubois", "given" to "Mireille")), "issued" to mapOf("date-parts" to listOf(listOf(2018))), "publisher" to "Harbour Lane Press", "ISBN" to "978-0-555-00002-1")) { two = it }
        val okafor = st.rows.first { it.work.title.startsWith("Tidal") }; got.clear()
        val plan = st.planOnline(listOf(okafor.id, one.id, two), ol); assertEquals(listOf(0, 1, 1), plan.map { it.second.size }); assertTrue(plan[2].second[0].contains("ISBN:9780555000021&"))
        st.checkOnline(listOf(okafor.id, one.id, two), ol)
        assertEquals("the article has no ISBN and is not asked about", listOf("/api/books?bibkeys=ISBN:9780555000014&format=json&jscmd=data", "/api/books?bibkeys=ISBN:9780555000021&format=json&jscmd=data"), got.map { it.first })
        assertNull(st.checked[okafor.id]); assertEquals(emptyList<String>(), st.checked[one.id]!!.corrections.map { it.field }); assertEquals(listOf("year"), st.checked[two]!!.corrections.map { it.field })
        st.acceptOnline(two, st.checked[two]!!.corrections[0]); assertEquals(2021, st.row(two)!!.work.year); assertEquals(2018, st.row(one.id)!!.work.year); assertEquals("978-0-555-00002-1", st.row(two)!!.item.csl["ISBN"])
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
