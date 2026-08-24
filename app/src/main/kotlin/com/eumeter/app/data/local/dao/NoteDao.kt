package com.eumeter.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.eumeter.app.data.local.entity.NoteEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface NoteDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(note: NoteEntity): Long

    @Update
    suspend fun update(note: NoteEntity)

    @Query("SELECT * FROM notes WHERE id = :id")
    suspend fun getById(id: Long): NoteEntity?

    @Query("SELECT * FROM notes WHERE deletedAt IS NULL ORDER BY timestamp DESC")
    fun observeAll(): Flow<List<NoteEntity>>

    /** Includes soft-deleted rows — backup export only. */
    @Query("SELECT * FROM notes ORDER BY timestamp DESC")
    suspend fun getAllForBackup(): List<NoteEntity>

    @Query("UPDATE notes SET deletedAt = :now WHERE id = :id")
    suspend fun deleteById(id: Long, now: Long)

    // Deliberately counts tombstoned rows too: this is a "was it ever
    // generated?" provenance check (period-report dedup) — a user-deleted
    // report must stay deleted, not be regenerated.
    @Query("SELECT COUNT(*) FROM notes WHERE type = :type AND timestamp = :timestamp")
    suspend fun countByTypeAndTimestamp(type: String, timestamp: Long): Int

    /** BLACK-HOLE rescue: a room-only capture whose room is gone (or was
     *  never recorded) can be displayed NOWHERE — releasing it to the
     *  general streams is the only non-destructive resolution. Keeps roomId
     *  as provenance. Returns rows released. */
    @Query(
        "UPDATE notes SET inRoomOnly = 0 WHERE inRoomOnly = 1 AND " +
            "(roomId IS NULL OR roomId NOT IN (SELECT id FROM rooms WHERE deletedAt IS NULL))"
    )
    suspend fun releaseOrphanRoomCaptures(): Int
}
