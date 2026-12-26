package com.eumeter.keys.core

import java.io.InputStream
import java.security.MessageDigest

/**
 * A FILE OF SEALED LINES, READ WITHOUT EVER HOLDING IT WHOLE, AND WHAT OF IT IS TAKEN (2026-12-25, docs/EUSAFE.md
 * §14.51). Whoever holds the folder writes what they like into any file there, so a file's size says nothing. What
 * they cannot make is a line this vault's words open. So: EVERY LINE THAT OPENS IS TAKEN, however many there are
 * (a device's honest file has no ceiling), and THE CEILINGS COUNT ONLY THE REST: a line that does not open, or one
 * met before in the same file. Past [Layout.MAX_FILE_LINES] or [Layout.MAX_FILE_BYTES] of that, reading stops.
 */
internal object LineTake {
    /** Lines that do not open and are still carried along with those that do, as an accident leaves a few; more than this is rubbish, and none is taken. */
    const val MAX_STRAYS = 1_000
    const val MAX_STRAY_BYTES = 1024L * 1024

    enum class Judged { OPENS, /** another phrase's, a later format's, a key not here yet: not ours to call rubbish */ UNKNOWN, /** of this vault, and does not open */ DAMAGED }

    class Taken(
        /** What is taken, in the file's order: lines already held, lines that open, and the few strays. */
        val lines: List<String>,
        /** How many of [lines] open or were held already. */
        val good: Int,
        /** How many lines were left where they are for not opening; 0 when they were few enough to come along. */
        val left: Int,
        /** Reading stopped at a ceiling: there is more in the file. */
        val stopped: Boolean,
        /** What was in the file is, letter for letter, [lines] each with its line break. */
        val asWritten: Boolean,
        /** How far was read, and the SHA-256 of that: a file found to be mostly rubbish is not judged line by line again while this stands. */
        val read: Long, val digest: String,
    ) {
        val text: String get() = if (lines.isEmpty()) "" else lines.joinToString("\n", postfix = "\n")
        val rubbish: Boolean get() = left > 0 || stopped
    }

    /**
     * Every line of [input] to [visit], trimmed, a byte-order mark taken off, blank ones passed over; with its length
     * in bytes. [visit] answers false to stop. Returns how many bytes were read. A line longer than a whole file's
     * ceiling is not gathered: [visit] gets null for it.
     */
    fun lines(input: InputStream, digest: MessageDigest? = null, visit: (String?, Long) -> Boolean): Long {
        val buf = ByteArray(64 * 1024)
        var line = ByteArray(1024); var n = 0; var tooLong = false; var total = 0L
        fun end(): Boolean {
            if (tooLong) { tooLong = false; n = 0; return true }
            val text = String(line, 0, n, Charsets.UTF_8).trim().removePrefix("\uFEFF").trim()
            val length = n + 1L; n = 0
            return text.isEmpty() || visit(text, length)
        }
        while (true) {
            val got = input.read(buf)
            if (got < 0) break
            for (i in 0 until got) {
                val b = buf[i]
                val on = when {
                    b == '\n'.code.toByte() || b == '\r'.code.toByte() -> (n == 0 && !tooLong) || end()
                    tooLong -> true
                    n >= Layout.MAX_FILE_BYTES -> { tooLong = true; visit(null, n + 1L) }
                    else -> { if (n == line.size) line = line.copyOf(minOf(Layout.MAX_FILE_BYTES, n * 2L).toInt()); line[n++] = b; true }
                }
                if (!on) { digest?.update(buf, 0, i + 1); return total + i + 1 }
            }
            digest?.update(buf, 0, got)
            total += got
        }
        if (n > 0) end()
        return total
    }

    /**
     * [known]: lines this device holds already (taken without a look). [own]: this device's own file, where a line of
     * this vault that does not open is nothing this device wrote: never taken, however few.
     */
    fun take(input: InputStream, known: Set<String>, own: Boolean = false, judge: (String) -> Judged): Taken {
        val order = ArrayList<String>(); val seen = HashSet<String>()
        val strays = LinkedHashSet<String>(); var strayCount = 0; var strayBytes = 0L
        var bad = 0; var badBytes = 0L; var stopped = false
        val sha = MessageDigest.getInstance("SHA-256")
        val read = lines(input, sha) { l, bytes ->
            if (l != null && l in seen) { bad++; badBytes += bytes }
            else {
                val how = if (l == null) Judged.DAMAGED else if (l in known) Judged.OPENS else judge(l)
                if (how == Judged.OPENS) { seen += l!!; order += l }
                else {
                    bad++; badBytes += bytes
                    if (l == null || l !in strays) { strayCount++; strayBytes += bytes }
                    if (l != null && !(own && how == Judged.DAMAGED) && strayCount <= MAX_STRAYS && strayBytes <= MAX_STRAY_BYTES && strays.add(l)) order += l
                }
            }
            stopped = bad > Layout.MAX_FILE_LINES || badBytes > Layout.MAX_FILE_BYTES
            !stopped
        }
        val few = strayCount <= MAX_STRAYS && strayBytes <= MAX_STRAY_BYTES && !stopped
        val lines = if (few) order else order.filter { it !in strays }
        return Taken(lines, seen.size, if (few) 0 else strayCount, stopped, asWritten = lines.sumOf { it.length + 1L } == read && !stopped, read, sha.digest().toHex())
    }

    /** Whether the first [read] bytes of [input] still have [digest]. */
    fun stands(input: InputStream, read: Long, digest: String): Boolean {
        val sha = MessageDigest.getInstance("SHA-256"); val buf = ByteArray(64 * 1024); var left = read
        while (left > 0) { val n = input.read(buf, 0, minOf(left, buf.size.toLong()).toInt()); if (n < 0) return false; sha.update(buf, 0, n); left -= n }
        return sha.digest().toHex() == digest
    }

    /** Lines of [input] to [visit] until it says stop, or ten times the ceilings: for a look that keeps nothing of a file but an id. */
    fun scan(input: InputStream?, visit: (String) -> Boolean) {
        input ?: return
        var n = 0L; var bytes = 0L
        input.use { lines(it) { l, b -> n++; bytes += b; (l == null || visit(l)) && n < 10L * Layout.MAX_FILE_LINES && bytes < 10 * Layout.MAX_FILE_BYTES } }
    }
}
