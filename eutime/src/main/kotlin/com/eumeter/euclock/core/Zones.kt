package com.eumeter.euclock.core

import java.util.Locale
import java.util.TimeZone

/** Other time zones (the Clock tab): names, offsets, the time there. Pure; tested. */
object Zones {
    /** The zones a person picks from: region/city ids only (no "Etc/GMT+3" or bare abbreviations). */
    fun all(): List<String> = TimeZone.getAvailableIDs()
        .filter { it.contains('/') && !it.startsWith("Etc/") && !it.startsWith("SystemV/") && it.first().isUpperCase() }
        .sortedBy { city(it) }

    /** "America/New_York" → "New York"; "America/Argentina/Buenos_Aires" → "Buenos Aires". */
    fun city(id: String): String = id.substringAfterLast('/').replace('_', ' ')

    /** Matches the city or the whole id, any case, by words' starts first. */
    fun search(ids: List<String>, q: String): List<String> {
        val t = q.trim().lowercase()
        if (t.isEmpty()) return ids
        val starts = ids.filter { city(it).lowercase().startsWith(t) }
        val within = ids.filter { it !in starts && (it.lowercase().replace('_', ' ').contains(t)) }
        return starts + within
    }

    /** "UTC+5:30", "UTC−3", "UTC" at [at]. */
    fun offset(z: TimeZone, at: Long): String {
        val m = z.getOffset(at) / 60_000
        if (m == 0) return "UTC"
        val sign = if (m > 0) "+" else "−"
        val a = kotlin.math.abs(m)
        return "UTC$sign${a / 60}" + if (a % 60 != 0) ":%02d".format(a % 60) else ""
    }

    /** How it stands against [here]: "Same time", "3 h ahead", "5 h 30 min behind" (and the day, when it differs). */
    fun relative(z: TimeZone, here: TimeZone, at: Long): String {
        val d = (z.getOffset(at) - here.getOffset(at)) / 60_000
        val dayThere = dayIndex(z, at); val dayHere = dayIndex(here, at)
        val day = when { dayThere > dayHere -> " · tomorrow"; dayThere < dayHere -> " · yesterday"; else -> "" }
        if (d == 0) return "Same time$day"
        val a = kotlin.math.abs(d)
        val len = if (a % 60 == 0) "${a / 60} h" else if (a < 60) "$a min" else "${a / 60} h ${a % 60} min"
        return "$len ${if (d > 0) "ahead" else "behind"}$day"
    }

    private fun dayIndex(z: TimeZone, at: Long): Long = Math.floorDiv(at + z.getOffset(at), 86_400_000L)

    /** "14:05" there (24-hour, figures only). */
    fun timeIn(z: TimeZone, at: Long): String {
        val f = java.text.SimpleDateFormat("HH:mm", Locale.getDefault())
        f.timeZone = z
        return f.format(java.util.Date(at))
    }
}
