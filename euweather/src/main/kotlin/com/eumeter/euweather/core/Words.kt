package com.eumeter.euweather.core

import java.time.LocalDateTime

/** What the sky is doing, coarsely — one glyph and one family of words each. */
enum class Sky { CLEAR, PARTLY, CLOUD, FOG, DRIZZLE, RAIN, SNOW, THUNDER, UNKNOWN }

/** WMO weather interpretation codes (the `weather_code` column). */
fun skyOf(code: Int): Sky = when (code) {
    0, 1 -> Sky.CLEAR
    2 -> Sky.PARTLY
    3 -> Sky.CLOUD
    45, 48 -> Sky.FOG
    51, 53, 55, 56, 57 -> Sky.DRIZZLE
    61, 63, 65, 66, 67, 80, 81, 82 -> Sky.RAIN
    71, 73, 75, 77, 85, 86 -> Sky.SNOW
    95, 96, 99 -> Sky.THUNDER
    else -> Sky.UNKNOWN
}

fun codeWord(code: Int): String = when (code) {
    0 -> "Clear"
    1 -> "Mostly clear"
    2 -> "Partly cloudy"
    3 -> "Overcast"
    45, 48 -> "Fog"
    51, 53, 55 -> "Drizzle"
    56, 57 -> "Freezing drizzle"
    61 -> "Light rain"
    63 -> "Rain"
    65 -> "Heavy rain"
    66, 67 -> "Freezing rain"
    71 -> "Light snow"
    73 -> "Snow"
    75 -> "Heavy snow"
    77 -> "Snow grains"
    80 -> "Light showers"
    81 -> "Showers"
    82 -> "Heavy showers"
    85, 86 -> "Snow showers"
    95 -> "Thunderstorm"
    96, 99 -> "Thunderstorm with hail"
    else -> ""
}

/** An hour counts as wet from this much; below it models are only murmuring. */
const val WET_MM = 0.1f

internal fun Hourly.wet(i: Int): Boolean = i in 0 until size && rain[i] >= WET_MM

/** What is falling in hour [i], by kind first and amount second. */
internal fun Hourly.falling(i: Int): String = when (skyOf(code[i])) {
    Sky.SNOW -> "snow"
    Sky.THUNDER -> "thunderstorms"
    Sky.DRIZZLE -> "drizzle"
    else -> when {
        rain[i] < 0.5f -> "light rain"
        rain[i] < 4f -> "rain"
        else -> "heavy rain"
    }
}

/** From this many wet hours a day reads as a wet one, however little fell in each. */
const val DAY_WET_HOURS = 3

/**
 * A DAY as one mark: what it is mostly like ([sky]), and — when only a
 * little falls — that it does ([trace]: RAIN or SNOW, drawn as one drop or
 * flake under the day's own sky).
 */
data class DaySky(val sky: Sky, val trace: Sky? = null) {
    val word: String
        get() {
            val base = when (sky) {
                Sky.CLEAR -> "Clear"; Sky.PARTLY -> "Partly cloudy"; Sky.CLOUD -> "Cloudy"; Sky.FOG -> "Fog"
                Sky.DRIZZLE -> "Light rain"; Sky.RAIN -> "Rain"; Sky.SNOW -> "Snow"; Sky.THUNDER -> "Thunderstorms"
                Sky.UNKNOWN -> ""
            }
            return when (trace) { null -> base; Sky.SNOW -> "$base, a little snow"; else -> "$base, a little rain" }
        }
}

private fun falls(s: Sky): Boolean = s == Sky.DRIZZLE || s == Sky.RAIN || s == Sky.SNOW || s == Sky.THUNDER

/**
 * The mark for day [d], read off its HOURS — not the service's daily
 * weather code, which is the day's WORST hour: one tenth of a millimetre at
 * four in the morning made a clear day a rain day, and a week of days all
 * looked alike.
 *
 * - The sky is the daylight hours' cloud on average (fog when most of them are fog).
 * - Rain is the mark when it is a rain day ([RAIN_DAY_MM] in all — three
 *   drops) or wet for [DAY_WET_HOURS] hours or more with less than that (two
 *   drops); snow when most of the wet hours are snow; a thunderstorm in any hour.
 * - Less than that but not nothing ([WET_MM]) is a trace: the day's own sky
 *   with one drop, and a cloud for it to fall from.
 *
 * Without hourly codes for the day, the daily code stands, held to the same amounts.
 */
fun daySky(f: Forecast, d: Day): DaySky {
    val h = f.hourly
    val first = f.indexOfDay(d.date)
    val hours = if (first < 0) emptyList() else (first until h.size).takeWhile { h.time[it].toLocalDate() == d.date }
    val known = hours.filter { skyOf(h.code[it]) != Sky.UNKNOWN }
    val wet = hours.filter { h.wet(it) }
    val total = if (!d.rain.isNaN()) d.rain else wet.sumOf { h.rain[it].toDouble() }.toFloat()
    val daily = skyOf(d.code)

    if (known.any { skyOf(h.code[it]) == Sky.THUNDER } || (known.isEmpty() && daily == Sky.THUNDER)) return DaySky(Sky.THUNDER)
    val snow = if (wet.isEmpty()) daily == Sky.SNOW else wet.count { skyOf(h.code[it]) == Sky.SNOW } * 2 > wet.size
    if (total >= RAIN_DAY_MM) return DaySky(if (snow) Sky.SNOW else if (wet.isNotEmpty() && wet.all { skyOf(h.code[it]) == Sky.DRIZZLE }) Sky.DRIZZLE else Sky.RAIN)
    if (wet.size >= DAY_WET_HOURS) return DaySky(if (snow) Sky.SNOW else Sky.DRIZZLE)

    // What the day looks like: its daylight hours (all of them where there is no daylight).
    val light = known.filter { h.isDay[it] }.ifEmpty { known }
    val sky = when {
        light.isEmpty() -> if (falls(daily)) Sky.CLOUD else daily
        light.count { skyOf(h.code[it]) == Sky.FOG } * 2 > light.size -> Sky.FOG
        else -> {
            val cover = light.map { when (skyOf(h.code[it])) { Sky.CLEAR -> 0f; Sky.PARTLY -> 1f; else -> 2f } }.average()
            if (cover < 0.5) Sky.CLEAR else if (cover < 1.5) Sky.PARTLY else Sky.CLOUD
        }
    }
    if (total < WET_MM && wet.isEmpty()) return DaySky(sky)
    // A drop needs a cloud to fall from: a clear day with a trace is drawn partly cloudy.
    return DaySky(if (sky == Sky.CLEAR || sky == Sky.PARTLY) Sky.PARTLY else Sky.CLOUD, if (snow) Sky.SNOW else Sky.RAIN)
}

/**
 * THE ONE PLAIN SENTENCE under the temperature: what matters in the next
 * day, said the way a person would — "Light rain until 16:00", "Overcast,
 * rain from 21:00", "Clear". [now] is a whole hourly index; [clock] words an
 * hour the way this device shows time.
 */
fun phrase(f: Forecast, now: Int, clock: (LocalDateTime) -> String): String =
    phrase(f, now, com.eumeter.common.FamilyDay.minute, clock)

/** [phrase] for a person whose day turns at [dayChangeMinute] (minutes after midnight): what "tomorrow" means in it. */
fun phrase(f: Forecast, now: Int, dayChangeMinute: Int, clock: (LocalDateTime) -> String): String {
    val h = f.hourly
    if (now !in 0 until h.size) return ""
    // "TOMORROW" BY THE PERSON'S OWN DAY (eu-common FamilyDay: it turns at eumeter's day change, 04:00 unless
    // set): said at 22:00, rain at 02:00 is still tonight, so "from 02:00"; rain at 06:00 is "tomorrow 06:00".
    // Only this wording follows it: the hours are the place's own clock, and the days' figures stay the service's.
    val today = com.eumeter.common.FamilyDay.dateOf(h.time[now], dayChangeMinute)
    fun at(i: Int): String = (if (com.eumeter.common.FamilyDay.dateOf(h.time[i], dayChangeMinute) == today) "" else "tomorrow ") + clock(h.time[i])
    val horizon = minOf(h.size - 1, now + 24)

    // The hour ENDING at now+1 is the one we are in.
    val current = minOf(now + 1, h.size - 1)
    if (h.wet(current)) {
        // It stops at the first hour that starts two dry hours running — one
        // dry hour between showers is not "it stopped".
        val end = (current + 1..horizon).firstOrNull { !h.wet(it) && !h.wet(it + 1) }
        val what = h.falling(current).replaceFirstChar { it.uppercase() }
        return if (end == null) "$what through the next day" else "$what until ${at(end - 1)}"
    }
    val sky = codeWord(h.code[now])
    val next = (current + 1..horizon).firstOrNull { h.wet(it) }
    if (next == null) return sky
    val then = "${h.falling(next)} from ${at(next - 1)}"
    return if (sky.isBlank()) then.replaceFirstChar { it.uppercase() } else "$sky, $then"
}
