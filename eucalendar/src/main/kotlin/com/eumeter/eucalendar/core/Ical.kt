package com.eumeter.eucalendar.core

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * CALENDAR FILES (.ics, iCalendar, RFC 5545), read and written by rule: our
 * own small reader, no library. Google Calendar, Outlook, Apple's Calendar
 * and every other service export this form; it is how their calendars come
 * into eucalendar's shared space (docs/EUCALENDAR.md §3).
 *
 * What is read of an event: when it is (DTSTART, DTEND or DURATION: a date,
 * a time in a named zone, a UTC time, or a "floating" time with no zone),
 * SUMMARY, LOCATION, DESCRIPTION, UID, STATUS, how it repeats (RRULE, EXDATE,
 * RDATE; Recurrence.kt), the changed occurrences of a repeating event
 * (RECURRENCE-ID) and the first reminder before it (VALARM).
 *
 * WHAT IS NOT UNDERSTOOD IS KEPT, NEVER A CRASH: an event's other properties
 * and the file's other components (VTIMEZONE, VTODO, …) are held as the lines
 * they were and written back out on export; a VEVENT that cannot be placed
 * in time is counted ([IcalFile.skipped]) and the rest still comes in. A
 * file that is not a calendar is [parse]'s null.
 *
 * Plain Kotlin, tested on the JVM (IcalTest).
 */
object Ical {

    /** One content line: `NAME;PARAM=value;…:VALUE`. Names upper-cased; a quoted parameter value without its quotes. */
    data class Line(val name: String, val params: Map<String, String>, val value: String, val raw: String)

    /**
     * The logical lines of [text]: CRLF, LF or CR ends, and a line that starts with a space or a tab
     * continues the one before (RFC 5545 §3.1 "folding"). Empty lines are dropped.
     */
    fun unfold(text: String): List<String> {
        val out = ArrayList<StringBuilder>()
        for (physical in text.removePrefix("﻿").split("\r\n", "\n", "\r")) {
            if (physical.isEmpty()) continue
            if ((physical[0] == ' ' || physical[0] == '\t') && out.isNotEmpty()) out.last().append(physical, 1, physical.length)
            else out += StringBuilder(physical)
        }
        return out.map { it.toString() }
    }

    /** [raw] as a content line; null when it has no name or no colon. */
    fun line(raw: String): Line? {
        var quoted = false
        var colon = -1
        val cuts = ArrayList<Int>()   // the semicolons outside quotes, before the colon
        for (i in raw.indices) {
            val c = raw[i]
            if (c == '"') quoted = !quoted
            else if (!quoted && c == ';') cuts += i
            else if (!quoted && c == ':') { colon = i; break }
        }
        if (colon <= 0) return null
        val bounds = cuts + colon
        val name = raw.substring(0, bounds[0]).trim().uppercase()
        if (name.isEmpty()) return null
        val params = LinkedHashMap<String, String>()
        for (k in 0 until bounds.size - 1) {
            val p = raw.substring(bounds[k] + 1, bounds[k + 1])
            val eq = p.indexOf('=')
            if (eq <= 0) continue
            params[p.substring(0, eq).trim().uppercase()] = p.substring(eq + 1).trim().removeSurrounding("\"")
        }
        return Line(name, params, raw.substring(colon + 1), raw)
    }

    /** TEXT as a person reads it: `\n` a new line, `\,` `\;` `\\` the character itself. */
    fun unescape(s: String): String {
        if ('\\' !in s) return s
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (val n = s[i + 1]) { 'n', 'N' -> out.append('\n'); else -> out.append(n) }
                i += 2
            } else { out.append(c); i++ }
        }
        return out.toString()
    }

    fun escape(s: String): String = buildString(s.length + 8) {
        for (c in s.replace("\r\n", "\n").replace('\r', '\n')) when (c) {
            '\\' -> append("\\\\"); ';' -> append("\\;"); ',' -> append("\\,"); '\n' -> append("\\n")
            else -> append(c)
        }
    }

    /** A line cut for writing: no more than 75 octets a piece, never inside a character, each further piece after CRLF and a space. */
    fun fold(line: String): String {
        if (line.toByteArray(Charsets.UTF_8).size <= 75) return line
        val out = StringBuilder()
        var room = 75
        var used = 0
        var i = 0
        while (i < line.length) {
            val cp = line.codePointAt(i)
            val n = Character.charCount(cp)
            val bytes = String(Character.toChars(cp)).toByteArray(Charsets.UTF_8).size
            if (used + bytes > room) { out.append("\r\n "); used = 0; room = 74 }
            out.appendCodePoint(cp); used += bytes; i += n
        }
        return out.toString()
    }

    // ── times ────────────────────────────────────────────────────────────

    /**
     * A DATE or DATE-TIME value with its parameters: `20261208`, `20261208T093000`, `…Z`, with TZID.
     * Dashes and colons inside are let through (some exporters write `2026-12-08T09:30:00`). Null when it is not one.
     */
    fun time(value: String, params: Map<String, String> = emptyMap()): EvTime? {
        val v = value.trim()
        val utc = v.endsWith("Z", ignoreCase = true)
        val body = v.removeSuffix("Z").removeSuffix("z").replace("-", "").replace(":", "")
        val datePart = body.substringBefore('T').substringBefore('t')
        if (datePart.length != 8 || !datePart.all { it.isDigit() }) return null
        val date = runCatching { LocalDate.of(datePart.substring(0, 4).toInt(), datePart.substring(4, 6).toInt(), datePart.substring(6, 8).toInt()) }.getOrNull() ?: return null
        val timePart = if (body.length > 8) body.substring(9) else ""
        if (timePart.isEmpty() || params["VALUE"].equals("DATE", ignoreCase = true)) return EvTime(date)
        if (timePart.length < 4 || !timePart.all { it.isDigit() }) return null
        val time = runCatching {
            LocalTime.of(timePart.substring(0, 2).toInt(), timePart.substring(2, 4).toInt(), if (timePart.length >= 6) timePart.substring(4, 6).toInt().coerceAtMost(59) else 0)
        }.getOrNull() ?: return null
        if (utc) return EvTime(date, time, "UTC")
        val tzid = params["TZID"]?.takeIf { it.isNotBlank() } ?: return EvTime(date, time)
        // a zone this device does not know: the time is kept as written (floating) and the zone's own name with it
        return EvTime(date, time, Zones.resolve(tzid), tzid)
    }

    /** Several values on one line (EXDATE, RDATE): comma-separated, the parameters shared. A PERIOD's start is taken. */
    fun times(l: Line): List<EvTime> = l.value.split(',').mapNotNull { time(it.substringBefore('/'), l.params) }

    /** `P1D`, `PT1H30M`, `-PT15M`, `P1W`; null when it is not a duration. */
    fun duration(value: String): Duration? {
        val m = Regex("^([+-])?P(?:(\\d+)W)?(?:(\\d+)D)?(?:T(?:(\\d+)H)?(?:(\\d+)M)?(?:(\\d+)S)?)?$").find(value.trim().uppercase()) ?: return null
        val g = m.groupValues
        if (g.drop(2).all { it.isEmpty() }) return null
        fun n(i: Int) = g[i].toLongOrNull() ?: 0L
        val d = Duration.ofDays(n(2) * 7 + n(3)).plusHours(n(4)).plusMinutes(n(5)).plusSeconds(n(6))
        return if (g[1] == "-") d.negated() else d
    }

    // ── reading ──────────────────────────────────────────────────────────

    /**
     * [text] as a calendar; null when it is not one (no VCALENDAR and no VEVENT in it).
     * Never throws: an event that cannot be read is counted in [IcalFile.skipped].
     */
    fun parse(text: String): IcalFile? {
        val lines = runCatching { unfold(text) }.getOrNull() ?: return null
        if (lines.none { it.trim().equals("BEGIN:VCALENDAR", true) || it.trim().equals("BEGIN:VEVENT", true) }) return null
        var name: String? = null
        val events = ArrayList<Event>()
        val other = ArrayList<String>()
        var skipped = 0
        var i = 0
        while (i < lines.size) {
            val raw = lines[i]
            val l = line(raw)
            if (l == null) { i++; continue }
            if (l.name == "BEGIN") {
                val kind = l.value.trim().uppercase()
                if (kind == "VCALENDAR") { i++; continue }
                val end = endOf(lines, i, kind)
                val block = lines.subList(i, end + 1)
                if (kind == "VEVENT") {
                    val e = runCatching { event(block) }.getOrNull()
                    // an event that cannot be read is counted AND KEPT, as the lines it was, with the other components:
                    // the next save writes the whole file from what was read, and a skipped event was gone from it
                    if (e != null) events += e else { skipped++; other += block }
                } else other += block
                i = end + 1
                continue
            }
            if (l.name == "X-WR-CALNAME" && name == null) name = unescape(l.value).trim().ifBlank { null }
            i++
        }
        return IcalFile(name, events, other, skipped)
    }

    /** Is [text] a calendar at all ([parse] would not give null)? Cheap: no event is read. */
    fun isCalendar(text: String): Boolean =
        runCatching { unfold(text).any { it.trim().equals("BEGIN:VCALENDAR", true) || it.trim().equals("BEGIN:VEVENT", true) } }.getOrDefault(false)

    /** The index of the END that closes the BEGIN at [from] (nested components counted); the last line when it never closes. */
    private fun endOf(lines: List<String>, from: Int, kind: String): Int {
        var depth = 0
        for (j in from until lines.size) {
            val t = lines[j].trim()
            if (t.startsWith("BEGIN:", true)) depth++
            else if (t.startsWith("END:", true)) { depth--; if (depth == 0) return j }
        }
        return lines.size - 1
    }

    /** One VEVENT block (its BEGIN and END included) as an [Event]; null when it has no start that can be read. */
    private fun event(block: List<String>): Event? {
        var uid = ""; var summary = ""; var location = ""; var description = ""; var status = ""
        var start: EvTime? = null; var end: EvTime? = null; var length: Duration? = null
        var rrule: Rrule? = null; var rruleRaw: String? = null
        val exdates = ArrayList<EvTime>(); val rdates = ArrayList<EvTime>()
        var recurrenceId: EvTime? = null
        var reminder: Int? = null
        val extra = ArrayList<String>()
        // a file cut off inside an event has no END line: every line it does have is still read
        val last = if (block.last().trim().equals("END:VEVENT", true)) block.size - 1 else block.size
        var i = 1
        while (i < last) {
            val raw = block[i]
            val l = line(raw)
            if (l == null) { extra += raw; i++; continue }
            if (l.name == "BEGIN") {
                val kind = l.value.trim().uppercase()
                val stop = (i + endOf(block.subList(i, last), 0, kind)).coerceAtMost(last - 1)
                val inner = block.subList(i, stop + 1)
                if (kind == "VALARM") {
                    // the first reminder that counts back from the start; any other alarm is not kept (ours is written on export)
                    val trigger = inner.mapNotNull { line(it) }.firstOrNull { it.name == "TRIGGER" && !it.params["RELATED"].equals("END", true) }
                        ?.let { duration(it.value) }
                    if (reminder == null && trigger != null && !trigger.negated().isNegative) reminder = trigger.negated().toMinutes().toInt()
                } else extra += inner
                i = stop + 1
                continue
            }
            when (l.name) {
                "UID" -> uid = l.value.trim()
                "SUMMARY" -> summary = unescape(l.value)
                "LOCATION" -> location = unescape(l.value)
                "DESCRIPTION" -> description = unescape(l.value)
                "STATUS" -> status = l.value.trim().uppercase()
                "DTSTART" -> start = time(l.value, l.params)
                "DTEND" -> end = time(l.value, l.params)
                "DURATION" -> length = duration(l.value)
                "RRULE" -> { rruleRaw = l.value.trim(); rrule = Rrule.parse(l.value) }
                "EXDATE" -> exdates += times(l)
                "RDATE" -> rdates += times(l)
                "RECURRENCE-ID" -> recurrenceId = time(l.value, l.params)
                // written afresh on export
                "DTSTAMP", "END" -> {}
                else -> extra += raw
            }
            i++
        }
        val s = start ?: return null
        val e = when {
            end != null -> end.takeIf { it.allDay == s.allDay }
            length != null && !length.isNegative -> s.plus(length)
            else -> null
        }
        return Event(
            // an event with no UID gets one worked out from what it is, so the same file read twice is the same event
            uid = uid.ifBlank { "eucalendar-" + Integer.toHexString((summary + "|" + s + "|" + (e ?: "")).hashCode()) },
            summary = summary, location = location, description = description, start = s, end = e,
            rrule = rrule, rruleRaw = rruleRaw, exdates = exdates, rdates = rdates, recurrenceId = recurrenceId,
            status = status, reminderMin = reminder, extra = extra,
        )
    }

    // ── writing ──────────────────────────────────────────────────────────

    const val PRODID = "-//eumeter//eucalendar//EN"

    /** [events] as a calendar file named [name]; [other] (components kept from an imported file) go back in as they were. */
    fun write(name: String?, events: List<Event>, other: List<String> = emptyList(), stampUtc: LocalDateTime = LocalDateTime.now(ZoneOffset.UTC)): String {
        val out = ArrayList<String>()
        out += "BEGIN:VCALENDAR"; out += "VERSION:2.0"; out += "PRODID:$PRODID"; out += "CALSCALE:GREGORIAN"
        if (!name.isNullOrBlank()) out += "X-WR-CALNAME:" + escape(name)
        out += other
        val stamp = stamp(stampUtc)
        for (e in events) {
            out += "BEGIN:VEVENT"
            out += "UID:" + e.uid
            out += "DTSTAMP:$stamp"
            e.recurrenceId?.let { out += timeLine("RECURRENCE-ID", it) }
            out += timeLine("DTSTART", e.start)
            e.end?.let { out += timeLine("DTEND", it) }
            (e.rrule?.format() ?: e.rruleRaw)?.let { out += "RRULE:$it" }
            if (e.exdates.isNotEmpty()) e.exdates.forEach { out += timeLine("EXDATE", it) }
            if (e.rdates.isNotEmpty()) e.rdates.forEach { out += timeLine("RDATE", it) }
            if (e.summary.isNotEmpty()) out += "SUMMARY:" + escape(e.summary)
            if (e.location.isNotEmpty()) out += "LOCATION:" + escape(e.location)
            if (e.description.isNotEmpty()) out += "DESCRIPTION:" + escape(e.description)
            if (e.status.isNotEmpty()) out += "STATUS:" + e.status
            out += e.extra
            e.reminderMin?.let { m ->
                out += "BEGIN:VALARM"; out += "ACTION:DISPLAY"; out += "DESCRIPTION:" + escape(e.summary.ifBlank { "Event" })
                out += "TRIGGER:-PT${m}M"; out += "END:VALARM"
            }
            out += "END:VEVENT"
        }
        out += "END:VCALENDAR"
        return out.joinToString("\r\n", postfix = "\r\n") { fold(it) }
    }

    private fun stamp(t: LocalDateTime) = "%04d%02d%02dT%02d%02d%02dZ".format(t.year, t.monthValue, t.dayOfMonth, t.hour, t.minute, t.second)

    fun value(t: EvTime): String {
        val d = "%04d%02d%02d".format(t.date.year, t.date.monthValue, t.date.dayOfMonth)
        val time = t.time ?: return d
        return d + "T%02d%02d%02d".format(time.hour, time.minute, time.second) + if (t.zone == "UTC") "Z" else ""
    }

    private fun timeLine(name: String, t: EvTime): String = when {
        t.allDay -> "$name;VALUE=DATE:${value(t)}"
        t.zone == "UTC" -> "$name:${value(t)}"
        // the zone's name as the file had it when this device could not place it; else the zone's id
        (t.tzid ?: t.zone) != null -> "$name;TZID=${t.tzid ?: t.zone}:${value(t)}"
        else -> "$name:${value(t)}"
    }
}

/** A calendar file as read ([Ical.parse]). */
class IcalFile(
    /** X-WR-CALNAME, when the file names itself. */
    val name: String?,
    val events: List<Event>,
    /** Whole components that are not events (VTIMEZONE, VTODO, …), as the lines they were. */
    val other: List<String>,
    /** VEVENTs that could not be read (no start that makes sense). Their lines are kept in [other], so a save writes them back. */
    val skipped: Int,
    /**
     * A kept calendar whose file is there and could not be read ([Shelf.read]): shown empty, and NOTHING may be
     * written over it: an edit saved onto "empty" would replace every event the file still holds.
     */
    val unreadable: Boolean = false,
)

/**
 * ZONE NAMES. A calendar file names a zone as its writer pleased: an IANA id
 * ("Europe/Paris"), an id behind a path ("/freeassociation.sourceforge.net/
 * Europe/Paris"), or Windows' own names, which Outlook writes ("W. Europe
 * Standard Time"). [resolve] gives the IANA id this device knows, or null:
 * the time is then kept as it was written, with the zone's name beside it.
 */
object Zones {
    fun resolve(tzid: String): String? {
        val t = tzid.trim().removeSurrounding("\"")
        if (t.equals("UTC", true) || t.equals("Z", true) || t.equals("GMT", true) || t.equals("Etc/UTC", true)) return "UTC"
        known(t)?.let { return it }
        // "/something/Europe/Paris": the last two (or three) parts are the id
        val parts = t.trim('/').split('/')
        for (take in listOf(3, 2)) if (parts.size > take) known(parts.takeLast(take).joinToString("/"))?.let { return it }
        return WINDOWS[t.lowercase()]?.let(::known)
    }

    private fun known(id: String): String? = runCatching { ZoneId.of(id).id }.getOrNull()?.takeIf { '/' in it || it == "UTC" }

    /** Windows' zone names (as Outlook writes them) → the zone meant. The common ones; any other stays as written. */
    private val WINDOWS: Map<String, String> = mapOf(
        "utc" to "UTC", "coordinated universal time" to "UTC",
        "gmt standard time" to "Europe/London", "greenwich standard time" to "Atlantic/Reykjavik",
        "w. europe standard time" to "Europe/Berlin", "central europe standard time" to "Europe/Budapest",
        "central european standard time" to "Europe/Warsaw", "romance standard time" to "Europe/Paris",
        "e. europe standard time" to "Europe/Chisinau", "fle standard time" to "Europe/Kiev", "gtb standard time" to "Europe/Bucharest",
        "russian standard time" to "Europe/Moscow", "turkey standard time" to "Europe/Istanbul", "israel standard time" to "Asia/Jerusalem",
        "south africa standard time" to "Africa/Johannesburg", "egypt standard time" to "Africa/Cairo", "arabian standard time" to "Asia/Dubai",
        "arab standard time" to "Asia/Riyadh", "india standard time" to "Asia/Kolkata", "pakistan standard time" to "Asia/Karachi",
        "se asia standard time" to "Asia/Bangkok", "china standard time" to "Asia/Shanghai", "singapore standard time" to "Asia/Singapore",
        "taipei standard time" to "Asia/Taipei", "tokyo standard time" to "Asia/Tokyo", "korea standard time" to "Asia/Seoul",
        "w. australia standard time" to "Australia/Perth", "cen. australia standard time" to "Australia/Adelaide",
        "aus eastern standard time" to "Australia/Sydney", "e. australia standard time" to "Australia/Brisbane",
        "new zealand standard time" to "Pacific/Auckland", "hawaiian standard time" to "Pacific/Honolulu",
        "alaskan standard time" to "America/Anchorage", "pacific standard time" to "America/Los_Angeles",
        "mountain standard time" to "America/Denver", "us mountain standard time" to "America/Phoenix",
        "central standard time" to "America/Chicago", "canada central standard time" to "America/Regina",
        "eastern standard time" to "America/New_York", "us eastern standard time" to "America/Indiana/Indianapolis",
        "atlantic standard time" to "America/Halifax", "newfoundland standard time" to "America/St_Johns",
        "central standard time (mexico)" to "America/Mexico_City", "sa pacific standard time" to "America/Bogota",
        "argentina standard time" to "America/Argentina/Buenos_Aires", "e. south america standard time" to "America/Sao_Paulo",
    )
}
