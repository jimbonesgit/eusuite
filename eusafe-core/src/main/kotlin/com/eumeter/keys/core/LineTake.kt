package com.eumeter.keys.core

import java.io.InputStream
import java.security.MessageDigest

/**
 * A FILE OF SEALED LINES, READ WITHOUT EVER HOLDING IT WHOLE, AND WHAT OF IT IS TAKEN (2026-12-25, docs/EUSAFE.md
 * §14.51). Whoever holds the folder writes what they like into any file there, so a file's size says nothing. What
 * they cannot make is a line this vault's words open. So: EVERY LINE THAT OPENS IS TAKEN, however many there are
 * (a device's honest file has no ceiling), and NOTHING ELSE IS, however little (§14.54: "a few" of them a file, over
 * many files and many looks, was any number): it stays where it is, is counted, and said. THE CEILINGS COUNT ONLY THE
 * REST, over the whole folder ([Budget]): a line that does not open, or one met before in the same file.
 */
internal object LineTake {
    /** More lines than this that do not open are no accident, in a file: said as rubbish and not as damage. Also the most of ANOTHER phrase's or a later format's lines that are left standing in the folder's copy of this device's own file. */
    const val MAX_STRAYS = 1_000
    const val MAX_STRAY_BYTES = 1024L * 1024

    /** What may still be read of a folder that does not open, over all its files: a thousand lines a file at least, so that no file can keep another from being read. */
    class Budget(private var lines: Long = Layout.MAX_FILE_LINES.toLong(), private var bytes: Long = Layout.MAX_FILE_BYTES) {
        fun allows(n: Int, b: Long): Boolean = (n <= MAX_STRAYS && b <= MAX_STRAY_BYTES) || (n <= lines && b <= bytes)
        fun spend(n: Int, b: Long) { lines = maxOf(0, lines - n); bytes = maxOf(0, bytes - b) }
    }

    enum class Judged { OPENS, /** another phrase's */ OTHER, /** a later format's */ LATER, /** of this vault (or of none), and does not open */ DAMAGED }

    class Taken(
        /** What is taken, in the file's order: the lines that open, or were held already. */
        val lines: List<String>,
        /** Another phrase's lines and a later format's, not taken: only while they are few, for the one caller that must not write them away. */
        val unknown: List<String>,
        val damaged: Int, val later: Int, val other: Set<String>,
        /** Reading stopped at a ceiling: there is more in the file. */
        val stopped: Boolean,
        /** What was in the file is, letter for letter, [lines] and [unknown] each with its line break. */
        val asWritten: Boolean,
        /** How far was read, and the SHA-256 of that: a file found to hold anything else is not judged line by line again while this stands. */
        val read: Long, val digest: String,
    ) {
        val text: String get() = if (lines.isEmpty()) "" else lines.joinToString("\n", postfix = "\n")
        val strays: Int get() = damaged + later + (if (other.isEmpty()) 0 else others)
        internal var others = 0
        /** So many that it is no accident. */
        val rubbish: Boolean get() = stopped || strays > MAX_STRAYS
        val empty: Boolean get() = lines.isEmpty() && strays == 0 && !stopped
        /** What is wrong with the file, in the reader's words ([VaultReader]); null: nothing. */
        val said: String? get() = if (empty) "the file is empty" else words(damaged)
        /** The same of what is LEFT STANDING in this device's own file: what is damaged there goes as it is written anew. */
        val saidOfStaying: String? get() = words(0)
        private fun words(damaged: Int): String? = buildList {
            if (damaged > 0) add("$damaged line${if (damaged == 1) "" else "s"} damaged or cut off")
            if (later > 0) add("$later line${if (later == 1) "" else "s"} from a newer eusafe")
            if (other.isNotEmpty()) add("lines from another phrase (${other.joinToString()})")
        }.joinToString(", ").ifEmpty { null }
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

    /** [known]: lines this device holds already (taken without a look). [keyId]: the key a line names, for the words. */
    fun take(input: InputStream, known: Set<String>, budget: Budget = Budget(), keyId: (String) -> String? = { null }, judge: (String) -> Judged): Taken {
        val order = ArrayList<String>(); val seen = HashSet<String>(); val unknown = LinkedHashSet<String>(); var unknownBytes = 0L
        val cut = ArrayList<String>(); val other = sortedSetOf<String>()
        var damaged = 0; var later = 0; var others = 0; var bad = 0; var badBytes = 0L; var stopped = false
        val sha = MessageDigest.getInstance("SHA-256")
        val read = lines(input, sha) { l, bytes ->
            // (a line that names no key anybody could have, one letter of it changed, is damaged and not another phrase's: 2026-12-26)
            val how = if (l == null) Judged.DAMAGED else if (l in seen) null else if (l in known) Judged.OPENS else judge(l).let { if (it == Judged.OTHER && keyId(l) == null) Judged.DAMAGED else it }
            if (how == Judged.OPENS) { seen += l!!; order += l }
            else {
                bad++; badBytes += bytes
                when (how) {
                    Judged.DAMAGED -> { damaged++; if (l != null && cut.size < MAX_STRAYS && l.length < 64 * 1024) cut += l }
                    Judged.LATER, Judged.OTHER -> {
                        if (how == Judged.LATER) later++ else { others++; if (other.size < 8) keyId(l!!)?.let { other += it } }
                        unknownBytes += bytes
                        if (unknown.size <= MAX_STRAYS && unknownBytes <= MAX_STRAY_BYTES) unknown += l!!
                    }
                    else -> {}
                }
            }
            stopped = !budget.allows(bad, badBytes)
            !stopped
        }
        budget.spend(bad, badBytes)
        // (the beginning of a line that is there whole says nothing the whole line does not: an interrupted write's leftover)
        if (cut.isNotEmpty()) { val whole = java.util.TreeSet(order); damaged -= cut.count { c -> whole.ceiling(c)?.startsWith(c) == true } }
        if (unknown.size > MAX_STRAYS || unknownBytes > MAX_STRAY_BYTES) unknown.clear()
        return Taken(order, unknown.toList(), damaged, later, other, stopped,
            asWritten = !stopped && order.sumOf { it.length + 1L } + unknown.sumOf { it.length + 1L } == read, read, sha.digest().toHex()).also { it.others = others }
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
