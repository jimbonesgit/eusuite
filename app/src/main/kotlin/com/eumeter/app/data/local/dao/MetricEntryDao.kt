package com.eumeter.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.eumeter.app.data.local.entity.MetricEntryEntity
import com.eumeter.app.data.local.entity.SyncHistoryEntity
import com.eumeter.app.data.local.entity.historyRowFor
import com.eumeter.app.data.local.entity.toHistoryJson
import com.eumeter.app.domain.sync.SyncStamp
import kotlinx.coroutines.flow.Flow

@Dao
interface MetricEntryDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entry: MetricEntryEntity): Long

    /** Single-transaction batch — one Flow invalidation for the whole set. */
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(entries: List<MetricEntryEntity>)

    @Update
    suspend fun updateRaw(entry: MetricEntryEntity)

    @Insert
    suspend fun recordHistory(row: SyncHistoryEntity)

    /** THE update path — uid carry, stamps, history, no-op skip; see PulseDao.update. */
    @Transaction
    suspend fun update(entry: MetricEntryEntity) {
        val old = getById(entry.id) ?: return updateRaw(entry)
        if (old.copy(uid = "", updatedAt = 0L, writerId = "") ==
            entry.copy(uid = "", updatedAt = 0L, writerId = "")
        ) return
        recordHistory(historyRowFor(old.uid, "metric_entries", old.toHistoryJson()))
        updateRaw(entry.copy(uid = old.uid, updatedAt = SyncStamp.now(), writerId = SyncStamp.writerId))
    }

    @Query("UPDATE metric_entries SET deletedAt = :now, updatedAt = :stamp, writerId = :writer WHERE id = :id")
    suspend fun softDeleteRaw(id: Long, now: Long, stamp: Long, writer: String)

    suspend fun softDelete(id: Long, now: Long) =
        softDeleteRaw(id, now, SyncStamp.now(), SyncStamp.writerId)

    /** Clears a tombstone — the redo path of undo/delete. A stamped edit:
     *  an un-delete must be able to beat the tombstone in LWW. */
    @Query("UPDATE metric_entries SET deletedAt = NULL, updatedAt = :stamp, writerId = :writer WHERE id = :id")
    suspend fun restoreRaw(id: Long, stamp: Long, writer: String)

    suspend fun restore(id: Long) = restoreRaw(id, SyncStamp.now(), SyncStamp.writerId)

    @Query("UPDATE metric_entries SET deletedAt = :now, updatedAt = :stamp, writerId = :writer WHERE metricId = :metricId AND deletedAt IS NULL")
    suspend fun deleteAllForMetricRaw(metricId: Long, now: Long, stamp: Long, writer: String)

    suspend fun deleteAllForMetric(metricId: Long, now: Long) =
        deleteAllForMetricRaw(metricId, now, SyncStamp.now(), SyncStamp.writerId)

    @Query("SELECT * FROM metric_entries WHERE deletedAt IS NULL ORDER BY timestamp DESC")
    fun observeAll(): Flow<List<MetricEntryEntity>>

    /** Includes soft-deleted rows — backup export only. */
    @Query("SELECT * FROM metric_entries ORDER BY timestamp DESC")
    suspend fun getAllForBackup(): List<MetricEntryEntity>

    @Query("SELECT * FROM metric_entries WHERE id = :id")
    suspend fun getById(id: Long): MetricEntryEntity?

    /** By sync identity — the reminder engine finds a firing's row this way
     *  (fire uids are derived, so both devices name the same row). */
    @Query("SELECT * FROM metric_entries WHERE uid = :uid AND deletedAt IS NULL LIMIT 1")
    suspend fun getByUid(uid: String): MetricEntryEntity?

    /** Tombstones included — for DERIVED uids (resets, reminder firings),
     *  which must never be minted a second time under a uid that already
     *  exists as a deleted row. */
    @Query("SELECT * FROM metric_entries WHERE uid = :uid LIMIT 1")
    suspend fun getByUidAny(uid: String): MetricEntryEntity?

    @Query(
        """
        SELECT * FROM metric_entries
        WHERE metricId = :metricId
          AND deletedAt IS NULL
        ORDER BY timestamp DESC, id DESC
        LIMIT 1
        """
    )
    // `, id DESC`: two rows written in the same millisecond (a note save
    // racing session-end's clean-slate reset) returned in scan order —
    // "latest" was a coin flip, and a reopened note showed text or blank
    // nondeterministically. Same-timestamp ties now break toward the row
    // written later.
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

    @Query("UPDATE metric_entries SET editLockedAt = :lockedAt, updatedAt = :stamp, writerId = :writer WHERE id IN (:ids)")
    suspend fun lockEntriesRaw(ids: List<Long>, lockedAt: Long, stamp: Long, writer: String)

    suspend fun lockEntries(ids: List<Long>, lockedAt: Long) =
        lockEntriesRaw(ids, lockedAt, SyncStamp.now(), SyncStamp.writerId)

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
