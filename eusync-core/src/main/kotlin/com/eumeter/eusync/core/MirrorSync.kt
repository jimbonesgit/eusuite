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
     * network round trip it follows.
     */
    private val onCheckpoint: (Map<String, FileState>) -> Unit = {},
) {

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
        /** True when the run ended early because nothing had changed on
         *  either side — no folder walk was needed. */
        val skipped: Boolean = false,
        /** The local side's signature as of this run; hand it back next
         *  time to enable the cheap check. Null when the run was skipped
         *  (the caller already holds the current one). */
        val signature: String? = null,
    ) {
        fun note(): String {
            if (skipped) return "up to date"
            if (pulled + pushed + conflicts + deleted == 0) return "up to date"
            return buildString {
                append("pulled $pulled, pushed $pushed")
                if (conflicts > 0) {
                    append(", $conflicts conflict cop${if (conflicts == 1) "y" else "ies"} kept")
                }
                if (deleted > 0) append(", $deleted healed away")
            }
        }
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
            "listing ${prefix.ifEmpty { "the folder" }} \u2014 " +
                "${dirs.size} folders, ${files.size} files so far",
        )
        for (f in endpoint.list(dirRef)) {
            val path = if (prefix.isEmpty()) f.name else "$prefix/${f.name}"
            if (f.isDir) walkRemote(f.ref, path, files, dirs) else files[path] = f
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
     * mtime would look unchanged. That is the same trade the whole-record
     * fast path already makes, and the daily thorough pass is what bounds
     * it — a missed change costs hours of staleness, never permanent drift.
     */
    private fun localSignature(): String? {
        val files = local.files().sorted()
        val sb = StringBuilder()
        files.forEach { path ->
            val meta = local.stat(path) ?: return null
            sb.append(path).append(':').append(meta).append('\n')
        }
        return Digest.md5(sb.toString().toByteArray())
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
        // Cheap local check first: no network, no listing.
        val localSig = localSignature()
        if (priorSignature != null && localSig != null && localSig == priorSignature) {
            // The local side is untouched. One shallow listing tells us
            // whether the remote moved — far cheaper than the recursive
            // walk, and it is the only way another device's change can
            // arrive.
            val shallow = runCatching { endpoint.list(endpoint.rootRef) }.getOrNull()
            if (shallow != null) {
                val remoteSig = Digest.md5(
                    shallow.sortedBy { it.name }
                        .joinToString("\n") { "${it.name}:${it.isDir}:${it.sig ?: ""}" }
                        .toByteArray(),
                )
                val known = state[ROOT_SIG_KEY]?.remoteSig
                if (known != null && known == remoteSig) {
                    onProgress("nothing changed")
                    return Result(0, 0, 0, 0, emptyList(), skipped = true)
                }
            }
        }

        onProgress("listing the server side\u2026")
        val remoteFiles = mutableMapOf<String, Endpoint.Entry>()
        val remoteDirs = mutableMapOf<String, String>()
        walkRemote(endpoint.rootRef, "", remoteFiles, remoteDirs)
        val localFiles = local.files()

        var pulled = 0
        var pushed = 0
        var conflicts = 0
        var deleted = 0
        val conflictPaths = mutableListOf<String>()
        val pulledPaths = mutableListOf<String>()
        val pushedPaths = mutableListOf<String>()
        val deletedPaths = mutableListOf<String>()

        // The reserved bookkeeping key is not a file — excluded here or the
        // loop would treat it as one deleted on both sides and try to
        // propagate that.
        for (path in (remoteFiles.keys + localFiles + state.keys)
            .filterNot { it == ROOT_SIG_KEY }
            .toSortedSet()) {
            val remote = remoteFiles[path]
            val hasLocal = path in localFiles
            val known = state[path]

            val localBytes = if (hasLocal) local.read(path) else null
            val localMd5 = localBytes?.let { Digest.md5(it) }
            val remoteChanged = remote != null && remote.sig != known?.remoteSig
            val localChanged = localMd5 != null && localMd5 != known?.localMd5

            when {
                remote != null && localBytes == null -> {
                    if (known == null || remoteChanged) {
                        onProgress("pulling $path")
                        val bytes = endpoint.download(remote.ref)
                        local.write(path, bytes)
                        state[path] = FileState(remote.ref, remote.sig ?: "", Digest.md5(bytes))
                        pulled++
                        pulledPaths += path
                        onCheckpoint(state)
                    } else {
                        // Locally healed away, remote unchanged — propagate.
                        endpoint.delete(remote.ref)
                        state.remove(path)
                        deleted++
                        deletedPaths += path
                        onCheckpoint(state)
                    }
                }
                remote == null && localBytes != null -> {
                    if (known == null || localChanged) {
                        onProgress("pushing $path")
                        val dirRef = remoteDirFor(path, remoteDirs)
                        val (ref, sig) = endpoint.uploadNew(
                            dirRef, path.substringAfterLast('/'), localBytes,
                        )
                        state[path] = FileState(ref, sig ?: "", localMd5!!)
                        pushed++
                        pushedPaths += path
                        onCheckpoint(state)
                    } else {
                        // Remotely healed away, local unchanged — follow.
                        local.delete(path)
                        state.remove(path)
                        deleted++
                        deletedPaths += path
                        onCheckpoint(state)
                    }
                }
                remote != null && localBytes != null -> {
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
                    if (known == null) {
                        val bytes = endpoint.download(remote.ref)
                        if (Digest.md5(bytes) == localMd5) {
                            // Same content on both sides — just record it.
                            state[path] = FileState(remote.ref, remote.sig ?: "", localMd5!!)
                        } else {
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
                            val sig = endpoint.uploadUpdate(remote.ref, localBytes)
                            state[path] = FileState(remote.ref, sig ?: "", localMd5!!)
                            conflicts++
                            conflictPaths += conflictPath
                            onCheckpoint(state)
                        }
                        continue
                    }
                    when {
                        !remoteChanged && !localChanged ->
                            state[path] = FileState(
                                remote.ref, known?.remoteSig ?: remote.sig ?: "",
                                known?.localMd5 ?: localMd5!!,
                            )
                        remoteChanged && !localChanged -> {
                            onProgress("pulling $path")
                            val bytes = endpoint.download(remote.ref)
                            local.write(path, bytes)
                            state[path] = FileState(remote.ref, remote.sig ?: "", Digest.md5(bytes))
                            pulled++
                            pulledPaths += path
                            onCheckpoint(state)
                        }
                        !remoteChanged && localChanged -> {
                            onProgress("pushing $path")
                            val sig = endpoint.uploadUpdate(remote.ref, localBytes)
                            state[path] = FileState(remote.ref, sig ?: "", localMd5!!)
                            pushed++
                            pushedPaths += path
                            onCheckpoint(state)
                        }
                        else -> {
                            val bytes = endpoint.download(remote.ref)
                            if (Digest.md5(bytes) == localMd5) {
                                // Both moved to the SAME content — converged.
                                state[path] = FileState(remote.ref, remote.sig ?: "", localMd5!!)
                            } else {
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
                                val sig = endpoint.uploadUpdate(remote.ref, localBytes)
                                state[path] = FileState(remote.ref, sig ?: "", localMd5!!)
                                conflicts++
                                conflictPaths += conflictPath
                                onCheckpoint(state)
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
        runCatching {
            val rootEntries = endpoint.list(endpoint.rootRef)
            val remoteSig = Digest.md5(
                rootEntries.sortedBy { it.name }
                    .joinToString("\n") { "${it.name}:${it.isDir}:${it.sig ?: ""}" }
                    .toByteArray(),
            )
            state[ROOT_SIG_KEY] = FileState("", remoteSig, "")
        }
        return Result(
            pulled, pushed, conflicts, deleted, conflictPaths.toList(),
            pulledPaths = pulledPaths.toList(),
            pushedPaths = pushedPaths.toList(),
            deletedPaths = deletedPaths.toList(),
            skipped = false,
            signature = localSignature(),
        )
    }

    companion object {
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
        require(f.canonicalPath.startsWith(root.canonicalPath)) { "path escapes mirror: $relpath" }
        return f
    }

    override fun files(): Set<String> {
        val out = mutableSetOf<String>()
        fun walk(dir: java.io.File, prefix: String) {
            for (f in dir.listFiles() ?: return) {
                val rel = if (prefix.isEmpty()) f.name else "$prefix/${f.name}"
                if (f.isDirectory) walk(f, rel) else out += rel
            }
        }
        walk(root, "")
        return out
    }

    override fun read(relpath: String): ByteArray? =
        runCatching { resolve(relpath).readBytes() }.getOrNull()

    override fun write(relpath: String, bytes: ByteArray) {
        val f = resolve(relpath)
        f.parentFile?.mkdirs()
        f.writeBytes(bytes)
    }

    override fun delete(relpath: String) {
        runCatching { resolve(relpath).delete() }
    }

    override fun siblingNames(relpath: String): Set<String> =
        resolve(relpath).parentFile?.listFiles()?.mapNotNull { it.name }?.toSet() ?: emptySet()

    override fun stat(relpath: String): String? = runCatching {
        val f = resolve(relpath)
        if (f.isFile) "${f.length()}:${f.lastModified()}" else null
    }.getOrNull()
}
