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
) {

    data class Result(val pulled: Int, val pushed: Int, val conflicts: Int, val deleted: Int) {
        fun note(): String {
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

    fun sync(state: MutableMap<String, FileState>): Result {
        onProgress("listing the server side\u2026")
        val remoteFiles = mutableMapOf<String, Endpoint.Entry>()
        val remoteDirs = mutableMapOf<String, String>()
        walkRemote(endpoint.rootRef, "", remoteFiles, remoteDirs)
        val localFiles = local.files()

        var pulled = 0
        var pushed = 0
        var conflicts = 0
        var deleted = 0

        for (path in (remoteFiles.keys + localFiles + state.keys).toSortedSet()) {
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
                    } else {
                        // Locally healed away, remote unchanged — propagate.
                        endpoint.delete(remote.ref)
                        state.remove(path)
                        deleted++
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
                    } else {
                        // Remotely healed away, local unchanged — follow.
                        local.delete(path)
                        state.remove(path)
                        deleted++
                    }
                }
                remote != null && localBytes != null -> {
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
                        }
                        !remoteChanged && localChanged -> {
                            onProgress("pushing $path")
                            val sig = endpoint.uploadUpdate(remote.ref, localBytes)
                            state[path] = FileState(remote.ref, sig ?: "", localMd5!!)
                            pushed++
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
                            }
                        }
                    }
                }
                else -> state.remove(path) // gone everywhere
            }
        }
        return Result(pulled, pushed, conflicts, deleted)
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
}
