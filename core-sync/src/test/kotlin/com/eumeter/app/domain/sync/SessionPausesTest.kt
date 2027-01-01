package com.eumeter.app.domain.sync

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SessionPausesTest {
    @Test fun `closing pauses writes them down in order, once`() {
        var p: String? = null
        p = SessionPauses.closed(p, 2_000, 3_000)
        p = SessionPauses.closed(p, 500, 900)
        p = SessionPauses.closed(p, 2_000, 3_000)          // the same pause written twice (a retry) is one pause
        assertEquals(listOf(500L to 900L, 2_000L to 3_000L), SessionPauses.parse(p))
        assertEquals("[[500,900],[2000,3000]]", p)
        assertEquals(SessionPauses.parse(p), SessionPauses.parse(SessionPauses.closed(p, 4_000, 4_000)))   // an empty pause is none
    }

    @Test fun `an old session has a total and no times - all of it is unplaced`() {
        assertEquals(emptyList<Pair<Long, Long>>(), SessionPauses.parse(null))
        assertNull(SessionPauses.encode(emptyList()))
        assertEquals(600_000L, SessionPauses.unplaced(600_000L, SessionPauses.parse(null)))
        // paused once before the field and once after: what the times do not cover stays said
        assertEquals(400_000L, SessionPauses.unplaced(600_000L, listOf(0L to 200_000L)))
        assertEquals(0L, SessionPauses.unplaced(200_000L, listOf(0L to 200_000L)))
        assertEquals(0L, SessionPauses.unplaced(100L, listOf(0L to 200_000L)))     // never below nothing
    }

    @Test fun `garbage reads as no pauses`() {
        assertEquals(emptyList<Pair<Long, Long>>(), SessionPauses.parse("not json"))
        assertEquals(listOf(5L to 9L), SessionPauses.parse("[[5,9],[9,5],[\"x\"],7]"))
    }

    @Test fun `merge is the same either way round and when repeated`() {
        val a = "[[100,200],[500,600]]"; val b = "[[100,250],[800,900]]"
        val ab = SessionPauses.merged(a, b)
        assertEquals("[[100,200],[500,600],[800,900]]", ab)      // ended first where it was taken up again
        assertEquals(ab, SessionPauses.merged(b, a))
        assertEquals(ab, SessionPauses.merged(ab, a))
        assertEquals(ab, SessionPauses.merged(ab, ab))
        assertNull(SessionPauses.merged(null, null))
        assertEquals(a, SessionPauses.merged(a, null))
    }

    @Test fun `an end kept over a later pause keeps both versions' pauses`() {
        val ended = JSONObject().put("endedAt", 1_000L).put("pausedAccumMs", 100L).put("pauses", "[[100,200]]")
        val winner = JSONObject().put("pauseStartedAt", 900L).put("pausedAccumMs", 150L).put("pauses", "[[100,200],[400,450]]")
        val fixed = SessionEnd.keepEnd(winner, ended)!!
        assertEquals(1_000L, fixed.getLong("endedAt"))
        assertEquals(150L, fixed.getLong("pausedAccumMs"))
        assertEquals("[[100,200],[400,450]]", fixed.getString("pauses"))
        // rows from before the field: nothing invented
        val plain = SessionEnd.keepEnd(JSONObject().put("pausedAccumMs", 5L), JSONObject().put("endedAt", 9L))!!
        assertEquals(false, plain.has("pauses"))
    }

    @Test fun `a pause the newer version never saw is kept, with its share of the total`() {
        val here = SessionPauses.closed(null, 1_000, 3_000)       // 2 s
        val there = SessionPauses.closed(null, 10_000, 15_000)    // 5 s, written later, never saw ours
        val (total, pauses) = SessionPauses.kept(5_000, there, 2_000, here)!!
        assertEquals(listOf(1_000L to 3_000L, 10_000L to 15_000L), SessionPauses.parse(pauses))
        assertEquals(7_000L, total)
        // Kept once, there is nothing more to keep: from either side, or again.
        assertNull(SessionPauses.kept(total, pauses, 2_000, here))
        assertNull(SessionPauses.kept(total, pauses, 5_000, there))
        assertNull(SessionPauses.kept(total, pauses, total, pauses))
    }

    @Test fun `an older version of the same row asks for nothing`() {
        val v1 = SessionPauses.closed(null, 1_000, 3_000)
        val v2 = SessionPauses.closed(v1, 10_000, 15_000)
        assertNull(SessionPauses.kept(7_000, v2, 2_000, v1))
        assertNull(SessionPauses.kept(7_000, v2, 0, null))
    }

    @Test fun `time paused before pauses had times stays in the total`() {
        // Both versions grew from a session that already had 60 s paused with no times.
        val here = SessionPauses.closed(null, 1_000, 3_000)
        val there = SessionPauses.closed(null, 10_000, 15_000)
        assertEquals(67_000L, SessionPauses.kept(65_000, there, 62_000, here)!!.first)
    }

    @Test fun `an end kept over a pause the ended version never saw counts both pauses`() {
        // ended on the desktop with its own pause of 3 s; the phone's newer row holds another pause of 5 s
        val ended = JSONObject().put("endedAt", 100_000L).put("pausedAccumMs", 3_000L).put("pauses", "[[10000,13000]]")
        val winner = JSONObject().put("pausedAccumMs", 5_000L).put("pauses", "[[20000,25000]]")
        val fixed = SessionEnd.keepEnd(winner, ended)!!
        assertEquals(8_000L, fixed.getLong("pausedAccumMs"))                        // was 5 000: the larger, not both
        assertEquals(listOf(10_000L to 13_000L, 20_000L to 25_000L), SessionPauses.parse(fixed.getString("pauses")))
        // the same pause on both sides is counted once; time neither could place is kept once
        assertEquals(3_000L, SessionPauses.total(3_000L, "[[10000,13000]]", 3_000L, "[[10000,13000]]"))
        assertEquals(9_000L, SessionPauses.total(7_000L, "[[10000,13000]]", 9_000L, "[[10000,13000]]"))
        assertEquals(600L, SessionPauses.total(600L, null, 400L, null))
    }

    @Test fun `our newer session row still hears the older version's pause`() {
        val local = mapOf("roomSessions" to listOf(IngestPlanner.LocalRow(7L, "s-1", 2_000L, "k")))
        val older = JSONObject().put("uid", "s-1").put("updatedAt", 1_000L).put("pausedAccumMs", 3_000L).put("pauses", "[[10000,13000]]")
        val plan = IngestPlanner.plan(mapOf("roomSessions" to listOf(older)), local)
        val sessions = plan.tables.first { it.table == "roomSessions" }
        assertEquals(0, sessions.updates.size)
        assertEquals(listOf(7L), sessions.heard.map { it.localId })
        // and what the caller then does with it: both pauses, once; a second look asks for nothing
        val k = SessionPauses.kept(5_000L, "[[20000,25000]]", 3_000L, "[[10000,13000]]")!!
        assertEquals(8_000L, k.first)
        assertEquals(null, SessionPauses.kept(k.first, k.second, 3_000L, "[[10000,13000]]"))
        // a newer foreign version is an update as before, not heard
        val newer = JSONObject(older.toString()).put("updatedAt", 3_000L)
        val p2 = IngestPlanner.plan(mapOf("roomSessions" to listOf(newer)), local).tables.first { it.table == "roomSessions" }
        assertEquals(1, p2.updates.size); assertEquals(0, p2.heard.size)
    }
}
