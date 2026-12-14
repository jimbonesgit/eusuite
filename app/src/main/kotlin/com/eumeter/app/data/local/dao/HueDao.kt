package com.eumeter.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.eumeter.app.data.local.entity.HueEntity
import com.eumeter.app.data.local.entity.SyncHistoryEntity
import com.eumeter.app.data.local.entity.historyRowFor
import com.eumeter.app.data.local.entity.toHistoryJson
import com.eumeter.app.domain.sync.SyncStamp
import kotlinx.coroutines.flow.Flow

@Dao
interface HueDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(hue: HueEntity): Long

    @Update
    suspend fun updateRaw(hue: HueEntity)

    @Insert
    suspend fun recordHistory(row: SyncHistoryEntity)

    /** THE update path — uid carry, stamps, history, no-op skip; see PulseDao.update. */
    @Transaction
    suspend fun update(hue: HueEntity) {
        val old = getById(hue.id) ?: return updateRaw(hue)
        if (old.copy(uid = "", updatedAt = 0L, writerId = "") ==
            hue.copy(uid = "", updatedAt = 0L, writerId = "")
        ) return
        recordHistory(historyRowFor(old.uid, "hues", old.toHistoryJson()))
        updateRaw(hue.copy(uid = old.uid, updatedAt = SyncStamp.now(), writerId = SyncStamp.writerId))
    }

    /** Everything captured in the SAME BREATH as another row — a pulse,
     *  its word, its hue and its audio share one timestamp (see
     *  PulseViewModel's same-timestamp linking), so a re-dating has to
     *  move them together or it splits one moment into unrelated rows. */
    @Query("SELECT * FROM hues WHERE timestamp = :timestamp AND deletedAt IS NULL")
    suspend fun getAtTimestamp(timestamp: Long): List<HueEntity>

    @Query("SELECT * FROM hues WHERE id = :id")
    suspend fun getById(id: Long): HueEntity?

    @Query("SELECT * FROM hues WHERE deletedAt IS NULL ORDER BY timestamp DESC")
    fun observeAll(): Flow<List<HueEntity>>

    /** Includes soft-deleted rows — backup export only. */
    @Query("SELECT * FROM hues ORDER BY timestamp DESC")
    suspend fun getAllForBackup(): List<HueEntity>

    /** Session ids in use — a set of numbers, not the rows. */
    @Query("SELECT DISTINCT sessionId FROM hues WHERE sessionId IS NOT NULL")
    suspend fun linkedSessionIds(): List<Long>

    /** Rows stamped after [stamp] — edits AND tombstones (a delete restamps).
     *  The quick push's query: what changed, never the whole table. */
    @Query("SELECT * FROM hues WHERE updatedAt > :stamp ORDER BY timestamp DESC")
    suspend fun newerThan(stamp: Long): List<HueEntity>

    @Query("UPDATE hues SET deletedAt = :now, updatedAt = :stamp, writerId = :writer WHERE id = :id")
    suspend fun deleteByIdRaw(id: Long, now: Long, stamp: Long, writer: String)

    suspend fun deleteById(id: Long, now: Long) =
        deleteByIdRaw(id, now, SyncStamp.now(), SyncStamp.writerId)

    /** BLACK-HOLE rescue: a room-only capture whose room has NO ROW AT ALL
     *  (or was never recorded) can be displayed NOWHERE — releasing it to
     *  the general streams is the only non-destructive resolution. Keeps
     *  roomId as provenance. A DELETED room's captures are not orphans:
     *  they stay the room's (RepairOrphanRoomCapturesUseCase). Returns rows
     *  released. */
    @Query(
        "UPDATE hues SET inRoomOnly = 0, updatedAt = :stamp, writerId = :writer WHERE inRoomOnly = 1 AND " +
            com.eumeter.app.domain.usecase.RepairOrphanRoomCapturesUseCase.ORPHAN_WHERE
    )
    suspend fun releaseOrphanRoomCapturesRaw(stamp: Long, writer: String): Int

    suspend fun releaseOrphanRoomCaptures(): Int =
        releaseOrphanRoomCapturesRaw(SyncStamp.now(), SyncStamp.writerId)
}
