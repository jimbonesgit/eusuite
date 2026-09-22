package com.eumeter.eusync.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The history contradicted itself: a run could say "pushed 2" on the
 * summary line and "Nothing needed moving" in the detail view, because the
 * two were derived from different things — counts for one, stored path
 * lists for the other. Paths go missing for ordinary reasons, so the counts
 * are the record and every screen renders from them through [SyncNote].
 */
class SyncNoteTest {

    @Test
    fun `a run that moved files never reads as quiet`() {
        assertTrue(!SyncNote.isQuiet(pulled = 0, pushed = 2, conflicts = 0, deleted = 0))
        val summary = SyncNote.summarise(pulled = 0, pushed = 2, conflicts = 0, deleted = 0)
        assertTrue("summary must mention the pushed files: $summary", summary.contains("2"))
    }

    @Test
    fun `counts saying work happened with no paths explains itself`() {
        // THE ORIGINAL BUG: 2 pushed, but no stored paths. The detail view
        // used to conclude "nothing needed moving" from the empty list.
        val why = SyncNote.missingPathsReason(
            pulled = 0, pushed = 2, conflicts = 0, deleted = 0, storedPathCount = 0,
        )
        assertNotNull("must explain the missing list, not deny the work", why)
        assertTrue(
            "must not claim nothing moved: $why",
            !why!!.lowercase().contains("nothing to carry") &&
                !why.lowercase().contains("nothing was changed"),
        )
        assertTrue("must acknowledge the 2 files: $why", why.contains("2"))
    }

    @Test
    fun `a genuinely quiet full pass says so`() {
        val why = SyncNote.missingPathsReason(
            pulled = 0, pushed = 0, conflicts = 0, deleted = 0, storedPathCount = 0,
        )
        assertNotNull(why)
        assertTrue("$why", why!!.contains("nothing to carry"))
    }

    @Test
    fun `a skipped run is distinguished from a full pass that found nothing`() {
        val skipped = SyncNote.summarise(0, 0, 0, 0, skipped = true)
        val walked = SyncNote.summarise(0, 0, 0, 0, skipped = false)
        assertTrue(
            "the fast path and a full quiet pass are different facts",
            skipped != walked,
        )
    }

    @Test
    fun `no reason is given when there are paths to show`() {
        assertNull(
            SyncNote.missingPathsReason(
                pulled = 0, pushed = 2, conflicts = 0, deleted = 0, storedPathCount = 2,
            ),
        )
    }

    @Test
    fun `every moved category appears in the summary`() {
        val s = SyncNote.summarise(pulled = 1, pushed = 2, conflicts = 3, deleted = 4)
        listOf("1", "2", "3", "4").forEach {
            assertTrue("summary dropped a category ($it): $s", s.contains(it))
        }
    }

    @Test
    fun `MirrorSync Result renders through the same words`() {
        val r = MirrorSync.Result(pulled = 0, pushed = 2, conflicts = 0, deleted = 0)
        assertEquals(SyncNote.summarise(0, 2, 0, 0, false), r.note())
    }

    @Test
    fun `declined files are said, never folded into "nothing changed"`() {
        // The cheap carry looked at three files and left them for the full
        // check. Nothing else moved — and the old wording called that
        // "nothing had changed", which is how a note that was declined on
        // every run stayed invisible in the history.
        val only = SyncNote.summarise(0, 0, 0, 0, skipped = true, declined = 3)
        assertTrue("must name the declines: $only", only.contains("3 left for the full check"))
        assertTrue("must not claim nothing changed: $only", !only.contains("nothing had changed"))
        val mixed = SyncNote.summarise(pulled = 1, pushed = 0, conflicts = 0, deleted = 0, declined = 1)
        assertTrue(mixed, mixed.contains("1 down") && mixed.contains("1 left for the full check"))
        // And a run with no declines reads exactly as before.
        assertEquals(SyncNote.summarise(0, 0, 0, 0, skipped = true), SyncNote.summarise(0, 0, 0, 0, skipped = true, declined = 0))
        val r = MirrorSync.Result(pulled = 0, pushed = 0, conflicts = 0, deleted = 0, skipped = true, declined = 2)
        assertEquals(SyncNote.summarise(0, 0, 0, 0, skipped = true, declined = 2), r.note())
    }
}
