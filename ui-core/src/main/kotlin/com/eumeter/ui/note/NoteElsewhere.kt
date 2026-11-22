package com.eumeter.ui.note

/**
 * OPENING A NOTE WHILE ANOTHER DEVICE IS IN A SESSION (Jim, 2026-11-20:
 * "entering a note … in the new device it asks like do you want to wait
 * for a sync, edit from here and merge later, or start new page that you
 * can merge later"). docs/SESSIONS_ACROSS_DEVICES.md §3.
 *
 * The question is asked ONCE per note per session, quietly (a strip above
 * the page, never a dialog — the editor is usable underneath), and only
 * when it is worth asking: a session of this person's is running on
 * another device and that device has written this note since the session
 * started. Every other note just opens.
 *
 * What we can know is only what has arrived: a write on the other device
 * after the last sync is invisible until the next one. So the test is
 * "the other device is WORKING on this note in its session" — the best
 * evidence there is that more words may be on their way.
 */
object NoteElsewhere {

    /** One version (or the note's own row) of the note: who wrote it, when. */
    data class Touch(val writerId: String, val at: Long)

    /** A session running on another of this person's devices. */
    data class OtherSession(val sessionUid: String, val startedAt: Long)

    sealed interface Decision {
        data object JustOpen : Decision
        /** Ask. [writerId] wrote the newest version from elsewhere, at [at]. */
        data class Ask(val sessionUid: String, val writerId: String, val at: Long) : Decision
    }

    /**
     * [touches]: the note's versions in its current period (plus the note's
     * creation, when that came from elsewhere). [others]: sessions of this
     * person running on OTHER devices — never another person's.
     * [foreignWriters]: writers known to be other people (a shared room);
     * their edits are ordinary co-editing, not this question.
     * [answered]: (note uid, session uid) pairs already asked on this device.
     */
    fun decide(
        noteUid: String,
        touches: List<Touch>,
        others: List<OtherSession>,
        myWriterId: String,
        foreignWriters: Set<String> = emptySet(),
        answered: Set<Pair<String, String>> = emptySet(),
    ): Decision {
        if (others.isEmpty()) return Decision.JustOpen
        val elsewhere = touches.filter {
            it.writerId.isNotBlank() && it.writerId != myWriterId && it.writerId !in foreignWriters
        }
        val newest = elsewhere.maxByOrNull { it.at } ?: return Decision.JustOpen
        // The session the other device is in when it wrote: the earliest
        // still running that had started by then.
        val session = others.filter { it.startedAt <= newest.at }.minByOrNull { it.startedAt }
            ?: return Decision.JustOpen
        if ((noteUid to session.sessionUid) in answered) return Decision.JustOpen
        return Decision.Ask(session.sessionUid, newest.writerId, newest.at)
    }

    /** The strip's sentence. [who] names the device ("Desktop"). */
    fun sentence(who: String?, at: Long, now: Long, lastSynced: String?): String {
        val mins = ((now - at) / 60_000L).coerceAtLeast(0)
        val ago = when {
            mins < 1 -> "just now"
            mins < 60 -> "$mins min ago"
            else -> "${mins / 60} h ago"
        }
        val device = who?.takeIf { it.isNotBlank() } ?: "another device"
        val tail = lastSynced?.let { " · ${it.replaceFirstChar { c -> c.lowercase() }}" } ?: ""
        // the clock hidden (EuClock): how long ago it was written is the hour, with any clock seen later
        return "Also open in a session on $device" + com.eumeter.look.EuClock.ago(" (written $ago)") + "$tail"
    }

    // ── Asked once (per note per session), on this device, this run ─────
    private val asked = java.util.Collections.synchronizedSet(HashSet<Pair<String, String>>())

    fun answeredSet(): Set<Pair<String, String>> = synchronized(asked) { asked.toSet() }

    fun markAnswered(noteUid: String, sessionUid: String) { asked += noteUid to sessionUid }
}
