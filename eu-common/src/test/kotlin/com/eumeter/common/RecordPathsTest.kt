package com.eumeter.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The disk mirrors home (2026-11-20): one root, home/; the old cabinets/ root is still read while it lasts. */
class RecordPathsTest {

    @Test fun `records split into prefix and inner segments`() {
        assertEquals("" to listOf("home", "a.md"), RecordPaths.split("home/a.md"))
        assertEquals("rooms/Gym/" to listOf("home", "a.md"), RecordPaths.split("rooms/Gym/home/a.md"))
        assertEquals("rooms/A/rooms/B/" to listOf("home", "x", "a.md"), RecordPaths.split("rooms/A/rooms/B/home/x/a.md"))
        assertEquals("rooms/Gym/" to emptyList<String>(), RecordPaths.split("rooms/Gym"))
        assertEquals("A/rooms/B", RecordPaths.roomLabel("rooms/A/rooms/B/"))
        assertNull(RecordPaths.roomLabel(""))
    }

    @Test fun `projection paths - home notes, cabinets under home, the old root`() {
        assertTrue(RecordPaths.isHomeCopy("home/groceries.md"))
        assertTrue(RecordPaths.isHomeCopy("home/Work/Tax/receipts.md"))
        assertTrue(RecordPaths.isHomeCopy("home/Unsorted/a.md"))
        assertTrue(RecordPaths.isHomeCopy("rooms/Gym/home/warmup.md"))
        assertTrue(RecordPaths.isHomeCopy("rooms/A/rooms/B/home/Plans/plan.md"))
        assertFalse(RecordPaths.isHomeCopy("home/Work/scan.pdf"))
        assertFalse(RecordPaths.isHomeCopy("exports/home/a.md"))
        assertFalse(RecordPaths.isHomeCopy("home"))

        assertTrue(RecordPaths.isLegacyCopy("cabinets/a.md"))
        assertTrue(RecordPaths.isLegacyCopy("rooms/Gym/cabinets/W/a.md"))
        assertFalse(RecordPaths.isLegacyCopy("home/a.md"))

        assertTrue(RecordPaths.isNoteCopy("home/a.md") && RecordPaths.isNoteCopy("cabinets/W/a.md"))
        assertTrue(RecordPaths.isProjectionArea("home/W/x.csv") && RecordPaths.isProjectionArea("rooms/R/cabinets/W/x.csv"))
        assertFalse(RecordPaths.isProjectionArea("exports/a.csv"))
        assertFalse(RecordPaths.isProjectionArea("home"))
    }

    @Test fun `old and current places map one to one`() {
        assertEquals("home/a.md", RecordPaths.toCurrent("cabinets/a.md"))
        assertEquals("rooms/R/home/Work/Tax/x.md", RecordPaths.toCurrent("rooms/R/cabinets/Work/Tax/x.md"))
        assertNull(RecordPaths.toCurrent("home/a.md"))
        assertNull(RecordPaths.toCurrent("exports/cabinets/a.md"))
        assertEquals("rooms/R/cabinets/Unsorted/x.md", RecordPaths.toLegacy("rooms/R/home/Unsorted/x.md"))
        assertTrue(RecordPaths.isLegacy("cabinets/W/a.md") && !RecordPaths.isLegacy("home/W/a.md"))
    }

    /** The safe migration: an old copy goes only once its new copy is on disk; a gone note's old copy goes as before. */
    @Test fun `old copies wait for their new copy - everything else prunes as before`() {
        val stale = listOf("cabinets/a.md", "cabinets/Work/plan.md", "cabinets/Work/deleted.md", "home/renamed.md")
        val expected = setOf("home/a.md", "home/Work/plan.md")
        assertEquals(listOf("cabinets/Work/deleted.md", "home/renamed.md"), RecordPaths.prunable(stale, expected) { false })
        assertEquals(stale, RecordPaths.prunable(stale, expected) { true })
        assertEquals(listOf("cabinets/a.md", "cabinets/Work/deleted.md", "home/renamed.md"),
            RecordPaths.prunable(stale, expected) { it == "home/a.md" })
    }

    /** Idempotent: run again with nothing stale, nothing happens; with the old copy already gone, nothing to prune. */
    @Test fun `prunable is idempotent`() {
        val expected = setOf("home/a.md")
        assertEquals(emptyList<String>(), RecordPaths.prunable(emptyList(), expected) { true })
        val once = RecordPaths.prunable(listOf("cabinets/a.md"), expected) { true }
        assertEquals(listOf("cabinets/a.md"), once)
        assertEquals(emptyList<String>(), RecordPaths.prunable(listOf("cabinets/a.md") - once.toSet(), expected) { true })
    }

    /** Old and new side by side: a file in both places shows once, the current one first. */
    @Test fun `coexistence - a file in both places shows once`() {
        assertEquals(listOf("a.md", "b.md", "c.md"), RecordPaths.merged(listOf("a.md", "b.md"), listOf("A.md", "c.md"), { it }))
        assertEquals(listOf("x.md"), RecordPaths.merged(emptyList(), listOf("x.md"), { it }))
    }
}
