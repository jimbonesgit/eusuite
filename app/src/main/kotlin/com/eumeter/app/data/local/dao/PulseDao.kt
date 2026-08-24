package com.eumeter.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.eumeter.app.data.local.entity.PulseEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PulseDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(pulse: PulseEntity): Long

    @Update
    suspend fun update(pulse: PulseEntity)

    @Query("UPDATE pulses SET deletedAt = :now WHERE id = :id")
    suspend fun softDelete(id: Long, now: Long)

    @Query("SELECT * FROM pulses WHERE deletedAt IS NULL ORDER BY timestamp DESC")
    fun observeAll(): Flow<List<PulseEntity>>

    /** Includes soft-deleted rows — backup export only. */
    @Query("SELECT * FROM pulses ORDER BY timestamp DESC")
    suspend fun getAllForBackup(): List<PulseEntity>

    @Query("SELECT * FROM pulses WHERE id = :id")
    suspend fun getById(id: Long): PulseEntity?

    @Query("UPDATE pulses SET editLockedAt = :lockedAt WHERE id IN (:ids)")
    suspend fun lockEntries(ids: List<Long>, lockedAt: Long)

    @Query(
        """
        SELECT * FROM pulses
        WHERE editLockedAt IS NULL
          AND deletedAt IS NULL
          AND timestamp < :graceCutoff
        """
    )
    suspend fun getUnlockedBefore(graceCutoff: Long): List<PulseEntity>

    /** BLACK-HOLE rescue: a room-only capture whose room is gone (or was
     *  never recorded) can be displayed NOWHERE — releasing it to the
     *  general streams is the only non-destructive resolution. Keeps roomId
     *  as provenance. Returns rows released. */
    @Query(
        "UPDATE pulses SET inRoomOnly = 0 WHERE inRoomOnly = 1 AND " +
            "(roomId IS NULL OR roomId NOT IN (SELECT id FROM rooms WHERE deletedAt IS NULL))"
    )
    suspend fun releaseOrphanRoomCaptures(): Int
}
