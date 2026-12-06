package com.eumeter.eureferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MatcherTest {
    private fun kinds(r: DocumentReport) = r.issues.map { it.kind }
    private fun doc(body: String, list: String) = "$body\n\nReferences\n\n$list\n"

    private val okafor = "Okafor, J. A., Lindqvist, B., & Marchetti, C. (2019). Tidal memory in estuarine sediments. Journal of Coastal Studies, 12(3), 45–67."
    private val tanaka = "Tanaka, H. (2018). The slow archive: Notes on keeping (2nd ed.). Harbour Lane Press."
    private val brandtA = "Brandt, E. (2021a). The ledger and the tide. Memory Quarterly, 8(4), 201–230."
    private val brandtB = "Brandt, E. (2021b). Why do archives forget? Memory Quarterly, 8(1), 3–19."
    private val berg = "van der Berg, H., Müller, J., Sørensen, A., & García-Peña, I. (2020). Salt, silt and the long count. Annals of Shoreline Science, 31, e1042."

    @Test fun `a clean document has nothing to report, and links run both ways`() {
        val r = Matcher.check(Samples.CLEAN)
        assertEquals(emptyList<Issue>(), r.issues)
        assertEquals(6, r.entries.size)
        assertEquals(6, r.citations.sumOf { it.refs.size })
        assertEquals(6, r.links.size)
        val okaforEntry = r.entries.single { it.work.authors[0].family == "Okafor" }
        assertEquals("Okafor et al. 2019", r.citationsOf(okaforEntry).single().shown())
        val narrative = r.citations.single { it.narrative }.refs[0]
        assertEquals("Tanaka", r.entryOf(narrative)!!.work.authors[0].family)
        assertTrue(r.toText().contains("Nothing to report"))
    }

    @Test fun `cited but not listed`() {
        val r = Matcher.check(doc("Rain (Okafor et al., 2019) and wind (Novak, 2017).", okafor))
        assertEquals(listOf(IssueKind.CITED_NOT_LISTED), kinds(r))
        assertEquals("Novak 2017", r.issues[0].ref!!.shown())
    }

    @Test fun `listed but never cited`() {
        val r = Matcher.check(doc("Rain (Okafor et al., 2019).", "$okafor\n$tanaka"))
        assertEquals(listOf(IssueKind.LISTED_NOT_CITED), kinds(r))
        assertEquals("Tanaka", r.issues[0].entries[0].work.authors[0].family)
    }

    @Test fun `ambiguous when two entries fit, settled by the year letter`() {
        val unclear = Matcher.check(doc("Rain (Brandt, 2021).", "$brandtA\n$brandtB"))
        assertEquals(IssueKind.AMBIGUOUS, unclear.issues[0].kind)
        assertEquals(2, unclear.issues[0].entries.size)
        assertEquals(0, unclear.links.size)
        val clear = Matcher.check(doc("Rain (Brandt, 2021a) and more (Brandt, 2021b).", "$brandtA\n$brandtB"))
        assertEquals(emptyList<Issue>(), clear.issues)
        assertEquals("The ledger and the tide", clear.entryOf(clear.citations[0].refs[0])!!.work.title)
        assertEquals("Why do archives forget?", clear.entryOf(clear.citations[1].refs[0])!!.work.title)
    }

    @Test fun `year mismatch`() {
        val r = Matcher.check(doc("Rain (Tanaka, 2017) and (Okafor et al., 2019).", "$okafor\n$tanaka"))
        assertEquals(listOf(IssueKind.YEAR_MISMATCH), kinds(r))
        assertEquals(2, r.links.size)
        assertTrue(r.issues[0].message, r.issues[0].message.contains("Tanaka 2017") && r.issues[0].message.contains("2018"))
    }

    @Test fun `author spelling near miss`() {
        val r = Matcher.check(doc("Rain (Tanaca, 2018) and (Okafor, Lindqvist, & Marcheti, 2019).", "$okafor\n$tanaka"))
        assertEquals(listOf(IssueKind.AUTHOR_SPELLING, IssueKind.AUTHOR_SPELLING), kinds(r))
        assertEquals(2, r.links.size)
    }

    @Test fun `authors named differently from the entry`() {
        val r = Matcher.check(doc("Rain (Okafor, 2019) and (Tanaka et al., 2018).", "$okafor\n$tanaka"))
        assertEquals(listOf(IssueKind.AUTHORS_DIFFER, IssueKind.AUTHORS_DIFFER), kinds(r))
    }

    @Test fun `year letter on one side only`() {
        val r = Matcher.check(doc("Rain (Brandt, 2021).", brandtA))
        assertEquals(listOf(IssueKind.SUFFIX_UNCLEAR), kinds(r))
        assertEquals(1, r.links.size)
        // a letter the list does not have is a missing entry, not a loose fit
        val other = Matcher.check(doc("Rain (Brandt, 2021a) and (Brandt, 2021c).", "$brandtA\n$brandtB"))
        assertEquals(setOf(IssueKind.CITED_NOT_LISTED, IssueKind.LISTED_NOT_CITED), kinds(other).toSet())
    }

    @Test fun `duplicate entries`() {
        val twice = "Okafor, J., Lindqvist, B. and Marchetti, C. (2019) 'Tidal memory in estuarine sediments', Journal of Coastal Studies, 12(3), pp. 45–67."
        val r = Matcher.check(doc("Rain (Okafor et al., 2019).", "$okafor\n$twice"))
        assertTrue(kinds(r).contains(IssueKind.DUPLICATE_ENTRY))
        // one citation, two entries that fit: the program does not choose
        assertTrue(kinds(r).contains(IssueKind.AMBIGUOUS))
        val byDoi = Matcher.check(doc("Rain [1].", "[1] $okafor doi:10.5555/jcs.2019.0345\n[2] J. Okafor et al., “Tidal memory,” J. Coast. Stud., 2019, doi: 10.5555/JCS.2019.0345."))
        assertEquals(1, byDoi.issues(IssueKind.DUPLICATE_ENTRY).size)
        assertTrue(byDoi.issues(IssueKind.DUPLICATE_ENTRY)[0].message.contains("same DOI"))
        // the same authors and year with two different titles are two works
        assertEquals(0, Matcher.check(doc("(Brandt, 2021a; Brandt, 2021b)", "$brandtA\n$brandtB")).issues.size)
    }

    @Test fun `one unlisted work cited two ways`() {
        val r = Matcher.check(doc("Rain (Novak, 2017) and later (Nowak, 2017).", okafor))
        assertEquals(1, r.issues(IssueKind.CITED_INCONSISTENTLY).size)
        assertEquals(2, r.issues(IssueKind.CITED_NOT_LISTED).size)
    }

    @Test fun `diacritics particles and et al match`() {
        val r = Matcher.check(doc("North (Van Der Berg et al., 2020), again (Berg et al. 2020), and (van der Berg, Mueller, Sorensen, & Garcia-Pena, 2020).", berg))
        assertEquals(emptyList<Issue>(), r.issues)
        assertEquals(3, r.citationsOf(r.entries[0]).size)
    }

    @Test fun `numbered citations against a numbered list`() {
        val list = "[1] J. A. Okafor, B. Lindqvist, and C. Marchetti, “Tidal memory in estuarine sediments,” Journal of Coastal Studies, vol. 12, no. 3, pp. 45–67, 2019.\n" +
            "[2] H. Tanaka, The Slow Archive, 2nd ed. Leeds: Harbour Lane Press, 2018.\n" +
            "[3] E. Brandt, “The ledger and the tide,” Memory Quarterly, vol. 8, no. 4, pp. 201–230, 2021."
        val r = Matcher.check(doc("Rain [1], wind [1, 2] and hail [5].", list))
        assertEquals(listOf(IssueKind.CITED_NOT_LISTED, IssueKind.LISTED_NOT_CITED), kinds(r))
        assertEquals(5, r.issues[0].ref!!.number)
        assertEquals("Brandt", r.issues[1].entries[0].work.authors[0].family)
        assertEquals(2, r.citationsOf(r.entries[0]).size)
        // the labels of the list itself are not citations
        assertEquals(3, r.citations.size)
    }

    @Test fun `numbered citations against a Vancouver list without brackets`() {
        val list = "1. Okafor JA, Lindqvist B, Marchetti C. Tidal memory in estuarine sediments. J Coast Stud. 2019;12(3):45-67.\n" +
            "2. Tanaka H. The slow archive. 2nd ed. Leeds: Harbour Lane Press; 2018."
        val r = Matcher.check(doc("Rain.¹ Wind [2].", list))
        assertEquals(emptyList<Issue>(), r.issues)
        assertEquals(2, r.links.size)
    }

    @Test fun `keys match through the library, or by their shape without one`() {
        val text = doc("Rain [@okafor2019] and \\cite{tanaka2018} and @brandt2021ledger.", "$okafor\n$tanaka\n$brandtA")
        assertEquals(emptyList<Issue>(), Matcher.check(text, Samples.library).issues)
        // without a library "okafor2019" still reads as Okafor 2019
        // (the word after the year in "brandt2021ledger" is not a year letter, so the list's 2021a is only a loose fit)
        assertEquals(listOf(IssueKind.SUFFIX_UNCLEAR), Matcher.check(text).issues.map { it.kind })
        assertEquals(3, Matcher.check(text).links.size)
        val missing = Matcher.check(doc("Rain [@nrho2020] and [@zzz].", okafor), Samples.library)
        assertEquals(2, missing.issues(IssueKind.CITED_NOT_LISTED).size)
        assertTrue(missing.issues[0].message.contains("Northern Rivers Health Organization"))
    }

    @Test fun `no reference list at all`() {
        val r = Matcher.check("Rain (Okafor et al., 2019) and nothing else.")
        assertEquals(listOf(IssueKind.NO_REFERENCE_LIST), kinds(r))
    }

    @Test fun `the report in words names every kind found`() {
        val r = Matcher.check(doc("Rain (Tanaka, 2017), (Novak, 2017) and (Tanaca, 2018).", "$okafor\n$tanaka"))
        val t = r.toText()
        for (title in listOf("Cited but not in the list (1)", "In the list but never cited (1)", "Year differs", "Author spelled differently")) assertTrue(t, t.contains(title))
        assertTrue(t, t.contains("line 1: Novak 2017 has no entry"))
    }
}
