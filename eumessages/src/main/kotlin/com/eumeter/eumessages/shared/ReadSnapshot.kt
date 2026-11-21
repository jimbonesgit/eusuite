package com.eumeter.eumessages

/**
 * WHAT A MARK ALL READ FOUND UNREAD, to undo it by (Jim, 2026-11-21: mark
 * all read "has no undo"): each conversation's id and the unread count it
 * had. Compiled by the phone and the desktop (shared/), plain so it is
 * tested without either.
 */
class ReadSnapshot(val counts: Map<Long, Int>) {
    val size get() = counts.size

    /**
     * What to write back, given each conversation's count now: the count it
     * had, plus whatever arrived since (that was never read). A conversation
     * gone since is left out.
     */
    fun toRestore(now: Map<Long, Int>): Map<Long, Int> =
        counts.mapNotNull { (id, n) -> now[id]?.let { id to n + it } }.toMap()

    companion object {
        /** From (id, unread) of every conversation the list showed: only the unread are kept. */
        fun of(convs: List<Pair<Long, Int>>) = ReadSnapshot(convs.filter { it.second > 0 }.toMap())
    }
}
