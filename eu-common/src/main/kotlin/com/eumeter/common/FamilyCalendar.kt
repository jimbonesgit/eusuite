package com.eumeter.common

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/**
 * EUCALENDAR ⇄ EUMETER: the days' events, lent to eumeter's calendar glance
 * (docs/EUCALENDAR.md §6; Jim, 2026-12-08: "linking to dropdown calendar in
 * eumeter when you tap top bar").
 *
 * eumeter's glance (ui-core time/CalendarGlance.kt, the card a tap on the
 * greeting opens) asks eucalendar what is on the days it shows, and offers
 * one row, "Open eucalendar", for the day looked at. With eucalendar absent
 * the glance is exactly what it was.
 *
 * This file is the SHAPE both sides read and write (plain Kotlin + org.json,
 * tested on the JVM):
 *
 *  - [OP_EVENTS] arg "<from>..<to>" (ISO dates, both included, at most
 *    [MAX_DAYS] apart) → under [KEY_JSON], the days that have anything, each
 *    with at most [MAX_PER_DAY] rows in the day's own order and the count of
 *    the [Day.more] left out. A row is a title, whether it is all day, its
 *    start and end as the clock reads them ("09:30"; "" for all day), the
 *    calendar's name and its dot colour.
 *
 * A WINDOW, NEVER A COPY: eumeter shows these rows while the card is open and
 * keeps none of them (nothing enters the record). eucalendar answers eumeter
 * alone ([mayAsk]: the caller as Android names it), and only while its own
 * switch "Show my events in eumeter's calendar" is on. On a computer the
 * family socket is the person's own programs only, and eucalendar answers
 * while it runs.
 *
 * Opening: [dayLink] `eu://eucalendar/day/<yyyy-MM-dd>`, [eventLink]
 * `eu://eucalendar/event/<calendar>/<uid>`.
 */
object FamilyCalendar {
    const val OP_EVENTS = "events"
    const val KEY_JSON = "json"

    const val LINK_DAY = "day"
    const val LINK_EVENT = "event"

    /** The widest window one ask may name (a month's six weeks, with room). */
    const val MAX_DAYS = 62
    /** Rows per day in an answer; the rest are counted in [Day.more]. */
    const val MAX_PER_DAY = 5
    /** A title is cut to this many characters in an answer (a line in a small card; the socket's 64 KB line). */
    const val TITLE_MAX = 60
    /** A link longer than this stays out of an answer (the row then opens its day), as do all of them in an answer near the socket's line. */
    private const val LINK_MAX = 400
    private const val JSON_MAX = 56_000

    fun dayLink(date: LocalDate): EuLink = EuLink(EuApps.EUCALENDAR.name, LINK_DAY, date.toString())

    /** One event of eucalendar's own or of an imported file. [calendar] is eucalendar's id for the calendar it lives in. */
    fun eventLink(calendar: String, uid: String, label: String? = null, on: LocalDate? = null): EuLink =
        EuLink(EuApps.EUCALENDAR.name, LINK_EVENT, "$calendar/$uid", label, if (on == null) emptyMap() else mapOf(PARAM_ON to on.toString()))

    /** Which day of a repeating event a link means; null = its next one. */
    private const val PARAM_ON = "on"
    fun eventDay(link: EuLink?): LocalDate? = link?.params?.get(PARAM_ON)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    /** The day a link names, or null when it is not a [dayLink]. */
    fun dayOf(link: EuLink?): LocalDate? =
        link?.takeIf { EuApps.byName(it.app) == EuApps.EUCALENDAR && it.kind == LINK_DAY }?.let { runCatching { LocalDate.parse(it.id) }.getOrNull() }

    /** (calendar id, event uid) of an [eventLink], or null. The uid may hold slashes of its own. */
    fun eventOf(link: EuLink?): Pair<String, String>? {
        val id = link?.takeIf { EuApps.byName(it.app) == EuApps.EUCALENDAR && it.kind == LINK_EVENT }?.id ?: return null
        val cal = id.substringBefore('/'); val uid = id.substringAfter('/', "")
        return if (cal.isBlank() || uid.isBlank()) null else cal to uid
    }

    fun window(from: LocalDate, to: LocalDate): String = "$from..$to"

    /** "<from>..<to>" → the two days; null when it is not one, runs backwards, or is wider than [MAX_DAYS]. */
    fun parseWindow(arg: String?): Pair<LocalDate, LocalDate>? = runCatching {
        val p = (arg ?: return null).split("..")
        if (p.size != 2) return null
        val from = LocalDate.parse(p[0].trim()); val to = LocalDate.parse(p[1].trim())
        if (to < from || to.toEpochDay() - from.toEpochDay() > MAX_DAYS) null else from to to
    }.getOrNull()

    /**
     * THE MARK A CLOCK TIME WEARS when it is on another calendar date than the day it is shown under: that date's
     * short weekday ("Sun" in "Sun 01:00"). One wording, in eucalendar's own rows and in eumeter's glance.
     */
    fun dayMark(date: LocalDate): String = date.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault())

    /** True when [callerPackage] (as Android names it) may read the days: eumeter alone. */
    fun mayAsk(callerPackage: String?): Boolean = callerPackage != null && callerPackage == EuApps.EUMETER.androidPackage

    data class Row(
        val title: String,
        val allDay: Boolean,
        /** "HH:mm" as the device's clock reads it; "" for an all-day event. */
        val start: String = "",
        val end: String = "",
        val calendar: String = "",
        /** "#RRGGBB", the calendar's dot. */
        val color: String = "",
        /** The event's own page in eucalendar ([eventLink]); "" when it cannot be named. */
        val link: String = "",
        /**
         * THE REAL CALENDAR DATE of [start] ("2026-12-27") when it is not the day the row stands under: a person's
         * day may end after midnight (eu-common FamilyDay), so 01:00 on Sunday stands under Saturday. The time is
         * then never written bare ([span]: "Sun 01:00"). "" = the day itself.
         */
        val startOn: String = "",
        /** The same for [end]. */
        val endOn: String = "",
    ) {
        /**
         * "09:30", "09:30–10:15", or "" for an all-day event: the row's time as a glance writes it. A time on
         * another calendar date than the day it stands under carries that date's weekday: "Sun 01:00", "22:00–Sun 03:00".
         */
        val span: String get() = if (allDay || start.isBlank()) "" else if (end.isBlank()) marked(start, startOn) else marked(start, startOn) + "–" + marked(end, endOn)

        /** [color] as 0xRRGGBB, or null when the row carries none. */
        val rgb: Int? get() = color.removePrefix("#").takeIf { it.length == 6 }?.toIntOrNull(16)

        fun toJson(): JSONObject = JSONObject().put("title", title.take(TITLE_MAX)).apply {
            if (allDay) put("allDay", true)
            if (start.isNotBlank()) put("start", start)
            if (end.isNotBlank()) put("end", end)
            if (startOn.isNotBlank()) put("startOn", startOn)
            if (endOn.isNotBlank()) put("endOn", endOn)
            if (calendar.isNotBlank()) put("calendar", calendar.take(TITLE_MAX))
            if (color.isNotBlank()) put("color", color)
            if (link.isNotBlank() && link.length <= LINK_MAX) put("link", link)
        }

        companion object {
            fun from(o: JSONObject): Row = Row(
                title = o.optString("title").take(TITLE_MAX), allDay = o.optBoolean("allDay", false),
                start = o.optString("start").takeIf(::isClock).orEmpty(), end = o.optString("end").takeIf(::isClock).orEmpty(),
                calendar = o.optString("calendar").take(TITLE_MAX),
                color = o.optString("color").takeIf { Regex("^#[0-9a-fA-F]{6}$").matches(it) }.orEmpty(),
                link = o.optString("link").takeIf { eventOf(EuLink.parse(it)) != null }.orEmpty(),
                startOn = o.optString("startOn").takeIf(::isDate).orEmpty(), endOn = o.optString("endOn").takeIf(::isDate).orEmpty(),
            )
            private fun isDate(s: String) = runCatching { LocalDate.parse(s) }.isSuccess
            private fun marked(clock: String, on: String): String =
                runCatching { LocalDate.parse(on) }.getOrNull()?.let { dayMark(it) + " " + clock } ?: clock
            private fun isClock(s: String) = Regex("^\\d{2}:\\d{2}$").matches(s)
        }
    }

    data class Day(val date: LocalDate, val rows: List<Row>, val more: Int = 0) {
        /** Everything on the day, the rows left out included. */
        val count: Int get() = rows.size + more
    }

    /** A day's rows cut to [MAX_PER_DAY], the rest counted. */
    fun dayOf(date: LocalDate, all: List<Row>): Day = Day(date, all.take(MAX_PER_DAY), (all.size - MAX_PER_DAY).coerceAtLeast(0))

    fun toJson(days: List<Day>): String {
        val whole = write(days)
        return if (whole.length <= JSON_MAX) whole else write(days.map { d -> d.copy(rows = d.rows.map { it.copy(link = "") }) })
    }

    private fun write(days: List<Day>): String = JSONObject().put("v", 1).put("days", JSONArray().apply {
        for (d in days) if (d.count > 0) put(JSONObject().put("date", d.date.toString()).put("rows", JSONArray().apply { d.rows.take(MAX_PER_DAY).forEach { put(it.toJson()) } }).apply {
            if (d.more > 0) put("more", d.more)
        })
    }).toString()

    /** The answer by day; null when it is not one (absent). A day that cannot be read is left out, never a failure of the rest. */
    fun parse(text: String?): Map<LocalDate, Day>? = runCatching {
        val a = JSONObject(text ?: return null).optJSONArray("days") ?: return null
        val out = LinkedHashMap<LocalDate, Day>()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val date = runCatching { LocalDate.parse(o.optString("date")) }.getOrNull() ?: continue
            val rows = o.optJSONArray("rows")?.let { r -> (0 until r.length()).mapNotNull { r.optJSONObject(it)?.let(Row::from) } }.orEmpty().take(MAX_PER_DAY)
            out[date] = Day(date, rows, o.optInt("more", 0).coerceAtLeast(0))
        }
        out
    }.getOrNull()
}
