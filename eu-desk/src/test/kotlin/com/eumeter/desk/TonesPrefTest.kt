package com.eumeter.desk

import com.eumeter.common.EuApps
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Each app's own tones switch on the desktop, and eumeter's one-time "Apply to all". */
class TonesPrefTest {
    @get:Rule val tmp = TemporaryFolder()

    @Before fun pointAtTemp() { TonesPref.dir = tmp.newFolder("tones") }
    @After fun reset() { TonesPref.dir = null }

    @Test fun onUntilTurnedOffAndKeptPerApp() {
        assertTrue(TonesPref.enabled("eufiles"))
        TonesPref.set("eufiles", false)
        assertFalse(TonesPref.enabled("eufiles"))
        assertTrue(TonesPref.enabled("eusync"))
        TonesPref.set("eufiles", true)
        assertTrue(TonesPref.enabled("eufiles"))
    }

    /** A choice kept under an app's former name (euclock) is the renamed app's until it is set again. */
    @Test fun aChoiceUnderTheFormerNameStillHolds() {
        TonesPref.file("euclock").apply { parentFile.mkdirs(); writeText("off\n") }
        assertFalse(TonesPref.enabled("eutime"))
        TonesPref.set("eutime", true)
        assertTrue(TonesPref.enabled("eutime"))
        assertEquals("off\n", TonesPref.file("euclock").readText())   // the old file is never rewritten or removed
    }

    @Test fun anUnreadableFileReadsAsOn() {
        TonesPref.file("eufiles").apply { parentFile.mkdirs(); writeText("garbage") }
        assertTrue(TonesPref.enabled("eufiles"))
    }

    @Test fun bindShowsTheStoredChoiceAndTheSaverKeepsIt() {
        TonesPref.set("eutest", false)
        val seen = mutableListOf<Boolean>()
        val save = TonesPref.bind("eutest") { seen += it }
        assertEquals(listOf(false), seen)
        save(true)
        assertTrue(TonesPref.enabled("eutest"))
        assertEquals(listOf(false, true), seen)
        // another app's file changing doesn't touch this one's look
        TonesPref.set("eusync", false)
        assertEquals(listOf(false, true), seen)
    }

    @Test fun theSocketOpSetsTheRunningAppAtOnce() {
        val f = tmp.root.resolve("t.sock")
        val seen = mutableListOf<Boolean>()
        TonesPref.bind("eutest") { seen += it }
        val s = FamilySocket("eutest", file = f) { _, _ -> null }
        assertTrue(s.start())
        try {
            val a = FamilySocket.ask(f, JSONObject().put("op", "tones").put("on", false))!!
            assertTrue(a.getBoolean("ok"))
            assertFalse(TonesPref.enabled("eutest"))
            assertEquals(false, seen.last())
            // a value that isn't one is refused, not guessed
            assertFalse(FamilySocket.ask(f, JSONObject().put("op", "tones").put("on", "maybe"))!!.getBoolean("ok"))
            assertFalse(TonesPref.enabled("eutest"))
        } finally { s.stop() }
    }

    @Test fun applyToAllWritesAppsThatAreNotRunning() {
        val targets = listOf(EuApps.App("eunotrunning", null, "eunotrunning", "test"))
        val live = TonesPref.setAll(false, targets)
        assertTrue(live.isEmpty())
        assertFalse(TonesPref.enabled("eunotrunning"))
        TonesPref.setAll(true, targets)
        assertTrue(TonesPref.enabled("eunotrunning"))
    }
}
