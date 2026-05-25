package com.eumeter.app.data.repository

import com.eumeter.app.data.local.dao.MetricDao
import com.eumeter.app.data.local.dao.PanelDao
import com.eumeter.app.data.local.entity.PanelEntity
import com.eumeter.app.data.local.entity.PanelMetricEntity
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.Panel
import com.eumeter.app.domain.model.PanelWithMetrics
import com.eumeter.app.domain.repository.PanelRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import javax.inject.Inject

class PanelRepositoryImpl @Inject constructor(
    private val panelDao: PanelDao,
    private val metricDao: MetricDao,
) : PanelRepository {

    override fun observePanelsWithMetrics(): Flow<List<PanelWithMetrics>> =
        combine(
            panelDao.observeAll(),
            panelDao.observeAllPanelMetrics(),
            metricDao.observeAll(),
        ) { panels, joins, metrics ->
            val metricMap = metrics.associate { entity ->
                entity.id to Metric(
                    id = entity.id,
                    name = entity.name,
                    inputType = Metric.InputType.valueOf(entity.inputType),
                    surveyId = entity.surveyId,
                    config = entity.config,
                    unit = entity.unit,
                    icon = entity.icon,
                    completeColorHex = entity.completeColorHex,
                    incompleteColorHex = entity.incompleteColorHex,
                    description = entity.description,
                    groupTag = entity.groupTag,
                    editLockMode = Metric.EditLockMode.valueOf(entity.editLockMode),
                    editGraceMinutes = entity.editGraceMinutes,
                    isArchived = entity.isArchived,
                )
            }
            val joinsByPanel = joins.groupBy { it.panelId }
            panels.mapNotNull { panelEntity ->
                val panelMetrics = joinsByPanel[panelEntity.id]
                    ?.sortedBy { it.position }
                    ?.mapNotNull { metricMap[it.metricId] }
                    ?.filter { !it.isArchived }
                    ?: emptyList()
                // A panel whose every metric is archived is hidden from the homescreen.
                // It reappears automatically if any metric is unarchived.
                if (panelMetrics.isEmpty()) return@mapNotNull null
                PanelWithMetrics(
                    panel = panelEntity.toDomain(),
                    metrics = panelMetrics,
                )
            }
        }

    override suspend fun getPanelById(id: Long): Panel? =
        panelDao.getPanelById(id)?.toDomain()

    override suspend fun insertPanel(panel: Panel, metricIds: List<Long>): Long =
        panelDao.insertPanelWithMetrics(panel.toEntity(), metricIds)

    override suspend fun updatePanel(panel: Panel) =
        panelDao.updatePanel(panel.toEntity())

    override suspend fun updatePanelMetrics(panelId: Long, metricIds: List<Long>) {
        val joins = metricIds.mapIndexed { index, metricId ->
            PanelMetricEntity(panelId, metricId, index)
        }
        panelDao.replacePanelMetrics(panelId, joins)
    }

    override suspend fun deletePanel(panel: Panel) =
        panelDao.deletePanel(panel.toEntity())

    private fun PanelEntity.toDomain() = Panel(
        id = id,
        gridCol = gridCol,
        gridRow = gridRow,
        gridColSpan = gridColSpan,
        gridRowSpan = gridRowSpan,
        displayConfig = displayConfig,
        sortOrder = sortOrder,
    )

    private fun Panel.toEntity() = PanelEntity(
        id = id,
        gridCol = gridCol,
        gridRow = gridRow,
        gridColSpan = gridColSpan,
        gridRowSpan = gridRowSpan,
        displayConfig = displayConfig,
        sortOrder = sortOrder,
    )
}
