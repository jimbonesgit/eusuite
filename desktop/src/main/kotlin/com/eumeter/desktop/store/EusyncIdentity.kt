package com.eumeter.desktop.store

import org.json.JSONObject
import java.io.File

/**
 * Names authored in eusync (Jim: identity belongs to the carrier, not
 * eumeter): eusync-desktop writes eusync-identity.json into eumeter's config
 * dir — the default person/device names plus each room's own "you in this
 * room" (pseudonym here, identity there). Read when a store is built; the
 * newer stamp wins against Prefs' own values, so the old editing surface
 * stays usable as a fallback.
 */
object EusyncIdentity {

    private fun file(): File = File(
        (System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() }
            ?: (System.getProperty("user.home") + "/.config")),
        "eumeter/eusync-identity.json",
    )

    fun exists(): Boolean = file().isFile

    private fun load(): JSONObject =
        runCatching { JSONObject(file().readText()) }.getOrDefault(JSONObject())

    fun userName(): Pair<String, Long>? = load().let { o ->
        o.optString("userName").takeIf { it.isNotBlank() }?.let { it to o.optLong("at") }
    }

    fun deviceName(): Pair<String, Long>? = load().let { o ->
        o.optString("deviceName").takeIf { it.isNotBlank() }?.let { it to o.optLong("at") }
    }

    private fun unshareFile(): File = File(
        (System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() }
            ?: (System.getProperty("user.home") + "/.config")),
        "eumeter/eusync-unshare.json",
    )

    /** Rooms eusync asked to STOP SHARING (the desktop seam is file-first).
     *  Names are consumed once acted on, so the request never repeats. */
    fun takeUnshareRequests(): List<String> {
        val f = unshareFile()
        if (!f.isFile) return emptyList()
        val names = runCatching {
            val arr = JSONObject(f.readText()).optJSONArray("unshare") ?: return emptyList()
            (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
        }.getOrDefault(emptyList())
        if (names.isNotEmpty()) runCatching { f.delete() }
        return names
    }

    /** The per-room name — by room uid first, by room name second (an
     *  in-place room reaches eusync only by name). */
    fun roomName(roomUid: String?, roomName: String?): Pair<String, Long>? {
        val rooms = load().optJSONObject("rooms") ?: return null
        val e = roomUid?.takeIf { it.isNotBlank() }?.let { rooms.optJSONObject("uid:$it") }
            ?: roomName?.takeIf { it.isNotBlank() }
                ?.let { rooms.optJSONObject("name:" + it.trim().lowercase()) }
            ?: return null
        val name = e.optString("name").takeIf { it.isNotBlank() } ?: return null
        return name to e.optLong("at")
    }
}
