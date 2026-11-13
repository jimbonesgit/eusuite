package com.eumeter.ui.files.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConflictCopiesTest {
    @Test fun recognisesEachSyncAppsPattern() {
        assertEquals("report.docx", ConflictCopies.match("report (Jim's conflicted copy 2026-11-13).docx")!!.original)
        assertEquals("report.docx", ConflictCopies.match("report (conflicted copy 2026-11-13 101500).docx")!!.original)
        assertEquals("notes.md", ConflictCopies.match("notes.sync-conflict-20261113-101500-ABCDEFG.md")!!.original)
        assertEquals("Syncthing", ConflictCopies.match("notes.sync-conflict-20261113-101500-ABCDEFG.md")!!.by)
        assertEquals("plan.pdf", ConflictCopies.match("plan (Conflict 2026-11-13).pdf")!!.original)
        assertEquals("README", ConflictCopies.match("README (conflicted copy 2026-01-01)")!!.original)
    }

    @Test fun ordinaryNamesAreNotConflicts() {
        assertNull(ConflictCopies.match("report.docx"))
        assertNull(ConflictCopies.match("report (1).docx"))          // a plain duplicate, not a sync conflict
        assertNull(ConflictCopies.match("my conflicted feelings.txt"))
    }

    @Test fun onlyCopiesBesideTheirOriginalCount() {
        val src = InvSource("u", "U", "d", "D", "Dropbox", true)
        val inv = Inventory(src, listOf(
            InvEntry("a/report.docx", false, 1), InvEntry("a/report (conflicted copy 2026-11-13).docx", false, 2),
            InvEntry("b/lonely (conflicted copy 2026-11-13).txt", false, 3),
        ))
        assertEquals(mapOf("a/report (conflicted copy 2026-11-13).docx" to "a/report.docx"), ConflictCopies.inInventory(inv))
    }

    @Test fun excludedSubfoldersAreNotBackedUp() {
        val src = InvSource("u", "U", "d", "D", "This device", false, backup = true, backedUpAt = 100, backupExcluded = listOf("Cache"))
        val inv = Inventory(src, listOf(InvEntry("Cache/x.bin", false, 1, 5), InvEntry("keep.txt", false, 1, 5), InvEntry("Cachet.txt", false, 1, 5)))
        assertFalse(Catalog.isBackedUp(inv, inv.entries.first { it.path == "Cache/x.bin" }))
        assertTrue(Catalog.isBackedUp(inv, inv.entries.first { it.path == "keep.txt" }))
        assertTrue(Catalog.isBackedUp(inv, inv.entries.first { it.path == "Cachet.txt" }))
        assertEquals(listOf("Cache"), InventoryCodec.decode(InventoryCodec.encode(inv))!!.source.backupExcluded)
    }
}
