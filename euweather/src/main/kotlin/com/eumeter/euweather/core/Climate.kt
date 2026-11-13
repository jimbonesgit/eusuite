package com.eumeter.euweather.core

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import java.time.LocalDate
import java.util.Locale
import kotlin.math.max

/**
 * PAST YEARS — what is usual at a place, and how now compares. The past is
 * a reanalysis (a weather model run backwards over the observations, on a
 * grid), read from Open-Meteo's archive: one request for the last ten whole
 * years, kept for good — the past doesn't change.
 */
class DailySeries(val dates: List<LocalDate>, val max: FloatArray, val min: FloatArray, val rain: FloatArray) {
    val size: Int get() = dates.size
}

fun archiveUrl(place: Place, start: LocalDate, end: LocalDate): String = String.format(
    Locale.ROOT,
    "https://archive-api.open-meteo.com/v1/archive?latitude=%.2f&longitude=%.2f&start_date=%s&end_date=%s" +
        "&daily=temperature_2m_max,temperature_2m_min,precipitation_sum&timezone=auto",
    place.lat, place.lon, start, end,
)

fun parseDaily(json: String): DailySeries {
    val root = JSONObject(json)
    if (root.optBoolean("error")) throw IllegalStateException(root.optString("reason", "The archive refused the request"))
    val d = root.optJSONObject("daily") ?: return DailySeries(emptyList(), FloatArray(0), FloatArray(0), FloatArray(0))
    val t = d.getJSONArray("time")
    val n = t.length()
    fun floats(key: String): FloatArray {
        val a = d.optJSONArray(key)
        return FloatArray(n) { i -> if (a == null || i >= a.length() || a.isNull(i)) Float.NaN else a.getDouble(i).toFloat() }
    }
    return DailySeries(List(n) { LocalDate.parse(t.getString(it)) }, floats("temperature_2m_max"), floats("temperature_2m_min"), floats("precipitation_sum"))
}

/** A date's place in the year, 0..365, on a leap calendar — so 1 March is the same slot every year. */
fun slot(d: LocalDate): Int = LocalDate.of(2024, d.monthValue, d.dayOfMonth).dayOfYear - 1

const val SLOTS = 366

/** What is usual on each day of the year: the average over [firstYear]..[lastYear], smoothed. */
class Normals(val max: FloatArray, val min: FloatArray, val rain: FloatArray, val firstYear: Int, val lastYear: Int)

/**
 * The usual year from [s]. Each day's average over the years is then
 * smoothed across [window] days (wrapping the year's end): ten years of one
 * calendar day is ten samples — the neighbours make it a climate.
 */
fun normals(s: DailySeries, window: Int = 15): Normals? {
    if (s.size < 365) return null
    fun usual(a: FloatArray): FloatArray {
        val sum = DoubleArray(SLOTS); val count = IntArray(SLOTS)
        for (i in 0 until s.size) if (!a[i].isNaN()) { val k = slot(s.dates[i]); sum[k] += a[i]; count[k]++ }
        val mean = FloatArray(SLOTS) { if (count[it] == 0) Float.NaN else (sum[it] / count[it]).toFloat() }
        val half = window / 2
        return FloatArray(SLOTS) { k ->
            var t = 0f; var c = 0
            for (o in -half..half) { val v = mean[(k + o + SLOTS) % SLOTS]; if (!v.isNaN()) { t += v; c++ } }
            if (c == 0) Float.NaN else t / c
        }
    }
    return Normals(usual(s.max), usual(s.min), usual(s.rain), s.dates.first().year, s.dates.last().year)
}

/** [s] laid on the year's slots for [year]: (max, min), unknown where it has no day. */
fun yearOf(s: DailySeries, year: Int): Pair<FloatArray, FloatArray> {
    val mx = FloatArray(SLOTS) { Float.NaN }; val mn = FloatArray(SLOTS) { Float.NaN }
    for (i in 0 until s.size) if (s.dates[i].year == year) { val k = slot(s.dates[i]); mx[k] = s.max[i]; mn[k] = s.min[i] }
    return mx to mn
}

class YearStat(val year: Int, val meanTemp: Float, val rain: Float)

/** Each whole-enough year's mean temperature and total rain — the plainest trend there is. */
fun yearStats(s: DailySeries): List<YearStat> = s.dates.indices.groupBy { s.dates[it].year }.mapNotNull { (year, idx) ->
    val temps = idx.filter { !s.max[it].isNaN() && !s.min[it].isNaN() }.map { (s.max[it] + s.min[it]) / 2 }
    if (temps.size < 330) null else YearStat(year, temps.average().toFloat(), idx.sumOf { if (s.rain[it].isNaN()) 0.0 else s.rain[it].toDouble() }.toFloat())
}.sortedBy { it.year }

/**
 * How [s] (this year so far) stands against what is usual on the same days:
 * (degrees warmer, rain fallen, rain usual by now). Null when there is nothing to compare.
 */
fun soFar(s: DailySeries, n: Normals): Triple<Float, Float, Float>? {
    var diff = 0f; var days = 0; var fell = 0f; var usual = 0f
    for (i in 0 until s.size) {
        val k = slot(s.dates[i])
        if (!s.max[i].isNaN() && !s.min[i].isNaN() && !n.max[k].isNaN() && !n.min[k].isNaN()) { diff += (s.max[i] + s.min[i]) / 2 - (n.max[k] + n.min[k]) / 2; days++ }
        if (!s.rain[i].isNaN() && !n.rain[k].isNaN()) { fell += s.rain[i]; usual += n.rain[k] }
    }
    return if (days < 7) null else Triple(diff / days, fell, usual)
}

/** Monthly totals of a per-slot daily column (12 values). */
fun monthly(daily: FloatArray): FloatArray {
    val out = FloatArray(12); val any = BooleanArray(12)
    for (k in 0 until SLOTS) if (!daily[k].isNaN()) { val m = LocalDate.ofYearDay(2024, k + 1).monthValue - 1; out[m] += daily[k]; any[m] = true }
    return FloatArray(12) { if (any[it]) out[it] else Float.NaN }
}

/** A line across the year: one value per slot, unknown where there is none. */
class YearLine(val color: Color, val values: FloatArray, val dashed: Boolean = false, val width: Float = 1.5f)

/**
 * THE YEAR, January to December: the usual range as a band, and whatever
 * [lines] are laid over it (this year, the forecast, a past year). [today]
 * is a slot.
 */
@Composable
fun YearChart(n: Normals, lines: List<YearLine>, today: Int, units: Units, colors: GraphColors, monthLetter: (Int) -> String, modifier: Modifier = Modifier) {
    val tm = rememberTextMeasurer()
    val small = TextStyle(fontSize = 11.sp, color = colors.muted)
    Canvas(modifier) {
        val axis = 18.dp.toPx()
        val h = size.height - axis
        var lo = Float.MAX_VALUE; var hi = -Float.MAX_VALUE
        for (a in listOf(n.max, n.min) + lines.map { it.values }) for (v in a) if (!v.isNaN()) { lo = minOf(lo, v); hi = maxOf(hi, v) }
        if (lo > hi) return@Canvas
        if (hi - lo < 4f) { hi += 2f; lo -= 2f }
        fun x(k: Int) = (k + 0.5f) / SLOTS * size.width
        fun y(v: Float) = h - 6.dp.toPx() - (v - lo) / (hi - lo) * (h - 12.dp.toPx())
        fun path(a: FloatArray): Path {
            val p = Path(); var pen = false
            for (k in 0 until SLOTS) {
                if (a[k].isNaN()) { pen = false; continue }
                if (pen) p.lineTo(x(k), y(a[k])) else p.moveTo(x(k), y(a[k]))
                pen = true
            }
            return p
        }
        // Months.
        for (m in 1..12) {
            val k = LocalDate.of(2024, m, 1).dayOfYear - 1
            if (m > 1) drawLine(colors.grid, Offset(k.toFloat() / SLOTS * size.width, 0f), Offset(k.toFloat() / SLOTS * size.width, h), 1.dp.toPx())
            val l = tm.measure(monthLetter(m), small, maxLines = 1)
            drawText(l, topLeft = Offset((k + 15f) / SLOTS * size.width - l.size.width / 2f, h + 3.dp.toPx()))
        }
        // The usual range.
        val band = Path()
        var started = false
        for (k in 0 until SLOTS) if (!n.max[k].isNaN()) { if (started) band.lineTo(x(k), y(n.max[k])) else band.moveTo(x(k), y(n.max[k])); started = true }
        for (k in SLOTS - 1 downTo 0) if (!n.min[k].isNaN()) band.lineTo(x(k), y(n.min[k]))
        band.close()
        drawPath(band, colors.muted.copy(alpha = 0.22f))
        if (0f in lo..hi) drawLine(colors.grid, Offset(0f, y(0f)), Offset(size.width, y(0f)), 1.dp.toPx())

        for (line in lines) drawPath(
            path(line.values), line.color,
            style = Stroke(line.width.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = if (line.dashed) PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())) else null),
        )
        drawLine(colors.text.copy(alpha = 0.6f), Offset(x(today), 0f), Offset(x(today), h), 1.dp.toPx())
        drawLine(colors.grid, Offset(0f, h), Offset(size.width, h), 1.dp.toPx())
        drawText(tm.measure(units.temp(hi), small, maxLines = 1), topLeft = Offset(2.dp.toPx(), 0f))
        val bottom = tm.measure(units.temp(lo), small, maxLines = 1)
        drawText(bottom, topLeft = Offset(2.dp.toPx(), h - bottom.size.height - 2.dp.toPx()))
    }
}

/** Rain by month: what is usual (wide, faint) and what fell this year (narrow, in front). */
@Composable
fun MonthBars(usual: FloatArray, now: FloatArray, colors: GraphColors, monthLetter: (Int) -> String, modifier: Modifier = Modifier) {
    val tm = rememberTextMeasurer()
    val small = TextStyle(fontSize = 11.sp, color = colors.muted)
    Canvas(modifier) {
        val axis = 18.dp.toPx()
        val h = size.height - axis
        val top = max(1f, (usual.toList() + now.toList()).filter { !it.isNaN() }.maxOrNull() ?: 1f)
        val slotW = size.width / 12
        for (m in 0 until 12) {
            val x0 = m * slotW
            if (!usual[m].isNaN()) { val b = usual[m] / top * (h - 4.dp.toPx()); drawRect(colors.muted.copy(alpha = 0.3f), Offset(x0 + slotW * 0.12f, h - b), Size(slotW * 0.76f, b)) }
            if (!now[m].isNaN()) { val b = now[m] / top * (h - 4.dp.toPx()); drawRect(colors.rain.copy(alpha = 0.85f), Offset(x0 + slotW * 0.3f, h - b), Size(slotW * 0.4f, b)) }
            val l = tm.measure(monthLetter(m + 1), small, maxLines = 1)
            drawText(l, topLeft = Offset(x0 + slotW / 2 - l.size.width / 2f, h + 3.dp.toPx()))
        }
        drawLine(colors.grid, Offset(0f, h), Offset(size.width, h), 1.dp.toPx())
    }
}
