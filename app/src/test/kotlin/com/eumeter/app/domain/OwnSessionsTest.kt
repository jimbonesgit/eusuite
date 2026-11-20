package com.eumeter.app.domain

import com.eumeter.app.data.local.entity.RoomSessionEntity
import com.eumeter.app.family.OwnSessions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OwnSessionsTest {
    private fun s(room: Long, started: Long, writer: String = "me", paused: Boolean = false, ended: Boolean = false, uid: String = "s$room") =
        RoomSessionEntity(roomId = room, startedAt = started, writerId = writer, uid = uid,
            pauseStartedAt = if (paused) started + 1 else null, endedAt = if (ended) started + 2 else null)

    // docs/SESSIONS_ACROSS_DEVICES.md: once this phone keeps a followed list,
    // the list decides — never the row's writer (the device that touched it last).
    @Test fun followedListBeatsTheWriter() {
        // started here, then paused/resumed on the desktop: writer moved, still followed
        assertEquals(1L, OwnSessions.forHome(listOf(s(1, 100, writer = "desk")), "me", followed = setOf("s1"))?.roomId)
        // written here last but never followed (this phone paused the desktop's session)
        assertNull(OwnSessions.forHome(listOf(s(2, 200, writer = "me")), "me", followed = emptySet()))
    }

    @Test fun joinedSessionTakesHome() {
        val desk = s(3, 300, writer = "desk")
        assertNull(OwnSessions.forHome(listOf(desk), "me", followed = emptySet()))
        assertEquals(3L, OwnSessions.forHome(listOf(desk), "me", followed = setOf("s3"))?.roomId)
    }

    @Test fun newestRunningWins() {
        assertEquals(2L, OwnSessions.forHome(listOf(s(1, 100), s(2, 200)), "me", followed = null)?.roomId)
    }

    @Test fun anotherPersonsSessionNeverCounts() {
        assertEquals(1L, OwnSessions.forHome(listOf(s(1, 100), s(2, 200, writer = "partner")), "me", followed = null)?.roomId)
        assertNull(OwnSessions.forHome(listOf(s(2, 200, writer = "partner")), "me", followed = null))
    }

    @Test fun pausedDoesNotTakeHomeButStillHoldsRules() {
        val paused = s(2, 200, paused = true)
        assertEquals(1L, OwnSessions.forHome(listOf(s(1, 100), paused), "me", followed = null)?.roomId)
        assertNull(OwnSessions.forHome(listOf(paused), "me", followed = null))
        assertEquals(2L, OwnSessions.pick(listOf(paused), "me", followed = null)?.roomId)
        // a running one beats a newer paused one for the rules too: Home and rules agree
        assertEquals(1L, OwnSessions.pick(listOf(s(1, 100), paused), "me", followed = null)?.roomId)
    }

    @Test fun endedNeverCounts() {
        assertNull(OwnSessions.pick(listOf(s(1, 100, ended = true)), "me", followed = null))
    }
}
