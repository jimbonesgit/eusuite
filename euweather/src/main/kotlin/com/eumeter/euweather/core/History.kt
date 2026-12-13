package com.eumeter.euweather.core

import com.eumeter.common.UseRows
import com.eumeter.common.WeatherKind
import java.time.LocalDate
import kotlin.math.roundToLong

/**
 * THE WEATHER YOU LIVED THROUGH (docs/INTEGRATION.md §3.2, §10.6; Jim,
 * 2026-11-18: "euweather can similarly record weather history").
 *
 * Every forecast euweather fetches starts at midnight of the place's day, so
 * its hours before now are the model's own reading of the weather that has
 * just been — the nearest thing to an observation an open model gives, and
 * the same grid point the forecast was for. Those passed hours are kept,
 * one line an hour; a later fetch of the same hour replaces it (closer to
 * the event, a better reading). When "keep" is on, the background refresh
 * also asks the service for its own recent past ([pastDays], up to three
 * months) to fill the days euweather fetched nothing — the same model's
 * reading of those hours, never a guess of ours. Hours older than the
 * service keeps stay missing.
 *
 * Kept for one place: the person's own — "here" when euweather follows the
 * location, else the first saved place. No coordinates are written, only
 * the weather.
 *
 * File: one per month, `history/<yyyy-MM>.csv`:
 *     at,tzOffsetMin,tzId,temp,feels,rain,cloud,wind,pressure,humidity
 * at = epoch ms of the hour, the rest as the service gives them (°C, mm in
 * the hour ending at `at`, %, km/h, hPa); blank = unknown.
 *
 * Platform-neutral: no android.* here.
 */
object History {
    const val HEADER = "at,tzOffsetMin,tzId,temp,feels,rain,cloud,wind,pressure,humidity"
    private const val HOUR = 3_600_000L

    class Hour(
        val at: Long, val tzOffsetMin: Int, val tzId: String,
        val temp: Float, val feels: Float, val rain: Float, val cloud: Float,
        val wind: Float, val pressure: Float, val humidity: Float,
    ) {
        /** "yyyy-MM-dd" on the clock it was lived on. */
        val date: String get() = UseRows.localDate(at, tzOffsetMin)
        /** The day this hour's rain fell on: rain is for the hour ENDING at [at], so the day it started on ([fellOnDay]). */
        val rainDate: String get() = fellOnDay(java.time.LocalDateTime.ofEpochSecond(at / 1000L, 0, java.time.ZoneOffset.ofTotalSeconds(tzOffsetMin * 60))).toString()
        fun value(k: WeatherKind): Float = when (k) {
            WeatherKind.TEMP -> temp; WeatherKind.FEELS -> feels; WeatherKind.RAIN -> rain; WeatherKind.CLOUD -> cloud
            WeatherKind.WIND -> wind; WeatherKind.PRESSURE -> pressure; WeatherKind.HUMIDITY -> humidity
        }
    }

    /** The whole hours of [f] that have passed by [now] (an hour still running is left for a later fetch). */
    fun passed(f: Forecast, now: Long): List<Hour> {
        val h = f.hourly
        val out = ArrayList<Hour>()
        for (i in 0 until h.size) {
            val zoned = h.time[i].atZone(f.zone)
            val at = zoned.toInstant().toEpochMilli()
            if (at > now) break
            out += Hour(at, zoned.offset.totalSeconds / 60, f.zone.id,
                h.temp[i], h.feels[i], h.rain[i], h.cloud[i], h.wind[i], h.pressure[i], h.humidity[i])
        }
        return out
    }

    /** The furthest back the service reads its recent past (/v1/forecast `past_days`). */
    const val MAX_PAST_DAYS = 92

    /**
     * FILLING GAPS: how many whole days back to ask for so that everything
     * after the newest kept hour ([newestKept], epoch ms; null = nothing kept)
     * comes back. Counted in elapsed time, not calendar days — the place's
     * zone isn't known here — with an hour spare so a short (DST) day never
     * leaves the gap's first hours out; asking a day too many costs nothing
     * (a kept hour is just read again). At least one, at most what the service
     * keeps; a gap older than that stays a gap.
     */
    fun pastDays(newestKept: Long?, now: Long): Int {
        if (newestKept == null || newestKept >= now) return 1
        val gap = now - newestKept + HOUR
        val days = (gap + DAY - 1) / DAY
        return days.coerceIn(1L, MAX_PAST_DAYS.toLong()).toInt()
    }
    private const val DAY = 24 * HOUR

    /** Month file name for an hour: "2026-11.csv". */
    fun fileOf(at: Long, tzOffsetMin: Int): String = UseRows.localDate(at, tzOffsetMin).substring(0, 7) + ".csv"

    private fun num(v: Float) = if (v.isNaN()) "" else ((v * 10).roundToLong() / 10.0).toString()

    fun line(h: Hour): String = listOf(h.at.toString(), h.tzOffsetMin.toString(), h.tzId,
        num(h.temp), num(h.feels), num(h.rain), num(h.cloud), num(h.wind), num(h.pressure), num(h.humidity)).joinToString(",")

    fun parse(text: String): List<Hour> = text.lineSequence().mapNotNull { l ->
        val p = l.split(',')
        if (p.size < 10 || p[0] == "at") return@mapNotNull null
        fun f(s: String) = s.toFloatOrNull() ?: Float.NaN
        Hour(p[0].toLongOrNull() ?: return@mapNotNull null, p[1].toIntOrNull() ?: 0, p[2],
            f(p[3]), f(p[4]), f(p[5]), f(p[6]), f(p[7]), f(p[8]), f(p[9]))
    }.toList()

    /** [old] file text with [fresh] hours laid over it (same hour: the fresh one), in time order. */
    fun merge(old: String?, fresh: List<Hour>): String {
        val byHour = java.util.TreeMap<Long, Hour>()
        old?.let { parse(it).forEach { h -> byHour[h.at] = h } }
        fresh.forEach { h -> byHour[h.at] = h }
        return buildString {
            append(HEADER).append('\n')
            byHour.values.forEach { append(line(it)).append('\n') }
        }
    }

    /** Hours as weather-use rows for eumeter (UseRows, subject "here"). */
    fun rows(hours: List<Hour>): List<UseRows.Row> = hours.flatMap { h ->
        WeatherKind.entries.mapNotNull { k ->
            val v = h.value(k)
            if (v.isNaN()) null
            else UseRows.Row(k.id, "here",
                if (k == WeatherKind.RAIN) h.at - HOUR else h.at, h.at,
                h.tzOffsetMin, h.tzId, (v * k.scale).roundToLong())
        }
    }

    /** One lived day, as euweather's own history page shows it. */
    class DayLived(val date: LocalDate, val hours: Int, val min: Float, val max: Float, val rain: Float, val cloud: Float)

    /**
     * Days, newest first. Figures over the hours that are known; [DayLived.hours] says how many.
     * A day's rain is what fell in it: the hours ending 01:00 to the next midnight ([Hour.rainDate]). It was
     * added by the hour's stamp, so rain after 23:00 went to the next day (the fault mended in [dayDetail]
     * on 2026-12-08, here on 2026-12-09).
     */
    fun days(hours: List<Hour>): List<DayLived> {
        val rainOf = hours.filter { !it.rain.isNaN() }.groupBy { it.rainDate }
        return hours.groupBy { it.date }.map { (d, hs) ->
            fun known(sel: (Hour) -> Float) = hs.map(sel).filter { !it.isNaN() }
            val t = known { it.temp }
            val c = known { it.cloud }
            DayLived(LocalDate.parse(d), hs.size, t.minOrNull() ?: Float.NaN, t.maxOrNull() ?: Float.NaN,
                rainOf[d].orEmpty().map { it.rain }.sum(), if (c.isEmpty()) Float.NaN else c.average().toFloat())
        }.sortedByDescending { it.date }
    }
}
