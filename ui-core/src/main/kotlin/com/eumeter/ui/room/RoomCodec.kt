package com.eumeter.ui.room

import org.json.JSONException
import org.json.JSONObject

/**
 * Portable room definition — the exact analogue of [SurveyCodec]: a compact
 * JSON string/file users share for a room's setup (name, banner colour,
 * start prompts). Sessions and panels are data, and TAGS are the owner's
 * personal organization — none of them ever travel with the definition.
 */
object RoomCodec {

    const val FORMAT = "eumeter.room"
    const val VERSION = 1

    data class PortableRoom(
        val name: String,
        val config: String,
        /** Embedded start-survey definition (SurveyCodec JSON) — a shared room
         *  file is fully self-contained; local survey ids never travel. */
        val startSurveyJson: String? = null,
    )

    fun encode(name: String, config: String, startSurveyJson: String? = null): String {
        val cfg = runCatching { JSONObject(config) }.getOrDefault(JSONObject())
        return JSONObject().apply {
            put("fmt", FORMAT)
            put("v", VERSION)
            put("name", name)
            cfg.optString("bannerColorHex").takeIf { it.isNotBlank() }?.let { put("color", it) }
            cfg.optJSONArray("prompts")?.let { put("prompts", it) }
            // Whether the room gates recording on a session is part of what
            // the room IS — a shared definition without it arrived as
            // "sessions required" whatever the host had chosen.
            if (cfg.has("requireSession")) put("requireSession", cfg.optBoolean("requireSession", true))
            startSurveyJson?.let { put("startSurvey", JSONObject(it)) }
        }.toString()
    }

    /** Returns the decoded definition, or null if [text] is not a valid room code. */
    fun decode(text: String): PortableRoom? {
        val root = try { JSONObject(text.trim()) } catch (_: JSONException) { return null }
        if (root.optString("fmt") != FORMAT) return null
        val name = root.optString("name").trim()
        if (name.isEmpty()) return null
        val cfg = JSONObject()
        root.optString("color").takeIf { it.isNotBlank() }?.let { cfg.put("bannerColorHex", it) }
        root.optJSONArray("prompts")?.let { cfg.put("prompts", it) }
        if (root.has("requireSession")) cfg.put("requireSession", root.optBoolean("requireSession", true))
        return PortableRoom(
            name            = name,
            config          = cfg.toString(),
            startSurveyJson = root.optJSONObject("startSurvey")?.toString(),
        )
    }
}
