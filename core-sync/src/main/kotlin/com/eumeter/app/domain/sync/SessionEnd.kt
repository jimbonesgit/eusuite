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
     * ended version's end and paused total, or null when [winner] needs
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
            .put("pausedAccumMs", maxOf(winner.optLong("pausedAccumMs"), ended.optLong("pausedAccumMs")))
            .also { fixed ->
                SessionPauses.merged(winner.optString("pauses").ifBlank { null }, ended.optString("pauses").ifBlank { null })
                    ?.let { fixed.put("pauses", it) }
            }
    }

    private fun JSONObject.optLongOrNull(k: String): Long? =
        if (has(k) && !isNull(k)) (opt(k) as? Number)?.toLong() else null
}
