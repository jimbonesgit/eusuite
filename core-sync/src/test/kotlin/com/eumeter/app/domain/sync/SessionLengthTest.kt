package com.eumeter.app.domain.sync

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** T78: a session that ran for hours never reads as 0 minutes. Every case is a way one did. Times are made up. */
class SessionLengthTest {
    private val min = 60_000L
    private val h = 60 * min
    private val t0 = 1_800_000_000_000L

    @Test fun `paused, then worked in without pressing Resume`() {
        // paused 5 minutes in, things recorded from minute 20 on, ended after two hours with the pause still open
        val (accum, pauses) = SessionPauses.close(0L, null, t0 + 5 * min, t0 + 2 * h)
        val said = SessionLength.of(t0, t0 + 2 * h, accum, null, pauses, listOf(t0 + 2 * min, t0 + 20 * min, t0 + 90 * min))
        assertEquals(1 * h + 45 * min, said.ranMs)
        assertEquals("1h 45m · paused 15m", SessionLength.line(said))
    }

    @Test fun `the editor's last save just after Pause does not end the pause`() {
        val (accum, pauses) = SessionPauses.close(0L, null, t0 + 30 * min, t0 + 60 * min)
        val said = SessionLength.of(t0, t0 + 2 * h, accum, null, pauses, listOf(t0 + 30 * min + 2_000))
        assertEquals(90 * min, said.ranMs)
    }

    @Test fun `paused on the phone, taken up again on the computer, ended on the phone`() {
        val pausedAt = t0 + 10 * min
        val computer = SessionPauses.close(0L, null, pausedAt, pausedAt + 5 * min)
        val phone = SessionPauses.close(0L, null, pausedAt, t0 + 3 * h)           // it never heard of the resume
        val (total, pauses) = SessionPauses.kept(phone.first, phone.second, computer.first, computer.second)!!
        assertEquals(5 * min, total)
        assertEquals(2 * h + 55 * min, SessionLength.of(t0, t0 + 3 * h, total, null, pauses).ranMs)
        assertNull(SessionPauses.kept(total, pauses, phone.first, phone.second))
        assertNull(SessionPauses.kept(computer.first, computer.second, phone.first, phone.second))
    }

    @Test fun `ended on the computer, paused for hours afterwards on a phone that had not heard`() {
        val ended = JSONObject().put("endedAt", t0 + h).put("pausedAccumMs", 0L)
        val late = SessionPauses.close(0L, null, t0 + h + min, t0 + 4 * h)
        val winner = JSONObject().put("startedAt", t0).put("pausedAccumMs", late.first).put("pauses", late.second)
        val fixed = SessionEnd.keepEnd(winner, ended)!!
        assertEquals(0L, fixed.getLong("pausedAccumMs"))
        assertTrue(fixed.isNull("pauses"))
        assertEquals(h, SessionLength.of(t0, t0 + h, late.first, null, late.second).ranMs)   // and a row already stored so
    }

    @Test fun `a pause already ended elsewhere is not counted a second time`() {
        val (accum, pauses) = SessionPauses.close(0L, null, t0 + min, t0 + 11 * min)
        assertEquals(accum to pauses, SessionPauses.close(accum, pauses, t0 + min, t0 + 50 * min))
        assertNull(SessionPauses.stillPaused(t0 + min, pauses))
        assertEquals(t0 + 12 * min, SessionPauses.stillPaused(t0 + 12 * min, pauses))
    }

    @Test fun `a total with no times is never shown as the length`() {
        val said = SessionLength.of(t0, t0 + 2 * h, 2 * h + 5 * min, null, null, listOf(t0 + 20 * min, t0 + 100 * min))
        assertEquals("2h 00m from start to end, 2h 00m of it marked paused", SessionLength.line(said))
        assertEquals("1h 50m · paused 10m", SessionLength.line(SessionLength.of(t0, t0 + 2 * h, 10 * min, null, null)))
    }

    @Test fun `short ones and impossible ones say so`() {
        assertEquals("40s", SessionLength.line(SessionLength.of(t0, t0 + 40_000, 0, null, null)))
        assertEquals("length not known: it ends before it starts", SessionLength.line(SessionLength.of(t0, t0 - 5, 0, null, null)))
    }
}
