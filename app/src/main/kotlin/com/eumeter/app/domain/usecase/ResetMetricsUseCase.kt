package com.eumeter.app.domain.usecase

import com.eumeter.app.domain.effectiveResetMode
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.domain.periodAnchorMs
import com.eumeter.app.domain.repository.MetricRepository
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import javax.inject.Inject

/**
 * Writes automatic reset entries to the database when a metric's period boundary passes.
 * Applies to **all** metric types — BOOLEAN, NUMERIC, INTEGER, STRING, MULTIPLE_CHOICE, and
 * SURVEY — so that "reset period" has uniform meaning regardless of type.
 *
 * - **Fixed period**: a reset entry is written at the anchor timestamp when the most recent
 *   user entry falls before that anchor and no reset entry already covers that boundary.
 * - **Rolling window**: no DB entries are written. Rolling is a pure query-time sliding
 *   window — the boundary is always `now − windowMs` computed in
 *   [ObservePanelsWithLatestEntriesUseCase]. Entries age out silently as time passes.
 *   Only fixed-period metrics receive [MetricEntry.isReset] entries.
 *
 * Not every metric receives reset entries — only those whose display/accumulation mode
 * has a concept of "starting fresh" at a period boundary:
 *
 * - **BOOLEAN `daily-reset`**: reset entry written with `valueBool = false`.
 * - **BOOLEAN `timestamped`**: no reset — each tap is a standalone event.
 * - **BOOLEAN `persist-until-changed`**: no reset — value carries forward.
 * - **NUMERIC/INTEGER `accumulate: true`** (the default): running total must clear at
 *   boundary → reset entry written.
 * - **NUMERIC/INTEGER `accumulate: false, stateMode: reset`**: entry only valid within
 *   the fixed period → reset entry written.
 * - **NUMERIC/INTEGER `accumulate: false`** (default stateMode = persist): shows latest
 *   entry regardless of period boundary → no reset entry.
 * - **STRING / MULTIPLE_CHOICE / SURVEY `stateMode: reset`**: entry only valid within
 *   fixed period → reset entry written (value fields null).
 * - **STRING / MULTIPLE_CHOICE / SURVEY** (default stateMode = persist): no reset.
 *
 * - **NOTE (standing notes)**: log-and-clear — fixed AND rolling both write reset
 *   entries (valueText null), because the editor's current content IS the latest DB
 *   entry; rolling clears once the note goes unedited for the window.
 *
 * All types except NOTE: `periodMode: "rolling"` and `periodMode: "never"` → no reset entries.
 * Rolling window boundaries are computed at read time, not stored as DB entries.
 *
 * Reset entries are excluded from period-total sums and goal evaluation queries.
 * Because they are real DB rows, [ObservePanelsWithLatestEntriesUseCase] picks them up
 * via the normal Room Flow and the home screen updates without any in-memory time tricks.
 *
 * Call [invoke] on app start and periodically (e.g. every minute) from HomeViewModel.
 */
class ResetMetricsUseCase @Inject constructor(
    private val metricRepository: MetricRepository,
) {

    suspend operator fun invoke() {
        val now      = System.currentTimeMillis()
        val metrics  = metricRepository.observeActive().first()
        val entries  = metricRepository.observeAllEntries().first()
        val byMetric = entries.groupBy { it.metricId }

        for (metric in metrics) {
            val cfg = safeCfg(metric.config)
            if (!needsResetEntries(metric, cfg)) continue

            val metricEntries  = byMetric[metric.id] ?: emptyList()
            val lastUserEntry  = metricEntries
                .filter { !it.isSummary && !it.isReset }
                .maxByOrNull { it.timestamp }

            // Nothing has ever been logged — nothing to reset.
            if (lastUserEntry == null) continue

            val lastResetEntry = metricEntries
                .filter { it.isReset }
                .maxByOrNull { it.timestamp }

            val resetTs = computeResetTimestamp(cfg, metric.inputType, lastUserEntry, now)
                ?: continue

            // Reset time hasn't arrived yet.
            if (resetTs > now) continue

            // A reset entry at or after this boundary already exists — skip.
            if (lastResetEntry != null && lastResetEntry.timestamp >= resetTs) continue

            metricRepository.insertEntry(
                MetricEntry(
                    metricId  = metric.id,
                    timestamp = resetTs,
                    // Reset value: read from config if the user has set one; otherwise
                    // use the type default (false for BOOLEAN, null for all other types).
                    valueBool    = if (metric.inputType == Metric.InputType.BOOLEAN)
                        cfg.optString("resetValue", "false") == "true"
                    else null,
                    valueNumeric = if (metric.inputType == Metric.InputType.NUMERIC ||
                                       metric.inputType == Metric.InputType.INTEGER)
                        cfg.optString("resetValue", "").toDoubleOrNull()
                    else null,
                    valueText    = if (metric.inputType == Metric.InputType.STRING ||
                                       metric.inputType == Metric.InputType.MULTIPLE_CHOICE)
                        cfg.optString("resetValue", "").ifBlank { null }
                    else null,
                    isReset   = true,
                )
            )
            // TO-DO LISTS: the boundary clears COMPLETED tasks only. The full
            // pre-reset list — ticks included — is already in history; the
            // unchecked tasks (and any non-task lines) carry into the fresh
            // period as a new entry. No manual work, nothing lost.
            if (metric.inputType == Metric.InputType.TODO) {
                val taskLine = Regex("^(\\s*)[-*] \\[( ?|x|X)]\\s?(.*)$")
                // Cleanup "never": the boundary still resets, but finished
                // tasks are the user's to remove — everything carries over.
                val keepChecked = cfg.optString("todoCleanup", "reset") == "never"
                val carried = (lastUserEntry.valueText ?: "").lines()
                    .filter { line ->
                        val m = taskLine.matchEntire(line)
                        keepChecked || m == null || !m.groupValues[2].equals("x", ignoreCase = true)
                    }
                    .joinToString("\n").trim()
                if (carried.isNotBlank()) {
                    metricRepository.insertEntry(
                        MetricEntry(metricId = metric.id, timestamp = resetTs + 1, valueText = carried)
                    )
                }
            }
        }

        cleanupTodos(metrics, byMetric, now)
    }

    /**
     * TO-DO CLEANUP CADENCE — independent of resets: finished tasks sweep
     * themselves out on their own schedule (config todoCleanup daily/weekly/
     * monthly). NO reset row is written — illumination and period semantics
     * are untouched; the sweep is just a new version with checked lines
     * removed, so history keeps the full ticked list. Fires at the first
     * boundary after the last edit; the cleaned row lands AT the boundary,
     * so it can never fire twice for one boundary.
     */
    private suspend fun cleanupTodos(
        metrics : List<Metric>,
        byMetric: Map<Long, List<MetricEntry>>,
        now     : Long,
    ) {
        val taskLine = Regex("^(\\s*)[-*] \\[( ?|x|X)]\\s?(.*)$")
        for (metric in metrics) {
            if (metric.inputType != Metric.InputType.TODO) continue
            val cfg = safeCfg(metric.config)
            val anchor = when (cfg.optString("todoCleanup", "reset")) {
                "daily"   -> "04:00"
                "weekly"  -> "MON 04:00"
                "monthly" -> "1 04:00"
                else      -> continue
            }
            val boundary = periodAnchorMs(anchor, now)
            if (boundary > now) continue
            val latest = (byMetric[metric.id] ?: emptyList())
                .filter { !it.isSummary && !it.isReset }
                .maxByOrNull { it.timestamp } ?: continue
            if (latest.timestamp >= boundary) continue
            val lines = (latest.valueText ?: "").lines()
            val hasChecked = lines.any { l ->
                taskLine.matchEntire(l)?.groupValues?.get(2)?.equals("x", ignoreCase = true) == true
            }
            if (!hasChecked) continue
            val cleaned = lines.filter { l ->
                val m = taskLine.matchEntire(l)
                m == null || !m.groupValues[2].equals("x", ignoreCase = true)
            }.joinToString("\n").trim()
            metricRepository.insertEntry(
                MetricEntry(metricId = metric.id, timestamp = boundary, valueText = cleaned)
            )
        }
    }

    // ── Eligibility ──────────────────────────────────────────────────────────

    /**
     * Only fixed-period metrics get DB reset entries. Rolling window boundaries
     * are computed at read time — no DB write is ever needed for rolling metrics.
     * See docs/METRIC_ENTRY_SEMANTICS.md §8.
     */
    private fun needsResetEntries(metric: Metric, cfg: JSONObject): Boolean {
        val mode = effectiveResetMode(cfg, metric.inputType)
        // Standing notes (NOTE) log-and-clear on BOTH fixed and rolling
        // boundaries: the note's "current value" is the latest DB entry that
        // the editor loads, so a rolling clear needs a real reset row too —
        // there is no query-time window that could hide stale content.
        if (metric.inputType.isNoteLike) return mode == "fixed" || mode == "rolling"
        return mode == "fixed"
    }

    // ── Reset timestamp computation ───────────────────────────────────────────

    /**
     * Returns the timestamp at which a reset entry should be written, or null if
     * the user's last entry is already within the current period (no reset needed).
     */
    private fun computeResetTimestamp(
        cfg          : JSONObject,
        inputType    : Metric.InputType,
        lastUserEntry: MetricEntry,
        now          : Long,
    ): Long? {
        // NOTE rolling: clear once the note has gone unedited for the window.
        if (inputType.isNoteLike &&
            effectiveResetMode(cfg, inputType) == "rolling"
        ) {
            val windowMs = (cfg.optDouble("periodHours", 24.0) * 3_600_000.0).toLong()
            return lastUserEntry.timestamp + windowMs
        }
        // Otherwise only "fixed" reaches here — rolling is excluded before this point.
        val anchor       = cfg.optString("periodResetAnchor", "04:00")
        val latestAnchor = periodAnchorMs(anchor, now)
        // Only reset if the last user entry predates the current period start.
        return if (lastUserEntry.timestamp < latestAnchor) latestAnchor else null
    }

    private fun safeCfg(config: String?): JSONObject =
        try { JSONObject(config ?: "{}") } catch (_: Exception) { JSONObject() }
}
