package com.eumeter.euweather.core

import java.time.LocalDateTime

/**
 * THE PLAIN ANSWERS at the top of a place's page (2026-11-22, the usability
 * pass: "the first screen answers the question a stranger opened the app to
 * ask, in plain figures; the depth sits under it"): the day in one line, the
 * coming hours as a strip, and the figures of now. Words and numbers only —
 * drawn by shared/Screen.kt, tested on the JVM (PlainTest). Every figure is
 * the forecast's own (the service's daily and hourly columns); nothing here
 * is averaged or made up, and what the forecast does not give is left out,
 * never shown as 0.
 */

/**
 * A day in one line: "Today: high 12° · low 4° · rain 60% · 2.4 mm".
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
    val rain = when {
        wet -> "rain " + listOfNotNull(chance?.let(::percent), units.rain(day.rain)).joinToString(" · ")
        chance != null && chance >= 10f -> "rain ${percent(chance)}"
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

/** One hour of the strip: the hourly index it stands for, and what it says. */
/** [likely] = the rain line is worth the eye (a chance of 10% or more, or a wet hour): a row of "0%" is drawn faint. */
class HourCell(val index: Int, val time: LocalDateTime, val sky: Sky, val night: Boolean, val temp: Float, val rain: String, val likely: Boolean)

/**
 * The next [hours] hours from the whole hourly index [now], for the strip
 * under the header. An hour's rain is that of the hour STARTING there (the
 * column after it, as everywhere in the app): its chance where the service
 * gives one, else its amount when it is wet, else nothing.
 */
fun hourStrip(f: Forecast, now: Int, units: Units, hours: Int = 24): List<HourCell> {
    val h = f.hourly
    if (now !in 0 until h.size) return emptyList()
    return (now..minOf(now + hours, h.size - 1)).map { i ->
        val chance = h.rainChance.getOrNull(i + 1)?.takeIf { !it.isNaN() }
        val mm = h.rain.getOrNull(i + 1)?.takeIf { !it.isNaN() && it >= WET_MM }
        HourCell(i, h.time[i], skyOf(h.code[i]), !h.isDay[i], h.temp[i], chance?.let(::percent) ?: mm?.let { units.rain(it) }.orEmpty(), likely = mm != null || (chance != null && chance >= 10f))
    }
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
 * One plain figure of the hour looked at: its [name], its [value], a second
 * line where one helps ([more]), and the graph line that draws it over the
 * hours ([line]; null = nothing to draw, as the sun's times).
 */
class NowFigure(val line: Line?, val name: String, val value: String, val more: String = "")

/**
 * THE FIGURES OF NOW (or of the hour looked at, [i]; [at] its fractional
 * index): wind, humidity, dew point, UV, pressure, cloud, the air where it
 * has been fetched ([air]; offered where it has not), and the day's sunrise
 * and sunset. A quantity the forecast does not give for the hour is left
 * out. Each is the forecast's hourly value, read between two hours as the
 * big temperature is.
 */
fun nowFigures(f: Forecast, i: Int, at: Float, units: Units, air: Air?, clock: (LocalDateTime) -> String): List<NowFigure> {
    val h = f.hourly
    if (i !in 0 until h.size) return emptyList()
    val out = ArrayList<NowFigure>()
    h.wind.at(at).takeIf { !it.isNaN() }?.let { w ->
        out += NowFigure(Line.WIND, "Wind", "${units.wind(w)} ${compass(h.windDir[i])}".trim(), h.gusts.at(at).takeIf { !it.isNaN() }?.let { "gusts ${units.wind(it)}" }.orEmpty())
    }
    h.humidity.at(at).takeIf { !it.isNaN() }?.let { out += NowFigure(Line.HUMIDITY, "Humidity", percent(it)) }
    h.dew.at(at).takeIf { !it.isNaN() }?.let { out += NowFigure(Line.DEW, "Dew point", units.temp(it)) }
    h.uv.at(at).takeIf { !it.isNaN() }?.let { out += NowFigure(Line.UV, "UV index", uv(it), uvWord(it)) }
    h.pressure.at(at).takeIf { !it.isNaN() }?.let { out += NowFigure(Line.PRESSURE, "Pressure", pressure(it), "at sea level") }
    h.cloud.at(at).takeIf { !it.isNaN() }?.let { out += NowFigure(Line.CLOUD, "Cloud", percent(it), "of the sky") }
    val aqi = air?.aqi?.getOrNull(i)?.takeIf { !it.isNaN() }
    out += if (aqi != null) NowFigure(Line.AIR, "Air quality", aqi.toInt().toString(), aqiWord(aqi)) else NowFigure(Line.AIR, "Air quality", "–", "tap to get it")
    val date = h.time[i].toLocalDate()
    f.days.firstOrNull { it.date == date }?.let { d ->
        if (d.sunrise != null && d.sunset != null) out += NowFigure(null, "Sun", "${clock(d.sunrise)} – ${clock(d.sunset)}", "rise and set")
    }
    return out
}
