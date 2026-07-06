package com.eumeter.app.domain.usecase

import com.eumeter.app.domain.model.Panel
import com.eumeter.app.domain.model.allMetricIds
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.PanelRepository
import com.eumeter.app.ui.components.grid.GRID_COLUMNS
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/**
 * One-shot repair: enforces the "archived ⇔ no home panel" invariant on
 * existing data. Generous direction only — non-archived metrics with no
 * home panel get a fresh 2×2 panel. Archived metrics are left alone (any
 * stale join rows are already hidden by PanelRepositoryImpl's display filter).
 */
class RepairArchiveInvariantUseCase @Inject constructor(
    private val metricRepository: MetricRepository,
    private val panelRepository: PanelRepository,
) {
    suspend operator fun invoke() {
        val activeMetrics = metricRepository.observeActive().first()
        if (activeMetrics.isEmpty()) return
        val panels = panelRepository.observePanelsWithMetrics().first()
        val onHome = panels.allMetricIds()
        val orphans = activeMetrics.filter { it.id !in onHome }
        if (orphans.isEmpty()) return

        val occupied = mutableSetOf<Pair<Int, Int>>().apply {
            panels.forEach { pwm ->
                for (r in 0 until pwm.panel.gridRowSpan)
                    for (c in 0 until pwm.panel.gridColSpan)
                        add((pwm.panel.gridCol + c) to (pwm.panel.gridRow + r))
            }
        }
        orphans.forEach { metric ->
            val (col, row) = findFree2x2Slot(occupied)
            for (r in 0 until 2) for (c in 0 until 2) occupied.add((col + c) to (row + r))
            panelRepository.insertPanel(
                Panel(gridCol = col, gridRow = row, gridColSpan = 2, gridRowSpan = 2),
                listOf(metric.id),
            )
        }
    }

    private fun findFree2x2Slot(occupied: Set<Pair<Int, Int>>): Pair<Int, Int> {
        for (r in 0..9999) {
            for (c in 0 until GRID_COLUMNS step 2) {
                if ((c to r) !in occupied && (c + 1 to r) !in occupied
                    && (c to r + 1) !in occupied && (c + 1 to r + 1) !in occupied
                ) return c to r
            }
        }
        return 0 to 0
    }
}
