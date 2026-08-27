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

        /** How often every room is walked in full regardless of the cheap
         *  check — the foolproof backstop behind the fast path. */
        const val FULL_WALK_EVERY_MS = 24 * 60 * 60_000L
    }

    fun sync(
        room: EusyncStore.Room,
        onProgress: (String) -> Unit = {},
    ): MirrorSync.Result {
        if (!LOCK.tryLock()) {
            val secs = (System.currentTimeMillis() - runningSince) / 1000
            throw IllegalStateException(
                "a sync is already running (${secs}s, now: $currentOp)",
            )
        }
        try {
            runningSince = System.currentTimeMillis()
            // A room's name is a NOUN PHRASE ("your eumeter record"), so
            // any "verb + name" template reads as nonsense — "starting your
            // eumeter record". Say what is happening, and name the room only
            // where it fits.
            currentOp = if (room.kind == "main") "checking your record" else "checking ${room.name}"
            // Deliberately NOT reporting "started" here: most runs now end
            // instantly on the fast path, and announcing a carry that never
            // happens makes eumeter flash "carrying…" on every trigger. The
            // first real transfer reports instead (below), so the line only
            // appears when there is actually something to carry.
            // Start the clock now, so the first ping is a real 2s in. A run
            // that ends on the fast path finishes long before that and never
            // announces a carry it did not do.
            var lastPing = System.currentTimeMillis()
            val result = syncLocked(room) { op ->
                currentOp = op
                onProgress(op)
                // Keep eumeter's line current during a long carry, without
                // a broadcast per file.
                val now = System.currentTimeMillis()
                if (room.kind == "main" && now - lastPing > 2_000) {
                    lastPing = now
                    reportRunning(context, room.name, op)
                }
            }
            // Every run is recorded, not just the latest — a success must
            // never erase the failure before it.
            if (!result.skipped) {
                store.addSyncEvent(
                    room.name, ok = true, note = result.note(),
                    pulled = result.pulledPaths,
                    pushed = result.pushedPaths,
                    deleted = result.deletedPaths,
                    conflicts = result.conflictPaths,
                    tookMs = System.currentTimeMillis() - runningSince,
                )
            }
            if (room.kind == "main") reportToEumeter(true, result.note())
            return result
        } catch (e: Exception) {
            android.util.Log.e("eusync", "sync failed: ${room.name}", e)
            val why = Net.describeFailure(context, e, background)
            store.addSyncEvent(
                room.name, ok = false, note = why,
                tookMs = System.currentTimeMillis() - runningSince,
            )
            if (room.kind == "main") reportToEumeter(false, why)
            throw e
        } finally {
            runningSince = 0L
            currentOp = ""
            LOCK.unlock()
        }
    }

    private fun reportToEumeter(ok: Boolean, note: String) =
        reportToEumeter(context, ok, note)

    private fun syncLocked(
        room: EusyncStore.Room,
        onProgress: (String) -> Unit,
    ): MirrorSync.Result {
        require(room.mirrored) { "room has no local mirror" }
        val root = DocumentFile.fromTreeUri(context, android.net.Uri.parse(room.localDirUri))
            ?: throw IllegalStateException("local mirror folder is gone — re-choose the rooms folder")
        val state = store.loadSyncState(room.key)
        // Hand back last run's signature: when nothing local changed and the
        // remote root looks the same, the whole recursive listing is skipped.
        val result = MirrorSync(
            SafTree(context, root), endpoint, onProgress,
            // Persist agreements AS THEY ARE MADE: a run that dies partway
            // through must not throw away what it already reconciled, or
            // the next run sees those files as never-seen and conflicts
            // with itself.
            onCheckpoint = { store.saveSyncState(room.key, it) },
        ).sync(
            state,
            // Withhold the signature when a full walk is due: the cheap
            // check trusts size+mtime, which a same-size same-mtime rewrite
            // can slip past. Once a day every room is walked properly, so a
            // missed change costs hours at most — never permanent drift.
            priorSignature = store.syncSignature(room.key)
                ?.takeIf {
                    System.currentTimeMillis() - store.lastFullWalkAt(room.key) < FULL_WALK_EVERY_MS
                },
        )
        store.saveSyncState(room.key, state)
        result.signature?.let { store.setSyncSignature(room.key, it) }
        // A run that actually walked is the thorough one — record it.
        if (!result.skipped) store.setLastFullWalkAt(room.key, System.currentTimeMillis())
        // Remember WHERE the conflict copies went, so the room screen can
        // show them instead of just counting them.
        store.addConflictPaths(room.key, result.conflictPaths)
        return result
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
                .putExtra("running", true)
                .putExtra("note", op ?: "carrying your record…")
                .putExtra("at", System.currentTimeMillis()),
        )
    }
}

internal fun reportToEumeter(context: Context, ok: Boolean, note: String) {
    runCatching {
        context.sendBroadcast(
            Intent("com.eumeter.app.action.EUSYNC_STATUS")
                .setPackage("com.eumeter.app")
                .putExtra("ok", ok)
                .putExtra("running", false)
                .putExtra("note", note)
                .putExtra("at", System.currentTimeMillis()),
        )
    }
}

/** [LocalTree] over a SAF directory grant. */
private class SafTree(
    private val context: Context,
    private val root: DocumentFile,
) : LocalTree {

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

    override fun files(): Set<String> {
        val out = mutableSetOf<String>()
        fun walk(dir: DocumentFile, prefix: String) {
            for (f in dir.listFiles()) {
                val name = f.name ?: continue
                val rel = if (prefix.isEmpty()) name else "$prefix/$name"
                if (f.isDirectory) walk(f, rel) else out += rel
            }
        }
        walk(root, "")
        return out
    }

    override fun read(relpath: String): ByteArray? = fileFor(relpath)?.let { f ->
        runCatching {
            context.contentResolver.openInputStream(f.uri)?.use { it.readBytes() }
        }.getOrNull()
    }

    override fun write(relpath: String, bytes: ByteArray) {
        val dir = dirFor(relpath, create = true)
            ?: throw IllegalStateException("cannot create local dir for $relpath")
        val name = relpath.substringAfterLast('/')
        val target = dir.findFile(name)?.takeIf { !it.isDirectory }
            ?: dir.createFile("application/octet-stream", name)
            ?: throw IllegalStateException("cannot create $name")
        // Providers may mangle names on create; rename back like the engine does.
        if (target.name != name) target.renameTo(name)
        context.contentResolver.openOutputStream(target.uri, "wt")?.use { it.write(bytes) }
            ?: throw IllegalStateException("cannot write $name")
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
}
