package com.eumeter.app.domain

import org.json.JSONObject

/**
 * Per-kind capture scoping for rooms. Each capture kind ("pulses", "notes",
 * "hues", "audio") independently chooses where captures taken inside the room
 * live:
 *  - "general" — the normal streams, as everywhere (default).
 *  - "room"    — kept ONLY in the room (its sessions and its folder).
 *  - "both"    — kept in the room AND visible in the general streams; a
 *                quick note can belong to the sitting it was written in and
 *                still surface when browsing all loose notes later.
 * Legacy rooms that had the single "roomCaptures" switch on read as "room"
 * for every kind.
 */
fun roomCaptureScope(config: String?, kind: String): String = runCatching {
    val cfg = JSONObject(config ?: "{}")
    cfg.optJSONObject("captureScope")?.optString(kind)
        ?.takeIf { it in setOf("general", "room", "both") }
        ?: if (cfg.optBoolean("roomCaptures", false)) "room" else "general"
}.getOrDefault("general")
