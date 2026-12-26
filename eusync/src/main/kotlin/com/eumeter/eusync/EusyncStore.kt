package com.eumeter.eusync

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import com.eumeter.eusync.core.FileState
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException

/**
 * eusync's tiny registry: which rooms it carries, on which RECIPE,
 * where each one's local mirror lives, and the per-file sync state. Plain
 * JSON in filesDir; no database, nothing clever.
 *
 * ONE instance per process ([get]), never constructed directly. Three
 * components used to build their own (activity, worker, receiver), each
 * with its own lock — two of them writing at once could tear the file,
 * and a torn file silently parsed as an EMPTY store, which then became
 * real on the next write: the whole setup (base folder, rooms, WebDAV
 * secrets) gone, and the app greeting its owner with the welcome screen.
 * That happened (2026-09-05). Hence also [AtomicFile] for every write and
 * quarantine instead of silence when a non-empty file won't parse.
 */
class EusyncStore private constructor(private val context: Context) {

    companion object {
        /** How many reports repeat what is owed to an eumeter that never answers (see [owe]). */
        const val OWED_TELLS = 3
        @Volatile private var instance: EusyncStore? = null

        fun get(context: Context): EusyncStore =
            instance ?: synchronized(EusyncStore::class.java) {
                instance ?: EusyncStore(context.applicationContext)
                    .also { instance = it }
            }
    }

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
    // walked the whole mirror again. The lock only means anything because
    // the store is a process singleton: see the class doc.
    private val lock = Any()

    /** Temp-write + fsync + rename: a process kill or power loss mid-write
     *  leaves the previous complete version, never a truncated file. */
    private fun writeAtomic(f: File, text: String) {
        val atomic = AtomicFile(f)
        val out = atomic.startWrite()
        try {
            out.write(text.toByteArray())
            atomic.finishWrite(out)
        } catch (e: Exception) {
            atomic.failWrite(out)
            throw e
        }
    }

    /** The file's text, or null when it doesn't exist yet (fresh install —
     *  the one case where an empty store is the truth, not damage). */
    private fun readAtomic(f: File): String? = try {
        AtomicFile(f).readFully().toString(Charsets.UTF_8)
    } catch (e: FileNotFoundException) {
        null
    }

    /**
     * Parse the store, and NEVER mistake damage for absence. The old code's
     * `getOrDefault(JSONObject())` meant a torn file read as "new user", and
     * the next write made that permanent. Now a non-empty file that won't
     * parse is preserved beside the store before the app carries on empty —
     * the setup is still lost from the app's view, but the bytes survive
     * for recovery instead of being overwritten.
     */
    private fun parseRoot(text: String?): JSONObject {
        if (text.isNullOrBlank()) return JSONObject()
        return try {
            JSONObject(text)
        } catch (e: Exception) {
            val quarantine = File(context.filesDir, "eusync.json.corrupt")
            if (!quarantine.exists()) {
                runCatching { quarantine.writeText(text) }
            }
            Log.e(
                "EusyncStore",
                "eusync.json unreadable (${e.message}); " +
                    "original preserved at ${quarantine.name}",
            )
            JSONObject()
        }
    }

    private fun load(): JSONObject = synchronized(lock) {
        parseRoot(readAtomic(file))
    }

    /** Read-modify-write as ONE atomic step. Anything that changes a field
     *  must go through this, never load() then save() separately. */
    private fun edit(block: (JSONObject) -> Unit) = synchronized(lock) {
        val o = parseRoot(readAtomic(file))
        block(o)
        writeAtomic(file, o.toString())
    }

    var accountName: String?
        get() = load().optString("account").takeIf { it.isNotBlank() }
        set(v) = edit { it.put("account", v ?: "") }

    /** Nothing runs on its own while true — the timers return at once.
     *  Hand-pressed runs still go: pausing is "stop working behind my
     *  back", not "stop working". */
    var paused: Boolean
        get() = load().optBoolean("paused", false)
        set(v) = edit { it.put("paused", v) }

    /** "Wi-Fi only for the full check": the nightly walk (and an unattended
     *  escalation into one — the big transfers) waits for an unmetered
     *  network. Quick passes go on any network; a hand-pressed Full check
     *  is the person asking and is never held back. Off by default. */
    var wifiOnlyFullCheck: Boolean
        get() = load().optBoolean("wifiOnlyFullCheck", false)
        set(v) = edit { it.put("wifiOnlyFullCheck", v) }

    var baseFolderUri: String?
        get() = load().optString("baseFolder").takeIf { it.isNotBlank() }
        set(v) = edit { it.put("baseFolder", v ?: "") }

    // Handoff from eumeter's "Move record to this phone": where the record
    // landed (the folder picker opens right on it) and the cloud folder's
    // name (auto-found in Drive so nobody browses or types anything).
    var pendingFolderHint: String?
        get() = load().optString("pendingFolderHint").takeIf { it.isNotBlank() }
        set(v) = edit { it.put("pendingFolderHint", v ?: "") }

    /** A room eumeter asked us to share ("Share with eusync…" on its room
     *  settings): opened straight onto the share step for that room. */
    var pendingShareName: String?
        get() = load().optString("pendingShareName").takeIf { it.isNotBlank() }
        set(v) = edit { it.put("pendingShareName", v ?: "") }

    /** An invite that arrived as a link (eumeter://join#…): the join step
     *  opens with it filled in. */
    var pendingInviteCode: String?
        get() = load().optString("pendingInviteCode").takeIf { it.isNotBlank() }
        set(v) = edit { it.put("pendingInviteCode", v ?: "") }

    /** The Drive sharing EXPERIMENT's state (ShareTest.kt) — folder and
     *  file ids on the host side, picked ids on the joiner side. */
    var shareTest: String?
        get() = load().optString("shareTest").takeIf { it.isNotBlank() }
        set(v) = edit { it.put("shareTest", v ?: "") }

    var pendingDriveName: String?
        get() = load().optString("pendingDriveName").takeIf { it.isNotBlank() }
        set(v) = edit { it.put("pendingDriveName", v ?: "") }

    // Identity lives HERE (Jim: names belong in eusync, not eumeter):
    // the default name people see, and this device's name — handed to
    // eumeter over the seam, per-room overrides on each Room.
    var defaultUserName: String?
        get() = load().optString("defaultUserName").takeIf { it.isNotBlank() }
        set(v) = edit { it.put("defaultUserName", v ?: "") }

    /** This install's writer id, as eumeter reports it. Blank until the
     *  first record write — eusync has no id of its own to invent. */
    var writerId: String?
        get() = load().optString("writerId").takeIf { it.isNotBlank() }
        set(v) = edit { it.put("writerId", v ?: "") }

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
    fun putRoom(room: Room) {
        editRooms { current -> current.filter { it.key != room.key } + room }
        // A run's result is written here: the home-screen widget follows it.
        if (room.kind == "main") SyncWidget.refresh(context)
    }

    fun removeRoom(key: String) {
        editRooms { current -> current.filter { it.key != key } }
        // where it was: an invite to it from anywhere else is not taken for it (eusync-core RoomFolder.place)
        roomIs(key)?.let { known -> edit { it.put("roomhome-${known.uid}", key) } }
        setRoomIs(key, null)
        AtomicFile(syncStateFile(key)).delete()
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

    /** Forget a pass's agreements whole, file and all (eusafe's Travel: what was shared through a room, [RoomSync.forgetPeople]). */
    fun dropSyncState(key: String) { AtomicFile(syncStateFile(key)).delete() }

    fun loadSyncState(key: String): MutableMap<String, FileState> {
        val out = mutableMapOf<String, FileState>()
        // A torn sync-state only costs a re-walk (every file re-read once
        // and re-recorded), so damage here needs no quarantine — but it
        // gets the same atomic write below so it tears as rarely.
        val o = runCatching { JSONObject(readAtomic(syncStateFile(key)) ?: "") }
            .getOrDefault(JSONObject())
        o.keys().forEach { path ->
            val e = o.optJSONObject(path) ?: return@forEach
            out[path] = FileState(
                ref = e.optString("ref"),
                remoteSig = e.optString("remoteSig"),
                localMd5 = e.optString("localMd5"),
                // Absent in state written before incremental sync existed:
                // those files are simply re-read once, then recorded.
                localStat = e.optString("localStat"),
                // Absent in state written before StatTrust: "from before the rule" (small files that are rewritten in
                // place are read once more, the rest believed as they were).
                statAt = e.optLong("statAt", com.eumeter.eusync.core.StatTrust.BEFORE),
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
        /** WHICH device made this run. Obvious with one device, essential
         *  the moment there are two — "pushed 3" means something different
         *  depending on who did the pushing. Blank for entries written
         *  before this was recorded. */
        val device: String = "",
        /** The note as it was rendered WHEN THE RUN HAPPENED. Kept for
         *  failures (it carries the error text) and for entries written by
         *  older builds; successful runs re-render from the counts so the
         *  wording can never contradict the detail view. */
        val note: String,
        /** WHAT moved. The counts say how many; these say which —
         *  the only reason to open an entry at all. */
        val pulled: List<String> = emptyList(),
        val pushed: List<String> = emptyList(),
        val deleted: List<String> = emptyList(),
        val conflicts: List<String> = emptyList(),
        /** How long the run took, in ms. */
        val tookMs: Long = 0L,
        /**
         * The RUN'S OWN COUNTS — the authoritative record of what happened.
         *
         * Path lists are lossy on purpose (capped per run) and absent
         * entirely on entries from older builds, so any text derived from
         * them drifts away from the summary. Counts never do. -1 marks an
         * entry stored before counts were recorded, so the UI can fall back
         * to the note instead of rendering a confident zero.
         */
        val pulledCount: Int = -1,
        val pushedCount: Int = -1,
        val deletedCount: Int = -1,
        val conflictCount: Int = -1,
        /** True when the run ended on the fast path without walking. */
        val skipped: Boolean = false,
        /** WHAT changed, in the user's own nouns — "3 for “coffee”, 2 quick
         *  notes". Read from the journals the run carried, by the same
         *  shared code the desktop uses. Null when no journal moved, or for
         *  an entry written before this existed. */
        val digest: String? = null,
        /**
         * How many consecutive identical quiet runs this entry stands for.
         *
         * Every run is worth recording — a user checking "is it running?"
         * needs to see that it is. But a 10-minute timer finding nothing
         * would push every real event out of a 100-entry log within a day.
         * Consecutive no-op runs of the same sync surface therefore fold
         * into one row that counts them, so the log shows both the activity
         * and the events that matter.
         *
         * "Surface" means the eumeter record just as much as a shared room:
         * both are carried, both are logged, and the record is the one most
         * users care about most.
         */
        val repeats: Int = 1,
        /** When the most recent run in a folded run happened. */
        val lastAt: Long = 0L,
    ) {
        /** Counts were recorded for this entry (not an old-format one). */
        val hasCounts: Boolean get() = pulledCount >= 0

        /** Total files this run touched. Only meaningful with [hasCounts]. */
        val movedCount: Int
            get() = maxOf(pulledCount, 0) + maxOf(pushedCount, 0) +
                maxOf(deletedCount, 0) + maxOf(conflictCount, 0)

        /**
         * What to SHOW as the one-line summary. Re-rendered from counts for
         * successful runs so every screen agrees; failures keep their real
         * message, and old entries keep whatever they stored.
         */
        fun displayNote(): String {
            val base = com.eumeter.eusync.core.SyncNote.shown(note, ok, hasCounts, pulledCount, pushedCount, conflictCount, deletedCount, skipped)
            return if (repeats > 1) "$base (x$repeats)" else base
        }

        /** A quiet run: succeeded and moved nothing. Only these fold. */
        val isQuiet: Boolean
            get() = ok && hasCounts &&
                com.eumeter.eusync.core.SyncNote.isQuiet(
                    pulledCount, pushedCount, conflictCount, deletedCount,
                )
    }

    // Retention. Per-surface so a busy shared room cannot evict the
    // eumeter record's history, plus a global ceiling so the store file
    // stays bounded no matter how many surfaces are being carried.
    private val PER_SURFACE_LOG = 40
    private val TOTAL_LOG = 200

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
                device = o.optString("device"),
                tookMs = o.optLong("tookMs"),
                // -1 when absent: an entry from before counts were stored.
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
        edit { root -> root.optJSONArray("syncLog")?.let { com.eumeter.eusync.core.SyncNote.forgetPaths(it, which) } }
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
        // Recorded at write time from this install's own name — the history
        // is shared through the folder, so a row must say who wrote it.
        val thisDevice = deviceName ?: android.os.Build.MODEL ?: ""
        fun obj(e: SyncEvent) = JSONObject()
            .put("at", e.at).put("room", e.room).put("ok", e.ok).put("note", e.note)
            .put("device", e.device)
            .put("tookMs", e.tookMs)
            .put("pulled", JSONArray().also { a -> e.pulled.forEach { a.put(it) } })
            .put("pushed", JSONArray().also { a -> e.pushed.forEach { a.put(it) } })
            .put("deleted", JSONArray().also { a -> e.deleted.forEach { a.put(it) } })
            .put("conflicts", JSONArray().also { a -> e.conflicts.forEach { a.put(it) } })
            // Counts are stored SEPARATELY from the paths, and are never
            // capped. The paths are a sample; these are the record.
            .put("nPulled", e.pulledCount).put("nPushed", e.pushedCount)
            .put("nDeleted", e.deletedCount).put("nConflicts", e.conflictCount)
            .put("skipped", e.skipped)
            .put("repeats", e.repeats).put("lastAt", e.lastAt)
            .put("digest", e.digest ?: JSONObject.NULL)

        val now = System.currentTimeMillis()
        val fresh = SyncEvent(
            now, room, ok, thisDevice, note,
            // Cap the stored lists: a first sync moves everything, and the
            // log is a record of what happened, not a second copy of the
            // folder listing. The counts stay exact, so a trimmed list
            // never reads as "nothing happened" — the detail view says it
            // was trimmed.
            pulled.take(200), pushed.take(200), deleted.take(200),
            conflicts.take(200), tookMs,
            pulledCount = pulled.size, pushedCount = pushed.size,
            deletedCount = deleted.size, conflictCount = conflicts.size,
            skipped = skipped,
            repeats = 1, lastAt = now,
            digest = digest,
        )

        // Read the existing log from the SAME snapshot being written — a
        // separate read could miss a write made moments ago and overwrite it.
        edit { o ->
            val existing = parseLog(o)
            val head = existing.firstOrNull()
            val arr = JSONArray()
            // Fold consecutive quiet runs of the SAME surface — the
            // eumeter record or one shared room — into the newest entry
            // instead of adding a row per timer tick. Only quiet runs fold,
            // and only into another quiet run of the same shape: a run that
            // moved anything, or failed, always gets its own row.
            // ...and the same WORDS: a "waiting for the network" wait must
            // not vanish into an "already in step" head row (quiet notes
            // are fixed strings, so like folds with like).
            if (head != null && head.isQuiet && fresh.isQuiet &&
                head.room == fresh.room && head.skipped == fresh.skipped &&
                head.note == fresh.note
            ) {
                arr.put(
                    obj(
                        head.copy(
                            repeats = head.repeats + 1,
                            lastAt = now,
                            tookMs = fresh.tookMs,
                        ),
                    ),
                )
                existing.drop(1).take(99).forEach { arr.put(obj(it)) }
            } else {
                arr.put(obj(fresh))
                // Retain PER SURFACE, not as one global 100. A shared room
                // syncing often must never push the eumeter record's own
                // history out of the log — the record is the thing most
                // users came here to check on. Each surface keeps its own
                // recent entries, with a global ceiling so the file stays
                // bounded however many surfaces exist.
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

    /**
     * Replace the notice list with what a scan ACTUALLY found.
     *
     * addConflictPaths only ever accumulates, so a conflict resolved (or
     * swept, or combined) stayed advertised forever. After a run has read
     * the folder it knows the truth, and the truth replaces the guess —
     * otherwise the count keeps claiming work that no longer exists.
     */
    fun replaceConflictPaths(key: String, paths: List<String>) {
        edit { o ->
            o.put(
                "conflicts-${key.hashCode()}",
                JSONArray().also { arr -> paths.distinct().take(50).forEach { arr.put(it) } },
            )
        }
    }

    // ── Revocation (this device removed from a record) ───────────────────
    // Remembered LOCALLY once seen, so a stood-down device stays stood down
    // even if the folder later becomes unreadable — otherwise "I can't read
    // the list" would quietly restore access.

    data class Revoked(val byName: String, val at: Long, val wipeLocal: Boolean)

    fun revoked(key: String): Revoked? {
        val o = load().optJSONObject("revoked-${key.hashCode()}") ?: return null
        if (o.optLong("at") <= 0L) return null
        return Revoked(o.optString("byName"), o.optLong("at"), o.optBoolean("wipeLocal"))
    }

    fun setRevoked(key: String, byName: String, at: Long, wipeLocal: Boolean) {
        edit {
            it.put(
                "revoked-${key.hashCode()}",
                JSONObject().put("byName", byName).put("at", at).put("wipeLocal", wipeLocal),
            )
        }
    }

    fun clearRevoked(key: String) {
        edit { it.remove("revoked-${key.hashCode()}") }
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

    // When the family's pass (docs/EUSUITE.md, SuitePass) last ran beside
    // this record — the unattended quick tick carries it at most hourly.
    fun lastSuiteAt(key: String): Long =
        load().optLong("suiteat-${key.hashCode()}", 0L)

    fun setLastSuiteAt(key: String, at: Long) {
        edit { it.put("suiteat-${key.hashCode()}", at) }
    }

    // WHEN THIS SURFACE LAST LOOKED IN THE FOLDER, LAST TOOK SOMETHING FROM IT, AND LAST SENT (SyncNote.stampsLine;
    // Jim, 2026-12-21): three facts the one "last synced" time could not tell apart.
    fun lookedAt(key: String): Long = load().optLong("lookedat-${key.hashCode()}", 0L)
    fun tookAt(key: String): Long = load().optLong("tookat-${key.hashCode()}", 0L)
    fun sentAt(key: String): Long = load().optLong("sentat-${key.hashCode()}", 0L)
    fun stamp(key: String, looked: Boolean, took: Boolean, sent: Boolean) {
        if (!looked && !took && !sent) return
        val now = System.currentTimeMillis()
        edit {
            if (looked) it.put("lookedat-${key.hashCode()}", now)
            if (took) it.put("tookat-${key.hashCode()}", now)
            if (sent) it.put("sentat-${key.hashCode()}", now)
        }
    }

    /**
     * TAKEN INTO THE FOLDER, NOT YET KNOWN TO BE READ BY EUMETER. eusync told eumeter "new lines are in the folder"
     * exactly once, in the report of the run that brought them. If that one broadcast found eumeter frozen, or its
     * read was cut short, nothing ever said it again: every later run found the folder in step and reported
     * "pulled 0", and the lines waited for eumeter's own hourly pass. So what was brought is OWED until eumeter says
     * it has read the folder since ([ingested], from SyncRequestReceiver), and every report repeats it meanwhile. An
     * eumeter that never answers (an older build) is told on [OWED_TELLS] runs and then left alone.
     */
    fun owedToEumeter(): Int = load().let { if (it.optInt("owed-tells", 0) > 0) it.optInt("owed-count", 0) else 0 }
    fun owedSince(): Long = load().optLong("owed-since", 0L)
    /** A run brought [n] files: owed from now. */
    fun owe(n: Int) {
        if (n <= 0) return
        edit {
            val standing = if (it.optInt("owed-tells", 0) > 0) it.optInt("owed-count", 0) else 0
            it.put("owed-count", standing + n).put("owed-tells", OWED_TELLS).put("owed-since", System.currentTimeMillis())
        }
    }
    /** One more report has carried the owed count. */
    fun owedTold() { edit { val t = it.optInt("owed-tells", 0); if (t > 0) it.put("owed-tells", t - 1) } }
    /** eumeter read the folder in a run that began at [startedAt]: what was brought before that is no longer owed. */
    fun ingested(startedAt: Long) {
        edit { if (startedAt >= it.optLong("owed-since", 0L)) it.put("owed-count", 0).put("owed-tells", 0) }
    }

    /** When the timed pass last ran at all, for the run log's "late" line. */
    fun lastTickAt(): Long = load().optLong("last-tick", 0L)
    fun setLastTickAt(at: Long) { edit { it.put("last-tick", at) } }

    /** When eubooks' pass (eusync-core BooksPass) last ran beside this record. */
    fun booksAt(key: String): Long = load().optLong("booksat-${key.hashCode()}", 0L)
    fun setBooksAt(key: String, at: Long) { edit { it.put("booksat-${key.hashCode()}", at) } }

    /** When eureferences' pass (eusync-core RefsPass) last ran beside this record. */
    fun refsAt(key: String): Long = load().optLong("refsat-${key.hashCode()}", 0L)
    fun setRefsAt(key: String, at: Long) { edit { it.put("refsat-${key.hashCode()}", at) } }
    /** What eureferences wanted that a whole pass did not find in the folder: not asked for again at every look. */
    fun refsLack(key: String): String = load().optString("refslack-${key.hashCode()}")
    fun setRefsLack(key: String, what: String) { edit { it.put("refslack-${key.hashCode()}", what) } }

    /** Which room this one is, by its own record (eusync-core RoomFolder.Known); null: not asked yet. */
    fun roomIs(key: String): com.eumeter.eusync.core.RoomFolder.Known? = com.eumeter.eusync.core.RoomFolder.Known.of(load().optString("roomis-${key.hashCode()}"))
    /** The address a room was last shared through here, by its uid; null: not known. */
    fun roomHome(uid: String): String? = load().optString("roomhome-$uid").takeIf { it.isNotBlank() }
    fun setRoomIs(key: String, known: com.eumeter.eusync.core.RoomFolder.Known?) { edit { it.put("roomis-${key.hashCode()}", known?.text().orEmpty()) } }

    // When eusafe's vault was last carried whole, both ways (eusync-core VaultPass), and why it last was not.
    fun vaultAt(key: String): Long = load().optLong("vaultat-${key.hashCode()}", 0L)
    fun vaultWhy(key: String): String? = load().optString("vaultwhy-${key.hashCode()}").takeIf { it.isNotBlank() }
    fun setVault(key: String, at: Long?, why: String?) {
        edit { if (at != null) it.put("vaultat-${key.hashCode()}", at); it.put("vaultwhy-${key.hashCode()}", why ?: "") }
    }

    // When a full walk was last ATTEMPTED, whether or not it finished. A
    // walk that dies partway (Doze, a dropped connection) leaves no
    // completion stamp, and every path that asks for one — the daily
    // backstop, a declined quick exchange escalating — asked again on the
    // very next tick, fifteen minutes later, all day (Jim: "listing every
    // folder and file, constant"). RoomSync retries a walk no sooner than
    // WALK_RETRY_MS after the last attempt, hand-pressed Full check aside.
    fun lastWalkAttemptAt(key: String): Long =
        load().optLong("walkattempt-${key.hashCode()}", 0L)

    fun setLastWalkAttemptAt(key: String, at: Long) {
        edit { it.put("walkattempt-${key.hashCode()}", at) }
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
                    .put("localMd5", v.localMd5)
                    .put("localStat", v.localStat)
                    .put("statAt", v.statAt),
            )
        }
        writeAtomic(syncStateFile(key), o.toString())
    }
}
