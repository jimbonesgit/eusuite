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

    @Query("SELECT * FROM audio_recordings WHERE deletedAt IS NULL ORDER BY timestamp DESC")
    fun observeAll(): Flow<List<AudioEntity>>

    /** Includes soft-deleted rows — backup export only. */
    @Query("SELECT * FROM audio_recordings ORDER BY timestamp DESC")
    suspend fun getAllForBackup(): List<AudioEntity>

    @Query("SELECT * FROM audio_recordings WHERE id = :id")
    suspend fun getById(id: Long): AudioEntity?

    @Query("UPDATE audio_recordings SET deletedAt = :now WHERE id = :id")
    suspend fun deleteById(id: Long, now: Long)
}
