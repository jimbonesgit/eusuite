package com.eumeter.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.eumeter.app.data.local.entity.MetricEntity
import com.eumeter.app.data.local.entity.SyncHistoryEntity
import com.eumeter.app.data.local.entity.historyRowFor
import com.eumeter.app.data.local.entity.toHistoryJson
import com.eumeter.app.domain.sync.SyncStamp
import kotlinx.coroutines.flow.Flow

@Dao
interface MetricDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(metric: MetricEntity): Long

    @Update
    suspend fun updateRaw(metric: MetricEntity)

    @Insert
    suspend fun recordHistory(row: SyncHistoryEntity)

    /** THE update path — uid carry, stamps, history, no-op skip; see PulseDao.update. */
    @Transaction
    suspend fun update(metric: MetricEntity) {
        val old = getById(metric.id) ?: return updateRaw(metric)
        if (old.copy(uid = "", updatedAt = 0L, writerId = "") ==
            metric.copy(uid = "", updatedAt = 0L, writerId = "")
        ) return
        recordHistory(historyRowFor(old.uid, "metrics", old.toHistoryJson()))
        updateRaw(metric.copy(uid = old.uid, updatedAt = SyncStamp.now(), writerId = SyncStamp.writerId))
    }

    @Query("SELECT * FROM metrics WHERE isArchived = 0 AND deletedAt IS NULL ORDER BY name ASC")
    fun observeActive(): Flow<List<MetricEntity>>

    @Query("SELECT * FROM metrics WHERE deletedAt IS NULL ORDER BY name ASC")
    fun observeAll(): Flow<List<MetricEntity>>

    /** The same rows as [observeAll], read once — for a snapshot taken inside a transaction. */
    @Query("SELECT * FROM metrics WHERE deletedAt IS NULL ORDER BY name ASC")
    suspend fun getAllLiveSuspend(): List<MetricEntity>

    /** Includes soft-deleted rows — backup export only. */
    @Query("SELECT * FROM metrics ORDER BY name ASC")
    suspend fun getAllForBackup(): List<MetricEntity>

    @Query("SELECT * FROM metrics WHERE id = :id")
    suspend fun getById(id: Long): MetricEntity?

    @Query("SELECT * FROM metrics WHERE id IN (:ids) AND deletedAt IS NULL")
    suspend fun getByIds(ids: List<Long>): List<MetricEntity>

    @Query("SELECT * FROM metrics WHERE name = :name AND deletedAt IS NULL LIMIT 1")
    suspend fun getByName(name: String): MetricEntity?

    /** Sync identity only — the reminder engine derives firing uids from it
     *  (the domain model deliberately doesn't carry uid). */
    @Query("SELECT uid FROM metrics WHERE id = :id")
    suspend fun getUid(id: Long): String?

    /** Every live metric's id and uid, for naming metrics portably in one read. */
    @Query("SELECT id, uid FROM metrics WHERE deletedAt IS NULL")
    suspend fun idUids(): List<MetricIdUid>

    /** A live metric by its sync identity (joined pages name their original by uid). */
    @Query("SELECT * FROM metrics WHERE uid = :uid AND deletedAt IS NULL LIMIT 1")
    suspend fun getByUidLive(uid: String): MetricEntity?

    /** Live, unarchived metrics whose config mentions [uid] — the candidates
     *  for pages joined to it (ui-core JoinedPages; the caller checks the key). */
    @Query("SELECT * FROM metrics WHERE deletedAt IS NULL AND isArchived = 0 AND config LIKE '%' || :uid || '%'")
    fun observeConfigMentioning(uid: String): kotlinx.coroutines.flow.Flow<List<MetricEntity>>

    @Query("SELECT * FROM metrics WHERE surveyId = :surveyId AND deletedAt IS NULL LIMIT 1")
    suspend fun getBySurveyId(surveyId: Long): MetricEntity?

    // Deleting FREES THE NAME. The unique index on `name` counts tombstones
    // too, so a deleted "coffee" silently blocked ever creating "coffee"
    // again (the app-level check passed — deleted rows are excluded there —
    // and then the INSERT hit the index). The tombstone keeps living under a
    // marked name instead. The marker uses the row's uid, not its local id:
    // ids differ between devices, uids don't, so every device renames the
    // same row to the same string and the rename syncs without conflict.
    @Query(
        "UPDATE metrics SET deletedAt = :now, updatedAt = :stamp, writerId = :writer, " +
            "name = name || ' (deleted ' || substr(uid, 1, 8) || ')' " +
            "WHERE id = :id AND deletedAt IS NULL",
    )
    suspend fun softDeleteRaw(id: Long, now: Long, stamp: Long, writer: String)

    suspend fun softDelete(id: Long, now: Long) =
        softDeleteRaw(id, now, SyncStamp.now(), SyncStamp.writerId)

    @Query("UPDATE metrics SET isArchived = :archived, updatedAt = :stamp, writerId = :writer WHERE id = :id")
    suspend fun setArchivedRaw(id: Long, archived: Boolean, stamp: Long, writer: String)

    @Query("UPDATE metrics SET name = :name, updatedAt = :stamp, writerId = :writer WHERE id = :id")
    suspend fun renameRaw(id: Long, name: String, stamp: Long, writer: String)

    /** A stamped rename — travels to the other devices like any edit. */
    suspend fun rename(id: Long, name: String) =
        renameRaw(id, name, SyncStamp.now(), SyncStamp.writerId)

    suspend fun setArchived(id: Long, archived: Boolean) =
        setArchivedRaw(id, archived, SyncStamp.now(), SyncStamp.writerId)
}

/** A metric's id on this device beside its portable uid. */
data class MetricIdUid(val id: Long, val uid: String)
