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

/**
 * THE ONE PLAIN SENTENCE under the temperature: what matters in the next
 * day, said the way a person would — "Light rain until 16:00", "Overcast,
 * rain from 21:00", "Clear". [now] is a whole hourly index; [clock] words an
 * hour the way this device shows time.
 */
fun phrase(f: Forecast, now: Int, clock: (LocalDateTime) -> String): String {
    val h = f.hourly
    if (now !in 0 until h.size) return ""
    val today = h.time[now].toLocalDate()
    fun at(i: Int): String = (if (h.time[i].toLocalDate() == today) "" else "tomorrow ") + clock(h.time[i])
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
