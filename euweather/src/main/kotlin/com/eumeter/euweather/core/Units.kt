package com.eumeter.euweather.core

import java.util.Locale
import kotlin.math.roundToInt

enum class TempUnit(val key: String, val label: String) { C("c", "°C"), F("f", "°F") }

enum class WindUnit(val key: String, val label: String, val perKmh: Float) {
    KMH("kmh", "km/h", 1f), MS("ms", "m/s", 1f / 3.6f), MPH("mph", "mph", 0.621371f), KN("kn", "kn", 0.539957f)
}

enum class RainUnit(val key: String, val label: String) { MM("mm", "mm"), IN("in", "in") }

/** How values are SHOWN. The forecast itself always stays metric. */
data class Units(val temp: TempUnit = TempUnit.C, val wind: WindUnit = WindUnit.KMH, val rain: RainUnit = RainUnit.MM) {
    fun tempValue(c: Float): Float = if (temp == TempUnit.F) c * 9f / 5f + 32f else c

    /** "12°" — the unit letter lives in settings, not on every number. */
    fun temp(c: Float): String = if (c.isNaN()) "–" else "${tempValue(c).roundToInt()}°"
    fun windValue(kmh: Float): Float = kmh * wind.perKmh

    /** A temperature to one decimal, for averages: "10.4°". */
    fun tempOne(c: Float): String = if (c.isNaN()) "–" else String.format(Locale.ROOT, "%.1f°", tempValue(c))

    /** A DIFFERENCE of temperatures, to one decimal: "1.4°". */
    fun tempDiff(c: Float): String = String.format(Locale.ROOT, "%.1f°", kotlin.math.abs(if (temp == TempUnit.F) c * 9f / 5f else c))

    /** Rain in whole units, for totals: "512 mm". */
    fun rainTotal(mm: Float): String = if (rain == RainUnit.IN) String.format(Locale.ROOT, "%.1f in", mm / 25.4f) else "${mm.roundToInt()} mm"

    /** A typed-in limit, back to what the forecast is kept in. */
    fun tempFromShown(v: Float): Float = if (temp == TempUnit.F) (v - 32f) * 5f / 9f else v
    fun windFromShown(v: Float): Float = v / wind.perKmh
    fun wind(kmh: Float): String = if (kmh.isNaN()) "–" else "${windValue(kmh).roundToInt()} ${wind.label}"
    fun rain(mm: Float): String = when {
        mm.isNaN() -> "–"
        rain == RainUnit.IN -> String.format(Locale.ROOT, "%.2f in", mm / 25.4f)
        else -> String.format(Locale.ROOT, "%.1f mm", mm)
    }
}

fun percent(v: Float): String = if (v.isNaN()) "–" else "${v.roundToInt()}%"
fun pressure(v: Float): String = if (v.isNaN()) "–" else "${v.roundToInt()} hPa"
fun uv(v: Float): String = if (v.isNaN()) "–" else String.format(Locale.ROOT, "%.1f", v)

private val COMPASS = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")

/** Where the wind comes from, as a compass point; "" when unknown. */
fun compass(deg: Float): String = if (deg.isNaN()) "" else COMPASS[(((deg % 360f + 360f) % 360f) / 45f).roundToInt() % 8]
