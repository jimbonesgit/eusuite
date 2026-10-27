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
        hhmmToMinutes(hhmm ?: return)?.let { minuteOfDay = it }
    }
}
