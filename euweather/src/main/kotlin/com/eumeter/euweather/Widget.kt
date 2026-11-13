package com.eumeter.euweather

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.os.Bundle
import android.text.format.DateFormat
import android.view.View
import android.widget.RemoteViews
import com.eumeter.euweather.core.Forecast
import com.eumeter.euweather.core.at
import com.eumeter.euweather.core.phrase
import kotlin.concurrent.thread
import kotlin.math.max

/**
 * THE HOME-SCREEN WIDGET: the place, the temperature, the one plain
 * sentence — and, when it is given the height, the next day as the app's
 * graph in small (temperature line, rain bars). A tap opens euweather.
 *
 * It only ever DRAWS what is kept (Store.cached); the fetching is the
 * hourly job's (Background.kt), which a placed widget switches on.
 */
class WeatherWidget : AppWidgetProvider() {

    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) = async { Refresher.arm(ctx); for (id in ids) draw(ctx, mgr, id) }

    override fun onAppWidgetOptionsChanged(ctx: Context, mgr: AppWidgetManager, id: Int, options: Bundle) = async { draw(ctx, mgr, id) }

    override fun onEnabled(ctx: Context) = Refresher.arm(ctx)

    // Runs after the last one is gone: with nothing to tell either, the job stops.
    override fun onDisabled(ctx: Context) = Refresher.arm(ctx)

    /** Reading the kept forecast is file work: off the main thread, the broadcast held open. */
    private fun async(work: () -> Unit) {
        val pending = goAsync()
        thread(name = "euweather-widget") { try { work() } catch (e: Exception) { } finally { pending.finish() } }
    }

    companion object {
        private fun ids(ctx: Context, mgr: AppWidgetManager): IntArray = mgr.getAppWidgetIds(ComponentName(ctx, WeatherWidget::class.java))

        fun count(ctx: Context): Int = runCatching { ids(ctx, AppWidgetManager.getInstance(ctx)).size }.getOrDefault(0)

        /** Redraws every placed widget from what is kept. Blocking (reads a file). */
        fun updateAll(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx) ?: return
            for (id in ids(ctx, mgr)) runCatching { draw(ctx, mgr, id) }
        }

        private fun draw(ctx: Context, mgr: AppWidgetManager, id: Int) {
            val store = Store(ctx)
            val place = store.selected
            val f = place?.let { store.cached(it) }
            val v = RemoteViews(ctx.packageName, R.layout.widget)
            v.setOnClickPendingIntent(
                R.id.root,
                PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
            )
            val nowF = f?.indexAt(System.currentTimeMillis()) ?: Float.NaN
            when {
                place == null -> { v.setTextViewText(R.id.place, "euweather"); v.setTextViewText(R.id.temp, ""); v.setTextViewText(R.id.phrase, "Choose a place") }
                f == null || nowF.isNaN() -> {
                    // Nothing kept, or what is kept has run out: say so plainly, never an old number.
                    v.setTextViewText(R.id.place, place.name); v.setTextViewText(R.id.temp, "–"); v.setTextViewText(R.id.phrase, "")
                }
                else -> {
                    val h24 = DateFormat.is24HourFormat(ctx)
                    v.setTextViewText(R.id.place, place.name)
                    v.setTextViewText(R.id.temp, store.units.temp(f.hourly.temp.at(nowF)))
                    v.setTextViewText(R.id.phrase, phrase(f, nowF.toInt()) { clockText(it.hour, it.minute, h24) })
                }
            }
            val o = mgr.getAppWidgetOptions(id)
            val d = ctx.resources.displayMetrics.density
            val wDp = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
            val hDp = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)
            // One short row has no room for the place's name above the temperature.
            v.setViewVisibility(R.id.place, if (hDp in 1..69) View.GONE else View.VISIBLE)
            // The graph needs room under the text; a one-row widget is text alone.
            if (f != null && !nowF.isNaN() && hDp >= 110 && wDp >= 100) {
                val w = ((wDp - 24) * d).toInt().coerceIn(120, 900)
                val hh = ((hDp - 84) * d).toInt().coerceIn(40, 500)
                v.setImageViewBitmap(R.id.graph, sparkline(f, nowF.toInt(), w, hh, d))
                v.setViewVisibility(R.id.graph, View.VISIBLE)
            } else v.setViewVisibility(R.id.graph, View.GONE)
            mgr.updateAppWidget(id, v)
        }

        /** The next 24 hours in small: the app's graph without its words. */
        private fun sparkline(f: Forecast, now: Int, w: Int, hgt: Int, d: Float): Bitmap {
            val h = f.hourly
            val end = minOf(h.size - 1, now + 24)
            val n = max(1, end - now)
            val bmp = Bitmap.createBitmap(w, hgt, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            fun x(i: Int) = (i - now).toFloat() / n * w
            val rain = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xBF6FA8FF.toInt() }
            val rainMax = max(4f, (now..end).maxOf { if (h.rain[it].isNaN()) 0f else h.rain[it] })
            for (i in now + 1..end) {
                val r = h.rain[i]
                if (r.isNaN() || r <= 0f) continue
                c.drawRect(x(i - 1) + 1f, hgt - r / rainMax * hgt * 0.45f, x(i) - 1f, hgt.toFloat(), rain)
            }
            var lo = Float.MAX_VALUE; var hi = -Float.MAX_VALUE
            for (i in now..end) if (!h.temp[i].isNaN()) { lo = minOf(lo, h.temp[i]); hi = maxOf(hi, h.temp[i]) }
            if (lo > hi) return bmp
            if (hi - lo < 4f) { val mid = (hi + lo) / 2; lo = mid - 2f; hi = mid + 2f }
            val pad = 3f * d
            val line = Path()
            var pen = false
            for (i in now..end) {
                val t = h.temp[i]
                if (t.isNaN()) { pen = false; continue }
                val y = hgt - pad - (t - lo) / (hi - lo) * (hgt - 2 * pad)
                if (pen) line.lineTo(x(i), y) else line.moveTo(x(i), y)
                pen = true
            }
            c.drawPath(line, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = 2.5f * d; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
                shader = LinearGradient(0f, 0f, w.toFloat(), 0f, 0xFFFD5F3A.toInt(), 0xFFFBB82E.toInt(), Shader.TileMode.CLAMP)
            })
            return bmp
        }
    }
}
