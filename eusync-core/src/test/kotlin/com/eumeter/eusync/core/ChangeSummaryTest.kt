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
