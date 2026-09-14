package com.eumeter.eusync.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChangeSummaryTest {

    private fun line(table: String, uid: String, stamp: Long, deleted: Boolean = false) =
        """{"table":"$table","row":{"uid":"$uid","updatedAt":$stamp""" +
            (if (deleted) ""","deletedAt":123""" else "") + "}}"

    @Test fun `says what changed, not which file it was in`() {
        val text = listOf(
            """{"kind":"eumeter-journal"}""",
            line("notes", "a", 10),
            line("notes", "b", 11),
            line("metricEntries", "c", 12),
        ).joinToString("\n")
        assertEquals(
            "2 quick notes, 1 entry",
            ChangeSummary.describe(ChangeSummary.ofJournal(text)),
        )
    }

    @Test fun `only counts what this run added`() {
        val text = listOf(
            line("notes", "old", 5),
            line("notes", "new", 50),
        ).joinToString("\n")
        assertEquals(
            "1 quick note",
            ChangeSummary.describe(ChangeSummary.ofJournal(text, sinceStamp = 10)),
        )
    }

    @Test fun `a removal is not reported as an edit`() {
        val text = line("notes", "a", 10, deleted = true)
        val out = ChangeSummary.describe(ChangeSummary.ofJournal(text))!!
        assertTrue("must say it was removed: $out", out.contains("removed"))
    }

    @Test fun `nothing to say returns null rather than an empty string`() {
        assertNull(ChangeSummary.describe(ChangeSummary.ofJournal("")))
        assertNull(ChangeSummary.describe(ChangeSummary.ofJournal("not a journal")))
    }

    @Test fun `table names are said in the user's words`() {
        assertEquals("quick note", ChangeSummary.nameOf("notes"))
        assertEquals("entry", ChangeSummary.nameOf("metricEntries"))
        assertEquals("visit", ChangeSummary.nameOf("roomSessions"))
        // An unknown table is passed through rather than mislabelled.
        assertEquals("somethingNew", ChangeSummary.nameOf("somethingNew"))
    }

    @Test fun `a non-journal file is described by what it is`() {
        assertEquals("the record", ChangeSummary.describePath("data.json"))
        assertTrue(
            ChangeSummary.describePath("standing-notes/health.md").contains("health"),
        )
        assertEquals("recent changes", ChangeSummary.describePath("journal/abc.jsonl"))
    }
}

class ProgressWordingTest {
    private fun line(op: String) = ChangeSummary.progressLine("Your record", op)

    @org.junit.Test
    fun `inside a room folder the line is headed by the room, never the record`() {
        org.junit.Assert.assertEquals(
            "Room \u201CGym\u201D \u2014 pushing recent changes",
            line("pushing rooms/Gym/journal/abc.jsonl"),
        )
        org.junit.Assert.assertEquals(
            "Room \u201CA/B\u201D \u2014 pulling the record",
            line("pulling rooms/A/rooms/B/data.json"),
        )
        org.junit.Assert.assertEquals(
            "Room \u201CGym\u201D \u2014 listing cabinets/box \u2014 3 folders, 9 files so far",
            line("listing rooms/Gym/cabinets/box \u2014 3 folders, 9 files so far"),
        )
        org.junit.Assert.assertEquals(
            "Room \u201CGym\u201D \u2014 listing the folder \u2014 3 folders, 9 files so far",
            line("listing rooms/Gym \u2014 3 folders, 9 files so far"),
        )
        org.junit.Assert.assertEquals(
            "Room \u201CGym\u201D \u2014 could not read quick-notes/a.md \u2014 left for the next run",
            line("could not read rooms/Gym/quick-notes/a.md \u2014 left for the next run"),
        )
    }

    @org.junit.Test
    fun `at the top level the record keeps its own name`() {
        org.junit.Assert.assertEquals("Your record \u2014 sending the record", line("sending data.json"))
        org.junit.Assert.assertEquals(
            "Your record \u2014 pushing standing note \u201Cdiary\u201D",
            line("pushing standing-notes/diary.md"),
        )
        org.junit.Assert.assertEquals(
            "Your record \u2014 listing the folder \u2014 1 folders, 2 files so far",
            line("listing the folder \u2014 1 folders, 2 files so far"),
        )
        org.junit.Assert.assertEquals("Your record \u2014 nothing changed", line("nothing changed"))
    }
}
