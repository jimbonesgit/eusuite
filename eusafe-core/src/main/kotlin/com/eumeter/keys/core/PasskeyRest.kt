package com.eumeter.keys.core

/**
 * THREE NOES REST THE QUESTION (one rule for the computer and the phone; on the computer since 2026-12-22, on the
 * phone since 2026-12-24, docs/EUSAFE.md §14.43). When the person ANSWERED NO to a passkey question [NOS] times for
 * one site within [REST_MS], the question is not put again until the oldest of those noes is that old: a page or an
 * app cannot keep the question coming until a tired person says yes.
 *
 * Counted for the site's registrable domain (a page chooses its site id among its own subdomains, and would have a
 * fresh count with each). A question that ran out unanswered is not a no (the person may not have been there): the
 * caller does not report it. Of more than [SITES] sites the one whose last no is oldest is forgotten.
 *
 * [clock] is the caller's: milliseconds on a clock nobody can set where there is one (the phone's time since it
 * started). A no from "after now" (the clock went back, the phone restarted) is dropped, never kept as a rest that
 * cannot end. Kept in memory only: it ends with the program.
 */
class PasskeyRest(private val clock: () -> Long) {
    private val nos = HashMap<String, ArrayDeque<Long>>()

    /** The name the count is kept under, and the one said to the person. */
    fun key(rpId: String): String = Psl.registrable(rpId) ?: rpId

    /** The person answered no to a question about [rpId]. */
    fun saidNo(rpId: String) = synchronized(nos) {
        nos.getOrPut(key(rpId)) { ArrayDeque() }.addLast(clock())
        while (nos.size > SITES) nos.remove(nos.minByOrNull { it.value.lastOrNull() ?: Long.MIN_VALUE }!!.key)
    }

    /** True while the question for [rpId] rests. */
    fun resting(rpId: String): Boolean = synchronized(nos) {
        val k = key(rpId)
        val q = nos[k] ?: return false
        val now = clock()
        while (q.isNotEmpty() && now - q.first() !in 0..REST_MS) q.removeFirst()
        if (q.isEmpty()) { nos.remove(k); return false }
        q.size >= NOS
    }

    /** What the person is told while it rests. */
    fun words(rpId: String): String = "eusafe is not asking about a passkey for ${key(rpId)} again for a few minutes: the question was answered no $NOS times."

    /** The sites whose answers are remembered just now (the tests). */
    val sites: Set<String> get() = synchronized(nos) { nos.keys.toSet() }

    companion object {
        const val NOS = 3
        const val REST_MS = 5 * 60_000L
        const val SITES = 64
    }
}
