package com.eumeter.eusync

import android.content.Context
import com.eumeter.eusync.core.FileState
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * eusync's tiny registry: which rooms it carries, on which RECIPE,
 * where each one's local mirror lives, and the per-file sync state. Plain
 * JSON in filesDir; no database, nothing clever.
 */
class EusyncStore(private val context: Context) {

    data class Room(
        /** Stable key: Drive folder id, or the WebDAV room URL. */
        val key: String,
        val name: String,
        /** "gdrive" | "webdav" — which recipe carries this room. */
        val recipe: String,
        /** Recipe-specific endpoint config: gdrive {folderId} ·
         *  webdav {url, user?, secret?}. */
        val endpoint: JSONObject,
        /** SAF uri of the local mirror directory ("" = none: a Drive room
         *  shared IN PLACE — eumeter's own backup already syncs it). */
        val localDirUri: String,
        /** True when this user owns/controls the room's endpoint. */
        val hosting: Boolean,
        val lastSyncAt: Long = 0L,
        val lastSyncNote: String = "",
        /** "room" (a shared room) or "main" (the whole eumeter record —
         *  eusync carries eumeter; rooms are one part of that). */
        val kind: String = "room",
        /** The name YOU go by in this room — pseudonym here, identity there.
         *  "" = the default name. eumeter stamps it on this room's edits. */
        val displayName: String = "",
    ) {
        val mirrored: Boolean get() = localDirUri.isNotBlank()
    }

    private val file = File(context.filesDir, "eusync.json")

    // EVERY write here is read-modify-write on ONE file, and a sync run
    // does several in a row (signature, full-walk stamp, conflicts, the
    // history entry). Without a lock and a fresh read inside it, a later
    // write built on an earlier snapshot silently ERASES what came between
    // — which is how the sync signature kept vanishing and every launch
    // walked the whole mirror again.
    private val lock = Any()

    private fun load(): JSONObject = synchronized(lock) {
        runCatching { JSONObject(file.readText()) }.getOrDefault(JSONObject())
    }

    private fun save(o: JSONObject) = synchronized(lock) {
        file.writeText(o.toString())
    }

    /** Read-modify-write as ONE atomic step. Anything that changes a field
     *  must go through this, never load() then save() separately. */
    private fun edit(block: (JSONObject) -> Unit) = synchronized(lock) {
        val o = runCatching { JSONObject(file.readText()) }.getOrDefault(JSONObject())
        block(o)
        file.writeText(o.toString())
    }

    var accountName: String?
        get() = load().optString("account").takeIf { it.isNotBlank() }
        set(v) = edit { it.put("account", v ?: "") }

    var baseFolderUri: String?
        get() = load().optString("baseFolder").takeIf { it.isNotBlank() }
        set(v) = edit { it.put("baseFolder", v ?: "") }

    // Handoff from eumeter's "Move record to this phone": where the record
    // landed (the folder picker opens right on it) and the cloud folder's
    // name (auto-found in Drive so nobody browses or types anything).
    var pendingFolderHint: String?
        get() = load().optString("pendingFolderHint").takeIf { it.isNotBlank() }
        set(v) = edit { it.put("pendingFolderHint", v ?: "") }

    var pendingDriveName: String?
        get() = load().optString("pendingDriveName").takeIf { it.isNotBlank() }
        set(v) = edit { it.put("pendingDriveName", v ?: "") }

    // Identity lives HERE (Jim: names belong in eusync, not eumeter):
    // the default name people see, and this device's name — handed to
    // eumeter over the seam, per-room overrides on each Room.
    var defaultUserName: String?
        get() = load().optString("defaultUserName").takeIf { it.isNotBlank() }
        set(v) = edit { it.put("defaultUserName", v ?: "") }

    var deviceName: String?
        get() = load().optString("deviceName").takeIf { it.isNotBlank() }
        set(v) = edit { it.put("deviceName", v ?: "") }

    // One-shot move prompt (legacy cloud-hosted eumeter folder): whichever
    // app is opened first offers the transition; "Later" parks it quietly.
    // Key is versioned ("2"): bumping re-arms the prompt for everyone on
    // update, so a reworked flow gets a fresh showing.
    var movePromptDismissed: Boolean
        get() = load().optBoolean("movePromptDismissed2", false)
        set(v) = edit { it.put("movePromptDismissed2", v) }

    fun rooms(): List<Room> = parseRooms(load())

    private fun parseRooms(root: JSONObject): List<Room> {
        val arr = root.optJSONArray("rooms") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            Room(
                key = o.optString("key").takeIf { it.isNotBlank() } ?: return@mapNotNull null,
                name = o.optString("name"),
                recipe = o.optString("recipe", "gdrive"),
                endpoint = o.optJSONObject("endpoint") ?: JSONObject(),
                localDirUri = o.optString("localDirUri"),
                hosting = o.optBoolean("hosting"),
                lastSyncAt = o.optLong("lastSyncAt"),
                lastSyncNote = o.optString("lastSyncNote"),
                kind = o.optString("kind", "room"),
                displayName = o.optString("displayName"),
            )
        }
    }

    private fun roomJson(r: Room): JSONObject = JSONObject()
        .put("key", r.key)
        .put("name", r.name)
        .put("recipe", r.recipe)
        .put("endpoint", r.endpoint)
        .put("localDirUri", r.localDirUri)
        .put("hosting", r.hosting)
        .put("lastSyncAt", r.lastSyncAt)
        .put("lastSyncNote", r.lastSyncNote)
        .put("kind", r.kind)
        .put("displayName", r.displayName)

    // putRoom/removeRoom also read-then-write: a room's lastSyncNote is
    // saved DURING a sync, alongside the signature and history writes, so
    // it needs the same atomicity or it clobbers them.
    fun putRoom(room: Room) = editRooms { current ->
        current.filter { it.key != room.key } + room
    }

    fun removeRoom(key: String) {
        editRooms { current -> current.filter { it.key != key } }
        syncStateFile(key).delete()
    }

    private fun editRooms(transform: (List<Room>) -> List<Room>) = edit { o ->
        val current = parseRooms(o)
        val arr = JSONArray()
        transform(current).forEach { r -> arr.put(roomJson(r)) }
        o.put("rooms", arr)
    }

    // ── Per-room file sync state: relpath → FileState ────────────────────

    private fun syncStateFile(key: String) =
        File(context.filesDir, "sync-state-${key.hashCode()}.json")

    fun loadSyncState(key: String): MutableMap<String, FileState> {
        val out = mutableMapOf<String, FileState>()
        val o = runCatching { JSONObject(syncStateFile(key).readText()) }
            .getOrDefault(JSONObject())
        o.keys().forEach { path ->
            val e = o.optJSONObject(path) ?: return@forEach
            out[path] = FileState(
                ref = e.optString("ref"),
                remoteSig = e.optString("remoteSig"),
                localMd5 = e.optString("localMd5"),
            )
        }
        return out
    }

    // ── Sync history ─────────────────────────────────────────────────────
    // A single "last note" means the next run ERASES the previous one: a
    // failure at 2pm is gone the moment a success lands at 2:05, and the
    // user can never catch up on what actually happened. Keep a rolling
    // log instead — newest first, capped so it cannot grow forever.

    data class SyncEvent(
        val at: Long,
        val room: String,
        val ok: Boolean,
        val note: String,
        /** WHAT moved. The note says "2 pushed"; these say which two —
         *  the only reason to open an entry at all. */
        val pulled: List<String> = emptyList(),
        val pushed: List<String> = emptyList(),
        val deleted: List<String> = emptyList(),
        val conflicts: List<String> = emptyList(),
        /** How long the run took, in ms. */
        val tookMs: Long = 0L,
    )

    fun syncLog(): List<SyncEvent> = parseLog(load())

    private fun parseLog(root: JSONObject): List<SyncEvent> = runCatching {
        val arr = root.optJSONArray("syncLog") ?: return emptyList()
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            fun list(k: String): List<String> = runCatching {
                val a = o.optJSONArray(k) ?: return@runCatching emptyList()
                (0 until a.length()).mapNotNull { a.optString(it).takeIf { s -> s.isNotBlank() } }
            }.getOrDefault(emptyList())
            SyncEvent(
                at = o.optLong("at"),
                room = o.optString("room"),
                ok = o.optBoolean("ok", true),
                note = o.optString("note"),
                pulled = list("pulled"),
                pushed = list("pushed"),
                deleted = list("deleted"),
                conflicts = list("conflicts"),
                tookMs = o.optLong("tookMs"),
            )
        }
    }.getOrDefault(emptyList())

    fun addSyncEvent(
        room: String,
        ok: Boolean,
        note: String,
        pulled: List<String> = emptyList(),
        pushed: List<String> = emptyList(),
        deleted: List<String> = emptyList(),
        conflicts: List<String> = emptyList(),
        tookMs: Long = 0L,
    ) {
        fun obj(e: SyncEvent) = JSONObject()
            .put("at", e.at).put("room", e.room).put("ok", e.ok).put("note", e.note)
            .put("tookMs", e.tookMs)
            .put("pulled", JSONArray().also { a -> e.pulled.forEach { a.put(it) } })
            .put("pushed", JSONArray().also { a -> e.pushed.forEach { a.put(it) } })
            .put("deleted", JSONArray().also { a -> e.deleted.forEach { a.put(it) } })
            .put("conflicts", JSONArray().also { a -> e.conflicts.forEach { a.put(it) } })
        val arr = JSONArray()
        arr.put(
            obj(
                SyncEvent(
                    System.currentTimeMillis(), room, ok, note,
                    // Cap the stored lists: a first sync moves everything,
                    // and the log is a record of what happened, not a
                    // second copy of the folder listing.
                    pulled.take(200), pushed.take(200), deleted.take(200),
                    conflicts.take(200), tookMs,
                ),
            ),
        )
        // Read the existing log from the SAME snapshot being written — a
        // separate read could miss a write made moments ago and overwrite it.
        edit { o ->
            parseLog(o).take(99).forEach { arr.put(obj(it)) }
            o.put("syncLog", arr)
        }
    }

    // Conflict copies the mirror kept, per room: BOTH versions of a file
    // that changed on two devices are saved, and the user has to be able to
    // find them. A count in a status line tells someone something happened
    // to their data and then hides it.
    fun conflictPaths(key: String): List<String> = runCatching {
        val arr = load().optJSONArray("conflicts-${key.hashCode()}") ?: return emptyList()
        (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
    }.getOrDefault(emptyList())

    fun addConflictPaths(key: String, paths: List<String>) {
        if (paths.isEmpty()) return
        edit { o ->
            val existing = runCatching {
                val a = o.optJSONArray("conflicts-${key.hashCode()}")
                    ?: return@runCatching emptyList<String>()
                (0 until a.length()).mapNotNull { a.optString(it).takeIf { s -> s.isNotBlank() } }
            }.getOrDefault(emptyList())
            val merged = (existing + paths).distinct().takeLast(50)
            o.put(
                "conflicts-${key.hashCode()}",
                JSONArray().also { arr -> merged.forEach { arr.put(it) } },
            )
        }
    }

    fun clearConflictPaths(key: String) {
        edit { it.put("conflicts-${key.hashCode()}", JSONArray()) }
    }

    // When each room last did a FULL walk. The cheap check trusts metadata
    // (size + mtime), which can miss a same-size same-mtime rewrite — so a
    // thorough pass runs on a cadence regardless. Bounded staleness, never
    // permanent drift.
    fun lastFullWalkAt(key: String): Long =
        load().optLong("fullwalk-${key.hashCode()}", 0L)

    fun setLastFullWalkAt(key: String, at: Long) {
        edit { it.put("fullwalk-${key.hashCode()}", at) }
    }

    // The local signature from the last successful run of each room — the
    // cheap "has anything changed here?" check that lets an untouched
    // mirror skip its recursive listing entirely.
    fun syncSignature(key: String): String? =
        load().optString("sig-${key.hashCode()}").takeIf { it.isNotBlank() }

    fun setSyncSignature(key: String, sig: String?) {
        edit { it.put("sig-${key.hashCode()}", sig ?: "") }
    }

    fun saveSyncState(key: String, state: Map<String, FileState>) {
        val o = JSONObject()
        state.forEach { (path, v) ->
            o.put(
                path,
                JSONObject()
                    .put("ref", v.ref)
                    .put("remoteSig", v.remoteSig)
                    .put("localMd5", v.localMd5),
            )
        }
        syncStateFile(key).writeText(o.toString())
    }
}
