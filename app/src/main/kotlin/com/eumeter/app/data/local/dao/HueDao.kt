package com.eumeter.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.eumeter.app.data.local.entity.HueEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface HueDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(hue: HueEntity): Long

    @Update
    suspend fun update(hue: HueEntity)

    @Query("SELECT * FROM hues WHERE id = :id")
    suspend fun getById(id: Long): HueEntity?

    @Query("SELECT * FROM hues WHERE deletedAt IS NULL ORDER BY timestamp DESC")
    fun observeAll(): Flow<List<HueEntity>>

    /** Includes soft-deleted rows — backup export only. */
    @Query("SELECT * FROM hues ORDER BY timestamp DESC")
    suspend fun getAllForBackup(): List<HueEntity>

    @Query("UPDATE hues SET deletedAt = :now WHERE id = :id")
    suspend fun deleteById(id: Long, now: Long)
}
