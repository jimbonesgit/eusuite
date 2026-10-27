package com.eumeter.app.domain.usecase

import android.content.Context
import android.os.Environment
import com.eumeter.app.data.local.dao.NoteDao
import com.eumeter.app.data.local.entity.NoteEntity
import com.eumeter.app.data.local.entity.NoteType
import com.eumeter.app.domain.effectiveResetMode
import com.eumeter.app.domain.model.Metric
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.domain.periodAnchorMs
import com.eumeter.app.domain.repository.MetricRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

/**
 * For each group of active metrics sharing the same fixed-period anchor, generates
 * one consolidated markdown report per completed period that does not yet have one.
 *
 * The report is stored in-app as a PERIOD_REPORT [NoteEntity] (visible in the log)
 * and also written to [getExternalFilesDir(DIRECTORY_DOCUMENTS)] as a .md file.
 *
 * Walk-back is capped at 100 periods or 2 years, same as [LogPeriodSummariesUseCase].
 */
class GeneratePeriodReportsUseCase @Inject constructor(
    private val metricRepository: MetricRepository,
    private val noteDao: NoteDao,
    @ApplicationContext private val context: Context,
) {

    suspend operator fun invoke() {
        val now = System.currentTimeMillis()
        val metrics = metricRepository.observeActive().first()
        val twoYearsAgo = now - 730L * 24 * 3_600_000L

        // Group metrics by their fixed-period anchor string
        val byAnchor: Map<String, List<Metric>> = metrics
            .mapNotNull { metric ->
                val cfg = try { JSONObject(metric.config ?: "{}") } catch (_: Exception) { return@mapNotNull null }
                if (effectiveResetMode(cfg, metric.inputType) != "fixed") return@mapNotNull null
                val anchor = cfg.optString("periodResetAnchor", "")
                if (anchor.isBlank()) return@mapNotNull null
                anchor to metric
            }
            .groupBy({ it.first }, { it.second })

        val headerFmt = SimpleDateFormat("EEE d MMM yyyy", Locale.getDefault())
        val fileFmt   = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        val genFmt    = SimpleDateFormat("EEE d MMM yyyy HH:mm", Locale.getDefault())

        for ((anchor, groupMetrics) in byAnchor) {
            // Lower bound: the period containing the earliest createdAt across this group.
            val groupFloor = groupMetrics.minOf { periodAnchorMs(anchor, it.createdAt) }

            var periodEnd = periodAnchorMs(anchor, now)
            var periodsChecked = 0

            while (periodEnd > twoYearsAgo && periodsChecked < 100) {
                val prevPeriodStart = periodAnchorMs(anchor, periodEnd - 1)
                if (prevPeriodStart >= periodEnd) break
                if (prevPeriodStart < groupFloor) break  // don't report before any metric in this group existed

                // Dedup: if a PERIOD_REPORT note already exists at this exact timestamp, all
                // older periods for this anchor are already covered — stop walking back.
                if (noteDao.countByTypeAndTimestamp(NoteType.PERIOD_REPORT.name, periodEnd - 1) > 0) break

                val reportText = buildReport(
                    metrics    = groupMetrics,
                    startMs    = prevPeriodStart,
                    endMs      = periodEnd - 1,
                    now        = now,
                    headerFmt  = headerFmt,
                    genFmt     = genFmt,
                )

                if (reportText != null) {
                    // Save in-app note
                    noteDao.insert(NoteEntity(
                        text         = reportText,
                        timestamp    = periodEnd - 1,
                        type         = NoteType.PERIOD_REPORT.name,
                        periodAnchor = anchor,
                    ))

                    // Write .md file (best-effort)
                    writeReportFile(reportText, anchor, prevPeriodStart, periodEnd - 1, fileFmt)
                }
                // If reportText is null (no entries), we still advance — no note created

                periodEnd = prevPeriodStart
                periodsChecked++
            }
        }
    }

    // ── Report builder ────────────────────────────────────────────────────────

    private suspend fun buildReport(
        metrics   : List<Metric>,
        startMs   : Long,
        endMs     : Long,
        now       : Long,
        headerFmt : SimpleDateFormat,
        genFmt    : SimpleDateFormat,
    ): String? {
        val entryFmt = SimpleDateFormat("EEE d MMM  h:mm a", Locale.getDefault())
        val sb = StringBuilder()
        sb.appendLine("# Period Report")
        sb.appendLine("${headerFmt.format(Date(startMs))} → ${headerFmt.format(Date(endMs))}")
        sb.appendLine()

        var hasAnyEntry = false

        for (metric in metrics.sortedBy { it.name }) {
            // WHAT WAS ENTERED, not what the clock did. The period's own
            // reset row sat in this list, so a metric nobody touched read
            // as "weight 0" or "1 entry" — a value that was never given,
            // an entry that was never made (Jim, 2026-10-18). Reset rows
            // are machinery; a metric with none of its own
            // entries in the period is simply not in the report.
            val allRows = metricRepository.getRawEntriesInRange(metric.id, startMs, endMs)
            // Reset rows are the clock's, not the person's. A BACKFILLED entry
            // is the person's own — added later for a past time — and counts.
            val rawEntries = allRows.filter { !it.isReset }
            val unitSuffix = metric.unit?.let { " ($it)" } ?: ""
            if (rawEntries.isEmpty()) {
                // SAID, NOT IMPLIED. A metric that had a period here but
                // nothing entered is named with "no entries" — the reader
                // must not be left to guess whether it was skipped or
                // whether its absence means a value (Jim: "there was
                // not a weight of 0"). A metric with no period here at
                // all has nothing to say and is not listed.
                if (allRows.any { it.isReset }) {
                    sb.appendLine("## ${metric.name}$unitSuffix")
                    sb.appendLine("_No entries this period._")
                    sb.appendLine()
                }
                continue
            }
            hasAnyEntry = true

            sb.appendLine("## ${metric.name}$unitSuffix")

            for (entry in rawEntries) {
                val timeStr  = entryFmt.format(Date(entry.timestamp))
                val valueStr = formatValue(entry)
                val noteStr  = entry.note?.takeIf { it.isNotBlank() }?.let { "  _(${it})_" } ?: ""
                sb.appendLine("- $timeStr · $valueStr$noteStr")
            }

            appendTotal(sb, metric, rawEntries)
            sb.appendLine()
        }

        if (!hasAnyEntry) return null

        sb.appendLine("---")
        sb.append("*Generated by Eumeter on ${genFmt.format(Date(now))}*")
        return sb.toString()
    }

    private fun formatValue(entry: MetricEntry): String = when {
        entry.valueNumeric != null -> "%.4g".format(entry.valueNumeric)
        entry.valueInt     != null -> entry.valueInt.toString()
        entry.valueBool    != null -> if (entry.valueBool) "yes" else "no"
        entry.valueText    != null -> entry.valueText
        else                       -> "—"
    }

    private fun appendTotal(sb: StringBuilder, metric: Metric, entries: List<MetricEntry>) {
        val unit = metric.unit?.let { " $it" } ?: ""
        when (metric.inputType) {
            Metric.InputType.NUMERIC -> {
                val total = entries.sumOf { it.valueNumeric ?: 0.0 }
                sb.appendLine("**Total: ${"%.4g".format(total)}$unit**")
            }
            Metric.InputType.INTEGER -> {
                val total = entries.sumOf { it.valueInt ?: 0L }
                sb.appendLine("**Total: $total$unit**")
            }
            Metric.InputType.BOOLEAN -> {
                val yes = entries.count { it.valueBool == true }
                sb.appendLine("**$yes / ${entries.size} yes**")
            }
            else -> sb.appendLine("**${entries.size} entries**")
        }
    }

    // ── File write ────────────────────────────────────────────────────────────

    private fun writeReportFile(
        text     : String,
        anchor   : String,
        startMs  : Long,
        endMs    : Long,
        fileFmt  : SimpleDateFormat,
    ) {
        try {
            val startDate   = fileFmt.format(Date(startMs))
            val endDate     = fileFmt.format(Date(endMs))
            val safeAnchor  = anchor.replace(Regex("[^A-Za-z0-9]"), "-")
            val filename    = "eumeter-$startDate-to-$endDate-$safeAnchor.md"
            val dir         = context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS)
                ?: context.filesDir
            File(dir, filename).writeText(text, Charsets.UTF_8)
        } catch (_: Exception) {
            // File write is best-effort; the in-app note is the primary record
        }
    }
}
