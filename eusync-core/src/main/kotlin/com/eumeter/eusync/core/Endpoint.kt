package com.eumeter.eusync.core

/**
 * A transport RECIPE's data plane (docs/EUSYNC_SPEC.md §2): the six file
 * operations the mirror sync needs, nothing more. Google Drive and WebDAV
 * implement this today; anything that can list/get/put files can join later
 * without touching the sync logic or the UI frame.
 *
 * `ref` is the endpoint's own handle for a file (Drive: file id; WebDAV:
 * absolute URL). `sig` is the endpoint's content signature (Drive: md5;
 * WebDAV: ETag, falling back to lastmodified+size) — compared only against
 * itself, never across endpoints.
 */
interface Endpoint {

    /** [size]: the file's length in bytes where the endpoint's listing says it (Drive, WebDAV); null where it does not. Only ever used to leave a file alone. */
    data class Entry(val ref: String, val name: String, val isDir: Boolean, val sig: String?, val size: Long? = null)

    /** The room folder's own ref — where the walk starts. */
    val rootRef: String

    fun list(dirRef: String): List<Entry>

    fun download(ref: String): ByteArray

    /** Returns (ref, sig) of the created file. */
    fun uploadNew(dirRef: String, name: String, bytes: ByteArray): Pair<String, String?>

    /** Returns the new sig, when the endpoint reports one. */
    fun uploadUpdate(ref: String, bytes: ByteArray): String?

    fun createDir(parentRef: String, name: String): String

    fun delete(ref: String)

    /**
     * ONE FILE'S SIGNATURE AS THE SERVER HAS IT NOW, asked of the file itself and not of a folder's listing; null where
     * the endpoint cannot say. A folder listing is a search and may answer from an index that is a little behind the
     * files; asking for the file by its own id is not. The quick pull asks this for the few journals other devices
     * write to (MirrorSync.pullRecentChanges), so a listing that has not caught up cannot hide what they sent.
     */
    fun sigNow(ref: String): String? = null
}

object Digest {
    fun md5(bytes: ByteArray): String =
        java.security.MessageDigest.getInstance("MD5").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    /** The same hash of a stream, [BUFFER] bytes at a time: a file is never held whole to be compared. Does not close [stream]. */
    fun md5(stream: java.io.InputStream): String {
        val d = java.security.MessageDigest.getInstance("MD5")
        val buf = ByteArray(BUFFER)
        while (true) { val n = stream.read(buf); if (n < 0) break; d.update(buf, 0, n) }
        return d.digest().joinToString("") { "%02x".format(it) }
    }
    const val BUFFER = 64 * 1024
}

/** One file's agreed state at last sync — the whole sync database. */
data class FileState(
    val ref: String,
    val remoteSig: String,
    val localMd5: String,
    /**
     * The local file's "size:mtime" as it was when this agreement was made.
     *
     * Without it, deciding "did this file change?" means READING the file
     * and hashing it — so a run had to read every file in the mirror just to
     * discover that almost none had changed. On SAF each read is an IPC
     * round trip, which is why syncing cost the same whether one file
     * changed or none did.
     *
     * With it, an unchanged file is recognised from the directory listing
     * alone and never opened. Empty for agreements written before this
     * existed: those simply fall back to reading, so an upgrade costs one
     * thorough run and no correctness.
     */
    val localStat: String = "",
    /**
     * WHEN [localStat] WAS LOOKED AT and found to go with [localMd5] (this device's clock, milliseconds), taken
     * BEFORE the look. 0: not known (a file eusync itself has just written): read once more before its size and
     * time are believed. [StatTrust.BEFORE]: an agreement saved by a build from before this existed. See
     * [StatTrust]: size and time are only believed when the file's time is safely older than this moment.
     */
    val statAt: Long = 0L,
)

/**
 * WHEN SIZE AND TIME MAY BE BELIEVED (2026-12-23; docs/EUSYNC_SPEC.md §14).
 *
 * "Same size, same time: unchanged" is only true if no write since the look could have left the same size and
 * time. A file rewritten with the same length inside the same tick of its clock as the look (the same millisecond
 * on a computer; the same second, or pair of seconds, on storage that keeps times that coarsely) looks untouched
 * for ever: found 2026-12-23, when a message eusafe wrote over one eusync had just brought, same length, same
 * millisecond, was never sent. Git has the same question about its index and the same answer.
 *
 * THE RULE. A recorded size and time is believed only when the file's time is older than the moment eusync looked
 * ([FileState.statAt]) by more than the clock's grain: every write after the look then carries a later time, and
 * shows. Otherwise the file is read and compared once more; if it is what was agreed, the look is recorded anew,
 * and from then on (the tick having passed) it is believed without reading. What eusync wrote itself starts
 * unbelieved: read once, then believed.
 *
 * COMPARED means hashed as a stream against the hash the agreement already holds ([FileState.localMd5],
 * [LocalTree.md5]): never a second copy, never the file held whole, one file at a time.
 *
 * AGREEMENTS FROM BEFORE THE RULE ([BEFORE]) carry no moment, and reading a whole library once to make up for it
 * is too much for what it would find. So only the files the found case can be are read once: SMALL ones (under
 * [SMALL_BYTES]) that a program rewrites in place (settings, places, a hand-over's message). Believed as they
 * always were: a file of [SMALL_BYTES] or more; a file that only ever grows or is written once, by its name
 * ([growsOrWrittenOnce]: journals, recordings, pictures, books); a generated cabinet note, which is never sent.
 * What that leaves: a change to such a file that the old rule missed before the update stays unsent until the
 * file changes again (a journal's next line, the record's next save).
 *
 * THE GRAIN is read from the time itself: a time with milliseconds in it comes from a clock that keeps them
 * ([FINE_MS], which also covers the kernel's clock running a tick behind the program's); a time on a whole
 * second may come from storage that keeps seconds, or pairs of seconds as FAT does ([COARSE_MS]).
 *
 * A time of 0 is no time at all (a piece of a lent file, CarryLent: named by its length only): as before.
 * A time ahead of the clock is believed while it stays ahead by more than the grain (a write now would not carry
 * it), and a clock that was set back is not believed until the file has been read again.
 *
 * What no size-and-time rule can see: a program that rewrites a file with the same length and then sets its time
 * back to the old one by hand.
 */
object StatTrust {
    const val FINE_MS = 100L
    const val COARSE_MS = 3_000L
    /** [FileState.statAt] of an agreement saved before the rule: no moment was kept. */
    const val BEFORE = -1L
    const val SMALL_BYTES = 1L shl 20
    private val GROWS_OR_ONCE = setOf(
        "jsonl",
        "m4a", "mp3", "wav", "ogg", "opus", "aac", "flac", "amr", "3gp",
        "jpg", "jpeg", "png", "webp", "gif", "heic", "heif", "bmp",
        "mp4", "mov", "webm", "mkv",
        "pdf", "epub", "mobi", "azw3",
    )

    /** By its name: a file that only ever grows (a journal) or is written once (a recording, a picture, a book). */
    fun growsOrWrittenOnce(path: String): Boolean = path.substringAfterLast('.', "").lowercase() in GROWS_OR_ONCE

    /** An agreement from before the rule whose file is read once all the same: small, and rewritten in place. */
    private fun readOnce(path: String, stat: String): Boolean =
        (stat.substringBefore(':').toLongOrNull() ?: 0L) < SMALL_BYTES && !growsOrWrittenOnce(path) && !ConflictSet.isCabinetNote(path)

    private fun timeOf(stat: String): Long? = stat.substringAfter(':', "").toLongOrNull()
    private fun grain(time: Long): Long = if (time % 1000L != 0L) FINE_MS else COARSE_MS

    /** Would [stat], looked at at [at], be believed from then on? */
    private fun safe(stat: String, at: Long, now: Long, path: String): Boolean {
        val m = timeOf(stat) ?: return false
        if (m == 0L) return true
        if (at == BEFORE) return !readOnce(path, stat)
        if (at <= 0L || now < at) return false
        val g = grain(m)
        return at - m > g || m - now > g
    }

    /** [stat] (the file's size and time now) is the agreed one, AND that proves the file is the agreed one. [path]: the file's, for its kind. */
    fun trusted(known: FileState?, stat: String?, now: Long, path: String): Boolean =
        known != null && stat != null && stat.isNotEmpty() && known.localStat == stat && safe(stat, known.statAt, now, path)

    /**
     * Is the file what was agreed? By size and time where they can be believed; where they are the agreed ones but
     * cannot be believed yet, by its hash ([md5]: [LocalTree.md5], a stream; null: could not be read, which is
     * "no"). No network.
     */
    fun unchanged(known: FileState?, stat: String?, now: Long, path: String, md5: () -> String?): Boolean {
        if (known == null || stat == null || known.localStat != stat) return false
        if (trusted(known, stat, now, path)) return true
        return md5() == known.localMd5
    }

    /** How long after [at] until a look at [stat] could be believed; 0: a look at [at] already is. */
    fun waitFor(stat: String, at: Long): Long {
        val m = timeOf(stat) ?: return Long.MAX_VALUE
        if (safe(stat, at, at, "")) return 0L
        return (m + grain(m) + 1 - at).coerceAtLeast(1L)
    }
}
