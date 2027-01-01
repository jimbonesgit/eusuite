package com.eumeter.app.family

import android.content.Context
import com.eumeter.app.data.local.SettingsDataStore
import com.eumeter.app.data.local.dao.RoomDao
import com.eumeter.app.data.local.entity.RoomSessionEntity
import com.eumeter.app.data.local.entity.pauseClosed
import com.eumeter.app.domain.sync.SyncStamp
import com.eumeter.ui.room.SessionsAcross
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * THE PERSON'S OWN SESSION IN A ROOM — what this phone may act on (Jim,
 * 2026-11-20: "other peoples sessions are definitely view only 100%,
 * multiple people can record a session simultaneously in the same room").
 *
 * A shared room may run several sessions at once, one per person. Every
 * path that ACTS on "the room's session" — start's refusal, pause, resume,
 * end, discard, the session gate, the stamp on what is recorded — asks here
 * instead of the DAO's one-row pick, so it only ever sees the person's own:
 * followed here first, then theirs on another device ([SessionsAcross.mine]).
 * Another person's session is never returned, so it is never written.
 */
@Singleton
class MySessions @Inject constructor(
    @ApplicationContext private val context: Context,
    private val roomDao: RoomDao,
    private val settings: SettingsDataStore,
) {
    /** Whose each running session of [roomId] is. */
    suspend fun classified(roomId: Long): List<Pair<RoomSessionEntity, SessionsAcross.Whose>> = classify(roomId, roomDao.getActiveSessions(roomId))

    private suspend fun classify(roomId: Long, sessions: List<RoomSessionEntity>): List<Pair<RoomSessionEntity, SessionsAcross.Whose>> {
        if (sessions.isEmpty()) return emptyList()
        val known = runCatching { org.json.JSONObject(settings.knownWriters.first()) }.getOrDefault(org.json.JSONObject())
        val me = runCatching { settings.getOrCreateUserUid() }.getOrNull()
        val room = roomDao.getRoomById(roomId)
        val shared = room != null && OwnSessions.roomShared(context, room)
        return sessions.map { it to OwnSessions.whoseOf(it, SyncStamp.writerId, OwnSessions.followed.value, known, me, shared) }
    }

    /** The person's own running (or paused) session in [roomId]; null when they have none, whatever others run. */
    suspend fun active(roomId: Long): RoomSessionEntity? =
        SessionsAcross.mine(classified(roomId), { it.second }, { it.first.pauseStartedAt != null }, { it.first.startedAt })?.first

    /** A session of the person's own runs (or is paused) in a room nobody else is in: another of their devices may be in it too (T87). */
    suspend fun inPersonalRoom(): Boolean =
        roomDao.observeActiveSessions().first().map { it.roomId }.distinct().any { id ->
            val room = roomDao.getRoomById(id)
            room != null && !OwnSessions.roomShared(context, room) && active(id) != null
        }

    /**
     * Something was recorded in session [sessionId] at [at]. A pause in progress ends there (core-sync
     * SessionPauses.endedByRecording): a session worked in again without pressing Resume read as paused to its end.
     */
    suspend fun recorded(sessionId: Long?, at: Long = System.currentTimeMillis()) {
        val s = sessionId?.let { roomDao.getSessionById(it) } ?: return
        val pausedAt = s.pauseStartedAt ?: return
        if (s.endedAt == null && s.deletedAt == null && com.eumeter.app.domain.sync.SessionPauses.endedByRecording(pausedAt, at))
            roomDao.updateSession(s.pauseClosed(at))
    }

    /** The newest ended session of [roomId] that is the person's own. */
    suspend fun lastEnded(roomId: Long): RoomSessionEntity? =
        classify(roomId, roomDao.getSessionsForRoom(roomId).filter { it.endedAt != null }.take(20))
            .firstOrNull { SessionsAcross.canControl(it.second) }?.first

    /** Another person runs a session in [roomId] right now. */
    suspend fun othersRunning(roomId: Long): Boolean =
        classified(roomId).any { !SessionsAcross.canControl(it.second) }
}
