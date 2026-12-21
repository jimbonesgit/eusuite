package com.eumeter.eureferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Which work a page is about and what the page says of it (docs/EUREFERENCES_CONNECTOR.md §4.5), on made-up pages: the
 * facts are written by hand in the shape eubrowser's page reader collects them. No site is real and none is asked.
 */
class CatchTest {
    private fun facts(url: String, vararg meta: Pair<String, String>, more: Map<String, Any?> = emptyMap()): Map<String, Any?> =
        mapOf("url" to url, "title" to "A page", "meta" to meta.map { listOf(it.first, it.second) }) + more

    private val journal = facts("https://journal.example/articles/tidal-memory",
        "citation_title" to "Tidal memory in <i>estuarine</i> sediments", "citation_author" to "Okafor, Jane A.", "citation_author" to "Bo Lindqvist", "citation_author" to "Carla Marchetti",
        "citation_journal_title" to "Journal of Coastal Studies", "citation_journal_abbrev" to "J. Coast. Stud.", "citation_publication_date" to "2019/03/04", "citation_volume" to "12", "citation_issue" to "3",
        "citation_firstpage" to "45", "citation_lastpage" to "67", "citation_doi" to "10.5555/jcs.2019.0345", "citation_pmid" to "31452104", "citation_issn" to "1234-5678", "citation_language" to "en",
        "citation_pdf_url" to "https://journal.example/articles/tidal-memory.pdf", "citation_keywords" to "estuaries; sediment", "citation_abstract" to "We show <b>memory</b>.", "description" to "Read it at the Journal.",
        more = mapOf("dois" to listOf("10.5555/jcs.2019.0345", "10.5555/cited.1", "https://doi.org/10.5555/cited.2", "10.5555/CITED.1")))

    @Test fun `a journal page by Highwire's tags`() {
        val s = Catch.see(journal)
        assertEquals("10.5555/jcs.2019.0345", s.ids.doi); assertEquals("31452104", s.ids.pmid); assertEquals("the page's own details", s.idFrom); assertTrue(s.names)
        val i = s.item
        assertEquals("article-journal", i["type"]); assertEquals("Tidal memory in estuarine sediments", i["title"])
        assertEquals(listOf("Okafor" to "Jane A.", "Lindqvist" to "Bo", "Marchetti" to "Carla"), CslJson.people(i["author"]).map { it.family to it.given })
        assertEquals("Journal of Coastal Studies", i["container-title"]); assertEquals("J. Coast. Stud.", i["container-title-short"])
        assertEquals("2019/03/04", Fields.show("issued", i["issued"])); assertEquals("12", i["volume"]); assertEquals("3", i["issue"]); assertEquals("45-67", i["page"])
        assertEquals("1234-5678", i["ISSN"]); assertEquals("en", i["language"]); assertEquals("We show memory.", i["abstract"])
        // a work with a DOI is not known by the address it was read at
        assertNull(i["URL"])
        assertEquals(listOf("estuaries", "sediment"), s.keywords)
        assertEquals("https://journal.example/articles/tidal-memory.pdf", s.pdf!!.address)
    }

    @Test fun `a DOI in the text is on the page, never the page's`() {
        val s = Catch.see(journal)
        assertEquals(listOf("10.5555/cited.1", "10.5555/cited.2"), s.onPage)
        val bare = Catch.see(facts("https://blog.example/post", "og:title" to "Ten papers I liked", more = mapOf("dois" to listOf("10.5555/cited.1", "10.5555/cited.2"))))
        assertFalse(bare.ids.any); assertFalse(bare.names); assertEquals(2, bare.onPage.size)
        assertEquals("webpage", bare.item["type"]); assertEquals("https://blog.example/post", bare.item["URL"])
    }

    @Test fun `the address names the work when the page says nothing`() {
        fun doi(u: String) = Catch.fromAddress(u).doi
        assertEquals("10.5555/jcs.2019.0345", doi("https://doi.org/10.5555/jcs.2019.0345"))
        assertEquals("10.5555/jcs.2019.0345", doi("https://publisher.example/doi/full/10.5555/jcs.2019.0345?af=R"))
        assertEquals("10.5555/jcs.2019.0345", doi("https://publisher.example/doi/pdf/10.5555/jcs.2019.0345.pdf"))
        assertEquals("10.5555/s00001-020-1", doi("https://link.example/article/10.5555/s00001-020-1/figures"))
        assertEquals("10.1101/2020.01.01.123456", doi("https://preprints.example/content/10.1101/2020.01.01.123456v2.full"))
        assertEquals("10.1002/1521-3803(20010801)45:4<251::aid-food251>3.0.co;2-v", doi("https://doi.org/10.1002/1521-3803(20010801)45:4%3C251::aid-food251%3E3.0.co;2-v"))
        assertEquals("31452104", Catch.fromAddress("https://pubmed.ncbi.nlm.nih.gov/31452104/").pmid)
        assertEquals("PMC7654321", Catch.fromAddress("https://pmc.ncbi.nlm.nih.gov/articles/PMC7654321/").pmcid)
        assertEquals("2101.00001", Catch.fromAddress("https://arxiv.org/abs/2101.00001v3").arxiv)
        assertEquals("2101.00001", Catch.fromAddress("https://arxiv.org/pdf/2101.00001.pdf").arxiv)
        assertEquals("hep-th/9901001", Catch.fromAddress("https://arxiv.org/abs/hep-th/9901001").arxiv)
        assertEquals("9780000000002", Catch.fromAddress("https://catalogue.example/isbn/978-0-00-000000-2").isbn)
        assertFalse(Catch.fromAddress("https://news.example/2019/03/04/a-story").any)

        val s = Catch.see(facts("https://publisher.example/doi/abs/10.5555/jcs.2019.0345", "og:title" to "Tidal memory"))
        assertEquals("10.5555/jcs.2019.0345", s.ids.doi); assertEquals("the address", s.idFrom); assertTrue(s.names)
        val linked = Catch.see(facts("https://repository.example/record/77", more = mapOf("links" to listOf(mapOf("rel" to "cite-as", "href" to "https://doi.org/10.5555/zen.77")))))
        assertEquals("10.5555/zen.77", linked.ids.doi); assertEquals("a link the page gives to itself", linked.idFrom)
    }

    @Test fun `a preprint server's page`() {
        val s = Catch.see(facts("https://arxiv.org/abs/2101.00001", "citation_title" to "Slow tides", "citation_author" to "Tanaka, Hiro", "citation_date" to "2021/01/02",
            "citation_arxiv_id" to "2101.00001", "citation_pdf_url" to "https://arxiv.org/pdf/2101.00001"))
        assertEquals("2101.00001", s.ids.arxiv); assertEquals("article", s.item["type"]); assertEquals("arXiv", s.item["publisher"]); assertEquals("arXiv:2101.00001", s.item["number"])
        assertEquals("https://arxiv.org/pdf/2101.00001", s.pdf!!.address)
    }

    @Test fun `Dublin Core, PRISM and eprints`() {
        val s = Catch.see(facts("https://repository.example/id/eprint/12", "DC.title" to "The slow archive", "DC.creator" to "Tanaka, Hiro", "DC.creator" to "Novak, P.", "DCTERMS.issued" to "2018-05",
            "DC.identifier" to "doi:10.5555/hlp.2018.77", "DC.publisher" to "Harbour Lane Press", "prism.volume" to "4", "prism.startingPage" to "10", "prism.endingPage" to "19", "eprints.type" to "book_section",
            "eprints.document_url" to "https://repository.example/12/1/archive.pdf"))
        assertEquals("10.5555/hlp.2018.77", s.ids.doi); assertEquals("chapter", s.item["type"]); assertEquals("The slow archive", s.item["title"])
        assertEquals(listOf("Tanaka", "Novak"), CslJson.people(s.item["author"]).map { it.family }); assertEquals("2018/05", Fields.show("issued", s.item["issued"]))
        assertEquals("4", s.item["volume"]); assertEquals("10-19", s.item["page"]); assertEquals("Harbour Lane Press", s.item["publisher"])
        assertEquals("https://repository.example/12/1/archive.pdf", s.pdf!!.address)
    }

    @Test fun `schema dot org, as a journal article and as news`() {
        val ld = """{"@context":"https://schema.org","@graph":[{"@type":"WebSite","name":"Journal"},{"@type":"ScholarlyArticle","headline":"Tidal memory","author":[{"@type":"Person","givenName":"Jane A.","familyName":"Okafor"},{"@type":"Person","name":"Bo Lindqvist"}],
            "datePublished":"2019-03-04T09:00:00Z","isPartOf":{"@type":"PublicationIssue","issueNumber":"3","isPartOf":{"@type":"PublicationVolume","volumeNumber":"12","isPartOf":{"@type":"Periodical","name":"Journal of Coastal Studies","issn":"1234-5678"}}},
            "pageStart":"45","pageEnd":"67","identifier":{"@type":"PropertyValue","propertyID":"doi","value":"10.5555/jcs.2019.0345"},"sameAs":"https://doi.org/10.5555/jcs.2019.0345","keywords":["estuaries","sediment"]}]}"""
        val s = Catch.see(facts("https://journal.example/a/1", more = mapOf("ld" to listOf(ld, "{not json"))))
        assertEquals("10.5555/jcs.2019.0345", s.ids.doi); assertEquals("article-journal", s.item["type"]); assertEquals("Tidal memory", s.item["title"])
        assertEquals(listOf("Okafor" to "Jane A.", "Lindqvist" to "Bo"), CslJson.people(s.item["author"]).map { it.family to it.given })
        assertEquals("Journal of Coastal Studies", s.item["container-title"]); assertEquals("12", s.item["volume"]); assertEquals("3", s.item["issue"]); assertEquals("45-67", s.item["page"])
        assertEquals("2019/03/04", Fields.show("issued", s.item["issued"])); assertEquals(listOf("estuaries", "sediment"), s.keywords)

        val news = Catch.see(facts("https://news.example/2019/03/04/a-story?utm=1#top", "og:site_name" to "The Example Courier", "og:description" to "What happened.", more = mapOf("read" to "2026-12-21",
            "links" to listOf(mapOf("rel" to "canonical", "href" to "https://news.example/2019/03/04/a-story")),
            "ld" to listOf("""{"@type":"NewsArticle","headline":"A story","author":{"@type":"Person","name":"Mary Jones"},"datePublished":"2019-03-04","publisher":{"@type":"Organization","name":"Courier Media"}}"""))))
        assertFalse(news.names); assertEquals("article-newspaper", news.item["type"]); assertEquals("A story", news.item["title"]); assertEquals("The Example Courier", news.item["container-title"])
        assertEquals("Jones", CslJson.people(news.item["author"])[0].family); assertEquals("https://news.example/2019/03/04/a-story", news.item["URL"])
        assertEquals("2026/12/21", Fields.show("accessed", news.item["accessed"])); assertEquals("What happened.", news.item["abstract"]); assertNull(news.item["publisher"])
    }

    @Test fun `one COinS span is the page's, several are a list of other works`() {
        val span = "ctx_ver=Z39.88-2004&amp;rft_id=info%3Adoi%2F10.5555%2Fjcs.2019.0345&amp;rft.genre=article&amp;rft.atitle=Tidal+memory&amp;rft.jtitle=Journal+of+Coastal+Studies&amp;rft.aulast=Okafor&amp;rft.aufirst=Jane&amp;rft.date=2019&amp;rft.volume=12&amp;rft.spage=45&amp;rft.epage=67"
        val one = Catch.see(facts("https://library.example/record/1", more = mapOf("coins" to listOf(span))))
        assertEquals("10.5555/jcs.2019.0345", one.ids.doi); assertEquals("Tidal memory", one.item["title"]); assertEquals("Okafor", CslJson.people(one.item["author"])[0].family); assertEquals("45-67", one.item["page"])
        val many = Catch.see(facts("https://library.example/results", more = mapOf("coins" to listOf(span, span.replace("0345", "0999")))))
        assertFalse(many.ids.any); assertEquals("A page", many.item["title"])
    }

    @Test fun `a supplement is never taken for the article`() {
        fun pdf(vararg links: Map<String, String>) = Catch.see(facts("https://journal.example/a/1", "citation_title" to "Tidal memory", more = mapOf("links" to links.toList()))).pdf?.address
        val article = mapOf("rel" to "alternate", "type" to "application/pdf", "href" to "https://journal.example/a/1.pdf")
        assertEquals("https://journal.example/a/1.pdf", pdf(article))
        assertEquals("https://journal.example/a/1.pdf", pdf(article, mapOf("rel" to "alternate", "type" to "application/pdf", "href" to "https://journal.example/a/1-supplement.pdf", "title" to "Supporting information")))
        assertNull(pdf(mapOf("rel" to "alternate", "type" to "application/pdf", "href" to "https://journal.example/a/mmc1.pdf")))
        // two that could each be it: not guessed
        assertNull(pdf(article, article + ("href" to "https://journal.example/a/1-print.pdf")))
        // an http PDF on an https page is not fetched
        assertNull(Catch.see(facts("https://journal.example/a/1", "citation_pdf_url" to "http://journal.example/a/1.pdf")).pdf)
        val tab = Catch.see(facts("https://publisher.example/doi/pdf/10.5555/jcs.2019.0345", more = mapOf("contentType" to "application/pdf")))
        assertEquals("10.5555/jcs.2019.0345", tab.ids.doi); assertEquals("https://publisher.example/doi/pdf/10.5555/jcs.2019.0345", tab.pdf!!.address)
    }

    @Test fun `a selection is an identifier, or references written out`() {
        assertEquals("10.5555/jcs.2019.0345", Catch.typed(" doi:10.5555/jcs.2019.0345. ").single().ids.doi)
        assertEquals("10.5555/jcs.2019.0345", Catch.typed("https://doi.org/10.5555/jcs.2019.0345").single().ids.doi)
        assertEquals("31452104", Catch.typed("PMID: 31452104").single().ids.pmid)
        assertEquals("2101.00001", Catch.typed("arXiv:2101.00001").single().ids.arxiv)
        assertEquals("9780000000002", Catch.typed("ISBN 978-0-00-000000-2").single().ids.isbn)
        val l = Catch.typed("Okafor, J. A., Lindqvist, B., & Marchetti, C. (2019). Tidal memory in estuarine sediments. Journal of Coastal Studies, 12(3), 45–67. https://doi.org/10.5555/jcs.2019.0345\nTanaka, H. (2018). The slow archive: Notes on keeping. Harbour Lane Press.")
        assertEquals(2, l.size); assertEquals("10.5555/jcs.2019.0345", l[0].ids.doi); assertEquals("Tidal memory in estuarine sediments", l[0].item["title"])
        assertFalse(l[1].ids.any); assertEquals("Tanaka", l[1].work.authors[0].family); assertEquals(2018, l[1].work.year)
        assertTrue(Catch.typed("just some words").isEmpty())
    }
}
