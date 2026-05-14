package com.eumeter.app.data.local.dao

import androidx.room.Dao
import androidx.room.Delete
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

    @Delete
    suspend fun delete(pulse: PulseEntity)

    @Query("SELECT * FROM pulses ORDER BY timestamp DESC")
    fun observeAll(): Flow<List<PulseEntity>>

    @Query("SELECT * FROM pulses WHERE id = :id")
    suspend fun getById(id: Long): PulseEntity?

    @Query("SELECT * FROM pulses WHERE timestamp >= :fromEpochMillis ORDER BY timestamp DESC")
    fun observeSince(fromEpochMillis: Long): Flow<List<PulseEntity>>

    @Query("UPDATE pulses SET editLockedAt = :lockedAt WHERE id IN (:ids)")
    suspend fun lockEntries(ids: List<Long>, lockedAt: Long)

    @Query(
        """
        SELECT * FROM pulses
        WHERE editLockedAt IS NULL
          AND timestamp < :graceCutoff
        """
    )
    suspend fun getUnlockedBefore(graceCutoff: Long): List<PulseEntity>
}
