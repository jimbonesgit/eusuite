package com.eumeter.eureferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Shapes a real library of thousands of works showed the rules had wrong, with invented works in their place. */
class FromARealLibraryTest {
    private fun names(s: String) = InText.read(s).flatMap { it.refs }.map { it.authors to it.year }

    @Test fun `names that looked like something else`() {
        assertEquals(listOf(listOf("Nowak", "May") to 1992), names("It holds (Nowak & May, 1992)."))
        assertEquals(listOf(listOf("May") to 1973), names("It holds (May et al., 1973)."))
        assertEquals(listOf(listOf("vonHoldt") to 2016), names("It holds (vonHoldt et al., 2016)."))
        assertEquals(listOf(listOf("deMenocal") to 2004), names("As deMenocal (2004) said."))
        assertEquals(listOf(listOf("Langland‐Hassan") to 2020), names("It holds (Langland‐Hassan, 2020)."))
        assertEquals(listOf(listOf("Ashton–Jim") to 2007), names("It holds (Ashton–Jim et al., 2007)."))
        assertEquals(listOf(listOf("van Leeuwen") to 2025), names("It holds (van Leeuwen et al., 2025)."))
        // and what is still only a month or a part of the paper
        for (s in listOf("It rained (May 2019).", "It rained (in March 2019).", "It rained (June and July 2019).", "Seen (Section 4, 2019).")) assertEquals(s, 0, names(s).size)
    }

    private fun work(title: String, year: Int, vararg who: String) = Work(title = title, year = year, type = "article", authors = who.map { Person(it, "A.") })
    @Test fun `et al is never one other name, and a name is the one spelled`() {
        val sun = work("Rhythm in pairs", 2020, "Sun", "Yu"); val suns = work("Rhythm in crowds", 2020, "Sun", "Yu", "Abe")
        val waal = work("Bonds", 2013, "Clay", "Waal"); val deWaal = work("Comfort", 2013, "Clay", "de Waal")
        val r = Resolver(ListLibrary(listOf(sun, suns, waal, deWaal)))
        fun one(s: String) = (r.resolve(InText.read("It holds ($s).")[0].refs[0]) as Resolution.One).work
        assertEquals(suns, one("Sun et al., 2020")); assertEquals(sun, one("Sun & Yu, 2020"))
        assertEquals(waal, one("Clay & Waal, 2013")); assertEquals(deWaal, one("Clay & de Waal, 2013"))
        // alone, the two-author work is still found by a careless "et al."
        assertEquals(sun, (Resolver(ListLibrary(listOf(sun))).resolve("Sun et al. 2020") as Resolution.One).work)
    }

    @Test fun `an old Wiley DOI keeps the part after its angle brackets`() {
        val doi = "10.1002/1521-3803(20010801)45:4<251::aid-food251>3.0.co;2-v"
        assertEquals(doi, RefList.parse("Negi, A. (2001). Moth bean. Die Nahrung, 45(4), 251–254. https://doi.org/$doi").work.doi)
    }

    @Test fun `BibTeX keeps a name with a comma in it, and gives up LaTeX in a title`() {
        val w = Work(title = "Imitation (\\textit{Pan troglodytes})", year = 2004, type = "article", authors = listOf(Person("Abe, Bo, and Co", "Cy")))
        val back = BibTex.parse(BibTex.write(listOf(w))).single()
        assertEquals(w.authors, back.authors); assertEquals("Imitation (Pan troglodytes)", back.title)
    }

    @Test fun `thousands of works are searched in no time`() {
        val lib = ListLibrary((1..5000).map { work("Paper $it on things", 1990 + it % 35, "Author" + (it % 900).toString(26).map { c -> 'a' + c.digitToInt(26) }.joinToString(""), "Other") })
        val r = Resolver(lib); val t = System.nanoTime()
        repeat(300) { r.resolve(InText.read("It holds (Authorb${'a' + it % 26} & Other, ${1990 + it % 35}).")[0].refs[0]) }
        val ms = (System.nanoTime() - t) / 1_000_000
        assertTrue("$ms ms", ms < 5000)
    }
}

/** Capitals put on by rule, and the words they leave alone. */
class CapitalsTest {
    @Test fun `English titles take capitals, names and species keep theirs`() {
        fun h(s: String, l: String = "") = Capitals.headline(s, l)
        assertEquals("Joint Drumming: Social Context Facilitates Synchronization in Preschool Children", h("Joint drumming: social context facilitates synchronization in preschool children"))
        assertEquals("Corpus Callosum across the Lifespan in Baboons (Papio anubis): A Cross-Sectional Study", h("Corpus callosum across the lifespan in baboons (Papio anubis): a cross-sectional study"))
        assertEquals("Two-by-Two Work in eLife and mRNA of In-Group Norms", h("Two-by-two work in eLife and mRNA of in-group norms"))
        assertEquals("What Is It For?", h("What is it for?"))
        assertEquals("Das Archiv und die langsame Zeit", h("Das Archiv und die langsame Zeit"))
        assertEquals("Sur la route", h("Sur la route", "fr")); assertEquals("遅い書庫", h("遅い書庫")); assertEquals("", h(""))
    }
    @Test fun `a subtitle opens with a capital`() {
        assertEquals("Responses to intruders: A playback study", Capitals.afterColon("Responses to intruders: a playback study"))
        assertEquals("A note: eLife and others", Capitals.afterColon("A note: eLife and others"))
    }
}
