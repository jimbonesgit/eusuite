package com.eumeter.euweather.core

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.time.LocalDateTime
import java.util.Locale
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * AROUND HERE — the weather as a PATTERN, from data alone. No radar, no
 * map tiles: the forecast is asked at a small grid of points round the
 * place ([FIELD_N] × [FIELD_N]) and the field between them is filled in.
 * Coarse on purpose — it shows a rain band arriving or the wind swinging
 * round, not which street is wet.
 */
enum class Span(val key: String, val title: String, val km: Int, val barKm: Int) {
    NEAR("near", "Near", 150, 50),
    WIDE("wide", "Wide", 600, 200),
}

const val FIELD_N = 7

enum class Layer(val title: String) { RAIN("Rain"), WIND("Wind"), TEMP("Temperature"), CLOUD("Cloud") }

/**
 * Point p = row * n + column, rows north → south, columns west → east;
 * every column array is [p][hour]. [time] is UTC — the points can straddle
 * time zones, so the grid is asked for in one clock and shown in the place's.
 */
class Field(
    val n: Int,
    val span: Span,
    val lats: DoubleArray,
    val lons: DoubleArray,
    val time: List<LocalDateTime>,
    val rain: Array<FloatArray>,
    val temp: Array<FloatArray>,
    val wind: Array<FloatArray>,
    val dir: Array<FloatArray>,
    val cloud: Array<FloatArray>,
    val fetchedAt: Long,
) {
    /** [a] at ([u], [v]) — 0..1 across the grid from the north-west corner — filled in between the four points round it. */
    fun sample(a: Array<FloatArray>, hour: Int, u: Float, v: Float): Float {
        val x = (u.coerceIn(0f, 1f)) * (n - 1); val y = (v.coerceIn(0f, 1f)) * (n - 1)
        val c0 = x.toInt().coerceAtMost(n - 2); val r0 = y.toInt().coerceAtMost(n - 2)
        val fx = x - c0; val fy = y - r0
        var sum = 0f; var weight = 0f; var plain = 0f; var known = 0
        for ((r, c, w) in listOf(
            Triple(r0, c0, (1 - fx) * (1 - fy)), Triple(r0, c0 + 1, fx * (1 - fy)),
            Triple(r0 + 1, c0, (1 - fx) * fy), Triple(r0 + 1, c0 + 1, fx * fy),
        )) {
            val value = a[r * n + c].getOrElse(hour) { Float.NaN }
            if (!value.isNaN()) { sum += value * w; weight += w; plain += value; known++ }
        }
        // Standing exactly on an unknown point, its known neighbours speak for it.
        return if (weight > 1e-4f) sum / weight else if (known > 0) plain / known else Float.NaN
    }

    /** The range of [a] over every point and hour (a steady scale while scrubbing). */
    fun range(a: Array<FloatArray>): Pair<Float, Float>? {
        var lo = Float.MAX_VALUE; var hi = -Float.MAX_VALUE
        for (p in a) for (v in p) if (!v.isNaN()) { lo = minOf(lo, v); hi = maxOf(hi, v) }
        return if (lo <= hi) lo to hi else null
    }

    /** Where ([lat], [lon]) lies on the grid as (u, v), or null when outside it. */
    fun locate(lat: Double, lon: Double): Pair<Float, Float>? {
        val v = ((lats.first() - lat) / (lats.first() - lats.last())).toFloat()
        val u = ((lon - lons.first()) / (lons.last() - lons.first())).toFloat()
        return if (u in 0f..1f && v in 0f..1f) u to v else null
    }
}

/** The grid's latitudes (north → south) and longitudes (west → east): square in kilometres, not in degrees. */
fun fieldGrid(place: Place, span: Span, n: Int = FIELD_N): Pair<DoubleArray, DoubleArray> {
    val mid = (n - 1) / 2
    val dLat = span.km / 111.0 / mid
    val dLon = dLat / max(0.2, cos(Math.toRadians(place.lat)))
    val lats = DoubleArray(n) { r -> roundCoord((place.lat + (mid - r) * dLat).coerceIn(-89.0, 89.0)) }
    val lons = DoubleArray(n) { c -> roundCoord(((place.lon + (c - mid) * dLon + 540.0) % 360.0) - 180.0) }
    return lats to lons
}

fun fieldUrl(place: Place, span: Span): String {
    val (lats, lons) = fieldGrid(place, span)
    val la = StringBuilder(); val lo = StringBuilder()
    for (r in lats.indices) for (c in lons.indices) {
        if (la.isNotEmpty()) { la.append(','); lo.append(',') }
        la.append(String.format(Locale.ROOT, "%.2f", lats[r])); lo.append(String.format(Locale.ROOT, "%.2f", lons[c]))
    }
    return "https://api.open-meteo.com/v1/forecast?latitude=$la&longitude=$lo" +
        "&hourly=precipitation,temperature_2m,wind_speed_10m,wind_direction_10m,cloud_cover&forecast_days=3&timezone=GMT"
}

/** Reads a many-places answer (a JSON list, one forecast per point, in the order asked). */
fun parseField(json: String, place: Place, span: Span, fetchedAt: Long): Field {
    val (lats, lons) = fieldGrid(place, span)
    val n = lats.size
    val root = JSONTokener(json).nextValue()
    val list: List<JSONObject> = when (root) {
        is JSONArray -> (0 until root.length()).map { root.getJSONObject(it) }
        is JSONObject -> if (root.optBoolean("error")) throw IllegalStateException(root.optString("reason")) else listOf(root)
        else -> emptyList()
    }
    if (list.size != n * n) throw IllegalStateException("Expected ${n * n} points, got ${list.size}")
    val times = list[0].getJSONObject("hourly").getJSONArray("time")
    val hours = times.length()
    fun column(key: String): Array<FloatArray> = Array(n * n) { p ->
        val a = list[p].optJSONObject("hourly")?.optJSONArray(key)
        FloatArray(hours) { i -> if (a == null || i >= a.length() || a.isNull(i)) Float.NaN else a.getDouble(i).toFloat() }
    }
    return Field(
        n, span, lats, lons, List(hours) { LocalDateTime.parse(times.getString(it)) },
        column("precipitation"), column("temperature_2m"), column("wind_speed_10m"), column("wind_direction_10m"), column("cloud_cover"), fetchedAt,
    )
}

class FieldMark(val name: String, val u: Float, val v: Float, val centre: Boolean)

/** The grid sits a little inside the picture, so its edge points are not on the frame. */
private const val INSET = 0.07f

/**
 * The field drawn: the chosen [layer] at [hour], north up. A touch asks
 * about that spot ([onPick], as u/v on the grid).
 */
@Composable
fun FieldView(
    field: Field,
    layer: Layer,
    hour: Int,
    units: Units,
    colors: GraphColors,
    marks: List<FieldMark>,
    picked: Pair<Float, Float>?,
    onPick: (Float, Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tm = rememberTextMeasurer()
    val small = TextStyle(fontSize = 11.sp, color = colors.muted)
    val bright = TextStyle(fontSize = 11.sp, color = colors.text)
    val tempRange = remember(field) { field.range(field.temp) }
    val send by rememberUpdatedState(onPick)
    Canvas(
        modifier
            .pointerInput(Unit) {
                fun at(o: Offset) = send(((o.x / size.width - INSET) / (1 - 2 * INSET)).coerceIn(0f, 1f), ((o.y / size.height - INSET) / (1 - 2 * INSET)).coerceIn(0f, 1f))
                detectTapGestures(onPress = { at(it) })
            }
            .pointerInput(Unit) {
                fun at(o: Offset) = send(((o.x / size.width - INSET) / (1 - 2 * INSET)).coerceIn(0f, 1f), ((o.y / size.height - INSET) / (1 - 2 * INSET)).coerceIn(0f, 1f))
                detectDragGestures { change, _ -> at(change.position) }
            },
    ) {
        val w = size.width; val h = size.height
        fun px(u: Float) = (INSET + u * (1 - 2 * INSET)) * w
        fun py(v: Float) = (INSET + v * (1 - 2 * INSET)) * h
        val cells = 56
        val cw = w / cells; val ch = h / cells
        val a = when (layer) { Layer.RAIN -> field.rain; Layer.WIND -> field.wind; Layer.TEMP -> field.temp; Layer.CLOUD -> field.cloud }
        for (j in 0 until cells) for (i in 0 until cells) {
            // The picture's own u/v, mapped back onto the grid (held at its edge beyond it).
            val u = (((i + 0.5f) / cells - INSET) / (1 - 2 * INSET)).coerceIn(0f, 1f)
            val v = (((j + 0.5f) / cells - INSET) / (1 - 2 * INSET)).coerceIn(0f, 1f)
            val x = field.sample(a, hour, u, v)
            if (x.isNaN()) continue
            val c: Color? = when (layer) {
                Layer.RAIN -> if (x < 0.05f) null else colors.rain.copy(alpha = 0.18f + 0.72f * (x / 4f).coerceAtMost(1f))
                Layer.CLOUD -> colors.text.copy(alpha = x / 100f * 0.5f)
                Layer.WIND -> colors.muted.copy(alpha = (x / 60f).coerceAtMost(1f) * 0.5f)
                Layer.TEMP -> tempRange?.let { (lo, hi) ->
                    val t = if (hi - lo < 0.5f) 0.5f else (x - lo) / (hi - lo)
                    (if (t < 0.5f) lerp(Color(0xFF4A78D0), colors.warmB, t * 2) else lerp(colors.warmB, colors.warmA, (t - 0.5f) * 2)).copy(alpha = 0.78f)
                }
            }
            // Whole pixels, edge to edge: translucent cells that overlap or gap show as a grid of seams.
            if (c != null) {
                val x0 = kotlin.math.floor(i * cw); val y0 = kotlin.math.floor(j * ch)
                drawRect(c, Offset(x0, y0), Size(kotlin.math.floor((i + 1) * cw) - x0, kotlin.math.floor((j + 1) * ch) - y0))
            }
        }

        val n = field.n
        if (layer == Layer.WIND) {
            val reach = (1 - 2 * INSET) * w / (n - 1) * 0.42f
            for (r in 0 until n) for (c in 0 until n) {
                val speed = field.wind[r * n + c].getOrElse(hour) { Float.NaN }
                val from = field.dir[r * n + c].getOrElse(hour) { Float.NaN }
                if (speed.isNaN() || from.isNaN()) continue
                // The wind BLOWS towards the opposite of where it comes from. North is up.
                val to = Math.toRadians(from + 180.0)
                val len = reach * (0.3f + 0.7f * (speed / 40f).coerceAtMost(1f))
                val dx = sin(to).toFloat(); val dy = -cos(to).toFloat()
                val cx = px(c / (n - 1f)); val cy = py(r / (n - 1f))
                val tip = Offset(cx + dx * len, cy + dy * len); val tail = Offset(cx - dx * len, cy - dy * len)
                drawLine(colors.text, tail, tip, 1.6.dp.toPx(), StrokeCap.Round)
                val hd = 5.dp.toPx()
                drawLine(colors.text, tip, Offset(tip.x - (dx * 0.8f - dy * 0.6f) * hd, tip.y - (dy * 0.8f + dx * 0.6f) * hd), 1.6.dp.toPx(), StrokeCap.Round)
                drawLine(colors.text, tip, Offset(tip.x - (dx * 0.8f + dy * 0.6f) * hd, tip.y - (dy * 0.8f - dx * 0.6f) * hd), 1.6.dp.toPx(), StrokeCap.Round)
            }
        }
        if (layer == Layer.TEMP) for (r in 1 until n step 2) for (c in 1 until n step 2) {
            val t = field.temp[r * n + c].getOrElse(hour) { Float.NaN }
            // The centre carries the place's own mark and name.
            if (t.isNaN() || (r == n / 2 && c == n / 2)) continue
            val l = tm.measure(units.temp(t), bright.copy(color = Color(0xFF14110E)), maxLines = 1)
            drawText(l, topLeft = Offset(px(c / (n - 1f)) - l.size.width / 2f, py(r / (n - 1f)) - l.size.height / 2f))
        }

        drawRoundRect(colors.grid, size = size, cornerRadius = CornerRadius(12.dp.toPx()), style = Stroke(1.dp.toPx()))

        // The places you know, to read the pattern against.
        for (m in marks) {
            val o = Offset(px(m.u), py(m.v))
            if (m.centre) drawCircle(colors.text, 5.dp.toPx(), o, style = Stroke(2.dp.toPx()))
            else drawCircle(colors.text, 2.5.dp.toPx(), o)
            val l = tm.measure(m.name, bright, maxLines = 1)
            val tx = (o.x + 8.dp.toPx()).coerceAtMost(max(0f, w - l.size.width - 2f))
            drawText(l, topLeft = Offset(tx, (o.y - l.size.height / 2f).coerceIn(0f, max(0f, h - l.size.height))))
        }
        picked?.let { (u, v) -> drawCircle(colors.warmA, 7.dp.toPx(), Offset(px(u), py(v)), style = Stroke(2.dp.toPx())) }

        // North, and a length to judge by.
        val north = tm.measure("N", small, maxLines = 1)
        drawText(north, topLeft = Offset(w / 2 - north.size.width / 2f, 3.dp.toPx()))
        val bar = field.span.barKm / (2f * field.span.km) * (1 - 2 * INSET) * w
        val by = h - 10.dp.toPx()
        drawLine(colors.muted, Offset(10.dp.toPx(), by), Offset(10.dp.toPx() + bar, by), 2.dp.toPx(), StrokeCap.Round)
        val km = tm.measure("${field.span.barKm} km", small, maxLines = 1)
        drawText(km, topLeft = Offset(10.dp.toPx(), by - km.size.height - 2.dp.toPx()))
    }
}

/** "60 km NE" — how far, and which way, a spot on the grid lies from its centre. */
fun Field.whereIs(u: Float, v: Float): String {
    val dx = (u - 0.5f) * 2 * span.km; val dy = (0.5f - v) * 2 * span.km
    val dist = sqrt(dx * dx + dy * dy)
    if (dist < span.km * 0.06f) return "here"
    val bearing = Math.toDegrees(kotlin.math.atan2(dx.toDouble(), dy.toDouble())).toFloat()
    return "${(dist / 10).toInt() * 10} km ${compass(bearing)}"
}
