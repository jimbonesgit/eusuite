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

/**
 * Forward counterpart of [periodAnchorMs]: the NEXT occurrence of [anchor]
 * strictly after [now], or null when the anchor doesn't parse. Same grammar —
 * "HH:mm", "MON,WED 06:00", "1,15 04:00" — one scheduling vocabulary shared by
 * reset periods (looking back) and alarms (looking forward).
 */
fun nextAnchorMs(anchor: String, now: Long): Long? {
    return try {
        val trimmed = anchor.trim()
        val dayNames = mapOf(
            "MON" to Calendar.MONDAY, "TUE" to Calendar.TUESDAY,
            "WED" to Calendar.WEDNESDAY, "THU" to Calendar.THURSDAY,
            "FRI" to Calendar.FRIDAY, "SAT" to Calendar.SATURDAY, "SUN" to Calendar.SUNDAY,
        )
        val parts = trimmed.split(" ")

        fun atTime(base: Calendar, hour: Int, min: Int) = base.apply {
            set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, min)
            set(Calendar.SECOND, 0);         set(Calendar.MILLISECOND, 0)
        }

        if (parts.size >= 2) {
            val dayPart  = parts[0]
            val timePart = parts[1].split(":")
            val hour     = timePart[0].trim().toInt()
            val min      = if (timePart.size > 1) timePart[1].trim().toInt() else 0

            if (dayPart.any { it.isLetter() }) {
                // Weekday anchor(s)
                val targets = dayPart.split(",").mapNotNull { dayNames[it.trim().uppercase()] }
                if (targets.isEmpty()) return null
                targets.mapNotNull { weekdayTarget ->
                    val cal = atTime(Calendar.getInstance().apply { timeInMillis = now }, hour, min)
                    repeat(8) {
                        if (cal.get(Calendar.DAY_OF_WEEK) != weekdayTarget || cal.timeInMillis <= now) {
                            cal.add(Calendar.DAY_OF_MONTH, 1)
                        }
                    }
                    cal.timeInMillis.takeIf { it > now }
                }.minOrNull()
            } else {
                // Day-of-month anchor(s)
                val targets = dayPart.split(",").mapNotNull { it.trim().toIntOrNull() }
                if (targets.isEmpty()) return null
                targets.mapNotNull { dayOfMonth ->
                    val cal = atTime(Calendar.getInstance().apply { timeInMillis = now }, hour, min)
                    cal.set(Calendar.DAY_OF_MONTH,
                        dayOfMonth.coerceIn(1, cal.getActualMaximum(Calendar.DAY_OF_MONTH)))
                    if (cal.timeInMillis <= now) {
                        cal.set(Calendar.DAY_OF_MONTH, 1)
                        cal.add(Calendar.MONTH, 1)
                        cal.set(Calendar.DAY_OF_MONTH,
                            dayOfMonth.coerceIn(1, cal.getActualMaximum(Calendar.DAY_OF_MONTH)))
                    }
                    cal.timeInMillis.takeIf { it > now }
                }.minOrNull()
            }
        } else {
            // "HH:mm" — daily
            val tp   = trimmed.split(":")
            val hour = tp[0].trim().toInt()
            val min  = if (tp.size > 1) tp[1].trim().toInt() else 0
            val cal  = atTime(Calendar.getInstance().apply { timeInMillis = now }, hour, min)
            if (cal.timeInMillis <= now) cal.add(Calendar.DAY_OF_MONTH, 1)
            cal.timeInMillis
        }
    } catch (_: Exception) {
        null
    }
}

/**
 * Human label for the period that ENDED at [resetTs] — the period belongs to
 * the day/week/month it STARTED, respecting the user's boundary times (a
 * daily note resetting at 04:00 on the 7th is the 6th's note).
 *
 *  - daily anchor "HH:mm"        → "2026-08-06" (the start's calendar day)
 *  - weekly anchor "MON… HH:mm"  → "week of 2026-08-04"
 *  - monthly anchor "1,15 HH:mm" → "2026-08 (from 2026-08-01)"
 *  - rolling window              → start's date+time
 */
fun periodLabelFor(anchor: String?, rollingWindowMs: Long?, resetTs: Long): String {
    val fmtDay = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT)
    if (anchor != null) {
        val start = periodAnchorMs(anchor, resetTs - 1)
        val parts = anchor.trim().split(" ")
        return when {
            parts.size >= 2 && parts[0].any { it.isLetter() } ->
                "week of " + fmtDay.format(java.util.Date(start))
            parts.size >= 2 ->
                java.text.SimpleDateFormat("yyyy-MM", java.util.Locale.ROOT)
                    .format(java.util.Date(start)) +
                    " (from " + fmtDay.format(java.util.Date(start)) + ")"
            else -> fmtDay.format(java.util.Date(start))
        }
    }
    if (rollingWindowMs != null && rollingWindowMs > 0) {
        val start = resetTs - rollingWindowMs
        return java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.ROOT)
            .format(java.util.Date(start))
    }
    return java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(java.util.Date(resetTs - 1))
}

/**
 * Human label for a period ANCHOR's shape — the navigation key for period
 * reports. Users define periods freely; the label reflects exactly that:
 * "daily \u00b7 04:00", "weekly \u00b7 MON,THU 06:00", "monthly \u00b7 1,15 04:00".
 */
fun periodShapeLabel(anchor: String?): String? {
    val a = anchor?.trim()?.takeIf { it.isNotBlank() } ?: return null
    val parts = a.split(" ")
    val dayPart = if (parts.size >= 2) parts[0] else null
    return when {
        dayPart == null                -> "daily \u00b7 $a"
        dayPart.any { it.isLetter() }  -> "weekly \u00b7 $a"
        else                           -> "monthly \u00b7 $a"
    }
}
