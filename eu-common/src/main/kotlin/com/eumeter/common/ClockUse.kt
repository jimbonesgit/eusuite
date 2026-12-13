package com.eumeter.common

/**
 * CLOCK-USE: eutime's raw rows (docs/EUTIME.md §1 "Its own data page";
 * INTEGRATION.md §10.6, the Mirror principle). ONE ROW PER OCCURRENCE in
 * [UseRows]' shared shape, and both readings of them — eutime's own data
 * page and eumeter's metrics over the same file — are worked out here, so
 * a figure read in eutime and in eumeter is the same figure.
 *
 * Kinds (value in seconds unless said):
 *  - [RUN]    a stopwatch run: start..end, value = time on the watch (pauses
 *             left out). subject = its tags, "; "-joined ("" = none).
 *  - [LAP]    one lap of a run: the lap's own start..its moment, value = the
 *             split. subject = the run's tags.
 *  - [TIMER]  one of eutime's OWN timers that ran (only where eutime rings
 *             alone — with eumeter installed its timers are eumeter's rows).
 *  - [ANSWER] / [MISSED] one ring of eutime's OWN alarm: start = the ring,
 *             end = turned off (answer; value = seconds to answer) or written
 *             off (missed; value 0). Never with eumeter: its alarms keep
 *             their own entries, so nothing is counted twice.
 *  - [SNOOZE] one snooze of an own alarm (value 1, a count).
 *
 * EVERY ROW SAYS WHAT IT WAS ([UseRows.Row.label]): the stopwatch's name,
 * the timer's name, the alarm's label (Jim, 2026-11-21: "why would anyone
 * ever want time data without the thing it refers to … eumeter is the
 * private store of personal data"). Until then these rows held times and
 * tags only; nothing of the person's is too private for their own record.
 */
object ClockUse {
    const val RUN = "run"
    const val LAP = "lap"
    const val TIMER = "timer"
    const val ANSWER = "answer"
    const val MISSED = "missed"
    const val SNOOZE = "snooze"

    /** Kinds whose value is a length in seconds (the rest are counts). */
    fun isDuration(kind: String): Boolean = kind == RUN || kind == LAP || kind == TIMER || kind == ANSWER

    /** What eumeter calls the metric each kind becomes. */
    fun label(kind: String): String = when (kind) {
        RUN -> "Stopwatch time"
        LAP -> "Stopwatch laps"
        TIMER -> "Timer time"
        ANSWER -> "Alarm: time to answer"
        MISSED -> "Alarm: missed"
        SNOOZE -> "Alarm: snoozes"
        else -> kind
    }

    fun tagsSubject(tags: List<String>): String = tags.joinToString("; ")
    fun tagsOf(subject: String): List<String> = subject.split(';').map { it.trim() }.filter { it.isNotEmpty() }

    /**
     * THE ONE RUN A LAP BELONGS TO (2026-12-08, second pass). Until now a lap was counted to EVERY run whose
     * span held its moment, so with two stopwatches going at once each showed the other's laps as its own
     * ("Laps per run" added up to more than "laps"). Now: of the runs whose span holds the lap's moment, the
     * one the lap is named after ("<run's name> · lap 3") when the rows carry names, and of several still,
     * the one started last. Null when no run holds it.
     */
    fun runOfLap(runs: List<UseRows.Row>, lap: UseRows.Row): UseRows.Row? {
        val holding = runs.filter { it.kind == RUN && lap.end in it.start..it.end }
        val named = holding.filter { it.label.isNotBlank() && lap.label.startsWith(it.label + " · lap ") }
        return named.ifEmpty { holding }.maxByOrNull { it.start }
    }

    /** What eutime's data page shows, every figure from [rows]. */
    data class Summary(
        val runs: Int,
        val runSecs: Long,
        /** Time on the watch per tag (a run with several tags counts to each); "" = untagged. Largest first. */
        val perTag: List<Pair<String, Long>>,
        /** Laps per run, oldest run first: (run start, laps in it). */
        val lapsPerRun: List<Pair<Long, Int>>,
        val laps: Int,
        val timers: Int,
        val timerSecs: Long,
        val answered: Int,
        val missed: Int,
        val snoozes: Int,
        /** Mean seconds to answer an own alarm; null when none was answered. */
        val meanAnswerSecs: Long?,
        /** Per ISO week (its Monday, local "yyyy-MM-dd"): (answered, missed, snoozes), oldest first. */
        val alarmWeeks: List<Pair<String, Triple<Int, Int, Int>>>,
        /** Each run's start, for the week-hours drawing (instant, minutes on the watch). */
        val starts: List<Pair<Long, Double>>,
        val startZones: List<Int?>,
    )

    fun summary(rows: List<UseRows.Row>): Summary {
        val runs = rows.filter { it.kind == RUN }.sortedBy { it.start }
        val laps = rows.filter { it.kind == LAP }
        val timers = rows.filter { it.kind == TIMER }
        val answers = rows.filter { it.kind == ANSWER }
        val missed = rows.filter { it.kind == MISSED }
        val snoozes = rows.filter { it.kind == SNOOZE }

        val perTag = HashMap<String, Long>()
        for (r in runs) {
            val tags = tagsOf(r.subject).ifEmpty { listOf("") }
            for (t in tags) perTag[t] = (perTag[t] ?: 0L) + r.value
        }
        // a lap belongs to ONE run ([runOfLap]): the laps per run add up to the laps
        val lapRuns = laps.groupingBy { runOfLap(runs, it) }.eachCount()
        val lapsPerRun = runs.map { run -> run.start to (lapRuns[run] ?: 0) }

        val weeks = java.util.TreeMap<String, IntArray>()
        fun week(r: UseRows.Row): String {
            val d = java.time.LocalDate.parse(r.localDate)
            return d.minusDays((d.dayOfWeek.value - 1).toLong()).toString()
        }
        for (r in answers) weeks.getOrPut(week(r)) { IntArray(3) }[0]++
        for (r in missed) weeks.getOrPut(week(r)) { IntArray(3) }[1]++
        for (r in snoozes) weeks.getOrPut(week(r)) { IntArray(3) }[2] += r.value.toInt().coerceAtLeast(1)

        return Summary(
            runs = runs.size,
            runSecs = runs.sumOf { it.value },
            perTag = perTag.entries.sortedWith(compareByDescending<Map.Entry<String, Long>> { it.value }.thenBy { it.key }).map { it.key to it.value },
            lapsPerRun = lapsPerRun,
            laps = laps.size,
            timers = timers.size,
            timerSecs = timers.sumOf { it.value },
            answered = answers.size,
            missed = missed.size,
            snoozes = snoozes.sumOf { it.value.toInt().coerceAtLeast(1) },
            meanAnswerSecs = answers.takeIf { it.isNotEmpty() }?.let { a -> a.sumOf { it.value } / a.size },
            alarmWeeks = weeks.entries.map { (k, v) -> k to Triple(v[0], v[1], v[2]) },
            starts = runs.map { it.start to it.value / 60.0 },
            startZones = runs.map { it.tzOffsetMin },
        )
    }
}
