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

    data class Entry(val ref: String, val name: String, val isDir: Boolean, val sig: String?)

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
}

object Digest {
    fun md5(bytes: ByteArray): String =
        java.security.MessageDigest.getInstance("MD5").digest(bytes)
            .joinToString("") { "%02x".format(it) }
}

/** One file's agreed state at last sync — the whole sync database. */
data class FileState(val ref: String, val remoteSig: String, val localMd5: String)
