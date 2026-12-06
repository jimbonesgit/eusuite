package com.eumeter.eureferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The readings that are only safe with the document's list or the library to go by: numbers in round brackets,
 * MLA's name and page, family names of two words in a sentence, and which `@name` is a cite key. Each with the
 * things it must not match. Invented works only.
 */
class KnownLimitsTest {
    private fun kinds(r: DocumentReport) = r.issues.map { it.kind }
    private fun shown(r: DocumentReport) = r.citations.joinToString(" | ") { it.text }

    // ---- numbers in round brackets ----

    private val numbered = "1. Okafor JA, Lindqvist B, Marchetti C. Tidal memory in estuarine sediments. J Coast Stud. 2019;12(3):45-67.\n" +
        "2. Tanaka H. The slow archive. 2nd ed. Leeds: Harbour Lane Press; 2018.\n" +
        "3. Brandt E. The ledger and the tide. Mem Q. 2021;8(4):201-230."
    private fun vancouver(body: String) = Matcher.check("$body\n\nReferences\n\n$numbered\n")

    @Test fun `round-bracket numbers are citations against a numbered list`() {
        val r = vancouver("Sediment remembers (1). Others agree (2, 3), and the series is long (1–3). One page matters (2, p. 14).")
        assertEquals(emptyList<Issue>(), r.issues)
        assertEquals("(1) | (2, 3) | (1–3) | (2, p. 14)", shown(r))
        assertEquals(7, r.links.size)
        assertTrue(r.citations.all { it.round && it.kind == CiteKind.NUMBERED })
        assertEquals("p. 14", r.citations[3].refs.single().locator)
        assertEquals(3, r.citationsOf(r.entries[1]).size)
        // in the middle of a sentence, each after the thing it supports
        assertEquals("(1) | (2)", shown(vancouver("Rain (1) and wind (2) are both known, as is hail (3).").let { assertEquals(3, it.links.size); it }).substringBefore(" | (3)"))
    }

    @Test fun `round brackets that are not citations are left alone`() {
        fun none(body: String) = assertEquals(body, "", shown(vancouver(body)))
        // an enumeration: after a colon, a comma, "and"; and its first item, which follows a plain word
        none("There are three reasons: (1) cost, (2) time and (3) trust.")
        none("The options are (1) rain, (2) wind, or (3) hail.")
        none("We ask (1) whether it rains and (2) whether it matters.")
        // the number of an equation, a figure, a step
        none("See equation (2), Eq. (1), Figure (3) and step (2).")
        none("so that x = y + 1 (2)")
        // at the start of a line: a list
        none("(1) First point.\n(2) Second point.")
        // stuck to a word: a function, a unit
        none("Then f(1) is small and H(2) is not.")
        // a number the list does not have, and a year
        none("It rained (7) times, or was it (12).")
        assertEquals("", shown(vancouver("As was said long ago (2019).")))
    }

    @Test fun `round numbers are not looked for where they could mean something else`() {
        val body = "Sediment remembers (1). Others agree (2)."
        // a list that is not numbered
        val plain = Matcher.check("$body\n\nReferences\n\nTanaka, H. (2018). The slow archive. Harbour Lane Press.\n")
        assertEquals(0, plain.citations.size)
        // no list at all, and the bare reader with nothing to go by
        assertEquals(0, Matcher.check(body).citations.size)
        assertEquals(0, InText.read(body).size)
        // a document that cites in square brackets means something else by (1)
        val square = vancouver("Sediment remembers [1]. Others (2) disagree [3].")
        assertEquals("[1] | [3]", shown(square))
        // superscripts beside round brackets are both read, as before and as new
        assertEquals("¹ | (2)", shown(vancouver("Sediment remembers.¹ Others agree (2).")))
    }

    // ---- MLA: a name and a page ----

    private val mlaList = "Brandt, Eva. “The ledger and the tide.” Memory Quarterly, vol. 8, no. 4, 2021, pp. 201–230.\n" +
        "Brandt, Eva, and Hiro Tanaka. “Why do archives forget?” Memory Quarterly, vol. 8, no. 1, 2021, pp. 3–19.\n" +
        "Okafor, Jane A., et al. “Tidal memory in estuarine sediments.” Journal of Coastal Studies, vol. 12, no. 3, 2019, pp. 45–67.\n" +
        "Tanaka, Hiro. The slow archive: Notes on keeping. 2nd ed., Harbour Lane Press, 2018."
    private fun mla(body: String, list: String = mlaList) = Matcher.check("$body\n\nWorks Cited\n\n$list\n")

    @Test fun `MLA name and page against an MLA list`() {
        val r = mla("Sediment remembers (Okafor et al. 45). It is a slow archive (Tanaka 14), and archives forget (Brandt and Tanaka 3–5; see Brandt 201).")
        assertEquals(emptyList<Issue>(), r.issues)
        assertEquals(4, r.links.size)
        assertTrue(r.citations.all { it.kind == CiteKind.AUTHOR_PAGE })
        val refs = r.citations.flatMap { it.refs }
        assertEquals(listOf("45", "14", "3–5", "201"), refs.map { it.locator })
        assertEquals("see", refs[3].prefix)
        assertEquals("Okafor et al. 45", refs[0].shown())
        // "Brandt" alone is the work by Brandt alone; "Brandt and Tanaka" the other
        assertEquals("The ledger and the tide", r.entryOf(refs[3])!!.work.title)
        assertEquals("Why do archives forget?", r.entryOf(refs[2])!!.work.title)
        // a whole work cited with no page
        val whole = mla("It is a slow archive (Tanaka), they say (Okafor et al.; Brandt and Tanaka), and (Brandt).")
        assertEquals(emptyList<Issue>(), whole.issues)
        assertEquals(4, whole.links.size)
    }

    @Test fun `MLA short titles choose among works by the same name`() {
        val two = "Brandt, Eva. “The ledger and the tide.” Memory Quarterly, vol. 8, no. 4, 2021, pp. 201–230.\n" +
            "Brandt, Eva. “Why do archives forget?” Memory Quarterly, vol. 8, no. 1, 2021, pp. 3–19."
        val unsure = mla("Archives forget (Brandt 4).", two)
        assertEquals(listOf(IssueKind.AMBIGUOUS, IssueKind.LISTED_NOT_CITED, IssueKind.LISTED_NOT_CITED), kinds(unsure))
        val r = mla("Archives forget (Brandt, “Why do archives” 4), and the tide keeps a ledger (Brandt, The ledger 201).", two)
        assertEquals(emptyList<Issue>(), r.issues)
        assertEquals("Why do archives forget?", r.entryOf(r.citations[0].refs[0])!!.work.title)
        assertEquals("The ledger and the tide", r.entryOf(r.citations[1].refs[0])!!.work.title)
        // words after the name that begin no title of theirs are not a short title: nothing is linked on the strength of them
        assertEquals(0, mla("Archives forget (Brandt, Leeds 4).", two).links.size)
        // "Later Tanaka" is not the Dutch-looking "ter Tanaka"
        assertEquals(listOf("Tanaka"), InText.read("Much Later Tanaka (2018) wrote.").single().refs[0].authors)
    }

    @Test fun `the page alone, with the name in the sentence`() {
        val r = mla("Tanaka calls this a slow archive (14). Nobody else does (15).")
        assertEquals("(14)", shown(r))
        assertTrue(r.citations[0].pageOnly)
        assertEquals("Tanaka", r.entryOf(r.citations[0].refs[0])!!.work.authors[0].family)
        // two authors of the list in one sentence: the program does not guess whose page it is
        assertEquals("", shown(mla("Tanaka and Okafor disagree about it (14).")))
        // a year is a year
        assertEquals(CiteKind.AUTHOR_DATE, mla("Tanaka (2018) calls this a slow archive.").citations.single().kind)
    }

    @Test fun `a capitalised word and a number is not a citation unless the list has that name`() {
        fun none(body: String) = assertEquals(body, "", shown(mla(body)))
        none("It rained (Table 4), as it does (May 12) in the north (Leeds 2).")
        none("Compare the long series (Figure 3) and (see Chapter 12).")
        none("Somebody else said so (Zielinski 9).")
        none("It rained (Leeds), then stopped (North).")
        // the same brackets against a list that is not MLA's are never read this way
        val apa = Matcher.check("A slow archive (Tanaka 14).\n\nReferences\n\nTanaka, H. (2018). The slow archive: Notes on keeping (2nd ed.). Harbour Lane Press.\n")
        assertEquals(0, apa.citations.size)
        assertEquals(0, InText.read("A slow archive (Tanaka 14).").size)
        // names that fit no work whole are read only with a page, and reported
        val differs = mla("Sediment remembers (Okafor and Zielinski 45).")
        assertEquals(IssueKind.AUTHORS_DIFFER, differs.issues[0].kind)
        assertEquals(0, mla("Sediment remembers (Okafor and Zielinski).").citations.size)
    }

    // ---- family names of two words, in the sentence ----

    private val garcia = "García Márquez, G. (2019). A hundred invented years. Tern Street Books."
    private val llosa = "García Márquez, G., & Vargas Llosa, M. (2020). Two invented names. Tern Street Books."

    @Test fun `a two-word family name before a bracket is read whole when the list has it`() {
        val r = Matcher.check("As García Márquez (2019) wrote, and (García Márquez, 2019) again.\n\nReferences\n\n$garcia\n")
        assertEquals(emptyList<Issue>(), r.issues)
        assertEquals("García Márquez (2019) | (García Márquez, 2019)", shown(r))
        assertEquals(listOf("García Márquez"), r.citations[0].refs[0].authors)
        // written without its accents, and two such names joined
        val both = Matcher.check("Later Garcia Marquez and Vargas Llosa (2020) agreed.\n\nReferences\n\n$garcia\n$llosa\n")
        assertEquals(listOf("Garcia Marquez", "Vargas Llosa"), both.citations.single().refs[0].authors)
        assertEquals("Two invented names", both.entryOf(both.citations[0].refs[0])!!.work.title)
        assertEquals("Garcia Marquez and Vargas Llosa (2020)", both.citations[0].text)
    }

    @Test fun `the library's names count too, and a body's name is read whole`() {
        val lib = ListLibrary(listOf(Work(key = "gm2019", authors = listOf(Person("García Márquez", "Gabriela")), year = 2019, title = "A hundred invented years")) + Samples.library.works())
        val r = Matcher.check("As García Márquez (2019) wrote. The Northern Rivers Health Organization (2020) agreed.", lib)
        assertEquals(listOf(listOf("García Márquez"), listOf("Northern Rivers Health Organization")), r.citations.map { it.refs[0].authors })
        val out = Corrections.apply("As Garcia Marquez (2019) wrote.\n", Corrections.propose("As Garcia Marquez (2019) wrote.\n", lib, Style.APA7))
        assertTrue(out, out.startsWith("As García Márquez (2019) wrote.\n"))
    }

    @Test fun `two capitalised words are one name only when somebody is called that`() {
        // nobody in this list is called "Later Tanaka" or "Old Leeds"
        val r = Matcher.check("Much Later Tanaka (2018) wrote. In Old Leeds (2018) it rained.\n\nReferences\n\n$garcia\nTanaka, H. (2018). The slow archive. Harbour Lane Press.\n")
        assertEquals(listOf(listOf("Tanaka"), listOf("Leeds")), r.citations.map { it.refs[0].authors })
        // with nothing to go by, the last word is the name, as before
        assertEquals(listOf("Márquez"), InText.read("As García Márquez (2019) wrote.").single().refs[0].authors)
        // a known name is one name: something between its words makes it two
        val apart = Matcher.check("With García, Márquez (2019) wrote.\n\nReferences\n\n$garcia\n")
        assertFalse(apart.citations.single().refs[0].authors == listOf("García Márquez"))
    }

    // ---- which @name is a cite key ----

    private val okafor = "Okafor, J. A., Lindqvist, B., & Marchetti, C. (2019). Tidal memory in estuarine sediments. Journal of Coastal Studies, 12(3), 45–67."

    @Test fun `an @name in a sentence is a key only when the list or the library knows it`() {
        val text = "Thanks to @marta and @sam_2019 for reading; see @okafor2019 and @tanaka2018.\n\nReferences\n\n$okafor\n"
        // the list has Okafor: that key is read; the handles and the key nobody knows are not
        assertEquals("@okafor2019", shown(Matcher.check(text)))
        // the library knows tanaka2018 too, so it is a citation, and one the list lacks
        val withLib = Matcher.check(text, Samples.library)
        assertEquals("@okafor2019 | @tanaka2018", shown(withLib))
        assertEquals(listOf(IssueKind.CITED_NOT_LISTED), kinds(withLib))
        // a year a slip off is still the list's work, and is reported as such
        assertEquals(IssueKind.YEAR_MISMATCH, Matcher.check("See @okafor2018.\n\nReferences\n\n$okafor\n").issues[0].kind)
    }

    @Test fun `a key in a pandoc bracket or a cite command is always a key`() {
        val r = Matcher.check("See [@zielinski1999] and \\cite{nobody2001}; thanks @marta.\n\nReferences\n\n$okafor\n")
        assertEquals("[@zielinski1999] | \\cite{nobody2001}", shown(r))
        assertEquals(2, r.issues(IssueKind.CITED_NOT_LISTED).size)
        // with no list and no library there is nothing that knows a bare key
        assertEquals(0, Matcher.check("Thanks @marta, see @okafor2019.").citations.size)
        // the reader by itself, asked nothing, reads them as it always did
        assertEquals(2, InText.read("Thanks @marta, see @okafor2019.").size)
    }

    // ---- numbers written as (1) or as superscripts ----

    private val lib = Samples.library

    @Test fun `Vancouver written with round brackets or superscripts`() {
        val text = "Rain (Okafor et al., 2019) and wind (Tanaka, 2018, p. 14), as Brandt (2021) says; all of it (Okafor et al., 2019; Tanaka, 2018; Brandt, 2021).\n"
        val round = Corrections.apply(text, Corrections.propose(text, lib, Style.VANCOUVER, NumberForm.ROUND))
        assertTrue(round, round.startsWith("Rain (1) and wind (2, p. 14), as Brandt (3) says; all of it (1–3).\n\nReferences\n\n1. Okafor JA, Lindqvist B, Marchetti C."))
        val sup = Corrections.apply(text, Corrections.propose(text, lib, Style.VANCOUVER, NumberForm.SUPERSCRIPT))
        // a superscript sits on the word before it; a page cannot be raised, so that one stays in brackets
        assertTrue(sup, sup.startsWith("Rain¹ and wind (2, p. 14), as Brandt³ says; all of it¹⁻³.\n"))
        val square = Corrections.apply(text, Corrections.propose(text, lib, Style.VANCOUVER))
        assertTrue(square, square.startsWith("Rain [1] and wind [2, p. 14], as Brandt [3] says; all of it [1–3].\n"))
        // each is read back and found already right
        assertEquals(emptyList<Edit>(), Corrections.propose(round, lib, Style.VANCOUVER, NumberForm.ROUND))
        assertEquals(emptyList<Edit>(), Corrections.propose(sup, lib, Style.VANCOUVER, NumberForm.SUPERSCRIPT))
        assertEquals(emptyList<Edit>(), Corrections.propose(square, lib, Style.VANCOUVER))
        assertEquals(emptyList<Issue>(), Matcher.check(round, lib).issues)
    }

    @Test fun `numbers already in the text change their brackets only when a form is asked for`() {
        val text = "Rain [1] and wind [1,2].\n\nReferences\n\n" +
            "1. Okafor JA, Lindqvist B, Marchetti C. Tidal memory in estuarine sediments. Journal of Coastal Studies. 2019;12(3):45-67. doi:10.5555/jcs.2019.0345\n" +
            "2. Tanaka H. The slow archive: Notes on keeping. 2nd ed. Leeds: Harbour Lane Press; 2018.\n"
        assertEquals(emptyList<Edit>(), Corrections.propose(text, lib, Style.VANCOUVER))
        assertEquals(emptyList<Edit>(), Corrections.propose(text, lib, Style.VANCOUVER, NumberForm.SQUARE))
        val round = Corrections.apply(text, Corrections.propose(text, lib, Style.VANCOUVER, NumberForm.ROUND))
        assertTrue(round, round.startsWith("Rain (1) and wind (1, 2).\n"))
        val sup = Corrections.apply(text, Corrections.propose(text, lib, Style.VANCOUVER, NumberForm.SUPERSCRIPT))
        assertTrue(sup, sup.startsWith("Rain¹ and wind¹,².\n"))
        // and back from superscripts to brackets, with the space a bracket needs
        val back = Corrections.apply(sup, Corrections.propose(sup, lib, Style.VANCOUVER, NumberForm.SQUARE))
        assertTrue(back, back.startsWith("Rain [1] and wind [1, 2].\n"))
        assertEquals("[1–3, 5]", Formatter.numberBracket("1–3, 5")); assertEquals("(1–3, 5)", Formatter.numberBracket("1–3, 5", NumberForm.ROUND))
        assertEquals("¹⁻³,⁵", Formatter.numberBracket("1–3, 5", NumberForm.SUPERSCRIPT)); assertEquals("(3, p. 14)", Formatter.numberBracket("3, p. 14", NumberForm.SUPERSCRIPT))
        assertEquals(NumberForm.ROUND, NumberForm.of("round")); assertEquals(NumberForm.SUPERSCRIPT, NumberForm.of("Superscript")); assertEquals(null, NumberForm.of("roman"))
    }
}
