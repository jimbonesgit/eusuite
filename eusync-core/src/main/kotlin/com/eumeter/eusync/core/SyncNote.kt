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
    /** Takes the paths [which] picks out of the history's rows ([log]: the phone's and the computer's form alike); counts and words stay. True when there were any. */
    fun forgetPaths(log: org.json.JSONArray, which: (String) -> Boolean): Boolean {
        var any = false
        for (i in 0 until log.length()) { val row = log.optJSONObject(i) ?: continue
            for (k in listOf("pulled", "pushed", "deleted", "conflicts")) { val a = row.optJSONArray(k) ?: continue
                val all = (0 until a.length()).map { a.optString(it) }; val keep = all.filterNot(which)
                if (keep.size != all.size) { any = true; row.put(k, org.json.JSONArray().also { o -> keep.forEach { o.put(it) } }) } } }
        return any
    }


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
        /** Files SEEN moved in the folder that this run could not take (MirrorSync.Result.untaken). Never a quiet
         *  "nothing had changed": the change is there, it is only not here yet. */
        untaken: Int = 0,
        /** The folder could not be listed at all: what other devices sent is unknown, which is not "nothing". */
        lookFailed: Boolean = false,
    ): String {
        val waits = when {
            lookFailed -> "could not look in the folder for other devices' changes, trying again soon"
            untaken > 0 -> "$untaken in the folder not taken yet"
            else -> null
        }
        val left = listOfNotNull(
            if (declined > 0) "$declined left for the full check" else null, waits,
        ).joinToString(", ").ifEmpty { null }
        if (isQuiet(pulled, pushed, conflicts, deleted)) {
            if (left != null) return left
            return if (skipped) "nothing had changed here or in the folder"
            else "checked everything: already in step"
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
            "list of which ones wasn't kept: either the entry predates " +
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

    /**
     * WHEN IT LAST LOOKED, TOOK AND SENT, as three separate facts (Jim, 2026-12-21). "Last synced 4 min ago" was one
     * time for three different things: a run that only sent, a run that looked in the folder and found nothing, and
     * a run that brought something here all read the same, so "has this device looked for what the other one
     * sent?" had no answer on the screen. 0 = never (since this was first recorded), and is left out.
     */
    fun stampsLine(lookedAt: Long, tookAt: Long, sentAt: Long, now: Long): String = listOfNotNull(
        if (lookedAt > 0L) "Looked in the folder ${ago(lookedAt, now)}" else null,
        if (tookAt > 0L) "took something ${ago(tookAt, now)}" else null,
        if (sentAt > 0L) "sent something ${ago(sentAt, now)}" else null,
    ).joinToString(" \u00b7 ").replaceFirstChar { it.uppercase() }

    /**
     * WHAT A HISTORY ROW SHOWS. Rendered from the run's counts so every screen agrees; but the stored words are kept
     * wherever they say more than the counts can: a quiet row that is not the plain "nothing had changed" (a wait for
     * the network, a look that failed, a gap), and a row whose words go on after the counts ("1 up, 1 in the folder
     * not taken yet"). Until 2026-12-21 every quiet row was shown as "nothing had changed here or in the folder",
     * also the ones that had not looked at all.
     */
    fun shown(note: String, ok: Boolean, hasCounts: Boolean, pulled: Int, pushed: Int, conflicts: Int, deleted: Int, skipped: Boolean): String {
        if (!ok || !hasCounts) return note
        val fromCounts = summarise(pulled, pushed, conflicts, deleted, skipped)
        return when {
            note.isBlank() -> fromCounts
            isQuiet(pulled, pushed, conflicts, deleted) -> note
            note.startsWith(fromCounts) -> note
            else -> fromCounts
        }
    }

    /** "no look in the folder for 1 h 52 min before this one": the history's own line for a long silence. */
    fun gapNote(gapMs: Long): String {
        val min = gapMs / 60_000L
        val span = if (min < 60) "$min min" else "${min / 60} h ${min % 60} min"
        return "no look in the folder for $span before this one"
    }

    /** A silence worth a line: more than twice the timed pass's quarter of an hour, with some slack. */
    const val GAP_WORTH_SAYING_MS = 35 * 60_000L

    /** One plain line of a run for the run log both devices keep: what it looked at, what it decided, why. */
    fun runLine(kind: String, surface: String, r: MirrorSync.Result, tookMs: Long, /** [CheapLook.Plan.kind], on a timed look. */ look: String? = null): String = buildString {
        append(kind).append(" | ").append(surface).append(" | ")
        if (look != null) append(look).append(" | ")
        append(when { r.lookFailed -> "could NOT look in the folder"; r.looked -> "looked in the folder"; else -> "did not look in the folder" })
        append(" | took ").append(r.pulled)
        if (r.pulledPaths.isNotEmpty()) append(" (").append(r.pulledPaths.take(4).joinToString(", ")).append(if (r.pulledPaths.size > 4) ", ..." else "").append(")")
        append(" | sent ").append(r.pushed)
        if (r.pushedPaths.isNotEmpty()) append(" (").append(r.pushedPaths.take(4).joinToString(", ")).append(if (r.pushedPaths.size > 4) ", ..." else "").append(")")
        if (r.declined > 0) append(" | ").append(r.declined).append(" left for the full check")
        if (r.untaken.isNotEmpty()) append(" | NOT TAKEN: ").append(r.untaken.take(6).joinToString("; "))
        if (r.listingBehind.isNotEmpty()) append(" | THE FOLDER'S LISTING WAS BEHIND for ").append(r.listingBehind.joinToString(", ")).append(" (taken all the same)")
        append(" | ").append(r.listRequests).append(" listings, ").append(tookMs / 100 / 10.0).append(" s")
        append(" | ").append(r.note())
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
