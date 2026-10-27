package com.eumeter.ui.widget

import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** WORLD CLOCKS: the zones a clock can show, as places. */
object WorldZones {
    data class Zone(val id: String, val city: String, val region: String) {
        /** "UTC+9", "UTC−3:30" — now, so summer time shows as it is. */
        fun offsetLabel(): String = runCatching {
            val secs = ZonedDateTime.now(ZoneId.of(id)).offset.totalSeconds
            val sign = if (secs < 0) "\u2212" else "+"
            val a = kotlin.math.abs(secs)
            val h = a / 3600; val m = (a % 3600) / 60
            "UTC$sign$h" + (if (m != 0) ":%02d".format(m) else "")
        }.getOrDefault("")
        val label: String get() = "$city, $region"
    }

    val all: List<Zone> by lazy {
        ZoneId.getAvailableZoneIds()
            .filter { it.contains('/') && !it.startsWith("Etc/") && !it.startsWith("SystemV/") && !it.startsWith("US/") && !it.startsWith("Canada/") }
            .map { id ->
                val parts = id.split('/')
                Zone(id, parts.last().replace('_', ' '), parts.first().replace('_', ' '))
            }
            .sortedBy { it.city.lowercase() }
    }

    fun search(q: String): List<Zone> {
        val t = q.trim()
        if (t.isBlank()) return all
        return all.filter { it.city.contains(t, true) || it.region.contains(t, true) || it.id.contains(t, true) }
    }

    /** The time now in [zoneId] (blank = here), the locale's short form. */
    fun timeIn(zoneId: String): String = runCatching {
        val z = if (zoneId.isBlank()) ZoneId.systemDefault() else ZoneId.of(zoneId)
        ZonedDateTime.now(z).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
    }.getOrDefault("")

    /** "Tomorrow" / "Yesterday" when the zone's date differs from here; "" otherwise. */
    fun dayHint(zoneId: String): String = runCatching {
        if (zoneId.isBlank()) return ""
        val there = ZonedDateTime.now(ZoneId.of(zoneId)).toLocalDate()
        val here = ZonedDateTime.now().toLocalDate()
        when {
            there.isAfter(here) -> "tomorrow"
            there.isBefore(here) -> "yesterday"
            else -> ""
        }
    }.getOrDefault("")
}
