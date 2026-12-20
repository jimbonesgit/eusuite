package com.eumeter.eucalendar.core

import com.eumeter.common.FamilyCalendar
import com.eumeter.common.FamilyClock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Where a shown row comes from: an own calendar, an imported file, a calendar already on the phone, or eumeter. */
enum class Layer { OWN, FILE, DEVICE, EUMETER }

/**
 * ONE ROW OF A DAY, whichever layer it comes from: what the month's cells,
 * the day's list and eumeter's glance all show. Made from an [Occurrence]
 * (own and imported calendars), from the phone's calendar provider, or from
 * one ring of an eumeter alarm or reminder.
 */
data class Shown(
    val title: String,
    val allDay: Boolean,
    val startMs: Long,
    val endMs: Long,
    val firstDay: LocalDate,
    val lastDay: LocalDate,
    val layer: Layer,
    val calendarId: String,
    val calendarName: String,
    /** 0xRRGGBB. */
    val colour: Int,
    /** The calendar's place in the person's list: what orders rows that start together (never their names). */
    val order: Int = 0,
    val place: String = "",
    val note: String = "",
    /** "10:00 in Asia/Tokyo": the event's own clock, when it is not the device's. */
    val zoneNote: String = "",
    /** OWN / FILE: the occurrence itself (its event, to open or edit). */
    val occurrence: Occurrence? = null,
    /** EUMETER: the alarm's or reminder's uid in eumeter's record, and which it is. */
    val eumeterUid: String = "",
    val eumeterKind: FamilyClock.Kind? = null,
    /** Which reminder of a set this row is. */
    val eumeterLine: Int? = null,
) {
    /** Stable within one build of a list: for a lazy list's keys. */
    val key: String get() = layer.name + "|" + calendarId + "|" + (occurrence?.event?.key ?: eumeterUid.ifBlank { title }) + "|" + startMs + (eumeterLine?.let { "|$it" } ?: "")
}

object Agenda {

    /** One calendar's occurrences as rows. */
    fun of(cal: Shelf.Cal, order: Int, occurrences: List<Occurrence>, zone: ZoneId): List<Shown> = occurrences.map { o ->
        Shown(
            title = o.event.summary.ifBlank { "(no title)" }, allDay = o.allDay, startMs = o.startMs, endMs = o.endMs,
            firstDay = o.firstDay, lastDay = o.lastDay, layer = if (cal.kind == Shelf.Kind.OWN) Layer.OWN else Layer.FILE,
            calendarId = cal.id, calendarName = cal.name, colour = Dots.COLOURS[cal.colour.coerceIn(0, Dots.COLOURS.size - 1)], order = order,
            place = o.event.location, note = o.event.description, zoneNote = zoneNote(o, zone), occurrence = o,
        )
    }

    /**
     * eumeter's alarms and reminders, one row per ring inside the asked window (its timers are not days'
     * business). The quiet layer: every row is eumeter's own thing, opened in its home, never copied.
     */
    fun eumeter(listing: FamilyClock.Listing, zone: ZoneId, order: Int): List<Shown> = listing.items
        .filter { it.kind == FamilyClock.Kind.ALARM || it.kind == FamilyClock.Kind.REMINDER }
        .flatMap { item ->
            item.rings.distinct().flatMap { at ->
                val day = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
                // a set's ring is named by the reminder it is, never by the set (FamilyClock.Item.linesAt)
                val lines = if (item.kind == FamilyClock.Kind.REMINDER) item.linesAt(at, java.util.TimeZone.getTimeZone(zone)) else emptyList()
                val own = item.name.ifBlank { if (item.kind == FamilyClock.Kind.ALARM) "Alarm" else "Reminder" }
                lines.ifEmpty { listOf(null) }.map { l ->
                    Shown(
                        title = l?.text?.trim()?.ifBlank { null } ?: own, allDay = false,
                        startMs = at, endMs = at, firstDay = day, lastDay = day, layer = Layer.EUMETER, calendarId = EUMETER_ID,
                        calendarName = if (item.kind == FamilyClock.Kind.ALARM) "Alarm" else if (item.manager && own != "Reminder") "Reminder, $own" else "Reminder",
                        colour = Dots.EUMETER, order = order, note = item.message, eumeterUid = item.uid, eumeterKind = item.kind,
                        eumeterLine = if (item.manager) l?.index else null,
                    )
                }
            }
        }

    const val EUMETER_ID = "eumeter"

    /**
     * The rows of the calendars that are switched on, own and imported, in the person's order: what the screens
     * read from memory and the phone's family door reads from disk ([eventsOf] is where the events come from).
     */
    fun shelfRows(calendars: List<Shelf.Cal>, eventsOf: (String) -> List<Event>, from: LocalDate, to: LocalDate, zone: ZoneId): List<Shown> {
        val out = ArrayList<Shown>()
        calendars.forEachIndexed { i, c -> if (c.on) out += of(c, i, Occurrences.between(eventsOf(c.id), from, to, zone), zone) }
        return out
    }

    /** The window of instants that covers every row of [from]..[to] on a device in [zone], for a layer asked by moments (eumeter). */
    fun window(from: LocalDate, to: LocalDate, zone: ZoneId): Pair<Long, Long> =
        from.atStartOfDay(zone).toInstant().toEpochMilli() to to.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1

    /**
     * A day's rows in the order a day is read: all-day first, then by when they start, and rows that start
     * together in the order of the person's calendars. Never by title.
     */
    fun day(all: List<Shown>, date: LocalDate): List<Shown> = all.filter { it.firstDay <= date && it.lastDay >= date }
        .sortedWith(compareBy<Shown>({ !(it.allDay || coversWhole(it, date)) }, { if (it.allDay) 0L else it.startMs }, { it.order }))

    /** A timed event that began before this day and ends after it fills the day like an all-day one. */
    private fun coversWhole(s: Shown, date: LocalDate) = !s.allDay && s.firstDay < date && s.lastDay > date

    fun byDay(all: List<Shown>, from: LocalDate, to: LocalDate): Map<LocalDate, List<Shown>> {
        val out = LinkedHashMap<LocalDate, List<Shown>>()
        var d = from
        while (d <= to) { day(all, d).takeIf { it.isNotEmpty() }?.let { out[d] = it }; d = d.plusDays(1) }
        return out
    }

    /** "09:30" on the device's clock. */
    fun clock(ms: Long, zone: ZoneId): String = Instant.ofEpochMilli(ms).atZone(zone).let { "%02d:%02d".format(it.hour, it.minute) }

    /**
     * When [s] is, said for [date] (one of its days): "All day", "09:30 – 10:15", a moment "07:00", and for an
     * event over several days "from 22:00", "until 06:00" or "All day" on the days in between.
     */
    fun span(s: Shown, date: LocalDate, zone: ZoneId): String = when {
        s.allDay -> "All day"
        s.startMs == s.endMs -> clock(s.startMs, zone)
        s.firstDay == s.lastDay -> clock(s.startMs, zone) + " – " + clock(s.endMs, zone)
        date == s.firstDay -> "from " + clock(s.startMs, zone)
        date == s.lastDay -> "until " + clock(s.endMs, zone)
        else -> "All day"
    }

    /** The start as the clock reads it on [date], or "" where no time belongs (all day, a middle day). */
    fun startClock(s: Shown, date: LocalDate, zone: ZoneId): String =
        if (s.allDay || (s.firstDay != date)) "" else clock(s.startMs, zone)

    /** The event's own clock when it is not the device's at that moment: "10:00 in Asia/Tokyo". "" for a date, a floating time, or the same clock. */
    fun zoneNote(o: Occurrence, device: ZoneId): String {
        val s = o.start
        if (s.allDay) return ""
        val own = s.zone?.let { runCatching { ZoneId.of(it) }.getOrNull() }
        if (own == null) return s.tzid?.let { "written for $it, a zone this device does not know: shown as the clock time it gives" }.orEmpty()
        val at = Instant.ofEpochMilli(o.startMs)
        if (own.rules.getOffset(at) == device.rules.getOffset(at)) return ""
        return "%02d:%02d in %s".format(s.time!!.hour, s.time.minute, own.id)
    }

    /** What an event's link names it by: its uid in its calendar, or the phone's own id for one of the phone's. */
    fun eventId(s: Shown): String? = if (s.layer == Layer.DEVICE) s.eumeterUid.ifBlank { null } else s.occurrence?.event?.uid?.ifBlank { null }

    /** The days from [from] to [to] as eumeter's glance takes them: own, imported and device rows, never eumeter's own layer back to it. */
    fun glance(all: List<Shown>, from: LocalDate, to: LocalDate, zone: ZoneId): List<FamilyCalendar.Day> =
        byDay(all.filter { it.layer != Layer.EUMETER }, from, to).map { (date, rows) ->
            FamilyCalendar.dayOf(date, rows.map { s ->
                val timed = !s.allDay && s.firstDay == date
                FamilyCalendar.Row(
                    title = s.title, allDay = !timed, start = if (timed) clock(s.startMs, zone) else "",
                    end = if (timed && s.lastDay == date && s.endMs > s.startMs) clock(s.endMs, zone) else "",
                    calendar = s.calendarName, color = Dots.hex(s.colour),
                    link = eventId(s)?.let { FamilyCalendar.eventLink(s.calendarId, it, on = s.firstDay).format() }.orEmpty(),
                )
            })
        }
}

/**
 * THE REMINDER AN EVENT CARRIES, in words. It is part of the event and of its
 * file (VALARM, read and written by Ical.kt). eucalendar itself never shows
 * or arms one (2026-12-14): the event's page hands it to eumeter, whose
 * engine reminds (shared/Host.kt `reminderAbout`, Store.remindInEumeter).
 */
object ReminderChoices {
    /** The reminder choices an event's editor offers, in minutes before (null = none), and their words. */
    val CHOICES: List<Int?> = listOf(null, 0, 5, 10, 30, 60, 120, 1440)

    fun choiceWords(min: Int?): String = when {
        min == null -> "No reminder"
        min == 0 -> "When it starts"
        min < 60 -> "$min minutes before"
        min % 1440 == 0 -> (min / 1440).let { if (it == 1) "1 day before" else "$it days before" }
        min % 60 == 0 -> (min / 60).let { if (it == 1) "1 hour before" else "$it hours before" }
        else -> "$min minutes before"
    }
}
