package com.eumeter.keys.core.protect

import java.time.Instant
import java.time.ZoneId
import java.time.temporal.IsoFields

/**
 * WHICH VERSIONS ARE KEPT: the newest of each of the last [daily] days that
 * have a version, of each of the last [weekly] weeks (ISO weeks), and of each
 * of the last [monthly] months — counted in the person's own calendar
 * ([zone]). The newest version is always kept. Defaults: a week of days, a
 * month of weeks, a year of months (docs/EUSAFE_PROTECT.md).
 *
 * A day/week/month counts only when it has a version, so a device that was
 * off for a fortnight still keeps seven days' versions, not none.
 */
data class Keep(val daily: Int = 7, val weekly: Int = 4, val monthly: Int = 12) {

    /** The created-times to keep, out of [times]. */
    fun kept(times: Collection<Long>, zone: ZoneId): Set<Long> {
        val newestFirst = times.distinct().sortedDescending()
        val keep = HashSet<Long>()
        newestFirst.firstOrNull()?.let { keep += it }
        fun bucket(count: Int, key: (Long) -> Any) {
            if (count <= 0) return
            val seen = HashSet<Any>()
            for (t in newestFirst) {
                if (seen.size >= count) break
                if (seen.add(key(t))) keep += t
            }
        }
        val date = { t: Long -> Instant.ofEpochMilli(t).atZone(zone).toLocalDate() }
        bucket(daily) { date(it) }
        bucket(weekly) { val d = date(it); d.get(IsoFields.WEEK_BASED_YEAR) * 100 + d.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR) }
        bucket(monthly) { val d = date(it); d.year * 100 + d.monthValue }
        return keep
    }

    fun toText() = "$daily/$weekly/$monthly"

    companion object {
        fun parse(s: String?): Keep = s?.split('/')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 3 && it.all { n -> n in 0..1000 } }
            ?.let { Keep(it[0], it[1], it[2]) } ?: Keep()
    }
}
