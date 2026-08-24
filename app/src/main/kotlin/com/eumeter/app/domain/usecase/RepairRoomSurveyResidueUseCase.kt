package com.eumeter.app.domain.usecase

import com.eumeter.app.data.local.dao.RoomDao
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.PanelRepository
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import javax.inject.Inject

/**
 * Residue cleanup: before surveys stopped auto-creating a metric + home
 * panel, a room's START SURVEY got a general home panel it never asked for —
 * the survey then posed as a regular metric outside its room. This removes
 * those stray single-metric HOME panels and archives the now-doorless metric
 * (the archive ⇔ not-on-home invariant). Nothing is lost: the survey, its
 * sittings, goals and companion entries all survive — they simply live where
 * they belong, with the room.
 *
 * Deliberately narrow: only single-metric, top-level, main-home panels whose
 * one metric is a live room's start-survey metric. A panel the user merged
 * into a compound or placed inside a room is a user decision and stays.
 */
class RepairRoomSurveyResidueUseCase @Inject constructor(
    private val roomDao: RoomDao,
    private val metricRepository: MetricRepository,
    private val panelRepository: PanelRepository,
) {
    suspend operator fun invoke() {
        val startIds = roomDao.getAllRoomsForBackup()
            .filter { it.deletedAt == null && !it.isArchived }
            .mapNotNull { r ->
                runCatching { JSONObject(r.config).optLong("startSurveyId", -1L) }
                    .getOrDefault(-1L).takeIf { it > 0 }
            }.toSet()
        if (startIds.isEmpty()) return
        val panels = panelRepository.observePanelsWithMetrics().first()
        for (sid in startIds) {
            val metric = metricRepository.getMetricBySurveyId(sid) ?: continue
            val strays = panels.filter { pwm ->
                pwm.panel.roomId == null && pwm.panel.parentPanelId == null &&
                    pwm.childPanels.isEmpty() &&
                    pwm.metrics.size == 1 && pwm.metrics.first().id == metric.id
            }
            if (strays.isEmpty()) continue
            strays.forEach { panelRepository.deletePanel(it.panel) }
            // Doorless on home now — archived keeps the invariant true; the
            // room's session flow logs to it regardless.
            val remaining = panels.count { pwm ->
                pwm.metrics.any { it.id == metric.id } && pwm !in strays
            }
            if (remaining == 0 && !metric.isArchived) {
                metricRepository.setArchived(metric.id, true)
            }
        }
    }
}
