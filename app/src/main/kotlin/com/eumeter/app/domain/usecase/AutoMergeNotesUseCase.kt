package com.eumeter.app.domain.usecase

import com.eumeter.app.data.local.dao.MetricDao
import com.eumeter.app.data.local.dao.MetricEntryDao
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.sync.SyncStamp
import com.eumeter.app.domain.sync.TextMerge
import com.eumeter.app.domain.sync.VersionGraph
import javax.inject.Inject
import javax.inject.Singleton

/**
 * MERGE ON ARRIVAL — the same three-way merge the editor does, run right
 * after an ingest so a standing note is already merged when you open it,
 * not merged because you opened it.
 *
 * Only touches notes that actually forked: a version whose text the newest
 * one does not descend from. For each, it merges against the version both
 * sides came from and saves the result as a normal version listing BOTH
 * tips as parents — structurally identical to a merge made by hand, so
 * nothing downstream needs to know it happened automatically.
 *
 * Deliberately narrow, because this runs with nobody watching:
 *  - CLEAN merges only. A conflict is exactly where judgement is needed, so
 *    it is left for the person, with the banner to explain it.
 *  - a common ancestor must EXIST. Without a base a merge is a guess, and
 *    legacy rows predating parent tracking have none.
 *  - both raw versions stay in history regardless, so even a merge that
 *    turns out unwanted costs nothing but an extra version row.
 */
@Singleton
class AutoMergeNotesUseCase @Inject constructor(
    private val metricDao: MetricDao,
    private val metricEntryDao: MetricEntryDao,
    private val logMetricEntry: LogMetricEntryUseCase,
) {

    /** Returns how many notes were merged. */
    suspend operator fun invoke(): Int {
        val noteMetrics = metricDao.getAllForBackup().filter {
            it.deletedAt == null &&
                (it.inputType == Metric.InputType.NOTE.name ||
                    it.inputType == Metric.InputType.TODO.name)
        }
        if (noteMetrics.isEmpty()) return 0
        val liveRows = metricEntryDao.getAllForBackup().filter { it.deletedAt == null }
        val entriesByMetric = liveRows
            .filter { !it.isReset && !it.isSummary && it.uid.isNotBlank() }
            .groupBy { it.metricId }
        // Reset boundaries, per metric. A reset row carries no uid and no
        // parents, so it is invisible to the version DAG — yet it is the
        // one thing that says "this period is finished, the next starts
        // blank". Without it, two periods' versions look like two branches
        // of one document and get merged into a mess.
        val resetsByMetric = liveRows
            .filter { it.isReset }
            .groupBy { it.metricId }

        var merged = 0
        for (metric in noteMetrics) {
            val versions = entriesByMetric[metric.id].orEmpty()
            if (versions.size < 2) continue
            val graph = versions.map {
                VersionGraph.V(
                    uid = it.uid,
                    parents = VersionGraph.parentsOf(it.basedOnUids),
                    stamp = it.timestamp,
                    writerId = it.writerId,
                    syncStamp = it.updatedAt,
                )
            }
            // Only ever consider versions from the SAME period: versions
            // on opposite sides of a reset are separate documents, not
            // rival takes on one, and merging them is always wrong.
            val scoped = VersionGraph.inCurrentPeriod(
                graph, resetsByMetric[metric.id].orEmpty().map { it.timestamp },
            )
            if (scoped.size < 2) continue
            val analysis = VersionGraph.analyze(scoped)
            val currentUid = analysis.currentUid ?: continue
            val forkUid = analysis.buriedTipUids.firstOrNull() ?: continue
            val byUid = versions.associateBy { it.uid }
            val current = byUid[currentUid] ?: continue
            val fork = byUid[forkUid] ?: continue
            // The base, or no merge: VersionGraph.mergeBase. A missing
            // parent (a version this device never received) is a hole in
            // the history, not two fresh starts — merging across it doubled
            // a note (2026-10-11). [known] spans every period.
            val mineText = current.valueText ?: ""
            val theirsText = fork.valueText ?: ""
            val known = versions.mapNotNull { it.uid }.toSet()
            val baseText = when (
                val b = VersionGraph.mergeBase(scoped, known, currentUid, forkUid, mineText, theirsText)
            ) {
                is VersionGraph.MergeBase.Version -> byUid[b.uid]?.valueText ?: ""
                VersionGraph.MergeBase.Empty -> ""
                VersionGraph.MergeBase.Unsafe -> continue
            }

            val result = TextMerge.merge(
                base = baseText,
                mine = mineText,
                theirs = theirsText,
            )
            // A conflict belongs to the user; an unchanged merge is a no-op.
            if (!result.clean) continue
            if (result.merged == (current.valueText ?: "")) continue

            runCatching {
                logMetricEntry(
                    metricId = metric.id,
                    valueText = result.merged,
                    uid = SyncStamp.newUid(),
                    basedOnUids = VersionGraph.parentsCsv(listOf(currentUid, forkUid)),
                    // The merge inherits the newer side's tags and name: it
                    // IS that version, with the other side folded in.
                    tags = current.tags,
                )
            }.onSuccess { merged++ }
        }
        return merged
    }
}
