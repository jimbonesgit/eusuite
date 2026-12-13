package com.eumeter.ui.time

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
            // Yesterday's anchor is yesterday at that hour ON THE CLOCK, not 24 h back: on the day the clocks change
            // the two are an hour apart, and between midnight and the anchor the period began at 03:00 or 05:00
            // where the person set 04:00 (audit, 2026-12-07). The weekday branch always stepped by the calendar.
            if (cal.timeInMillis > now) cal.add(Calendar.DAY_OF_MONTH, -1)
            cal.timeInMillis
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
 * A RESETTING NOTE'S FINAL STATES: the last save of each period, newest
 * first, each with its period's label; the one still standing is "current".
 *
 * [ordered] is the note's rows oldest first, reset rows among them. A period
 * is told by the ENTRY'S OWN CLOCK ([wallClockPeriodOf]) for a fixed anchor,
 * not by where a reset row happens to sit: the row is written when the app
 * next looks, one row however many periods went by, so Monday's note first
 * reopened on Thursday was labelled Wednesday, two days with no row between
 * them merged into one, and a note whose period had ended with no row yet
 * read "current" (audit, 2026-12-07). A reset row still closes a period (a
 * reset by hand inside one). [anchor] / [rollingMs] are the metric's own
 * reset, null where it has none of that kind.
 */
fun <T> finalStates(
    ordered: List<T>, at: (T) -> Long, tzOffsetMin: (T) -> Int?, isReset: (T) -> Boolean, hasText: (T) -> Boolean,
    anchor: String?, rollingMs: Long?, now: Long = System.currentTimeMillis(),
): List<Pair<T, String>> {
    val out = ArrayList<Pair<T, String>>()
    fun periodOf(e: T): Long? = anchor?.let { wallClockPeriodOf(it, at(e), tzOffsetMin(e)) }
    var last: T? = null
    fun close(label: String) { last?.takeIf(hasText)?.let { out += it to label }; last = null }
    for (e in ordered) {
        val l = last
        when {
            isReset(e) -> if (l != null) close(periodOf(l)?.let { periodLabelFor(anchor, null, it + 1) } ?: periodLabelFor(anchor, rollingMs, at(e)))
            l != null && anchor != null && periodOf(l) != periodOf(e) -> { close(periodLabelFor(anchor, null, periodOf(l)!! + 1)); last = e }
            else -> last = e
        }
    }
    last?.let { l ->
        val p = periodOf(l)
        close(when {
            p != null && p != periodAnchorMs(anchor!!, now) -> periodLabelFor(anchor, null, p + 1)
            p == null && rollingMs != null && rollingMs > 0 && at(l) + rollingMs <= now -> periodLabelFor(null, rollingMs, at(l) + rollingMs)
            else -> "current"
        })
    }
    return out.asReversed()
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

/**
 * THE START OF A METRIC'S CURRENT PERIOD — and how an entry is measured
 * against it. There are two kinds of period and they are measured differently.
 *
 *  - A FIXED period ("resets at 04:00") is a time ON THE CLOCK. An entry belongs
 *    to the period of the clock it was logged under: logged at 09:00, it is in
 *    the day that began at 04:00, and it STAYS there when the traveller later
 *    sets the phone six hours back, because winding a clock back never passes
 *    04:00 again. So the comparison is wall clock against wall clock — the
 *    entry's recorded local time ([tzOffsetMin], which every entry carries)
 *    against the anchor's local time. Winding the clock FORWARD past the
 *    anchor does pass it: 02:00 → 08:00 is a new day. Either way the rule is
 *    the one a person would state: "the reset is at 04:00; if the clock where
 *    you are is past it, you've passed it; if not, you haven't."
 *
 *    The old test compared INSTANTS. "Today's 04:00" recomputed in the new
 *    zone was an instant six hours later than the one the morning's entries
 *    had been measured against, so entries made at 09:00 read as yesterday's:
 *    a switch that was true showed unlit, and the tap meant to confirm it
 *    logged a false. (Jim, travelling, 2026-09.)
 *
 *  - A ROLLING window ("the last 24 hours") is ELAPSED TIME. Twenty-four hours
 *    is twenty-four hours in any zone; instants compare directly.
 *
 *  - No period at all: everything is inside.
 *
 * Ordering is NOT this class's business. Which entry is newest is always
 * decided by instant — an entry logged at 06:00 after flying west really did
 * come after the 11:00 one logged before take-off. Only membership in a
 * period is a wall-clock question.
 */
class PeriodStart(
    /** Start of the period: an anchor instant in the current zone (fixed),
     *  or now − window (rolling), or [Long.MIN_VALUE] (no period). */
    val cutoff: Long,
    /** Fixed periods compare the entry's RECORDED wall clock; rolling ones
     *  compare instants. */
    val byWallClock: Boolean,
) {
    fun contains(timestamp: Long, tzOffsetMin: Int?): Boolean =
        (if (byWallClock) wallClockMs(timestamp, tzOffsetMin) else timestamp) >= cutoff

    companion object {
        val ALL = PeriodStart(Long.MIN_VALUE, byWallClock = false)
        fun fixed(anchor: String, now: Long) = PeriodStart(periodAnchorMs(anchor, now), byWallClock = true)
        fun rolling(windowMs: Long, now: Long) = PeriodStart(now - windowMs.coerceAtLeast(1L), byWallClock = false)
    }
}

/**
 * An instant re-expressed so that CURRENT-zone calendar arithmetic yields the
 * RECORDED local result — "what the clock said where this was logged". Null
 * offset (a row from before offsets were stored) = no shift.
 */
fun wallClockMs(ts: Long, recordedOffsetMin: Int?): Long {
    if (recordedOffsetMin == null) return ts
    val hereOffsetMin = Calendar.getInstance().let {
        it.timeInMillis = ts
        (it.get(Calendar.ZONE_OFFSET) + it.get(Calendar.DST_OFFSET)) / 60_000
    }
    return ts + (recordedOffsetMin - hereOffsetMin) * 60_000L
}

/**
 * THE START OF THE RECORD'S DAY THAT [ts] FALLS IN, on this device's clock: the
 * day-change time ([dayOffsetMs] after midnight) at or before [ts], found by
 * the calendar. The day change used to be applied as a count of milliseconds
 * (take it off, find midnight, put it back), which on the two days a year the
 * clocks change put the boundary at 03:00 or 05:00 where the person set 04:00,
 * and filed that hour's entries under the wrong day (2026-12-08). An offset
 * that is not a time of day is applied as it was.
 */
fun recordDayStart(ts: Long, dayOffsetMs: Long): Calendar {
    if (dayOffsetMs !in 0L until 86_400_000L) return Calendar.getInstance().apply {
        timeInMillis = ts - dayOffsetMs
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        timeInMillis += dayOffsetMs
    }
    val cal = Calendar.getInstance().apply { timeInMillis = ts }
    val turn = dayOffsetMs / 1000L   // seconds after midnight, on the clock
    val clock = cal.get(Calendar.HOUR_OF_DAY) * 3600L + cal.get(Calendar.MINUTE) * 60L + cal.get(Calendar.SECOND)
    if (clock < turn) cal.add(Calendar.DAY_OF_MONTH, -1)
    cal.set(Calendar.HOUR_OF_DAY, (turn / 3600).toInt()); cal.set(Calendar.MINUTE, (turn % 3600 / 60).toInt())
    cal.set(Calendar.SECOND, (turn % 60).toInt()); cal.set(Calendar.MILLISECOND, 0)
    return cal
}

/**
 * The fixed-period START an entry belongs to, by its own wall clock: the
 * anchor occurrence at or before the entry's recorded local time, expressed
 * in the current zone. Two entries (or an entry and a reset row) with equal
 * values are in the same period.
 */
fun wallClockPeriodOf(anchor: String, timestamp: Long, tzOffsetMin: Int?): Long =
    periodAnchorMs(anchor, wallClockMs(timestamp, tzOffsetMin))

/**
 * WHEN a fixed boundary was crossed, as an instant for the reset row.
 *
 * Crossing the anchor is one of three things: time passing, the clock
 * being set forward, or the ZONE changing — and the rule is the same for
 * all three (Jim, 2026-10-25: "when you pass the day change time by any
 * means it resets and the day is new, separate from prior"). Ordinarily
 * the boundary's instant is [latestAnchor] — "today's 04:00" — and it lies
 * after the last entry it closes. But when a zone change is what crossed
 * it, today's 04:00 recomputed in the NEW zone can be an instant BEFORE
 * the entry: logged at 02:00 at home, then the clock set four hours
 * ahead, the new zone's 04:00 is 00:00 at home — two hours before the
 * entry was made. A reset row stamped there sits behind the entry it was
 * meant to close, and every consumer that orders by instant ("newest
 * entry", "entries since the last reset", a non-accumulating tap's base)
 * reads yesterday's entry as today's.
 *
 * A boundary must come after what it closes. When the anchor instant does
 * not, the crossing happened by a jump some time after the last entry,
 * and the row goes just after that entry. Its identity is unchanged: the
 * derived uid labels the LOCAL DATE of the boundary (SyncStamp.resetUid),
 * and a moment after the entry, in the new zone, is the same date as the
 * new zone's 04:00 was.
 */
fun resetInstantFor(latestAnchor: Long, lastUserTs: Long): Long =
    if (latestAnchor > lastUserTs) latestAnchor else lastUserTs + 1

/**
 * True when [uid] names an AUTOMATIC period reset — a row the reset engine
 * derived from metric + boundary (see SyncStamp.resetUid in :core-sync; its
 * prefix is mirrored here because :ui-core does not depend on that module).
 * A random uid is hex, so it can never start with this prefix. A reset row
 * with an ordinary uid was written by hand — the note editor's "submit".
 */
fun isAutomaticResetUid(uid: String?): Boolean =
    uid != null && uid.length == 32 && uid.startsWith("r0")
