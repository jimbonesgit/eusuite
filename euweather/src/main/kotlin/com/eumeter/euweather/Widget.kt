package com.eumeter.euweather

import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.text.format.DateFormat
import com.eumeter.euweather.core.Forecast
import com.eumeter.euweather.core.Sky
import com.eumeter.euweather.core.SkyInk
import com.eumeter.euweather.core.SkyPart
import com.eumeter.euweather.core.skyParts
import com.eumeter.euweather.core.at
import com.eumeter.euweather.core.daySky
import com.eumeter.euweather.core.phrase
import com.eumeter.widgetkit.EuFace
import com.eumeter.widgetkit.EuWidgetProvider
import com.eumeter.widgetkit.EuWidgets
import com.eumeter.widgetkit.withAlpha
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.max

/**
 * THE HOME-SCREEN WIDGETS — real Android app widgets on the family's shared
 * face (:eu-widget-kit), so any launcher can hold them and each wears the
 * colours chosen for it:
 *
 *  - [WeatherWidget] — NOW: the sky, the temperature, the one plain
 *    sentence, and what falls in the next six hours. On one cell: sky and
 *    temperature. Given height it adds the next day as a graph.
 *  - [WeatherGraphWidget] — the wider one: the same line of now over the
 *    next 24 hours as a graph (temperature line, rain bars, the hours named)
 *    and, where there is height, the coming days under it.
 *
 * They only ever DRAW what is kept (Store.cached) — no network here; the
 * fetching is the hourly job's (Background.kt), which a placed widget
 * switches on. A tap opens euweather.
 */
open class WeatherWidget : EuWidgetProvider() {
    /** The graph widget leads with its graph; this one with its words. */
    protected open val graphFirst: Boolean = false

    // A redraw from the host (after its restart too) is also the moment to make sure the hourly job stands.
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) { Refresher.arm(ctx); super.onUpdate(ctx, mgr, ids) }

    // The first one placed starts the hourly job; the last one gone lets it stop.
    override fun onPlacedChanged(ctx: Context) = Refresher.arm(ctx)

    override fun draw(ctx: Context, face: EuFace) {
        val store = Store(ctx)
        // The HOME place (Places chooses it), not whichever page was last looked at.
        val place = store.home
        val f = place?.let { store.cached(it) }
        face.tap(EuFace.open(ctx, MainActivity::class.java))
        val nowF = f?.indexAt(System.currentTimeMillis()) ?: Float.NaN
        // The sky is the APP's own mark (core/Glyph.kt's parts), in this widget's accent.
        fun sky(sky: Sky, night: Boolean = false) = face.glyph(skyBitmap(sky, night, null, (30 * face.density).toInt().coerceAtLeast(24), face.tones.accent, RAIN_BLUE))
        if (place == null) {
            sky(Sky.PARTLY)
            if (face.tile) face.title("Weather") else { face.title("euweather"); face.side("Choose a place") }
            return
        }
        if (f == null || nowF.isNaN()) {
            // Nothing kept, or what is kept has run out: say so plainly, never an old number.
            face.title(place.name); sky(Sky.CLOUD); face.value("–")
            if (f != null) face.side("Open to refresh")
            return
        }
        val now = nowF.toInt()
        val h24 = store.h24(DateFormat.is24HourFormat(ctx))
        val (nowSky, night) = skyAt(f, now)
        face.title(place.name)
        sky(nowSky, night)
        face.value(store.units.temp(f.hourly.temp.at(nowF)))
        if (face.tile) return
        val size = face.size
        val plan = widgetLines(size.w, size.h, graphFirst, phrase(f, now) { clockText(it.hour, it.minute, h24) }, rainAheadText(f, now, store.units))
        face.side(plan.side)
        face.detail(plan.under)
        // Title 16 + value row 40 + edges 16 (+ 4 above the graph); the line under the value is 16 more.
        val used = 16 + 40 + 16 + 4 + (if (plan.under != null) 16 else 0)
        val room = face.graphSize(used) ?: return
        if (!graphFirst && !size.tall) return
        face.graph(graph(f, now, room.first, room.second, face.density, face, h24, days = graphFirst || size.h >= 200))
    }

    /**
     * The next 24 hours in small — the app's graph without its words: rain
     * as bars from the floor, the temperature as a line in the accent, the
     * hours named along the bottom. With [days] and the height for it, the
     * coming days sit under it: name, sky, high and low.
     */
    private fun graph(f: Forecast, now: Int, w: Int, hgt: Int, d: Float, face: EuFace, h24: Boolean, days: Boolean): Bitmap {
        val t = face.tones
        val bmp = Bitmap.createBitmap(w, hgt, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = t.muted; textSize = 10f * d; textAlign = Paint.Align.CENTER }
        val h = f.hourly
        val coming = f.days.filter { it.date > h.time[now].toLocalDate() }
        // The days' strip only when there ARE days to come (a forecast at its last day has none: no empty band).
        val strip = if (days && hgt >= 84 * d && coming.isNotEmpty()) 40f * d else 0f
        val axis = if (hgt - strip >= 44 * d) 13f * d else 0f
        val plotH = hgt - strip - axis
        val end = minOf(h.size - 1, now + 24)
        val n = max(1, end - now)
        fun x(i: Int) = (i - now).toFloat() / n * w

        // Rain: bars from the floor, on a scale that never makes a drizzle look like a storm.
        val rain = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(RAIN_BLUE, 0.75f) }
        val snow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(0xFFC5DCFF.toInt(), 0.9f) }
        val rainMax = max(4f, (now..end).maxOf { if (h.rain[it].isNaN()) 0f else h.rain[it] })
        for (i in now + 1..end) {
            val r = h.rain[i]
            if (r.isNaN() || r <= 0f) continue
            c.drawRect(x(i - 1) + 1f, plotH - r / rainMax * plotH * 0.45f, x(i) - 1f, plotH, rain)
            // what of it fell as snow, as its water: the bar's top, pale (as the app's graph draws it)
            val sw = minOf(r, com.eumeter.euweather.core.snowWater(h.snow.getOrElse(i) { Float.NaN }))
            if (sw >= 0.05f) c.drawRect(x(i - 1) + 1f, plotH - r / rainMax * plotH * 0.45f, x(i) - 1f, plotH - (r - sw) / rainMax * plotH * 0.45f, snow)
        }
        // Temperature: one line in the widget's accent.
        var lo = Float.MAX_VALUE; var hi = -Float.MAX_VALUE
        for (i in now..end) if (!h.temp[i].isNaN()) { lo = minOf(lo, h.temp[i]); hi = maxOf(hi, h.temp[i]) }
        if (lo <= hi) {
            if (hi - lo < 4f) { val mid = (hi + lo) / 2; lo = mid - 2f; hi = mid + 2f }
            val pad = 3f * d
            val line = Path()
            var pen = false
            for (i in now..end) {
                val v = h.temp[i]
                if (v.isNaN()) { pen = false; continue }
                val y = plotH - pad - (v - lo) / (hi - lo) * (plotH - 2 * pad)
                if (pen) line.lineTo(x(i), y) else line.moveTo(x(i), y)
                pen = true
            }
            c.drawPath(line, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = 2.5f * d; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
                color = t.accent
            })
        }
        // The hours, named every six along the bottom (never at the very edges, where a name would be cut).
        if (axis > 0f) for (i in now + 1 until end) {
            val time = h.time[i]
            if (time.hour % 6 != 0) continue
            val px = x(i)
            if (px < 16 * d || px > w - 16 * d) continue
            c.drawText(clockText(time.hour, 0, h24), px, plotH + axis - 2f * d, label)
        }
        // The coming days: name, sky, high / low — as many as have the width.
        if (strip > 0f) {
            val rule = Paint().apply { color = withAlpha(t.text, 0.12f); strokeWidth = 1f }
            c.drawLine(0f, hgt - strip + 2f * d, w.toFloat(), hgt - strip + 2f * d, rule)
            val count = minOf(coming.size, (w / (54 * d)).toInt().coerceAtLeast(1), 6)
            val cell = w.toFloat() / count
            val name = Paint(label).apply { textAlign = Paint.Align.LEFT }
            val temps = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = t.text; textSize = 11f * d; textAlign = Paint.Align.LEFT }
            val icon = (16 * d).toInt()
            val units = Store(face.context).units
            for (k in 0 until count) {
                val day = coming[k]
                val left = cell * k + 2f * d
                val top = hgt - strip + 6f * d
                val mark = daySky(f, day)
                c.drawBitmap(skyBitmap(mark.sky, false, mark.trace, icon, t.accent, RAIN_BLUE), left, top + 1f * d, null)
                c.drawText(day.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()), left + icon + 3f * d, top + 12f * d, name)
                c.drawText("${units.temp(day.max)} ${units.temp(day.min)}", left, top + 30f * d, temps)
            }
        }
        return bmp
    }

    companion object {
        /** How many are placed, of either kind (the hourly job runs while this is not zero). */
        fun count(ctx: Context): Int = EuWidgets.count(ctx, WeatherWidget::class.java) + EuWidgets.count(ctx, WeatherGraphWidget::class.java)

        /** Redraws every placed widget from what is kept now. */
        fun updateAll(ctx: Context) {
            EuWidgets.refresh(ctx, WeatherWidget::class.java)
            EuWidgets.refresh(ctx, WeatherGraphWidget::class.java)
        }
    }
}

/** The wider widget: hours as a graph, days under it. Same data, same tap; its own default size. */
class WeatherGraphWidget : WeatherWidget() {
    override val graphFirst: Boolean = true
}

/** What falls, on a widget: the app's rain blue (dark theme's), whatever the widget's own tones. */
internal const val RAIN_BLUE = 0xFF6FA8FF.toInt()

/**
 * THE APP'S SKY MARK ON A BITMAP: the same parts the app draws
 * ([skyParts], core/Glyph.kt) — the sun ringed by its dots, the three-bump
 * cloud, the dots falling — so a widget shows the very shape the app shows
 * for a condition. The warm parts take [warm] (the widget's accent), what
 * falls takes [cool].
 */
internal fun skyBitmap(sky: Sky, night: Boolean, trace: Sky?, px: Int, warm: Int, cool: Int): Bitmap {
    val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val u = px.toFloat()
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    fun ink(i: SkyInk, stroke: Float = 0f, round: Boolean = false): Paint = paint.apply {
        color = if (i == SkyInk.COOL) cool else warm
        style = if (stroke > 0f) Paint.Style.STROKE else Paint.Style.FILL
        strokeWidth = stroke * u
        strokeCap = if (round) Paint.Cap.ROUND else Paint.Cap.BUTT
    }
    for (p in skyParts(sky, night, trace)) when (p) {
        is SkyPart.Disc -> c.drawCircle(p.cx * u, p.cy * u, p.r * u, ink(p.ink, p.stroke))
        is SkyPart.Bar -> c.drawLine(p.x0 * u, p.y0 * u, p.x1 * u, p.y1 * u, ink(p.ink, p.width, round = true))
        is SkyPart.Block -> c.drawRect(p.x * u, p.y * u, (p.x + p.w) * u, (p.y + p.h) * u, ink(p.ink))
        is SkyPart.Crescent -> {
            val disc = Path().apply { addCircle(p.cx * u, p.cy * u, p.r * u, Path.Direction.CW) }
            val bite = Path().apply { addCircle(p.biteX * u, p.biteY * u, p.biteR * u, Path.Direction.CW) }
            disc.op(bite, Path.Op.DIFFERENCE)
            c.drawPath(disc, ink(p.ink))
        }
        is SkyPart.Shape -> c.drawPath(Path().apply {
            for (k in p.points.indices step 2) if (k == 0) moveTo(p.points[0] * u, p.points[1] * u) else lineTo(p.points[k] * u, p.points[k + 1] * u)
            close()
        }, ink(p.ink))
    }
    return bmp
}
