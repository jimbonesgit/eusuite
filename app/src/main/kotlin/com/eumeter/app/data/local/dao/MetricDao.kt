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

    /** Includes soft-deleted rows — backup export only. */
    @Query("SELECT * FROM metrics ORDER BY name ASC")
    suspend fun getAllForBackup(): List<MetricEntity>

    @Query("SELECT * FROM metrics WHERE id = :id")
    suspend fun getById(id: Long): MetricEntity?

    @Query("SELECT * FROM metrics WHERE id IN (:ids) AND deletedAt IS NULL")
    suspend fun getByIds(ids: List<Long>): List<MetricEntity>

    @Query("SELECT * FROM metrics WHERE name = :name AND deletedAt IS NULL LIMIT 1")
    suspend fun getByName(name: String): MetricEntity?

    @Query("SELECT * FROM metrics WHERE surveyId = :surveyId AND deletedAt IS NULL LIMIT 1")
    suspend fun getBySurveyId(surveyId: Long): MetricEntity?

    @Query("UPDATE metrics SET deletedAt = :now, updatedAt = :stamp, writerId = :writer WHERE id = :id")
    suspend fun softDeleteRaw(id: Long, now: Long, stamp: Long, writer: String)

    suspend fun softDelete(id: Long, now: Long) =
        softDeleteRaw(id, now, SyncStamp.now(), SyncStamp.writerId)

    @Query("UPDATE metrics SET isArchived = :archived, updatedAt = :stamp, writerId = :writer WHERE id = :id")
    suspend fun setArchivedRaw(id: Long, archived: Boolean, stamp: Long, writer: String)

    suspend fun setArchived(id: Long, archived: Boolean) =
        setArchivedRaw(id, archived, SyncStamp.now(), SyncStamp.writerId)
}
