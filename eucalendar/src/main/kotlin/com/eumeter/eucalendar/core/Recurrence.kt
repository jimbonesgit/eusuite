package com.eumeter.eucalendar.core

import com.eumeter.common.FamilyDay
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/**
 * A REPEATING EVENT'S DAYS, worked out from its rule (RFC 5545 §3.3.10, the
 * parts [Rrule] reads). Everything here is in DATES of the event's own
 * clock: the time of day is put back on each date afterwards (Occurrences.kt),
 * so "09:00 every Monday" stays 09:00 on the Mondays the clocks change.
 *
 * The rules kept, each with a test (RecurrenceTest):
 *  - The start is always the first occurrence, whether or not the rule
 *    would land on it (as Google and Outlook read it).
 *  - A day a month does not have is skipped, never moved: "the 31st every
 *    month" has seven occurrences a year; "29 February every year" one in four.
 *  - BYMONTHDAY -1 is the month's last day, whichever it is.
 *  - COUNT counts occurrences from the start, the start included; days taken
 *    out by EXDATE were still counted.
 *  - UNTIL is the last moment an occurrence may start, itself included.
 */
object Recurrence {
    /** How many periods (days, weeks, months, years of the rule) are walked at most in one ask: a rule that lands nowhere ends here. */
    const val MAX_PERIODS = 40_000

    /**
     * The dates of [rule] for an event that starts on [start], in order, [start] first.
     * Ended by COUNT here; UNTIL is the caller's (it may be a moment, not a date).
     * [from]: with no COUNT, periods wholly before this date are stepped over, so a daily
     * event years old costs nothing to show today ([start] is then not given again).
     */
    fun dates(start: LocalDate, rule: Rrule, from: LocalDate? = null): Sequence<LocalDate> = sequence {
        var period = 0L
        if (rule.count == null && from != null && from > start) period = (periodsBetween(start, from, rule) - 1).coerceAtLeast(0)
        var given = 0
        var last: LocalDate? = null
        if (period == 0L) { yield(start); given = 1; last = start }
        var walked = 0
        while (walked++ < MAX_PERIODS) {
            if (rule.count != null && given >= rule.count) return@sequence
            for (d in candidates(start, rule, period)) {
                if (d <= start || (last != null && d <= last)) continue
                if (rule.count != null && given >= rule.count) return@sequence
                yield(d); given++; last = d
            }
            period++
        }
    }

    /** How many whole periods of [rule] lie between [start] and [to] (never more than there are). */
    private fun periodsBetween(start: LocalDate, to: LocalDate, rule: Rrule): Long {
        val unit = when (rule.freq) {
            Freq.DAILY -> ChronoUnit.DAYS.between(start, to)
            Freq.WEEKLY -> ChronoUnit.WEEKS.between(start, to) - 1
            Freq.MONTHLY -> ChronoUnit.MONTHS.between(start.withDayOfMonth(1), to.withDayOfMonth(1)) - 1
            Freq.YEARLY -> (to.year - start.year - 1).toLong()
        }
        return (unit / rule.interval).coerceAtLeast(0)
    }

    /** The rule's dates inside its [n]th period after the start's own (0 = the start's), in order. */
    private fun candidates(start: LocalDate, r: Rrule, n: Long): List<LocalDate> = when (r.freq) {
        Freq.DAILY -> listOf(start.plusDays(n * r.interval)).filter { d ->
            monthOk(r, d) && (r.byMonthDay.isEmpty() || monthDays(r, YearMonth.from(d)).contains(d.dayOfMonth)) &&
                (r.byDay.isEmpty() || r.byDay.any { it.day == d.dayOfWeek })
        }
        Freq.WEEKLY -> {
            val week = start.with(TemporalAdjusters.previousOrSame(r.wkst)).plusWeeks(n * r.interval)
            val days = r.byDay.map { it.day }.ifEmpty { listOf(start.dayOfWeek) }.distinct()
            days.map { week.with(TemporalAdjusters.nextOrSame(it)) }.sorted().filter { monthOk(r, it) }
        }
        Freq.MONTHLY -> {
            val ym = YearMonth.from(start).plusMonths(n * r.interval)
            if (r.byMonth.isNotEmpty() && ym.monthValue !in r.byMonth) emptyList() else setPos(r, inMonth(start, r, ym))
        }
        Freq.YEARLY -> {
            val year = start.year + (n * r.interval).toInt()
            val all = if (r.byMonth.isEmpty() && r.byDay.isNotEmpty() && r.byMonthDay.isEmpty()) {
                // weekdays of the YEAR: "20MO" is its twentieth Monday, "MO" every Monday
                r.byDay.flatMap { wd -> nth(weekdaysOfYear(year, wd.day), wd.ordinal) }.distinct().sorted()
            } else {
                r.byMonth.ifEmpty { listOf(start.monthValue) }.distinct().sorted().flatMap { m -> inMonth(start, r, YearMonth.of(year, m)) }
            }
            setPos(r, all)
        }
    }

    private fun monthOk(r: Rrule, d: LocalDate) = r.byMonth.isEmpty() || d.monthValue in r.byMonth

    /** BYMONTHDAY as days this month has: 31 in a 30-day month is none; -1 is the last day. */
    private fun monthDays(r: Rrule, ym: YearMonth): List<Int> {
        val len = ym.lengthOfMonth()
        return r.byMonthDay.mapNotNull { d -> when { d in 1..len -> d; d < 0 && -d <= len -> len + d + 1; else -> null } }.distinct().sorted()
    }

    /** The rule's dates inside one month. */
    private fun inMonth(start: LocalDate, r: Rrule, ym: YearMonth): List<LocalDate> = when {
        r.byMonthDay.isNotEmpty() && r.byDay.isNotEmpty() ->
            // both: the listed days of the month that are also one of the weekdays ("Friday the 13th")
            monthDays(r, ym).map(ym::atDay).filter { d -> r.byDay.any { it.day == d.dayOfWeek } }
        r.byMonthDay.isNotEmpty() -> monthDays(r, ym).map(ym::atDay)
        r.byDay.isNotEmpty() -> r.byDay.flatMap { wd -> nth(weekdaysOfMonth(ym, wd.day), wd.ordinal) }.distinct().sorted()
        // nothing said: the start's own day of the month, in the months that have it
        else -> if (start.dayOfMonth <= ym.lengthOfMonth()) listOf(ym.atDay(start.dayOfMonth)) else emptyList()
    }

    private fun weekdaysOfMonth(ym: YearMonth, day: DayOfWeek): List<LocalDate> {
        val first = ym.atDay(1).with(TemporalAdjusters.nextOrSame(day))
        return generateSequence(first) { it.plusWeeks(1) }.takeWhile { YearMonth.from(it) == ym }.toList()
    }

    private fun weekdaysOfYear(year: Int, day: DayOfWeek): List<LocalDate> {
        val first = LocalDate.of(year, 1, 1).with(TemporalAdjusters.nextOrSame(day))
        return generateSequence(first) { it.plusWeeks(1) }.takeWhile { it.year == year }.toList()
    }

    /** The [ordinal]th of [all] (1 = first, -1 = last), or all of them for 0. */
    private fun nth(all: List<LocalDate>, ordinal: Int): List<LocalDate> = when {
        ordinal == 0 -> all
        ordinal > 0 -> listOfNotNull(all.getOrNull(ordinal - 1))
        else -> listOfNotNull(all.getOrNull(all.size + ordinal))
    }

    /** BYSETPOS: of a period's dates, only the ones at these places (1 = first, -1 = last). */
    private fun setPos(r: Rrule, all: List<LocalDate>): List<LocalDate> =
        if (r.bySetPos.isEmpty()) all else r.bySetPos.flatMap { nth(all, it) }.distinct().sorted()

    /** Words for a rule, as a row under an event says it: "Every week on Mon, Wed", "Every 2 months on the last Fri", "Every year, 10 times". */
    fun words(r: Rrule, start: LocalDate): String {
        val unit = when (r.freq) { Freq.DAILY -> "day"; Freq.WEEKLY -> "week"; Freq.MONTHLY -> "month"; Freq.YEARLY -> "year" }
        val every = if (r.interval == 1) "Every $unit" else "Every ${r.interval} ${unit}s"
        fun dayWord(w: WeekdayNum) = (when (w.ordinal) { 0 -> ""; -1 -> "last "; 1 -> "1st "; 2 -> "2nd "; 3 -> "3rd "; else -> "${w.ordinal}th " }) + DAY_WORDS.getValue(w.day)
        val on = buildList {
            if (r.byMonth.isNotEmpty()) add("in " + r.byMonth.joinToString(", ") { MONTH_WORDS[it - 1] })
            if (r.byMonthDay.isNotEmpty()) add("on the " + r.byMonthDay.joinToString(", ") { if (it == -1) "last day" else if (it < 0) "${-it} from the end" else it.toString() })
            if (r.byDay.isNotEmpty()) add((if (r.byDay.any { it.ordinal != 0 }) "on the " else "on ") + r.byDay.joinToString(", ", transform = ::dayWord))
            if (r.bySetPos.isNotEmpty()) add("(" + r.bySetPos.joinToString(", ") { if (it == -1) "the last of them" else if (it == 1) "the first of them" else "number $it of them" } + ")")
        }.joinToString(" ")
        val ends = when {
            r.count != null -> if (r.count == 1) ", once" else ", ${r.count} times"
            r.until != null -> ", until ${r.until.date}"
            else -> ""
        }
        return listOf(every, on).filter { it.isNotBlank() }.joinToString(" ") + ends
    }

    private val DAY_WORDS = mapOf(
        DayOfWeek.MONDAY to "Mon", DayOfWeek.TUESDAY to "Tue", DayOfWeek.WEDNESDAY to "Wed", DayOfWeek.THURSDAY to "Thu",
        DayOfWeek.FRIDAY to "Fri", DayOfWeek.SATURDAY to "Sat", DayOfWeek.SUNDAY to "Sun",
    )
    private val MONTH_WORDS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
}

/**
 * ONE EVENT ON ONE DAY (or days), as a screen shows it: an occurrence of a
 * repeating event, or a single event. [startMs]/[endMs] are instants (for a
 * date: its first moment, and the first moment after its last day, on the
 * device's clock); [firstDay]..[lastDay] are the days it touches on the
 * device's clock, both included.
 *
 * THE PERSON'S DAYS, NOT MIDNIGHT'S (Jim, 2026-12-21: "a 1am flight is
 * really kind of part of the day before"): a timed occurrence's days are
 * found by the family's one rule (eu-common FamilyDay) with the day end it
 * was asked with, so with a day that ends at 04:00, 01:00 on Sunday has
 * Saturday as its day, and a party from 22:00 to 03:00 is one day's, not
 * two. [start], [end], [startMs] and [endMs] are the real clock's and never
 * move. A DATE (all day) is a calendar date and stays where it is.
 */
data class Occurrence(
    val event: Event,
    /** This occurrence's own start and end, in the event's terms (date, zone or floating). */
    val start: EvTime,
    val end: EvTime,
    val startMs: Long,
    val endMs: Long,
    val firstDay: LocalDate,
    val lastDay: LocalDate,
) {
    val allDay: Boolean get() = start.allDay
}

object Occurrences {

    /**
     * Every occurrence of [events] (one calendar's: an event and its changed occurrences share a uid) that
     * touches a day from [from] to [to], both included, on a device in [zone]. In time order within the list's
     * own order: all-day first is the screen's business, not decided here.
     */
    fun between(events: List<Event>, from: LocalDate, to: LocalDate, zone: ZoneId, dayEnd: Int = 0): List<Occurrence> {
        val out = ArrayList<Occurrence>()
        val changed = events.filter { it.recurrenceId != null }.groupBy { it.uid }
        for (e in events) {
            if (e.cancelled) continue
            if (e.recurrenceId != null) {
                // a changed occurrence stands where it now is
                one(e, e.start, zone, dayEnd)?.takeIf { touches(it, from, to) }?.let { out += it }
                continue
            }
            val gone = HashSet<String>()
            changed[e.uid]?.forEach { gone += key(it.recurrenceId!!, zone) }
            e.exdates.forEach { gone += key(it, zone) }
            // a DATE taken out of a timed event takes that day's occurrence (some exporters write it so)
            val goneDays = if (e.allDay) emptySet() else
                (e.exdates + changed[e.uid].orEmpty().mapNotNull { it.recurrenceId }).filter { it.allDay }.map { it.date }.toSet()
            for (s in starts(e, from, to, zone)) {
                if (key(s, zone) in gone || s.date in goneDays) continue
                one(e, s, zone, dayEnd)?.takeIf { touches(it, from, to) }?.let { out += it }
            }
        }
        return out
    }

    /** The first occurrence of [e] that starts at or after [afterMs], or null when there is none within [horizonDays]. */
    fun nextStart(events: List<Event>, e: Event, afterMs: Long, zone: ZoneId, horizonDays: Long = 400, dayEnd: Int = 0): Occurrence? {
        // a day early: with a day that ends after midnight, the next start may belong to the day before the clock's date
        val from = java.time.Instant.ofEpochMilli(afterMs).atZone(zone).toLocalDate().minusDays(1)
        val same = events.filter { it.uid == e.uid }
        return between(same, from, from.plusDays(horizonDays + 1), zone, dayEnd).filter { it.startMs >= afterMs }.minByOrNull { it.startMs }
    }

    private fun touches(o: Occurrence, from: LocalDate, to: LocalDate) = o.firstDay <= to && o.lastDay >= from

    private fun key(t: EvTime, zone: ZoneId): String = if (t.allDay) "D" + t.date else "T" + t.instant(zone).toEpochMilli()

    /** The starts of [e] that could touch [from]..[to]: its rule's days and its extra days (RDATE), each once, in order. */
    private fun starts(e: Event, from: LocalDate, to: LocalDate, zone: ZoneId): List<EvTime> {
        val lengthDays = ChronoUnit.DAYS.between(e.start.date, e.endOrDefault.date).coerceAtLeast(0)
        // dates are the event's own clock's; the device's may be most of a day away either side, and the
        // person's day may end most of a day after midnight
        val first = from.minusDays(lengthDays + 3)
        val lastDay = to.plusDays(3)
        val found = LinkedHashMap<String, EvTime>()
        val rule = e.rrule
        if (rule == null) found[key(e.start, zone)] = e.start
        else for (d in Recurrence.dates(e.start.date, rule, first)) {
            if (d > lastDay) break
            val s = e.start.onDate(d)
            // the start itself always happens, even under an UNTIL that is already behind it
            if (rule.until != null && d != e.start.date && after(s, rule.until, zone)) break
            if (d >= first) found[key(s, zone)] = s
        }
        for (r in e.rdates) {
            // an extra day given as a date takes the event's own time of day
            val s = if (r.allDay && !e.allDay) e.start.onDate(r.date) else r
            if (s.allDay == e.allDay) found.putIfAbsent(key(s, zone), s)
        }
        return found.values.sortedBy { it.instant(zone) }
    }

    /** Is [s] past the rule's last moment? A date UNTIL holds the whole of that day. */
    private fun after(s: EvTime, until: EvTime, zone: ZoneId): Boolean =
        if (until.allDay || s.allDay) s.date > until.date else s.instant(zone) > until.instant(zone)

    /** [e] taking place from [s]: its length kept, placed on the person's days on the device's clock ([dayEnd]: minutes after midnight). */
    private fun one(e: Event, s: EvTime, zone: ZoneId, dayEnd: Int): Occurrence? = runCatching {
        if (e.allDay) {
            val days = ChronoUnit.DAYS.between(e.start.date, e.endOrDefault.date).coerceAtLeast(1)
            val end = s.copy(date = s.date.plusDays(days))
            Occurrence(e, s, end, s.date.atStartOfDay(zone).toInstant().toEpochMilli(), end.date.atStartOfDay(zone).toInstant().toEpochMilli(), s.date, end.date.minusDays(1))
        } else {
            val length = java.time.Duration.between(e.start.instant(zone), e.endOrDefault.instant(zone)).let { if (it.isNegative) java.time.Duration.ZERO else it }
            val end = s.plus(length)
            val a = s.instant(zone); val b = a.plus(length)
            val firstDay = FamilyDay.dateOf(a.toEpochMilli(), zone, dayEnd)
            // an event that ends exactly when a day ends does not touch the day that begins there
            val lastDay = FamilyDay.dateOf((if (b > a) b.minusMillis(1) else b).toEpochMilli(), zone, dayEnd)
            Occurrence(e, s, end, a.toEpochMilli(), b.toEpochMilli(), firstDay, lastDay)
        }
    }.getOrNull()
}
