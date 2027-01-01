package com.eumeter.euweather

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.eumeter.common.EuDate
import com.eumeter.euweather.core.daysSaid
import com.eumeter.euweather.core.Dist
import com.eumeter.euweather.core.Kind
import com.eumeter.euweather.core.Measure
import com.eumeter.euweather.core.TREND_MIN_YEARS
import com.eumeter.euweather.core.Units
import com.eumeter.euweather.core.VisitStats
import com.eumeter.euweather.core.WindowTrend
import com.eumeter.euweather.core.WindowYear
import com.eumeter.euweather.core.label
import com.eumeter.euweather.core.niceTicks
import com.eumeter.euweather.core.say
import com.eumeter.euweather.core.show
import com.eumeter.euweather.core.unitOf
import com.eumeter.euweather.core.windowTrend
import com.eumeter.euweather.core.yAxis
import com.eumeter.look.EuLabel
import com.eumeter.look.EuShapes
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/*
 * FIGURES DRAWN, NOT WRITTEN OUT (Jim, 2027-01-01, of a page that said "least 3.1 h, middle half 3.8 h to 4.2 h, most
 * 4.8 h": "literally all of that is plottable. Why so ugly and text based when we can have pretty plots"). Three
 * drawings that the pages of the past share, so that one reads like the next:
 *
 *   [SpreadPlot]  one quantity's spread as a line to look at: every year a dot, the middle half a box, the median
 *                 across it, the ends named with their years. Several rows stand on one scale.
 *   [LanesPlot]   several quantities year by year, each in a lane with its own scale, one under the other on the same
 *                 years: a winter is read straight down through its temperature, rain, snow and sun.
 *   [SharesBar]   the days of a stretch shared out: dry, rain, heavy.
 *
 * Each has its figures a touch away ([Figures]), and no sentence says again what is drawn.
 */

/** A row of a [SpreadPlot]. With [range] set it is a plain span (daylight at the start and at the end), not a spread. */
internal class SpreadRow(
    val title: String, val kind: Kind, val color: Color, val dist: Dist? = null,
    /** What the spread is made of, where that is few enough to be seen: a name (a year) and its value. */
    val dots: List<Pair<String, Float>> = emptyList(),
    /** What the ends are, beside their figure: "2010/11", a date. */
    val minSaid: String = "", val maxSaid: String = "",
    val range: Pair<Float, Float>? = null,
    /** One more value set among them (the last two weeks, a forecast), and its word. */
    val mark: Float? = null, val markWord: String = "",
    /** What stands at the right of the title in place of the median. */
    val head: String? = null,
    /** What the spread is counted over, where it is not years or days: "models". */
    val of: String = "",
)

/** A row made of one figure a year. */
internal fun VisitStats.row(title: String, kind: Kind, color: Color, mark: Float? = null, markWord: String = "", on: ((WindowYear) -> java.time.LocalDate?)? = null, of: (WindowYear) -> Float): SpreadRow? {
    val have = years.filter { !of(it).isNaN() && of(it) >= (if (kind == Kind.COUNT) 0f else -999f) }
    val d = com.eumeter.euweather.core.dist(have.map(of)) ?: return null
    // The end is named by its year only where one year stands there ("0 days" of ten years names none of them).
    fun end(v: Float) = have.filter { of(it) == v }.let { at -> if (at.size != 1) "" else on?.invoke(at[0])?.let { EuDate.date(it) } ?: at[0].label }
    return SpreadRow(title, kind, color, d, have.map { it.label to of(it) }, end(d.min), end(d.max), mark = mark?.takeIf { !it.isNaN() }, markWord = markWord)
}

/**
 * SPREADS, one under the other on ONE scale (give rows of different units a plot each). [zero]: the scale begins at
 * nothing, for amounts and counts. A tap on a row says its figures in full, and which year lies nearest the finger.
 */
@Composable
internal fun SpreadPlot(rows: List<SpreadRow>, units: Units, modifier: Modifier = Modifier, zero: Boolean = false, top: Float? = null) {
    if (rows.isEmpty()) return
    val colors = graphColors()
    val scheme = MaterialTheme.colorScheme
    val tm = rememberTextMeasurer(96)
    val small = MaterialTheme.typography.labelSmall.copy(color = colors.muted)
    val strong = small.copy(color = colors.text)
    val all = rows.flatMap { r -> listOfNotNull(r.dist?.min, r.dist?.max, r.range?.first, r.range?.second, r.mark) }.filter { !it.isNaN() }
    if (all.isEmpty()) return
    val from = if (zero) minOf(0f, all.min()) else all.min()
    val to = maxOf(all.max(), top ?: -Float.MAX_VALUE).let { if (it - from < 1e-3f) from + 1f else it }
    Column(modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        for (r in rows) {
            var told by remember(r.title, r.dist?.n, r.dist?.max) { mutableStateOf<String?>(null) }
            val d = r.dist
            fun f(v: Float) = units.figure(r.kind, v)
            fun end(v: Float) = units.end(r.kind, v)
            SelectionContainer {
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).background(r.color, CircleShape))
                    Text(r.title, Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurface)
                    Text(r.head ?: d?.let { f(it.p50) }.orEmpty(), style = MaterialTheme.typography.titleSmall, color = scheme.onSurface)
                }
            }
            // (a spread whose years are all alike has no ends to name)
            val lines = if (r.mark != null) 3 else if (d == null) 1 else if (d.max > d.min) 2 else 0
            val lineH = maxOf(16.dp, with(androidx.compose.ui.platform.LocalDensity.current) { tm.measure("0", small).size.height.toDp() })
            val said = d?.let { "${r.title}: median ${f(it.p50)}, middle half ${f(it.p25)} to ${f(it.p75)}, ${f(it.min)} to ${f(it.max)}" } ?: "${r.title}: ${f(r.range!!.first)} to ${f(r.range.second)}"
            Canvas(
                Modifier.fillMaxWidth().height(20.dp + lineH * lines + 3.dp).semantics { contentDescription = said }.pointerInput(r, units) {
                    detectTapGestures { o ->
                        if (d == null) return@detectTapGestures
                        val inset = 6.dp.toPx(); val v = from + (to - from) * ((o.x - inset) / (size.width - 2 * inset)).coerceIn(0f, 1f)
                        val near = r.dots.minByOrNull { abs(it.second - v) }
                        val words = listOfNotNull(near?.let { "${it.first}: ${f(it.second)}" }, "nine in ten ${f(d.p10)} to ${f(d.p90)}", "median ${f(d.p50)}", "from ${d.n} ${r.of.ifEmpty { if (r.dots.isEmpty()) "days" else "years" }}").joinToString(" · ")
                        told = words.takeIf { it != told }
                    }
                },
            ) {
                val inset = 6.dp.toPx()
                fun x(v: Float) = inset + (size.width - 2 * inset) * ((v - from) / (to - from)).coerceIn(0f, 1f)
                val cy = 10.dp.toPx(); val half = 6.dp.toPx(); val line1 = 20.dp.toPx(); val step = lineH.toPx(); val line2 = line1 + step
                // the whole scale, so that rows under one another are seen to share it
                drawLine(colors.grid, Offset(inset, cy), Offset(size.width - inset, cy), 1.dp.toPx())
                r.range?.let { (a, b) ->
                    drawLine(r.color, Offset(x(minOf(a, b)), cy), Offset(x(maxOf(a, b)).coerceAtLeast(x(minOf(a, b)) + 1f), cy), 8.dp.toPx(), StrokeCap.Round)
                    if (r.minSaid.isEmpty()) label(tm, f(a), x(a), line1, strong, 0.5f)
                    else pairOf(tm, "${f(a)} ${r.minSaid}", x(a), "${f(b)} ${r.maxSaid}", x(b), line1, strong)
                }
                if (d != null) {
                    drawLine(colors.muted.copy(alpha = 0.75f), Offset(x(d.min), cy), Offset(x(d.max), cy), 1.5.dp.toPx(), StrokeCap.Round)
                    drawLine(r.color.copy(alpha = 0.55f), Offset(x(d.p10), cy), Offset(x(d.p90), cy), 4.dp.toPx(), StrokeCap.Round)
                    drawRoundRect(r.color.copy(alpha = 0.5f), Offset(x(d.p25), cy - half), Size((x(d.p75) - x(d.p25)).coerceAtLeast(2.dp.toPx()), half * 2), CornerRadius(4.dp.toPx()))
                    for ((_, v) in r.dots) drawCircle(r.color.copy(alpha = 0.75f), 1.9.dp.toPx(), Offset(x(v), cy))
                    drawLine(colors.text, Offset(x(d.p50), cy - half - 2.dp.toPx()), Offset(x(d.p50), cy + half + 2.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
                    if (d.max > d.min) {
                        if (d.p75 > d.p25) pairOf(tm, end(d.p25), x(d.p25), end(d.p75), x(d.p75), line1, strong)
                        pairOf(tm, listOf(end(d.min), r.minSaid).filter { it.isNotEmpty() }.joinToString(" · "), x(d.min), listOf(end(d.max), r.maxSaid).filter { it.isNotEmpty() }.joinToString(" · "), x(d.max), line2, small)
                    }
                }
                r.mark?.let { m ->
                    val cx = x(m)
                    drawCircle(scheme.background, 6.5.dp.toPx(), Offset(cx, cy)); drawCircle(colors.text, 4.5.dp.toPx(), Offset(cx, cy))
                    label(tm, "${r.markWord} ${f(m)}", cx, line2 + step, strong, 0.5f)
                }
            }
            told?.let { SelectionContainer { Text(it, Modifier.padding(bottom = 2.dp), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant) } }
        }
    }
}

/** Two words at two places under a drawing, pushed apart only as far as they must be to both be read. */
internal fun androidx.compose.ui.graphics.drawscope.DrawScope.pairOf(tm: androidx.compose.ui.text.TextMeasurer, a: String, xa: Float, b: String, xb: Float, y: Float, st: androidx.compose.ui.text.TextStyle) {
    val wa = tm.measure(a, st, maxLines = 1).size.width; val wb = tm.measure(b, st, maxLines = 1).size.width; val gap = 8.dp.toPx()
    var l = (xa - wa / 2).coerceIn(0f, maxOf(0f, size.width - wa)); var k = (xb - wb / 2).coerceIn(0f, maxOf(0f, size.width - wb))
    val over = l + wa + gap - k
    if (over > 0f) { l -= over / 2; k += over / 2; if (l < 0f) { k -= l; l = 0f }; if (k + wb > size.width) { l -= k + wb - size.width; k = size.width - wb } }
    label(tm, a, l.coerceAtLeast(0f), y, st); label(tm, b, k, y, st)
}

/** A figure at a mark of a line: a count by its number alone, for the line's own title says of what. */
internal fun Units.end(kind: Kind, v: Float): String = if (kind == Kind.COUNT) say(kind, v) else figure(kind, v)

/** What the marks of a [SpreadPlot] are, said once on a page. */
internal const val SPREAD_KEY = "Each line runs from the lowest to the highest; the box is the middle half, the bar across it the median. Tap a line for more."

/** Labelled figures, side by side as far as they fit: what a sentence full of numbers becomes. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Figures(list: List<Triple<String, String, String>>, modifier: Modifier = Modifier) {
    if (list.isEmpty()) return
    SelectionContainer {
        FlowRow(modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((name, value, under) in list) Column {
                Text(name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(value, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                if (under.isNotEmpty()) Text(under, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** A share of the days, its colour and its word. */
internal class Share(val word: String, val count: Int, val color: Color)

/** THE DAYS SHARED OUT: one bar, a piece for each kind of day, its percent and its word under it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SharesBar(title: String, shares: List<Share>, modifier: Modifier = Modifier) {
    val total = shares.sumOf { it.count }
    if (total == 0) return
    val colors = graphColors()
    fun pc(n: Int) = (100f * n / total).let { if (n > 0 && it < 1f) "under 1%" else "${it.roundToInt()}%" }
    Column(modifier.fillMaxWidth().padding(horizontal = 8.dp).padding(top = 8.dp)) {
        Text(title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
        Canvas(Modifier.fillMaxWidth().padding(top = 5.dp).height(14.dp).semantics { contentDescription = "$title: " + shares.joinToString(", ") { "${it.word} ${pc(it.count)}" } }) {
            val gap = 2.dp.toPx(); val room = size.width - gap * (shares.count { it.count > 0 } - 1).coerceAtLeast(0)
            var x = 0f
            for (s in shares) if (s.count > 0) {
                val w = (room * s.count / total).coerceAtLeast(2.dp.toPx())
                drawRoundRect(s.color, Offset(x, 0f), Size(w, size.height), CornerRadius(4.dp.toPx())); x += w + gap
            }
        }
        SelectionContainer {
            FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                for (s in shares) Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).background(s.color, CircleShape))
                    Text("${s.word} ${pc(s.count)}", Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelSmall, color = colors.muted)
                }
            }
        }
    }
}

// ── Year by year ──

/**
 * One lane: a value a year as a bar or a dot, or a span from [low] to [value] with its extremes ([least], [most]) as a
 * thin line behind it. [trend] is drawn through it: whole where the years bear it out, faint and broken where not.
 */
internal class Lane(
    val title: String, val kind: Kind, val color: Color, val value: FloatArray, val bars: Boolean = true,
    val low: FloatArray? = null, val least: FloatArray? = null, val most: FloatArray? = null, val trend: WindowTrend? = null,
)

/** "+0.42° a decade", or that no line can be claimed. */
internal fun trendSaid(t: WindowTrend?, kind: Kind, units: Units): String = when {
    t == null -> ""
    !t.holds -> if (t.n < TREND_MIN_YEARS) "too few years for a trend" else "no clear trend"
    else -> (if (t.perDecade >= 0) "+" else "−") + perDecade(t, kind, units) + " a decade"
}

private fun perDecade(t: WindowTrend, kind: Kind, units: Units): String {
    val v = abs(units.show(kind, t.perDecade) - units.show(kind, 0f))
    val s = String.format(Locale.ROOT, if (v < 1f) "%.2f" else "%.1f", v)
    return if (kind == Kind.TEMP) "$s°" else "$s ${units.unitOf(kind)}"
}

/**
 * QUANTITIES YEAR BY YEAR, a lane each on one row of years ([names]; a name is written where it is not empty). Each
 * lane has its own scale, its middle half as a band and its median as a line ([usual] is the word for it; empty, neither
 * is drawn: records have no middle); the year touched is marked through all.
 */
@Composable
internal fun LanesPlot(names: List<String>, lanes: List<Lane>, selected: Int?, onSelect: (Int) -> Unit, units: Units, describe: String, modifier: Modifier = Modifier, usual: String = "median") {
    val colors = graphColors()
    val scheme = MaterialTheme.colorScheme
    val tm = rememberTextMeasurer(96)
    val small = MaterialTheme.typography.labelSmall.copy(color = colors.muted)
    val n = names.size
    val pick by rememberUpdatedState(onSelect)
    Column(modifier.fillMaxWidth().padding(end = 4.dp)) {
        for ((li, lane) in lanes.withIndex()) {
            val foot = li == lanes.lastIndex
            val d = com.eumeter.euweather.core.dist(lane.value.toList())
            val dl = lane.low?.let { com.eumeter.euweather.core.dist(it.toList()) }
            SelectionContainer {
                Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = if (li == 0) 4.dp else 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).background(lane.color, CircleShape))
                    Text(lane.title, Modifier.padding(start = 8.dp).weight(1f), style = MaterialTheme.typography.labelLarge, color = scheme.onSurface)
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            if (d == null) "not known" else if (usual.isEmpty()) "" else if (dl != null) "$usual ${units.figure(lane.kind, dl.p50)} to ${units.figure(lane.kind, d.p50)}" else "$usual ${units.figure(lane.kind, d.p50)}",
                            style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant,
                        )
                        // a trend is written where the years bear it out; where not, the broken line says so
                        lane.trend?.takeIf { it.holds }?.let { Text(trendSaid(it, lane.kind, units), style = MaterialTheme.typography.labelMedium, color = scheme.onSurface) }
                    }
                }
            }
            fun shown(v: Float) = units.show(lane.kind, v)
            val all = (lane.value.toList() + lane.low?.toList().orEmpty() + lane.least?.toList().orEmpty() + lane.most?.toList().orEmpty()).filter { !it.isNaN() }.map { shown(it) }
            Canvas(
                Modifier.fillMaxWidth().height((if (lane.low != null) 112 else 66).dp + if (foot) 18.dp else 0.dp).semantics { contentDescription = "${lane.title}. $describe" }.pointerInput(n) {
                    detectTapGestures { o -> val x0 = gutterPx(tm, small, density); if (n > 0 && o.x >= x0) pick(((o.x - x0) / ((size.width - x0) / n)).toInt().coerceIn(0, n - 1)) }
                },
            ) {
                if (all.isEmpty() || n == 0) return@Canvas
                val textH = tm.measure("0", small).size.height.toFloat()
                var lo = if (lane.bars) 0f else all.min(); var hi = all.max()
                if (hi - lo < 1e-3f) hi = lo + 1f
                val pad = (hi - lo) * 0.08f; hi += pad; if (!lane.bars) lo -= pad
                val x0 = gutterPx(tm, small, density); val x1 = size.width
                val top = 5.dp.toPx(); val bottom = size.height - 5.dp.toPx() - if (foot) 18.dp.toPx() else 0f
                fun y(v: Float) = bottom - (v - lo) / (hi - lo) * (bottom - top)
                val w = (x1 - x0) / n
                // the unit stands with the lane's figures above, so the scale has numbers only
                yAxis(tm, niceTicks(lo, hi, if (lane.low != null) 4 else 3, if (lane.kind == Kind.TEMP) doubleArrayOf(1.0, 2.0, 5.0) else doubleArrayOf(1.0, 2.0, 2.5, 5.0)), ::y, small, x0, x1, colors.grid)
                if (usual.isNotEmpty()) for (b in listOfNotNull(d, dl)) {
                    drawRect(lane.color.copy(alpha = 0.10f), Offset(x0, y(shown(b.p75))), Size(x1 - x0, y(shown(b.p25)) - y(shown(b.p75))))
                    drawLine(lane.color.copy(alpha = 0.45f), Offset(x0, y(shown(b.p50))), Offset(x1, y(shown(b.p50))), 1.dp.toPx())
                }
                selected?.takeIf { it in 0 until n }?.let { drawRect(scheme.onSurface.copy(alpha = 0.12f), Offset(x0 + it * w, 0f), Size(w, size.height - if (foot) 16.dp.toPx() else 0f)) }
                for (i in 0 until n) {
                    val cx = x0 + (i + 0.5f) * w; val on = i == selected
                    val v = lane.value[i]; if (v.isNaN()) continue
                    val bw = (w * 0.62f).coerceIn(1.5.dp.toPx(), 16.dp.toPx())
                    val low = lane.low?.get(i)
                    if (low != null && !low.isNaN()) {
                        val a = lane.least?.get(i) ?: Float.NaN; val b = lane.most?.get(i) ?: Float.NaN
                        if (!a.isNaN() && !b.isNaN()) drawLine(colors.muted.copy(alpha = if (on) 1f else 0.6f), Offset(cx, y(shown(b))), Offset(cx, y(shown(a))), 1.2.dp.toPx(), StrokeCap.Round)
                        drawRoundRect(lane.color.copy(alpha = if (on) 1f else 0.82f), Offset(cx - bw / 2, y(shown(v))), Size(bw, (y(shown(low)) - y(shown(v))).coerceAtLeast(2f)), CornerRadius(minOf(bw / 2, 3.dp.toPx())))
                    } else if (lane.bars) {
                        // nothing that year is a year with nothing: a mark on the line, never a gap (a gap is a year not known)
                        drawRoundRect(lane.color.copy(alpha = if (on) 1f else 0.82f), Offset(cx - bw / 2, y(shown(v))), Size(bw, (bottom - y(shown(v))).coerceAtLeast(1.5.dp.toPx())), CornerRadius(minOf(bw / 3, 3.dp.toPx())))
                    } else {
                        val r = (w * 0.3f).coerceIn(2.dp.toPx(), 4.dp.toPx())
                        if (on) drawCircle(scheme.onSurface, r + 2.dp.toPx(), Offset(cx, y(shown(v))), style = Stroke(1.5.dp.toPx()))
                        drawCircle(lane.color, r, Offset(cx, y(shown(v))))
                    }
                }
                lane.trend?.let { t ->
                    val have = lane.value.indices.filter { !lane.value[it].isNaN() }
                    val f = com.eumeter.euweather.core.fit(FloatArray(have.size) { have[it].toFloat() }, FloatArray(have.size) { shown(lane.value[have[it]]) }) ?: return@let
                    fun at(i: Int) = Offset(x0 + (i + 0.5f) * w, y((f.intercept + f.slope * i).coerceIn(lo, hi)))
                    if (t.holds) drawLine(colors.text, at(have.first()), at(have.last()), 2.dp.toPx(), StrokeCap.Round)
                    else drawLine(colors.text.copy(alpha = 0.38f), at(have.first()), at(have.last()), 1.2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())))
                }
                if (foot) {
                    var end = -1f
                    for (i in names.indices) {
                        if (names[i].isEmpty()) continue
                        val lw = tm.measure(names[i], small, maxLines = 1).size.width
                        val s = (x0 + (i + 0.5f) * w - lw / 2f).coerceIn(x0, maxOf(x0, x1 - lw))
                        if (s < end + 6.dp.toPx()) continue
                        label(tm, names[i], s, size.height - textH, small); end = s + lw
                    }
                }
            }
        }
    }
}

// ── A window of the year, year by year ──

/** The lanes of a window: what each year's days were. With [more], the counts and the extremes as well. */
@Composable
internal fun windowLanes(s: VisitStats, more: Boolean = false): List<Lane> {
    val c = graphColors()
    val y = s.years
    fun a(of: (WindowYear) -> Float) = FloatArray(y.size) { of(y[it]) }
    fun count(of: (WindowYear) -> Int) = a { of(it).let { n -> if (n < 0) Float.NaN else n.toFloat() } }
    fun lane(t: String, k: Kind, m: Measure, bars: Boolean, of: (WindowYear) -> Float) = Lane(t, k, measureColor(m, c), a(of), bars, trend = windowTrend(y, of)).takeIf { l -> l.value.any { !it.isNaN() } }
    fun counted(t: String, m: Measure, of: (WindowYear) -> Int) = lane(t, Kind.COUNT, m, true) { of(it).let { n -> if (n < 0) Float.NaN else n.toFloat() } }
    val snows = s.hasSnow && y.any { it.snowDays > 0 }
    return if (!more) listOfNotNull(
        Lane("Temperature", Kind.TEMP, c.warmA, a { it.high }, false, a { it.low }, a { it.coldest }, a { it.hottest }, windowTrend(y) { it.mean }),
        lane("Rain", Kind.RAIN, Measure.RAIN, true) { it.rain },
        if (snows) lane("Snow", Kind.SNOW, Measure.SNOW, true) { it.snow } else null,
        lane("Sunshine a day", Kind.HOURS, Measure.SUN, true) { it.sun },
        lane("Strongest gust", Kind.WIND, Measure.GUST, false) { it.gust } ?: lane("Day's strongest wind", Kind.WIND, Measure.WIND, false) { it.wind },
    ) else listOfNotNull(
        lane("By day", Kind.TEMP, Measure.HIGH, false) { it.high }, lane("By night", Kind.TEMP, Measure.LOW, false) { it.low },
        lane("Hottest day", Kind.TEMP, Measure.HIGH, false) { it.hottest }, lane("Coldest night", Kind.TEMP, Measure.LOW, false) { it.coldest },
        lane("Rain", Kind.RAIN, Measure.RAIN, true) { it.rain }, counted("Rain days", Measure.RAIN) { it.rainDays },
        if (snows) lane("Snow", Kind.SNOW, Measure.SNOW, true) { it.snow } else null, if (snows) counted("Snow days", Measure.SNOW) { it.snowDays } else null,
        lane("Sunshine a day", Kind.HOURS, Measure.SUN, true) { it.sun }, lane("Day's strongest wind", Kind.WIND, Measure.WIND, false) { it.wind },
    )
}

/** One year's figures, each with its name: what the lanes show at a touch, and the rest of that year. */
internal fun yearFigures(y: WindowYear, units: Units): List<Triple<String, String, String>> {
    fun f(k: Kind, v: Float) = units.figure(k, v)
    fun on(d: java.time.LocalDate?) = d?.let { EuDate.date(it) }.orEmpty()
    return listOfNotNull(
        Triple("By day", f(Kind.TEMP, y.high), ""), Triple("By night", f(Kind.TEMP, y.low), ""),
        Triple("Hottest", f(Kind.TEMP, y.hottest), on(y.hottestOn)), Triple("Coldest", f(Kind.TEMP, y.coldest), on(y.coldestOn)),
        Triple("Rain", f(Kind.RAIN, y.rain), "${y.rainDays} of ${daysSaid(y.days)}"),
        y.heaviestOn?.takeIf { y.heaviest > 0f }?.let { Triple("Wettest day", f(Kind.RAIN, y.heaviest), on(it)) },
        if (y.snowDays >= 0) Triple("Snow", f(Kind.SNOW, y.snow), "${y.snowDays} of ${daysSaid(y.days)}") else null,
        y.snowiestOn?.let { Triple("Snowiest day", f(Kind.SNOW, y.snowiest), on(it)) },
        if (!y.sun.isNaN()) Triple("Sun a day", f(Kind.HOURS, y.sun), "") else null,
        if (!y.gust.isNaN()) Triple("Strongest gust", f(Kind.WIND, y.gust), "") else null,
        if (y.known < y.days) Triple("Days known", "${y.known} of ${y.days}", "") else null,
    )
}

/** The years that stand out: which, and the figure it stands out by. */
private fun standouts(s: VisitStats, units: Units): List<Pair<String, WindowYear>> {
    val y = s.years
    fun best(word: String, k: Kind, high: Boolean, of: (WindowYear) -> Float): Pair<String, WindowYear>? =
        y.filter { !of(it).isNaN() }.let { h -> if (high) h.maxByOrNull(of) else h.minByOrNull(of) }?.let { "$word ${it.label} · ${units.figure(k, of(it))}" to it }
    return listOfNotNull(
        best("Warmest", Kind.TEMP, true) { it.mean }, best("Coldest", Kind.TEMP, false) { it.mean },
        if (y.any { it.snowDays > 0 }) best("Snowiest", Kind.SNOW, true) { it.snow } else null,
        best("Wettest", Kind.RAIN, true) { it.rain }, best("Driest", Kind.RAIN, false) { it.rain },
        best("Sunniest", Kind.HOURS, true) { it.sun }, best("Windiest gust", Kind.WIND, true) { it.gust },
    )
}

/**
 * A SEASON (OR ANY WINDOW) AS ITS YEARS, each one thing: every winter's temperature, rain, snow, sun and wind, one
 * under the other, with the ones that stand out a tap away and the trend where there is one (Jim, 2027-01-01: "people
 * know what months winter is, that's not the point of a filter view").
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun WindowYears(s: VisitStats, units: Units, picked: Int?, onPick: (Int?) -> Unit, describe: String) {
    if (s.years.isEmpty()) return
    ChipRow { for ((word, y) in standouts(s, units)) FilterChip(selected = picked == y.year, onClick = { onPick(y.year.takeIf { it != picked }) }, label = { EuLabel(word) }) }
    val at = s.years.indexOfFirst { it.year == picked }.takeIf { it >= 0 }
    LanesPlot(s.years.map { if (it.year % 5 == 0) it.label else "" }, windowLanes(s), at, { i -> onPick(s.years[i].year.takeIf { it != picked }) }, units, "$describe, ${s.years.first().label} to ${s.years.last().label}. Tap a year.")
    if (s.hasSnow && s.years.none { it.snowDays > 0 }) Figures(listOf(Triple("Snow", "none", "in ${s.years.size} years")))
    if (at != null) {
        Text(s.years[at].label, Modifier.padding(start = 8.dp, top = 8.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
        Figures(yearFigures(s.years[at], units), Modifier.padding(bottom = 4.dp))
    } else Note("Tap a year for its figures. Temperature runs from night to day, thin to the coldest and the hottest. Band: the middle half of the years. A whole line is a trend the years bear out, a broken one is not.")
}

/** The days lived through (core/History.kt), drawn: each from its coldest to its warmest hour, its rain, its cloud. */
@Composable
internal fun LivedDays(days: List<com.eumeter.euweather.core.History.DayLived>, units: Units) {
    val c = graphColors()
    val locale = remember { Locale.getDefault() }
    var at by remember(days.size) { mutableStateOf<Int?>(null) }
    fun a(of: (com.eumeter.euweather.core.History.DayLived) -> Float) = FloatArray(days.size) { of(days[it]) }
    LanesPlot(days.mapIndexed { i, d -> if (i == 0 || d.date.dayOfMonth == 1) "${d.date.dayOfMonth} ${d.date.month.getDisplayName(java.time.format.TextStyle.SHORT, locale)}" else if (d.date.dayOfMonth % 5 == 0) "${d.date.dayOfMonth}" else "" }, listOfNotNull(
        Lane("Temperature", Kind.TEMP, c.warmA, a { it.max }, false, a { it.min }), Lane("Rain", Kind.RAIN, c.rain, a { it.rain }),
        Lane("Sky covered by cloud", Kind.PERCENT, measureColor(Measure.CLOUD, c), a { it.cloud }, false).takeIf { l -> l.value.any { !it.isNaN() } },
    ), at, { i -> at = i.takeIf { it != at } }, units, "Day by day. Tap a day.")
    val d = at?.let { days.getOrNull(it) }
    if (d == null) Note("Tap a day for its figures.")
    else Figures(listOfNotNull(
        Triple("${d.date.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, locale)} ${EuDate.date(d.date)}", "${units.temp(d.min)} to ${units.temp(d.max)}", ""),
        Triple("Rain", units.rainTotal(d.rain), ""), if (d.cloud.isNaN()) null else Triple("Cloud", "${d.cloud.roundToInt()}%", ""),
        if (d.hours < 24) Triple("Hours kept", "${d.hours} of 24", "") else null,
    ))
}
