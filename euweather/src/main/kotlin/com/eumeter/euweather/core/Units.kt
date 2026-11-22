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
    fun rainTotal(mm: Float): String = if (mm.isNaN()) "–" else if (rain == RainUnit.IN) String.format(Locale.ROOT, "%.1f in", mm / 25.4f) else "${mm.roundToInt()} mm"

    /** Rain as the number shown on a scale (mm, or inches). */
    fun rainValue(mm: Float): Float = if (rain == RainUnit.IN) mm / 25.4f else mm
    fun rainFromShown(v: Float): Float = if (rain == RainUnit.IN) v * 25.4f else v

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

/** Where temperatures are told in Fahrenheit: the United States and its territories, and the few countries that follow it. */
private val FAHRENHEIT = setOf("US", "PR", "GU", "VI", "AS", "MP", "UM", "BS", "BZ", "KY", "PW", "FM", "MH", "LR")
/** Where road signs and forecasts give miles an hour. */
private val MILES = FAHRENHEIT + setOf("GB", "MM")
/** Where rain is measured in inches. */
private val INCHES = setOf("US", "PR", "GU", "VI", "AS", "MP", "UM", "LR")

/**
 * The units a first start assumes, from the device's COUNTRY (not its
 * language: English is read in Celsius in most of the world): °F / mph / in
 * in the United States, °C / mph / mm in Britain, °C / km/h / mm everywhere
 * else and wherever the country is not said. Always changeable in the gear.
 */
fun unitsFor(locale: Locale): Units {
    val c = locale.country.uppercase(Locale.ROOT)
    return Units(
        if (c in FAHRENHEIT) TempUnit.F else TempUnit.C,
        if (c in MILES) WindUnit.MPH else WindUnit.KMH,
        if (c in INCHES) RainUnit.IN else RainUnit.MM,
    )
}

fun percent(v: Float): String = if (v.isNaN()) "–" else "${v.roundToInt()}%"

/**
 * From what chance a day's row shows it (an unlikely shower is noise beside
 * the mm): the person's choice in Settings › Chance of rain, one of
 * [DAY_CHANCE_CHOICES]; 0 = always, whenever the service gives one.
 */
const val DAY_CHANCE_DEFAULT = 10
val DAY_CHANCE_CHOICES = listOf(0, 10, 20, 30, 50)

/** "Always", "10%": a [DAY_CHANCE_CHOICES] as the setting says it. */
fun dayChanceChoice(from: Int): String = if (from <= 0) "Always" else "$from%"

/**
 * A day row's chance of rain, beside its mm: the service's daily
 * `precipitation_probability_max` (the day's highest hourly chance of at
 * least 0.1 mm, worked out by Open-Meteo from ensemble models), rounded.
 * "" when not given, or under [from] (the setting; 0 shows every chance
 * given, "0%" included — a figure the service gave, never one made up).
 */
fun dayChance(v: Float, from: Int = DAY_CHANCE_DEFAULT): String =
    if (v.isNaN() || (from > 0 && v.roundToInt() < from)) "" else percent(v)
fun pressure(v: Float): String = if (v.isNaN()) "–" else "${v.roundToInt()} hPa"
fun uv(v: Float): String = if (v.isNaN()) "–" else String.format(Locale.ROOT, "%.1f", v)

private val COMPASS = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")

/** Where the wind comes from, as a compass point; "" when unknown. */
fun compass(deg: Float): String = if (deg.isNaN()) "" else COMPASS[(((deg % 360f + 360f) % 360f) / 45f).roundToInt() % 8]

/** Where the wind blows TO, in degrees, given where it comes FROM (which is what forecasts report). */
fun windTo(from: Float): Float = if (from.isNaN()) Float.NaN else ((from + 180f) % 360f + 360f) % 360f

private const val ARROWS = "↑↗→↘↓↙←↖"

/** An arrow flying WITH the wind — it points where the air is going — for a wind that comes FROM [from]; "" when unknown. */
fun windArrow(from: Float): String = if (from.isNaN()) "" else ARROWS[(windTo(from) / 45f).roundToInt() % 8].toString()

/**
 * The mean direction of [dirs] (degrees), each weighted by [weights] — a
 * vector mean, so 350° and 10° average to north, not south. NaN when nothing
 * is known or the winds cancel out.
 */
fun meanDirection(dirs: List<Float>, weights: List<Float>): Float {
    var x = 0.0; var y = 0.0
    for (i in dirs.indices) {
        val d = dirs[i]; val w = weights.getOrElse(i) { 1f }
        if (d.isNaN() || w.isNaN()) continue
        x += w * kotlin.math.sin(Math.toRadians(d.toDouble())); y += w * kotlin.math.cos(Math.toRadians(d.toDouble()))
    }
    if (kotlin.math.hypot(x, y) < 1e-6) return Float.NaN
    return ((Math.toDegrees(kotlin.math.atan2(x, y)) + 360.0) % 360.0).toFloat()
}
