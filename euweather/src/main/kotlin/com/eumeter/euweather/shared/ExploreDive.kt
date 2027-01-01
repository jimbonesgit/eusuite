package com.eumeter.euweather

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.euweather.core.unitAfter
import com.eumeter.euweather.core.ByYear
import com.eumeter.euweather.core.DayTable
import com.eumeter.euweather.core.Deep
import com.eumeter.euweather.core.Gather
import com.eumeter.euweather.core.Glyph
import com.eumeter.euweather.core.Kind
import com.eumeter.euweather.core.MIN_FOR_QUARTILES
import com.eumeter.euweather.core.MIN_FOR_UNUSUAL
import com.eumeter.euweather.core.OpenMeteo
import com.eumeter.euweather.core.Place
import com.eumeter.euweather.core.YearSpread
import com.eumeter.euweather.core.TableCell
import com.eumeter.euweather.core.TableCol
import com.eumeter.euweather.core.Units
import com.eumeter.euweather.core.byYear
import com.eumeter.euweather.core.dayBand
import com.eumeter.euweather.core.deepsOf
import com.eumeter.euweather.core.label
import com.eumeter.euweather.core.monthDays
import com.eumeter.euweather.core.niceTicks
import com.eumeter.euweather.core.often
import com.eumeter.euweather.core.rankIn
import com.eumeter.euweather.core.say
import com.eumeter.euweather.core.show
import com.eumeter.euweather.core.unitOf
import com.eumeter.euweather.core.yAxis
import com.eumeter.euweather.core.yearCourse
import com.eumeter.look.EuLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt
import com.eumeter.look.EuShapes

/*
 * GOING DOWN FROM A PICTURE (Jim, 2026-12-21: "the quick visuals like month circle etc can be interactive like tap
 * them again for details and get ranges sds more spread info than point estimates … any interesting thing you see can
 * dive further in, it's all like a bunch of rabbit holes but doesn't overwhelm too much info at once ever").
 *
 * Explore's first level stays as it is. A picture pressed again opens ONE panel in place, and in that panel every
 * thing drawn is a way further down, one step at a time:
 *
 *   a month            → its figures, each as a spread over the years        ([Stop.Month])
 *   a figure           → every year's value, the range, middle half, sd      ([Stop.Years])
 *   a year             → that month's days against the same days of all years ([Stop.Days])
 *   the whole year     → its twelve months, each against its own spread       ([Stop.Course])
 *   a figure's days    → how often each value came                            ([Stop.Often])
 *   a subject's picture→ the twelve months as spreads                         ([Stop.Months])
 *
 * The way back is the trail at the top (every stop passed is a word to press), Back, and the fold's own arrow, which
 * closes it. The workings are core/YearSpread.kt; nothing is fetched here: the days are the ones Explore already has.
 */

/** One stop on the way down. [code] is how it is kept across a rotation or leaving and returning. */
internal sealed class Stop {
    abstract val code: String
    data class Months(val deep: Deep) : Stop() { override val code get() = "months:${deep.id}" }
    data class Month(val month: Int) : Stop() { override val code get() = "month:$month" }
    data class Years(val month: Int, val deep: Deep) : Stop() { override val code get() = "years:$month:${deep.id}" }
    data class Often(val month: Int, val deep: Deep) : Stop() { override val code get() = "often:$month:${deep.id}" }
    data class Days(val month: Int, val deep: Deep, val year: Int) : Stop() { override val code get() = "days:$month:${deep.id}:$year" }
    data class Course(val deep: Deep, val year: Int) : Stop() { override val code get() = "course:${deep.id}:$year" }

    companion object {
        fun of(code: String): Stop? {
            val p = code.split(":")
            fun deep(i: Int) = p.getOrNull(i)?.let { Deep.of(it) }
            fun int(i: Int) = p.getOrNull(i)?.toIntOrNull()
            return when (p[0]) {
                "months" -> deep(1)?.let { Months(it) }
                "month" -> int(1)?.takeIf { it in 0..12 }?.let { Month(it) }
                "years" -> int(1)?.takeIf { it in 0..12 }?.let { m -> deep(2)?.let { Years(m, it) } }
                "often" -> int(1)?.takeIf { it in 0..12 }?.let { m -> deep(2)?.let { Often(m, it) } }
                "days" -> int(1)?.takeIf { it in 1..12 }?.let { m -> deep(2)?.let { d -> int(3)?.let { Days(m, d, it) } } }
                "course" -> deep(1)?.let { d -> int(2)?.let { Course(d, it) } }
                else -> null
            }
        }
    }
}

/** Where a dive stands: at which place, and the stops gone down so far (the last is the one shown). */
internal data class Dive(val place: String, val stops: List<Stop>) {
    val code: String get() = place + "|" + stops.joinToString("/") { it.code }
    /** One further down; a stop already passed is gone back to, so the trail never grows round in circles. */
    fun down(s: Stop): Dive = stops.indexOf(s).let { i -> if (i >= 0) copy(stops = stops.take(i + 1)) else copy(stops = stops + s) }
    /** Sideways: the stop shown becomes [s] (another figure of the same thing). */
    fun swap(s: Stop): Dive = copy(stops = stops.dropLast(1) + s)
    fun up(): Dive? = if (stops.size > 1) copy(stops = stops.dropLast(1)) else null

    companion object {
        fun of(code: String?): Dive? {
            val parts = code?.split("|") ?: return null
            if (parts.size != 2) return null
            val stops = parts[1].split("/").mapNotNull { Stop.of(it) }
            return if (stops.isEmpty()) null else Dive(parts[0], stops)
        }
    }
}

/** A figure with its unit, as read in a sentence: "24.1°", "63 mm", "4.3 days". */
internal fun Units.figure(kind: Kind, v: Float): String =
    if (v.isNaN()) "unknown" else if (kind == Kind.TEMP || kind == Kind.TEMP_DIFF) "${say(kind, v)}°" else say(kind, v).let { "$it ${unitAfter(kind, it)}" }

private fun monthName(m: Int, locale: Locale, style: TextStyle = TextStyle.FULL_STANDALONE) = if (m == 0) "The whole year" else Month.of(m).getDisplayName(style, locale)

/** A stop in a word or two, for the trail. */
private fun Stop.word(locale: Locale): String = when (this) {
    is Stop.Months -> "${deep.title}, by month"
    is Stop.Month -> monthName(month, locale)
    is Stop.Years -> if (month == 0) "${deep.title}, each year" else deep.title
    is Stop.Often -> "How often"
    is Stop.Days -> "$year"
    is Stop.Course -> "All of $year"
}

/** The colour a figure is drawn in. */
@Composable
internal fun deepColor(d: Deep): Color {
    val c = graphColors()
    return when (d) {
        Deep.HIGH, Deep.HOTTEST -> c.warmA
        Deep.MEAN -> c.warmB
        Deep.LOW, Deep.COLDEST, Deep.FROST_DAYS -> measureColor(com.eumeter.euweather.core.Measure.LOW, c)
        Deep.RAIN, Deep.WET_DAYS -> c.rain
        Deep.SNOW, Deep.SNOW_DAYS -> measureColor(com.eumeter.euweather.core.Measure.SNOW, c)
        Deep.SUN -> measureColor(com.eumeter.euweather.core.Measure.SUN, c)
        Deep.WIND -> measureColor(com.eumeter.euweather.core.Measure.WIND, c)
    }
}

/** One column of a [SlotChart]: a value (a dot, or a bar), and behind it the spread it is set against. */
internal class Slot(val label: String, val value: Float = Float.NaN, val lo: Float = Float.NaN, val q1: Float = Float.NaN, val mid: Float = Float.NaN, val q3: Float = Float.NaN, val hi: Float = Float.NaN)

/**
 * THE ONE DRAWING OF THE DIVE: columns side by side (years, months, days, bars of a histogram), each a value and, where
 * there is one, the spread behind it as a whisker (lowest to highest) and a box (the middle half) with the median
 * across. [band] rules the same three (q1, median, q3) across the whole drawing. A tap picks a column ([onSelect]).
 * The scale is explicit, in the person's units, as on every graph here.
 */
@Composable
internal fun SlotChart(
    slots: List<Slot>, selected: Int?, onSelect: (Int) -> Unit, kind: Kind, units: Units, color: Color, describe: String,
    modifier: Modifier = Modifier, bars: Boolean = false, band: Triple<Float, Float, Float>? = null, plain: Boolean = false,
) {
    val colors = graphColors()
    val scheme = MaterialTheme.colorScheme
    val tm = rememberTextMeasurer(64)
    val small = MaterialTheme.typography.labelSmall.copy(color = colors.muted)
    val pick by rememberUpdatedState(onSelect); val count by rememberUpdatedState(slots.size)
    fun shown(v: Float) = if (plain || v.isNaN()) v else units.show(kind, v)
    val all = slots.flatMap { listOf(it.value, it.lo, it.q1, it.mid, it.q3, it.hi) }.plus(band?.toList().orEmpty()).filter { !it.isNaN() }.map { shown(it) }
    Canvas(
        modifier.fillMaxWidth().height(190.dp).semantics { contentDescription = describe }.pointerInput(Unit) {
            detectTapGestures { o ->
                val x0 = gutterPx(tm, small, this.density)
                if (count > 0 && o.x >= x0) pick(((o.x - x0) / ((size.width - x0) / count)).toInt().coerceIn(0, count - 1))
            }
        },
    ) {
        if (all.isEmpty() || slots.isEmpty()) return@Canvas
        var lo = all.min(); var hi = all.max()
        if (bars) lo = minOf(0f, lo)
        if (hi - lo < 1e-3f) { hi += 1f; if (!bars) lo -= 1f }
        val pad = (hi - lo) * 0.07f; hi += pad; if (!bars) lo -= pad
        val x0 = gutterPx(tm, small, density); val x1 = size.width
        val textH = tm.measure("0", small).size.height.toFloat()
        val top = textH * 1.5f; val bottom = size.height - textH - 6.dp.toPx()
        fun y(v: Float) = bottom - (v - lo) / (hi - lo) * (bottom - top)
        val unit = if (plain) "" else if (kind == Kind.TEMP || kind == Kind.TEMP_DIFF) "°" + units.unitOf(kind).removePrefix("°") else units.unitOf(kind)
        yAxis(tm, niceTicks(lo, hi, 5, if (kind == Kind.TEMP) doubleArrayOf(1.0, 2.0, 5.0) else doubleArrayOf(1.0, 2.0, 2.5, 5.0)), ::y, small, x0, x1, colors.grid, unit, unitY = 0f)
        val w = (x1 - x0) / slots.size
        band?.let { (a, m, b) ->
            if (!a.isNaN() && !b.isNaN()) drawRect(color.copy(alpha = 0.14f), Offset(x0, y(shown(b))), Size(x1 - x0, y(shown(a)) - y(shown(b))))
            if (!m.isNaN()) drawLine(color.copy(alpha = 0.55f), Offset(x0, y(shown(m))), Offset(x1, y(shown(m))), 1.2.dp.toPx())
        }
        selected?.takeIf { it in slots.indices }?.let { drawRect(scheme.onSurface.copy(alpha = 0.09f), Offset(x0 + it * w, top - textH * 0.3f), Size(w, bottom - top + textH * 0.3f)) }
        // labels along the foot: as many as fit without touching, the picked one always
        var lastEnd = -1f
        val every = slots.indices.filter { slots[it].label.isNotEmpty() }
        for (i in every) {
            val l = tm.measure(slots[i].label, small, maxLines = 1)
            val cx = x0 + (i + 0.5f) * w; val start = (cx - l.size.width / 2f).coerceIn(x0, maxOf(x0, x1 - l.size.width))
            if (start < lastEnd + 4.dp.toPx()) continue
            label(tm, slots[i].label, start, bottom + 4.dp.toPx(), if (i == selected) small.copy(color = scheme.onSurface) else small)
            lastEnd = start + l.size.width
        }
        for ((i, s) in slots.withIndex()) {
            val cx = x0 + (i + 0.5f) * w; val on = i == selected
            if (!s.lo.isNaN() && !s.hi.isNaN()) drawLine(colors.muted.copy(alpha = 0.55f), Offset(cx, y(shown(s.hi))), Offset(cx, y(shown(s.lo))), 1.2.dp.toPx())
            if (!s.q1.isNaN() && !s.q3.isNaN()) {
                val bw = (w * 0.62f).coerceAtMost(22.dp.toPx())
                drawRoundRect(color.copy(alpha = if (s.value.isNaN()) (if (on) 0.95f else 0.7f) else 0.28f), Offset(cx - bw / 2, y(shown(s.q3))), Size(bw, (y(shown(s.q1)) - y(shown(s.q3))).coerceAtLeast(1.5f)), CornerRadius(2.dp.toPx()))
                if (!s.mid.isNaN()) drawLine(if (s.value.isNaN()) scheme.background else color.copy(alpha = 0.7f), Offset(cx - bw / 2, y(shown(s.mid))), Offset(cx + bw / 2, y(shown(s.mid))), 1.6.dp.toPx())
            }
            if (!s.value.isNaN()) {
                val v = shown(s.value)
                if (bars) { val bw = (w * 0.78f).coerceAtLeast(1.5f); drawRoundRect(color.copy(alpha = if (on) 1f else 0.78f), Offset(cx - bw / 2, y(v)), Size(bw, (bottom - y(v)).coerceAtLeast(1f)), CornerRadius(minOf(bw * 0.2f, 3.dp.toPx()))) }
                else {
                    val r = (w * 0.3f).coerceIn(2.2.dp.toPx(), 4.5.dp.toPx())
                    if (on) drawCircle(scheme.onSurface, r + 2.dp.toPx(), Offset(cx, y(v)), style = Stroke(1.5.dp.toPx()))
                    drawCircle(color, r, Offset(cx, y(v)))
                }
            }
        }
    }
}

internal fun gutterPx(tm: androidx.compose.ui.text.TextMeasurer, style: androidx.compose.ui.text.TextStyle, density: Float): Float = tm.measure("−88.8", style).size.width + 8f * density

/** A spread as one line to look at: lowest to highest, the middle half as a box, the median across it, each end with its figure under it; on the scale [from]..[to]. */
@Composable
internal fun SpreadStrip(s: YearSpread, from: Float, to: Float, color: Color, kind: Kind, units: Units, modifier: Modifier = Modifier) {
    val tm = androidx.compose.ui.text.rememberTextMeasurer(32)
    val small = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val strong = small.copy(color = MaterialTheme.colorScheme.onSurface)
    val said = "${if (s.hasQuartiles) "middle half ${units.figure(kind, s.q1)} to ${units.figure(kind, s.q3)}, " else ""}${units.figure(kind, s.min.value)} in ${s.min.year} to ${units.figure(kind, s.max.value)} in ${s.max.year}"
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val ground = MaterialTheme.colorScheme.background
    val lineH = maxOf(16.dp, with(androidx.compose.ui.platform.LocalDensity.current) { tm.measure("0", small).size.height.toDp() })
    Canvas(modifier.fillMaxWidth().height(18.dp + lineH * (if (s.hasQuartiles) 2 else 1)).semantics { contentDescription = said }) {
        val span = (to - from).takeIf { it > 1e-4f } ?: 1f
        fun x(v: Float) = 4.dp.toPx() + (size.width - 8.dp.toPx()) * ((v - from) / span).coerceIn(0f, 1f)
        val cy = 8.dp.toPx()
        var y = 18.dp.toPx()
        if (s.hasQuartiles && s.q3 > s.q1) pairOf(tm, units.end(kind, s.q1), x(s.q1), units.end(kind, s.q3), x(s.q3), y, strong)
        if (s.hasQuartiles) y += lineH.toPx()
        pairOf(tm, "${units.end(kind, s.min.value)} · ${s.min.year}", x(s.min.value), "${units.end(kind, s.max.value)} · ${s.max.year}", x(s.max.value), y, small)
        drawLine(muted.copy(alpha = 0.6f), Offset(x(s.min.value), cy), Offset(x(s.max.value), cy), 1.6.dp.toPx(), StrokeCap.Round)
        for (e in listOf(s.min.value, s.max.value)) drawLine(muted.copy(alpha = 0.6f), Offset(x(e), cy - 4.dp.toPx()), Offset(x(e), cy + 4.dp.toPx()), 1.6.dp.toPx(), StrokeCap.Round)
        if (s.hasQuartiles) drawRoundRect(color, Offset(x(s.q1), cy - 6.dp.toPx()), Size((x(s.q3) - x(s.q1)).coerceAtLeast(2.dp.toPx()), 12.dp.toPx()), CornerRadius(3.dp.toPx()))
        drawLine(if (s.hasQuartiles) ground else color, Offset(x(s.median), cy - 7.dp.toPx()), Offset(x(s.median), cy + 7.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
    }
}

/** A place in the dive: its name and its days. */
internal class DivePlace(val place: Place, val loaded: Loaded)

/**
 * THE PANEL: the trail, what this stop is, and its one drawing with what it rests on. [first]..[last] are the whole
 * years compared (Explore's thirty). [beside] are the other places being compared, drawn on the same scale where a
 * stop has room for them.
 */
@Composable
internal fun DivePanel(dive: Dive, onDive: (Dive?) -> Unit, at: DivePlace, beside: List<DivePlace>, units: Units, today: LocalDate, modifier: Modifier = Modifier, live: Boolean = true) {
    val scheme = MaterialTheme.colorScheme
    val locale = remember { Locale.getDefault() }
    val first = today.year - CLIMATE_YEARS; val last = today.year - 1
    val stop = dive.stops.last()
    BackHandler(enabled = live) { onDive(dive.up()) }
    Column(modifier.fillMaxWidth().padding(vertical = 6.dp).clip(EuShapes.Card).background(scheme.surfaceVariant.copy(alpha = 0.32f)).animateContentSize().padding(bottom = 10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Glyph.BACK, if (dive.stops.size > 1) "Back one step" else "Close", { onDive(dive.up()) })
            // the stop one is at is the last word: the trail is kept scrolled to its end, the stops passed a swipe to the left
            val trail = rememberScrollState()
            androidx.compose.runtime.LaunchedEffect(dive.code, trail.maxValue) { trail.scrollTo(trail.maxValue) }
            Row(Modifier.weight(1f).horizontalScroll(trail), verticalAlignment = Alignment.CenterVertically) {
                for ((i, s) in dive.stops.withIndex()) {
                    if (i > 0) Text("›", Modifier.padding(horizontal = 2.dp), color = scheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
                    val here = i == dive.stops.lastIndex
                    Text(s.word(locale), Modifier.clip(EuShapes.Small).clickable(enabled = !here, role = Role.Button) { onDive(dive.copy(stops = dive.stops.take(i + 1))) }.padding(horizontal = 6.dp, vertical = 10.dp),
                        style = MaterialTheme.typography.labelLarge, color = if (here) scheme.onSurface else scheme.primary, maxLines = 1)
                }
            }
            IconBtn(Glyph.UP, "Close", { onDive(null) })
        }
        val go: (Stop) -> Unit = { onDive(dive.down(it)) }
        androidx.compose.runtime.key(stop.code, at.place.key) {
            when (stop) {
                is Stop.Month -> MonthStop(stop, at, beside, units, first, last, locale, go)
                is Stop.Months -> MonthsStop(stop, at, units, first, last, locale, go) { onDive(dive.swap(it)) }
                is Stop.Years -> YearsStop(stop, at, units, first, last, locale, go)
                is Stop.Days -> DaysStop(stop, at, units, first, last, locale, go)
                is Stop.Course -> CourseStop(stop, at, units, first, last, locale, go)
                is Stop.Often -> OftenStop(stop, at, units, first, last, locale)
            }
        }
    }
}

@Composable
private fun Head(title: String, sub: String) {
    SelectionContainer {
        Column(Modifier.padding(horizontal = 14.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            if (sub.isNotBlank()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Sentences of figures, selectable, one to a line. */
@Composable
private fun Lines(lines: List<String>) {
    SelectionContainer {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            for (l in lines) if (l.isNotBlank()) Text(l, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

/** What is picked in a drawing, said in a sentence, with a step to either side and the ways further down. */
@Composable
private fun Picked(said: String, onStep: (Int) -> Unit, doors: List<Pair<String, () -> Unit>>) {
    Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.foundation.layout.Box(Modifier.weight(1f), propagateMinConstraints = true) { SelectionContainer { Text(said, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface) } }
        IconBtn(Glyph.LEFT, "The one before", { onStep(-1) }, size = 40.dp)
        IconBtn(Glyph.RIGHT, "The one after", { onStep(1) }, size = 40.dp)
    }
    Doors(doors)
}

/** The ways further down from here: tonal buttons in a row that scrolls. */
@Composable
private fun Doors(doors: List<Pair<String, () -> Unit>>) {
    if (doors.isEmpty()) return
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((word, act) in doors) FilledTonalButton(onClick = act) { EuLabel("$word ›") }
    }
}

/** Where the days came from, as every data view here ends. */
@Composable
private fun SourceFold(at: DivePlace, how: String) {
    val t = at.loaded.table
    Fold("Source", "Open-Meteo archive · ERA5 reanalysis", key = "dive-source", boxed = false) {
        Facts(
            listOf(
                "How it is worked out" to how,
                at.place.name to "Asked for ${coords(at.place.lat, at.place.lon)}; the archive's grid point is ${coords(t.gridLat, t.gridLon)}" + (if (t.elevation.isNaN()) "" else ", ${t.elevation.roundToInt()} m above sea level") + " · ${t.size} days, ${t.firstDate} to ${t.lastDate}",
            ) + at.loaded.sources.map { (what, url, fetched) -> what to "$url\nfetched ${stamp(fetched)}" } +
                listOf("What it is" to "ERA5 reanalysis via the Open-Meteo archive (${OpenMeteo.ATTRIBUTION}, CC BY 4.0): the weather of the model's grid square, worked back from every observation there was. Not a station's readings, so a record a station noted can lie beyond these."),
        )
    }
}

/** The spread every stop ends with, drawn: a dot a year, the middle half, the ends with their years; [year] is the one looked at. */
@Composable
private fun SpreadOf(s: YearSpread?, by: ByYear, d: Deep, units: Units, first: Int, last: Int, year: Int? = null, title: String = "All the years on one line") {
    val out = if (by.leftOut.isEmpty()) "" else "Left out, with under 90% of their days known: ${by.leftOut.joinToString(", ")}."
    fun f(v: Float) = units.figure(d.kind, v)
    if (s == null) { Lines(listOf(if (by.values.isEmpty()) "No year of $first to $last has enough days known." else "Only ${by.values.first().year} is known: ${f(by.values.first().value)}. One year is not a spread, so none is drawn.", out)); return }
    val dist = com.eumeter.euweather.core.dist(by.values.map { it.value }) ?: return
    val v = year?.let { by.of(it) }?.takeIf { !it.isNaN() }
    SpreadPlot(listOf(SpreadRow(title, d.kind, deepColor(d), dist, by.values.map { "${it.year}" to it.value }, "${s.min.year}", "${s.max.year}", mark = v, markWord = "$year")), units, Modifier.padding(horizontal = 6.dp), zero = d.kind != Kind.TEMP && d.kind != Kind.TEMP_DIFF)
    Figures(listOfNotNull(
        if (v != null) Triple("$year stands", "above ${rankIn(v, by.values)}", "of ${by.values.size} years") else null,
        Triple("Mean", f(s.mean), ""), if (s.hasQuartiles && d.sdMeans) Triple("Standard deviation", units.figure(d.diffKind, s.sd), "") else null,
        Triple("Years", "${s.n}", "${s.firstYear} to ${s.lastYear}"),
    ), Modifier.padding(horizontal = 6.dp))
    if (!s.hasQuartiles) Note("Too few years for a middle half (${s.n}; it takes $MIN_FOR_QUARTILES).")
    if (out.isNotEmpty()) Note(out)
}

/** A MONTH: each of its figures as a spread over the years, the compared places on one scale. A row opens that figure's years. */
@Composable
private fun MonthStop(stop: Stop.Month, at: DivePlace, beside: List<DivePlace>, units: Units, first: Int, last: Int, locale: Locale, go: (Stop) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    var more by rememberSaveable { mutableStateOf(false) }
    val places = listOf(at) + beside
    val made by produceState<Map<Deep, List<ByYear>>?>(null, stop, places.map { it.place.key }) {
        value = withContext(Dispatchers.Default) { deepsOf(at.loaded.table).associateWith { d -> places.map { byYear(it.loaded.table, d, stop.month, first, last) } } }
    }
    Head("${monthName(stop.month, locale)} in ${at.place.name}", "$first to $last, one figure a year. Each line: lowest to highest, the box the middle half of the years.")
    val m = made ?: return
    // the first figures: how warm, how much rain and, where any fell in this month, how much snow
    val snowy = m[Deep.SNOW]?.any { b -> b.values.any { it.value > 0f } } == true
    val heads = listOf(Deep.HIGH, Deep.LOW, Deep.RAIN, Deep.WET_DAYS) + if (snowy) listOf(Deep.SNOW, Deep.SNOW_DAYS) else emptyList()
    val shown = m.keys.toList().let { all -> if (more) all else all.filter { it in heads } }
    for (d in shown) {
        val rows = m.getValue(d); val spreads = rows.map { it.spread }
        val known = spreads.filterNotNull()
        val from = known.minOfOrNull { it.min.value } ?: 0f; val to = known.maxOfOrNull { it.max.value } ?: 1f
        Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { go(Stop.Years(stop.month, d)) }.padding(horizontal = 14.dp, vertical = 8.dp).semantics(mergeDescendants = true) {}) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(d.title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = scheme.onSurface)
                spreads.first()?.let { Text(units.figure(d.kind, it.median), style = MaterialTheme.typography.titleSmall, color = deepColor(d)) }
                com.eumeter.euweather.core.GlyphIcon(Glyph.RIGHT, scheme.onSurfaceVariant, Modifier.padding(start = 4.dp).width(18.dp).height(18.dp))
            }
            for ((i, p) in places.withIndex()) {
                val s = spreads[i]
                if (places.size > 1) Text(p.place.name, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (s != null) SpreadStrip(s, from, to, deepColor(d), d.kind, units)
                else Text(
                    rows[i].values.firstOrNull()?.let { "Only ${it.year} is known: ${units.figure(d.kind, it.value)}. No spread from one year." } ?: "Not enough days known.",
                    style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                )
            }
        }
    }
    if (!more && m.size > shown.size) TextButton(onClick = { more = true }, modifier = Modifier.padding(start = 6.dp)) { EuLabel("More figures") }
}

/** A SUBJECT'S TWELVE MONTHS, each a spread. A month picked can be opened year by year. */
@Composable
private fun MonthsStop(stop: Stop.Months, at: DivePlace, units: Units, first: Int, last: Int, locale: Locale, go: (Stop) -> Unit, swap: (Stop) -> Unit) {
    val d = stop.deep
    var picked by rememberSaveable { mutableStateOf(-1) }
    val made by produceState<List<ByYear>?>(null, stop) { value = withContext(Dispatchers.Default) { (1..12).map { byYear(at.loaded.table, d, it, first, last) } } }
    Head("${d.title} in ${at.place.name}, month by month", "$first to $last: ${d.about}. Whisker: lowest to highest year. Box: the middle half.")
    ChipRow(Modifier.padding(vertical = 4.dp)) { for (o in deepsOf(at.loaded.table)) FilterChip(selected = o == d, onClick = { if (o != d) swap(Stop.Months(o)) }, label = { EuLabel(o.title) }) }
    val m = made ?: return
    val spreads = m.map { it.spread }
    SlotChart(spreads.mapIndexed { i, s -> Slot(monthName(i + 1, locale, TextStyle.NARROW_STANDALONE), lo = s?.min?.value ?: Float.NaN, q1 = s?.q1 ?: Float.NaN, mid = s?.median ?: Float.NaN, q3 = s?.q3 ?: Float.NaN, hi = s?.max?.value ?: Float.NaN) },
        picked.takeIf { it >= 0 }, { picked = it }, d.kind, units, deepColor(d), "${d.title} month by month, each month's spread over the years. Tap a month.", Modifier.padding(horizontal = 6.dp))
    if (picked in 0..11) {
        val s = spreads[picked]; val name = monthName(picked + 1, locale)
        Picked(
            when {
                s == null -> "$name: not enough years known for a spread."
                s.hasQuartiles -> "$name: usually ${units.figure(d.kind, s.q1)} to ${units.figure(d.kind, s.q3)}; ${units.figure(d.kind, s.min.value)} (${s.min.year}) to ${units.figure(d.kind, s.max.value)} (${s.max.year}) over ${s.n} years."
                else -> "$name: ${units.figure(d.kind, s.min.value)} to ${units.figure(d.kind, s.max.value)} over ${s.n} years."
            },
            { picked = (picked + it + 12) % 12 },
            listOf("$name, year by year" to { go(Stop.Years(picked + 1, d)) }, "All of $name" to { go(Stop.Month(picked + 1)) }),
        )
    } else {
        Note("Tap a month for its figures.")
        Doors(listOf("The year as a whole, each year" to { go(Stop.Years(0, d)) }))
    }
    SourceFold(at, "${d.title}: ${d.about}, one figure for each month of each year; a month with under 90% of its days known is left out.")
}

/** A FIGURE, YEAR BY YEAR: every year's value over the middle half, and the spread said in full. A year picked opens its days. */
@Composable
private fun YearsStop(stop: Stop.Years, at: DivePlace, units: Units, first: Int, last: Int, locale: Locale, go: (Stop) -> Unit) {
    val d = stop.deep
    var picked by rememberSaveable { mutableStateOf(Int.MIN_VALUE) }
    val made by produceState<ByYear?>(null, stop) { value = withContext(Dispatchers.Default) { byYear(at.loaded.table, d, stop.month, first, last) } }
    val what = if (stop.month == 0) "over the whole year" else "in ${monthName(stop.month, locale)}"
    Head("${d.title} $what, ${at.place.name}", "${d.about.replace("the month's", if (stop.month == 0) "the year's" else "the month's").replace("the month", if (stop.month == 0) "the year" else "the month").replaceFirstChar { it.uppercase() }}. A dot a year; the band is the middle half, the line the median.")
    val by = made ?: return
    val s = by.spread
    val years = (first..last).toList()
    SlotChart(years.map { y -> Slot(if (y % 5 == 0) "$y" else "", by.of(y)) }, years.indexOf(picked).takeIf { it >= 0 }, { picked = years[it] }, d.kind, units, deepColor(d),
        "${d.title} $what, every year from $first to $last. Tap a year.", Modifier.padding(horizontal = 6.dp), band = s?.let { Triple(it.q1, it.median, it.q3) })
    fun doorsOf(y: Int) = listOfNotNull(
        if (stop.month != 0) "${monthName(stop.month, locale)} $y, day by day" to { go(Stop.Days(stop.month, d, y)) } else null,
        "All of $y, month by month" to { go(Stop.Course(d, y)) },
    )
    if (picked in first..last) {
        val v = by.of(picked)
        val said = if (v.isNaN()) "$picked: left out, under 90% of its days are known." else {
            val below = rankIn(v, by.values); val n = by.values.size
            val rank = when { n < 2 -> ""; below == n - 1 -> ", the highest of $n years"; below == 0 && by.values.count { it.value == v } == 1 -> ", the lowest of $n years"; else -> ", higher than in $below of the other ${n - 1} years" }
            "$picked: ${units.figure(d.kind, v)}$rank."
        }
        Picked(said, { step -> picked = (picked + step).coerceIn(first, last) }, if (v.isNaN()) emptyList() else doorsOf(picked))
    } else Note("Tap a year for its figure and its days.")
    SpreadOf(s, by, d, units, first, last, picked.takeIf { it in first..last && !by.of(it).isNaN() })
    if (s != null) {
        if (s.unusual.isNotEmpty()) {
            Text("Years that stand apart", Modifier.padding(start = 14.dp, top = 6.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            ChipRow(Modifier.padding(horizontal = 6.dp)) { for (u in s.unusual) FilterChip(selected = picked == u.year, onClick = { picked = u.year }, label = { EuLabel("${u.year} · ${units.figure(d.kind, u.value)}") }) }
            Note("Further from the middle half than one and a half times its width.")
        } else if (s.n >= MIN_FOR_UNUSUAL) Note("No year stands apart: none is further from the middle half than one and a half times its width.")
        else Note("Too few years to call one unusual (${s.n}; it takes $MIN_FOR_UNUSUAL).")
    }
    Doors(listOfNotNull("How often, day by day" to { go(Stop.Often(stop.month, d)) }, if (stop.month != 0) "${d.title}, every month" to { go(Stop.Months(d)) } else null))
    Fold("Every year's figure", "${by.values.size} years, to sort and copy", key = "dive-years", boxed = false) {
        val cols = listOf(TableCol("y", "Year", numeric = true), TableCol("v", d.title, units.unitOf(d.kind)))
        val rows = years.map { y -> val v = by.of(y); listOf(TableCell("$y", y.toDouble()), TableCell(if (v.isNaN()) "left out" else units.say(d.kind, v), if (v.isNaN()) Double.NaN else units.show(d.kind, v).toDouble())) }
        DataTable("dive-years-${d.id}", "${d.title} $what, ${at.place.name}", cols, rows, first = 64.dp,
            about = listOf("euweather · ${d.title} $what, ${at.place.name}, $first–$last · ${d.about} · ERA5 reanalysis via the Open-Meteo archive (${OpenMeteo.ATTRIBUTION}, CC BY 4.0)"))
    }
    SourceFold(at, "${d.title}: ${d.about}, one figure a year. A total or a count is the mean known day times the days there are; a year with under 90% of the days known is left out. Middle half: the 25th to the 75th percentile of the years' figures, straight-line between neighbours. Standard deviation: of the years' figures, n − 1.")
}

/** ONE MONTH OF ONE YEAR, day by day, each day against the same date in all the years. */
@Composable
private fun DaysStop(stop: Stop.Days, at: DivePlace, units: Units, first: Int, last: Int, locale: Locale, go: (Stop) -> Unit) {
    val d = stop.deep; val m = d.measure
    var picked by rememberSaveable { mutableStateOf(-1) }
    val made by produceState<Triple<FloatArray, List<com.eumeter.euweather.core.Dist?>, ByYear>?>(null, stop) {
        value = withContext(Dispatchers.Default) { Triple(monthDays(at.loaded.table, m, stop.month, stop.year), dayBand(at.loaded.table, m, stop.month, first, last), byYear(at.loaded.table, d, stop.month, first, last)) }
    }
    val name = monthName(stop.month, locale)
    Head("$name ${stop.year} in ${at.place.name}, day by day", "${m.title}: a dot a day. Behind each, that date in $first to $last: whisker lowest to highest, box the middle half.")
    val (days, band, by) = made ?: return
    SlotChart(days.indices.map { i -> val b = band.getOrNull(i); Slot(if (i == 0 || (i + 1) % 5 == 0) "${i + 1}" else "", days[i], b?.min ?: Float.NaN, b?.p25 ?: Float.NaN, b?.p50 ?: Float.NaN, b?.p75 ?: Float.NaN, b?.max ?: Float.NaN) },
        picked.takeIf { it >= 0 }, { picked = it }, m.kind, units, deepColor(d), "$name ${stop.year} day by day against the same dates of other years. Tap a day.", Modifier.padding(horizontal = 6.dp))
    if (picked in days.indices) {
        val b = band.getOrNull(picked)
        val date = com.eumeter.common.EuDate.date(stop.year, stop.month, picked + 1)
        val usual = if (b == null) "Too few years know this date for a spread." else "This date over ${b.n} years: ${units.figure(m.kind, b.min)} to ${units.figure(m.kind, b.max)}" + (if (b.n >= MIN_FOR_QUARTILES) ", middle half ${units.figure(m.kind, b.p25)} to ${units.figure(m.kind, b.p75)}." else ".")
        Picked("$date: ${units.figure(m.kind, days[picked])}. $usual", { picked = (picked + it).coerceIn(0, days.lastIndex) }, emptyList())
    } else Note("Tap a day for its figure against its date.")
    val v = by.of(stop.year)
    if (!v.isNaN()) SpreadOf(by.spread, by, d, units, first, last, stop.year, title = "The month among its years: ${d.title.lowercase(locale)}")
    Lines(listOf(
        if (v.isNaN()) "$name ${stop.year}: too few days known for the month's figure." else "",
        when (d.gather) { Gather.COUNT -> if (d == Deep.FROST_DAYS) "A frost day: the low below ${units.figure(Kind.TEMP, 0f)}." else if (d == Deep.SNOW_DAYS) "A snow day: any fresh snow." else "A wet day: 1 mm or more."; else -> "" },
    ))
    Doors(listOfNotNull(
        "All of ${stop.year}, month by month" to { go(Stop.Course(d, stop.year)) },
        if (stop.year > first) "$name ${stop.year - 1}" to { go(Stop.Days(stop.month, d, stop.year - 1)) } else null,
        if (stop.year < last) "$name ${stop.year + 1}" to { go(Stop.Days(stop.month, d, stop.year + 1)) } else null,
    ))
    Fold("Every day's figure", "${days.count { !it.isNaN() }} days, to sort and copy", key = "dive-days", boxed = false) {
        val u = units.unitOf(m.kind)
        val cols = listOf(TableCol("d", "Day", numeric = true), TableCol("v", m.short, u), TableCol("lo", "Lowest", u), TableCol("q1", "25%", u), TableCol("md", "Median", u), TableCol("q3", "75%", u), TableCol("hi", "Highest", u), TableCol("n", "Years", ""))
        fun c(x: Float?) = if (x == null || x.isNaN()) TableCell("–") else TableCell(units.say(m.kind, x), units.show(m.kind, x).toDouble())
        val rows = days.indices.map { i -> val b = band.getOrNull(i); listOf(TableCell("${i + 1}", (i + 1).toDouble()), c(days[i]), c(b?.min), c(b?.p25), c(b?.p50), c(b?.p75), c(b?.max), TableCell("${b?.n ?: 0}", (b?.n ?: 0).toDouble())) }
        DataTable("dive-days-${m.id}", "$name ${stop.year}, ${at.place.name}", cols, rows, first = 48.dp, hiddenAtFirst = setOf("q1", "md", "q3"),
            about = listOf("euweather · ${m.title}, $name ${stop.year}, ${at.place.name}, each day beside the same date in $first–$last · ERA5 reanalysis via the Open-Meteo archive (${OpenMeteo.ATTRIBUTION}, CC BY 4.0)"))
    }
    SourceFold(at, "${m.title} of each day as the archive gives it. Behind each day: that date of the month in every year of $first to $last (29 February from the leap years only); the box is their 25th to 75th percentile.")
}

/** ONE YEAR, MONTH BY MONTH: its twelve figures, each over that month's spread in all the years. */
@Composable
private fun CourseStop(stop: Stop.Course, at: DivePlace, units: Units, first: Int, last: Int, locale: Locale, go: (Stop) -> Unit) {
    val d = stop.deep
    var picked by rememberSaveable { mutableStateOf(-1) }
    val made by produceState<Pair<List<com.eumeter.euweather.core.CourseMonth>, ByYear>?>(null, stop) {
        value = withContext(Dispatchers.Default) { yearCourse(at.loaded.table, d, stop.year, first, last) to byYear(at.loaded.table, d, 0, first, last) }
    }
    Head("${stop.year} in ${at.place.name}, month by month", "${d.title}: a dot a month. Behind each, that month in $first to $last: whisker lowest to highest year, box the middle half.")
    val (course, whole) = made ?: return
    SlotChart(course.map { c -> val s = c.spread; Slot(monthName(c.month, locale, TextStyle.NARROW_STANDALONE), c.value, s?.min?.value ?: Float.NaN, s?.q1 ?: Float.NaN, s?.median ?: Float.NaN, s?.q3 ?: Float.NaN, s?.max?.value ?: Float.NaN) },
        picked.takeIf { it >= 0 }, { picked = it }, d.kind, units, deepColor(d), "${stop.year} month by month against every month's spread. Tap a month.", Modifier.padding(horizontal = 6.dp))
    if (picked in 0..11) {
        val c = course[picked]; val s = c.spread; val name = monthName(c.month, locale)
        Picked(
            "$name ${stop.year}: ${units.figure(d.kind, c.value)}." + (s?.let { " $name over ${it.n} years: ${units.figure(d.kind, it.min.value)} (${it.min.year}) to ${units.figure(d.kind, it.max.value)} (${it.max.year})" + (if (it.hasQuartiles) ", middle half ${units.figure(d.kind, it.q1)} to ${units.figure(d.kind, it.q3)}." else ".") } ?: ""),
            { picked = (picked + it + 12) % 12 },
            listOfNotNull(if (!c.value.isNaN()) "$name ${stop.year}, day by day" to { go(Stop.Days(c.month, d, stop.year)) } else null, "$name, every year" to { go(Stop.Years(c.month, d)) }),
        )
    } else Note("Tap a month for its figure and its days.")
    val v = whole.of(stop.year); val s = whole.spread
    if (!v.isNaN()) SpreadOf(s, whole, d, units, first, last, stop.year, title = "The year as a whole: ${d.title.lowercase(locale)}")
    Doors(listOfNotNull(
        "The whole year, each year" to { go(Stop.Years(0, d)) },
        if (stop.year > first) "${stop.year - 1}" to { go(Stop.Course(d, stop.year - 1)) } else null,
        if (stop.year < last) "${stop.year + 1}" to { go(Stop.Course(d, stop.year + 1)) } else null,
    ))
    SourceFold(at, "${d.title}: ${d.about}, for each month of ${stop.year}, beside the same month's figures in every year of $first to $last.")
}

/** HOW OFTEN each value came: the days of the month over all the years, counted in round steps. */
@Composable
private fun OftenStop(stop: Stop.Often, at: DivePlace, units: Units, first: Int, last: Int, locale: Locale) {
    val m = stop.deep.measure
    var picked by rememberSaveable { mutableStateOf(-1) }
    val made by produceState<com.eumeter.euweather.core.Often?>(null, stop, units) { value = withContext(Dispatchers.Default) { often(at.loaded.table, m, stop.month, first, last) } }
    val whenSaid = if (stop.month == 0) "every day" else "every ${monthName(stop.month, locale)} day"
    Head("${m.title} in ${at.place.name}: how often", "${whenSaid.replaceFirstChar { it.uppercase() }} of $first to $last, counted by value. A bar: how many days fell there.")
    val o = made ?: return
    fun edge(v: Float) = units.figure(m.kind, v)
    if (o.bins.isNotEmpty()) SlotChart(o.bins.mapIndexed { i, b -> Slot(if (i % 2 == 0) units.say(m.kind, b.from) else "", b.count.toFloat()) }, picked.takeIf { it >= 0 }, { picked = it }, Kind.COUNT, units, deepColor(stop.deep),
        "How many days had each value. Tap a bar.", Modifier.padding(horizontal = 6.dp), bars = true, plain = true)
    if (picked in o.bins.indices) {
        val b = o.bins[picked]
        Picked("${b.count} of ${o.days} days (${String.format(Locale.ROOT, "%.1f", 100f * b.count / o.days)}%) had ${edge(b.from)} to under ${edge(b.to)}, in ${b.years} of the years.", { picked = (picked + it).coerceIn(0, o.bins.lastIndex) }, emptyList())
    } else if (o.bins.isNotEmpty()) Note("Tap a bar for its count.")
    Lines(listOf(
        "${o.days} days known, $first to $last." + if (m.additive) " Those with ${if (m.isSnow) "none" else "under ${edge(1f)}"} are not in the bars: they would be the only one seen." else "",
    ))
    if (m.additive) SharesBar("Of all the days", listOf(Share(if (m.isSnow) "no snow" else "under ${edge(1f)}", o.dry, MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)), Share(if (m.isSnow) "snow" else "${edge(1f)} or more", o.days - o.dry, deepColor(stop.deep))), Modifier.padding(horizontal = 6.dp))
    Fold("Every bar's count", "${o.bins.size} steps, to sort and copy", key = "dive-often", boxed = false) {
        val u = units.unitOf(m.kind)
        val cols = listOf(TableCol("a", "From", u), TableCol("b", "To under", u), TableCol("n", "Days", ""), TableCol("p", "Share", "%"), TableCol("y", "Years", ""))
        val rows = o.bins.map { b -> listOf(TableCell(units.say(m.kind, b.from), units.show(m.kind, b.from).toDouble()), TableCell(units.say(m.kind, b.to), units.show(m.kind, b.to).toDouble()), TableCell("${b.count}", b.count.toDouble()), TableCell(String.format(Locale.ROOT, "%.1f", 100f * b.count / o.days), 100.0 * b.count / o.days), TableCell("${b.years}", b.years.toDouble())) }
        DataTable("dive-often-${m.id}", "${m.title}, how often, ${at.place.name}", cols, rows, first = 64.dp,
            about = listOf("euweather · ${m.title}, $whenSaid of $first–$last, ${at.place.name}, counted by value · ERA5 reanalysis via the Open-Meteo archive (${OpenMeteo.ATTRIBUTION}, CC BY 4.0)"))
    }
    SourceFold(at, "${m.title} of $whenSaid in $first to $last, counted in steps of ${units.figure(if (m.kind == Kind.TEMP) Kind.TEMP_DIFF else m.kind, o.step)} as the archive keeps them (°C, mm).")
}
