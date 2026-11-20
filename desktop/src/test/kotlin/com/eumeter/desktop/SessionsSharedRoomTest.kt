package com.eumeter.desktop

import com.eumeter.desktop.store.SessionsHere
import com.eumeter.ui.room.SessionsAcross
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The desktop never takes another person's session for the person's own: a room
 * eusync carries (or marked shared live) is shared even when the other person's
 * writer row carries no user id — as the phone judges it (OwnSessions.roomShared).
 */
class SessionsSharedRoomTest {
    private val me = "user-me"
    // Ben's writer row from an older client: no userUid
    private val writers = listOf(JSONObject().put("writerId", "w-ben").put("name", "Ben's phone"))
    private val ben = SessionsAcross.Writer(deviceName = "Ben's phone")

    private fun whose(shared: Boolean) = SessionsAcross.whose(false, "w-ben", "w-this-computer", ben, me, shared)

    @Test fun `a room eusync carries is shared - Ben's session is view only`() {
        val shared = SessionsHere.sharedRoom(writers, me, JSONObject().put("name", "Gym"), "Gym") { it == "Gym" }
        assertTrue(shared)
        assertEquals(SessionsAcross.Whose.SOMEONE_ELSE, whose(shared))
        assertFalse(SessionsAcross.canControl(whose(shared)))
    }

    @Test fun `a room marked shared live is shared`() {
        val row = JSONObject().put("name", "Lab").put("config", JSONObject().put("sharedLive", true).toString())
        assertTrue(SessionsHere.sharedRoom(writers, me, row, "Lab") { false })
    }

    @Test fun `another person's user id in the registry is enough`() {
        val w = writers + JSONObject().put("writerId", "w-anna").put("userUid", "user-anna")
        assertTrue(SessionsHere.sharedRoom(w, me, null, null) { false })
    }

    @Test fun `a personal room - an unknown writer is one of the person's own devices`() {
        val shared = SessionsHere.sharedRoom(writers, me, JSONObject().put("name", "Desk"), "Desk") { false }
        assertFalse(shared)
        assertEquals(SessionsAcross.Whose.MY_OTHER_DEVICE, whose(shared))
    }
}
