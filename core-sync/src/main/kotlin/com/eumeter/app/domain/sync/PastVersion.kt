package com.eumeter.app.domain.sync

/**
 * AN OLDER EDIT OF A SESSION'S NOTE, CHANGED LATER (T88, 2027-01-01; Jim: "the actual original session's note for the
 * final state doesn't contain them"). A session's note is saved many times and its page shows the last of them. Opened
 * from its edits, an older one was changed where it stood, under the later ones, so the page never showed it. Now the
 * change goes on top, as the session's newest version: joined with what was written after the opened one where the two
 * do not meet in the same lines. Every version stays as it was. The phone and the computer both save by this.
 */
object PastVersion {
    data class Mark(val uid: String, val at: Long, val session: String?, val isReset: Boolean, val hasText: Boolean)

    /** [after]: the version the change is written on top of; [at]: the moment the new one is given. */
    data class OnTop(val after: String, val at: Long)

    /**
     * Where a change to [opened] goes; null = into that row itself: it is the one its session shows, it belongs to
     * none, or there is no moment free behind the last. [marks]: the note's versions and resets, in any order.
     * [endedAt]: the session's end (the clearing at an end starts no new piece: ui-core SessionRecords.pieces).
     */
    fun place(marks: List<Mark>, opened: String, endedAt: Long?): OnTop? {
        val all = marks.sortedBy { it.at }
        val from = all.indexOfFirst { it.uid == opened }
        val session = all.getOrNull(from)?.session ?: return null
        var last = from
        for (i in from + 1 until all.size) {
            val m = all[i]
            if (m.isReset) { if (endedAt == null || m.at < endedAt - 2_000L) break else continue }
            if (m.session == session && m.hasText) last = i
        }
        if (last == from) return null
        val at = all[last].at + 1
        if (all.getOrNull(last + 1)?.let { it.at <= at } == true) return null
        return OnTop(all[last].uid, at)
    }

    /** What is written on top: [edited], and what [last] has that [opened] had not, unless the same lines were changed two ways. */
    fun text(opened: String, edited: String, last: String): String =
        TextMerge.merge(base = opened, mine = edited, theirs = last).takeIf { it.clean }?.merged ?: edited
}
