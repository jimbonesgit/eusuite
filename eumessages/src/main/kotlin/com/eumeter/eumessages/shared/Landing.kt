package com.eumeter.eumessages

/**
 * WHICH MESSAGES OF A POSTING ARE NEW. A message is the same message when its
 * conversation, time, sender and text agree (Store.ingest), because apps post a
 * conversation's whole unread run again with every new message.
 *
 * Compiled by the phone and the desktop (shared/); plain, tested.
 */
object Landing {
    /**
     * The indexes of [posting] not yet held ([held]: the rows written down before it, by the same key).
     *
     * Messages ALIKE in one posting are as many messages: several photos sent together carry the same second, the
     * same sender and the same words ("📷 Photo"), and were folded into one (Jim, 2026-12-17: "not all photos
     * show if multiple sent together"). So the n-th of its like in a posting is new when fewer than n+1 like it
     * are held, and a repost that lists fewer of them adds nothing.
     */
    fun <K> fresh(held: List<K>, posting: List<K>): List<Int> {
        val count = held.groupingBy { it }.eachCount()
        return posting.indices.filter { i -> (count[posting[i]] ?: 0) <= nth(posting, i) }
    }

    /** Which of its like [posting] at [i] is: 0 for the first. */
    fun <K> nth(posting: List<K>, i: Int): Int {
        var n = 0
        for (j in 0 until i) if (posting[j] == posting[i]) n++
        return n
    }
}
