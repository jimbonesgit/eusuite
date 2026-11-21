package com.eumeter.eumessages

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Jim, 2026-11-21: Mark all read waits the chip's life before anything leaves; Undo in time = nothing sent. */
class HeldReadsTest {
    /** A prefs file stand-in: what a restart would read back. */
    private class Disk { var text: String? = null }
    private fun held(d: Disk) = HeldReads({ d.text }, { d.text = it })

    @Test fun aBatchIsWrittenDownAtOnceAndDueAfterTheHold() {
        val d = Disk()
        val b = held(d).hold(mapOf(1L to 3, 2L to 1), listOf("mail-1"), now = 1_000)
        assertEquals(1_000 + HeldReads.HOLD_MS, b.due)
        // a fresh start (the app was killed) finds it as it was
        val again = held(d).all().single()
        assertEquals(b, again)
        assertEquals(setOf(1L, 2L), held(d).heldConvs())
        assertEquals(setOf("mail-1"), held(d).heldMail())
    }

    @Test fun undoInTimeMeansTheSenderFindsNothing() {
        val d = Disk()
        val b = held(d).hold(mapOf(1L to 3), emptyList(), now = 0)
        assertNotNull(held(d).take(b.id))        // the Undo takes it
        assertNull(held(d).take(b.id))           // the sender, when its time comes: nothing to send
        assertTrue(held(d).all().isEmpty())
    }

    @Test fun onceSentAnUndoFindsNothingToCancel() {
        val d = Disk()
        val b = held(d).hold(mapOf(1L to 3), emptyList(), now = 0)
        assertNotNull(held(d).take(b.id))        // sent
        assertNull(held(d).take(b.id))           // a late Undo: only here, nothing to cancel
    }

    @Test fun batchesAreSeparate() {
        val d = Disk()
        val a = held(d).hold(mapOf(1L to 1), emptyList(), now = 10)
        val b = held(d).hold(mapOf(2L to 2), listOf("t"), now = 10)
        assertTrue(a.id != b.id)
        held(d).take(a.id)
        assertEquals(listOf(b), held(d).all())
    }

    @Test fun aSpoiledFileIsEmptyNotACrash() {
        val d = Disk().apply { text = "{not json" }
        assertTrue(held(d).all().isEmpty())
    }
}

/** Conversations and eumail's threads in one selection (Picks). */
class PicksTest {
    private fun thread(id: String) = MailView.Thread(id, "a", "INBOX", "s", "f", "f@x", "", 0, 1, 1)

    @Test fun bothKindsPickedApart() {
        val convs = listOf(1L, 2L, 3L)
        val threads = listOf(thread("x"), thread("y"))
        val keys = setOf(Picks.conv(2), Picks.mail("y"))
        assertEquals(listOf(2L), Picks.convs(keys, convs) { it })
        assertEquals(listOf("y"), Picks.threads(keys, threads).map { it.id })
        assertEquals(listOf("c:1", "c:2", "c:3", "m:x", "m:y"), Picks.all(convs, { it }, threads))
    }

    @Test fun aThreadIdThatLooksLikeANumberIsStillMail() {
        assertTrue(Picks.mail("2") != Picks.conv(2))
    }
}
