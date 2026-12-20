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
        // the running time hidden: it still says that a session runs, and whose
        assertEquals("session active · on Pixel", SessionsAcross.headline(false, null, "on Pixel"))
        assertEquals("session paused", SessionsAcross.headline(true, null, null))
        assertEquals("Anna’s session · view only", SessionsAcross.othersLine(false, null, "Anna’s"))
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

    // ── other people's sessions are view only; several run at once (Jim, 2026-11-20) ──

    private data class S(val name: String, val whose: Whose, val paused: Boolean, val startedAt: Long)

    @Test fun anotherPersonsSessionIsViewOnly() {
        assertFalse(SessionsAcross.canControl(Whose.SOMEONE_ELSE))
        assertTrue(SessionsAcross.canControl(Whose.HERE))
        assertTrue(SessionsAcross.canControl(Whose.MY_OTHER_DEVICE))
        assertEquals("Anna’s session · 0:12:03 · view only", SessionsAcross.othersLine(false, "0:12:03", "Anna’s"))
        assertEquals("someone else’s session (paused) · 0:01:00 · view only", SessionsAcross.othersLine(true, "0:01:00", null))
    }

    @Test fun mineIsNeverSomeoneElses() {
        val anna = S("anna", Whose.SOMEONE_ELSE, false, 500)
        // only Anna runs a session: I have none to act on (and may start my own)
        assertNull(SessionsAcross.mine(listOf(anna), { it.whose }, { it.paused }, { it.startedAt }))
        val mineHere = S("me", Whose.HERE, true, 100)
        val mineElsewhere = S("pixel", Whose.MY_OTHER_DEVICE, false, 900)
        // followed here beats my other device's, even paused; Anna's newer one never wins
        assertEquals("me", SessionsAcross.mine(listOf(anna, mineHere, mineElsewhere), { it.whose }, { it.paused }, { it.startedAt })?.name)
        assertEquals("pixel", SessionsAcross.mine(listOf(anna, mineElsewhere), { it.whose }, { it.paused }, { it.startedAt })?.name)
    }

    @Test fun severalSessionsShowMineFirst() {
        val list = listOf(
            S("ben", Whose.SOMEONE_ELSE, false, 100), S("anna", Whose.SOMEONE_ELSE, false, 50),
            S("pixel", Whose.MY_OTHER_DEVICE, false, 10), S("me", Whose.HERE, false, 900),
        )
        assertEquals(listOf("me", "pixel", "anna", "ben"), SessionsAcross.displayOrder(list, { it.whose }, { it.startedAt }).map { it.name })
    }

    @Test fun theDoorSaysMineFirstThenOthers() {
        assertNull(SessionsAcross.doorLine(false, false, 0))
        assertEquals("session active", SessionsAcross.doorLine(true, false, 0))
        assertEquals("session paused · +1 other", SessionsAcross.doorLine(true, true, 1))
        assertEquals("session active · +2 others", SessionsAcross.doorLine(true, false, 2))
        assertEquals("1 other’s session", SessionsAcross.doorLine(false, false, 1))
        assertEquals("3 others’ sessions", SessionsAcross.doorLine(false, false, 3))
    }
}
