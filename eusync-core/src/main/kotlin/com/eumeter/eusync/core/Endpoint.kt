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
     * BEFORE the look. 0: not known, which is every agreement written before this existed and every file eusync
     * itself has just written. See [StatTrust]: size and time are only believed when the file's time is safely
     * older than this moment.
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
 * unbelieved, as does every agreement from before this rule: read once, then believed.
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

    private fun timeOf(stat: String): Long? = stat.substringAfter(':', "").toLongOrNull()
    private fun grain(time: Long): Long = if (time % 1000L != 0L) FINE_MS else COARSE_MS

    /** Would [stat], looked at at [at], be believed from then on? */
    private fun safe(stat: String, at: Long, now: Long): Boolean {
        val m = timeOf(stat) ?: return false
        if (m == 0L) return true
        if (at <= 0L || now < at) return false
        val g = grain(m)
        return at - m > g || m - now > g
    }

    /** [stat] (the file's size and time now) is the agreed one, AND that proves the file is the agreed one. */
    fun trusted(known: FileState?, stat: String?, now: Long): Boolean =
        known != null && stat != null && stat.isNotEmpty() && known.localStat == stat && safe(stat, known.statAt, now)

    /**
     * Is the file what was agreed? By size and time where they can be believed; where they are the agreed ones but
     * cannot be believed yet, by reading it ([read]; null: could not be read, which is "no"). No network.
     */
    fun unchanged(known: FileState?, stat: String?, now: Long, read: () -> ByteArray?): Boolean {
        if (known == null || stat == null || known.localStat != stat) return false
        if (trusted(known, stat, now)) return true
        return read()?.let { Digest.md5(it) == known.localMd5 } == true
    }

    /** How long after [at] until a look at [stat] could be believed; 0: a look at [at] already is. */
    fun waitFor(stat: String, at: Long): Long {
        val m = timeOf(stat) ?: return Long.MAX_VALUE
        if (safe(stat, at, at)) return 0L
        return (m + grain(m) + 1 - at).coerceAtLeast(1L)
    }
}
