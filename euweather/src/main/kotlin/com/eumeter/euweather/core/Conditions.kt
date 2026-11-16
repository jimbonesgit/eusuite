package com.eumeter.euweather.core

import org.json.JSONObject

/**
 * ONE OF YOUR CONDITIONS — "run: 8–18°, dry, wind under 20" — the person's
 * own definition of weather worth noticing. The graph marks the hours it
 * holds, the day rows name its windows, and [notify] asks to be told when
 * one opens.
 *
 * Limits are kept METRIC (°C, km/h) like the forecast; the editor shows and
 * takes them in the person's units. A null limit is no limit. An hour whose
 * value is unknown never holds: a window is a promise.
 */
data class Condition(
    val id: String,
    val name: String,
    val tempMin: Float? = null,
    val tempMax: Float? = null,
    val dry: Boolean = true,
    val windMax: Float? = null,
    val daylight: Boolean = false,
    /** The shortest run of hours worth calling a window. */
    val minHours: Int = 1,
    val notify: Boolean = false,
) {
    /** Does it hold for the hour STARTING at [i]? */
    fun holds(h: Hourly, i: Int): Boolean {
        if (i !in 0 until h.size) return false
        if (tempMin != null || tempMax != null) {
            val t = h.temp[i]
            if (t.isNaN() || (tempMin != null && t < tempMin) || (tempMax != null && t > tempMax)) return false
        }
        if (dry) {
            // rain[i + 1] is what falls in the hour starting at i.
            val r = if (i + 1 < h.size) h.rain[i + 1] else Float.NaN
            if (r.isNaN() || r >= WET_MM) return false
        }
        if (windMax != null) {
            val w = h.wind[i]
            if (w.isNaN() || w > windMax) return false
        }
        if (daylight && !h.isDay[i]) return false
        return true
    }

    /**
     * Its windows, as ranges of START hours (a window 14..16 runs 14:00–17:00),
     * each at least [minHours] long, cut to [from]..[to]. Length is judged on
     * the whole run, so a window is not lost for straddling the edge of view.
     */
    fun windows(h: Hourly, from: Int = 0, to: Int = h.size - 1): List<IntRange> {
        val out = ArrayList<IntRange>()
        var i = 0
        while (i < h.size) {
            if (!holds(h, i)) { i++; continue }
            var j = i
            while (j + 1 < h.size && holds(h, j + 1)) j++
            if (j - i + 1 >= minHours.coerceAtLeast(1) && j >= from && i <= to) out += maxOf(i, from)..minOf(j, to)
            i = j + 1
        }
        return out
    }

    /**
     * What a day's row says of this condition: every window still to come
     * that STARTS on [date] — "06:00–09:00, 13:00–17:00" — or null when there
     * is none. Hours before [now] are over and never named: a window that
     * ended earlier today is gone, and one already open is today's, from
     * "now". A window is named once, under the day it starts in, with its
     * real end even when that is past midnight ("22:00–01:00"); an end a
     * whole day or more away carries its day ("now–Wed 14:00"). The end is
     * left open when the window runs off the end of the forecast.
     */
    fun dayText(
        h: Hourly, date: java.time.LocalDate, now: Int,
        clock: (java.time.LocalDateTime) -> String, dayName: (java.time.LocalDate) -> String,
    ): String? {
        val from = now.coerceAtLeast(0)
        val mine = windows(h, from).filter { h.time[it.first].toLocalDate() == date }
        if (mine.isEmpty()) return null
        return mine.joinToString(", ") { w ->
            val opens = if (w.first == now) "now" else clock(h.time[w.first])
            val end = if (w.last + 1 < h.size) h.time[w.last + 1] else null
            val closes = when {
                end == null -> ""
                end.toLocalDate() > date.plusDays(1) || (end.toLocalDate() > date && w.last + 1 - w.first >= 24) ->
                    "${dayName(end.toLocalDate())} ${clock(end)}"
                else -> clock(end)
            }
            "$opens–$closes"
        }
    }

    /** "8–18°, dry, wind under 20 km/h, daylight" */
    fun summary(units: Units): String = listOfNotNull(
        when {
            tempMin != null && tempMax != null -> "${units.temp(tempMin).dropLast(1)}–${units.temp(tempMax)}"
            tempMin != null -> "from ${units.temp(tempMin)}"
            tempMax != null -> "up to ${units.temp(tempMax)}"
            else -> null
        },
        if (dry) "dry" else null,
        windMax?.let { "wind under ${units.wind(it)}" },
        if (daylight) "daylight" else null,
        if (minHours > 1) "$minHours h or more" else null,
    ).joinToString(", ")

    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name)
        .put("tempMin", tempMin?.toDouble() ?: JSONObject.NULL).put("tempMax", tempMax?.toDouble() ?: JSONObject.NULL)
        .put("dry", dry).put("windMax", windMax?.toDouble() ?: JSONObject.NULL)
        .put("daylight", daylight).put("minHours", minHours).put("notify", notify)

    companion object {
        fun fromJson(o: JSONObject): Condition {
            fun f(k: String): Float? = if (o.isNull(k)) null else o.getDouble(k).toFloat()
            return Condition(
                o.getString("id"), o.optString("name"), f("tempMin"), f("tempMax"), o.optBoolean("dry", true),
                f("windMax"), o.optBoolean("daylight"), o.optInt("minHours", 1), o.optBoolean("notify"),
            )
        }
    }
}
