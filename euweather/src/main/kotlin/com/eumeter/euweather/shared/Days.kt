package com.eumeter.euweather

import com.eumeter.euweather.core.TableCell
import com.eumeter.euweather.core.TableCol
import com.eumeter.euweather.core.Glyph
import com.eumeter.euweather.core.GlyphIcon
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eumeter.euweather.core.DayDetail
import com.eumeter.euweather.core.Forecast
import com.eumeter.euweather.core.GraphColors
import com.eumeter.euweather.core.Meteogram
import com.eumeter.euweather.core.ModelLine
import com.eumeter.euweather.core.ModelRun
import com.eumeter.euweather.core.SkyGlyph
import com.eumeter.euweather.core.WET_MM
import com.eumeter.euweather.core.WindArrow
import com.eumeter.euweather.core.codeWord
import com.eumeter.euweather.core.compass
import com.eumeter.euweather.core.dayChance
import com.eumeter.euweather.core.dayFallWord
import com.eumeter.euweather.core.dayDetail
import com.eumeter.euweather.core.daySky
import com.eumeter.euweather.core.percent
import com.eumeter.euweather.core.rangeOf
import com.eumeter.euweather.core.slot
import java.time.LocalDate
import kotlin.math.max
import com.eumeter.look.EuShapes

/**
 * THE DAYS (Jim, 2026-11-17). Today is always the first row. A tap opens
 * a day INTO ITS DETAIL, in place — that day's hours as the same graph,
 * its rain, wind and sun, and what each model makes of it — and a tap
 * closes it again; any number may be open.
 *
 * The coloured bars explain themselves: the row above them is their scale
 * (the temperature at the track's left and right edge, the unit between),
 * and a tap on it says the rest.
 */
@Composable
internal fun DayList(
    f: Forecast, st: PlaceState, store: Store, colors: GraphColors, words: Wording,
    nowF: Float, nowIdx: Int, today: LocalDate?, modelLines: List<ModelLine>, drawn: List<ModelRun>,
    usualOf: ((LocalDate) -> Pair<Float, Float>?)?,
) {
    val scheme = MaterialTheme.colorScheme
    val units = store.units
    val usual = st.usual
    val h = f.hourly
    val conditions = store.conditions
    val known = f.days.filter { !it.min.isNaN() && !it.max.isNaN() }
    // The bars share one scale: the week's own range, widened to hold what is usual for those dates.
    val usualLows = if (usual == null) emptyList() else f.days.map { usual.lowQ[2][slot(it.date)] }.filter { !it.isNaN() }
    val usualHighs = if (usual == null) emptyList() else f.days.map { usual.highQ[2][slot(it.date)] }.filter { !it.isNaN() }
    val weekLo = (known.map { it.min } + usualLows).minOrNull() ?: 0f
    val weekHi = (known.map { it.max } + usualHighs).maxOrNull() ?: 1f
    // Each day's mark, from its hours: what it is mostly like, not its worst hour.
    val skies = remember(f) { f.days.associate { it.date to daySky(f, it) } }

    // THE ROW'S COLUMNS, as wide as their words at the person's text size (sp, so they grow with it): at 360 dp
    // and large text the fixed dp columns cut "Today" and laid "100% 12.4" over the low (seen in PlacePagePreview,
    // 2026-11-22). The rain's chance and amount stand one over the other; the bar takes whatever is left.
    val density = androidx.compose.ui.platform.LocalDensity.current
    val nameW = with(density) { 48.sp.toDp() }; val rainW = with(density) { 40.sp.toDp() }; val tempW = with(density) { 36.sp.toDp() }
    // With large text the track is too short to carry its two end figures: they are then in the explanation only.
    val tight = density.fontScale > 1.15f

    // ── What the columns are: the bars' own scale, and the units. A tap says it in full. ──
    var explain by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(EuShapes.Small).clickable { explain = !explain }.padding(horizontal = 8.dp).semantics { contentDescription = "What the day bars show" }) {
        Row(Modifier.fillMaxWidth().heightIn(min = 30.dp), verticalAlignment = Alignment.CenterVertically) {
            val small = MaterialTheme.typography.labelSmall
            Box(Modifier.width(nameW + 28.dp)) { GlyphIcon(Glyph.INFO, scheme.onSurfaceVariant.copy(alpha = 0.8f), Modifier.size(15.dp)) }
            Text("rain %\n${units.rain.label}", Modifier.width(rainW), style = small, color = colors.rain, textAlign = TextAlign.End, maxLines = 2)
            Text("low", Modifier.width(tempW), style = small, color = scheme.onSurfaceVariant, textAlign = TextAlign.End, maxLines = 1)
            // The track's two ends, as temperatures: where a bar lies along it can be read off.
            Row(Modifier.weight(1f).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!tight) Text(units.temp(weekLo), style = small, color = scheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                Text(units.temp.label, Modifier.weight(1f), style = small, color = scheme.onSurfaceVariant.copy(alpha = 0.7f), textAlign = TextAlign.Center, maxLines = 1, softWrap = false)
                if (!tight) Text(units.temp(weekHi), style = small, color = scheme.onSurfaceVariant, maxLines = 1, softWrap = false)
            }
            Text("high", Modifier.width(tempW + 18.dp), style = small, color = scheme.onSurfaceVariant, textAlign = TextAlign.Start, maxLines = 1)
        }
        AnimatedVisibility(explain) {
            SelectionContainer {
                Text(
                    "Each bar runs from the day's lowest temperature to its highest, all on one scale: its left edge is ${units.temp(weekLo)}, its right edge ${units.temp(weekHi)} " +
                        "(the range of these days" + (if (usual != null) " and of what is usual for them" else "") + "). A bar further right is a warmer day, a longer bar a wider swing between night and afternoon; " +
                        "its colour runs from gold at the cold end of the scale to orange at the warm end." +
                        (if (usual != null) " The thin grey line under a bar is the usual low to the usual high for that date (the medians of ${usual.firstYear}–${usual.lastYear})." else "") +
                        " The blue figures are the day's rain: above, its chance, the highest hourly chance of at least 0.1 mm that day " +
                        (if (store.dayChanceFrom <= 0) "(shown whenever the service gives one" else "(shown from ${store.dayChanceFrom}%") +
                        "; Settings › Chance of rain changes this); under it the amount in ${units.rain.label} (all that falls, snow as its water) or, on a day " +
                        "that is mostly snow, the fresh snow with its unit (${units.snow(2.5f).substringAfter(' ')}). These are the weather service's daily figures " +
                        "(Open-Meteo, precipitation_probability_max, precipitation_sum and snowfall_sum; it counts 7 cm of snow as 10 mm of water); the chance is the service's, worked out from ensemble models, " +
                        "so it can be given while the forecast's own amount is dry, or be missing for a model that gives none. The mark is what most of the daylight hours are like. Tap a day for its hours.",
                    Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                )
            }
        }
    }

    for (d in f.days) {
        if (f.indexOfDay(d.date) < 0) continue
        val isToday = d.date == today
        val open = d.date in st.openDays
        Column(
            Modifier.fillMaxWidth().padding(vertical = 1.dp).clip(EuShapes.Card)
                .background(if (open) scheme.surfaceVariant.copy(alpha = 0.45f) else Color.Transparent),
        ) {
            Column(Modifier.fillMaxWidth().clickable(onClickLabel = if (open) "Close the day" else "Open the day's hours") { st.openDays = if (open) st.openDays - d.date else st.openDays + d.date }.padding(horizontal = 8.dp)) {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (isToday) "Today" else words.weekday(d.date), Modifier.width(nameW), style = MaterialTheme.typography.bodyLarge, maxLines = 1, softWrap = false)
                    val sky = skies.getValue(d.date)
                    SkyGlyph(sky.sky, colors.warmA, colors.warmB, colors.rain, Modifier.size(28.dp).semantics { contentDescription = sky.word }, trace = sky.trace)
                    // The day's chance of rain, then its amount: "will it rain Saturday" at a glance.
                    Column(Modifier.width(rainW), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.Center) {
                        val chance = dayChance(d.rainChance, store.dayChanceFrom)
                        if (chance.isNotEmpty()) Text(chance, style = MaterialTheme.typography.bodySmall, color = colors.rain.copy(alpha = 0.75f), maxLines = 1, softWrap = false)
                        // A snow day's figure is its fresh snow, with its unit (the column's own unit is the water's).
                        val mm = if (d.rain.isNaN() || d.rain < WET_MM) "" else if (dayFallWord(d) == "snow" && !d.snow.isNaN()) units.snow(d.snow).replace(" ", "") else units.rain(d.rain).substringBefore(' ')
                        if (mm.isNotEmpty()) Text(mm, style = MaterialTheme.typography.bodySmall, color = colors.rain, maxLines = 1, softWrap = false)
                    }
                    Text(units.temp(d.min), Modifier.width(tempW), color = scheme.onSurfaceVariant, textAlign = TextAlign.End, maxLines = 1, softWrap = false)
                    Canvas(Modifier.weight(1f).padding(horizontal = 6.dp).height(13.dp)) {
                        val bar = 6.dp.toPx()
                        val r = CornerRadius(bar / 2)
                        drawRoundRect(scheme.surfaceVariant, size = Size(size.width, bar), cornerRadius = r)
                        if (!d.min.isNaN() && !d.max.isNaN() && weekHi > weekLo) {
                            val a = (d.min - weekLo) / (weekHi - weekLo) * size.width
                            val b = (d.max - weekLo) / (weekHi - weekLo) * size.width
                            // Coloured by WHERE on the scale: gold at its cold end, orange at its warm end.
                            drawRoundRect(
                                Brush.horizontalGradient(listOf(colors.warmB, colors.warmA), 0f, size.width),
                                Offset(a, 0f), Size(max(b - a, bar), bar), r,
                            )
                        }
                        // Under it, thin: the usual low to high for this date (the medians) — the forecast against the climate, at a glance.
                        if (usual != null && weekHi > weekLo) {
                            val k = slot(d.date)
                            val ul = usual.lowQ[2][k]; val uh = usual.highQ[2][k]
                            if (!ul.isNaN() && !uh.isNaN()) drawLine(
                                scheme.onSurfaceVariant.copy(alpha = 0.7f),
                                Offset((ul - weekLo) / (weekHi - weekLo) * size.width, size.height - 1.5.dp.toPx()),
                                Offset((uh - weekLo) / (weekHi - weekLo) * size.width, size.height - 1.5.dp.toPx()), 2.dp.toPx(), StrokeCap.Round,
                            )
                        }
                    }
                    Text(units.temp(d.max), Modifier.width(tempW), textAlign = TextAlign.Start, maxLines = 1, softWrap = false)
                    // The row opens: said by the family's fold arrow (down while closed, up while open), not left to be found.
                    GlyphIcon(if (open) Glyph.UP else Glyph.DOWN, scheme.onSurfaceVariant.copy(alpha = 0.8f), Modifier.size(18.dp))
                }
                // Your conditions' windows that open this day, ALL of them and only those still
                // to come (the graph's bars, in words) — said only when there are any.
                val windows = remember(f, conditions, nowIdx, d.date, words.h24) {
                    conditions.mapNotNull { c -> c.dayText(h, d.date, nowIdx, words::clock, words::weekday)?.let { "${c.name} $it" } }
                }
                if (windows.isNotEmpty()) Text(
                    windows.joinToString(" · "), Modifier.padding(start = nameW, bottom = 8.dp),
                    style = MaterialTheme.typography.bodySmall, color = colors.good,
                )
            }
            AnimatedVisibility(open) {
                val detail = remember(f, d.date, drawn) { dayDetail(f, d.date, drawn) }
                if (detail != null) DayDetailView(f, d, detail, st, store, colors, words, nowF, modelLines, usualOf)
            }
        }
    }
}

/** A day, opened: its hours as the graph (the same cursor as the main one), then its figures. */
@Composable
private fun DayDetailView(
    f: Forecast, day: com.eumeter.euweather.core.Day, d: DayDetail, st: PlaceState, store: Store, colors: GraphColors, words: Wording,
    nowF: Float, modelLines: List<ModelLine>, usualOf: ((LocalDate) -> Pair<Float, Float>?)?,
) {
    val scheme = MaterialTheme.colorScheme
    val units = store.units
    val h = f.hourly
    val look = st.cursor?.takeIf { it in d.first until d.first + d.count }
    Column(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 10.dp)) {
        // The hour under the finger, said here too: the page's head may be far above.
        Row(Modifier.fillMaxWidth().heightIn(min = 36.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.foundation.layout.Box(Modifier.weight(1f), propagateMinConstraints = true) { SelectionContainer {
                Text(
                    if (look == null) (if (LocalHost.current.pointer) "Click or drag on the graph for an hour" else "Touch the graph for an hour")
                    else listOfNotNull(
                        words.clock(h.time[look]), units.temp(h.temp[look]), codeWord(h.code[look]).lowercase().takeIf { it.isNotBlank() },
                        com.eumeter.euweather.core.hourFall(h, look + 1, units),
                        h.wind[look].takeIf { !it.isNaN() }?.let { "wind ${units.wind(it)} ${compass(h.windDir[look])}".trim() },
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium, color = if (look == null) scheme.onSurfaceVariant else scheme.onSurface,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            } }
            // Back to the present — only on the day the present is in (a future day has no "now" to go back to).
            if (st.cursor != null && !nowF.isNaN() && nowF >= d.first && nowF < d.first + d.count) Pill("Now", onClick = { st.cursor = null }, glyph = Glyph.NOW, modifier = Modifier.padding(start = 8.dp))
        }
        if (d.count >= 2) Meteogram(
            f, d.first, d.count, nowF, st.cursor, onCursor = { st.cursor = it }, lines = store.lines, units = units,
            hourTick = { hourTickText(it, words.h24) }, dayLabel = { words.weekday(it.toLocalDate()) }, colors = colors,
            conditions = store.conditions, models = modelLines, usual = usualOf,
            spread = st.spread, air = st.air?.aqi, clock = words::clock, mainDim = modelLines.any { it.strong },
        )
        // The other lines, switched on and off right at the day's graph too — each with its figure at the hour
        // looked at in this day, or at the present when it falls in it; on another day with no hour chosen, the name alone.
        val hour = look ?: nowF.takeIf { !it.isNaN() && it >= d.first && it < d.first + d.count }?.toInt()
        LineChips(store) { l -> if (hour == null) "" else com.eumeter.euweather.core.lineFigure(l, f, hour, if (look == null) nowF else hour.toFloat(), units, st.air, st.spread) }
        SelectionContainer {
            Column(Modifier.padding(top = 6.dp)) {
                // Named by what falls: snow in its own depth, rain in its water, both when both (core/Words.kt fallAmount).
                Figure(if (d.wetHours == 0) "Rain" else d.kind.replaceFirstChar { it.uppercase() }) {
                    Text(
                        when {
                            d.rain.isNaN() -> "–"
                            d.wetHours == 0 -> "None" + (d.chanceMax.takeIf { !it.isNaN() }?.let { " · chance up to ${percent(it)}" } ?: "")
                            else -> "${com.eumeter.euweather.core.fallAmount(d.rain, d.snow, units)} over ${d.wetHours} ${if (d.wetHours == 1) "hour" else "hours"}" +
                                (d.rainPeakFrom?.let { " · most from ${words.clock(it)}: ${com.eumeter.euweather.core.fallAmount(d.rainPeak, d.snowPeak, units)} in the hour" } ?: "") +
                                (if (d.kind != "rain" && !d.snow.isNaN()) " · as water ${units.rain(d.rain)} (Open-Meteo: 7 cm of snow = 10 mm)" else "") +
                                (d.chanceMax.takeIf { !it.isNaN() }?.let { " · chance up to ${percent(it)}" } ?: "")
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                if (!d.windMax.isNaN()) Figure("Wind") {
                    Text(
                        "up to ${units.wind(d.windMax)}" + (if (d.gustMax.isNaN()) "" else ", gusts ${units.wind(d.gustMax)}") + (if (d.windFrom.isNaN()) "" else " · from ${compass(d.windFrom)}"),
                        Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyMedium,
                    )
                    // The arrow flies with the wind: it points where the air is going.
                    if (!d.windFrom.isNaN()) WindArrow(d.windFrom, scheme.onSurface, Modifier.padding(start = 8.dp).size(18.dp).semantics { contentDescription = "blowing from ${compass(d.windFrom)}" })
                }
                if (day.sunrise != null && day.sunset != null) Figure("Sun") {
                    SunTime(true, words.clock(day.sunrise), colors.warmB)
                    Box(Modifier.width(12.dp))
                    SunTime(false, words.clock(day.sunset), colors.warmB)
                    Text("  ${words.length(day.sunrise, day.sunset)}", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, maxLines = 1)
                }
                usualOf?.invoke(d.date)?.takeIf { !it.first.isNaN() && !it.second.isNaN() }?.let { (lo, hi) ->
                    Figure("Usual") { Text("low ${units.temp(lo)}, high ${units.temp(hi)} (the medians for the date)", style = MaterialTheme.typography.bodyMedium) }
                }
                // What each model makes of the day — the spread first, then every model's own figures.
                if (d.models.size >= 2) {
                    fun row(title: String, kind: com.eumeter.euweather.core.Kind, m: com.eumeter.euweather.core.Measure, mark: Float, of: (com.eumeter.euweather.core.ModelDay) -> Float): SpreadRow? {
                        val have = d.models.filter { !of(it).isNaN() }
                        val dist = com.eumeter.euweather.core.dist(have.map(of)) ?: return null
                        fun end(v: Float) = have.singleOrNull { of(it) == v }?.model?.title.orEmpty()
                        return SpreadRow(title, kind, measureColor(m, colors), dist, have.map { it.model.title to of(it) }, end(dist.min), end(dist.max), mark = mark.takeIf { !it.isNaN() }, markWord = "forecast", of = "models")
                    }
                    Text("What ${d.models.size} models make of the day", Modifier.padding(start = 8.dp, top = 8.dp), style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                    SpreadPlot(listOfNotNull(row("High", com.eumeter.euweather.core.Kind.TEMP, com.eumeter.euweather.core.Measure.HIGH, day.max) { it.high }, row("Low", com.eumeter.euweather.core.Kind.TEMP, com.eumeter.euweather.core.Measure.LOW, day.min) { it.low }), units)
                    if (d.models.any { it.rain > 0f } || day.rain > 0f) SpreadPlot(listOfNotNull(row("Rain", com.eumeter.euweather.core.Kind.RAIN, com.eumeter.euweather.core.Measure.RAIN, day.rain) { it.rain }), units, zero = true)
                }
                if (d.models.isNotEmpty()) {
                    DataTable(
                        "day-models", "${day.date} models",
                        listOf(TableCol("m", "Model", numeric = false), TableCol("high", "High", units.temp.label), TableCol("low", "Low", units.temp.label), TableCol("rain", "Rain", units.rain.label)),
                        listOf(listOf(TableCell.label(store.source?.title ?: "Forecast"), units.tempWholeCell(day.max), units.tempWholeCell(day.min), units.rainCell(day.rain))) +
                            d.models.map { m -> listOf(TableCell.label(m.model.title), units.tempWholeCell(m.high), units.tempWholeCell(m.low), units.rainCell(m.rain)) },
                        first = 110.dp, pinned = setOf(0),
                        look = { i -> if (i == 0) RowLook(strong = true) else RowLook(tint = modelColor(d.models[i - 1].model)) },
                    )
                    Note("A model's high and low here are its warmest and coldest HOUR of the day; the forecast's own are the service's daily figures, which can lie a little outside the hours.")
                }
            }
        }
    }
}

/** One labelled figure of a day's detail: the label in its own narrow column, the value after it. */
@Composable
private fun Figure(label: String, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 28.dp).padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(60.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        content()
    }
}
