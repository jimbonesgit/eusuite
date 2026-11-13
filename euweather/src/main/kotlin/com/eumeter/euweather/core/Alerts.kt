package com.eumeter.euweather.core

import java.time.LocalDateTime

/**
 * Something worth saying unasked. [key] names the EVENT, so the same rain
 * or the same window is told once however often the forecast is re-read;
 * [at] is when it begins.
 */
data class Alert(val kind: String, val key: String, val at: LocalDateTime, val title: String, val text: String)

const val ALERT_RAIN = "rain"
const val ALERT_FROST = "frost"
const val ALERT_CONDITION = "condition"

/** How far ahead rain and an opening window are announced, in hours. */
const val RAIN_AHEAD = 2
const val WINDOW_AHEAD = 3

/**
 * What is due at hour [now] of [f] — decided here, on the phone, from the
 * forecast it already holds. No push service: nothing knows what you asked
 * to be told. The caller drops what it has told already.
 *
 *  - rain:  dry now, and wet within [RAIN_AHEAD] hours.
 *  - frost: from mid-afternoon, a night ahead that falls to 0° or below.
 *  - a condition marked notify: a window opening now or within [WINDOW_AHEAD] hours.
 */
fun alertsDue(
    f: Forecast,
    now: Int,
    rain: Boolean,
    frost: Boolean,
    conditions: List<Condition>,
    units: Units,
    clock: (LocalDateTime) -> String,
): List<Alert> {
    val h = f.hourly
    if (now !in 0 until h.size) return emptyList()
    val out = ArrayList<Alert>()

    if (rain && !h.wet(now + 1)) {
        // rain[j] falls in the hour starting at j - 1.
        val j = (now + 2..now + 1 + RAIN_AHEAD).firstOrNull { h.wet(it) }
        if (j != null) {
            val end = (j + 1 until h.size).firstOrNull { !h.wet(it) && !h.wet(it + 1) }
            val what = h.falling(j).replaceFirstChar { it.uppercase() }
            out += Alert(
                ALERT_RAIN, h.time[j - 1].toString(), h.time[j - 1], "$what from ${clock(h.time[j - 1])}",
                if (end != null && end - j < 24) "Until about ${clock(h.time[end - 1])}." else "",
            )
        }
    }

    if (frost && h.time[now].hour >= 14) {
        // Tonight = from now to nine tomorrow morning.
        val until = (now until h.size).firstOrNull { it > now && h.time[it].hour == 9 && h.time[it].toLocalDate() != h.time[now].toLocalDate() } ?: (h.size - 1)
        val coldest = (now..until).filter { !h.temp[it].isNaN() }.minByOrNull { h.temp[it] }
        if (coldest != null && h.temp[coldest] <= 0f) out += Alert(
            ALERT_FROST, h.time[now].toLocalDate().toString(), h.time[coldest], "Frost tonight",
            "Down to ${units.temp(h.temp[coldest])} around ${clock(h.time[coldest])}.",
        )
    }

    for (c in conditions) if (c.notify) {
        val w = c.windows(h).firstOrNull { it.first in now..now + WINDOW_AHEAD } ?: continue
        val closes = if (w.last + 1 < h.size) clock(h.time[w.last + 1]) else ""
        out += Alert(
            ALERT_CONDITION, "${c.id}@${h.time[w.first]}", h.time[w.first],
            "${c.name}: ${clock(h.time[w.first])}" + if (closes.isNotEmpty()) "–$closes" else "", c.summary(units),
        )
    }
    return out
}
