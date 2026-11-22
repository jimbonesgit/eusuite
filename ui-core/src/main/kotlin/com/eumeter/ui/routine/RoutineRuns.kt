package com.eumeter.ui.routine

import androidx.compose.runtime.mutableStateMapOf
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * WHEN EACH ROUTINE LAST RAN ON THIS DEVICE — for a routine's home tile
 * ("Ran 17:02"). Every firing marks it: a scheduled slot, an alarm, a family
 * trigger, a "Run now" from the list, the editor or the tile. Device-local
 * and never synced (each device runs its own firings; the record keeps what
 * they wrote). Snapshot state, so a tile's line changes the moment it runs.
 *
 * The phone and the desktop each hand it a [save] (a small file) and [load]
 * it at start.
 */
object RoutineRuns {
    private val marks = mutableStateMapOf<String, Long>()

    /** Where the marks go after each change (the app's own small file); null = memory only (tests). */
    @Volatile var save: ((String) -> Unit)? = null

    fun load(json: String?) {
        val o = runCatching { JSONObject(json ?: return) }.getOrNull() ?: return
        val read = HashMap<String, Long>()
        for (k in o.keys()) o.optLong(k, 0L).takeIf { it > 0 }?.let { read[k] = it }
        marks.putAll(read)
    }

    fun lastRun(uid: String): Long? = marks[uid]

    /** [uid] ran at [at] (a later mark only: a late-delivered firing never moves it back). */
    fun mark(uid: String, at: Long) {
        if (uid.isBlank()) return
        if ((marks[uid] ?: 0L) >= at) return
        marks[uid] = at
        val json = JSONObject().also { o -> marks.toMap().forEach { (k, v) -> o.put(k, v) } }.toString()
        runCatching { save?.invoke(json) }
    }

    /**
     * The tile's line: "Ran 17:02" today, "Ran yesterday 17:02", "Ran Mon
     * 17:02" this week, "Ran 3 Nov" before; "Not run here yet".
     */
    fun label(
        at: Long?, now: Long, zone: ZoneId, clock: Boolean = true,
        /** When the person's day turns: "today" and "yesterday" are theirs (eu-common FamilyDay), so 01:30 last night is still today at 02:00. */
        dayChangeMinute: Int = com.eumeter.ui.time.DayStart.minuteOfDay,
    ): String {
        if (at == null || at <= 0) return "Not run here yet"
        val z = Instant.ofEpochMilli(at).atZone(zone)
        val today = com.eumeter.common.FamilyDay.dateOf(now, zone, dayChangeMinute)
        // the clock hidden (ui-core ClockHide): the day, never the time of day
        val hhmm = if (clock) "%02d:%02d".format(z.hour, z.minute) else ""
        val days = ChronoUnit.DAYS.between(com.eumeter.common.FamilyDay.dateOf(at, zone, dayChangeMinute), today)
        return when {
            days <= 0L -> if (clock) "Ran $hhmm" else "Ran today"
            days == 1L -> "Ran yesterday $hhmm".trimEnd()
            days < 7L -> ("Ran " + z.dayOfWeek.name.take(1) + z.dayOfWeek.name.substring(1, 3).lowercase() + " " + hhmm).trimEnd()
            else -> "Ran " + z.dayOfMonth + " " + z.month.name.take(1) + z.month.name.substring(1, 3).lowercase() +
                if (z.year != today.year) " " + z.year else ""
        }
    }

    /** For tests: forget every mark. */
    internal fun clear() = marks.clear()
}

/**
 * A ROUTINE'S HOME TILE (WidgetKind.ROUTINE), wired by each app at start:
 * the widget hosts (phone and desktop) know nothing of the routine engines,
 * so they ask here. Unset = the tile is ghosted and does nothing.
 */
object RoutineTiles {
    /** Run the routine [uid] now, through its engine's "Run now" path; false when there is no such routine here. */
    @Volatile var run: ((uid: String) -> Boolean)? = null
    /** Is there a routine [uid] here that a tile can run (live, general)? */
    @Volatile var exists: ((uid: String) -> Boolean)? = null
    /** Open the routine [uid]'s editor (the tile's settings: "Edit the routine"). */
    @Volatile var edit: ((uid: String) -> Unit)? = null

    /**
     * "Not run today: condition not met" for the routine [uid]'s tile, or
     * null (Routines.notRunNote): judged when asked, never stored.
     */
    @Volatile var note: (suspend (uid: String) -> String?)? = null

    fun runs(uid: String): Boolean = uid.isNotBlank() && exists?.invoke(uid) == true
}
