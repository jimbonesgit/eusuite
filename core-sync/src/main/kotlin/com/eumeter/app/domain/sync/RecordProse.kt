package com.eumeter.app.domain.sync

/**
 * The words of the readable files the backup writes into the record folder
 * beside the record itself: the quick notes all together, a room's sessions
 * and what was recorded outside them, a text metric's log.
 *
 * Until 2026-12-22 their headings and the join between an entry and its note
 * were a long dash ("# Lab \u2014 session", "- 10:00 \u00b7 mood: 7  \u2014  slept badly").
 * They are sentences now ("# Lab: session", "…mood: 7, note: slept badly").
 *
 * Nothing reads these files back: they are drawn from the record every time,
 * and the record is what is merged. What matters is that the files are carried
 * between devices, and a device on an older build still draws the dash. So the
 * change is made once per file and then left: see [sameButForDash].
 */
object RecordProse {
    private const val DASH = "\u2014"

    /** Between an entry (a pulse, a recording) and the note that goes with it. */
    const val NOTE_JOIN = ", note: "

    const val QUICK_NOTES_HEADING = "# quick notes, all together"
    fun sessionHeading(room: String) = "# $room: session"
    fun outsideSessionsHeading(room: String) = "# $room: outside sessions"
    fun roomQuickNotesHeading(room: String) = "# $room: quick notes, all together"

    /** ", note: …" after an entry, or nothing when there is no note. */
    fun noteTail(note: String?): String =
        note?.takeIf { it.isNotBlank() }?.let { NOTE_JOIN + it } ?: ""

    // The first line as an older build writes it → as it is written now.
    private val OLD_HEADINGS = listOf(
        Regex("^# quick notes $DASH all together$") to { _: MatchResult -> QUICK_NOTES_HEADING },
        Regex("^# (.*) $DASH session$") to { m: MatchResult -> sessionHeading(m.groupValues[1]) },
        Regex("^# (.*) $DASH outside sessions$") to { m: MatchResult -> outsideSessionsHeading(m.groupValues[1]) },
        Regex("^# (.*) $DASH quick notes, all together$") to { m: MatchResult -> roomQuickNotesHeading(m.groupValues[1]) },
    )
    private val NEW_HEADINGS = listOf(
        Regex("^# quick notes, all together$"),
        Regex("^# .*: session$"),
        Regex("^# .*: outside sessions$"),
        Regex("^# .*: quick notes, all together$"),
    )

    /** A text metric's log: front matter with a `type:` line, which a note's document never has. */
    private fun isTextLog(lines: List<String>): Boolean {
        if (lines.firstOrNull() != "---") return false
        val end = (1 until lines.size).firstOrNull { lines[it] == "---" } ?: return false
        return (1 until end).any { lines[it].startsWith("type: ") }
    }

    /** True for the files whose words changed, in either form; false for every other file the backup writes. */
    fun isOurs(text: String): Boolean {
        val lines = text.lines()
        val first = lines.firstOrNull() ?: return false
        return OLD_HEADINGS.any { it.first.matches(first) } || NEW_HEADINGS.any { it.matches(first) } || isTextLog(lines)
    }

    /**
     * [text] with every older form put as it is written now. Both forms of
     * one file come out the same; a file already in today's form comes out
     * untouched. Only ever used to compare, never to write: a person's own
     * words holding " \u2014 " are changed on both sides alike.
     */
    fun inTodaysWords(text: String): String {
        if (DASH !in text) return text
        val lines = text.split("\n").toMutableList()
        for ((re, to) in OLD_HEADINGS) {
            val m = re.find(lines[0]) ?: continue
            lines[0] = to(m)
            break
        }
        for (i in 1 until lines.size) {
            if (DASH in lines[i]) lines[i] = lines[i].replace("  $DASH  ", NOTE_JOIN).replace(" $DASH ", NOTE_JOIN)
        }
        return lines.joinToString("\n")
    }

    /**
     * Whether the backup leaves [onDisk] alone although it differs from
     * [rendered], because the one difference is the dash form and this device
     * has [wroteThisBefore] (its list of what it wrote holds exactly
     * [rendered] for this file).
     *
     * That is the case of a device on an older build having put the dash back.
     * Writing today's words again would have the two take turns for ever; so
     * the file waits until what it says changes, and is written whole then.
     * A file this device has not yet written in today's words is not held
     * back: it is rewritten, once.
     */
    fun sameButForDash(onDisk: String, rendered: String, wroteThisBefore: Boolean): Boolean =
        wroteThisBefore && isOurs(rendered) && onDisk != rendered &&
            inTodaysWords(onDisk) == inTodaysWords(rendered)
}
