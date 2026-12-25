package com.eumeter.eureferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Files of other programs, field by field (the fifth walk's 11 and 12): nothing in the wrong place, nothing dropped unsaid. Made-up works only. */
class ReadersTest {
    private fun works(name: String, text: String) = Shelf.gathered(name, text).works
    private fun people(v: Any?) = Json.list(v).map { val p = Json.obj(it)!!; listOf(p["family"], p["given"], p["suffix"], p["literal"]).joinToString("|") { x -> x?.toString().orEmpty() } }
    private fun author(bib: String) = people(works("a.bib", "@book{k, title={A made-up book of shores}, author={$bib}, year=2001}").single().csl["author"]).joinToString(" ; ")
    private fun title(bib: String) = works("a.bib", "@book{k, title={$bib}, author={Berg, Ada}, year=2001}").single().csl["title"]

    // ── EndNote, PubMed ──────────────────────────────────────────────────

    @Test fun aTitleInSeveralStylesKeepsItsBlanks() {
        fun st(face: String, s: String) = "<style face=\"$face\" font=\"default\" size=\"100%\">$s</style>"
        val g = Shelf.gathered("a.xml", "<?xml version=\"1.0\"?><xml><records>\n<record><ref-type name=\"Journal Article\">17</ref-type><contributors><authors><author>${st("normal", "Okafor, Jim 3rd")}</author></authors></contributors><auth-address>${st("normal", "Hull")}</auth-address><titles>\n<title>\n${st("normal", "Tidal memory in ")}${st("italic", "Spartina")}${st("normal", " marshes &amp; estuaries")}\n</title></titles><dates><year>${st("normal", "2019")}</year></dates><urls><related-urls><url>${st("normal", "https://example.org/a")}</url><url>${st("normal", "https://example.org/b")}</url></related-urls></urls><custom1>${st("normal", "One")}</custom1><label>${st("normal", "my shelf")}</label><research-notes>${st("normal", "What I think")}</research-notes></record></records></xml>")
        val w = g.works.single(); assertEquals("Tidal memory in Spartina marshes & estuaries", w.csl["title"]); assertEquals(listOf("Okafor|Jim|3rd|"), people(w.csl["author"]))
        assertEquals("https://example.org/a", w.csl["URL"]); for (x in listOf("Research notes: What I think", "Custom 1: One", "Label: my shelf", "URL: https://example.org/b")) assertTrue(x, x in Json.text(w.csl["note"]).lines())
        assertEquals(listOf("Not brought in: the author's address (1 work)."), g.left)
    }

    @Test fun anEndNoteLineGoesOnUnderItsOwnFieldOnly() {
        val g = Shelf.gathered("a.enw", "%0 Journal Article\n%A Okafor, Jane\n%A 田中, 玲\n%+ Department of Made-up Coasts,\n   Hull, United Kingdom. jane@example.org\n%T Tidal memory\n%D 2019\n%X An abstract of which 50% of\n%is made up.\n%F my label\n%M 99999999\n%< My own research note\n%U https://example.org/a\n%U https://example.org/b\n")
        val w = g.works.single(); assertEquals(listOf("Okafor|Jane||", "田中|玲||"), people(w.csl["author"])); assertEquals("An abstract of which 50% of %is made up.", w.csl["abstract"])
        for (x in listOf("Label: my label", "Accession number: 99999999", "Research notes: My own research note", "URL: https://example.org/b")) assertTrue(x, x in Json.text(w.csl["note"]).lines())
        assertEquals(listOf("Not brought in: the author's address (1 work)."), g.left)
        // works without their %0 line are works, each with its own people
        val two = works("b.enw", "%A Okafor, Jane\n%T A work with no such line\n%D 2019\n\n%A Lee, Bo\n%T A second\n%D 2001\n"); assertEquals(listOf(listOf("Okafor|Jane||"), listOf("Lee|Bo||")), two.map { people(it.csl["author"]) })
        // and an empty line inside one work does not cut it
        assertEquals(1, works("c.enw", "%0 Book\n%A Lee, Bo\n\n%T Mud\n%D 2001\n").size)
    }

    @Test fun whatFollowsANameIsNoPartOfIt() {
        assertEquals(listOf("Okafor|J|3rd|", "Berg|Ada|Jr|"), people(works("a.nbib", "PMID- 1\nTI  - Mud\nAU  - Okafor J 3rd\nAU  - Berg, Ada Jr\nDP  - 2018\n").single().csl["author"]).let { l -> listOf(l[0], people(works("b.nbib", "PMID- 1\nTI  - Mud\nFAU - Berg, Ada Jr\nDP  - 2018\n").single().csl["author"]).single()) })
    }

    // ── BibTeX ───────────────────────────────────────────────────────────

    @Test fun bibTeXsNames() {
        for (x in listOf("King, Martin L., Jr.", "King, Jr., Martin L.", "Martin L. King Jr.", "given={Martin L.}, family=King, suffix=Jr.")) assertEquals(x, "King|Martin L.|Jr.|", author(x))
        assertEquals("van Okafor|Jane||", author("given=Jane, family=Okafor, prefix=van, useprefix=true")); assertEquals("van Gogh|Vincent||", author("van Gogh, Vincent")); assertEquals("|||World Health Organization ; Okafor|J||", author("{World Health Organization} and Okafor, J")); assertEquals("van Beethoven|Ludwig||", author("Ludwig van Beethoven")); assertEquals("Ørsted|Hans||", author("{\\O}rsted, Hans")); assertEquals("Lee|Bo||", author("Bo Lee"))
    }

    @Test fun aPaperHasItsProceedingsYear() {
        val w = works("a.bib", "@inproceedings{c, crossref={p}, title={The paper}, author={Lee, Bo}, pages={1--9}}\n@proceedings{p, title={Proceedings of the made-up meeting}, year=1999, editor={Smith, Ann}, publisher={Hull Press}}\n@xdata{x, publisher={Quay Books}, location={Lund}}\n@book{b, xdata={x}, title={A book}, author={Lee, Bo}, date={2001}}\n")
        assertEquals(3, w.size); val c = w[0].csl; assertEquals("Proceedings of the made-up meeting", c["container-title"]); assertEquals(1999, CslJson.year(c["issued"]).first); assertEquals("Hull Press", c["publisher"]); assertEquals("The paper", c["title"]); assertEquals(listOf("Smith|Ann||"), people(c["editor"]))
        assertEquals("Lund", w[2].csl["publisher-place"])
    }

    @Test fun wordsForAYearAndADayAreKept() {
        assertEquals("in press", CslDate.show(works("a.bib", "@article{k, title={T of it}, author={Lee, Bo}, year={in press}}").single().csl["issued"]))
        assertEquals("2019/03/04", CslDate.show(works("a.bib", "@article{k, title={T of it}, author={Lee, Bo}, year=2019, month=mar, day=4}").single().csl["issued"]))
    }

    @Test fun texInATitle() {
        assertEquals("Homo in H<sub>2</sub>O at 5°C, α-helix & β", title("{\\it Homo} in H\$_2\$O at 5\$^\\circ\$C, \$\\alpha\$-helix \\& \$\\beta\$"))
        assertEquals("“quotes” and … the end – of 5 €, \$7", title("``quotes'' and \\ldots{} the end \\textendash{} of 5 \\euro, \\\$7").toString().replace(Regex(" +"), " "))
        assertEquals("E. coli and CO<sub>2</sub>", title("\\emph{E. coli} and CO\\textsubscript{2}")); assertEquals("x<sup>12</sup> and Études", title("\$x^{12}\$ and {\\'E}tudes")); assertEquals("It’s the '90s", title("It’s the '90s"))
    }

    @Test fun ourOwnFilesKeepWhatTheyCan() {
        val o = mapOf("id" to "eureferences/abcdefghijkmnpqr", "type" to "article-journal", "title" to "A made-up paper of shores & tides", "author" to listOf(mapOf("family" to "King", "given" to "Martin L.", "suffix" to "Jr.")), "issued" to mapOf("date-parts" to listOf(listOf(2019.0, 3.0, 4.0))), "abstract" to "One.\n\nTwo, 50% & more.", "PMID" to "99", "PMCID" to "PMC9", "container-title" to "Journal of Mud")
        val dir = java.nio.file.Files.createTempDirectory("readers").toFile(); try { val s = Shelf(dir) { f, t -> f.writeText(t) }; s.bringIn(listOf(o), "2026-12-25T10:00:00Z")
            for (how in Out.entries) { val c = works("x." + how.ending, s.export(how)).single().csl; assertEquals("$how", listOf("King|Martin L.|Jr.|"), people(c["author"])); assertEquals("$how", "2019/03/04", CslDate.show(c["issued"])); assertEquals("$how", "One.\n\nTwo, 50% & more.", c["abstract"]); assertEquals("$how", "99", c["PMID"]); assertEquals("$how", "PMC9", c["PMCID"]); assertNull("$how", c["archive"]) }
        } finally { dir.deleteRecursively() }
    }
}
