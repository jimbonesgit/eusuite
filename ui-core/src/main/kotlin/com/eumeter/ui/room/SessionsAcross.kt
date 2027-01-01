package com.eumeter.ui.room

/**
 * ONE SESSION, EVERY DEVICE (Jim, 2026-11-20: "a running session on phone
 * should be shown on desktop as running … better awareness that time is
 * going in both sessions"). docs/SESSIONS_ACROSS_DEVICES.md.
 *
 * A session is ONE row in the room's record. Every device that sees the row
 * shows it as running, with its clock from the row's start, and any device
 * may pause, resume or end it (last write wins on the row, and an end is
 * sticky — core-sync SessionEnd). What stays per device is FOLLOWING it:
 * the Home key taking you into its room, and its house rules holding the
 * notifications. A device follows the sessions it started and the ones it
 * was asked to join ("Join on this computer") — a list kept on the device,
 * never in the record, so a pause pressed on the desktop (which restamps
 * the row's writer) never moves the phone's Home.
 *
 * Shared rooms: another PERSON's session shows as theirs and can never be
 * followed — it never drives this device. And it is VIEW ONLY (Jim,
 * 2026-11-20: "other peoples sessions are definitely view only 100%"): no
 * pause, end, discard or survey, and nothing recorded here is stamped into
 * it ([canControl], [mine]). Several people may run their own sessions in
 * the same room at once; none of them ends, blocks or hides another's
 * ([displayOrder]: the person's own first).
 */
object SessionsAcross {

    /** Whose session this is, as this device sees it. */
    enum class Whose {
        /** This device follows it (started here, or joined here). */
        HERE,
        /** The same person's, running on another of their devices. */
        MY_OTHER_DEVICE,
        /** Another person's (a shared room). Never followed. */
        SOMEONE_ELSE,
    }

    /** What the record's writers registry says about a writer id. */
    data class Writer(val deviceName: String? = null, val userUid: String? = null, val userName: String? = null)

    /**
     * [follows]: this device follows the session. [writerId]: the row's
     * writer (the device that last touched it). [roomShared]: the room is
     * shared — an unknown writer there is treated as someone else, while in
     * a personal room (which only this person's devices write) it is one of
     * theirs.
     */
    fun whose(
        follows: Boolean,
        writerId: String,
        myWriterId: String,
        writer: Writer?,
        myUserUid: String?,
        roomShared: Boolean,
    ): Whose {
        if (follows) return Whose.HERE
        val theirUser = writer?.userUid?.takeIf { it.isNotBlank() }
        val mine = myUserUid?.takeIf { it.isNotBlank() }
        return when {
            writerId.isNotBlank() && writerId == myWriterId -> Whose.MY_OTHER_DEVICE
            theirUser != null && mine != null ->
                if (theirUser == mine) Whose.MY_OTHER_DEVICE else Whose.SOMEONE_ELSE
            roomShared -> Whose.SOMEONE_ELSE
            else -> Whose.MY_OTHER_DEVICE
        }
    }

    /** Pause, resume, end, discard, survey, stamping: never another person's session. */
    fun canControl(whose: Whose): Boolean = whose != Whose.SOMEONE_ELSE

    /** The short reason beside a session that cannot be touched. */
    const val VIEW_ONLY = "view only"

    /**
     * Of one room's running sessions, the one THIS device acts on (its
     * controls, the stamp on what is recorded, the session gate): never
     * someone else's. Followed here first, then the person's own on another
     * device; a running one before a paused one; then the newest. Null =
     * the person has none running in the room, whatever others run.
     */
    fun <S> mine(sessions: Collection<S>, whose: (S) -> Whose, paused: (S) -> Boolean, startedAt: (S) -> Long): S? =
        sessions.filter { canControl(whose(it)) }
            .sortedWith(compareBy<S> { whose(it) == Whose.HERE }.thenBy { !paused(it) }.thenBy { startedAt(it) })
            .lastOrNull()

    /** How a room shows several sessions at once: the person's own first (here, then elsewhere), then other people's by start. */
    fun <S> displayOrder(sessions: Collection<S>, whose: (S) -> Whose, startedAt: (S) -> Long): List<S> =
        sessions.sortedWith(compareBy<S> { whose(it).ordinal }.thenBy { startedAt(it) })

    /** "Anna’s session · 0:12:03 · view only" — another person's session, as a quiet line under the person's own. */
    fun othersLine(paused: Boolean, clock: String?, where: String?): String =
        "${where ?: "someone else’s"} session${if (paused) " (paused)" else ""}${if (clock == null) "" else " · $clock"} · $VIEW_ONLY"

    /** How long a session has run, the one way both write it: "12:03", "1:12:03". */
    fun clock(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%02d:%02d".format(s / 60, s % 60)
    }

    /** The switch's words, in the banner's ⋮ and in the room's settings. */
    const val TIME_SWITCH = "Show session time"

    /**
     * The door's session line, several sessions at once, the person's own
     * first: "session active" · "session active · +1 other" · "2 others’
     * sessions" — null when nothing runs.
     */
    fun doorLine(mine: Boolean, minePaused: Boolean, others: Int): String? {
        val own = if (mine) (if (minePaused) "session paused" else "session active") else null
        val rest = when {
            others <= 0 -> null
            own != null -> "+$others other${if (others == 1) "" else "s"}"
            others == 1 -> "1 other’s session"
            else -> "$others others’ sessions"
        }
        return listOfNotNull(own, rest).joinToString(" · ").ifEmpty { null }
    }

    /** Only the person's own sessions elsewhere can be joined. */
    fun canJoin(whose: Whose): Boolean = whose == Whose.MY_OTHER_DEVICE

    /**
     * The quiet words after the clock: "on Desktop" / "on another device" /
     * "Anna's" — null for a session this device follows (nothing to say).
     * The device named is the one that last touched the row; when that is
     * this device (it paused a session it does not follow) the honest
     * answer is "another device".
     */
    fun where(whose: Whose, writerId: String, myWriterId: String, writer: Writer?): String? = when (whose) {
        Whose.HERE -> null
        Whose.MY_OTHER_DEVICE -> writer?.deviceName?.takeIf { it.isNotBlank() && writerId != myWriterId }
            ?.let { "on $it" } ?: "on another device"
        Whose.SOMEONE_ELSE -> writer?.userName?.takeIf { it.isNotBlank() }?.let { "$it’s" } ?: "someone else’s"
    }

    /**
     * The banner's second line: "session active · 0:12:03 · on Desktop".
     * [clock] null = the person hid how long it has been running (Jim,
     * 2026-12-20: "a hide/show switch for the time current session has been
     * running"): the session still says that it runs. Hiding is this
     * device's, per room, never the room's: in a shared room one person's
     * wish must not hide the others' clocks.
     */
    fun headline(paused: Boolean, clock: String?, where: String?): String {
        val base = (if (paused) "session paused" else "session active") + (if (clock == null) "" else " · $clock")
        return if (where == null) base else "$base · $where"
    }

    /** Does this device follow [sessionUid]? */
    fun follows(sessionUid: String, followed: Set<String>): Boolean =
        sessionUid.isNotBlank() && sessionUid in followed

    /**
     * The first time a device runs with following (no list kept yet): the
     * running sessions it wrote last are taken to be its own — that was
     * the old rule, so nothing changes for a session already running.
     * Null [followed] = never seeded.
     */
    fun seed(followed: Set<String>?, running: List<Pair<String, String>>, myWriterId: String): Set<String> =
        followed ?: running.filter { (uid, writer) -> uid.isNotBlank() && writer == myWriterId }
            .map { it.first }.toSet()

    /** The list without sessions that are no longer running anywhere. */
    fun prune(followed: Set<String>, running: Set<String>): Set<String> = followed.intersect(running)

    // ── How fresh this device's picture is ─────────────────────────────

    /** Past this, a session running elsewhere says when this device last synced. */
    const val SYNC_GAP_MS: Long = 2 * 60_000L

    /**
     * "Last synced 3 min ago" when this device's last sync is older than
     * [SYNC_GAP_MS]; null when fresh — and null when nothing was ever
     * synced ([lastSyncAt] 0): local-only use is first-class and is never
     * nagged about eusync.
     */
    fun syncGap(lastSyncAt: Long, now: Long): String? {
        if (lastSyncAt <= 0L) return null
        val age = now - lastSyncAt
        if (age < SYNC_GAP_MS) return null
        val mins = age / 60_000L
        // the clock hidden (EuClock): under a day, how long ago is the hour
        if (mins < 24 * 60 && com.eumeter.look.EuClock.hidden) return "Last synced a while ago"
        return when {
            mins < 60 -> "Last synced $mins min ago"
            mins < 48 * 60 -> "Last synced ${mins / 60} h ago"
            else -> "Last synced ${mins / (60 * 24)} days ago"
        }
    }
}
