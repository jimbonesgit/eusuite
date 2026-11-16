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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDateTime
import kotlin.math.max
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
    SPREAD("spread", "How sure (the runs' spread)", false),
}

class GraphColors(
    val text: Color,
    val muted: Color,
    /** The brand gradient's two ends: the temperature line runs between them. */
    val warmA: Color,
    val warmB: Color,
    val rain: Color,
    val night: Color,
    val grid: Color,
    /** The hours one of your conditions holds. */
    val good: Color,
)

/** Another model's temperature, drawn thin over the forecast's own line. */
class ModelLine(val name: String, val color: Color, val temp: FloatArray)

private val MAIN_H = 200.dp
private val STRIP_H = 58.dp
private val AXIS_H = 20.dp
private val COND_H = 24.dp

/**
 * THE GRAPH — euweather's whole plain case: [count] hours from [start], the
 * temperature as one line, rain as bars rising from the floor, night as a
 * darker band. A touch anywhere puts the cursor on that hour ([onCursor]);
 * dragging sideways scrubs. It does not pan: the day rows choose the window,
 * so a sideways finger only ever means "what about then?".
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
) {
    val h = f.hourly
    if (count < 2 || start < 0 || start + count > h.size) return
    val strips = Line.entries.filter { it.strip && it in lines }
    val tm = rememberTextMeasurer()
    val small = TextStyle(fontSize = 11.sp, color = colors.muted)
    val value = TextStyle(fontSize = 12.sp, color = colors.text)
    val send by rememberUpdatedState(onCursor)

    Canvas(
        modifier.fillMaxWidth().height(MAIN_H + COND_H * conditions.size + STRIP_H * strips.size + AXIS_H)
            .pointerInput(start, count) {
                fun idx(x: Float) = start + (x / (size.width / count.toFloat()) - 0.5f).roundToInt().coerceIn(0, count - 1)
                detectTapGestures(onPress = { send(idx(it.x)) })
            }
            .pointerInput(start, count) {
                fun idx(x: Float) = start + (x / (size.width / count.toFloat()) - 0.5f).roundToInt().coerceIn(0, count - 1)
                detectHorizontalDragGestures { change, _ -> send(idx(change.position.x)) }
            },
    ) {
        val end = start + count - 1
        val step = size.width / count
        fun x(i: Float) = (i - start + 0.5f) * step
        val mainH = MAIN_H.toPx()
        val stripH = STRIP_H.toPx()
        val condH = COND_H.toPx()
        val stripsTop = mainH + condH * conditions.size
        val plotBottom = stripsTop + stripH * strips.size

        // Night, as a darker band behind everything.
        for (i in start..end) if (!h.isDay[i]) drawRect(colors.night, Offset(x(i.toFloat()) - step / 2, 0f), Size(step + 0.5f, plotBottom))

        // Midnights: a line through every strip, the weekday beside it.
        var firstMidnight = -1
        for (i in start..end) if (h.time[i].hour == 0 && i > start) {
            if (firstMidnight < 0) firstMidnight = i
            drawLine(colors.grid, Offset(x(i.toFloat()), 0f), Offset(x(i.toFloat()), plotBottom), 1.dp.toPx())
            label(tm, dayLabel(h.time[i]), x(i.toFloat()) + 4.dp.toPx(), 2.dp.toPx(), small)
        }
        // The day the window opens in gets its name too, when there is room.
        if (firstMidnight < 0 || firstMidnight - start >= 6) label(tm, dayLabel(h.time[start]), 4.dp.toPx(), 2.dp.toPx(), small)

        // ── Rain: bars for the hour ENDING at each point, from the floor. ──
        val rainTop = mainH * 0.58f
        val rainMax = max(4f, (start..end).maxOf { if (h.rain[it].isNaN()) 0f else h.rain[it] })
        clipRect(0f, 0f, size.width, mainH) {
            for (i in start..end) {
                val v = h.rain[i]
                if (v.isNaN() || v <= 0f) continue
                val bar = (v / rainMax) * (mainH - rainTop)
                drawRect(colors.rain.copy(alpha = 0.75f), Offset(x(i.toFloat()) - step + 1f, mainH - bar), Size(step - 2f, bar))
            }
            if (Line.CHANCE in lines) {
                val p = path(h.rainChance, start, end, ::x) { mainH - (it / 100f) * (mainH - rainTop) }
                drawPath(p, colors.rain.copy(alpha = 0.55f), style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx()))))
            }
        }
        drawLine(colors.grid, Offset(0f, mainH), Offset(size.width, mainH), 1.dp.toPx())

        // ── Temperature (and whatever shares its axis). ──
        val onAxis = buildList {
            add(h.temp)
            if (Line.FEELS in lines) add(h.feels)
            if (Line.DEW in lines) add(h.dew)
            for (m in models) add(m.temp)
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
            val top = 36.dp.toPx(); val bottom = mainH - 24.dp.toPx()
            fun y(v: Float) = bottom - (v - lo) / (hi - lo) * (bottom - top)
            for (u in usualDays) {
                val x0 = (x(u[0]) - step / 2).coerceAtLeast(0f); val x1 = (x(u[1]) + step / 2).coerceAtMost(size.width)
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
            val warm = Brush.horizontalGradient(listOf(colors.warmA, colors.warmB), 0f, size.width)

            // A faint warmth under the line, fading to nothing.
            val firstOk = (start..end).firstOrNull { !h.temp[it].isNaN() }
            val lastOk = (start..end).lastOrNull { !h.temp[it].isNaN() }
            if (firstOk != null && lastOk != null) {
                val fill = Path().apply { addPath(line); lineTo(x(lastOk.toFloat()), mainH); lineTo(x(firstOk.toFloat()), mainH); close() }
                drawPath(fill, Brush.verticalGradient(listOf(colors.warmB.copy(alpha = 0.16f), Color.Transparent), top, mainH))
            }
            if (Line.DEW in lines) drawPath(path(h.dew, start, end, ::x, ::y), colors.rain.copy(alpha = 0.7f), style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round))
            if (Line.FEELS in lines) drawPath(
                path(h.feels, start, end, ::x, ::y), colors.muted,
                style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))),
            )
            for (m in models) drawPath(path(m.temp, start, end, ::x, ::y), m.color, style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(line, warm, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))

            // The window's warmest and coldest hour, named on the line.
            if (firstOk != null) {
                val iMax = (start..end).filter { !h.temp[it].isNaN() }.maxBy { h.temp[it] }
                val iMin = (start..end).filter { !h.temp[it].isNaN() }.minBy { h.temp[it] }
                label(tm, units.temp(h.temp[iMax]), x(iMax.toFloat()), y(h.temp[iMax]) - 20.dp.toPx(), value, 0.5f)
                if (iMin != iMax) label(tm, units.temp(h.temp[iMin]), x(iMin.toFloat()), y(h.temp[iMin]) + 5.dp.toPx(), value, 0.5f)
            }
            if (cursor != null && cursor in start..end && !h.temp[cursor].isNaN()) {
                drawCircle(colors.text, 4.dp.toPx(), Offset(x(cursor.toFloat()), y(h.temp[cursor])))
            }
        }

        // ── Your conditions: a row each, a bar wherever it holds. ──
        conditions.forEachIndexed { n, c ->
            val top = mainH + condH * n
            label(tm, c.name, 4.dp.toPx(), top + 1.dp.toPx(), small)
            val yBar = top + condH - 4.dp.toPx()
            for (w in c.windows(h, start, end)) {
                val a = x(w.first.toFloat()) + 2.dp.toPx()
                val b = (x(w.last + 1f) - 2.dp.toPx()).coerceAtMost(size.width)
                if (b > a) drawLine(colors.good, Offset(a, yBar), Offset(b, yBar), 4.dp.toPx(), StrokeCap.Round)
            }
        }

        // ── The strips. ──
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
            var sLo = Float.MAX_VALUE; var sHi = -Float.MAX_VALUE
            for (arr in listOfNotNull(a, second)) for (i in start..end) if (!arr[i].isNaN()) { sLo = minOf(sLo, arr[i]); sHi = maxOf(sHi, arr[i]) }
            val known = sLo <= sHi
            // The scale: percentages are always 0–100; wind and UV stand on 0;
            // pressure floats, since only its movement means anything.
            val (aLo, aHi) = when (s) {
                Line.CLOUD, Line.HUMIDITY -> 0f to 100f
                Line.WIND -> 0f to max(20f, sHi)
                Line.UV -> 0f to max(8f, sHi)
                Line.AIR -> 0f to max(60f, sHi)
                else -> if (!known) 0f to 1f else if (sHi - sLo < 6f) ((sHi + sLo) / 2 - 3f) to ((sHi + sLo) / 2 + 3f) else sLo to sHi
            }
            val pTop = top + 20.dp.toPx(); val pBottom = top + stripH - 6.dp.toPx()
            fun y(v: Float) = pBottom - (v - aLo) / (aHi - aLo) * (pBottom - pTop)
            if (known) {
                val p = path(a, start, end, ::x, ::y)
                if (s == Line.CLOUD || s == Line.UV || s == Line.AIR) {
                    val fo = (start..end).first { !a[it].isNaN() }; val la = (start..end).last { !a[it].isNaN() }
                    val fill = Path().apply { addPath(p); lineTo(x(la.toFloat()), pBottom); lineTo(x(fo.toFloat()), pBottom); close() }
                    drawPath(fill, colors.muted.copy(alpha = 0.18f))
                }
                if (second != null) drawPath(path(second, start, end, ::x, ::y), colors.muted.copy(alpha = 0.55f), style = Stroke(1.dp.toPx()))
                drawPath(p, colors.text.copy(alpha = 0.85f), style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                if (cursor != null && cursor in start..end && !a[cursor].isNaN()) drawCircle(colors.text, 3.dp.toPx(), Offset(x(cursor.toFloat()), y(a[cursor])))
            }
            label(tm, s.title, 4.dp.toPx(), top + 3.dp.toPx(), small)
            val right = when {
                !known -> ""
                cursor != null && cursor in start..end ->
                    say(a[cursor]) + if (second != null && !second[cursor].isNaN()) ", gusts ${say(second[cursor])}" else ""
                s == Line.WIND && second != null -> "up to ${say(sHi)}"
                else -> "${say(sLo)} – ${say(sHi)}"
            }
            if (right.isNotEmpty()) label(tm, right, size.width - 4.dp.toPx(), top + 3.dp.toPx(), small.copy(color = colors.text), 1f)
            drawLine(colors.grid, Offset(0f, top + stripH), Offset(size.width, top + stripH), 1.dp.toPx())
        }

        // Now, and the cursor, through everything.
        if (!now.isNaN() && now >= start && now <= end) {
            drawLine(colors.warmA.copy(alpha = 0.7f), Offset(x(now), 18.dp.toPx()), Offset(x(now), plotBottom), 1.dp.toPx())
        }
        if (cursor != null && cursor in start..end) {
            drawLine(colors.text.copy(alpha = 0.6f), Offset(x(cursor.toFloat()), 18.dp.toPx()), Offset(x(cursor.toFloat()), plotBottom), 1.dp.toPx())
        }

        // Hours along the bottom, every six.
        for (i in start..end) if (h.time[i].hour % 6 == 0) label(tm, hourTick(h.time[i].hour), x(i.toFloat()), plotBottom + 3.dp.toPx(), small, 0.5f)
    }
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

/**
 * Text at ([x], [y]); [align] 0 = starts there, 0.5 = centred, 1 = ends
 * there. Always kept inside the canvas: measured first and drawn from the
 * layout — drawText's measuring overload throws when asked to place text
 * past the right edge.
 */
private fun DrawScope.label(tm: TextMeasurer, s: String, x: Float, y: Float, style: TextStyle, align: Float = 0f) {
    if (s.isEmpty()) return
    val l = tm.measure(s, style, maxLines = 1)
    val px = (x - l.size.width * align).coerceIn(0f, max(0f, size.width - l.size.width))
    drawText(l, topLeft = Offset(px, y))
}
