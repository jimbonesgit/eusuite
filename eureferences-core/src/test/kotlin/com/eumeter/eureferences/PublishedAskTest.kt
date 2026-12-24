package com.eumeter.eureferences

import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.InetSocketAddress

/**
 * Asking a record what a preprint became, with made-up works and made-up answers. The only server asked is a stand-in on
 * this computer (127.0.0.1); no test asks the real Crossref or arXiv.
 */
class PublishedAskTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun item(vararg f: Pair<String, Any?>): Map<String, Any?> = mapOf(*f)
    private val crossref = CrossrefPublished("http://127.0.0.1:9/works"); private val arxiv = ArxivPublished("http://127.0.0.1:9/api/query")

    @Test fun `each preprint is asked about where its DOI or number is kept, with that and nothing else in the address`() {
        val both = listOf(crossref, arxiv)
        fun address(csl: Map<String, Any?>) = PublishedAsk.plan(csl, both)?.let { it.first.name to it.second }
        assertEquals("Crossref" to "http://127.0.0.1:9/works/10.1101/2023.04.01.555001", address(item("type" to "article", "title" to "A made-up title nobody should see", "DOI" to "10.1101/2023.04.01.555001")))
        assertEquals("every version of a bioRxiv preprint has one DOI", "Crossref" to "http://127.0.0.1:9/works/10.1101/2023.04.01.555001", address(item("type" to "article", "DOI" to "10.1101/2023.04.01.555001v3")))
        assertEquals("elsewhere the version is part of the DOI", "Crossref" to "http://127.0.0.1:9/works/10.21203/rs.3.rs-555002/v2", address(item("type" to "article", "DOI" to "10.21203/rs.3.rs-555002/v2")))
        assertEquals("arXiv" to "http://127.0.0.1:9/api/query?id_list=2301.00001&max_results=1", address(item("type" to "article", "DOI" to "10.48550/arXiv.2301.00001", "title" to "Another made-up title")))
        assertEquals("arXiv" to "http://127.0.0.1:9/api/query?id_list=2301.00001&max_results=1", address(item("type" to "article", "publisher" to "arXiv", "number" to "arXiv:2301.00001v2")))
        assertNull("arXiv's DOIs are not Crossref's: with Crossref alone there is nothing to ask", PublishedAsk.plan(item("type" to "article", "DOI" to "10.48550/arXiv.2301.00001"), listOf(crossref)))
        assertNull("a published article is not asked about", address(item("type" to "article-journal", "container-title" to "Journal of Coastal Studies", "DOI" to "10.5555/jcs.2024.0101")))
        assertNull("a preprint without a DOI or number is not asked about", address(item("type" to "article", "title" to "No number", "publisher" to "bioRxiv")))
        for (a in listOf(address(item("type" to "article", "title" to "A made-up title nobody should see", "author" to listOf(mapOf("family" to "Okafor")), "DOI" to "10.1101/2023.04.01.555001"))!!.second)) { assertFalse(a.contains("Okafor")); assertFalse(a.contains("made")) }
    }

    @Test fun `Crossref's answer is read for the article it names, and an answer in another shape is not guessed at`() {
        fun said(body: String) = crossref.read(body)
        assertEquals("10.5555/jcs.2024.0101", said("""{"status": "ok", "message": {"DOI": "10.1101/2023.04.01.555001", "relation": {"is-preprint-of": [{"id-type": "doi", "id": "https://doi.org/10.5555/jcs.2024.0101", "asserted-by": "subject"}]}}}""").doi)
        assertEquals("", said("""{"status": "ok", "message": {"DOI": "10.1101/2023.04.01.555001", "relation": {}}}""").doi)
        assertEquals("", said("""{"status": "ok", "message": {"DOI": "10.1101/2023.04.01.555001"}}""").doi)
        assertEquals("another relation is not this one", "", said("""{"message": {"relation": {"has-review": [{"id-type": "doi", "id": "10.5555/r.1"}], "is-preprint-of": [{"id-type": "uri", "id": "https://example.invalid/x"}]}}}""").doi)
        assertTrue(said("<html>busy</html>").unread); assertTrue(said("""{"status": "ok"}""").unread); assertTrue(said("[]").unread)
    }

    @Test fun `arXiv's record is read for the DOI and journal its authors gave, from a stand-in on this computer`() {
        val got = ArrayList<Pair<String, String?>>()
        val feed = """<?xml version="1.0" encoding="UTF-8"?><feed xmlns="http://www.w3.org/2005/Atom"><entry><id>http://arxiv.org/abs/2301.00001v2</id><title>Salt pulses</title>
            <arxiv:doi xmlns:arxiv="http://arxiv.org/schemas/atom">10.5555/jcs.2024.0101</arxiv:doi><arxiv:journal_ref xmlns:arxiv="http://arxiv.org/schemas/atom">J. Coast. Stud. 17 (2024) 1-20 &amp; erratum</arxiv:journal_ref></entry></feed>"""
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/query") { x ->
            synchronized(got) { got += x.requestURI.toString() to x.requestHeaders.getFirst("User-Agent") }
            val q = x.requestURI.rawQuery.orEmpty()
            val (code, body) = when { q.contains("id_list=2301.00001&") -> 200 to feed; q.contains("id_list=2301.00002&") -> 200 to """<feed xmlns="http://www.w3.org/2005/Atom"><entry><id>http://arxiv.org/abs/2301.00002v1</id><title>Salt pulses</title></entry></feed>"""; q.contains("id_list=2301.00003&") -> 200 to "busy, try later"
                q.contains("id_list=2301.00005&") -> 200 to ""; q.contains("id_list=2301.00006&") -> 200 to feed.substringBefore("</arxiv:doi>")
                q.contains("id_list=2301.00007&") -> 200 to """<feed xmlns="http://www.w3.org/2005/Atom"><title>ArXiv Query</title></feed>"""
                q.contains("id_list=2301.00008&") -> 200 to """<feed xmlns="http://www.w3.org/2005/Atom"><entry><id>http://arxiv.org/api/errors#incorrect_id_format_for_2301.00008</id><title>Error</title><arxiv:doi xmlns:arxiv="http://arxiv.org/schemas/atom">10.5555/jcs.2024.0101</arxiv:doi></entry></feed>"""
                q.contains("id_list=2301.00009&") -> 200 to """{"doi": "10.5555/jcs.2024.0101"}"""; else -> 503 to "busy" }
            val bytes = body.toByteArray(); x.sendResponseHeaders(code, bytes.size.toLong()); x.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val source = ArxivPublished("http://127.0.0.1:${server.address.port}/api/query")
            fun ask(n: String) = PublishedAsk.one(item("type" to "article", "publisher" to "arXiv", "number" to "arXiv:$n", "title" to "Salt pulses"), listOf(source), "2026-12-23T10:00:00Z")!!
            val a = ask("2301.00001"); assertNull(a.failed); assertEquals("10.5555/jcs.2024.0101", a.doi); assertEquals("J. Coast. Stud. 17 (2024) 1-20 & erratum", a.journal); assertEquals("arXiv", a.source)
            assertEquals(listOf("/api/query?id_list=2301.00001&max_results=1" to "eureferences"), got)
            val none = ask("2301.00002"); assertNull(none.failed); assertEquals("", none.doi)
            assertEquals("arXiv's answer could not be read. Nothing was concluded from it.", ask("2301.00003").failed)
            assertEquals("arXiv could not be asked: arXiv answered 503.", ask("2301.00004").failed)
            // the shape read is from memory: whatever is not it is said plainly, and no DOI is taken from it
            for (n in listOf("2301.00005" to "empty", "2301.00006" to "cut short", "2301.00008" to "an error dressed as an entry", "2301.00009" to "another format")) { val a = ask(n.first); assertEquals(n.second, "arXiv's answer could not be read. Nothing was concluded from it.", a.failed); assertEquals(n.second, "", a.doi) }
            assertEquals("a whole feed with nothing in it", "arXiv does not know this preprint.", ask("2301.00007").failed)
            server.stop(0); assertEquals("arXiv could not be reached. Is this computer online?", ask("2301.00001").failed)
        } finally { server.stop(0) }
    }

    @Test fun `what was answered is kept beside the library, a failure is not, and none-yet is asked again after thirty days`() {
        val dir = tmp.newFolder("lib"); val writes = ArrayList<String>()
        val kept = PublishedAsked(dir) { f, t -> writes += f.name; f.writeText(t) }
        assertTrue(kept.due("a", "2026-12-23T10:00:00Z"))
        kept.keep("a", PublishedAsk.Answer("Crossref", "http://127.0.0.1:9/works/10.1101/1", doi = "10.5555/x.1", at = "2026-12-23T10:00:00Z"))
        kept.keep("b", PublishedAsk.Answer("Crossref", "http://127.0.0.1:9/works/10.1101/2", at = "2026-12-23T10:00:00Z"))
        kept.keep("c", PublishedAsk.Answer("Crossref", "http://127.0.0.1:9/works/10.1101/3", failed = "Crossref could not be reached. Is this computer online?", at = "2026-12-23T10:00:00Z"))
        assertEquals(listOf("published-asked.json", "published-asked.json"), writes)
        val again = PublishedAsked(dir) { f, t -> f.writeText(t) }
        assertEquals(setOf("a", "b"), again.all().keys); assertEquals("10.5555/x.1", again.of("a")!!.doi)
        assertFalse("known: never asked again", again.due("a", "2030-01-01T00:00:00Z"))
        assertFalse(again.due("b", "2027-01-10T10:00:00Z")); assertTrue(again.due("b", "2027-01-23T10:00:00Z")); assertTrue(again.due("c", "2026-12-23T10:00:01Z"))
        // a file that is damaged is as if nothing had been asked
        java.io.File(dir, "published-asked.json").writeText("{not json"); assertTrue(PublishedAsked(dir) { _, _ -> }.all().isEmpty())
    }
}
