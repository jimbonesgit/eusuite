package com.eumeter.euweather

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.euweather.core.BoxCol
import com.eumeter.euweather.core.BoxFigures
import com.eumeter.euweather.core.Form
import com.eumeter.euweather.core.GlyphIcon
import com.eumeter.euweather.core.Glyph
import com.eumeter.euweather.core.Place
import com.eumeter.euweather.core.Sky
import com.eumeter.euweather.core.SkyGlyph
import com.eumeter.euweather.core.Units
import com.eumeter.euweather.core.World
import com.eumeter.euweather.core.say
import com.eumeter.euweather.core.unitOf
import java.time.Instant
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/*
 * EXPLORE'S PICTURES (Jim, 2026-12-20: "its ugly text walls on text walls … use icons and allow exploration and
 * visuals maps analogy"): the world as dots, a place's year as a dial, and a small picture for every subject and
 * question, each drawn from the place's own days wherever they are known.
 */

/** A temperature (°C) as a colour, the same everywhere in Explore: blue below freezing, amber mild, red hot. */
internal fun heatColor(c: Float): Color {
    val stops = listOf(-20f to Color(0xFF8C9BFF), -5f to Color(0xFF8FB8FF), 5f to Color(0xFF7FD1E8), 14f to Color(0xFFF2D98A), 22f to Color(0xFFFBB82E), 30f to Color(0xFFFD7A3A), 40f to Color(0xFFE5383B))
    if (c.isNaN()) return Color(0xFF6B655E)
    if (c <= stops.first().first) return stops.first().second
    for (i in 1 until stops.size) { val (b, cb) = stops[i]; val (a, ca) = stops[i - 1]; if (c <= b) return lerp(ca, cb, (c - a) / (b - a)) }
    return stops.last().second
}

private val BLUE = Color(0xFF7FD1E8)

/**
 * THE WORLD, to be tapped: land as dots, brighter where it is day now; the saved places as rings, the chosen ones
 * filled and named. A tap on a place takes it ([onPlace]); anywhere else takes that spot on Earth ([onSpot]).
 */
@Composable
internal fun WorldMap(places: List<Place>, chosen: List<Place>, onPlace: (Place) -> Unit, onSpot: (Double, Double) -> Unit, modifier: Modifier = Modifier, now: Instant = remember { Instant.now() }) {
    val scheme = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer()
    val small = MaterialTheme.typography.labelSmall.copy(color = scheme.onBackground)
    val all by rememberUpdatedState(places); val take by rememberUpdatedState(onPlace); val spot by rememberUpdatedState(onSpot)
    val day = remember(now) { BooleanArray(World.COLS * World.rows) { World.day(World.latOf(it / World.COLS), World.lonOf(it % World.COLS), now) } }
    Canvas(
        modifier.fillMaxWidth().aspectRatio(World.COLS / World.rows.toFloat()).semantics { contentDescription = "Map of the world. Tap a place, or any spot." }
            .pointerInput(Unit) {
                detectTapGestures { o ->
                    val w = size.width.toFloat(); val h = size.height.toFloat()
                    val near = all.minByOrNull { hypot(World.x(it.lon) * w - o.x, World.y(it.lat) * h - o.y) }
                    if (near != null && hypot(World.x(near.lon) * w - o.x, World.y(near.lat) * h - o.y) < 20.dp.toPx()) take(near)
                    else spot((World.TOP - o.y / h * (World.TOP - World.bottom)).coerceIn(World.bottom, World.TOP), (o.x / w * 360.0 - 180).coerceIn(-179.9, 179.9))
                }
            },
    ) {
        val cell = size.width / World.COLS
        for (r in 0 until World.rows) for (c in 0 until World.COLS) if (World.land(c, r))
            drawCircle(scheme.onSurfaceVariant.copy(alpha = if (day[r * World.COLS + c]) 0.62f else 0.24f), cell * 0.36f, Offset((c + 0.5f) * cell, (r + 0.5f) * cell))
        fun at(p: Place) = Offset(World.x(p.lon) * size.width, World.y(p.lat).coerceIn(0f, 1f) * size.height)
        val keys = chosen.map { it.key }
        for (p in places) if (p.key !in keys) {
            drawCircle(scheme.background, 5.dp.toPx(), at(p)); drawCircle(scheme.primary, 4.dp.toPx(), at(p), style = Stroke(1.6.dp.toPx()))
        }
        val said = ArrayList<androidx.compose.ui.geometry.Rect>()
        for (p in chosen) {
            val o = at(p)
            drawCircle(scheme.primary.copy(alpha = 0.22f), 13.dp.toPx(), o); drawCircle(scheme.primary, 5.dp.toPx(), o)
            val t = measurer.measure(p.name, small, maxLines = 1)
            val x = (o.x - t.size.width / 2f).coerceIn(2f, (size.width - t.size.width - 2f).coerceAtLeast(2f))
            // under its dot; over it where that is off the map or another name is there already
            fun box(y: Float) = androidx.compose.ui.geometry.Rect(Offset(x, y), Size(t.size.width.toFloat(), t.size.height.toFloat()))
            val under = o.y + 12.dp.toPx(); val over = o.y - 12.dp.toPx() - t.size.height
            val y = listOf(under, over, under + t.size.height * 1.3f).firstOrNull { v -> v >= 0 && v + t.size.height <= size.height && said.none { it.overlaps(box(v)) } } ?: continue
            said += box(y)
            drawRoundRect(scheme.background.copy(alpha = 0.82f), Offset(x - 4.dp.toPx(), y - 1.dp.toPx()), Size(t.size.width + 8.dp.toPx(), t.size.height + 2.dp.toPx()), CornerRadius(5.dp.toPx()))
            drawText(t, topLeft = Offset(x, y))
        }
    }
}

/** The twelve months of one quantity out of the climate box; null when it isn't known. */
internal fun List<BoxFigures>.of(c: BoxCol): FloatArray? = firstOrNull { it.col == c }?.months

/**
 * A PLACE'S YEAR AS A DIAL: January at the top, round with the clock. Each month's arc runs from its usual low to its
 * usual high, in the colour of that warmth, so summer reaches out and winter stays in; the blue outside is its rain.
 * The middle says the month picked, in figures; a tap on a month picks it. [sameScale]: several dials side by side are
 * all drawn from -15 to 38 degrees and to 250 mm, so their shapes can be compared.
 */
@Composable
internal fun YearDial(box: List<BoxFigures>, units: Units, month: Int, onMonth: (Int) -> Unit, monthName: (Int) -> String, letter: (Int) -> String, modifier: Modifier = Modifier, sameScale: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    val hi = box.of(BoxCol.HIGH); val lo = box.of(BoxCol.LOW); val rain = box.of(BoxCol.RAIN); val wet = box.of(BoxCol.RAIN_DAYS)
    if (hi == null || lo == null) return
    val measurer = rememberTextMeasurer()
    val name = MaterialTheme.typography.labelSmall
    val pick by rememberUpdatedState(onMonth)
    Box(modifier.aspectRatio(1f), contentAlignment = Alignment.Center) {
        Canvas(
            Modifier.fillMaxSize().semantics { contentDescription = "The year month by month; ${monthName(month)} is picked" }.pointerInput(Unit) {
                detectTapGestures { o ->
                    val a = atan2(o.y - size.height / 2f, o.x - size.width / 2f) * 180 / PI + 90 + 15
                    pick((((a + 360) % 360) / 30).toInt().coerceIn(0, 11) + 1)
                }
            },
        ) {
            val r = size.minDimension / 2; val mid = Offset(size.width / 2, size.height / 2)
            val inner = r * 0.42f; val outer = r * 0.75f
            val least = lo.filter { !it.isNaN() }.minOrNull() ?: return@Canvas; val most = hi.filter { !it.isNaN() }.maxOrNull() ?: return@Canvas
            // a place with hardly any seasons keeps thin, even arcs: the scale is never narrower than 25 degrees
            val span = if (sameScale) 53f else maxOf(22f, most - least); val from = if (sameScale) -15f else (least + most - span) / 2
            fun at(c: Float) = inner + (outer - inner) * ((c - from) / span).coerceIn(0f, 1f)
            val wettest = if (sameScale) 250f else maxOf(60f, rain?.filter { !it.isNaN() }?.maxOrNull() ?: 60f)
            for (m in 0 until 12) {
                val start = m * 30f - 90 - 15
                val on = m + 1 == month
                if (on) { val q = (inner * 0.94f + r) / 2; drawArc(scheme.onSurface.copy(alpha = 0.08f), start, 30f, false, Offset(mid.x - q, mid.y - q), Size(2 * q, 2 * q), style = Stroke(r - inner * 0.94f)) }
                if (!hi[m].isNaN() && !lo[m].isNaN()) {
                    val a = at(lo[m]); val b = at(hi[m]); val n = 7
                    for (k in 0 until n) {
                        val q = a + (b - a) * (k + 0.5f) / n; val w = (b - a) / n + 0.6f
                        drawArc(heatColor(lo[m] + (hi[m] - lo[m]) * (k + 0.5f) / n).let { if (on) it else lerp(scheme.background, it, 0.85f) }, start + 1.6f, 26.8f, false, Offset(mid.x - q, mid.y - q), Size(2 * q, 2 * q), style = Stroke(w))
                    }
                }
                val wide = (rain?.get(m) ?: Float.NaN)
                if (!wide.isNaN() && wide > 0) {
                    val h = r * 0.13f * (wide / wettest).coerceAtMost(1f); val q = outer + r * 0.03f + h / 2
                    drawArc(BLUE.copy(alpha = if (on) 1f else 0.7f), start + 5f, 20f, false, Offset(mid.x - q, mid.y - q), Size(2 * q, 2 * q), style = Stroke(h))
                }
                val t = measurer.measure(letter(m + 1), name.copy(color = if (on) scheme.primary else scheme.onSurfaceVariant))
                val ang = (m * 30 - 90) * PI / 180
                drawText(t, topLeft = Offset(mid.x + (r * 0.95f * cos(ang)).toFloat() - t.size.width / 2, mid.y + (r * 0.95f * sin(ang)).toFloat() - t.size.height / 2))
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            val m = month - 1
            Text(monthName(month), style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
            Text("${units.say(BoxCol.HIGH.kind, hi[m])}°", style = MaterialTheme.typography.headlineSmall, color = heatColor(hi[m]))
            Text("${units.say(BoxCol.LOW.kind, lo[m])}°", style = MaterialTheme.typography.titleMedium, color = heatColor(lo[m]))
            if (rain != null && !rain[m].isNaN()) Text("${units.say(BoxCol.RAIN.kind, rain[m])} ${units.unitOf(BoxCol.RAIN.kind)}", style = MaterialTheme.typography.labelMedium, color = BLUE)
            if (wet != null && !wet[m].isNaN()) Text("${Math.round(wet[m])} wet days", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
        }
    }
}

/** What is known of a place for the small pictures: its climate box, and every whole year's mean temperature. */
internal class PlaceLook(val box: List<BoxFigures>, val years: List<Pair<Int, Float>>)

/** A card to press: a picture, a few words, and under them what it says here. */
@Composable
internal fun PictureCard(title: String, said: String, onClick: () -> Unit, modifier: Modifier = Modifier, picture: @Composable (Modifier) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).background(scheme.surfaceVariant.copy(alpha = 0.32f)).clickable(role = Role.Button, onClick = onClick).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        picture(Modifier.fillMaxWidth())
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall, color = scheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (said.isNotBlank()) Text(said, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Cards side by side, as many as fit at [least] wide, every row filled out. */
@Composable
internal fun CardGrid(count: Int, across: Int, card: @Composable (Int, Modifier) -> Unit) {
    for (row in (0 until count).chunked(across)) Row(Modifier.fillMaxWidth().padding(bottom = 10.dp).height(androidx.compose.foundation.layout.IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        for (i in row) card(i, Modifier.weight(1f).fillMaxHeight())
        repeat(across - row.size) { Box(Modifier.weight(1f)) }
    }
}

private fun DrawScope.bars(v: FloatArray, color: (Int) -> Color) {
    val top = v.filter { !it.isNaN() }.maxOrNull()?.takeIf { it > 0 } ?: return
    val w = size.width / v.size
    for ((i, x) in v.withIndex()) if (!x.isNaN()) {
        val h = (size.height * x / top).coerceAtLeast(1.5f)
        drawRoundRect(color(i), Offset(i * w + w * 0.14f, size.height - h), Size(w * 0.72f, h), CornerRadius(w * 0.2f))
    }
}

/** The picture of a subject: from [look] where the place's days tell it, else a drawing of the thing itself. */
@Composable
internal fun TopicPicture(id: String, look: PlaceLook?, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val warmA = Color(0xFFFD5F3A); val warmB = Color(0xFFFBB82E)
    Box(modifier.height(64.dp), contentAlignment = Alignment.Center) {
        val hi = look?.box?.of(BoxCol.HIGH); val lo = look?.box?.of(BoxCol.LOW); val rain = look?.box?.of(BoxCol.RAIN)
        when {
            id == "warmth" && hi != null && lo != null -> Canvas(Modifier.fillMaxSize()) {
                val a = lo.filter { !it.isNaN() }.minOrNull() ?: return@Canvas; val b = hi.filter { !it.isNaN() }.maxOrNull() ?: return@Canvas
                val w = size.width / 12
                for (m in 0 until 12) if (!hi[m].isNaN() && !lo[m].isNaN()) {
                    fun y(c: Float) = size.height * (1 - (c - a) / maxOf(1f, b - a))
                    val n = 6; val step = (y(lo[m]) - y(hi[m])) / n
                    for (k in 0 until n) drawRoundRect(heatColor(hi[m] + (lo[m] - hi[m]) * (k + 0.5f) / n), Offset(m * w + w * 0.14f, y(hi[m]) + k * step), Size(w * 0.72f, step + 0.7f), CornerRadius(if (k == 0 || k == n - 1) w * 0.14f else 0f))
                }
            }
            id == "rain" && rain != null -> Canvas(Modifier.fillMaxSize()) { bars(rain) { BLUE } }
            id == "change" && look != null && look.years.size > 4 -> Canvas(Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp))) {
                val ys = look.years; val lo1 = ys.minOf { it.second }; val hi1 = ys.maxOf { it.second }; val w = size.width / ys.size
                for ((i, y) in ys.withIndex()) {
                    val f = (y.second - lo1) / maxOf(0.1f, hi1 - lo1)
                    drawRect(if (f < 0.5f) lerp(Color(0xFF4F74C9), Color(0xFFD9DDE8), f * 2) else lerp(Color(0xFFF2D9C8), Color(0xFFC9302C), (f - 0.5f) * 2), Offset(i * w, 0f), Size(w + 0.7f, size.height))
                }
            }
            id == "wind" -> Canvas(Modifier.size(72.dp, 56.dp)) {
                for ((k, l) in listOf(0.72f, 1f, 0.58f).withIndex()) {
                    val y = size.height * (0.26f + 0.25f * k); val x1 = size.width * l * 0.8f; val c = size.height * 0.13f
                    val up = if (k == 2) 1 else -1
                    drawPath(Path().apply {
                        moveTo(0f, y); lineTo(x1, y)
                        cubicTo(x1 + c * 1.7f, y, x1 + c * 1.7f, y + up * c * 1.9f, x1, y + up * c * 1.8f)
                    }, scheme.onSurfaceVariant, style = Stroke(3.2.dp.toPx(), cap = StrokeCap.Round))
                }
            }
            id == "frost" -> SkyGlyph(Sky.SNOW, warmA, warmB, BLUE, Modifier.size(60.dp))
            id == "sky" -> SkyGlyph(Sky.PARTLY, warmA, warmB, BLUE, Modifier.size(60.dp))
            id == "rain" -> SkyGlyph(Sky.RAIN, warmA, warmB, BLUE, Modifier.size(60.dp))
            id == "warmth" -> SkyGlyph(Sky.CLEAR, warmA, warmB, BLUE, Modifier.size(60.dp))
            else -> GlyphIcon(Glyph.CHART, scheme.primary, Modifier.size(40.dp))
        }
    }
}

/** A question's drawing in little: what kind of picture answers it (points and their trend, bars, boxes, a band through the year). Not data. */
@Composable
internal fun FormPicture(form: Form, trend: Boolean, color: Color, modifier: Modifier = Modifier) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
    Canvas(modifier.size(56.dp, 40.dp)) {
        val v = floatArrayOf(0.35f, 0.5f, 0.3f, 0.62f, 0.48f, 0.72f, 0.6f, 0.9f)
        val w = size.width / v.size
        when (form) {
            Form.BARS -> bars(v) { color }
            Form.POINTS -> for ((i, x) in v.withIndex()) drawCircle(color, 2.4.dp.toPx(), Offset((i + 0.5f) * w, size.height * (1 - x * 0.9f)))
            Form.BOXES -> for (i in 0 until 5) {
                val x = size.width * (i + 0.5f) / 5; val m = size.height * (0.62f - 0.3f * sin((i + 0.5f) / 5 * PI).toFloat())
                drawLine(muted, Offset(x, m - size.height * 0.28f), Offset(x, m + size.height * 0.28f), 1.5.dp.toPx())
                drawRoundRect(color, Offset(x - 3.5.dp.toPx(), m - size.height * 0.14f), Size(7.dp.toPx(), size.height * 0.28f), CornerRadius(2.dp.toPx()))
            }
            else -> {
                val top = Path(); val line = Path()
                for (i in 0..24) {
                    val x = size.width * i / 24; val y = size.height * (0.72f - 0.42f * sin(i / 24.0 * PI).toFloat())
                    if (i == 0) { top.moveTo(x, y - size.height * 0.2f); line.moveTo(x, y) } else { top.lineTo(x, y - size.height * 0.2f); line.lineTo(x, y) }
                }
                for (i in 24 downTo 0) top.lineTo(size.width * i / 24, size.height * (0.92f - 0.42f * sin(i / 24.0 * PI).toFloat()))
                top.close(); drawPath(top, color.copy(alpha = 0.25f)); drawPath(line, color, style = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round))
            }
        }
        if (trend) drawLine(muted, Offset(0f, size.height * 0.72f), Offset(size.width, size.height * 0.2f), 1.5.dp.toPx(), StrokeCap.Round)
    }
}

/**
 * WHICH PLACES, the one row for it in Explore (2026-12-20; Jim: "why does it only have one of my saved places when i
 * have several quickly tappable"): every saved place is here, a tap away, the chosen ones filled. A tap goes to that
 * place; with Compare on, taps put places side by side and take them out again. "+ Any place" finds the rest of the world.
 */
@Composable
internal fun PlaceChips(store: Store, chosen: List<Place>, compare: Boolean, onCompare: (Boolean) -> Unit, adding: Boolean, onAdding: (Boolean) -> Unit, onChosen: (List<Place>) -> Unit, dot: (Int) -> Color? = { null }) {
    val keys = chosen.map { it.key }
    val all = store.places.distinctBy { it.key }.let { saved -> saved + chosen.filter { c -> saved.none { it.key == c.key } } }
    ChipRow {
        for (p in all) {
            val on = p.key in keys
            FilterChip(
                selected = on,
                onClick = {
                    if (!compare) onChosen(listOf(p))
                    else if (on) { if (chosen.size > 1) onChosen(chosen.filterNot { it.key == p.key }) }
                    else if (chosen.size < MAX_PLACES) onChosen(chosen + p)
                },
                label = { com.eumeter.look.EuLabel(p.name, Modifier.widthIn(max = 170.dp)) },
                leadingIcon = dot(keys.indexOf(p.key)).takeIf { on }?.let { c -> { Box(Modifier.size(10.dp).clip(androidx.compose.foundation.shape.CircleShape).background(c)) } },
            )
        }
        FilterChip(selected = adding, onClick = { onAdding(!adding) }, label = { com.eumeter.look.EuLabel("+ Any place") })
        FilterChip(selected = compare, onClick = { if (compare && chosen.size > 1) onChosen(chosen.take(1)); onCompare(!compare) }, label = { com.eumeter.look.EuLabel("Compare") })
    }
}
