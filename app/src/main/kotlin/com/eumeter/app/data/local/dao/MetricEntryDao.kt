package com.eumeter.app.data.local.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.eumeter.app.data.local.entity.MetricEntryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MetricEntryDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entry: MetricEntryEntity): Long

    @Update
    suspend fun update(entry: MetricEntryEntity)

    @Delete
    suspend fun delete(entry: MetricEntryEntity)

    @Query("SELECT * FROM metric_entries WHERE metricId = :metricId ORDER BY timestamp DESC")
    fun observeForMetric(metricId: Long): Flow<List<MetricEntryEntity>>

    @Query("SELECT * FROM metric_entries ORDER BY timestamp DESC")
    fun observeAll(): Flow<List<MetricEntryEntity>>

    @Query("SELECT * FROM metric_entries WHERE id = :id")
    suspend fun getById(id: Long): MetricEntryEntity?

    @Query(
        """
        SELECT * FROM metric_entries
        WHERE metricId = :metricId
        ORDER BY timestamp DESC
        LIMIT 1
        """
    )
    suspend fun getLatestForMetric(metricId: Long): MetricEntryEntity?

    @Query(
        """
        SELECT * FROM metric_entries
        WHERE metricId = :metricId
          AND timestamp >= :fromEpochMillis
        ORDER BY timestamp DESC
        """
    )
    suspend fun getEntriesSince(metricId: Long, fromEpochMillis: Long): List<MetricEntryEntity>

    @Query(
        """
        SELECT * FROM metric_entries
        WHERE editLockedAt IS NULL
          AND timestamp < :graceCutoff
        """
    )
    suspend fun getUnlockedBefore(graceCutoff: Long): List<MetricEntryEntity>

    @Query("UPDATE metric_entries SET editLockedAt = :lockedAt WHERE id IN (:ids)")
    suspend fun lockEntries(ids: List<Long>, lockedAt: Long)
}
