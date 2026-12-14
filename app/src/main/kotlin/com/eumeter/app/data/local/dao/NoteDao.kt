package com.eumeter.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.eumeter.app.data.local.entity.NoteEntity
import com.eumeter.app.data.local.entity.SyncHistoryEntity
import com.eumeter.app.data.local.entity.historyRowFor
import com.eumeter.app.data.local.entity.toHistoryJson
import com.eumeter.app.domain.sync.SyncStamp
import kotlinx.coroutines.flow.Flow

@Dao
interface NoteDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(note: NoteEntity): Long

    @Update
    suspend fun updateRaw(note: NoteEntity)

    @Insert
    suspend fun recordHistory(row: SyncHistoryEntity)

    /** THE update path — uid carry, stamps, history, no-op skip; see PulseDao.update. */
    @Transaction
    suspend fun update(note: NoteEntity) {
        val old = getById(note.id) ?: return updateRaw(note)
        if (old.copy(uid = "", updatedAt = 0L, writerId = "") ==
            note.copy(uid = "", updatedAt = 0L, writerId = "")
        ) return
        recordHistory(historyRowFor(old.uid, "notes", old.toHistoryJson()))
        updateRaw(note.copy(uid = old.uid, updatedAt = SyncStamp.now(), writerId = SyncStamp.writerId))
    }

    /** Everything captured in the SAME BREATH as another row — a pulse,
     *  its word, its hue and its audio share one timestamp (see
     *  PulseViewModel's same-timestamp linking), so a re-dating has to
     *  move them together or it splits one moment into unrelated rows. */
    @Query("SELECT * FROM notes WHERE timestamp = :timestamp AND deletedAt IS NULL")
    suspend fun getAtTimestamp(timestamp: Long): List<NoteEntity>

    @Query("SELECT * FROM notes WHERE id = :id")
    suspend fun getById(id: Long): NoteEntity?

    @Query("SELECT * FROM notes WHERE deletedAt IS NULL ORDER BY timestamp DESC")
    fun observeAll(): Flow<List<NoteEntity>>

    /** Includes soft-deleted rows — backup export only. */
    @Query("SELECT * FROM notes ORDER BY timestamp DESC")
    suspend fun getAllForBackup(): List<NoteEntity>

    /** Session ids in use — a set of numbers, not the rows. */
    @Query("SELECT DISTINCT sessionId FROM notes WHERE sessionId IS NOT NULL")
    suspend fun linkedSessionIds(): List<Long>

    /** Rows stamped after [stamp] — edits AND tombstones (a delete restamps).
     *  The quick push's query: what changed, never the whole table. */
    @Query("SELECT * FROM notes WHERE updatedAt > :stamp ORDER BY timestamp DESC")
    suspend fun newerThan(stamp: Long): List<NoteEntity>

    @Query("UPDATE notes SET deletedAt = :now, updatedAt = :stamp, writerId = :writer WHERE id = :id")
    suspend fun deleteByIdRaw(id: Long, now: Long, stamp: Long, writer: String)

    suspend fun deleteById(id: Long, now: Long) =
        deleteByIdRaw(id, now, SyncStamp.now(), SyncStamp.writerId)

    // Deliberately counts tombstoned rows too: this is a "was it ever
    // generated?" provenance check (period-report dedup) — a user-deleted
    // report must stay deleted, not be regenerated.
    @Query("SELECT COUNT(*) FROM notes WHERE type = :type AND timestamp = :timestamp")
    suspend fun countByTypeAndTimestamp(type: String, timestamp: Long): Int

    /** BLACK-HOLE rescue: a room-only capture whose room has NO ROW AT ALL
     *  (or was never recorded) can be displayed NOWHERE — releasing it to
     *  the general streams is the only non-destructive resolution. Keeps
     *  roomId as provenance. A DELETED room's captures are not orphans:
     *  they stay the room's (RepairOrphanRoomCapturesUseCase). Returns rows
     *  released. */
    @Query(
        "UPDATE notes SET inRoomOnly = 0, updatedAt = :stamp, writerId = :writer WHERE inRoomOnly = 1 AND " +
            com.eumeter.app.domain.usecase.RepairOrphanRoomCapturesUseCase.ORPHAN_WHERE
    )
    suspend fun releaseOrphanRoomCapturesRaw(stamp: Long, writer: String): Int

    suspend fun releaseOrphanRoomCaptures(): Int =
        releaseOrphanRoomCapturesRaw(SyncStamp.now(), SyncStamp.writerId)
}
