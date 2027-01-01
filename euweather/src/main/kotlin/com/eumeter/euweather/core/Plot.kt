package com.eumeter.euweather.core

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * THE EXPLORER'S PLOT: one [PlotPanel] drawn — lines (with their spread as
 * bands), points, bars (a histogram's too), boxes; a fitted trend dashed
 * over a line along time. The same scale rules as every graph in the app
 * ([niceTicks]); colours come from the caller, one per series.
 *
 * FAST BY CONSTRUCTION (2026-11-21): the plot itself is drawn ONCE per
 * size and data into a layer ([drawWithCache]); a tap or a drag only moves
 * the cursor, drawn on its own canvas above — the thousands of points and
 * the axis labels are not redrawn or re-measured per frame. Long lines are
 * thinned to the screen's columns ([decimate]: lowest and highest of each
 * column kept), points go in one call.
 *
 * NOTHING OVERFLOWS: the scale's gutter is as wide as its widest figure
 * (dates included) at the person's font size; labels along x are spaced by
 * their measured width, never laid over each other.
 */

/** The x of a plot: what its numbers are. YEAR = year numbers; DATE = epoch days; SLOT = day of the year; MONTH 1–12; HOUR 0–23. */
enum class XKind { DATE, YEAR, SLOT, MONTH, HOUR, VALUE, GROUP }

/** One line, set of points or band. [band] (when there) is the five [QUANTILES] per x, aligned with [xs]. [place] indexes the answer's sources. */
class PlotSeries(
    val label: String,
    val place: Int,
    val measure: Measure,
    val xs: FloatArray,
    val ys: FloatArray,
    val band: Array<FloatArray>? = null,
    /** How many values each x rests on. */
    val n: IntArray? = null,
    /** A year laid over a spread: drawn thin. */
    val year: Int? = null,
)

/** One box of a spread: its group, whose ([place] = source, [measure]), and the distribution. */
class PlotBox(val group: String, val groupIndex: Int, val place: Int, val measure: Measure, val dist: Dist)

/** The one panel of an answer. [unit] replaces the quantity's own unit when the figure is a count, a share or a date. */
class PlotPanel(
    val kind: Kind,
    val xKind: XKind,
    val series: List<PlotSeries> = emptyList(),
    val boxes: List<PlotBox> = emptyList(),
    /** The names of the groups along x, for boxes. */
    val groups: List<String> = emptyList(),
    /** For VALUE x: what its numbers are measured in. */
    val xValueKind: Kind? = null,
    val xTitle: String = "",
    val form: Form = Form.LINE,
    /** A histogram's bin width (NaN = not a histogram). */
    val binWidth: Float = Float.NaN,
    /** For dates up the scale: the month the day numbers count from. */
    val origin: Int = 1,
    val unit: String? = null,
    /** What each source (a box's [PlotBox.place]) is called, for the legend and the readout. */
    val boxLabels: List<String> = emptyList(),
    /**
     * The months along x, in the order they are lived: a season is drawn as its own months (December, January,
     * February), never as a lit part of a year. MONTH x is a place in this list (from 1), SLOT x the days since the
     * first of its first month.
     */
    val months: List<Int> = (1..12).toList(),
    /** The month a YEAR begins in ([turnOf]): with one, a year reads "2019/20". */
    val turn: Int = NO_TURN,
    val lat: Double = Double.NaN,
) {
    /** The date (of no year) at a SLOT x. */
    fun dateAt(x: Float): LocalDate = dayAt(kotlin.math.round(x).toInt().coerceIn(0, SLOTS - 1), months.first())
    /** The month at a MONTH x. */
    fun monthAt(x: Float): Int = months[(kotlin.math.round(x).toInt() - 1).coerceIn(0, months.size - 1)]
}

/** A scatter's or a trend's fit: how many points, Pearson's r, and the least-squares slope (y per x). */
class Fit(val n: Int, val r: Float, val slope: Float, val intercept: Float)

fun fit(xs: FloatArray, ys: FloatArray): Fit? {
    var n = 0; var sx = 0.0; var sy = 0.0
    for (i in xs.indices) if (!xs[i].isNaN() && !ys[i].isNaN()) { n++; sx += xs[i]; sy += ys[i] }
    if (n < 3) return null
    val mx = sx / n; val my = sy / n
    var sxx = 0.0; var syy = 0.0; var sxy = 0.0
    for (i in xs.indices) if (!xs[i].isNaN() && !ys[i].isNaN()) { val dx = xs[i] - mx; val dy = ys[i] - my; sxx += dx * dx; syy += dy * dy; sxy += dx * dy }
    if (sxx == 0.0) return null
    val slope = sxy / sxx
    val r = if (syy == 0.0) 0.0 else sxy / sqrt(sxx * syy)
    return Fit(n, r.toFloat(), slope.toFloat(), (my - slope * mx).toFloat())
}

/** What a plot was made from, to be said under it: per series, how many days, which dates, how many steps left out as incomplete. */
class PlotBasis(val place: String, val days: Int, val first: LocalDate?, val last: LocalDate?, val leftOut: Int)

/** The x range of a panel: (lowest, highest), from what is drawn. */
fun xRange(p: PlotPanel): Pair<Float, Float>? = when (p.xKind) {
    XKind.SLOT -> 0f to (orderDays(p.months) - 1).toFloat()
    XKind.MONTH -> 1f to p.months.size.toFloat()
    XKind.HOUR -> 0f to 23f
    XKind.GROUP -> if (p.groups.isEmpty()) null else 0f to (p.groups.size - 1).toFloat()
    else -> {
        var lo = Float.MAX_VALUE; var hi = -Float.MAX_VALUE
        for (s in p.series) for (i in s.xs.indices) if (!s.xs[i].isNaN() && !s.ys[i].isNaN()) { lo = min(lo, s.xs[i]); hi = max(hi, s.xs[i]) }
        if (!p.binWidth.isNaN() && lo <= hi) { lo -= p.binWidth / 2; hi += p.binWidth / 2 }
        if (lo > hi) null else if (hi - lo < 1e-3f) (lo - 1f) to (hi + 1f) else lo to hi
    }
}

/** The y range in kept units, bands and boxes included. Totals, counts, shares and hours start at zero. */
fun yRange(p: PlotPanel): Pair<Float, Float>? {
    var lo = Float.MAX_VALUE; var hi = -Float.MAX_VALUE
    fun take(v: Float) { if (!v.isNaN()) { lo = min(lo, v); hi = max(hi, v) } }
    for (s in p.series) { for (v in s.ys) take(v); s.band?.let { b -> for (v in b[0]) take(v); for (v in b[4]) take(v) } }
    for (b in p.boxes) { take(b.dist.min); take(b.dist.max) }
    if (lo > hi) return null
    if (p.kind in setOf(Kind.RAIN, Kind.SNOW, Kind.HOURS, Kind.WIND, Kind.COUNT, Kind.PERCENT) && lo >= 0f) lo = 0f
    if (hi - lo < 1e-3f) { hi += 1f; lo -= if (p.kind == Kind.TEMP || p.kind == Kind.DOY) 1f else 0f }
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

private val TEMP_STEPS = doubleArrayOf(1.0, 2.0, 5.0)

/** Where the plot lies inside the canvas — worked out with the static drawing, read by the cursor and the touch. */
private class Frame {
    var padL = 0f; var padR = 0f; var top = 0f; var h = 0f; var w = 0f
    var xr: Pair<Float, Float>? = null; var yr: Pair<Float, Float>? = null
    var ok = false
}

/** The x of a value in pixels, by the panel's kind. */
private fun Frame.px(p: PlotPanel, v: Float): Float {
    val (a, b) = xr!!
    val span = (b - a).let { if (it <= 0f) 1f else it }
    return when (p.xKind) {
        XKind.GROUP -> padL + (v + 0.5f) / max(1, p.groups.size) * w
        XKind.MONTH -> padL + (v - 0.5f) / p.months.size * w
        XKind.HOUR -> padL + (v + 0.5f) / 24f * w
        else -> if (p.form == Form.BARS || !p.binWidth.isNaN() || p.xKind == XKind.YEAR) {
            // Bars and years sit in slots half a step in from the ends.
            val step = barStep(p)
            padL + (v - a + step / 2f) / (span + step) * w
        } else padL + (v - a) / span * w
    }
}

private fun barStep(p: PlotPanel): Float = when {
    !p.binWidth.isNaN() -> 0f   // the bins' own edges are already in the range
    p.xKind == XKind.YEAR -> if (p.series.any { s -> s.xs.any { (it - kotlin.math.round(it)) != 0f } }) 10f else 1f
    else -> {
        var d = Float.MAX_VALUE
        for (s in p.series) for (i in 1 until s.xs.size) { val e = s.xs[i] - s.xs[i - 1]; if (e > 0f) d = min(d, e) }
        if (d == Float.MAX_VALUE) 1f else d
    }
}

private fun Frame.py(v: Float): Float {
    val (lo, hi) = yr!!
    return h - (v - lo) / (hi - lo).let { if (it == 0f) 1f else it } * (h - top)
}

/** A touch as data numbers: (x in the panel's x, y in kept units). */
private fun Frame.toData(o: Offset, p: PlotPanel): Pair<Float, Float>? {
    if (!ok || w <= 0f) return null
    val (a, b) = xr!!
    val f = ((o.x - padL) / w).coerceIn(0f, 1f)
    val span = (b - a).let { if (it <= 0f) 1f else it }
    val xv = when (p.xKind) {
        XKind.GROUP -> kotlin.math.round(f * p.groups.size - 0.5f).coerceIn(0f, (p.groups.size - 1).toFloat())
        XKind.MONTH -> kotlin.math.round(f * p.months.size + 0.5f).coerceIn(1f, p.months.size.toFloat())
        XKind.HOUR -> kotlin.math.round(f * 24f - 0.5f).coerceIn(0f, 23f)
        else -> if (p.form == Form.BARS || !p.binWidth.isNaN() || p.xKind == XKind.YEAR) { val st = barStep(p); a - st / 2f + f * (span + st) } else a + f * span
    }
    val (lo, hi) = yr!!
    val yv = lo + (h - o.y) / (h - top).let { if (it == 0f) 1f else it } * (hi - lo)
    return xv to yv
}

/** A y figure as the scale says it: a date for dates, else the number in the person's units. */
private fun yText(p: PlotPanel, units: Units, v: Float): String = if (p.kind == Kind.DOY) doyText(v, p.origin) else axisNumber(units.show(p.kind, v))

@Composable
fun PlotCanvas(
    panel: PlotPanel,
    /** One colour per series, in order. */
    seriesColors: List<Color>,
    /** One colour per box, in order. */
    boxColors: List<Color>,
    units: Units,
    colors: GraphColors,
    monthLetter: (Int) -> String,
    modifier: Modifier = Modifier,
    trends: List<Trend> = emptyList(),
    cursor: Float? = null,
    /** A scatter's cursor is a point: its y, with [cursor] as x. */
    cursorY: Float? = null,
    onCursor: ((Float, Float) -> Unit)? = null,
) {
    // Room for every label drawn at once (the default cache keeps eight, and a plot has thirty).
    val tm = rememberTextMeasurer(cacheSize = 96)
    val send by rememberUpdatedState(onCursor)
    val frame = remember(panel) { Frame() }
    val unit = panel.unit ?: units.unitOf(panel.kind)
    // The drawing proper, made once per size and data: only these keys remake it.
    val build = remember(panel, seriesColors, boxColors, units, colors, trends) {
        staticPlot(panel, seriesColors, boxColors, units, colors, monthLetter, trends, unit, tm, frame)
    }
    Box(
        modifier
            // A TAP or a sideways drag reads the plot — never a press (a press also starts every scroll of the page).
            .pointerInput(panel) { detectTapGestures(onTap = { o -> frame.toData(o, panel)?.let { (a, b) -> send?.invoke(a, b) } }) }
            .pointerInput(panel) { detectHorizontalDragGestures { change, _ -> frame.toData(change.position, panel)?.let { (a, b) -> send?.invoke(a, b) } } },
    ) {
        Spacer(Modifier.fillMaxSize().drawWithCache(build))
        // The cursor: its own small canvas, the only thing redrawn as a finger moves.
        if (cursor != null) Canvas(Modifier.fillMaxSize()) {
            if (!frame.ok) return@Canvas
            if (panel.xKind == XKind.VALUE && cursorY != null && panel.binWidth.isNaN()) {
                drawCircle(colors.text, 5.dp.toPx(), Offset(frame.px(panel, cursor), frame.py(cursorY)), style = Stroke(1.5.dp.toPx()))
                return@Canvas
            }
            val x = frame.px(panel, cursor)
            if (x >= frame.padL - 1f && x <= size.width) drawLine(colors.text.copy(alpha = 0.55f), Offset(x, frame.top), Offset(x, frame.h), 1.dp.toPx())
            if (panel.xKind != XKind.GROUP && panel.form != Form.BARS && panel.binWidth.isNaN()) for ((si, s) in panel.series.withIndex()) {
                val i = nearestIndex(s, cursor)
                if (i >= 0) drawCircle(seriesColors.getOrElse(si) { colors.text }, 3.5.dp.toPx(), Offset(frame.px(panel, s.xs[i]), frame.py(s.ys[i])))
            }
        }
    }
}

/** The static drawing as a cache builder: geometry worked out from measured labels, every path built once, then recorded. */
private fun staticPlot(
    panel: PlotPanel, seriesColors: List<Color>, boxColors: List<Color>, units: Units, colors: GraphColors, monthLetter: (Int) -> String,
    trends: List<Trend>, unit: String, tm: TextMeasurer, frame: Frame,
): androidx.compose.ui.draw.CacheDrawScope.() -> androidx.compose.ui.draw.DrawResult = {
    val small = TextStyle(fontSize = 11.sp, color = colors.muted)
    val xr = xRange(panel); val yr = yRange(panel)
    frame.ok = false
    if (xr == null || yr == null) onDrawBehind { }
    else {
        // ── The scale up the left: ticks in the units SHOWN, the gutter as wide as the widest figure. ──
        val (lo, hi) = yr
        val sLo = units.show(panel.kind, lo); val sHi = units.show(panel.kind, hi)
        val yTicks: List<Float> = if (panel.kind == Kind.DOY) doyTicks(lo, hi, panel.origin, size.height / density / 22f)
            else niceTicks(min(sLo, sHi), max(sLo, sHi), max(2, (size.height / density / 34f).toInt()).coerceAtMost(6), if (panel.kind == Kind.TEMP) TEMP_STEPS else doubleArrayOf(1.0, 2.0, 2.5, 5.0))
        fun toKept(s: Float) = if (panel.kind == Kind.DOY) s else lo + (s - sLo) / (sHi - sLo).let { if (it == 0f) 1f else it } * (hi - lo)
        val yLabels = yTicks.map { t -> if (panel.kind == Kind.DOY) doyText(t, panel.origin) else axisNumber(t) }
        val widest = yLabels.maxOfOrNull { tm.measure(it, small, maxLines = 1).size.width } ?: 0
        val unitW = tm.measure(unit, small, maxLines = 1).size.width
        frame.padL = max(widest + 8.dp.toPx(), 26.dp.toPx())
        frame.padR = 8.dp.toPx()
        val lineH = tm.measure("0", small, maxLines = 1).size.height
        frame.top = lineH + 6.dp.toPx()
        val axisH = lineH + 6.dp.toPx() + (if (panel.xKind == XKind.VALUE && panel.xTitle.isNotEmpty()) lineH + 2.dp.toPx() else 0f)
        frame.h = size.height - axisH
        frame.w = size.width - frame.padL - frame.padR
        frame.xr = xr; frame.yr = yr
        frame.ok = frame.w > 0f && frame.h > frame.top
        val f = frame
        // ── The x labels, spaced by their measured widths. ──
        val xLabels = xLabelsOf(panel, xr, units, monthLetter, f, tm, small, this)
        // ── The data, built once. ──
        val stroke = 1.6.dp.toPx()
        val bandPaths = ArrayList<Triple<Path, Path, Color>>()
        val linePaths = ArrayList<Triple<Path, Color, Boolean>>()
        val points = ArrayList<Pair<List<Offset>, Color>>()
        val dots = ArrayList<Pair<Offset, Color>>()
        val columns = (f.w / density).toInt().coerceAtLeast(1) * 2
        if (f.ok && panel.xKind != XKind.GROUP && (panel.form == Form.LINE || panel.form == Form.POINTS) && panel.binWidth.isNaN()) for ((si, s) in panel.series.withIndex()) {
            val c = seriesColors.getOrElse(si) { colors.text }
            s.band?.let { b ->
                fun band(topQ: FloatArray, bottom: FloatArray): Path {
                    val (tx, ty) = decimate(s.xs, topQ, xr.first, xr.second, columns)
                    val (bx, by) = decimate(s.xs, bottom, xr.first, xr.second, columns)
                    val p = Path(); var started = false
                    for (i in tx.indices) if (!ty[i].isNaN()) { val o = Offset(f.px(panel, tx[i]), f.py(ty[i])); if (started) p.lineTo(o.x, o.y) else p.moveTo(o.x, o.y); started = true }
                    for (i in bx.indices.reversed()) if (!by[i].isNaN()) p.lineTo(f.px(panel, bx[i]), f.py(by[i]))
                    p.close(); return p
                }
                bandPaths += Triple(band(b[4], b[0]), band(b[3], b[1]), c)
            }
            if (panel.form == Form.POINTS || panel.xKind == XKind.VALUE) {
                val pts = ArrayList<Offset>(s.xs.size)
                for (i in s.xs.indices) if (!s.xs[i].isNaN() && !s.ys[i].isNaN()) pts += Offset(f.px(panel, s.xs[i]), f.py(s.ys[i]))
                points += pts to c
            } else {
                val (dx, dy) = decimate(s.xs, s.ys, xr.first, xr.second, columns)
                val p = Path(); var pen = false; var known = 0
                for (i in dx.indices) {
                    if (dy[i].isNaN() || dx[i].isNaN()) { pen = false; continue }
                    val x = f.px(panel, dx[i]); val y = f.py(dy[i])
                    if (pen) p.lineTo(x, y) else p.moveTo(x, y)
                    pen = true; known++
                }
                linePaths += Triple(p, c, s.year != null)
                // A lone step has no line to be on: a dot says it is there.
                if (known <= 2) for (i in dx.indices) if (!dy[i].isNaN()) dots += Offset(f.px(panel, dx[i]), f.py(dy[i])) to c
            }
        }
        val record = obtainGraphicsLayer()
        record.record {
            if (!f.ok) return@record
            // Scale: a faint line per tick, its figure in the gutter; the unit once, above.
            for ((i, t) in yTicks.withIndex()) {
                val y = f.py(toKept(t))
                if (y < f.top - 1f || y > f.h + 1f) continue
                drawLine(colors.grid, Offset(f.padL, y), Offset(size.width - f.padR, y), 1.dp.toPx())
                val l = tm.measure(yLabels[i], small, maxLines = 1)
                drawText(l, topLeft = Offset((f.padL - 4.dp.toPx() - l.size.width).coerceAtLeast(0f), (y - l.size.height / 2f).coerceIn(0f, max(0f, f.h - l.size.height))))
            }
            if (unit.isNotEmpty()) drawText(tm.measure(unit, small, maxLines = 1), topLeft = Offset(0f, 0f).let { if (unitW > size.width) it else it })
            drawLine(colors.grid, Offset(f.padL, f.h), Offset(size.width - f.padR, f.h), 1.dp.toPx())
            for ((x, text, line) in xLabels) {
                if (line) drawLine(colors.grid, Offset(x, f.top), Offset(x, f.h), 1.dp.toPx())
                val l = tm.measure(text, small, maxLines = 1)
                drawText(l, topLeft = Offset((x - l.size.width / 2f).coerceIn(f.padL - 2.dp.toPx(), max(f.padL, size.width - l.size.width)), f.h + 3.dp.toPx()))
            }
            if (panel.xKind == XKind.VALUE && panel.xTitle.isNotEmpty()) {
                val t = panel.xTitle + (panel.xValueKind?.let { k -> (if (k == Kind.DOY) "" else " (" + (if (k == Kind.COUNT) "days" else units.unitOf(k)) + ")") } ?: "")
                val l = tm.measure(t, small, maxLines = 1)
                drawText(l, topLeft = Offset((size.width - f.padR - l.size.width).coerceAtLeast(0f), size.height - l.size.height))
            }
            // Data.
            for ((outer, inner, c) in bandPaths) { drawPath(outer, c.copy(alpha = 0.13f)); drawPath(inner, c.copy(alpha = 0.24f)) }
            when {
                panel.xKind == XKind.GROUP -> drawBoxes(panel, boxColors, f)
                panel.form == Form.BARS || !panel.binWidth.isNaN() -> drawBars(panel, seriesColors, f, colors)
            }
            for ((p, c, year) in linePaths) drawPath(
                p, c, style = Stroke(if (year) 1.dp.toPx() else stroke, cap = StrokeCap.Round, join = StrokeJoin.Round,
                    pathEffect = if (year) PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())) else null),
            )
            for ((pts, c) in points) drawPoints(pts, PointMode.Points, c.copy(alpha = if (pts.size > 2000) 0.45f else 0.7f), strokeWidth = if (pts.size > 2000) 2.5.dp.toPx() else 4.4.dp.toPx(), cap = StrokeCap.Round)
            for ((o, c) in dots) drawCircle(c, 3.dp.toPx(), o)
            // Fitted lines: over time (trends), or a scatter's own.
            val fits: List<Pair<Fit, Color>> = if (panel.xKind == XKind.VALUE && panel.binWidth.isNaN()) panel.series.mapIndexedNotNull { i, s -> fit(s.xs, s.ys)?.let { it to seriesColors.getOrElse(i) { colors.text } } }
                else trends.mapNotNull { t -> panel.series.indexOfFirst { it.label == t.label && it.year == null }.takeIf { it >= 0 }?.let { t.fit to seriesColors.getOrElse(it) { colors.text } } }
            for ((ft, c) in fits) {
                val a = xr.first; val b = xr.second
                drawLine(c, Offset(f.px(panel, a), f.py(ft.intercept + ft.slope * a)), Offset(f.px(panel, b), f.py(ft.intercept + ft.slope * b)), 1.6.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())))
            }
        }
        frame.ok = f.ok
        onDrawBehind { drawLayer(record) }
    }
}

/** A month under the axis: its letter in a whole year, its short name where a few are drawn. */
private fun monthText(p: PlotPanel, m: Int, letter: (Int) -> String): String =
    if (p.months.size > 5) letter(m) else java.time.Month.of(m).getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault())

/** The labels along x: (pixel x, text, rule a line?) — as many as fit side by side at their measured widths. */
private fun xLabelsOf(p: PlotPanel, xr: Pair<Float, Float>, units: Units, monthLetter: (Int) -> String, f: Frame, tm: TextMeasurer, style: TextStyle, d: Density): List<Triple<Float, String, Boolean>> {
    if (!f.ok) return emptyList()
    val gap = with(d) { 10.dp.toPx() }
    fun width(s: String) = tm.measure(s, style, maxLines = 1).size.width + gap
    fun fits(n: Int, sample: String) = n * width(sample) <= f.w
    val out = ArrayList<Triple<Float, String, Boolean>>()
    when (p.xKind) {
        XKind.SLOT -> {
            val n = p.months.size; val s0 = slotOf(p.months.first(), 1)
            val every = if (fits(n, "M")) 1 else if (fits(n / 2, "M")) 2 else 3
            for ((i, m) in p.months.withIndex()) {
                val k = (slotOf(m, 1) - s0 + SLOTS) % SLOTS
                if (i % every == 0) out += Triple(f.px(p, k + 15f), monthText(p, m, monthLetter), false)
                if (i > 0) out += Triple(f.px(p, k.toFloat()), "", true)
            }
        }
        XKind.MONTH -> { val every = if (fits(p.months.size, "M")) 1 else 2; for ((i, m) in p.months.withIndex()) if (i % every == 0) out += Triple(f.px(p, i + 1f), monthText(p, m, monthLetter), false) }
        XKind.HOUR -> { val every = if (fits(12, "00")) 2 else if (fits(8, "00")) 3 else 6; for (h in 0 until 24 step every) out += Triple(f.px(p, h.toFloat()), String.format(java.util.Locale.ROOT, "%02d", h), false) }
        XKind.GROUP -> {
            val widest = p.groups.maxOfOrNull { width(it) } ?: 1f
            val every = max(1, ceil(p.groups.size * widest / f.w).toInt())
            for ((i, g) in p.groups.withIndex()) if (i % every == 0) out += Triple(f.px(p, i.toFloat()), g, false)
        }
        XKind.YEAR -> {
            val most = max(2, (f.w / width(yearName(2000, p.turn))).toInt())
            for (t in niceTicks(xr.first, xr.second, most, TEMP_STEPS)) if (t == kotlin.math.round(t)) out += Triple(f.px(p, t), "${if (p.series.any { s -> s.xs.any { it - kotlin.math.round(it) != 0f } }) "${t.toInt()}" else yearName(t.toInt(), p.turn)}${if (p.series.any { s -> s.xs.any { it - kotlin.math.round(it) != 0f } }) "s" else ""}", true)
        }
        XKind.DATE -> {
            val d0 = LocalDate.ofEpochDay(kotlin.math.floor(xr.first).toLong()); val d1 = LocalDate.ofEpochDay(kotlin.math.ceil(xr.second).toLong())
            val months = (d1.year * 12 + d1.monthValue) - (d0.year * 12 + d0.monthValue)
            if (months >= 24) {
                val most = max(2, (f.w / width("2000")).toInt())
                for (t in niceTicks(d0.year.toFloat(), d1.year.toFloat(), most, TEMP_STEPS)) {
                    val x = f.px(p, LocalDate.of(t.toInt(), 1, 1).toEpochDay().toFloat())
                    if (x >= f.padL) out += Triple(x, "${t.toInt()}", true)
                }
            } else if (months >= 2) {
                val most = max(2, (f.w / width("M 00")).toInt())
                val every = max(1, ceil((months + 1) / most.toFloat()).toInt())
                var d = d0.withDayOfMonth(1); var i = 0
                while (d <= d1) {
                    val x = f.px(p, d.toEpochDay().toFloat())
                    if (x >= f.padL && i % every == 0) out += Triple(x, if (d.monthValue == 1 || out.isEmpty()) "${monthLetter(d.monthValue)} ${d.year % 100}" else monthLetter(d.monthValue), true)
                    d = d.plusMonths(1); i++
                }
            } else {
                val days = (d1.toEpochDay() - d0.toEpochDay()).toInt().coerceAtLeast(1)
                val most = max(2, (f.w / width("00")).toInt())
                val every = max(1, ceil(days / most.toFloat()).toInt())
                var d = d0; var i = 0
                while (d <= d1) { val x = f.px(p, d.toEpochDay().toFloat()); if (x >= f.padL && i % every == 0) out += Triple(x, "${d.dayOfMonth}", true); d = d.plusDays(1); i++ }
            }
        }
        XKind.VALUE -> {
            val k = p.xValueKind ?: p.kind
            val a = units.show(k, xr.first); val b = units.show(k, xr.second)
            val sample = if (k == Kind.DOY) "00 Mmm" else axisNumber(max(abs(a), abs(b)))
            val most = max(2, (f.w / width(sample)).toInt()).coerceAtMost(8)
            if (k == Kind.DOY) for (t in doyTicks(xr.first, xr.second, p.origin, most.toFloat())) out += Triple(f.px(p, t), doyText(t, p.origin), true)
            else for (t in niceTicks(min(a, b), max(a, b), most, TEMP_STEPS)) {
                out += Triple(f.px(p, xr.first + (t - a) / (b - a).let { if (it == 0f) 1f else it } * (xr.second - xr.first)), axisNumber(t), true)
            }
        }
    }
    return out
}

/** Month starts (days from the season's start) inside [lo]..[hi], at most about [most] of them. */
private fun doyTicks(lo: Float, hi: Float, origin: Int, most: Float): List<Float> {
    val ref = LocalDate.of(if (origin == 1) 2023 else 2022, origin, 1)
    var starts = (0..12).map { ref.plusMonths(it.toLong()).toEpochDay() - ref.toEpochDay() }.map { it.toFloat() }.filter { it in lo..hi }
    // A narrow span (dates within a few weeks of each other): the 1st and the 15th of each month.
    if (starts.size < 3) starts = (0..12).flatMap { listOf(ref.plusMonths(it.toLong()), ref.plusMonths(it.toLong()).plusDays(14)) }
        .map { (it.toEpochDay() - ref.toEpochDay()).toFloat() }.filter { it in lo..hi }
    val every = max(1, ceil(starts.size / max(1f, most)).toInt())
    return starts.filterIndexed { i, _ -> i % every == 0 }.ifEmpty { listOf(lo, hi).distinct() }
}

private fun DrawScope.drawBoxes(p: PlotPanel, boxColors: List<Color>, f: Frame) {
    val perGroup = p.boxes.withIndex().groupBy { it.value.groupIndex }
    val lanes = perGroup.values.maxOfOrNull { it.size } ?: 1
    val slotW = f.w / max(1, p.groups.size)
    val bw = min(18.dp.toPx(), max(1.5f, slotW * 0.8f / lanes))
    for ((g, bs) in perGroup) for ((li, ib) in bs.withIndex()) {
        val b = ib.value
        val c = boxColors.getOrElse(ib.index) { Color.Gray }
        val cx = f.px(p, g.toFloat()) + (li - (bs.size - 1) / 2f) * bw * 1.15f
        val d = b.dist
        drawLine(c.copy(alpha = 0.7f), Offset(cx, f.py(d.p10)), Offset(cx, f.py(d.p90)), max(1f, min(1.5.dp.toPx(), bw / 3f)))
        drawRect(c.copy(alpha = 0.35f), Offset(cx - bw / 2, f.py(d.p75)), Size(bw, max(1f, f.py(d.p25) - f.py(d.p75))))
        drawLine(c, Offset(cx - bw / 2, f.py(d.p50)), Offset(cx + bw / 2, f.py(d.p50)), 2.dp.toPx())
        if (bw > 4.dp.toPx()) { drawCircle(c.copy(alpha = 0.6f), 1.5.dp.toPx(), Offset(cx, f.py(d.min))); drawCircle(c.copy(alpha = 0.6f), 1.5.dp.toPx(), Offset(cx, f.py(d.max))) }
    }
}

private fun DrawScope.drawBars(p: PlotPanel, seriesColors: List<Color>, f: Frame, colors: GraphColors) {
    val shown = p.series.withIndex().filter { it.value.year == null }
    val n = max(1, shown.size)
    val (xa, xb) = f.xr!!
    val step = if (!p.binWidth.isNaN()) p.binWidth else barStep(p)
    val slotPx = abs(f.px(p, xa + step) - f.px(p, xa)).coerceAtLeast(1f)
    val bw = max(1f, min(24.dp.toPx(), slotPx * 0.86f / n))
    val (lo, hi) = f.yr!!
    val base = f.py(max(lo, min(0f, hi)))
    for ((k, iv) in shown.withIndex()) {
        val s = iv.value
        val c = seriesColors.getOrElse(iv.index) { colors.text }
        for (i in s.xs.indices) if (!s.ys[i].isNaN()) {
            val cx = f.px(p, s.xs[i]) + (k - (n - 1) / 2f) * bw
            val yy = f.py(s.ys[i])
            drawRect(c.copy(alpha = 0.8f), Offset(cx - bw / 2, min(yy, base)), Size(bw, max(1f, abs(base - yy))))
        }
    }
    // Years laid over bars (a month's figures this year): a dot each.
    for ((i, s) in p.series.withIndex()) if (s.year != null) for (j in s.xs.indices) if (!s.ys[j].isNaN()) drawCircle(seriesColors.getOrElse(i) { colors.text }, 3.dp.toPx(), Offset(f.px(p, s.xs[j]), f.py(s.ys[j])))
    if (xb < xa) return
}
