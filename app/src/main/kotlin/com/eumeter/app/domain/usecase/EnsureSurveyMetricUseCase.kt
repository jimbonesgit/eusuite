package com.eumeter.app.domain.usecase

import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.Panel
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.PanelRepository
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/**
 * Guarantees the 1:1 metric behind a survey.
 *
 * A survey IS a metric — one whose entry method happens to be a questionnaire,
 * the way MULTIPLE_CHOICE's entry method is an options list. Completing the
 * survey logs a binary "done" entry; resets, period goals, and colours behave
 * exactly like a yes/no metric.
 *
 * Called after every survey save/import: creates the metric (binary done,
 * daily reset) and a home panel on first save — the same "metric + panel"
 * pairing every other metric type gets at creation — and keeps the metric
 * name in sync when the survey title changes.
 */
class EnsureSurveyMetricUseCase @Inject constructor(
    private val metricRepository: MetricRepository,
    private val panelRepository : PanelRepository,
) {

    suspend operator fun invoke(surveyId: Long, title: String, createIfMissing: Boolean = true) {
        val existing = metricRepository.getMetricBySurveyId(surveyId)
        if (existing != null) {
            // Title rename: follow it unless another metric already owns the name.
            if (existing.name != title.trim() && metricRepository.getMetricByName(title.trim()) == null) {
                metricRepository.updateMetric(existing.copy(name = title.trim()))
            }
            return
        }
        // Surveys are NOT automatically metrics/panels. The pairing is created
        // only when the user explicitly came through "new metric → Survey";
        // building a survey from room settings or the surveys hub makes just
        // the survey.
        if (!createIfMissing) return

        val metricId = metricRepository.insertMetric(
            Metric(
                name      = dedupName(title.trim()),
                inputType = Metric.InputType.SURVEY,
                surveyId  = surveyId,
                config    = DEFAULT_CONFIG,
                createdAt = System.currentTimeMillis(),
            )
        )
        val (col, row) = nextFreeCell()
        panelRepository.insertPanel(
            panel     = Panel(gridCol = col, gridRow = row, gridColSpan = 2, gridRowSpan = 2),
            metricIds = listOf(metricId),
        )
    }

    /** Metric names are unique; suffix "(2)", "(3)", … on collision. */
    private suspend fun dedupName(title: String): String {
        if (metricRepository.getMetricByName(title) == null) return title
        var n = 2
        while (metricRepository.getMetricByName("$title ($n)") != null) n++
        return "$title ($n)"
    }

    // Mirrors CreateMetricViewModel.nextFreeCell: first free 2×2 cell on the
    // default home page (gridPage 0), where new panels are always created.
    private suspend fun nextFreeCell(): Pair<Int, Int> {
        val existing = panelRepository.observePanelsWithMetrics().first()
            .filter { it.panel.gridPage == 0 }
        val occupied = buildSet {
            existing.forEach { pwm ->
                for (r in 0 until pwm.panel.gridRowSpan)
                    for (c in 0 until pwm.panel.gridColSpan)
                        add((pwm.panel.gridCol + c) to (pwm.panel.gridRow + r))
            }
        }
        repeat(1000) { row ->
            for (col in 0 until com.eumeter.app.ui.components.grid.GRID_COLUMNS step 2) {
                if ((col to row) !in occupied && (col + 1 to row) !in occupied
                    && (col to row + 1) !in occupied && (col + 1 to row + 1) !in occupied
                ) return Pair(col, row)
            }
        }
        return Pair(0, 0)
    }

    companion object {
        // Binary "done today" defaults, matching a daily yes/no: fixed daily
        // reset at the standard 04:00 anchor, no goal until the user sets one.
        private const val DEFAULT_CONFIG =
            """{"resetMode":"fixed","entryBehavior":"until-changed","periodHours":24,"periodResetAnchor":"04:00"}"""
    }
}
