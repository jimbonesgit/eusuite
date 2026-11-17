package com.eumeter.ui.reminder

// A NOTE ON A PAST REMINDER (Jim, 2026-11-17: "tap something in history
// to add a note, like if it got cancelled or want to record something
// about the past event").
//
// A history line IS an entry row of the reminder metric, and an entry
// already has a `note` — the same field the log's entry editor writes, the
// one every sync and backup already carries. The engines put their own
// stamp there ("🔔 09:00", "🔔 09:00 · seen 09:04", "✓ done 09:10"), so
// the field is shared by a rule instead of a new column:
//
//     line 1          the engine's stamp, if the row has one
//     everything after the person's own words
//
// A row with no stamp (written by hand in the log, imported) is all the
// person's. Each side only ever rewrites its own part, through the
// functions here, so "seen" landing on a row never touches the words and
// saving the words never drops "seen".

private fun isStamp(line: String): Boolean = line.startsWith("🔔") || line.startsWith("✓")

/** The engine's stamp line of a stored entry note, or "" when it has none. */
fun reminderNoteStamp(stored: String?): String {
    val first = stored.orEmpty().substringBefore('\n')
    return if (isStamp(first)) first else ""
}

/** The person's own words in a stored entry note — what the history shows
 *  under the line and what its editor opens with. */
fun reminderNoteText(stored: String?): String {
    val s = stored.orEmpty()
    return (if (reminderNoteStamp(s).isEmpty()) s else s.substringAfter('\n', "")).trim()
}

/** [stored] with the person's words replaced by [text] (blank = none); the
 *  stamp stays exactly as it is. Null when nothing is left to store. */
fun reminderNoteWithText(stored: String?, text: String): String? {
    val stamp = reminderNoteStamp(stored)
    val words = text.trim()
    return when {
        words.isEmpty() -> stamp.ifEmpty { null }
        // Words that begin like a stamp, on a row without one, go to the
        // second line so they are never mistaken for the engine's.
        stamp.isEmpty() -> if (isStamp(words)) "\n" + words else words
        else            -> stamp + "\n" + words
    }
}

/** [stored] with "seen HH:mm" added to the stamp — the words are untouched. */
fun reminderNoteSeen(stored: String?, seenAt: String): String {
    val stamp = reminderNoteStamp(stored).ifEmpty { "🔔" } + " · seen " + seenAt
    val words = reminderNoteText(stored)
    return if (words.isEmpty()) stamp else stamp + "\n" + words
}

/** [stored] with the stamp's "seen" taken back off — the words are untouched. */
fun reminderNoteUnseen(stored: String?): String? {
    val stamp = reminderNoteStamp(stored)
    if (stamp.isEmpty()) return stored
    val words = reminderNoteText(stored)
    val bare = stamp.substringBefore(" · seen")
    return if (words.isEmpty()) bare else bare + "\n" + words
}
