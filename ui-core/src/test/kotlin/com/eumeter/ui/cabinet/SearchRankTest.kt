package com.eumeter.ui.cabinet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Search puts what you use first (Jim, 2026-11-18): where it matched, how
 * often and how lately this device opened it, what it is — names A–Z only
 * as the last tie-break.
 */
class SearchRankTest {
    private val day = 24 * 3_600_000L
    private val now = 1_800_000_000_000L
    private val NOTE = DrawerListItem.Kind.NOTE
    private val FILE = DrawerListItem.Kind.FILE

    private fun use(daysAgo: Long, count: Double) = OpenedLedger.Use(now - daysAgo * day, count)

    @Test fun `the note you open every week comes before others with the name in the title`() {
        val entries = listOf(
            SearchEntry("note:1", NOTE, "Anna - birthday ideas"),
            SearchEntry("note:2", NOTE, "Anna"),
            SearchEntry("note:3", NOTE, "Anna - old trip"),
        )
        val uses = mapOf("note:1" to use(2, 6.0), "note:3" to use(3 * 365, 20.0))
        val r = CabinetSearch.run("anna", entries, uses = uses, now = now)
        // The weekly one first; the exact name still beats one untouched for years.
        assertEquals(listOf("note:1", "note:2", "note:3"), r.byName.map { it.entry.key })
    }

    @Test fun `with no opens, the whole name, then its start, then a word start, then inside a word`() {
        val entries = listOf(
            SearchEntry("a", NOTE, "Syntax notes"),
            SearchEntry("b", NOTE, "My tax return"),
            SearchEntry("c", NOTE, "Taxes"),
            SearchEntry("d", NOTE, "Tax"),
        )
        assertEquals(listOf("d", "c", "b", "a"), CabinetSearch.run("tax", entries, now = now).byName.map { it.entry.key })
    }

    @Test fun `alphabetical only breaks a tie`() {
        val entries = listOf(SearchEntry("z", NOTE, "Zed tax"), SearchEntry("a", NOTE, "Abe tax"))
        assertEquals(listOf("a", "z"), CabinetSearch.run("tax", entries, now = now).byName.map { it.entry.key })
        val used = mapOf("z" to use(1, 2.0))
        assertEquals(listOf("z", "a"), CabinetSearch.run("tax", entries, uses = used, now = now).byName.map { it.entry.key })
    }

    @Test fun `a text hit you use comes before a newer one you never open`() {
        val entries = listOf(
            SearchEntry("note:new", NOTE, "x", text = "met anna today", modifiedAt = now - day),
            SearchEntry("note:mine", NOTE, "y", text = "notes: anna said", modifiedAt = now - 200 * day),
        )
        val r = CabinetSearch.run("anna", entries, uses = mapOf("note:mine" to use(1, 8.0)), now = now)
        assertEquals(listOf("note:mine", "note:new"), r.inText.map { it.entry.key })
    }

    @Test fun `a note or cabinet goes before a file, all else equal`() {
        val entries = listOf(SearchEntry("f", FILE, "plan"), SearchEntry("n", NOTE, "plan"))
        assertEquals(listOf("n", "f"), CabinetSearch.run("plan", entries, now = now).byName.map { it.entry.key })
    }

    @Test fun `opens decay - halving each month - and never go below zero`() {
        assertEquals(4.0, SearchRank.decayed(use(0, 4.0), now), 1e-9)
        assertEquals(2.0, SearchRank.decayed(use(30, 4.0), now), 1e-9)
        assertTrue(SearchRank.useScore(use(3 * 365, 50.0), now) < 0.01)
        assertEquals(0.0, SearchRank.useScore(null, now), 0.0)
    }

    @Test fun `the ledger counts opens and an old ledger still reads`() {
        val old = """{"note:1":1700000000000}"""
        assertEquals(mapOf("note:1" to 1_700_000_000_000L), OpenedLedger.parse(old))
        assertEquals(1.0, OpenedLedger.uses(old)["note:1"]!!.count, 0.0)
        var j = OpenedLedger.withOpened(null, "note:1", at = now)
        j = OpenedLedger.withOpened(j, "note:1", at = now)
        j = OpenedLedger.withOpened(j, "note:2", at = now)
        val u = OpenedLedger.uses(j)
        assertEquals(2.0, u["note:1"]!!.count, 1e-6)
        assertEquals(1.0, u["note:2"]!!.count, 1e-6)
        // The counts member is never read as an item.
        assertEquals(setOf("note:1", "note:2"), OpenedLedger.parse(j).keys)
        // A month later, one more open: half of two, plus one.
        j = OpenedLedger.withOpened(j, "note:1", at = now + SearchRank.HALF_LIFE_MS)
        assertEquals(2.0, OpenedLedger.uses(j)["note:1"]!!.count, 1e-3)
    }

    @Test fun `word starts`() {
        assertTrue(com.eumeter.common.Match.wordStarts("my tax return", listOf("tax")))
        assertTrue(!com.eumeter.common.Match.wordStarts("syntax", listOf("tax")))
        assertTrue(com.eumeter.common.Match.wordStarts("syntax tax", listOf("tax")))
    }
}
