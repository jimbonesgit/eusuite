package com.eumeter.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.eumeter.app.data.local.entity.RoomEntity
import com.eumeter.app.data.local.entity.RoomSessionEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface RoomDao {

    // ── Rooms ───────────────────────────────────────────────────────────────

    @Insert
    suspend fun insertRoom(room: RoomEntity): Long

    @Update
    suspend fun updateRoom(room: RoomEntity)

    @Query("SELECT * FROM rooms WHERE id = :id")
    suspend fun getRoomById(id: Long): RoomEntity?

    @Query("SELECT * FROM rooms WHERE deletedAt IS NULL ORDER BY name ASC")
    fun observeRooms(): Flow<List<RoomEntity>>

    /** Includes soft-deleted rows — backup export only. */
    @Query("SELECT * FROM rooms ORDER BY name ASC")
    suspend fun getAllRoomsForBackup(): List<RoomEntity>

    @Query("UPDATE rooms SET deletedAt = :now WHERE id = :id")
    suspend fun softDeleteRoom(id: Long, now: Long)

    // ── Sessions ────────────────────────────────────────────────────────────

    @Insert
    suspend fun insertSession(session: RoomSessionEntity): Long

    @Update
    suspend fun updateSession(session: RoomSessionEntity)

    @Query("SELECT * FROM room_sessions WHERE roomId = :roomId AND endedAt IS NULL AND deletedAt IS NULL LIMIT 1")
    suspend fun getActiveSession(roomId: Long): RoomSessionEntity?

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
