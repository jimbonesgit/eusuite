package com.eumeter.app.domain.usecase

import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.domain.periodAnchorMs
import com.eumeter.app.domain.repository.MetricRepository
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import javax.inject.Inject

/**
 * Writes automatic reset entries to the database when a metric's period boundary passes.
 *
 * - **Fixed period**: a reset entry is written at the anchor timestamp when the most recent
 *   user entry falls before that anchor and no reset entry already covers that boundary.
 * - **Rolling window**: a reset entry is written at [lastUserEntry.timestamp + windowMs]
 *   once that moment has passed.
 *
 * Reset entries carry [MetricEntry.isReset] = true.  They represent the persisted
 * "reset state" for the metric (valueBool = false for BOOLEAN; null values for
 * NUMERIC / INTEGER) and are excluded from period-total sums.  Because they are
 * real DB rows, [ObservePanelsWithLatestEntriesUseCase] picks them up via the
 * normal Room Flow and the home screen updates without any in-memory time tricks.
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
                    // Carry the reset state appropriate for the metric type.
                    valueBool = if (metric.inputType == Metric.InputType.BOOLEAN) false else null,
                    isReset   = true,
                )
            )
        }
    }

    // ── Eligibility ──────────────────────────────────────────────────────────

    private fun needsResetEntries(metric: Metric, cfg: JSONObject): Boolean {
        // "never" period means no resets.
        if (effectivePeriodMode(cfg, metric.inputType) == "never") return false
        return when (metric.inputType) {
            Metric.InputType.BOOLEAN ->
                cfg.optString("stateMode", "timestamped") == "daily-reset"
            // All numeric/integer metrics reset at period boundaries — accumulators clear
            // their running total; persist-until-changed ones clear their displayed value.
            Metric.InputType.NUMERIC, Metric.InputType.INTEGER -> true
            else -> false
        }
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
        return when (effectivePeriodMode(cfg, inputType)) {
            "fixed" -> {
                val anchor       = cfg.optString("periodResetAnchor", "04:00")
                val latestAnchor = periodAnchorMs(anchor, now)
                // Only reset if the last user entry predates the current period start.
                if (lastUserEntry.timestamp < latestAnchor) latestAnchor else null
            }
            "rolling" -> {
                val hours     = cfg.optDouble("periodHours", 24.0)
                val windowMs  = (hours * 3_600_000.0).toLong()
                val expiresAt = lastUserEntry.timestamp + windowMs
                if (expiresAt <= now) expiresAt else null
            }
            else -> null
        }
    }

    /**
     * BOOLEAN metrics don't store periodMode in their config (the buildConfig
     * section only writes stateMode + tap settings).  Treat them as "fixed"
     * by default — consistent with the UI default of [CreateMetricUiState.periodMode].
     */
    private fun effectivePeriodMode(cfg: JSONObject, inputType: Metric.InputType): String =
        cfg.optString("periodMode", "fixed")

    private fun safeCfg(config: String?): JSONObject =
        try { JSONObject(config ?: "{}") } catch (_: Exception) { JSONObject() }
}
