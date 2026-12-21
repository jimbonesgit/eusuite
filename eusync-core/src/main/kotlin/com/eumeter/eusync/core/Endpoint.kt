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
)
