package com.eumeter.eusync.core

import com.eumeter.app.domain.sync.MergeCore

/**
 * The local half of the mirror: eusync's view of the on-device room folder.
 * Android implements this over SAF, desktop over java.io.File ([FileTree]) —
 * the sync ALGORITHM below is written once against this.
 */
interface LocalTree {
    /** All file relpaths (never directories) under the mirror root. */
    fun files(): Set<String>

    /**
     * [files], or NULL when some folder could not be listed — what the walk
     * decides deletions from. A folder that failed to list looks exactly
     * like a folder whose files were all deleted, and the walk would then
     * delete them on the far side too (2026-11-21, the move to home/:
     * "nothing deletes on a failed or empty listing"). Trees that can tell
     * a failure apart MUST override this; wrappers pass it through.
     */
    fun listedFiles(): Set<String>? = files()

    /**
     * True when the record folder itself is gone, unreadable, or empty — a
     * drive not mounted, a folder grant revoked, a mount point with nothing
     * under it. Only consulted when this device has synced there before
     * ([MirrorSync] then stops: see [RecordFolderMissingException]); on a
     * first join an empty or absent folder is just a new one.
     */
    fun rootGone(): Boolean = false

    fun read(relpath: String): ByteArray?

    /** Creates parent directories as needed. */
    fun write(relpath: String, bytes: ByteArray)

    fun delete(relpath: String)

    /** Names already present in [relpath]'s directory — conflict naming. */
    fun siblingNames(relpath: String): Set<String>

    /**
     * Cheap change-detection metadata: "size:lastModified", WITHOUT reading
     * the file. Hashing every file's contents to decide whether anything
     * changed costs more than the sync it is trying to avoid — on SAF each
     * read is an IPC round trip. Implementations that cannot answer cheaply
     * should return null, and the caller falls back to a full comparison.
     */
    fun stat(relpath: String): String? = null

    /**
     * The file's content hash ([Digest.md5]) WITHOUT HOLDING THE FILE IN MEMORY: what a file whose size and time
     * cannot be believed yet is compared by ([StatTrust]), against the hash its agreement holds. A record's
     * data.json is 12 MB and a recording or a book far more; a phone that loads one whole to learn it has not
     * changed can run out of memory doing nothing. Trees over real files MUST override this with a stream; the
     * default (read, then hash) is only right where a file is small by construction (the phone's carry door
     * passes at most 512 KB a file). Null: could not be read.
     */
    fun md5(relpath: String): String? = read(relpath)?.let { Digest.md5(it) }

    /**
     * Every file's [stat] in ONE pass, for the unchanged-check.
     *
     * The default asks per file, which is right for a plain filesystem. It
     * is badly wrong for SAF: resolving one path re-lists every directory
     * on the way down, so asking n times is O(n x depth) IPC round trips —
     * the "cheap" check ended up costing more than the walk it exists to
     * avoid, which is why the fast path never appeared to fire. Trees that
     * can gather metadata during their own listing MUST override this.
     *
     * Returns null when the tree cannot answer cheaply, which disables the
     * skip rather than guessing.
     */
    fun statAll(): Map<String, String>? {
        val out = HashMap<String, String>()
        for (path in files()) out[path] = stat(path) ?: return null
        return out
    }

    /**
     * ONE directory's children as (name, isDirectory) — "" for the root.
     * Null when the directory does not exist. The quick paths use it to
     * find every room's journal folder without walking the whole mirror.
     */
    fun listDir(relpath: String): List<Pair<String, Boolean>>? = null
}

/**
 * The dumb mirror (docs/EUSYNC_SPEC.md §3), generic over any [Endpoint] and
 * any [LocalTree]: recursively syncs one room folder between its local
 * mirror and its endpoint. It understands FILES, never eumeter data — all
 * conflict intelligence lives in the merge engine above:
 *
 *  - per path: the (remoteSig, localMd5) pair agreed at last sync;
 *  - remote-only change → pull; local-only change → push;
 *  - BOTH changed → the remote version is saved as a conflict-named sibling
 *    (the exact naming the merge engine heals) and the local version is
 *    pushed — nothing is ever lost, divergence is temporary by design;
 *  - deletions propagate only against an unchanged other side (the healing
 *    deletions the engine itself performs); anything changed is kept.
 */
/**
 * The record folder vanished under a mirror that had synced it before. Read
 * as a listing it would be "every file deleted here", and the walk would
 * delete them everywhere. The run stops instead, changing nothing; the
 * message is what the sync status says.
 */
class RecordFolderMissingException : java.io.IOException(
    "the record folder is missing. Is the drive mounted? Nothing was changed.",
)

class MirrorSync(
    private val local: LocalTree,
    private val endpoint: Endpoint,
    /** Called before each transfer — a big first push must LOOK like work
     *  in progress, never like a hang. */
    private val onProgress: (String) -> Unit = {},
    /**
     * Persists the sync state MID-RUN. Without this, a run that throws
     * partway — one failed upload, a dropped connection — discards every
     * agreement it had already made, including for files that transferred
     * perfectly. The next run then has no record for those files, so they
     * are "first sight": both sides read as changed and the mirror writes
     * conflict copies. That is how ONE device, with no second writer
     * anywhere, ends up conflicting with itself.
     *
     * Called after each transfer. Cheap (a small local write) next to the
     * network round trip it follows — for a record of ordinary size.
     *
     * COALESCED, because "small" stopped being true. The whole state map is
     * re-serialised and rewritten on every call, so a run carrying N files
     * does N full rewrites of a file that itself grows with N: quadratic,
     * and on a phone carrying an imported vault of thousands of notes that
     * is most of the run's wall clock. Checkpointing is a CRASH GUARD, not
     * a correctness requirement — the agreement is equally true a second
     * later — so [checkpoint] passes at most one write per
     * [CHECKPOINT_MIN_INTERVAL_MS], plus a final one when the walk ends.
     */
    private val onCheckpoint: (Map<String, FileState>) -> Unit = {},
    /**
     * ONE SUBTREE ONLY (2026-09-15): a folder path such as `rooms/Gym`.
     * When set, every pass — the walk, the local push, the journal pull —
     * sees only what lies under it and touches no state outside it. This
     * is what gives a room that is merely a folder inside the record its
     * own sync buttons, with priority: the room's folder, not the whole
     * record. A scoped run is partial by design, so its caller must never
     * record it as a whole-run signature or a full walk.
     */
    private val scope: String? = null,
    /**
     * THE FAMILY'S CARRY FILES (docs/EUSUITE.md): set only for the suite's
     * own pass over `eusuite/`. Every carry file is one device's append-only
     * journal (CarryJournal), so:
     *  - absence proves nothing, in either direction — a file missing on one
     *    side is copied back, never deleted on the other (an app reinstalled
     *    with an empty folder, or switched off for a while, must not take
     *    every device's places off the remote);
     *  - two versions of a `.jsonl` combine by line union, never a conflict
     *    copy (latest line per uid wins in the reader, so the union is
     *    exactly right).
     */
    private val carry: Boolean = false,
    /** Folders or files inside the scope this pass neither lists nor touches (paths from the record's root): [VaultPass] leaves the large backups to the family's pass. */
    private val leaveOut: (String) -> Boolean = { false },
    /** What goes first: files of a lower number are carried before those of a higher one, so what matters most is across if the run is cut short. */
    private val turn: (String) -> Int = { 0 },
    /** This device's clock: the moment of each look at the local files ([StatTrust]). */
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val scopeDir: String? = scope?.trim('/')?.takeIf { it.isNotBlank() }

    /**
     * Is [path] inside the scope? With no scope: everything except
     * `eusuite/` — the family's folder is never part of the record's own
     * pass (docs/EUSUITE.md rule 2): it is not pulled into the local record,
     * and its absence there never deletes it from the remote. The suite has
     * a pass of its own, scoped to it.
     */
    private fun inScope(path: String): Boolean =
        named(path) && !isInFlight(path) && (!carry || path.count { it == '/' } >= 2) && !leaveOut(path) && (
            if (scopeDir == null) !isSuitePath(path)
            else path == scopeDir || path.startsWith("$scopeDir/")
        )

    /**
     * A NAME FROM OUTSIDE, JUDGED BEFORE IT IS A PATH HERE (2026-12-25, docs/EUSYNC_SPEC.md §17; eu-common CarryNames).
     * Never one that steps out of the folder; and in the carry never a dot-name, an app's own word on this device
     * (`.lent` said where bytes are, and one put into the storage made eusync upload any file of the account). Asked of
     * both sides, so such a file is neither brought, sent nor deleted: to this mirror it does not exist. What is carried
     * is `eusuite/<app>/<path>`: an app's name is a plain word, and nothing lies beside the apps' folders.
     */
    private fun named(path: String): Boolean =
        if (carry) com.eumeter.common.CarryNames.carried(path) && path.split('/', limit = 3).getOrNull(1).let { it == null || com.eumeter.common.CarryNames.word(it) != null } else com.eumeter.common.CarryNames.stays(path)

    /** Should the remote walk descend into directory [path] — on the way to the scope, or inside it? */
    private fun onScopePath(path: String): Boolean =
        if (!named(path)) false else if (scopeDir == null) !isSuitePath(path)
        else path == scopeDir || scopeDir.startsWith("$path/") || !leaveOut(path) && path.startsWith("$scopeDir/") && !isInFlight(path)

    /** Last time a checkpoint actually reached the caller. */
    private var lastCheckpointAt = 0L

    /** Files read and found to be the agreed ones, in this mirror's life. */
    private var confirms = 0

    /**
     * A file was read and found the agreed one, and its look recorded. Saved as the others are, and for certain
     * every [CONFIRMS_PER_SAVE]: the first look after the rule arrived reads many files, and a worker that is
     * ended in the middle must not start over.
     */
    private fun confirmed(state: Map<String, FileState>) {
        if (++confirms % CONFIRMS_PER_SAVE == 0) checkpoint(state, force = true) else checkpoint(state)
    }

    /** Agreements this mirror recorded with a size and time that cannot be believed yet: what [settle] looks at once more. */
    private val doubt = HashSet<String>()

    /**
     * Save the agreement, at most every [CHECKPOINT_MIN_INTERVAL_MS].
     *
     * Dropping one costs only the work between it and the previous save if
     * the process dies right there — seconds of re-transfer, against a
     * quadratic write cost on every large run.
     */
    private fun checkpoint(state: Map<String, FileState>, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastCheckpointAt < CHECKPOINT_MIN_INTERVAL_MS) return
        lastCheckpointAt = now
        onCheckpoint(state)
    }

    data class Result(
        val pulled: Int,
        val pushed: Int,
        val conflicts: Int,
        val deleted: Int,
        /** WHERE the conflict copies were written. A count alone tells the
         *  user something happened to their data and then hides it; the
         *  paths let the app point straight at the files. */
        val conflictPaths: List<String> = emptyList(),
        /** WHICH files moved, each way. "2 pushed" answers how many; only
         *  these answer WHAT — the thing a user actually wants when they
         *  ask what a sync did. */
        val pulledPaths: List<String> = emptyList(),
        val pushedPaths: List<String> = emptyList(),
        val deletedPaths: List<String> = emptyList(),
        /**
         * WHAT changed, in the user's nouns — "3 for “coffee”, 2 quick
         * notes" — read out of the journals this run carried.
         *
         * Filled in by the caller, which is the layer that knows where the
         * local mirror lives. Null when it could not be worked out (no
         * journals moved, an unreadable file, an entry from an older
         * build); every screen must therefore be able to show the counts
         * alone, and a missing digest is never an error.
         */
        val digest: String? = null,
        /** True when the run ended early because nothing had changed on
         *  either side — no folder walk was needed. */
        val skipped: Boolean = false,
        /** The local side's signature as of this run; hand it back next
         *  time to enable the cheap check. Null when the run was skipped
         *  (the caller already holds the current one). */
        val signature: String? = null,
        /** How long the REMOTE LISTING took, and how many requests it
         *  needed. The walk is one request per folder, sequential, so on a
         *  deep record it dominates everything else — and until this was
         *  measured, "sync took two minutes" gave no way to tell listing
         *  from transferring. */
        val listMs: Long = 0L,
        val listRequests: Int = 0,
        /** How long moving actual bytes took. */
        val transferMs: Long = 0L,
        /** Files a targeted pass could not settle on its own (moved on
         *  both sides, an unreachable folder) — owed to the next walk. */
        val declined: Int = 0,
        /**
         * SEEN IN THE FOLDER AND NOT TAKEN, each as "path: why" (Jim, 2026-12-21: a change made on the computer
         * was not on the phone an hour and several quick syncs later). A download that failed, a journal folder
         * that could not be listed, a file that had moved here too: the quick pull used to pass over each of
         * these without a word, so the run read "nothing had changed here or in the folder" with the change
         * sitting in the folder. A run with anything here has not finished its job, says so ([note]), and the
         * caller asks again soon instead of waiting for the next timer.
         */
        val untaken: List<String> = emptyList(),
        /** This run LISTED the folder for other devices' changes (the quick pull, or a walk that was not skipped). */
        val looked: Boolean = false,
        /** It tried to look and the folder could not be listed: nothing is known about other devices' changes. */
        val lookFailed: Boolean = false,
        /** Something in [untaken] (or the look itself) failed in a way that passes: ask again soon, not at the next timer. */
        val retrySoon: Boolean = false,
        /** Journals the folder's LISTING showed unchanged while the file itself had moved ([Endpoint.sigNow]): taken
         *  all the same, and named, so a listing that lags is seen the day it happens instead of guessed at. */
        val listingBehind: List<String> = emptyList(),
        /** Folders this run saw in the storage: ref to path from the root. For [CheapLook], which places a new file
         *  the change feed names by the folder it is in. */
        val dirs: Map<String, String> = emptyMap(),
        /** Something about the room a person has to know beside what moved ([RoomFolder.writtenElsewhere]); null: nothing. */
        val aside: String? = null,
    ) {
        fun note(): String = moved() + (aside?.let { " · $it" } ?: "")
        private fun moved(): String = SyncNote.summarise(
            pulled = pulled, pushed = pushed, conflicts = conflicts, deleted = deleted,
            skipped = skipped, declined = declined, untaken = untaken.size, lookFailed = lookFailed,
        )

        /** Everything that was in the folder when this run looked is here now (or was already). */
        val tookAll: Boolean get() = looked && !lookFailed && untaken.isEmpty()
    }

    /**
     * Combine two versions of a file INSTEAD of keeping both, when the
     * file's own rules make that unambiguous.
     *
     * The only such files are eusync's own append-only journals
     * (`journal/<writerId>.jsonl`): one writer, lines only ever added, so
     * two versions can differ solely in which appends each has seen. The
     * union is therefore exactly right and loses nothing.
     *
     * This matters because a conflict copy is a QUESTION, and a question
     * about a journal is unanswerable — the content is sync bookkeeping,
     * so the user is shown two walls of JSON and asked to choose. Worse,
     * they arise with no second device at all: wiping the per-file state
     * (changing carrier, re-picking the folder) makes every file "first
     * sight", and any file that differs at all then becomes a conflict.
     *
     * Returns the merged bytes, or null when the path has no such rule and
     * a real conflict copy must be kept.
     */
    private fun selfResolve(path: String, mine: ByteArray, theirs: ByteArray): ByteArray? {
        if (carry) mergeCarried(path, mine, theirs)?.let { return it }
        if (!ConflictSet.isJournalPath(path)) return null
        return ConflictSet.mergeJournals(String(mine), String(theirs)).toByteArray()
    }

    /** Round trips the last walk needed — one per folder. */
    private var listRequests: Int = 0

    /**
     * The cheap "has the remote moved?" fingerprint: the root listing plus
     * the journal folder's, and nothing else.
     *
     * Two requests, fixed — it does not grow with the record, which is the
     * whole point. The root alone was not enough (folders carry no
     * signature, so every change below the top level was invisible to it);
     * journal/ is where another device's work actually lands, so including
     * it is what makes a skip honest.
     *
     * Returns null when either listing fails, which DISABLES the skip
     * rather than guessing — an unreachable folder is not evidence that
     * nothing changed.
     *
     * Written by [sync] at the end of a walk and compared at the start of
     * the next run, so both sides must come from here.
     */
    private fun remoteProbe(): String? {
        val root = runCatching { endpoint.list(endpoint.rootRef) }.getOrNull() ?: return null
        val sb = StringBuilder()
        // `eusuite/` is not the record's (see inScope): its appearance must
        // not read as the record having moved.
        root.filter { scopeDir != null || !isSuitePath(it.name) }.sortedBy { it.name }.forEach {
            sb.append(it.name).append(':').append(it.isDir).append(':')
                .append(it.sig ?: "").append('\n')
        }
        val journalDir = root.firstOrNull {
            it.isDir && it.name == com.eumeter.app.domain.sync.Journal.DIR_NAME
        }
        if (journalDir != null) {
            val entries = runCatching { endpoint.list(journalDir.ref) }.getOrNull() ?: return null
            sb.append("--journal--\n")
            entries.sortedBy { it.name }.forEach {
                sb.append(it.name).append(':').append(it.sig ?: "").append('\n')
            }
        }
        return Digest.md5(sb.toString().toByteArray())
    }

    private fun walkRemote(
        dirRef: String,
        prefix: String,
        files: MutableMap<String, Endpoint.Entry>,
        dirs: MutableMap<String, String>,
    ) {
        dirs[prefix] = dirRef
        // One request per folder (plus duplicate-healing work inside the
        // listing) — the counters MUST move on screen, or a long walk is
        // indistinguishable from a hang.
        onProgress(
            "listing ${prefix.ifEmpty { "the folder" }} (" +
                "${dirs.size} folders, ${files.size} files so far)",
        )
        listRequests++
        // Between listings is a safe place to stop: nothing is half-written.
        SyncInterrupt.check()
        for (f in endpoint.list(dirRef)) {
            val path = if (prefix.isEmpty()) f.name else "$prefix/${f.name}"
            if (f.isDir) { if (onScopePath(path)) walkRemote(f.ref, path, files, dirs) }
            else if (inScope(path)) files[path] = f
        }
    }

    private fun remoteDirFor(relpath: String, dirs: MutableMap<String, String>): String {
        var path = ""
        var ref = endpoint.rootRef
        for (p in relpath.split('/').dropLast(1)) {
            path = if (path.isEmpty()) p else "$path/$p"
            ref = dirs.getOrPut(path) { endpoint.createDir(ref, p) }
        }
        return ref
    }

    /**
     * A cheap signature of the LOCAL side: every file's path and content
     * hash as the sync state last agreed them, plus what is on disk now.
     * If this has not moved since the last run AND the remote's top-level
     * listing has not moved, there is nothing either side can have to say
     * and the whole walk is skipped.
     *
     * Local-only, so it costs a directory walk and no network at all —
     * which is the point: the expensive part of a run is the recursive
     * REMOTE listing, one request per folder.
     */
    /**
     * A cheap fingerprint of the local side: every path plus its size and
     * modification time. METADATA ONLY — reading and hashing every file to
     * decide whether to skip work costs far more than the work, especially
     * over SAF where each read is an IPC round trip.
     *
     * Returns null when the tree cannot answer cheaply, which disables the
     * skip rather than guessing.
     *
     * Weaker than a content hash: a file rewritten with identical size and
     * mtime looks unchanged. [settled] closes that for every file with an
     * agreement: the skip is taken only when each such file's size and time
     * can be believed ([StatTrust]) or the file, read, is the agreed one.
     */
    private fun localSignature(metas: Map<String, String>): String {
        // ONE pass over the tree — see [LocalTree.statAll]. Asking per file
        // made this cost more than the sync it was meant to skip.
        val sb = StringBuilder()
        metas.keys.sorted().forEach { path ->
            sb.append(path).append(':').append(metas[path]).append('\n')
        }
        return Digest.md5(sb.toString().toByteArray())
    }

    /**
     * BEFORE THE WHOLE-RUN SKIP: every file whose size and time are the agreed ones but cannot be believed yet
     * ([StatTrust]) is read, once. The agreed one: its look is recorded, and it is not read again. Changed: false,
     * and the run walks. One that cannot be read just now is passed over and asked again next time: a walk could do
     * nothing with it either, and it must not turn every run into a walk for as long as it stays unreadable.
     * Local reads only, and only of such files.
     */
    private fun settled(state: MutableMap<String, FileState>, metas: Map<String, String>?, at: Long): Boolean {
        if (metas == null) return false
        for ((path, stat) in metas) {
            val known = state[path] ?: continue
            if (!inScope(path) || known.localStat != stat || StatTrust.trusted(known, stat, at, path)) continue
            SyncInterrupt.check()
            val md5 = local.md5(path) ?: continue
            if (md5 != known.localMd5) return false
            state[path] = known.copy(statAt = at)
            confirmed(state)
        }
        return true
    }

    /**
     * AFTER A PASS: every agreement it recorded with a size and time that cannot be believed yet ([StatTrust]: a
     * file this pass wrote, or one written within the same tick as the pass's look) is looked at once more, so
     * that the questions "is something waiting here?" (which can record nothing) never have to read it. The tick
     * is waited out first: a tenth of a second where times have milliseconds, up to three seconds on storage that
     * keeps whole seconds. Hashed as a stream, one file at a time. A pass that recorded nothing of the kind lists
     * nothing and waits for nothing. Never changes what was agreed: a file that is no longer the agreed one is
     * left as it is recorded, for the next pass to find.
     */
    fun settle(state: MutableMap<String, FileState>) {
        val mine = doubt.filter { inScope(it) && state[it] != null }
        doubt.clear()
        if (mine.isEmpty()) return
        var at = now()
        var stats = local.statAll() ?: return
        fun open() = mine.filter { p -> stats[p]?.let { !StatTrust.trusted(state[p], it, at, p) } == true }
        val pending = open().ifEmpty { return }
        val wait = pending.map { StatTrust.waitFor(stats.getValue(it), at) }.filter { it in 1..StatTrust.COARSE_MS + 1 }.maxOrNull()
        if (wait != null) {
            try { Thread.sleep(wait) } catch (e: InterruptedException) { Thread.currentThread().interrupt(); return }
            at = now()
            stats = local.statAll() ?: return
        }
        var any = false
        for (path in open()) {
            SyncInterrupt.check()
            val stat = stats.getValue(path)
            if (StatTrust.waitFor(stat, at) != 0L) continue
            val known = state[path] ?: continue
            if (local.md5(path) != known.localMd5) continue
            state[path] = known.copy(localStat = stat, statAt = at)
            any = true
        }
        if (any) checkpoint(state, force = true)
    }

    /** Stops the run, before anything is read or written, when the record folder vanished under a mirror that
     *  synced it before. A first join (no agreement yet) is let through: an absent or empty folder is a new one. */
    private fun requireRecordFolder(state: Map<String, FileState>) {
        if (syncedHere(state) && runCatching { local.rootGone() }.getOrDefault(true)) throw RecordFolderMissingException()
    }

    /** This mirror has agreed at least one of ITS files here before (a first join has none; the family's
     *  eusuite/ carry is not the record's). */
    private fun syncedHere(state: Map<String, FileState>): Boolean =
        state.keys.any { it != ROOT_SIG_KEY && inScope(it) && !(scopeDir == null && isSuitePath(it)) }

    /**
     * CARRY ONE KNOWN FILE, without walking anything.
     *
     * eumeter's quick push writes a single journal file and says which — so
     * there is nothing to discover. Listing the whole record to find one
     * file we were already told about is the entire reason "take a note and
     * see it on the other device" took minutes: the walk is one sequential
     * request per folder, and on a record with rooms that is most of the
     * run before a single byte moves.
     *
     * This resolves only the folders on that ONE path (a handful of
     * requests, not the tree), transfers if the bytes differ, and records
     * the agreement exactly as the full walk would — so a later walk sees a
     * settled file rather than a surprise.
     *
     * Returns null when the path cannot be carried this way (missing
     * locally, or the remote folder cannot be reached), so the caller can
     * fall back to a normal run rather than silently doing nothing.
     */
    fun syncOnePath(
        state: MutableMap<String, FileState>,
        path: String,
    ): Result? {
        requireRecordFolder(state)
        // Never a family carry file through the record's mirror.
        if (scopeDir == null && isSuitePath(path)) return Result(0, 0, 0, 0, skipped = true)
        // STAT BEFORE READ. The agreement records this stat as "the file
        // as it stood when we hashed it". Taken AFTER the upload, an
        // append that landed between the read and the stat gave the
        // agreement a fresh stat over a stale md5 — the walk's unchanged
        // shortcut then called the file settled and its tail never went,
        // and the desktop's quick pass (which trusts the stat) never
        // re-hashed it either. A stat from before the read can only err
        // towards one extra read.
        // THE MOMENT OF THE LOOK, before the stat (StatTrust): the size and time recorded below are believed
        // later only if the file's time is safely older than this.
        val lookAt = now()
        val statBefore = local.stat(path) ?: ""
        val localBytes = local.read(path) ?: return null
        val localMd5 = Digest.md5(localBytes)
        val known = state[path]
        if (known != null && known.localMd5 == localMd5) {
            // Already agreed — nothing to send. The look itself is kept: read and found the same, at this moment.
            if (statBefore.isNotEmpty() && !StatTrust.trusted(known, statBefore, lookAt, path)) state[path] = known.copy(localStat = statBefore, statAt = lookAt)
            return Result(0, 0, 0, 0, skipped = true)
        }

        val t0 = System.currentTimeMillis()
        // Walk DOWN the path only: one listing per segment, not per folder
        // in the record.
        var dirRef = endpoint.rootRef
        var requests = 0
        for (segment in path.split('/').dropLast(1)) {
            requests++
            val here = runCatching { endpoint.list(dirRef) }.getOrNull() ?: return null
            dirRef = here.firstOrNull { it.isDir && it.name == segment }?.ref
                ?: runCatching { endpoint.createDir(dirRef, segment) }.getOrNull()
                ?: return null
        }
        val name = path.substringAfterLast('/')
        requests++
        val siblings = runCatching { endpoint.list(dirRef) }.getOrNull() ?: return null
        val existing = siblings.firstOrNull { !it.isDir && it.name == name }
        val listMs = System.currentTimeMillis() - t0

        val t1 = System.currentTimeMillis()
        val ref: String
        val sig: String?
        if (existing == null) {
            val created = runCatching {
                endpoint.uploadNew(dirRef, name, localBytes)
            }.getOrNull() ?: return null
            ref = created.first
            sig = created.second
        } else {
            // ALREADY THERE. Our own earlier push whose response was lost
            // (a timeout on a big journal — the client retries the PUT,
            // gives up, and the bytes were on the server all along), or
            // another device carried the same bytes. The remote sig no
            // longer matched the agreement, so this declined — and with a
            // hand-pressed quick sync that decline surfaced as "couldn't
            // exchange quickly" on EVERY press until a full walk happened
            // to run. Same bytes is agreement, not conflict: record it.
            if (existing.sig != null && existing.sig == localMd5) {
                state[path] = FileState(existing.ref, existing.sig, localMd5, localStat = statBefore, statAt = lookAt)
                checkpoint(state)
                return Result(
                    0, 0, 0, 0, skipped = true,
                    listRequests = requests, listMs = listMs,
                )
            }
            // The remote may have moved too. A quick push must never
            // clobber that — leave it to a full run, which knows how to
            // keep both versions.
            if (known != null && existing.sig != known.remoteSig) {
                // A JOURNAL NEVER DECLINES. It has one writer and is
                // append-only, so "moved on both sides" is never a real
                // conflict: the far copy is an older or a unioned one
                // (another device's walk put it back). Declining here sent
                // the WHOLE quick pass to a full walk — and the other
                // device's walk had just touched this very file, so one
                // walk begot the next (Jim, 2026-09-22). Line-union both
                // copies, keep the union here, send it, agree. One download
                // and one upload, never a walk.
                if (!ConflictSet.isJournalPath(path)) return null
                val theirs = runCatching { endpoint.download(existing.ref) }.getOrNull() ?: return null
                val fused = selfResolve(path, localBytes, theirs) ?: return null
                val grew = !fused.contentEquals(localBytes)
                if (grew) local.write(path, fused)
                val fusedMd5 = Digest.md5(fused)
                val fusedSig = runCatching { endpoint.uploadUpdate(existing.ref, fused) }
                    .getOrElse { return null }
                // (grew: this run wrote the file, and what eusync wrote is read once more before it is believed)
                state[path] = FileState(
                    existing.ref, fusedSig ?: "", fusedMd5,
                    localStat = if (grew) local.stat(path) ?: statBefore else statBefore,
                    statAt = if (grew) 0L else lookAt,
                )
                checkpoint(state)
                return Result(
                    pulled = if (grew) 1 else 0, pushed = 1, conflicts = 0, deleted = 0,
                    pulledPaths = if (grew) listOf(path) else emptyList(),
                    pushedPaths = listOf(path),
                    listMs = listMs, listRequests = requests,
                    transferMs = System.currentTimeMillis() - t1,
                )
            }
            ref = existing.ref
            sig = runCatching { endpoint.uploadUpdate(existing.ref, localBytes) }
                .getOrElse { return null }
        }
        state[path] = FileState(
            ref, sig ?: "", localMd5,
            localStat = statBefore, statAt = lookAt,
        )
        checkpoint(state)
        return Result(
            pulled = 0, pushed = 1, conflicts = 0, deleted = 0,
            pushedPaths = listOf(path),
            listMs = listMs, listRequests = requests,
            transferMs = System.currentTimeMillis() - t1,
        )
    }

    /**
     * CARRY WHAT CHANGED HERE, without walking anything.
     *
     * The ordinary run — eumeter has just finished writing its record and
     * poked us — used to be a full reconciliation: one listing request per
     * remote folder, sequentially, over a record whose cabinets hold
     * hundreds of folders that have not changed since the day they were
     * imported. Every capture on the phone therefore ended in minutes of
     * "listing cabinets/… — 412 folders so far", and a hand-pressed quick
     * sync queued behind it ("every time I do anything it's listing every
     * file for minutes, in folders that have literally never changed since
     * import" — Jim).
     *
     * The record already knows what changed: the local listing that
     * [localSignature] takes anyway ([LocalTree.statAll], one pass, no
     * network) shows every file whose size or mtime moved since its
     * agreement. Only THOSE are read, hashed and sent, each resolving just
     * the folders on its own path — a handful of requests, cached across
     * files, against a walk of the tree. A record where data.json and one
     * journal moved costs three requests, whatever the cabinets hold.
     *
     * What it deliberately does NOT do, and leaves to the nightly walk
     * (WalkSchedule) and the hand-pressed Full check:
     *  - pull anything but journals (the quick exchange that follows this
     *    pass does those) — a note edited on another device arrives with
     *    the walk;
     *  - propagate deletions in either direction: a SAF listing that
     *    flakes empty would read as "everything deleted", and the walk's
     *    own deletion rules already need an unchanged far side;
     *  - resolve a file that moved on BOTH sides — declined here, exactly
     *    as [syncOnePath] declines, so the walk can keep both versions.
     *
     * Generated cabinet projections are never pushed, the walk's rule.
     *
     * Returns null when the tree cannot list itself cheaply, so the caller
     * falls back to the walk rather than guessing.
     */
    fun pushLocalChanges(
        state: MutableMap<String, FileState>,
    ): Result? {
        requireRecordFolder(state)
        val lookAt = now()
        val stats = local.statAll() ?: return null
        // A stat that still matches its agreement AND CAN BE BELIEVED
        // (StatTrust: the file's time is safely older than the look that
        // recorded it) is settled. Anything else — no agreement, no stat
        // recorded, a stat that moved, a stat recorded inside the same
        // tick as the file's own time, a file some run wrote — is read
        // and hashed, exactly as the walk would.
        val candidates = stats.keys.filter { path ->
            !StatTrust.trusted(state[path], stats[path], lookAt, path)
        }.filter { inScope(it) }
            .filterNot { ConflictSet.isCabinetNote(it) }
            // Conflict copies are this device's question, never cargo (see
            // the walk).
            .filterNot { ConflictSet.isConflictName(it.substringAfterLast('/')) }
            .sorted()
        if (candidates.isEmpty()) return Result(0, 0, 0, 0, skipped = true)

        var requests = 0
        var listMs = 0L
        var transferMs = 0L
        var pushed = 0
        var declined = 0
        val pushedPaths = mutableListOf<String>()
        // One listing per folder touched, however many files live in it.
        val listings = HashMap<String, MutableList<Endpoint.Entry>>()
        val dirRefs = HashMap<String, String>().apply { put("", endpoint.rootRef) }
        fun listing(ref: String): MutableList<Endpoint.Entry>? = listings[ref] ?: run {
            requests++
            val a = System.currentTimeMillis()
            val r = runCatching { endpoint.list(ref) }.getOrNull()
            listMs += System.currentTimeMillis() - a
            r?.toMutableList()?.also { listings[ref] = it }
        }
        fun dirRefFor(path: String): String? {
            var prefix = ""
            var ref = endpoint.rootRef
            for (segment in path.split('/').dropLast(1)) {
                prefix = if (prefix.isEmpty()) segment else "$prefix/$segment"
                ref = dirRefs[prefix] ?: run {
                    val here = listing(ref) ?: return null
                    val found = here.firstOrNull { it.isDir && it.name == segment }?.ref
                        ?: runCatching { endpoint.createDir(ref, segment) }.getOrNull()
                            ?.also { here += Endpoint.Entry(it, segment, true, null) }
                        ?: return null
                    dirRefs[prefix] = found
                    found
                }
            }
            return ref
        }

        for (path in candidates) {
            SyncInterrupt.check()
            // STAT BEFORE READ, from the one listing pass — the rule
            // syncOnePath states. An append landing between the listing
            // and this read costs one extra read next run, never a
            // missed one.
            val statBefore = stats[path] ?: ""
            val known = state[path]
            // THE AGREED SIZE AND TIME, NOT YET BELIEVED (StatTrust): hashed
            // as a stream against the agreed hash, never loaded. Almost
            // always it is the agreed file, and that is all it costs; one
            // that really changed is read below, to be sent.
            // (the same for an agreement that holds no size and time at all)
            if (known != null && (known.localStat == statBefore || known.localStat.isEmpty())) {
                // (unreadable right now: the agreement stands, the next run asks again)
                val hashed = local.md5(path) ?: continue
                if (hashed == known.localMd5) {
                    state[path] = known.copy(localStat = statBefore, statAt = lookAt)
                    confirmed(state)
                    continue
                }
            }
            // Unreadable right now (mid-write, a provider hiccup): the
            // agreement stands and the next run reads it again.
            val bytes = local.read(path) ?: continue
            val md5 = Digest.md5(bytes)
            if (known != null && known.localMd5 == md5) {
                // Same bytes, stale stat: fill the stat in so the file is
                // never opened again — the blank a pull leaves behind
                // otherwise costs a read on every run, forever.
                // The look goes in with it (StatTrust): read at this
                // moment and found the same, so from the next run on
                // its size and time are believed without reading.
                state[path] = known.copy(localStat = statBefore, statAt = lookAt)
                confirmed(state)
                continue
            }
            val dirRef = dirRefFor(path) ?: run { declined++; null } ?: continue
            val name = path.substringAfterLast('/')
            val siblings = listing(dirRef) ?: run { declined++; null } ?: continue
            val existing = siblings.firstOrNull { !it.isDir && it.name == name }
            // "sending" is said ONLY once the decision to send is made. It
            // used to be announced here, before the branches below — so a
            // file this run then DECLINED (no agreement on record and a
            // different copy already on the far side) was announced as
            // sent on every ordinary run for as long as it stayed
            // declined, and nothing in the history ever contradicted it
            // ("it says sending dreams.md — a note not touched in months"
            // — Jim). A decline is reported as a decline, below.
            val a = System.currentTimeMillis()
            val ref: String
            val sig: String?
            if (existing == null) {
                onProgress("sending $path")
                val created = runCatching { endpoint.uploadNew(dirRef, name, bytes) }.getOrNull()
                    ?: run { declined++; null } ?: continue
                ref = created.first
                sig = created.second
                siblings += Endpoint.Entry(ref, name, false, sig)
            } else if (existing.sig != null && existing.sig == md5) {
                // Already there with these bytes — agreement, not a push.
                state[path] = FileState(existing.ref, existing.sig, md5, localStat = statBefore, statAt = lookAt)
                continue
            } else if (known == null || existing.sig != known.remoteSig) {
                // Moved on the far side too (or never agreed and already
                // present there): the walk keeps both. Never clobbered here.
                declined++
                continue
            } else {
                onProgress("sending $path")
                ref = existing.ref
                val updated = runCatching { endpoint.uploadUpdate(existing.ref, bytes) }
                if (updated.isFailure) { declined++; continue }
                sig = updated.getOrNull()
            }
            transferMs += System.currentTimeMillis() - a
            state[path] = FileState(ref, sig ?: "", md5, localStat = statBefore, statAt = lookAt)
            pushed++
            pushedPaths += path
            checkpoint(state)
        }
        checkpoint(state, force = true)
        if (declined > 0) onProgress("$declined file${if (declined == 1) "" else "s"} left for the full check")
        return Result(
            pulled = 0, pushed = pushed, conflicts = 0, deleted = 0,
            pushedPaths = pushedPaths.toList(),
            skipped = pushed == 0,
            listMs = listMs, listRequests = requests, transferMs = transferMs,
            declined = declined,
        )
    }

    /**
     * THE CHEAP PULL: fetch other devices' recent changes, nothing else.
     *
     * Every device appends its changes to `journal/<writerId>.jsonl`, and
     * they all live in ONE flat folder — so a single listing shows what
     * every other device has done since we last looked. Files whose
     * signature still matches the last agreement are skipped without being
     * downloaded, so the usual cost is one request and no transfer at all.
     *
     * That is what makes it safe to run often: it is a couple of requests
     * against one folder, not a walk of the record, so a note taken on the
     * phone can turn up here within a minute without anything expensive
     * happening in between.
     *
     * Deliberately PULL ONLY, and deliberately journals only:
     *  - it never pushes, so it cannot race a push happening elsewhere;
     *  - it never deletes, because absence in one folder proves nothing;
     *  - it ignores everything but journals, since those are the only files
     *    designed to be appended by exactly one writer and merged by
     *    everyone (see Journal) — a note file needs the full reconciliation.
     *
     * Returns null when the journal folder cannot be reached, so the caller
     * can fall back rather than reporting a quiet success it did not have.
     */
    /** `journal/<writer>.jsonl` (and its archive), at the mirror root or
     *  inside a room folder — the single-writer, append-only files. */
    private fun isJournalPath(path: String): Boolean =
        path.endsWith(".jsonl") &&
            (path.startsWith(com.eumeter.app.domain.sync.Journal.DIR_NAME + "/") ||
                path.contains("/" + com.eumeter.app.domain.sync.Journal.DIR_NAME + "/"))

    fun pullRecentChanges(
        state: MutableMap<String, FileState>,
        /** This device's own journal — never pulled over the top of itself. */
        selfWriterId: String? = null,
    ): Result? {
        requireRecordFolder(state)
        val t0 = System.currentTimeMillis()
        var requests = 1
        val root = runCatching { endpoint.list(endpoint.rootRef) }.getOrNull() ?: return null
        var listMs = 0L
        var transferMs = 0L
        var pulled = 0
        val pulledPaths = mutableListOf<String>()
        // What was seen moved in the folder and could not be taken, and why: never passed over in silence.
        val untaken = mutableListOf<String>()
        var retrySoon = false
        val listingBehind = mutableListOf<String>()
        var asked = 0
        val seenDirs = HashMap<String, String>()
        seenDirs[endpoint.rootRef] = ""
        root.filter { it.isDir }.forEach { seenDirs[it.ref] = it.name }
        fun <T> listed(block: () -> T): T {
            val a = System.currentTimeMillis()
            val r = block()
            listMs += System.currentTimeMillis() - a
            return r
        }

        /** One remote file into [path], when its signature has moved. */
        fun pullIfMoved(f: Endpoint.Entry, path: String) {
            if (!inScope(path)) return
            SyncInterrupt.check()
            val known = state[path]
            // Unchanged since we last agreed — no download.
            if (known != null && f.sig != null && known.remoteSig == f.sig) return
            val a = System.currentTimeMillis()
            val fetched = runCatching { endpoint.download(f.ref) }
            transferMs += System.currentTimeMillis() - a
            val bytes = fetched.getOrNull()
            if (bytes == null) {
                // It HAS moved and it is not here: said, so the run is not a quiet one and is asked again.
                untaken += "$path: could not be downloaded" + (fetched.exceptionOrNull()?.message?.take(120)?.let { " ($it)" } ?: "")
                retrySoon = true
                return
            }
            val md5 = Digest.md5(bytes)
            if (known != null && known.localMd5 == md5) {
                // Same content, new signature: record it so we stop asking.
                state[path] = FileState(f.ref, f.sig ?: "", md5, local.stat(path) ?: "")
                return
            }
            // NEVER OVER A LOCAL COPY THAT HAS MOVED. A journal has one
            // writer; if the copy here differs from the agreement, this
            // device is that writer (the desktop, whose eusync does not
            // always know its own writer id) or the walk's union is owed.
            // Writing the remote bytes over it here threw away every line
            // appended since the agreement — permanently on the desktop,
            // which keeps no private mirror of its journal.
            val mine = local.read(path)
            if (mine != null) {
                val mineMd5 = Digest.md5(mine)
                if (mineMd5 == md5) {
                    state[path] = FileState(f.ref, f.sig ?: "", md5, local.stat(path) ?: "")
                    return
                }
                if (known == null || mineMd5 != known.localMd5) {
                    onProgress("$path changed here and in the folder, left for the full check")
                    untaken += "$path: changed here and in the folder, left for the full check"
                    return
                }
            }
            local.write(path, bytes)
            state[path] = FileState(f.ref, f.sig ?: "", md5, local.stat(path) ?: "")
            pulled++
            pulledPaths += path
            onProgress("got recent changes from another device")
            checkpoint(state)
        }

        fun pullJournalDir(prefix: String, entries: List<Endpoint.Entry>) {
            for (f in entries) {
                if (f.isDir || !f.name.endsWith(".jsonl")) continue
                // Our own journal (and our sealed segments) is ours to write, never to receive.
                if (selfWriterId != null && com.eumeter.app.domain.sync.Journal.writerOf(f.name) == selfWriterId) continue
                val path = prefix + com.eumeter.app.domain.sync.Journal.DIR_NAME + "/" + f.name
                // THE LISTING SAYS "UNCHANGED": ASK THE FILE ITSELF (Endpoint.sigNow). Only for the journals other
                // devices are still writing to (a sealed segment never changes), only where the listing would
                // otherwise end the matter, and a handful at most: one small request per other device.
                val known = state[path]
                val now = if (known != null && f.sig != null && known.remoteSig == f.sig && asked < SIG_NOW_MAX &&
                    !com.eumeter.app.domain.sync.Journal.isSegmentName(f.name) && inScope(path)
                ) {
                    asked++; requests++
                    listed { endpoint.sigNow(f.ref) }?.takeIf { it != f.sig }?.let { listingBehind += path; f.copy(sig = it) } ?: f
                } else f
                pullIfMoved(now, path)
            }
        }

        // The record's own journals.
        root.firstOrNull { it.isDir && it.name == com.eumeter.app.domain.sync.Journal.DIR_NAME }
            ?.let { jd ->
                requests++
                val entries = listed { runCatching { endpoint.list(jd.ref) }.getOrNull() } ?: return null
                pullJournalDir("", entries)
            }
        // REVOCATIONS RIDE ALONG. The stand-down list lives beside data.json
        // and used to reach a device only through the full walk — up to a
        // day of carrying after being removed, and one last push in the
        // very walk that fetched it. It is one small file in the root
        // listing this pass already holds, so it costs nothing to keep
        // current; the next run's check then honours it.
        root.firstOrNull { !it.isDir && it.name == Revocations.FILE_NAME }
            ?.let { pullIfMoved(it, Revocations.FILE_NAME) }
        // THE PLACE'S PICTURE RIDES ALONG TOO (BackgroundFormat): a
        // write-once file beside data.json, in the listing this pass
        // already holds — so a picture chosen on one device is behind
        // the grid of the others in the next quick pass, not the next
        // night's walk. The same below, for each room's own picture.
        root.filter { !it.isDir && com.eumeter.app.domain.sync.BackgroundFormat.isBackgroundName(it.name) }
            .forEach { pullIfMoved(it, it.name) }
        // EVERY ROOM FOLDER IS A SYNC SURFACE — including here. The quick
        // pass looked only at the record's own journal/, so a capture made
        // inside a room (rooms/<r>/journal/<writer>.jsonl) crossed only on
        // the night-gated full walk: a day, for the same tap that crosses
        // in seconds outside a room. Bounded — a listing per room and per
        // journal, nested rooms two deep, and a ceiling on requests — so it
        // stays a quick pass on a record with many rooms.
        fun pullRooms(roomsRef: String, prefix: String, depth: Int) {
            if (depth > ROOM_DEPTH || requests > 48) return
            requests++
            val rooms = listed { runCatching { endpoint.list(roomsRef) }.getOrNull() }
                ?: run { untaken += "$prefix$ROOMS_DIR: the folder could not be listed"; retrySoon = true; return }
            for (room in rooms) {
                if (!room.isDir) continue
                if (requests > 48) return
                requests++
                val rp = "$prefix$ROOMS_DIR/${room.name}/"
                seenDirs[room.ref] = rp.trimEnd('/')
                val inside = listed { runCatching { endpoint.list(room.ref) }.getOrNull() }
                    ?: run { if (onScopePath(rp.trimEnd('/'))) { untaken += "${rp.trimEnd('/')}: the folder could not be listed"; retrySoon = true }; null }
                    ?: continue
                // Scoped: only rooms on the way to, or inside, the scope.
                if (!onScopePath(rp.trimEnd('/'))) continue
                inside.filter { it.isDir }.forEach { seenDirs[it.ref] = rp + it.name }
                inside.firstOrNull { it.isDir && it.name == com.eumeter.app.domain.sync.Journal.DIR_NAME }
                    ?.let { jd ->
                        requests++
                        listed { runCatching { endpoint.list(jd.ref) }.getOrNull() }
                            ?.let { pullJournalDir(rp, it) }
                            ?: run { untaken += "$rp${com.eumeter.app.domain.sync.Journal.DIR_NAME}: the folder could not be listed"; retrySoon = true }
                    }
                inside.filter { !it.isDir && com.eumeter.app.domain.sync.BackgroundFormat.isBackgroundName(it.name) }
                    .forEach { pullIfMoved(it, rp + it.name) }
                inside.firstOrNull { it.isDir && it.name == ROOMS_DIR }
                    ?.let { pullRooms(it.ref, rp, depth + 1) }
            }
        }
        root.firstOrNull { it.isDir && it.name == ROOMS_DIR }?.let { pullRooms(it.ref, "", 0) }
        listMs += 0L
        return Result(
            pulled = pulled, pushed = 0, conflicts = 0, deleted = 0,
            pulledPaths = pulledPaths.toList(),
            skipped = pulled == 0,
            listMs = listMs + (System.currentTimeMillis() - t0 - listMs - transferMs).coerceAtLeast(0L),
            listRequests = requests,
            transferMs = transferMs,
            untaken = untaken.toList(),
            looked = true,
            retrySoon = retrySoon,
            listingBehind = listingBehind.toList(),
            dirs = seenDirs,
        )
    }

    /**
     * Runs the mirror. [priorSignature] is what [Result.signature] returned
     * last time; when the local side is byte-identical to it and the remote
     * root's listing matches what we recorded, the run ends immediately.
     *
     * The guarantee is the same one the whole engine rests on: a run is
     * only skipped when NOTHING observable has changed. Anything unknown —
     * a first run, a missing signature, an unreadable listing — walks.
     */
    fun sync(
        state: MutableMap<String, FileState>,
        priorSignature: String? = null,
    ): Result {
        requireRecordFolder(state)
        // Cheap local check first: no network, no listing.
        val skipAt = now()
        val metas = if (scopeDir == null && priorSignature != null) local.statAll() else null
        val localSig = metas?.let { localSignature(it) }
        // (settled: no file whose size and time are the agreed ones but cannot be believed yet turns out changed, StatTrust)
        if (priorSignature != null && localSig != null && localSig == priorSignature && settled(state, metas, skipAt)) {
            // The local side is untouched, so only the remote can have
            // anything to say.
            //
            // THE SKIP PROBE: root + journal, two listings, never a walk.
            //
            // A shallow listing of the root alone cannot see inside a
            // folder — WebDAV returns a null signature for directories
            // outright, and a Drive folder has no md5 — so a note another
            // device wrote to journal/<writer>.jsonl left the root listing
            // byte-for-byte identical, and the run skipped precisely
            // because it had not looked anywhere that could contradict it.
            // Cross-device change arrives in journal/ essentially always,
            // so probing that one folder too is what makes the skip mean
            // "nothing changed" rather than "nothing changed at the top
            // level, where changes never land".
            //
            // Still two requests against two folders, against a recursive
            // walk of the whole record — the cheap check stays cheap.
            val probe = remoteProbe()
            if (probe != null) {
                val known = state[ROOT_SIG_KEY]?.remoteSig
                if (known != null && known == probe) {
                    onProgress("nothing changed")
                    return Result(0, 0, 0, 0, emptyList(), skipped = true, looked = true)
                }
            }
        }

        onProgress("listing the server side\u2026")
        val remoteFiles = mutableMapOf<String, Endpoint.Entry>()
        val remoteDirs = mutableMapOf<String, String>()
        val listStart = System.currentTimeMillis()
        listRequests = 0
        walkRemote(endpoint.rootRef, "", remoteFiles, remoteDirs)
        val listMs = System.currentTimeMillis() - listStart
        // A local folder that could not be listed would read as every file in
        // it deleted HERE — and the walk would delete them THERE. No walk on
        // a listing with a hole in it; the next run looks again.
        val localFiles = (local.listedFiles() ?: throw java.io.IOException(
            "a local folder could not be listed: nothing was changed; the next sync tries again",
        )).filterTo(mutableSetOf()) {
            inScope(it) && !ConflictSet.isConflictName(it.substringAfterLast('/'))
        }
        // Nothing at all here, though this device had synced files here: an
        // empty mount point, not a record everyone emptied (a record always
        // holds its data.json and journals). Whole-record runs only: a family
        // app's carried folder may legitimately come back empty (reinstalled).
        if (scopeDir == null && localFiles.isEmpty() && syncedHere(state)) throw RecordFolderMissingException()
        // Every local file's size+mtime in ONE listing pass (see
        // LocalTree.statAll). This is what lets the loop below decide
        // "unchanged" without opening anything.
        val lookAt = now()
        val localStats = local.statAll()

        var pulled = 0
        var pushed = 0
        var conflicts = 0
        var deleted = 0
        val conflictPaths = mutableListOf<String>()
        val pulledPaths = mutableListOf<String>()
        val pushedPaths = mutableListOf<String>()
        val deletedPaths = mutableListOf<String>()
        // Time spent moving BYTES, as opposed to listing. The two have very
        // different fixes, so they must be told apart.
        var transferMs = 0L
        fun <T> timed(block: () -> T): T {
            val t0 = System.currentTimeMillis()
            val out = block()
            transferMs += System.currentTimeMillis() - t0
            return out
        }
        // Paths this run wrote locally: their pre-loop stat is stale, so
        // their agreement must not claim it.
        val writtenThisRun = mutableSetOf<String>()
        // Files present but unreadable this run. A run that skipped one
        // must not hand out a "nothing changed" fingerprint — the next
        // run has to read it, not skip on the strength of this one.
        var skippedUnreadable = 0

        // The reserved bookkeeping key is not a file — excluded here or the
        // loop would treat it as one deleted on both sides and try to
        // propagate that.
        for (path in (remoteFiles.keys + localFiles + state.keys)
            .filterNot { it == ROOT_SIG_KEY }
            // A scoped run never visits agreements outside its subtree —
            // to the loop an unlisted file reads as "gone both sides".
            .filter { inScope(it) }
            .distinct()
            .sortedWith(compareBy({ turn(it) }, { it }))) {
            // Between files is the other safe place: every agreement so far
            // is already checkpointed, so stopping here loses nothing.
            SyncInterrupt.check()
            val remote = remoteFiles[path]
            // CONFLICT COPIES NEVER TRAVEL. A `x.conflict-N.ext` is one
            // device's record of a version it could not merge — a local
            // question for its Conflicts screen, written beside the file
            // at the moment of the clash (both sides of the clash make
            // their own). Carried like a file, it landed on every device
            // and sat there after the person had settled it here: resolve
            // on one machine, and the others still list it; wipe a state
            // and it is pulled straight back down. That is the "resolved
            // conflicts that never go away" Jim kept seeing. So they are
            // never pushed, never pulled, and a copy already sitting on the
            // endpoint from before this rule is tidied away — it duplicates
            // a version the device that made it still holds, or chose to
            // let go of when it resolved.
            if (ConflictSet.isConflictName(path.substringAfterLast('/'))) {
                if (remote != null) {
                    onProgress("tidying $path")
                    runCatching { endpoint.delete(remote.ref) }
                        .onSuccess { deleted++; deletedPaths += path }
                }
                if (state.remove(path) != null) checkpoint(state)
                continue
            }
            val hasLocal = path in localFiles
            val known = state[path]

            // READ ONLY WHAT MIGHT HAVE CHANGED.
            //
            // The walk used to open and hash EVERY file on every run, so a
            // sync cost the same whether one file had changed or none had —
            // and on SAF each of those reads is an IPC round trip. The
            // agreement now records the file's size+mtime, so a file whose
            // stat still matches is known-unchanged from the directory
            // listing alone and is never opened.
            //
            // Conservative in the only direction that matters: any doubt —
            // no recorded stat, no stat available, or a stat that moved —
            // falls back to reading and hashing, exactly as before. A missed
            // read would risk data; a redundant one only costs time.
            val nowStat = if (hasLocal) localStats?.get(path) else null
            // AND ONLY A STAT THAT CAN BE BELIEVED (StatTrust): one recorded
            // inside the same tick as the file's own time, or for a file
            // eusync wrote itself, is read once more.
            val believed = hasLocal && StatTrust.trusted(known, nowStat, lookAt, path)
            // The agreed size and time, not believed yet: hashed as a
            // stream against the agreed hash, never loaded to be compared.
            // The agreed file: as good as believed. Anything else (changed,
            // unreadable) goes on to the read below, as a moved stat does.
            val statSaysUnchanged = believed ||
                hasLocal && known != null && nowStat != null && (known.localStat == nowStat || known.localStat.isEmpty()) &&
                local.md5(path) == known.localMd5

            val localBytes: ByteArray?
            val localMd5: String?
            if (!hasLocal) {
                localBytes = null
                localMd5 = null
            } else if (statSaysUnchanged) {
                // Unchanged: keep the hash we already agreed, and do not
                // touch the file. Bytes are fetched lazily below only if
                // some branch actually needs to upload them.
                localBytes = null
                localMd5 = known!!.localMd5
            } else {
                localBytes = local.read(path)
                localMd5 = localBytes?.let { Digest.md5(it) }
            }
            // A file that IS there but cannot be read is not a file we can
            // reason about: treat it as absent, exactly as before this
            // change, rather than pushing a null or deleting the remote.
            val localUsable = hasLocal && (statSaysUnchanged || localBytes != null)
            /** The file's bytes, read on demand — only the branches that
             *  actually push need them. */
            fun bytesOf(): ByteArray? = localBytes ?: local.read(path)

            /**
             * Record an agreement, ALWAYS with the local file's stat as it
             * stands right now.
             *
             * Re-read after a write rather than reused from the pre-loop
             * listing: writing the file changes its mtime, so the stale
             * value would never match again and the file would be re-read
             * on every future run — the exact cost this exists to avoid.
             */
            fun agree(ref: String, remoteSig: String, md5: String) {
                // The stat from the ONE listing pass, never a per-file
                // lookup: on SAF, resolving a single path re-lists every
                // directory on the way down, so asking per file costs more
                // than the walk this whole mechanism exists to shorten.
                //
                // A file this run WROTE has a stale entry in that listing
                // (writing moved its mtime), so its stat is re-read HERE,
                // once, from the tree.
                //
                // It used to record no stat at all and be re-read on the
                // next run. For one changed file that is nothing; for a
                // whole imported cabinet pulled in one go it means every
                // subsequent full walk opens and hashes EVERY file of it
                // again, forever, because the blank never gets filled in
                // unless a later run happens to re-agree it. That is the
                // "even a check shouldn't be so heavy" of a record that has
                // nothing to say (Jim). One stat per file we actually
                // wrote is a fair price for never reading them again.
                //
                // Still blank if the tree cannot answer: an absent stat
                // disables the skip, which is the safe direction.
                val settledStat =
                    if (path in writtenThisRun) local.stat(path).orEmpty()
                    else localStats?.get(path) ?: ""
                // The look's moment goes with the listing's stat. What this
                // run wrote has none: another program may have written the
                // file again between our write and that stat, so it is read
                // once more before its size and time are believed.
                val agreed = FileState(ref, remoteSig, md5, localStat = settledStat, statAt = if (path in writtenThisRun) 0L else lookAt)
                state[path] = agreed
                if (!StatTrust.trusted(agreed, settledStat, lookAt, path)) doubt += path
            }
            /**
             * EUSAFE'S VAULT HEADER IS THE RECORD'S (2026-12-21, third hostile pass): two devices that each heard a fresh
             * "no vault" both wrote a header, and the later push replaced the record's. A header is never pushed over
             * a different one: the record's is taken here, and this device's own, if it names another vault, is kept
             * beside it under a conflict name (never carried), so eusafe here says plainly "a different vault".
             */
            fun takeRecordsHeader(path: String, theirs: ByteArray, ref: String, sig: String?): Boolean {
                if (!isVaultHeader(path)) return false
                val mine = local.read(path) ?: return false
                val theirKey = vaultKeyOf(theirs) ?: return false
                if (vaultKeyOf(mine) != theirKey) {
                    val dir = path.substringBeforeLast('/', "")
                    val name = MergeCore.conflictNameFor(path.substringAfterLast('/'), local.siblingNames(path))
                    local.write(if (dir.isEmpty()) name else "$dir/$name", mine)
                }
                local.write(path, theirs); writtenThisRun += path
                agree(ref, sig ?: "", Digest.md5(theirs))
                return true
            }

            // A file that IS here but could not be read this run (a SAF
            // hiccup, a file mid-write) is not absent. "Treat it as absent"
            // sent it down the missing-local branch, which — with an
            // agreement on record and the remote unchanged — DELETED THE
            // REMOTE COPY as a healed-away file. One failed read of a
            // journal deleted that journal from the server. Skip it: the
            // agreement stands, and the next run reads it again.
            /**
             * THE FILE HERE IS NO LONGER WHAT THIS PASS LISTED. The local
             * side is listed once, at the start; a walk then takes minutes,
             * and the apps keep writing. Judged "unchanged here" from that
             * listing, a file edited since was overwritten by the pull (or
             * deleted, when the folder's copy had gone) with no copy kept.
             * Such a file is left alone for this run; the next one sees
             * both sides changed and keeps both.
             */
            fun movedSinceListed(): Boolean {
                if (path in writtenThisRun) return false
                if (!hasLocal) return local.stat(path) != null
                if (localStats == null || nowStat == null) return false
                return local.stat(path) != nowStat
            }
            fun leftForNextRun() {
                onProgress("$path changed here during the check, left for the next run")
                skippedUnreadable++
            }
            if (hasLocal && !localUsable) {
                onProgress("could not read $path (left for the next run)")
                skippedUnreadable++
                continue
            }
            // Journals are append-only with one writer, and absence on one
            // side proves nothing: a listing that lags a fresh upload, a
            // duplicate that healing trashed, the unreadable-file case
            // above on another device. Deleting the other copy to "follow"
            // that absence is how a device's whole journal — the desktop's
            // only copy of its own — vanished. Journal deletions are never
            // propagated in either direction; the file simply stays.
            // SEALED SEGMENTS (Journal.segmentName) are the exception: a
            // writer retires one on purpose, once a carried snapshot holds
            // its rows, and that deletion must travel; a live journal's
            // absence still proves nothing.
            val journalNeverDeleted = carry || isJournalPath(path) &&
                !com.eumeter.app.domain.sync.Journal.isSegmentName(path.substringAfterLast('/'))
            /**
             * A GENERATED PROJECTION IS NEVER PUSHED.
             *
             * `cabinets/…/<note>.md` is a rendering of rows that already
             * live in data.json and the journals (FILING_CABINET_SPEC §4:
             * "the switch from Obsidian is one-way… nothing is ever read
             * back from a .md"). Every byte of it therefore crosses the
             * wire TWICE — once as the row, once as the picture of the row —
             * and each device renders its own copy, so the two pictures
             * differ in ways nobody asked about and each device pushes its
             * spelling over the other's, forever. A phone that had only ever
             * RECEIVED an imported cabinet spent hours announcing "pushing"
             * for every file in it (Jim).
             *
             * Pull-only, not excluded: a device that has never rendered
             * these still WANTS them locally — that folder is the readable
             * copy of the record, and on a phone it may be the only way the
             * user sees their own prose. It is only the outbound direction
             * that is pointless, because the source of truth is already on
             * its way by the shorter road.
             *
             * The user's OWN files living in cabinets/ (attachments an
             * import copied in) are untouched by this: isCabinetNote matches
             * only the generated .md, never a .png or a .pdf beside it.
             */
            val projectionNeverPushed = ConflictSet.isCabinetNote(path)
            val remoteChanged = remote != null && remote.sig != known?.remoteSig
            val localChanged = localMd5 != null && localMd5 != known?.localMd5

            when {
                remote != null && !localUsable -> {
                    if ((known == null || remoteChanged || journalNeverDeleted) && movedSinceListed()) {
                        leftForNextRun()
                    } else if (known == null || remoteChanged) {
                        onProgress("pulling $path")
                        val bytes = timed { endpoint.download(remote.ref) }
                        local.write(path, bytes); writtenThisRun += path
                        agree(remote.ref, remote.sig ?: "", Digest.md5(bytes))
                        pulled++
                        pulledPaths += path
                        checkpoint(state)
                    } else if (journalNeverDeleted) {
                        // A journal missing HERE is fetched back, not
                        // deleted THERE — absence proves nothing about a
                        // single-writer append-only file.
                        onProgress("pulling $path")
                        val bytes = timed { endpoint.download(remote.ref) }
                        local.write(path, bytes); writtenThisRun += path
                        agree(remote.ref, remote.sig ?: "", Digest.md5(bytes))
                        pulled++
                        pulledPaths += path
                        checkpoint(state)
                    } else if (projectionNeverPushed && remoteOnlyOldCopy(path, remoteFiles)) {
                        // THE MOVE TO home/ (2026-11-20). This device's copy at
                        // the old root went because its copy under home/ was
                        // confirmed HERE — but renderings are never pushed, so
                        // the far side has no home/ copy, and this is its only
                        // readable copy of the note. It stays there (agreement
                        // kept) until a home/ copy is on that side too.
                        Unit
                    } else if (runCatching { local.read(path) }.getOrNull() != null) {
                        // SECOND LOOK before a deletion travels: the file is
                        // here after all (a listing that came back short — SAF
                        // providers do). Nothing is deleted; next run decides.
                        onProgress("$path is still here, left for the next run")
                        skippedUnreadable++
                    } else {
                        // Locally healed away, remote unchanged — propagate.
                        endpoint.delete(remote.ref)
                        state.remove(path)
                        deleted++
                        deletedPaths += path
                        checkpoint(state)
                    }
                }
                remote == null && localUsable -> {
                    if (projectionNeverPushed) {
                        // Ours to render, not to publish. No agreement is
                        // recorded either: there is nothing on the far side
                        // for one to be ABOUT, and inventing one would make
                        // a later real remote copy look like a change.
                        Unit
                    } else if (known == null || localChanged) {
                        onProgress("pushing $path")
                        val dirRef = remoteDirFor(path, remoteDirs)
                        val (ref, sig) = timed {
                            endpoint.uploadNew(
                                dirRef, path.substringAfterLast('/'), bytesOf()!!,
                            )
                        }
                        agree(ref, sig ?: "", localMd5!!)
                        pushed++
                        pushedPaths += path
                        checkpoint(state)
                    } else if (journalNeverDeleted) {
                        // A journal missing THERE is put back, not deleted
                        // HERE: a listing that lagged a fresh upload, or a
                        // twin that duplicate-healing trashed, must not
                        // cost anyone the file. The ordered listing keeps
                        // any twin this creates deterministic.
                        onProgress("pushing $path")
                        val dirRef = remoteDirFor(path, remoteDirs)
                        val (ref, sig) = timed {
                            endpoint.uploadNew(dirRef, path.substringAfterLast('/'), bytesOf()!!)
                        }
                        agree(ref, sig ?: "", localMd5!!)
                        pushed++
                        pushedPaths += path
                        checkpoint(state)
                    } else if (movedSinceListed()) {
                        leftForNextRun()
                    } else {
                        // Remotely healed away, local unchanged — follow.
                        local.delete(path)
                        state.remove(path)
                        deleted++
                        deletedPaths += path
                        checkpoint(state)
                    }
                }
                remote != null && localUsable -> {
                    // FIRST SIGHT (known == null): eusync has never recorded
                    // an agreement for this path, so "changed" is unknowable
                    // — both sides read as changed and the naive answer is a
                    // conflict. That is how ONE device, with nobody to
                    // conflict with, ends up with conflict copies: adopting
                    // an existing folder, reinstalling, or re-picking the
                    // folder wipes the state, and every file is first sight.
                    //
                    // A conflict must mean TWO WRITERS DISAGREED. With no
                    // prior agreement there is no disagreement to report:
                    // compare the actual bytes and take the newer side,
                    // which is the same thing a human would do.
                    if (known == null && projectionNeverPushed) {
                        // First sight of a rendering that exists on both
                        // sides. There is nothing to decide and nothing to
                        // keep: every row it draws is in the record, so the
                        // two copies are two pictures of the same data.
                        // Record the remote as agreed and move on — a
                        // conflict copy here would be litter the user is
                        // then asked to arbitrate, about a file neither
                        // device authored by hand.
                        agree(remote.ref, remote.sig ?: "", localMd5!!)
                        continue
                    } else if (known == null) {
                        val bytes = timed { endpoint.download(remote.ref) }
                        if (Digest.md5(bytes) == localMd5) {
                            // Same content on both sides — just record it.
                            agree(remote.ref, remote.sig ?: "", localMd5!!)
                        } else {
                            // Append-only, single-writer files combine
                            // instead: nothing is lost and the user is never
                            // asked a question they cannot answer.
                            val fused = selfResolve(path, bytesOf()!!, bytes)
                            if (fused != null) {
                                local.write(path, fused); writtenThisRun += path
                                val sig = timed { endpoint.uploadUpdate(remote.ref, fused) }
                                agree(remote.ref, sig ?: "", Digest.md5(fused))
                                pushed++
                                pushedPaths += path
                                // The union brought THEIR lines here too —
                                // it is a pull as much as a push, and the
                                // ingest nudge keys off pulls.
                                pulled++
                                pulledPaths += path
                                checkpoint(state)
                                continue
                            }
                            if (carry && takeRecordsHeader(path, bytes, remote.ref, remote.sig)) { pulled++; pulledPaths += path; checkpoint(state); continue }
                            // No agreement on record and the bytes differ, so
                            // this device genuinely cannot tell which side is
                            // newer — another of the user's own devices may
                            // have written the remote copy. Keep BOTH. The
                            // one thing that must never happen here is
                            // silently dropping a version.
                            val dir = path.substringBeforeLast('/', "")
                            val conflictName = MergeCore.conflictNameFor(
                                path.substringAfterLast('/'), local.siblingNames(path),
                            )
                            val conflictPath =
                                if (dir.isEmpty()) conflictName else "$dir/$conflictName"
                            local.write(conflictPath, bytes)
                            val sig = timed { endpoint.uploadUpdate(remote.ref, bytesOf()!!) }
                            agree(remote.ref, sig ?: "", localMd5!!)
                            conflicts++
                            conflictPaths += conflictPath
                            checkpoint(state)
                        }
                        continue
                    }
                    when {
                        !remoteChanged && !localChanged -> {
                            agree(
                                remote.ref, known?.remoteSig ?: remote.sig ?: "",
                                known?.localMd5 ?: localMd5!!,
                            )
                            // (read and found the same: its look is kept, so a walk cut short does not read it again)
                            if (!believed) confirmed(state)
                        }
                        remoteChanged && !localChanged && movedSinceListed() -> leftForNextRun()
                        remoteChanged && !localChanged -> {
                            onProgress("pulling $path")
                            val bytes = timed { endpoint.download(remote.ref) }
                            local.write(path, bytes); writtenThisRun += path
                            agree(remote.ref, remote.sig ?: "", Digest.md5(bytes))
                            pulled++
                            pulledPaths += path
                            checkpoint(state)
                        }
                        !remoteChanged && localChanged -> {
                            if (projectionNeverPushed) {
                                // Our own rendering drifted from theirs (a
                                // different device wrote that copy). Adopt
                                // the remote as the agreed one and leave the
                                // local file alone — it will be regenerated
                                // from the record anyway, and pushing it
                                // would only start the ping-pong again.
                                agree(remote.ref, remote.sig ?: "", localMd5!!)
                            } else {
                                onProgress("pushing $path")
                                val sig = timed { endpoint.uploadUpdate(remote.ref, bytesOf()!!) }
                                agree(remote.ref, sig ?: "", localMd5!!)
                                pushed++
                                pushedPaths += path
                                checkpoint(state)
                            }
                        }
                        else -> {
                            val bytes = timed { endpoint.download(remote.ref) }
                            if (Digest.md5(bytes) == localMd5) {
                                // Both moved to the SAME content — converged.
                                agree(remote.ref, remote.sig ?: "", localMd5!!)
                            } else {
                                val fused = selfResolve(path, bytesOf()!!, bytes)
                                if (fused != null) {
                                    local.write(path, fused); writtenThisRun += path
                                    val sig = timed { endpoint.uploadUpdate(remote.ref, fused) }
                                    agree(remote.ref, sig ?: "", Digest.md5(fused))
                                    pushed++
                                    pushedPaths += path
                                    // Their lines arrived in the union — a
                                    // pull as much as a push (see above).
                                    pulled++
                                    pulledPaths += path
                                    checkpoint(state)
                                    continue
                                }
                                if (carry && takeRecordsHeader(path, bytes, remote.ref, remote.sig)) { pulled++; pulledPaths += path; checkpoint(state); continue }
                                // True both-sides change: preserve the remote
                                // version under a conflict name the merge
                                // engine recognises, then push ours.
                                val dir = path.substringBeforeLast('/', "")
                                val conflictName = MergeCore.conflictNameFor(
                                    path.substringAfterLast('/'), local.siblingNames(path),
                                )
                                val conflictPath =
                                    if (dir.isEmpty()) conflictName else "$dir/$conflictName"
                                local.write(conflictPath, bytes)
                                val sig = timed { endpoint.uploadUpdate(remote.ref, bytesOf()!!) }
                                agree(remote.ref, sig ?: "", localMd5!!)
                                conflicts++
                                conflictPaths += conflictPath
                                checkpoint(state)
                            }
                        }
                    }
                }
                else -> state.remove(path) // gone everywhere
            }
        }
        // Remember the remote root's shape so the next run can tell at a
        // glance whether anyone else wrote. Stored in the state map under a
        // reserved key — it is sync bookkeeping, never a real file.
        // The SAME probe the next run's skip check will take, so the two can
        // never disagree about what "unchanged" means. Recorded only when it
        // can be taken in full: a half-answer here would authorise a skip on
        // evidence the next run never actually had.
        // (The suite's pass never skips — it is scoped — so it takes no
        // probe: two requests for nothing.)
        if (carry) {
            Unit
        } else if (skippedUnreadable == 0) {
            remoteProbe()?.let { state[ROOT_SIG_KEY] = FileState("", it, "") }
        } else {
            state.remove(ROOT_SIG_KEY)
        }
        // The walk is done — save unconditionally, whatever the coalescing
        // interval says. Everything agreed since the last timed save lives
        // only in memory until this lands, and the caller is about to use
        // this state as the record of a completed run.
        checkpoint(state, force = true)
        return Result(
            pulled, pushed, conflicts, deleted, conflictPaths.toList(),
            pulledPaths = pulledPaths.toList(),
            pushedPaths = pushedPaths.toList(),
            deletedPaths = deletedPaths.toList(),
            skipped = false,
            signature = if (skippedUnreadable == 0) local.statAll()?.let { localSignature(it) } else null,
            listMs = listMs,
            listRequests = listRequests,
            transferMs = transferMs,
            looked = true,
            dirs = remoteDirs.entries.associate { (path, ref) -> ref to path },
        )
    }

    companion object {
        /** How many journals one quick pull asks about by themselves ([Endpoint.sigNow]). */
        const val SIG_NOW_MAX = 4
        const val CONFIRMS_PER_SAVE = 200
        private val EUFILE_PIECE = Regex("\\.eufile\\.[0-9]{4,}$")

        /**
         * Two copies of one CARRIED file as one, where the file's own rules make that certain; null where they do not.
         *  - `.jsonl`: one device's append-only journal (CarryJournal): every line of both.
         *  - eusafe's sealed line files (docs/EUSAFE_FORMAT.md §21): one device's append-only lines, each whole and
         *    sealed: every line of both. eusync opens none of them.
         *  - a piece of a file kept in the vault never changes, but for being EMPTIED when the file is erased for
         *    good: an empty side is that erasure, and it holds.
         */
        /** eusafe's vault header, in the family's carry (`eulock/eulock.json` under any prefix). */
        internal fun isVaultHeader(path: String) = path == "eulock/eulock.json" || path.endsWith("/eulock/eulock.json")
        internal fun vaultKeyOf(b: ByteArray): String? =
            runCatching { org.json.JSONObject(String(b, Charsets.UTF_8)).optString("keyId").takeIf { it.isNotBlank() } }.getOrNull()

        internal fun mergeCarried(path: String, mine: ByteArray, theirs: ByteArray): ByteArray? {
            if (path.endsWith(".jsonl")) return ConflictSet.mergeJournals(String(mine), String(theirs)).toByteArray()
            val name = path.substringAfterLast('/')
            if (name.contains(".eulock") || name.contains(".eushare")) return unionLines(mine, theirs)
            // a piece of a book (eu-common CarryLent): never changes, and empty once the book was taken away everywhere
            if (com.eumeter.common.CarryLent.piece(path) != null && (mine.isEmpty() || theirs.isEmpty())) return ByteArray(0)
            if (EUFILE_PIECE.containsMatchIn(name) && (mine.isEmpty() || theirs.isEmpty())) return ByteArray(0)
            return null
        }

        /** Every line of [mine], then every line of [theirs] not among them. A line that is only the beginning of
         *  another (a write that was cut, then finished elsewhere) goes: the whole one says all it said. */
        private fun unionLines(mine: ByteArray, theirs: ByteArray): ByteArray {
            val seen = LinkedHashSet<String>()
            for (text in listOf(String(mine, Charsets.UTF_8), String(theirs, Charsets.UTF_8)))
                for (line in text.lineSequence()) { val l = line.trim(); if (l.isNotEmpty()) seen += l }
            val sorted = seen.sorted()
            val cut = HashSet<String>()
            for (i in 0 until sorted.size - 1) if (sorted[i + 1].startsWith(sorted[i])) cut += sorted[i]
            val kept = seen.filter { it !in cut }
            return if (kept.isEmpty()) ByteArray(0) else (kept.joinToString("\n") + "\n").toByteArray(Charsets.UTF_8)
        }

        /**
         * The floor between two checkpoint writes.
         *
         * Two seconds: short enough that a crash costs at most a couple of
         * seconds of re-transfer, long enough that a run carrying thousands
         * of files writes the state map tens of times instead of thousands.
         */
        const val CHECKPOINT_MIN_INTERVAL_MS = 2_000L

        /** The folder that holds a record's rooms, each one a sync surface. */
        const val ROOMS_DIR = "rooms"

        /**
         * THE FAMILY'S FOLDER inside the record, on the remote side only
         * (docs/EUSUITE.md). Every unscoped pass leaves it out; the suite's
         * own pass is the only one that touches it.
         */
        const val SUITE_DIR = "eusuite"

        /** Is [path] `eusuite` or anything under it? */
        fun isSuitePath(path: String): Boolean = path == SUITE_DIR || path.startsWith("$SUITE_DIR/")

        /** How deep rooms may nest before the quick paths stop looking. */
        const val ROOM_DEPTH = 2

        /**
         * Every journal directory in this mirror — the record's own, and
         * each room's (nested rooms included, bounded): "journal",
         * "rooms/A/journal", "rooms/A/rooms/B/journal". Only directories
         * that exist. Needs [LocalTree.listDir]; a tree without it answers
         * the root journal only.
         */
        fun journalDirs(local: LocalTree): List<String> {
            val out = mutableListOf<String>()
            fun visit(prefix: String, depth: Int) {
                val here = local.listDir(prefix.trimEnd('/')) ?: return
                if (here.any { (n, d) -> d && n == com.eumeter.app.domain.sync.Journal.DIR_NAME }) {
                    out += prefix + com.eumeter.app.domain.sync.Journal.DIR_NAME
                }
                if (depth >= ROOM_DEPTH) return
                if (here.none { (n, d) -> d && n == ROOMS_DIR }) return
                val rooms = local.listDir(prefix + ROOMS_DIR) ?: return
                for ((name, isDir) in rooms) if (isDir) visit("$prefix$ROOMS_DIR/$name/", depth + 1)
            }
            visit("", 0)
            return out
        }

        /** This writer's journal in every journal directory that has one. */
        fun ownJournalPaths(local: LocalTree, writerId: String): List<String> {
            val file = com.eumeter.app.domain.sync.Journal.fileNameFor(writerId)
            return journalDirs(local).flatMap { dir ->
                val kids = local.listDir(dir) ?: return@flatMap emptyList()
                // The live file, and every sealed segment of ours beside it
                // (a seal made by a quick push must leave with that push).
                kids.filter { (n, d) ->
                    !d && (n == file || com.eumeter.app.domain.sync.Journal.segmentStamp(n, writerId) != null)
                }.map { (n, _) -> "$dir/$n" }
            }
        }

        /**
         * A note's readable copy at the OLD root (`cabinets/…`) whose copy
         * under `home/` is NOT on the remote: deleting it there would leave
         * the far side with neither (RecordPaths, the move to home/).
         */
        fun remoteOnlyOldCopy(path: String, remoteFiles: Map<String, *>): Boolean {
            if (!com.eumeter.common.RecordPaths.isLegacyCopy(path)) return false
            val now = com.eumeter.common.RecordPaths.toCurrent(path) ?: return false
            return now !in remoteFiles
        }

        /**
         * A write in flight, or what a write that was killed left behind:
         * `<name>.part` ([FileTree.write], the phone's SAF tree, SafeFile's
         * `.<name>.part`). Never a file of the record: listed, it was pushed
         * to the folder and pulled onto every other device as one, where
         * nothing ever removed it. Left alone on both sides.
         */
        fun isInFlight(path: String): Boolean = path.endsWith(".part")

        /** Reserved state key holding the remote root's listing signature.
         *  Prefixed so it can never collide with a real relative path. */
        const val ROOT_SIG_KEY = "\u0000root-sig"
    }
}

/** [LocalTree] over a plain directory — the desktop's mirror. */
class FileTree(private val root: java.io.File) : LocalTree {

    private fun resolve(relpath: String): java.io.File {
        val f = java.io.File(root, relpath)
        // The mirror must never escape its root, whatever a path says.
        // (the separator with it: a folder beside the root whose name begins with the root's is not inside it)
        val top = root.canonicalPath; val at = f.canonicalPath
        require(at == top || at.startsWith(top.trimEnd(java.io.File.separatorChar) + java.io.File.separator)) { "path escapes mirror: $relpath" }
        return f
    }

    override fun files(): Set<String> = walk(strict = false)!!

    override fun rootGone(): Boolean = !root.isDirectory || (root.list()?.isEmpty() ?: true)

    /** Null when a folder that exists could not be listed (an I/O error), never a silent hole. A root that does
     *  not exist yet (a first join) is empty, as before. */
    override fun listedFiles(): Set<String>? = walk(strict = true)

    private fun walk(strict: Boolean): Set<String>? {
        val out = mutableSetOf<String>()
        var failed = false
        fun walk(dir: java.io.File, prefix: String) {
            val kids = dir.listFiles()
            if (kids == null) { if (prefix.isNotEmpty() || dir.exists()) failed = true; return }
            for (f in kids) {
                val rel = if (prefix.isEmpty()) f.name else "$prefix/${f.name}"
                if (f.isDirectory) walk(f, rel) else out += rel
            }
        }
        walk(root, "")
        return if (strict && failed) null else out
    }

    override fun read(relpath: String): ByteArray? =
        runCatching { resolve(relpath).readBytes() }.getOrNull()

    override fun md5(relpath: String): String? =
        runCatching { resolve(relpath).inputStream().use { Digest.md5(it) } }.getOrNull()

    override fun delete(relpath: String) {
        runCatching { resolve(relpath).delete() }
    }

    override fun siblingNames(relpath: String): Set<String> =
        resolve(relpath).parentFile?.listFiles()?.mapNotNull { it.name }?.toSet() ?: emptySet()

    override fun stat(relpath: String): String? = runCatching {
        val f = resolve(relpath)
        if (f.isFile) "${f.length()}:${f.lastModified()}" else null
    }.getOrNull()

    override fun listDir(relpath: String): List<Pair<String, Boolean>>? {
        val d = if (relpath.isEmpty()) root else resolve(relpath)
        val kids = d.listFiles() ?: return null
        return kids.map { it.name to it.isDirectory }
    }

    /** ATOMIC: the bytes land under a temp name and are renamed into place,
     *  so a reader — eumeter's folder watcher fires on the first byte — never
     *  sees a half-written journal, and a crash mid-write leaves the old
     *  file whole rather than a truncated one. */
    override fun write(relpath: String, bytes: ByteArray) {
        val f = resolve(relpath)
        f.parentFile?.mkdirs()
        val tmp = java.io.File(f.parentFile, f.name + ".part")
        tmp.writeBytes(bytes)
        try {
            java.nio.file.Files.move(
                tmp.toPath(), f.toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                java.nio.file.StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (e: Exception) {
            runCatching {
                java.nio.file.Files.move(
                    tmp.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                )
            }.getOrElse { f.writeBytes(bytes); tmp.delete() }
        }
    }
}
