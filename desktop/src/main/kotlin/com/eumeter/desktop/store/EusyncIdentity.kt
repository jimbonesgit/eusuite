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

    private fun purgeFile(): File = File(
        (System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() }
            ?: (System.getProperty("user.home") + "/.config")),
        "eumeter/eusync-purge.json",
    )

    /**
     * Writers eusync asked to PURGE — remove every row they ever wrote.
     *
     * EUMETER OWNS THE DATA, so eumeter does the removing; eusync's job was
     * the roster and the confirmation. Same split as the phone, where eusync
     * hands the writer id to eumeter rather than editing the record itself.
     *
     * File-first like the unshare seam: the desktop pair has no broadcasts,
     * and a request file survives eumeter being closed when the decision was
     * made. Consumed once acted on, so a purge never repeats.
     */
    fun takePurgeRequests(): List<String> {
        val f = purgeFile()
        if (!f.isFile) return emptyList()
        val ids = runCatching {
            val arr = JSONObject(f.readText()).optJSONArray("purge") ?: return emptyList()
            (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
        }.getOrDefault(emptyList())
        if (ids.isNotEmpty()) runCatching { f.delete() }
        return ids
    }

    /**
     * WHERE eusync is already carrying the record on this computer, if it
     * is. Read straight from eusync's own rooms.json (the "main" row).
     *
     * eumeter used to show its first-run folder picker even when eusync had
     * already set everything up moments earlier — the user had done the
     * work and was asked to do it again, by hand, in a file dialog. If
     * eusync knows the answer, eumeter should use it rather than ask.
     *
     * Returns null unless the folder actually exists: a stale config entry
     * must not silently point eumeter at nothing.
     */
    fun recordDirFromEusync(): String? {
        val f = File(
            (System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() }
                ?: (System.getProperty("user.home") + "/.config")),
            "eusync/rooms.json",
        )
        if (!f.isFile) return null
        return runCatching {
            val arr = org.json.JSONArray(f.readText())
            (0 until arr.length())
                .mapNotNull { arr.optJSONObject(it) }
                .firstOrNull { it.optString("kind") == "main" }
                ?.optString("localDir")
                ?.takeIf { it.isNotBlank() && File(it).isDirectory }
        }.getOrNull()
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
