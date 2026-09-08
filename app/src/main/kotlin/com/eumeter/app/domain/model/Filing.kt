package com.eumeter.app.domain.model

import org.json.JSONObject

/**
 * Filing (FILING_CABINET_SPEC.md §3): a standing note's place in a
 * cabinet is the `drawerUid` in its metric config — an ordinary config
 * key, so it travels with the metric row, survives the form editors'
 * unknown-key pass-through, and needs no uid twin (it already is one).
 */
object Filing {
    const val KEY = "drawerUid"
    /** Where a note was filed before it was archived — so "bring back" can re-file it. */
    const val LAST_KEY = "lastDrawerUid"

    fun drawerUidOf(config: String?): String? =
        runCatching { JSONObject(config ?: return null).optString(KEY, "") }
            .getOrDefault("").takeIf { it.isNotBlank() }

    fun lastDrawerUidOf(config: String?): String? =
        runCatching { JSONObject(config ?: return null).optString(LAST_KEY, "") }
            .getOrDefault("").takeIf { it.isNotBlank() }

    /** [config] with the note filed in [drawerUid] (null = unfiled; the previous drawer is remembered). */
    fun file(config: String?, drawerUid: String?): String {
        val o = runCatching { JSONObject(config ?: "{}") }.getOrDefault(JSONObject())
        val prev = o.optString(KEY, "").takeIf { it.isNotBlank() }
        if (drawerUid != null) {
            o.put(KEY, drawerUid)
            o.remove(LAST_KEY)
        } else {
            o.remove(KEY)
            if (prev != null) o.put(LAST_KEY, prev)
        }
        return o.toString()
    }
}
