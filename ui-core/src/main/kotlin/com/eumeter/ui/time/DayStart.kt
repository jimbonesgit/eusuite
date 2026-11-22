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

    /**
     * Told when the day change moved (each app: tell the family, whose own
     * "today" follows it: eu-common FamilyDay, FamilyContext.dayChangeMinute).
     */
    val listeners = java.util.concurrent.CopyOnWriteArrayList<(Int) -> Unit>()
}
