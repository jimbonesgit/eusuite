package com.eumeter.euweather.core

import java.time.LocalDate
import java.time.LocalDateTime

/**
 * ONE DAY, looked into (the day rows open into this): its hours on the
 * forecast's columns, how much rain and when, the wind and where it comes
 * from, and what each model makes of the day — the figures, not a verdict.
 */
class DayDetail(
    val date: LocalDate,
    /** The day's hours on the forecast's columns: [first] and how many. */
    val first: Int,
    val count: Int,
    /** mm in the day (the service's own daily sum where it gives one, else the hours added up); NaN = unknown. */
    val rain: Float,
    /** How many of the day's hours are wet ([WET_MM] or more). */
    val wetHours: Int,
    /** The wettest hour: its mm, and the hour it STARTS (null when the day is dry). */
    val rainPeak: Float,
    val rainPeakFrom: LocalDateTime?,
    /** The highest chance of rain in any hour, %; NaN = not given. */
    val chanceMax: Float,
    val windMax: Float,
    val gustMax: Float,
    /** Where the day's wind comes FROM, degrees: the mean of the hours, each weighted by its speed. */
    val windFrom: Float,
    val models: List<ModelDay>,
    /** cm of fresh snow in the day (the service's daily sum, else the hours'); NaN = not given. Its water is in [rain]. */
    val snow: Float = Float.NaN,
    /** The wettest hour's snow, cm, when it snowed then; NaN otherwise. */
    val snowPeak: Float = Float.NaN,
    /** What the day's precipitation was: "rain", "snow", "rain and snow" ([dayFallWord]). */
    val kind: String = "rain",
)

/** What one model makes of a day: its highest and lowest hour and its rain, over [hours] hours it gives. */
class ModelDay(val model: Model, val high: Float, val low: Float, val rain: Float, val hours: Int)

/** The lowest and highest of [values] that are known, or null when none is. */
fun rangeOf(values: List<Float>): Pair<Float, Float>? {
    val v = values.filter { !it.isNaN() }
    return if (v.isEmpty()) null else v.min() to v.max()
}

/**
 * THE DAY AN HOUR'S RAIN FELL ON. The service gives rain and snow for the hour ENDING at a stamp, so what is
 * stamped 00:00 fell the evening before: its day is the day the hour STARTED on. The one rule for every place
 * hours are added into days (a day's detail here, the history page's days, a model's rain days in Accuracy).
 */
fun fellOnDay(ending: java.time.LocalDateTime): LocalDate = ending.minusHours(1).toLocalDate()

fun dayDetail(f: Forecast, date: LocalDate, runs: List<ModelRun> = emptyList()): DayDetail? {
    val h = f.hourly
    val first = f.indexOfDay(date)
    if (first < 0) return null
    var count = 0
    while (first + count < h.size && h.time[first + count].toLocalDate() == date) count++
    val hours = first until first + count
    val day = f.days.firstOrNull { it.date == date }
    // WHAT FELL IN THE DAY IS THE HOURS ENDING 01:00 TO MIDNIGHT (2026-12-08, second pass). rain[i] and snow[i] are
    // what fell in the hour ENDING at time[i], so the hour at 00:00 fell the evening before and the day's last
    // hour ends at the next midnight. Until now the hours 00:00 to 23:00 were read: a day could say "most from
    // 23:00" of the evening before, and one whose rain all fell after 23:00 said "None" beside the day's own sum.
    val fell = (first + 1..minOf(first + count, h.size - 1)).filter { fellOnDay(h.time[it]) == date }
    val known = fell.filter { !h.rain[it].isNaN() }
    val snowKnown = fell.filter { !h.snow.getOrElse(it) { Float.NaN }.isNaN() }
    val snow = day?.snow?.takeIf { !it.isNaN() } ?: if (snowKnown.isEmpty()) Float.NaN else snowKnown.sumOf { h.snow[it].toDouble() }.toFloat()
    val peak = known.maxByOrNull { h.rain[it] }?.takeIf { h.rain[it] >= WET_MM }
    fun top(a: FloatArray) = hours.map { a[it] }.filter { !it.isNaN() }.maxOrNull() ?: Float.NaN
    val rain = day?.rain?.takeIf { !it.isNaN() } ?: if (known.isEmpty()) Float.NaN else known.sumOf { h.rain[it].toDouble() }.toFloat()
    return DayDetail(
        date, first, count,
        rain = rain,
        wetHours = known.count { h.rain[it] >= WET_MM },
        rainPeak = peak?.let { h.rain[it] } ?: 0f,
        // rain[i] is the hour ENDING at time[i]: it started an hour before.
        rainPeakFrom = peak?.let { h.time[it].minusHours(1) },
        chanceMax = day?.rainChance?.takeIf { !it.isNaN() } ?: top(h.rainChance),
        windMax = day?.windMax?.takeIf { !it.isNaN() } ?: top(h.wind),
        gustMax = top(h.gusts),
        windFrom = meanDirection(hours.map { h.windDir[it] }, hours.map { h.wind[it] }),
        snow = snow,
        snowPeak = peak?.let { h.snow.getOrElse(it) { Float.NaN } } ?: Float.NaN,
        kind = dayFallWord(Day(date, day?.code ?: -1, Float.NaN, Float.NaN, rain, Float.NaN, null, null, Float.NaN, snow)),
        models = runs.mapNotNull { r ->
            // A run laid on an earlier, shorter forecast (the moment after a new one arrives) has no such hours: unknown, not a crash.
            val t = hours.map { r.temp.getOrElse(it) { Float.NaN } }.filter { !it.isNaN() }
            if (t.isEmpty()) return@mapNotNull null
            val wet = fell.map { r.rain.getOrElse(it) { Float.NaN } }.filter { !it.isNaN() }
            ModelDay(r.model, t.max(), t.min(), if (wet.isEmpty()) Float.NaN else wet.sum(), t.size)
        },
    )
}

/**
 * Where the models stand at ONE hour: the lowest and highest temperature
 * among those that give one, and the lowest and highest rain for the hour
 * ending there. Null when fewer than two models speak — one is not a spread.
 */
class HourSpread(val models: Int, val tempLow: Float, val tempHigh: Float, val rainLow: Float, val rainHigh: Float)

fun hourSpread(runs: List<ModelRun>, i: Int): HourSpread? {
    val t = runs.mapNotNull { it.temp.getOrNull(i)?.takeIf { v -> !v.isNaN() } }
    if (t.size < 2) return null
    val r = runs.mapNotNull { it.rain.getOrNull(i)?.takeIf { v -> !v.isNaN() } }
    return HourSpread(t.size, t.min(), t.max(), r.minOrNull() ?: Float.NaN, r.maxOrNull() ?: Float.NaN)
}
