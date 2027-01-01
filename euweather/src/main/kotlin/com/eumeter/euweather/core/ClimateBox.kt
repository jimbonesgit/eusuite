package com.eumeter.euweather.core

import java.time.Month
import java.time.format.TextStyle
import java.util.Locale

/**
 * THE CLIMATE TABLE (Jim, 2026-12-20: "use Wikipedia climate section as
 * reference for what people most often want to know about"): the box every
 * city's article has — record high, mean high, daily mean, mean low, record
 * low, precipitation, days with it, snowfall, sunshine — month by month and
 * for the year, worked out from the days the archive gave.
 *
 * Months go down and quantities across (the article has it the other way
 * round): a phone is narrow, and every column can then be sorted by, which
 * answers "the warmest month" and "the wettest" at a tap.
 */
enum class BoxCol(val id: String, val title: String, val measure: Measure, val kind: Kind, val about: String) {
    RECORD_HIGH("rhigh", "Record high", Measure.HIGH, Kind.TEMP, "the hottest day there has been"),
    HIGH("high", "Mean high", Measure.HIGH, Kind.TEMP, "the mean of the daily highs"),
    MEAN("mean", "Daily mean", Measure.MEAN, Kind.TEMP, "the mean of the days' mean temperatures"),
    LOW("low", "Mean low", Measure.LOW, Kind.TEMP, "the mean of the daily lows"),
    RECORD_LOW("rlow", "Record low", Measure.LOW, Kind.TEMP, "the coldest night there has been"),
    RAIN("rain", "Precip", Measure.RAIN, Kind.RAIN, "rain and melted snow in a usual month, added up"),
    RAIN_DAYS("raindays", "Wet days", Measure.RAIN, Kind.COUNT, "days with 1 mm or more"),
    SNOW("snow", "Snowfall", Measure.SNOW, Kind.SNOW, "centimetres of fresh snow in a usual month, added up"),
    SNOW_DAYS("snowdays", "Snow days", Measure.SNOW, Kind.COUNT, "days with any fresh snow"),
    SUN("sun", "Sunshine", Measure.SUN, Kind.HOURS, "hours of direct sun in a usual month, added up");

    /** Added up over the month (and the year); else a mean or a record. */
    val total: Boolean get() = this == RAIN || this == RAIN_DAYS || this == SNOW || this == SNOW_DAYS || this == SUN
}

/** A column's twelve months (0 = January) and its year; NaN where too little is known. */
class BoxFigures(val col: BoxCol, val months: FloatArray, val year: Float)

/** Days in a month on average over the years (February 28.25). */
private val MONTH_LENGTH = floatArrayOf(31f, 28.25f, 31f, 30f, 31f, 30f, 31f, 31f, 30f, 31f, 30f, 31f)

/**
 * The table for the whole years [from] to [to]. A month's total is the mean
 * day times the month's length, so a few unknown days make it no drier. A
 * month with under 90% of its days known is left unsaid, as every step in
 * Explore is.
 */
fun climateBox(t: DayTable, from: Int, to: Int): List<BoxFigures> {
    val cal = t.cal()
    val want = IntArray(12).also { w -> for (y in from..to) for (m in 1..12) w[m - 1] += java.time.YearMonth.of(y, m).lengthOfMonth() }
    return BoxCol.entries.filter { t.has(it.measure) }.map { c ->
        val v = t.col(c.measure)
        val sum = DoubleArray(12); val n = IntArray(12)
        val top = FloatArray(12) { Float.NaN }
        for (i in 0 until t.size) {
            val x = v[i]
            if (x.isNaN() || cal.year[i] !in from..to) continue
            val m = cal.month[i] - 1
            n[m]++
            sum[m] += if (c == BoxCol.RAIN_DAYS) (if (x >= 1f) 1.0 else 0.0) else if (c == BoxCol.SNOW_DAYS) (if (x > 0f) 1.0 else 0.0) else x.toDouble()
            if (top[m].isNaN() || (c == BoxCol.RECORD_HIGH && x > top[m]) || (c == BoxCol.RECORD_LOW && x < top[m])) top[m] = x
        }
        val record = c == BoxCol.RECORD_HIGH || c == BoxCol.RECORD_LOW
        val months = FloatArray(12) { m ->
            if (n[m] == 0 || n[m] < want[m] * 0.9) Float.NaN
            else if (record) top[m] else (sum[m] / n[m]).toFloat() * (if (c.total) MONTH_LENGTH[m] else 1f)
        }
        val year = when {
            months.any { it.isNaN() } -> Float.NaN
            c == BoxCol.RECORD_HIGH -> months.max()
            c == BoxCol.RECORD_LOW -> months.min()
            c.total -> months.sum()
            else -> { var s = 0f; for (m in 0 until 12) s += months[m] * MONTH_LENGTH[m]; s / MONTH_LENGTH.sum() }
        }
        BoxFigures(c, months, year)
    }.filter { f -> f.months.any { !it.isNaN() } }
}

/** The box as a table's columns and rows: twelve months, then the year (row 12, to be pinned). */
fun climateRows(box: List<BoxFigures>, units: Units, locale: Locale = Locale.getDefault()): Pair<List<TableCol>, List<List<TableCell>>> {
    val cols = listOf(TableCol("m", "Month", numeric = false)) + box.map { TableCol(it.col.id, it.col.title, if (it.col.kind == Kind.COUNT) "days" else units.unitOf(it.col.kind)) }
    fun cell(f: BoxFigures, v: Float) = TableCell(units.say(f.col.kind, v), if (v.isNaN()) Double.NaN else units.show(f.col.kind, v).toDouble())
    val rows = (0 until 12).map { m ->
        listOf(TableCell(Month.of(m + 1).getDisplayName(TextStyle.SHORT_STANDALONE, locale), m.toDouble())) + box.map { cell(it, it.months[m]) }
    } + listOf(listOf(TableCell("Year", 12.0)) + box.map { cell(it, it.year) })
    return cols to rows
}
