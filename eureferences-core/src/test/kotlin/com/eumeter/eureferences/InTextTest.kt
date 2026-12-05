package com.eumeter.eureferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InTextTest {
    private fun refs(s: String) = InText.read(s).flatMap { it.refs }
    private fun shown(s: String) = refs(s).joinToString(" | ") { it.shown() }

    @Test fun `author-date in brackets`() {
        assertEquals("Okafor 2019", shown("It rained (Okafor, 2019)."))
        assertEquals("Okafor 2019", shown("It rained (Okafor 2019)."))
        assertEquals("Okafor, Lindqvist 2019", shown("It rained (Okafor & Lindqvist, 2019)."))
        assertEquals("Okafor, Lindqvist 2019", shown("It rained (Okafor and Lindqvist 2019)."))
        assertEquals("Okafor, Lindqvist, Marchetti 2019", shown("It rained (Okafor, Lindqvist, & Marchetti, 2019)."))
        assertEquals("Okafor et al. 2019a", shown("It rained (Okafor et al. 2019a)."))
        assertEquals("Okafor et al. 2019", shown("It rained (Okafor et al., 2019)."))
        assertEquals("Okafor 2019", shown("It rained [Okafor 2019]."))
    }

    @Test fun `pages and lead-in words are kept apart from the reference`() {
        val r = refs("As shown (see Okafor, 2019, p. 4).").single()
        assertEquals("see", r.prefix); assertEquals("p. 4", r.locator); assertEquals(2019, r.year)
        assertEquals("45", refs("(Okafor 2019: 45)").single().locator)
        assertEquals("pp. 12–15", refs("(e.g., Okafor & Lindqvist, 2019, pp. 12–15)").single().locator)
    }

    @Test fun `several works in one bracket`() {
        assertEquals("Okafor 2019 | Lindqvist, Marchetti 2021 | Tanaka et al. 2018", shown("(Okafor, 2019; Lindqvist & Marchetti, 2021; Tanaka et al., 2018)"))
        assertEquals("Okafor 2019a | Okafor 2019b", shown("(Okafor, 2019a, 2019b)"))
        assertEquals("Okafor 2019a | Okafor 2019b", shown("(Okafor 2019a, b)"))
        assertEquals("Okafor 2017 | Okafor 2019", shown("(Okafor, 2017, 2019)"))
    }

    @Test fun `the name in the sentence, the year in the bracket`() {
        val c = InText.read("However, Okafor and Lindqvist (2019) disagree.").single()
        assertTrue(c.narrative)
        assertEquals("Okafor and Lindqvist (2019)", c.text)
        assertEquals(listOf("Okafor", "Lindqvist"), c.refs[0].authors)
        assertEquals("Okafor et al. 2019", shown("Okafor et al. (2019, p. 7) found more."))
        assertEquals("p. 7", refs("Okafor et al. (2019, p. 7) found more.").single().locator)
        assertEquals("Okafor, Lindqvist, Marchetti 2019", shown("Later, Okafor, Lindqvist, and Marchetti (2019) agreed."))
        assertEquals("Okafor 2019", shown("In Okafor's (2019) account"))
        assertEquals("van der Berg 2020", shown("According to van der Berg (2020), no."))
        assertEquals("Müller 2019", shown("In Germany, Müller (2019) replied."))
        assertEquals("Ferreira, Novak 2020", shown("and so do Ferreira and Novak (2020)."))
        assertEquals("do Nascimento 2020", shown("(do Nascimento, 2020)"))
    }

    @Test fun `particles accents bodies and no date`() {
        assertEquals("van der Berg 2020", shown("(van der Berg, 2020)"))
        assertEquals("García-Peña, Łukasiewicz 2016", shown("(García-Peña & Łukasiewicz, 2016)"))
        assertEquals("Northern Rivers Health Organization 2020", shown("(Northern Rivers Health Organization, 2020)"))
        assertEquals("O'Riordan n.d.", shown("(O'Riordan, n.d.)"))
        assertEquals("田中 2019", shown("雨が降った（田中, 2019）。"))
        assertEquals("田中 2019", shown("によると田中（2019）は"))
    }

    @Test fun `brackets that are not citations`() {
        assertEquals("", shown("We met (in June 2019) and again (2020)."))
        assertEquals("", shown("See the table (Table 2, 2019 data) and (Figure 3, 2020)."))
        assertEquals("", shown("The company (founded 1998) grew. A total (n = 2019) was seen."))
        assertEquals("", shown("It was measured in km² and m³ and as x^2."))
    }

    @Test fun `numbered citations`() {
        assertEquals("[1]", shown("It rained [1]."))
        assertEquals("[2] | [3] | [4]", shown("It rained [2–4]."))
        assertEquals("[1] | [3]", shown("It rained [1, 3]."))
        assertEquals("[1] | [3] | [4] | [5] | [9]", shown("It rained [1, 3-5, 9]."))
        assertEquals("[1] | [2]", shown("It rained.¹˒² Then it stopped."))
        assertEquals("[12]", shown("It rained.¹² Then it stopped."))
        assertEquals("[3] | [4] | [5]", shown("It rained³⁻⁵ again."))
        assertEquals("[7]", shown("It rained.^7 Then"))
        assertTrue(InText.read("It rained.¹").single().superscript)
        assertEquals("p. 14", refs("Tanaka [2, p. 14] calls").single().locator)
        assertEquals(2, refs("Tanaka [2, p. 14] calls").single().number)
        // a year in square brackets is not a number
        assertEquals("", shown("In the edition [2019] it says"))
    }

    @Test fun `loose keys`() {
        assertEquals("@okafor2019", shown("It rained @okafor2019."))
        assertEquals("@okafor2019 | @lindqvist2021", shown("It rained [@okafor2019; @lindqvist2021]."))
        val r = refs("It rained [see @okafor2019, p. 4].").single()
        assertEquals("okafor2019", r.key); assertEquals("see", r.prefix); assertEquals("p. 4", r.locator)
        assertEquals("@okafor2019", shown("""It rained \cite{okafor2019}."""))
        assertEquals("@okafor2019 | @lindqvist:2021", shown("""It rained \citep[p.~4]{okafor2019, lindqvist:2021}."""))
        assertEquals("p.~4", refs("""\citep[p.~4]{okafor2019}""").single().locator)
        assertTrue(InText.read("""\citet{okafor2019} said""").single().narrative)
        // an address is not a key
        assertEquals("", shown("Write to someone@example.org today."))
    }

    @Test fun `spans point at the text`() {
        val text = "Rain falls (Okafor, 2019; Tanaka et al., 2018, p. 3) and stops [4]."
        for (c in InText.read(text)) {
            assertEquals(c.text, text.substring(c.start, c.end))
            for (r in c.refs) assertEquals(r.text, text.substring(r.start, r.end))
        }
        assertEquals("(Okafor, 2019; Tanaka et al., 2018, p. 3)", InText.read(text)[0].text)
    }

    @Test fun `a bracket with something unread in it is marked`() {
        val c = InText.read("(Okafor, 2019; and the discussion below)").single()
        assertTrue(c.partial); assertEquals(1, c.refs.size)
        assertFalse(InText.read("(Okafor, 2019)").single().partial)
    }

    @Test fun `one loose reference by itself`() {
        assertEquals("Okafor 2019", InText.readLoose("Okafor 2019")!!.shown())
        assertEquals("Okafor 2019", InText.readLoose("okafor 2019")!!.shown())
        assertEquals("Okafor, Lindqvist 2019a", InText.readLoose("Okafor & Lindqvist, 2019a")!!.shown())
        assertEquals("Okafor et al. 2019", InText.readLoose("okafor et al 2019")!!.shown())
        assertEquals("Okafor 2019", InText.readLoose("Okafor (2019)")!!.shown())
        assertEquals(null, InText.readLoose("tides of memory"))
    }
}
