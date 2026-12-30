package com.eumeter.eubooks.core

import com.eumeter.common.SafeFile
import java.io.File

/**
 * EVERY WRITE CAN FAIL (docs/EUBOOKS.md, "Writing"): a full disk, a folder that cannot be written. The one way eubooks
 * writes its own small files: places, notes, highlights, what is said of a book, settings, what is kept beside them.
 *
 * It never throws. What could not be written is held here, in its order, and tried again before anything newer is
 * written ([retry] by the clock while there is trouble): so nothing overtakes, and nothing is lost while the program
 * runs. [onTrouble] is told when it begins (why, in a few words) and when it is over (null), once each.
 *
 * A line half written by a disk that filled up is taken off again; a line written twice says the same thing once.
 */
class Keeper(private val onTrouble: (String?) -> Unit = {}) {
    private class Job(val file: File, val lines: List<String>?, val whole: (() -> ByteArray)?)
    private val held = ArrayDeque<Job>()
    private val lock = Any()

    /** How many writes are held because they could not be made. */
    val waiting: Int get() = synchronized(lock) { held.size }
    @Volatile var trouble: String? = null
        private set

    /** Whole lines added to a journal. True when they are on the disk now. */
    fun append(file: File, lines: List<String>): Boolean = if (lines.isEmpty()) true else take(Job(file, lines, null))

    /** A small file written whole; [bytes] is asked for at the moment it is written, so what waits is never old. One that waits for the same file gives way. */
    fun whole(file: File, bytes: () -> ByteArray): Boolean {
        synchronized(lock) { held.removeAll { it.whole != null && it.file == file } }
        return take(Job(file, null, bytes))
    }
    fun text(file: File, text: () -> String) = whole(file) { text().toByteArray(Charsets.UTF_8) }
    fun properties(file: File, props: java.util.Properties, comment: String) = whole(file) { java.io.ByteArrayOutputStream().also { b -> synchronized(props) { props.store(b, comment) } }.toByteArray() }

    /** A journal's lines as they are, those still held included. */
    fun lines(file: File): List<String> {
        val had = runCatching { if (file.isFile) file.readLines() else emptyList() }.getOrDefault(emptyList())
        val more = synchronized(lock) { held.filter { it.file == file }.flatMap { it.lines.orEmpty() } }
        return if (more.isEmpty()) had else had + more
    }

    /** Nothing more is written: another took over these files (eubooks was started again), and what this one still holds in memory is of before. */
    @Volatile var closed = false

    private fun take(j: Job): Boolean { if (closed) return true; synchronized(lock) { held += j }; return retry() }

    /** Writes what is held, the oldest first, until one fails. True when nothing is left. */
    fun retry(): Boolean {
        var told: String? = trouble; var now: String? = null
        val done = synchronized(lock) {
            if (closed) held.clear()
            while (held.isNotEmpty()) {
                val j = held.first()
                try { put(j); held.removeFirst() } catch (e: Exception) { now = why(e); break }
            }
            told = trouble; trouble = now
            held.isEmpty()
        }
        if ((told == null) != (now == null)) onTrouble(now)
        return done
    }

    private fun put(j: Job) = synchronized(FILES) {
        j.file.absoluteFile.parentFile?.mkdirs()
        if (j.whole != null) { SafeFile.write(j.file, j.whole.invoke()); return@synchronized }
        val was = if (j.file.isFile) j.file.length() else -1L
        try { SafeFile.appendLines(j.file, j.lines!!) } catch (e: Exception) {
            // half a line on a full disk: off again, or each try would leave another
            runCatching { if (was >= 0 && j.file.length() > was) java.io.RandomAccessFile(j.file, "rw").use { it.setLength(was) } }
            throw e
        }
    }

    companion object {
        /** Two windows of eubooks in one program (a share arriving beside the shelf) write the same journals: one at a time. */
        private val FILES = Any()
        /** Why a write failed, in the words of a person. */
        fun why(e: Throwable): String {
            val m = generateSequence(e) { it.cause }.mapNotNull { it.message }.joinToString(" ")
            return if (listOf("no space", "enospc", "quota", "edquot").any { m.contains(it, true) }) FULL else SHUT
        }
        const val FULL = "there is no room left"
        const val SHUT = "its storage can't be written to just now"
    }
}
