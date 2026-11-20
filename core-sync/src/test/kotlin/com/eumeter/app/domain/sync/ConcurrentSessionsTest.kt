package com.eumeter.app.domain.sync

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * TWO PEOPLE, ONE ROOM, TWO SESSIONS AT ONCE (Jim, 2026-11-20: "multiple
 * people can record a session simultaneously in the same room, the sessions
 * dont conflict, interfere or compete at all"). Each one's start, end,
 * survey and stamps stay its own through every merge.
 */
class ConcurrentSessionsTest {
    private val room = "room-uid"

    private fun session(uid: String, writer: String, startedAt: Long, updatedAt: Long, endedAt: Long? = null, paused: Long? = null, id: Long = 1, survey: String? = null) = JSONObject()
        .put("id", id).put("uid", uid).put("roomUid", room).put("roomId", 7).put("startedAt", startedAt)
        .put("endedAt", endedAt ?: JSONObject.NULL).put("pauseStartedAt", paused ?: JSONObject.NULL).put("pausedAccumMs", 0)
        .put("deletedAt", JSONObject.NULL).put("updatedAt", updatedAt).put("writerId", writer)
        .apply { if (survey != null) put("startSurveyResponseUid", survey) }

    private fun record(vararg rows: JSONObject) = JSONObject().put("roomSessions", JSONArray().apply { rows.forEach { put(it) } })

    private fun byUid(rec: JSONObject): Map<String, JSONObject> {
        val a = rec.getJSONArray("roomSessions")
        return (0 until a.length()).map { a.getJSONObject(it) }.associateBy { it.getString("uid") }
    }

    @Test fun bothSessionsSurviveTheMergeEvenWithTheSameIdAndStart() {
        // Anna's phone and Ben's phone each minted local id 1, started in the same millisecond
        val anna = session("s-anna", "w-anna", startedAt = 1000, updatedAt = 1000, id = 1, survey = "r-anna")
        val ben = session("s-ben", "w-ben", startedAt = 1000, updatedAt = 1001, id = 1, survey = "r-ben")
        val mine = record(anna)
        MergeCore.mergeRetainedEntries(mine, listOf(record(ben)))
        val rows = byUid(mine)
        assertEquals(setOf("s-anna", "s-ben"), rows.keys)
        assertEquals("r-anna", rows.getValue("s-anna").getString("startSurveyResponseUid"))
        assertEquals("r-ben", rows.getValue("s-ben").getString("startSurveyResponseUid"))
        assertTrue(rows.values.all { it.isNull("endedAt") })
    }

    @Test fun oneEndingNeverEndsTheOther() {
        val annaRunning = session("s-anna", "w-anna", 1000, 1000)
        val benRunning = session("s-ben", "w-ben", 1200, 1200)
        val benEnded = session("s-ben", "w-ben", 1200, 5000, endedAt = 5000)
        val annas = record(annaRunning, benRunning)
        MergeCore.mergeRetainedEntries(annas, listOf(record(benEnded)))
        val rows = byUid(annas)
        assertEquals(5000L, rows.getValue("s-ben").getLong("endedAt"))
        assertTrue("Anna's keeps running", rows.getValue("s-anna").isNull("endedAt"))
        // the sticky end is per row: Ben's end has nothing to say about Anna's
        assertNull(SessionEnd.keepEnd(winner = annaRunning, ended = annaRunning))
        assertFalse(SessionEnd.mustKeepEnd(winnerEndedAt = null, winnerDeleted = false, loserEndedAt = null))
    }

    @Test fun mergeOrderNeverMatters() {
        val a = session("s-anna", "w-anna", 1000, 3000, paused = 2500)
        val b = session("s-ben", "w-ben", 900, 2000)
        val one = record(a); MergeCore.mergeRetainedEntries(one, listOf(record(b)))
        val two = record(b); MergeCore.mergeRetainedEntries(two, listOf(record(a)))
        val x = byUid(one); val y = byUid(two)
        assertEquals(x.keys, y.keys)
        for (k in x.keys) assertEquals(x.getValue(k).toString(), y.getValue(k).toString())
        // Anna's pause stays Anna's; Ben's keeps its own start
        assertEquals(2500L, x.getValue("s-anna").getLong("pauseStartedAt"))
        assertTrue(x.getValue("s-ben").isNull("pauseStartedAt"))
        assertEquals(900L, x.getValue("s-ben").getLong("startedAt"))
    }

    @Test fun theRepairNeverTouchesAnotherWritersSession() {
        // Anna (this phone) and Ben both run a session in room 7, started 2 s apart, Ben's with nothing linked yet
        val rows = listOf(
            SessionTwins.Row(1, 7, 1_000, null, "w-anna", linked = true),
            SessionTwins.Row(2, 7, 3_000, null, "w-ben", linked = false),
        )
        assertTrue(SessionTwins.plan(rows, "w-anna").isEmpty)
        assertTrue(SessionTwins.plan(rows, "w-ben").isEmpty)
    }

    @Test fun theRepairStillCleansThisDevicesOwnTwins() {
        val rows = listOf(
            SessionTwins.Row(1, 7, 1_000, null, "me", linked = false),
            SessionTwins.Row(2, 7, 4_000, null, "me", linked = false),     // the double tap: empty twin
            SessionTwins.Row(3, 7, 60_000, null, "me", linked = true),     // a later one still open: ended, kept
            SessionTwins.Row(4, 7, 2_000, null, "someone", linked = false), // never named
            SessionTwins.Row(5, 8, 1_000, 2_000, "me", linked = false),    // alone in its room: kept
        )
        val plan = SessionTwins.plan(rows, "me")
        assertEquals(setOf(2L), plan.discard)
        assertEquals(setOf(3L), plan.end)
    }

    @Test fun theFirstSessionOfARoomIsNeverTakenForATwin() {
        // (the old loop measured the first session against Long.MIN_VALUE, which overflows)
        val plan = SessionTwins.plan(listOf(SessionTwins.Row(1, 7, 1_700_000_000_000, 1_700_000_100_000, "me", linked = false)), "me")
        assertTrue(plan.isEmpty)
    }
}
