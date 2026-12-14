package com.eumeter.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.eumeter.app.data.local.entity.PulseEntity
import com.eumeter.app.data.local.entity.SyncHistoryEntity
import com.eumeter.app.data.local.entity.historyRowFor
import com.eumeter.app.data.local.entity.toHistoryJson
import com.eumeter.app.domain.sync.SyncStamp
import kotlinx.coroutines.flow.Flow

@Dao
interface PulseDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(pulse: PulseEntity): Long

    @Update
    suspend fun updateRaw(pulse: PulseEntity)

    @Insert
    suspend fun recordHistory(row: SyncHistoryEntity)

    /**
     * THE update path (sync stage 1, SYNC_ENGINE_SPEC.md §3–4a): carries the
     * stored row's uid so a fresh-constructed entity can never re-mint an
     * existing row's identity, stamps updatedAt/writerId, records the
     * superseded version into sync_history — and skips entirely when nothing
     * changed, so no-op saves cause no stamp churn in the backup.
     */
    @Transaction
    suspend fun update(pulse: PulseEntity) {
        val old = getById(pulse.id) ?: return updateRaw(pulse)
        if (old.copy(uid = "", updatedAt = 0L, writerId = "") ==
            pulse.copy(uid = "", updatedAt = 0L, writerId = "")
        ) return
        recordHistory(historyRowFor(old.uid, "pulses", old.toHistoryJson()))
        updateRaw(pulse.copy(uid = old.uid, updatedAt = SyncStamp.now(), writerId = SyncStamp.writerId))
    }

    @Query("UPDATE pulses SET deletedAt = :now, updatedAt = :stamp, writerId = :writer WHERE id = :id")
    suspend fun softDeleteRaw(id: Long, now: Long, stamp: Long, writer: String)

    suspend fun softDelete(id: Long, now: Long) =
        softDeleteRaw(id, now, SyncStamp.now(), SyncStamp.writerId)

    @Query("SELECT * FROM pulses WHERE deletedAt IS NULL ORDER BY timestamp DESC")
    fun observeAll(): Flow<List<PulseEntity>>

    /** Includes soft-deleted rows — backup export only. */
    @Query("SELECT * FROM pulses ORDER BY timestamp DESC")
    suspend fun getAllForBackup(): List<PulseEntity>

    /** Session ids in use — a set of numbers, not the rows. */
    @Query("SELECT DISTINCT sessionId FROM pulses WHERE sessionId IS NOT NULL")
    suspend fun linkedSessionIds(): List<Long>

    /** Rows stamped after [stamp] — edits AND tombstones (a delete restamps).
     *  The quick push's query: what changed, never the whole table. */
    @Query("SELECT * FROM pulses WHERE updatedAt > :stamp ORDER BY timestamp DESC")
    suspend fun newerThan(stamp: Long): List<PulseEntity>

    @Query("SELECT * FROM pulses WHERE id = :id")
    suspend fun getById(id: Long): PulseEntity?

    // A LOCK IS NOT AN EDIT — see MetricEntryDao.lockEntries: it never
    // restamps the row's writer or sync stamp.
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

    /** BLACK-HOLE rescue: a room-only capture whose room has NO ROW AT ALL
     *  (or was never recorded) can be displayed NOWHERE — releasing it to
     *  the general streams is the only non-destructive resolution. Keeps
     *  roomId as provenance. A DELETED room's captures are not orphans:
     *  they stay the room's (RepairOrphanRoomCapturesUseCase). Returns rows
     *  released. */
    @Query(
        "UPDATE pulses SET inRoomOnly = 0, updatedAt = :stamp, writerId = :writer WHERE inRoomOnly = 1 AND " +
            com.eumeter.app.domain.usecase.RepairOrphanRoomCapturesUseCase.ORPHAN_WHERE
    )
    suspend fun releaseOrphanRoomCapturesRaw(stamp: Long, writer: String): Int

    suspend fun releaseOrphanRoomCaptures(): Int =
        releaseOrphanRoomCapturesRaw(SyncStamp.now(), SyncStamp.writerId)
}
