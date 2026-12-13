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
        assertEquals("[[100,250],[500,600],[800,900]]", ab)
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
}
