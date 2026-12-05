package com.eumeter.eureferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NamesTest {
    @Test fun `folding drops accents case and punctuation`() {
        assertEquals("angstrom muller", Names.fold("Ångström-Müller"))
        assertEquals("strasse", Names.fold("Straße"))
        assertEquals("sorensen", Names.fold("Sørensen"))
        assertEquals("lukasiewicz", Names.fold("Łukasiewicz"))
    }

    @Test fun `the same family name through accents particles and umlaut spelling`() {
        assertTrue(Names.sameFamily("Müller", "Muller"))
        assertTrue(Names.sameFamily("Müller", "Mueller"))
        assertTrue(Names.sameFamily("van der Berg", "Berg"))
        assertTrue(Names.sameFamily("Van Der Berg", "van der berg"))
        assertTrue(Names.sameFamily("De Luca", "Deluca"))
        assertTrue(Names.sameFamily("von Hohenfels", "Hohenfels"))
        assertTrue(Names.sameFamily("García-Peña", "Garcia Pena"))
        assertTrue(Names.sameFamily("田中", "田中太郎"))
        assertFalse(Names.sameFamily("Smith", "Smyth"))
        assertFalse(Names.sameFamily("Li", "Lu"))
        assertFalse(Names.sameFamily("", "Smith"))
    }

    @Test fun `a near miss is a slip, never a short name`() {
        assertTrue(Names.nearFamily("Smith", "Smyth"))
        assertTrue(Names.nearFamily("Simth", "Smith"))
        assertTrue(Names.nearFamily("Okonkwo", "Okonkow"))
        assertTrue(Names.nearFamily("Tanaka", "Tanaca"))
        assertTrue(Names.nearFamily("Lindqvist", "Lindkvisst"))
        assertFalse(Names.nearFamily("Li", "Lu"))
        assertFalse(Names.nearFamily("Wang", "Zhao"))
        assertFalse(Names.nearFamily("Smith", "Smith"))
        assertFalse(Names.nearFamily("Müller", "Mueller"))
    }

    private fun list(s: String) = Names.parseList(s).first.joinToString(" | ") { it.family + (if (it.given.isEmpty()) "" else "/" + it.given) }

    @Test fun `author lists in every common order`() {
        // APA, Harvard
        assertEquals("Okafor/J. A. | Lindqvist/B. | Marchetti/C.", list("Okafor, J. A., Lindqvist, B., & Marchetti, C."))
        assertEquals("Okafor/J.A. | Lindqvist/B.", list("Okafor, J.A. and Lindqvist, B."))
        // Vancouver
        assertEquals("Okafor/JA | Lindqvist/B | van der Berg/H", list("Okafor JA, Lindqvist B, van der Berg H."))
        // IEEE
        assertEquals("Okafor/J. A. | Lindqvist/B. | Marchetti/C.", list("J. A. Okafor, B. Lindqvist, and C. Marchetti"))
        assertEquals("Dupont/J.-P.", list("J.-P. Dupont"))
        // MLA, Chicago
        assertEquals("Okafor/Jane A. | Lindqvist/Bo", list("Okafor, Jane A., and Bo Lindqvist."))
        assertEquals("Okafor/Jane | Lindqvist/Bo | Marchetti/Carla", list("Okafor, Jane, Bo Lindqvist, and Carla Marchetti"))
        assertEquals("Okafor/Jane", list("Okafor, Jane."))
        // semicolons, French
        assertEquals("Okafor/J. | Lindqvist/B.", list("Okafor, J.; Lindqvist, B."))
        assertEquals("Dupont/J. | Martin/P.", list("Dupont, J. et Martin, P."))
        // particles keep to the family
        assertEquals("van Gogh/Vincent", list("Vincent van Gogh"))
        assertEquals("de la Cruz/M.", list("de la Cruz, M."))
    }

    @Test fun `et al and bodies`() {
        val (people, cut) = Names.parseList("Okafor JA, Lindqvist B, et al.")
        assertEquals(2, people.size); assertTrue(cut)
        val (body, _) = Names.parseList("Northern Rivers Health Organization.")
        assertEquals(1, body.size); assertTrue(body[0].literal)
        assertEquals("Northern Rivers Health Organization", body[0].family)
    }

    @Test fun `initials from given names`() {
        assertEquals("J. A.", Person("Okafor", "Jane Amara").initials())
        assertEquals("J. A.", Person("Okafor", "J. A.").initials())
        assertEquals("JA", Person("Okafor", "JA").initials(dot = "", gap = ""))
        assertEquals("J.-P.", Person("Dupont", "Jean-Pierre").initials())
        assertEquals("J.-P.", Person("Dupont", "J.-P.").initials())
        assertEquals("J.A.", Person("Okafor", "Jane Amara").initials(gap = ""))
        assertEquals("", Person("A Body", literal = true).initials())
    }

    @Test fun `titles compare by their words`() {
        assertEquals(1.0, Names.titleSimilarity("The Tides of Memory: A Study", "the tides of memory - a study"), 0.0001)
        assertTrue(Names.titleSimilarity("Tides of memory", "Soil carbon in upland farms") < 0.1)
    }
}
