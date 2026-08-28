package com.eumeter.ui.data

import com.eumeter.ui.model.PanelEntry
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.time.periodAnchorMs
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * One metric's history, bucketed — "what does this actually look like?"
 *
 * All pure arithmetic over entries, which is why it is here rather than in a
 * screen: the two platforms should not each decide what "by week" means. The
 * period grouping in particular calls the SAME anchor function the reset
 * engine uses, so a data view and a reset boundary can never disagree about
 * where a period starts.
 */

enum class DataGrouping(val label: String) {
    RAW("Each entry"),
    PERIOD("By period"),
    DAY("By day"),
    WEEK("By week"),
    MONTH("By month"),
}

enum class DataAgg(val label: String) {
    SUM("Sum"), AVG("Avg"), LAST("Last"), MIN("Min"), MAX("Max")
}

/** One group of entries and what they hold. */
data class DataBucket(
    val startMs: Long,
    val label: String,
    /** Numeric values in the bucket; empty for text metrics. */
    val values: List<Double>,
    val count: Int,
    /** BOOLEAN "yes" entries in the bucket. */
    val yesCount: Int,
)

/**
 * The metric's own period configuration — the EXACT anchors the reset engine
 * uses. Custom times ("06:00"), weekday anchors ("MON,THU 06:00") and
 * day-of-month anchors ("1,15 06:00") all bucket precisely; rolling windows
 * bucket by their exact width.
 */
data class MetricPeriodInfo(
    /** "fixed" | "rolling" | "none" */
    val resetMode: String,
    val anchor: String?,
    val rollingWindowMs: Long?,
) {
    val hasPeriod: Boolean get() = resetMode == "fixed" || resetMode == "rolling"

    /** Human description of the split rule — so the timing is never opaque. */
    fun describe(): String? = when {
        resetMode == "fixed" && anchor != null -> "periods split at $anchor"
        resetMode == "rolling" && rollingWindowMs != null ->
            "rolling ${formatSpan(rollingWindowMs)} windows"
        else -> null
    }
}

/** Read a metric's period configuration out of its config JSON. */
fun periodInfoOf(config: String?): MetricPeriodInfo {
    val cfg = runCatching { org.json.JSONObject(config ?: "{}") }
        .getOrDefault(org.json.JSONObject())
    val mode = cfg.optString("resetMode", "none").ifBlank { "none" }
    val hours = if (cfg.has("periodHours")) cfg.optDouble("periodHours") else null
    return MetricPeriodInfo(
        resetMode = mode,
        anchor = cfg.optString("periodResetAnchor", "").ifBlank { null },
        rollingWindowMs = hours?.let { (it * 3_600_000.0).toLong() },
    )
}

/** The bucket [ts] belongs to, under [grouping]. */
private fun bucketStart(
    ts: Long,
    grouping: DataGrouping,
    dayOffsetMs: Long,
    weekStartDay: Int,
    period: MetricPeriodInfo,
): Long {
    if (grouping == DataGrouping.PERIOD) {
        // The metric's OWN periods, via the same function the reset engine
        // calls — so the two can never disagree about a boundary.
        period.anchor?.let { return periodAnchorMs(it, ts) }
        period.rollingWindowMs?.takeIf { it > 0 }?.let { w ->
            return ((ts - dayOffsetMs).floorDiv(w)) * w + dayOffsetMs
        }
    }
    // Day/week/month use the GLOBAL calendar, so any two metrics' "by day"
    // are directly comparable. A metric's own anchors live only in "by period".
    val cal = Calendar.getInstance().apply {
        timeInMillis = ts - dayOffsetMs
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    when (grouping) {
        DataGrouping.WEEK -> {
            cal.set(Calendar.DAY_OF_WEEK, weekStartDay)
            if (cal.timeInMillis > ts - dayOffsetMs) cal.add(Calendar.DAY_OF_MONTH, -7)
        }
        DataGrouping.MONTH -> cal.set(Calendar.DAY_OF_MONTH, 1)
        else -> Unit
    }
    return cal.timeInMillis + dayOffsetMs
}

/**
 * Group [entries] for display. RAW returns nothing — each entry is shown as
 * itself rather than bucketed.
 */
fun buildBuckets(
    entries: List<PanelEntry>,
    grouping: DataGrouping,
    dayOffsetMs: Long = 0L,
    weekStartDay: Int = Calendar.MONDAY,
    period: MetricPeriodInfo = MetricPeriodInfo("none", null, null),
): List<DataBucket> {
    if (grouping == DataGrouping.RAW) return emptyList()
    val subDaily = grouping == DataGrouping.PERIOD &&
        (period.rollingWindowMs ?: Long.MAX_VALUE) < 24 * 3_600_000L
    val fmt = SimpleDateFormat(
        when {
            subDaily -> "MMM d HH:mm"
            grouping == DataGrouping.MONTH -> "MMM yyyy"
            else -> "MMM d"
        },
        Locale.getDefault(),
    )
    return entries
        .groupBy { entry ->
            // Calendar groupings honour the day the USER experienced: shift by
            // the recorded offset so travelling never re-files history under
            // the wrong day. Period grouping stays absolute, because it must
            // match the reset engine's actual boundaries.
            val ts = when (grouping) {
                DataGrouping.DAY, DataGrouping.WEEK, DataGrouping.MONTH ->
                    recordedLocalShift(entry.timestamp, entry.tzOffsetMin)
                else -> entry.timestamp
            }
            bucketStart(ts, grouping, dayOffsetMs, weekStartDay, period)
        }
        .map { (start, es) ->
            DataBucket(
                startMs = start,
                label = fmt.format(Date(start)),
                values = es.mapNotNull { it.valueNumeric ?: it.valueInt?.toDouble() },
                count = es.size,
                yesCount = es.count { it.valueBool == true },
            )
        }
        .sortedBy { it.startMs }
}

/**
 * Shift a timestamp so it falls on the day the user actually experienced.
 *
 * An entry made at 23:00 in Tokyo stays on that Tokyo day when read back in
 * London, rather than jumping to the day before. Without this, travelling
 * silently re-files history.
 */
fun recordedLocalShift(ts: Long, recordedOffsetMin: Int?): Long {
    if (recordedOffsetMin == null) return ts
    val hereOffsetMin = Calendar.getInstance().let {
        it.timeInMillis = ts
        (it.get(Calendar.ZONE_OFFSET) + it.get(Calendar.DST_OFFSET)) / 60_000
    }
    return ts + (recordedOffsetMin - hereOffsetMin) * 60_000L
}

/** One number for a bucket, under [agg]. Null when there is nothing numeric. */
fun aggregate(bucket: DataBucket, agg: DataAgg): Double? {
    if (bucket.values.isEmpty()) return null
    return when (agg) {
        DataAgg.SUM -> bucket.values.sum()
        DataAgg.AVG -> bucket.values.average()
        DataAgg.LAST -> bucket.values.last()
        DataAgg.MIN -> bucket.values.min()
        DataAgg.MAX -> bucket.values.max()
    }
}

/** Headline figures for a metric's whole history, as the data view shows them. */
data class DataSummary(
    val entryCount: Int,
    val total: Double?,
    val average: Double?,
    val min: Double?,
    val max: Double?,
    val yesCount: Int,
    val firstAt: Long?,
    val lastAt: Long?,
)

fun summarise(entries: List<PanelEntry>): DataSummary {
    val values = entries.mapNotNull { it.valueNumeric ?: it.valueInt?.toDouble() }
    return DataSummary(
        entryCount = entries.size,
        total = values.takeIf { it.isNotEmpty() }?.sum(),
        average = values.takeIf { it.isNotEmpty() }?.average(),
        min = values.minOrNull(),
        max = values.maxOrNull(),
        yesCount = entries.count { it.valueBool == true },
        firstAt = entries.minOfOrNull { it.timestamp },
        lastAt = entries.maxOfOrNull { it.timestamp },
    )
}

// ── Formatting ──────────────────────────────────────────────────────────────

/** Duration-family metrics store seconds, so they read as durations. */
fun isDurationLike(type: PanelInputType): Boolean =
    type == PanelInputType.DURATION || type == PanelInputType.ALARM

fun trimNum(d: Double): String =
    if (d == d.roundToLong().toDouble() && abs(d) < 1e15) d.roundToLong().toString()
    else String.format(Locale.US, "%.2f", d)

fun formatMetricValue(d: Double, duration: Boolean): String =
    if (duration) formatDurationSecs(d.roundToLong()) else trimNum(d)

/** Seconds as a duration: 90 → "1m 30s", 3700 → "1h 1m". */
fun formatDurationSecs(secs: Long): String {
    val s = secs.coerceAtLeast(0L)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return when {
        h > 0 -> "${h}h ${m}m"
        m > 0 -> "${m}m ${sec}s"
        else -> "${sec}s"
    }
}

/** A span of milliseconds, in the largest unit that reads cleanly. */
fun formatSpan(ms: Long): String {
    val mins = ms / 60_000L
    return when {
        mins % (60 * 24) == 0L && mins >= 60 * 24 -> "${mins / (60 * 24)}d"
        mins % 60 == 0L && mins >= 60 -> "${mins / 60}h"
        else -> "${mins}m"
    }
}
