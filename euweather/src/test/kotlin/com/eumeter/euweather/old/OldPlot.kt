package com.eumeter.euweather.old

// FROZEN COPY of core/Plot.kt at 3719d30 (see OldExplore.kt). Not used by the app.

import com.eumeter.euweather.core.*
import com.eumeter.euweather.core.GraphColors
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * THE EXPLORER'S PLOT: one [PlotPanel] drawn — lines along dates, spreads
 * through the year (five-quantile bands), boxes, a scatter with its fitted
 * line, or bars. The same scale rules as every graph in the app ([yAxis],
 * [niceTicks]); the colours come from the caller, one per series.
 *
 * A tap or a sideways drag puts the cursor on an x ([onCursor] gets it in
 * the panel's own x numbers; for boxes, the group's index) — whoever draws
 * the figures under the plot reads them there ([readAt]).
 */

/** The x range of a panel: (lowest, highest), from what is drawn. */
fun xRange(p: PlotPanel): Pair<Float, Float>? = when (p.xKind) {
    XKind.SLOT -> 0f to (SLOTS - 1).toFloat()
    XKind.MONTH -> 1f to 12f
    XKind.GROUP -> if (p.groups.isEmpty()) null else 0f to (p.groups.size - 1).toFloat()
    else -> {
        var lo = Float.MAX_VALUE; var hi = -Float.MAX_VALUE
        for (s in p.series) for (i in s.xs.indices) if (!s.xs[i].isNaN() && (p.xKind != XKind.DATE || !s.ys[i].isNaN())) { lo = min(lo, s.xs[i]); hi = max(hi, s.xs[i]) }
        if (lo > hi) null else lo to hi
    }
}

/** The y range of a panel in kept units (degrees C, mm …), bands and boxes included. Totals and hours start at zero. */
fun yRange(p: PlotPanel): Pair<Float, Float>? {
    var lo = Float.MAX_VALUE; var hi = -Float.MAX_VALUE
    fun take(v: Float) { if (!v.isNaN()) { lo = min(lo, v); hi = max(hi, v) } }
    for (s in p.series) {
        if (p.xKind == XKind.VALUE) for (v in s.ys) take(v)
        else { for (v in s.ys) take(v); s.band?.let { b -> for (v in b[0]) take(v); for (v in b[4]) take(v) } }
    }
    for (b in p.boxes) { take(b.dist.min); take(b.dist.max) }
    if (lo > hi) return null
    if (p.kind in setOf(Kind.RAIN, Kind.SNOW, Kind.HOURS, Kind.WIND)) lo = min(0f, lo)
    if (hi - lo < 1e-3f) { hi += 1f; lo -= if (p.kind == Kind.TEMP) 1f else 0f }
    return lo to hi
}

/** The index in [s] of the x nearest [x] that has a value; -1 when none. */
fun nearestIndex(s: PlotSeries, x: Float): Int {
    var best = -1; var d = Float.MAX_VALUE
    for (i in s.xs.indices) if (!s.ys[i].isNaN()) { val e = abs(s.xs[i] - x); if (e < d) { d = e; best = i } }
    return best
}

/** The scatter point nearest ([x], [y]) in data units, scaled by the ranges so neither axis dominates: (series, index), or null. */
fun nearestPoint(p: PlotPanel, x: Float, y: Float): Pair<Int, Int>? {
    val xr = xRange(p) ?: return null; val yr = yRange(p) ?: return null
    val sx = (xr.second - xr.first).takeIf { it > 0f } ?: 1f; val sy = (yr.second - yr.first).takeIf { it > 0f } ?: 1f
    var best: Pair<Int, Int>? = null; var d = Float.MAX_VALUE
    for ((si, s) in p.series.withIndex()) for (i in s.xs.indices) {
        if (s.xs[i].isNaN() || s.ys[i].isNaN()) continue
        val dx = (s.xs[i] - x) / sx; val dy = (s.ys[i] - y) / sy
        val e = dx * dx + dy * dy
        if (e < d) { d = e; best = si to i }
    }
    return best
}

private val SCATTER_TICKS = doubleArrayOf(1.0, 2.0, 5.0)

@Composable
fun PlotCanvas(
    panel: PlotPanel,
    colorOf: (PlotSeries) -> Color,
    boxColor: (PlotBox) -> Color,
    units: Units,
    colors: GraphColors,
    monthLetter: (Int) -> String,
    modifier: Modifier = Modifier,
    bars: Boolean = false,
    cursor: Float? = null,
    /** A scatter's cursor is a point: its y, with [cursor] as x. */
    cursorY: Float? = null,
    onCursor: ((Float, Float) -> Unit)? = null,
) {
    val tm = rememberTextMeasurer()
    val small = TextStyle(fontSize = 11.sp, color = colors.muted)
    val send by rememberUpdatedState(onCursor)
    val xr = xRange(panel); val yr = yRange(panel)
    val unit = units.unitOf(panel.kind)
    val xUnit = panel.xMeasure?.let { units.unitOf(it.kind) }.orEmpty()

    Canvas(
        modifier
            // A TAP or a sideways drag reads the plot — never a press (a press also starts every scroll of the page).
            .pointerInput(panel) {
                detectTapGestures(onTap = { o -> if (xr != null && yr != null) send?.let { s -> toData(o, Size(size.width.toFloat(), size.height.toFloat()), panel, xr, yr, this)?.let { (a, b) -> s(a, b) } } })
            }
            .pointerInput(panel) {
                detectHorizontalDragGestures { change, _ -> if (xr != null && yr != null) send?.let { s -> toData(change.position, Size(size.width.toFloat(), size.height.toFloat()), panel, xr, yr, this)?.let { (a, b) -> s(a, b) } } }
            },
    ) {
        if (xr == null || yr == null) return@Canvas
        val axisH = 20.dp.toPx()
        val padL = AXIS_GUTTER.toPx()
        val padR = 6.dp.toPx()
        val h = size.height - axisH
        val top = 14.dp.toPx()
        val (lo, hi) = yr
        // The scale is ruled in the units SHOWN, and placed back on the kept ones.
        val sLo = units.show(panel.kind, lo); val sHi = units.show(panel.kind, hi)
        val ticks = niceTicks(min(sLo, sHi), max(sLo, sHi), 5, if (panel.kind == Kind.TEMP) SCATTER_TICKS else doubleArrayOf(1.0, 2.0, 2.5, 5.0))
        fun y(v: Float) = h - 4.dp.toPx() - (v - lo) / (hi - lo) * (h - top - 4.dp.toPx())
        fun yShown(s: Float) = y(lo + (s - sLo) / (sHi - sLo).let { if (it == 0f) 1f else it } * (hi - lo))
        val groups = panel.xKind == XKind.GROUP
        val span = (xr.second - xr.first).let { if (it <= 0f) 1f else it }
        val w = size.width - padL - padR
        // Boxes, bars and months sit in slots; dates, days of the year and values run edge to edge.
        val slotted = groups || panel.xKind == XKind.MONTH || bars
        val slots = if (groups) panel.groups.size.toFloat() else if (panel.xKind == XKind.MONTH) 12f else span
        fun x(v: Float) = if (groups) padL + (v + 0.5f) / slots * w
            else if (panel.xKind == XKind.MONTH) padL + (v - 0.5f) / 12f * w
            else if (bars) padL + ((v - xr.first) / span * (w - 12.dp.toPx())) + 6.dp.toPx()
            else padL + (v - xr.first) / span * w
        yAxis(tm, ticks, ::yShown, small, padL, size.width - padR, colors.grid, unit)

        // ── The x axis's labels ──
        when (panel.xKind) {
            XKind.SLOT -> for (m in 1..12) {
                val k = LocalDate.of(2024, m, 1).dayOfYear - 1
                if (m > 1) drawLine(colors.grid, Offset(x(k.toFloat()), top), Offset(x(k.toFloat()), h), 1.dp.toPx())
                label(tm, monthLetter(m), x(k + 15f), h + 3.dp.toPx(), small, 0.5f)
            }
            XKind.MONTH -> for (m in 1..12) label(tm, monthLetter(m), x(m.toFloat()), h + 3.dp.toPx(), small, 0.5f)
            XKind.GROUP -> {
                val every = max(1, (panel.groups.size + 7) / 8)
                for ((i, g) in panel.groups.withIndex()) if (i % every == 0) label(tm, g, x(i.toFloat()), h + 3.dp.toPx(), small, 0.5f)
            }
            XKind.DATE -> {
                val d0 = LocalDate.ofEpochDay(xr.first.toLong()); val d1 = LocalDate.ofEpochDay(xr.second.toLong())
                val years = d1.year - d0.year
                if (years >= 2) {
                    val yt = niceTicks(d0.year.toFloat(), d1.year.toFloat(), 6, SCATTER_TICKS)
                    for (yv in yt) { val px = x(LocalDate.of(yv.toInt(), 1, 1).toEpochDay().toFloat()); if (px >= padL) { drawLine(colors.grid, Offset(px, top), Offset(px, h), 1.dp.toPx()); label(tm, "${yv.toInt()}", px, h + 3.dp.toPx(), small, 0.5f) } }
                } else {
                    var d = d0.withDayOfMonth(1)
                    val months = (d1.year * 12 + d1.monthValue) - (d0.year * 12 + d0.monthValue) + 1
                    val every = max(1, months / 6)
                    var i = 0
                    while (d <= d1) {
                        val px = x(d.toEpochDay().toFloat())
                        if (px >= padL && i % every == 0) { drawLine(colors.grid, Offset(px, top), Offset(px, h), 1.dp.toPx()); label(tm, if (d.monthValue == 1 || i == 0) "${monthLetter(d.monthValue)} ${d.year % 100}" else monthLetter(d.monthValue), px, h + 3.dp.toPx(), small, 0.5f) }
                        d = d.plusMonths(1); i++
                    }
                }
            }
            XKind.VALUE -> {
                val k = panel.xMeasure!!.kind
                val a = units.show(k, xr.first); val b = units.show(k, xr.second)
                for (t in niceTicks(min(a, b), max(a, b), 5, SCATTER_TICKS)) {
                    val px = x(xr.first + (t - a) / (b - a).let { if (it == 0f) 1f else it } * span)
                    drawLine(colors.grid, Offset(px, top), Offset(px, h), 1.dp.toPx())
                    label(tm, axisNumber(t), px, h + 3.dp.toPx(), small, 0.5f)
                }
                label(tm, "${panel.xMeasure.short} ($xUnit)", size.width - padR, h + 3.dp.toPx() - 14.dp.toPx(), small, 1f)
            }
        }
        drawLine(colors.grid, Offset(padL, h), Offset(size.width - padR, h), 1.dp.toPx())

        // ── The data ──
        fun path(xs: FloatArray, ys: FloatArray): Path {
            val p = Path(); var pen = false
            for (i in xs.indices) {
                if (ys[i].isNaN() || xs[i].isNaN()) { pen = false; continue }
                if (pen) p.lineTo(x(xs[i]), y(ys[i])) else p.moveTo(x(xs[i]), y(ys[i]))
                pen = true
            }
            return p
        }
        fun band(xs: FloatArray, topQ: FloatArray, bottom: FloatArray): Path {
            val p = Path(); var started = false
            for (i in xs.indices) if (!topQ[i].isNaN()) { if (started) p.lineTo(x(xs[i]), y(topQ[i])) else p.moveTo(x(xs[i]), y(topQ[i])); started = true }
            for (i in xs.indices.reversed()) if (!bottom[i].isNaN()) p.lineTo(x(xs[i]), y(bottom[i]))
            p.close()
            return p
        }
        val stroke = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        when {
            groups -> {
                // Boxes: per group, one box per place × quantity side by side.
                val perGroup = panel.boxes.groupBy { it.groupIndex }
                val lanes = perGroup.values.maxOfOrNull { it.size } ?: 1
                val slotW = w / slots
                val bw = min(18.dp.toPx(), slotW * 0.8f / lanes)
                for ((g, bs) in perGroup) for ((li, b) in bs.withIndex()) {
                    val c = boxColor(b)
                    val cx = x(g.toFloat()) + (li - (bs.size - 1) / 2f) * bw * 1.15f
                    val d = b.dist
                    drawLine(c.copy(alpha = 0.7f), Offset(cx, y(d.p10)), Offset(cx, y(d.p90)), 1.5.dp.toPx())
                    drawRect(c.copy(alpha = 0.35f), Offset(cx - bw / 2, y(d.p75)), Size(bw, max(1f, y(d.p25) - y(d.p75))))
                    drawLine(c, Offset(cx - bw / 2, y(d.p50)), Offset(cx + bw / 2, y(d.p50)), 2.dp.toPx())
                    drawCircle(c.copy(alpha = 0.6f), 1.5.dp.toPx(), Offset(cx, y(d.min)))
                    drawCircle(c.copy(alpha = 0.6f), 1.5.dp.toPx(), Offset(cx, y(d.max)))
                }
            }
            panel.xKind == XKind.VALUE -> {
                for (s in panel.series) {
                    val c = colorOf(s)
                    for (i in s.xs.indices) if (!s.xs[i].isNaN() && !s.ys[i].isNaN()) drawCircle(c.copy(alpha = 0.55f), 2.2.dp.toPx(), Offset(x(s.xs[i]), y(s.ys[i])))
                    fit(s.xs, s.ys)?.let { f ->
                        drawLine(c, Offset(x(xr.first), y(f.intercept + f.slope * xr.first)), Offset(x(xr.second), y(f.intercept + f.slope * xr.second)), 1.5.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())))
                    }
                }
            }
            bars -> {
                val shownSeries = panel.series
                val n = max(1, shownSeries.size)
                val pts = shownSeries.maxOfOrNull { it.xs.size } ?: 1
                val bw = max(1f, min(16.dp.toPx(), (w - 12.dp.toPx()) / max(1, pts) * 0.8f / n))
                val base = y(max(lo, min(0f, hi)))
                for ((si, s) in shownSeries.withIndex()) {
                    val c = colorOf(s)
                    for (i in s.xs.indices) if (!s.ys[i].isNaN()) {
                        val cx = x(s.xs[i]) + (si - (n - 1) / 2f) * bw
                        val yy = y(s.ys[i])
                        drawRect(c.copy(alpha = 0.8f), Offset(cx - bw / 2, min(yy, base)), Size(bw, max(1f, abs(base - yy))))
                    }
                }
            }
            else -> {
                for (s in panel.series) {
                    val c = colorOf(s)
                    s.band?.let { b ->
                        drawPath(band(s.xs, b[4], b[0]), c.copy(alpha = 0.13f))
                        drawPath(band(s.xs, b[3], b[1]), c.copy(alpha = 0.24f))
                    }
                    val dashed = s.year != null
                    drawPath(
                        path(s.xs, s.ys), c,
                        style = Stroke(if (s.year != null) 1.dp.toPx() else stroke.width, cap = StrokeCap.Round, join = StrokeJoin.Round,
                            pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())) else null),
                    )
                    // A lone step (one month, one year) has no line to be on: a dot says it is there.
                    if (s.ys.count { !it.isNaN() } <= 2) for (i in s.xs.indices) if (!s.ys[i].isNaN()) drawCircle(c, 3.dp.toPx(), Offset(x(s.xs[i]), y(s.ys[i])))
                }
            }
        }

        // ── The cursor ──
        if (cursor != null) {
            if (panel.xKind == XKind.VALUE && cursorY != null) {
                drawCircle(colors.text, 5.dp.toPx(), Offset(x(cursor), y(cursorY)), style = Stroke(1.5.dp.toPx()))
            } else {
                val px = x(cursor)
                if (px in padL..size.width) drawLine(colors.text.copy(alpha = 0.55f), Offset(px, top), Offset(px, h), 1.dp.toPx())
                if (!groups) for (s in panel.series) {
                    val i = nearestIndex(s, cursor)
                    if (i >= 0 && !bars) drawCircle(colorOf(s), 3.5.dp.toPx(), Offset(x(s.xs[i]), y(s.ys[i])))
                }
            }
        }
    }
}

/** A touch on the canvas as data numbers: (x in the panel's x, y in kept units). */
private fun toData(o: Offset, size: Size, p: PlotPanel, xr: Pair<Float, Float>, yr: Pair<Float, Float>, d: androidx.compose.ui.unit.Density): Pair<Float, Float>? {
    with(d) {
        val padL = AXIS_GUTTER.toPx(); val padR = 6.dp.toPx(); val axisH = 20.dp.toPx(); val top = 14.dp.toPx()
        val w = size.width - padL - padR; val h = size.height - axisH
        if (w <= 0f) return null
        val f = ((o.x - padL) / w).coerceIn(0f, 1f)
        val span = (xr.second - xr.first).let { if (it <= 0f) 1f else it }
        val xv = when (p.xKind) {
            XKind.GROUP -> (f * p.groups.size - 0.5f).let { kotlin.math.round(it) }.coerceIn(0f, (p.groups.size - 1).toFloat())
            XKind.MONTH -> (f * 12f + 0.5f).let { kotlin.math.round(it) }.coerceIn(1f, 12f)
            else -> xr.first + f * span
        }
        val yv = yr.first + ((h - 4.dp.toPx() - o.y) / (h - top - 4.dp.toPx())) * (yr.second - yr.first)
        return xv to yv
    }
}
