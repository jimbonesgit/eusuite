package com.eumeter.app.domain.usecase

import com.eumeter.app.domain.model.PanelWithMetrics
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.PanelRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import javax.inject.Inject

class ObservePanelsWithLatestEntriesUseCase @Inject constructor(
    private val panelRepository: PanelRepository,
    private val metricRepository: MetricRepository,
) {
    operator fun invoke(): Flow<List<PanelWithMetrics>> =
        combine(
            panelRepository.observePanelsWithMetrics(),
            metricRepository.observeAllEntries(),
        ) { panels, allEntries ->
            val latestByMetric = allEntries
                .groupBy { it.metricId }
                .mapValues { (_, entries) -> entries.maxByOrNull { it.timestamp } }

            panels.map { pwm ->
                pwm.copy(latestEntries = pwm.metrics.associate { metric ->
                    metric.id to latestByMetric[metric.id]
                })
            }
        }
}
