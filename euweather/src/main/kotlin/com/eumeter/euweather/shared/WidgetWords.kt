package com.eumeter.euweather

import com.eumeter.euweather.core.Forecast
import com.eumeter.euweather.core.Sky
import com.eumeter.euweather.core.Units
import com.eumeter.euweather.core.skyOf

/** What the widgets say, worked out from the kept forecast. No Android here: tested on the JVM. */

/** How far ahead the widget's rain line looks. */
const val WIDGET_RAIN_HOURS = 6

/**
 * What falls in the [hours] hours after the whole hourly index [now], in mm
 * (the hour ENDING at now+1 is the one we are in). NaN when the forecast
 * says nothing about any of those hours — unknown is not "dry".
 */
fun rainAhead(f: Forecast, now: Int, hours: Int = WIDGET_RAIN_HOURS): Float {
    val h = f.hourly
    var sum = 0f; var known = false
    for (i in now + 1..minOf(now + hours, h.size - 1)) {
        val r = h.rain[i]
        if (!r.isNaN()) { sum += r; known = true }
    }
    return if (known) sum else Float.NaN
}

/** The cm of snow in the same hours as [rainAhead]; NaN when the forecast gives no snowfall for any of them. */
fun snowAhead(f: Forecast, now: Int, hours: Int = WIDGET_RAIN_HOURS): Float {
    val h = f.hourly
    var sum = 0f; var known = false
    for (i in now + 1..minOf(now + hours, h.size - 1)) {
        val c = h.snow.getOrElse(i) { Float.NaN }
        if (!c.isNaN()) { sum += c; known = true }
    }
    return if (known) sum else Float.NaN
}

/** The widget's rain line: "Next 6 h: 1.2 mm", "Next 6 h: 2.5 cm snow", "Next 6 h: dry", or nothing when it is not known. */
fun rainAheadText(f: Forecast, now: Int, units: Units, hours: Int = WIDGET_RAIN_HOURS): String {
    val mm = rainAhead(f, now, hours)
    return when {
        mm.isNaN() -> ""
        mm < 0.1f -> "Next $hours h: dry"
        else -> "Next $hours h: ${com.eumeter.euweather.core.fallAmount(mm, snowAhead(f, now, hours), units)}"
    }
}

/** The sky at the whole hourly index [i], and whether it is night there. */
fun skyAt(f: Forecast, i: Int): Pair<Sky, Boolean> {
    val h = f.hourly
    if (i !in 0 until h.size) return Sky.UNKNOWN to false
    return skyOf(h.code[i]) to !h.isDay[i]
}

/** Which words a widget shows where: beside the value ([side]) and on the one line under it ([under]); null = not shown. */
class WidgetLines(val side: String?, val under: String?)

/**
 * WHAT A WIDGET OF [w]×[h] dp HAS ROOM TO SAY (the family face: a title line,
 * the glyph and value, one line under them, then the graph). Decided here so
 * that no line is ever half-shown or cut to a stub:
 *
 *  - beside the value there is room for a sentence only on a WIDE face
 *    (180 dp and up); on a narrow one — a launcher's 2×1 or 2×2 — the
 *    sentence takes the line UNDER the value instead, at full width;
 *  - the line under the value needs 80 dp of height (title 16 + value row +
 *    line 16 + edges 16), or its lower half would be sliced off;
 *  - on a wide face that line is the next hours' rain — except that the
 *    graph widget ([graphFirst]) keeps the height for its graph until it
 *    is 150 dp tall.
 */
fun widgetLines(w: Int, h: Int, graphFirst: Boolean, sentence: String, rainLine: String): WidgetLines {
    val wide = w >= 180
    val roomUnder = h >= 80
    return if (wide) WidgetLines(sentence.ifEmpty { null }, rainLine.takeIf { it.isNotEmpty() && roomUnder && (!graphFirst || h >= 150) })
    else WidgetLines(null, sentence.takeIf { it.isNotEmpty() && roomUnder })
}
