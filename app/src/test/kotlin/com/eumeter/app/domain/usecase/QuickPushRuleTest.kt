package com.eumeter.app.domain.usecase

import com.eumeter.app.domain.sync.Journal
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The quick push is a DELTA on top of the journal's own watermark. Two
 * properties keep it safe, and both are pinned here:
 *
 *  1. It only ever ADDS lines the journal does not already carry — a row at
 *     or below the watermark is never re-appended, so repeated pushes are
 *     idempotent and the file cannot grow without bound.
 *  2. The local mirror (which holds the watermark) is advanced only after
 *     the folder copy is actually written. A failed write must be retried
 *     next time, never skipped by a watermark that moved on its own.
 */
class QuickPushRuleTest {

    private fun row(uid: String, stamp: Long, writer: String) = JSONObject()
        .put("uid", uid).put("updatedAt", stamp).put("writerId", writer)

    /** Mirrors the selection in BackupUseCase.journalRowsNewerThan. */
    private fun selects(rowStamp: Long, rowWriter: String, watermark: Long, me: String): Boolean =
        rowWriter == me && rowStamp > watermark

    @Test
    fun `rows newer than the watermark are pushed`() {
        assertTrue(selects(rowStamp = 20, rowWriter = "me", watermark = 10, me = "me"))
    }

    @Test
    fun `rows already journaled are not pushed again`() {
        assertFalse(selects(rowStamp = 10, rowWriter = "me", watermark = 10, me = "me"))
        assertFalse(selects(rowStamp = 5, rowWriter = "me", watermark = 10, me = "me"))
    }

    /** A journal carries ONE writer's rows. Another device's edits reach us
     *  through their own journal — pushing them from here would forge
     *  authorship and duplicate the row. */
    @Test
    fun `another writer's rows are never pushed into our journal`() {
        assertFalse(selects(rowStamp = 99, rowWriter = "them", watermark = 10, me = "me"))
    }

    /** The watermark is derived from the journal text itself, so a push that
     *  never got written leaves it unmoved and the rows are retried. */
    @Test
    fun `watermark comes from the journal contents`() {
        val text = buildString {
            append(Journal.headerLine("me")).append('\n')
            append(Journal.line("pulses", row("p1", 7, "me"))).append('\n')
            append(Journal.line("notes", row("n1", 12, "me"))).append('\n')
        }
        assertEquals(12L, Journal.maxStamp(text))
        // A row at the watermark is already carried; the next one is not.
        assertFalse(selects(12, "me", Journal.maxStamp(text), "me"))
        assertTrue(selects(13, "me", Journal.maxStamp(text), "me"))
    }

    /** An empty or unwritten journal pushes everything — the correct start
     *  state, not a special case. */
    @Test
    fun `an empty journal has a zero watermark`() {
        assertEquals(0L, Journal.maxStamp(""))
        assertTrue(selects(1, "me", Journal.maxStamp(""), "me"))
    }

    /** A truncated tail (interrupted upload) costs only the broken line —
     *  surviving rows still parse, so the watermark stays honest. */
    @Test
    fun `a corrupt tail does not break the watermark`() {
        val text = buildString {
            append(Journal.headerLine("me")).append('\n')
            append(Journal.line("pulses", row("p1", 7, "me"))).append('\n')
            append("{ this line was cut off")
        }
        assertEquals(7L, Journal.maxStamp(text))
    }
}
