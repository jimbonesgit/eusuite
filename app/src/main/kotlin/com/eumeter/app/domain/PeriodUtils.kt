package com.eumeter.app.domain

import java.util.Calendar

/**
 * Compute the most recent past occurrence of [anchor] relative to [now].
 *
 * Formats supported:
 *  - "HH:mm"              — time-of-day (daily)
 *  - "DAY HH:mm"          — single weekday, e.g. "MON 04:00"
 *  - "DAY1,DAY2 HH:mm"    — multiple weekdays, e.g. "MON,WED,FRI 04:00"
 *  - "D HH:mm"            — single day of month, e.g. "1 04:00"
 *  - "D1,D2 HH:mm"        — multiple days of month, e.g. "1,15,28 04:00"
 *
 * Returns the most recent past occurrence among all listed days.
 */
fun periodAnchorMs(anchor: String, now: Long): Long {
    return try {
        val trimmed = anchor.trim()
        val dayNames = mapOf(
            "MON" to Calendar.MONDAY, "TUE" to Calendar.TUESDAY,
            "WED" to Calendar.WEDNESDAY, "THU" to Calendar.THURSDAY,
            "FRI" to Calendar.FRIDAY, "SAT" to Calendar.SATURDAY, "SUN" to Calendar.SUNDAY,
        )
        val parts = trimmed.split(" ")
        val fallbackMidnight: Long = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0);      set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        if (parts.size >= 2) {
            val dayPart  = parts[0]
            val timePart = parts[1]
            val tp       = timePart.split(":")
            val hour     = tp[0].trim().toInt()
            val min      = if (tp.size > 1) tp[1].trim().toInt() else 0

            if (dayPart.any { it.isLetter() }) {
                // Weekday anchor(s): "MON" or "MON,WED,FRI"
                val targets = dayPart.split(",").mapNotNull { dayNames[it.trim().uppercase()] }
                targets.mapNotNull { weekdayTarget ->
                    val cal = Calendar.getInstance().apply { timeInMillis = now }
                    cal.set(Calendar.HOUR_OF_DAY, hour)
                    cal.set(Calendar.MINUTE, min)
                    cal.set(Calendar.SECOND, 0)
                    cal.set(Calendar.MILLISECOND, 0)
                    repeat(8) {
                        if (cal.get(Calendar.DAY_OF_WEEK) != weekdayTarget || cal.timeInMillis > now) {
                            cal.add(Calendar.DAY_OF_MONTH, -1)
                        }
                    }
                    cal.timeInMillis.takeIf { it <= now }
                }.maxOrNull() ?: fallbackMidnight
            } else {
                // Day-of-month anchor(s): "1" or "1,15,28"
                val targets = dayPart.split(",").mapNotNull { it.trim().toIntOrNull() }
                targets.mapNotNull { dayOfMonth ->
                    val cal = Calendar.getInstance().apply { timeInMillis = now }
                    cal.set(Calendar.HOUR_OF_DAY, hour)
                    cal.set(Calendar.MINUTE, min)
                    cal.set(Calendar.SECOND, 0)
                    cal.set(Calendar.MILLISECOND, 0)
                    cal.set(Calendar.DAY_OF_MONTH,
                        dayOfMonth.coerceIn(1, cal.getActualMaximum(Calendar.DAY_OF_MONTH)))
                    if (cal.timeInMillis > now) {
                        cal.add(Calendar.MONTH, -1)
                        cal.set(Calendar.DAY_OF_MONTH,
                            dayOfMonth.coerceIn(1, cal.getActualMaximum(Calendar.DAY_OF_MONTH)))
                    }
                    cal.timeInMillis.takeIf { it <= now }
                }.maxOrNull() ?: fallbackMidnight
            }
        } else {
            // "HH:mm" — daily anchor
            val tp   = trimmed.split(":")
            val hour = tp[0].trim().toInt()
            val min  = if (tp.size > 1) tp[1].trim().toInt() else 0
            val cal  = Calendar.getInstance().apply {
                timeInMillis = now
                set(Calendar.HOUR_OF_DAY, hour)
                set(Calendar.MINUTE, min)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val ms = cal.timeInMillis
            if (ms > now) ms - 86_400_000L else ms
        }
    } catch (_: Exception) {
        Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }
}
