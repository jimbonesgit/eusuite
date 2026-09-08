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
        assertFalse(ConflictSet.isCabinetNote("cabinets/a.md"))
        assertFalse(ConflictSet.isCabinetNote("quick-notes/a.md"))
        assertFalse(ConflictSet.isCabinetNote("exports/cabinets/x/a.md"))
    }

    @Test fun `cabinet notes resolve by regeneration and are described as standing notes`() {
        val deep = itemFor("cabinets/Vault/Projects/plan.md")
        assertTrue(deep.regenerated)
        assertTrue(deep.what.contains("standing note"))
        assertFalse(itemFor("cabinets/Vault/photo.png").regenerated)
        assertEquals("standing note “plan”", ChangeSummary.describePath("cabinets/Vault/Projects/plan.md"))
    }
}
