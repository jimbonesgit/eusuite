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

/**
 * Read a metric's period configuration out of its config JSON.
 *
 * [resetMode] overrides the raw `resetMode` key for callers that have
 * already resolved it for the metric's type (the phone's
 * effectiveResetMode) — the two must not disagree about whether a metric
 * has periods at all.
 */
fun periodInfoOf(config: String?, resetMode: String? = null): MetricPeriodInfo {
    val cfg = runCatching { org.json.JSONObject(config ?: "{}") }
        .getOrDefault(org.json.JSONObject())
    val mode = resetMode ?: cfg.optString("resetMode", "none").ifBlank { "none" }
    return MetricPeriodInfo(
        resetMode = mode,
        // Each field belongs to ONE mode. A fixed metric also carries a
        // periodHours (the goal window), so reading it as a rolling window
        // would bucket a fixed metric by a window it does not reset on.
        anchor = if (mode == "fixed") {
            cfg.optString("periodResetAnchor", "").ifBlank { null } ?: "04:00"
        } else null,
        rollingWindowMs = if (mode == "rolling") {
            (cfg.optDouble("periodHours", 24.0) * 3_600_000.0).toLong()
        } else null,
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
): List<DataBucket> = bucketEntries(entries, grouping, dayOffsetMs, weekStartDay, period).map { it.bucket }

/** A bucket and the very entries that were filed in it, oldest first. */
data class BucketEntries(val bucket: DataBucket, val entries: List<PanelEntry>)

/**
 * [buildBuckets] with each bucket's entries kept beside it: the one place
 * that files an entry in a bucket, so the rows behind a bar (DataBehind.kt)
 * are the rows the bar was worked out from.
 */
fun bucketEntries(
    entries: List<PanelEntry>,
    grouping: DataGrouping,
    dayOffsetMs: Long = 0L,
    weekStartDay: Int = Calendar.MONDAY,
    period: MetricPeriodInfo = MetricPeriodInfo("none", null, null),
): List<BucketEntries> {
    if (grouping == DataGrouping.RAW) return emptyList()
    val subDaily = grouping == DataGrouping.PERIOD &&
        (period.rollingWindowMs ?: Long.MAX_VALUE) < 24 * 3_600_000L
    val fmt = SimpleDateFormat(
        when {
            subDaily -> com.eumeter.look.EuClock.pattern("MMM d HH:mm", "MMM d")
            grouping == DataGrouping.MONTH -> "MMM yyyy"
            else -> "MMM d"
        },
        Locale.getDefault(),
    )
    return entries
        .groupBy { entry ->
            // Calendar groupings honour the day the USER experienced: shift by
            // the recorded offset so travelling never re-files history under
            // the wrong day. A FIXED period ("resets at 04:00") is a time on
            // that same clock (PeriodStart), so "by period" shifts too — the
            // reset engine judges membership by the entry's recorded clock,
            // and this must agree with it. Only a rolling window is elapsed
            // time and stays absolute.
            val ts = when {
                grouping == DataGrouping.DAY || grouping == DataGrouping.WEEK || grouping == DataGrouping.MONTH ->
                    recordedLocalShift(entry.timestamp, entry.tzOffsetMin)
                grouping == DataGrouping.PERIOD && period.anchor != null ->
                    recordedLocalShift(entry.timestamp, entry.tzOffsetMin)
                else -> entry.timestamp
            }
            bucketStart(ts, grouping, dayOffsetMs, weekStartDay, period)
        }
        .map { (start, unordered) ->
            // Oldest first inside the bucket, whatever order the caller holds
            // its entries in: both hosts hand them over NEWEST first, and
            // "Last" read the last of that list, which was the period's
            // OLDEST entry (found 2026-12-06 while writing what "Last" means).
            val es = unordered.sortedBy { it.timestamp }
            BucketEntries(
                DataBucket(
                    startMs = start,
                    label = fmt.format(Date(start)),
                    values = es.mapNotNull { it.valueNumeric ?: it.valueInt?.toDouble() },
                    count = es.size,
                    yesCount = es.count { it.valueBool == true },
                ),
                es,
            )
        }
        .sortedBy { it.bucket.startMs }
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
    type == PanelInputType.DURATION || type == PanelInputType.ALARM || type == PanelInputType.TIMER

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

// ── Analysis for the per-type data views ────────────────────────────────────
//
// The phone's MetricDataScreen answers each of these inline. They live here
// so the desktop's data view reaches the same numbers rather than computing
// its own — a metric's history must read the same on both.

/** Parsed goal context from a metric's config — display only, never gating. */
data class GoalInfo(
    val summary: String,
    val threshold: Double? = null,
    val over: Boolean = true,
    val countTarget: Int? = null,
)

/** The phone's parseGoal. */
fun goalInfoOf(config: String?): GoalInfo? {
    val cfg = runCatching { org.json.JSONObject(config ?: "{}") }
        .getOrDefault(org.json.JSONObject())
    cfg.optDouble("goalValue", Double.NaN).takeIf { !it.isNaN() }?.let { v ->
        val over = cfg.optString("goalDirection", "over") != "under"
        return GoalInfo(
            summary = (if (over) "≥ " else "≤ ") + trimNum(v),
            threshold = v,
            over = over,
        )
    }
    cfg.optInt("goalCount", -1).takeIf { it > 0 }?.let { c ->
        return GoalInfo(summary = "$c per period", countTarget = c)
    }
    cfg.optString("goalType").takeIf { it.startsWith("record-") }?.let {
        return GoalInfo(summary = "beat your record")
    }
    return null
}

/**
 * How long each value HELD, first entry → [now].
 *
 * A state metric's value persists until changed, so the honest average is
 * time-weighted: a week at 80 followed by one reading of 79 is not "79.5".
 */
fun <T> timeWeights(pairs: List<Pair<Long, T>>, now: Long = System.currentTimeMillis()): Map<T, Long> {
    if (pairs.isEmpty()) return emptyMap()
    val out = mutableMapOf<T, Long>()
    val held = holds(pairs.map { it.first }, now)
    pairs.forEachIndexed { i, p -> out[p.second] = (out[p.second] ?: 0L) + held[i] }
    return out
}

/**
 * How long each of [times] (in order) held: to the next one, the last to
 * [now]. The one rule [timeWeights] adds up, kept apart so the rows behind a
 * time-weighted figure can say how long each entry stood.
 */
fun holds(times: List<Long>, now: Long = System.currentTimeMillis()): List<Long> =
    times.indices.map { i -> ((if (i < times.lastIndex) times[i + 1] else now) - times[i]).coerceAtLeast(0L) }

/** "3d 4h" / "5h 12m" / "42m" — humanised span for state durations. */
fun formatStateSpan(ms: Long): String {
    val m = ms / 60_000
    return when {
        m >= 60 * 24 -> "${m / (60 * 24)}d ${(m % (60 * 24)) / 60}h"
        m >= 60 -> "${m / 60}h ${m % 60}m"
        else -> "${m}m"
    }
}

/** Entries that are real logging — resets and period summaries are machinery. */
fun List<PanelEntry>.loggedOnly(): List<PanelEntry> =
    filter { !it.isReset && !it.isSummary }.sortedBy { it.timestamp }

/** An alarm metric's history: rings, answers, misses, response latency. */
data class AlarmStats(
    val rings: Int,
    val answered: Int,
    val missed: Int,
    /** Seconds between ring and turn-off, per answered ring. */
    val latencies: List<Long>,
    /** Mean minute-of-day the alarm was actually turned off, if known. */
    val typicalOffMinuteOfDay: Int?,
)

fun alarmStatsOf(
    entries: List<PanelEntry>,
    zone: java.util.TimeZone = java.util.TimeZone.getDefault(),
): AlarmStats {
    val answered = entries.filter(::isAnsweredRing)
    val latencies = answered.mapNotNull(::ringLatencySecs)
    val offMinutes = answered.mapNotNull { e ->
        val lat = ringLatencySecs(e) ?: return@mapNotNull null
        val cal = Calendar.getInstance(zone).apply { timeInMillis = e.timestamp + lat * 1000L }
        cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
    }
    return AlarmStats(
        rings = entries.size,
        answered = answered.size,
        missed = entries.size - answered.size,
        latencies = latencies,
        typicalOffMinuteOfDay = offMinutes.takeIf { it.isNotEmpty() }?.average()?.toInt(),
    )
}

/** A ring that was turned off (the rule [alarmStatsOf] counts "answered" by). */
fun isAnsweredRing(e: PanelEntry): Boolean =
    e.valueText == "off" || (e.valueText == null && (e.valueInt != null || e.valueNumeric != null))

/** Seconds a ring rang before it was turned off, when the entry says. */
fun ringLatencySecs(e: PanelEntry): Long? = e.valueInt ?: e.valueNumeric?.toLong()

/** An entry's number, whichever column holds it. */
fun numberOf(e: PanelEntry): Double? = e.valueNumeric ?: e.valueInt?.toDouble()

// The entries each series below is read from, in time order. The series are
// these entries' (time, value) pairs and nothing else, so a figure worked out
// from a series and the rows shown behind it (DataBehind.kt) are the same rows.

/** The entries [numericSeries] reads. */
fun numericEntries(entries: List<PanelEntry>): List<PanelEntry> =
    entries.loggedOnly().filter { numberOf(it) != null }

/** The entries [booleanSeries] reads. */
fun booleanEntries(entries: List<PanelEntry>): List<PanelEntry> =
    entries.loggedOnly().filter { it.valueBool != null }

/** The entries [textSeries] reads. */
fun textEntries(entries: List<PanelEntry>): List<PanelEntry> =
    entries.loggedOnly().filter { !it.valueText.isNullOrBlank() }

/** A yes/no EVENT metric's answers, oldest first (each entry an answer of its own). */
fun eventBooleans(entries: List<PanelEntry>): List<PanelEntry> =
    entries.sortedBy { it.timestamp }.filter { it.valueBool != null }

/** Numeric values in time order, resets and summaries excluded. */
fun numericSeries(entries: List<PanelEntry>): List<Pair<Long, Double>> =
    numericEntries(entries).map { it.timestamp to numberOf(it)!! }

/** Boolean states in time order. */
fun booleanSeries(entries: List<PanelEntry>): List<Pair<Long, Boolean>> =
    booleanEntries(entries).map { it.timestamp to it.valueBool!! }

/** Text values in time order, blanks excluded. */
fun textSeries(entries: List<PanelEntry>): List<Pair<Long, String>> =
    textEntries(entries).map { it.timestamp to it.valueText!! }

/** A running total — each entry lifts the line by its own value. */
fun cumulative(values: List<Double>): List<Double> {
    var run = 0.0
    return values.map { run += it; run }
}

/** Text values by how often they were chosen, most frequent first. */
fun valueFrequencies(entries: List<PanelEntry>): List<Pair<String, Int>> =
    entries.mapNotNull { it.valueText?.takeIf { t -> t.isNotBlank() } }
        .groupingBy { it }.eachCount()
        .entries.sortedByDescending { it.value }
        .map { it.key to it.value }
