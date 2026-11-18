package com.eumeter.app.domain

import com.eumeter.app.data.local.entity.RoomSessionEntity
import com.eumeter.app.family.OwnSessions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OwnSessionsTest {
    private fun s(room: Long, started: Long, writer: String = "me", paused: Boolean = false, ended: Boolean = false) =
        RoomSessionEntity(roomId = room, startedAt = started, writerId = writer,
            pauseStartedAt = if (paused) started + 1 else null, endedAt = if (ended) started + 2 else null)

    @Test fun newestRunningWins() {
        assertEquals(2L, OwnSessions.forHome(listOf(s(1, 100), s(2, 200)), "me")?.roomId)
    }

    @Test fun anotherPersonsSessionNeverCounts() {
        assertEquals(1L, OwnSessions.forHome(listOf(s(1, 100), s(2, 200, writer = "partner")), "me")?.roomId)
        assertNull(OwnSessions.forHome(listOf(s(2, 200, writer = "partner")), "me"))
    }

    @Test fun pausedDoesNotTakeHomeButStillHoldsRules() {
        val paused = s(2, 200, paused = true)
        assertEquals(1L, OwnSessions.forHome(listOf(s(1, 100), paused), "me")?.roomId)
        assertNull(OwnSessions.forHome(listOf(paused), "me"))
        assertEquals(2L, OwnSessions.pick(listOf(paused), "me")?.roomId)
        // a running one beats a newer paused one for the rules too: Home and rules agree
        assertEquals(1L, OwnSessions.pick(listOf(s(1, 100), paused), "me")?.roomId)
    }

    @Test fun endedNeverCounts() {
        assertNull(OwnSessions.pick(listOf(s(1, 100, ended = true)), "me"))
    }
}
