package com.eumeter.euweather.core

/**
 * HOW WIDE THE GRAPH LOOKS (Jim, 2026-11-18: "a slider for resolution —
 * how wide the X axis is; extra narrow or extra wide sometimes"). The
 * choices, in hours: half a day up to the whole forecast. The slider steps
 * through those that the forecast still has hours for, and the last step is
 * always "everything there is".
 */
val GRAPH_SPANS = intArrayOf(12, 24, 48, 72, 120, 168)

/** The default: the next two days. */
const val GRAPH_SPAN_DEFAULT = 48

/** The spans the slider offers when [available] hours are left from the graph's first hour: those shorter, then all of it. */
fun graphSpans(available: Int): List<Int> {
    if (available < 2) return emptyList()
    val under = GRAPH_SPANS.filter { it < available }
    return under + available
}

/** The step of [graphSpans] nearest to the [wanted] span (the person's last choice) — so a span kept from a longer forecast still lands somewhere sensible. */
fun spanStep(spans: List<Int>, wanted: Int): Int =
    if (spans.isEmpty()) 0 else spans.indices.minBy { kotlin.math.abs(spans[it] - wanted) }

/** "12 hours", "2 days", "8 days" — how a span is said beside the slider. */
fun spanWords(hours: Int): String = when {
    hours < 36 -> "$hours hours"
    hours % 24 == 0 -> "${hours / 24} days"
    else -> "${(hours / 24.0).let { String.format(java.util.Locale.ROOT, "%.1f", it) }} days"
}

/** Hour ticks along the graph's foot: every 3 h for a day or less, then 6, 12, and only the midnights (0 = none; the day names carry it) for a week or more. */
fun hourTickEvery(count: Int): Int = when {
    count <= 26 -> 3
    count <= 60 -> 6
    count <= 100 -> 12
    else -> 0
}

/**
 * [list] with the item at [from] moved to [to] — the person's own order,
 * never A–Z. Items that are [pinned] lead the list and stay there: a pinned
 * item is not moved, and nothing is moved into the pinned run (euweather's
 * "Here" keeps the first page).
 */
fun <T> movedWithin(list: List<T>, from: Int, to: Int, pinned: (T) -> Boolean): List<T> {
    if (from !in list.indices || to !in list.indices || from == to) return list
    val lead = list.indexOfFirst { !pinned(it) }.let { if (it < 0) list.size else it }
    if (from < lead || pinned(list[from])) return list
    val at = to.coerceAtLeast(lead)
    if (at == from) return list
    return list.toMutableList().apply { add(at, removeAt(from)) }
}

/**
 * What the forecast's OWN line is called, under the graph and in its
 * legend: the model chosen in Settings › Forecast from, or "Automatic" —
 * the service's pick of the finest model for each hour (what Open-Meteo
 * calls its "best match"; the plain word since 2026-11-22). Every line on the
 * graph says what it is (euweather's transparency rule).
 */
fun forecastLineName(source: Model?): String = source?.title ?: AUTO_MODEL
