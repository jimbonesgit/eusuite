package com.eumeter.app.domain.usecase

import com.eumeter.app.data.local.SettingsDataStore
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.PanelRepository
import com.eumeter.common.FamilyClock
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/**
 * The metrics eutime once made in the record unasked (Jim, 2026-11-22: "now I have a stopwatch metric
 * that eutime forced on me, couldn't undo, found nowhere, never wanted… Clean up all records of this
 * garbage"). Making them stopped that day; this takes away the ones already made.
 *
 * One with nothing recorded in it is deleted. One that holds times is archived with its tile taken off, so
 * no time is lost and Manage › Archived still has it. Both travel by sync like the same act done by hand.
 *
 * Each is dealt with once: one brought back from the archive stays back ([SettingsDataStore.forcedClockSwept]).
 */
class ClearForcedClockMetricsUseCase @Inject constructor(
    private val metrics: MetricRepository,
    private val panels: PanelRepository,
    private val archive: ArchiveNoteUseCase,
    private val settings: SettingsDataStore,
) {
    companion object {
        private val STOPWATCH = Regex("""^Stopwatch( \(\d+\)| ·\d+)?$""")
        /** 2026-11-17 to 2026-12-17 (UTC): from before the first build that made them to after the last one was replaced. */
        private const val FROM = 1_794_873_600_000L
        private const val UNTIL = 1_797_465_600_000L

        /**
         * Exactly what eutime made and nobody has touched since: the marked quick timer, or a duration metric
         * with the name it was given and every setting still unset (one made in eumeter's own editor always
         * carries a config). Renamed, coloured, filed in a cabinet or given a goal, it is the person's.
         */
        fun isForced(m: Metric): Boolean = when (m.inputType) {
            Metric.InputType.TIMER -> m.config?.let { FamilyClock.isQuick(it) } == true && m.name.startsWith("Quick timer")
            Metric.InputType.DURATION -> STOPWATCH.matches(m.name) && m.createdAt in FROM until UNTIL &&
                (m.config.isNullOrBlank() || m.config.trim() == "{}") &&
                m.unit == null && m.icon == null && m.completeColorHex == null && m.incompleteColorHex == null &&
                m.description == null && m.groupTag == null && m.tags == null
            else -> false
        }
    }

    suspend operator fun invoke() {
        val found = metrics.observeActive().first().filter { !it.isArchived && isForced(it) }
        if (found.isEmpty()) return
        val done = settings.forcedClockSwept()
        // On a tile beside other metrics, the person put it there: left alone.
        val shared = HashSet<Long>()
        fun look(p: com.eumeter.app.domain.model.PanelWithMetrics) {
            if (p.metrics.size > 1) p.metrics.forEach { shared += it.id }
            p.childPanels.forEach(::look)
        }
        panels.observePanelsWithMetrics().first().forEach(::look)
        for (m in found) {
            val uid = metrics.getMetricUid(m.id) ?: continue
            if (uid in done || m.id in shared) continue
            val empty = metrics.observeEntriesForMetric(m.id).first().none { !it.isReset }
            archive(m.id)
            if (empty) metrics.deleteMetric(m.id)
            settings.addForcedClockSwept(uid)
        }
    }
}
