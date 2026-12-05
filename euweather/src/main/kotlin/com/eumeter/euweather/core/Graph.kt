package com.eumeter.euweather.core

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Duration
import java.time.LocalDateTime
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The extra lines a person can switch on behind "More". Those that share the
 * temperature's axis or the rain's join the main graph; the rest get a thin
 * strip of their own underneath, on the same hours and the same cursor.
 */
enum class Line(val key: String, val title: String, val strip: Boolean) {
    FEELS("feels", "Feels like", false),
    DEW("dew", "Dew point", false),
    CHANCE("chance", "Rain chance", false),
    WIND("wind", "Wind and gusts", true),
    CLOUD("cloud", "Cloud", true),
    PRESSURE("pressure", "Pressure", true),
    HUMIDITY("humidity", "Humidity", true),
    UV("uv", "UV", true),
    AIR("air", "Air quality", true),
    SPREAD("spread", "Likely range (51 runs)", false),
}

class GraphColors(
    val text: Color,
    val muted: Color,
    /** The two ends of the WARM data colour: the temperature line runs between them. Data, not the interactive accent. */
    val warmA: Color,
    val warmB: Color,
    val rain: Color,
    val night: Color,
    val grid: Color,
    /** The hours one of your conditions holds. */
    val good: Color,
    /** The family's interactive accent (amber): "now", the thing chosen. */
    val accent: Color = warmA,
)

/**
 * Another model's hours, drawn thin over the forecast's own: its temperature
 * as a line and, when [rain] is given, its rain as a stepped outline over
 * the rain bars (same scale). [strong] = the one being asked about; [dim] =
 * the others while one is.
 */
class ModelLine(val name: String, val color: Color, val temp: FloatArray, val rain: FloatArray? = null, val strong: Boolean = false, val dim: Boolean = false) {
    /** Is this line laid on a forecast of [hours] hours? */
    fun fits(hours: Int): Boolean = temp.size == hours && (rain == null || rain.size == hours)
}

internal val MAIN_H = 214.dp
private val STRIP_H = 58.dp
private val AXIS_H = 20.dp
private val COND_H = 24.dp
/** The row under the hours where sunrise and sunset are named (Jim, 2026-11-18: at the foot of the graph, not its head). */
private val SUN_H = 18.dp
/** Room at the right for the rain's scale. */
private val RAIN_GUTTER = 28.dp
private val TEMP_STEPS = doubleArrayOf(1.0, 2.0, 5.0)

/**
 * THE GRAPH — euweather's whole plain case: [count] hours from [start], the
 * temperature as one line, rain as bars rising from the floor, night as a
 * darker band, sunrise and sunset marked on the hours they fall in. A tap
 * anywhere puts the cursor on that hour ([onCursor]); dragging sideways
 * scrubs, by finger as by mouse — a plain drag, no hold first (for a day,
 * 2026-11-22, the phone asked for a hold so that a swipe over the graph
 * turned the page; Jim: "as before was fine"). So a sideways drag that
 * begins on the graph moves along it and does not turn the place's page;
 * the pages turn from anywhere else. A drag up or down is not the graph's:
 * the page scrolls. It does not pan.
 *
 * Both scales are explicit: temperature at the left (its unit above it),
 * rain at the right; every strip underneath carries its own two figures.
 *
 * [now] is the fractional hourly index of the present (NaN = not in view).
 */
@Composable
fun Meteogram(
    f: Forecast,
    start: Int,
    count: Int,
    now: Float,
    cursor: Int?,
    onCursor: (Int) -> Unit,
    lines: Set<Line>,
    units: Units,
    hourTick: (Int) -> String,
    dayLabel: (LocalDateTime) -> String,
    colors: GraphColors,
    modifier: Modifier = Modifier,
    conditions: List<Condition> = emptyList(),
    models: List<ModelLine> = emptyList(),
    /**
     * Climate, IN the weather: for a date, the usual low and high there (the
     * medians, from Climate) — drawn as a faint band behind each day, so a
     * forecast is seen against what the date normally brings. Null = not known.
     */
    usual: ((java.time.LocalDate) -> Pair<Float, Float>?)? = null,
    /** The ensemble's spread round the temperature (Line.SPREAD), when it has been fetched. */
    spread: Spread? = null,
    /** The air-quality index for the Line.AIR strip, on the forecast's hours. */
    air: FloatArray? = null,
    /** How a time of day is written, for the sunrise and sunset marks; null = marks without their times. */
    clock: ((LocalDateTime) -> String)? = null,
    /** The forecast's own line drawn faint: one of [models] is picked out, and it alone is to stand out. */
    mainDim: Boolean = false,
    /** The plot's height (the tile resized while arranging the page); the strips under it keep theirs. */
    mainHeight: androidx.compose.ui.unit.Dp = MAIN_H,
) {
    val h = f.hourly
    if (count < 2 || start < 0 || start + count > h.size) return
    // What is laid over the forecast was laid on SOME forecast's hours — and for the moment after a new
    // forecast arrives, still on the old one's. It is drawn only when it is as long as these hours, so
    // nothing here is ever read past its end (a crash in the middle of drawing).
    @Suppress("NAME_SHADOWING") val models = models.filter { it.fits(h.size) }
    @Suppress("NAME_SHADOWING") val spread = spread?.takeIf { it.fits(h.size) }
    @Suppress("NAME_SHADOWING") val air = air?.takeIf { it.size == h.size }
    val strips = Line.entries.filter { it.strip && it in lines }
    val tm = rememberTextMeasurer(cacheSize = 96)
    val small = TextStyle(fontSize = 11.sp, color = colors.muted)
    val value = TextStyle(fontSize = 12.sp, color = colors.text)
    val send by rememberUpdatedState(onCursor)
    // The sun's row under the hours: there when any rising or setting falls in view.
    val t0 = h.time[0]
    val sunInView = f.days.any { d ->
        listOf(d.sunrise, d.sunset).any { t -> t != null && (Duration.between(t0, t).toMinutes() / 60f).let { it >= start - 0.5f && it <= start + count - 0.5f } }
    }
    val sunH = if (sunInView) SUN_H else 0.dp

    // THE GRAPH IS DRAWN ONCE per forecast, window and choice, into a layer; a finger on it moves only the
    // cursor, drawn on its own small canvas above (2026-11-21: every scrub frame used to redraw the whole
    // graph — every path, every label, every strip). What the cursor needs of the layout is kept in [geo].
    val geo = remember { MeteoGeo() }
    val modelsKey = models.map { listOf(it.name, it.color, it.strong, it.dim, it.temp, it.rain) }
    val usualKey = usual?.let { u -> (start until start + count).map { h.time[it].toLocalDate() }.distinct().map { u(it) } }
    val words = listOf(hourTick(13), dayLabel(h.time[start]), clock?.invoke(h.time[start]))
    val build: androidx.compose.ui.draw.CacheDrawScope.() -> androidx.compose.ui.draw.DrawResult =
        remember(f, start, count, now, lines, units, colors, conditions, modelsKey, usualKey, spread, air, mainDim, sunH, words, mainHeight) { {
            val layer = obtainGraphicsLayer()
            layer.record {
                val end = start + count - 1
                val padL = AXIS_GUTTER.toPx()
                val plotR = size.width - RAIN_GUTTER.toPx()
                val step = (plotR - padL) / count
                geo.padL = padL; geo.step = step; geo.start = start; geo.end = end; geo.tempY = null; geo.strips.clear()
                fun x(i: Float) = padL + (i - start + 0.5f) * step
                val mainH = mainHeight.toPx()
                val stripH = STRIP_H.toPx()
                val condH = COND_H.toPx()
                val stripsTop = mainH + condH * conditions.size
                val plotBottom = stripsTop + stripH * strips.size
                geo.plotBottom = plotBottom

                // Night, as a darker band behind everything.
                for (i in start..end) if (!h.isDay[i]) drawRect(colors.night, Offset(x(i.toFloat()) - step / 2, 0f), Size(step + 0.5f, plotBottom))

                // Midnights: a line through every strip, the weekday beside it — a name only where the last one leaves room.
                var firstMidnight = -1
                var dayRight = -Float.MAX_VALUE
                val wide = count > 100
                for (i in start..end) if (h.time[i].hour == 0 && i > start) {
                    if (firstMidnight < 0) firstMidnight = i
                    drawLine(colors.grid, Offset(x(i.toFloat()), 0f), Offset(x(i.toFloat()), plotBottom), 1.dp.toPx())
                    val l = tm.measure(dayLabel(h.time[i]), small, maxLines = 1)
                    val lx = x(i.toFloat()) + 4.dp.toPx()
                    if (lx > dayRight && lx + l.size.width < plotR) { drawText(l, topLeft = Offset(lx, 2.dp.toPx())); dayRight = lx + l.size.width + 6.dp.toPx() }
                }
                // The day the window opens in gets its name too, when there is room.
                if (firstMidnight < 0 || firstMidnight - start >= (if (wide) 12 else 6)) label(tm, dayLabel(h.time[start]), padL + 4.dp.toPx(), 2.dp.toPx(), small)

                // ── Sunrise and sunset, where they fall on these hours: a dashed line up the graph, and at its FOOT
                // (under the hours) the mark and the time — the top is the day names' and the temperature's. ──
                var sunRight = padL
                val sunY = plotBottom + AXIS_H.toPx() + SUN_H.toPx() / 2f
                for (d in f.days) for ((t, up) in listOf(d.sunrise to true, d.sunset to false)) {
                    if (t == null) continue
                    val at = Duration.between(t0, t).toMinutes() / 60f
                    if (at < start - 0.5f || at > end + 0.5f) continue
                    val px = x(at)
                    drawLine(colors.warmB.copy(alpha = if (wide) 0.25f else 0.45f), Offset(px, 16.dp.toPx()), Offset(px, mainH), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 3.dp.toPx())))
                    val text = if (wide) "" else clock?.invoke(t).orEmpty()
                    val l = if (text.isEmpty()) null else tm.measure(text, small.copy(color = colors.warmB), maxLines = 1)
                    val w = 13.dp.toPx() + (l?.size?.width ?: 0)
                    val left = (px - w / 2).coerceIn(padL, max(padL, plotR - w))
                    if (left < sunRight) continue          // no room beside the last one: the line alone
                    sunRight = left + w + 4.dp.toPx()
                    sunMark(Offset(left + 5.dp.toPx(), sunY + 1.dp.toPx()), 5.dp.toPx(), up, colors.warmB)
                    if (l != null) drawText(l, topLeft = Offset(left + 13.dp.toPx(), sunY - l.size.height / 2f))
                }

                // ── Rain: bars for the hour ENDING at each point, from the floor; its scale at the right. ──
                val rainTop = mainH * 0.6f
                var rainMax = 4f
                for (i in start..end) { if (!h.rain[i].isNaN()) rainMax = max(rainMax, h.rain[i]); for (m in models) if (!m.dim) m.rain?.get(i)?.takeIf { !it.isNaN() }?.let { rainMax = max(rainMax, it) } }
                fun yRain(mm: Float) = mainH - (mm / rainMax) * (mainH - rainTop)
                clipRect(padL, 0f, plotR, mainH) {
                    for (i in start..end) {
                        val v = h.rain[i]
                        if (v.isNaN() || v <= 0f) continue
                        val gap = if (step > 4f) 1f else 0f
                        drawRect(colors.rain.copy(alpha = 0.7f), Offset(x(i.toFloat()) - step + gap, yRain(v)), Size(step - 2 * gap, mainH - yRain(v)))
                        // What of it fell as SNOW (its water, on the same mm scale): the bar's top part, pale — the bar's
                        // height is still all that fell, so rain and snow add up to it (core/Words.kt snowWater).
                        val sw = min(v, snowWater(h.snow.getOrElse(i) { Float.NaN }))
                        if (sw >= 0.05f) drawRect(snowTint(colors.rain), Offset(x(i.toFloat()) - step + gap, yRain(v)), Size(step - 2 * gap, yRain(v - sw) - yRain(v)))
                    }
                    // Each model's rain: the outline its own bars would have.
                    for (m in models) {
                        val r = m.rain ?: continue
                        val p = Path(); var pen = false
                        for (i in start..end) {
                            val v = r[i]
                            if (v.isNaN()) { pen = false; continue }
                            val xa = x(i.toFloat()) - step; val xb = x(i.toFloat()); val py = yRain(v) - 0.5f
                            if (pen) p.lineTo(xa, py) else p.moveTo(xa, py)
                            p.lineTo(xb, py); pen = true
                        }
                        drawPath(p, m.color.copy(alpha = if (m.dim) 0.22f else if (m.strong) 1f else 0.75f), style = Stroke((if (m.strong) 2.2f else 1.2f).dp.toPx(), join = StrokeJoin.Round))
                    }
                    if (Line.CHANCE in lines) {
                        val p = path(h.rainChance, start, end, ::x) { mainH - (it / 100f) * (mainH - rainTop) }
                        drawPath(p, colors.rain.copy(alpha = 0.55f), style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx()))))
                    }
                }
                drawLine(colors.grid, Offset(padL, mainH), Offset(plotR, mainH), 1.dp.toPx())
                yAxis(
                    tm, niceTicks(0f, units.rainValue(rainMax), 3), { yRain(units.rainFromShown(it)) }, small.copy(color = colors.rain),
                    padL, plotR, grid = null, unit = units.rain.label, right = true,
                )

                // ── Temperature (and whatever shares its axis); its scale at the left. ──
                val onAxis = buildList {
                    add(h.temp)
                    if (Line.FEELS in lines) add(h.feels)
                    if (Line.DEW in lines) add(h.dew)
                    for (m in models) if (!m.dim) add(m.temp)
                }
                var lo = Float.MAX_VALUE; var hi = -Float.MAX_VALUE
                for (a in onAxis) for (i in start..end) if (!a[i].isNaN()) { lo = minOf(lo, a[i]); hi = maxOf(hi, a[i]) }
                if (spread != null && Line.SPREAD in lines) for (i in start..end) if (spread.known[i]) { lo = minOf(lo, spread.t10[i]); hi = maxOf(hi, spread.t90[i]) }
                // Each day in view with its usual range, as (first hour, last hour, low, high).
                val usualDays = ArrayList<FloatArray>()
                if (usual != null) {
                    var i = start
                    while (i <= end) {
                        var j = i
                        while (j + 1 <= end && h.time[j + 1].toLocalDate() == h.time[i].toLocalDate()) j++
                        usual(h.time[i].toLocalDate())?.let { (l, u) -> if (!l.isNaN() && !u.isNaN()) { usualDays += floatArrayOf(i.toFloat(), j.toFloat(), l, u); lo = minOf(lo, l); hi = maxOf(hi, u) } }
                        i = j + 1
                    }
                }
                if (lo <= hi) {
                    if (hi - lo < 4f) { val mid = (hi + lo) / 2; lo = mid - 2f; hi = mid + 2f }
                    val top = 40.dp.toPx(); val bottom = mainH - 24.dp.toPx()
                    fun y(v: Float) = bottom - (v - lo) / (hi - lo) * (bottom - top)
                    yAxis(
                        tm, niceTicks(units.tempValue(lo), units.tempValue(hi), 5, TEMP_STEPS), { y(units.tempFromShown(it)) }, small,
                        padL, plotR, grid = colors.grid, unit = units.temp.label,
                    )
                    clipRect(padL, 0f, plotR, mainH) {
                        for (u in usualDays) {
                            val x0 = (x(u[0]) - step / 2).coerceAtLeast(padL); val x1 = (x(u[1]) + step / 2).coerceAtMost(plotR)
                            drawRect(colors.muted.copy(alpha = 0.13f), Offset(x0, y(u[3])), Size(x1 - x0, y(u[2]) - y(u[3])))
                        }
                        // Where the runs lie: nine in ten of them (pale), the middle half (darker).
                        if (spread != null && Line.SPREAD in lines) {
                            fun band(top: FloatArray, bottom: FloatArray, alpha: Float) {
                                var i = start
                                while (i <= end) {
                                    if (!spread.known[i]) { i++; continue }
                                    var j = i
                                    while (j + 1 <= end && spread.known[j + 1]) j++
                                    val p = Path()
                                    for (k in i..j) if (k == i) p.moveTo(x(k.toFloat()), y(top[k])) else p.lineTo(x(k.toFloat()), y(top[k]))
                                    for (k in j downTo i) p.lineTo(x(k.toFloat()), y(bottom[k]))
                                    p.close()
                                    drawPath(p, colors.warmB.copy(alpha = alpha))
                                    i = j + 1
                                }
                            }
                            band(spread.t90, spread.t10, 0.13f)
                            band(spread.t75, spread.t25, 0.2f)
                        }
                        val line = path(h.temp, start, end, ::x, ::y)
                        val warm = Brush.horizontalGradient(listOf(colors.warmA, colors.warmB), padL, plotR)

                        // A faint warmth under the line, fading to nothing.
                        val firstOk = (start..end).firstOrNull { !h.temp[it].isNaN() }
                        val lastOk = (start..end).lastOrNull { !h.temp[it].isNaN() }
                        if (firstOk != null && lastOk != null) {
                            val fill = Path().apply { addPath(line); lineTo(x(lastOk.toFloat()), mainH); lineTo(x(firstOk.toFloat()), mainH); close() }
                            drawPath(fill, Brush.verticalGradient(listOf(colors.warmB.copy(alpha = 0.14f), Color.Transparent), top, mainH))
                        }
                        if (Line.DEW in lines) drawPath(path(h.dew, start, end, ::x, ::y), colors.rain.copy(alpha = 0.7f), style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round))
                        if (Line.FEELS in lines) drawPath(
                            path(h.feels, start, end, ::x, ::y), colors.muted,
                            style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))),
                        )
                        // The asked-about model last among the models, so it lies over the others.
                        for (m in models.sortedBy { it.strong }) drawPath(
                            path(m.temp, start, end, ::x, ::y), m.color.copy(alpha = if (m.dim) 0.22f else 1f),
                            style = Stroke((if (m.strong) 2.6f else 1.4f).dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                        )
                        // The forecast's own line — faint while one model is picked out, so that one alone stands out.
                        drawPath(line, warm, alpha = if (mainDim) 0.3f else 1f, style = Stroke((if (mainDim) 1.5f else 2.5f).dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))

                        // The window's warmest and coldest hour, named on the line.
                        if (firstOk != null) {
                            val iMax = (start..end).filter { !h.temp[it].isNaN() }.maxBy { h.temp[it] }
                            val iMin = (start..end).filter { !h.temp[it].isNaN() }.minBy { h.temp[it] }
                            label(tm, units.temp(h.temp[iMax]), x(iMax.toFloat()).coerceAtMost(plotR - 12.dp.toPx()), y(h.temp[iMax]) - 20.dp.toPx(), value, 0.5f)
                            if (iMin != iMax) label(tm, units.temp(h.temp[iMin]), x(iMin.toFloat()).coerceAtMost(plotR - 12.dp.toPx()), y(h.temp[iMin]) + 5.dp.toPx(), value, 0.5f)
                        }
                        geo.tempY = ::y
                    }
                }

                // ── Your conditions: a row each, a bar wherever it holds. ──
                conditions.forEachIndexed { n, c ->
                    val top = mainH + condH * n
                    label(tm, c.name, padL + 4.dp.toPx(), top + 1.dp.toPx(), small)
                    val yBar = top + condH - 4.dp.toPx()
                    for (w in c.windows(h, start, end)) {
                        val a = x(w.first.toFloat()) + 2.dp.toPx()
                        val b = (x(w.last + 1f) - 2.dp.toPx()).coerceAtMost(plotR)
                        if (b > a) drawLine(colors.good, Offset(a, yBar), Offset(b, yBar), 4.dp.toPx(), StrokeCap.Round)
                    }
                }

                // ── The strips: each on its own scale, its lowest and highest figure at the left, its unit in its name. ──
                strips.forEachIndexed { n, s ->
                    val top = stripsTop + stripH * n
                    val a = when (s) {
                        Line.WIND -> h.wind; Line.CLOUD -> h.cloud; Line.PRESSURE -> h.pressure
                        Line.HUMIDITY -> h.humidity; Line.AIR -> air ?: FloatArray(h.size) { Float.NaN }; else -> h.uv
                    }
                    val second = if (s == Line.WIND) h.gusts else null
                    fun say(v: Float): String = when (s) {
                        Line.WIND -> units.wind(v); Line.PRESSURE -> pressure(v); Line.UV -> uv(v)
                        Line.AIR -> if (v.isNaN()) "–" else "${v.roundToInt()} · ${aqiWord(v)}"
                        else -> percent(v)
                    }
                    val unit = when (s) { Line.WIND -> units.wind.label; Line.PRESSURE -> "hPa"; Line.UV -> "index"; Line.AIR -> "EU index"; else -> "%" }
                    var sLo = Float.MAX_VALUE; var sHi = -Float.MAX_VALUE
                    for (arr in listOfNotNull(a, second)) for (i in start..end) if (!arr[i].isNaN()) { sLo = minOf(sLo, arr[i]); sHi = maxOf(sHi, arr[i]) }
                    val known = sLo <= sHi
                    // The scale: percentages are always 0–100; wind and UV stand on 0;
                    // pressure floats, since only its movement means anything.
                    val (aLo, aHi) = when (s) {
                        Line.CLOUD, Line.HUMIDITY -> 0f to 100f
                        // The scale's two ends are whole figures in the unit shown, so its labels are.
                        Line.WIND -> 0f to units.windFromShown(ceil(units.windValue(max(20f, sHi))))
                        Line.UV -> 0f to ceil(max(8f, sHi))
                        Line.AIR -> 0f to ceil(max(60f, sHi))
                        else -> if (!known) 0f to 1f else if (sHi - sLo < 6f) (((sHi + sLo) / 2).roundToInt() - 3f) to (((sHi + sLo) / 2).roundToInt() + 3f) else floor(sLo) to ceil(sHi)
                    }
                    val pTop = top + 22.dp.toPx(); val pBottom = top + stripH - 7.dp.toPx()
                    fun y(v: Float) = pBottom - (v - aLo) / (aHi - aLo) * (pBottom - pTop)
                    if (known) {
                        yAxis(tm, listOf(aLo, aHi), ::y, small, padL, plotR, grid = colors.grid.copy(alpha = 0.12f)) { axisNumber(if (s == Line.WIND) units.windValue(it) else it) }
                        clipRect(padL, top, plotR, top + stripH) {
                            val p = path(a, start, end, ::x, ::y)
                            if (s == Line.CLOUD || s == Line.UV || s == Line.AIR) {
                                val fo = (start..end).first { !a[it].isNaN() }; val la = (start..end).last { !a[it].isNaN() }
                                val fill = Path().apply { addPath(p); lineTo(x(la.toFloat()), pBottom); lineTo(x(fo.toFloat()), pBottom); close() }
                                drawPath(fill, colors.muted.copy(alpha = 0.18f))
                            }
                            if (second != null) drawPath(path(second, start, end, ::x, ::y), colors.muted.copy(alpha = 0.55f), style = Stroke(1.dp.toPx()))
                            drawPath(p, colors.text.copy(alpha = 0.85f), style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                        }
                    }
                    label(tm, "${s.title} · $unit", padL + 4.dp.toPx(), top + 3.dp.toPx(), small)
                    // Its figures at the right: drawn by the cursor's canvas (they follow the finger).
                    geo.strips += StripGeo(
                        top, if (known) ::y else null, a,
                        // (The air's range is its two figures alone: with each one's word the line ran into the strip's name on a narrow phone.)
                        rest = when { !known -> ""; s == Line.WIND && second != null -> "up to ${say(sHi)}"; s == Line.AIR -> "${sLo.roundToInt()} – ${sHi.roundToInt()}"; else -> "${say(sLo)} – ${say(sHi)}" },
                        // (Wind with its gusts gives the two figures bare — the unit is in the strip's name — or the line ran into that name on a narrow phone.)
                        at = { i -> if (!known) "" else if (second != null && !second[i].isNaN() && !a[i].isNaN()) "${units.windValue(a[i]).roundToInt()}, gusts ${units.windValue(second[i]).roundToInt()}" else say(a[i]) },
                    )
                    drawLine(colors.grid, Offset(padL, top + stripH), Offset(plotR, top + stripH), 1.dp.toPx())
                }

                // Now (the accent), and the cursor, through everything.
                if (!now.isNaN() && now >= start && now <= end) {
                    drawLine(colors.accent.copy(alpha = 0.85f), Offset(x(now), 16.dp.toPx()), Offset(x(now), plotBottom), 1.5.dp.toPx())
                }

                // Hours along the bottom: every three for a day or less, then six, twelve; for a week or more the day names are enough.
                val every = hourTickEvery(count)
                if (every > 0) for (i in start..end) if (h.time[i].hour % every == 0) label(tm, hourTick(h.time[i].hour), x(i.toFloat()), plotBottom + 3.dp.toPx(), small, 0.5f)
            }
            onDrawBehind { drawLayer(layer) }
        } }
    androidx.compose.foundation.layout.Box(
        modifier.fillMaxWidth().height(mainHeight + COND_H * conditions.size + STRIP_H * strips.size + AXIS_H + sunH)
            .pointerInput(start, count) {
                fun idx(x: Float) = start + ((x - AXIS_GUTTER.toPx()) / ((size.width - AXIS_GUTTER.toPx() - RAIN_GUTTER.toPx()) / count.toFloat()) - 0.5f).roundToInt().coerceIn(0, count - 1)
                // A TAP picks an hour — not a press: a press is also the start of every scroll and every
                // pull-to-update that begins on the graph, and moved the hour under a finger that was only scrolling.
                detectTapGestures(onTap = { send(idx(it.x)) })
            }
            .pointerInput(start, count) {
                fun idx(x: Float) = start + ((x - AXIS_GUTTER.toPx()) / ((size.width - AXIS_GUTTER.toPx() - RAIN_GUTTER.toPx()) / count.toFloat()) - 0.5f).roundToInt().coerceIn(0, count - 1)
                // Only a SIDEWAYS drag is taken (past the touch slop): one that goes up or down stays the page's scroll and pull.
                detectHorizontalDragGestures { change, _ -> send(idx(change.position.x)) }
            },
    ) {
        androidx.compose.foundation.layout.Spacer(Modifier.matchParentSize().drawWithCache(build))
        // The cursor, its dots and the strips' figures at the right — the only things redrawn as a finger moves.
        Canvas(Modifier.matchParentSize()) {
            val c = cursor?.takeIf { it in geo.start..geo.end }
            fun x(i: Int) = geo.padL + (i - geo.start + 0.5f) * geo.step
            if (c != null) {
                drawLine(colors.text.copy(alpha = 0.6f), Offset(x(c), 16.dp.toPx()), Offset(x(c), geo.plotBottom), 1.dp.toPx())
                geo.tempY?.let { y -> if (!h.temp[c].isNaN()) drawCircle(colors.text, 4.dp.toPx(), Offset(x(c), y(h.temp[c]))) }
            }
            for (st in geo.strips) {
                if (c != null) st.y?.let { y -> if (!st.a[c].isNaN()) drawCircle(colors.text, 3.dp.toPx(), Offset(x(c), y(st.a[c]))) }
                val right = if (c != null) st.at(c) else st.rest
                if (right.isNotEmpty()) label(tm, right, size.width - 4.dp.toPx(), st.top + 3.dp.toPx(), small.copy(color = colors.text), 1f)
            }
        }
    }
}

/** What the forecast graph's cursor needs of the layout the layer was drawn with. */
private class MeteoGeo {
    var padL = 0f; var step = 1f; var start = 0; var end = -1; var plotBottom = 0f
    var tempY: ((Float) -> Float)? = null
    val strips = ArrayList<StripGeo>()
}

/** A strip as the cursor reads it: where it is, its scale, its values, its figures without and with a cursor. */
private class StripGeo(val top: Float, val y: ((Float) -> Float)?, val a: FloatArray, val rest: String, val at: (Int) -> String)

/** A small sun on its horizon with a tick above it (rising) or below the disc's top (setting) — the mark for sunrise and sunset. */
/** Snow on the rain bars: the rain's own blue taken most of the way to white, so it reads as the same bar's other kind. */
fun snowTint(rain: Color): Color = androidx.compose.ui.graphics.lerp(rain, Color.White, 0.6f).copy(alpha = 0.9f)

internal fun androidx.compose.ui.graphics.drawscope.DrawScope.sunMark(c: Offset, r: Float, up: Boolean, color: Color) {
    val w = r * 0.28f
    drawArc(color, 180f, 180f, false, Offset(c.x - r * 0.62f, c.y - r * 0.62f + r * 0.5f), Size(r * 1.24f, r * 1.24f), style = Stroke(w))
    drawLine(color, Offset(c.x - r, c.y + r * 0.5f), Offset(c.x + r, c.y + r * 0.5f), w, StrokeCap.Round)
    // The arrow: up for rising, down for setting.
    val tip = if (up) c.y - r * 1.25f else c.y - r * 0.45f
    val tail = if (up) c.y - r * 0.45f else c.y - r * 1.25f
    val barb = if (up) r * 0.38f else -r * 0.38f
    drawLine(color, Offset(c.x, tail), Offset(c.x, tip), w, StrokeCap.Round)
    drawLine(color, Offset(c.x - r * 0.38f, tip + barb), Offset(c.x, tip), w, StrokeCap.Round)
    drawLine(color, Offset(c.x + r * 0.38f, tip + barb), Offset(c.x, tip), w, StrokeCap.Round)
}

/** A polyline through the known values of [a]; unknown hours break it. */
private fun path(a: FloatArray, start: Int, end: Int, x: (Float) -> Float, y: (Float) -> Float): Path {
    val p = Path()
    var pen = false
    for (i in start..end) {
        val v = a[i]
        if (v.isNaN()) { pen = false; continue }
        if (pen) p.lineTo(x(i.toFloat()), y(v)) else p.moveTo(x(i.toFloat()), y(v))
        pen = true
    }
    return p
}
