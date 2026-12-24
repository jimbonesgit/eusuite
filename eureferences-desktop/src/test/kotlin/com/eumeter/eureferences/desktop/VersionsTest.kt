package com.eumeter.eureferences.desktop

import com.eumeter.eureferences.ArxivPublished
import com.eumeter.eureferences.CrossrefPublished
import com.eumeter.eureferences.CrossrefSource
import com.eumeter.eureferences.PublishedSource
import com.eumeter.eureferences.RecordSource
import com.eumeter.eureferences.ZoteroFetch
import com.eumeter.eureferences.shared.Place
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
 * A preprint and its published version, on the screens, with made-up works. "Look for published versions" is tried
 * against a STAND-IN ON THIS COMPUTER (127.0.0.1) that answers in the shape of Crossref's REST API with made-up
 * records. No test here, or anywhere, asks the real Crossref, arXiv, bioRxiv or any other public service.
 */
class VersionsTest {
    @get:Rule val tmp = TemporaryFolder()
    private val now = Executor { it.run() }
    private lateinit var server: HttpServer
    private lateinit var base: String
    private val got = ArrayList<Pair<String, Map<String, List<String>>>>()
    private var down = false

    @Before fun start() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/works") { x ->
            synchronized(got) { got += x.requestURI.toString() to x.requestHeaders.toMap() }
            fun work(doi: String, more: String) = """{"status": "ok", "message-type": "work", "message": {"DOI": "$doi", $more}}"""
            val (code, body) = when {
                down -> 503 to "busy"
                // the preprint's own record names the article, as the server told the registry
                x.requestURI.path == "/works/10.1101/2023.04.01.555001" -> 200 to work("10.1101/2023.04.01.555001", """"type": "posted-content", "subtype": "preprint", "relation": {"is-preprint-of": [{"id-type": "doi", "id": "10.5555/JCS.2024.0101", "asserted-by": "subject"}]}""")
                x.requestURI.path == "/works/10.31234/osf.io/abcd9" -> 200 to work("10.31234/osf.io/abcd9", """"type": "posted-content", "relation": {"is-preprint-of": [{"id-type": "doi", "id": "10.5555/er.2023.9.9", "asserted-by": "subject"}]}""")
                // a preprint nobody has said anything about
                x.requestURI.path == "/works/10.21203/rs.3.rs-555002/v1" -> 200 to work("10.21203/rs.3.rs-555002/v1", """"type": "posted-content", "relation": {}""")
                x.requestURI.path == "/works/10.31235/osf.io/zzzz1" -> 200 to "<html>a page, not a record</html>"
                x.requestURI.path == "/works/10.5555/er.2023.9.9" -> 200 to work("10.5555/er.2023.9.9", """"type": "journal-article", "title": ["Sediment clocks under ice"], "container-title": ["Estuarine Research"], "volume": "9", "page": "9-30",
                    "author": [{"given": "Mireille", "family": "Dubois"}, {"given": "Yuki", "family": "Tanaka"}], "published-print": {"date-parts": [[2023, 9]]}""")
                else -> 404 to "Resource not found."
            }
            val bytes = body.toByteArray(); x.sendResponseHeaders(code, bytes.size.toLong()); x.responseBody.use { it.write(bytes) }
        }
        // arXiv's own record, as an Atom feed (the shape is from memory); what is not that shape must be said, not guessed at
        server.createContext("/api/query") { x ->
            synchronized(got) { got += x.requestURI.toString() to x.requestHeaders.toMap() }
            val q = x.requestURI.rawQuery.orEmpty()
            val body = when {
                q.contains("id_list=2301.00001&") -> """<?xml version="1.0" encoding="UTF-8"?><feed xmlns="http://www.w3.org/2005/Atom"><entry><id>http://arxiv.org/abs/2301.00001v2</id><title>Harbour seiches</title>
                    <arxiv:doi xmlns:arxiv="http://arxiv.org/schemas/atom">10.5555/jcs.2024.0202</arxiv:doi><arxiv:journal_ref xmlns:arxiv="http://arxiv.org/schemas/atom">J. Coast. Stud. 18 (2024) 21-40</arxiv:journal_ref></entry></feed>"""
                q.contains("id_list=2301.00002&") -> """<?xml version="1.0" encoding="UTF-8"?><feed xmlns="http://www.w3.org/2005/Atom"><entry><id>http://arxiv.org/abs/2301.00002v1</id><arxiv:doi xmlns:arxiv="http://arxiv.org/schemas/atom">10.5555/jcs.2024.0303</arx"""
                else -> ""
            }
            val bytes = body.toByteArray(); x.sendResponseHeaders(200, if (bytes.isEmpty()) -1 else bytes.size.toLong()); x.responseBody.use { it.write(bytes) }
        }
        server.start(); base = "http://127.0.0.1:${server.address.port}/works"
    }
    @After fun stop() { server.stop(0) }

    private fun side(published: List<PublishedSource>, records: List<RecordSource> = emptyList(), phone: Boolean = false) = object : Side {
        override val phone = phone
        override fun pickFiles(title: String, several: Boolean, done: (List<File>) -> Unit) = done(emptyList())
        override fun saveFile(title: String, suggested: File, done: (File?) -> Unit) = done(null)
        override fun copy(plain: String, html: String?) {}
        override fun open(address: String) {}
        override val published = published
        override val records = records
        override fun worker(name: String) = now
        override fun pause() {}
    }
    private val never = ZoteroFetch { throw AssertionError("asked $it") }
    private val people = "Okafor, Jane A. and Lindqvist, Bo and Marchetti, Carla"
    private val bib = """
        @article{okafor2023pre, author = {$people}, title = {Salt pulses shape estuarine memory}, journal = {bioRxiv}, year = {2023}, doi = {10.1101/2023.04.01.555001}, note = {the figures are better here}}
        @article{okafor2024, author = {$people}, title = {Salt pulses shape estuarine memory}, journal = {Journal of Coastal Studies}, year = {2024}, volume = {17}, pages = {1--20}, doi = {10.5555/jcs.2024.0101}}
        @article{dubois2022pre, author = {Dubois, Mireille and Tanaka, Yuki}, title = {Sediment clocks under ice}, journal = {PsyArXiv}, year = {2022}, doi = {10.31234/osf.io/abcd9}}
        @article{tanaka2021pre, author = {Tanaka, Yuki}, title = {Brackish archives}, journal = {Research Square}, year = {2021}, doi = {10.21203/rs.3.rs-555002/v1}}
        @book{dubois2018, author = {Dubois, Mireille}, title = {Archives of salt}, year = {2018}, publisher = {Harbour Lane Press}}
    """.trimIndent()
    private fun store(dir: String = "data", published: List<PublishedSource> = emptyList(), records: List<RecordSource> = emptyList(), phone: Boolean = false, text: String? = bib) =
        Store(File(tmp.root, dir), side(published, records, phone), now, now, never).also { if (text != null) { it.fromText(text); it.brought = null } }
    private fun Screen.says(part: String) = words().any { it.first.contains(part) }
    private fun Store.id(title: String, journal: String) = rows.first { it.work.title == title && it.work.container == journal }.id

    @Test fun `a preprint beside its published version is asked about with the reasons, made one on yes, shown as one, and split exactly`() {
        val st = store()
        val pre = st.id("Salt pulses shape estuarine memory", "bioRxiv"); val pub = st.id("Salt pulses shape estuarine memory", "Journal of Coastal Studies")
        assertEquals("only proposed: nothing is made one on a guess", emptyMap<String, String>(), st.folded); assertEquals(1, st.versionPairs.size); assertEquals(5, st.held(Place.All).size)
        val before = File(tmp.root, "data/library.json").readText(); val arranged = File(tmp.root, "data/arrangement.json").takeIf { it.exists() }?.readText()
        Screen(st, 1280, 900).use {
            pump(); press("Preprints and their published versions"); pump()
            assertTrue(has("One work in two versions?")); assertTrue(has("The preprint")); assertTrue(has("The published version"))
            assertTrue(words().map { it.first }.toString(), says("It looks so because: same title, the same 3 authors, 1 year apart.")); assertTrue(says("bioRxiv preprint, 2023")); assertTrue(says("Journal of Coastal Studies, 2024"))
            assertTrue("what the rule cannot find is said", says("A paper whose title was changed for the journal is not found this way"))
            assertFalse("no record to ask on this side: no door is drawn", has("Look online…")); shot("70-versions-asked")
            press("Yes, one work"); pump()
            assertEquals(mapOf(pre to pub), st.folded); assertTrue(has("One work, two versions")); assertTrue(has("Its preprint, kept inside")); assertTrue(says("A document that cites the preprint is told of the published version."))
            assertEquals("a list shows the work once, as its published version", listOf(pub), st.held(Place.All).filter { it.work.title.startsWith("Salt") }.map { it.id })
            assertEquals("the preprint is still a work of the file, whole", before, File(tmp.root, "data/library.json").readText())
            assertEquals("its note is where it was", "the figures are better here", st.row(pre)!!.item.csl["note"]); shot("71-versions-one")
            press("Cite the preprint for this work"); pump(); assertTrue(st.arrangement.versions.getValue(pre).citePreprint); assertTrue(says("You chose to cite the preprint"))
            press("Cite the published version again"); pump(); assertFalse(st.arrangement.versions.getValue(pre).citePreprint)
            // the work's own page shows both versions
            st.place = Place.All; pump(); press("Salt pulses shape estuarine memory"); pump()
            assertTrue(words().map { it.first }.toString(), says("This is the published version. Its preprint is kept inside it:")); assertTrue(says("bioRxiv preprint, 2023")); shot("72-versions-work")
            press("Split them again"); pump()
            assertEquals(emptyMap<String, String>(), st.folded); assertEquals(5, st.held(Place.All).size)
            assertEquals("split by the person: not proposed again ${st.problem} ${st.arrangement.apart} ${st.arrangement.versions.keys}", emptyList<String>(), st.versionPairs.map { it.preprint.id + ">" + it.published.id })
            assertEquals(before, File(tmp.root, "data/library.json").readText())
        }
        if (arranged != null) assertTrue(File(tmp.root, "data/arrangement.json").readText().contains("not-versions"))
    }

    @Test fun `on a phone's width the same list asks the same thing, and no door to a record is drawn`() {
        val st = store(phone = true)
        Screen(st, 400, 820).use {
            pump(); press("Preprints and their published versions"); pump()
            assertTrue(words().map { it.first }.toString(), has("Yes, one work")); assertTrue(has("Not the same")); assertFalse(has("Look online…")); shot("73-versions-phone")
            press("Not the same"); pump(); assertEquals("${st.problem} ${st.arrangement.apart}", emptyList<String>(), st.versionPairs.map { it.preprint.id + ">" + it.published.id }); assertEquals(emptyMap<String, String>(), st.folded)
            assertTrue(says("No preprint in your library has its published version beside it"))
        }
    }

    @Test fun `looking online sends nothing before Ask, then one DOI for each preprint, and changes nothing without a yes`() {
        val st = store(published = listOf(CrossrefPublished(base)), records = listOf(CrossrefSource(base)))
        val pre = st.id("Salt pulses shape estuarine memory", "bioRxiv"); val pub = st.id("Salt pulses shape estuarine memory", "Journal of Coastal Studies")
        val dubois = st.id("Sediment clocks under ice", "PsyArXiv"); val tanaka = st.id("Brackish archives", "Research Square")
        Screen(st, 1280, 900).use {
            pump(); press("Preprints and their published versions"); pump(); press("Look online…"); pump()
            assertTrue(has("Nothing has been sent yet.")); assertTrue(says("Crossref, at 127.0.0.1:${server.address.port}")); assertTrue(says("The preprint's DOI, in the address")); assertTrue(says("No name, no account, no cookie"))
            val shown = words().map { it.first }.filter { it.startsWith(base) }
            assertEquals("the published article and the book are not asked about", setOf("$base/10.1101/2023.04.01.555001", "$base/10.31234/osf.io/abcd9", "$base/10.21203/rs.3.rs-555002/v1"), shown.toSet())
            assertEquals("opening the page asked no one", 0, got.size); shot("74-published-before")
            press("Ask about 3 preprints"); pump()
            assertEquals("one request for each, and those shown", shown.map { it.removePrefix("http://127.0.0.1:${server.address.port}") }, got.map { it.first })
            for (g in got) { val h = g.second.mapKeys { it.key.lowercase() }; assertEquals(listOf("eureferences"), h["user-agent"]); for (k in listOf("cookie", "authorization", "referer", "from")) assertNull(k, h[k]) }
            assertTrue(words().map { it.first }.toString(), has("Published: https://doi.org/10.5555/JCS.2024.0101. It is in your library.")); assertTrue(has("Published: https://doi.org/10.5555/er.2023.9.9. It is not in your library yet."))
            assertTrue(says("Crossref names no published version of it")); assertTrue(says("Sent: $base/10.21203/rs.3.rs-555002/v1"))
            assertEquals("asking changed nothing", emptyMap<String, String>(), st.folded); assertEquals(5, st.rows.size); shot("75-published-answers")
            press("Show them in the list"); pump()
            assertTrue(has("Found online")); assertTrue(says("Crossref says it was published: https://doi.org/10.5555/er.2023.9.9"))
            assertTrue("the address the next press would ask is said first", says("Adding it asks Crossref for that one work, at $base/10.5555/er.2023.9.9")); assertEquals(3, got.size); shot("76-published-found")
            press("Add it and keep the preprint inside"); pump()
            assertEquals("/works/10.5555/er.2023.9.9", got.last().first); assertEquals(4, got.size); assertEquals(6, st.rows.size)
            val article = st.id("Sediment clocks under ice", "Estuarine Research"); assertEquals(mapOf(dubois to article), st.folded); assertEquals("record", st.arrangement.versions.getValue(dubois).how)
        }
        // what was answered is kept: nothing is asked twice, by this window or the next
        assertEquals(setOf(pre, dubois, tanaka), st.looked.keys); assertTrue(st.planPublished().none { it.due })
        st.lookPublished(); assertEquals(4, got.size)
        val again = store(published = listOf(CrossrefPublished(base)), text = null)
        assertTrue(again.planPublished().none { it.due }); assertEquals("10.5555/JCS.2024.0101", again.looked.getValue(pre).doi); again.lookPublished(); assertEquals(4, got.size)
        // the one that was found in the library is still two works until the person says yes
        assertEquals(listOf(pre to pub), again.foundPublished().map { it.first.id to it.third?.id }); assertFalse(pre in again.folded)
        again.linkVersions(pre, pub, "record"); assertEquals(pub, again.folded[pre]); assertTrue(again.foundPublished().isEmpty())
    }

    @Test fun `a record that answers badly, in a shape not known, or not at all is said so, and nothing is concluded or kept from it`() {
        val odd = """@article{lone2020pre, author = {Marchetti, Carla}, title = {Tide tables of a made-up bay}, journal = {SocArXiv}, year = {2020}, doi = {10.31235/osf.io/zzzz1}}"""
        val st = store("odd", listOf(CrossrefPublished(base)), text = odd); val id = st.rows[0].id
        st.lookPublished(); assertEquals(1, got.size)
        assertEquals("Crossref's answer could not be read. Nothing was concluded from it.", st.lookFailed[id]); assertTrue(st.looked.isEmpty()); assertTrue("asked again next time", st.planPublished()[0].due)
        down = true; st.lookPublished(); assertEquals(2, got.size); assertTrue(st.lookFailed[id], st.lookFailed.getValue(id).contains("Crossref answered 503")); assertTrue(st.planPublished()[0].due)
        server.stop(0); st.lookPublished()
        assertEquals("Crossref could not be reached. Is this computer online?", st.lookFailed[id]); assertFalse(File(tmp.root, "odd/published-asked.json").exists())
        assertEquals(emptyMap<String, String>(), st.folded); assertEquals(1, st.rows.size)
        // a phone has no record to ask, and so no plan and no request
        val phone = store("phone", phone = true); assertTrue(phone.planPublished().isEmpty()); phone.lookPublished(); assertTrue(phone.foundPublished().isEmpty())
    }

    @Test fun `arXiv is the second record asked, named beside Crossref before anything is sent, and an answer it cannot read is said plainly`() {
        val arxiv = "http://127.0.0.1:${server.address.port}/api/query"
        val papers = """
            @article{seiche2023pre, author = {Lindqvist, Bo}, title = {Harbour seiches}, journal = {arXiv}, year = {2023}, doi = {10.48550/arXiv.2301.00001}}
            @article{cut2023pre, author = {Lindqvist, Bo}, title = {An answer cut short}, journal = {arXiv}, year = {2023}, doi = {10.48550/arXiv.2301.00002}}
            @article{empty2023pre, author = {Lindqvist, Bo}, title = {An empty answer}, journal = {arXiv}, year = {2023}, doi = {10.48550/arXiv.2301.00003}}
            @article{okafor2023pre, author = {$people}, title = {Salt pulses shape estuarine memory}, journal = {bioRxiv}, year = {2023}, doi = {10.1101/2023.04.01.555001}}
        """.trimIndent()
        val st = store("arxiv", listOf(CrossrefPublished(base), ArxivPublished(arxiv)), text = papers)
        fun id(title: String) = st.rows.first { it.work.title == title }.id
        Screen(st, 1280, 900).use {
            pump(); press("Preprints and their published versions"); pump(); press("Look online…"); pump()
            assertTrue(has("Nothing has been sent yet."))
            assertTrue("both are named before the press", says("Crossref, at 127.0.0.1:${server.address.port}")); assertTrue(says("arXiv, at 127.0.0.1:${server.address.port}"))
            assertTrue(says("The preprint's DOI, in the address")); assertTrue(says("The paper's arXiv number, in the address"))
            val shown = words().map { it.first }.filter { it.startsWith("http://127.0.0.1:") }
            assertEquals("each preprint at the one record that keeps it", setOf("$arxiv?id_list=2301.00001&max_results=1", "$arxiv?id_list=2301.00002&max_results=1", "$arxiv?id_list=2301.00003&max_results=1", "$base/10.1101/2023.04.01.555001"), shown.toSet())
            assertEquals("opening the page asked no one", 0, got.size)
            press("Ask about 4 preprints"); pump()
            assertEquals("one request for each preprint, not one at each record", shown.map { it.removePrefix("http://127.0.0.1:${server.address.port}") }.sorted(), got.map { it.first }.sorted())
            for (g in got) { val h = g.second.mapKeys { it.key.lowercase() }; assertEquals(listOf("eureferences"), h["user-agent"]); for (k in listOf("cookie", "authorization", "referer", "from")) assertNull(k, h[k]) }
            assertTrue(words().map { it.first }.toString(), says("https://doi.org/10.5555/jcs.2024.0202")); assertTrue(says("arXiv's answer could not be read. Nothing was concluded from it."))
            assertFalse("no DOI is taken out of an answer that was cut short", says("10.5555/jcs.2024.0303")); shot("77-published-arxiv")
        }
        assertEquals("10.5555/jcs.2024.0202", st.looked.getValue(id("Harbour seiches")).doi); assertEquals("arXiv", st.looked.getValue(id("Harbour seiches")).source)
        for (t in listOf("An answer cut short", "An empty answer")) { assertEquals(t, "arXiv's answer could not be read. Nothing was concluded from it.", st.lookFailed[id(t)]); assertFalse(t, id(t) in st.looked); assertTrue("asked again next time", st.planPublished().first { it.row.id == id(t) }.due) }
        assertEquals("asking changed nothing", emptyMap<String, String>(), st.folded); assertEquals(4, st.rows.size)
    }
}
