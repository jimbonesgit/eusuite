package com.eumeter.ui.data

import com.eumeter.ui.model.PanelEntry
import java.util.Calendar

/**
 * THE ENTRIES BEHIND A FIGURE on a metric's data page (James, 2026-12-06, of
 * eutime's data page and then "the other apps' data pages": "curious about
 * stuff it's saying and no way to get yet more info"). The pattern is
 * eutime's `core/Behind.kt`: every figure, bar, square and line of the page
 * opens what it is called, one sentence on how it was worked out, and the
 * very entries it was worked out from, newest first.
 *
 * Plain and tested (DataBehindTest): each choice below takes its entries
 * with the SAME functions the view draws from ([numericEntries],
 * [bucketEntries], [periodFigures], [holds], [alarmStatsOf]'s own rule…), so
 * the entries shown add up to, or are, the figure that was tapped.
 *
 * A view names what was tapped with a [DataFigure]; the host keeps that, not
 * the answer, and asks [dataBehind] again whenever its entries change, so an
 * entry edited from the list is at once the entry the list shows.
 */

// How much of a long history each drawing shows. The views draw by these and
// the sentences below say them, so the two cannot drift apart.
const val RUNNING_TOTAL_POINTS = 120
const val SERIES_POINTS = 90
const val BAR_PERIODS = 60
const val RECENT_ANSWERS = 30
const val BAND_STRETCHES = 80
const val TOP_VALUES = 8
/** The week drawing appears once there are this many entries to show a shape. */
const val WEEK_HOURS_FROM = 12

enum class FigureKind {
    ALARM_RINGS, ALARM_ANSWERED, ALARM_MISSED, ALARM_RESPONSE, ALARM_TYPICAL_OFF, ALARM_SILENT,
    EVENT_ENTRIES, EVENT_TOTAL, EVENT_LARGEST, EVENT_AVG, EVENT_RUNNING, EVENT_WEEK_HOUR,
    NUM_LATEST, NUM_AVG_OVER_TIME, NUM_MIN, NUM_MAX, NUM_MET, NUM_SERIES,
    /** The three bucketed views share these; what a period's figure is depends on the view ([periodFigures]). */
    BUCKET_PERIODS, BUCKET_PER_PERIOD, BUCKET_HIGHEST, BUCKET_MET, BUCKET_TOTAL, BUCKET_BAR,
    STATE_TIME_YES, STATE_TIME_NO, STATE_SWITCHES, STATE_CURRENT, STATE_STRETCH, STATE_ALL,
    BOOL_YES, BOOL_NO, BOOL_RATE, BOOL_RUN, BOOL_RECENT,
    SHARE_VALUE, SHARE_ALL,
    FREQ_VALUE, FREQ_MORE,
}

/** What was tapped. Only the fields its [kind] needs are read. */
data class DataFigure(
    val kind: FigureKind,
    /** BUCKET_BAR: the bucket's start. */
    val bucketStart: Long = 0L,
    /** SHARE_VALUE / FREQ_VALUE: the value. */
    val value: String = "",
    /** EVENT_WEEK_HOUR: Monday = 0, and the hour. */
    val day: Int = 0,
    val hour: Int = 0,
    /** STATE_STRETCH: which entry of the series, oldest = 0. */
    val index: Int = 0,
)

/** One entry behind a figure, with what the figure took from it where that is more than its value. */
data class BehindRow(
    val entry: PanelEntry,
    /** How long this entry's value held (time-weighted figures). */
    val heldMs: Long? = null,
    /** True for the newest entry of a held series: it is still holding. */
    val stillHolds: Boolean = false,
    /** The running total after this entry. */
    val running: Double? = null,
    /** Judged against the goal by itself. */
    val met: Boolean? = null,
    /** An alarm ring's turn-off moment: ring + response. */
    val offAtMs: Long? = null,
    /** What the figure took from this row, already in words (rows that are not metric entries: a session's phone use). */
    val extra: String? = null,
)

/** Entries that were read together: one period, or one value. A blank [label] is no grouping at all. */
data class BehindGroup(
    val label: String,
    /** The group's own figure in words ("sum 12", "3 yes of 5"). */
    val note: String,
    val value: Double?,
    val met: Boolean?,
    /** [met] in the page's words ("met goal", "has a yes"…). */
    val mark: String?,
    val rows: List<BehindRow>,
)

data class DataBehind(
    val title: String,
    /** How the figure was worked out, in a sentence or two. */
    val how: String,
    /** "N entries · total/avg as fits". */
    val tally: String,
    /** Newest first, and newest first inside each. */
    val groups: List<BehindGroup>,
    /** The tapped figure as a number, where it is one (durations in the unit the page holds them in). */
    val figure: Double? = null,
) {
    val rows: List<BehindRow> get() = groups.flatMap { it.rows }
}

/** Everything the page's figures are worked out from; what the two hosts hand the view. */
data class DataBehindInput(
    val view: DataView,
    /** The metric's logged entries (resets and summaries already left out), in any order. */
    val entries: List<PanelEntry>,
    val grouping: DataGrouping = DataGrouping.RAW,
    val agg: DataAgg = DataAgg.SUM,
    val goal: GoalInfo? = null,
    val duration: Boolean = false,
    val dayOffsetMs: Long = 0L,
    val weekStartDay: Int = Calendar.MONDAY,
    val period: MetricPeriodInfo = MetricPeriodInfo("none", null, null),
    val now: Long = System.currentTimeMillis(),
)

// ── What one period's bar stands for ─────────────────────────────────────────

/** One period of a bucketed view: its bar's height, whether it met the goal, and both in words. */
data class PeriodFigure(val bucket: DataBucket, val value: Double, val met: Boolean?, val note: String, val mark: String?)

/** The views that read a period as what STOOD in it (a value that holds until changed). */
fun DataView.isHeld(): Boolean =
    this == DataView.NUMERIC_STATE_BUCKETS || this == DataView.BOOLEAN_STATE_BUCKETS || this == DataView.VALUE_STATE_BUCKETS

/** The numbers that stood in a period, each with its time. */
fun numbersStood(b: DataBucket): List<Pair<Double, Long>> = b.stood.mapNotNull { st -> numberOf(st.entry)?.let { it to st.ms } }

/** A period's figure for a number that holds until changed: over the time each value stood in it. */
fun heldAggregate(b: DataBucket, agg: DataAgg): Double? {
    val segs = numbersStood(b)
    if (segs.isEmpty()) return null
    val total = segs.sumOf { it.second }
    return when (agg) {
        DataAgg.AVG -> if (total > 0) segs.sumOf { it.first * it.second } / total else segs.map { it.first }.average()
        DataAgg.LAST -> segs.last().first
        DataAgg.MIN -> segs.minOf { it.first }
        DataAgg.MAX -> segs.maxOf { it.first }
        // Adding up a value that holds says nothing about the value; it is the entries logged in the period, added.
        DataAgg.SUM -> b.values.sum()
    }
}

/** How long a yes/no that holds stood at yes in a period, and how long it stood at all. */
fun yesStood(b: DataBucket): Pair<Long, Long> {
    val segs = b.stood.filter { it.entry.valueBool != null }
    return segs.filter { it.entry.valueBool == true }.sumOf { it.ms } to segs.sumOf { it.ms }
}

/** The texts that stood in a period by the time each stood, longest first. */
fun textsStood(b: DataBucket): List<Pair<String, Long>> =
    b.stood.filter { !it.entry.valueText.isNullOrBlank() }.groupBy { it.entry.valueText!! }
        .map { (v, segs) -> v to segs.sumOf { it.ms } }.sortedByDescending { it.second }

/**
 * The periods a bucketed view draws, each with its bar. The bucketed views
 * draw from this and the entries behind them are chosen by it. EVERY period
 * from the first entry to now is here ([DataBucket]); what one is worth
 * depends on what the metric is:
 *
 * Each entry something that happened (event):
 *  - NUMERIC_BUCKETS: the chosen aggregate of the period's numbers. A period
 *    with nothing logged SUMS to 0 and is drawn so; it has no average, last,
 *    smallest or largest, and no bar under those.
 *  - BOOLEAN_BUCKETS: its yes entries; none logged is 0.
 *  - COUNT_BUCKETS: its entries; none logged is 0.
 *
 * A value that holds until changed (state), read from what stood in the period:
 *  - NUMERIC_STATE_BUCKETS: the average over the time each value stood, the
 *    value standing at its end, the smallest or largest that stood.
 *  - BOOLEAN_STATE_BUCKETS: the share of the period it stood at yes, in percent.
 *  - VALUE_STATE_BUCKETS: how many different values stood in it.
 */
fun periodFigures(view: DataView, buckets: List<DataBucket>, agg: DataAgg, goal: GoalInfo?, duration: Boolean): List<PeriodFigure> =
    buckets.mapIndexedNotNull { n, b ->
        // The newest period is still running: its figure is the figure SO FAR, and for a goal to reach, "not met" is not a verdict yet.
        figureOf(view, b, agg, goal, duration)?.let { f ->
            if (n == buckets.lastIndex && b.running) {
                // not a verdict while it can still change ([verdictIn]): reaching a goal, staying within one, having a yes
                val open = !verdictIn(view, f, agg, goal)
                f.copy(note = f.note + " · so far", mark = when {
                    open && f.mark == "not met" -> "not met yet"
                    open && f.mark == "met goal" -> "met so far"
                    open && f.mark == "no yes" -> "no yes yet"
                    view.isHeld() && f.met == false && f.mark == "not met" && goal?.over == true -> "not met yet"
                    else -> f.mark
                })
            } else f
        }
    }

/**
 * WHETHER A PERIOD'S VERDICT IS IN (2026-12-08, second pass). The period now
 * running was counted like a finished one: at eight in the morning today was
 * already one of the days that "did not meet the goal" (or, for a goal to
 * stay under, one that did), was a day "without a yes", and its few entries
 * so far pulled the per-period average down. A finished period's verdict is
 * in. The running one's is in only once it can no longer change: a goal to
 * reach that is reached (a sum or a count only grows), a goal to stay under
 * that is already passed, a yes that is there. Until then it is a bar marked
 * "so far" and is in neither side of "n of m". A value that HOLDS is judged
 * by what stood so far, as before.
 */
fun verdictIn(view: DataView, p: PeriodFigure, agg: DataAgg, goal: GoalInfo?): Boolean {
    if (!p.bucket.running || view.isHeld()) return true
    return when (view) {
        DataView.NUMERIC_BUCKETS -> {
            val g = goal ?: return true
            if (g.threshold == null) return true
            agg == DataAgg.SUM && (if (g.over) p.met == true else p.met == false)
        }
        DataView.BOOLEAN_BUCKETS, DataView.COUNT_BUCKETS -> p.met != false
        else -> true
    }
}

/** The periods "met goal n/m" and "periods with a yes n/m" count: those whose verdict is in ([verdictIn]). */
fun judgedPeriods(view: DataView, periods: List<PeriodFigure>, agg: DataAgg, goal: GoalInfo?): List<PeriodFigure> =
    periods.filter { verdictIn(view, it, agg, goal) }

/**
 * The periods the per-period average is taken over: for things that happen,
 * the finished ones (an unfinished period's sum is not yet a period's sum);
 * the running one alone where there is no other. A value that holds is read
 * over the time it stood, which a part period does not bend.
 */
fun averagedPeriods(view: DataView, periods: List<PeriodFigure>): List<PeriodFigure> =
    if (view.isHeld()) periods else periods.filterNot { it.bucket.running }.ifEmpty { periods }

/** Said under the bars when the running period was left out of a figure above them; null when none was. */
fun runningPeriodNote(view: DataView, periods: List<PeriodFigure>, agg: DataAgg, goal: GoalInfo?): String? {
    // only the numeric view prints a per-period average
    val avg = view == DataView.NUMERIC_BUCKETS && averagedPeriods(view, periods).size < periods.size
    val judged = judgedPeriods(view, periods, agg, goal).size < periods.size
    return when {
        avg && judged -> "the period now running is not finished: it is left out of the average, and of the count beside it until its answer can no longer change"
        avg -> "the period now running is not finished: it is left out of the average"
        judged -> "the period now running is not counted until its answer can no longer change"
        else -> null
    }
}

private fun figureOf(view: DataView, b: DataBucket, agg: DataAgg, goal: GoalInfo?, duration: Boolean): PeriodFigure? =
    run {
        when (view) {
            DataView.NUMERIC_BUCKETS -> (aggregate(b, agg) ?: if (agg == DataAgg.SUM) 0.0 else null)?.let { v ->
                val met = goal?.threshold?.let { t -> if (goal.over) v >= t else v <= t }
                PeriodFigure(b, v, met, if (b.count == 0) "nothing logged" else "${aggWord(agg)} ${formatMetricValue(v, duration)}", met?.let { if (it) "met goal" else "not met" })
            }
            DataView.NUMERIC_STATE_BUCKETS -> heldAggregate(b, agg)?.let { v ->
                val met = goal?.threshold?.let { t -> if (goal.over) v >= t else v <= t }
                PeriodFigure(b, v, met, "${heldAggWord(agg)} ${formatMetricValue(v, duration)}" + if (b.count == 0) " · no entry, the value stood" else "",
                    met?.let { if (it) "met goal" else "not met" })
            }
            DataView.BOOLEAN_BUCKETS -> {
                val target = goal?.countTarget
                val met = if (target != null) b.yesCount >= target else b.yesCount > 0
                PeriodFigure(b, b.yesCount.toDouble(), met, if (b.count == 0) "nothing logged" else "${b.yesCount} yes of ${b.count}",
                    if (target != null) (if (met) "met goal" else "not met") else (if (met) "has a yes" else "no yes"))
            }
            DataView.BOOLEAN_STATE_BUCKETS -> {
                val (yes, total) = yesStood(b)
                if (total <= 0L && b.stood.none { it.entry.valueBool != null }) return null
                val share = if (total > 0) yes * 100.0 / total else if (b.stood.last { it.entry.valueBool != null }.entry.valueBool == true) 100.0 else 0.0
                PeriodFigure(b, share, yes > 0 || share > 0,
                    when {
                        share >= 100.0 -> "yes throughout"
                        share <= 0.0 -> "no throughout"
                        else -> "yes ${formatStateSpan(yes)} of ${formatStateSpan(total)} · ${shareText(yes, total)}"
                    } + if (b.count == 0) " · no entry, the answer stood" else "",
                    when { share >= 100.0 -> "all yes"; share <= 0.0 -> "all no"; else -> "part yes" })
            }
            DataView.COUNT_BUCKETS -> {
                val met = goal?.countTarget?.let { t -> b.count >= t }
                PeriodFigure(b, b.count.toDouble(), met, if (b.count == 0) "nothing logged" else entriesWord(b.count), met?.let { if (it) "met goal" else "not met" })
            }
            DataView.VALUE_STATE_BUCKETS -> {
                val texts = textsStood(b)
                if (texts.isEmpty()) return null
                val total = texts.sumOf { it.second }.coerceAtLeast(1L)
                PeriodFigure(b, texts.size.toDouble(), null,
                    texts.take(3).joinToString(", ") { (v, ms) -> if (texts.size == 1) "$v throughout" else "$v ${shareText(ms, total)}" } +
                        (if (texts.size > 3) ", +${texts.size - 3} more" else "") + if (b.count == 0) " · no entry, the value stood" else "",
                    null)
            }
            else -> null
        }
    }

private fun heldAggWord(agg: DataAgg) = when (agg) {
    DataAgg.SUM -> "entries logged add up to"
    DataAgg.AVG -> "average over the time"
    DataAgg.LAST -> "at the end"
    DataAgg.MIN -> "lowest that stood"
    DataAgg.MAX -> "highest that stood"
}

private fun aggWord(agg: DataAgg) = when (agg) {
    DataAgg.SUM -> "sum"
    DataAgg.AVG -> "average"
    DataAgg.LAST -> "last"
    DataAgg.MIN -> "smallest"
    DataAgg.MAX -> "largest"
}

private fun entriesWord(n: Int) = if (n == 1) "1 entry" else "$n entries"
private fun periodsWord(n: Int) = if (n == 1) "1 period" else "$n periods"

/**
 * The hour of the week an entry falls in, Monday = 0: asked of the family's
 * week drawing itself (eu-look [com.eumeter.look.EuWeekHoursData]), so a
 * square and the entries behind it are filed by one rule.
 */
fun weekHourOf(e: PanelEntry): Pair<Int, Int> {
    val grid = com.eumeter.look.EuWeekHoursData.of(listOf(e.timestamp to 1.0)) { e.tzOffsetMin }
    for (d in 0 until 7) for (h in 0 until 24) if (grid[d][h] > 0.0) return d to h
    return 0 to 0
}

/** An entry's value as the data page writes it. */
fun entryValueText(e: PanelEntry, duration: Boolean, alarm: Boolean): String = when {
    alarm -> when {
        e.valueText == "missed" -> "missed"
        e.valueInt != null -> "off after " + formatDurationSecs(e.valueInt)
        else -> e.valueText.orEmpty()
    }
    e.valueNumeric != null -> formatMetricValue(e.valueNumeric, duration)
    e.valueInt != null -> if (duration) formatDurationSecs(e.valueInt) else e.valueInt.toString()
    e.valueBool != null -> if (e.valueBool) "yes" else "no"
    else -> e.valueText.orEmpty()
}

private val DAYS = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")

private fun newest(es: List<PanelEntry>): List<BehindRow> = es.sortedBy { it.timestamp }.asReversed().map { BehindRow(it) }

private fun flat(title: String, how: String, tally: String, rows: List<BehindRow>, figure: Double? = null) =
    DataBehind(title, how, tally, if (rows.isEmpty()) emptyList() else listOf(BehindGroup("", "", null, null, null, rows)), figure)

private fun nothing(title: String) = DataBehind(title, "There are no entries behind this any more.", entriesWord(0), emptyList())

/** The entries behind [figure], chosen as the view worked the figure out. */
fun dataBehind(figure: DataFigure, d: DataBehindInput): DataBehind = when (figure.kind) {
    FigureKind.ALARM_RINGS, FigureKind.ALARM_ANSWERED, FigureKind.ALARM_MISSED,
    FigureKind.ALARM_RESPONSE, FigureKind.ALARM_TYPICAL_OFF, FigureKind.ALARM_SILENT -> alarmBehind(figure, d)
    FigureKind.EVENT_ENTRIES, FigureKind.EVENT_TOTAL, FigureKind.EVENT_LARGEST, FigureKind.EVENT_AVG,
    FigureKind.EVENT_RUNNING, FigureKind.EVENT_WEEK_HOUR -> eventBehind(figure, d)
    FigureKind.NUM_LATEST, FigureKind.NUM_AVG_OVER_TIME, FigureKind.NUM_MIN, FigureKind.NUM_MAX,
    FigureKind.NUM_MET, FigureKind.NUM_SERIES -> numericBehind(figure, d)
    FigureKind.BUCKET_PERIODS, FigureKind.BUCKET_PER_PERIOD, FigureKind.BUCKET_HIGHEST, FigureKind.BUCKET_MET,
    FigureKind.BUCKET_TOTAL, FigureKind.BUCKET_BAR -> bucketBehind(figure, d)
    FigureKind.STATE_TIME_YES, FigureKind.STATE_TIME_NO, FigureKind.STATE_SWITCHES, FigureKind.STATE_CURRENT,
    FigureKind.STATE_STRETCH, FigureKind.STATE_ALL -> stateBehind(figure, d)
    FigureKind.BOOL_YES, FigureKind.BOOL_NO, FigureKind.BOOL_RATE, FigureKind.BOOL_RUN, FigureKind.BOOL_RECENT -> boolBehind(figure, d)
    FigureKind.SHARE_VALUE, FigureKind.SHARE_ALL -> shareBehind(figure, d)
    FigureKind.FREQ_VALUE, FigureKind.FREQ_MORE -> freqBehind(figure, d)
}

// ── Alarm ────────────────────────────────────────────────────────────────────

private fun alarmBehind(f: DataFigure, d: DataBehindInput): DataBehind {
    val silent = d.entries.filter(::didNotRing)
    val all = d.entries.filterNot(::didNotRing)
    val answered = all.filter(::isAnsweredRing)
    val timed = answered.filter { ringLatencySecs(it) != null }
    return when (f.kind) {
        FigureKind.ALARM_ANSWERED -> flat("Answered",
            "The rings that were turned off. Each says how long it rang before that.",
            entriesWord(answered.size), newest(answered), answered.size.toDouble())
        FigureKind.ALARM_SILENT -> flat("Did not ring",
            "The times this alarm was due and never sounded, because the phone was off or its signal never arrived. They are not rings and are not counted as missed: nobody could have answered them.",
            entriesWord(silent.size), newest(silent), silent.size.toDouble())
        FigureKind.ALARM_MISSED -> all.filterNot(::isAnsweredRing).let { missed ->
            flat("Missed",
                "Every ring that sounded and was not turned off: all the rings less the answered ones. A time the alarm never sounded is not here.",
                entriesWord(missed.size), newest(missed), missed.size.toDouble())
        }
        FigureKind.ALARM_RESPONSE -> {
            val avg = timed.mapNotNull(::ringLatencySecs).takeIf { it.isNotEmpty() }?.average()?.toLong()
            flat("Average response",
                "How long each answered ring rang before it was turned off, averaged. A missed ring has no response time and is left out, so it does not make this look slower.",
                entriesWord(timed.size) + (avg?.let { " · average ${formatDurationSecs(it)}" } ?: ""), newest(timed), avg?.toDouble())
        }
        FigureKind.ALARM_TYPICAL_OFF -> {
            val avg = alarmStatsOf(all).typicalOffMinuteOfDay
            flat("Typical turn-off time",
                "An entry is kept at the moment the alarm rang; the moment it was turned off is that plus its response. " +
                    "The typical time is the middle of those times of day, each on the clock it was answered on. A time of day goes round, so 23:50 and 00:10 meet at midnight, not at noon.",
                entriesWord(timed.size) + (avg?.let { " · average " + com.eumeter.look.EuClock.time("%02d:%02d".format(it / 60, it % 60)) } ?: ""),
                timed.sortedBy { it.timestamp }.asReversed().map { BehindRow(it, offAtMs = it.timestamp + ringLatencySecs(it)!! * 1000L) },
                avg?.toDouble())
        }
        else -> flat("Rings",
            "Every time this alarm rang: one entry for each ring, kept at the moment it rang, answered or not. A time it was due and never sounded is not a ring.",
            entriesWord(all.size), newest(all), all.size.toDouble())
    }
}

// ── Event numbers, each entry ────────────────────────────────────────────────

private fun eventBehind(f: DataFigure, d: DataBehindInput): DataBehind {
    val es = numericEntries(d.entries)
    if (es.isEmpty()) return nothing("Entries")
    val values = es.map { numberOf(it)!! }
    fun fmt(v: Double) = formatMetricValue(v, d.duration)
    return when (f.kind) {
        FigureKind.EVENT_TOTAL -> flat("Total",
            "Each entry is an amount added, so the total is every entry added up, over the whole history. A reset starts a new period; it takes nothing off this.",
            "${entriesWord(es.size)} · total ${fmt(values.sum())}", newest(es), values.sum())
        FigureKind.EVENT_LARGEST -> es.filter { numberOf(it) == values.max() }.let { top ->
            flat("Largest entry", "The biggest single amount logged at once. Where several are as big, all of them are here.",
                "${entriesWord(top.size)} · ${fmt(values.max())}", newest(top), values.max())
        }
        FigureKind.EVENT_AVG -> flat("Average per entry",
            "The total divided by the number of entries: ${fmt(values.sum())} over ${es.size}. It says how much is logged at a time, not how much in a day.",
            "${entriesWord(es.size)} · average ${fmt(values.average())}", newest(es), values.average())
        FigureKind.EVENT_RUNNING -> {
            val run = cumulative(values)
            val from = (es.size - RUNNING_TOTAL_POINTS).coerceAtLeast(0)
            val rows = es.indices.drop(from).map { i -> BehindRow(es[i], running = run[i]) }.asReversed()
            flat("Running total",
                "The line climbs by each entry's amount: every point is the total of all the entries up to it, oldest on the left, evenly spaced rather than to scale in time." +
                    if (from > 0) " It draws the newest $RUNNING_TOTAL_POINTS entries; the ${fmt(run[from - 1])} logged before them is already in the first point." else "",
                "${entriesWord(rows.size)} · ending at ${fmt(run.last())}", rows, run.last())
        }
        FigureKind.EVENT_WEEK_HOUR -> es.filter { weekHourOf(it) == (f.day to f.hour) }.let { inHour ->
            val sum = inHour.sumOf { numberOf(it)!! }
            flat("${DAYS[f.day.coerceIn(0, 6)]}s, ${f.hour}:00 to ${(f.hour + 1) % 24}:00",
                "The entries logged in this hour of the week, in every week of the history, each on the clock of where it was logged. The square is fuller the larger their total.",
                "${entriesWord(inHour.size)} · total ${fmt(sum)}", newest(inHour), sum)
        }
        else -> flat("Entries",
            "Every entry with a number. Each is an amount added when it was logged.",
            "${entriesWord(es.size)} · total ${fmt(values.sum())}", newest(es), es.size.toDouble())
    }
}

// ── A number that holds until changed, each entry ────────────────────────────

/** [es] (oldest first) newest first, each with how long it held. */
private fun heldRows(es: List<PanelEntry>, now: Long, period: MetricPeriodInfo?): List<BehindRow> {
    val held = holds(es.map { it.timestamp }, now, period)
    return es.indices.map { i ->
        val cleared = standsUntil(es[i].timestamp, period) <= (if (i < es.lastIndex) es[i + 1].timestamp else now)
        BehindRow(es[i], heldMs = held[i], stillHolds = i == es.lastIndex && !cleared, extra = if (cleared) "until the reset cleared it" else null)
    }.asReversed()
}

/** Said wherever time is weighed for a metric that resets. */
private fun resetRule(d: DataBehindInput): String =
    if (d.period.hasPeriod) " This metric resets" + (d.period.describe()?.let { " ($it)" } ?: "") +
        ": a reset clears the value, so it stands only until then, and the time from a reset to the next entry counts for nothing." else ""


private fun numericBehind(f: DataFigure, d: DataBehindInput): DataBehind {
    val es = numericEntries(d.entries)
    if (es.isEmpty()) return nothing("Entries")
    val values = es.map { numberOf(it)!! }
    fun fmt(v: Double) = formatMetricValue(v, d.duration)
    return when (f.kind) {
        FigureKind.NUM_LATEST -> flat("Latest",
            "The newest entry. A value like this holds until it is changed, so this is what it is now.",
            "1 entry · ${fmt(values.last())}", listOf(BehindRow(es.last())), values.last())
        FigureKind.NUM_AVG_OVER_TIME -> {
            val rows = heldRows(es, d.now, d.period)
            val total = rows.sumOf { it.heldMs!! }.coerceAtLeast(1L)
            val avg = timeWeightedAverage(rows.map { numberOf(it.entry)!! to it.heldMs!! })!!
            flat("Average over time",
                "A value holds until it is changed, so each one counts for as long as it stood: from its entry to the next, the newest up to now. " +
                    "The average is each value times its time, added up and divided by the whole time since the first entry. A value that stood a week weighs more than one that stood an hour." + resetRule(d),
                "${entriesWord(es.size)} · average ${fmt(avg)} over ${formatStateSpan(total)}", rows, avg)
        }
        FigureKind.NUM_MIN, FigureKind.NUM_MAX -> {
            val low = f.kind == FigureKind.NUM_MIN
            val v = if (low) values.min() else values.max()
            val at = es.filter { numberOf(it) == v }
            flat(if (low) "Lowest" else "Highest",
                "The ${if (low) "smallest" else "largest"} value ever entered, however briefly it stood. Where it was entered more than once, every time is here.",
                "${entriesWord(at.size)} · ${fmt(v)}", newest(at), v)
        }
        FigureKind.NUM_MET -> {
            val goal = d.goal ?: return nothing("Time at goal")
            val t = goal.threshold ?: return nothing("Time at goal")
            val rows = heldRows(es, d.now, d.period).map { r -> r.copy(met = numberOf(r.entry)!!.let { v -> if (goal.over) v >= t else v <= t }) }
            val total = rows.sumOf { it.heldMs!! }.coerceAtLeast(1L)
            val metMs = rows.filter { it.met == true }.sumOf { it.heldMs!! }
            val share = metMs * 100.0 / total
            flat("Time at goal",
                "A value holds until it is changed, so it meets the goal (${goal.summary}) for as long as it stands ${if (goal.over) "at or above" else "at or below"} it: " +
                    "from its entry to the next, the newest up to now. This is that time as a share of the whole time since the first entry, not a count of entries.",
                "${formatStateSpan(metMs)} of ${formatStateSpan(total)} · ${shareText(metMs, total)}", rows, share)
        }
        FigureKind.NUM_SERIES -> es.takeLast(SERIES_POINTS).let { drawn ->
            flat("Each entry",
                "One point for each entry, oldest on the left, evenly spaced rather than to scale in time." +
                    (if (es.size > SERIES_POINTS) " The line draws the newest $SERIES_POINTS of ${es.size} entries." else "") +
                    (if (d.goal?.threshold != null) " The straight line across is the goal." else ""),
                entriesWord(drawn.size), newest(drawn), drawn.size.toDouble())
        }
        else -> nothing("Entries")
    }
}

// ── By period, day, week or month ────────────────────────────────────────────

private fun bucketBehind(f: DataFigure, d: DataBehindInput): DataBehind {
    val filed = bucketEntries(d.entries, d.grouping, d.dayOffsetMs, d.weekStartDay, d.period, d.now)
    val byStart = filed.associate { it.bucket.startMs to it.entries }
    val periods = periodFigures(d.view, filed.map { it.bucket }, d.agg, d.goal, d.duration)
    if (periods.isEmpty()) return nothing("Periods")
    val held = d.view.isHeld()
    val numeric = d.view == DataView.NUMERIC_BUCKETS || d.view == DataView.NUMERIC_STATE_BUCKETS
    val yesNo = d.view == DataView.BOOLEAN_BUCKETS
    val yesNoHeld = d.view == DataView.BOOLEAN_STATE_BUCKETS
    val textHeld = d.view == DataView.VALUE_STATE_BUCKETS
    fun fmt(v: Double) = when {
        numeric -> formatMetricValue(v, d.duration)
        yesNoHeld -> "%.0f%%".format(v)
        else -> trimNum(v)
    }
    val word = when (d.grouping) {
        DataGrouping.DAY -> "day"; DataGrouping.WEEK -> "week"; DataGrouping.MONTH -> "month"; else -> "period"
    }
    val filing = when (d.grouping) {
        DataGrouping.PERIOD -> "The periods are this metric's own" + (d.period.describe()?.let { " ($it)" } ?: "") + "." +
            if (d.period.anchor != null) " An entry is filed on the clock it was logged on, so travelling never moves it to another period." else ""
        DataGrouping.DAY -> "Days are the record's days, which turn at its day-change time, the same for every metric. An entry is filed on the clock it was logged on, so travelling never moves it to another day."
        DataGrouping.WEEK -> "Weeks are the record's weeks, the same for every metric. An entry is filed on the clock it was logged on."
        DataGrouping.MONTH -> "Months are calendar months, the same for every metric. An entry is filed on the clock it was logged on."
        DataGrouping.RAW -> ""
    }
    /** Which periods there are, and what one with nothing logged is. */
    val every = "Every $word from the first entry's to the one now running is a period, logged in or not. " + when {
        // a metric that resets: the reset clears the value, and a period with nothing standing in it has no figure (2026-12-08, second pass)
        held && d.period.hasPeriod -> "This value holds until it is changed or the metric resets" + (d.period.describe()?.let { " ($it)" } ?: "") +
            ". A $word with no entry is read as the last entry before it where that still stood; a $word the reset had cleared before anything was entered has no value, and is not one of these."
        held -> "This value holds until it is changed, so a $word with no entry is not empty: the last entry before it still stood, and it is read as that."
        numeric && d.agg == DataAgg.SUM -> "A $word with nothing logged adds up to 0 and is counted as 0."
        numeric -> "A $word with nothing logged has no ${aggWord(d.agg)}: it has no bar and is left out of the figures (under Sum it is 0)."
        else -> "A $word with nothing logged is 0 and is counted as 0."
    }
    fun title(b: DataBucket) = when (d.grouping) {
        DataGrouping.WEEK -> "Week of ${b.label}"
        DataGrouping.PERIOD -> "Period from ${b.label}"
        else -> b.label
    }
    /** What a period's bar is, in words. */
    val bar = when {
        numeric && held && d.agg == DataAgg.SUM -> "the entries logged in it, added (the choice above the chart)"
        numeric && held -> when (d.agg) {
            DataAgg.AVG -> "the average of the value over the time it stood in it"
            DataAgg.LAST -> "the value standing at its end"
            DataAgg.MIN -> "the lowest value that stood in it"
            else -> "the highest value that stood in it"
        } + " (the choice above the chart)"
        numeric -> "the ${aggWord(d.agg)} of its entries (the choice above the chart)"
        yesNoHeld -> "the share of it the answer stood at yes"
        textHeld -> "the number of different values that stood in it"
        yesNo -> "the number of its yes entries"
        else -> "the number of its entries"
    }
    val lastStart = filed.last().bucket.startMs
    /** A period's rows: what was logged in it; for a held value, what STOOD in it, the entry carried in from before included. */
    fun rows(p: PeriodFigure, only: (PanelEntry) -> Boolean): List<BehindRow> =
        if (!held) newest(byStart[p.bucket.startMs].orEmpty().filter(only))
        else p.bucket.stood.filter { only(it.entry) }.asReversed().mapIndexed { i, st ->
            BehindRow(st.entry, heldMs = st.ms, stillHolds = i == 0 && p.bucket.startMs == lastStart,
                extra = if (st.carried) "logged before this $word and still standing in it" else null)
        }
    fun group(p: PeriodFigure, only: (PanelEntry) -> Boolean = { true }) =
        BehindGroup(title(p.bucket), p.note, p.value, p.met, p.mark, rows(p, only))
    fun of(title: String, how: String, tally: String, ps: List<PeriodFigure>, figure: Double?, only: (PanelEntry) -> Boolean = { true }) =
        DataBehind(title, how, tally, ps.asReversed().map { group(it, only) }, figure)
    val count = periods.sumOf { byStart[it.bucket.startMs].orEmpty().size }
    val heldRowsNote = if (held) " Under each $word are the entries whose value stood in it, each with how long it stood there." else ""
    return when (f.kind) {
        FigureKind.BUCKET_BAR -> {
            val p = periods.firstOrNull { it.bucket.startMs == f.bucketStart } ?: return nothing("Period")
            val n = byStart[p.bucket.startMs].orEmpty().size
            of(title(p.bucket),
                "The bar is " + when {
                    held -> "$bar: this $word, " + (if (n == 0) "nothing was logged, and the entry before it still stood." else "from what stood in it.") +
                        " Each entry below counts for the time it stood inside this $word."
                    numeric -> "the ${aggWord(d.agg)} of this $word's entries (${d.agg.label} is the choice above the chart)."
                    yesNo -> "the number of yes entries in this $word."
                    else -> "the number of entries in this $word."
                } + (if (yesNo) " Its no entries are listed too; they add nothing to the bar." else "") +
                    " $filing" + (if (periods.size > BAR_PERIODS) " The chart draws the newest $BAR_PERIODS of ${periods.size} periods." else ""),
                (if (held) "${entriesWord(n)} logged · " else "${entriesWord(n)} · ") + p.note + (p.mark?.let { " · $it" } ?: ""), listOf(p), p.value)
                // One period: its name is the title and its figure the tally, so no heading says them a third time.
                .let { b -> b.copy(groups = b.groups.map { it.copy(label = "") }) }
        }
        FigureKind.BUCKET_PER_PERIOD -> averagedPeriods(d.view, periods).let { over ->
            val avg = over.map { it.value }.average()
            of("${d.agg.label} per period",
                "Each period is first made one figure, $bar. This is the plain average of those figures: every period counts once, however many entries it holds. $every" +
                    if (over.size < periods.size) " The $word now running is not finished, so it is left out of this average until it ends." else "",
                "${periodsWord(over.size)} · average ${fmt(avg)}", over, avg)
        }
        FigureKind.BUCKET_HIGHEST -> if (yesNoHeld) periods.filter { it.value <= 0.0 }.let { at ->
            of("All no", "The ${word}s in which the answer stood at no from start to end. $every",
                "${at.size} of ${periodsWord(periods.size)}", at, at.size.toDouble())
        } else periods.maxOf { it.value }.let { top ->
            val at = periods.filter { it.value == top }
            of(if (textHeld) "Most values in a period" else "Highest period",
                "The $word whose figure, $bar, is the highest of all. Where several are as high, all of them are here.$heldRowsNote",
                "${periodsWord(at.size)} · ${fmt(top)}", at, top)
        }
        FigureKind.BUCKET_MET -> when {
            yesNoHeld -> periods.filter { it.value >= 100.0 }.let { at ->
                of("All yes", "The ${word}s in which the answer stood at yes from start to end. $every",
                    "${at.size} of ${periodsWord(periods.size)}", at, at.size.toDouble())
            }
            textHeld -> periods.filter { it.value <= 1.0 }.let { at ->
                of("One value throughout", "The ${word}s in which a single value stood from start to end. $every",
                    "${at.size} of ${periodsWord(periods.size)}", at, at.size.toDouble())
            }
            else -> {
                val judged = judgedPeriods(d.view, periods, d.agg, d.goal)
                val met = judged.count { it.met == true }
                val goalSet = if (numeric) d.goal?.threshold != null else d.goal?.countTarget != null
                of(if (goalSet) "Met goal" else "Periods with a yes",
                    when {
                        numeric -> "A period meets the goal (${d.goal?.summary.orEmpty()}) when its figure, $bar, is ${if (d.goal?.over != false) "at least" else "at most"} the goal. Choosing another of Sum, Avg, Last, Min or Max changes what is judged."
                        yesNo && goalSet -> "A period meets the goal when it has at least ${d.goal?.countTarget} yes entries."
                        yesNo -> "The periods with at least one yes entry. A period with only no entries, or with none at all, is listed too, marked as having none."
                        else -> "A period meets the goal when it has at least ${d.goal?.countTarget} entries."
                    } + " $every" + (if (judged.size < periods.size) " The $word now running is not counted yet: its answer can still change. " +
                        "It is counted once that is settled, or when it ends." else ""),
                    "$met of ${periodsWord(judged.size)}", judged, met.toDouble())
            }
        }
        FigureKind.BUCKET_TOTAL -> if (yesNoHeld) {
            val yes = periods.sumOf { yesStood(it.bucket).first }
            val all = periods.sumOf { yesStood(it.bucket).second }.coerceAtLeast(1L)
            of("Time yes", "The time the answer stood at yes, of all the time since the first entry: the periods' yes time added up. How often it was answered does not come into it. $every",
                "${formatStateSpan(yes)} of ${formatStateSpan(all)} · ${shareText(yes, all)}", periods, yes * 100.0 / all)
        } else periods.sumOf { it.value }.let { sum ->
            of(if (yesNo) "Yes total" else "Entries",
                if (yesNo) "Every yes entry, period by period. The no entries are not counted and not listed here." else "Every entry, period by period.",
                if (yesNo) "${trimNum(sum)} yes · ${periodsWord(periods.size)}" else "${entriesWord(sum.toInt())} · ${periodsWord(periods.size)}",
                periods, sum, only = { !yesNo || it.valueBool == true })
        }
        else -> of("Periods", "$every $filing$heldRowsNote",
            "${periodsWord(periods.size)} · ${entriesWord(count)}" + if (held) " logged" else "", periods, periods.size.toDouble())
    }
}

// ── Yes/no that holds until changed ──────────────────────────────────────────

private fun stateBehind(f: DataFigure, d: DataBehindInput): DataBehind {
    val es = booleanEntries(d.entries)
    if (es.isEmpty()) return nothing("Entries")
    val rows = heldRows(es, d.now, d.period)
    val total = rows.sumOf { it.heldMs!! }.coerceAtLeast(1L)
    val rule = "An answer like this holds until it is changed, so each entry counts for as long as it stood: from its moment to the next entry, the newest up to now." + resetRule(d)
    return when (f.kind) {
        FigureKind.STATE_TIME_YES, FigureKind.STATE_TIME_NO -> {
            val yes = f.kind == FigureKind.STATE_TIME_YES
            val mine = rows.filter { it.entry.valueBool == yes }
            val ms = mine.sumOf { it.heldMs!! }
            val share = ms * 100.0 / total
            flat(if (yes) "Time yes" else "Time no",
                "$rule This is that time for the ${if (yes) "yes" else "no"} entries, as a share of the whole time since the first entry. How often it was answered does not come into it.",
                "${entriesWord(mine.size)} · ${formatStateSpan(ms)} of ${formatStateSpan(total)} · ${shareText(ms, total)}", mine, share)
        }
        FigureKind.STATE_SWITCHES -> {
            val switched = es.indices.drop(1).filter { es[it].valueBool != es[it - 1].valueBool }.map { BehindRow(es[it]) }.asReversed()
            flat("Switches",
                "A switch is an entry whose answer differs from the one before it. An entry that repeats the standing answer is not one, nor is the first entry. Each entry here is one switch.",
                entriesWord(switched.size), switched, switched.size.toDouble())
        }
        FigureKind.STATE_CURRENT -> {
            // The run of the standing answer: from the entry that last changed it (oldest of the run) to the newest.
            val from = standingSince(es) { it.valueBool == true }!!
            val run = rows.take(es.size - from)
            val yes = es.last().valueBool == true
            val cleared = standsUntil(es.last().timestamp, d.period).takeIf { it <= d.now }
            if (cleared != null) return flat("Not set for",
                "The newest answer was ${if (yes) "yes" else "no"}, and the metric's reset has cleared it since: no answer stands now. Counted from that reset to now.",
                "1 entry · ${formatStateSpan(d.now - cleared)} so far", rows.take(1), (d.now - cleared).toDouble())
            val ms = (d.now - es[from].timestamp).coerceAtLeast(0L)
            flat(if (yes) "Yes for" else "No for",
                "Counted from when the answer last changed to now: from the oldest entry here, the one that made it ${if (yes) "yes" else "no"}" +
                    (if (from == 0) " (the first entry there is)" else "") + ". " +
                    (if (run.size > 1) "The ${if (run.size == 2) "entry" else "${run.size - 1} entries"} after it repeated the same answer and did not start the count again."
                    else "No entry has repeated the answer since."),
                "${entriesWord(run.size)} · ${formatStateSpan(ms)} so far", run, ms.toDouble())
        }
        FigureKind.STATE_STRETCH -> {
            val r = rows.asReversed().getOrNull(f.index) ?: return nothing("Stretch")
            flat(if (r.entry.valueBool == true) "A stretch of yes" else "A stretch of no",
                "One stretch of the band: this answer stood from this entry until the next one" + (if (r.stillHolds) ", and this one still stands" else "") +
                    ". Each stretch is as wide as the time it stood; the band draws the newest $BAND_STRETCHES.",
                "1 entry · ${formatStateSpan(r.heldMs!!)}" + if (r.stillHolds) " so far" else "", listOf(r), r.heldMs.toDouble())
        }
        else -> flat("Time in state", "$rule The band is these stretches end to end, from the first entry to now.",
            "${entriesWord(rows.size)} · ${formatStateSpan(total)}", rows, total.toDouble())
    }
}

// ── Yes/no where each answer is an event ─────────────────────────────────────

private fun boolBehind(f: DataFigure, d: DataBehindInput): DataBehind {
    val es = eventBooleans(d.entries)
    if (es.isEmpty()) return nothing("Entries")
    val yes = es.count { it.valueBool == true }
    return when (f.kind) {
        FigureKind.BOOL_YES -> flat("Yes", "Every yes entry. Each entry is an answer of its own here, so counting them is the measure.",
            entriesWord(yes), newest(es.filter { it.valueBool == true }), yes.toDouble())
        FigureKind.BOOL_NO -> flat("No", "Every no entry. Each entry is an answer of its own here, so counting them is the measure.",
            entriesWord(es.size - yes), newest(es.filter { it.valueBool == false }), (es.size - yes).toDouble())
        FigureKind.BOOL_RUN -> es.asReversed().takeWhile { it.valueBool == es.last().valueBool }.let { run ->
            flat("Current run", "The newest entries in a row with the same answer, counted back from the latest until the answer differs.",
                "${entriesWord(run.size)} · all ${if (es.last().valueBool == true) "yes" else "no"}", run.map { BehindRow(it) }, run.size.toDouble())
        }
        FigureKind.BOOL_RECENT -> es.takeLast(RECENT_ANSWERS).let { recent ->
            flat("Latest answers", "The dots are the newest $RECENT_ANSWERS answers, oldest on the left: filled for yes, faint for no.",
                "${entriesWord(recent.size)} · ${recent.count { it.valueBool == true }} yes", newest(recent), recent.size.toDouble())
        }
        else -> (yes * 100.0 / es.size).let { rate ->
            flat("Yes rate", "The yes entries divided by all the entries: $yes of ${es.size}.",
                "${entriesWord(es.size)} · $yes yes · ${shareText(yes.toLong(), es.size.toLong())}", newest(es), rate)
        }
    }
}

// ── Text or a choice that holds until changed ────────────────────────────────

private fun shareBehind(f: DataFigure, d: DataBehindInput): DataBehind {
    val es = textEntries(d.entries)
    if (es.isEmpty()) return nothing("Entries")
    val rows = heldRows(es, d.now, d.period)
    val total = rows.sumOf { it.heldMs!! }.coerceAtLeast(1L)
    val rule = "A value like this holds until it is changed, so each value is measured by the time it stood, not by how often it was chosen: " +
        "every entry counts from its moment to the next entry, the newest up to now." + resetRule(d)
    if (f.kind == FigureKind.SHARE_ALL) return flat("Values by share of time",
        "$rule The list shows the $TOP_VALUES values that stood longest.", "${entriesWord(rows.size)} · ${formatStateSpan(total)}", rows, total.toDouble())
    val mine = rows.filter { it.entry.valueText == f.value }
    val ms = mine.sumOf { it.heldMs!! }
    return flat(f.value, "$rule The share is that time for this value, out of the whole time since the first entry.",
        "${entriesWord(mine.size)} · ${formatStateSpan(ms)} of ${formatStateSpan(total)} · ${shareText(ms, total)}", mine, ms.toDouble())
}

// ── Text or a choice where each entry is an event ────────────────────────────

private fun freqBehind(f: DataFigure, d: DataBehindInput): DataBehind {
    val counts = valueFrequencies(d.entries)
    fun of(value: String) = newest(d.entries.filter { it.valueText == value })
    if (f.kind == FigureKind.FREQ_MORE) {
        val rest = counts.drop(TOP_VALUES)
        return DataBehind("More values",
            "The values chosen less often than the $TOP_VALUES in the list, most often first, each with its entries.",
            "${if (rest.size == 1) "1 value" else "${rest.size} values"} · ${entriesWord(rest.sumOf { it.second })}",
            rest.map { (v, n) -> BehindGroup(v, entriesWord(n), n.toDouble(), null, null, of(v)) }, rest.size.toDouble())
    }
    val mine = of(f.value)
    return flat(f.value, "Every entry with this value. Each entry is an event of its own here, so the count of them is the measure.",
        entriesWord(mine.size), mine, mine.size.toDouble())
}

/** The entries behind a figure as plain text, to copy: the title, the sentence, the tally, then a line for each entry. */
fun DataBehind.asText(duration: Boolean, alarm: Boolean, whenText: (PanelEntry) -> String): String = buildString {
    appendLine(title); appendLine(how); appendLine(tally)
    for (g in groups) {
        if (g.label.isNotBlank()) appendLine(listOfNotNull(g.label, g.note.ifBlank { null }, g.mark).joinToString(" · "))
        for (r in g.rows) appendLine(listOfNotNull(
            whenText(r.entry), entryValueText(r.entry, duration, alarm).ifBlank { "—" }, rowExtra(r, duration, whenText),
            r.entry.note?.takeIf { it.isNotBlank() }, r.entry.tags?.takeIf { it.isNotBlank() },
        ).joinToString("\t"))
    }
}.trimEnd()

/** What the figure took from a row beyond its value, in words; null when nothing. */
fun rowExtra(r: BehindRow, duration: Boolean, whenText: (PanelEntry) -> String): String? = listOfNotNull(
    r.heldMs?.let { "held ${formatStateSpan(it)}" + if (r.stillHolds) " so far" else "" },
    r.running?.let { "running total ${formatMetricValue(it, duration)}" },
    r.met?.let { if (it) "met goal" else "not met" },
    r.offAtMs?.let { "turned off ${whenText(r.entry.copy(timestamp = it))}" },
    r.extra,
).takeIf { it.isNotEmpty() }?.joinToString(" · ")
