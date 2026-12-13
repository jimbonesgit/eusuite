package com.eumeter.app.data.local.entity

import com.eumeter.app.domain.sync.SessionEnd
import com.eumeter.app.domain.sync.SessionPauses
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * A session written to the record and read back is the session it was:
 * what the backup writes ([SyncRowCodec.roomSessionFields]) against what
 * restore and ingest read ([SyncRowCodec.roomSession]), field for field,
 * the pauses with their times (DB v42) among them.
 */
class SessionRowRoundTripTest {

    private fun written(rs: RoomSessionEntity): JSONObject =
        // Through text, as the file carries it.
        JSONObject(
            SyncRowCodec.roomSessionFields(rs)
                .put("uid", rs.uid).put("updatedAt", rs.updatedAt).put("writerId", rs.writerId).toString(),
        )

    private fun readBack(rs: RoomSessionEntity): RoomSessionEntity {
        val row = written(rs)
        val params = if (row.isNull("paramsJson")) null else row.getString("paramsJson")
        return SyncRowCodec.roomSession(row, rs.roomId, params, rs.uid).copy(id = rs.id)
    }

    private val paused = RoomSessionEntity(
        id = 12, roomId = 3, startedAt = 1_000, endedAt = 90_000,
        pausedAccumMs = 7_000, pauseStartedAt = null,
        pauses = SessionPauses.closed(SessionPauses.closed(null, 10_000, 12_000), 40_000, 45_000),
        paramsJson = """{"startSurveyResponseId":5}""",
        tzOffsetMin = 540, tzId = "Asia/Tokyo", uid = "s12", updatedAt = 90_001, writerId = "phone",
    )

    @Test fun `a paused and ended session comes back whole`() {
        assertEquals(paused, readBack(paused))
        assertEquals(listOf(10_000L to 12_000L, 40_000L to 45_000L), SessionPauses.parse(readBack(paused).pauses))
    }

    @Test fun `a session never paused writes no pauses and reads none`() {
        val plain = paused.copy(pauses = null, pausedAccumMs = 0)
        assertFalse(written(plain).has("pauses"))
        assertEquals(plain, readBack(plain))
    }

    @Test fun `a running pause and a discard come back whole`() {
        val running = paused.copy(endedAt = null, pauseStartedAt = 50_000)
        assertEquals(running, readBack(running))
        val gone = paused.copy(deletedAt = 95_000, tzOffsetMin = null, tzId = null, paramsJson = null)
        assertEquals(gone, readBack(gone))
    }

    @Test fun `reading the same row twice, and keeping an end twice, changes nothing`() {
        val once = readBack(paused)
        assertEquals(once, readBack(once))
        // Ended here with two pauses; a version paused elsewhere arrives newer with a third.
        val other = paused.copy(
            endedAt = null, pauseStartedAt = null, pausedAccumMs = 9_000, updatedAt = 99_000, writerId = "desk",
            pauses = SessionPauses.closed(paused.pauses, 60_000, 62_000),
        )
        fun keep(incoming: RoomSessionEntity, old: RoomSessionEntity) = incoming.copy(
            endedAt = old.endedAt, pauseStartedAt = null,
            pausedAccumMs = maxOf(incoming.pausedAccumMs, old.pausedAccumMs),
            pauses = SessionPauses.merged(incoming.pauses, old.pauses),
        )
        val first = keep(other, paused)
        assertEquals(3, SessionPauses.parse(first.pauses).size)
        assertEquals(first, keep(first, paused))
        assertEquals(first, keep(first, first))
        // The desktop's half of the same rule gives the same row.
        val desk = SessionEnd.keepEnd(written(other), written(paused))!!
        assertEquals(first.pauses, desk.getString("pauses"))
        assertEquals(first.pausedAccumMs, desk.getLong("pausedAccumMs"))
        assertEquals(first.endedAt, desk.getLong("endedAt"))
    }
}
