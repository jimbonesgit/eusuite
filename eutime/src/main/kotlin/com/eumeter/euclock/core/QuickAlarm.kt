package com.eumeter.euclock.core

import com.eumeter.common.FamilyClock
import com.eumeter.ui.time.alarmAutoName
import com.eumeter.ui.util.ALARM_DAY_KEYS
import com.eumeter.ui.util.AlarmEditItem
import com.eumeter.ui.util.alarmsToJson
import java.util.Calendar
import java.util.TimeZone

/**
 * THE QUICK ALARM (usability 2026-11-21, U20: "a 7:00 alarm takes about nine
 * taps"): "+" opens the dial at once on a likely time, OK keeps a ONE-OFF
 * alarm with eumeter's defaults (on, snooze 10, random sound), and the list
 * says when it rings. Everything richer (repeat, sound, message) is the
 * editor's, one tap away on the saved alarm.
 *
 * The edit made here is the very shape the editor saves (the whole `alarms`
 * array, the automatic name), so it goes through eumeter's door or into the
 * own book by the same code as any other save. Pure Kotlin: tested on the JVM.
 */
object QuickAlarm {
    /**
     * THE TIME THE DIAL OPENS ON. From noon until the small hours the next
     * alarm is almost always the morning's: 07:00. In the morning it is more
     * likely something later today: the next whole hour that is at least half
     * an hour away.
     */
    fun suggest(now: Long, zone: TimeZone = TimeZone.getDefault()): String {
        val c = Calendar.getInstance(zone).apply { timeInMillis = now }
        val h = c.get(Calendar.HOUR_OF_DAY)
        if (h >= 12 || h < 6) return "07:00"
        val next = if (c.get(Calendar.MINUTE) > 30) h + 2 else h + 1
        return "%02d:00".format(next.coerceAtMost(23))
    }

    /** "HH:mm" read strictly; null when it isn't one. */
    fun parse(hhmm: String?): Pair<Int, Int>? {
        val p = hhmm?.trim()?.split(":") ?: return null
        if (p.size != 2) return null
        val h = p[0].toIntOrNull() ?: return null
        val m = p[1].toIntOrNull() ?: return null
        return if (h in 0..23 && m in 0..59) h to m else null
    }

    /**
     * The new alarm as an edit. [days] (1 = Monday … 7 = Sunday) empty = a
     * one-off at the next [hhmm]; all seven = every day; else those weekdays.
     * [label] names it; blank = the time names it ("Alarm 07:00"), as the
     * editor does.
     */
    fun edit(hhmm: String, label: String = "", days: List<Int> = emptyList()): FamilyClock.Edit? {
        val (h, m) = parse(hhmm) ?: return null
        val time = "%02d:%02d".format(h, m)
        val on = days.filter { it in 1..7 }.distinct().sorted()
        val item = when {
            on.isEmpty() -> AlarmEditItem(type = "once", time = time)
            on.size == 7 -> AlarmEditItem(type = "daily", time = time)
            else -> AlarmEditItem(type = "weekly", time = time, weekdays = on.map { ALARM_DAY_KEYS[it - 1] })
        }
        return FamilyClock.Edit(
            kind = FamilyClock.Kind.ALARM,
            name = label.trim().ifBlank { alarmAutoName(time) },
            alarms = alarmsToJson(listOf(item)).toString(),
            message = "", snooze = listOf(10), armed = true, sound = "",
        )
    }

    /** The next time the clock reads [hhmm] strictly after [now] (what a one-off rings at). */
    fun nextAt(hhmm: String, now: Long, zone: TimeZone = TimeZone.getDefault()): Long? {
        val (h, m) = parse(hhmm) ?: return null
        val c = Calendar.getInstance(zone).apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, m); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        if (c.timeInMillis <= now) c.add(Calendar.DAY_OF_YEAR, 1)
        return c.timeInMillis
    }

    /** "Rings in 9 h 12 min" — the word after the save. Rounded UP to the minute, so "in 1 min" is never already past. */
    fun ringsIn(at: Long, now: Long): String = "Rings in " + gap(at, now)

    /**
     * HOW LONG UNTIL [at], in words, ONE RULE (2026-12-08, second pass): rounded UP to the minute, which is
     * the sum a person does from the clock (23:58 to 07:30 is 7 h 32 min, whatever the seconds). "Next:" on
     * the Clock tab rounded DOWN, so it said "in 7 h 31 min" for the alarm the save had just said "Rings in
     * 7 h 32 min" of; both now say this.
     */
    fun gap(at: Long, now: Long): String {
        val mins = ((at - now + 59_999L) / 60_000L).coerceAtLeast(0L)
        val d = mins / 1440; val h = (mins % 1440) / 60; val m = mins % 60
        return when {
            d > 0 -> "$d d $h h"
            h > 0 -> "$h h $m min"
            m > 0 -> "$m min"
            else -> "under a minute"
        }
    }
}

/**
 * WHAT THE SYSTEM ASKS OF A CLOCK (usability U76: "no app answers 'set an
 * alarm'"): Android's four clock intents — a voice assistant's "set an alarm
 * for 7", another app's "start a 5 minute timer", the launcher's clock —
 * read into one plain shape. The phone's activities hand in the intent's
 * extras; nothing here touches Android, so the reading is tested on the JVM.
 */
sealed interface SystemAsk {
    /** [hhmm] null = no usable time was given: the dial opens, whatever [skipUi] says. [days]: 1 = Monday … 7 = Sunday. */
    data class Alarm(val hhmm: String?, val label: String = "", val days: List<Int> = emptyList(), val skipUi: Boolean = false) : SystemAsk
    /** [secs] null = no usable length: the new-timer sheet opens. */
    data class Timer(val secs: Long?, val label: String = "", val skipUi: Boolean = false) : SystemAsk
    data object ShowAlarms : SystemAsk
    data object ShowTimers : SystemAsk

    /** Made and confirmed in one line, with no screen of ours: only when asked to AND there is something definite to make. */
    val silent: Boolean get() = when (this) {
        is Alarm -> skipUi && hhmm != null
        is Timer -> skipUi && secs != null
        else -> false
    }

    companion object {
        const val SET_ALARM = "android.intent.action.SET_ALARM"
        const val SET_TIMER = "android.intent.action.SET_TIMER"
        const val SHOW_ALARMS = "android.intent.action.SHOW_ALARMS"
        const val SHOW_TIMERS = "android.intent.action.SHOW_TIMERS"

        /** A day is the longest countdown Android's own contract allows. */
        const val MAX_TIMER_SECS = 86_400L

        /**
         * [calendarDays] are java.util.Calendar's (Sunday = 1 … Saturday = 7),
         * as AlarmClock.EXTRA_DAYS carries them. An hour outside 0..23 is no
         * time at all (the dial opens); minutes default to 0.
         */
        fun of(
            action: String?, hour: Int? = null, minutes: Int? = null, message: String? = null,
            calendarDays: List<Int>? = null, lengthSecs: Int? = null, skipUi: Boolean = false,
        ): SystemAsk? = when (action) {
            SET_ALARM -> {
                val hhmm = hour?.takeIf { it in 0..23 }?.let { h -> "%02d:%02d".format(h, (minutes ?: 0).takeIf { it in 0..59 } ?: 0) }
                val days = calendarDays.orEmpty().filter { it in 1..7 }.map { (it + 5) % 7 + 1 }.distinct().sorted()
                Alarm(hhmm, message.orEmpty().trim(), days, skipUi)
            }
            SET_TIMER -> Timer(lengthSecs?.toLong()?.takeIf { it in 1..MAX_TIMER_SECS }, message.orEmpty().trim(), skipUi)
            SHOW_ALARMS -> ShowAlarms
            SHOW_TIMERS -> ShowTimers
            else -> null
        }
    }
}
