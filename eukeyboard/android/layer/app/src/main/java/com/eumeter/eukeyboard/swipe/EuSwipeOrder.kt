// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.swipe

/**
 * THE SENTENCE HAS A SAY IN WHICH SWIPED WORD COMES FIRST. The engine orders words by the path alone (and by its
 * model where there is one); two words whose paths are nearly the same ("is" and "us", "tot" and "toy") are then a
 * coin toss. HeliBoard's dictionaries know which words follow the ones before, in the language and in the person's
 * own history, so a candidate they expect is moved up. Plain Kotlin, no Android: tested on the JVM.
 *
 * Kept small on purpose: only candidates already close to the best by their path ([NEAR] nats) can be moved, and by
 * at most [WORTH] nats, so the sentence breaks ties and never invents a word the finger did not draw.
 */
object EuSwipeOrder {
    /** What being the most expected next word is worth, in nats (the last expected word is worth half of it). */
    const val WORTH = 1.5f
    /** How far behind the best path a candidate may be and still be helped. */
    const val NEAR = 3.0f

    /**
     * [found]: the engine's words with their scores in nats, 0 for the best and less for the others, best first.
     * [likely]: the words expected after the words before, most expected first. Returns [found] in its new order,
     * scores again counted from the best.
     */
    fun order(found: List<Pair<String, Float>>, likely: List<String>): List<Pair<String, Float>> {
        if (found.size < 2 || likely.isEmpty()) return found
        val rank = HashMap<String, Int>()
        for ((i, w) in likely.withIndex()) rank.putIfAbsent(w.lowercase(), i)
        val best = found.maxOf { it.second }
        val moved = found.map { (word, nats) ->
            val r = rank[word.lowercase()]
            if (r == null || best - nats > NEAR) word to nats
            else word to nats + WORTH * (1f - 0.5f * r / likely.size)
        }
        val top = moved.maxOf { it.second }
        // stable: words the sentence says nothing of keep the engine's order among themselves
        return moved.sortedByDescending { it.second }.map { it.first to it.second - top }
    }

    /** How many words of one language the swipe engine is given at most. */
    const val MOST = 200_000

    /**
     * THE SWIPE ENGINE GETS THE WORDS PEOPLE USE, NOT EVERY WORD. [lines] is "word<TAB>frequency" lines (1 to 255),
     * as the dictionary gives them. With a dictionary of 670,000 words (the French one, 2026-12-25) the keyboard
     * held about 165 MB on the emulator where it had held 95; and a path drawn by a finger is nearer some rare word
     * the more rare words there are. So when there are more than [most] lines, the most frequent [most] are kept:
     * every word above the frequency where the count is reached, and of the words at that frequency the first ones,
     * in the dictionary's order. Typing still has the whole dictionary. Lines without a number count as 0.
     */
    fun mostUsed(lines: ByteArray, most: Int = MOST): ByteArray {
        val counts = IntArray(256)
        var total = 0
        eachLine(lines) { _, _, f -> counts[f]++; total++ }
        if (total <= most) return lines
        var above = 0; var edge = 255
        while (edge > 0 && above + counts[edge] <= most) { above += counts[edge]; edge-- }
        var room = most - above
        val out = java.io.ByteArrayOutputStream(lines.size / 2)
        eachLine(lines) { from, to, f ->
            if (f > edge) out.write(lines, from, to - from)
            else if (f == edge && room > 0) { out.write(lines, from, to - from); room-- }
        }
        return out.toByteArray()
    }

    /** Each line of [lines] as [from, to) with its newline, and the number after its tab (0 to 255). */
    private inline fun eachLine(lines: ByteArray, then: (Int, Int, Int) -> Unit) {
        var from = 0
        while (from < lines.size) {
            var to = from; var tab = -1
            while (to < lines.size && lines[to] != '\n'.code.toByte()) { if (lines[to] == '\t'.code.toByte()) tab = to; to++ }
            var f = 0
            if (tab >= 0) for (i in tab + 1 until to) { val d = lines[i] - '0'.code.toByte(); if (d in 0..9) f = f * 10 + d else { f = 0; break } }
            val end = if (to < lines.size) to + 1 else to
            if (to > from) then(from, end, f.coerceIn(0, 255))
            from = end
        }
    }
}
