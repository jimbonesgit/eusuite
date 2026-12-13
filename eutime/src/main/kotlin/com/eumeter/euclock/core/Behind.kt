package com.eumeter.euclock.core

import com.eumeter.common.ClockUse
import com.eumeter.common.FamilyClock
import com.eumeter.common.UseRows
import java.util.Calendar
import java.util.TimeZone

/**
 * THE ROWS BEHIND A FIGURE on eutime's data page (Jim, 2026-12-06: the page
 * was "completely frustrating and uninteractable, curious about stuff it's
 * saying and no way to get yet more info"). Every figure, bar, square and
 * line of the page opens one of these: what it is called, how it was worked
 * out, in a sentence, and the very rows it was worked out from, newest first.
 * Plain and tested: each choice here takes the same rows by the same rule as
 * [ClockUse.summary], so the rows shown add up to the figure tapped.
 */
data class Behind(
    val title: String,
    /** How the figure was worked out, in a sentence. */
    val how: String,
    val rows: List<UseRows.Row> = emptyList(),
    /** eumeter's alarm rings, when the figure was one of eumeter's. */
    val answers: List<FamilyClock.Answer> = emptyList(),
) {
    val count: Int get() = rows.size + answers.size
    /** The lengths of the rows added up, in seconds; null when they are counts. */
    val totalSecs: Long? get() = rows.takeIf { r -> r.isNotEmpty() && r.all { it.kind == ClockUse.RUN || it.kind == ClockUse.LAP || it.kind == ClockUse.TIMER } }?.sumOf { it.value }
}

object Behinds {
    private fun List<UseRows.Row>.newest() = sortedByDescending { it.start }
    private fun List<UseRows.Row>.of(kind: String) = filter { it.kind == kind }

    fun runs(rows: List<UseRows.Row>) = Behind("Runs",
        "Every stopwatch run eutime still holds: the kept history and each stopwatch's last run. One row for each run.", rows.of(ClockUse.RUN).newest())

    fun onTheWatch(rows: List<UseRows.Row>) = Behind("On the watch",
        "The time on the watch of every run, added up. Pauses are left out, so a run can be shorter than from its start to its end.", rows.of(ClockUse.RUN).newest())

    fun laps(rows: List<UseRows.Row>) = Behind("Laps", "Every lap of every run eutime still holds, each with its own length.", rows.of(ClockUse.LAP).newest())

    fun timers(rows: List<UseRows.Row>) = Behind("Own timers",
        "Timers that eutime ran by itself. With eumeter installed its timers are eumeter's, so they are not counted here.", rows.of(ClockUse.TIMER).newest())

    /** The runs counted to [tag] ("" = untagged): a run with several tags is under each of them. */
    fun tag(rows: List<UseRows.Row>, tag: String) = Behind(
        if (tag.isBlank()) "Untagged" else tag,
        if (tag.isBlank()) "The runs with no tag, and their time on the watch added up."
        else "The runs tagged \u201c$tag\u201d, and their time on the watch added up. A run with several tags counts to each of them.",
        rows.of(ClockUse.RUN).filter { r -> ClockUse.tagsOf(r.subject).let { if (tag.isBlank()) it.isEmpty() else tag in it } }.newest())

    /** Monday = 0; the hour on the clock the run started on (its own zone when the row has one), as the week drawing counts it. */
    fun weekHourOf(r: UseRows.Row): Pair<Int, Int> {
        val off = r.tzOffsetMin?.let { it * 60_000L } ?: TimeZone.getDefault().getOffset(r.start).toLong()
        val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = r.start + off }
        return (utc.get(Calendar.DAY_OF_WEEK) + 5) % 7 to utc.get(Calendar.HOUR_OF_DAY)
    }

    private val DAYS = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")

    fun hour(rows: List<UseRows.Row>, day: Int, hour: Int) = Behind(
        "${DAYS[day.coerceIn(0, 6)]}s, ${hour}:00 to ${(hour + 1) % 24}:00",
        "The runs started in this hour of the week, on the clock of where they were started. The square is fuller the more time on the watch was started in it.",
        rows.of(ClockUse.RUN).filter { weekHourOf(it) == (day to hour) }.newest())

    /** The run that started at [runStart] and the laps inside it. */
    fun lapsOf(rows: List<UseRows.Row>, runStart: Long): Behind {
        val run = rows.of(ClockUse.RUN).firstOrNull { it.start == runStart }
        // the same one-run rule as the figure (ClockUse.runOfLap; 2026-12-08, second pass)
        val runs = rows.of(ClockUse.RUN)
        val laps = if (run == null) emptyList() else rows.of(ClockUse.LAP).filter { ClockUse.runOfLap(runs, it) == run }
        return Behind("Laps of ${run?.label?.ifBlank { null } ?: "this run"}",
            "A lap belongs to the run it was taken on. The run comes first, then its laps in order.",
            listOfNotNull(run) + laps.sortedBy { it.end })
    }

    fun ownAnswered(rows: List<UseRows.Row>) = Behind("Answered", "Rings of eutime's own alarms that were turned off, each with how long it took to answer.", rows.of(ClockUse.ANSWER).newest())
    fun ownMissed(rows: List<UseRows.Row>) = Behind("Missed", "Rings of eutime's own alarms that nobody turned off before they were written off.", rows.of(ClockUse.MISSED).newest())
    fun ownSnoozes(rows: List<UseRows.Row>) = Behind("Snoozes", "Each time one of eutime's own alarms was snoozed.", rows.of(ClockUse.SNOOZE).newest())
    fun ownToAnswer(rows: List<UseRows.Row>) = Behind("Time to answer",
        "The average of how long each answered ring of eutime's own alarms rang before it was turned off.", rows.of(ClockUse.ANSWER).newest())

    /** The own alarm rows of the ISO week that starts on [monday] ("yyyy-MM-dd"). */
    fun ownWeek(rows: List<UseRows.Row>, monday: String) = Behind("Week of $monday",
        "The rings of eutime's own alarms from this Monday to its Sunday: answered, missed and snoozed.",
        rows.filter { it.kind == ClockUse.ANSWER || it.kind == ClockUse.MISSED || it.kind == ClockUse.SNOOZE }.filter { r ->
            val d = java.time.LocalDate.parse(r.localDate)
            d.minusDays((d.dayOfWeek.value - 1).toLong()).toString() == monday
        }.newest())

    /** eumeter's rings: [which] is "rings", "answered", "missed" or "snoozes". */
    fun eumeter(answers: List<FamilyClock.Answer>, which: String): Behind {
        val rung = answers.filter { it.outcome != "did-not-ring" }.sortedByDescending { it.at }
        return when (which) {
            "answered" -> Behind("Answered", "Rings of eumeter's alarms in the last 8 weeks that were turned off.", answers = rung.filter { it.answered })
            "missed" -> Behind("Missed", "Rings of eumeter's alarms in the last 8 weeks that were not turned off.", answers = rung.filter { !it.answered })
            "snoozes" -> Behind("Snoozes", "Rings of eumeter's alarms in the last 8 weeks that were snoozed at least once, with how many times.", answers = rung.filter { it.snoozes > 0 })
            else -> Behind("Rings", "Every time one of eumeter's alarms rang in the last 8 weeks. eumeter keeps these as its own entries; eutime asks for them and keeps none.", answers = rung)
        }
    }
}
