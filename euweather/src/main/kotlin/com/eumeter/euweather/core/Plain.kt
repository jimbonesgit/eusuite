package com.eumeter.euweather.core

import kotlin.math.roundToInt

/**
 * PLAIN FIGURES in words (2026-11-22): the day in one line, and the figure
 * each of the graph's lines has at one hour — what its chip under the graph
 * says. Words and numbers only, drawn by shared/Screen.kt, tested on the JVM
 * (PlainTest). Every figure is the forecast's own (the service's daily and
 * hourly columns); nothing here is averaged or made up, and what the
 * forecast does not give is left out, never shown as 0.
 */

/**
 * A day in one line: "Today: high 12° · low 4° · rain 60% · 2.4 mm" (or
 * "snow 70% · 3.0 cm snow", "rain and snow 80% · 5.0 mm with 2.0 cm snow").
 * The high, low and rain are the service's daily figures (temperature_2m_max
 * / _min, precipitation_probability_max, precipitation_sum). A dry day with
 * no chance worth the name says "no rain"; a chance with a dry amount says
 * the chance alone; rain the forecast knows nothing of is not mentioned.
 * "" when the day has neither a high nor a low.
 */
fun dayLine(day: Day, label: String, units: Units): String {
    if (day.max.isNaN() && day.min.isNaN()) return ""
    val wet = !day.rain.isNaN() && day.rain >= WET_MM
    val chance = day.rainChance.takeIf { !it.isNaN() }
    // Snow is said as snow, in cm; rain and snow together as both (core/Words.kt dayFallWord, fallAmount).
    val kind = dayFallWord(day)
    val rain = when {
        wet -> "$kind " + listOfNotNull(chance?.let(::percent), fallAmount(day.rain, day.snow, units)).joinToString(" · ")
        chance != null && chance >= 10f -> "$kind ${percent(chance)}"
        !day.rain.isNaN() || chance != null -> "no rain"
        else -> null
    }
    val bits = listOfNotNull(
        day.max.takeIf { !it.isNaN() }?.let { "high ${units.temp(it)}" },
        day.min.takeIf { !it.isNaN() }?.let { "low ${units.temp(it)}" },
        rain,
    )
    return "$label: " + bits.joinToString(" · ")
}

/** UV index in the World Health Organization's bands. */
fun uvWord(v: Float): String = when {
    v.isNaN() -> ""
    v < 3f -> "low"
    v < 6f -> "moderate"
    v < 8f -> "high"
    v < 11f -> "very high"
    else -> "extreme"
}

/**
 * WHAT A LINE OF THE GRAPH READS at the hour looked at ([i]; [at] its
 * fractional index, as the big temperature is read between two hours): the
 * figure its chip carries under the graph, so the chip that draws dew point
 * also says the dew point. Rain's chance is that of the hour STARTING here
 * (the column after, as everywhere in the app). The air and the likely range
 * are separate requests: until they are there ([air], [spread]) the chip
 * says nothing — "" — and never a made-up figure; likewise any quantity the
 * forecast does not give for the hour.
 */
fun lineFigure(line: Line, f: Forecast, i: Int, at: Float, units: Units, air: Air?, spread: Spread?): String {
    val h = f.hourly
    if (i !in 0 until h.size) return ""
    fun known(a: FloatArray): Float? = a.at(at).takeIf { !it.isNaN() }
    return when (line) {
        Line.FEELS -> known(h.feels)?.let { units.temp(it) }
        Line.DEW -> known(h.dew)?.let { units.temp(it) }
        Line.CHANCE -> h.rainChance.getOrNull(i + 1)?.takeIf { !it.isNaN() }?.let(::percent)
        Line.WIND -> known(h.wind)?.let { w ->
            val g = known(h.gusts)
            if (g == null) units.wind(w) else "${units.windValue(w).roundToInt()} / ${units.wind(g)}"
        }
        Line.CLOUD -> known(h.cloud)?.let(::percent)
        Line.PRESSURE -> known(h.pressure)?.let(::pressure)
        Line.HUMIDITY -> known(h.humidity)?.let(::percent)
        Line.UV -> known(h.uv)?.let { "${uv(it)} ${uvWord(it)}" }
        Line.AIR -> air?.aqi?.getOrNull(i)?.takeIf { !it.isNaN() }?.let { "${it.roundToInt()} ${aqiWord(it)}" }
        Line.SPREAD -> spread?.takeIf { it.known.getOrNull(i) == true }?.let { sp ->
            if (units.temp(sp.t10[i]) == units.temp(sp.t90[i])) units.temp(sp.t10[i]) else "${units.temp(sp.t10[i])} to ${units.temp(sp.t90[i])}"
        }
    }.orEmpty()
}
