package com.eumeter.eusync.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Is my stuff synced?" is answered by one line under the record. It used to
 * read "Last try · Wed 14:22 · failed: …" where 14:22 was the last SUCCESS,
 * not the try — and a weekday cannot tell this week from last week.
 */
class LastCarriedLineTest {
    private val now = 1_800_000_000_000L
    private val min = 60_000L

    @Test
    fun `ago reads as a glance`() {
        assertEquals("just now", SyncNote.ago(now - 30_000L, now))
        assertEquals("just now", SyncNote.ago(now + 5_000L, now)) // skew
        assertEquals("12 min ago", SyncNote.ago(now - 12 * min, now))
        assertEquals("3 h ago", SyncNote.ago(now - 190 * min, now))
        assertEquals("1 day ago", SyncNote.ago(now - 25 * 60 * min, now))
        assertEquals("9 days ago", SyncNote.ago(now - 9 * 24 * 60 * min, now))
    }

    @Test
    fun `a carry says when, then what`() {
        assertEquals(
            "Last carried 5 min ago · 2 down, 1 up",
            SyncNote.lastCarriedLine(now - 5 * min, "2 down, 1 up", now),
        )
    }

    @Test
    fun `a failure never borrows the last success's time as its own`() {
        val line = SyncNote.lastCarriedLine(now - 3 * 60 * min, "failed: no connection", now)
        assertEquals("failed: no connection · last carried 3 h ago", line)
    }

    @Test
    fun `trouble with no carry ever says so`() {
        assertEquals(
            "failed: not signed in · not carried yet",
            SyncNote.lastCarriedLine(0L, "failed: not signed in", now),
        )
    }

    @Test
    fun `stops, removals and waits are trouble, summaries are not`() {
        assertTrue(SyncNote.isTrouble("stopped by you at x — the next run carries on"))
        assertTrue(SyncNote.isTrouble("stopped syncing — this device was removed"))
        assertTrue(SyncNote.isTrouble("interrupted by the system — the next run carries on"))
        assertTrue(SyncNote.isTrouble("sync failed: boom"))
        assertFalse(SyncNote.isTrouble(SyncNote.summarise(2, 1, 0, 0)))
        assertFalse(SyncNote.isTrouble(SyncNote.summarise(0, 0, 0, 0, skipped = true)))
        assertFalse(SyncNote.isTrouble(SyncNote.summarise(0, 0, 0, 0)))
    }

    @Test
    fun `a plain fact with no carry is shown as it is`() {
        assertEquals(
            "shared in place — eumeter's backup keeps it fresh",
            SyncNote.lastCarriedLine(0L, "shared in place — eumeter's backup keeps it fresh", now),
        )
        assertEquals("", SyncNote.lastCarriedLine(0L, "", now))
    }
}
