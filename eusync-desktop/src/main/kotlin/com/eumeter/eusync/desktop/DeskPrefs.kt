package com.eumeter.eusync.desktop

import com.eumeter.eusync.core.FileState
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Properties

/**
 * eusync-desktop's tiny registry: ~/.config/eusync/ — which rooms it
 * carries, where their mirrors live, Drive credentials, per-room sync
 * state. Plain files, no database, readable by hand.
 */
object DeskPrefs {

    private val dir = File(
        System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() }
            ?: (System.getProperty("user.home") + "/.config"),
        "eusync",
    ).apply { mkdirs() }

    private val propsFile = File(dir, "desktop.properties")

    // One file, several read-modify-writes per sync run (signature,
    // full-walk stamp, …). Without a lock, a later write built on an
    // earlier snapshot erases what came between — the phone had exactly
    // that bug and it made every launch re-walk the whole mirror.
    private val lock = Any()

    private fun load(): Properties = Properties().apply {
        runCatching { propsFile.inputStream().use { load(it) } }
    }

    private fun store(p: Properties) {
        propsFile.outputStream().use { p.store(it, "eusync desktop") }
    }

    private fun get(key: String): String? = synchronized(lock) {
        load().getProperty(key)?.takeIf { it.isNotBlank() }
    }

    private fun set(key: String, value: String?) = synchronized(lock) {
        val p = load()
        if (value.isNullOrBlank()) p.remove(key) else p.setProperty(key, value)
        store(p)
    }

    /** Best guess at the local eumeter record folder: what desktop eumeter
     *  itself has linked (its own config) — the smart default for record
     *  sync, so a non-techy user confirms instead of hunting. */
    fun eumeterFolderGuess(): String? = runCatching {
        val p = Properties()
        eumeterConfigFile().inputStream().use { p.load(it) }
        p.getProperty("folderPath")?.takeIf { it.isNotBlank() && File(it).isDirectory }
    }.getOrNull()

    private fun eumeterConfigFile() = File(
        (System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() }
            ?: (System.getProperty("user.home") + "/.config")),
        "eumeter/desktop.properties",
    )

    /**
     * THE ANCHOR (Jim): eusync points at eumeter's home — found if eumeter
     * is set up here, CREATED (~/eumeter) if this machine is new, and written
     * into eumeter's own config so the eumeter app opens straight into it.
     * Rooms are a product of where eumeter lives: mirrors go to
     * <home>/rooms/<name>, where both apps already look.
     */
    fun ensureEumeterHome(): String {
        eumeterFolderGuess()?.let { return it }
        val home = File(System.getProperty("user.home"), "eumeter")
        home.mkdirs()
        runCatching {
            val cfg = eumeterConfigFile()
            cfg.parentFile.mkdirs()
            val p = Properties()
            runCatching { cfg.inputStream().use { p.load(it) } }
            if (p.getProperty("folderPath").isNullOrBlank()) {
                p.setProperty("folderPath", home.absolutePath)
                cfg.outputStream().use { p.store(it, "eumeter desktop") }
            }
        }
        return home.absolutePath
    }

    /** Where room mirrors live: inside eumeter's home — rooms appear in the
     *  eumeter app automatically, no linking step. */
    fun roomsDir(): File {
        val home = eumeterFolderGuess() ?: ensureEumeterHome()
        return File(home, "rooms").apply { mkdirs() }
    }

    var syncIntervalMin: Int
        get() = get("syncIntervalMin")?.toIntOrNull() ?: 10
        set(v) = set("syncIntervalMin", v.toString())

    // ── Google Drive (loopback OAuth — desktop-type client) ──────────────

    /** Client credentials baked into the build (resources/drive-client.
     *  properties — Google documents that installed-app "secrets" are not
     *  confidential). With these present, naive users NEVER see id/secret
     *  fields: Connect just opens the browser. Stored values override. */
    private val embeddedDriveClient: Pair<String, String>? by lazy {
        runCatching {
            val p = Properties()
            DeskPrefs::class.java.getResourceAsStream("/drive-client.properties")
                ?.use { p.load(it) } ?: return@runCatching null
            val id = p.getProperty("clientId")?.trim()
            val secret = p.getProperty("clientSecret")?.trim()
            if (!id.isNullOrBlank() && !secret.isNullOrBlank()) id to secret else null
        }.getOrNull()
    }

    var driveClientId: String?
        get() = get("driveClientId") ?: embeddedDriveClient?.first
        set(v) = set("driveClientId", v)

    var driveClientSecret: String?
        get() = get("driveClientSecret") ?: embeddedDriveClient?.second
        set(v) = set("driveClientSecret", v)

    fun driveClientReady(): Boolean =
        !driveClientId.isNullOrBlank() && !driveClientSecret.isNullOrBlank()

    var driveRefreshToken: String?
        get() = get("driveRefreshToken")
        set(v) = set("driveRefreshToken", v)

    // ── Rooms ────────────────────────────────────────────────────────────

    data class Room(
        val key: String,
        val name: String,
        val recipe: String,
        val endpoint: JSONObject,
        val localDir: String,
        val hosting: Boolean,
        val lastSyncNote: String = "",
        /** "room" (a shared room) or "main" (the whole eumeter record —
         *  eusync carries eumeter, rooms are one part of that). */
        val kind: String = "room",
        /** The name YOU go by in this room — pseudonym here, identity
         *  there. "" = the default name. */
        val displayName: String = "",
        val displayNameAt: Long = 0L,
    )

    private val roomsFile = File(dir, "rooms.json")

    fun rooms(): List<Room> = runCatching {
        val arr = JSONArray(roomsFile.readText())
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            Room(
                key = o.optString("key").takeIf { it.isNotBlank() } ?: return@mapNotNull null,
                name = o.optString("name"),
                recipe = o.optString("recipe", "webdav"),
                endpoint = o.optJSONObject("endpoint") ?: JSONObject(),
                localDir = o.optString("localDir"),
                hosting = o.optBoolean("hosting"),
                lastSyncNote = o.optString("lastSyncNote"),
                kind = o.optString("kind", "room"),
                displayName = o.optString("displayName"),
                displayNameAt = o.optLong("displayNameAt"),
            )
        }
    }.getOrDefault(emptyList())

    private fun writeRooms(rooms: List<Room>) {
        val arr = JSONArray()
        rooms.forEach { r ->
            arr.put(
                JSONObject()
                    .put("key", r.key)
                    .put("name", r.name)
                    .put("recipe", r.recipe)
                    .put("endpoint", r.endpoint)
                    .put("localDir", r.localDir)
                    .put("hosting", r.hosting)
                    .put("lastSyncNote", r.lastSyncNote)
                    .put("kind", r.kind)
                    .put("displayName", r.displayName)
                    .put("displayNameAt", r.displayNameAt),
            )
        }
        roomsFile.writeText(arr.toString())
    }

    fun putRoom(room: Room) {
        writeRooms(rooms().filter { it.key != room.key } + room)
        writeIdentityFile()
    }

    fun removeRoom(key: String) {
        writeRooms(rooms().filter { it.key != key })
        stateFile(key).delete()
        writeIdentityFile()
    }

    // ── Identity (Jim: names belong in eusync, not eumeter) ────────────
    // eusync owns the names; desktop eumeter reads the identity file at
    // export time — the default person/device names plus each room's own
    // "you in this room". File-first, like everything between the apps.

    var defaultUserName: String?
        get() = get("defaultUserName")
        private set(v) = set("defaultUserName", v)

    var userDeviceName: String?
        get() = get("deviceName")
        private set(v) = set("deviceName", v)

    fun setIdentity(userName: String, deviceName: String) {
        defaultUserName = userName.trim()
        userDeviceName = deviceName.trim()
        set("identityAt", System.currentTimeMillis().toString())
        writeIdentityFile()
    }

    /** The room's uid, read from its mirror's record (needs one sync). */
    fun roomUid(room: Room): String? = runCatching {
        JSONObject(File(room.localDir, "data.json").readText())
            .optJSONArray("rooms")?.optJSONObject(0)?.optString("uid")
            ?.takeIf { it.isNotBlank() }
    }.getOrNull()

    private val identityFile: File
        get() = File(eumeterConfigFile().parentFile, "eusync-identity.json")

    /** Asks eumeter to drop a room's shared mark (the desktop seam is
     *  file-first — no intents here): the name is queued in the identity
     *  file's companion list, and eumeter clears it once acted on. */
    fun requestUnshare(roomName: String) {
        runCatching {
            val o = runCatching { JSONObject(unshareFile.readText()) }
                .getOrDefault(JSONObject())
            val arr = o.optJSONArray("unshare") ?: JSONArray()
            var present = false
            for (i in 0 until arr.length()) {
                if (arr.optString(i).equals(roomName, true)) present = true
            }
            if (!present) arr.put(roomName)
            o.put("unshare", arr)
            unshareFile.parentFile?.mkdirs()
            unshareFile.writeText(o.toString())
        }
    }

    private val unshareFile: File
        get() = File(eumeterConfigFile().parentFile, "eusync-unshare.json")

    private val purgeFile: File
        get() = File(eumeterConfigFile().parentFile, "eusync-purge.json")

    /**
     * THIS COMPUTER'S WRITER ID — eumeter's, read from its own config.
     *
     * eusync does not mint one: the identity belongs to the thing that
     * WRITES the record, and on the desktop that is eumeter. Reading it is
     * what lets the device list say which row is "this device", and what
     * stops a revocation being aimed at ourselves.
     */
    fun eumeterWriterId(): String? = runCatching {
        val f = eumeterConfigFile()
        if (!f.isFile) return@runCatching null
        java.util.Properties().apply { f.inputStream().use { load(it) } }
            .getProperty("writerId")?.takeIf { it.isNotBlank() }
    }.getOrNull()

    /**
     * Asks eumeter to PURGE a writer — remove every row it ever wrote.
     *
     * eumeter owns the data, so eumeter does the removing; eusync's job was
     * the roster and the confirmation. File-first like [requestUnshare], and
     * eumeter clears the list once acted on.
     */
    fun requestPurge(writerId: String) {
        if (writerId.isBlank()) return
        runCatching {
            val o = runCatching { JSONObject(purgeFile.readText()) }
                .getOrDefault(JSONObject())
            val arr = o.optJSONArray("purge") ?: JSONArray()
            var present = false
            for (i in 0 until arr.length()) {
                if (arr.optString(i) == writerId) present = true
            }
            if (!present) arr.put(writerId)
            o.put("purge", arr)
            purgeFile.parentFile?.mkdirs()
            purgeFile.writeText(o.toString())
        }
    }

    fun writeIdentityFile() {
        runCatching {
            val o = JSONObject()
            get("defaultUserName")?.let { o.put("userName", it) }
            get("deviceName")?.let { o.put("deviceName", it) }
            o.put("at", get("identityAt")?.toLongOrNull() ?: 0L)
            val roomsO = JSONObject()
            rooms().filter { it.kind != "main" && it.displayName.isNotBlank() }.forEach { r ->
                val entry = JSONObject().put("name", r.displayName).put("at", r.displayNameAt)
                roomUid(r)?.let { roomsO.put("uid:$it", entry) }
                roomsO.put("name:" + r.name.trim().lowercase(), entry)
            }
            o.put("rooms", roomsO)
            identityFile.parentFile?.mkdirs()
            identityFile.writeText(o.toString())
        }
    }

    // ── Per-room sync state ──────────────────────────────────────────────

    private fun stateFile(key: String) = File(dir, "sync-state-${key.hashCode()}.json")

    fun loadSyncState(key: String): MutableMap<String, FileState> {
        val out = mutableMapOf<String, FileState>()
        val o = runCatching { JSONObject(stateFile(key).readText()) }.getOrDefault(JSONObject())
        o.keys().forEach { path ->
            val e = o.optJSONObject(path) ?: return@forEach
            out[path] = FileState(
                ref = e.optString("ref"),
                remoteSig = e.optString("remoteSig"),
                localMd5 = e.optString("localMd5"),
                localStat = e.optString("localStat"),
            )
        }
        return out
    }

    // Conflict copies the mirror kept, per room: BOTH versions of a file
    // that changed in two places are saved, and the user must be able to
    // find them. A count in a status line hides what happened.
    private val conflictsFile = File(dir, "conflicts.json")

    private fun conflictsJson(): JSONObject =
        runCatching { JSONObject(conflictsFile.readText()) }.getOrDefault(JSONObject())

    fun conflictPaths(key: String): List<String> = runCatching {
        val arr = conflictsJson().optJSONArray(key) ?: return emptyList()
        (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
    }.getOrDefault(emptyList())

    fun addConflictPaths(key: String, paths: List<String>) {
        if (paths.isEmpty()) return
        runCatching {
            val merged = (conflictPaths(key) + paths).distinct().takeLast(50)
            val o = conflictsJson()
            o.put(key, JSONArray().also { arr -> merged.forEach { arr.put(it) } })
            conflictsFile.writeText(o.toString())
        }
    }

    fun clearConflictPaths(key: String) {
        runCatching {
            conflictsFile.writeText(conflictsJson().put(key, JSONArray()).toString())
        }
    }

    // ── Sync history ─────────────────────────────────────────────────────
    // A single "last note" means the next run ERASES the previous one: a
    // failure at 2pm is gone the moment a success lands at 2:05, and the
    // user can never catch up on what actually happened. Rolling log,
    // newest first, capped so it cannot grow forever.

    data class SyncEvent(
        val at: Long,
        /** The sync surface: the eumeter record, or one shared room. Both
         *  are carried and both are logged. */
        val room: String,
        val ok: Boolean,
        /** The note AS RENDERED WHEN THE RUN HAPPENED. Kept for failures
         *  (it carries the error) and for entries from older builds;
         *  successful runs re-render from counts so no two screens can
         *  disagree about the same run. */
        val note: String,
        /** WHAT moved — the counts say how many, these say which. */
        val pulled: List<String> = emptyList(),
        val pushed: List<String> = emptyList(),
        val deleted: List<String> = emptyList(),
        val conflicts: List<String> = emptyList(),
        val tookMs: Long = 0L,
        /** The run's OWN counts — never capped, unlike the path lists, so
         *  they stay accurate when the lists are trimmed. -1 = an entry
         *  written before counts were recorded. */
        val pulledCount: Int = -1,
        val pushedCount: Int = -1,
        val deletedCount: Int = -1,
        val conflictCount: Int = -1,
        /** True when the run ended on the fast path without walking. */
        val skipped: Boolean = false,
        /** WHAT changed, in the user's own nouns — "3 for “coffee”, 2 quick
         *  notes". Read out of the journals the run carried. Null for a run
         *  that moved no journals, or an entry from before this existed. */
        val digest: String? = null,
        /** How many consecutive identical quiet runs this row stands for. */
        val repeats: Int = 1,
        val lastAt: Long = 0L,
    ) {
        val hasCounts: Boolean get() = pulledCount >= 0

        val movedCount: Int
            get() = maxOf(pulledCount, 0) + maxOf(pushedCount, 0) +
                maxOf(deletedCount, 0) + maxOf(conflictCount, 0)

        val isQuiet: Boolean
            get() = ok && hasCounts &&
                com.eumeter.eusync.core.SyncNote.isQuiet(
                    pulledCount, pushedCount, conflictCount, deletedCount,
                )

        fun displayNote(): String {
            val base = when {
                !ok -> note
                !hasCounts -> note
                else -> com.eumeter.eusync.core.SyncNote.summarise(
                    pulledCount, pushedCount, conflictCount, deletedCount, skipped,
                )
            }
            return if (repeats > 1) "$base (x$repeats)" else base
        }
    }

    private val logFile = File(dir, "sync-log.json")

    // Retention: per-surface so a busy room cannot evict the record's
    // history, plus a global ceiling to keep the file bounded.
    private val PER_SURFACE_LOG = 40
    private val TOTAL_LOG = 200

    fun syncLog(): List<SyncEvent> = runCatching {
        val arr = JSONArray(logFile.readText())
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
                pulledCount = o.optInt("nPulled", -1),
                pushedCount = o.optInt("nPushed", -1),
                deletedCount = o.optInt("nDeleted", -1),
                conflictCount = o.optInt("nConflicts", -1),
                skipped = o.optBoolean("skipped", false),
                repeats = o.optInt("repeats", 1),
                lastAt = o.optLong("lastAt", o.optLong("at")),
                digest = o.optString("digest").takeIf { it.isNotBlank() },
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
        skipped: Boolean = false,
        digest: String? = null,
    ) {
        runCatching {
            fun obj(e: SyncEvent) = JSONObject()
                .put("at", e.at).put("room", e.room).put("ok", e.ok).put("note", e.note)
                .put("tookMs", e.tookMs)
                .put("pulled", JSONArray().also { a -> e.pulled.forEach { a.put(it) } })
                .put("pushed", JSONArray().also { a -> e.pushed.forEach { a.put(it) } })
                .put("deleted", JSONArray().also { a -> e.deleted.forEach { a.put(it) } })
                .put("conflicts", JSONArray().also { a -> e.conflicts.forEach { a.put(it) } })
                // Counts stored apart from the paths, and never capped.
                .put("nPulled", e.pulledCount).put("nPushed", e.pushedCount)
                .put("nDeleted", e.deletedCount).put("nConflicts", e.conflictCount)
                .put("skipped", e.skipped)
                .put("repeats", e.repeats).put("lastAt", e.lastAt)
                .put("digest", e.digest ?: JSONObject.NULL)

            val now = System.currentTimeMillis()
            val fresh = SyncEvent(
                now, room, ok, note,
                pulled.take(200), pushed.take(200), deleted.take(200),
                conflicts.take(200), tookMs,
                pulledCount = pulled.size, pushedCount = pushed.size,
                deletedCount = deleted.size, conflictCount = conflicts.size,
                skipped = skipped, repeats = 1, lastAt = now,
                digest = digest,
            )

            val existing = syncLog()
            val head = existing.firstOrNull()
            val arr = JSONArray()
            // Fold consecutive quiet runs of the SAME surface — the eumeter
            // record or one shared room — rather than one row per tick.
            if (head != null && head.isQuiet && fresh.isQuiet &&
                head.room == fresh.room && head.skipped == fresh.skipped
            ) {
                arr.put(
                    obj(head.copy(repeats = head.repeats + 1, lastAt = now, tookMs = fresh.tookMs)),
                )
                existing.drop(1).forEach { arr.put(obj(it)) }
            } else {
                arr.put(obj(fresh))
                // Retain PER SURFACE: a busy shared room must never push
                // the eumeter record's own history out of the log.
                val perSurface = mutableMapOf<String, Int>()
                perSurface[fresh.room] = 1
                existing.forEach { e ->
                    val n = perSurface.getOrDefault(e.room, 0)
                    if (n < PER_SURFACE_LOG && arr.length() < TOTAL_LOG) {
                        perSurface[e.room] = n + 1
                        arr.put(obj(e))
                    }
                }
            }
            logFile.writeText(arr.toString())
        }
    }

    /** When this room last did a FULL walk — the cheap check trusts
     *  metadata, so a thorough pass still runs on a cadence. */
    fun lastFullWalkAt(key: String): Long =
        get("fullwalk-${key.hashCode()}")?.toLongOrNull() ?: 0L

    fun setLastFullWalkAt(key: String, at: Long) =
        set("fullwalk-${key.hashCode()}", at.toString())

    /** Last run's local signature — the cheap unchanged-check. */
    fun syncSignature(key: String): String? = get("sig-${key.hashCode()}")

    fun setSyncSignature(key: String, sig: String?) = set("sig-${key.hashCode()}", sig)

    fun saveSyncState(key: String, state: Map<String, FileState>) {
        val o = JSONObject()
        state.forEach { (path, v) ->
            o.put(
                path,
                JSONObject().put("ref", v.ref).put("remoteSig", v.remoteSig)
                    .put("localMd5", v.localMd5)
                    .put("localStat", v.localStat),
            )
        }
        stateFile(key).writeText(o.toString())
    }
}
