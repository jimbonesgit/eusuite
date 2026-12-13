package com.eumeter.eusync.core

/**
 * The ONE place a sync run is turned into words.
 *
 * The history used to store a rendered sentence next to the file lists and
 * let each screen phrase things its own way. The two then drifted: the
 * summary line was built from COUNTS, the detail view decided "nothing
 * needed moving" from whether the stored PATH LISTS were empty — so an
 * entry could say "pushed 2" on one screen and "nothing needed moving" on
 * the next. Paths go missing for ordinary reasons (they are capped, and
 * entries written by older builds have none at all), so any wording derived
 * from them contradicts the counts sooner or later.
 *
 * Counts are the record. Every screen renders from them, through here.
 */
object SyncNote {

    /** Nothing moved, and we know that from the counts themselves. */
    fun isQuiet(pulled: Int, pushed: Int, conflicts: Int, deleted: Int): Boolean =
        pulled + pushed + conflicts + deleted == 0

    /**
     * The one-line summary. [skipped] means the run ended on the fast path
     * without walking — worth distinguishing, because "checked, nothing had
     * changed" and "walked everything, found nothing to do" are different
     * facts about the same quiet result.
     */
    fun summarise(
        pulled: Int,
        pushed: Int,
        conflicts: Int,
        deleted: Int,
        skipped: Boolean = false,
        /** Files the cheap carry looked at and LEFT for the full check
         *  (no agreement on record, or moved on both sides). Zero on a
         *  walk, which settles them. Said out loud: a run that declined
         *  three files and moved nothing else used to read as if nothing
         *  had changed, which is not what happened. */
        declined: Int = 0,
    ): String {
        val left = if (declined > 0) "$declined left for the full check" else null
        if (isQuiet(pulled, pushed, conflicts, deleted)) {
            if (left != null) return left
            return if (skipped) "nothing had changed here or in the folder"
            else "checked everything — already in step"
        }
        val parts = mutableListOf<String>()
        if (pulled > 0) parts += "$pulled down"
        if (pushed > 0) parts += "$pushed up"
        if (conflicts > 0) {
            parts += "$conflicts kept both way${if (conflicts == 1) "" else "s"}"
        }
        if (deleted > 0) parts += "$deleted removed"
        left?.let { parts += it }
        return parts.joinToString(", ")
    }

    /**
     * Why a detail view has no file list to show. Returns null when there
     * IS something to list.
     *
     * This is the fix for the contradiction: when counts say work happened
     * but no paths were stored, say exactly that instead of claiming
     * nothing moved.
     */
    fun missingPathsReason(
        pulled: Int,
        pushed: Int,
        conflicts: Int,
        deleted: Int,
        storedPathCount: Int,
        skipped: Boolean = false,
    ): String? {
        if (storedPathCount > 0) return null
        if (skipped) {
            return "This device and the folder already matched, so eusync " +
                "stopped before walking the folder. Nothing was read or written."
        }
        if (isQuiet(pulled, pushed, conflicts, deleted)) {
            return "eusync compared this device and the folder file by file and found nothing " +
                "to carry. Nothing was changed."
        }
        // Counts say work happened but the paths are gone.
        val total = pulled + pushed + conflicts + deleted
        return "This run moved $total file${if (total == 1) "" else "s"}, but the " +
            "list of which ones wasn't kept — either the entry predates " +
            "file-level history, or the list was trimmed. The counts above are " +
            "still accurate."
    }

    /**
     * How long ago [at] was, for a glance: "just now", "12 min ago",
     * "3 h ago", "2 days ago". A weekday and a time ("Wed 14:22") cannot
     * tell this week from last week, and "is my stuff synced?" is exactly
     * the question of how long ago.
     */
    fun ago(at: Long, now: Long): String {
        val ms = now - at
        if (ms < 60_000L) return "just now" // a little clock skew included
        val min = ms / 60_000L
        if (min < 60) return "$min min ago"
        val h = min / 60
        if (h < 24) return "$h h ago"
        val days = h / 24
        return "$days day${if (days == 1L) "" else "s"} ago"
    }

    /** A surface's standing note that says the last run did NOT carry —
     *  a failure, a stop, a removal, a wait. Everything else a surface keeps
     *  as its note is a carry's own summary ([summarise]) or a plain fact. */
    fun isTrouble(note: String): Boolean {
        val n = note.trimStart().lowercase()
        return TROUBLE_STARTS.any { n.startsWith(it) }
    }

    private val TROUBLE_STARTS = listOf(
        "failed", "sync failed", "stopped", "interrupted", "waiting", "not signed in",
    )

    /**
     * The one standing line under a record or room: WHEN it last carried
     * (relative) and WHAT happened. The last successful carry's time is
     * never put beside a later failure as if it were the failure's time:
     * "failed: … · last carried 3 h ago" says both facts, in order.
     */
    fun lastCarriedLine(lastSyncAt: Long, note: String, now: Long): String {
        // "SYNCED", NOT "CARRIED" (Jim, 2026-12-08): the time is the last pass that SUCCEEDED, whether or not it had
        // anything to move. "Last carried 3 days ago" read as "nothing has crossed for 3 days".
        val carried = if (lastSyncAt > 0L) "last synced ${ago(lastSyncAt, now)}" else "not synced yet"
        return when {
            note.isBlank() -> if (lastSyncAt > 0L) carried.replaceFirstChar { it.uppercase() } else ""
            isTrouble(note) -> "$note \u00b7 $carried"
            lastSyncAt <= 0L -> note
            else -> carried.replaceFirstChar { it.uppercase() } + " \u00b7 " + note
        }
    }
}
