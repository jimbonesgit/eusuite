package com.eumeter.widgetkit

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.cos
import kotlin.math.sin

/** The small pictures the family's widgets use: one line weight, one colour (the widget's accent). */
enum class EuGlyph { SUN, MOON, CLOUD, PART_CLOUD, RAIN, SNOW, FOG, STORM, MESSAGE, FOLDER, STAR, CLOCK, PIN, SEARCH, SYNC, CHECK, WARN, LOCK }

object EuGlyphs {
    /** [g] drawn into a [px]-square bitmap in [color]. Drawn, not shipped: any accent, no icon files per app. */
    fun draw(g: EuGlyph, px: Int, color: Int): Bitmap {
        val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val u = px / 24f                       // drawn on a 24-unit square, like an icon grid
        c.scale(u, u)
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color; style = Paint.Style.STROKE; strokeWidth = 1.8f
            strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.FILL }

        fun cloud(dx: Float, dy: Float, k: Float = 1f) {
            val p = Path()
            p.moveTo(dx + 6.5f * k, dy + 17f * k)
            p.arcTo(RectF(dx + 2.5f * k, dy + 10f * k, dx + 10.5f * k, dy + 17f * k), 90f, 180f)
            p.arcTo(RectF(dx + 6.5f * k, dy + 5.5f * k, dx + 16.5f * k, dy + 15f * k), 200f, 150f)
            p.arcTo(RectF(dx + 13.5f * k, dy + 9.5f * k, dx + 21.5f * k, dy + 17f * k), 280f, 170f)
            p.close()
            c.drawPath(p, line)
        }
        fun sun(cx: Float, cy: Float, r: Float, rays: Float) {
            c.drawCircle(cx, cy, r, line)
            for (i in 0 until 8) {
                val a = Math.toRadians(i * 45.0)
                val ca = cos(a).toFloat(); val sa = sin(a).toFloat()
                c.drawLine(cx + ca * (r + 1.6f), cy + sa * (r + 1.6f), cx + ca * (r + rays), cy + sa * (r + rays), line)
            }
        }
        when (g) {
            EuGlyph.SUN -> sun(12f, 12f, 4.2f, 4.4f)
            EuGlyph.MOON -> {
                val p = Path()
                p.addCircle(12f, 12f, 7.5f, Path.Direction.CW)
                val bite = Path().apply { addCircle(15.8f, 9.2f, 6.2f, Path.Direction.CW) }
                p.op(bite, Path.Op.DIFFERENCE)
                c.drawPath(p, line)
            }
            EuGlyph.CLOUD -> cloud(0f, 0f)
            EuGlyph.PART_CLOUD -> { sun(8f, 8f, 2.8f, 3.2f); cloud(3.5f, 5f, 0.9f) }
            EuGlyph.RAIN -> {
                cloud(0f, -3.5f)
                for (x in floatArrayOf(8f, 12f, 16f)) c.drawLine(x, 16.5f, x - 1.4f, 20.5f, line)
            }
            EuGlyph.SNOW -> {
                cloud(0f, -3.5f)
                for (x in floatArrayOf(8f, 12f, 16f)) c.drawCircle(x, 18.6f, 1.05f, fill)
            }
            EuGlyph.FOG -> {
                cloud(0f, -4.5f)
                c.drawLine(5f, 16.5f, 19f, 16.5f, line); c.drawLine(7f, 20f, 17f, 20f, line)
            }
            EuGlyph.STORM -> {
                cloud(0f, -3.5f)
                val p = Path().apply { moveTo(13f, 14.5f); lineTo(10f, 18.5f); lineTo(13f, 18.5f); lineTo(11f, 22f) }
                c.drawPath(p, line)
            }
            EuGlyph.MESSAGE -> {
                val p = Path()
                p.addRoundRect(RectF(3.5f, 4.5f, 20.5f, 16.5f), 3.5f, 3.5f, Path.Direction.CW)
                c.drawPath(p, line)
                val tail = Path().apply { moveTo(8f, 16.5f); lineTo(8f, 20.5f); lineTo(12.5f, 16.5f) }
                c.drawPath(tail, line)
            }
            EuGlyph.FOLDER -> {
                val p = Path().apply {
                    moveTo(3.5f, 7f); lineTo(3.5f, 18f); quadTo(3.5f, 19.5f, 5f, 19.5f); lineTo(19f, 19.5f)
                    quadTo(20.5f, 19.5f, 20.5f, 18f); lineTo(20.5f, 9.5f); quadTo(20.5f, 8f, 19f, 8f); lineTo(12f, 8f)
                    lineTo(10f, 5.5f); lineTo(5f, 5.5f); quadTo(3.5f, 5.5f, 3.5f, 7f); close()
                }
                c.drawPath(p, line)
            }
            EuGlyph.STAR -> {
                val p = Path()
                for (i in 0 until 10) {
                    val r = if (i % 2 == 0) 8.5f else 3.8f
                    val a = Math.toRadians(-90.0 + i * 36.0)
                    val x = 12f + r * cos(a).toFloat(); val y = 12.6f + r * sin(a).toFloat()
                    if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
                }
                p.close(); c.drawPath(p, line)
            }
            EuGlyph.CLOCK -> {
                c.drawCircle(12f, 12f, 8.2f, line)
                c.drawLine(12f, 7.5f, 12f, 12f, line); c.drawLine(12f, 12f, 15.2f, 14f, line)
            }
            EuGlyph.PIN -> {
                val p = Path().apply {
                    moveTo(12f, 21f)
                    cubicTo(7f, 15.5f, 5.5f, 13f, 5.5f, 10f)
                    arcTo(RectF(5.5f, 3.5f, 18.5f, 16.5f), 180f, 180f)
                    cubicTo(18.5f, 13f, 17f, 15.5f, 12f, 21f)
                    close()
                }
                c.drawPath(p, line)
                c.drawCircle(12f, 10f, 2.3f, line)
            }
            EuGlyph.SEARCH -> { c.drawCircle(10.5f, 10.5f, 6f, line); c.drawLine(15f, 15f, 20f, 20f, line) }
            EuGlyph.SYNC -> {
                c.drawArc(RectF(4.5f, 4.5f, 19.5f, 19.5f), 200f, 130f, false, line)
                c.drawArc(RectF(4.5f, 4.5f, 19.5f, 19.5f), 20f, 130f, false, line)
                val a = Path().apply { moveTo(19.6f, 4.6f); lineTo(19.6f, 9.2f); lineTo(15f, 9.2f) }
                val b = Path().apply { moveTo(4.4f, 19.4f); lineTo(4.4f, 14.8f); lineTo(9f, 14.8f) }
                c.drawPath(a, line); c.drawPath(b, line)
            }
            EuGlyph.CHECK -> {
                c.drawCircle(12f, 12f, 8.2f, line)
                val p = Path().apply { moveTo(8.2f, 12.3f); lineTo(11f, 15f); lineTo(16f, 9.5f) }
                c.drawPath(p, line)
            }
            EuGlyph.WARN -> {
                val p = Path().apply { moveTo(12f, 4f); lineTo(21f, 19.5f); lineTo(3f, 19.5f); close() }
                c.drawPath(p, line)
                c.drawLine(12f, 10f, 12f, 14.2f, line); c.drawCircle(12f, 16.8f, 0.9f, fill)
            }
            EuGlyph.LOCK -> {
                val p = Path()
                p.addRoundRect(RectF(5.5f, 10.5f, 18.5f, 20f), 2.2f, 2.2f, Path.Direction.CW)
                c.drawPath(p, line)
                c.drawArc(RectF(8f, 4f, 16f, 13f), 180f, 180f, false, line)
                c.drawLine(8f, 8.5f, 8f, 10.5f, line); c.drawLine(16f, 8.5f, 16f, 10.5f, line)
            }
        }
        return bmp
    }
}
