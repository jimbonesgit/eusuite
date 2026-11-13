package com.eumeter.app.domain.repository

import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.Panel
import com.eumeter.app.domain.model.PanelWithMetrics
import kotlinx.coroutines.flow.Flow

interface PanelRepository {
    fun observePanelsWithMetrics(): Flow<List<PanelWithMetrics>>
    suspend fun getPanelById(id: Long): Panel?
    suspend fun insertPanel(panel: Panel, metricIds: List<Long>): Long
    suspend fun updatePanel(panel: Panel)
    suspend fun updatePanelMetrics(panelId: Long, metricIds: List<Long>)
    suspend fun deletePanel(panel: Panel)
    /** Move [childId] inside [parentId] as a nested sub-panel. */
    suspend fun nestPanelInside(childId: Long, parentId: Long)
    /** Return [childId] to the home grid (remove from its parent). */
    suspend fun detachChildPanel(childId: Long)
    /** The TRUTH about a nested panel, read from the tables themselves: does it
     *  hold no metric and no child right now? The observed list is a combine of
     *  three flows and can show a panel before its joins (see HomeViewModel's
     *  empty-child sweep, 2026-11-09). */
    suspend fun childIsEmptyNow(childId: Long): Boolean
    /** Persist a unified reorder of metrics + child panels for [parentId].
     *  [metricPositions]: list of (metricId, unifiedPosition) in the new order.
     *  [childPositions]:  list of (childPanelId, unifiedPosition) in the new order. */
    suspend fun updateFolderOrder(
        parentId        : Long,
        metricPositions : List<Pair<Long, Int>>,
        childPositions  : List<Pair<Long, Int>>,
    )
}
