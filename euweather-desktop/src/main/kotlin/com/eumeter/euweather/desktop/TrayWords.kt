package com.eumeter.euweather.desktop

import com.eumeter.euweather.clockText
import com.eumeter.euweather.core.BEST_MATCH
import com.eumeter.euweather.core.Forecast
import com.eumeter.euweather.core.Model
import com.eumeter.euweather.core.Place
import com.eumeter.euweather.core.Sky
import com.eumeter.euweather.core.Units
import com.eumeter.euweather.core.at
import com.eumeter.euweather.core.codeWord
import com.eumeter.euweather.core.dayLine
import com.eumeter.euweather.core.phrase
import com.eumeter.euweather.core.skyOf
import com.eumeter.euweather.rainAheadText
import java.time.LocalDateTime

/**
 * WHAT THE TRAY SAYS (Jim, 2026-11-26: "having it drop down quick access
 * from a tray icon would be just lovely"), worked out from the kept
 * forecast of the HOME place — the one the phone's widgets are about —
 * with the very words the app uses (the sentence, the day's line, the
 * widget's rain line). Plain, so it is tested without a desktop.
 *
 * The icon is the sky now ([TrayView.sky], drawn bitone by DeskTray; the
 * mark while there is none); its label beside it is the temperature now.
 * The menu, the desktop's own (native chrome), reads top down: the place
 * and now, the sentence, today, the next hours three apart, then where the
 * figures come from and when they were fetched.
 */
class TrayView(
    /** The sky at this hour and whether it is night there: the tray icon and the panel's glyph; null = nothing to show (the icon is the mark). */
    val sky: Pair<Sky, Boolean>?,
    /** Beside the icon in the top bar: "12°", or "" when not known. */
    val label: String,
    /** The menu's unclickable lines, in order; a null is a separator. */
    val lines: List<String?>,
)

object TrayWords {
    /** The next hours are said this many hours apart… */
    const val STEP_HOURS = 3
    /** …this many of them. */
    const val HOURS_SAID = 4

    fun view(place: Place?, f: Forecast?, units: Units, source: Model?, h24: Boolean, nowMs: Long, problem: String? = null): TrayView {
        if (place == null) return TrayView(null, "", listOf("No place yet: add one in euweather"))
        val name = if (place.here) "Here" else place.name
        val nowF = f?.indexAt(nowMs) ?: Float.NaN
        if (f == null || nowF.isNaN()) {
            val why = problem ?: if (f == null) "No forecast kept yet" else "The kept forecast has run out"
            return TrayView(null, "", listOf(name, why))
        }
        val h = f.hourly
        val now = nowF.toInt()
        val clock = { t: LocalDateTime -> clockText(t.hour, t.minute, h24) }
        val temp = h.temp.at(nowF)
        val feels = h.feels.at(nowF).takeIf { !it.isNaN() && units.temp(it) != units.temp(temp) }
        val head = listOfNotNull(name, units.temp(temp).takeIf { !temp.isNaN() }, feels?.let { "feels ${units.temp(it)}" }).joinToString(" · ")
        val today = f.days.firstOrNull { it.date == h.time[now].toLocalDate() }?.let { dayLine(it, "Today", units) }.orEmpty()
        val hours = (1..HOURS_SAID).mapNotNull { k ->
            val i = now + k * STEP_HOURS
            if (i >= h.size) return@mapNotNull null
            // the rain said is the hour STARTING there (the bar to its right), as the page's head says it
            listOfNotNull(clock(h.time[i]), units.temp(h.temp[i]), codeWord(h.code[i]).ifBlank { null }, com.eumeter.euweather.core.hourFall(h, i + 1, units)).joinToString("  ·  ")
        }
        val from = "Open-Meteo, " + (source?.title ?: BEST_MATCH)
        val fetched = java.time.Instant.ofEpochMilli(f.fetchedAt).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()
        val stamp = "Updated " + clock(fetched) + " · " + from
        val lines = buildList<String?> {
            add(head)
            phrase(f, now, clock).takeIf { it.isNotBlank() }?.let(::add)
            today.takeIf { it.isNotBlank() }?.let(::add)
            rainAheadText(f, now, units).takeIf { it.isNotBlank() }?.let(::add)
            if (hours.isNotEmpty()) { add(null); addAll(hours) }
            add(null); add(stamp)
            // the last try failed: said under what is still shown, which stays the kept forecast
            problem?.let(::add)
        }
        return TrayView(skyOf(h.code[now]) to !h.isDay[now], if (temp.isNaN()) "" else units.temp(temp), lines)
    }
}
