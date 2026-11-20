package com.eumeter.app.domain.sync

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ending on one device ends the session everywhere (docs/SESSIONS_ACROSS_DEVICES.md §1). */
class SessionEndTest {
    private fun row(endedAt: Long?, paused: Long? = null, accum: Long = 0L, deleted: Long? = null) = JSONObject()
        .put("uid", "s").put("startedAt", 0L).put("pausedAccumMs", accum)
        .put("endedAt", endedAt ?: JSONObject.NULL).put("pauseStartedAt", paused ?: JSONObject.NULL)
        .put("deletedAt", deleted ?: JSONObject.NULL)

    @Test fun aLaterPauseNeverUndoesAnEnd() {
        // ended on the desktop at 100; the phone paused at 150 before the end arrived
        val fixed = SessionEnd.keepEnd(winner = row(null, paused = 150L, accum = 10L), ended = row(100L, accum = 20L))!!
        assertEquals(100L, fixed.getLong("endedAt"))
        assertTrue(fixed.isNull("pauseStartedAt"))
        assertEquals(20L, fixed.getLong("pausedAccumMs"))
    }

    @Test fun nothingToDoWhenTheWinnerIsEndedOrNothingEnded() {
        assertNull(SessionEnd.keepEnd(row(120L), row(100L)))
        assertNull(SessionEnd.keepEnd(row(null), row(null)))
    }

    @Test fun aDiscardIsLeftToLww() {
        assertNull(SessionEnd.keepEnd(row(null, deleted = 130L), row(100L)))
        assertFalse(SessionEnd.mustKeepEnd(null, true, 100L))
        assertTrue(SessionEnd.mustKeepEnd(null, false, 100L))
    }
}
