package com.eumeter.app.family

import android.content.Context
import com.eumeter.app.data.local.entity.RoomSessionEntity
import com.eumeter.app.domain.sync.SyncStamp

/**
 * WHICH RUNNING SESSION SPEAKS FOR THIS PHONE — one answer for the Home key
 * (HomeViewModel.sessionHomeRoomId) and for the house rules told to the
 * family (FamilyAnnouncer), so the two never point at different rooms.
 *
 * - Only sessions started on this phone. A shared room's session started by
 *   another person, or one left running on another of the person's devices,
 *   arrives here by sync; it must not move this phone's Home or hold its
 *   notifications.
 * - Several at once: a running one beats a paused one, then the most
 *   recently started (Jim, 2026-11-18).
 */
object OwnSessions {
    fun pick(sessions: Collection<RoomSessionEntity>, writer: String = SyncStamp.writerId): RoomSessionEntity? =
        sessions.filter { it.writerId == writer && it.endedAt == null && it.deletedAt == null }
            .sortedWith(compareBy<RoomSessionEntity> { it.pauseStartedAt == null }.thenBy { it.startedAt })
            .lastOrNull()

    /** The Home key's choice: only a RUNNING session takes Home into its room. */
    fun forHome(sessions: Collection<RoomSessionEntity>, writer: String = SyncStamp.writerId): RoomSessionEntity? =
        pick(sessions, writer)?.takeIf { it.pauseStartedAt == null }

    // ── The switch (Settings › Home key goes to a running session's room).
    // Device-local, like every other way this phone's keys behave; on by default.
    private const val PREFS = "rooms-local"
    private const val KEY_HOME = "home-to-session-room"

    fun homeToRoom(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_HOME, true)

    fun setHomeToRoom(context: Context, on: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_HOME, on).apply()
    }
}
