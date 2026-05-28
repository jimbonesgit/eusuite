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

    @Query("DELETE FROM metric_entries WHERE metricId = :metricId")
    suspend fun deleteAllForMetric(metricId: Long)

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
        WHERE editLockedAt IS NULL
          AND timestamp < :graceCutoff
        """
    )
    suspend fun getUnlockedBefore(graceCutoff: Long): List<MetricEntryEntity>

    @Query("UPDATE metric_entries SET editLockedAt = :lockedAt WHERE id IN (:ids)")
    suspend fun lockEntries(ids: List<Long>, lockedAt: Long)

    @Query(
        """
        SELECT * FROM metric_entries
        WHERE metricId = :metricId
          AND isSummary = 0
          AND timestamp >= :startMs
          AND timestamp <= :endMs
        ORDER BY timestamp ASC
        """
    )
    suspend fun getRawEntriesInRange(metricId: Long, startMs: Long, endMs: Long): List<MetricEntryEntity>

    @Query(
        """
        SELECT COUNT(*) FROM metric_entries
        WHERE metricId = :metricId
          AND isSummary = 1
          AND timestamp >= :startMs
          AND timestamp <= :endMs
        """
    )
    suspend fun countSummaryEntriesInRange(metricId: Long, startMs: Long, endMs: Long): Int

    @Query(
        """
        SELECT * FROM metric_entries
        WHERE metricId = :metricId
          AND isSummary = 0
        ORDER BY timestamp ASC
        LIMIT 1
        """
    )
    suspend fun getOldestRawEntry(metricId: Long): MetricEntryEntity?

    @Query("SELECT COUNT(*) FROM metric_entries WHERE metricId = :metricId")
    suspend fun countAllForMetric(metricId: Long): Int
}
