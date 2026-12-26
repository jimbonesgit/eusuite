package com.eumeter.eusync

import android.content.Context
import android.content.Intent
import androidx.documentfile.provider.DocumentFile
import com.eumeter.eusync.core.Endpoint
import com.eumeter.eusync.core.LocalTree
import com.eumeter.eusync.core.MirrorSync

/**
 * Android's mirror runner: the sync ALGORITHM lives once in the shared core
 * ([MirrorSync]); this file only teaches it to walk a SAF tree.
 */
class RoomSync(
    private val context: Context,
    private val endpoint: Endpoint,
    private val store: EusyncStore,
    /** True for worker runs — failure text then also considers the
     *  background-only network blocks (Data Saver, app restriction). */
    private val background: Boolean = false,
) {

    companion object {
        /** Worker and UI live in one process; two concurrent mirror runs on
         *  an empty remote once created every folder TWICE (Drive allows
         *  same-name siblings). One sync at a time — and a second request
         *  NEVER blocks behind it (an invisible wait on a long first upload
         *  is indistinguishable from a hang): it fails fast, saying exactly
         *  what the running sync is doing right now. */
        private val LOCK = java.util.concurrent.locks.ReentrantLock()

        @Volatile var runningSince: Long = 0L
            private set

        @Volatile var currentOp: String = ""
            private set

        /** WHERE THE LAST RUN STOOD when it ended — the last live line,
         *  kept after [currentOp] is cleared, so a run that was stopped
         *  (by a person, by the OS, by a newer request) can say in its
         *  history note where it got to. "I want to know where it was"
         *  (Jim, 2026-10-09). */
        @Volatile var lastOp: String = ""

        /** The step alone, without the subject that heads it: what a stopped run was doing, and the vault's own line. */
        @Volatile var lastStep: String = ""
            private set

        /** The family's pass, on the live line and in the history. */
        const val SUITE_SUBJECT = "Family apps"
        const val SUITE_SUBJECT_ROW = "family apps"
        /** The books, carried after the family's small files ([syncBooks]). */
        const val BOOKS_SUBJECT = "eubooks"
        const val REFS_SUBJECT = "eureferences"
        const val VAULT_SUBJECT = "eusafe\u2019s vault"
        const val VAULT_SUBJECT_ROW = "eusafe's vault"
        /** The vault is being carried now (for eusafe's own page, [VaultDoor]). */
        @Volatile var vaultRunning = false
        /** The run holding the lock is eubooks' pass: it gives way ([giveWay]), so a run that finds it waits a
         *  moment for it instead of going away (the timed pass) or queueing behind three minutes of books. */
        @Volatile var booksRunning = false
            private set
        /** Runs waiting for the lock before they have asked for it (EusyncWorker's wait). */
        val wanted = java.util.concurrent.atomic.AtomicInteger(0)
        /** Someone is waiting for the record: what eubooks' pass asks before every piece (BooksPass.giveWay). */
        fun giveWay(): Boolean = wanted.get() > 0 || LOCK.hasQueuedThreads()
        /** What kind of run this is, for the run log (set by the worker at the start of its pass). */
        @Volatile var runKind: String = "run"
        /** eusync's keeping for apps not on this phone (SuiteTree.elsewhere), under filesDir. */
        const val SUITE_ELSEWHERE_DIR = "eusuite-elsewhere"

        /**
         * TRAVEL TOOK WHAT IS SHARED THROUGH ROOMS OFF THIS PHONE (docs/EUSAFE.md §14.30): this phone does not carry the
         * vault ([com.eumeter.eusync.core.VaultPass.LEFT]) and eusafe lets nothing of `with/` through its door any more.
         * The people agreements of every room said which collection files this phone held (their ids, sizes and times):
         * forgotten, file and all. Nothing is lost by it: back from the trip the pass finds nothing here and brings
         * everything from the room. Asked at LEAVE (eusafe asks once more after it removed the folder) and at every run
         * while both are so. An eusafe that does not answer is not "closed": nothing is forgotten then.
         */
        fun forgetPeople(context: Context) = VaultDoor.ask(context).forgetPeople()

        /** How often every room is walked in full regardless of the cheap
         *  check — the foolproof backstop behind the fast path. */
        const val FULL_WALK_EVERY_MS = 24 * 60 * 60_000L
        /** No full walk is re-attempted sooner than this after the last attempt (see EusyncStore.lastWalkAttemptAt). */
        /** How long a run waits for another one before its vault part gives up (that other one carries the vault too). */
        const val VAULT_WAIT_S = 120L
        const val WALK_RETRY_MS = 6 * 60 * 60_000L
    }

    fun sync(
        room: EusyncStore.Room,
        onProgress: (String) -> Unit = {},
        /** Skip the cheap unchanged-check and walk the whole mirror.
         *  Set for runs the user asked for by hand, and for runs that
         *  follow eumeter writing the record — in both cases something is
         *  known to have changed, so a metadata guess must not veto it. */
        thorough: Boolean = false,
        /** ONE file eumeter just wrote and named. When set, that file is
         *  carried on its own — no folder walk — and the run ends. This is
         *  what makes a note taken on the phone appear on the desktop in
         *  seconds instead of after the next full pass. */
        changedPath: String? = null,
        /** QUICK: exchange journals only — push ours if it moved, pull
         *  anyone else's that did. A couple of requests against one folder,
         *  so it can run often; it never reconciles the whole record. */
        quick: Boolean = false,
        /** False: the change feed said nothing here moved (CheapLook): this run sends what is this phone's and does
         *  not list the folders for other devices' changes. Only the timed look ever passes false. */
        far: Boolean = true,
        /** CheapLook.Plan.kind, for the run line. */
        lookNote: String? = null,
        /**
         * What to do when another sync already holds the lock. A run someone
         * ASKED for waits its turn — "quick sync" pressed during a long
         * first-install full walk used to be silently dropped as a
         * "collision", so the press did nothing and nothing said so; the
         * user stared at a stopped spinner while their note sat uncarried
         * until the walk ended. Only the unattended periodic ticks still
         * skip: they come round again on their own, and letting them stack
         * up behind a slow walk would serve nobody.
         */
        waitIfBusy: Boolean = false,
        /**
         * May a QUICK run that cannot exchange (transient listing failure,
         * no writer id yet) fall through into the full reconciliation?
         * True for the unattended periodic tick — it must eventually settle
         * everything. False for hand-pressed quick syncs and eumeter's
         * opportunistic pokes: "Quick sync" silently becoming the most
         * expensive run available is how the button labelled "a few
         * seconds" took minutes (Jim). Declining reports itself and the
         * next periodic pass reconciles properly.
         */
        escalate: Boolean = true,
        /** ONE SUBTREE of this mirror (`rooms/Gym`): a room that is a folder
         *  inside the record gets its own buttons this way (MirrorSync.scope).
         *  A scoped run is partial: it never records a whole-run signature
         *  or a full-walk stamp. */
        scope: String? = null,
    ): MirrorSync.Result {
        if (!LOCK.tryLock()) {
            if (waitIfBusy) {
                // Queue, don't drop: the walk ahead of us finishes, then
                // this (usually journals-only, seconds) runs immediately.
                LOCK.lock()
            } else {
                val secs = (System.currentTimeMillis() - runningSince) / 1000
                // ITS OWN TYPE, because this is the ONE failure that is not a
                // failure. The worker silences it so a collision does not
                // overwrite a good "up to date" note with noise — and it used
                // to silence `IllegalStateException`, which this shared with a
                // REVOCATION, a vanished mirror folder and three write errors.
                // Every one of those is a real breakage that then went
                // unrecorded and unreported, indistinguishable from two runs
                // overlapping.
                throw SyncBusyException(
                    "a sync is already running (${secs}s, now: $currentOp)",
                )
            }
        }
        try {
            runningSince = System.currentTimeMillis()
            // START THIS RUN WITH NO SNAPSHOT, so syncLocked takes a fresh
            // one — and, because it only fills a BLANK, takes it exactly
            // once even when the run re-enters syncLocked (the quick pass
            // escalating to a full one). See lastPreSizes.
            lastPreSizes = null
            // A room's name is a NOUN PHRASE ("your eumeter record"), so
            // any "verb + name" template reads as nonsense — "starting your
            // eumeter record". Say what is happening, and name the room only
            // where it fits.
            // The interrupt flag is NOT reset here. A run is the worker's
            // whole pass over every room, and "Stop" means stop THAT: a
            // reset per room let the next room's sync start fresh a
            // moment after the person pressed Stop, so the button
            // appeared to do nothing (Jim). The worker resets it once,
            // at the start of its pass.
            // EVERY LINE NAMES ITS SUBJECT. The op used to be "checking
            // your record" at the start and then whatever the engine said
            // ("listing rooms/x — 3 folders…") with no subject, so a run
            // over three rooms read as one run that kept restarting. Now
            // each step says which surface it is on.
            // A ROOM KEPT INSIDE THE RECORD HAS ITS OWN NAME ON ITS OWN RUN. Its Sync button runs the record's mirror
            // narrowed to the room's folder (scope), and that run used to announce itself as "Your record": the
            // person pressed a room's button and watched the record start (Jim, 2026-12-08).
            val scopedRoom = if (scope != null && room.kind == "main") inPlaceRooms().firstOrNull { recordRoomScope(it.name) == scope } else null
            val subject = when {
                scopedRoom != null -> "Room \u201C${scopedRoom.name}\u201D"
                room.kind == "main" -> "Your record"
                else -> "Room \u201C${room.name}\u201D"
            }
            currentOp = "$subject: starting"; lastStep = "starting"
            lastOp = currentOp
            // A LONG SILENCE IS A ROW OF ITS OWN (Jim, 2026-12-21: nothing in the history from 18:00 to 19:39, and
            // no way to tell passes that found nothing from passes that never ran). The first run after more than
            // twice the timed pass's period without a look says how long it had been.
            if (changedPath == null || quick) store.lookedAt(room.key).takeIf { it > 0L }?.let { last ->
                val gap = System.currentTimeMillis() - last
                if (gap > com.eumeter.eusync.core.SyncNote.GAP_WORTH_SAYING_MS) {
                    store.addSyncEvent(room.name, ok = true, skipped = true, note = com.eumeter.eusync.core.SyncNote.gapNote(gap))
                }
            }
            // Deliberately NOT reporting "started" here: most runs now end
            // instantly on the fast path, and announcing a carry that never
            // happens makes eumeter flash "carrying…" on every trigger. The
            // first real transfer reports instead (below), so the line only
            // appears when there is actually something to carry.
            // Start the clock now, so the first ping is a real 2s in. A run
            // that ends on the fast path finishes long before that and never
            // announces a carry it did not do.
            var lastPing = System.currentTimeMillis()
            val result = syncLocked(room, thorough, changedPath, quick, escalate, scope = scope, far = far) { rawOp ->
                // THE SUBJECT FOLLOWS THE FILE. A record run carries every
                // room folder under rooms/ too; while it is inside one the
                // line is headed by that room ("Room “Gym” — pushing recent
                // changes"), never "Your record" — nothing may read as a
                // room being part of the record (Jim).
                val (lineSubject, op) = com.eumeter.eusync.core.ChangeSummary.subjectAndWords(subject, rawOp)
                currentOp = "$lineSubject: $op"; lastStep = op
                lastOp = currentOp
                onProgress(op)
                // Keep eumeter's line current during a long carry, without
                // a broadcast per file.
                val now = System.currentTimeMillis()
                if (room.kind == "main" && now - lastPing > 2_000) {
                    lastPing = now
                    // The whole line, subject included, so eumeter's own
                    // status never reads a room's file as the record's.
                    reportRunning(context, room.name, "$lineSubject: $op")
                }
            }.let { r -> if (room.kind == "main") r else r.copy(aside = writtenElsewhere(room)) }
            // EVERY run is recorded, including the ones that ended on the
            // fast path. Hiding those made the history lie by omission: a
            // user watching for "did it check?" saw nothing at all, which
            // reads as eusync not running rather than eusync finding
            // nothing to do. The entry names the fast path explicitly.
            // WHAT actually moved, in the user's own nouns. The journals
            // this run carried are sitting in the mirror right now and each
            // line names its table and carries its row, so "3 for “coffee”,
            // 2 quick notes" costs one read of files we just wrote. Reported
            // by the SAME shared code the desktop uses, so the two devices
            // describe a sync identically.
            // Only journals are described, so a run that moved none needs
            // no digest — and no read of the 14 MB record for names.
            val moved = result.pulledPaths + result.pushedPaths
            val digest = if (moved.none { it.endsWith(".jsonl") }) null else runCatching {
                val dir = DocumentFile.fromTreeUri(
                    context, android.net.Uri.parse(room.localDirUri),
                ) ?: return@runCatching null
                val tree = SafTree(context, dir)
                com.eumeter.eusync.core.JournalDigest.ofBytes(
                    paths = moved,
                    read = { rel -> tree.read(rel) },
                    offsets = lastPreSizes.orEmpty(),
                    // STREAMED: only the metrics array is read, never the
                    // whole record held (it was parsed whole after every run).
                    metricNames = tree.open("data.json")?.use {
                        com.eumeter.eusync.core.JournalDigest.metricNames(it.bufferedReader(Charsets.UTF_8))
                    } ?: emptyMap(),
                )
            }.getOrNull()
            store.addSyncEvent(
                room.name, ok = true, note = result.note(),
                pulled = result.pulledPaths,
                pushed = result.pushedPaths,
                deleted = result.deletedPaths,
                conflicts = result.conflictPaths,
                tookMs = System.currentTimeMillis() - runningSince,
                skipped = result.skipped,
                digest = digest,
            )
            if (room.kind == "main" && changedPath == null) stampInPlaceRooms(result, scope, digest)
            // LOOKED, TOOK, SENT: three times, kept apart (SyncNote.stampsLine), and one plain line in the run log.
            store.stamp(room.key, looked = result.looked && !result.lookFailed, took = result.pulled > 0, sent = result.pushed > 0)
            RunLog.note(context, com.eumeter.eusync.core.SyncNote.runLine(
                runKind + (if (quick) " quick" else if (thorough) " full check" else "") + (scope?.let { " ($it)" } ?: ""),
                if (room.kind == "main") "record" else "room ${room.name}", result, System.currentTimeMillis() - runningSince, lookNote,
            ))
            // THE CHANGE FEED IS CHECKED AGAINST EVERY RUN (CheapLook.done): what this run took and sent must turn up
            // in the feed's next answer, and a run that looked into the folders counts as this part's full look.
            if (room.recipe != "webdav") runCatching {
                Looks.of(context)?.let { cheap ->
                    val agreed = store.loadSyncState(room.key)
                    cheap.done(
                        room.key, com.eumeter.eusync.core.CheapLook.RECORD,
                        looked = far && scope == null && changedPath == null && result.looked && !result.lookFailed,
                        ok = result.tookAll && !result.retrySoon,
                        took = com.eumeter.eusync.core.CheapLook.refs(agreed, result.pulledPaths),
                        sent = com.eumeter.eusync.core.CheapLook.refs(agreed, result.pushedPaths),
                        behind = result.listingBehind.isNotEmpty(), dirs = result.dirs,
                    )
                }
            }
            if (room.kind == "main") {
                // WHAT THIS RUN BROUGHT, AND WHAT EARLIER RUNS BROUGHT THAT EUMETER HAS NOT SAID IT READ (store.owe).
                store.owe(result.pulled)
                val owed = store.owedToEumeter()
                if (owed > result.pulled) RunLog.note(context, "telling eumeter again: $owed file(s) brought here that it has not said it read")
                reportToEumeter(
                    context, true, result.note(), pulled = owed,
                    pushed = result.pushedPaths, startedAt = runningSince,
                )
                store.owedTold()
            } else if (result.pulled > 0) {
                // A ROOM pulled something new. The status line belongs to
                // the main record, so this is an INGEST NUDGE only — same
                // broadcast, flagged so eumeter merges the new lines now
                // instead of leaving them in the folder until its hourly
                // pass (the receive-side half of "why is it minutes late").
                reportToEumeter(context, true, result.note(),
                    pulled = result.pulled, ingestOnly = true)
            }
            return result
        } catch (e: com.eumeter.eusync.core.SyncInterruptedException) {
            // Stopped at a safe point \u2014 by the person, or by the platform
            // (the worker asks for this when Android ends a plain
            // background job at ten minutes, rather than letting the run
            // continue as a zombie). Every agreement made so far is
            // checkpointed, so nothing is lost; the history says exactly
            // that, and says WHO stopped it, instead of recording a failure.
            store.addSyncEvent(
                room.name, ok = true,
                note = (e.message ?: com.eumeter.eusync.core.SyncInterrupt.STOPPED_BY_YOU) +
                    ", nothing lost; the next run carries on",
                tookMs = System.currentTimeMillis() - runningSince,
            )
            throw e
        } catch (e: Exception) {
            android.util.Log.e("eusync", "sync failed: ${room.name}", e)
            val why = Net.describeFailure(context, e, background)
            RunLog.note(context, "$runKind | ${if (room.kind == "main") "record" else "room ${room.name}"} | FAILED: ${why.take(300)}")
            // (a room that stopped because another is in its folder has said so once, with the files' names: not again at every try)
            if (e !is com.eumeter.eusync.core.OtherRoomException) store.addSyncEvent(
                room.name, ok = false, note = why,
                tookMs = System.currentTimeMillis() - runningSince,
            )
            // a run asked of an in-place room that failed is in THAT room's history and on its card too
            if (scope != null && room.kind == "main") inPlaceRooms().firstOrNull { recordRoomScope(it.name) == scope }?.let { r ->
                store.addSyncEvent(r.name, ok = false, note = why, tookMs = System.currentTimeMillis() - runningSince)
                store.putRoom(r.copy(lastSyncNote = "failed: $why"))
            }
            if (room.kind == "main") reportToEumeter(false, why)
            throw e
        } finally {
            runningSince = 0L
            currentOp = ""
            LOCK.unlock()
        }
    }

    /** The shared rooms that are folders inside the record (not mirrors of their own): carried by the record's runs. */
    private fun inPlaceRooms(): List<EusyncStore.Room> = store.rooms().filter { it.kind != "main" && !it.mirrored }

    /**
     * A RECORD RUN IS ALSO EVERY IN-PLACE ROOM'S RUN, AND SAYS SO ON THE ROOM
     * (Jim, 2026-12-08). Each such room is a folder under the record's
     * rooms/, and every pass of the record, quick or full, exchanges it. But
     * only a run narrowed to one room stamped that room: its card read "last
     * carried 6 days ago" while it had crossed minutes before, and its
     * history stayed empty because every event was filed under the record.
     *
     * The time is the last SUCCESSFUL pass that covered the room, moved
     * anything or not. The history gets a row whenever something of the
     * room's moved, and for every run asked of the room itself. A run of one
     * named file (changedPath) covers no room and stamps none.
     */
    private fun stampInPlaceRooms(result: MirrorSync.Result, scope: String?, digest: String?) {
        val now = System.currentTimeMillis()
        for (r in inPlaceRooms()) {
            val own = recordRoomScope(r.name)
            if (scope != null && scope != own && !own.startsWith("$scope/")) continue
            fun mine(paths: List<String>) = paths.filter { it == own || it.startsWith("$own/") }
            val pulled = mine(result.pulledPaths); val pushed = mine(result.pushedPaths)
            val deleted = mine(result.deletedPaths); val conflicts = mine(result.conflictPaths)
            val moved = pulled.size + pushed.size + deleted.size + conflicts.size
            val note = com.eumeter.eusync.core.SyncNote.summarise(
                pulled = pulled.size, pushed = pushed.size, conflicts = conflicts.size, deleted = deleted.size,
                skipped = moved == 0 && result.skipped, declined = result.declined,
            )
            // re-read: the row may have changed while the run was going
            store.rooms().firstOrNull { it.key == r.key }?.let { store.putRoom(it.copy(lastSyncAt = now, lastSyncNote = note)) }
            if (moved > 0 || scope == own) store.addSyncEvent(
                r.name, ok = true, note = note, pulled = pulled, pushed = pushed, deleted = deleted, conflicts = conflicts,
                tookMs = now - runningSince, skipped = moved == 0 && result.skipped,
                // the digest names what moved in the whole run: it is this room's only when the run was this room's
                digest = if (scope == own) digest else null,
            )
        }
    }

    private fun reportToEumeter(ok: Boolean, note: String, pulled: Int = 0) =
        reportToEumeter(context, ok, note, pulled)

    /**
     * THE FAMILY'S PASS (docs/EUSUITE.md): the apps' carry folders to
     * `<record>/eusuite/` and back, on this record's endpoint, with the
     * suite's OWN agreements ([SuitePass.stateKey]). The worker calls it
     * after the record's pass succeeded, in the same run.
     *
     * Never throws for a failure of its own (an app that stops answering, a
     * dropped connection): the record's pass has already counted, and the
     * outcome says what stopped. Returns null when it did not run — not the
     * record, a stood-down device, or another sync holding the lock (an
     * unattended pass; the next one carries it). A Stop is passed on.
     *
     * History: one row under "family apps", only when something moved or it
     * stopped — a quiet suite adds nothing to the list.
     */
    /**
     * WHAT EUSAFE SHARES WITH THE PEOPLE OF A ROOM (eusync-core PeoplePass; docs/EUSAFE.md §14.11): a room with
     * its own storage also carries the sealed collections eusafe put in its carry folder for it, and eusafe is
     * told the room's name. eusync opens none of it. Null when it did not run: the record, a room kept in place,
     * a stood-down device, eusafe absent or its door closed, or another sync holding the lock. With the outcome:
     * whether something in the room's storage was left where it is (too many, too large, more than a pass brings).
     */
    fun syncPeople(room: EusyncStore.Room): Pair<com.eumeter.eusync.core.SuitePass.Outcome, Boolean>? {
        if (room.kind == "main" || !room.mirrored) return null
        if (store.revoked(room.key) != null) return null
        val eusafe = SeamCarryPort.eusafe(context) ?: run { forgetPeople(context); return null }
        if (!LOCK.tryLock()) return null
        try {
            runningSince = System.currentTimeMillis()
            val key = com.eumeter.eusync.core.PeoplePass.stateKey(room.key)
            val state = store.loadSyncState(key)
            val elsewhere = com.eumeter.eusync.core.FileTree(java.io.File(context.filesDir, "people-elsewhere").apply { mkdirs() })
            // what the room held for eusafe past what a pass brings in (PeoplePass, bounded): said in the history
            val leftOut = ArrayList<String>()
            val outcome = com.eumeter.eusync.core.PeoplePass.carry(
                eusafe, room.key, room.name, elsewhere, { endpoint }, state,
                onProgress = { op -> currentOp = "Room \u201C${room.name}\u201D, eusafe: $op"; lastStep = op; lastOp = currentOp },
                onCheckpoint = { store.saveSyncState(key, it) },
                onRefused = { leftOut += it },
            )
            store.saveSyncState(key, state)
            outcome.error?.let { android.util.Log.w("eusync", "eusafe's pass in a room stopped", it) }
            if (outcome.moved || outcome.failed || leftOut.isNotEmpty()) {
                val r = outcome.result
                store.addSyncEvent(
                    room.name, ok = !outcome.failed, note = "eusafe, shared with people here: " + outcome.note() + leftOut.joinToString("") { ". $it" },
                    pulled = r?.pulledPaths.orEmpty(), pushed = r?.pushedPaths.orEmpty(),
                    deleted = r?.deletedPaths.orEmpty(), conflicts = r?.conflictPaths.orEmpty(),
                    tookMs = System.currentTimeMillis() - runningSince,
                )
            }
            return outcome to leftOut.isNotEmpty()
        } finally {
            runningSince = 0L
            currentOp = ""
            LOCK.unlock()
        }
    }

    /**
     * EUSAFE'S VAULT, BOTH WAYS, WITH EVERY RUN OF THE RECORD (eusync-core VaultPass; Jim, 2026-12-20: "the vault
     * SHOULD be synced with quick sync"). Waits for a run in flight rather than being skipped by it: it was asked for.
     * Null when it did not run: not the record, a stood-down device, or that wait ran out (the run in flight carries
     * the vault itself). Never throws for a failure of its own; a Stop is passed on. History: a row when something
     * moved or it stopped.
     */
    fun syncVault(room: EusyncStore.Room): com.eumeter.eusync.core.SuitePass.Outcome? {
        if (room.kind != "main" || !room.mirrored) return null
        if (store.revoked(room.key) != null) return null
        if (!LOCK.tryLock(VAULT_WAIT_S, java.util.concurrent.TimeUnit.SECONDS)) return null
        try {
            runningSince = System.currentTimeMillis()
            vaultRunning = true
            currentOp = "$VAULT_SUBJECT: looking"; lastStep = "looking"
            lastOp = currentOp
            val key = com.eumeter.eusync.core.SuitePass.stateKey(room.key)
            val state = store.loadSyncState(key)
            val elsewhere = com.eumeter.eusync.core.FileTree(java.io.File(context.filesDir, SUITE_ELSEWHERE_DIR).apply { mkdirs() })
            val outcome = try {
                com.eumeter.eusync.core.VaultPass.run(
                    SeamCarryPort.vault(context), elsewhere, endpoint, state,
                    onProgress = { op -> currentOp = "$VAULT_SUBJECT: $op"; lastStep = op; lastOp = currentOp },
                    onCheckpoint = { store.saveSyncState(key, it) },
                )
            } catch (e: com.eumeter.eusync.core.SyncInterruptedException) {
                throw e
            } catch (e: Exception) {
                com.eumeter.eusync.core.SuitePass.Outcome(null, 0, e)
            }
            store.saveSyncState(key, state)
            // in words a person can act on (no network, signed out), as the record's own failures are
            val said = outcome.error?.let { com.eumeter.eusync.core.SuitePass.Outcome(outcome.result, outcome.adopted, Exception(Net.describeFailure(context, it, background), it)) } ?: outcome
            store.setVault(room.key, System.currentTimeMillis().takeIf { !outcome.failed && !outcome.vaultLeft }, said.error?.message)
            outcome.error?.let { android.util.Log.w("eusync", "eusafe's vault was not carried", it) }
            if (outcome.moved || outcome.failed) store.addSyncEvent(
                VAULT_SUBJECT_ROW, ok = !outcome.failed, note = com.eumeter.eusync.core.VaultPass.note(said).orEmpty(),
                pulled = outcome.result?.pulledPaths.orEmpty(), pushed = outcome.result?.pushedPaths.orEmpty(),
                tookMs = System.currentTimeMillis() - runningSince,
            )
            return said
        } finally {
            vaultRunning = false
            runningSince = 0L
            currentOp = ""
            LOCK.unlock()
        }
    }

    /**
     * eubooks' places, highlights and books, both ways (eusync-core BooksPass), when it is due. [asked]: the person pressed
     * for a sync. [whole]: a full check, which gives a library more time. Null when there was nothing to do or a run was
     * in flight. Never throws for a failure of its own; a Stop is passed on.
     */
    fun syncBooks(
        room: EusyncStore.Room, asked: Boolean, whole: Boolean,
        /** How long the pieces of books may take this time: a run that came for the record gives them
         *  BooksPass.BUDGET_ALONGSIDE_MS, the books' own lane (EusyncWorker.booksSoon) BUDGET_MS. */
        budgetMs: Long = if (whole) com.eumeter.eusync.core.BooksPass.BUDGET_FULL_MS else com.eumeter.eusync.core.BooksPass.BUDGET_MS,
        /** False: the change feed said eubooks' folder did not move (CheapLook): only what waits here is a reason to run. */
        far: Boolean = true,
    ): com.eumeter.eusync.core.BooksPass.Outcome? {
        val pass = com.eumeter.eusync.core.BooksPass
        if (room.kind != "main" || !room.mirrored || store.revoked(room.key) != null) return null
        val tree = SeamCarryPort.books(context) ?: return null
        val key = pass.stateKey(room.key)
        val state = store.loadSyncState(key)
        val waiting = runCatching { pass.waiting(tree, state) }.getOrDefault(false)
        if (!far && !waiting) return null
        if (!pass.due(asked || whole, waiting, store.booksAt(room.key), System.currentTimeMillis())) return null
        if (!LOCK.tryLock()) return null
        try {
            runningSince = System.currentTimeMillis()
            booksRunning = true
            currentOp = "$BOOKS_SUBJECT: looking"; lastStep = "looking"
            lastOp = currentOp
            val elsewhere = com.eumeter.eusync.core.FileTree(java.io.File(context.filesDir, SUITE_ELSEWHERE_DIR).apply { mkdirs() })
            val outcome = pass.run(tree, elsewhere, endpoint, state, budgetMs,
                onProgress = { op -> currentOp = "$BOOKS_SUBJECT: $op"; lastStep = op; lastOp = currentOp }, onCheckpoint = { store.saveSyncState(key, it) },
                // the record never waits for a library: asked before every piece
                giveWay = { giveWay() })
            RunLog.note(context, "$runKind | eubooks | sent ${outcome.sent}, brought ${outcome.brought}" +
                (if (outcome.more) ", more to carry" else "") + (if (outcome.failed) ", stopped: ${outcome.pass.error?.message?.take(160)}" else "") +
                " | ${(System.currentTimeMillis() - runningSince) / 1000} s of at most ${budgetMs / 1000} s")
            store.saveSyncState(key, state)
            store.setBooksAt(room.key, System.currentTimeMillis())
            outcome.pass.error?.let { android.util.Log.w("eusync", "eubooks' pass stopped", it) }
            pass.note(outcome)?.let { note ->
                store.addSyncEvent(SUITE_SUBJECT_ROW, ok = !outcome.failed, note = note, pulled = outcome.pass.result?.pulledPaths.orEmpty(),
                    pushed = outcome.pass.result?.pushedPaths.orEmpty(), tookMs = System.currentTimeMillis() - runningSince)
            }
            return outcome
        } finally {
            booksRunning = false
            runningSince = 0L
            currentOp = ""
            LOCK.unlock()
        }
    }

    /**
     * EUREFERENCES' PDFs, ONE AT A TIME (eusync-core RefsPass; Jim, 2026-12-21: "phone app doesnt need to store whole
     * pdf library, keep it available to download"). Only the pieces of what eureferences on this phone asked for are
     * brought. It runs when a wanted piece is not here yet, when something of eureferences' waits to be sent, or (with
     * [far]) at the books' rhythm to look; never otherwise. [wait]: eureferences asked for it now (`carryNow`) and its
     * person is watching: wait for a run in flight instead of leaving it. A library never holds the record: it gives
     * way before every piece. Null when there was nothing to do.
     */
    fun syncRefs(
        room: EusyncStore.Room, asked: Boolean, whole: Boolean, budgetMs: Long, far: Boolean = true, wait: Boolean = false,
    ): com.eumeter.eusync.core.RefsPass.Outcome? {
        val pass = com.eumeter.eusync.core.RefsPass
        if (room.kind != "main" || !room.mirrored || store.revoked(room.key) != null) return null
        val refs = runCatching { SeamCarryPort.references(context) }.getOrNull() ?: return null
        val key = pass.stateKey(room.key)
        val state = store.loadSyncState(key)
        val lacking = pass.lacking(refs.here, refs.want)
        val waiting = runCatching { pass.waiting(refs.tree, state) }.getOrDefault(false)
        // WANTED AND NOT IN THE FOLDER (the computer has not lent it yet): a whole pass found that out once; the same
        // want is looked for again only when the folder is looked into anyway ([far]) or eureferences asks ([wait]).
        val lack = refs.want.keys.sorted().joinToString("\n").hashCode().toString()
        val worthLooking = lacking && (far || wait || store.refsLack(room.key) != lack)
        if (!worthLooking && !waiting && !(far && com.eumeter.eusync.core.BooksPass.due(asked || whole, false, store.refsAt(room.key), System.currentTimeMillis()))) return null
        if (wait) LOCK.lock() else if (!LOCK.tryLock()) return null
        try {
            runningSince = System.currentTimeMillis()
            booksRunning = true
            currentOp = "$REFS_SUBJECT: looking"; lastStep = "looking"
            lastOp = currentOp
            val elsewhere = com.eumeter.eusync.core.FileTree(java.io.File(context.filesDir, SUITE_ELSEWHERE_DIR).apply { mkdirs() })
            val outcome = pass.run(refs.tree, refs.want, elsewhere, endpoint, state, budgetMs,
                onProgress = { op -> currentOp = "$REFS_SUBJECT: $op"; lastStep = op; lastOp = currentOp }, onCheckpoint = { store.saveSyncState(key, it) },
                giveWay = { !wait && giveWay() })
            RunLog.note(context, "$runKind | eureferences | wanted ${refs.want.size} file(s), brought ${outcome.result?.pulled ?: 0} piece(s), ${outcome.whole.size} whole, sent ${outcome.result?.pushed ?: 0}" +
                (if (outcome.more) ", more to carry" else "") + (if (outcome.failed) ", stopped: ${outcome.books.pass.error?.message?.take(160)}" else "") +
                " | ${outcome.result?.listRequests ?: 0} listings, ${(System.currentTimeMillis() - runningSince) / 1000} s of at most ${budgetMs / 1000} s")
            store.saveSyncState(key, state)
            store.setRefsAt(room.key, System.currentTimeMillis())
            val still = !outcome.more && !outcome.failed && pass.lacking(runCatching { refs.tree.statAll()?.keys }.getOrNull() ?: refs.here, refs.want)
            store.setRefsLack(room.key, if (still) lack else "")
            pass.note(outcome)?.let { note ->
                store.addSyncEvent(SUITE_SUBJECT_ROW, ok = !outcome.failed, note = note, pulled = outcome.result?.pulledPaths.orEmpty(),
                    pushed = outcome.result?.pushedPaths.orEmpty(), tookMs = System.currentTimeMillis() - runningSince)
            }
            return outcome
        } finally {
            booksRunning = false
            runningSince = 0L
            currentOp = ""
            LOCK.unlock()
        }
    }

    fun syncSuite(room: EusyncStore.Room): com.eumeter.eusync.core.SuitePass.Outcome? {
        if (room.kind != "main" || !room.mirrored) return null
        // Stood down for this record = stood down for the family's folder too.
        if (store.revoked(room.key) != null) return null
        if (!LOCK.tryLock()) return null
        try {
            runningSince = System.currentTimeMillis()
            currentOp = "$SUITE_SUBJECT: starting"; lastStep = "starting"
            lastOp = currentOp
            val key = com.eumeter.eusync.core.SuitePass.stateKey(room.key)
            val state = store.loadSyncState(key)
            // Files of apps not on this phone, kept until they arrive: eusync's own private folder.
            val elsewhere = com.eumeter.eusync.core.FileTree(
                java.io.File(context.filesDir, SUITE_ELSEWHERE_DIR).apply { mkdirs() },
            )
            val outcome = com.eumeter.eusync.core.SuitePass(
                SeamCarryPort.suite(context, elsewhere), endpoint,
                onProgress = { op -> currentOp = "$SUITE_SUBJECT: $op"; lastStep = op; lastOp = currentOp },
                onCheckpoint = { store.saveSyncState(key, it) },
                // eubooks and eureferences have passes of their own: a library is never carried by the hour
                leaveOut = { com.eumeter.eusync.core.BooksPass.leftOutOfSuite(it) || com.eumeter.eusync.core.RefsPass.leftOutOfSuite(it) },
            ).run(state)
            store.saveSyncState(key, state)
            store.setLastSuiteAt(room.key, System.currentTimeMillis())
            outcome.error?.let { android.util.Log.w("eusync", "family apps' pass stopped", it) }
            if (outcome.moved || outcome.failed) {
                val r = outcome.result
                store.addSyncEvent(
                    SUITE_SUBJECT_ROW, ok = !outcome.failed, note = outcome.note(),
                    pulled = r?.pulledPaths.orEmpty(), pushed = r?.pushedPaths.orEmpty(),
                    deleted = r?.deletedPaths.orEmpty(), conflicts = r?.conflictPaths.orEmpty(),
                    tookMs = System.currentTimeMillis() - runningSince,
                    digest = outcome.digest(),
                )
            }
            return outcome
        } finally {
            runningSince = 0L
            currentOp = ""
            LOCK.unlock()
        }
    }

    /**
     * Per-journal byte offsets captured at state load — where THIS RUN's
     * news begins in each journal. See the digest.
     *
     * NULL means "not yet taken this run", and that distinction is the
     * whole point. syncLocked is re-entered when a quick pass escalates to
     * a full one, and the old code re-snapshotted on the way through —
     * against a state the quick pass had ALREADY advanced. The offsets then
     * pointed at the end of what had just been carried, so the second
     * reading either counted nothing or, once an agreement had been
     * dropped, left the path with NO mark at all — which the digest then
     * read as "count the whole file": a metric tapped three times reported
     * as 172 (Jim). First write wins; every later attempt in the same run
     * leaves the original marks alone.
     *
     * A path ABSENT from this map is deliberate and meaningful: it is a
     * journal with no agreement on record, which is the same condition that
     * makes the full walk re-upload it whole. JournalDigest names that as a
     * re-send rather than inventing a count for it.
     */
    @Volatile private var lastPreSizes: Map<String, Long>? = null

    /** eumeter keeps this room in another folder than the one carried ([com.eumeter.eusync.core.RoomFolder.writtenElsewhere]); null: no, or it cannot be told. */
    private fun writtenElsewhere(room: EusyncStore.Room): String? = runCatching {
        val base = store.baseFolderUri ?: return null
        val rooms = DocumentFile.fromTreeUri(context, android.net.Uri.parse(base))?.findFile("rooms")?.takeIf { it.isDirectory } ?: return null
        val beside = rooms.listFiles().filter { it.isDirectory }.mapNotNull { d -> d.name?.let { it to d } }.toMap()
        com.eumeter.eusync.core.RoomFolder.writtenElsewhere(room.name, store.roomIs(room.key)?.uid, beside.keys) { n ->
            beside.getValue(n).findFile("data.json")?.let { f -> context.contentResolver.openInputStream(f.uri)?.use { com.eumeter.eusync.core.RoomFolder.id(it.readBytes()) } }
        }
    }.getOrNull()

    /** A walk may be (re)attempted for [room]: hand-pressed thorough runs always; otherwise not within WALK_RETRY_MS of the last attempt,
     *  and not on mobile data when the person chose "Wi-Fi only for the full check" ([Net.holdFullCheck]). Every unattended walk
     *  (the nightly one, an escalation) passes through here; a hand-pressed Full check (thorough) never does. */
    private fun walkRetryOk(room: EusyncStore.Room): Boolean =
        System.currentTimeMillis() - store.lastWalkAttemptAt(room.key) >= WALK_RETRY_MS &&
            !Net.holdFullCheck(context)

    private fun syncLocked(
        room: EusyncStore.Room,
        thorough: Boolean,
        changedPath: String?,
        quick: Boolean,
        escalate: Boolean,
        /** A quick exchange declined and the periodic tick is escalating:
         *  the walk is the thing that settles it, so go straight there. */
        walkNow: Boolean = false,
        scope: String? = null,
        far: Boolean = true,
        onProgress: (String) -> Unit,
    ): MirrorSync.Result {
        require(room.mirrored) { "room has no local mirror" }
        val root = DocumentFile.fromTreeUri(context, android.net.Uri.parse(room.localDirUri))
            ?: throw IllegalStateException("local mirror folder is gone: re-choose the rooms folder")

        // REVOKED? Asked BEFORE anything is read or written, because a
        // device that has been removed must not push one last time on its
        // way out. The list lives in the folder this device already has, so
        // the check costs one small local read.
        //
        // Fails OPEN: an unreadable or missing list revokes nobody. A
        // corrupt file must never lock every device out of its own record.
        checkRevoked(room, FixedRooms.tree(room, SafTree(context, root)))

        // THIS ROOM, AND NO OTHER, on both sides (eusync-core RoomFolder): asked before anything goes either way.
        if (room.kind != "main" && scope == null) {
            val known = store.roomIs(room.key)
            val kept = RoomsHere.beside(context, store, room)
            val now = try {
                com.eumeter.eusync.core.RoomFolder.check(room.name, SafTree(context, root), endpoint, store.loadSyncState(room.key), known, room.hosting, far, kept)
            } catch (e: com.eumeter.eusync.core.OtherRoomException) {
                // Once a cause, not at every try: with the names of what is in the other storage too (the run log has them all).
                if (store.rooms().firstOrNull { it.key == room.key }?.lastSyncNote?.contains(e.message.orEmpty()) != true) {
                    val there = com.eumeter.eusync.core.RoomFolder.alsoThere(store.loadSyncState(room.key))
                    RunLog.note(context, "room ${room.name} stopped: another room is in its folder. In the shared room's storage too, ${there.size} file(s): " + there.joinToString(", "))
                    store.addSyncEvent(room.name, ok = false, note = e.message.orEmpty(), pushed = there)
                }
                throw e
            }
            if (now != null && now != known) store.setRoomIs(room.key, now)
        }
        // The folder as this pass writes to it: no other room's record comes in (eusync-core RoomFolder.Guarded).
        val folder: com.eumeter.eusync.core.LocalTree = SafTree(context, root).let {
            if (room.kind == "main") it else com.eumeter.eusync.core.RoomFolder.Guarded(room.name, it, RoomsHere.beside(context, store, room)) { store.roomIs(room.key) }
        }

        val state = store.loadSyncState(room.key)
        // WHERE THIS RUN'S NEWS BEGINS, per journal: the size each file had
        // when the last sync agreed on it. The digest reads only past these
        // marks — what is being synced that is NEW, never the journal's
        // whole history re-counted (Jim). Snapshotted before the engine
        // mutates the state under us.
        // ONLY IF NOT ALREADY TAKEN — see lastPreSizes. A re-entry (quick
        // escalating to full) must keep the marks from before the quick
        // pass moved anything, or the digest describes the wrong window.
        if (lastPreSizes == null) {
            lastPreSizes = state.mapValues { (_, f) ->
                f.localStat.substringBefore(':').toLongOrNull() ?: 0L
            }
        }

        // ── The quick path: one named file, no walk ─────────────────────
        // eumeter told us exactly what it wrote, so there is nothing to
        // discover. Declines (returns null) whenever it cannot be certain —
        // the remote moved too, the file is gone — and then we fall through
        // to an ordinary run, which knows how to reconcile properly.
        // Carried alongside a quick exchange when both were asked for, so
        // the named file goes up AND everyone else's changes come back —
        // one round trip, not a push that forgets to listen.
        var namedPush: MirrorSync.Result? = null
        // NOT IN THIS MIRROR = NOTHING TO PUSH HERE. eumeter names the ONE
        // file it wrote — its main-record journal — and the worker hands
        // that same name to every mirrored room. A shared room this phone
        // has never written in has no such file, and syncOnePath's null
        // for "missing locally" was read as "needs a full check": every
        // quick sync from eumeter walked every such room in full, holding
        // the lock and turning a seconds-long press into minutes. Absence
        // is answered here, before the engine is asked, so a missing file
        // simply falls through to the ordinary quick exchange.
        val namedMissing = changedPath != null &&
            FixedRooms.tree(room, folder).stat(changedPath) == null
        if (changedPath != null && !namedMissing) {
            namedPush = MirrorSync(
                FixedRooms.tree(room, folder), endpoint, onProgress,
                onCheckpoint = { store.saveSyncState(room.key, it) },
                scope = scope,
            ).syncOnePath(state, changedPath)
            if (namedPush != null) {
                store.saveSyncState(room.key, state)
                // Only a carry that actually MOVED bytes invalidates the
                // whole-run fingerprint. syncOnePath returns skipped=true
                // when the file was already agreed — nothing changed under
                // the mirror, so throwing the fingerprint away there just
                // condemns the next full pass to a walk it did not need.
                // That is what made every pass thorough: the 15-minute
                // quick pass wiped the fingerprint on every quiet cycle.
                if (!namedPush.skipped) store.setSyncSignature(room.key, null)
                if (!quick) return namedPush
            } else {
                // Could not be carried on its own — a full run must settle
                // it, so do not report a quick success. And a HAND-PRESSED
                // quick must not quietly become that full run either (the
                // same rule the quick block below states): say so, and the
                // periodic pass escalates and reconciles on its own.
                if (quick && !(escalate && walkRetryOk(room))) {
                    throw java.io.IOException(
                        "couldn't exchange quickly: the next full pass will catch up",
                    )
                }
                onProgress("that file needs a full check")
                if (quick) return syncLocked(room, thorough, null, false, escalate, walkNow = true, scope = scope, onProgress = onProgress)
            }
        }

        // ── The ORDINARY run: carry what changed here, then the quick exchange ──
        //
        // This is the run eumeter asks for after every backup — after every
        // capture, every note closed, every room left. It used to be the
        // full walk below whenever the fingerprint had been dropped, and
        // the fingerprint drops every time anything moves; so every
        // capture ended in minutes of listing cabinet folders that have
        // not changed since they were imported, with the hand-pressed
        // quick sync queued behind it (Jim, repeatedly). The walk is now
        // reserved for what only a walk can do — the first run of a
        // surface, the night-gated daily backstop, a hand-pressed Full
        // check, and settling a declined exchange — and the ordinary run
        // costs one local listing plus a request or two per file that
        // actually moved.
        val lastWalk = store.lastFullWalkAt(room.key)
        val ordinary = !quick && !thorough && !walkNow &&
            // A surface with no agreements at all has never been walked:
            // nothing but the walk can bring its far side down.
            state.keys.any { it != MirrorSync.ROOT_SIG_KEY } &&
            // The daily walk, when it is owed and the hour is right — and
            // not retried every tick after a walk that failed (walkRetryOk).
            !(lastWalk != 0L && com.eumeter.eusync.core.WalkSchedule.due(lastWalk) && walkRetryOk(room))
        var localCarry: MirrorSync.Result? = null
        if (ordinary) {
            onProgress("sending what changed on this device")
            localCarry = MirrorSync(
                FixedRooms.tree(room, folder), endpoint, onProgress,
                onCheckpoint = { store.saveSyncState(room.key, it) },
                scope = scope,
            ).pushLocalChanges(state)
            if (localCarry != null) store.saveSyncState(room.key, state)
        }
        // A tree that cannot list itself cheaply falls through to the walk,
        // which reads everything and needs no listing to be trusted.
        val exchange = quick || localCarry != null

        // ── Quick exchange: journals both ways, nothing else ────────────
        if (exchange) {
            val mirror = MirrorSync(
                FixedRooms.tree(room, folder), endpoint, onProgress,
                onCheckpoint = { store.saveSyncState(room.key, it) },
                scope = scope,
            )
            val me = store.writerId
            // Ours up first — a change you just made should leave before we
            // spend time asking what everyone else did. Already done when a
            // named file was carried above.
            var pushed: MirrorSync.Result? = namedPush
            // Did OUR journal fail to go? syncOnePath answers null both
            // when there is no journal yet (nothing to send — fine) and
            // when the remote copy has moved from the agreement (a push
            // now would clobber it — a full run must settle it). The
            // second case used to vanish here: pushed stayed null, the
            // pull below succeeded, and the run reported "up to date"
            // with this phone's newest rows still sitting on the phone —
            // on every quick pass, until a full walk happened to run.
            //
            // DECIDED BEFORE THE PULL. A pull that ran first and then
            // fell through to the decline path reported pulled=0, so the
            // journals it had just written were never handed to eumeter's
            // ingest. Declined means: nothing pulled here, the walk (or
            // the next pass) carries both ways.
            var ownDeclined = false
            val tree = FixedRooms.tree(room, folder)
            val roomPushes = mutableListOf<MirrorSync.Result>()
            if (me != null) {
                val ownPath = "${com.eumeter.app.domain.sync.Journal.DIR_NAME}/$me.jsonl"
                if (pushed == null) {
                    onProgress("sending your recent changes")
                    pushed = mirror.syncOnePath(state, ownPath)
                    if (pushed == null && tree.stat(ownPath) != null) ownDeclined = true
                }
                // EVERY ROOM'S JOURNAL TOO — rooms/<r>/journal/<me>.jsonl,
                // which the quick pass never carried: an in-room capture
                // crossed only on the six-hourly walk.
                if (!ownDeclined) {
                    for (path in MirrorSync.ownJournalPaths(tree, me)) {
                        if (path == ownPath) continue
                        val r = mirror.syncOnePath(state, path)
                        if (r == null) { ownDeclined = true; break }
                        roomPushes += r
                    }
                }
            }
            // PULL REGARDLESS OF WHETHER OUR PUSH GOT OUT.
            //
            // This used to be `if (ownDeclined) null else ...`, and that one
            // coupling is why nothing came DOWN from the desktop for days at
            // a time. ownDeclined means our own journal's remote copy has
            // moved from the recorded agreement, so pushing would clobber
            // it — a real reason not to push, and no reason at all not to
            // listen. pullRecentChanges never pushes, never deletes, and
            // explicitly refuses to write over a local copy that has moved
            // (see its doc): it is safe in exactly the situation the decline
            // describes.
            //
            // With them coupled, one stuck journal turned EVERY 15-minute
            // pass into a no-op that threw, so the phone kept pushing
            // through other paths while receiving nothing — the "stuff goes
            // up but never comes down" asymmetry (Jim). Uncoupled, a phone
            // that cannot speak can still hear.
            if (far) onProgress("checking for changes from other devices")
            // NOT FAR: the change feed was asked a moment ago and said nothing here moved (CheapLook, the timed look
            // only). The look was made, by one request for everything; no folder is listed.
            val got = if (far) mirror.pullRecentChanges(state, me) else MirrorSync.Result(0, 0, 0, 0, skipped = true, looked = true)
            store.saveSyncState(room.key, state)
            if (ownDeclined) onProgress("this device's journal needs a full check")
            // THE LOOK FAILED AND OURS WENT: NOT "nothing had changed". With `got` null (the folder's listing
            // failed) and our own push fine, this returned a quiet success that read "nothing had changed here or
            // in the folder" about a folder it had not been able to see. It says so now (Result.lookFailed), and
            // the worker asks again in a minute instead of leaving it to the next timed pass.
            if (pushed != null || got != null) {
                val pushedCount = (pushed?.pushed ?: 0) + roomPushes.sumOf { it.pushed } +
                    (localCarry?.pushed ?: 0)
                val moved = (got?.pulled ?: 0) > 0 || pushedCount > 0
                // A file the targeted carry could not settle (moved on
                // both sides) is owed to the walk, same as a declined
                // journal: drop the fingerprint so the next walk runs.
                val leftForWalk = (localCarry?.declined ?: 0) > 0
                // ONLY invalidate when the folder actually moved. A quiet
                // quick pass — the overwhelmingly common case, every 15
                // minutes — must leave the fingerprint standing, or the
                // next full pass is forced to walk for no reason.
                //
                // A DECLINED PUSH invalidates too. Now that a decline no
                // longer stops the pull, this run can succeed with our own
                // journal still stuck — and a stuck journal that nothing
                // ever escalates is just silent data loss with a green
                // tick. Dropping the fingerprint makes the next full pass
                // actually walk and settle it, instead of skipping on a
                // "nothing changed" that was never true for this file.
                if (moved || ownDeclined || leftForWalk) store.setSyncSignature(room.key, null)
                return MirrorSync.Result(
                    pulled = got?.pulled ?: 0,
                    pushed = pushedCount,
                    conflicts = 0,
                    deleted = 0,
                    pulledPaths = got?.pulledPaths ?: emptyList(),
                    pushedPaths = (localCarry?.pushedPaths ?: emptyList()) +
                        (pushed?.pushedPaths ?: emptyList()) + roomPushes.flatMap { it.pushedPaths },
                    skipped = (got?.pulled ?: 0) == 0 && pushedCount == 0,
                    listRequests = (got?.listRequests ?: 0) + (pushed?.listRequests ?: 0) +
                        roomPushes.sumOf { it.listRequests } + (localCarry?.listRequests ?: 0),
                    listMs = (got?.listMs ?: 0L) + (pushed?.listMs ?: 0L) + roomPushes.sumOf { it.listMs } +
                        (localCarry?.listMs ?: 0L),
                    transferMs = (got?.transferMs ?: 0L) + (pushed?.transferMs ?: 0L) +
                        roomPushes.sumOf { it.transferMs } + (localCarry?.transferMs ?: 0L),
                    declined = (localCarry?.declined ?: 0) + (if (ownDeclined) 1 else 0),
                    untaken = got?.untaken ?: emptyList(),
                    looked = got != null,
                    lookFailed = got == null,
                    retrySoon = got == null || got.retrySoon,
                    listingBehind = got?.listingBehind ?: emptyList(),
                    dirs = got?.dirs ?: emptyMap(),
                )
            }
            // ESCALATION IS RATIONED. The periodic tick may escalate a
            // declined exchange into the full walk — but a decline is
            // sticky until a walk settles it, and a walk that dies partway
            // settles nothing, so "escalate on every periodic tick" was a
            // walk every fifteen minutes for as long as the journal stayed
            // stuck. One attempt per WALK_RETRY_MS; the ticks between say
            // so honestly instead.
            if (!escalate || !walkRetryOk(room)) {
                if (escalate && Net.holdFullCheck(context)) throw java.io.IOException(
                    "couldn't exchange quickly: the full check waits for Wi-Fi",
                )
                // A hand-pressed "Quick sync" (or eumeter's opportunistic
                // poke) whose exchange declined must NOT silently become
                // the most expensive run available — that was the button
                // labelled "a few seconds" taking minutes. And it must not
                // pretend to have carried either: returning a quiet
                // "success" here refreshed the last-carried stamp and kept
                // every staleness nudge asleep while nothing actually
                // moved. Declining is a FAILURE of this run — say so, let
                // the ordinary failure surfacing show it, and the periodic
                // pass escalates and reconciles on its own.
                throw java.io.IOException(
                    "couldn't exchange quickly: the next full pass will catch up",
                )
            }
            onProgress("couldn't exchange quickly, checking properly")
        }
        // Hand back last run's signature: when nothing local changed and the
        // remote root looks the same, the whole recursive listing is skipped.
        val priorSignature: String? = if (thorough) null else store.syncSignature(room.key)
            ?.takeIf {
                // Night-gated daily backstop (WalkSchedule): the full
                // walk waits for the quiet hours — a quick sync must
                // not queue behind a surprise afternoon reconciliation.
                // Badly overdue still walks whatever the hour.
                //
                // lastFullWalkAt == 0 means NO WALK EVER RECORDED — and
                // due(0) is "56 years overdue", which latched this gate
                // open PERMANENTLY on any store that has a signature
                // but no walk stamp (a restored store): every single
                // pass walked fully until one completed. A signature
                // with no stamp is trusted; the daily cadence resumes
                // the moment a full walk stamps the clock.
                //
                // And a due walk that was ATTEMPTED within WALK_RETRY_MS
                // and did not finish is not attempted again yet.
                val lastWalk = store.lastFullWalkAt(room.key)
                lastWalk == 0L ||
                    !com.eumeter.eusync.core.WalkSchedule.due(lastWalk) ||
                    !walkRetryOk(room)
            }
        // No fingerprint to hand back = this run WILL walk: stamp the attempt
        // now, so a walk that dies partway is not asked for again next tick.
        if (priorSignature == null) store.setLastWalkAttemptAt(room.key, System.currentTimeMillis())
        val result = MirrorSync(
            FixedRooms.tree(room, folder), endpoint, onProgress,
            // Persist agreements AS THEY ARE MADE: a run that dies partway
            // through must not throw away what it already reconciled, or
            // the next run sees those files as never-seen and conflicts
            // with itself.
            onCheckpoint = { store.saveSyncState(room.key, it) },
                scope = scope,
        ).sync(
            state,
            // Withhold the signature when a full walk is due: the cheap
            // check trusts size+mtime, which a same-size same-mtime rewrite
            // can slip past. Once a day every room is walked properly, so a
            // missed change costs hours at most — never permanent drift.
            // The signature only controls the WHOLE-RUN SKIP — "nothing has
            // changed anywhere, don't even list". A thorough run must not
            // take that skip, because the user has just told us something
            // changed.
            //
            // It does NOT control how much work the walk does. The walk
            // itself is now incremental: files whose size+mtime match the
            // last agreement are never opened, so a thorough run costs one
            // listing plus only the files that actually moved. That is the
            // real fast path, and it applies to every run including this
            // one.
            priorSignature = priorSignature,
        )
        store.saveSyncState(room.key, state)
        // A SCOPED run saw one subtree: it can vouch for nothing about the
        // whole mirror, so it neither records a signature nor counts as a
        // full walk — and it drops any signature a previous whole run left,
        // since the subtree it touched may have changed under it.
        if (scope == null) {
            result.signature?.let { store.setSyncSignature(room.key, it) }
            // A run that actually walked is the thorough one — record it.
            if (!result.skipped) store.setLastFullWalkAt(room.key, System.currentTimeMillis())
        } else if (!result.skipped) {
            store.setSyncSignature(room.key, null)
        }
        // Remember WHERE the conflict copies went, so the room screen can
        // show them instead of just counting them.
        store.addConflictPaths(room.key, result.conflictPaths)

        // TIDYING IS PART OF SYNCING, not a separate errand. A run that
        // walked the folder has just read it — so it already knows which
        // conflict copies are duplicates of their original and which are
        // logs that combine. Leaving those for the user to find on another
        // screen makes housekeeping look like a task they own; doing it
        // here means the folder is simply correct when the run ends, and
        // only genuine decisions are ever left over.
        //
        // EVERY RUN, skipped included. This was gated on !result.skipped —
        // "skipped runs walked nothing, so there is nothing new to judge" —
        // which is true of NEW conflicts and wrong about old ones: a copy
        // left behind by an earlier run is precisely the case where nothing
        // moves, so the one run that would clear it never happened, and the
        // copy outlived its usefulness indefinitely (Jim: a count stuck for
        // ages). The scan is cheap and returns immediately on an empty set.
        runCatching { tidyResolvedConflicts(room, FixedRooms.tree(room, folder), onProgress) }
        return result
    }

    /**
     * Stand down if this device has been revoked.
     *
     * Cooperative, and honest about it: this stops an HONEST device — one
     * you sold, retired, or lent out — wherever it is, the next time it
     * syncs. It cannot stop a hostile one, which is why the UI that issues
     * a revocation says to change the folder's real permissions too.
     */
    private fun checkRevoked(room: EusyncStore.Room, tree: com.eumeter.eusync.core.LocalTree) {
        val me = store.writerId ?: return // we don't know who we are yet
        val text = runCatching {
            tree.read(com.eumeter.eusync.core.Revocations.FILE_NAME)?.let { String(it) }
        }.getOrNull() ?: return
        val entry = com.eumeter.eusync.core.Revocations.entryFor(
            com.eumeter.eusync.core.Revocations.parse(text), me,
        ) ?: return

        // Record it locally so the UI can explain, and so a device stays
        // stood down even if the folder later becomes unreadable.
        store.setRevoked(room.key, entry.byName, entry.at, entry.wipeLocal)

        // Acknowledge, so whoever revoked can see it actually stopped
        // rather than only that they asked. Best-effort: a device that
        // cannot write is still revoked.
        if (entry.acknowledgedAt == 0L) {
            runCatching {
                val all = com.eumeter.eusync.core.Revocations.parse(text)
                val updated = all.map {
                    if (it.writerId == me) it.copy(acknowledgedAt = System.currentTimeMillis())
                    else it
                }
                tree.write(
                    com.eumeter.eusync.core.Revocations.FILE_NAME,
                    com.eumeter.eusync.core.Revocations.render(updated).toByteArray(),
                )
            }
        }
        throw RevokedException(entry.byName)
    }

    /**
     * Clear away the conflict copies that need no decision.
     *
     * Deliberately narrow — only two cases, both of which cannot lose
     * anything:
     *  - an EXACT DUPLICATE of the original (usually a conflict already
     *    resolved on another device, whose resolution has now synced back);
     *  - an append-only journal, which is combined, not discarded.
     *
     * Everything else is left exactly where it is. In particular a copy
     * whose original has GONE is the only surviving version of that file,
     * so it is never touched here.
     */
    private fun tidyResolvedConflicts(
        room: EusyncStore.Room,
        tree: com.eumeter.eusync.core.LocalTree,
        onProgress: (String) -> Unit,
    ) {
        val items = com.eumeter.eusync.core.ConflictSet.scan(tree, room.key, room.name)
        if (items.isEmpty()) {
            // Nothing on disk — so nothing to advertise. This used to
            // return before the rebuild below, so a list emptied by hand
            // (the last copy deleted in a file manager, or resolved on the
            // conflicts screen) kept naming files that were long gone, and
            // the room's "Conflicts (n)" footer never reached zero.
            store.replaceConflictPaths(room.key, emptyList())
            return
        }
        var cleared = 0
        for (item in items) {
            when {
                item.selfResolving -> {
                    val merged = item.resolvedText() ?: continue
                    onProgress("combining ${item.originalPath.substringAfterLast('/')}")
                    tree.write(item.originalPath, merged.toByteArray())
                    tree.delete(item.conflictPath)
                    cleared++
                }
                item.safeToSweep -> {
                    onProgress("clearing ${item.conflictPath.substringAfterLast('/')}")
                    tree.delete(item.conflictPath)
                    cleared++
                }
                else -> Unit // a real decision, or a sole survivor: leave it
            }
        }
        if (cleared > 0) {
            // The folder changed under the mirror, so the recorded
            // signature no longer describes it.
            store.setSyncSignature(room.key, null)
        }
        // The notice list is rebuilt from what actually remains, so a
        // resolved conflict stops being advertised.
        store.replaceConflictPaths(
            room.key,
            items.filter { it.needsChoice || it.soleSurvivor }.map { it.conflictPath },
        )
    }
}

/** eumeter's Backup area is the control panel for the carrying — after
 *  every record run (any trigger: tap, worker, broadcast) the result is
 *  reported back so eumeter can show what ACTUALLY happened. That includes
 *  "couldn't even start" (no usable network): silence there reads as a
 *  backup that never arrived. */
/** "A carry is happening right now" — so eumeter can say so instead of
 *  quoting a timestamp from the last one that finished. */
internal fun reportRunning(context: Context, roomName: String, op: String? = null) {
    runCatching {
        context.sendBroadcast(
            Intent("com.eumeter.app.action.EUSYNC_STATUS")
                .setPackage("com.eumeter.app")
                // Reach eumeter even when it is closed — see [reportToEumeter].
                .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
                .putExtra("running", true)
                .putExtra("note", op ?: "carrying your record…")
                .putExtra("at", System.currentTimeMillis()),
        )
    }
}

internal fun reportToEumeter(
    context: Context,
    ok: Boolean,
    note: String,
    /** Files this run PULLED. Non-zero means new lines are sitting in the
     *  folder that eumeter has not merged yet — the receiver answers by
     *  ingesting NOW, so another device's tap appears in seconds instead
     *  of waiting for eumeter's own occasional pass. */
    pulled: Int = 0,
    /** True for a room's nudge: ingest, but leave the main-record status
     *  line alone. */
    ingestOnly: Boolean = false,
    /** True when NO run happened and none failed — eusync is standing by
     *  for the network. eumeter shows it as a wait, not as a failure. */
    waiting: Boolean = false,
    /** Files this run PUSHED, and when the run began. eumeter's journal
     *  roll waits for a data.json it wrote to appear here (its roll gate,
     *  2026-10-27): "the journal went" never meant the snapshot had. */
    pushed: List<String> = emptyList(),
    startedAt: Long = 0L,
) {
    runCatching {
        context.sendBroadcast(
            Intent("com.eumeter.app.action.EUSYNC_STATUS")
                .setPackage("com.eumeter.app")
                .putExtra("pulled", pulled)
                .putExtra("pushed", pushed.joinToString("\n"))
                .putExtra("started_at", startedAt)
                .putExtra("ingest_only", ingestOnly)
                .putExtra("waiting", waiting)
                // REACH IT EVEN WHEN IT IS CLOSED. The whole point of these
                // runs is that they happen in the background, which means
                // eumeter is usually NOT open when one finishes — and Android
                // drops broadcasts to a stopped package unless the sender
                // opts in. Without this the report was lost exactly when it
                // mattered, and eumeter's "last carried" line stayed stale
                // until something else woke it.
                .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
                .putExtra("ok", ok)
                .putExtra("running", false)
                .putExtra("note", note)
                .putExtra("at", System.currentTimeMillis())
                // WHAT EUSYNC CARRIES, per room — so eumeter can say on a
                // room's own settings whether it is shared, through what,
                // and when it last moved. eumeter had no way to know any of
                // that before; "shared" was only ever its own local mark.
                .putExtra("rooms", carriedRoomsJson(context)),
        )
    }
}

/** Every surface eusync carries, as eumeter needs to know it. */
internal fun carriedRoomsJson(context: Context): String = runCatching {
    val arr = org.json.JSONArray()
    EusyncStore.get(context).rooms().forEach { r ->
        arr.put(
            org.json.JSONObject()
                .put("name", r.name)
                .put("kind", r.kind)
                .put("recipe", r.recipe)
                .put("hosting", r.hosting)
                .put("lastSyncAt", r.lastSyncAt)
                .put("lastSyncNote", r.lastSyncNote),
        )
    }
    arr.toString()
}.getOrDefault("[]")

/** [LocalTree] over a SAF directory grant.
 *
 *  Internal, not private: the conflicts area scans the SAME tree the mirror
 *  syncs. Anything that walked the folder differently could disagree with
 *  the sync about what is there, which is the one thing a "squeaky clean"
 *  claim cannot afford. */
internal class SafTree(
    private val context: Context,
    private val root: DocumentFile,
) : LocalTree {

    private companion object { const val WHOLE = ".whole.part" }

    private fun dirFor(relpath: String, create: Boolean): DocumentFile? {
        var dir = root
        for (p in relpath.split('/').dropLast(1)) {
            val next = dir.findFile(p)?.takeIf { it.isDirectory }
                ?: (if (create) dir.createDirectory(p) else null)
                ?: return null
            dir = next
        }
        return dir
    }

    private fun fileFor(relpath: String): DocumentFile? =
        dirFor(relpath, create = false)?.findFile(relpath.substringAfterLast('/'))
            ?.takeIf { !it.isDirectory }

    override fun files(): Set<String> = walk(strict = false)!!

    /**
     * Null when a folder could not be listed. DocumentFile.listFiles()
     * answers a failed query with an EMPTY array, so an empty folder counts
     * only when the provider, asked directly, confirms it has no children;
     * a child whose name cannot be read is a hole too. The walk decides
     * deletions from this (see [LocalTree.listedFiles]).
     */
    override fun listedFiles(): Set<String>? = walk(strict = true)

    /** The granted folder is gone, its grant revoked, or it lists nothing the provider will vouch for. */
    override fun rootGone(): Boolean = runCatching {
        if (!root.exists() || !root.isDirectory || !root.canRead()) return@runCatching true
        root.listFiles().isEmpty()
    }.getOrDefault(true)

    private fun walk(strict: Boolean): Set<String>? {
        val out = mutableSetOf<String>()
        var failed = false
        fun walk(dir: DocumentFile, prefix: String) {
            var kids = runCatching { dir.listFiles() }.getOrElse { failed = true; return }
            if (kids.any { it.name?.endsWith(".part") == true } && mend(kids)) {
                kids = runCatching { dir.listFiles() }.getOrElse { failed = true; return }
            }
            if (strict && kids.isEmpty() && !confirmsEmpty(dir)) { failed = true; return }
            for (f in kids) {
                val name = f.name ?: run { failed = true; null } ?: continue
                val rel = if (prefix.isEmpty()) name else "$prefix/$name"
                if (f.isDirectory) walk(f, rel) else out += rel
            }
        }
        walk(root, "")
        return if (strict && failed) null else out
    }

    /** The provider, asked directly, says [dir] has no children. A failed or absent answer is NOT empty. */
    private fun confirmsEmpty(dir: DocumentFile): Boolean = runCatching {
        val uri = dir.uri
        val children = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(
            uri, android.provider.DocumentsContract.getDocumentId(uri),
        )
        context.contentResolver.query(
            children, arrayOf(android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID), null, null, null,
        )?.use { it.count == 0 } ?: false
    }.getOrDefault(false)

    /** A file's stream, for readers that must not hold it whole. */
    fun open(relpath: String): java.io.InputStream? = fileFor(relpath)?.let { f ->
        runCatching { context.contentResolver.openInputStream(f.uri) }.getOrNull()
    }

    override fun read(relpath: String): ByteArray? = fileFor(relpath)?.let { f ->
        runCatching {
            context.contentResolver.openInputStream(f.uri)?.use { it.readBytes() }
        }.getOrNull()
    }

    /** As a stream (LocalTree.md5): the record's data.json, a recording, are never loaded to learn they did not change. */
    override fun md5(relpath: String): String? = fileFor(relpath)?.let { f ->
        runCatching {
            context.contentResolver.openInputStream(f.uri)?.use { com.eumeter.eusync.core.Digest.md5(it) }
        }.getOrNull()
    }

    /**
     * ATOMIC where the provider allows it: the bytes land in `<name>.part`
     * and are renamed into place, so eumeter's ingest — which reads these
     * files while eusync writes them — never parses a truncated journal,
     * and a death mid-write leaves the old file whole instead of a torn
     * one that the next walk would union into everyone's copy. Falls back
     * to the plain truncating write when the provider cannot rename.
     */
    override fun write(relpath: String, bytes: ByteArray) {
        val dir = dirFor(relpath, create = true)
            ?: throw IllegalStateException("cannot create local dir for $relpath")
        val name = relpath.substringAfterLast('/')
        val partName = "$name.part"
        val wholeName = name + WHOLE
        val done = runCatching {
            dir.findFile(partName)?.delete()
            val part = dir.createFile("application/octet-stream", partName)
                ?: return@runCatching false
            if (part.name != partName) part.renameTo(partName)
            context.contentResolver.openOutputStream(part.uri, "wt")?.use { it.write(bytes) }
                ?: return@runCatching false
            // SAF cannot rename over a file: the old one has to go first, and
            // killed between the two the name is gone. So the finished bytes
            // are first NAMED whole: a `.whole.part` found with no file of
            // its name is that file, and the next listing gives it its name
            // (mend). A bare `.part` is never more than a write cut short.
            if (!(part.renameTo(wholeName) && part.name == wholeName)) return@runCatching false
            dir.findFile(name)?.takeIf { !it.isDirectory }?.delete()
            part.renameTo(name) && part.name == name
        }.getOrDefault(false)
        if (!done) {
            runCatching { dir.findFile(partName)?.delete() }
            runCatching { dir.findFile(wholeName)?.delete() }
            writeInPlace(dir, name, bytes)
        }
    }

    /**
     * Puts right what a killed [write] left in one folder, given its listing:
     * `<name>.whole.part` with no `<name>` beside it IS that file (the old one
     * was already removed) and takes its name; beside a `<name>` it is a spare
     * and goes, as does a bare `.part` nobody has touched for ten minutes (a
     * write still under way is left alone). True when a name changed, so the
     * caller lists the folder again.
     */
    private fun mend(kids: Array<DocumentFile>): Boolean {
        var renamed = false
        val names = kids.mapNotNull { it.name }.toSet()
        for (f in kids) {
            val n = f.name ?: continue
            if (f.isDirectory || !n.endsWith(".part")) continue
            runCatching {
                if (n.endsWith(WHOLE)) {
                    val target = n.removeSuffix(WHOLE)
                    if (target.isNotEmpty() && target !in names) { if (f.renameTo(target)) renamed = true }
                    else f.delete()
                } else if (System.currentTimeMillis() - f.lastModified() > 10 * 60_000L) {
                    f.delete()
                }
            }
        }
        return renamed
    }

    private fun writeInPlace(dir: DocumentFile, name: String, bytes: ByteArray) {
        val target = dir.findFile(name)?.takeIf { !it.isDirectory }
            ?: dir.createFile("application/octet-stream", name)
            ?: throw IllegalStateException("cannot create $name")
        if (target.name != name) target.renameTo(name)
        context.contentResolver.openOutputStream(target.uri, "wt")?.use { it.write(bytes) }
            ?: throw IllegalStateException("cannot write $name")
    }

    override fun listDir(relpath: String): List<Pair<String, Boolean>>? {
        var dir = root
        if (relpath.isNotEmpty()) {
            for (p in relpath.split('/')) {
                dir = dir.findFile(p)?.takeIf { it.isDirectory } ?: return null
            }
        }
        return dir.listFiles().mapNotNull { f -> f.name?.let { it to f.isDirectory } }
    }

    override fun delete(relpath: String) {
        runCatching { fileFor(relpath)?.delete() }
    }

    override fun siblingNames(relpath: String): Set<String> =
        dirFor(relpath, create = false)?.listFiles()?.mapNotNull { it.name }?.toSet()
            ?: emptySet()

    /** Size + mtime from the provider's own metadata — no file read, so the
     *  unchanged-check costs a listing instead of hashing the whole mirror. */
    override fun stat(relpath: String): String? = runCatching {
        fileFor(relpath)?.let { "${it.length()}:${it.lastModified()}" }
    }.getOrNull()

    /**
     * The whole mirror's metadata from ONE recursive listing.
     *
     * [stat] per file is a trap on SAF: fileFor() re-resolves the path from
     * the root, and every findFile() lists a whole directory over IPC. The
     * default statAll() therefore cost O(files x depth) listings — more
     * than the full walk it was supposed to let us skip, so in practice the
     * fast path never paid off. DocumentFile.listFiles() already carries
     * length and lastModified for every child, so the same walk that finds
     * the paths can read their metadata for free.
     */
    override fun statAll(): Map<String, String>? = runCatching {
        val out = HashMap<String, String>()
        fun walk(dir: DocumentFile, prefix: String) {
            for (f in dir.listFiles()) {
                val name = f.name ?: continue
                val rel = if (prefix.isEmpty()) name else "$prefix/$name"
                if (f.isDirectory) walk(f, rel)
                else out[rel] = "${f.length()}:${f.lastModified()}"
            }
        }
        walk(root, "")
        out
    }.getOrNull()
}

/**
 * Two runs overlapped — the benign case, and the ONLY one worth passing over
 * in silence. Everything else that goes wrong is worth recording.
 */
class SyncBusyException(message: String) : IllegalStateException(message)

/**
 * Thrown when this device has been removed from a record. Carries who did
 * it, so the message can name them instead of being a bare refusal.
 */
class RevokedException(val byName: String) : IllegalStateException(
    if (byName.isBlank()) "This device has been removed from this record."
    else "This device was removed from this record by $byName.",
)


