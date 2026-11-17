package com.eumeter.euweather.core

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * THE Y AXIS, for every graph in the app (Jim, 2026-11-17: "explicit y
 * axis … on EVERY graph"): round values, a handful of them, each a labelled
 * line across the plot, the unit named once at the top of the scale.
 */

/** The room every graph leaves at its left for the scale's figures. */
val AXIS_GUTTER = 34.dp

/**
 * Round tick values inside [lo]..[hi]: steps of 1, 2, 2.5 or 5 times a power
 * of ten ([steps]; temperatures leave 2.5 out), the finest that gives no
 * more than [most] ticks. Empty when the range is empty or unknown.
 */
fun niceTicks(lo: Float, hi: Float, most: Int = 5, steps: DoubleArray = doubleArrayOf(1.0, 2.0, 2.5, 5.0)): List<Float> {
    if (lo.isNaN() || hi.isNaN() || hi <= lo || most < 1) return emptyList()
    val span = (hi - lo).toDouble()
    val exp = floor(log10(span / most))
    for (e in exp.toInt()..exp.toInt() + 2) for (m in steps) {
        val step = m * 10.0.pow(e)
        val first = ceil(lo / step - 1e-6) * step
        val n = floor((hi - first) / step + 1e-6).toInt() + 1
        if (n in 1..most) return List(n) { (first + it * step).toFloat().let { v -> if (abs(v) < step * 1e-4) 0f else v } }
    }
    return emptyList()
}

/** A scale figure, bare: "12", "2.5", "−3" — the unit is said once beside the scale, not on every tick. */
fun axisNumber(v: Float): String {
    if (v.isNaN()) return "–"
    val r = (v * 10).roundToInt() / 10f
    val s = if (abs(r - r.roundToInt()) < 0.05f) "${abs(r).roundToInt()}" else String.format(Locale.ROOT, "%.1f", abs(r))
    return if (r < 0f && s != "0") "−$s" else s
}

/**
 * Text at ([x], [y]); [align] 0 = starts there, 0.5 = centred, 1 = ends
 * there. Always kept inside the canvas: measured first and drawn from the
 * layout — drawText's measuring overload throws when asked to place text
 * past the right edge.
 */
internal fun DrawScope.label(tm: TextMeasurer, s: String, x: Float, y: Float, style: TextStyle, align: Float = 0f) {
    if (s.isEmpty()) return
    val l = tm.measure(s, style, maxLines = 1)
    val px = (x - l.size.width * align).coerceIn(0f, max(0f, size.width - l.size.width))
    drawText(l, topLeft = Offset(px, y.coerceIn(0f, max(0f, size.height - l.size.height))))
}

/**
 * A labelled scale: for each of [ticks] (in the DRAWN unit) a faint line
 * from [x0] to [x1] at [y] of it, and its figure in the gutter — left of
 * [x0], or right of [x1] when [right]. [unit] is written once, above the
 * top figure. Pass [grid] = null for figures and a short mark only (a second
 * scale on the same plot must not rule a second set of lines across it).
 */
internal fun DrawScope.yAxis(
    tm: TextMeasurer, ticks: List<Float>, y: (Float) -> Float, style: TextStyle, x0: Float, x1: Float,
    grid: Color?, unit: String = "", right: Boolean = false, unitY: Float? = null, say: (Float) -> String = ::axisNumber,
) {
    val gap = 4.dp.toPx()
    var top = Float.MAX_VALUE
    for (t in ticks) {
        val py = y(t)
        if (grid != null) drawLine(grid, Offset(x0, py), Offset(x1, py), 1.dp.toPx())
        else drawLine(style.color.copy(alpha = 0.5f), Offset(if (right) x1 else x0 - 3.dp.toPx(), py), Offset(if (right) x1 + 3.dp.toPx() else x0, py), 1.dp.toPx())
        val l = tm.measure(say(t), style, maxLines = 1)
        val ly = (py - l.size.height / 2f).coerceIn(0f, max(0f, size.height - l.size.height))
        drawText(l, topLeft = Offset(if (right) (x1 + gap).coerceAtMost(max(0f, size.width - l.size.width)) else (x0 - gap - l.size.width).coerceAtLeast(0f), ly))
        top = minOf(top, ly)
    }
    if (unit.isNotEmpty()) {
        val l = tm.measure(unit, style, maxLines = 1)
        val uy = unitY ?: (if (top == Float.MAX_VALUE) 0f else top - l.size.height)
        drawText(l, topLeft = Offset(if (right) (x1 + gap).coerceAtMost(max(0f, size.width - l.size.width)) else (x0 - gap - l.size.width).coerceAtLeast(0f), uy.coerceAtLeast(0f)))
    }
}
