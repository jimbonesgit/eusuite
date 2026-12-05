package com.eumeter.ui.time

import java.util.Calendar

/**
 * TYPED TIMES AND DAYS — what the reminder editor's quiet fields accept.
 * The dial and the calendar are still there behind a chevron, but the
 * fields are for TYPING (Jim, 2026-09-23: "should be able to type
 * dates/times easily"). Both parsers are lenient about form and strict
 * about meaning: anything they return is a real clock time or a real day,
 * and anything ambiguous is rejected rather than guessed.
 */

/**
 * "17:00", "1700", "5pm", "4:30pm", "430", "16.30", "5 pm", "noon" →
 * "HH:mm"; null when it is not a time. Bare numbers are 24-hour ("430" is
 * 04:30 — add "pm" for the afternoon); the field shows the result at once,
 * so a wrong reading is seen, never silently kept.
 */
fun parseTypedTime(raw: String): String? {
    val s = raw.trim().lowercase().replace(" ", "").replace(".", ":")
    if (s.isEmpty()) return null
    when (s) {
        "noon", "midday" -> return "12:00"
        "midnight" -> return "00:00"
    }
    val m = Regex("^(\\d{1,4})(?::(\\d{1,2}))?(am|pm|a|p)?$").find(s) ?: return null
    val digits = m.groupValues[1]
    val sepMinutes = m.groupValues[2]
    val suffix = m.groupValues[3]
    var hour: Int
    var minute: Int
    if (sepMinutes.isNotEmpty()) {
        if (digits.length > 2) return null
        hour = digits.toInt(); minute = sepMinutes.toInt()
    } else when (digits.length) {
        1, 2 -> { hour = digits.toInt(); minute = 0 }
        3    -> { hour = digits.substring(0, 1).toInt(); minute = digits.substring(1).toInt() }
        else -> { hour = digits.substring(0, 2).toInt(); minute = digits.substring(2).toInt() }
    }
    if (suffix.isNotEmpty()) {
        if (hour !in 1..12) return null
        val pm = suffix.startsWith("p")
        if (pm && hour < 12) hour += 12
        if (!pm && hour == 12) hour = 0
    }
    if (hour !in 0..23 || minute !in 0..59) return null
    return "%02d:%02d".format(hour, minute)
}

private val MONTHS = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
private val WEEKDAYS = listOf("mon", "tue", "wed", "thu", "fri", "sat", "sun")

/**
 * "24 sep", "sep 24", "24/9", "24/09/2026", "2026-09-24", "24", "today",
 * "tomorrow", "fri", "wed 24 sep" → "YYYY-MM-DD"; null when it is not a
 * day. Day-first everywhere ("24/9" is 24 September). A day with no year
 * is the NEXT such day: "1 jan" typed in September is next January, and a
 * bare "24" is the 24th of this month, or of next month once it has
 * passed. A weekday name is the next one after today.
 */
fun parseTypedDate(raw: String, today: Calendar = Calendar.getInstance()): String? {
    var s = raw.trim().lowercase().replace(Regex("\\s+"), " ")
    if (s.isEmpty()) return null
    val base = (today.clone() as Calendar).apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }
    fun iso(c: Calendar) = "%04d-%02d-%02d".format(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
    fun plusDays(n: Int) = (base.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, n) }
    when (s) {
        "today", "tod", "now" -> return iso(base)
        "tomorrow", "tmrw", "tmr", "tom", "tmw" -> return iso(plusDays(1))
    }
    // A weekday on its own, or "next fri".
    Regex("^(?:next )?([a-z]+)$").find(s)?.let { m ->
        val idx = weekdayIndex(m.groupValues[1]) ?: return@let
        val todayIdx = (base.get(Calendar.DAY_OF_WEEK) + 5) % 7   // Calendar: SUN=1 … → mon=0
        val ahead = ((idx - todayIdx) + 7) % 7
        return iso(plusDays(if (ahead == 0) 7 else ahead))
    }
    // A leading weekday name ("wed 24 sep") names WHICH 24 Sep when no
    // year is given: the one that falls on that weekday, nearest today.
    // That is how a day the field itself showed ("Sun 29 Nov") reads back
    // as the same day once it has passed, never as next year's 29 Nov
    // (Jim, 2026-11-30: a passed reminder "now says its in 364 days").
    var weekday: Int? = null
    if (" " in s) weekdayIndex(s.substringBefore(" ").trimEnd(','))?.let { weekday = it; s = s.substringAfter(" ") }
    Regex("^(\\d{4})[-/.](\\d{1,2})[-/.](\\d{1,2})$").find(s)?.let { m ->
        return validDay(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
    }
    Regex("^(\\d{1,2})[-/.](\\d{1,2})(?:[-/.](\\d{2}|\\d{4}))?$").find(s)?.let { m ->
        val y = m.groupValues[3].ifEmpty { null }?.toInt()?.let { if (it < 100) 2000 + it else it }
        return nextSuchDay(base, y, m.groupValues[2].toInt(), m.groupValues[1].toInt(), weekday)
    }
    // "24 sep [2026]" / "24th september" / "sep 24[, 2026]"
    Regex("^(\\d{1,2})(?:st|nd|rd|th)? ([a-z]+)(?:,? (\\d{4}))?$").find(s)?.let { m ->
        val mo = monthIndex(m.groupValues[2]) ?: return null
        return nextSuchDay(base, m.groupValues[3].ifEmpty { null }?.toInt(), mo, m.groupValues[1].toInt(), weekday)
    }
    Regex("^([a-z]+) (\\d{1,2})(?:st|nd|rd|th)?(?:,? (\\d{4}))?$").find(s)?.let { m ->
        val mo = monthIndex(m.groupValues[1]) ?: return null
        return nextSuchDay(base, m.groupValues[3].ifEmpty { null }?.toInt(), mo, m.groupValues[2].toInt(), weekday)
    }
    // A bare day of the month.
    Regex("^(\\d{1,2})(?:st|nd|rd|th)?$").find(s)?.let { m ->
        val d = m.groupValues[1].toInt()
        val thisMonth = validDay(base.get(Calendar.YEAR), base.get(Calendar.MONTH) + 1, d)
        if (thisMonth != null && thisMonth >= iso(base)) return thisMonth
        val next = (base.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, 1); add(Calendar.MONTH, 1) }
        return validDay(next.get(Calendar.YEAR), next.get(Calendar.MONTH) + 1, d)
    }
    return null
}

private fun monthIndex(name: String): Int? {
    if (name.length < 3) return null
    return MONTHS.indexOfFirst { longMonth(it).startsWith(name) }.takeIf { it >= 0 }?.plus(1)
}

private fun longMonth(short: String) = when (short) {
    "jan" -> "january"; "feb" -> "february"; "mar" -> "march"; "apr" -> "april"; "may" -> "may"
    "jun" -> "june"; "jul" -> "july"; "aug" -> "august"; "sep" -> "september"; "oct" -> "october"
    "nov" -> "november"; else -> "december"
}

private fun weekdayIndex(name: String): Int? {
    if (name.length < 3) return null
    val long = listOf("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday")
    return WEEKDAYS.indexOfFirst { name.startsWith(it) }.takeIf { it >= 0 && long[it].startsWith(name) }
}

/** The day as ISO if it exists on the calendar, else null (no 31 Feb). */
private fun validDay(y: Int, mo: Int, d: Int): String? {
    if (mo !in 1..12 || d !in 1..31) return null
    val c = Calendar.getInstance().apply { isLenient = false; clear(); set(y, mo - 1, d) }
    return runCatching { c.timeInMillis; "%04d-%02d-%02d".format(y, mo, d) }.getOrNull()
}

/** Month + day with no year: this year if it is today or later, else next
 *  year — unless a [weekday] (0 = Mon) was given, which picks the year
 *  (this or next) whose day falls on it; no match, the usual rule. */
private fun nextSuchDay(base: Calendar, y: Int?, mo: Int, d: Int, weekday: Int? = null): String? {
    if (y != null) return validDay(y, mo, d)
    val year = base.get(Calendar.YEAR)
    if (weekday != null) {
        val todayDay = java.time.LocalDate.of(year, base.get(Calendar.MONTH) + 1, base.get(Calendar.DAY_OF_MONTH))
        // this year or next only: another year is shown WITH its year
        // (isoDateLabel), and a mistyped weekday must never land in the past
        listOf(year, year + 1)
            .mapNotNull { yy -> validDay(yy, mo, d)?.let { java.time.LocalDate.parse(it) } }
            .filter { it.dayOfWeek.value - 1 == weekday }
            .minByOrNull { kotlin.math.abs(java.time.temporal.ChronoUnit.DAYS.between(todayDay, it)) }
            ?.let { return it.toString() }
    }
    val todayIso = "%04d-%02d-%02d".format(year, base.get(Calendar.MONTH) + 1, base.get(Calendar.DAY_OF_MONTH))
    val thisYear = validDay(year, mo, d)
    if (thisYear != null && thisYear >= todayIso) return thisYear
    return validDay(year + 1, mo, d) ?: thisYear
}

/** "17:00" minus 30 → "16:30"; never crosses midnight (floors at 00:00). */
fun minutesBefore(time: String, minutes: Int): String {
    val p = time.split(":")
    val h = p.getOrNull(0)?.toIntOrNull() ?: return time
    val m = p.getOrNull(1)?.toIntOrNull() ?: 0
    val total = (h * 60 + m - minutes).coerceAtLeast(0)
    return "%02d:%02d".format(total / 60, total % 60)
}


/**
 * Which day a one-off with NO chosen day will go off on, as its field's ghost
 * text: "Today" while the time is still ahead of the clock, "Tomorrow" once it
 * has passed. The day is assumed, never hidden (Jim, 2026-10-09: "it's never
 * hidden, just assumes it's next of the time unless specified a day"). With no
 * time there is nothing to be next of, so the field just says "Day".
 */
fun assumedDayLabel(type: String, time: String, now: Calendar = Calendar.getInstance()): String {
    if (type == "none" || time.isBlank()) return "Day"
    val m = Regex("^(\\d{1,2}):(\\d{2})$").find(time.trim()) ?: return "Day"
    val at = m.groupValues[1].toInt() * 60 + m.groupValues[2].toInt()
    val nowMin = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
    return if (at > nowMin) "Today" else "Tomorrow"
}

/**
 * True when a one-off's CHOSEN day (and time, if it has one) is already behind
 * the clock — the moment the little "already passed" note is for. An assumed
 * day is always ahead by construction, so a blank date is never "passed".
 */
fun scheduleHasPassed(type: String, time: String, date: String, now: Calendar = Calendar.getInstance()): Boolean {
    if (type != "once" && type != "none") return false
    if (date.isBlank()) return false
    val today = "%04d-%02d-%02d".format(now.get(Calendar.YEAR), now.get(Calendar.MONTH) + 1, now.get(Calendar.DAY_OF_MONTH))
    if (date < today) return true
    if (date > today || type == "none") return false
    val m = Regex("^(\\d{1,2}):(\\d{2})$").find(time.trim()) ?: return false
    val at = m.groupValues[1].toInt() * 60 + m.groupValues[2].toInt()
    return at <= now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
}


/**
 * What leaving a typed field should send up: the reading of [text], or
 * null when nothing is to be sent. TEXT THE FIELD ITSELF SHOWED IS NOT AN
 * ENTRY: a day shown as "Sun 29 Nov" carries no year, and reading it back
 * on 30 Nov named next year's 29 Nov — so merely tapping into a passed
 * reminder's day and away again moved it a year on (Jim, 2026-11-30).
 * Only what the person changed is read.
 */
fun typedFieldCommitOnLeave(
    text: String,
    committed: String,
    display: (String) -> String,
    parse: (String) -> String?,
): String? {
    val t = text.trim()
    if (t.isEmpty()) return null
    if (committed.isNotEmpty() && t == display(committed).trim()) return null
    val v = parse(t) ?: return null
    return v.takeIf { it != committed }
}

/** The day a one-off with no chosen day will go off on, as "YYYY-MM-DD":
 *  today while [time] is still ahead of the clock, else tomorrow — what the
 *  day prompt opens on after a time is picked. */
fun assumedDayIso(time: String, now: Calendar = Calendar.getInstance()): String {
    val m = Regex("^(\\d{1,2}):(\\d{2})$").find(time.trim())
    val at = m?.let { it.groupValues[1].toInt() * 60 + it.groupValues[2].toInt() }
    val nowMin = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
    val day = (now.clone() as Calendar).apply { if (at != null && at <= nowMin) add(Calendar.DAY_OF_MONTH, 1) }
    return "%04d-%02d-%02d".format(day.get(Calendar.YEAR), day.get(Calendar.MONTH) + 1, day.get(Calendar.DAY_OF_MONTH))
}
