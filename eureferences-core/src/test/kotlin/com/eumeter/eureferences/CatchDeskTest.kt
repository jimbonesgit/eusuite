package com.eumeter.eureferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * The browser's catch end to end without a browser and without the internet (docs/EUREFERENCES_CONNECTOR.md): the page's
 * facts and every record's answer are written by hand, the library is a temporary folder. No service is asked.
 */
class CatchDeskTest {
    @get:Rule val tmp = TemporaryFolder()
    private val now = "2026-12-21T10:00:00Z"
    private fun desk(sources: List<RecordSource> = listOf(CrossrefSource()), window: ((Map<String, Any?>) -> Map<String, Any?>?)? = null, pages: ((File) -> String?)? = null) =
        CatchDesk(tmp.root, { f, t -> f.writeText(t) }, sources, window, pages) { now }
    private fun CatchDesk.ask(op: String, vararg more: Pair<String, Any?>): Map<String, Any?> = Json.obj(Json.parse(Json.line(answer(mapOf("op" to op) + more))))!!.entries.associate { it.key.toString() to it.value }
    private fun Map<String, Any?>.at(vararg path: Any): Any? { var v: Any? = this; for (p in path) v = if (p is Int) Json.list(v).getOrNull(p) else Json.obj(v)?.get(p); return v }

    private val facts = mapOf("url" to "https://journal.example/articles/tidal-memory", "title" to "Tidal memory | Journal", "read" to "2026-12-21", "meta" to listOf(
        listOf("citation_title", "TIDAL MEMORY IN ESTUARINE SEDIMENTS"), listOf("citation_author", "Okafor, Jane Adaeze"), listOf("citation_author", "Lindqvist, Bo"), listOf("citation_author", "Marchetti, Carla"),
        listOf("citation_journal_title", "Journal of Coastal Studies"), listOf("citation_publication_date", "2018/12/20"), listOf("citation_volume", "12"), listOf("citation_firstpage", "45"), listOf("citation_lastpage", "76"),
        listOf("citation_doi", "10.5555/jcs.2019.0345"), listOf("citation_keywords", "estuaries; sediment"), listOf("citation_pdf_url", "https://journal.example/articles/tidal-memory.pdf")))
    private val address = "https://api.crossref.org/works/10.5555/jcs.2019.0345"
    private val crossref = """{"status":"ok","message-type":"work","message":{"DOI":"10.5555/jcs.2019.0345","type":"journal-article","publisher":"Coastal Studies Society",
        "title":["Tidal memory in <i>estuarine</i> sediments"],"container-title":["Journal of Coastal Studies"],"short-container-title":["J. Coast. Stud."],"ISSN":["1234-5678"],
        "volume":"12","issue":"3","page":"45-67","author":[{"given":"J. A.","family":"Okafor"},{"given":"Bo","family":"Lindqvist"},{"given":"Carla","family":"Marchetti"}],
        "abstract":"<jats:sec><jats:title>Background</jats:title><jats:p>Estuaries remember.</jats:p></jats:sec><jats:sec><jats:title>Conclusions</jats:title><jats:p>They do.</jats:p></jats:sec>",
        "published-print":{"date-parts":[[2019,3]]},"published-online":{"date-parts":[[2018,12,20]]},"issued":{"date-parts":[[2018,12,20]]},"URL":"https://doi.org/10.5555/jcs.2019.0345",
        "updated-by":[{"type":"retraction","DOI":"10.5555/jcs.2024.0001","updated":{"date-parts":[[2024,3,2]]},"label":"Retraction"}]}}"""
    private fun answers(vararg a: Pair<String, Pair<Int, String>>) = a.associate { it.first to mapOf("status" to it.second.first, "text" to it.second.second) }
    private fun row(view: Any?, key: String): Map<*, *> = Json.list(view).mapNotNull { Json.obj(it) }.first { it["key"] == key }

    @Test fun `seeing a page asks nobody and says what would be asked`() {
        val d = desk(); val seen = d.ask("catch.see", "facts" to facts)
        assertEquals("10.5555/jcs.2019.0345", seen.at("works", 0, "ids", "doi")); assertEquals(true, seen.at("works", 0, "names")); assertNull(seen.at("works", 0, "have"))
        assertEquals("the page", row(seen.at("works", 0, "view"), "title")["from"])
        assertEquals(address, seen.at("works", 0, "canAsk", 0, "address")); assertEquals("the DOI", seen.at("works", 0, "canAsk", 0, "carries")); assertEquals("api.crossref.org", seen.at("works", 0, "canAsk", 0, "host"))
        assertEquals("https://journal.example/articles/tidal-memory.pdf", seen.at("works", 0, "pdf", "address"))
        // a switched-off record is not named
        assertTrue(Json.list(d.ask("catch.asks", "facts" to facts, "off" to listOf("Crossref"))["asks"]).isEmpty())
        // a page with no identifier is asked about only when the person asks for the search
        val plain = mapOf("url" to "https://lab.example/papers/tidal", "meta" to listOf(listOf("citation_title", "Tidal memory in estuarine sediments"), listOf("citation_author", "Okafor, Jane")))
        assertTrue(Json.list(d.ask("catch.asks", "facts" to plain)["asks"]).isEmpty()); assertEquals(true, d.ask("catch.see", "facts" to plain).at("works", 0, "canSearch"))
        val search = Json.text(d.ask("catch.asks", "facts" to plain, "search" to true).at("asks", 0, "address"))
        assertTrue(search, search.startsWith("https://api.crossref.org/works?query.bibliographic=Tidal%20memory")); assertEquals("words of the title, the first author's family name and the year", d.ask("catch.asks", "facts" to plain, "search" to true).at("asks", 0, "carries"))
    }

    @Test fun `the record and the page laid side by side, each field with its source`() {
        val r = desk().ask("catch.read", "facts" to facts, "answers" to answers(address to (200 to crossref)))
        val v = r["view"]
        // the record's title in mixed case, not the page's capitals; no tags left in it
        assertEquals("Tidal memory in estuarine sediments", row(v, "title")["text"]); assertEquals("Crossref", row(v, "title")["from"]); assertTrue(Json.list(row(v, "title")["others"]).isEmpty())
        // the record's people in the record's order, the name written out where the page has it whole
        assertEquals("Okafor, Jane Adaeze\nLindqvist, Bo\nMarchetti, Carla", row(v, "author")["text"]); assertEquals("Crossref, the page", row(v, "author")["from"])
        // print before online, to the month; the page's online date is a different year and is said
        assertEquals("2019/03", row(v, "issued")["text"]); assertEquals("2018/12/20", Json.obj(Json.list(row(v, "issued")["others"])[0])!!["text"])
        // pages differ in a way that matters: the page's are kept beside the record's
        assertEquals("45-67", row(v, "page")["text"]); assertEquals(listOf(mapOf("text" to "45-76", "from" to "the page")), row(v, "page")["others"])
        assertEquals("3", row(v, "issue")["text"]); assertEquals("J. Coast. Stud.", row(v, "container-title-short")["text"]); assertEquals("1234-5678", row(v, "ISSN")["text"])
        // the whole summary with its headings, not only its last part
        assertEquals("Background: Estuaries remember.\nConclusions: They do.", row(v, "abstract")["text"])
        assertEquals("article-journal", r.at("item", "type")); assertNull(r.at("item", "URL"))
        val news = Json.list(r["news"]).mapNotNull { Json.obj(it) }
        assertEquals("Retracted 2024/03/02 (Crossref).", news.first { it["kind"] == "retracted" }["text"]); assertTrue(news.any { it["kind"] == "dates" })
        assertEquals(listOf(address), Json.list(r["asked"]).map { Json.obj(it)!!["address"] }); assertEquals(listOf("estuaries", "sediment"), r["keywords"])
    }

    @Test fun `PubMed beside Crossref, in its two steps, and quiet about what it does not keep`() {
        val d = desk(CatchSources.all())
        val first = Json.list(d.ask("catch.asks", "facts" to facts)["asks"]).mapNotNull { Json.obj(it) }
        assertEquals(listOf("Crossref", "PubMed"), first.map { it["source"] }); assertEquals("eutils.ncbi.nlm.nih.gov", first[1]["host"])
        val search = Json.text(first[1]["address"]); assertEquals("https://eutils.ncbi.nlm.nih.gov/entrez/eutils/esearch.fcgi?db=pubmed&retmode=json&retmax=5&term=10.5555%2Fjcs.2019.0345%5Bdoi%5D&tool=eureferences", search)
        // the first step answered: the second is asked for, with PubMed's own number and nothing else
        val one = d.ask("catch.read", "facts" to facts, "answers" to answers(address to (200 to crossref), search to (200 to """{"esearchresult":{"count":"1","idlist":["31000001"]}}""")))
        val summary = "https://eutils.ncbi.nlm.nih.gov/entrez/eutils/esummary.fcgi?db=pubmed&retmode=json&id=31000001&tool=eureferences"
        assertEquals(listOf(summary), Json.list(one["more"]).map { Json.obj(it)!!["address"] }); assertEquals("what PubMed answered first: its own numbers for the work", one.at("more", 0, "carries"))
        val pubmed = """{"result":{"uids":["31000001"],"31000001":{"uid":"31000001","pubdate":"2019 Mar","source":"J Coast Stud","fulljournalname":"Journal of Coastal Studies","title":"Tidal memory in estuarine sediments.",
            "volume":"12","issue":"3","pages":"45-67","authors":[{"name":"Okafor JA","authtype":"Author"},{"name":"Lindqvist B","authtype":"Author"},{"name":"Marchetti C","authtype":"Author"}],
            "pubtype":["Journal Article"],"articleids":[{"idtype":"pubmed","value":"31000001"},{"idtype":"doi","value":"10.5555/jcs.2019.0345"},{"idtype":"pmc","value":"PMC7000001"}]}}}"""
        val r = d.ask("catch.read", "facts" to facts, "answers" to answers(address to (200 to crossref), search to (200 to """{"esearchresult":{"count":"1","idlist":["31000001"]}}"""), summary to (200 to pubmed)))
        val v = r["view"]; assertTrue(Json.list(r["more"]).isEmpty())
        // PubMed's short journal name before Crossref's; its numbers beside the DOI; Crossref's title and people stay
        assertEquals("J Coast Stud", row(v, "container-title-short")["text"]); assertEquals("PubMed", row(v, "container-title-short")["from"])
        assertEquals("31000001", row(v, "PMID")["text"]); assertEquals("PMC7000001", row(v, "PMCID")["text"])
        assertEquals("Tidal memory in estuarine sediments", row(v, "title")["text"]); assertEquals("Okafor, Jane Adaeze\nLindqvist, Bo\nMarchetti, Carla", row(v, "author")["text"])
        assertEquals(listOf("Crossref", "PubMed", "PubMed"), Json.list(r["asked"]).map { Json.obj(it)!!["source"] })
        // a work PubMed does not keep: nothing is said about that while Crossref has it, and it is said when nobody has it
        val empty = """{"esearchresult":{"count":"0","idlist":[]}}"""
        assertTrue(Json.list(d.ask("catch.read", "facts" to facts, "answers" to answers(address to (200 to crossref), search to (200 to empty)))["said"]).isEmpty())
        assertEquals(listOf("Crossref has no record of 10.5555/jcs.2019.0345.", "PubMed has no record of 10.5555/jcs.2019.0345."), d.ask("catch.read", "facts" to facts, "answers" to answers(address to (404 to ""), search to (200 to empty)))["said"])
        // switched off, it is not named
        assertEquals(listOf("Crossref"), Json.list(d.ask("catch.asks", "facts" to facts, "off" to listOf("PubMed"))["asks"]).map { Json.obj(it)!!["source"] })
    }

    @Test fun `what a record answers when it cannot, in plain words`() {
        val d = desk()
        assertEquals(listOf("Crossref has no record of 10.5555/jcs.2019.0345."), d.ask("catch.read", "facts" to facts, "answers" to answers(address to (404 to "")))["said"])
        val wait = d.ask("catch.read", "facts" to facts, "answers" to mapOf(address to mapOf("status" to 429, "text" to "", "wait" to "30")))
        assertEquals(listOf("Crossref asked us to wait 30 seconds."), wait["said"]); assertEquals("the page", row(wait["view"], "title")["from"])
        assertEquals(listOf("Crossref could not be reached. Is this computer online?"), d.ask("catch.read", "facts" to facts, "answers" to answers(address to (0 to "")))["said"])
        assertTrue(Json.text(Json.list(d.ask("catch.read", "facts" to facts, "answers" to answers(address to (200 to "<html>sign in</html>")))["said"])[0]).startsWith("Crossref's answer could not be read"))
        // another work's record under the DOI asked for is left out
        val other = d.ask("catch.read", "facts" to facts, "answers" to answers(address to (200 to crossref.replace("\"DOI\":\"10.5555/jcs.2019.0345\"", "\"DOI\":\"10.5555/other\""))))
        assertEquals(listOf("Crossref answered with another work (10.5555/other); it was left out."), other["said"])
        // nothing is asked before its answer is there: the address comes back as one to fetch
        assertEquals(address, d.ask("catch.read", "facts" to facts, "answers" to emptyMap<String, Any?>()).at("more", 0, "address"))
    }

    /** A record that answers in two steps, as PubMed does: numbers first, then the work behind them. */
    private class TwoSteps : RecordSource by CrossrefSource("https://two.example/api") {
        override val name = "Two"
        override fun asks(w: Work) = listOf("https://two.example/api/find?doi=" + normalDoi(w.doi))
        override fun lookup(fetch: (String) -> String?) = object : WorkLookup {
            override fun byDoi(doi: String): Work? { val n = fetch("https://two.example/api/find?doi=" + normalDoi(doi))?.trim() ?: return null; return fetch("https://two.example/api/work/$n")?.let { Work(title = it.trim(), doi = doi, type = "article") } }
            override fun search(title: String, author: String, year: Int?) = emptyList<Work>()
        }
    }

    @Test fun `a record that answers in two steps is asked the second only with the first's answer`() {
        val d = desk(listOf(TwoSteps()))
        val first = "https://two.example/api/find?doi=10.5555/jcs.2019.0345"
        assertEquals(first, d.ask("catch.asks", "facts" to facts).at("asks", 0, "address"))
        val more = d.ask("catch.read", "facts" to facts, "answers" to answers(first to (200 to "77")))
        assertEquals("https://two.example/api/work/77", more.at("more", 0, "address")); assertEquals("what Two answered first: its own numbers for the work", more.at("more", 0, "carries"))
        val r = d.ask("catch.read", "facts" to facts, "answers" to answers(first to (200 to "77"), "https://two.example/api/work/77" to (200 to "Tidal memory in estuarine sediments")))
        assertEquals("Two", row(r["view"], "title")["from"]); assertEquals(2, Json.list(r["asked"]).size)
        // an address on another host is never asked for in a record's name
        val stray = object : RecordSource by CrossrefSource("https://two.example/api") { override fun lookup(fetch: (String) -> String?) = object : WorkLookup {
            override fun byDoi(doi: String): Work? { fetch("https://elsewhere.example/steal?doi=$doi"); return null }
            override fun search(title: String, author: String, year: Int?) = emptyList<Work>() } }
        val s = desk(listOf(stray)).ask("catch.read", "facts" to facts, "answers" to emptyMap<String, Any?>())
        assertNull(s["more"]); assertTrue(Json.text(Json.list(s["said"])[0]).contains("left unasked"))
    }

    @Test fun `a work found by its words is a candidate until the person says it is the one`() {
        val plain = mapOf("url" to "https://lab.example/papers/tidal", "meta" to listOf(listOf("citation_title", "Tidal memory in estuarine sediments"), listOf("citation_author", "Okafor, Jane"), listOf("citation_date", "2018")))
        val d = desk(); val a = Json.text(d.ask("catch.asks", "facts" to plain, "search" to true).at("asks", 0, "address"))
        val list = """{"message":{"items":[${crossref.substringAfter("\"message\":").dropLast(1)}]}}"""
        val r = d.ask("catch.read", "facts" to plain, "search" to true, "answers" to answers(a to (200 to list)))
        assertEquals("Crossref", r.at("candidate", "source")); assertEquals("the page", row(r["view"], "title")["from"]); assertNull(r.at("item", "DOI"))
        assertTrue(Json.list(r.at("candidate", "differences")).map { Json.obj(it)!!["label"] }.containsAll(listOf("Year", "Authors", "DOI")))
        val taken = d.ask("catch.read", "facts" to plain, "search" to true, "take" to "Crossref", "answers" to answers(a to (200 to list)))
        assertNull(taken["candidate"]); assertEquals("10.5555/jcs.2019.0345", taken.at("item", "DOI")); assertEquals("Crossref", row(taken["view"], "volume")["from"])
    }

    private fun save(d: CatchDesk, vararg more: Pair<String, Any?>): Map<String, Any?> {
        val r = d.ask("catch.read", "facts" to facts, "answers" to answers(address to (200 to crossref)))
        val rows = Json.list(r["view"]).mapNotNull { Json.obj(it) }
        return d.ask("catch.save", "item" to r["item"], "type" to r.at("item", "type"), "texts" to rows.associate { it["key"] to it["text"] }, "from" to rows.associate { it["key"] to it["from"] }, *more)
    }

    @Test fun `saved into a folder with tags, known again, and taken back`() {
        val folder = Shelf(tmp.root) { f, t -> f.writeText(t) }.let { s -> val (top, _) = s.newFolder("Thesis"); s.newFolder("Methods", top.id).first.id }
        val d = desk()
        val places = d.ask("catch.places")
        assertEquals(listOf("Thesis", "Thesis › Methods"), Json.list(places["folders"]).map { Json.obj(it)!!["path"] }); assertEquals("Journal article", places.at("kinds", 0, "label"))
        val saved = save(d, "folder" to folder, "tags" to listOf("to read", "estuaries"))
        assertEquals(true, saved["ok"]); assertEquals("Thesis › Methods", saved["where"]); assertNull(saved["window"])
        val s = Shelf(tmp.root) { _, _ -> error("read only") }; val i = s.all().single()
        assertEquals("Tidal memory in estuarine sediments", i.work.title); assertEquals("Jane Adaeze", i.work.authors[0].given); assertEquals(now, i.added)
        assertEquals(listOf(folder), s.arrangement.of(i.id).folders); assertEquals(listOf("to read", "estuaries"), s.arrangement.of(i.id).tags.map { it.name })
        // where each field came from stays with the work, in the plain file
        assertEquals("Crossref", Json.obj(Json.obj(i.csl["custom"])!![CatchSave.SOURCES])!!["title"]); assertEquals("Crossref, the page", Json.obj(Json.obj(i.csl["custom"])!![CatchSave.SOURCES])!!["author"])
        assertTrue(File(tmp.root, "library.json").readText().contains("Background: Estuaries remember."))

        // the page again: it is known, with where it is; a second save is not a second copy
        val again = d.ask("catch.see", "facts" to facts)
        assertEquals(i.id, again.at("works", 0, "have", "id")); assertEquals(listOf("Thesis › Methods"), again.at("works", 0, "have", "folders"))
        assertEquals(i.id, save(d).at("already", "id")); assertEquals(1, Shelf(tmp.root) { _, _ -> error("read only") }.size)
        // known by its title and first author too, when the page gives no identifier
        assertEquals(i.id, d.ask("catch.have", "typed" to "Okafor, J. A. (2019). Tidal memory in estuarine sediments. Journal of Coastal Studies, 12(3), 45–67.").at("have", "id"))
        // into another folder, with one more tag: the same work, no copy
        val top = Json.text(places.at("folders", 0, "id"))
        assertEquals(true, d.ask("catch.save", "into" to i.id, "folder" to top, "tags" to listOf("estuaries", "cited"))["ok"])
        Shelf(tmp.root) { _, _ -> error("read only") }.let { assertEquals(1, it.size); assertEquals(listOf(folder, top), it.arrangement.of(i.id).folders); assertEquals(3, it.arrangement.of(i.id).tags.size) }

        assertEquals(true, d.ask("catch.undo", "token" to saved["token"])["ok"])
        assertEquals(0, Shelf(tmp.root) { _, _ -> error("read only") }.size)
        assertEquals(false, d.ask("catch.undo", "token" to saved["token"])["ok"])
        assertNull(d.ask("catch.see", "facts" to facts).at("works", 0, "have"))
    }

    @Test fun `what the person typed is what is kept, and says so`() {
        val d = desk(); val r = d.ask("catch.read", "facts" to facts, "answers" to answers(address to (200 to crossref)))
        val rows = Json.list(r["view"]).mapNotNull { Json.obj(it) }
        val texts = rows.associate { it["key"] to it["text"] } + ("title" to "Tidal memory, corrected") + ("issue" to "")
        val saved = d.ask("catch.save", "item" to r["item"], "type" to "article-journal", "texts" to texts, "from" to rows.associate { it["key"] to it["from"] } + ("title" to "you"))
        assertEquals(true, saved["ok"]); assertEquals("", saved["where"])
        val i = Shelf(tmp.root) { _, _ -> error("read only") }.all().single()
        assertEquals("Tidal memory, corrected", i.work.title); assertEquals("", i.work.issue); assertEquals("you", Json.obj(Json.obj(i.csl["custom"])!![CatchSave.SOURCES])!!["title"])
        assertEquals("A title or a name is needed.", d.ask("catch.save", "item" to mapOf("type" to "webpage"), "type" to "webpage", "texts" to mapOf("title" to " "))["error"])
    }

    @Test fun `a PDF is kept only when it is one, and is this work's`() {
        val pdf = "%PDF-1.7\n1 0 obj\n<<>>\nendobj\n"
        fun file(text: String) = tmp.newFile().also { it.writeText(text) }
        val d = desk(pages = { f -> if (f.readText().contains("other")) "A wholly different paper about harbour walls and the men who built them, with a great many words in it. ".repeat(4) else "Tidal memory in estuarine sediments. Jane Okafor. " + "Estuaries remember what the tide did. ".repeat(8) })
        val page = file("<html><body>Please sign in</body></html>")
        val refused = save(d, "file" to mapOf("path" to page.path))
        assertEquals(true, refused["ok"]); assertNull(refused["file"]); assertTrue(Json.text(refused["fileSaid"]), Json.text(refused["fileSaid"]).startsWith("The PDF was not kept: what the site sent is not a PDF")); assertFalse(page.exists())
        d.ask("catch.undo", "token" to refused["token"])
        val wrong = save(d, "file" to mapOf("path" to file(pdf + "other").path))
        assertTrue(Json.text(wrong["fileSaid"]).contains("another work's PDF")); d.ask("catch.undo", "token" to wrong["token"])

        val saved = save(d, "file" to mapOf("path" to file(pdf).path))
        assertEquals("Okafor 2019 Tidal memory in estuarine sediments.pdf", saved["file"]); assertNull(saved["fileSaid"])
        val kept = File(tmp.root, "pdfs/Okafor 2019 Tidal memory in estuarine sediments.pdf"); assertTrue(kept.isFile)
        val s = Shelf(tmp.root) { _, _ -> error("read only") }
        assertEquals(kept.absolutePath, s.arrangement.of(s.all().single().id).files.single().path)
        // already here: the PDF of a second look is attached to the work there is
        val had = Shelf(tmp.root) { _, _ -> error("read only") }.all().single().id
        d.ask("catch.undo", "token" to saved["token"]); assertFalse(kept.exists())
        val bare = save(d); assertEquals(true, bare["ok"])
        assertEquals(true, d.ask("catch.save", "into" to bare["id"], "file" to mapOf("path" to file(pdf).path))["ok"]); assertTrue(kept.isFile); assertNotNull(had)
        assertEquals(true, d.ask("catch.have", "facts" to facts).at("have", "pdf"))
    }

    @Test fun `with the window open, the window is the one writer`() {
        val heard = ArrayList<String>()
        val d = desk(window = { req -> heard += Json.text(req["op"]); mapOf("ok" to true, "id" to "x", "token" to "w-1") })
        val saved = save(d)
        assertEquals(true, saved["window"]); assertEquals("w-1", saved["token"]); assertFalse(File(tmp.root, "library.json").exists())
        assertEquals(true, d.ask("catch.undo", "token" to "w-1")["window"]); assertEquals(listOf("catch.save", "catch.undo"), heard)
        // the window gone since: what it saved is not undone behind its back
        val closed = desk(window = { null })
        assertEquals(false, closed.ask("catch.undo", "token" to "w-1")["ok"])
        assertEquals(true, save(closed)["ok"]); assertTrue(File(tmp.root, "library.json").exists())
    }

    @Test fun `the pipe, one line each way`() {
        val out = java.io.ByteArrayOutputStream()
        val asked = listOf(mapOf("op" to "hello", "n" to 1), mapOf("op" to "catch.see", "n" to 2, "link" to "https://doi.org/10.5555/jcs.2019.0345"), mapOf("op" to "nonsense", "n" to 3)).joinToString("\n") { Json.line(it) } + "\nnot json\n"
        CatchHelper.run(desk(), asked.byteInputStream(), java.io.PrintStream(out), exit = false)
        val lines = out.toString(Charsets.UTF_8).trim().lines().map { Json.obj(Json.parse(it))!! }
        assertEquals(4, lines.size); assertEquals("Crossref", Json.obj(Json.list(lines[0]["sources"])[0])!!["name"]); assertEquals("1", Json.text(lines[0]["n"]))
        assertEquals("10.5555/jcs.2019.0345", Json.obj(Json.obj(Json.list(lines[1]["works"])[0])!!["ids"])!!["doi"]); assertEquals("unknown", lines[2]["error"]); assertEquals("bad request", lines[3]["error"])
    }
}
