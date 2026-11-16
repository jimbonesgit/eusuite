package com.eumeter.euweather.core

import org.json.JSONObject
import java.time.LocalDateTime
import java.util.Locale

/**
 * AIR QUALITY, from the Copernicus Atmosphere Monitoring Service's models
 * (through Open-Meteo): a forecast of the air's pollutants on a grid —
 * about 11 km over Europe, about 40 km elsewhere. A modelled background,
 * not the roadside monitor down the street.
 */
fun airUrl(place: Place): String = String.format(
    Locale.ROOT,
    "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=%.2f&longitude=%.2f&hourly=european_aqi,pm2_5,pm10,nitrogen_dioxide,ozone&forecast_days=5&timezone=auto",
    place.lat, place.lon,
)

/** On the forecast's own hours. [aqi] is the European Air Quality Index; the rest are µg/m³. */
class Air(val aqi: FloatArray, val pm25: FloatArray, val pm10: FloatArray, val no2: FloatArray, val ozone: FloatArray) {
    val known: Boolean get() = aqi.any { !it.isNaN() }
}

fun parseAir(json: String, onto: Forecast): Air? {
    val h = JSONObject(json).optJSONObject("hourly") ?: return null
    val times = h.optJSONArray("time") ?: return null
    val n = onto.hourly.size
    val at = HashMap<LocalDateTime, Int>(n * 2)
    onto.hourly.time.forEachIndexed { i, t -> at[t] = i }
    val where = IntArray(times.length()) { i -> runCatching { at[LocalDateTime.parse(times.getString(i))] }.getOrNull() ?: -1 }
    fun column(key: String): FloatArray {
        val out = FloatArray(n) { Float.NaN }
        val a = h.optJSONArray(key) ?: return out
        for (i in 0 until minOf(a.length(), where.size)) if (where[i] >= 0 && !a.isNull(i)) out[where[i]] = a.getDouble(i).toFloat()
        return out
    }
    return Air(column("european_aqi"), column("pm2_5"), column("pm10"), column("nitrogen_dioxide"), column("ozone")).takeIf { it.known }
}

/** The European index's own bands (European Environment Agency). */
fun aqiWord(v: Float): String = when {
    v.isNaN() -> ""
    v < 20f -> "good"
    v < 40f -> "fair"
    v < 60f -> "moderate"
    v < 80f -> "poor"
    v < 100f -> "very poor"
    else -> "extremely poor"
}
