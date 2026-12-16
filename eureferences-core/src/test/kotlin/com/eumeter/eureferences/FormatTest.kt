package com.eumeter.eureferences

import org.junit.Assert.assertEquals
import org.junit.Test

class FormatTest {
    private val article = Samples.work("okafor2019")
    private val book = Samples.work("tanaka2018")
    private val two = Samples.work("brandt2021forget")
    private val chapter = Samples.work("ferreira2020")
    private val four = Samples.work("vanderberg2020")
    private val body = Samples.work("nrho2020")

    @Test fun `in the text, author-date styles`() {
        assertEquals("Okafor et al., 2019", Formatter.inText(article, Style.APA7))
        assertEquals("Brandt & Tanaka, 2021", Formatter.inText(two, Style.APA7))
        assertEquals("Tanaka, 2018, p. 14", Formatter.inText(book, Style.APA7, locator = "p. 14"))
        assertEquals("Okafor, Lindqvist and Marchetti, 2019", Formatter.inText(article, Style.HARVARD))
        assertEquals("Brandt and Tanaka, 2021", Formatter.inText(two, Style.HARVARD))
        assertEquals("van der Berg et al., 2020", Formatter.inText(four, Style.HARVARD))
        assertEquals("Okafor et al. 2019", Formatter.inText(article, Style.CHICAGO))
        assertEquals("van der Berg et al. 2020", Formatter.inText(four, Style.CHICAGO))
        assertEquals("Tanaka 2018, 14", Formatter.inText(book, Style.CHICAGO, locator = "14"))
        assertEquals("Northern Rivers Health Organization, 2020", Formatter.inText(body, Style.APA7))
        assertEquals("Brandt, 2021a", Formatter.inText(Samples.work("brandt2021ledger"), Style.APA7, letter = "a"))
        assertEquals("(Okafor et al., 2019; Tanaka, 2018)", Formatter.bracket(listOf(Formatter.inText(article, Style.APA7), Formatter.inText(book, Style.APA7)), Style.APA7))
        assertEquals("Brandt and Tanaka (2021)", Formatter.narrative(two, Style.APA7))
        assertEquals("Okafor et al. (2019, p. 4)", Formatter.narrative(article, Style.APA7, locator = "p. 4"))
    }

    @Test fun `in the text, numbered styles`() {
        assertEquals("3", Formatter.inText(article, Style.IEEE, number = 3))
        assertEquals("[3, p. 4]", Formatter.bracket(listOf(Formatter.inText(article, Style.VANCOUVER, number = 3, locator = "p. 4")), Style.VANCOUVER))
        assertEquals("1–3, 5, 7, 8", Formatter.numbers(listOf(3, 1, 2, 5, 8, 7, 2)))
        assertEquals("Brandt and Tanaka [2]", Formatter.narrative(two, Style.IEEE, number = 2))
    }

    @Test fun `APA 7 entries`() {
        assertEquals("Okafor, J. A., Lindqvist, B., & Marchetti, C. (2019). Tidal memory in estuarine sediments. Journal of Coastal Studies, 12(3), 45–67. https://doi.org/10.5555/jcs.2019.0345", Formatter.entry(article, Style.APA7))
        assertEquals("Tanaka, H. (2018). The slow archive: Notes on keeping (2nd ed.). Harbour Lane Press.", Formatter.entry(book, Style.APA7))
        assertEquals("Brandt, E., & Tanaka, H. (2021). Why do archives forget? Memory Quarterly, 8(1), 3–19.", Formatter.entry(two, Style.APA7))
        assertEquals("Ferreira, L. M., & Novák, P. (2020). Counting what counts. In R. Adeyemi & S. Holm (Eds.), Measures of a life (pp. 101–128). Tern Street Books.", Formatter.entry(chapter, Style.APA7))
        assertEquals("van der Berg, H., Müller, J., Sørensen, A., & García-Peña, I. (2020). Salt, silt and the long count. Annals of Shoreline Science, 31, e1042.", Formatter.entry(four, Style.APA7))
        // the body is its own publisher, which APA does not repeat
        assertEquals("Northern Rivers Health Organization. (2020). Annual water report. https://example.org/water-2020", Formatter.entry(body, Style.APA7))
    }

    @Test fun `Harvard entries`() {
        assertEquals("Okafor, J.A., Lindqvist, B. and Marchetti, C. (2019) ‘Tidal memory in estuarine sediments’, Journal of Coastal Studies, 12(3), pp. 45–67. Available at: https://doi.org/10.5555/jcs.2019.0345.", Formatter.entry(article, Style.HARVARD))
        assertEquals("Tanaka, H. (2018) The slow archive: Notes on keeping. 2nd edn. Leeds: Harbour Lane Press.", Formatter.entry(book, Style.HARVARD))
        assertEquals("Ferreira, L.M. and Novák, P. (2020) ‘Counting what counts’, in Adeyemi, R. and Holm, S. (eds.) Measures of a life. Tern Street Books, pp. 101–128.", Formatter.entry(chapter, Style.HARVARD))
    }

    @Test fun `Chicago author-date entries`() {
        assertEquals("Okafor, Jane A., Bo Lindqvist, and Carla Marchetti. 2019. “Tidal Memory in Estuarine Sediments.” Journal of Coastal Studies 12 (3): 45–67. https://doi.org/10.5555/jcs.2019.0345.", Formatter.entry(article, Style.CHICAGO))
        assertEquals("Tanaka, Hiro. 2018. The Slow Archive: Notes on Keeping. 2nd ed. Harbour Lane Press.", Formatter.entry(book, Style.CHICAGO))
        assertEquals("Brandt, Eva, and Hiro Tanaka. 2021. “Why Do Archives Forget?” Memory Quarterly 8 (1): 3–19.", Formatter.entry(two, Style.CHICAGO))
        assertEquals("Ferreira, Luís M., and Petra Novák. 2020. “Counting What Counts.” In Measures of a Life, edited by Rotimi Adeyemi and Sigrid Holm, 101–28. Tern Street Books.", Formatter.entry(chapter, Style.CHICAGO))
    }

    @Test fun `Vancouver entries`() {
        assertEquals("1. Okafor JA, Lindqvist B, Marchetti C. Tidal memory in estuarine sediments. Journal of Coastal Studies. 2019;12(3):45-67. doi:10.5555/jcs.2019.0345", Formatter.entry(article, Style.VANCOUVER, 1))
        assertEquals("2. Tanaka H. The slow archive: Notes on keeping. 2nd ed. Leeds: Harbour Lane Press; 2018.", Formatter.entry(book, Style.VANCOUVER, 2))
        assertEquals("Brandt E, Tanaka H. Why do archives forget? Memory Quarterly. 2021;8(1):3-19.", Formatter.entry(two, Style.VANCOUVER))
        assertEquals("Ferreira LM, Novák P. Counting what counts. In: Adeyemi R, Holm S, editors. Measures of a life. Tern Street Books; 2020. p. 101-28.", Formatter.entry(chapter, Style.VANCOUVER))
        val seven = article.copy(authors = (1..7).map { Person("Author$it", "Given") })
        assertEquals("Author1 G, Author2 G, Author3 G, Author4 G, Author5 G, Author6 G, et al.", Formatter.entry(seven, Style.VANCOUVER).substringBefore(" Tidal"))
    }

    @Test fun `IEEE entries`() {
        assertEquals("[1] J. A. Okafor, B. Lindqvist, and C. Marchetti, “Tidal memory in estuarine sediments,” Journal of Coastal Studies, vol. 12, no. 3, pp. 45–67, 2019, doi: 10.5555/jcs.2019.0345.", Formatter.entry(article, Style.IEEE, 1))
        assertEquals("[2] H. Tanaka, The slow archive: Notes on keeping, 2nd ed. Leeds: Harbour Lane Press, 2018.", Formatter.entry(book, Style.IEEE, 2))
        assertEquals("E. Brandt and H. Tanaka, “Why do archives forget?” Memory Quarterly, vol. 8, no. 1, pp. 3–19, 2021.", Formatter.entry(two, Style.IEEE))
        assertEquals("H. van der Berg, J. Müller, A. Sørensen, and I. García-Peña, “Salt, silt and the long count,” Annals of Shoreline Science, vol. 31, p. e1042, 2020.", Formatter.entry(four, Style.IEEE))
    }

    @Test fun `what was written can be read back`() {
        // every style's own entry for an article gives the same work when the list reader reads it
        for (style in Style.values()) for (w in listOf(article, two)) {
            val back = RefList.parse(Formatter.entry(w, style, 1)).work
            val what = "${style.label}: ${Formatter.entry(w, style, 1)}"
            // (MLA names the first of three and writes "et al.": the list it wrote is cut, and read back as cut)
            if (back.etAl) assertEquals(what, w.authors[0].family, back.authors.single().family) else assertEquals(what, w.authors.map { it.family }, back.authors.map { it.family })
            assertEquals(what, w.year, back.year)
            // (Chicago and MLA put capitals on a title: the same words, not the same letters)
            assertEquals(what, Names.fold(w.title), Names.fold(back.title))
            assertEquals(what, w.container, back.container)
            assertEquals(what, w.volume, back.volume); assertEquals(what, w.issue, back.issue); assertEquals(what, w.pages, back.pages)
        }
        for (style in Style.values()) {
            val back = RefList.parse(Formatter.entry(book, style, 1)).work
            val what = "${style.label}: ${Formatter.entry(book, style, 1)}"
            assertEquals(what, "Tanaka", back.authors.single().family)
            assertEquals(what, 2018, back.year); assertEquals(what, Names.fold(book.title), Names.fold(back.title)); assertEquals(what, "Harbour Lane Press", back.publisher)
        }
    }

    @Test fun `style names as typed`() {
        assertEquals(Style.APA7, Style.of("apa")); assertEquals(Style.APA7, Style.of("APA 7")); assertEquals(Style.CHICAGO, Style.of("Chicago author-date"))
        assertEquals(Style.IEEE, Style.of("ieee")); assertEquals(Style.MLA, Style.of("mla")); assertEquals(null, Style.of("oscola"))
    }
}
