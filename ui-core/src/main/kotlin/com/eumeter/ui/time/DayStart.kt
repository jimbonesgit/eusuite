package com.eumeter.ui.time

/**
 * WHEN THE DAY TURNS for this record — the "day change time" setting
 * (04:00 by default on both platforms), as minutes after midnight. Set by
 * each host from its settings; read wherever the shared time code needs
 * to know which DAY a clock moment belongs to (a random alarm's draw:
 * 02:00 with a 04:00 day change is still the previous day — Jim,
 * 2026-10-09).
 */
object DayStart {
    @Volatile var minuteOfDay: Int = 4 * 60

    /** Accepts "HH:mm"; anything else leaves the value as it was. */
    fun set(hhmm: String?) {
        val m = hhmmToMinutes(hhmm ?: return) ?: return
        // the family's one rule reads it too (eu-common FamilyDay)
        com.eumeter.common.FamilyDay.follow(m)
        if (m == minuteOfDay) return
        minuteOfDay = m
        listeners.forEach { l -> runCatching { l(m) } }
    }

    /** The day change as an "HH:mm" anchor, for the period code that takes one. */
    val anchor: String get() = minuteOfDay.let { "%02d:%02d".format(it / 60, it % 60) }

    /**
     * THE DAY THE WEEK BEGINS ON for this record (the "week start" setting,
     * Monday by default on both platforms). Set by each host beside the day
     * change; read where shared code cuts time into weeks (a goal's "on at
     * least N weeks", which began every week on Monday whatever the record
     * said: 2026-12-07).
     */
    @Volatile var weekStart: java.time.DayOfWeek = java.time.DayOfWeek.MONDAY

    /** Accepts "MON".."SUN"; anything else leaves the value as it was. */
    fun setWeekStart(code: String?) {
        weekStart = when (code?.trim()?.uppercase()) {
            "MON" -> java.time.DayOfWeek.MONDAY
            "TUE" -> java.time.DayOfWeek.TUESDAY
            "WED" -> java.time.DayOfWeek.WEDNESDAY
            "THU" -> java.time.DayOfWeek.THURSDAY
            "FRI" -> java.time.DayOfWeek.FRIDAY
            "SAT" -> java.time.DayOfWeek.SATURDAY
            "SUN" -> java.time.DayOfWeek.SUNDAY
            else -> return
        }
        com.eumeter.common.FamilyDay.weekStart = weekStart
    }

    /**
     * Told when the day change moved (each app: tell the family, whose own
     * "today" follows it: eu-common FamilyDay, FamilyContext.dayChangeMinute).
     */
    val listeners = java.util.concurrent.CopyOnWriteArrayList<(Int) -> Unit>()
}
