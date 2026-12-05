package com.eumeter.eureferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class CorrectionsTest {
    private val lib = Samples.library
    private fun propose(text: String, style: Style = Style.APA7) = Corrections.propose(text, lib, style)

    @Test fun `a document already right in its style gets no proposals`() {
        assertEquals(emptyList<Edit>(), propose(Samples.CLEAN))
    }

    @Test fun `loose references are written out, and the list is built`() {
        val text = "Sediment remembers [@okafor2019], says Tanaka 2018 nowhere, but see (okafor et al 2019) and @tanaka2018.\n"
        val edits = propose(text)
        val out = Corrections.apply(text, edits)
        assertTrue(out, out.startsWith("Sediment remembers (Okafor et al., 2019), says Tanaka 2018 nowhere, but see (okafor et al 2019) and Tanaka (2018).\n"))
        assertTrue(out, out.contains("\nReferences\n\nOkafor, J. A., Lindqvist, B., & Marchetti, C. (2019). Tidal memory"))
        assertTrue(out, out.trimEnd().endsWith("Tanaka, H. (2018). The slow archive: Notes on keeping (2nd ed.). Harbour Lane Press."))
        assertTrue(edits[0].reason, edits[0].reason.startsWith("key resolved to Okafor et al. 2019"))
        assertTrue(edits.last().reason, edits.last().reason.contains("reference list added: 2 cited works"))
        // run again on its own result: nothing left to propose
        assertEquals(emptyList<Edit>(), propose(out))
    }

    @Test fun `wrong year and misspelt name are put right, with the reason`() {
        val text = "Rain (Tanaca, 2018) and wind (Okafor et al., 2017).\n\nReferences\n\n" +
            "Okafor, J. A., Lindqvist, B., & Marchetti, C. (2019). Tidal memory in estuarine sediments. Journal of Coastal Studies, 12(3), 45–67. https://doi.org/10.5555/jcs.2019.0345\n" +
            "Tanaka, H. (2018). The slow archive: Notes on keeping (2nd ed.). Harbour Lane Press.\n"
        val edits = propose(text)
        assertEquals(2, edits.size)
        assertEquals("(Tanaca, 2018)", edits[0].oldText); assertEquals("(Tanaka, 2018)", edits[0].newText); assertTrue(edits[0].reason, edits[0].reason.contains("name Tanaca put right to Tanaka"))
        assertEquals("(Okafor et al., 2017)", edits[1].oldText); assertEquals("(Okafor et al., 2019)", edits[1].newText); assertTrue(edits[1].reason, edits[1].reason.contains("year 2017 put right to 2019"))
    }

    @Test fun `entries are corrected from the library and missing ones added in order`() {
        val text = "Rain (Okafor et al., 2019), (Tanaka, 2018) and (Brandt & Tanaka, 2021).\n\nReferences\n\n" +
            "Okafor, J., Lindqvist, B., & Marcheti, C. (2018). Tidal memory in estuarine sediments. Journal of Coastal Studies, 12(3), 45–67.\n" +
            "Tanaka, H. (2018). The slow archive: Notes on keeping (2nd ed.). Harbour Lane Press.\n"
        val edits = propose(text)
        // the citation of Okafor is already what the library says; its entry is what is wrong
        assertEquals(2, edits.size)
        val added = edits.single { it.oldText.isEmpty() }
        assertEquals("Brandt, E., & Tanaka, H. (2021). Why do archives forget? Memory Quarterly, 8(1), 3–19.\n", added.newText)
        assertTrue(added.reason, added.reason.startsWith("entry added: Brandt & Tanaka 2021"))
        val fixed = edits.single { it.oldText.isNotEmpty() }
        assertTrue(fixed.oldText.startsWith("Okafor, J., Lindqvist, B., & Marcheti"))
        assertEquals(Formatter.entry(Samples.work("okafor2019"), Style.APA7), fixed.newText)
        assertTrue(fixed.reason, fixed.reason.contains("year differs: 2018 → 2019") && fixed.reason.contains("Marcheti") && fixed.reason.contains("DOI missing"))
        val out = Corrections.apply(text, edits)
        // Brandt goes before Okafor, where the alphabet puts it
        assertTrue(out, out.indexOf("Brandt, E., & Tanaka") in (out.indexOf("References") + 1) until out.indexOf("Okafor, J. A.,"))
        assertEquals(emptyList<Issue>(), Matcher.check(out).issues)
        assertEquals(emptyList<Edit>(), propose(out))
    }

    @Test fun `two works that would read the same get their letters`() {
        val text = "First (brandt2021ledger is not a citation) then [@brandt2021ledger] and [@brandt2021forget; @tanaka2018, p. 9].\n"
        val out = Corrections.apply(text, propose(text, Style.HARVARD))
        assertTrue(out, out.contains("then (Brandt, 2021) and (Brandt and Tanaka, 2021; Tanaka, 2018, p. 9)."))
        // the same single author twice in one year
        val twin = ListLibrary(lib.works() + Samples.work("brandt2021ledger").copy(key = "brandt2021almanac", title = "An almanac of floods", pages = "1–9", issue = "2"))
        val both = "One [@brandt2021ledger], two [@brandt2021almanac].\n"
        val lettered = Corrections.apply(both, Corrections.propose(both, twin, Style.APA7))
        assertTrue(lettered, lettered.startsWith("One (Brandt, 2021b), two (Brandt, 2021a).\n"))
        assertTrue(lettered, lettered.contains("Brandt, E. (2021a). An almanac of floods.") && lettered.contains("Brandt, E. (2021b). The ledger and the tide."))
    }

    @Test fun `from author-date to a numbered style, the list goes in citation order`() {
        val out = Corrections.apply(Samples.CLEAN, propose(Samples.CLEAN, Style.IEEE))
        assertTrue(out, out.contains("record of the tides [1]. Tanaka [2, p. 14] calls"))
        assertTrue(out, out.contains("others agree [3, 4]."))
        assertTrue(out, out.contains("from the north\n[5], see also [6]."))
        val list = out.substring(out.indexOf("References"))
        val order = listOf("[1] J. A. Okafor", "[2] H. Tanaka", "[3] E. Brandt and H. Tanaka", "[4] L. M. Ferreira and P. Novák", "[5] H. van der Berg", "[6] Northern Rivers Health Organization")
        var at = 0
        for (o in order) { val i = list.indexOf(o, at); assertTrue("$o in\n$list", i >= 0); at = i }
        // and the numbered result is a document the checker finds whole
        assertEquals(emptyList<Issue>(), Matcher.check(out).issues)
    }

    @Test fun `from a numbered style to author-date, the list goes in name order`() {
        val text = "Rain [1], wind [2, 3] and a stray [9].\n\nReferences\n\n" +
            "[1] H. Tanaka, The Slow Archive, 2nd ed. Leeds: Harbour Lane Press, 2018.\n" +
            "[2] J. A. Okafor, B. Lindqvist, and C. Marchetti, “Tidal memory in estuarine sediments,” Journal of Coastal Studies, vol. 12, no. 3, pp. 45–67, 2019.\n" +
            "[3] Z. Zielinski, “A work the library has never heard of,” Obscure Letters, vol. 1, no. 1, pp. 1–2, 1999.\n"
        val edits = propose(text, Style.CHICAGO)
        val out = Corrections.apply(text, edits)
        assertTrue(out, out.startsWith("Rain (Tanaka 2018), wind [2, 3] and a stray [9].\n"))
        val list = out.substring(out.indexOf("References"))
        assertTrue(list, list.indexOf("Okafor, Jane A., Bo Lindqvist") < list.indexOf("Tanaka, Hiro. 2018."))
        // the entry the library does not know is kept word for word, without its number
        assertTrue(list, list.contains("\nZ. Zielinski, “A work the library has never heard of,” Obscure Letters, vol. 1, no. 1, pp. 1–2, 1999."))
    }

    @Test fun `a numbered document in a numbered style keeps its numbers`() {
        val text = "Rain [2], wind [1].\n\nReferences\n\n" +
            "[1] H. Tanaka, The Slow Archive, 2nd ed. Leeds: Harbour Lane Press, 2018.\n" +
            "[2] J. Okafor, B. Lindqvist, and C. Marchetti, “Tidal memory in estuarine sediments,” Journal of Coastal Studies, vol. 12, no. 3, pp. 45–67, 2018.\n"
        val edits = propose(text, Style.IEEE)
        assertTrue(edits.none { it.oldText.startsWith("[2]") && it.oldText.length < 5 })
        val out = Corrections.apply(text, edits)
        assertTrue(out, out.startsWith("Rain [2], wind [1].\n"))
        assertTrue(out, out.contains("[2] J. A. Okafor, B. Lindqvist, and C. Marchetti, “Tidal memory in estuarine sediments,” Journal of Coastal Studies, vol. 12, no. 3, pp. 45–67, 2019, doi: 10.5555/jcs.2019.0345."))
        assertTrue(out, out.contains("[1] H. Tanaka, The slow archive: Notes on keeping, 2nd ed. Leeds: Harbour Lane Press, 2018."))
    }

    @Test fun `layout is not a difference, and a new entry keeps the list's spacing`() {
        val text = "Rain (Okafor et al.,\n2019) and (Tanaka, 2018) and (Brandt & Tanaka, 2021).\n\nReferences\n\n" +
            "Okafor, J. A., Lindqvist, B., & Marchetti, C. (2019). Tidal memory in estuarine sediments.\nJournal of Coastal Studies, 12(3), 45–67. https://doi.org/10.5555/jcs.2019.0345\n\n" +
            "Tanaka, H. (2018). The slow archive: Notes on keeping (2nd ed.).\nHarbour Lane Press.\n"
        val edits = propose(text)
        assertEquals(1, edits.size)
        assertEquals("Brandt, E., & Tanaka, H. (2021). Why do archives forget? Memory Quarterly, 8(1), 3–19.\n\n", edits[0].newText)
    }

    @Test fun `a right citation beside a wrong entry is not blamed`() {
        val text = "Rain (Okafor et al. 2019).\n\nReferences\n\nOkafor, J. A., Lindqvist, B., & Marchetti, C. (2018). Tidal memory in estuarine sediments. Journal of Coastal Studies, 12(3), 45–67.\n"
        val edits = propose(text)
        assertEquals("written in APA 7 style", edits[0].reason)
        assertTrue(edits[1].reason, edits[1].reason.startsWith("year differs: 2018 → 2019"))
    }

    @Test fun `a name cited in a numbered document takes its entry's number`() {
        val text = "Rain [1] and, as Okafor et al. (2019) say, wind; also @brandt2021ledger.\n\nReferences\n\n" +
            "[1] H. Tanaka, The slow archive: Notes on keeping, 2nd ed. Leeds: Harbour Lane Press, 2018.\n" +
            "[2] J. A. Okafor, B. Lindqvist, and C. Marchetti, “Tidal memory in estuarine sediments,” Journal of Coastal Studies, vol. 12, no. 3, pp. 45–67, 2019, doi: 10.5555/jcs.2019.0345.\n"
        // (three citations, one of them numbered: by majority this is an author–date document, so numbers follow first mention)
        val out = Corrections.apply(text, propose(text, Style.IEEE))
        assertTrue(out, out.startsWith("Rain [1] and, as Okafor et al. [2] say, wind; also Brandt [3].\n"))
        assertTrue(out, out.contains("\n[3] E. Brandt, “The ledger and the tide,” Memory Quarterly, vol. 8, no. 4, pp. 201–230, 2021."))
        val mostly = "Rain [1], hail [2], and as Okafor et al. (2019) say, wind.\n" + text.substring(text.indexOf("\n\nReferences"))
        val kept = Corrections.apply(mostly, propose(mostly, Style.IEEE))
        assertTrue(kept, kept.startsWith("Rain [1], hail [2], and as Okafor et al. [2] say, wind.\n"))
    }

    @Test fun `unsure is left alone`() {
        // a key that fits two works of the library, nobody in it called Zielinski, and a bracket only half read
        val text = "Rain [@brandt2021], wind (Zielinski, 1999), hail (Tanaka, 2018; and the notes below).\n"
        assertEquals(emptyList<Edit>(), propose(text).filter { it.oldText.isNotEmpty() })
        // set properly in a document, "(Brandt, 2021)" is the work by Brandt alone
        assertEquals("brandt2021ledger", (Resolver(lib).resolve(InText.read("(Brandt, 2021)")[0].refs[0]) as Resolution.One).work.key)
    }

    @Test fun `apply takes exactly the edits passed in`() {
        val text = "Rain [@okafor2019] and wind [@tanaka2018].\n"
        val edits = propose(text)
        assertEquals(3, edits.size)
        assertEquals(text, Corrections.apply(text, emptyList()))
        assertEquals("Rain [@okafor2019] and wind (Tanaka, 2018).\n", Corrections.apply(text, listOf(edits[1])))
        assertEquals("Rain (Okafor et al., 2019) and wind [@tanaka2018].\n", Corrections.apply(text, listOf(edits[0])))
        // order of the list passed in does not matter
        assertEquals(Corrections.apply(text, edits), Corrections.apply(text, edits.reversed()))
    }

    @Test fun `apply refuses a stale or overlapping edit`() {
        val text = "Rain [@okafor2019] and wind.\n"
        val e = propose(text)[0]
        for (bad in listOf(listOf(e.copy(oldText = "something else")), listOf(e, e.copy(start = e.start + 2, oldText = text.substring(e.start + 2, e.end))), listOf(e.copy(end = text.length + 5)))) {
            try { Corrections.apply(text, bad); fail("accepted $bad") } catch (x: IllegalArgumentException) { /* refused, as it should be */ }
        }
        assertFalse(Corrections.apply(text, listOf(e)).contains("@okafor2019"))
    }

    @Test fun `the check prints the report and the proposals, and changes nothing`() {
        val text = "Rain (Tanaca, 2018) and wind (Novak, 2017).\n\nReferences\n\nTanaka, H. (2018). The slow archive: Notes on keeping (2nd ed.). Harbour Lane Press.\n"
        val plain = checkText(text, null, Style.APA7)
        assertTrue(plain, plain.contains("2 citations") && plain.contains("Cited but not in the list (1)") && plain.contains("Author spelled differently"))
        assertFalse(plain.contains("Proposed corrections"))
        val withLib = checkText(text, lib, Style.APA7)
        assertTrue(withLib, withLib.contains("Library: 7 works. Proposed corrections in APA 7 style (1); nothing has been changed."))
        assertTrue(withLib, withLib.contains("line 1: (Tanaca, 2018)\n      →  (Tanaka, 2018)\n      (name Tanaca put right to Tanaka)"))
    }
}
