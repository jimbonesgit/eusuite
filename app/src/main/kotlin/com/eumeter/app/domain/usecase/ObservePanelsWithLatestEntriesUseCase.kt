package com.eumeter.app.domain.usecase

import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.domain.model.PanelWithMetrics
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.PanelRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import org.json.JSONObject
import java.util.Calendar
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
            val now = System.currentTimeMillis()

            val entriesByMetric = allEntries.groupBy { it.metricId }
            val latestByMetric  = entriesByMetric.mapValues { (_, entries) ->
                entries.maxByOrNull { it.timestamp }
            }

            panels.map { pwm ->
                val latestEntries = pwm.metrics.associate { metric ->
                    val raw = latestByMetric[metric.id]
                    val effective = when (metric.inputType) {
                        Metric.InputType.BOOLEAN -> applyStateMode(raw, metric.config, now)
                        else                     -> raw
                    }
                    metric.id to effective
                }

                val periodTotals = pwm.metrics.associate { metric ->
                    val cfg           = safeCfg(metric.config)
                    val goalCheckMode = cfg.optString("goalCheckMode", "latest")
                    val total = if (goalCheckMode == "total") {
                        val entries  = entriesByMetric[metric.id] ?: emptyList()
                        val windowMs = periodWindowMs(cfg, now)
                        val cutoff   = now - windowMs
                        entries
                            .filter { it.timestamp >= cutoff }
                            .sumOf { it.valueNumeric ?: it.valueInt?.toDouble() ?: 0.0 }
                    } else 0.0
                    metric.id to total
                }

                // I4: count period entries for STRING/MC satisfaction
                val periodCounts = pwm.metrics.associate { metric ->
                    val count = if (metric.inputType == Metric.InputType.STRING ||
                                    metric.inputType == Metric.InputType.MULTIPLE_CHOICE) {
                        val cfg      = safeCfg(metric.config)
                        val windowMs = periodWindowMs(cfg, now)
                        val cutoff   = now - windowMs
                        (entriesByMetric[metric.id] ?: emptyList()).count { it.timestamp >= cutoff }
                    } else 0
                    metric.id to count
                }

                // I5: compound satisfaction for multi-metric panels
                val metricSatisfied: Map<Long, Boolean> = pwm.metrics.associate { metric ->
                    val cfg = safeCfg(metric.config)
                    val sat = when (metric.inputType) {
                        Metric.InputType.NUMERIC, Metric.InputType.INTEGER -> {
                            val goalValue = cfg.optDouble("goalValue", Double.NaN)
                            if (goalValue.isNaN()) false else {
                                val dir       = cfg.optString("goalDirection", "over")
                                val checkMode = cfg.optString("goalCheckMode", "latest")
                                val value     = if (checkMode == "total") periodTotals[metric.id] ?: 0.0
                                               else latestEntries[metric.id]?.let {
                                                   it.valueNumeric ?: it.valueInt?.toDouble()
                                               } ?: Double.NaN
                                if (value.isNaN()) false
                                else if (dir == "over") value >= goalValue else value <= goalValue
                            }
                        }
                        Metric.InputType.STRING, Metric.InputType.MULTIPLE_CHOICE -> {
                            val required = cfg.optInt("satisfactionCount", 0)
                            required > 0 && (periodCounts[metric.id] ?: 0) >= required
                        }
                        Metric.InputType.BOOLEAN -> latestEntries[metric.id]?.valueBool == true
                        else -> false
                    }
                    metric.id to sat
                }

                val panelCfg           = safeCfg(pwm.panel.displayConfig)
                val compoundMode       = panelCfg.optString("satisfactionMode", "all")
                val satisfiedCount     = metricSatisfied.values.count { it }
                val total              = pwm.metrics.size
                val compoundSatisfied  = when {
                    total == 0      -> false
                    compoundMode == "any"  -> satisfiedCount >= 1
                    compoundMode == "all"  -> satisfiedCount == total
                    compoundMode.startsWith("proportion:") -> {
                        val threshold = compoundMode.removePrefix("proportion:").toDoubleOrNull() ?: 0.5
                        satisfiedCount.toDouble() / total >= threshold
                    }
                    else            -> satisfiedCount == total  // default: all
                }

                pwm.copy(
                    latestEntries    = latestEntries,
                    periodTotals     = periodTotals,
                    periodCounts     = periodCounts,
                    compoundSatisfied = compoundSatisfied,
                )
            }
        }

    // ── BOOLEAN stateMode ─────────────────────────────────────────────────────

    private fun applyStateMode(entry: MetricEntry?, config: String?, now: Long): MetricEntry? {
        if (entry == null) return null
        val cfg       = safeCfg(config)
        val stateMode = cfg.optString("stateMode", "timestamped")
        return when (stateMode) {
            "daily-reset" -> {
                val anchor = cfg.optString("periodResetAnchor", "00:00")
                val resetMs = todayAnchorMs(anchor, now)
                if (entry.timestamp < resetMs) null else entry
            }
            else -> entry   // "timestamped" and "persist-until-changed" → show as-is
        }
    }

    // ── Period window ─────────────────────────────────────────────────────────

    private fun periodWindowMs(cfg: JSONObject, now: Long): Long {
        return when (cfg.optString("periodMode", "rolling")) {
            "fixed" -> {
                val anchor = cfg.optString("periodResetAnchor", "00:00")
                val resetMs = todayAnchorMs(anchor, now)
                (now - resetMs).coerceAtLeast(1L)
            }
            else -> { // rolling
                val hours = cfg.optInt("periodHours", 24)
                hours.toLong() * 3_600_000L
            }
        }
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private fun safeCfg(config: String?): JSONObject =
        try { JSONObject(config ?: "{}") } catch (_: Exception) { JSONObject() }

    /**
     * Compute the most recent past occurrence of the given anchor.
     *
     * Formats supported:
     *  - "HH:mm"           — time-of-day anchor on the current calendar day
     *  - "DAY HH:mm"       — weekly anchor, e.g. "MON 00:00" — most recent past Monday at that time
     *    (DAY can be MON, TUE, WED, THU, FRI, SAT, SUN — case-insensitive)
     */
    private fun todayAnchorMs(anchor: String, now: Long): Long {
        return try {
            val trimmed = anchor.trim()
            val dayNames = mapOf(
                "MON" to Calendar.MONDAY, "TUE" to Calendar.TUESDAY,
                "WED" to Calendar.WEDNESDAY, "THU" to Calendar.THURSDAY,
                "FRI" to Calendar.FRIDAY, "SAT" to Calendar.SATURDAY, "SUN" to Calendar.SUNDAY,
            )
            val parts   = trimmed.split(" ")
            val timePart: String
            val weekdayTarget: Int?

            if (parts.size == 2) {
                // "DAY HH:mm" format
                weekdayTarget = dayNames[parts[0].uppercase()]
                timePart      = parts[1]
            } else {
                // "HH:mm" format
                weekdayTarget = null
                timePart      = trimmed
            }

            val timeParts = timePart.split(":")
            val hour  = timeParts[0].trim().toInt()
            val min   = if (timeParts.size > 1) timeParts[1].trim().toInt() else 0

            if (weekdayTarget != null) {
                // Find the most recent past occurrence of weekdayTarget at hour:min
                val cal = Calendar.getInstance().apply { timeInMillis = now }
                cal.set(Calendar.HOUR_OF_DAY, hour)
                cal.set(Calendar.MINUTE, min)
                cal.set(Calendar.SECOND, 0)
                cal.set(Calendar.MILLISECOND, 0)
                // Step back days until we reach the right weekday at or before now
                repeat(8) {
                    if (cal.get(Calendar.DAY_OF_WEEK) != weekdayTarget || cal.timeInMillis > now) {
                        cal.add(Calendar.DAY_OF_MONTH, -1)
                    }
                }
                cal.timeInMillis
            } else {
                // Daily "HH:mm" anchor
                val cal = Calendar.getInstance().apply {
                    timeInMillis = now
                    set(Calendar.HOUR_OF_DAY, hour)
                    set(Calendar.MINUTE, min)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                val ms = cal.timeInMillis
                if (ms > now) ms - 86_400_000L else ms
            }
        } catch (_: Exception) {
            // Fallback: midnight today
            Calendar.getInstance().apply {
                timeInMillis = now
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
        }
    }
}
