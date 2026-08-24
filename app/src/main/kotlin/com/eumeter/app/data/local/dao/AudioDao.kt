package com.eumeter.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.eumeter.app.data.local.entity.AudioEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AudioDao {
    @Insert
    suspend fun insert(entity: AudioEntity): Long

    @Update
    suspend fun update(entity: AudioEntity)

    /** Backup migration: repoints playback after a byte-verified move of the
     *  media into its room's folder. Touches nothing else on the row. */
    @Query("UPDATE audio_recordings SET filePath = :path WHERE id = :id")
    suspend fun updateFilePath(id: Long, path: String)

    @Query("SELECT * FROM audio_recordings WHERE deletedAt IS NULL ORDER BY timestamp DESC")
    fun observeAll(): Flow<List<AudioEntity>>

    /** Includes soft-deleted rows — backup export only. */
    @Query("SELECT * FROM audio_recordings ORDER BY timestamp DESC")
    suspend fun getAllForBackup(): List<AudioEntity>

    @Query("SELECT * FROM audio_recordings WHERE id = :id")
    suspend fun getById(id: Long): AudioEntity?

    @Query("UPDATE audio_recordings SET deletedAt = :now WHERE id = :id")
    suspend fun deleteById(id: Long, now: Long)

    /** BLACK-HOLE rescue: a room-only capture whose room is gone (or was
     *  never recorded) can be displayed NOWHERE — releasing it to the
     *  general streams is the only non-destructive resolution. Keeps roomId
     *  as provenance. Returns rows released. */
    @Query(
        "UPDATE audio_recordings SET inRoomOnly = 0 WHERE inRoomOnly = 1 AND " +
            "(roomId IS NULL OR roomId NOT IN (SELECT id FROM rooms WHERE deletedAt IS NULL))"
    )
    suspend fun releaseOrphanRoomCaptures(): Int
}
