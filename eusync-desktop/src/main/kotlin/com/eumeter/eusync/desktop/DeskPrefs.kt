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

    /** The cheap look's book (eusync-core CheapLook): the change feed's token and file ids of the storage, nothing of the record. */
    val lookFile = File(dir, "look.json")

    // One file, several read-modify-writes per sync run (signature,
    // full-walk stamp, …). Without a lock, a later write built on an
    // earlier snapshot erases what came between — the phone had exactly
    // that bug and it made every launch re-walk the whole mirror.
    private val lock = Any()

    private fun load(): Properties = Properties().apply {
        runCatching { propsFile.inputStream().use { load(it) } }
    }

    private fun store(p: Properties) {
        atomicWrite(propsFile) { out -> p.store(out, "eusync desktop") }
    }

    /**
     * TEMP + RENAME, for every file this object owns. A plain truncating
     * write leaves a torn file if the process dies (or a reader lands)
     * mid-write — and a torn properties file loses the Drive token and
     * this machine's identity for good, a torn sync state makes every file
     * first-sight (conflict copies), a torn rooms.json reads as "nothing
     * set up" and the tray carries nothing from then on.
     */
    private fun atomicWrite(target: File, write: (java.io.OutputStream) -> Unit) {
        val buf = java.io.ByteArrayOutputStream()
        write(buf)
        com.eumeter.common.SafeFile.write(target, buf.toByteArray())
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
    fun eumeterFolderGuess(): String? = com.eumeter.desk.EumeterDesktop.folder()

    /** eumeter desktop's settings file; eusync's notes to eumeter sit beside it. */
    private fun eumeterConfigFile() = com.eumeter.desk.EumeterDesktop.configFile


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
        // written into eumeter's own setting — only when none is set; the safe write
        runCatching { com.eumeter.desk.EumeterDesktop.seedFolder(home.absolutePath) }
        return home.absolutePath
    }

    /** Where room mirrors live: inside eumeter's home — rooms appear in the
     *  eumeter app automatically, no linking step. */
    fun roomsDir(): File {
        val home = eumeterFolderGuess() ?: ensureEumeterHome()
        return File(home, "rooms").apply { mkdirs() }
    }

    // The heartbeat tick. Each tick is the QUICK pass (journals both ways,
    // two requests — WalkSchedule separately gates the heavy full walk to
    // about daily), and it is the ONLY way another device's work arrives
    // here on its own: the quick-on-change push covers what THIS machine
    // writes, but the phone's captures just sit in the cloud folder until
    // this timer looks. The old 360 default treated the tick as the
    // full-walk cadence it no longer is — six hours of "why isn't my
    // phone's entry showing up" (Jim). 15 minutes mirrors the phone's own
    // quick periodic (EusyncWorker's eusync-quick-periodic), so the two
    // directions promise the same freshness.
    /** Nothing runs on its own while true — the watcher and heartbeat
     *  return at once. Hand-pressed runs still go. */
    var paused: Boolean
        get() = get("paused") == "true"
        set(v) = set("paused", if (v) "true" else null)

    /** The published join page (docs/play-store/join.html), or null —
     *  invites then lead with one tappable link. Set in eusync's
     *  properties file by hand; the phone reads the same value from its
     *  build. */
    var joinPage: String?
        get() = get("joinPage")
        set(v) = set("joinPage", v)

    var syncIntervalMin: Int
        // A persisted 360 is the old "full check every six hours" default,
        // not a choice — the tick is quick now and 15 is its floor and
        // its default; anything at or past the old value reads as legacy.
        get() = get("syncIntervalMin")?.toIntOrNull()?.takeIf { it in 1..359 } ?: 15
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
        /** When this surface last carried successfully — 0 = never. eumeter
         *  reads it from rooms.json to say when a room last moved. */
        val lastSyncAt: Long = 0L,
        /** "room" (a shared room) or "main" (the whole eumeter record —
         *  eusync carries eumeter, rooms are one part of that). */
        val kind: String = "room",
        /** The name YOU go by in this room — pseudonym here, identity
         *  there. "" = the default name. */
        val displayName: String = "",
        val displayNameAt: Long = 0L,
    )

    private val roomsFile = File(dir, "rooms.json")

    /** One writer at a time to rooms.json — the sync thread's putRoom
     *  after every run and the window's own edits used to interleave. */
    private val roomsLock = Any()

    /** The last list that parsed. A file that fails to parse is NOT an
     *  empty list — it is a torn write — and rewriting on top of "empty"
     *  is how a record vanished from the carrier for good. */
    @Volatile private var lastGoodRooms: List<Room>? = null

    fun rooms(): List<Room> = synchronized(roomsLock) {
        if (!roomsFile.exists()) return emptyList()
        runCatching { parseRooms(roomsFile.readText()) }
            .onSuccess { lastGoodRooms = it }
            .getOrElse { lastGoodRooms ?: emptyList() }
    }

    private fun parseRooms(text: String): List<Room> = run {
        val arr = JSONArray(text)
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
                lastSyncAt = o.optLong("lastSyncAt"),
                kind = o.optString("kind", "room"),
                displayName = o.optString("displayName"),
                displayNameAt = o.optLong("displayNameAt"),
            )
        }
    }

    private fun writeRooms(rooms: List<Room>) = synchronized(roomsLock) {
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
                    .put("lastSyncAt", r.lastSyncAt)
                    .put("kind", r.kind)
                    .put("displayName", r.displayName)
                    .put("displayNameAt", r.displayNameAt),
            )
        }
        atomicWrite(roomsFile) { it.write(arr.toString().toByteArray()) }
        lastGoodRooms = rooms
    }

    fun putRoom(room: Room) = synchronized(roomsLock) {
        writeRooms(rooms().filter { it.key != room.key } + room)
        writeIdentityFile()
    }

    fun removeRoom(key: String) = synchronized(roomsLock) {
        writeRooms(rooms().filter { it.key != key })
        stateFile(key).delete()
        // where it was: an invite to it from anywhere else is not taken for it (eusync-core RoomFolder.place)
        roomIs(key)?.let { set("roomhome-${it.uid}", key) }
        setRoomIs(key, null)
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
        // Streamed: only rooms[0] is built, never the whole record.
        var uid: String? = null
        File(room.localDir, "data.json").bufferedReader(Charsets.UTF_8).use { r ->
            com.eumeter.eusync.core.RecordScan.eachInTopArray(r, "rooms") { text ->
                uid = JSONObject(text).optString("uid").takeIf { it.isNotBlank() }
                false
            }
        }
        uid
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
            com.eumeter.common.SafeFile.writeText(unshareFile, o.toString())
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
            com.eumeter.common.SafeFile.writeText(purgeFile, o.toString())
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
            com.eumeter.common.SafeFile.writeText(identityFile, o.toString())
        }
    }

    // ── Per-room sync state ──────────────────────────────────────────────

    private fun stateFile(key: String) = File(dir, "sync-state-${key.hashCode()}.json")

    /** Forget a pass's agreements whole, file and all (eusafe's Travel: what was shared through a room, [DeskVault.forgetPeople]). */
    fun dropSyncState(key: String) { stateFile(key).delete() }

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
                // Absent in state written before StatTrust: "from before the rule" (small files that are rewritten in
                // place are read once more, the rest believed as they were).
                statAt = e.optLong("statAt", com.eumeter.eusync.core.StatTrust.BEFORE),
            )
        }
        return out
    }

    // Conflict copies the mirror kept, per room: BOTH versions of a file
    // that changed in two places are saved, and the user must be able to
    // The remembered-conflicts list is GONE (2026-09-01): it was append-only
    // and resolving a conflict never cleared it, so the room-card banner
    // contradicted the Conflicts section (which scans the folders — the
    // truth). Both surfaces now count from the folders via ConflictSet.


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
            val base = com.eumeter.eusync.core.SyncNote.shown(note, ok, hasCounts, pulledCount, pushedCount, conflictCount, deletedCount, skipped)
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

    /** The history keeps what each run did and how much, but no longer names the files [which] picks (eusafe's vault left this device). */
    fun forgetHistoryPaths(which: (String) -> Boolean) {
        runCatching {
            val arr = JSONArray(logFile.readText())
            if (com.eumeter.eusync.core.SyncNote.forgetPaths(arr, which)) com.eumeter.common.SafeFile.writeText(logFile, arr.toString())
        }
    }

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
            com.eumeter.common.SafeFile.writeText(logFile, arr.toString())
        }
    }

    /** When this room last did a FULL walk — the cheap check trusts
     *  metadata, so a thorough pass still runs on a cadence. */
    fun lastFullWalkAt(key: String): Long =
        get("fullwalk-${key.hashCode()}")?.toLongOrNull() ?: 0L

    fun setLastFullWalkAt(key: String, at: Long) =
        set("fullwalk-${key.hashCode()}", at.toString())

    /** When the family's pass (docs/EUSUITE.md, SuitePass) last ran beside
     *  this record — unattended quick passes carry it at most hourly. */
    fun lastSuiteAt(key: String): Long =
        get("suiteat-${key.hashCode()}")?.toLongOrNull() ?: 0L

    fun setLastSuiteAt(key: String, at: Long) =
        set("suiteat-${key.hashCode()}", at.toString())

    // WHEN THIS SURFACE LAST LOOKED IN THE FOLDER, LAST TOOK SOMETHING FROM IT, AND LAST SENT (SyncNote.stampsLine;
    // Jim, 2026-12-21): three facts the one "last synced" time could not tell apart.
    fun lookedAt(key: String): Long = get("lookedat-${key.hashCode()}")?.toLongOrNull() ?: 0L
    fun tookAt(key: String): Long = get("tookat-${key.hashCode()}")?.toLongOrNull() ?: 0L
    fun sentAt(key: String): Long = get("sentat-${key.hashCode()}")?.toLongOrNull() ?: 0L
    fun stamp(key: String, looked: Boolean, took: Boolean, sent: Boolean) {
        val now = System.currentTimeMillis().toString()
        if (looked) set("lookedat-${key.hashCode()}", now)
        if (took) set("tookat-${key.hashCode()}", now)
        if (sent) set("sentat-${key.hashCode()}", now)
    }

    /** Which room this one is, by its own record (eusync-core RoomFolder.Known); null: not asked yet. */
    fun roomIs(key: String): com.eumeter.eusync.core.RoomFolder.Known? = get("roomis-${key.hashCode()}")?.let(com.eumeter.eusync.core.RoomFolder.Known::of)
    /** The address a room was last shared through here, by its uid; null: not known. */
    fun roomHome(uid: String): String? = get("roomhome-$uid")
    fun setRoomIs(key: String, known: com.eumeter.eusync.core.RoomFolder.Known?) = set("roomis-${key.hashCode()}", known?.text())

    /** When eubooks' pass (eusync-core BooksPass) last ran beside this record. */
    fun booksAt(key: String): Long = get("booksat-${key.hashCode()}")?.toLongOrNull() ?: 0L
    fun setBooksAt(key: String, at: Long) = set("booksat-${key.hashCode()}", at.toString())

    /** When eureferences' pass (eusync-core RefsPass) last ran beside this record. */
    fun refsAt(key: String): Long = get("refsat-${key.hashCode()}")?.toLongOrNull() ?: 0L
    fun setRefsAt(key: String, at: Long) = set("refsat-${key.hashCode()}", at.toString())

    /** When eusafe's vault was last carried whole, both ways (eusync-core VaultPass); 0: never. */
    fun vaultAt(key: String): Long = get("vaultat-${key.hashCode()}")?.toLongOrNull() ?: 0L
    fun setVaultAt(key: String, at: Long) = set("vaultat-${key.hashCode()}", at.toString())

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
                    .put("localStat", v.localStat)
                    .put("statAt", v.statAt),
            )
        }
        atomicWrite(stateFile(key)) { it.write(o.toString().toByteArray()) }
    }
}
