package com.eumeter.eureferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** MLA written as a style, italics as marked-up spans, and the library written out to a file. Invented works only. */
class MlaStyledExportTest {
    private val lib = Samples.library
    private val article = Samples.work("okafor2019")
    private val book = Samples.work("tanaka2018")
    private val two = Samples.work("brandt2021forget")
    private val chapter = Samples.work("ferreira2020")
    private val four = Samples.work("vanderberg2020")
    private val body = Samples.work("nrho2020")

    // ---- MLA ----

    @Test fun `MLA entries`() {
        assertEquals("Okafor, Jane A., et al. “Tidal memory in estuarine sediments.” Journal of Coastal Studies, vol. 12, no. 3, 2019, pp. 45–67. https://doi.org/10.5555/jcs.2019.0345.", Formatter.entry(article, Style.MLA))
        assertEquals("Tanaka, Hiro. The slow archive: Notes on keeping. 2nd ed., Harbour Lane Press, 2018.", Formatter.entry(book, Style.MLA))
        assertEquals("Brandt, Eva, and Hiro Tanaka. “Why do archives forget?” Memory Quarterly, vol. 8, no. 1, 2021, pp. 3–19.", Formatter.entry(two, Style.MLA))
        assertEquals("Ferreira, Luís M., and Petra Novák. “Counting what counts.” Measures of a life, edited by Rotimi Adeyemi and Sigrid Holm, Tern Street Books, 2020, pp. 101–128.", Formatter.entry(chapter, Style.MLA))
        assertEquals("van der Berg, Hanneke, et al. “Salt, silt and the long count.” Annals of Shoreline Science, vol. 31, 2020, p. e1042.", Formatter.entry(four, Style.MLA))
        // a body that publishes its own report is named once
        assertEquals("Northern Rivers Health Organization. Annual water report. 2020. https://example.org/water-2020.", Formatter.entry(body, Style.MLA))
    }

    @Test fun `MLA in the text`() {
        assertEquals("Okafor et al. 45", Formatter.inText(article, Style.MLA, locator = "p. 45"))
        assertEquals("Brandt and Tanaka 3–5", Formatter.inText(two, Style.MLA, locator = "pp. 3–5"))
        assertEquals("Tanaka", Formatter.inText(book, Style.MLA))
        assertEquals("Tanaka, The slow archive 14", Formatter.inText(book, Style.MLA, locator = "14", withTitle = true))
        assertEquals("Brandt and Tanaka, “Why do archives forget” 3", Formatter.inText(two, Style.MLA, locator = "3", withTitle = true))
        assertEquals("Tanaka (14)", Formatter.narrative(book, Style.MLA, locator = "p. 14"))
        assertEquals("Tanaka", Formatter.narrative(book, Style.MLA))
        assertEquals("(Tanaka 14; Okafor et al.)", Formatter.bracket(listOf(Formatter.inText(book, Style.MLA, locator = "14"), Formatter.inText(article, Style.MLA)), Style.MLA))
        assertEquals("pp. 12–15", Formatter.pageWord("12–15")); assertEquals("p. 14", Formatter.pageWord("14")); assertEquals("ch. 2", Formatter.pageWord("ch. 2"))
        assertEquals("14", Formatter.barePages("p. 14")); assertEquals("ch. 2", Formatter.barePages("ch. 2"))
    }

    @Test fun `an APA document written as MLA, read back, and written as APA again`() {
        val mla = Corrections.apply(Samples.CLEAN, Corrections.propose(Samples.CLEAN, lib, Style.MLA))
        assertTrue(mla, mla.contains("Sediment keeps a record of the tides (Okafor et al.). Tanaka (14) calls this a slow archive,\nand others agree (Brandt and Tanaka; Ferreira and Novák)."))
        assertTrue(mla, mla.contains("(van der Berg et al.; see also Northern Rivers Health Organization)"))
        assertTrue(mla, mla.contains("\nTanaka, Hiro. The slow archive: Notes on keeping. 2nd ed., Harbour Lane Press, 2018.\n"))
        // what was written is read: every citation finds its entry, and there is nothing more to propose
        val report = Matcher.check(mla, lib)
        assertEquals(report.toText(), emptyList<Issue>(), report.issues)
        assertEquals(6, report.links.size)
        assertEquals(emptyList<Edit>(), Corrections.propose(mla, lib, Style.MLA))
        // and back: the page keeps its "p.", the years return from the library
        val apa = Corrections.apply(mla, Corrections.propose(mla, lib, Style.APA7))
        assertEquals(Samples.CLEAN, apa)
    }

    @Test fun `loose references written as MLA get a Works Cited, and a short title where two works share a name`() {
        val text = "Archives forget [@brandt2021ledger, p. 201], or do they [@tanaka2018]? Brandt 2021 is not a citation.\n"
        val out = Corrections.apply(text, Corrections.propose(text, lib, Style.MLA))
        assertTrue(out, out.startsWith("Archives forget (Brandt 201), or do they (Tanaka)? Brandt 2021 is not a citation.\n\nWorks Cited\n\nBrandt, Eva. “The ledger and the tide.”"))
        val same = "One [@brandt2021ledger, p. 201], two [@brandt2021ledger; @tanaka2018], and a namesake [@nrho2020].\n"
        assertTrue(Corrections.propose(same, lib, Style.MLA).none { it.newText.contains("“The ledger") && it.start < 20 })
        // two works that would both read "(Brandt 3)": the library has only one by Brandt alone, so invent a second
        val twin = ListLibrary(lib.works() + Work(key = "brandt2022", type = "book", authors = listOf(Person("Brandt", "Eva")), year = 2022, title = "Tides of paper: A history", publisher = "Tern Street Books"))
        val both = "One [@brandt2021ledger, p. 201], two [@brandt2022, p. 9].\n"
        val written = Corrections.apply(both, Corrections.propose(both, twin, Style.MLA))
        assertTrue(written, written.startsWith("One (Brandt, “The ledger and the” 201), two (Brandt, Tides of paper 9).\n"))
        val back = Matcher.check(written, twin)
        assertEquals(back.toText(), emptyList<Issue>(), back.issues)
        assertEquals(emptyList<Edit>(), Corrections.propose(written, twin, Style.MLA))
    }

    // ---- italics ----

    private fun marked(s: Styled) = s.runs().joinToString("") { (t, i) -> if (i) "<i>$t</i>" else t }

    @Test fun `entries carry their italics as ranges, and the text is the plain entry`() {
        for (style in Style.values()) for (w in lib.works()) {
            val s = Formatter.entryStyled(w, style, 3)
            assertEquals(Formatter.entry(w, style, 3), s.text)
            for (r in s.italics) assertTrue("${style.label} ${w.key} $r", r.first >= 0 && r.last < s.text.length && r.first <= r.last)
            assertEquals(s.text, s.runs().joinToString("") { it.first })
        }
        assertEquals("Okafor, J. A., Lindqvist, B., & Marchetti, C. (2019). Tidal memory in estuarine sediments. <i>Journal of Coastal Studies, 12</i>(3), 45–67. https://doi.org/10.5555/jcs.2019.0345", marked(Formatter.entryStyled(article, Style.APA7)))
        assertEquals("Tanaka, H. (2018). <i>The slow archive: Notes on keeping</i> (2nd ed.). Harbour Lane Press.", marked(Formatter.entryStyled(book, Style.APA7)))
        assertEquals("Ferreira, L. M., & Novák, P. (2020). Counting what counts. In R. Adeyemi & S. Holm (Eds.), <i>Measures of a life</i> (pp. 101–128). Tern Street Books.", marked(Formatter.entryStyled(chapter, Style.APA7)))
        assertEquals("Northern Rivers Health Organization. (2020). <i>Annual water report</i>. https://example.org/water-2020", marked(Formatter.entryStyled(body, Style.APA7)))
        assertEquals("Brandt, E. and Tanaka, H. (2021) ‘Why do archives forget?’, <i>Memory Quarterly</i>, 8(1), pp. 3–19.", marked(Formatter.entryStyled(two, Style.HARVARD)))
        assertEquals("Tanaka, Hiro. 2018. <i>The slow archive: Notes on keeping</i>. 2nd ed. Leeds: Harbour Lane Press.", marked(Formatter.entryStyled(book, Style.CHICAGO)))
        assertEquals("[1] J. A. Okafor, B. Lindqvist, and C. Marchetti, “Tidal memory in estuarine sediments,” <i>Journal of Coastal Studies</i>, vol. 12, no. 3, pp. 45–67, 2019, doi: 10.5555/jcs.2019.0345.", marked(Formatter.entryStyled(article, Style.IEEE, 1)))
        assertEquals("[2] H. Tanaka, <i>The slow archive: Notes on keeping</i>, 2nd ed. Leeds: Harbour Lane Press, 2018.", marked(Formatter.entryStyled(book, Style.IEEE, 2)))
        assertEquals("Brandt, Eva, and Hiro Tanaka. “Why do archives forget?” <i>Memory Quarterly</i>, vol. 8, no. 1, 2021, pp. 3–19.", marked(Formatter.entryStyled(two, Style.MLA)))
        assertEquals("Tanaka, Hiro. <i>The slow archive: Notes on keeping</i>. 2nd ed., Harbour Lane Press, 2018.", marked(Formatter.entryStyled(book, Style.MLA)))
        // Vancouver sets nothing in italics
        for (w in lib.works()) assertEquals(emptyList<IntRange>(), Formatter.entryStyled(w, Style.VANCOUVER, 1).italics)
        // a title that ends in a question mark takes no full stop, in italics or out of them
        val q = book.copy(title = "Where did it go?", edition = "")
        assertEquals("Tanaka, H. (2018). <i>Where did it go?</i> Harbour Lane Press.", marked(Formatter.entryStyled(q, Style.APA7)))
    }

    @Test fun `styled values join and keep their places`() {
        val a = Styled("One two", listOf(4..6))
        val b = Styled("three", listOf(0..4))
        assertEquals(Styled("One two, three", listOf(4..6, 9..13)), Styled.join(listOf(a, b), ", "))
        assertEquals(listOf("One " to false, "two" to true, "!" to false), (a + "!").runs())
        assertEquals(Styled(""), Styled.join(emptyList(), "\n"))
    }

    @Test fun `proposed entries carry their italics, in place in the new text`() {
        val text = "Rain (Okafor et al., 2019) and wind (Tanaka, 2018).\n"
        val list = Corrections.propose(text, lib, Style.APA7).last()
        assertEquals(listOf("Journal of Coastal Studies, 12", "The slow archive: Notes on keeping"), list.italics.map { list.newText.substring(it.first, it.last + 1) })
        assertEquals(list.newText, list.styled().text)
        // one entry corrected in its place, one added: each with its own
        val doc = "Rain (Okafor et al., 2019) and wind (Tanaka, 2018).\n\nReferences\n\nOkafor, J. A., Lindqvist, B., & Marchetti, C. (2018). Tidal memory in estuarine sediments. Journal of Coastal Studies, 12(3), 45–67.\n"
        val edits = Corrections.propose(doc, lib, Style.APA7).filter { it.italics.isNotEmpty() }
        assertEquals(listOf("Journal of Coastal Studies, 12", "The slow archive: Notes on keeping"), edits.map { e -> e.newText.substring(e.italics.single().first, e.italics.single().last + 1) })
        // a whole list rewritten for another kind of style
        val whole = Corrections.propose(doc, lib, Style.IEEE).single { it.reason.startsWith("list written") }
        assertEquals(listOf("Journal of Coastal Studies", "The slow archive: Notes on keeping"), whole.italics.map { whole.newText.substring(it.first, it.last + 1) })
        // citations have none, and applying is the plain text it always was
        assertTrue(Corrections.propose(doc, lib, Style.APA7).filter { it.start < 60 }.all { it.italics.isEmpty() })
    }

    // ---- the library written out ----

    @Test fun `a library goes to CSL-JSON and comes back the same`() {
        val works = lib.works() + listOf(
            Work(key = "cut2001", type = "article", authors = listOf(Person("de la Cruz", "Ada")), etAl = true, year = 2001, yearSuffix = "b", title = "A \"quoted\" title \\ with a slash", container = "Letters", pages = "7"),
            Work(key = "web1", type = "web", title = "A page with no author", url = "https://example.org/a_b?x=1&y=2"),
            Work(key = "bare", authors = listOf(Person("Mononym"))),
        )
        val text = CslJson.write(works)
        assertEquals(works, CslJson.parse(text))
        // the shape other programs read: an array of items with CSL's own names
        val first = (Json.parse(text) as List<*>)[0] as Map<*, *>
        assertEquals("okafor2019", first["id"]); assertEquals("article-journal", first["type"]); assertEquals("45-67", first["page"])
        assertEquals(listOf(listOf(2019.0)), (first["issued"] as Map<*, *>)["date-parts"])
        assertEquals(mapOf("family" to "Okafor", "given" to "Jane A."), (first["author"] as List<*>)[0])
        assertEquals(mapOf("literal" to "Northern Rivers Health Organization"), ((Json.parse(text) as List<*>)[6] as Map<*, *>)["author"].let { (it as List<*>)[0] })
        // a work with no key is given an id, since CSL asks for one
        assertEquals("work-1", CslJson.parse(CslJson.write(listOf(Work(title = "Untitled notes"))))[0].key)
    }

    @Test fun `a library goes to BibTeX and comes back the same`() {
        val works = lib.works() + listOf(
            Work(key = "cut2001", type = "article", authors = listOf(Person("de la Cruz", "Ada")), etAl = true, year = 2001, yearSuffix = "b", title = "Salt & silt: 100% of a_b #1", container = "Letters", pages = "7"),
            Work(key = "thesis1", type = "thesis", authors = listOf(Person("Holm", "Sigrid")), year = 2015, title = "Counting tides", publisher = "University of the North"),
            Work(key = "web1", type = "web", title = "A page with no author", url = "https://example.org/a_b?x=1&y=2"),
        )
        val text = BibTex.write(works)
        assertEquals(works, BibTex.parse(text))
        assertTrue(text, text.contains("@article{okafor2019,\n  author    = {Okafor, Jane A. and Lindqvist, Bo and Marchetti, Carla},"))
        assertTrue(text, text.contains("  pages     = {45--67},"))
        assertTrue(text, text.contains("  author    = {{Northern Rivers Health Organization}},"))
        assertTrue(text, text.contains("  author    = {de la Cruz, Ada and others},"))
        // works without a key get one from the name and the year, and two alike are told apart
        val keyless = BibTex.parse(BibTex.write(listOf(article.copy(key = ""), article.copy(key = ""), Work(title = "Nobody's"))))
        assertEquals(listOf("okafor2019", "okafor2019-2", "work"), keyless.map { it.key })
    }

    @Test fun `a library is saved to a file by its ending and loaded again`() {
        val dir = File.createTempFile("eureferences-lib", "").apply { delete(); mkdirs(); deleteOnExit() }
        for (name in listOf("mine.json", "mine.bib", "mine")) {
            val f = File(dir, name).apply { deleteOnExit() }
            lib.save(f)
            assertEquals(name, lib.works(), ListLibrary.load(f).works())
        }
        assertTrue(File(dir, "mine.bib").readText().startsWith("@article{okafor2019,"))
        assertTrue(File(dir, "mine").readText().trimStart().startsWith("["))
    }

    @Test fun `the JSON writer writes what the reader reads`() {
        val v = mapOf("a" to listOf(1.0, 2.5, true, null), "b" to mapOf("c" to "x\ny \"q\" \\ é \u0001"), "d" to emptyList<Any>(), "e" to emptyMap<String, Any>(), "f" to listOf(mapOf("g" to "h")))
        assertEquals(v, Json.parse(Json.write(v)))
        assertEquals("[1, 2.5, \"x\"]\n", Json.write(listOf(1, 2.5, "x")))
    }
}
