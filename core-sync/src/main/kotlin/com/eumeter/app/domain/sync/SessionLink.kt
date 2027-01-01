package com.eumeter.app.domain.sync

import org.json.JSONObject

/**
 * WHAT TIES A THING TO ITS SESSION, the two rules both sides share (2027-01-01).
 */
object SessionLink {
    /**
     * AN EDIT OF A SESSION'S NOTE IS AN EDIT TO THAT SESSION (Jim: "edits I made are not shown but showing up as
     * their own"). A note written in a session and opened again from elsewhere (the log, a search, the home), or
     * still open when the session ended, was saved with no session at all. The session a new version belongs to:
     * the person's own [running] one in the room; else the one the version it changes [edited] belongs to, while that
     * still runs or where the room clears between sessions ([clears]; there what stands is that session's and no
     * other's). Where a room carries its notes from one session to the next, an edit after the end is nobody's.
     */
    fun <T : Any> ofEdit(running: T?, edited: T?, editedEnded: Boolean, clears: Boolean): T? =
        running ?: edited?.takeIf { !editedEnded || clears }

    const val RESPONSE_ID = "startSurveyResponseId"
    const val RESPONSE_UID = "startSurveyResponseUid"

    /**
     * THE START SURVEY'S ANSWERS ARE NEVER LET GO OF (Jim: "start survey nowhere to be found"). The link is a local
     * id, rewritten when a session arrives from another device; when the answers had not arrived yet the id was
     * taken out for good, and the next pause or end sent the session on without it, everywhere. The answers' uid is
     * kept beside the id now: [id] is this device's, null when they are not here yet.
     */
    fun withResponse(paramsJson: String?, id: Long?, uid: String?): String? {
        if (uid.isNullOrBlank()) return if (id == null) without(paramsJson, RESPONSE_ID) else paramsJson
        val o = read(paramsJson)
        if (id != null) o.put(RESPONSE_ID, id) else o.remove(RESPONSE_ID)
        return o.put(RESPONSE_UID, uid).toString()
    }

    /** [incoming] params of a session, with [held]'s answers when the incoming version names none. */
    fun keepingResponse(incoming: String?, held: String?): String? {
        if (names(incoming) || !names(held)) return incoming
        val h = read(held)
        val o = read(incoming)
        for (k in listOf(RESPONSE_ID, RESPONSE_UID, "startSurveyId")) if (h.has(k)) o.put(k, h.get(k))
        return o.toString()
    }

    fun responseId(paramsJson: String?): Long? = read(paramsJson).optLong(RESPONSE_ID, -1L).takeIf { it > 0 }
    fun responseUid(paramsJson: String?): String? = read(paramsJson).optString(RESPONSE_UID).ifBlank { null }
    fun names(paramsJson: String?): Boolean = responseId(paramsJson) != null || responseUid(paramsJson) != null

    private fun without(json: String?, key: String): String? {
        if (json == null) return null
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return json
        if (!o.has(key)) return json
        o.remove(key)
        return o.toString()
    }

    private fun read(json: String?): JSONObject = runCatching { JSONObject(json ?: "{}") }.getOrElse { JSONObject() }
}
