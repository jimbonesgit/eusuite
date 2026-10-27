package com.eumeter.app.domain.usecase

import com.eumeter.app.domain.model.Filing
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.PanelRepository
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/**
 * DELETE A NOTE, as the user says it (Jim, 2026-10-26: "no way to delete
 * a temporary note… nowhere can I just press delete"). Deleting a note is
 * archiving it: every panel of it goes (a sole panel is removed, a compound
 * keeps its other metrics, a drawer stays empty), `isArchived` is set, and
 * every word and version stays in the record — Manage › Archived brings it
 * back, re-filed where it was (its `drawerUid` is kept). The one exception
 * is an untitled loose note, which is simply discarded like leaving it
 * empty would (NewLooseNoteUseCase.discard).
 *
 * The same act everywhere it is offered — the editor's bin, the cabinet
 * row menu — and the same as ManageViewModel.toggleArchive's archive half.
 */
class ArchiveNoteUseCase @Inject constructor(
    private val metricRepository: MetricRepository,
    private val panelRepository: PanelRepository,
    private val looseNotes: NewLooseNoteUseCase,
) {
    suspend operator fun invoke(metricId: Long) {
        val metric = metricRepository.getMetricById(metricId) ?: return
        if (Filing.isUntitled(metric.config)) { looseNotes.discard(metricId); return }
        val allPanels = panelRepository.observePanelsWithMetrics().first()
        suspend fun strip(pwm: com.eumeter.app.domain.model.PanelWithMetrics) {
            pwm.childPanels.forEach { strip(it) }
            if (pwm.metrics.none { it.id == metricId }) return
            val remaining = pwm.metrics.map { it.id }.filter { it != metricId }
            if (remaining.isEmpty() && pwm.childPanels.isEmpty() &&
                !com.eumeter.ui.model.DrawerPanel.isDrawer(pwm.panel.displayConfig)
            ) panelRepository.deletePanel(pwm.panel)
            else panelRepository.updatePanelMetrics(pwm.panel.id, remaining)
        }
        allPanels.forEach { strip(it) }
        metricRepository.setArchived(metricId, true)
    }
}
