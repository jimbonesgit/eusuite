package com.eumeter.desktop.store

import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.model.strOrNull
import org.json.JSONObject
import java.io.File

/**
 * Rooms on the desktop — the phone's HomeViewModel room operations, on
 * the desktop store. A room is the SAME thing on both devices: a
 * definition row in the main record (where the door reads its name) plus
 * its own folder, the sole record of the room. Every change here lands in
 * both, exactly as the phone's next backup would make it.
 */
object RoomOps {

    /** The room's record uid, if [dir] holds one. */
    fun roomRecordUidOf(dir: File): String? = runCatching {
        JSONObject(File(dir, "data.json").readText())
            .takeIf { it.optString("kind") == "eumeter-room-data" }
            ?.optJSONArray("rooms")?.optJSONObject(0)?.optString("uid")
            ?.takeIf { it.isNotBlank() }
    }.getOrNull()

    /** The folder holding the room whose record uid is [roomUid], if reachable. */
    fun folderFor(store: DesktopStore, roomUid: String): File? {
        if (roomUid.isBlank()) return null
        fun walk(dir: File, depth: Int): File? {
            if (depth > 4 || !dir.isDirectory) return null
            if (roomRecordUidOf(dir) == roomUid) return dir
            val nested = File(dir, "rooms").takeIf { it.isDirectory } ?: return null
            return (nested.listFiles() ?: emptyArray()).filter { it.isDirectory }
                .firstNotNullOfOrNull { walk(it, depth + 1) }
        }
        val root = File(store.folder, "rooms")
        (root.listFiles() ?: emptyArray()).filter { it.isDirectory }
            .firstNotNullOfOrNull { walk(it, 1) }
            ?.let { return it }
        return Prefs.linkedRoomDirs().map { File(it) }.firstNotNullOfOrNull { walk(it, 1) }
    }

    /** The room's own store (its folder), opened ad hoc — for a save. */
    private fun folderStore(store: DesktopStore, dir: File, uid: String): DesktopStore {
        val rs = DesktopStore(dir, store.writerId, store.deviceName, roomMode = true)
        rs.load()
        rs.roomUid = uid
        return rs
    }

    /**
     * Create a room: one definition row in the MAIN record (the phone
     * ingests it and derives the door) plus the room's own folder seeded
     * with the SAME row, so the folder is self-contained from its first
     * second. Returns the row and its folder.
     */
    fun createRoom(store: DesktopStore, name: String, config: String = "{}"): Pair<JSONObject, File> {
        val row = store.newRow(T.ROOMS) {
            put("name", name)
            put("config", config)
            put("createdAt", System.currentTimeMillis())
            put("isArchived", false)
        }
        val roomsRoot = File(store.folder, "rooms").apply { mkdirs() }
        val base = name.replace(Regex("[\\/:*?\"<>|]"), " ")
            .replace(Regex("\\s+"), " ").trim().ifBlank { "room" }
        var dir = File(roomsRoot, base)
        if (dir.exists() && roomRecordUidOf(dir) != null && roomRecordUidOf(dir) != row.optString("uid")) {
            dir = File(roomsRoot, "$base-${row.optLong("id")}")
        }
        dir.mkdirs()
        val record = File(dir, "data.json")
        if (!record.exists()) {
            record.writeText(
                JSONObject().apply {
                    put("version", 2)
                    put("kind", "eumeter-room-data")
                    put("rooms", org.json.JSONArray().put(JSONObject(row.toString())))
                }.toString(2),
            )
        }
        return row to dir
    }

    /**
     * Save a room's name and config. Both records — the main one (where
     * the door panel reads it) and the room's own folder (the sole record
     * of the room) — and the FOLDER IS NOT RENAMED: its path is what every
     * other device's link points at.
     */
    fun saveRoom(store: DesktopStore, uid: String, name: String, config: String) {
        val clean = name.trim()
        if (store.row(T.ROOMS, uid) != null) {
            store.editRow(T.ROOMS, uid) {
                if (clean.isNotBlank()) put("name", clean)
                put("config", config)
            }
        }
        // Door panels' displayed name follows the room's name (the phone's updateRoom).
        if (clean.isNotBlank()) {
            store.editOwnLayout {
                val panels = PanelOps.panelsOf(this)
                if (panels.none { it.optString("doorRoomUid") == uid }) return@editOwnLayout
                put("panels", org.json.JSONArray().also { arr ->
                    panels.forEach { p ->
                        if (p.optString("doorRoomUid") == uid) {
                            val cfg = runCatching { JSONObject(p.optString("displayConfig", "{}")) }
                                .getOrDefault(JSONObject())
                            cfg.put("panelName", clean)
                            arr.put(JSONObject(p.toString()).put("displayConfig", cfg.toString()))
                        } else arr.put(p)
                    }
                })
            }
        }
        val dir = folderFor(store, uid) ?: return
        val rs = folderStore(store, dir, uid)
        if (rs.row(T.ROOMS, uid) != null) {
            rs.editRow(T.ROOMS, uid) {
                if (clean.isNotBlank()) put("name", clean)
                put("config", config)
            }
        }
    }

    /** This layout's door panels to [uid]. */
    private fun doorPanelIds(store: DesktopStore, uid: String): List<Long> =
        PanelOps.panelsOf(store.ownLayout())
            .filter { it.optString("doorRoomUid") == uid }
            .map { it.optLong("id") }

    /** Archive: the room leaves home (its doors go — the archive ⇔ not-on-home
     *  invariant) but its definition, panels and sessions all survive. */
    fun archiveRoom(store: DesktopStore, uid: String) {
        store.editRow(T.ROOMS, uid) { put("isArchived", true) }
        doorPanelIds(store, uid).forEach { PanelOps.removePanel(store, it) }
    }

    /** Delete: tombstone the definition and remove the doors. Sessions are
     *  DATA and survive in the room folder; the link to a shared room is
     *  severed, so the tombstone stays private and the room lives on for
     *  everyone else. */
    fun deleteRoom(store: DesktopStore, uid: String) {
        doorPanelIds(store, uid).forEach { PanelOps.removePanel(store, it) }
        store.tombstone(T.ROOMS, uid)
        folderFor(store, uid)?.let { dir ->
            if (dir.absolutePath in Prefs.linkedRoomDirs()) Prefs.removeLinkedRoomDir(dir.absolutePath)
        }
    }

    /** Repaint every metric in the room's record to [hex] — the explicit
     *  bulk version of born-with-the-room's-colour. */
    fun repaintContents(roomStore: DesktopStore, hex: String) {
        roomStore.rows(T.METRICS).filter { it.isLive }.forEach { m ->
            roomStore.editRow(T.METRICS, m.optString("uid")) { put("completeColorHex", hex) }
        }
    }

    /** Whether [dir] holds other people's writes — shared, so the personal-record opt-in is never offered. */
    fun looksShared(store: DesktopStore, uid: String): Boolean {
        val dir = folderFor(store, uid) ?: return true
        return runCatching {
            JSONObject(File(dir, "data.json").readText()).optJSONArray("writers")?.let { arr ->
                (0 until arr.length()).any { i ->
                    val w = arr.optJSONObject(i) ?: return@any false
                    val u = w.optString("userUid")
                    u.isNotBlank() && u != store.userUid
                }
            } ?: false
        }.getOrDefault(true)
    }

    fun roomCaptureScope(config: String?, kind: String): String = runCatching {
        val cfg = JSONObject(config ?: "{}")
        cfg.optJSONObject("captureScope")?.optString(kind)
            ?.takeIf { it in setOf("general", "room", "both") }
            ?: if (cfg.optBoolean("roomCaptures", false)) "room" else "general"
    }.getOrDefault("general")

    fun JSONObject.strOrNullCompat(key: String): String? = strOrNull(key)
}
