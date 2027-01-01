package com.eumeter.app.domain.sync

import org.json.JSONObject

/**
 * AN END IS STICKY (docs/SESSIONS_ACROSS_DEVICES.md §1).
 *
 * A session row is last-write-wins like every row. With one session
 * running on two devices, that alone loses an end: "Save & end" on the
 * desktop at 10:00, a pause tapped on the phone at 10:01 before the end
 * arrived — the phone's row is newer, wins everywhere, and the session
 * runs again. Nothing in the app can un-end a session, so a row that was
 * ever ended stays ended: whichever device holds both versions keeps the
 * end and restamps the row so the decision travels (the other devices
 * then see a newer, ended row and take it). A discard (tombstone) is a
 * different act and is left to LWW.
 */
object SessionEnd {

    /** True when the LWW [winner] must be corrected: a [loser] version
     *  was ended and the winner is not (and is not a discard). */
    fun mustKeepEnd(winnerEndedAt: Long?, winnerDeleted: Boolean, loserEndedAt: Long?): Boolean =
        loserEndedAt != null && winnerEndedAt == null && !winnerDeleted

    /**
     * The corrected row for JSON records (desktop): [winner] with the
     * ended version's end and the two versions' paused total (SessionPauses.total), or null when [winner] needs
     * nothing. The caller restamps (updatedAt / writerId) as its own write.
     */
    fun keepEnd(winner: JSONObject, ended: JSONObject): JSONObject? {
        val winnerEnded = winner.optLongOrNull("endedAt")
        val deleted = winner.optLongOrNull("deletedAt") != null
        val loserEnded = ended.optLongOrNull("endedAt")
        if (!mustKeepEnd(winnerEnded, deleted, loserEnded)) return null
        return JSONObject(winner.toString())
            .put("endedAt", loserEnded)
            .put("pauseStartedAt", JSONObject.NULL)
            .also { fixed ->
                val mine = winner.optString("pauses").ifBlank { null }
                val theirs = ended.optString("pauses").ifBlank { null }
                // a pause made after the end, by a device that had not heard of it, is no part of the session
                val (total, pauses) = SessionPauses.until(
                    loserEnded!!,
                    SessionPauses.total(winner.optLong("pausedAccumMs"), mine, ended.optLong("pausedAccumMs"), theirs),
                    SessionPauses.merged(mine, theirs),
                )
                fixed.put("pausedAccumMs", total)
                if (pauses != null) fixed.put("pauses", pauses) else if (fixed.has("pauses")) fixed.put("pauses", JSONObject.NULL)
            }
    }

    private fun JSONObject.optLongOrNull(k: String): Long? =
        if (has(k) && !isNull(k)) (opt(k) as? Number)?.toLong() else null
}
