package com.eumeter.eusync.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Cabinet projections (FILING_CABINET_SPEC.md §4) are regenerated files, named as notes. */
class CabinetPathTest {

    private fun itemFor(path: String) = ConflictSet.Item(
        roomKey = "k", roomName = "your eumeter record",
        conflictPath = path.replace(Regex("(\\.[^.]+)$"), ".conflict-1$1"),
        originalPath = path, mine = "a", theirs = "b",
    )

    @Test fun `a note anywhere under cabinets is a cabinet note`() {
        assertTrue(ConflictSet.isCabinetNote("cabinets/standing-notes/a.md"))
        assertTrue(ConflictSet.isCabinetNote("cabinets/Vault/Projects/Garden/plan.md"))
        assertTrue(ConflictSet.isCabinetNote("rooms/Gym/cabinets/standing-notes/log.md"))
        assertFalse(ConflictSet.isCabinetNote("cabinets/Vault/photo.png"))
        assertFalse(ConflictSet.isCabinetNote("quick-notes/a.md"))
        assertFalse(ConflictSet.isCabinetNote("exports/cabinets/x/a.md"))
        assertFalse(ConflictSet.isCabinetNote("cabinets"))
        assertFalse(ConflictSet.isCabinetNote("rooms/Gym/cabinets"))
    }

    /** HOME IS THE TOP OF THE TREE: a note filed at home projects to
     *  `cabinets/<note>.md` with no cabinet folder between. It was the one
     *  projection the old predicate missed, so every device pushed its own
     *  rendering over the other's on every run (2026-09-21). */
    @Test fun `a home-filed note directly under cabinets is a cabinet note`() {
        assertTrue(ConflictSet.isCabinetNote("cabinets/a.md"))
        assertTrue(ConflictSet.isCabinetNote("rooms/Gym/cabinets/warmup.md"))
        assertTrue(ConflictSet.isCabinetNote("rooms/A/rooms/B/cabinets/plan.md"))
        assertFalse(ConflictSet.isCabinetNote("cabinets/a.png"))
        assertEquals("standing note “a”", ChangeSummary.describePath("cabinets/a.md"))
        assertTrue(itemFor("cabinets/a.md").regenerated)
    }

    @Test fun `cabinet notes resolve by regeneration and are described as standing notes`() {
        val deep = itemFor("cabinets/Vault/Projects/plan.md")
        assertTrue(deep.regenerated)
        assertTrue(deep.what.contains("standing note"))
        assertFalse(itemFor("cabinets/Vault/photo.png").regenerated)
        assertEquals("standing note “plan”", ChangeSummary.describePath("cabinets/Vault/Projects/plan.md"))
    }

    /** THE DISK MIRRORS HOME (2026-11-20): one root, home/ — home notes and every cabinet under it; a
     *  projection like any other, learned in the same change that writes it. */
    @Test fun `a note under home is a projection and resolves by regeneration`() {
        assertTrue(ConflictSet.isCabinetNote("home/groceries.md"))
        assertTrue(ConflictSet.isCabinetNote("rooms/Gym/home/warmup.md"))
        assertTrue(ConflictSet.isCabinetNote("rooms/A/rooms/B/home/plan.md"))
        assertFalse(ConflictSet.isCabinetNote("home/photo.png"))
        assertFalse(ConflictSet.isCabinetNote("exports/home/a.md"))
        assertTrue("cabinets nest under home", ConflictSet.isCabinetNote("home/Work/Tax 2026/receipts.md"))
        assertTrue(ConflictSet.isCabinetNote("home/Unsorted/a.md"))
        assertFalse("the person's own file filed in a cabinet still syncs", ConflictSet.isCabinetNote("home/Work/scan.pdf"))
        val item = itemFor("home/groceries.md")
        assertTrue(item.regenerated)
        assertTrue(item.what.contains("standing note"))
        assertEquals("standing note “groceries”", ChangeSummary.describePath("home/groceries.md"))
        // the old place, mid-migration, is still one
        assertTrue(itemFor("cabinets/groceries.md").regenerated)
    }
}
