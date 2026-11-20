package com.eumeter.app.family

import android.content.Context
import com.eumeter.app.data.local.entity.RoomSessionEntity
import com.eumeter.app.domain.sync.SyncStamp
import com.eumeter.ui.room.SessionsAcross
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * WHICH RUNNING SESSION SPEAKS FOR THIS PHONE — one answer for the Home key
 * (HomeViewModel.sessionHomeRoomId) and for the house rules told to the
 * family (FamilyAnnouncer), so the two never point at different rooms.
 *
 * - Only sessions this phone FOLLOWS (docs/SESSIONS_ACROSS_DEVICES.md): the
 *   ones started here, and the ones joined here from another of the
 *   person's devices ("Join on this phone"). The list lives on the phone,
 *   never in the record — a row's writerId is the device that touched it
 *   LAST, so a pause pressed on the desktop must not move this phone's Home.
 *   A shared room's session started by another person arrives by sync and
 *   can never be followed.
 * - Several at once: a running one beats a paused one, then the most
 *   recently started (Jim, 2026-11-18).
 */
object OwnSessions {
    /**
     * [followed] null = this phone has never kept a list (the build before
     * following existed): the old rule, the row's writer, stands in.
     */
    fun pick(
        sessions: Collection<RoomSessionEntity>,
        writer: String = SyncStamp.writerId,
        followed: Set<String>? = _followed.value,
    ): RoomSessionEntity? =
        sessions.filter { it.endedAt == null && it.deletedAt == null && follows(it, writer, followed) }
            .sortedWith(compareBy<RoomSessionEntity> { it.pauseStartedAt == null }.thenBy { it.startedAt })
            .lastOrNull()

    /** The Home key's choice: only a RUNNING session takes Home into its room. */
    fun forHome(
        sessions: Collection<RoomSessionEntity>,
        writer: String = SyncStamp.writerId,
        followed: Set<String>? = _followed.value,
    ): RoomSessionEntity? =
        pick(sessions, writer, followed)?.takeIf { it.pauseStartedAt == null }

    fun follows(
        s: RoomSessionEntity,
        writer: String = SyncStamp.writerId,
        followed: Set<String>? = _followed.value,
    ): Boolean = if (followed == null) s.writerId == writer else SessionsAcross.follows(s.uid, followed)

    // ── Whose each session is, as this phone sees it ────────────────────
    /** [where] null = followed here; else "on Desktop" / "Anna's". */
    data class SessionWhere(val whose: SessionsAcross.Whose, val where: String?, val writerName: String?)

    /** The writers registry (SettingsDataStore.knownWriters) entry for [writerId]. */
    fun writerOf(known: org.json.JSONObject, writerId: String): SessionsAcross.Writer? =
        known.optJSONObject(writerId)?.let {
            SessionsAcross.Writer(
                deviceName = it.optString("name").ifBlank { null },
                userUid = it.optString("userUid").ifBlank { null },
                userName = it.optString("userName").ifBlank { null },
            )
        } ?: (known.opt(writerId) as? String)?.let { SessionsAcross.Writer(deviceName = it) }

    /** Writers the registry names as OTHER people. */
    fun foreignWriters(known: org.json.JSONObject, myUserUid: String?): Set<String> {
        if (myUserUid.isNullOrBlank()) return emptySet()
        return known.keys().asSequence().filter { k ->
            val u = known.optJSONObject(k)?.optString("userUid").orEmpty()
            u.isNotBlank() && u != myUserUid
        }.toSet()
    }

    /** Whose [s] is, as this phone sees it ([known] = the writers registry). */
    fun whoseOf(
        s: RoomSessionEntity,
        me: String,
        followed: Set<String>?,
        known: org.json.JSONObject,
        myUserUid: String?,
        shared: Boolean,
    ): SessionsAcross.Whose =
        SessionsAcross.whose(follows(s, me, followed), s.writerId, me, writerOf(known, s.writerId), myUserUid, shared)

    /** A room other people may write in: shared live, or carried by eusync. */
    fun roomShared(context: Context, room: com.eumeter.app.data.local.entity.RoomEntity): Boolean =
        runCatching { org.json.JSONObject(room.config).optBoolean("sharedLive") }.getOrDefault(false) ||
            runCatching { com.eumeter.app.ui.EusyncRooms.carryOf(context, room.name) != null }.getOrDefault(false)

    /** Every running session, split per room into the person's own pick and other people's (view only, in display order). */
    data class RoomSessions(
        /** roomId → the session this phone acts on (never someone else's). */
        val mine: Map<Long, RoomSessionEntity>,
        /** roomId → other people's running sessions, oldest first. */
        val others: Map<Long, List<RoomSessionEntity>>,
        /** session uid → whose. */
        val whose: Map<String, SessionsAcross.Whose>,
        /** session uid → the quiet words ("on Desktop", "Anna’s"); null = followed here. */
        val words: Map<String, String?>,
    )

    fun split(
        context: Context,
        active: Collection<RoomSessionEntity>,
        rooms: Map<Long, com.eumeter.app.data.local.entity.RoomEntity>,
        followed: Set<String>?,
        writersJson: String,
        myUserUid: String?,
    ): RoomSessions {
        val known = runCatching { org.json.JSONObject(writersJson) }.getOrDefault(org.json.JSONObject())
        val me = SyncStamp.writerId
        val live = active.filter { it.endedAt == null && it.deletedAt == null }
        val sharedByRoom = HashMap<Long, Boolean>()
        val whose = live.associate { s ->
            val shared = sharedByRoom.getOrPut(s.roomId) { rooms[s.roomId]?.let { roomShared(context, it) } ?: false }
            s.uid to whoseOf(s, me, followed, known, myUserUid, shared)
        }
        val byRoom = live.groupBy { it.roomId }
        val mine = byRoom.mapNotNull { (roomId, list) ->
            SessionsAcross.mine(list, { whose.getValue(it.uid) }, { it.pauseStartedAt != null }, { it.startedAt })?.let { roomId to it }
        }.toMap()
        val others = byRoom.mapValues { (_, list) ->
            SessionsAcross.displayOrder(list.filter { !SessionsAcross.canControl(whose.getValue(it.uid)) }, { whose.getValue(it.uid) }, { it.startedAt })
        }.filterValues { it.isNotEmpty() }
        val words = live.associate { s -> s.uid to SessionsAcross.where(whose.getValue(s.uid), s.writerId, me, writerOf(known, s.writerId)) }
        return RoomSessions(mine, others, whose, words)
    }

    /** roomId → whose its active session is. */
    fun describe(
        context: Context,
        sessions: Map<Long, RoomSessionEntity>,
        rooms: Map<Long, com.eumeter.app.data.local.entity.RoomEntity>,
        followed: Set<String>?,
        writersJson: String,
        myUserUid: String?,
    ): Map<Long, SessionWhere> {
        val known = runCatching { org.json.JSONObject(writersJson) }.getOrDefault(org.json.JSONObject())
        val me = SyncStamp.writerId
        return sessions.mapValues { (roomId, s) ->
            val w = writerOf(known, s.writerId)
            val room = rooms[roomId]
            val shared = room != null && (
                runCatching { org.json.JSONObject(room.config).optBoolean("sharedLive") }.getOrDefault(false) ||
                    com.eumeter.app.ui.EusyncRooms.carryOf(context, room.name) != null)
            val whose = SessionsAcross.whose(follows(s, me, followed), s.writerId, me, w, myUserUid, shared)
            SessionWhere(whose, SessionsAcross.where(whose, s.writerId, me, w), w?.deviceName)
        }
    }

    // ── The followed list, device-local ─────────────────────────────────
    private const val PREFS = "rooms-local"
    private const val KEY_HOME = "home-to-session-room"
    private const val KEY_FOLLOWED = "followed-sessions"

    private val _followed = MutableStateFlow<Set<String>?>(null)
    /** Null until loaded/seeded; FamilyAnnouncer re-tells the family when it moves. */
    val followed: StateFlow<Set<String>?> = _followed.asStateFlow()

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * Read the list, seeding it the first time from the old rule (running
     * sessions this phone wrote last), and drop sessions no longer running.
     * Called with the live active sessions whenever they change.
     */
    fun settle(context: Context, active: Collection<RoomSessionEntity>) {
        val p = prefs(context)
        val stored = if (p.contains(KEY_FOLLOWED)) p.getStringSet(KEY_FOLLOWED, emptySet()).orEmpty().toSet() else null
        if (stored != null && stored.size <= 64) { _followed.value = stored; return }
        val running = active.filter { it.endedAt == null && it.deletedAt == null }
        val seeded = SessionsAcross.seed(stored, running.map { it.uid to it.writerId }, SyncStamp.writerId)
        // Pruned only once the list grows: a session started a moment ago may
        // not be in this emission yet, and dropping it would let go of it.
        // Ended uids are harmless (pick only looks at running rows).
        val next = if (seeded.size > 64) SessionsAcross.prune(seeded, running.map { it.uid }.toSet()) else seeded
        if (next != stored) p.edit().putStringSet(KEY_FOLLOWED, next).apply()
        _followed.value = next
    }

    /** Start here, or "Join on this phone": this phone follows [uid]. */
    fun follow(context: Context, uid: String) {
        if (uid.isBlank()) return
        val p = prefs(context)
        val cur = p.getStringSet(KEY_FOLLOWED, emptySet()).orEmpty().toSet()
        val next = cur + uid
        p.edit().putStringSet(KEY_FOLLOWED, next).apply()
        _followed.value = next
    }

    /** "Stop following here": the session runs on; this phone lets it go. */
    fun unfollow(context: Context, uid: String) {
        val p = prefs(context)
        val next = p.getStringSet(KEY_FOLLOWED, emptySet()).orEmpty().toSet() - uid
        p.edit().putStringSet(KEY_FOLLOWED, next).apply()
        _followed.value = next
    }

    // ── The switch (Settings › Home key goes to a running session's room).
    // Device-local, like every other way this phone's keys behave; on by default.
    fun homeToRoom(context: Context): Boolean =
        prefs(context).getBoolean(KEY_HOME, true)

    fun setHomeToRoom(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_HOME, on).apply()
    }
}
