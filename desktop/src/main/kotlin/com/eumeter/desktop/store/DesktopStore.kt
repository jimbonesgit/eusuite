package com.eumeter.desktop.store

import com.eumeter.app.domain.sync.IngestPlanner
import com.eumeter.app.domain.sync.Journal
import com.eumeter.app.domain.sync.MergeCore
import com.eumeter.app.domain.sync.SyncStamp
import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.model.lngOrNull
import com.eumeter.desktop.model.strOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardWatchEventKinds

/**
 * The desktop data layer: THE FOLDER IS THE DATABASE.
 *
 * This store makes the desktop app exactly one more sync writer
 * (SYNC_ENGINE_SPEC.md §5–§6): it reads every data.json copy plus every
 * per-writer journal, keeps the per-uid LWW winners in memory, and commits
 * edits by (1) stamping them with its own writerId + HLC stamp, (2) appending
 * them to its OWN journal file, and (3) rewriting data.json through the same
 * MergeCore retention merge the phone uses. The phone ingests the journal on
 * its next backup run; the phone's writes arrive here through the folder
 * watcher. No second database, no schema, no server.
 *
 * Conservative by design: the desktop never deletes or renames anything in
 * the folder — conflict-copy healing, projections (standing-note markdown,
 * exports, per-room mirrors) and media stay the phone's job. data.json is
 * written atomically (temp + rename) and the retention merge runs against
 * the CURRENT disk copies at every save, so a cloud write landing mid-edit
 * is never clobbered.
 *
 * Headless (no UI imports) — the same class drives the app and the JVM
 * round-trip tests.
 */
class DesktopStore(
    val folder: File,
    val writerId: String,
    /** Human-friendly name published into the folder's writers registry —
     *  mutable so a Settings rename takes effect on the next save. */
    @Volatile var deviceName: String = "",
    @Volatile var deviceNameStamp: Long = 0L,
    /** The PERSON behind this install's edits (SYNC_ENGINE_SPEC.md §10) —
     *  distinct from the device. Adoption: the main folder holds only this
     *  person's installs, so [load] converges to the smallest userUid seen
     *  there and reports it via [onUserUidAdopted] for persistence. */
    @Volatile var userUid: String = "",
    @Volatile var userName: String = "",
    @Volatile var userNameStamp: Long = 0L,
    private val onUserUidAdopted: ((String) -> Unit)? = null,
    /** ROOM MODE (SYNC_ENGINE_SPEC.md §10): this store speaks a room
     *  folder — the sole machine record of one room. Same LWW, same
     *  journals, same merge; differences: the record is kind
     *  "eumeter-room-data" v2 over RoomScope.ROOM_TABLES (plus the room's
     *  own per-participant roomLayouts), no device layouts, no
     *  passthrough arrays, no separation strip, and NO user-identity
     *  adoption (other people live in room folders). */
    val roomMode: Boolean = false,
    /**
     * Defer data.json rewrites to a background thread (debounced), keeping
     * only the journal append on the caller's thread.
     *
     * The app sets this: [save] runs on the UI thread on EVERY capture, and
     * the snapshot half of it re-reads every disk copy, walks every room
     * record, retention-merges and rewrites the whole file — hundreds of
     * milliseconds of freeze per tap on a real record, which is exactly the
     * click latency Jim kept reporting. The journal append alone already
     * makes the change durable in the folder (journals are the transport;
     * data.json is a derived snapshot), so nothing is lost if the rewrite
     * follows a beat later — a shutdown hook and [flushSnapshot] cover exit
     * and sync. Tests leave this off and keep the synchronous behaviour
     * they assert against.
     */
    private val deferSnapshots: Boolean = false,
) {

    /** Room mode: the room's uid — new captures are stamped into the room
     *  (roomUid twin + inRoomOnly), set by the caller after first load. */
    @Volatile var roomUid: String = ""

    /** The record's table set: rooms speak the room subset, PLUS the
     *  per-participant layout rows for that room (roomLayouts is not room
     *  CONTENT — it is how each person arranged the room — so it rides
     *  alongside ROOM_TABLES rather than inside it). Carrying it here is
     *  what stops a desktop save from wiping other participants' layouts. */
    private val tableKeys: List<String> =
        if (roomMode) com.eumeter.app.domain.sync.RoomScope.ROOM_TABLES + "roomLayouts"
        else TABLE_KEYS

    /** Bumped on every state change — the UI recomposes off this. */
    private val _revision = MutableStateFlow(0L)
    val revision: StateFlow<Long> get() = _revision

    /**
     * THE REVISION IS NEVER BUMPED WITH A STORE LOCK HELD.
     *
     * Setting a StateFlow resumes its collectors, and a collector's
     * dispatcher may run it INLINE on the setting thread (Compose's
     * FlushCoroutineDispatcher over an unconfined scope does — every
     * ImageComposeScene in the tests), taking that dispatcher's run lock.
     * Code running under that same run lock reads the store. So a bump made
     * while holding the store monitor is a lock-order inversion: this side
     * holds the monitor and wants the run lock, the other holds the run
     * lock and wants the monitor (the 26-minute :desktop:test hang of
     * 2026-11-16, in the note editor's save path).
     *
     * The rule: under the monitor a bump is only NOTED ([revisionOwed]);
     * it is emitted by [locked] once the outermost hold is released, on the
     * same thread, before the mutator returns — so callers still see the
     * bump synchronously. The other store locks (loadLock, snapshotLock)
     * release before their callers bump, for the same reason.
     */
    private val revisionOwed = java.util.concurrent.atomic.AtomicBoolean(false)

    /** How deep the current holder is in [locked] — guarded by the monitor. */
    private var lockDepth = 0

    private fun bumpRevision() {
        if (Thread.holdsLock(this)) revisionOwed.set(true)
        else _revision.update { it + 1 }
    }

    private fun emitOwedRevision() {
        if (!revisionOwed.getAndSet(false)) return
        if (!Thread.holdsLock(this)) { _revision.update { it + 1 }; return }
        // Still held: a caller took the monitor itself (a raw
        // synchronized(store) rather than [atomically]). The bump must
        // neither be lost nor made under the lock — hand it to a thread
        // that holds nothing.
        Thread({ _revision.update { it + 1 } }, "eumeter-revision-bump")
            .apply { isDaemon = true }.start()
    }

    /**
     * The store monitor for every path that may change rows. Re-entrant
     * like the monitor itself; the owed revision bump goes out when the
     * OUTERMOST hold ends. (Plain reads keep a bare synchronized(this):
     * they owe nothing.)
     */
    private inline fun <R> locked(block: () -> R): R {
        var outermost = false
        try {
            return synchronized(this) {
                lockDepth++
                try { block() } finally { outermost = --lockDepth == 0 }
            }
        } finally {
            if (outermost) emitOwedRevision()
        }
    }

    /**
     * Several store calls as ONE step (read the row as it is now, then
     * write it) — what callers used a raw `synchronized(store)` for. Same
     * monitor; the difference is that the revision bump waits until the
     * step is over and the monitor released (see [bumpRevision]).
     */
    fun <R> atomically(block: () -> R): R = locked { block() }

    /** The background picture of this place (BackgroundFiles): the ruling
     *  file in [folder], or null. Not part of the record's rows — a file
     *  beside them — so it has its own state and its own refresh. */
    private val _backgroundFile = MutableStateFlow<File?>(null)
    val backgroundFile: StateFlow<File?> get() = _backgroundFile
    fun refreshBackground() { _backgroundFile.value = runCatching { BackgroundFiles.current(folder) }.getOrNull() }

    /** table → (uid → row): the LWW winners, tombstones included. Includes
     *  the per-device "layouts" rows (uid = writerId) alongside the data
     *  tables — same LWW, same journaling, same snapshot write. */
    private val tables: Map<String, LinkedHashMap<String, JSONObject>> =
        tableKeys.associateWith { LinkedHashMap() }

    /** Newest parsed canonical snapshot — source of the arrays the desktop
     *  doesn't model (device layout, panel goal history). */
    private var latestSnapshot: JSONObject? = null

    private val dirty: Map<String, MutableSet<String>> =
        tableKeys.associateWith { mutableSetOf() }

    private val nextId = mutableMapOf<String, Long>()

    /** Rows in the folder that predate the sync upgrade (no uid). They are
     *  preserved on every write via the retention merge but cannot be shown
     *  or edited — the phone's first stage-1 backup upgrades them. */
    var uidlessRows: Int = 0
        private set

    @Volatile var lastLoadedAt: Long = 0L
    /** True once this process has appended to its own journal (or created
     *  it): the tail then ends on a newline by construction. */
    @Volatile private var tailKnownClean = false
        private set
    var lastSavedAt: Long = 0L

    /** When our journal last grew, and when a snapshot last reached disk.
     *  [rollJournalIfLarge] truncates only when the second is the later of
     *  the two — i.e. only when data.json already holds what it would drop. */
    @Volatile private var lastJournalAppendAt: Long = 0L
    @Volatile private var lastSnapshotAt: Long = 0L
    /** Guards the own journal's append and its roll against each other. */
    private val journalLock = Any()

    private val dataJson = File(folder, "data.json")
    private val journalDir = File(folder, Journal.DIR_NAME)

    /**
     * Where THIS RECORD's rolled journals live.
     *
     * Per record, not per machine. The archive has to sit outside the record
     * folder (anything ending .jsonl under it is treated as a journal and
     * synced — that was the 204 MB upload), but one shared directory meant
     * the main record, every room and every test folder all rolled into the
     * same place and, once the archive is read back on load, all read each
     * other's rows. A room's content reaching the main record that way is
     * exactly the leak full physical separation exists to prevent. The
     * folder's own path is the key.
     */
    private val archiveDir: File
        get() = File(
            File(configHome(), JOURNAL_ARCHIVE_DIR),
            Integer.toHexString(folder.absolutePath.hashCode()),
        )
    private val ownJournal = File(journalDir, Journal.fileNameFor(writerId))

    // ── Reading ──────────────────────────────────────────────────────────
    //
    // A FILE IS PARSED ONCE PER VERSION. data.json is ~12 MB on a real
    // record, with every writer's journal beside it, and all of it was
    // re-read and re-parsed on every load AND every snapshot. Worse, the
    // folder watcher reloaded after this process's OWN writes — the journal
    // append, then the data.json rewrite a few hundred milliseconds later —
    // so a single tap cost two complete re-parses of the record, each held
    // under the store monitor with every UI read queued behind it. That
    // was the desktop's "not snappy": not the tap, the aftermath.
    //
    // Each file's parsed form is now kept with the (length, mtime) it was
    // parsed at and reused until the file actually changes; the snapshot
    // this process writes is seeded straight from memory, so re-reading our
    // own write is free. Parsed rows are treated as immutable everywhere
    // (edits copy), which is what makes sharing them safe.
    private class ParsedFile<T>(val length: Long, val modified: Long, val value: T)
    private val recordCache = HashMap<String, ParsedFile<JSONObject>>()
    private val journalCache = HashMap<String, ParsedFile<List<Pair<String, JSONObject>>>>()
    private val cacheLock = Any()

    private fun <T> cached(
        cache: HashMap<String, ParsedFile<T>>, f: File, parse: (File) -> T?,
    ): T? {
        val key = f.absolutePath
        val len = f.length()
        val mod = f.lastModified()
        synchronized(cacheLock) { cache[key] }
            ?.let { if (it.length == len && it.modified == mod) return it.value }
        val value = runCatching { parse(f) }.getOrNull() ?: return null
        // Only a version we can vouch for is kept: a file rewritten during
        // the read is parsed again next time rather than remembered wrong.
        if (f.length() == len && f.lastModified() == mod) {
            synchronized(cacheLock) { cache[key] = ParsedFile(len, mod, value) }
        }
        return value
    }

    /** Parsed straight off a reader: a 12 MB record read as one String
     *  costs that String and its char array on top of the parse. */
    private fun parsedRecord(f: File): JSONObject? = cached(recordCache, f) { file ->
        file.bufferedReader().use { JSONObject(PooledTokener(it)) }
    }

    private fun parsedJournal(f: File): List<Pair<String, JSONObject>> =
        cached(journalCache, f) { Journal.parse(it.readText()) } ?: emptyList()

    /** Drop cache entries for files that no longer exist (merged conflict copies, rolled journals). */
    private fun pruneCaches() = synchronized(cacheLock) {
        recordCache.keys.removeIf { !File(it).isFile }
        journalCache.keys.removeIf { !File(it).isFile }
    }

    private fun parseDiskCopies(): List<Pair<File, JSONObject>> =
        (folder.listFiles() ?: emptyArray())
            .filter { it.isFile && (it.name == "data.json" || MergeCore.DATA_JSON_CONFLICT.matches(it.name)) }
            .mapNotNull { f -> parsedRecord(f)?.let { f to it } }

    /** Serialises whole loads against each other; the store monitor is
     *  taken only for the short merge-and-swap at the end. Lock order is
     *  loadLock → store monitor, never the reverse. */
    private val loadLock = Any()

    /**
     * Re-read the folder into memory.
     *
     * THE PARSE RUNS OUTSIDE THE STORE MONITOR. This used to be one
     * @Synchronized method: reading and parsing every disk copy and every
     * journal happened with the monitor held, so a load triggered by the
     * watcher stalled every rows()/entriesOf() call on the UI thread for
     * the whole parse — a visible freeze on a real record each time the
     * folder moved. Now the disk work builds a local table set with no
     * lock at all, and the monitor is taken only to fold in-flight memory
     * rows in and swap the maps. A save that lands mid-parse is not lost:
     * its rows are in memory and win the LWW inside the locked phase.
     *
     * A table whose rows the load did not change keeps its map, its row
     * list and its instances, and a load that changes nothing does not
     * bump the revision — so the UI rebuilds only when there is something
     * new to show.
     */
    fun load() {
        // Observed state, so set before any store lock is taken.
        refreshBackground()
        // The bump goes out after BOTH locks are released (see bumpRevision).
        val changed = synchronized(loadLock) { loadHoldingLock() }
        if (changed) bumpRevision()
        keepSessionEnds()
        keepSessionPauses()
    }

    /** Ended session versions this load saw (uid → the ended row) — see [keepSessionEnds]. */
    private val endedSessionsSeen = HashMap<String, JSONObject>()

    /**
     * AN END IS STICKY (core-sync SessionEnd; docs/SESSIONS_ACROSS_DEVICES.md):
     * a session ended on one device and paused on another before the end
     * arrived must stay ended. Any version this load saw ended, where the
     * winning row is not, is ended again here — a fresh write, so it
     * travels and the other devices take it.
     */
    private fun keepSessionEnds() {
        val seen = synchronized(endedSessionsSeen) { endedSessionsSeen.toMap().also { endedSessionsSeen.clear() } }
        for ((uid, ended) in seen) {
            val winner = synchronized(this) { tables[com.eumeter.desktop.model.T.SESSIONS]?.get(uid) } ?: continue
            val fixed = com.eumeter.app.domain.sync.SessionEnd.keepEnd(winner, ended) ?: continue
            editRow(com.eumeter.desktop.model.T.SESSIONS, uid) {
                put("endedAt", fixed.opt("endedAt"))
                put("pauseStartedAt", JSONObject.NULL)
                put("pausedAccumMs", fixed.optLong("pausedAccumMs"))
                if (fixed.has("pauses")) put("pauses", fixed.get("pauses"))
            }
        }
    }

    /** Every session version this load saw that holds pauses with times (uid → the rows) — see [keepSessionPauses]. */
    private val pausedSessionsSeen = HashMap<String, MutableList<JSONObject>>()

    /**
     * NO PAUSE IS LOST TO A NEWER VERSION THAT NEVER SAW IT (core-sync
     * SessionPauses.kept): a session paused here and on the phone before the
     * two met has one pause in each row, and the newer row alone would stand.
     * Where a version this load saw holds a pause the winning row does not,
     * the winner takes it — a fresh write, so it travels. A winner that holds
     * them all is left alone, so a second load writes nothing.
     */
    private fun keepSessionPauses() {
        val seen = synchronized(pausedSessionsSeen) { pausedSessionsSeen.toMap().also { pausedSessionsSeen.clear() } }
        for ((uid, versions) in seen) {
            val winner = synchronized(this) { tables[com.eumeter.desktop.model.T.SESSIONS]?.get(uid) } ?: continue
            if (winner.has("deletedAt") && !winner.isNull("deletedAt")) continue      // a discard is left to LWW
            var total = winner.optLong("pausedAccumMs")
            var pauses = winner.strOrNull("pauses")
            var moved = false
            for (v in versions) {
                val k = com.eumeter.app.domain.sync.SessionPauses.kept(
                    total, pauses, v.optLong("pausedAccumMs"), v.strOrNull("pauses"),
                    end = winner.lngOrNull("endedAt"),
                ) ?: continue
                total = k.first; pauses = k.second; moved = true
            }
            if (!moved) continue
            editRow(com.eumeter.desktop.model.T.SESSIONS, uid) {
                put("pausedAccumMs", total)
                put("pauses", pauses)
                // a pause another device ended is not in progress here
                if (com.eumeter.app.domain.sync.SessionPauses.stillPaused(lngOrNull("pauseStartedAt"), pauses) == null) put("pauseStartedAt", JSONObject.NULL)
            }
        }
    }

    /** [load] under loadLock; true when memory moved. */
    private fun loadHoldingLock(): Boolean {
        // The load's watermark is when it STARTED: a file that finished
        // being written while we were parsing is newer than what we read,
        // and must count as a change next time the watcher asks.
        val startedAt = System.currentTimeMillis()
        pruneCaches()
        val copies = parseDiskCopies()
        val diskSnapshot = copies.firstOrNull { it.first.name == "data.json" }?.second
            ?: copies.maxByOrNull { it.first.lastModified() }?.second

        // THE ARCHIVE IS READ BACK. Rolled journals stay out of the sync
        // surface (they are history, not transport) but they are still OUR
        // history: a load that skipped them treated everything rolled away
        // as though it had never been written. Merging is by uid+updatedAt,
        // so re-reading them is idempotent — a row already in data.json
        // wins or ties and nothing moves. This is the belt to the roll's
        // braces: even if a roll ever gets ahead of the snapshot again, the
        // rows come back instead of vanishing.
        // Live journals are cached (small, and re-read on every load);
        // the archive is parsed each time — it never changes, but it only
        // grows, and pinning every rolled row in memory would trade a
        // background parse for a heap that never shrinks.
        val liveJournals = (journalDir.listFiles() ?: emptyArray())
            .filter { it.isFile && it.name.endsWith(".jsonl") }
        // A PEER'S JOURNAL COMPACTED PAST WHAT WE READ = a hole; say so
        // and ask for the record (JournalGaps).
        runCatching {
            JournalGaps.check(
                surface = if (roomMode) roomUid else "home",
                journals = liveJournals.filter { Journal.writerOf(it.name) != writerId },
                parsed = ::parsedJournal,
                requestRecord = !roomMode,
            )
        }
        val journalRows = liveJournals.flatMap { f -> parsedJournal(f) }
        // THE ARCHIVE IS STREAMED, one line at a time, each row offered as
        // it is read (docs/MEMORY_2026-12.md). It used to be read whole
        // (readText) and every rolled row parsed into one list before any
        // was offered: an 82 MB archive put ~700 MB on the heap for ~25 s
        // at every start AND every reload a peer's write caused, and G1
        // kept the grown heap. Streamed, a row that loses to data.json is
        // garbage at once. Same rows, same order (after the live journals),
        // same LWW; a file that breaks mid-read keeps the rows before the
        // break instead of losing all of them.
        val archiveFiles = (archiveDir.listFiles() ?: emptyArray())
            .filter { it.isFile && it.name.endsWith(".jsonl") }

        var uidless = 0
        var maxStamp = 0L
        var sessionsMap: LinkedHashMap<String, JSONObject>? = null
        fun offer(map: LinkedHashMap<String, JSONObject>, row: JSONObject) {
            val uid = MergeCore.uidOf(row) ?: run { uidless++; return }
            maxStamp = maxOf(maxStamp, MergeCore.stampOf(row))
            if (map === sessionsMap && row.has("endedAt") && !row.isNull("endedAt")) {
                synchronized(endedSessionsSeen) { endedSessionsSeen.putIfAbsent(uid, row) }
            }
            if (map === sessionsMap && row.optString("pauses").isNotBlank()) {
                synchronized(pausedSessionsSeen) { pausedSessionsSeen.getOrPut(uid) { ArrayList(2) } += row }
            }
            val cur = map[uid]
            if (cur == null || MergeCore.newer(row, cur)) map[uid] = row
        }

        val fresh = tableKeys.associateWith { LinkedHashMap<String, JSONObject>() }
        sessionsMap = fresh[com.eumeter.desktop.model.T.SESSIONS]
        for ((_, src) in copies) {
            for (t in tableKeys) {
                val arr = src.optJSONArray(t) ?: continue
                for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { offer(fresh.getValue(t), it) }
            }
        }
        for ((t, row) in journalRows) fresh[t]?.let { offer(it, row) }
        for (f in archiveFiles) runCatching {
            f.bufferedReader().useLines { lines ->
                for (line in lines) {
                    val (t, row) = Journal.parseLine(line) ?: continue
                    fresh[t]?.let { offer(it, row) }
                }
            }
        }

        var changed = false
        synchronized(this) {
            if (diskSnapshot != null) latestSnapshot = diskSnapshot

            // User-identity convergence: every userUid in the MAIN folder's
            // writers registry is this same person — settle on the smallest.
            // (Room folders never run this; other people live there.)
            if (!roomMode && userUid.isNotBlank()) {
                latestSnapshot?.optJSONArray("writers")?.let { arr ->
                    var minUid = userUid
                    for (i in 0 until arr.length()) {
                        val uu = (arr.optJSONObject(i)?.opt("userUid") as? String)
                            ?.takeIf { it.isNotBlank() } ?: continue
                        if (uu < minUid) minUid = uu
                    }
                    if (minUid != userUid) {
                        userUid = minUid
                        onUserUidAdopted?.invoke(minUid)
                    }
                }
            }

            // In-flight local edits can never be lost by a refresh: LWW them in.
            for ((t, map) in tables) for ((_, row) in map) offer(fresh.getValue(t), row)

            for (t in tableKeys) {
                val map = tables.getValue(t)
                val next = fresh.getValue(t)
                // Memory rows were offered into `next`, so it is a superset:
                // the table moved only if a row is new or newer than ours.
                var moved = next.size != map.size
                if (!moved) {
                    for ((uid, row) in next) {
                        val cur = map[uid]
                        if (cur == null || MergeCore.newer(row, cur)) { moved = true; break }
                    }
                }
                if (!moved) continue
                map.clear()
                map.putAll(next)
                rowCache.remove(t)
                if (t == T.ENTRIES) entriesIndex = null
                nextId[t] = (map.values.maxOfOrNull {
                    (it.opt("id") as? Number)?.toLong() ?: 0L
                } ?: 0L) + 1
                changed = true
            }
            // ONE COPY OF EACH ROW (docs/MEMORY_2026-12.md). A peer's rewrite
            // of data.json that changed nothing (eusync bringing the record
            // back) leaves the tables holding the rows they had while the
            // parse cache and latestSnapshot hold the new parse: the whole
            // record twice, for as long as the app ran. Where the cached
            // parse has the very version the table holds (same uid, same
            // stamp), it is pointed at the table's instance and its own
            // duplicate goes. Same version = same row; nothing read changes.
            for ((_, src) in copies) {
                for (t in tableKeys) {
                    val arr = src.optJSONArray(t) ?: continue
                    val map = tables[t] ?: continue
                    for (i in 0 until arr.length()) {
                        val row = arr.optJSONObject(i) ?: continue
                        val uid = MergeCore.uidOf(row) ?: continue
                        val held = map[uid] ?: continue
                        if (held !== row && MergeCore.stampOf(held) == MergeCore.stampOf(row) && MergeCore.writerOf(held) == MergeCore.writerOf(row)) arr.put(i, held)
                    }
                }
            }
            uidlessRows = uidless
            SyncStamp.observe(maxStamp)
            lastLoadedAt = startedAt
        }
        return changed
    }

    // ── Queries (UI reads) ───────────────────────────────────────────────

    /**
     * ONE LIST PER TABLE PER CHANGE. rows() copied the whole table into a
     * fresh list on every call, and the screens call it from inside
     * composable bodies — the standing list, the home grid, the metric
     * lookups — dozens of times per frame on a big record. The copy is now
     * made once and handed out until the table changes; every write path
     * drops it. The lists are immutable snapshots, so a caller holding one
     * across a write simply sees the old rows, exactly as before.
     */
    private val rowCache = HashMap<String, List<JSONObject>>()

    fun rows(table: String): List<JSONObject> = synchronized(this) {
        rowCache.getOrPut(table) { tables[table]?.values?.toList() ?: emptyList() }
    }

    /**
     * ENTRIES BY METRIC, indexed once per change. The entries table is the
     * big one (every tap, every note version, every reset — tens of
     * thousands of rows on a real record), and the note editor, the to-do
     * pane, the backfill dialog and every autosave each walked ALL of it
     * to find one metric's rows — on the UI thread, on every open, on
     * every 2-second autosave. Built lazily from the cached row list and
     * dropped with it, so it costs one pass per actual change.
     *
     * Live rows only (tombstones excluded), which is what every caller
     * filtered for anyway; [rows] still has everything.
     */
    private var entriesIndex: Map<String, List<JSONObject>>? = null

    fun entriesOf(metricUid: String): List<JSONObject> = synchronized(this) {
        val idx = entriesIndex ?: rows(com.eumeter.desktop.model.T.ENTRIES).asSequence()
            .filter { it.isNull("deletedAt") || !it.has("deletedAt") }
            .groupBy { it.optString("metricUid") }
            .also { entriesIndex = it }
        idx[metricUid].orEmpty()
    }

    fun row(table: String, uid: String): JSONObject? = synchronized(this) {
        tables[table]?.get(uid)?.let { JSONObject(it.toString()) }
    }

    fun counts(): Map<String, Int> = synchronized(this) {
        tables.mapValues { (_, m) -> m.size }
    }

    /** writerId → display name ("userName · deviceName" when the person is
     *  known), from the folder's writers registry. */
    fun knownWriterNames(): Map<String, String> = synchronized(this) {
        val out = mutableMapOf<String, String>()
        val arr = latestSnapshot?.optJSONArray("writers") ?: return out
        for (i in 0 until arr.length()) {
            val row = arr.optJSONObject(i) ?: continue
            val id = (row.opt("writerId") as? String)?.takeIf { it.isNotBlank() } ?: continue
            val device = (row.opt("name") as? String)?.takeIf { it.isNotBlank() }
            val user = (row.opt("userName") as? String)?.takeIf { it.isNotBlank() }
            val display = when {
                user != null && device != null && user != device -> "$user · $device"
                user != null -> user
                else -> device
            } ?: continue
            out[id] = display
        }
        out
    }

    fun displayNameFor(writer: String?): String = when {
        writer.isNullOrBlank() -> "another device"
        writer == writerId -> "this device"
        else -> knownWriterNames()[writer] ?: "another device"
    }

    // ── Editing (every mutation goes through here) ───────────────────────

    fun newRow(table: String, build: JSONObject.() -> Unit): JSONObject = locked {
        val id = nextId.getOrDefault(table, 1L)
        nextId[table] = id + 1
        val row = JSONObject()
            .put("id", id)
            .put("uid", SyncStamp.newUid())
            .put("updatedAt", SyncStamp.now())
            .put("writerId", writerId)
        row.build()
        // Room mode: captures recorded here BELONG to the room, period —
        // applied AFTER build() because the general-mode builders set
        // inRoomOnly=false as their default, which is not a room decision.
        // (A desktop "both"-scope option would be an explicit param here.)
        if (roomMode && roomUid.isNotBlank() && table in ROOM_CAPTURE_TABLES) {
            row.put("roomUid", roomUid)
            row.put("inRoomOnly", true)
        }
        tables.getValue(table)[row.getString("uid")] = row
        rowCache.remove(table); if (table == com.eumeter.desktop.model.T.ENTRIES) entriesIndex = null
        dirty.getValue(table) += row.getString("uid")
        save()
        return row
    }

    fun editRow(table: String, uid: String, mutate: JSONObject.() -> Unit): Boolean = locked {
        val cur = tables[table]?.get(uid) ?: return false
        val copy = JSONObject(cur.toString())
        copy.mutate()
        copy.put("updatedAt", SyncStamp.now())
        copy.put("writerId", writerId)
        tables.getValue(table)[uid] = copy
        rowCache.remove(table); if (table == com.eumeter.desktop.model.T.ENTRIES) entriesIndex = null
        dirty.getValue(table) += uid
        save()
        return true
    }

    fun tombstone(table: String, uid: String): Boolean =
        editRow(table, uid) { put("deletedAt", System.currentTimeMillis()) }

    /**
     * Every table that records who wrote a row — the phone's
     * PurgeWriterUseCase.tables, one for one.
     *
     * Deliberately explicit rather than derived: a table added later should
     * make someone decide whether purging it is right, not be swept in
     * silently. Child rows (questions, answers, survey versions, goal
     * history) are absent for the phone's reason — they belong to a parent
     * and go with it; an orphaned answer whose response is gone is already
     * invisible. Sync history is absent because it is the log OF the
     * syncing, and erasing the evidence that a device ever wrote would make
     * the purge itself unauditable.
     */
    private val purgeableTables = listOf(
        T.PULSES, T.NOTES, T.HUES, T.AUDIO,
        T.METRICS, T.ENTRIES, T.TAGS,
        T.SURVEYS, T.RESPONSES,
        T.ANNOTATIONS, T.ROOMS, T.DRAWERS,
    )

    /** How many live rows [writerId] wrote, per table. Empty = nothing. */
    fun purgePreview(writerId: String): Map<String, Int> {
        if (writerId.isBlank()) return emptyMap()
        val out = LinkedHashMap<String, Int>()
        for (t in purgeableTables) {
            val n = rows(t).count { it.isLive && it.optString("writerId") == writerId }
            if (n > 0) out[t] = n
        }
        return out
    }

    /**
     * REMOVE EVERYTHING ONE DEVICE WROTE — the phone's PurgeWriterUseCase.
     *
     * TOMBSTONES, NOT DELETES. Each affected row gets `deletedAt` set and
     * its `updatedAt` bumped, which is precisely how an ordinary deletion
     * travels: every other device sees a newer version of that row saying
     * "gone" and follows. A hard delete would do the opposite — the row
     * would simply be missing here, and the next sync would helpfully
     * restore it from whichever device still had it.
     *
     * Returns the per-table counts actually affected.
     */
    fun purgeWriter(writerId: String): Map<String, Int> {
        if (writerId.isBlank()) return emptyMap()
        // A device must never purge ITSELF: that is not recovery, it is
        // erasing your own record, and no confirmation on the way in makes
        // that the thing the user meant.
        if (writerId == this.writerId) return emptyMap()
        val out = LinkedHashMap<String, Int>()
        for (t in purgeableTables) {
            val victims = rows(t)
                .filter { it.isLive && it.optString("writerId") == writerId }
                .mapNotNull { it.strOrNull("uid") }
            var n = 0
            for (uid in victims) {
                // editRow stamps writerId with OURS, which is right: this
                // device authored the deletion, and the tombstone must
                // carry an author that is still trusted.
                if (editRow(t, uid) { put("deletedAt", System.currentTimeMillis()) }) n++
            }
            if (n > 0) out[t] = n
        }
        return out
    }

    // ── Tag vocabulary ───────────────────────────────────────────────────
    //
    // The phone's TagRepositoryImpl, against the folder instead of Room.
    // Tags are an ordinary synced table (`tags`, uid-keyed like every other),
    // so add / rename / delete go through newRow / editRow / tombstone.
    //
    // These do EXACTLY what the phone's do and nothing more. In particular a
    // rename touches only the tag row: entries keep the tag text they were
    // written with, which is the phone's behaviour and what its delete
    // dialog already promises about deletion.

    /** The tag vocabulary, ordered as the phone orders it (name COLLATE NOCASE). */
    fun tags(): List<String> = synchronized(this) {
        liveTagRows().map { it.optString("name") }
            .sortedWith(String.CASE_INSENSITIVE_ORDER)
    }

    private fun liveTagRows(): List<JSONObject> =
        rows(T.TAGS).filter { it.isLive && it.optString("name").isNotBlank() }

    private fun tagRowNamed(name: String): JSONObject? =
        liveTagRows().firstOrNull { it.optString("name").equals(name.trim(), ignoreCase = true) }

    /** The phone's TagRepositoryImpl.insert. */
    fun addTag(name: String): Boolean {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return false
        locked {
            if (tagRowNamed(trimmed) != null) return false
            // A name the user previously DELETED comes back by lifting its
            // tombstone rather than as a second row, so the two devices do
            // not end up holding one tag under two identities.
            val buried = rows(T.TAGS).firstOrNull {
                !it.isLive && it.optString("name").equals(trimmed, ignoreCase = true)
            }
            if (buried != null) {
                editRow(T.TAGS, buried.optString("uid")) {
                    put("deletedAt", JSONObject.NULL)
                    put("name", trimmed)
                }
                return true
            }
        }
        newRow(T.TAGS) { put("name", trimmed) }
        return true
    }

    /** The phone's TagRepositoryImpl.deleteByName. Entries that carry the
     *  tag KEEP their text — what the phone's delete dialog promises. */
    fun deleteTag(name: String): Boolean {
        val row = synchronized(this) { tagRowNamed(name) } ?: return false
        return tombstone(T.TAGS, row.optString("uid"))
    }

    /** The phone's TagRepositoryImpl.rename: the tag ROW is renamed, keeping
     *  its uid, so the other device sees one tag whose name changed. */
    fun renameTag(oldName: String, newName: String): Boolean {
        val to = newName.trim()
        if (to.isEmpty()) return false
        val row = synchronized(this) { tagRowNamed(oldName) } ?: return false
        if (row.optString("name") == to) return false
        return editRow(T.TAGS, row.optString("uid")) { put("name", to) }
    }


    // ── Writing ──────────────────────────────────────────────────────────

    /**
     * BULK WRITES — one journal append for the whole operation.
     *
     * [save] appends the CURRENT STATE OF EVERY DIRTY ROW, and the layout
     * row is one JSON blob holding every panel. So a loop that adds N
     * panels one at a time writes the whole layout N times: importing a
     * 525-note vault appended ~95 KB × 615 = 59 MB to the journal in about
     * a minute (2026-09-10). The journal is the sync transport, so that
     * became a 200 MB upload and a phone that spent minutes ingesting it —
     * with nothing anywhere saying so.
     *
     * Inside [bulk] the per-write saves are suppressed; the dirty set
     * accumulates and ONE save runs at the end. Re-entrant: nested bulk
     * blocks join the outermost one.
     */
    private var bulkDepth = 0

    fun <T> bulk(block: () -> T): T {
        synchronized(this) { bulkDepth++ }
        return try {
            block()
        } finally {
            val flush = synchronized(this) { --bulkDepth == 0 }
            if (flush) save()
        }
    }

    fun save(): Unit = locked { saveHoldingMonitor() }

    private fun saveHoldingMonitor() {
        // Inside a bulk block the caller owns the flush — keep collecting.
        if (bulkDepth > 0) return
        // 1. Own journal: append the full current state of every dirty row.
        //    Single writer per file — append is race-free by construction.
        val lines = StringBuilder()
        for ((t, uids) in dirty) {
            for (uid in uids) tables.getValue(t)[uid]?.let {
                lines.append(Journal.line(t, it)).append('\n')
            }
        }
        if (lines.isNotEmpty()) {
            if (!journalDir.isDirectory) journalDir.mkdirs()
            if (!ownJournal.exists()) {
                ownJournal.writeText(Journal.headerLine(writerId) + "\n")
                tailKnownClean = true
            }
            // TAIL GUARD: a crash mid-append leaves a partial last line, and
            // the next append glued onto it — Journal.parse then dropped
            // both that row and the first one written after the crash.
            // Start on a fresh line whenever the file does not end on one.
            // PROBED ONCE: after our own append the tail is known to end on
            // a newline (every line written here does), so the open/seek/
            // read is paid on the first save of the process, not on every
            // keystroke's autosave.
            val endsOnNewline = tailKnownClean || runCatching {
                val len = ownJournal.length()
                if (len == 0L) true else java.io.RandomAccessFile(ownJournal, "r").use { raf ->
                    raf.seek(len - 1); raf.read() == '\n'.code
                }
            }.getOrDefault(true)
            synchronized(journalLock) {
                ownJournal.appendText((if (endsOnNewline) "" else "\n") + lines.toString())
                tailKnownClean = true
                lastJournalAppendAt = System.currentTimeMillis()
            }
            rollJournalIfLarge()
        }
        dirty.values.forEach { it.clear() }
        lastSavedAt = System.currentTimeMillis()
        // The UI repaints off THIS bump — before any snapshot work, so a
        // capture's feedback never waits on the file rewrite. Noted here,
        // emitted the moment the monitor is released (see bumpRevision):
        // in the app the snapshot below is only SCHEDULED, so the bump
        // still goes out ahead of it.
        bumpRevision()

        // 2. Snapshot: deferred to the writer thread in the app (the whole
        //    point — see deferSnapshots), inline everywhere else.
        if (deferSnapshots) scheduleSnapshot() else writeSnapshot()

        // AND HAND IT TO EUSYNC, shortly. Writing the journal only puts
        // the change in the folder ON THIS MACHINE; something still has to
        // carry it — the same lesson as the phone's push-on-capture.
        if (lines.isNotEmpty()) runCatching { EusyncCall.pokeSoon() }
    }

    /**
     * ROLL THE JOURNAL when it gets big — the phone has done this since
     * the beginning (BackupUseCase, 128 KB); the desktop never did, and on
     * 2026-09-10 its journal reached 65 MB with a 204 MB archive beside
     * it. The journal is the sync transport and it only ever grows, so an
     * unrolled desktop journal is re-uploaded whole on every change and
     * re-ingested whole by the phone — minutes of freeze per pass, with
     * no symptom anywhere until a device became unusable.
     *
     * Rolling is safe because the rows are already in data.json and the
     * merge is by uid + updatedAt: a peer that has ingested them skips
     * them by watermark, and one that has not reads them from the archive.
     * The archive stays OUT of the sync surface — it is history, not
     * transport, and syncing it is what made the upload 200 MB.
     */
    private fun rollJournalIfLarge(): Unit = synchronized(journalLock) {
        runCatching {
            retireSealedSegments()
            if (ownJournal.length() < JOURNAL_ROLL_BYTES) return
            // ONLY ONCE THE SNAPSHOT HOLDS THEM — this device's own belt:
            // load() reads the archive and the segments, but a seal that
            // races a deferred snapshot costs nothing to defer by one save.
            if (lastSnapshotAt < lastJournalAppendAt) return
            // SEAL, DON'T COMPACT (Jim, 2026-10-28). The rows go whole
            // into a segment BESIDE the live file — journal/<writer>.<stamp>
            // .jsonl, sealed, uploaded once by eusync's quick pass like any
            // journal file, read by every peer like any journal file — and
            // the live file restarts at that watermark (Journal.seal). The
            // old roll archived the rows locally and replaced the folder
            // copy; a peer that had not pulled yet got a hole (the phone's
            // did exactly this on 2026-10-27). A segment is retired only
            // once a CARRIED snapshot holds its rows (retireSealedSegments).
            val text = ownJournal.readText()
            val (segment, live) = Journal.seal(text, writerId) ?: return
            val name = Journal.segmentName(writerId, Journal.maxStamp(text))
            // The local archive stays as this machine's own history, outside
            // the sync surface (load() reads it back).
            // Each of the three whole or not at all (written beside, flushed, moved over): a kill or a power cut
            // mid-way used to be able to leave half a segment for eusync to carry, or half a live journal.
            com.eumeter.common.SafeFile.writeText(File(archiveDir.apply { mkdirs() }, name), segment)
            com.eumeter.common.SafeFile.writeText(File(journalDir, name), segment)
            com.eumeter.common.SafeFile.writeText(ownJournal, live)
        }
    }

    @Volatile private var lastRetireAt = 0L

    /** Sealed segments of ours that a snapshot eusync has CARRIED already
     *  holds (EusyncCarried.carriedSnapshotMtime) leave the folder; the
     *  carriers propagate the deletion. Looked at every few minutes, not
     *  on every save — the carrier's state file is not small. */
    private fun retireSealedSegments() {
        val now = System.currentTimeMillis()
        if (now - lastRetireAt < RETIRE_INTERVAL_MS) return
        lastRetireAt = now
        val carried = EusyncCarried.carriedSnapshotMtime() ?: return
        val keepAfter = carried - JOURNAL_ROLL_CARRY_MARGIN_MS
        (journalDir.listFiles() ?: emptyArray()).forEach { f ->
            val stamp = Journal.segmentStamp(f.name, writerId) ?: return@forEach
            if (stamp <= keepAfter) f.delete()
        }
    }

    /** Background snapshot machinery — see [deferSnapshots]. One daemon
     *  thread, one pending flag: a burst of taps becomes one rewrite. */
    private val snapshotWriter = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "eumeter-snapshot-writer").apply { isDaemon = true }
    }
    private val snapshotPending = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Serializes [writeSnapshot] runs (a flush can race the writer thread).
     *  Lock order is snapshotLock → store monitor, never the reverse: no
     *  monitor-holding method may call into the snapshot path except save(),
     *  which only does so in the inline (non-deferred) mode where no writer
     *  thread exists to contend with. */
    private val snapshotLock = Any()

    init {
        if (deferSnapshots) {
            // Closing the window is the desktop's ON_PAUSE: whatever rewrite
            // is still pending must land before the JVM goes.
            Runtime.getRuntime().addShutdownHook(
                Thread({ runCatching { writeSnapshot() } }, "eumeter-snapshot-flush"),
            )
        }
    }

    private fun scheduleSnapshot() {
        if (!snapshotPending.compareAndSet(false, true)) return
        snapshotWriter.execute {
            // Debounce: let the burst finish, write once.
            Thread.sleep(SNAPSHOT_DEBOUNCE_MS)
            snapshotPending.set(false)
            runCatching { writeSnapshot() }
        }
    }

    /** Write data.json NOW — before a sync carry, and on exit. Safe to call
     *  redundantly; a concurrent scheduled write just rewrites after it. */
    fun flushSnapshot() {
        writeSnapshot()
    }

    /**
     * The snapshot half of save(): fresh from memory, retention-merged
     * against every CURRENT disk copy, then written atomically. Memory is
     * read and re-absorbed under the store monitor; the disk reads, merge,
     * separation strip and file write run outside it, so captures on the
     * UI thread never wait on this.
     */
    private fun writeSnapshot() {
        // Bumped after snapshotLock is released (see bumpRevision).
        val absorbed = synchronized(snapshotLock) { writeSnapshotHoldingLock() }
        if (absorbed) bumpRevision()
    }

    /** [writeSnapshot] under snapshotLock; true when the merge brought
     *  something newer into memory. */
    private fun writeSnapshotHoldingLock(): Boolean {
        val fresh = JSONObject()
            .put("version", if (roomMode) 2 else 1)
            .put("exportedAt", System.currentTimeMillis())
        if (roomMode) fresh.put("kind", "eumeter-room-data")
        // Memory is read under the store monitor — briefly, rows only; the
        // heavy work below runs lock-free on the local `fresh`.
        // WHEN memory was captured: every journal line appended before this
        // moment is in this snapshot, which is what makes a roll safe.
        var capturedAt = 0L
        synchronized(this) {
            capturedAt = System.currentTimeMillis()
            for (t in tableKeys) {
                val arr = JSONArray()
                tables.getValue(t).values.forEach { arr.put(it) }
                fresh.put(t, arr)
            }
            if (!roomMode) {
                // roomLayouts too: the phone writes that array into the
                // main record, and a rewrite without it deleted it on every
                // desktop save — perpetual churn (desktop push, phone re-add).
                // A COPY of each array, not the instance: the previous
                // snapshot is now also the cached parse of data.json (see
                // the parse cache), so aliasing its arrays into `fresh`
                // would have the retention merge below appending to the
                // very "old" array it is reading.
                for (k in listOf("panels", "panelMetrics", "panelGoalExprHistory", "roomLayouts")) {
                    val src = latestSnapshot?.optJSONArray(k)
                    fresh.put(k, JSONArray().also { out ->
                        if (src != null) for (i in 0 until src.length()) out.put(src.opt(i))
                    })
                }
            }
        }
        // Writers registry: this device's row only — the merge unions the
        // others and LWW settles renames. Stamp changes only on rename.
        fresh.put("writers", JSONArray().also { arr ->
            if (deviceName.isNotBlank()) {
                arr.put(
                    JSONObject()
                        .put("uid", writerId)
                        .put("writerId", writerId)
                        .put("name", deviceName)
                        .apply {
                            if (userUid.isNotBlank()) put("userUid", userUid)
                            if (userName.isNotBlank()) put("userName", userName)
                            put("userNameUpdatedAt", userNameStamp)
                        }
                        .put("updatedAt", maxOf(deviceNameStamp, userNameStamp)),
                )
            }
        })
        // A data.json that is on disk but does not parse is a write in
        // progress (eusync rewrites it in place) — merging against nothing
        // and replacing the path would drop rows only that copy held. Leave
        // this snapshot for the next save; the journal already has ours.
        val copies = parseDiskCopies()
        if (dataJson.isFile && dataJson.length() > 0L && copies.none { it.first.name == "data.json" }) {
            if (deferSnapshots) scheduleSnapshot()
            return false
        }
        MergeCore.mergeRetainedEntries(fresh, copies.map { it.second })
        // FULL PHYSICAL SEPARATION (SYNC_ENGINE_SPEC.md §10): a room's sole
        // machine record is its room folder — room content is stripped from
        // the main record here exactly as the phone does it, using the room
        // records already in the folder as the closures. Without this, rows
        // re-learned from historical journal lines would ping-pong back into
        // data.json forever after the phone strips them. Desktop-authored
        // room edits still reach the phone through this writer's JOURNAL
        // (transport), never the main record.
        if (!roomMode) runCatching {
            // Rooms NEST (`rooms/A/rooms/B`), so every level must be found:
            // a nested room's record missing from this list would leave its
            // content in the personal record — exactly the leak separation
            // exists to prevent.
            fun collectRoomRecords(dir: File, depth: Int): List<JSONObject> {
                if (depth > 8) return emptyList()
                return (dir.listFiles() ?: emptyArray()).filter { it.isDirectory }
                    .flatMap { d ->
                        val own = File(d, "data.json").takeIf { it.isFile }
                            ?.let { parsedRecord(it) }
                            ?.takeIf { it.optString("kind") == "eumeter-room-data" }
                        val nested = File(d, "rooms").takeIf { it.isDirectory }
                            ?.let { collectRoomRecords(it, depth + 1) }.orEmpty()
                        listOfNotNull(own) + nested
                    }
            }
            val roomRecords = collectRoomRecords(File(folder, "rooms"), 1)
                // An UNSHARED room may explicitly opt into the personal
                // record ("personalRecord" in its config); a shared mark
                // always overrides — separation is the trust guarantee.
                .filter { rec ->
                    val cfg = runCatching {
                        JSONObject(
                            rec.optJSONArray("rooms")?.optJSONObject(0)
                                ?.optString("config").orEmpty().ifBlank { "{}" },
                        )
                    }.getOrDefault(JSONObject())
                    !(cfg.optBoolean("personalRecord") && !cfg.optBoolean("sharedLive"))
                }
            val foreignWriters = buildSet {
                val arr = fresh.optJSONArray("writers")
                if (arr != null && userUid.isNotBlank()) {
                    for (i in 0 until arr.length()) {
                        val row = arr.optJSONObject(i) ?: continue
                        val w = (row.opt("writerId") as? String)?.takeIf { it.isNotBlank() }
                            ?: continue
                        val uu = (row.opt("userUid") as? String)?.takeIf { it.isNotBlank() }
                            ?: continue
                        if (uu != userUid) add(w)
                    }
                }
            }
            if (roomRecords.isNotEmpty() || foreignWriters.isNotEmpty()) {
                com.eumeter.app.domain.sync.RoomScope
                    .stripRoomScope(fresh, roomRecords, emptySet(), foreignWriters)
            }
        }
        val marks = JSONObject()
        for (t in MergeCore.MERGE_IDENTITY.keys) {
            val arr = fresh.optJSONArray(t) ?: continue
            for (i in 0 until arr.length()) {
                val row = arr.optJSONObject(i) ?: continue
                val w = row.strOrNullLocal("writerId") ?: continue
                val s = MergeCore.stampOf(row)
                if (s > marks.optLong(w, 0L)) marks.put(w, s)
            }
        }
        fresh.put("journalWatermarks", marks)

        val tmp = File.createTempFile("data-", ".json.tmp", folder)
        // Streamed: toString(2) materialised the whole record as one String
        // (and writeText encoded a second copy) — tens of MB of garbage per
        // snapshot on a real record, and the GC pauses that come with it
        // land on every thread, the UI's included.
        tmp.bufferedWriter().use { fresh.write(it, 2, 0) }
        // Read off the temp file BEFORE the move: a rename keeps both, and
        // reading them from data.json afterwards could pick up a peer's
        // write that landed in between and mistake it for our own.
        val writtenLength = tmp.length()
        val writtenModified = tmp.lastModified()
        runCatching {
            Files.move(tmp.toPath(), dataJson.toPath(),
                StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        }.recoverCatching {
            Files.move(tmp.toPath(), dataJson.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }.onSuccess {
            // data.json now holds everything memory held when it was
            // captured — the journal may be rolled up to then. The roll was
            // only ever attempted from save(), right after an append, when
            // this was always older: it never ran, and the desktop journal
            // grew without bound (10.9 MB by 2026-09-26). Roll here, where
            // the snapshot has just landed.
            lastSnapshotAt = capturedAt
            // What is on disk is exactly `fresh`: remember it as the parse
            // of this version so nobody re-reads 12 MB to learn what we
            // just wrote, and remember its stat so the watcher can tell our
            // own write from a peer's.
            ownSnapshotLength = writtenLength
            ownSnapshotModified = writtenModified
            synchronized(cacheLock) {
                recordCache[dataJson.absolutePath] = ParsedFile(writtenLength, writtenModified, fresh)
            }
            // THE MERGED COPIES GO. Every `data.conflict-N.json` parsed
            // above is now folded into the file just written, exactly as
            // the phone's backup does (BackupUseCase) — the desktop merged
            // them on every save but never deleted one, so eusync's
            // Conflicts screen listed "two copies of the record" for good
            // on any folder the phone did not also hold (Jim). Only the
            // copies THIS write consumed, and only after the move landed.
            copies.filter { it.first.name != "data.json" }.forEach { (f, _) ->
                runCatching { f.delete() }
            }
            rollJournalIfLarge()
        }

        // The merge may have preferred a newer disk version of some row —
        // absorb the merged result so memory and file agree. LWW-guarded,
        // so a row captured while this snapshot was being written is never
        // regressed to the older copy the snapshot holds.
        var absorbed = false
        synchronized(this) {
            latestSnapshot = fresh
            for (t in tableKeys) {
                val arr = fresh.optJSONArray(t) ?: continue
                val map = tables.getValue(t)
                for (i in 0 until arr.length()) {
                    val row = arr.optJSONObject(i) ?: continue
                    val uid = MergeCore.uidOf(row) ?: continue
                    val cur = map[uid]
                    if (cur == null || MergeCore.newer(row, cur)) {
                        map[uid] = row
                        // Only a table that actually moved loses its row
                        // list: the lists' identity is what tells the
                        // adapters (RowsMemo) they can keep their models,
                        // and dropping every table here on every snapshot
                        // made each capture rebuild the whole record's
                        // entries on its next repaint.
                        rowCache.remove(t)
                        if (t == T.ENTRIES) entriesIndex = null
                        absorbed = true
                    }
                }
            }
        }
        // Repaint only when the merge actually brought something newer in —
        // in the common capture case memory already holds the newest rows,
        // and a second revision bump would just rebuild every panel again.
        return absorbed
    }

    private fun JSONObject.strOrNullLocal(k: String): String? =
        if (has(k) && !isNull(k)) (opt(k) as? String)?.takeIf { it.isNotBlank() } else null

    // ── Folder watching ──────────────────────────────────────────────────

    /** The stat of the data.json THIS process last wrote (see writeSnapshot). */
    @Volatile private var ownSnapshotLength = -1L
    @Volatile private var ownSnapshotModified = -1L

    /**
     * Has anything OTHER THAN THIS PROCESS'S OWN WRITES touched the folder
     * since [since]? Our own journal is known by name; our own snapshot by
     * the stat recorded when it was moved into place. Everything else —
     * a peer's journal, a data.json eusync replaced, a conflict copy — is
     * a reason to load. Stats only, so it is free to ask when quiet.
     *
     * Skipping our own writes is safe because memory is always a superset
     * of what we wrote: save() puts rows in memory before the journal, and
     * writeSnapshot absorbs every newer disk row it merged before moving
     * the file. There is nothing in either file this process has not seen.
     */
    private fun foreignChangeSince(since: Long): Boolean {
        if (dataJson.isFile) {
            val mod = dataJson.lastModified()
            val own = mod == ownSnapshotModified && dataJson.length() == ownSnapshotLength
            if (mod >= since && !own) return true
        }
        val conflictCopy = (folder.listFiles() ?: emptyArray()).any {
            it.isFile && MergeCore.DATA_JSON_CONFLICT.matches(it.name) && it.lastModified() >= since
        }
        if (conflictCopy) return true
        return (journalDir.listFiles() ?: emptyArray()).any {
            it.isFile && it.name.endsWith(".jsonl") && it.name != ownJournal.name && it.lastModified() >= since
        }
    }

    /** Re-read the folder if another writer has changed it since the last
     *  load — a stat of the record and its journals, nothing more when quiet. */
    fun reloadIfChanged() {
        val since = lastLoadedAt
        if (since == 0L) return
        if (foreignChangeSince(since)) load()
    }

    fun startWatching() {
        val thread = Thread({
            runCatching {
                val ws = FileSystems.getDefault().newWatchService()
                folder.toPath().register(
                    ws,
                    StandardWatchEventKinds.ENTRY_CREATE,
                    StandardWatchEventKinds.ENTRY_MODIFY,
                )
                runCatching {
                    journalDir.mkdirs()
                    journalDir.toPath().register(
                        ws,
                        StandardWatchEventKinds.ENTRY_CREATE,
                        StandardWatchEventKinds.ENTRY_MODIFY,
                    )
                }
                while (true) {
                    val key = ws.take()
                    // Each turn guarded on its own: one exception used to
                    // end the thread, and the folder went unwatched for
                    // the rest of the session. An OVERFLOW (context null)
                    // means events were dropped — treat it as relevant.
                    runCatching {
                        var overflow = false
                        val events = key.pollEvents()
                        // A picture landing (eusync, or another participant's
                        // choice) is not a record change: no load, just the
                        // backdrop.
                        if (events.any { (it.context()?.toString() ?: "").startsWith(com.eumeter.app.domain.sync.BackgroundFormat.PREFIX) }) {
                            refreshBackground()
                        }
                        val relevant = events.any { ev ->
                            if (ev.kind() == StandardWatchEventKinds.OVERFLOW) { overflow = true; return@any true }
                            val name = ev.context()?.toString() ?: ""
                            name.startsWith("data") && name.endsWith(".json") || name.endsWith(".jsonl")
                        }
                        key.reset()
                        if (relevant) {
                            // Debounce bursts (sync clients write in flurries).
                            Thread.sleep(700)
                            // OUR OWN WRITES ARE NOT NEWS. Every save
                            // appends our journal and, a beat later,
                            // rewrites data.json; both raise events here,
                            // and reloading on them re-parsed the whole
                            // record twice per tap. Only another writer's
                            // change is worth a load.
                            if (overflow || foreignChangeSince(lastLoadedAt)) runCatching { load() }
                        }
                    }
                }
            }
        }, "eumeter-folder-watch")
        thread.isDaemon = true
        thread.start()
    }

    // ── Layouts (SYNC_ENGINE_SPEC.md §7) ─────────────────────────────────

    /** This device's own layout row, if it has adopted/diverged one. */
    fun ownLayout(): JSONObject? = row("layouts", writerId)

    /** Other devices' layout rows, newest first — the adoption menu. */
    fun otherLayouts(): List<JSONObject> = rows("layouts")
        .filter { it.optString("writerId") != writerId }
        .sortedByDescending { MergeCore.stampOf(it) }

    // ── Room layouts (per participant, per room) ─────────────────────────
    // The same offer-never-impose rule as the home grid, one level in: a
    // shared room can hold MANY people's arrangements of its interior.

    /** This device's own arrangement of the open room, if it has one. */
    fun ownRoomLayout(): JSONObject? =
        rows("roomLayouts").firstOrNull {
            it.optString("writerId") == writerId && it.optString("roomUid") == roomUid
        }

    /** Everyone else's arrangements of THIS room, newest first. */
    fun otherRoomLayouts(): List<JSONObject> = rows("roomLayouts")
        .filter { it.optString("roomUid") == roomUid && it.optString("writerId") != writerId }
        .sortedByDescending { MergeCore.stampOf(it) }

    /**
     * Take a copy of [source] as this device's arrangement of the open
     * room. A one-time copy under our own identity, exactly like
     * [adoptLayout] — from here the two drift apart, which is a fine way
     * for two people to use one shared room differently.
     */
    fun adoptRoomLayout(source: JSONObject): Unit = locked {
        if (roomUid.isBlank()) return
        val own = JSONObject(source.toString())
        val key = "$writerId:$roomUid"
        own.put("uid", key)
        own.put("writerId", writerId)
        own.put("roomUid", roomUid)
        own.put("updatedAt", SyncStamp.now())
        tables.getValue("roomLayouts")[key] = own
        rowCache.remove("roomLayouts")
        dirty.getValue("roomLayouts") += key
        save()
    }

    /**
     * Adopt [source] (another device's layout row) as THIS device's grid:
     * copy the row verbatim — the uid twins make it portable — under our own
     * identity with a fresh stamp. A one-time copy, never a live link: the
     * grids diverge freely from this moment.
     */
    fun adoptLayout(source: JSONObject): Unit = locked {
        val before = tables["layouts"]?.get(writerId)
        val own = JSONObject(source.toString())
        own.put("uid", writerId)
        own.put("writerId", writerId)
        own.put("updatedAt", SyncStamp.now())
        tables.getValue("layouts")[writerId] = own
        rowCache.remove("layouts")
        dirty.getValue("layouts") += writerId
        recordRemovedPanels(before, own)
        save()
    }

    /**
     * WHAT THE LAST LAYOUT HAD AND THIS ONE DOESN'T (Jim, 2026-11-09;
     * LayoutDiff): every change to this device's home arrangement — an edit
     * here, a layout adopted from another device — is compared with the row
     * it replaces, and each panel that left with content goes on the
     * record-wide `removedPanels` shelf, snapshot and all. Main record only.
     */
    private fun recordRemovedPanels(before: JSONObject?, after: JSONObject) {
        if (roomMode) return
        val table = tables[com.eumeter.app.domain.sync.LayoutDiff.TABLE] ?: return
        val now = SyncStamp.now()
        val names = tables[com.eumeter.desktop.model.T.METRICS]?.values?.associate { it.optString("uid") to it.optString("name") }.orEmpty()
        val fresh = com.eumeter.app.domain.sync.LayoutDiff.removed(before, after, now, writerId, "") { names[it]?.ifBlank { null } }
        val rows = com.eumeter.app.domain.sync.LayoutDiff.dedupe(fresh, table.values.toList(), now)
        if (rows.isEmpty()) return
        rows.forEach { r -> table[r.optString("uid")] = r; dirty.getValue(com.eumeter.app.domain.sync.LayoutDiff.TABLE) += r.optString("uid") }
        rowCache.remove(com.eumeter.app.domain.sync.LayoutDiff.TABLE)
    }

    /** Put a whole row (already stamped) into [table] — the shelf's import of the old per-device file. */
    fun putRow(table: String, row: JSONObject): Unit = locked {
        val t = tables[table] ?: return
        val uid = row.optString("uid").ifBlank { return }
        t[uid] = row
        rowCache.remove(table)
        dirty.getValue(table) += uid
        save()
    }

    /** The layout row this store's grid edits — the room's own when in
     *  room mode, the device row otherwise. */
    fun ownLayoutOrRoom(): JSONObject? =
        if (roomMode && roomUid.isNotBlank()) ownRoomLayout() else ownLayout()

    /**
     * Make sure this device HAS an arrangement row for the open room, so
     * [editOwnLayout] has something to edit. A room you have never arranged
     * has no row of yours at all — and dropping a panel into it must not
     * silently do nothing for that reason.
     */
    fun ensureOwnRoomLayout(): Unit = locked {
        if (!roomMode || roomUid.isBlank()) return
        val key = "$writerId:$roomUid"
        if (tables["roomLayouts"]?.containsKey(key) == true) return
        val fresh = JSONObject()
            .put("uid", key)
            .put("writerId", writerId)
            .put("roomUid", roomUid)
            .put("updatedAt", SyncStamp.now())
            .put("panels", org.json.JSONArray())
            .put("panelMetrics", org.json.JSONArray())
        tables.getValue("roomLayouts")[key] = fresh
        rowCache.remove("roomLayouts")
        dirty.getValue("roomLayouts") += key
        save()
    }

    /**
     * Edit THIS DEVICE'S arrangement — the grid you are looking at.
     *
     * A layout row is one device's own view, offered to others but never
     * imposed (see [adoptLayout]), so rearranging here is a purely local act
     * that still travels: the row is journalled and merged like any other, and
     * LWW settles it against this same device's older copies.
     *
     * Which row is edited depends on where you are. On the main grid it is
     * `layouts[writerId]`; inside a room it is `roomLayouts[writerId:roomUid]`,
     * because a room holds one arrangement PER PARTICIPANT and writing to the
     * main row there would rearrange the wrong grid.
     */
    fun editOwnLayout(mutate: JSONObject.() -> Unit): Boolean = locked {
        val inRoom = roomMode && roomUid.isNotBlank()
        val table = if (inRoom) "roomLayouts" else "layouts"
        val key = if (inRoom) "$writerId:$roomUid" else writerId
        val current = tables[table]?.get(key) ?: return false
        val copy = JSONObject(current.toString())
        copy.mutate()
        if (inRoom) stampRoom(copy)
        copy.put("updatedAt", SyncStamp.now())
        copy.put("writerId", writerId)
        tables.getValue(table)[key] = copy
        rowCache.remove(table); if (table == com.eumeter.desktop.model.T.ENTRIES) entriesIndex = null
        dirty.getValue(table) += key
        if (!inRoom) recordRemovedPanels(current, copy)
        save()
        return true
    }

    /** A tile made inside a room belongs to that room's surface, as the phone
     *  writes it. Without its uid the tile was kept in the room's layout and
     *  drawn nowhere (the surface filter reads it). Done here, once, so no way
     *  of adding a tile can forget it. */
    private fun stampRoom(layout: JSONObject) {
        val panels = layout.optJSONArray("panels") ?: return
        for (i in 0 until panels.length()) {
            val p = panels.optJSONObject(i) ?: continue
            if (p.isNull("parentPanelId") && p.isNull("roomUid")) p.put("roomUid", roomUid)
        }
    }

    companion object {
        /** The data tables the folder round-trips, plus the layouts registry. */
        // "settings": the record-wide calendar (RecordSettings) — one row per
        // key, main record only, loaded, journaled and snapshotted like the
        // rest. Room stores never carry it (ROOM_TABLES above).
        val TABLE_KEYS: List<String> = IngestPlanner.APPLY_ORDER + "layouts" + RecordSettings.TABLE +
            com.eumeter.app.domain.sync.LayoutDiff.TABLE

        /** Capture tables that carry the roomUid/inRoomOnly stamp. */
        val ROOM_CAPTURE_TABLES: Set<String> =
            setOf("pulses", "notes", "hues", "audioRecordings")

        /** How long a deferred snapshot waits for the tap burst to end. */
        const val SNAPSHOT_DEBOUNCE_MS = 350L

        /** Roll the journal past this size (the phone's own threshold). */
        // 512 K, not 128 K: a single standing-note version can be 64 K+,
        // and rolling after every second save churned an archive file per
        // minute. The whole file is re-uploaded on each change, so this is
        // the ceiling on that upload too.
        const val JOURNAL_ROLL_BYTES = 512_000L
        /** A snapshot's rows may be stamped a little before its file time
         *  was taken; rows this close to it stay live (see rollJournalIfLarge). */
        const val JOURNAL_ROLL_CARRY_MARGIN_MS = 15 * 60_000L
        const val RETIRE_INTERVAL_MS = 10 * 60_000L

        /** Rolled journals live OUTSIDE the record folder: they are history,
         *  not transport, and syncing them cost a 204 MB upload. */
        const val JOURNAL_ARCHIVE_DIR = "journal-archive"

        /** ~/.config/eumeter — this machine's own store, never synced. */
        /** ~/.config/eumeter — or wherever `eumeter.prefsDir` points (the
         *  tests set it to a build folder, so a test store's rolled
         *  journals never land beside the person's own: 25 MB of a test
         *  writer's segments did, 2026-10-28). Same property Prefs uses. */
        fun configHome(): File =
            System.getProperty("eumeter.prefsDir")?.takeIf { it.isNotBlank() }?.let(::File)
                ?: File(
                    System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() }
                        ?: (System.getProperty("user.home") + "/.config"),
                    "eumeter",
                )
    }
}
