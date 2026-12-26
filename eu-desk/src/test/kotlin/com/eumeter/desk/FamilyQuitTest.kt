package com.eumeter.desk

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Asking a made-up program to quit, on a socket of the test's own (docs/FAMILY_UI.md §22). */
class FamilyQuitTest {
    @get:Rule val tmp = TemporaryFolder()

    @After fun clear() { FamilyQuit.way = null; FamilyQuit.seen = null }

    @Test fun nothingThereIsNotRunning() {
        val f = tmp.root.resolve("nobody.sock")
        assertNull(FamilyQuit.running("eutest", f))
        assertEquals(FamilyQuit.Asked.NOT_RUNNING, FamilyQuit.ask("eutest", f))
    }

    @Test fun aProgramFromBeforeCannotBeAsked() {
        val f = tmp.root.resolve("old.sock")
        val s = FamilySocket("eutest", file = f) { _, _ -> null }
        assertTrue(s.start())
        try {
            val r = FamilyQuit.running("eutest", f)!!
            assertFalse(r.canQuit); assertNull(r.window); assertNull(r.tray)
            // it says nothing of what shows: never called unseen on a guess
            assertFalse(r.unseen)
            assertEquals(FamilyQuit.Asked.CANNOT, FamilyQuit.ask("eutest", f))
            // the word alone reads as absent, as every unknown op does
            assertNull(FamilySocket.ask(f, JSONObject().put("op", FamilyQuit.OP)))
        } finally { s.stop() }
    }

    @Test fun saysWhatShowsAndEndsItselfWhenAsked() {
        val f = tmp.root.resolve("new.sock")
        val s = FamilySocket("eutest", file = f) { _, _ -> null }
        assertTrue(s.start())
        val ended = CountDownLatch(1)
        FamilyQuit.seen = { FamilyQuit.Seen(window = false, tray = false) }
        // its own Quit: here, the socket stops answering (as a program that has left)
        FamilyQuit.way = { s.stop(); ended.countDown() }
        val r = FamilyQuit.running("eutest", f)!!
        assertTrue(r.canQuit); assertTrue(r.unseen)
        assertEquals(FamilyQuit.Asked.ENDED, FamilyQuit.ask("eutest", f, waitMs = 5_000))
        assertTrue(ended.await(1, TimeUnit.SECONDS))
        assertNull(FamilyQuit.running("eutest", f))
    }

    @Test fun inTheTrayIsNotUnseen() {
        val f = tmp.root.resolve("tray.sock")
        val s = FamilySocket("eutest", file = f) { _, _ -> null }
        assertTrue(s.start())
        try {
            FamilyQuit.seen = { FamilyQuit.Seen(window = false, tray = true) }
            val r = FamilyQuit.running("eutest", f)!!
            assertFalse(r.unseen); assertEquals(false, r.window); assertEquals(true, r.tray)
        } finally { s.stop() }
    }

    @Test fun askedToShowAndShowingNothingItQuitsAndTheStartGoesOn() {
        val f = tmp.root.resolve("nothing.sock")
        val s = FamilySocket("eutest", file = f) { _, _ -> null }
        assertTrue(s.start())
        var window = false
        FamilyQuit.seen = { FamilyQuit.Seen(window = window, tray = false) }
        FamilyQuit.way = { s.stop() }
        Thread { Thread.sleep(400); window = true }.start()
        assertTrue("its window came within a moment", FamilyQuit.showed("eutest", f, waitMs = 5_000)); assertTrue(s.running)
        window = false
        assertFalse("nothing shows: it has quit", FamilyQuit.showed("eutest", f, waitMs = 300)); assertFalse(s.running)
        assertTrue("nobody there: nothing to do", FamilyQuit.showed("eutest", f, waitMs = 300))
    }

    @Test fun oneThatSaysYesAndStaysIsStillThere() {
        val f = tmp.root.resolve("stays.sock")
        val s = FamilySocket("eutest", file = f) { _, _ -> null }
        assertTrue(s.start())
        try {
            FamilyQuit.way = { /* a question of its own is open: it does not go */ }
            assertEquals(FamilyQuit.Asked.STILL_THERE, FamilyQuit.ask("eutest", f, waitMs = 700))
        } finally { s.stop() }
    }
}
