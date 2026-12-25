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

    /** The live rooms as eu-common's RoomNames asks for them: the main record's rows, and rooms that are here only as folders. */
    fun named(store: DesktopStore): List<com.eumeter.common.RoomNames.Room> {
        val rows = store.rows(T.ROOMS); val known = rows.mapNotNull { it.strOrNull("uid") }.toSet()
        val out = ArrayList<com.eumeter.common.RoomNames.Room>()
        for (r in rows) if (r.isLive) r.strOrNull("uid")?.let { out += com.eumeter.common.RoomNames.Room(it, r.optString("name"), r.strOrNull("parentRoomUid")) }
        fun walk(dir: File, parent: String?, depth: Int) {
            for (d in dir.listFiles().orEmpty().filter { it.isDirectory }) {
                val uid = roomRecordUidOf(d)
                if (uid != null && uid !in known && out.none { it.uid == uid }) out += com.eumeter.common.RoomNames.Room(uid, runCatching { JSONObject(File(d, "data.json").readText()).getJSONArray("rooms").getJSONObject(0).optString("name") }.getOrDefault("").ifBlank { d.name }, parent)
                File(d, "rooms").takeIf { it.isDirectory && depth < 8 }?.let { walk(it, uid ?: parent, depth + 1) }
            }
        }
        walk(File(store.folder, "rooms"), null, 1)
        return out
    }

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
    fun createRoom(
        store: DesktopStore,
        name: String,
        /** Sessions OFF unless the caller says otherwise: absent means on (legacy rooms). */
        config: String = "{\"requireSession\":false}",
        /** CONTAINMENT (the phone's parentRoomUid): the room this one lives
         *  INSIDE — its uid and its folder. The child's folder nests in the
         *  parent's (`rooms/A/rooms/B`), so whoever can reach A reaches B. */
        parent: Pair<String, File>? = null,
    ): Pair<JSONObject, File> {
        val row = store.newRow(T.ROOMS) {
            put("name", name)
            put("config", config)
            put("createdAt", System.currentTimeMillis())
            put("isArchived", false)
            parent?.let { put("parentRoomUid", it.first) }
        }
        val roomsRoot = File(parent?.second ?: store.folder, "rooms").apply { mkdirs() }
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
        } else {
            // THE FOLDER IS THE ROOM'S SOLE RECORD, so it must hold the
            // room's own row — and the room banner reads its settings
            // from THIS store (RoomModeHeader). A folder without the row
            // showed "Start session" with the switch off, because absent
            // means sessions on (2026-09-15). Put the row there, same uid.
            val main = store.row(T.ROOMS, uid)
            rs.newRow(T.ROOMS) {
                put("uid", uid)
                put("name", clean.ifBlank { main?.optString("name") ?: "room" })
                put("config", config)
                put("createdAt", main?.optLong("createdAt")?.takeIf { it > 0 } ?: System.currentTimeMillis())
                put("isArchived", main?.optBoolean("isArchived") ?: false)
                main?.optString("parentRoomUid")?.takeIf { it.isNotBlank() }?.let { put("parentRoomUid", it) }
            }
        }
    }

    /** A layout's door panels to [uid] — the device row on the main store,
     *  the room's own arrangement on a room store (a nested room's door). */
    private fun doorPanelIds(layoutStore: DesktopStore, uid: String): List<Long> =
        PanelOps.panelsOf(layoutStore.ownLayoutOrRoom())
            .filter { it.optString("doorRoomUid") == uid }
            .map { it.optLong("id") }

    /** Archive: the room leaves home (its doors go — the archive ⇔ not-on-home
     *  invariant) but its definition, panels and sessions all survive.
     *  [doorStore] is where its door hangs: the main store, or the parent
     *  room's store for a nested room. */
    fun archiveRoom(store: DesktopStore, uid: String, doorStore: DesktopStore = store) {
        store.editRow(T.ROOMS, uid) { put("isArchived", true) }
        doorPanelIds(doorStore, uid).forEach { PanelOps.removePanel(doorStore, it) }
    }

    /** Delete: tombstone the definition and remove the doors, and nothing
     *  else. EVERYTHING the room holds stays in the room's folder, tied to
     *  it and out of the main record (Jim, 2026-12-14: a deleted room's
     *  content is "tied to dead room and restorable"); [restoreRoom] brings
     *  it back. The link to a shared room is severed, so the tombstone
     *  stays private and the room lives on for everyone else; that it was
     *  shared is written into the tombstone's config (the phone's
     *  LeaveRoomUseCase, RoomSyncSupport.LEFT_SHARED). */
    fun deleteRoom(store: DesktopStore, uid: String, doorStore: DesktopStore = store) {
        doorPanelIds(doorStore, uid).forEach { PanelOps.removePanel(doorStore, it) }
        val dir = folderFor(store, uid)
        // Shared for certain only (a link, the Share live mark, or another person's writer row in its record):
        // the warning test (roomLooksShared) errs to "shared" when it cannot tell, which here would mark a
        // private room as one that was left.
        val wasShared = dir != null && (
            Prefs.linkedRoomDirs().any { File(it).absolutePath == dir.absolutePath } ||
                runCatching { JSONObject(store.row(T.ROOMS, uid)?.optString("config").orEmpty().ifBlank { "{}" }).optBoolean("sharedLive") }.getOrDefault(false) ||
                runCatching {
                    val writers = JSONObject(File(dir, "data.json").readText()).optJSONArray("writers")
                    writers != null && (0 until writers.length()).any { i ->
                        val uu = writers.optJSONObject(i)?.optString("userUid").orEmpty()
                        uu.isNotBlank() && uu != store.userUid
                    }
                }.getOrDefault(false)
            )
        store.editRow(T.ROOMS, uid) {
            put("deletedAt", System.currentTimeMillis())
            if (wasShared) put("config", configWith(optString("config")) { put(LEFT_SHARED, true) })
        }
        dir?.let {
            if (it.absolutePath in Prefs.linkedRoomDirs()) Prefs.removeLinkedRoomDir(it.absolutePath)
        }
    }

    const val LEFT_SHARED = "leftShared"

    private fun configWith(config: String?, change: JSONObject.() -> Unit): String =
        runCatching { JSONObject(config.orEmpty().ifBlank { "{}" }) }.getOrDefault(JSONObject()).apply(change).toString()

    /**
     * Restore a deleted room: the tombstone lifted under a newer stamp (it
     * wins the merge on the person's other devices), its door back where
     * doors go ([doorStore]: the main store, or the store of the room it
     * sits in), its inside as it was, for the folder was never touched. A
     * room that was shared comes back unshared: joining again is its own act.
     */
    fun restoreRoom(store: DesktopStore, uid: String, doorStore: DesktopStore = store): Boolean {
        val row = store.row(T.ROOMS, uid) ?: return false
        if (row.isLive) return false
        // its name went to another room meanwhile: it comes back beside it, under a name of its own (RoomNames)
        val name = com.eumeter.common.RoomNames.free(row.optString("name"), uid, row.strOrNull("parentRoomUid"), named(store))
        store.editRow(T.ROOMS, uid) {
            if (name != optString("name")) put("name", name)
            put("deletedAt", JSONObject.NULL)
            put("config", configWith(optString("config")) { remove(LEFT_SHARED); remove("sharedLive") })
        }
        if (!row.optBoolean("isArchived") && doorPanelIds(doorStore, uid).isEmpty()) {
            PanelOps.addDoorForRoom(doorStore, uid, name.ifBlank { "Room" }, null)
        }
        return true
    }

    /** The deleted rooms, newest deletion first, each with what its folder still holds (Rooms › Deleted rooms). */
    fun deletedRooms(store: DesktopStore): List<com.eumeter.ui.room.DeletedRoom> {
        val rows = store.rows(T.ROOMS)
        return rows.filter { !it.isLive }.sortedByDescending { it.optLong("deletedAt") }.mapNotNull { row ->
            val uid = row.strOrNull("uid") ?: return@mapNotNull null
            val record = folderFor(store, uid)?.let { dir -> runCatching { JSONObject(File(dir, "data.json").readText()) }.getOrNull() }
            fun live(table: String): List<JSONObject> = record?.optJSONArray(table)?.let { arr ->
                (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.filter { it.isLive }
            }.orEmpty()
            val layout = live("roomLayouts").firstOrNull { it.optString("writerId") == store.writerId && it.optString("roomUid") == uid }
            com.eumeter.ui.room.DeletedRoom(
                uid = uid,
                name = row.optString("name"),
                tiles = layout?.let { l -> PanelOps.panelsOf(l).count { it.isNull("parentPanelId") && it.optString("drawerUid").isBlank() } } ?: 0,
                entries = live(T.ENTRIES).size,
                notes = live(T.METRICS).count { it.optString("inputType") in setOf("NOTE", "TODO") } +
                    live(T.NOTES).count { it.optString("type") == "FREE_NOTE" },
                sessions = live(T.SESSIONS).size,
                wasShared = runCatching { JSONObject(row.optString("config").ifBlank { "{}" }).optBoolean(LEFT_SHARED) }.getOrDefault(false),
                insideName = row.strOrNull("parentRoomUid")?.let { p -> rows.firstOrNull { it.strOrNull("uid") == p }?.optString("name") },
                figuresKnown = record != null,
            )
        }
    }

    /** Repaint every metric in the room's record to [hex] — the explicit
     *  bulk version of born-with-the-room's-colour. */
    fun repaintContents(roomStore: DesktopStore, hex: String) {
        roomStore.rows(T.METRICS).filter { it.isLive }.forEach { m ->
            roomStore.editRow(T.METRICS, m.optString("uid")) { put("completeColorHex", hex) }
        }
    }

    /** Whether the room is shared — the add-to-room flow's own test (a linked
     *  dir, or another person's writer row), erring to TRUE when unreadable. */
    fun looksShared(store: DesktopStore, uid: String): Boolean {
        val dir = folderFor(store, uid) ?: return true
        return com.eumeter.desktop.ui.roomLooksShared(dir, store.userUid)
    }

    fun roomCaptureScope(config: String?, kind: String): String = runCatching {
        val cfg = JSONObject(config ?: "{}")
        cfg.optJSONObject("captureScope")?.optString(kind)
            ?.takeIf { it in setOf("general", "room", "both") }
            ?: if (cfg.optBoolean("roomCaptures", false)) "room" else "general"
    }.getOrDefault("general")
}
