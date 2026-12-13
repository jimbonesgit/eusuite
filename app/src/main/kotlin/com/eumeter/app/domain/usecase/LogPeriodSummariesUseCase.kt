package com.eumeter.app.domain.usecase

import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.domain.effectiveResetMode
import com.eumeter.ui.time.periodAnchorMs
import com.eumeter.app.domain.repository.MetricRepository
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import javax.inject.Inject

/**
 * Scans all active fixed-period metrics and inserts a period-summary [MetricEntry]
 * (isSummary = true) for any completed period that does not yet have one.
 *
 * Walks backwards through periods (up to 100, or 2 years) so gaps caused by the
 * app not being opened are filled in.
 *
 * Only NUMERIC, INTEGER, and BOOLEAN metrics with resetMode == "fixed" are
 * processed. Rolling/none periods have no discrete boundary and are skipped.
 */
class LogPeriodSummariesUseCase @Inject constructor(
    private val metricRepository: MetricRepository,
) {
    suspend operator fun invoke() {
        val now = System.currentTimeMillis()
        val metrics = metricRepository.observeActive().first()
        val twoYearsAgo = now - 730L * 24 * 3_600_000L

        for (metric in metrics) {
            if (metric.inputType != Metric.InputType.NUMERIC &&
                metric.inputType != Metric.InputType.INTEGER &&
                metric.inputType != Metric.InputType.BOOLEAN) continue

            val cfg = try { JSONObject(metric.config ?: "{}") } catch (_: Exception) { continue }
            if (effectiveResetMode(cfg, metric.inputType) != "fixed") continue

            val anchor = cfg.optString("periodResetAnchor", "")
            if (anchor.isBlank()) continue

            // Lower bound: the period containing the metric's creation date.
            val firstPeriodStart = periodAnchorMs(anchor, metric.createdAt)

            // Walk backwards: each iteration checks one completed period
            var periodEnd = periodAnchorMs(anchor, now)
            var periodsChecked = 0

            while (periodEnd > twoYearsAgo && periodsChecked < 100) {
                val prevPeriodStart = periodAnchorMs(anchor, periodEnd - 1)
                if (prevPeriodStart >= periodEnd) break  // degenerate anchor guard
                if (prevPeriodStart < firstPeriodStart) break  // nothing exists before first entry

                // If a summary already exists in this window, all older periods are also done
                if (metricRepository.hasSummaryEntryInRange(metric.id, prevPeriodStart, periodEnd - 1)) break

                // The person's entries only. The period's own reset row came back in this list, so a period nobody
                // touched got a summary of 0: a value that was never given (the report builder dropped it 2026-10-18).
                val rawEntries = metricRepository.getRawEntriesInRange(
                    metric.id, prevPeriodStart, periodEnd - 1,
                ).filter { !it.isReset }
                if (rawEntries.isNotEmpty()) {
                    metricRepository.insertEntry(buildSummary(metric, rawEntries, periodEnd - 1))
                }

                periodEnd = prevPeriodStart
                periodsChecked++
            }
        }
    }

    private fun buildSummary(metric: Metric, rawEntries: List<MetricEntry>, timestamp: Long): MetricEntry {
        // A value that HOLDS is summed up by where it ended, not by adding its entries (72.4 and 72.1 are not 144.5).
        val holds = runCatching {
            com.eumeter.app.domain.effectiveEntrySemantics(org.json.JSONObject(metric.config ?: "{}"), metric.inputType) == "state"
        }.getOrDefault(false)
        val last = rawEntries.maxByOrNull { it.timestamp }
        if (holds && last != null && (metric.inputType == Metric.InputType.NUMERIC || metric.inputType == Metric.InputType.INTEGER))
            return MetricEntry(metricId = metric.id, timestamp = timestamp, valueNumeric = last.valueNumeric, valueInt = last.valueInt, isSummary = true)
        return when (metric.inputType) {
            Metric.InputType.NUMERIC -> MetricEntry(
                metricId = metric.id,
                timestamp = timestamp,
                valueNumeric = rawEntries.sumOf { it.valueNumeric ?: 0.0 },
                isSummary = true,
            )
            Metric.InputType.INTEGER -> MetricEntry(
                metricId = metric.id,
                timestamp = timestamp,
                valueInt = rawEntries.sumOf { it.valueInt ?: 0L },
                isSummary = true,
            )
            else -> MetricEntry( // BOOLEAN: count of true entries
                metricId = metric.id,
                timestamp = timestamp,
                valueInt = rawEntries.count { it.valueBool == true }.toLong(),
                isSummary = true,
            )
        }
    }
}
