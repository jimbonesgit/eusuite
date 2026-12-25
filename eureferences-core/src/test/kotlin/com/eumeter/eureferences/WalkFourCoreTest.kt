package com.eumeter.eureferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** What the fourth reader found in the core (2026-12-25), each held: made-up works and made-up files only. */
class WalkFourCoreTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun shelf() = Shelf(tmp.newFolder()) { f, t -> f.writeText(t) }
    private val now = "2026-12-25T10:00:00Z"
    private fun bib(key: String, title: String, who: String = "Berg, Ada", year: Int = 2019, more: String = "") = "@article{$key,\n  title = {$title},\n  author = {$who},\n  year = {$year}$more\n}\n"

    // ── 1: a citation key is not a work ──────────────────────────────────

    @Test fun twoFilesWhoseKeysMeetKeepBothWorksAndEachFileStillUpdatesItsOwn() {
        val s = shelf()
        val a = bib("smith2020", "Mud and silt in the made-up estuary", "Smith, Ann", 2020) + bib("lee2001", "A made-up book of tides", "Lee, Bo", 2001)
        val b = bib("smith2020", "Grain prices in a made-up market town", "Smith, Carl", 2020) + bib("lee2001", "Reading rooms of the made-up north", "Lee, Dana", 2001)
        assertEquals("2 works added.", s.bringIn(Shelf.gathered("keyA.bib", a), now).words())
        val second = s.bringIn(Shelf.gathered("keyB.bib", b), now)
        assertEquals("2 works added, 2 of them kept beside other works that have the same citation keys.", second.words())
        assertEquals(setOf("Mud and silt in the made-up estuary", "A made-up book of tides", "Grain prices in a made-up market town", "Reading rooms of the made-up north"), s.all().map { it.work.title }.toSet())
        assertTrue(second.details.toString(), second.details.any { it.startsWith("Kept beside another work that has the same citation key: smith2020") })
        // the second person's works keep the key they are cited by
        assertEquals(listOf("smith2020", "smith2020"), s.all().filter { it.work.authors.first().family == "Smith" }.map { it.work.key })
        // either file again: nothing is added twice, nothing is replaced
        assertEquals("2 already here, unchanged.", s.bringIn(Shelf.gathered("keyB.bib", b), now).words())
        assertEquals("2 already here, unchanged.", s.bringIn(Shelf.gathered("keyA.bib", a), now).words())
        assertEquals(4, s.size)
        // a newer export of the second file brings ITS work up to date, and leaves the first file's alone
        val newer = b.replace("year = {2020}", "year = {2020},\n  volume = {7}")
        assertEquals("1 updated, 1 already here, unchanged.", s.bringIn(Shelf.gathered("keyB.bib", newer), now).words())
        assertEquals(4, s.size); assertEquals("7", s.all().single { it.work.title.startsWith("Grain") }.work.volume); assertEquals("", s.all().single { it.work.title.startsWith("Mud") }.work.volume)
        // and one whose title was put right, with nothing else to know it by, is only likely that work: it is kept apart, counted, named, and stands in Duplicates
        val put = s.bringIn(Shelf.gathered("keyA.bib", a.replace("Mud and silt in the made-up estuary", "Mud and silts in the made-up estuary")), now)
        assertEquals("1 work added, 1 of them kept apart because it may be a work you have (see Duplicates), 1 already here, unchanged.", put.words()); assertTrue(put.details.toString(), put.details.any { it.startsWith("May be a work you have, kept apart") && "Mud and silts" in it })
        assertEquals(5, s.size); assertEquals(false, Doubles.groups(s.placed()).single().sure)
    }

    @Test fun aWorkChangedHereIsStillKnownForTheOneItsFileGave() {
        val s = shelf(); val a = bib("okafor2019", "Tidal memory in estuarine sediments", "Okafor, Jane")
        s.bringIn(Shelf.gathered("a.bib", a), now)
        val i = s.all().single(); s.keep(i.id, i.work.copy(title = "Something else entirely, typed by hand"), now)
        assertEquals("1 already here, unchanged.", s.bringIn(Shelf.gathered("a.bib", a), now).words()); assertEquals(1, s.size); assertEquals("Something else entirely, typed by hand", s.all().single().work.title)
    }

    @Test fun twinsInsideOneFileAreKeptToBeLookedAtAndOnlyTheVerySameEntryIsTakenOnce() {
        val s = shelf()
        val one = bib("k", "Mud and silt in the made-up estuary"); val near = bib("k", "Mud and silt in the made-up estuary", more = ",\n  volume = {3}"); val other = bib("k", "Grain prices in a made-up market town", "Smith, Carl")
        val b = s.bringIn(Shelf.gathered("odd.bib", one + near + other + one), now)
        assertEquals("3 works added, 1 of them kept apart because it may be a work you have (see Duplicates), 1 of them kept beside another work that has the same citation key, 1 appeared more than once in the file.", b.words()); assertEquals(3, s.size)
        // the near twins are what Duplicates shows
        assertEquals(1, Doubles.of(s.placed()).size); assertEquals(2, Doubles.of(s.placed()).single().size)
        // the same file again adds nothing and changes nothing
        val again = s.bringIn(Shelf.gathered("odd.bib", one + near + other + one), now)
        assertEquals("3 already here, unchanged, 1 appeared more than once in the file.", again.words()); assertEquals(3, s.size); assertNull(again.change)
        // a near twin under ANOTHER key in the same file is kept too
        val t = shelf(); val c = t.bringIn(Shelf.gathered("careless.bib", bib("a", "Salt of the made-up estuary") + bib("b", "Salt of the made-up estuary", more = ",\n  pages = {1--9}")), now)
        assertEquals("2 works added, 1 of them kept apart because it may be a work you have (see Duplicates).", c.words()); assertEquals(1, Doubles.of(t.placed()).size)
    }

    @Test fun ourOwnExportAndZoterosAddressesAreStillTheWorkItself() {
        val s = shelf(); s.bringIn(Shelf.gathered("a.bib", bib("k", "Mud and silt in the made-up estuary")), now)
        val out = s.export("x.json", arranged = true)
        val t = shelf(); assertEquals("1 work added.", t.bringIn(Shelf.gathered("x.json", out), now).words())
        assertEquals("1 already here, unchanged.", t.bringIn(Shelf.gathered("x.json", out), now).words())
        // an address names one work, whatever its title became
        val z = mapOf<String, Any?>("id" to "http://zotero.org/users/5/items/AAAA1111", "type" to "book", "title" to "First title of the made-up book")
        t.bringIn(listOf(z), now); assertEquals("1 updated.", t.bringIn(listOf(z + ("title" to "A wholly other name")), now).words()); assertEquals(2, t.size)
    }

    // ── 2: EndNote's and PubMed's files ──────────────────────────────────

    @Test fun anEndNoteTaggedFileIsReadFieldByField() {
        val enw = "%0 Journal Article\n%A Okafor, Jane A.\n%A Lindqvist, Bo\n%T Tidal memory in estuarine sediments\n%J Journal of Made-up Tides\n%D 2019\n%8 Mar 4\n%V 12\n%N 3\n%P 45-67\n%R 10.5555/made.up.1\n%X A made-up abstract\nthat goes on.\n%K sediment\n%K tides\n%Z A note of mine\n\n" +
            "%0 Book\n%A World Health Organization,\n%T A made-up handbook\n%I Made-up Press\n%C Lyon\n%D 2001\n%@ 978-0-00-000000-2\n\n%0 Generic\n%X only an abstract\n"
        val g = Shelf.gathered("made-up.enw", enw)
        assertEquals(2, g.works.size); assertEquals(1, g.unread); assertTrue(g.left.single(), g.left.single().startsWith("The entry that begins at line 26 has neither a title"))
        val (w, csl) = CslJson.sourced(listOf(g.works[0].csl)).first()
        assertEquals("Tidal memory in estuarine sediments", w.title); assertEquals(listOf("Okafor", "Lindqvist"), w.authors.map { it.family }); assertEquals("Jane A.", w.authors[0].given); assertEquals(2019, w.year); assertEquals(3, w.month)
        assertEquals("Journal of Made-up Tides", w.container); assertEquals("12", w.volume); assertEquals("3", w.issue); assertEquals("45–67", w.pages); assertEquals("10.5555/made.up.1", w.doi); assertEquals("article", w.type)
        assertEquals("A made-up abstract that goes on.", csl["abstract"]); assertEquals(listOf("sediment", "tides"), g.works[0].tags.map { it.name }); assertEquals("A note of mine", g.works[0].notes.single().text)
        val (b, bc) = CslJson.sourced(listOf(g.works[1].csl)).first()
        assertEquals("book", b.type); assertTrue(b.authors.single().literal); assertEquals("World Health Organization", b.authors.single().family); assertEquals("Lyon", b.place); assertEquals("978-0-00-000000-2", bc["ISBN"])
        // brought in, and again: nothing twice
        val s = shelf(); assertEquals("2 works added, 1 entry could not be read.", s.bringIn(g, now).words()); assertEquals("2 already here, unchanged, 1 entry could not be read.", s.bringIn(Shelf.gathered("made-up.enw", enw), now).words())
        // by what it holds, whatever it is called
        assertEquals(2, Shelf.gathered("export.txt", enw).works.size); assertFalse(Shelf.gathered("export.txt", enw).guessed)
    }

    @Test fun anEndNoteXmlFileIsReadFieldByField() {
        fun st(s: String) = "<style face=\"normal\" font=\"default\" size=\"100%\">$s</style>"
        val xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<xml><records>\n<record><ref-type name=\"Journal Article\">17</ref-type><contributors><authors><author>${st("Okafor, Jane A.")}</author><author>${st("Lindqvist, Bo")}</author></authors></contributors>" +
            "<titles><title>${st("Tidal memory in estuarine sediments")}</title><secondary-title>${st("Journal of Made-up Tides")}</secondary-title></titles><periodical><full-title>${st("Journal of Made-up Tides")}</full-title></periodical>" +
            "<pages>${st("45-67")}</pages><volume>${st("12")}</volume><number>${st("3")}</number><keywords><keyword>${st("sediment")}</keyword><keyword>${st("tides")}</keyword></keywords><dates><year>${st("2019")}</year></dates>" +
            "<electronic-resource-num>${st("10.5555/made.up.1")}</electronic-resource-num><abstract>${st("A made-up abstract &amp; more.")}</abstract></record>\n" +
            "<record><ref-type name=\"Book Section\">5</ref-type><contributors><authors><author>${st("Haddad, Samir")}</author></authors><secondary-authors><author>${st("Berg, Ada")}</author></secondary-authors></contributors><titles><title>${st("A made-up chapter")}</title><secondary-title>${st("A made-up handbook")}</secondary-title></titles><dates><year>${st("2001")}</year></dates><publisher>${st("Made-up Press")}</publisher></record>\n</records></xml>\n"
        val g = Shelf.gathered("made-up.xml", xml)
        assertEquals(2, g.works.size); assertEquals(0, g.unread)
        val (w, csl) = CslJson.sourced(listOf(g.works[0].csl)).first()
        assertEquals("Tidal memory in estuarine sediments", w.title); assertEquals(listOf("Okafor", "Lindqvist"), w.authors.map { it.family }); assertEquals(2019, w.year); assertEquals("Journal of Made-up Tides", w.container)
        assertEquals("12", w.volume); assertEquals("3", w.issue); assertEquals("10.5555/made.up.1", w.doi); assertEquals("A made-up abstract & more.", csl["abstract"]); assertEquals(listOf("sediment", "tides"), g.works[0].tags.map { it.name })
        val c = CslJson.sourced(listOf(g.works[1].csl)).first().first
        assertEquals("chapter", c.type); assertEquals("A made-up handbook", c.container); assertEquals("Berg", c.editors.single().family); assertEquals("Made-up Press", c.publisher)
        // XML of another kind, and XML that is cut off, are said as what they are, with nothing added
        try { Shelf.gathered("other.xml", "<feed><entry/></feed>"); fail() } catch (e: Shelf.Unread) { assertEquals("an EndNote XML export", e.kind); assertTrue(e.why, e.why.contains("not an EndNote export")) }
        try { Shelf.gathered("cut.xml", xml.take(600)); fail() } catch (e: Shelf.Unread) { assertEquals("an EndNote XML export", e.kind); assertTrue(e.why, e.why.startsWith("line ")) }
    }

    @Test fun aPubMedFileIsReadFieldByField() {
        val nbib = "PMID- 99000001\nOWN - NLM\nTI  - Tidal memory in estuarine sediments: a made-up study that has a long title which\n      goes on to a second line.\nAB  - A made-up abstract, long enough\n      to go on.\nFAU - Okafor, Jane A\nAU  - Okafor JA\nFAU - Lindqvist, Bo\nAU  - Lindqvist B\n" +
            "LA  - eng\nPT  - Journal Article\nDP  - 2019 Mar 4\nTA  - J Made-up Tides\nJT  - Journal of Made-up Tides\nVI  - 12\nIP  - 3\nPG  - 45-67\nLID - 10.5555/made.up.1 [doi]\nMH  - Sediment\nMH  - *Tides\nIS  - 0000-0019 (Print)\n\n" +
            "PMID- 99000002\nTI  - A second made-up record.\nAU  - Haddad S\nDP  - 2020 Mar-Apr\nJT  - Journal of Made-up Tides\n"
        val g = Shelf.gathered("pubmed-made-up.nbib", nbib)
        assertEquals(2, g.works.size); assertEquals(0, g.unread); assertTrue(g.left.toString(), g.left.isEmpty())
        val (w, csl) = CslJson.sourced(listOf(g.works[0].csl)).first()
        assertEquals("Tidal memory in estuarine sediments: a made-up study that has a long title which goes on to a second line", w.title); assertEquals(listOf("Okafor", "Lindqvist"), w.authors.map { it.family }); assertEquals("Jane A", w.authors[0].given)
        assertEquals(2019, w.year); assertEquals(3, w.month); assertEquals("Journal of Made-up Tides", w.container); assertEquals("12", w.volume); assertEquals("3", w.issue); assertEquals("10.5555/made.up.1", w.doi)
        assertEquals("99000001", csl["PMID"]); assertEquals("A made-up abstract, long enough to go on.", csl["abstract"]); assertEquals("0000-0019", csl["ISSN"]); assertEquals(listOf("Sediment", "Tides"), g.works[0].tags.map { it.name })
        val second = CslJson.sourced(listOf(g.works[1].csl)).first().first
        assertEquals("A second made-up record", second.title); assertEquals(2020, second.year); assertEquals("Haddad", second.authors.single().family); assertEquals("S", second.authors.single().given)
        assertEquals("2 works added.", shelf().bringIn(g, now).words())
    }

    @Test fun textThatDoesNotSayWhatItIsIsAGuessAndMarkedAsOne() {
        val list = "Milk 2 litres, eggs, and bread for the week of 2024\nOkafor, J. A. (2019). Tidal memory in estuarine sediments. Journal of Made-up Tides, 12(3), 45-67.\n"
        assertTrue(Shelf.gathered("refs.txt", list).guessed); assertTrue(Shelf.gathered("", list).guessed)
        assertFalse(Shelf.gathered("a.bib", bib("k", "Mud and silt in the made-up estuary")).guessed); assertFalse(Shelf.gathered("", bib("k", "Mud and silt in the made-up estuary")).guessed)
        assertEquals("“x.enw” does not read as an EndNote export: no line begins a work with “%0”.", Shelf.whyNothing("x.enw", "nothing here"))
        assertEquals("“x.nbib” does not read as a PubMed export: no line begins a work with “PMID-”.", Shelf.whyNothing("x.nbib", "nothing here"))
    }

    // ── 5: too deep ──────────────────────────────────────────────────────

    @Test fun aFileOfNothingButOpenBracketsIsSaidAndEndsNothing() {
        try { Shelf.gathered("deep.json", "[".repeat(200_000)); fail() } catch (e: Shelf.Unread) { assertEquals("JSON", e.kind); assertTrue(e.why, e.why.contains("more than ${Json.DEEPEST} deep")) }
        try { Json.parse("{\"a\":".repeat(100_000) + "1" + "}".repeat(100_000)); fail() } catch (e: Json.Bad) { assertTrue(e.message, e.message!!.contains("deep")) }
        // what is deep as real files are is read
        assertEquals(listOf(listOf(listOf(1.0))), Json.parse("[[[1]]]"))
    }

    // ── 6: CSL-JSON, RIS, RDF: nothing dropped without a word ────────────

    @Test fun namesAndDatesGivenAsWordsAreReadAndWhatIsNoWorkIsCalledThat() {
        val json = """[
  {"id": "a", "type": "article-journal", "title": "Tidal memory in estuarine sediments", "author": "Okafor, Jane A.", "issued": "2019-03-04"},
  {"id": "b", "type": "book", "title": "A made-up book of tides", "author": ["Lee, Bo", {"family": "Berg", "given": "Ada"}], "issued": 2001},
  {"id": "c", "type": "book", "title": 17, "author": [{"family": "Haddad", "given": "Samir"}]},
  {"foo": 1},
  {"type": "book"},
  "not an entry",
  42
]"""
        val g = Shelf.gathered("part.json", json)
        assertEquals(3, g.works.size); assertEquals(4, g.unread)
        val a = CslJson.sourced(listOf(g.works[0].csl)).first().first; assertEquals("Okafor", a.authors.single().family); assertEquals("Jane A.", a.authors.single().given); assertEquals(2019, a.year); assertEquals(3, a.month)
        val b = CslJson.sourced(listOf(g.works[1].csl)).first().first; assertEquals(listOf("Lee", "Berg"), b.authors.map { it.family }); assertEquals(2001, b.year)
        assertTrue(g.left.toString(), g.left.any { it == "2 entries of the list are not works (a work stands in { }): they could not be read." })
        assertTrue(g.left.toString(), g.left.any { it == "2 entries have neither a title nor an author: they are not works, and were left out." })
        assertTrue(g.left.toString(), g.left.any { it.startsWith("1 work's title is not written as text") })
        val br = shelf().bringIn(g, now); assertEquals("3 works added, 4 entries could not be read.", br.words()); assertEquals(0, br.notWorks)
        // a list of things that are no works: nothing, and why
        val none = Shelf.gathered("notlib-list.json", """[{"foo": 1}, {"bar": [1, 2]}]"""); assertTrue(none.works.isEmpty()); assertEquals(2, none.unread)
    }

    @Test fun aJsonFileCutOffGivesItsWholeEntriesAndSaysTheLine() {
        val whole = (1..5).joinToString(",\n") { """  {"id": "w$it", "type": "book", "title": "Made-up book number $it of the estuary", "author": [{"family": "Berg", "given": "Ada"}]}""" }
        val cut = "[\n$whole,\n  {\"id\": \"w6\", \"type\": \"book\", \"title\": \"Cut of"
        val g = Shelf.gathered("cut.json", cut)
        assertEquals(5, g.works.size); assertEquals(1, g.unread)
        assertEquals("The file cannot be read from line 7 on (a text in quotes is never closed): it may be cut off there. The 5 whole entries before that were read; what comes after was not.", g.left.single())
        // broken at its very beginning: nothing to offer, and the line is said
        try { Shelf.gathered("bad.json", "[\n  {\"id\" \"w1\"}\n]"); fail() } catch (e: Shelf.Unread) { assertEquals("JSON", e.kind); assertEquals("line 2: a : is missing after a name", e.why) }
    }

    @Test fun anRdfFileThatIsCutOffIsSaidAsRdfWithItsLine() {
        try { Shelf.gathered("cut.rdf", "<rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\">\n <bib:Book rdf:about=\"#a\">\n  <dc:title>Cut"); fail() }
        catch (e: Shelf.Unread) { assertEquals("a Zotero RDF export", e.kind); assertTrue(e.why, e.why.startsWith("line ")); assertFalse(e.message!!.contains("JSON")) }
    }

    @Test fun aRisRecordWithoutATitleIsSaidAndOneWithNothingIsCounted() {
        val ris = "TY  - JOUR\nAU  - Berg, Ada\nPY  - 2019\nER  - \n\nTY  - JOUR\nAU  - Lee, Bo\nTI  - A made-up article of tides\nPY  - 2001\nER  - \n\nTY  - JOUR\nPY  - 2003\nER  - \n"
        val g = Shelf.gathered("odd.ris", ris)
        assertEquals(2, g.works.size); assertEquals(1, g.unread)
        assertTrue(g.left.toString(), g.left.any { it == "1 entry has no title (TI): the one that begins at line 1. It was taken with what it has." })
        assertTrue(g.left.toString(), g.left.any { it == "The entry that begins at line 12 has neither a title (TI) nor a name (AU): it was left out." })
    }

    @Test fun cyrillicInWindowsWritingAndUtf16WithoutItsMarkAreReadAndSaid() {
        val text = "@book{k,\n  title = {Память приливов в осадках устья},\n  author = {Иванова, Анна},\n  year = {2019}\n}\n"
        val w = FileText.read(text.toByteArray(charset("windows-1251")), "ru.bib")
        assertEquals(text, w.text); assertTrue(w.said, w.said!!.contains("Windows-1251 (Cyrillic)"))
        val k = FileText.read(text.toByteArray(charset("KOI8-R")), "koi.bib"); assertEquals(text, k.text); assertTrue(k.said, k.said!!.contains("KOI8-R"))
        // a Western file is still Western
        val fr = "@book{k,\n  title = {Mémoire des marées},\n  author = {Lefèvre, Zoé},\n  year = {2019}\n}\n"
        FileText.read(fr.toByteArray(charset("windows-1252")), "fr.bib").let { assertEquals(fr, it.text); assertTrue(it.said!!.contains("Windows-1252")) }
        for (set in listOf(Charsets.UTF_16LE, Charsets.UTF_16BE)) FileText.read(fr.toByteArray(set), "wide.bib").let { assertEquals(fr, it.text); assertTrue(it.said, it.said!!.contains("UTF-16")) }
        // UTF-8 says nothing, and what is no text is still refused
        assertNull(FileText.read(text.toByteArray(), "u.bib").said)
        try { FileText.read(byteArrayOf(0x50, 0x4B, 3, 4, 0, 0, 0, 0, 1, 2, 3, 0, 0, 9), "x.docx"); fail() } catch (e: FileText.NotText) { assertTrue(e.message!!.contains("not a text file")) }
    }
}
