package com.eumeter.eureferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RefListTest {
    private fun w(s: String) = RefList.parse(s).work
    private fun shape(s: String) = RefList.parse(s).shape
    private fun families(w: Work) = w.authors.joinToString(", ") { it.family }

    private fun article(w: Work, year: Int = 2019) {
        assertEquals("Okafor, Lindqvist, Marchetti", families(w))
        assertEquals(year, w.year)
        assertEquals("Tidal memory in estuarine sediments", w.title)
        assertEquals("Journal of Coastal Studies", w.container)
        assertEquals("12", w.volume); assertEquals("3", w.issue); assertEquals("45–67", w.pages)
        assertEquals("article", w.type)
    }

    @Test fun `APA journal article`() {
        val s = "Okafor, J. A., Lindqvist, B., & Marchetti, C. (2019). Tidal memory in estuarine sediments. Journal of Coastal Studies, 12(3), 45–67. https://doi.org/10.5555/jcs.2019.0345"
        article(w(s)); assertEquals("author-date", shape(s))
        assertEquals("10.5555/jcs.2019.0345", w(s).doi)
        assertEquals("J. A.", w(s).authors[0].given)
    }

    @Test fun `APA book, edition, chapter, body as author, no date`() {
        val book = w("Tanaka, H. (2018). The slow archive: Notes on keeping (2nd ed.). Harbour Lane Press.")
        assertEquals("Tanaka", families(book)); assertEquals("The slow archive: Notes on keeping", book.title)
        assertEquals("2", book.edition); assertEquals("Harbour Lane Press", book.publisher); assertEquals("book", book.type)

        val ch = w("Ferreira, L. M., & Novak, P. (2020). Counting what counts. In R. Adeyemi & S. Holm (Eds.), Measures of a life (pp. 101–128). Tern Street Books.")
        assertEquals("Ferreira, Novak", families(ch)); assertEquals("Counting what counts", ch.title)
        assertEquals("Measures of a life", ch.container); assertEquals("101–128", ch.pages)
        assertEquals("Tern Street Books", ch.publisher); assertEquals("chapter", ch.type)
        assertEquals("Adeyemi, Holm", ch.editors.joinToString(", ") { it.family })

        val body = w("Northern Rivers Health Organization. (2020). Annual water report. https://example.org/water-2020")
        assertTrue(body.authors.single().literal); assertEquals("Annual water report", body.title)
        assertEquals("https://example.org/water-2020", body.url)

        val nd = w("O'Riordan, S. (n.d.). Field notes from the estuary. Saltmarsh Press.")
        assertNull(nd.year); assertEquals("O'Riordan", families(nd)); assertEquals("Field notes from the estuary", nd.title)

        val q = w("Brandt, E. (2021a). Why do archives forget? Memory Quarterly, 8(1), 3–19.")
        assertEquals("a", q.yearSuffix); assertEquals("Why do archives forget?", q.title); assertEquals("Memory Quarterly", q.container)
    }

    @Test fun `Harvard`() {
        val s = "Okafor, J.A., Lindqvist, B. and Marchetti, C. (2019) 'Tidal memory in estuarine sediments', Journal of Coastal Studies, 12(3), pp. 45–67. doi:10.5555/jcs.2019.0345."
        article(w(s)); assertEquals("10.5555/jcs.2019.0345", w(s).doi)
        val book = w("Tanaka, H. (2018) The slow archive. 2nd edn. Leeds: Harbour Lane Press.")
        assertEquals("The slow archive", book.title); assertEquals("Harbour Lane Press", book.publisher); assertEquals("Leeds", book.place)
        val web = w("Northern Rivers Health Organization (2020) Annual water report. Available at: https://example.org/water-2020 (Accessed: 3 May 2021).")
        assertEquals("Annual water report", web.title); assertEquals("https://example.org/water-2020", web.url); assertEquals(2020, web.year)
    }

    @Test fun `Chicago author-date`() {
        val s = "Okafor, Jane A., Bo Lindqvist, and Carla Marchetti. 2019. “Tidal Memory in Estuarine Sediments.” Journal of Coastal Studies 12 (3): 45–67. https://doi.org/10.5555/jcs.2019.0345."
        val a = w(s)
        assertEquals("Okafor, Lindqvist, Marchetti", families(a)); assertEquals("Jane A.", a.authors[0].given); assertEquals("Carla", a.authors[2].given)
        assertEquals("Tidal Memory in Estuarine Sediments", a.title); assertEquals("Journal of Coastal Studies", a.container)
        assertEquals("12", a.volume); assertEquals("3", a.issue); assertEquals("45–67", a.pages); assertEquals(2019, a.year)
        val book = w("Tanaka, Hiro. 2018. The Slow Archive. Leeds: Harbour Lane Press.")
        assertEquals("Tanaka", families(book)); assertEquals("The Slow Archive", book.title); assertEquals("Harbour Lane Press", book.publisher)
    }

    @Test fun `Vancouver`() {
        val s = "Okafor JA, Lindqvist B, Marchetti C. Tidal memory in estuarine sediments. J Coast Stud. 2019;12(3):45-67. doi:10.5555/jcs.2019.0345"
        val a = w(s)
        assertEquals("vancouver", shape(s))
        assertEquals("Okafor, Lindqvist, Marchetti", families(a)); assertEquals("JA", a.authors[0].given)
        assertEquals("Tidal memory in estuarine sediments", a.title); assertEquals("J Coast Stud", a.container)
        assertEquals(2019, a.year); assertEquals("12", a.volume); assertEquals("3", a.issue); assertEquals("45–67", a.pages)
        assertEquals("10.5555/jcs.2019.0345", a.doi)

        val m = w("3. Brandt E, Tanaka H, et al. Why do archives forget? Mem Q. 2021 Mar 4;8(1):3-19.")
        assertEquals("Brandt, Tanaka", families(m)); assertTrue(m.etAl); assertEquals("Why do archives forget?", m.title)
        assertEquals("Mem Q", m.container); assertEquals(2021, m.year); assertEquals(3, RefList.parse("3. Brandt E. T. J. 2021;8:3.").label)

        val four = w("[5] van der Berg H, Müller J, Sørensen A, García-Peña I. Salt, silt and the long count. Ann Shoreline Sci. 2020;31:e1042.")
        assertEquals("van der Berg, Müller, Sørensen, García-Peña", families(four)); assertEquals("Salt, silt and the long count", four.title)
        assertEquals("Ann Shoreline Sci", four.container); assertEquals("e1042", four.pages)

        val ch = w("Ferreira LM, Novák P. Counting what counts. In: Adeyemi R, Holm S, editors. Measures of a life. Tern Street Books; 2020. p. 101-28.")
        assertEquals("Ferreira, Novák", families(ch)); assertEquals("Counting what counts", ch.title); assertEquals("Measures of a life", ch.container)
        assertEquals("Adeyemi, Holm", ch.editors.joinToString(", ") { it.family }); assertEquals("101–128", ch.pages)
        assertEquals("Tern Street Books", ch.publisher); assertEquals(2020, ch.year); assertEquals("chapter", ch.type)

        val web = w("Northern Rivers Health Organization. Annual water report [Internet]. 2020 [cited 2021 May 3]. Available from: https://example.org/water-2020")
        assertTrue(web.authors.single().literal); assertEquals("Annual water report", web.title); assertEquals(2020, web.year)
        assertEquals("https://example.org/water-2020", web.url)

        val book = w("Tanaka H. The slow archive. 2nd ed. Leeds: Harbour Lane Press; 2018.")
        assertEquals("Tanaka", families(book)); assertEquals("The slow archive", book.title); assertEquals(2018, book.year)
        assertEquals("2", book.edition); assertEquals("Harbour Lane Press", book.publisher); assertEquals("Leeds", book.place)
    }

    @Test fun `IEEE`() {
        val s = "[1] J. A. Okafor, B. Lindqvist, and C. Marchetti, “Tidal memory in estuarine sediments,” Journal of Coastal Studies, vol. 12, no. 3, pp. 45–67, Mar. 2019, doi: 10.5555/jcs.2019.0345."
        article(w(s)); assertEquals("ieee", shape(s)); assertEquals(1, RefList.parse(s).label)
        assertEquals("10.5555/jcs.2019.0345", w(s).doi)
        assertEquals("J. Coast. Stud.", w("J. A. Okafor, \"Tidal memory,\" J. Coast. Stud., vol. 12, no. 3, pp. 45-67, Mar. 2019.").container)
        val straight = w("[2] E. Brandt and H. Tanaka, \"Why do archives forget?\" Memory Quarterly, vol. 8, no. 1, pp. 3-19, 2021.")
        assertEquals("Brandt, Tanaka", families(straight)); assertEquals("Why do archives forget?", straight.title)
        assertEquals("Memory Quarterly", straight.container); assertEquals("8", straight.volume); assertEquals("3–19", straight.pages)
        val conf = w("[3] P. Novak, “Counting tides by ear,” in Proc. 5th Int. Conf. Coastal Sensing, Bergen, Norway, 2020, pp. 11–15.")
        assertEquals("Novak", families(conf)); assertEquals("Counting tides by ear", conf.title); assertEquals("11–15", conf.pages); assertEquals(2020, conf.year)
        assertTrue(conf.container.startsWith("Proc. 5th Int. Conf. Coastal Sensing"))
        val book = w("[4] H. Tanaka, The Slow Archive, 2nd ed. Leeds: Harbour Lane Press, 2018.")
        assertEquals("Tanaka", families(book)); assertEquals("The Slow Archive", book.title); assertEquals(2018, book.year)
        assertEquals("Harbour Lane Press", book.publisher); assertEquals("2", book.edition)
    }

    @Test fun `MLA`() {
        val s = "Okafor, Jane A., et al. “Tidal Memory in Estuarine Sediments.” Journal of Coastal Studies, vol. 12, no. 3, 2019, pp. 45–67."
        val a = w(s)
        assertEquals("mla", shape(s))
        assertEquals("Okafor", families(a)); assertTrue(a.etAl); assertEquals("Tidal Memory in Estuarine Sediments", a.title)
        assertEquals("Journal of Coastal Studies", a.container); assertEquals("12", a.volume); assertEquals("3", a.issue)
        assertEquals("45–67", a.pages); assertEquals(2019, a.year)
        val two = w("Brandt, Eva, and Hiro Tanaka. “Why Do Archives Forget?” Memory Quarterly, vol. 8, no. 1, 2021, pp. 3–19.")
        assertEquals("Brandt, Tanaka", families(two)); assertEquals("Why Do Archives Forget?", two.title); assertEquals("Memory Quarterly", two.container)
        val book = w("Tanaka, Hiro. The Slow Archive. Harbour Lane Press, 2018.")
        assertEquals("Tanaka", families(book)); assertEquals("Hiro", book.authors[0].given)
        assertEquals("The Slow Archive", book.title); assertEquals("Harbour Lane Press", book.publisher); assertEquals(2018, book.year)
    }

    @Test fun `an unknown shape still gives the raw text and what could be found`() {
        val odd = "see also the pamphlet on tides, harbour office, undated, shelf 4"
        val p = RefList.parse(odd)
        assertNotNull(p.work); assertNull(p.work.year)
        val half = w("Tides and their keepers — Harbour Office 1987 — 10.5555/ho.1987.1")
        assertEquals(1987, half.year); assertEquals("10.5555/ho.1987.1", half.doi)
    }

    @Test fun `finding the list under its heading, in four languages`() {
        for (h in listOf("References", "REFERENCES", "## References", "7. References", "Bibliography", "Works Cited", "Literature", "Reference list:",
            "Références", "Bibliographie", "Literaturverzeichnis", "Literatur", "Quellen", "参考文献", "引用文献", "**References**")) {
            val text = "Intro text.\n\n$h\n\nOkafor, J. (2019). A title. A Press.\n"
            val s = RefList.find(text)
            assertNotNull("heading $h", s)
            assertEquals(1, RefList.entries(text, s!!).size)
        }
        assertNull(RefList.find("No list here.\nReferences are mentioned in a sentence only.\n"))
    }

    @Test fun `the last heading wins and an appendix ends the list`() {
        val text = "Contents\nReferences\n\nBody (Okafor, 2019).\n\nReferences\n\nOkafor, J. (2019). A title. A Press.\nTanaka, H. (2018). The slow archive. Harbour Lane Press.\n\nAppendix A\n\nSmith, J. (2001). Not an entry. Nowhere.\n"
        val s = RefList.find(text)!!
        val e = RefList.entries(text, s)
        assertEquals(2, e.size)
        assertEquals("Okafor, J. (2019). A title. A Press.", text.substring(e[0].start, e[0].end))
    }

    @Test fun `four layouts of a list`() {
        val a = "Okafor, J. A. (2019). Tidal memory in estuarine sediments. Journal of Coastal Studies, 12(3), 45–67."
        val b = "Tanaka, H. (2018). The slow archive: Notes on keeping (2nd ed.). Harbour Lane Press."
        fun count(body: String): List<RefEntry> { val t = "Text.\n\nReferences\n$body"; return RefList.entries(t, RefList.find(t)!!) }
        // one paragraph each
        assertEquals(2, count("$a\n$b\n").size)
        // labels, wrapped
        val labelled = count("[1] Okafor, J. A. (2019). Tidal memory in estuarine\nsediments. Journal of Coastal Studies, 12(3), 45–67.\n[2] $b\n")
        assertEquals(2, labelled.size); assertEquals(1, labelled[0].label); assertEquals("Journal of Coastal Studies", labelled[0].work.container)
        // hanging indent
        val hanging = count("Okafor, J. A. (2019). Tidal memory in estuarine\n    sediments. Journal of Coastal Studies, 12(3), 45–67.\nTanaka, H. (2018). The slow archive: Notes on keeping\n    (2nd ed.). Harbour Lane Press.\n")
        assertEquals(2, hanging.size); assertEquals("Tidal memory in estuarine sediments", hanging[0].work.title)
        // wrapped blocks with blank lines
        val blocks = count("\nOkafor, J. A. (2019). Tidal memory in estuarine\nsediments. Journal of Coastal Studies, 12(3), 45–67.\n\nTanaka, H. (2018). The slow archive: Notes on keeping\n(2nd ed.). Harbour Lane Press.\n")
        assertEquals(2, blocks.size); assertEquals("Harbour Lane Press", blocks[1].work.publisher)
    }

    @Test fun `a Japanese entry`() {
        val j = w("田中太郎 (2019). 河口の記憶. 沿岸研究, 12(3), 45–67.")
        assertEquals("田中太郎", families(j)); assertEquals(2019, j.year); assertEquals("12", j.volume)
    }
}
