package com.eumeter.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.eumeter.app.data.local.entity.MetricGoalExprHistoryEntity
import com.eumeter.app.data.local.entity.PanelGoalExprHistoryEntity

@Dao
interface GoalExprHistoryDao {

    // ── Metric ────────────────────────────────────────────────────────────────

    @Insert
    suspend fun insertMetricHistory(entry: MetricGoalExprHistoryEntity)

    /** Sync-ingestion raw update — foreign stamps applied verbatim. */
    @androidx.room.Update
    suspend fun updateMetricHistoryRaw(entry: MetricGoalExprHistoryEntity)

    @Query("SELECT * FROM metric_goal_expr_history WHERE metricId = :metricId ORDER BY effectiveFrom DESC")
    suspend fun getMetricHistory(metricId: Long): List<MetricGoalExprHistoryEntity>

    @Query("SELECT * FROM metric_goal_expr_history ORDER BY id")
    suspend fun getAllMetricHistoryForBackup(): List<MetricGoalExprHistoryEntity>

    /** Rows stamped after [stamp] — edits AND tombstones (a delete restamps).
     *  The quick push's query: what changed, never the whole table. */
    @Query("SELECT * FROM metric_goal_expr_history WHERE updatedAt > :stamp ORDER BY id")
    suspend fun metricHistoryNewerThan(stamp: Long): List<MetricGoalExprHistoryEntity>

    @Query("SELECT * FROM panel_goal_expr_history ORDER BY id")
    suspend fun getAllPanelHistoryForBackup(): List<PanelGoalExprHistoryEntity>

    /** Returns the expr that was active at [atTime], or `null` if none existed yet. */
    @Query(
        """SELECT * FROM metric_goal_expr_history
           WHERE metricId = :metricId AND effectiveFrom <= :atTime
           ORDER BY effectiveFrom DESC LIMIT 1"""
    )
    suspend fun getMetricHistoryAt(metricId: Long, atTime: Long): MetricGoalExprHistoryEntity?

    // ── Panel ─────────────────────────────────────────────────────────────────

    @Insert
    suspend fun insertPanelHistory(entry: PanelGoalExprHistoryEntity)

    @Query("SELECT * FROM panel_goal_expr_history WHERE panelId = :panelId ORDER BY effectiveFrom DESC")
    suspend fun getPanelHistory(panelId: Long): List<PanelGoalExprHistoryEntity>

    /** Returns the expr that was active at [atTime], or `null` if none existed yet. */
    @Query(
        """SELECT * FROM panel_goal_expr_history
           WHERE panelId = :panelId AND effectiveFrom <= :atTime
           ORDER BY effectiveFrom DESC LIMIT 1"""
    )
    suspend fun getPanelHistoryAt(panelId: Long, atTime: Long): PanelGoalExprHistoryEntity?
}
