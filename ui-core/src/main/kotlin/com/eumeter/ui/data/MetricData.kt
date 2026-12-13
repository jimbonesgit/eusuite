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

/**
 * One period (a day, a week, a month, one of the metric's own periods) and what it holds.
 *
 * EVERY PERIOD FROM THE FIRST ENTRY TO NOW IS ONE OF THESE, logged in or not
 * (James, 2026-12-07: a yes/no that had stood at "no" untouched for over a
 * month read "115/124 periods with a yes"; the month of no was simply not
 * there, because a period used to exist only where an entry fell). Two
 * readings follow from that, and a view must take the one its metric is:
 *  - an EVENT metric (each entry something that happened): a period with no
 *    entry is a period in which it did not happen. [count] 0, [yesCount] 0,
 *    a sum of 0.
 *  - a STATE metric (a value that holds until changed): a period with no
 *    entry is a period the last value stood through. [stood] says which
 *    entries' values stood in the period and for how long, the one carried in
 *    from before the period included.
 */
data class DataBucket(
    val startMs: Long,
    val label: String,
    /** Numeric values LOGGED in the bucket; empty for text metrics. */
    val values: List<Double>,
    /** Entries LOGGED in the bucket. */
    val count: Int,
    /** BOOLEAN "yes" entries LOGGED in the bucket. */
    val yesCount: Int,
    /** Where the period ends: the next one's start; for the period now running, now. */
    val endMs: Long = startMs,
    /** What stood in the period, oldest first (state metrics read this; see the class comment). */
    val stood: List<Stood> = emptyList(),
    /** The newest period, still running: its figures are figures so far. */
    val running: Boolean = false,
)

/** A stretch of one period through which [entry]'s value stood. */
data class Stood(
    val entry: PanelEntry,
    val fromMs: Long,
    val toMs: Long,
    /** The entry was logged before this period and its value carried into it. */
    val carried: Boolean,
) {
    val ms: Long get() = (toMs - fromMs).coerceAtLeast(0L)
}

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
    now: Long,
): Long {
    if (grouping == DataGrouping.PERIOD) {
        // The metric's OWN periods, via the same function the reset engine
        // calls — so the two can never disagree about a boundary.
        period.anchor?.let { return periodAnchorMs(it, ts) }
        // A ROLLING WINDOW HAS NO FIXED EDGES: what the metric holds is "the last N hours", counted back from now
        // (PeriodStart.rolling). So its periods are that window and the ones before it, end to end back from now.
        // They used to be cut on a grid from 1970 UTC, which split a "24 h" metric at an hour of the day that
        // meant nothing where the person lives and matched no figure the tile ever showed (audit, 2026-12-07).
        period.rollingWindowMs?.takeIf { it > 0 }?.let { w ->
            return now + 1 - ((now - ts).floorDiv(w) + 1) * w
        }
    }
    // Day/week/month use the GLOBAL calendar, so any two metrics' "by day"
    // are directly comparable. A metric's own anchors live only in "by period".
    // The day turns at the day-change time ON THE CLOCK (recordDayStart): it was taken off and put back as a
    // count of milliseconds, an hour out on the days the clocks change (2026-12-08).
    val cal = com.eumeter.ui.time.recordDayStart(ts, dayOffsetMs)
    when (grouping) {
        DataGrouping.WEEK -> {
            val day = cal.timeInMillis
            cal.set(Calendar.DAY_OF_WEEK, weekStartDay)
            if (cal.timeInMillis > day) cal.add(Calendar.DAY_OF_MONTH, -7)
        }
        DataGrouping.MONTH -> cal.set(Calendar.DAY_OF_MONTH, 1)
        else -> Unit
    }
    return cal.timeInMillis
}

/** The start of the period after the one starting at [start] (the same rules as [bucketStart]). */
private fun nextBucketStart(
    start: Long,
    grouping: DataGrouping,
    dayOffsetMs: Long,
    period: MetricPeriodInfo,
): Long {
    if (grouping == DataGrouping.PERIOD) {
        period.anchor?.let { a -> com.eumeter.ui.time.nextAnchorMs(a, start)?.let { return it } }
        period.rollingWindowMs?.takeIf { it > 0 }?.let { return start + it }
    }
    // A period starts at the day-change time on the clock, and so does the next: stepped by the calendar from there.
    val cal = Calendar.getInstance().apply { timeInMillis = start }
    when (grouping) {
        DataGrouping.WEEK -> cal.add(Calendar.DAY_OF_MONTH, 7)
        DataGrouping.MONTH -> cal.add(Calendar.MONTH, 1)
        else -> cal.add(Calendar.DAY_OF_MONTH, 1)
    }
    return cal.timeInMillis
}

/** No history is cut into more periods than this (a rolling window of minutes over years); older ones are then left as logged. */
private const val MAX_PERIODS = 20_000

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
    now: Long = System.currentTimeMillis(),
): List<DataBucket> = bucketEntries(entries, grouping, dayOffsetMs, weekStartDay, period, now).map { it.bucket }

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
    now: Long = System.currentTimeMillis(),
): List<BucketEntries> {
    if (grouping == DataGrouping.RAW || entries.isEmpty()) return emptyList()
    // A rolling window starts at whatever time of day it starts, so its label says the time.
    val timed = grouping == DataGrouping.PERIOD && period.anchor == null && (period.rollingWindowMs ?: 0L) > 0L
    // "Mar 3" names two days once the history is longer than a year: then the year is said.
    val years = Calendar.getInstance().run {
        timeInMillis = entries.minOf { it.timestamp }; val a = get(Calendar.YEAR)
        timeInMillis = maxOf(now, entries.maxOf { it.timestamp }); get(Calendar.YEAR) != a
    }
    val fmt = SimpleDateFormat(
        when {
            timed -> com.eumeter.look.EuClock.pattern(if (years) "MMM d yyyy HH:mm" else "MMM d HH:mm", if (years) "MMM d yyyy" else "MMM d")
            grouping == DataGrouping.MONTH -> "MMM yyyy"
            years -> "MMM d yyyy"
            else -> "MMM d"
        },
        Locale.getDefault(),
    )
    // Calendar groupings honour the day the USER experienced: shift by
    // the recorded offset so travelling never re-files history under
    // the wrong day. A FIXED period ("resets at 04:00") is a time on
    // that same clock (PeriodStart), so "by period" shifts too — the
    // reset engine judges membership by the entry's recorded clock,
    // and this must agree with it. Only a rolling window is elapsed
    // time and stays absolute.
    fun placed(entry: PanelEntry): Long = when {
        grouping == DataGrouping.DAY || grouping == DataGrouping.WEEK || grouping == DataGrouping.MONTH ->
            recordedLocalShift(entry.timestamp, entry.tzOffsetMin)
        grouping == DataGrouping.PERIOD && period.anchor != null ->
            recordedLocalShift(entry.timestamp, entry.tzOffsetMin)
        else -> entry.timestamp
    }
    // Oldest first, whatever order the caller holds its entries in: both hosts
    // hand them over NEWEST first, and "Last" read the last of that list, which
    // was the period's OLDEST entry (found 2026-12-06 while writing what "Last" means).
    val ordered = entries.sortedBy { it.timestamp }
    val at = ordered.map(::placed)
    val logged: Map<Long, List<PanelEntry>> = ordered.indices
        .groupBy({ bucketStart(at[it], grouping, dayOffsetMs, weekStartDay, period, now) }, { ordered[it] })

    // Every period from the first entry's to the one now running, logged in or not.
    val starts = sortedSetOf<Long>().apply { addAll(logged.keys) }
    val last = maxOf(starts.last(), bucketStart(now, grouping, dayOffsetMs, weekStartDay, period, now))
    var s = starts.first()
    var made = 0
    while (s < last && made < MAX_PERIODS) {
        val next = nextBucketStart(s, grouping, dayOffsetMs, period)
        if (next <= s) break
        // the walk and the filing must name the same periods: a step is taken as the filing would file it
        s = bucketStart(next, grouping, dayOffsetMs, weekStartDay, period, now).let { if (it > s) it else next }
        starts.add(s)
        made++
    }
    val order = starts.toList()

    // What stood where: each entry's value from its own moment to the next entry's, the newest up to now.
    // A reset clears it sooner ([standsUntil]): from the reset to the next entry nothing stands.
    val until = ordered.indices.map { i ->
        minOf(if (i < ordered.lastIndex) maxOf(at[i + 1], at[i]) else maxOf(now, at[i]), standsUntil(at[i], period))
    }
    var from = 0   // the first entry that can still stand in the period being made
    return order.mapIndexed { n, start ->
        val end = if (n < order.lastIndex) order[n + 1] else maxOf(now, start)
        val es = logged[start].orEmpty()
        while (from < ordered.lastIndex && until[from] <= start) from++
        val stood = ArrayList<Stood>()
        var i = from
        while (i < ordered.size && at[i] < end) {
            val a = maxOf(at[i], start)
            val b = minOf(until[i], end)
            if (b > a || (at[i] >= start && i == ordered.lastIndex)) stood += Stood(ordered[i], a, maxOf(a, b), carried = at[i] < start)
            i++
        }
        BucketEntries(
            DataBucket(
                startMs = start,
                label = fmt.format(Date(start)),
                values = es.mapNotNull { it.valueNumeric ?: it.valueInt?.toDouble() },
                count = es.size,
                yesCount = es.count { it.valueBool == true },
                endMs = end,
                stood = stood,
                running = n == order.lastIndex,
            ),
            es,
        )
    }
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

/**
 * WHETHER A METRIC'S HISTORY IS READ AS THINGS THAT HAPPENED. The metric's
 * own semantics say, with one correction: a length of time (a session, a
 * stretch of screen on) is something that happened whatever its "accumulate"
 * switch says. The phone-use metrics are made with that switch off, which the
 * semantics rule reads as "a value that holds", and a 12-minute stretch would
 * be weighed as a level that stood until the next stretch (audit, 2026-12-07).
 */
fun readsAsEvents(semantics: String, duration: Boolean): Boolean = semantics == "event" || duration

/** Duration-family metrics store seconds, so they read as durations. */
fun isDurationLike(type: PanelInputType): Boolean =
    type == PanelInputType.DURATION || type == PanelInputType.ALARM || type == PanelInputType.TIMER

fun trimNum(d: Double): String =
    if (d == d.roundToLong().toDouble() && abs(d) < 1e15) d.roundToLong().toString()
    // two decimals, and never a nought for what is not nought (0.004 read "0.00": 2026-12-08)
    else String.format(Locale.US, "%.2f", d).let { if (abs(d) < 0.005) shownNumber(d) else it }

/**
 * A NUMBER AS A TILE SHOWS IT: the number itself. The tiles rounded to one
 * decimal, so 0.04 read "0.0" and 72.45 read "72.5": a value was shown as a
 * different value (2026-12-08). Now the decimals it has, up to [decimals] (4
 * by default: past that is the arithmetic's own dust, 0.1 + 0.2 and a typed
 * figure kept as a float), trailing noughts dropped; and a value that is not
 * nought is never printed as nought: one too small for [decimals] keeps its
 * first two figures (0.000012).
 *
 * A metric's config has no precision of its own: `allowDecimals` decides
 * whether decimals can be ENTERED, and a whole value prints whole here
 * whatever it says.
 */
fun shownNumber(v: Double, decimals: Int = 4): String {
    if (v.isNaN() || v.isInfinite()) return v.toString()
    if (v == v.roundToLong().toDouble() && abs(v) < 1e15) return v.roundToLong().toString()
    val exact = java.math.BigDecimal(v)
    val cut = exact.setScale(decimals, java.math.RoundingMode.HALF_UP)
    val shown = if (cut.signum() == 0) exact.round(java.math.MathContext(2)) else cut
    return shown.stripTrailingZeros().toPlainString()
}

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

/**
 * ONE MEASURED LENGTH, TO THE SECOND: 3723 → "1h 2m 3s" (2026-12-13). [formatDurationSecs] drops the seconds
 * past an hour, which is right for a sum or an average and wrong for one run, one lap or one ring's answer
 * time: the record holds that length to the second and the page showed a rounder one. Seconds that are
 * nought are not written ("1h 2m"), so a whole length reads as it always did.
 */
fun formatExactSecs(secs: Long): String {
    val s = secs.coerceAtLeast(0L)
    val h = s / 3600
    val sec = s % 60
    return if (h > 0 && sec > 0) "${h}h ${(s % 3600) / 60}m ${sec}s" else formatDurationSecs(s)
}

/** One entry's own value: a length to the second ([formatExactSecs]), any other number as [formatMetricValue] writes it. */
fun formatEntryValue(d: Double, duration: Boolean): String =
    if (duration) formatExactSecs(d.roundToLong()) else trimNum(d)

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
    /** A yes/no goal that names the answer to be at ("be yes" / "be no"). */
    val answer: Boolean? = null,
)

/**
 * THE GOAL A VIEW MAY JUDGE BY. A goal is set for the metric's OWN period
 * ("3 a week", "at most 2 before the reset"). Judging each calendar day, week
 * or month against it marks a weekly 3 "not met" on every single day, so for
 * a metric of things that happen the goal is judged only where a bar IS that
 * period: By period. A value that holds is different: its goal is about the
 * value itself, true or not at every moment, whatever the bars are cut by.
 * Null: this view shows the figures and judges nothing.
 */
fun goalJudgedIn(goal: GoalInfo?, isEvent: Boolean, grouping: DataGrouping, period: MetricPeriodInfo): GoalInfo? = when {
    goal == null -> null
    !isEvent || grouping == DataGrouping.RAW -> goal
    grouping == DataGrouping.PERIOD && period.hasPeriod -> goal
    else -> null
}

/** Said under a view that shows a goal it does not judge ([goalJudgedIn]); null when it judges it or there is none. */
fun goalNotJudgedNote(goal: GoalInfo?, judged: GoalInfo?, period: MetricPeriodInfo): String? = when {
    goal == null || judged != null || (goal.threshold == null && goal.countTarget == null) -> null
    period.hasPeriod -> "the goal (${goal.summary}) is for this metric's own period, so it is not judged against these: By period judges it"
    else -> "the goal (${goal.summary}) is for the metric as a whole, which has no period of its own, so it is not judged against these"
}

/** The phone's parseGoal. */
fun goalInfoOf(config: String?): GoalInfo? {
    val cfg = runCatching { org.json.JSONObject(config ?: "{}") }
        .getOrDefault(org.json.JSONObject())
    // a yes/no target is kept as true/false under the same key; it was read as a number, found none, and the goal vanished
    (cfg.opt("goalValue") as? Boolean)?.let { return GoalInfo(summary = if (it) "be yes" else "be no", answer = it) }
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
fun <T> timeWeights(pairs: List<Pair<Long, T>>, now: Long = System.currentTimeMillis(), period: MetricPeriodInfo? = null): Map<T, Long> {
    if (pairs.isEmpty()) return emptyMap()
    val out = mutableMapOf<T, Long>()
    val held = holds(pairs.map { it.first }, now, period)
    pairs.forEachIndexed { i, p -> out[p.second] = (out[p.second] ?: 0L) + held[i] }
    return out
}

/**
 * How long each of [times] (in order) held: to the next one, the last to
 * [now]. The one rule [timeWeights] adds up, kept apart so the rows behind a
 * time-weighted figure can say how long each entry stood.
 */
fun holds(times: List<Long>, now: Long = System.currentTimeMillis(), period: MetricPeriodInfo? = null): List<Long> =
    times.indices.map { i -> (minOf(if (i < times.lastIndex) times[i + 1] else now, standsUntil(times[i], period)) - times[i]).coerceAtLeast(0L) }

/**
 * THE MOMENT A HELD VALUE STOPS STANDING BY ITSELF. A value that holds until
 * changed stands from its entry to the next entry; where the metric also
 * resets (a fixed time, or a rolling window), the reset clears it, and from
 * then until the next entry the metric has NO value: that time is neither
 * yes nor no, and belongs to no figure. Without a reset it stands for good.
 * Every time-weighted figure asks this one rule ([holds], [bucketEntries]).
 */
fun standsUntil(at: Long, period: MetricPeriodInfo?): Long = when {
    period == null -> Long.MAX_VALUE
    period.resetMode == "fixed" && !period.anchor.isNullOrBlank() -> com.eumeter.ui.time.nextAnchorMs(period.anchor, at) ?: Long.MAX_VALUE
    period.resetMode == "rolling" && (period.rollingWindowMs ?: 0L) > 0L -> at + period.rollingWindowMs!!
    else -> Long.MAX_VALUE
}

/**
 * A SHARE AS THE PAGES PRINT IT (2026-12-08, second pass): [part] of [total]
 * in whole percent, and never the wrong end of the scale. Two hours of "no"
 * in a year of "yes" rounded to "time no 0%" beside "time yes 100%", and the
 * rows behind the 0% were two hours long. Nought is said only of nothing and
 * 100% only of everything; what rounds to either without being it reads
 * "<1%" or ">99%".
 */
fun shareText(part: Double, total: Double): String {
    if (total <= 0.0 || part <= 0.0) return "0%"
    if (part >= total) return "100%"
    val p = Math.round(part * 100.0 / total)
    return when { p <= 0L -> "<1%"; p >= 100L -> ">99%"; else -> "$p%" }
}

fun shareText(part: Long, total: Long): String = shareText(part.toDouble(), total.toDouble())

/**
 * THE AVERAGE OF VALUES THAT HOLD, each (value, time it stood). Where no
 * time has gone by at all (one entry made this instant, or dated ahead) the
 * weights are all nought, and dividing by a floor of one millisecond gave an
 * average of 0 whatever the value was (2026-12-08, second pass): then it is
 * the plain average of the values. Null for none.
 */
fun timeWeightedAverage(stood: List<Pair<Double, Long>>): Double? {
    if (stood.isEmpty()) return null
    val total = stood.sumOf { it.second }
    return if (total > 0L) stood.sumOf { it.first * it.second.toDouble() } / total else stood.map { it.first }.average()
}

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
    /** Times it was due and never sounded (the phone was off, the signal never came): not rings, and not missed by the person. */
    val didNotRing: Int = 0,
)

fun alarmStatsOf(
    entries: List<PanelEntry>,
    zone: java.util.TimeZone = java.util.TimeZone.getDefault(),
): AlarmStats {
    val answered = entries.filter(::isAnsweredRing)
    val latencies = answered.mapNotNull(::ringLatencySecs)
    // On the clock each ring was answered on (an alarm turned off at 07:00 abroad is a 07:00, not this zone's hour).
    val offMinutes = answered.mapNotNull { e ->
        val lat = ringLatencySecs(e) ?: return@mapNotNull null
        val cal = Calendar.getInstance(zone).apply { timeInMillis = recordedLocalShift(e.timestamp + lat * 1000L, e.tzOffsetMin) }
        cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
    }
    // An alarm that never sounded was counted as a ring AND as one the person missed: neither is true.
    val silent = entries.count(::didNotRing)
    return AlarmStats(
        rings = entries.size - silent,
        answered = answered.size,
        missed = entries.size - silent - answered.size,
        didNotRing = silent,
        latencies = latencies,
        typicalOffMinuteOfDay = meanMinuteOfDay(offMinutes),
    )
}

/**
 * THE MIDDLE OF SOME TIMES OF DAY. A time of day goes round: 23:50 and 00:10
 * are twenty minutes apart and their middle is midnight, where adding the
 * minutes up and dividing says noon (what this did until 2026-12-07). Each
 * time is a point on the day's circle and the answer is the direction of
 * their sum. Null for none, and where they cancel out (06:00 and 18:00 have
 * no middle).
 */
fun meanMinuteOfDay(minutes: List<Int>): Int? {
    if (minutes.isEmpty()) return null
    val x = minutes.sumOf { kotlin.math.cos(it * 2 * Math.PI / 1440) }
    val y = minutes.sumOf { kotlin.math.sin(it * 2 * Math.PI / 1440) }
    if (kotlin.math.hypot(x, y) < 1e-6 * minutes.size) return null
    val m = Math.round(kotlin.math.atan2(y, x) * 1440 / (2 * Math.PI)).toInt()
    return ((m % 1440) + 1440) % 1440
}

/** A ring that was turned off (the rule [alarmStatsOf] counts "answered" by). */
fun isAnsweredRing(e: PanelEntry): Boolean =
    e.valueText == "off" || (e.valueText == null && (e.valueInt != null || e.valueNumeric != null))

/**
 * WHAT STOOD BETWEEN [from] AND [to] of a value that holds: each of [ordered]
 * (oldest first, the metric's own entries) from its moment to the next
 * entry's, the newest up to [now], ended sooner by the metric's reset
 * ([standsUntil]). The entry carried in from before [from] is the first.
 * The same rule [bucketEntries] cuts its periods by, for callers with
 * periods of their own (the log's grid).
 */
fun stoodBetween(ordered: List<PanelEntry>, from: Long, to: Long, now: Long, period: MetricPeriodInfo?): List<Stood> {
    val out = ArrayList<Stood>()
    for (i in ordered.indices) {
        val at = ordered[i].timestamp
        if (at >= to) break
        val until = minOf(if (i < ordered.lastIndex) ordered[i + 1].timestamp else maxOf(now, at), standsUntil(at, period))
        val a = maxOf(at, from)
        val b = minOf(until, to)
        if (b > a) out += Stood(ordered[i], a, b, carried = at < from)
    }
    return out
}

/** An entry for a time the alarm was due and never sounded. */
fun didNotRing(e: PanelEntry): Boolean = e.valueText == com.eumeter.ui.time.ClockConfig.DID_NOT_RING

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

/**
 * WHERE THE STANDING ANSWER BEGAN (James, 2026-12-07): the first entry of the
 * unbroken run of the newest answer, so "yes for / no for" counts from when
 * the answer last CHANGED. An entry that repeats the standing answer does not
 * restart it. [series] is oldest first; the index into it, or null when empty.
 */
fun <T> standingSince(series: List<T>, answer: (T) -> Boolean): Int? {
    if (series.isEmpty()) return null
    val now = answer(series.last())
    var i = series.lastIndex
    while (i > 0 && answer(series[i - 1]) == now) i--
    return i
}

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
