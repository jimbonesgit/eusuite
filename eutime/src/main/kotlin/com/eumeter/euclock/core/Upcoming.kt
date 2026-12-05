package com.eumeter.euclock.core

import com.eumeter.common.FamilyClock

/**
 * WHAT WILL HAPPEN, NAMED BY THE THING ITSELF (Jim, 2026-11-21: "it says
 * next: appointments, a reminder manager, as if a list of reminders is a
 * useful thing to tell someone about? a reminder manager is a manager not
 * an entry"). A manager (a set of reminders) is a GROUP; its lines are the
 * entries, so "Next:" and the day strip name the line ("Take pills"), never
 * the manager ("Appointments"). Alarms and timers are their own entries.
 *
 * Pure: the listing in, occurrences out (UpcomingTest). Shared by the phone
 * and the desktop (core/ is compiled by both).
 */
object Upcoming {
    /** One thing that will ring: when, what (in the person's words), which item, and which line of a reminder set. */
    data class Occurrence(val at: Long, val title: String, val kind: FamilyClock.Kind, val uid: String, val line: Int? = null)

    /** What an item is called in a line: its name, or what eumeter would call it. */
    fun title(i: FamilyClock.Item): String = i.name.ifBlank {
        when (i.kind) {
            FamilyClock.Kind.ALARM -> "Alarm " + (i.times.firstOrNull()?.hhmm ?: "")
            FamilyClock.Kind.TIMER -> "Timer"
            FamilyClock.Kind.REMINDER -> i.lines.firstOrNull()?.text ?: "Reminder"
        }
    }.trim()

    /** A reminder line's words: its own text; a single reminder with none says its item's name. */
    private fun lineTitle(i: FamilyClock.Item, l: FamilyClock.Line): String = l.text.trim().ifBlank { title(i) }

    /** Each item's coming occurrences by its own next time: a reminder's armed lines one by one, everything else itself. */
    private fun nexts(i: FamilyClock.Item): List<Occurrence> {
        if (i.kind == FamilyClock.Kind.REMINDER && i.lines.isNotEmpty()) {
            val lines = i.lines.filter { it.armed && it.next != null }
            if (lines.isNotEmpty()) return lines.map { Occurrence(it.next!!, lineTitle(i, it), i.kind, i.uid, it.index) }
            // an older eumeter without per-line times: the item's next, named by its only line when it has one
            val only = i.lines.singleOrNull()
            return listOfNotNull(i.next?.let { Occurrence(it, only?.let { l -> lineTitle(i, l) } ?: title(i), i.kind, i.uid, only?.index) })
        }
        return listOfNotNull(i.next?.let { Occurrence(it, title(i), i.kind, i.uid) })
    }

    /** THE NEXT THING THAT WILL HAPPEN at or after [now], or null when nothing is coming. */
    fun next(listing: FamilyClock.Listing?, now: Long): Occurrence? =
        listing?.items.orEmpty().flatMap { nexts(it) }.filter { it.at >= now }.minWithOrNull(compareBy({ it.at }, { it.title.lowercase() }))

    /**
     * OVERDUE, NEVER NEXT YEAR (Jim, 2026-11-30): a dated one-off whose
     * moment has passed is still to be done — the moment it was for, or
     * null (a repeat, a one-off that is only a time of day, or still ahead).
     * eumeter takes a reminder out of its list once it is marked done, so
     * one still listed with a passed day is overdue.
     */
    fun overdueAt(t: FamilyClock.Time?, now: Long, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): Long? {
        if (t == null || !t.once) return null
        val day = t.date ?: return null
        val at = runCatching {
            val p = day.split("-").map { it.trim().toInt() }
            java.util.Calendar.getInstance(zone).apply { clear(); set(p[0], p[1] - 1, p[2], t.hour, t.minute, 0) }.timeInMillis
        }.getOrNull() ?: return null
        return at.takeIf { it <= now }
    }

    private fun hhmm(at: Long, zone: java.util.TimeZone): String {
        val c = java.util.Calendar.getInstance(zone).apply { timeInMillis = at }
        return "%02d:%02d".format(c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE))
    }

    /**
     * EVERY RING IN [from]..[to], named: the day strip. A reminder set's ring
     * is put to the line it belongs to — the line whose next it is, else the
     * line whose time of day it is; only a ring that fits no line keeps the
     * set's name.
     */
    fun strip(listing: FamilyClock.Listing?, from: Long, to: Long, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): List<Occurrence> =
        listing?.items.orEmpty().flatMap { i ->
            i.rings.filter { it in from..to }.map { r ->
                if (i.kind == FamilyClock.Kind.REMINDER && i.lines.isNotEmpty()) {
                    val armed = i.lines.filter { it.armed }.ifEmpty { i.lines }
                    val l = armed.firstOrNull { it.next == r }
                        ?: armed.firstOrNull { it.time?.hhmm == hhmm(r, zone) }
                        ?: armed.singleOrNull()
                    if (l != null) Occurrence(r, lineTitle(i, l), i.kind, i.uid, l.index) else Occurrence(r, title(i), i.kind, i.uid)
                } else Occurrence(r, title(i), i.kind, i.uid)
            }
        }.sortedWith(compareBy({ it.at }, { it.title.lowercase() }))
}
