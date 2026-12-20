package com.eumeter.ui.data

import com.eumeter.ui.model.PanelEntry
import com.eumeter.ui.time.periodAnchorMs

/**
 * THE ENTRIES BEHIND A PERIOD REPORT'S FIGURES (James, 2026-12-07: the same
 * "rows behind" as the data pages, for the period reports).
 *
 * A period report is written text, kept as a note when its period ends
 * (the phone's GeneratePeriodReportsUseCase): a heading for each metric, a
 * line for each entry, then one figure in bold, "Total: …", "N / M yes" or
 * "N entries". This reads that text back ([parsePeriodReport]), finds the
 * metric a heading names ([reportMetricFor]) and the period the report
 * covers ([reportSpan]), and chooses the entries by the rule the figure was
 * written by ([reportBehind]): the metric's entries from the period's start
 * to the report's own moment, both included, the period's reset row left out.
 *
 * The report is a text from the past and the record may have moved since (an
 * entry added later, edited or removed), so the figure is worked out again
 * from the entries as they are now, and where it no longer matches the
 * written one the sentence says both.
 *
 * Plain and tested (ReportBehindTest); the page is the family's one page for
 * the rows behind a figure (DataBehindPage).
 */

/** One metric's part of a report. */
data class ReportSection(
    /** The heading as written: the metric's name, then " (unit)" when it has one. */
    val heading: String,
    /** Index of the bold figure line among the report's lines; null for "No entries this period." */
    val figureLine: Int?,
    /** The figure as written, without the asterisks ("Total: 12 km"). */
    val figure: String?,
    /** How many entry lines the report lists under the heading. */
    val listed: Int,
)

data class ParsedReport(val lines: List<String>, val sections: List<ReportSection>) {
    /** The section whose figure sits on [line], with its place among the sections. */
    fun sectionAt(line: Int): Int? = sections.indexOfFirst { it.figureLine == line }.takeIf { it >= 0 }
}

fun parsePeriodReport(text: String): ParsedReport {
    val lines = text.lines()
    val sections = mutableListOf<ReportSection>()
    var heading: String? = null
    var figureLine: Int? = null
    var figure: String? = null
    var listed = 0
    fun close() {
        heading?.let { sections += ReportSection(it, figureLine, figure, listed) }
        heading = null; figureLine = null; figure = null; listed = 0
    }
    lines.forEachIndexed { i, raw ->
        val line = raw.trimEnd()
        when {
            line.startsWith("## ") -> { close(); heading = line.removePrefix("## ") }
            line == "---" -> close()
            heading == null -> Unit
            line.startsWith("- ") -> listed++
            // the figure closes the section's list: the first bold line after the entries
            figureLine == null && line.length > 4 && line.startsWith("**") && line.endsWith("**") -> {
                figureLine = i; figure = line.removePrefix("**").removeSuffix("**")
            }
        }
    }
    close()
    return ParsedReport(lines, sections)
}

/** A metric as a report knows it. [inputType] is the stored name ("NUMERIC", "INTEGER", "BOOLEAN", …). */
data class ReportMetric(
    val id: Long,
    val name: String,
    val unit: String?,
    val inputType: String,
    /** Its fixed period's anchor, when it has one now. */
    val anchor: String?,
    /** A value that HOLDS until changed (the metric's semantics are "state"): its entries are not amounts and do not add up. */
    val holds: Boolean = false,
)

fun reportHeading(m: ReportMetric): String = m.name + (m.unit?.let { " ($it)" } ?: "")

/**
 * The period a report covers: it is stamped with its period's last
 * millisecond and carries the anchor, so the start is that anchor's latest
 * occurrence at or before the stamp. Null for a report from before anchors
 * were kept: its period cannot be known, and nothing is guessed.
 */
/**
 * Whether an entry belongs to a report's period: by the clock WHERE IT WAS MADE against the period's own
 * clock times, the rule its tile uses ([com.eumeter.ui.time.PeriodStart]). By instant, an entry made at
 * 23:00 abroad could sit in the next day's report while its tile counted it today (found 2026-12-08).
 */
fun inReportSpan(timestamp: Long, tzOffsetMin: Int?, span: LongRange): Boolean =
    com.eumeter.ui.time.wallClockMs(timestamp, tzOffsetMin) in span

/** How far an entry's recorded clock can stand from this device's: the widest a fetch must reach either side of a period. */
const val REPORT_ZONE_REACH_MS = 27L * 3_600_000L

fun reportSpan(anchor: String?, timestamp: Long): LongRange? {
    val a = anchor?.takeIf { it.isNotBlank() } ?: return null
    val start = periodAnchorMs(a, timestamp)
    return if (start <= timestamp) start..timestamp else null
}

/**
 * The metric the [index]th section of [report] names. Among metrics written
 * the same way, those that still have the report's [anchor] come first; when
 * several are written alike (two metrics of one name), the nth section of
 * that heading is the nth of them in the order given.
 */
fun reportMetricFor(report: ParsedReport, index: Int, metrics: List<ReportMetric>, anchor: String?): ReportMetric? {
    val section = report.sections.getOrNull(index) ?: return null
    val alike = metrics.filter { reportHeading(it) == section.heading }
    val pool = alike.filter { it.anchor == anchor }.ifEmpty { alike }
    val nth = report.sections.take(index).count { it.heading == section.heading }
    return pool.getOrNull(nth) ?: pool.firstOrNull()
}

/**
 * THE BOLD FIGURE A REPORT WRITES for these entries (the period's own, any
 * order; [endMs] is the period's last millisecond): the report writer's own
 * rule, kept in this one place and called by it.
 *
 * Amounts that add up are totalled, and yes/no answers that are each an
 * event are counted. A value that HOLDS is neither (audit, 2026-12-07: two
 * weigh-ins of 72.4 and 72.1 were written "Total: 144.5 kg", and a yes/no
 * switched yes, no, yes was "2 / 3 yes"): a number says where it ended and
 * the range it moved in, a yes/no says how it ended and how long it stood at
 * yes, from its first answer in the period to the period's end.
 *
 * A LENGTH OF TIME is an amount too (2026-12-08, second pass): a duration
 * metric's sittings were written "3 entries", and each line gave its seconds
 * as a bare number. They are added up and written as time.
 */
fun reportFigureText(m: ReportMetric, entries: List<PanelEntry>, endMs: Long? = null): String {
    val unit = m.unit?.let { " $it" } ?: ""
    val es = entries.sortedBy { it.timestamp }
    val numeric = m.inputType == "NUMERIC" || m.inputType == "INTEGER"
    return when {
        m.inputType == "DURATION" -> "Total: ${formatDurationSecs(es.sumOf { reportSecs(it) })}"
        // an alarm's entries are rings, read as its data page reads them; a timer's are runs, each a length of time
        m.inputType == "ALARM" -> alarmStatsOf(es).let { a ->
            listOfNotNull(
                if (a.rings == 1) "1 ring" else "${a.rings} rings",
                "${a.answered} turned off",
                "${a.missed} missed",
                a.didNotRing.takeIf { it > 0 }?.let { "$it did not ring" },
            ).joinToString(" · ")
        }
        m.inputType == "REMINDER" -> es.count { it.valueInt != null }.let { done ->
            "${if (es.size == 1) "1 reminder" else "${es.size} reminders"} · $done done or answered"
        }
        m.inputType == "TIMER" -> "${if (es.size == 1) "1 run" else "${es.size} runs"} · total ${formatDurationSecs(es.sumOf { reportSecs(it) })}"
        numeric && m.holds -> {
            val vs = es.mapNotNull { numberOf(it) }
            if (vs.isEmpty()) "${es.size} entries"
            else "Last: ${reportNum(vs.last())}$unit" + if (vs.min() != vs.max()) " · from ${reportNum(vs.min())} to ${reportNum(vs.max())}" else ""
        }
        m.inputType == "NUMERIC" -> "Total: ${reportNum(es.sumOf { it.valueNumeric ?: 0.0 })}$unit"
        m.inputType == "INTEGER" -> "Total: ${es.sumOf { it.valueInt ?: 0L }}$unit"
        m.inputType == "BOOLEAN" && m.holds -> {
            val answers = es.filter { it.valueBool != null }
            if (answers.isEmpty()) "${es.size} entries" else {
                val end = maxOf(endMs ?: answers.last().timestamp, answers.last().timestamp)
                val held = holds(answers.map { it.timestamp }, end)
                val yes = answers.indices.filter { answers[it].valueBool == true }.sumOf { held[it] }
                "Ended ${if (answers.last().valueBool == true) "yes" else "no"} · yes for ${formatStateSpan(yes)} of ${formatStateSpan(held.sum())}"
            }
        }
        m.inputType == "BOOLEAN" -> "${es.count { it.valueBool == true }} / ${es.size} yes"
        else -> "${es.size} entries"
    }
}

/**
 * ONE ENTRY'S VALUE AS A REPORT'S LINE WRITES IT, for the types whose stored
 * value is not what happened (2026-12-09): an alarm's entry keeps the seconds
 * it rang before it was turned off, a timer's the seconds it ran, and both
 * were written as that bare number ("37", "600"). Null for every other type:
 * the writer's own rule stands.
 */
fun reportEntryText(inputType: String, e: PanelEntry): String? = when (inputType) {
    "ALARM" -> when {
        didNotRing(e) -> "did not ring"
        isAnsweredRing(e) -> ringLatencySecs(e)?.let { "turned off after ${formatExactSecs(it)}" } ?: "turned off"
        else -> "missed"
    }
    "TIMER" -> "ran ${formatExactSecs(reportSecs(e))}" + when (e.valueText) {
        com.eumeter.ui.time.TIMER_END_FINISHED -> " · finished"
        com.eumeter.ui.time.TIMER_END_STOPPED -> " · stopped early"
        else -> ""
    }
    "REMINDER" -> com.eumeter.ui.reminder.reminderRowText(e.valueText, e.valueInt, e.note)
    else -> null
}

/** A duration entry's seconds (0 where it holds no number). */
fun reportSecs(e: PanelEntry): Long = numberOf(e)?.let { Math.round(it) } ?: 0L

/** A number as a report writes it: as entered, to four decimals at most, no padding zeros and no exponent. */
fun reportNum(d: Double): String =
    java.math.BigDecimal(d).setScale(4, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()

/** The figure as reports wrote it until 2026-12-07, so an old report is not said to have changed when only the rule did. */
fun reportFigureTextOld(m: ReportMetric, entries: List<PanelEntry>): String {
    val unit = m.unit?.let { " $it" } ?: ""
    return when (m.inputType) {
        "NUMERIC" -> "Total: ${"%.4g".format(entries.sumOf { it.valueNumeric ?: 0.0 })}$unit"
        "INTEGER" -> "Total: ${entries.sumOf { it.valueInt ?: 0L }}$unit"
        "BOOLEAN" -> "${entries.count { it.valueBool == true }} / ${entries.size} yes"
        else -> "${entries.size} entries"
    }
}

/**
 * The entries behind a section's figure. [entries] may be all of the
 * metric's rows or any slice holding the period: the rule here keeps those
 * inside [span] that are not resets or summaries, as the report did.
 * [spanText] writes the period for the sentence.
 */
fun reportBehind(section: ReportSection, m: ReportMetric, entries: List<PanelEntry>, span: LongRange, spanText: String): DataBehind {
    fun inside(byClock: Boolean) = entries.filter { (if (byClock) inReportSpan(it.timestamp, it.tzOffsetMin, span) else it.timestamp in span) && !it.isReset && !it.isSummary }
        .sortedByDescending { it.timestamp }
    val byClock = inside(true)
    val byInstant = inside(false)
    // A report from before 2026-12-13 took its entries by instant. Where that makes a difference (an entry made in
    // another zone near the period's edge) and the report's figure is the instant reading's, it is read as written.
    val instantRule = section.figure != null && byClock != byInstant &&
        section.figure != reportFigureText(m, byClock, span.last) && section.figure != reportFigureTextOld(m, byClock) &&
        (section.figure == reportFigureText(m, byInstant, span.last) || section.figure == reportFigureTextOld(m, byInstant))
    val mine = if (instantRule) byInstant else byClock
    val now = reportFigureText(m, mine, span.last)
    val old = reportFigureTextOld(m, mine)
    val numeric = m.inputType == "NUMERIC" || m.inputType == "INTEGER"
    val duration = m.inputType == "DURATION"
    val alarm = m.inputType == "ALARM"
    val timer = m.inputType == "TIMER"
    val what = when {
        alarm -> "Each entry is one time this alarm rang in the report's period: the figure counts the rings, those turned off and those missed. A time it was due and never sounded is said apart and is neither a ring nor a miss"
        timer -> "Each entry is one run of this timer in the report's period: the figure is how many there were and their lengths added up"
        duration -> "The total is every length of time entered for this metric in the report's period, added up"
        numeric && m.holds -> "This value holds until it is changed, so its entries are not added up: the figure is the last one entered in the report's period, with the lowest and highest where they differ"
        numeric -> "The total is every entry of this metric in the report's period added up"
        m.inputType == "BOOLEAN" && m.holds -> "This answer holds until it is changed: the figure is how it stood at the end of the report's period, and how long it stood at yes from its first answer there to the period's end"
        m.inputType == "BOOLEAN" -> "The figure is the yes entries of this metric in the report's period, out of all its entries there"
        else -> "The figure is the number of entries of this metric in the report's period"
    }
    // Written under the rule of its day: the same entries, read by the older rule, give exactly what the report says.
    val olderRule = section.figure != null && section.figure != now && section.figure == old
    val moved = section.figure != null && section.figure != now && !olderRule
    val how = "$what ($spanText). The period's own reset is not an entry and is left out; an entry added later for a time inside the period counts. " +
        "These are the entries as the record holds them now." +
        (if (olderRule) " The report says “${section.figure}”: it was written before " +
            (when {
                duration -> "2026-12-08, when a length of time was counted as an entry and not added up"
                alarm -> "2026-12-09, when an alarm's rings were only counted as entries"
                timer -> "2026-12-09, when a timer's runs were only counted as entries"
                m.holds -> "2026-12-07, when a value that holds was added up like an amount"
                else -> "2026-12-07, when figures were written to four digits"
            }) +
            ". The entries are the same; read as above they come to “$now”." else "") +
        (if (instantRule) " This report was written before 2026-12-13, when an entry made in another time zone was filed by the moment it was made " +
            "and not by the clock where it was made; it is shown as the report took it." else "") +
        if (moved) " The report was written when the period ended and says “${section.figure}”; the entries now come to “$now”, " +
            "so one was added, changed or removed since." else ""
    val n = if (mine.size == 1) "1 entry" else "${mine.size} entries"
    val tally = if (numeric || duration || alarm || timer || m.inputType == "BOOLEAN") "$n · $now" else n
    val value = when {
        duration || timer -> mine.sumOf { reportSecs(it) }.toDouble()
        alarm -> alarmStatsOf(mine).rings.toDouble()
        // the last entry that HAS a number, as the figure reads it (an entry with none is not "0")
        numeric && m.holds -> mine.filter { numberOf(it) != null }.maxByOrNull { it.timestamp }?.let { numberOf(it) } ?: 0.0
        m.inputType == "NUMERIC" -> mine.sumOf { it.valueNumeric ?: 0.0 }
        m.inputType == "INTEGER" -> mine.sumOf { it.valueInt ?: 0L }.toDouble()
        m.inputType == "BOOLEAN" -> mine.count { it.valueBool == true }.toDouble()
        else -> mine.size.toDouble()
    }
    return DataBehind(section.heading, how, tally,
        // a duration's row is kept in seconds: its length is said beside it as time
        if (mine.isEmpty()) emptyList() else listOf(BehindGroup("", "", null, null, null,
            // a reminder's row as words from the start: its stored number and stamp are machinery
            if (m.inputType == "REMINDER") mine.map { BehindRow(it.copy(valueText = reportEntryText(m.inputType, it), valueInt = null, note = saidNote(com.eumeter.ui.model.PanelInputType.REMINDER, it.note))) }
            else mine.map { BehindRow(it, extra = if (duration) formatExactSecs(reportSecs(it)) else reportEntryText(m.inputType, it)) })), value)
}
