package com.eumeter.euinstaller.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What Android will ask, and what is said of it (core/Asking.kt). */
class AskingTest {
    private val me = SELF_PACKAGE
    private val app = "com.eumeter.eumusic"

    @Test fun `the floors are the ones Android's own text gives`() {
        assertNull(targetFloor(30))
        assertEquals(29, targetFloor(31)); assertEquals(29, targetFloor(32)); assertEquals(30, targetFloor(33))
        assertEquals(31, targetFloor(34)); assertEquals(33, targetFloor(35)); assertEquals(34, targetFloor(36))
        assertEquals(34, targetFloor(37))   // not written down yet: the last one known
    }

    @Test fun `an app euinstaller put on is updated with no question from Android 12`() {
        for (sdk in 31..36) assertEquals(Asks.NOTHING, asks(sdk, app, me, null, 35))
        assertEquals(Asks.NOTHING, asks(36, app, me, me, 35))
    }

    @Test fun `the daily check leaves only the app that is itself in use, and other apps update`() {
        // Android 14 on: Android's own answer decides, whatever is heard
        assertTrue(leftForLater(34, gentle = true, soundPlaying = false, plays = false))
        assertTrue(leftForLater(36, gentle = true, soundPlaying = true, plays = true))
        assertEquals(false, leftForLater(34, gentle = false, soundPlaying = true, plays = true))    // another app's music does not hold an idle app back
        assertEquals(false, leftForLater(35, gentle = false, soundPlaying = false, plays = true))
        // Android 12 and 13 have no answer to give, and Android 14 sometimes none: while sound plays, an app that plays
        // sound may be the one playing and is left (a film is not ended); an app that plays nothing is updated
        for (sdk in 31..36) {
            assertTrue(leftForLater(sdk, gentle = null, soundPlaying = true, plays = true))
            assertEquals(false, leftForLater(sdk, gentle = null, soundPlaying = true, plays = false))
            assertEquals(false, leftForLater(sdk, gentle = null, soundPlaying = false, plays = true))
        }
        // (an answer that cannot exist before Android 14 counts for nothing)
        assertTrue(leftForLater(33, gentle = false, soundPlaying = true, plays = true))
        assertEquals(false, leftForLater(33, gentle = true, soundPlaying = false, plays = true))
    }

    @Test fun `before Android 12 every update asks`() {
        assertEquals(Asks.EVERY_TIME, asks(30, app, me, null, 35))
        assertEquals(Asks.EVERY_TIME, asks(28, me, me, null, 35))
    }

    @Test fun `an app put on another way asks once`() {
        assertEquals(Asks.THIS_ONCE, asks(35, app, null, null, 35))                       // adb, no installer named
        assertEquals(Asks.THIS_ONCE, asks(35, app, "com.android.shell", null, 35))
        assertEquals(Asks.THIS_ONCE, asks(35, app, "com.google.android.packageinstaller", null, 35))   // an older euinstaller's file, opened by hand
    }

    @Test fun `another app that owns the updates is asked about once`() {
        assertEquals(Asks.THIS_ONCE, asks(35, app, me, "org.other.store", 35))
    }

    @Test fun `euinstaller updates itself with no question however it came`() {
        assertEquals(Asks.NOTHING, asks(35, me, null, null, 35))
        assertEquals(Asks.NOTHING, asks(35, me, "com.android.shell", null, 35))
    }

    @Test fun `an app made for an old Android asks every time, euinstaller itself too`() {
        // euhome is made for level 32 on purpose (its Bluetooth switch): fine to Android 14, asked about from 15
        assertEquals(Asks.NOTHING, asks(34, "com.eumeter.eulock", me, null, 32))
        assertEquals(Asks.EVERY_TIME, asks(35, "com.eumeter.eulock", me, null, 32))
        assertEquals(Asks.EVERY_TIME, asks(36, "com.eumeter.eulock", me, null, 32))
        // eutube is made for 34: the newest Android written down still takes it
        assertEquals(Asks.NOTHING, asks(36, "com.eumeter.eutube", me, null, 34))
        assertEquals(Asks.EVERY_TIME, asks(36, me, me, null, 33))
    }

    @Test fun `why an app asks every time is said, and only then`() {
        assertNull(everyTimeWhy(35, 35, "eumusic"))
        assertTrue(everyTimeWhy(35, 32, "euhome")!!.contains("euhome"))
        assertNotNull(everyTimeWhy(29, 35, "eumusic"))
    }

    @Test fun `the quiet line says what, how and when`() {
        val at = java.text.SimpleDateFormat("yyyy/MM/dd HH:mm", java.util.Locale.ROOT).parse("2026/12/21 03:12")!!.time
        assertEquals("eumusic updated by itself, 2026/12/21 03:12", latelyLine(Done(app, "eumusic", at, "0.1.0", byItself = true)))
        assertEquals("eumusic updated, 2026/12/21 03:12", latelyLine(Done(app, "eumusic", at, "0.1.0", byItself = false)))
        assertEquals("eutime put on, 2026/12/21 03:12", latelyLine(Done("com.eumeter.euclock", "eutime", at, "0.1.0", byItself = false, fresh = true)))
        assertEquals("eumusic updated by itself, 2026/12/21 03:12. It now also asks Android for: CAMERA",
            latelyLine(Done(app, "eumusic", at, "0.1.0", byItself = true, newPermissions = listOf("CAMERA"))))
    }

    @Test fun `only what was not asked for before is new`() {
        assertEquals(listOf("CAMERA"), newPermissions(listOf("android.permission.INTERNET"), listOf("android.permission.INTERNET", "android.permission.CAMERA")))
        assertEquals(emptyList<String>(), newPermissions(listOf("a.B", "a.C"), listOf("a.C")))
    }

    @Test fun `lately is the newest first and not endless`() {
        val all = (1..40).map { Done(app, "eumusic", it.toLong(), "", byItself = true) }
        assertEquals(30, lately(all).size); assertEquals(40L, lately(all).first().at)
    }
}
