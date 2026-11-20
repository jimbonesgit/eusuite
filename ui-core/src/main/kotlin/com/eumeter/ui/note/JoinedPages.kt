package com.eumeter.ui.note

import org.json.JSONObject

/**
 * A NEW PAGE, JOINED TO A NOTE (Jim, 2026-11-20: "start new page that you
 * can merge later, such as automatically binding them").
 * docs/SESSIONS_ACROSS_DEVICES.md §3.
 *
 * When another device may be writing a note, this device can start its own
 * page beside it instead: a separate note whose config names the original
 * (`joinedTo` = the original's uid). The binding is a RECORD FACT — it
 * syncs with the note, and the page is filed in the original's cabinet, so
 * it lives in the same record (a room's page stays in the room). The two
 * are shown together: the original lists its joined pages, the page names
 * what it is joined to. "Merge in", in the original's editor, adds the
 * page's words at the end of the original as an ordinary edit (saved by
 * the editor's own chain), then the page is archived with `mergedInto` —
 * every word stays in history.
 */
object JoinedPages {
    const val JOINED_TO = "joinedTo"
    const val MERGED_INTO = "mergedInto"

    private fun obj(config: String?): JSONObject =
        runCatching { JSONObject(config?.takeIf { it.isNotBlank() } ?: "{}") }.getOrDefault(JSONObject())

    /** The original this page is joined to, or null. */
    fun joinedTo(config: String?): String? =
        obj(config).optString(JOINED_TO, "").takeIf { it.isNotBlank() }

    /** [config] with the binding to [originalUid]. */
    fun join(config: String?, originalUid: String): String =
        obj(config).put(JOINED_TO, originalUid).toString()

    /** [config] once merged: the binding becomes a record of where it went. */
    fun markMerged(config: String?): String {
        val o = obj(config)
        val to = o.optString(JOINED_TO, "")
        o.remove(JOINED_TO)
        if (to.isNotBlank()) o.put(MERGED_INTO, to)
        return o.toString()
    }

    /** A live, unmerged page joined to [originalUid]? */
    fun isPageOf(config: String?, originalUid: String): Boolean =
        originalUid.isNotBlank() && joinedTo(config) == originalUid

    /**
     * The original's text with the page's words added at the end, one blank
     * line between. Nothing to add (blank page, or its words already at the
     * end — a second Merge in) leaves the text as it is.
     */
    fun mergeIn(originalText: String, pageText: String): String {
        val add = pageText.trim('\n', ' ', '\t', '\r')
        if (add.isBlank()) return originalText
        val body = originalText.trimEnd('\n', ' ', '\t', '\r')
        if (body.endsWith(add)) return originalText
        return if (body.isEmpty()) add else "$body\n\n$add"
    }
}
