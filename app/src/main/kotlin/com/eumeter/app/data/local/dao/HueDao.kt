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

    /** BLACK-HOLE rescue: a room-only capture whose room is gone (or was
     *  never recorded) can be displayed NOWHERE — releasing it to the
     *  general streams is the only non-destructive resolution. Keeps roomId
     *  as provenance. Returns rows released. */
    @Query(
        "UPDATE hues SET inRoomOnly = 0 WHERE inRoomOnly = 1 AND " +
            "(roomId IS NULL OR roomId NOT IN (SELECT id FROM rooms WHERE deletedAt IS NULL))"
    )
    suspend fun releaseOrphanRoomCaptures(): Int
}
