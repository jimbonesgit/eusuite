package com.eumeter.app.domain

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.SimpleTimeZone
import java.util.TimeZone

/**
 * Timezone model, app-wide (simple and transparent, per Jim):
 *  - Every timestamp is EPOCH MS — absolute time, timezone-free.
 *  - Every capture row also stores tzOffsetMin: the UTC offset (minutes) of
 *    the place it was recorded. That one fact preserves "what time it was
 *    for the user" forever; everything else derives from the pair.
 *  - Rendering and backup format at the RECORDED offset (travel never
 *    rewrites history); future scheduling (resets, alarms) deliberately uses
 *    the CURRENT zone — "my 04:00" follows the traveller.
 *  - Whether an entry is inside the CURRENT fixed period is judged by the
 *    entry's RECORDED wall clock against the anchor (ui-core PeriodStart):
 *    logged after 04:00 where you were, it stays in that day when the clock
 *    is later set back. Only ordering uses the bare instant.
 */
fun currentTzOffsetMin(at: Long = System.currentTimeMillis()): Int =
    TimeZone.getDefault().getOffset(at) / 60_000

/** The IANA zone id at capture ("Asia/Tokyo") — stored so displays can say
 *  "JST" as recorded truth instead of decoding "+09:00" arithmetic. */
fun currentTzId(): String = TimeZone.getDefault().id

/**
 * Human zone label for an instant: "JST", "CET", … derived from the STORED
 * zone id (exact, DST-aware); falls back to the numeric offset when the id is
 * absent/unknown or the zone has no acronym. Never a guess.
 */
fun zoneShortLabel(tzId: String?, offsetMin: Int?, ts: Long): String {
    if (tzId != null) {
        val tz = TimeZone.getTimeZone(tzId)
        if (tz.id == tzId) {
            val name = tz.getDisplayName(tz.inDaylightTime(Date(ts)), TimeZone.SHORT, Locale.US)
            if (name.isNotBlank() && !name.startsWith("GMT")) return name
        }
    }
    return offsetLabel(offsetMin ?: (TimeZone.getDefault().getOffset(ts) / 60_000))
}

/**
 * Shifts an epoch instant so that CURRENT-zone calendar math produces the
 * RECORDED-local result. Null offset (pre-migration rows) = no shift, i.e.
 * today's behaviour.
 */
fun recordedLocalShift(ts: Long, recordedOffsetMin: Int?): Long =
    if (recordedOffsetMin == null) ts
    else ts + (recordedOffsetMin * 60_000L - TimeZone.getDefault().getOffset(ts))

/**
 * Formats an instant at its recorded offset with the offset made explicit —
 * "2026-07-12 14:30:00 +02:00". Null offset falls back to the current zone.
 * Output depends only on (ts, offset): byte-stable across travel.
 */
/** "+09:00" / "-04:30" — the explicit, unambiguous zone label (acronyms like
 *  CST are ambiguous and not derivable from a stored offset; this is). */
fun offsetLabel(offsetMin: Int): String {
    val sign = if (offsetMin < 0) "-" else "+"
    val a = kotlin.math.abs(offsetMin)
    return "%s%02d:%02d".format(sign, a / 60, a % 60)
}

/**
 * FOR SCREENS (never an export or a file: those use [formatAtRecordedOffset]
 * and always carry the time): the same words, or the date alone
 * ([dateOnly]) while the clock is hidden (eu-look EuClock; docs/FAMILY_UI.md §15).
 */
fun showAtRecordedOffset(
    ts: Long,
    offsetMin: Int?,
    pattern: String = com.eumeter.common.EuDate.withTime("HH:mm:ss"),
    dateOnly: String = com.eumeter.common.EuDate.PATTERN,
): String = formatAtRecordedOffset(ts, offsetMin, com.eumeter.look.EuClock.pattern(pattern, dateOnly))

fun formatAtRecordedOffset(
    ts: Long,
    offsetMin: Int?,
    pattern: String = "yyyy-MM-dd HH:mm:ss",
): String {
    val fmt = SimpleDateFormat(pattern, Locale.ROOT)
    val suffix: String
    if (offsetMin != null) {
        fmt.timeZone = SimpleTimeZone(offsetMin * 60_000, "REC")
        suffix = " " + offsetLabel(offsetMin)
    } else {
        suffix = " " + offsetLabel(TimeZone.getDefault().getOffset(ts) / 60_000)
    }
    return fmt.format(Date(ts)) + suffix
}
