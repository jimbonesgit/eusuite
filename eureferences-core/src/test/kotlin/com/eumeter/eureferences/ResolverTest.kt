package com.eumeter.eureferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResolverTest {
    private val r = Resolver(Samples.library)
    private fun one(s: String): String = (r.resolve(s) as? Resolution.One)?.work?.key ?: r.resolve(s).toString()
    private fun several(s: String): List<String> = (r.resolve(s) as Resolution.Several).candidates.map { it.key }

    @Test fun `a key, however it is wrapped`() {
        assertEquals("okafor2019", one("okafor2019"))
        assertEquals("okafor2019", one("@okafor2019"))
        assertEquals("okafor2019", one("[@Okafor2019]"))
        assertEquals("okafor2019", one("""\cite{okafor2019}"""))
        assertEquals("tanaka2018", one("""\citep[p. 4]{tanaka2018}"""))
    }

    @Test fun `a DOI`() {
        assertEquals("okafor2019", one("10.5555/jcs.2019.0345"))
        assertEquals("okafor2019", one("https://doi.org/10.5555/JCS.2019.0345."))
    }

    @Test fun `a name and a year, written loosely`() {
        assertEquals("okafor2019", one("Okafor 2019"))
        assertEquals("okafor2019", one("okafor 2019"))
        assertEquals("okafor2019", one("(Okafor et al., 2019)"))
        assertEquals("okafor2019", one("Okafor, Lindqvist & Marchetti 2019"))
        assertEquals("tanaka2018", one("Tanaka (2018)"))
        assertEquals("vanderberg2020", one("Berg 2020"))
        assertEquals("vanderberg2020", one("van der berg et al 2020"))
        assertEquals("ferreira2020", one("Ferreira and Novak 2020"))
        assertEquals("nrho2020", one("Northern Rivers Health Organization 2020"))
        // a key nobody defined still reads as a name and a year
        assertEquals("tanaka2018", one("tanaka_2018"))
    }

    @Test fun `unsure means candidates, not a guess`() {
        assertEquals(listOf("brandt2021forget", "brandt2021ledger"), several("Brandt 2021"))
        assertEquals(listOf("brandt2021forget", "brandt2021ledger"), several("brandt"))
        // the second author settles it
        assertEquals("brandt2021forget", one("Brandt & Tanaka 2021"))
        // and so do a few words of the title
        assertEquals("brandt2021ledger", one("brandt ledger"))
        assertEquals("brandt2021forget", one("archives forget"))
    }

    @Test fun `a title fragment`() {
        assertEquals("okafor2019", one("tidal memory"))
        assertEquals("tanaka2018", one("slow archive"))
        assertEquals("vanderberg2020", one("Salt, silt"))
    }

    @Test fun `reached past a slip, and said so`() {
        val spelled = r.resolve("Tanaca 2018") as Resolution.One
        assertEquals("tanaka2018", spelled.work.key); assertFalse(spelled.exact); assertTrue(spelled.note, spelled.note.contains("Tanaka"))
        val year = r.resolve("Okafor et al. 2017") as Resolution.One
        assertEquals("okafor2019", year.work.key); assertFalse(year.exact); assertTrue(year.note, year.note.contains("2019"))
        assertTrue((r.resolve("Okafor 2019") as Resolution.One).exact)
    }

    @Test fun `nothing fits`() {
        assertEquals(Resolution.None, r.resolve("Zielinski 1999"))
        assertEquals(Resolution.None, r.resolve("zebra crossing"))
        assertEquals(Resolution.None, r.resolve("   "))
        assertEquals(Resolution.None, r.resolve(CiteRef(0, 3, "[1]", CiteKind.NUMBERED, number = 1)))
    }
}
