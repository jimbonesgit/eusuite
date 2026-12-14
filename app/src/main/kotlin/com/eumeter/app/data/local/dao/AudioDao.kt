package com.eumeter.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.eumeter.app.data.local.entity.AudioEntity
import com.eumeter.app.data.local.entity.SyncHistoryEntity
import com.eumeter.app.data.local.entity.historyRowFor
import com.eumeter.app.data.local.entity.toHistoryJson
import com.eumeter.app.domain.sync.SyncStamp
import kotlinx.coroutines.flow.Flow

@Dao
interface AudioDao {
    @Insert
    suspend fun insert(entity: AudioEntity): Long

    @Update
    suspend fun updateRaw(entity: AudioEntity)

    @Insert
    suspend fun recordHistory(row: SyncHistoryEntity)

    /** THE update path — uid carry, stamps, history, no-op skip; see PulseDao.update. */
    @Transaction
    suspend fun update(entity: AudioEntity) {
        val old = getById(entity.id) ?: return updateRaw(entity)
        if (old.copy(uid = "", updatedAt = 0L, writerId = "") ==
            entity.copy(uid = "", updatedAt = 0L, writerId = "")
        ) return
        recordHistory(historyRowFor(old.uid, "audio_recordings", old.toHistoryJson()))
        updateRaw(entity.copy(uid = old.uid, updatedAt = SyncStamp.now(), writerId = SyncStamp.writerId))
    }

    /** Backup migration: repoints playback after a byte-verified move of the
     *  media into its room's folder. Touches nothing else on the row —
     *  DELIBERATELY unstamped for sync: filePath is a device-local content
     *  URI, and a mechanical repoint must never beat a real edit in LWW. */
    @Query("UPDATE audio_recordings SET filePath = :path WHERE id = :id")
    suspend fun updateFilePath(id: Long, path: String)

    @Query("SELECT * FROM audio_recordings WHERE deletedAt IS NULL ORDER BY timestamp DESC")
    fun observeAll(): Flow<List<AudioEntity>>

    /** Includes soft-deleted rows — backup export only. */
    @Query("SELECT * FROM audio_recordings ORDER BY timestamp DESC")
    suspend fun getAllForBackup(): List<AudioEntity>

    /** Session ids in use — a set of numbers, not the rows. */
    @Query("SELECT DISTINCT sessionId FROM audio_recordings WHERE sessionId IS NOT NULL")
    suspend fun linkedSessionIds(): List<Long>

    /** Rows stamped after [stamp] — edits AND tombstones (a delete restamps).
     *  The quick push's query: what changed, never the whole table. */
    @Query("SELECT * FROM audio_recordings WHERE updatedAt > :stamp ORDER BY timestamp DESC")
    suspend fun newerThan(stamp: Long): List<AudioEntity>

    /** Everything captured in the SAME BREATH as another row — see HueDao. */
    @Query("SELECT * FROM audio_recordings WHERE timestamp = :timestamp AND deletedAt IS NULL")
    suspend fun getAtTimestamp(timestamp: Long): List<AudioEntity>

    @Query("SELECT * FROM audio_recordings WHERE id = :id")
    suspend fun getById(id: Long): AudioEntity?

    @Query("UPDATE audio_recordings SET deletedAt = :now, updatedAt = :stamp, writerId = :writer WHERE id = :id")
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
        "UPDATE audio_recordings SET inRoomOnly = 0, updatedAt = :stamp, writerId = :writer WHERE inRoomOnly = 1 AND " +
            com.eumeter.app.domain.usecase.RepairOrphanRoomCapturesUseCase.ORPHAN_WHERE
    )
    suspend fun releaseOrphanRoomCapturesRaw(stamp: Long, writer: String): Int

    suspend fun releaseOrphanRoomCaptures(): Int =
        releaseOrphanRoomCapturesRaw(SyncStamp.now(), SyncStamp.writerId)
}
