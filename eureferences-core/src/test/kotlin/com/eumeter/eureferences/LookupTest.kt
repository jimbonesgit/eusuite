package com.eumeter.eureferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The internet check, without the internet: every answer here is a fixture written by hand in the shape of
 * Crossref's REST API (a "work" message, a "work-list" message). No test asks a real service anything.
 */
class LookupTest {
    private val workJson = """{
      "status": "ok", "message-type": "work", "message-version": "1.0.0",
      "message": {
        "DOI": "10.5555/jcs.2019.0345", "type": "journal-article", "publisher": "Coastal Studies Society",
        "title": ["Tidal memory in <i>estuarine</i> sediments"],
        "container-title": ["Journal of Coastal Studies"], "short-container-title": ["J. Coast. Stud."],
        "volume": "12", "issue": "3", "page": "45-67",
        "author": [
          {"given": "Jane A.", "family": "Okafor", "sequence": "first", "affiliation": []},
          {"given": "Bo", "family": "Lindqvist", "sequence": "additional", "affiliation": []},
          {"given": "Carla", "family": "Marchetti", "sequence": "additional", "affiliation": []}
        ],
        "published-print": {"date-parts": [[2019, 3]]},
        "published-online": {"date-parts": [[2018, 12, 20]]},
        "issued": {"date-parts": [[2018, 12, 20]]},
        "URL": "https://doi.org/10.5555/jcs.2019.0345", "is-referenced-by-count": 4
      }
    }"""

    private val listJson = """{
      "status": "ok", "message-type": "work-list",
      "message": {"total-results": 2, "items-per-page": 5, "items": [
        {"DOI": "10.5555/hlp.2018.77", "type": "book", "publisher": "Harbour Lane Press", "publisher-location": "Leeds",
         "title": ["The slow archive"], "subtitle": ["Notes on keeping"],
         "author": [{"given": "Hiro", "family": "Tanaka", "sequence": "first"}], "issued": {"date-parts": [[2018]]}},
        {"DOI": "10.5555/other.1", "type": "journal-article", "title": ["Archives, slowly"],
         "author": [{"given": "P.", "family": "Novak"}], "container-title": ["Memory Quarterly"], "issued": {"date-parts": [[2018]]}}
      ]}
    }"""

    private val asked = ArrayList<String>()
    private val crossref = CrossrefLookup { address ->
        asked += address
        when {
            address == "https://api.crossref.org/works/10.5555/jcs.2019.0345" -> workJson
            address.startsWith("https://api.crossref.org/works?query.bibliographic=") -> listJson
            else -> null
        }
    }

    @Test fun `a work by DOI, read from Crossref's shape`() {
        val w = crossref.byDoi("https://doi.org/10.5555/JCS.2019.0345")!!
        assertEquals("article", w.type); assertEquals("Tidal memory in estuarine sediments", w.title)
        assertEquals(listOf("Okafor", "Lindqvist", "Marchetti"), w.authors.map { it.family }); assertEquals("Jane A.", w.authors[0].given)
        // the year in print, not the earlier one online
        assertEquals(2019, w.year)
        assertEquals("Journal of Coastal Studies", w.container); assertEquals("12", w.volume); assertEquals("3", w.issue); assertEquals("45–67", w.pages)
        assertEquals("10.5555/jcs.2019.0345", w.doi)
        assertNull(crossref.byDoi("10.5555/unknown"))
    }

    @Test fun `candidates by title, author and year`() {
        val found = crossref.search("The slow archive", "Tanaka", 2018)
        assertEquals(2, found.size)
        assertEquals("The slow archive: Notes on keeping", found[0].title); assertEquals("book", found[0].type); assertEquals("Leeds", found[0].place)
        assertEquals("https://api.crossref.org/works?query.bibliographic=The%20slow%20archive&query.author=Tanaka&filter=from-pub-date:2018,until-pub-date:2018&rows=5", asked.last())
    }

    @Test fun `addresses carry the question and nothing else`() {
        assertEquals("https://api.crossref.org/works/10.5555/a%20b%3Cc%3E", CrossrefLookup.doiAddress("doi:10.5555/A b<c>"))
        assertEquals("https://api.crossref.org/works?query.bibliographic=Salt%2C%20silt%20%26%20count&rows=5", CrossrefLookup.searchAddress("Salt, silt & count", "", null))
    }

    @Test fun `differences become proposed corrections`() {
        val mine = RefList.parse("Okafor, J. A., Lindqvist, B., & Marcheti, C. (2018). Tidal memory in estuarine sediments. J Coast Stud, 12(3), 45–67.").work
        val record = crossref.byDoi("10.5555/jcs.2019.0345")!!
        val d = Compare.differences(mine, record)
        assertEquals(listOf("year", "authors", "doi"), d.map { it.field })
        assertEquals("2018", d[0].old); assertEquals("2019", d[0].new); assertEquals("year differs", d[0].reason)
        assertTrue(d[1].reason, d[1].reason.contains("Marcheti") && d[1].reason.contains("Marchetti"))
        assertEquals("DOI missing", d[2].reason); assertEquals("10.5555/jcs.2019.0345", d[2].new)
        // only what is passed in is taken
        val fixed = Compare.take(mine, record, d.filter { it.field == "year" })
        assertEquals(2019, fixed.year); assertEquals("Marcheti", fixed.authors[2].family); assertEquals("", fixed.doi)
        val all = Compare.take(mine, record, d)
        assertEquals("Marchetti", all.authors[2].family); assertEquals("10.5555/jcs.2019.0345", all.doi)
        assertEquals(emptyList<FieldCorrection>(), Compare.differences(all, record))
    }

    @Test fun `what is not a difference`() {
        val record = crossref.byDoi("10.5555/jcs.2019.0345")!!
        // capitals, punctuation, an abbreviated journal, a hyphen for a dash, initials for given names
        val same = Work(authors = listOf(Person("Okafor", "J. A."), Person("Lindqvist", "B."), Person("Marchetti", "C.")), year = 2019,
            title = "Tidal Memory in Estuarine Sediments.", container = "J. Coast. Stud.", volume = "12", issue = "3", pages = "45-67", doi = "10.5555/JCS.2019.0345")
        assertEquals(emptyList<FieldCorrection>(), Compare.differences(same, record))
        // and what is: another journal, a missing author, other pages
        val other = same.copy(container = "Annals of Shoreline Science", authors = same.authors.take(2), pages = "45–76")
        assertEquals(listOf("authors", "container", "pages"), Compare.differences(other, record).map { it.field })
        // "et al." in the entry is not a wrong count
        assertEquals(emptyList<FieldCorrection>(), Compare.differences(same.copy(authors = same.authors.take(1), etAl = true), record))
    }

    @Test fun `finding the record of an entry`() {
        val withDoi = Work(doi = "10.5555/jcs.2019.0345", title = "anything")
        assertEquals("Tidal memory in estuarine sediments", Compare.find(withDoi, crossref)!!.title)
        val byWords = RefList.parse("Tanaka, H. (2018). The slow archive: Notes on keeping. Harbour Lane Press.").work
        val record = Compare.find(byWords, crossref)!!
        assertEquals("10.5555/hlp.2018.77", record.doi)
        assertEquals(listOf("doi"), Compare.differences(byWords, record).map { it.field })
        // nothing close enough among the candidates: no record, no guess
        assertNull(Compare.find(Work(title = "Something else entirely", authors = listOf(Person("Tanaka"))), crossref))
        assertNull(Compare.find(Work(), crossref))
    }

    @Test fun `any source can stand behind the interface`() {
        val offline = object : WorkLookup {
            override fun byDoi(doi: String): Work? = Samples.library.byDoi(doi)
            override fun search(title: String, author: String, year: Int?): List<Work> = Samples.library.search(title)
        }
        val mine = Work(authors = listOf(Person("Brandt", "E.")), year = 2020, title = "The ledger and the tide")
        val d = Compare.differences(mine, Compare.find(mine, offline)!!)
        assertEquals(listOf("year", "container", "volume", "issue", "pages"), d.map { it.field })
    }
}
