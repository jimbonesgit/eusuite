package com.eumeter.app.domain.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * THE DISK MIRRORS HOME (2026-11-20): every cabinet is a folder under
 * `home/`, beside the notes filed at home. The names are the projection's
 * existing rules, unchanged by the move — tested here so a collision always
 * resolves the same way on every device.
 */
class HomeLayoutNamesTest {

    @Test fun `the root is home, the old one cabinets`() {
        assertEquals("home", CabinetPaths.ROOT)
        assertEquals("cabinets", CabinetPaths.LEGACY_ROOT)
    }

    @Test fun `characters a file name cannot hold become spaces`() {
        assertEquals("Tax 2026", CabinetPaths.segment("Tax: 2026"))
        assertEquals("a b", CabinetPaths.segment("a/b"))
        assertEquals("Notes", CabinetPaths.segment("Notes..."))
        assertEquals("q a.md", CabinetPaths.noteFileName("q?  a", "u1", "md", emptySet()))
    }

    /** Two cabinets whose names make the same folder: the older uid keeps the plain name, the other is suffixed. */
    @Test fun `two cabinets with the same folder name - the younger uid is suffixed`() {
        val siblings = mapOf("aaaa1111" to "a/b", "bbbb2222" to "a b")
        fun seg(uid: String) = CabinetPaths.segmentForUid(siblings.getValue(uid), uid) { base ->
            siblings.any { (u, n) -> u != uid && u < uid && CabinetPaths.segment(n).equals(base, ignoreCase = true) }
        }
        assertEquals("a b", seg("aaaa1111"))
        assertEquals("a b-bbbb2222", seg("bbbb2222"))
        // the same answer on every device: by uid, never by row id or order seen
        assertEquals(seg("bbbb2222"), seg("bbbb2222"))
        assertEquals("drawer-cccc3333", CabinetPaths.segmentForUid("///", "cccc3333") { false })
    }

    /** Two notes in one folder with the same file name: the first keeps it, the next is suffixed with its uid. */
    @Test fun `two notes with the same file name - the second is suffixed`() {
        val first = CabinetPaths.noteFileName("Plan", "n1aaaaaa", "md", emptySet())
        val second = CabinetPaths.noteFileName("plan", "n2bbbbbb", "md", setOf(first))
        assertEquals("Plan.md", first)
        assertEquals("plan-n2bbbbbb.md", second)
        assertEquals("metric-n3cccccc.md", CabinetPaths.noteFileName("  ", "n3cccccc", "md", emptySet()))
    }

    /** A note "Plan" at home and a cabinet "Plan" side by side: "Plan.md" and "Plan/" — no collision to settle. */
    @Test fun `a note and a cabinet with the same name do not collide`() {
        val note = CabinetPaths.noteFileName("Plan", "n1", "md", emptySet())
        val folder = CabinetPaths.segmentForUid("Plan", "c1") { false }
        assertEquals("Plan.md", note)
        assertEquals("Plan", folder)
        assertNotEquals(note, folder)
    }
}
