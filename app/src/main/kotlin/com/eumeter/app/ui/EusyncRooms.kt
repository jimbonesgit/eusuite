package com.eumeter.app.ui

import android.content.Context
import org.json.JSONArray

/**
 * What eusync carries, as eumeter last heard it.
 *
 * eusync reports every carry to [com.eumeter.app.EusyncStatusReceiver]; since
 * 2026-09-13 that report also lists the rooms it carries, so eumeter can
 * finally say on a room's own settings whether the room is shared, through
 * what, and when it last moved — instead of only its own local "shared"
 * mark, which said nothing about the other side.
 */
object EusyncRooms {
    data class Carry(
        val name: String,
        val kind: String,
        val recipe: String,
        val hosting: Boolean,
        val lastSyncAt: Long,
        val lastSyncNote: String,
    )

    fun all(context: Context): List<Carry> = runCatching {
        val raw = context.getSharedPreferences("eusync_status", Context.MODE_PRIVATE)
            .getString("rooms", "") ?: ""
        if (raw.isBlank()) return emptyList()
        val arr = JSONArray(raw)
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            Carry(
                name = o.optString("name"),
                kind = o.optString("kind", "room"),
                recipe = o.optString("recipe"),
                hosting = o.optBoolean("hosting"),
                lastSyncAt = o.optLong("lastSyncAt"),
                lastSyncNote = o.optString("lastSyncNote"),
            )
        }
    }.getOrDefault(emptyList())

    /** The carry for a room, by name. eusync names nested rooms by path
     *  ("A/B"); a bare room name matches on its last segment. */
    fun carryOf(context: Context, roomName: String): Carry? =
        all(context).filter { it.kind != "main" }.let { list ->
            list.firstOrNull { it.name.equals(roomName, ignoreCase = true) }
                ?: list.firstOrNull {
                    it.name.substringAfterLast('/').equals(roomName.substringAfterLast('/'), ignoreCase = true)
                }
        }

    /**
     * When this device last carried the room's surface: the room's own
     * carry, else the record's (a personal room travels inside it). 0 when
     * eusync never carried anything — local-only, nothing to say.
     */
    fun lastSyncAtFor(context: Context, roomName: String?): Long {
        val all = all(context)
        val own = roomName?.let { carryOf(context, it) }?.lastSyncAt ?: 0L
        return if (own > 0L) own else all.firstOrNull { it.kind == "main" }?.lastSyncAt ?: 0L
    }

    fun describe(c: Carry): String {
        val where = if (c.recipe == "webdav") "your own server" else "Google Drive"
        val role = if (c.hosting) "you host it" else "you joined it"
        val ago = if (c.lastSyncAt > 0L) {
            val mins = (System.currentTimeMillis() - c.lastSyncAt) / 60_000L
            when {
                mins < 1 -> "carried just now"
                mins < 60 -> "carried $mins min ago"
                mins < 48 * 60 -> "carried ${mins / 60} h ago"
                else -> "carried ${mins / (60 * 24)} days ago"
            }
        } else "not carried yet"
        // the clock hidden (EuClock): under two days, how long ago is the hour
        val coarse = c.lastSyncAt <= 0L || System.currentTimeMillis() - c.lastSyncAt >= 48 * 3_600_000L
        return "Shared through eusync on $where — $role" + com.eumeter.look.EuClock.ago(" · $ago", coarse = coarse)
    }
}
