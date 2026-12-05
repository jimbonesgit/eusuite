package com.eumeter.eureferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryTest {
    @Test fun `BibTeX entries, macros, accents, names`() {
        val works = BibTex.parse(Samples.BIB)
        assertEquals(7, works.size)
        val o = Samples.work("okafor2019")
        assertEquals("article", o.type); assertEquals("Journal of Coastal Studies", o.container)
        assertEquals(2019, o.year); assertEquals("45–67", o.pages); assertEquals("3", o.issue); assertEquals("10.5555/jcs.2019.0345", o.doi)
        assertEquals(listOf("Okafor", "Lindqvist", "Marchetti"), o.authors.map { it.family })
        assertEquals("Jane A.", o.authors[0].given)
        val t = Samples.work("tanaka2018")
        assertEquals("The slow archive: Notes on keeping", t.title); assertEquals("Leeds", t.place); assertEquals("2", t.edition); assertEquals("book", t.type)
        assertEquals(Person("Brandt", "Eva"), Samples.work("brandt2021ledger").authors.single())
        val f = Samples.work("ferreira2020")
        assertEquals(listOf("Ferreira/Luís M.", "Novák/Petra"), f.authors.map { it.family + "/" + it.given })
        assertEquals("Measures of a life", f.container); assertEquals(listOf("Adeyemi", "Holm"), f.editors.map { it.family }); assertEquals("chapter", f.type)
        val b = Samples.work("vanderberg2020")
        assertEquals(listOf("van der Berg", "Müller", "Sørensen", "García-Peña"), b.authors.map { it.family })
        assertEquals("Jörg", b.authors[1].given); assertEquals("Inés", b.authors[3].given)
        val n = Samples.work("nrho2020")
        assertTrue(n.authors.single().literal); assertEquals("Northern Rivers Health Organization", n.authors[0].family)
        assertEquals("https://example.org/water-2020", n.url)
    }

    @Test fun `BibTeX oddities`() {
        val w = BibTex.parse("""@Article(k1, author = "Ada de la Cruz and others", title = {A {B}ig (small) thing}, year = 2001 # "", pages = {7})
            junk between entries @misc{k2, title = "Quoted {"}inner{"} title", date = {2015-03-02}, url = {https://example.org/a_b}}""")
        assertEquals(2, w.size)
        assertEquals("de la Cruz", w[0].authors[0].family); assertEquals("Ada", w[0].authors[0].given); assertTrue(w[0].etAl)
        assertEquals("A Big (small) thing", w[0].title); assertEquals(2001, w[0].year)
        assertEquals(2015, w[1].year); assertEquals("https://example.org/a_b", w[1].url)
    }

    private val csl = """[
      {"id": "http://zotero.org/users/local/abc/items/X1", "citation-key": "okafor2019", "type": "article-journal",
       "title": "Tidal memory in estuarine sediments", "container-title": "Journal of Coastal Studies",
       "volume": "12", "issue": 3, "page": "45-67", "DOI": "10.5555/JCS.2019.0345",
       "author": [{"family": "Okafor", "given": "Jane A."}, {"family": "Lindqvist", "given": "Bo"}, {"family": "Marchetti", "given": "Carla"}],
       "issued": {"date-parts": [[2019, 3, 4]]}},
      {"id": "tanaka2018", "type": "book", "title": "The slow archive: Notes on keeping", "publisher": "Harbour Lane Press",
       "publisher-place": "Leeds", "edition": "2", "author": [{"family": "Tanaka", "given": "Hiro"}], "issued": {"raw": "2018"}},
      {"id": 7, "type": "report", "title": "Annual water report — 2020", "author": [{"literal": "Northern Rivers Health Organization"}],
       "issued": {"date-parts": [["2020"]]}, "URL": "https://example.org/water-2020"},
      {"id": "berg", "type": "article-journal", "title": "Salt, silt and the long count",
       "author": [{"family": "Berg", "given": "Hanneke", "non-dropping-particle": "van der"}], "issued": {"literal": "2020a"}}
    ]"""

    @Test fun `CSL-JSON as Zotero exports it`() {
        val works = CslJson.parse(csl)
        assertEquals(4, works.size)
        val o = works[0]
        assertEquals("okafor2019", o.key); assertEquals("article", o.type); assertEquals(2019, o.year); assertEquals("3", o.issue)
        assertEquals("45–67", o.pages); assertEquals("10.5555/jcs.2019.0345", o.doi); assertEquals(3, o.authors.size)
        assertEquals("Leeds", works[1].place); assertEquals(2018, works[1].year); assertEquals("tanaka2018", works[1].key)
        assertEquals("7", works[2].key); assertTrue(works[2].authors[0].literal); assertEquals(2020, works[2].year); assertEquals("Annual water report — 2020", works[2].title)
        assertEquals("van der Berg", works[3].authors[0].family); assertEquals("a", works[3].yearSuffix)
        // the wrapped form some tools write
        assertEquals(4, CslJson.parse("""{"items": $csl}""").size)
    }

    @Test fun `RIS`() {
        val ris = "TY  - JOUR\nAU  - Okafor, Jane A.\nAU  - Lindqvist, Bo\nPY  - 2019/03/04/\nTI  - Tidal memory in estuarine sediments\nJO  - Journal of Coastal Studies\n" +
            "VL  - 12\nIS  - 3\nSP  - 45\nEP  - 67\nDO  - https://doi.org/10.5555/jcs.2019.0345\nID  - okafor2019\nER  - \n\n" +
            "TY  - BOOK\nA1  - Tanaka, Hiro\nY1  - 2018\nT1  - The slow archive\nPB  - Harbour Lane Press\nCY  - Leeds\nER  - \n"
        val w = Ris.parse(ris)
        assertEquals(2, w.size)
        assertEquals("article", w[0].type); assertEquals(listOf("Okafor", "Lindqvist"), w[0].authors.map { it.family }); assertEquals(2019, w[0].year)
        assertEquals("45–67", w[0].pages); assertEquals("10.5555/jcs.2019.0345", w[0].doi); assertEquals("okafor2019", w[0].key)
        assertEquals("book", w[1].type); assertEquals("Harbour Lane Press", w[1].publisher); assertEquals("Leeds", w[1].place)
    }

    @Test fun `the library answers by key, DOI and words, and reads a file by what it is`() {
        val lib = Samples.library
        assertEquals("Tanaka", lib.byKey("TANAKA2018")!!.authors[0].family)
        assertEquals("okafor2019", lib.byDoi("https://doi.org/10.5555/JCS.2019.0345")!!.key)
        assertNull(lib.byKey("nobody1900")); assertNull(lib.byDoi("10.5555/none"))
        assertEquals(listOf("brandt2021forget", "brandt2021ledger"), lib.search("brandt 2021").map { it.key })
        assertEquals(listOf("vanderberg2020"), lib.search("muller salt").map { it.key })
        assertEquals(emptyList<Work>(), lib.search("zebra"))
        assertEquals(7, ListLibrary.read("mine.bib", Samples.BIB).size)
        assertEquals(4, ListLibrary.read("export.json", csl).size)
        assertEquals(4, ListLibrary.read("export", csl).size)
        assertEquals(1, ListLibrary.read("x.ris", "TY  - JOUR\nTI  - A\nER  - \n").size)
    }

    @Test fun `the JSON reader`() {
        val v = Json.parse("""{"a": [1, 2.5, -3e2, true, false, null], "b": {"c": "x\ny \"q\" é"}, "d": []}""") as Map<*, *>
        assertEquals(listOf(1.0, 2.5, -300.0, true, false, null), v["a"])
        assertEquals("x\ny \"q\" é", (v["b"] as Map<*, *>)["c"])
        assertEquals("12", Json.text(12.0)); assertEquals("first", Json.text(listOf("first", "second")))
        for (bad in listOf("{", "[1,]", "{\"a\" 1}", "\"open", "[1] x", "")) {
            try { Json.parse(bad); throw AssertionError("accepted: $bad") } catch (e: Json.Bad) { /* refused, as it should be */ }
        }
    }
}
