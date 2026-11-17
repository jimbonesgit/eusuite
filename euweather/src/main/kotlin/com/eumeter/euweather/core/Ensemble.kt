package com.eumeter.euweather.core

import org.json.JSONObject
import java.time.LocalDateTime
import java.util.Locale

/**
 * HOW SURE IS THIS FORECAST — drawn, not asserted. An ensemble is one model
 * run many times over from slightly different starting points (ECMWF's:
 * fifty-one runs); where the runs stay together the forecast is firm, where
 * they fan out it is not. The graph shows where the middle half of the runs
 * lie, and nine in ten of them; the rain figure is simply how many of the
 * runs have rain in that hour.
 */
fun ensembleUrl(place: Place): String = String.format(
    Locale.ROOT,
    "https://ensemble-api.open-meteo.com/v1/ensemble?latitude=%.2f&longitude=%.2f&hourly=temperature_2m,precipitation&models=ecmwf_ifs025&forecast_days=8&timezone=auto",
    place.lat, place.lon,
)

/** The runs' spread on the forecast's own hours. [wet] = how many of [members] runs have rain ([WET_MM] or more) in the hour ending there. */
class Spread(
    val members: Int,
    val t10: FloatArray,
    val t25: FloatArray,
    val t75: FloatArray,
    val t90: FloatArray,
    val wet: IntArray,
    val known: BooleanArray,
) {
    /** Is this spread laid on a forecast of [hours] hours? */
    fun fits(hours: Int): Boolean = known.size == hours && wet.size == hours && t10.size == hours && t25.size == hours && t75.size == hours && t90.size == hours
}

fun parseEnsemble(json: String, onto: Forecast): Spread? {
    val h = JSONObject(json).optJSONObject("hourly") ?: return null
    val times = h.optJSONArray("time") ?: return null
    // The control run (the bare name) and every numbered member are each one run.
    val temps = h.keys().asSequence().filter { it == "temperature_2m" || it.startsWith("temperature_2m_member") }.map { h.getJSONArray(it) }.toList()
    val rains = h.keys().asSequence().filter { it == "precipitation" || it.startsWith("precipitation_member") }.map { h.getJSONArray(it) }.toList()
    if (temps.size < 5) return null
    val n = onto.hourly.size
    val at = HashMap<LocalDateTime, Int>(n * 2)
    onto.hourly.time.forEachIndexed { i, t -> at[t] = i }
    val t10 = FloatArray(n) { Float.NaN }; val t25 = FloatArray(n) { Float.NaN }; val t75 = FloatArray(n) { Float.NaN }; val t90 = FloatArray(n) { Float.NaN }
    val wet = IntArray(n); val known = BooleanArray(n)
    for (i in 0 until times.length()) {
        val j = runCatching { at[LocalDateTime.parse(times.getString(i))] }.getOrNull() ?: continue
        val v = temps.mapNotNull { a -> if (i < a.length() && !a.isNull(i)) a.getDouble(i).toFloat() else null }.toFloatArray()
        if (v.size < 5) continue
        v.sort()
        t10[j] = quantile(v, 0.10f); t25[j] = quantile(v, 0.25f); t75[j] = quantile(v, 0.75f); t90[j] = quantile(v, 0.90f)
        wet[j] = rains.count { a -> i < a.length() && !a.isNull(i) && a.getDouble(i) >= WET_MM }
        known[j] = true
    }
    return if (known.any { it }) Spread(temps.size, t10, t25, t75, t90, wet, known) else null
}
