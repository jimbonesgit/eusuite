package com.eumeter.euview

import com.eumeter.ui.files.DraftKeeper
import com.eumeter.ui.files.FileSource
import java.io.File

/**
 * PARKED DRAFTS (docs/USABILITY_2026-11-21.md U9, the family's F2: work is
 * never lost on leaving). What was typed into a text file, annotated onto a
 * PDF or changed in an office file and NOT saved is written here — euview's
 * own private files, nothing secret, so plain — a beat after each change
 * and as the window stops showing; the file opening again offers it back
 * ("What you hadn't saved is back" + Discard). Cleared on save and discard.
 *
 * One file per (file, kind of work), named by a hash of the file's link, so
 * no name or path of the person's shows in the folder. Written beside and
 * renamed into place: a draft is whole or absent, never half.
 *
 * Pure but for the folder it is given: held by the JVM tests.
 */
class DraftStore(private val dir: File, private val clock: () -> Long = System::currentTimeMillis) {

    private fun file(key: String, what: String) = File(dir, hash(key) + "." + what.filter { it.isLetterOrDigit() })

    /**
     * Parks [bytes] for [key]; null takes the draft away. [stamp]: what the
     * file itself was when this was parked (its size), for a draft that is
     * only good over that very file. false = not parked (too big, or the
     * write failed).
     */
    @Synchronized
    fun park(key: String, what: String, bytes: ByteArray?, stamp: Long = NO_STAMP): Boolean {
        val f = file(key, what)
        if (bytes == null) { f.delete(); return true }
        if (bytes.size > MAX_BYTES) return false
        return runCatching {
            dir.mkdirs()
            val tmp = File(dir, f.name + ".tmp")
            tmp.outputStream().use { o -> o.write(java.nio.ByteBuffer.allocate(8).putLong(stamp).array()); o.write(bytes) }
            if (!tmp.renameTo(f)) { f.delete(); if (!tmp.renameTo(f)) { tmp.delete(); return false } }
            true
        }.getOrDefault(false)
    }

    /**
     * What was parked, or null. With a [stamp]: only if the file is still
     * what it was then — a draft made over a file that has since been
     * replaced is taken away, not offered over the new one.
     */
    @Synchronized
    fun load(key: String, what: String, stamp: Long = NO_STAMP): ByteArray? = runCatching {
        val f = file(key, what).takeIf { it.isFile } ?: return null
        val all = f.readBytes()
        if (all.size < 8) { f.delete(); return null }
        val was = java.nio.ByteBuffer.wrap(all, 0, 8).long
        if (stamp != NO_STAMP && was != stamp) { f.delete(); return null }
        all.copyOfRange(8, all.size)
    }.getOrNull()

    /**
     * Housekeeping, once a start: drafts nobody came back for in [maxAgeMs]
     * go (their file was deleted, or never opened again), half-written
     * leftovers too, and the oldest beyond [maxTotal] bytes.
     */
    @Synchronized
    fun prune(maxAgeMs: Long = 90L * 24 * 3600 * 1000, maxTotal: Long = 512L * 1024 * 1024) {
        val all = dir.listFiles()?.filter { it.isFile } ?: return
        val now = clock()
        val kept = ArrayList<File>()
        for (f in all) {
            if (f.name.endsWith(".tmp") || now - f.lastModified() > maxAgeMs) f.delete() else kept += f
        }
        var total = kept.sumOf { it.length() }
        for (f in kept.sortedBy { it.lastModified() }) {
            if (total <= maxTotal) break
            total -= f.length(); f.delete()
        }
    }

    companion object {
        /** The most one draft may weigh (a PDF with its annotations is the whole PDF). */
        const val MAX_BYTES = 96 * 1024 * 1024
        const val NO_STAMP = -1L

        fun hash(key: String): String =
            java.security.MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
                .take(20).joinToString("") { "%02x".format(it) }
    }
}

/** euview's [DraftKeeper]: [DraftStore] in the app's private files, keyed by a file's link. */
class EuviewDrafts(private val ctx: android.content.Context) : DraftKeeper() {
    val store = DraftStore(File(ctx.filesDir, "drafts"))

    private fun link(source: FileSource): String? = (source as? UriSource)?.uri?.toString()

    /**
     * Text (and a .docx's paragraphs) tell a changed file apart by their own
     * mark. A PDF or office draft is the WHOLE file with the changes in it,
     * so it is only offered over the very file it was made from: the file's
     * size NOW (asked afresh: a save here changes it) is its stamp.
     */
    private fun stamp(source: FileSource, what: String): Long =
        if (what == "text" || what == "docx") DraftStore.NO_STAMP
        else (source as? UriSource)?.let { runCatching { UriSource(ctx, it.uri, it.mime).size }.getOrNull() } ?: -2L

    override fun load(source: FileSource, what: String): ByteArray? = link(source)?.let { store.load(it, what, stamp(source, what)) }

    override fun park(source: FileSource, what: String, bytes: ByteArray?) {
        val key = link(source) ?: return
        if (bytes == null) store.park(key, what, null) else store.park(key, what, bytes, stamp(source, what))
    }

    /** "Discard changes?" answered Discard at the window's own ask: nothing of this file is offered back. */
    fun discard(source: FileSource) { for (what in KINDS) park(source, what, null) }

    private companion object { val KINDS = listOf("text", "docx", "pdf", "office") }
}
