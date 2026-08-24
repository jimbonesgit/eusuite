package com.eumeter.app.data.local.dao

import androidx.room.Dao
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

    /** Single-transaction batch — one Flow invalidation for the whole set. */
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(entries: List<MetricEntryEntity>)

    @Update
    suspend fun update(entry: MetricEntryEntity)

    @Query("UPDATE metric_entries SET deletedAt = :now WHERE id = :id")
    suspend fun softDelete(id: Long, now: Long)

    /** Clears a tombstone — the redo path of undo/delete. */
    @Query("UPDATE metric_entries SET deletedAt = NULL WHERE id = :id")
    suspend fun restore(id: Long)

    @Query("UPDATE metric_entries SET deletedAt = :now WHERE metricId = :metricId AND deletedAt IS NULL")
    suspend fun deleteAllForMetric(metricId: Long, now: Long)

    @Query("SELECT * FROM metric_entries WHERE deletedAt IS NULL ORDER BY timestamp DESC")
    fun observeAll(): Flow<List<MetricEntryEntity>>

    /** Includes soft-deleted rows — backup export only. */
    @Query("SELECT * FROM metric_entries ORDER BY timestamp DESC")
    suspend fun getAllForBackup(): List<MetricEntryEntity>

    @Query("SELECT * FROM metric_entries WHERE id = :id")
    suspend fun getById(id: Long): MetricEntryEntity?

    @Query(
        """
        SELECT * FROM metric_entries
        WHERE metricId = :metricId
          AND deletedAt IS NULL
        ORDER BY timestamp DESC
        LIMIT 1
        """
    )
    suspend fun getLatestForMetric(metricId: Long): MetricEntryEntity?

    @Query(
        """
        SELECT * FROM metric_entries
        WHERE editLockedAt IS NULL
          AND deletedAt IS NULL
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
          AND deletedAt IS NULL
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
          AND deletedAt IS NULL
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
          AND deletedAt IS NULL
          AND isSummary = 0
        ORDER BY timestamp ASC
        LIMIT 1
        """
    )
    suspend fun getOldestRawEntry(metricId: Long): MetricEntryEntity?

    @Query("SELECT COUNT(*) FROM metric_entries WHERE metricId = :metricId AND deletedAt IS NULL")
    suspend fun countAllForMetric(metricId: Long): Int
}
