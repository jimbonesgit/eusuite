package com.eumeter.eubooks.core

/**
 * A BOOK KNOWN BY ITS TEXT (docs/EUBOOKS.md, "Which book"). A book's id is its file's bytes, so one more detail written
 * into the file, or a newer edition, is another id. This is a small mark of the words themselves: of every stretch of
 * [WINDOW] letters in the book a number is made, and the [KEEP] smallest are kept. Two files of one text share them all;
 * an edition with a new foreword nearly all; two different books none.
 */
object TextPrint {
    const val WINDOW = 24
    const val KEEP = 64
    /** Above this share the two are one book; under [ASK] they are not; between, the person is asked. */
    const val SAME = 0.5
    const val ASK = 0.12

    fun of(chapters: List<String>): LongArray {
        val heap = java.util.TreeSet<Long>()
        val ring = IntArray(WINDOW); var n = 0; var h = 0L
        var drop = 1L; repeat(WINDOW - 1) { drop *= BASE }
        for (c in chapters) for (raw in c) {
            if (!raw.isLetterOrDigit()) continue
            val x = raw.lowercaseChar().code + 7
            if (n >= WINDOW) h -= ring[n % WINDOW] * drop
            h = h * BASE + x; ring[n % WINDOW] = x; n++
            if (n < WINDOW) continue
            val m = mix(h)
            if (heap.size < KEEP) heap += m else if (m < heap.last() && heap.add(m)) heap.pollLast()
        }
        return heap.toLongArray()
    }

    /** How much of their text two books share, 0..1, as far as their marks tell. */
    fun like(a: LongArray, b: LongArray): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val x = a.toHashSet(); val y = b.toHashSet()
        val both = (x + y).sorted().take(minOf(KEEP, maxOf(a.size, b.size)))
        return both.count { it in x && it in y }.toDouble() / both.size
    }

    fun write(p: LongArray) = p.joinToString(" ") { java.lang.Long.toUnsignedString(it, 36) }
    fun read(s: String): LongArray = s.split(' ').filter { it.isNotEmpty() }.mapNotNull { runCatching { java.lang.Long.parseUnsignedLong(it, 36) }.getOrNull() }.toLongArray()

    private const val BASE = 1_000_003L
    private fun mix(v: Long): Long { var z = v * -7046029254386353131L; z = (z xor (z ushr 32)) * -2658845628452823115L; return z xor (z ushr 29) }
}
