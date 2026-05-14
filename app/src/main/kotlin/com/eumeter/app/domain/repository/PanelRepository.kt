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
}
