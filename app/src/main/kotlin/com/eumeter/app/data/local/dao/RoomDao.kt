package com.eumeter.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.eumeter.app.data.local.entity.RoomEntity
import com.eumeter.app.data.local.entity.RoomSessionEntity
import com.eumeter.app.data.local.entity.SyncHistoryEntity
import com.eumeter.app.data.local.entity.historyRowFor
import com.eumeter.app.data.local.entity.toHistoryJson
import com.eumeter.app.domain.sync.SyncStamp
import kotlinx.coroutines.flow.Flow

@Dao
interface RoomDao {

    @Insert
    suspend fun recordHistory(row: SyncHistoryEntity)

    // ── Rooms ───────────────────────────────────────────────────────────────

    @Insert
    suspend fun insertRoom(room: RoomEntity): Long

    @Update
    suspend fun updateRoomRaw(room: RoomEntity)

    /** THE room update path — uid carry, stamps, history, no-op skip; see PulseDao.update. */
    @Transaction
    suspend fun updateRoom(room: RoomEntity) {
        val old = getRoomById(room.id) ?: return updateRoomRaw(room)
        if (old.copy(uid = "", updatedAt = 0L, writerId = "") ==
            room.copy(uid = "", updatedAt = 0L, writerId = "")
        ) return
        recordHistory(historyRowFor(old.uid, "rooms", old.toHistoryJson()))
        updateRoomRaw(room.copy(uid = old.uid, updatedAt = SyncStamp.now(), writerId = SyncStamp.writerId))
    }

    @Query("SELECT * FROM rooms WHERE id = :id")
    suspend fun getRoomById(id: Long): RoomEntity?

    @Query("SELECT * FROM rooms WHERE deletedAt IS NULL ORDER BY name ASC")
    fun observeRooms(): Flow<List<RoomEntity>>

    /** Includes soft-deleted rows — backup export only. */
    @Query("SELECT * FROM rooms ORDER BY name ASC")
    suspend fun getAllRoomsForBackup(): List<RoomEntity>

    /**
     * Every room that has a row, deleted ones included: what decides whose
     * content is whose (RoomSyncSupport.scopeRooms). A deleted room still
     * owns its content; only [observeRooms] says what can be entered.
     */
    @Query("SELECT * FROM rooms ORDER BY name ASC")
    fun observeAllRooms(): Flow<List<RoomEntity>>

    // Only LeaveRoomUseCase deletes a room: the one path, so the others cannot drift from it.
    @Query("UPDATE rooms SET deletedAt = :now, config = :config, updatedAt = :stamp, writerId = :writer WHERE id = :id")
    suspend fun softDeleteRoomWithConfigRaw(id: Long, now: Long, config: String, stamp: Long, writer: String)

    /** The delete, with what the room was at that moment written into its config (LeaveRoomUseCase). */
    suspend fun softDeleteRoom(id: Long, now: Long, config: String) =
        softDeleteRoomWithConfigRaw(id, now, config, SyncStamp.now(), SyncStamp.writerId)

    @Query("UPDATE rooms SET deletedAt = NULL, config = :config, updatedAt = :stamp, writerId = :writer WHERE id = :id")
    suspend fun restoreRoomRaw(id: Long, config: String, stamp: Long, writer: String)

    /** The tombstone lifted, under a newer stamp: it wins the merge on the person's other devices. */
    suspend fun restoreRoom(id: Long, config: String) =
        restoreRoomRaw(id, config, SyncStamp.now(), SyncStamp.writerId)

    // ── Sessions ────────────────────────────────────────────────────────────

    @Insert
    suspend fun insertSession(session: RoomSessionEntity): Long

    @Update
    suspend fun updateSessionRaw(session: RoomSessionEntity)

    @Query("SELECT * FROM room_sessions WHERE id = :id")
    suspend fun getSessionById(id: Long): RoomSessionEntity?

    /** Session update path — uid carry + stamps. NO history rows: session
     *  updates are timing bookkeeping (pause/resume/end), not content edits;
     *  discard-tombstones keep the row itself as the trace. */
    @Transaction
    suspend fun updateSession(session: RoomSessionEntity) {
        val old = getSessionById(session.id) ?: return updateSessionRaw(session)
        if (old.copy(uid = "", updatedAt = 0L, writerId = "") ==
            session.copy(uid = "", updatedAt = 0L, writerId = "")
        ) return
        updateSessionRaw(session.copy(uid = old.uid, updatedAt = SyncStamp.now(), writerId = SyncStamp.writerId))
    }

    /**
     * Every running (or paused) session of a room — a shared room may run
     * several at once, one per person. Never pick one of these to ACT on by
     * hand: MySessions.active returns the person's own (never another
     * person's, which is view only).
     */
    @Query("SELECT * FROM room_sessions WHERE roomId = :roomId AND endedAt IS NULL AND deletedAt IS NULL ORDER BY startedAt ASC")
    suspend fun getActiveSessions(roomId: Long): List<RoomSessionEntity>

    @Query("SELECT * FROM room_sessions WHERE deletedAt IS NULL ORDER BY startedAt DESC")
    fun observeSessions(): Flow<List<RoomSessionEntity>>

    /** All currently-active sessions (any room) — drives the home indicator. */
    @Query("SELECT * FROM room_sessions WHERE endedAt IS NULL AND deletedAt IS NULL")
    fun observeActiveSessions(): Flow<List<RoomSessionEntity>>

    @Query("SELECT * FROM room_sessions WHERE roomId = :roomId AND deletedAt IS NULL ORDER BY startedAt DESC")
    suspend fun getSessionsForRoom(roomId: Long): List<RoomSessionEntity>

    /** Includes soft-deleted rows — backup export only. */
    @Query("SELECT * FROM room_sessions ORDER BY startedAt ASC")
    suspend fun getAllSessionsForBackup(): List<RoomSessionEntity>
}
