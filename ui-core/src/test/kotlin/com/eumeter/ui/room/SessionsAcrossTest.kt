package com.eumeter.ui.room

import com.eumeter.ui.room.SessionsAcross.Whose
import com.eumeter.ui.room.SessionsAcross.Writer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The session-visibility rule (docs/SESSIONS_ACROSS_DEVICES.md §1). */
class SessionsAcrossTest {
    private val me = "w-desk"
    private val phone = Writer(deviceName = "Pixel", userUid = "u-jim", userName = "Jim")
    private val anna = Writer(deviceName = "Anna's phone", userUid = "u-anna", userName = "Anna")

    @Test fun followedIsHereWhoeverTouchedItLast() {
        // a pause pressed on the phone restamps the writer; the desktop that started it still follows it
        assertEquals(Whose.HERE, SessionsAcross.whose(true, "w-phone", me, phone, "u-jim", roomShared = false))
        assertNull(SessionsAcross.where(Whose.HERE, "w-phone", me, phone))
    }

    @Test fun phoneSessionShowsOnDesktopAsRunningThere() {
        val w = SessionsAcross.whose(false, "w-phone", me, phone, "u-jim", roomShared = false)
        assertEquals(Whose.MY_OTHER_DEVICE, w)
        assertTrue(SessionsAcross.canJoin(w))
        assertEquals("on Pixel", SessionsAcross.where(w, "w-phone", me, phone))
        assertEquals("session active · 0:12:03 · on Pixel", SessionsAcross.headline(false, "0:12:03", "on Pixel"))
    }

    @Test fun anotherPersonsSessionIsTheirsAndNeverJoinable() {
        val w = SessionsAcross.whose(false, "w-anna", me, anna, "u-jim", roomShared = true)
        assertEquals(Whose.SOMEONE_ELSE, w)
        assertFalse(SessionsAcross.canJoin(w))
        assertEquals("Anna’s", SessionsAcross.where(w, "w-anna", me, anna))
    }

    @Test fun unknownWriterIsMineInAPersonalRoomButNotInASharedOne() {
        assertEquals(Whose.MY_OTHER_DEVICE, SessionsAcross.whose(false, "w-x", me, null, "u-jim", roomShared = false))
        assertEquals(Whose.SOMEONE_ELSE, SessionsAcross.whose(false, "w-x", me, null, "u-jim", roomShared = true))
        assertEquals("on another device", SessionsAcross.where(Whose.MY_OTHER_DEVICE, "w-x", me, null))
    }

    @Test fun touchedHereButNotFollowedIsAnotherDevice() {
        // this computer paused the phone's session: writer = me, still the phone's sitting
        val w = SessionsAcross.whose(false, me, me, null, "u-jim", roomShared = true)
        assertEquals(Whose.MY_OTHER_DEVICE, w)
        assertEquals("on another device", SessionsAcross.where(w, me, me, Writer(deviceName = "Desk")))
    }

    @Test fun seedTakesTheOldRuleOnceThenTheListRules() {
        val running = listOf("s1" to me, "s2" to "w-phone")
        assertEquals(setOf("s1"), SessionsAcross.seed(null, running, me))
        assertEquals(setOf("s9"), SessionsAcross.seed(setOf("s9"), running, me))
        assertTrue(SessionsAcross.follows("s1", setOf("s1")))
        assertFalse(SessionsAcross.follows("s2", setOf("s1")))
        assertEquals(setOf("s1"), SessionsAcross.prune(setOf("s1", "gone"), setOf("s1", "s2")))
    }

    @Test fun syncGapIsQuietWhenFreshOrNeverSynced() {
        val now = 10_000_000L
        assertNull(SessionsAcross.syncGap(0L, now))
        assertNull(SessionsAcross.syncGap(now - 60_000L, now))
        assertEquals("Last synced 3 min ago", SessionsAcross.syncGap(now - 3 * 60_000L, now))
        assertEquals("Last synced 2 h ago", SessionsAcross.syncGap(now - 125 * 60_000L, now))
    }
}
