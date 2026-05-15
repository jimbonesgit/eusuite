package com.eumeter.app.data.local.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.eumeter.app.data.local.entity.PanelEntity
import com.eumeter.app.data.local.entity.PanelMetricEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PanelDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertPanel(panel: PanelEntity): Long

    @Update
    suspend fun updatePanel(panel: PanelEntity)

    @Delete
    suspend fun deletePanel(panel: PanelEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPanelMetric(join: PanelMetricEntity)

    @Query("DELETE FROM panel_metrics WHERE panelId = :panelId")
    suspend fun clearPanelMetrics(panelId: Long)

    @Transaction
    suspend fun insertPanelWithMetrics(panel: PanelEntity, metricIds: List<Long>): Long {
        val panelId = insertPanel(panel)
        metricIds.forEachIndexed { index, metricId ->
            insertPanelMetric(PanelMetricEntity(panelId, metricId, index))
        }
        return panelId
    }

    @Query("SELECT * FROM panels ORDER BY sortOrder ASC, id ASC")
    fun observeAll(): Flow<List<PanelEntity>>

    @Query("SELECT * FROM panels WHERE id = :id")
    suspend fun getPanelById(id: Long): PanelEntity?

    @Query(
        """
        SELECT * FROM panel_metrics
        WHERE panelId = :panelId
        ORDER BY position ASC
        """
    )
    suspend fun getMetricIdsForPanel(panelId: Long): List<PanelMetricEntity>

    @Query("SELECT * FROM panel_metrics ORDER BY panelId ASC, position ASC")
    fun observeAllPanelMetrics(): Flow<List<PanelMetricEntity>>

    @Transaction
    suspend fun replacePanelMetrics(panelId: Long, joins: List<PanelMetricEntity>) {
        clearPanelMetrics(panelId)
        joins.forEach { insertPanelMetric(it) }
    }
}
