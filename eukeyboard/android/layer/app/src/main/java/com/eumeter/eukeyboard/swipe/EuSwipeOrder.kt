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
}
