package com.eumeter.app.domain.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IngestSkipsTest {

    private class SQLiteFullException(m: String) : RuntimeException(m)
    private open class SQLiteConstraintException(m: String) : RuntimeException(m)
    private class SQLiteDiskIOExceptionOfSomeKind(m: String) : RuntimeException(m)

    @Test
    fun `a reason that depends on the row is permanent`() {
        assertFalse(IngestSkips.passing(org.json.JSONException("No value for timestamp")))
        assertFalse(IngestSkips.passing(IllegalArgumentException("annotations row: unknown entryKind zap")))
        assertFalse(IngestSkips.passing(ClassCastException("String cannot be cast to Number")))
        assertFalse(IngestSkips.passing(NullPointerException()))
        assertFalse(IngestSkips.passing(SQLiteConstraintException("UNIQUE constraint failed: notes.uid")))
    }

    @Test
    fun `a reason that depends on the moment is passing`() {
        assertTrue(IngestSkips.passing(IllegalArgumentException("metricEntries row: unresolved metricUid")))
        assertTrue(IngestSkips.passing(SQLiteFullException("database or disk is full")))
        assertTrue(IngestSkips.passing(SQLiteDiskIOExceptionOfSomeKind("disk I/O error")))
        assertTrue(IngestSkips.passing(java.io.IOException("read failed")))
        assertTrue(IngestSkips.passing(java.util.concurrent.CancellationException("cancelled")))
    }

    @Test
    fun `the words say which`() {
        val bad = IngestSkips.say("notes insert 1a2b3c4d", org.json.JSONException("No value for timestamp"))
        val full = IngestSkips.say("notes insert 1a2b3c4d", SQLiteFullException("database or disk is full"))
        val later = IngestSkips.say("notes insert 1a2b3c4d", IllegalArgumentException("row: unresolved roomUid (rooms)"))
        assertFalse(IngestSkips.isPassing(bad))
        assertTrue(IngestSkips.isPassing(full))
        assertTrue(IngestSkips.isPassing(later))
        assertTrue("the old word is still the one others look for", "unresolved" in later && !later.endsWith(IngestSkips.PASSING_MARK))
    }

    @Test
    fun `one bad row never holds the journal`() {
        val bad = listOf(IngestSkips.say("notes insert x", org.json.JSONException("No value for timestamp")))
        assertEquals(IngestSkips.Marks(advance = true, heldRuns = 0, gaveUp = false), IngestSkips.marks(bad, 0))
        assertEquals(IngestSkips.Marks(advance = true, heldRuns = 0, gaveUp = false), IngestSkips.marks(bad, 5))
    }

    @Test
    fun `a row lost to a full disk is read again, where it used to be passed over`() {
        val full = listOf(IngestSkips.say("notes insert x", SQLiteFullException("database or disk is full")))
        assertEquals(IngestSkips.Marks(advance = false, heldRuns = 1, gaveUp = false), IngestSkips.marks(full, 0))
    }

    @Test
    fun `holding ends - after the limit the marks move on and the run says so, then the count starts over`() {
        val later = listOf(IngestSkips.say("notes insert x", IllegalArgumentException("row: unresolved roomUid (rooms)")))
        var held = 0
        var runs = 0
        while (true) {
            runs++
            val m = IngestSkips.marks(later, held)
            held = m.heldRuns
            if (m.advance) { assertTrue(m.gaveUp); break }
            assertTrue("never without end", runs < 100)
        }
        assertEquals(IngestSkips.HOLD_LIMIT, runs)
        assertEquals(0, held)
        assertEquals(IngestSkips.Marks(advance = true, heldRuns = 0, gaveUp = false), IngestSkips.marks(emptyList(), 3))
    }
}
