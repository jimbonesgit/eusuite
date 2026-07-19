package com.eumeter.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.eumeter.app.data.local.entity.MetricEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MetricDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(metric: MetricEntity): Long

    @Update
    suspend fun update(metric: MetricEntity)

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

    @Query("UPDATE metrics SET deletedAt = :now WHERE id = :id")
    suspend fun softDelete(id: Long, now: Long)

    @Query("UPDATE metrics SET isArchived = :archived WHERE id = :id")
    suspend fun setArchived(id: Long, archived: Boolean)
}
