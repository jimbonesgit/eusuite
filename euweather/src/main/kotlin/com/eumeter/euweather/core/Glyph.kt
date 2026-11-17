package com.eumeter.euweather.core

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.cos
import kotlin.math.sin

/**
 * The sky as a small mark in the family's own parts — the same cloud, sun
 * and dial dots as the app's icon: a sun is the dial ringed by its dots,
 * rain is the dots falling. Drawn, not a font, so it is the same everywhere.
 *
 * WHAT is drawn is said once, as plain figures ([skyParts]); this draws them
 * with Compose, and the home-screen widgets draw the very same parts onto a
 * bitmap (Widget.kt) — so a widget's sky is the app's sky, shape for shape.
 *
 * [trace] (a day's — see [daySky]): a little falls from this sky. One drop
 * (a flake for SNOW) under a partly or a cloudy sky, where rain proper has
 * three under a cloud alone.
 */
@Composable
fun SkyGlyph(sky: Sky, warmA: Color, warmB: Color, cool: Color, modifier: Modifier = Modifier, night: Boolean = false, trace: Sky? = null) {
    val parts = remember(sky, night, trace) { skyParts(sky, night, trace) }
    Canvas(modifier) {
        val u = size.minDimension
        val warm = Brush.horizontalGradient(listOf(warmA, warmB), 0f, size.width)
        fun ink(i: SkyInk): Brush = when (i) { SkyInk.WARM -> warm; SkyInk.GOLD -> SolidColor(warmB); SkyInk.COOL -> SolidColor(cool) }
        for (p in parts) when (p) {
            is SkyPart.Disc -> if (p.stroke > 0f) drawCircle(ink(p.ink), p.r * u, Offset(p.cx * u, p.cy * u), style = Stroke(p.stroke * u)) else drawCircle(ink(p.ink), p.r * u, Offset(p.cx * u, p.cy * u))
            is SkyPart.Bar -> drawLine(ink(p.ink), Offset(p.x0 * u, p.y0 * u), Offset(p.x1 * u, p.y1 * u), p.width * u, StrokeCap.Round)
            is SkyPart.Block -> drawRect(ink(p.ink), Offset(p.x * u, p.y * u), Size(p.w * u, p.h * u))
            is SkyPart.Crescent -> {
                val disc = Path().apply { addOval(Rect(Offset(p.cx * u, p.cy * u), p.r * u)) }
                val bite = Path().apply { addOval(Rect(Offset(p.biteX * u, p.biteY * u), p.biteR * u)) }
                drawPath(Path().apply { op(disc, bite, PathOperation.Difference) }, ink(p.ink))
            }
            is SkyPart.Shape -> drawPath(Path().apply {
                for (k in p.points.indices step 2) if (k == 0) moveTo(p.points[0] * u, p.points[1] * u) else lineTo(p.points[k] * u, p.points[k + 1] * u)
                close()
            }, ink(p.ink))
        }
    }
}

/** What a part of a sky mark is drawn in: the warm pair (a run from the one to the other across the mark), its gold end alone, or the one cool colour (what falls). */
enum class SkyInk { WARM, GOLD, COOL }

/** One part of a sky mark, in fractions of the mark's side (0..1 from its top-left). */
sealed class SkyPart {
    /** A filled disc — or, with [stroke], a ring of that width. */
    class Disc(val cx: Float, val cy: Float, val r: Float, val ink: SkyInk, val stroke: Float = 0f) : SkyPart()
    /** A round-ended line. */
    class Bar(val x0: Float, val y0: Float, val x1: Float, val y1: Float, val width: Float, val ink: SkyInk) : SkyPart()
    class Block(val x: Float, val y: Float, val w: Float, val h: Float, val ink: SkyInk) : SkyPart()
    /** A crescent: a disc less a second disc ([biteX], [biteY], [biteR]) set off to its upper right. */
    class Crescent(val cx: Float, val cy: Float, val r: Float, val ink: SkyInk) : SkyPart() {
        val biteX: Float get() = cx + r * 0.5f
        val biteY: Float get() = cy - r * 0.3f
        val biteR: Float get() = r * 0.95f
    }
    /** A filled outline through [points] (x, y, x, y, …). */
    class Shape(val points: FloatArray, val ink: SkyInk) : SkyPart()
}

/**
 * THE SKY MARK FOR [sky], as its parts — the one place its shape is decided.
 * No drawing library here: the app's Canvas and a widget's bitmap both draw
 * from this list.
 */
fun skyParts(sky: Sky, night: Boolean = false, trace: Sky? = null): List<SkyPart> = buildList {
    fun sun(cx: Float, cy: Float, r: Float, ring: Float, dots: Int = 8) {
        add(SkyPart.Disc(cx, cy, r, SkyInk.WARM))
        for (k in 0 until dots) {
            val a = Math.toRadians(360.0 / dots * k - 90.0)
            add(SkyPart.Disc(cx + ring * cos(a).toFloat(), cy + ring * sin(a).toFloat(), r * 0.22f, SkyInk.GOLD))
        }
    }
    // At night the sun is a moon: the same disc with a bite out of it, and no rays.
    fun moon(cx: Float, cy: Float, r: Float) { add(SkyPart.Crescent(cx, cy, r, SkyInk.WARM)) }
    // The icon's cloud: three bumps (r 9 / 12 / 10) on a flat base, on a 44-wide, 28-tall cloud; [w] wide, centred on ([cx], [cy]).
    fun cloud(cx: Float, cy: Float, w: Float) {
        val k = w / 44f
        val left = cx - w / 2; val top = cy - 14f * k
        add(SkyPart.Disc(left + 9f * k, top + 19f * k, 9f * k, SkyInk.WARM))
        add(SkyPart.Disc(left + 21f * k, top + 12f * k, 12f * k, SkyInk.WARM))
        add(SkyPart.Disc(left + 34f * k, top + 18f * k, 10f * k, SkyInk.WARM))
        add(SkyPart.Block(left + 9f * k, top + 16f * k, 25f * k, 12f * k, SkyInk.WARM))
    }
    if (trace != null) {
        // Drawn a little higher than the dry marks, to leave the drop its room.
        val x = if (sky == Sky.PARTLY) {
            if (night) moon(0.64f, 0.28f, 0.17f) else sun(0.64f, 0.29f, 0.13f, 0.25f)
            cloud(0.42f, 0.5f, 0.6f)
            0.42f
        } else {
            cloud(0.5f, 0.4f, 0.76f)
            0.5f
        }
        if (trace == Sky.SNOW) add(SkyPart.Disc(x, 0.84f, 0.05f, SkyInk.COOL, stroke = 0.035f)) else add(SkyPart.Disc(x, 0.84f, 0.06f, SkyInk.COOL))
        return@buildList
    }
    when (sky) {
        Sky.CLEAR -> if (night) moon(0.5f, 0.5f, 0.27f) else sun(0.5f, 0.5f, 0.2f, 0.38f)
        Sky.PARTLY -> {
            if (night) moon(0.62f, 0.36f, 0.19f) else sun(0.62f, 0.36f, 0.15f, 0.28f)
            cloud(0.42f, 0.62f, 0.62f)
        }
        Sky.CLOUD, Sky.UNKNOWN -> cloud(0.5f, 0.52f, 0.8f)
        Sky.FOG -> for (k in 0..2) {
            val y = 0.32f + 0.18f * k
            add(SkyPart.Bar(0.18f + 0.06f * (k % 2), y, 0.82f - 0.06f * ((k + 1) % 2), y, 0.08f, SkyInk.WARM))
        }
        Sky.DRIZZLE, Sky.RAIN, Sky.SNOW, Sky.THUNDER -> {
            cloud(0.5f, 0.4f, 0.76f)
            when (sky) {
                Sky.THUNDER -> add(SkyPart.Shape(floatArrayOf(0.54f, 0.6f, 0.4f, 0.8f, 0.5f, 0.8f, 0.44f, 0.98f, 0.62f, 0.74f, 0.52f, 0.74f), SkyInk.GOLD))
                Sky.SNOW -> for (k in 0..2) add(SkyPart.Disc(0.3f + 0.2f * k, 0.8f, 0.045f, SkyInk.COOL, stroke = 0.03f))
                else -> {
                    val n = if (sky == Sky.DRIZZLE) 2 else 3
                    for (k in 0 until n) add(SkyPart.Disc((if (n == 2) 0.4f else 0.3f) + 0.2f * k, 0.8f, 0.055f, SkyInk.COOL))
                }
            }
        }
    }
}

/**
 * THE WIND AS AN ARROW that flies with it: it points where the air is
 * GOING, for a wind that comes FROM [from] degrees (which is how forecasts
 * report it) — so a south-westerly points north-east, the way the weather
 * it carries will travel. Nothing is drawn when the direction is unknown.
 */
@Composable
fun WindArrow(from: Float, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        if (from.isNaN()) return@Canvas
        val to = Math.toRadians(windTo(from).toDouble())
        val r = size.minDimension * 0.42f
        val c = Offset(size.width / 2, size.height / 2)
        // Unit vectors: along the arrow (screen y runs down), and across it.
        val ax = sin(to).toFloat(); val ay = -cos(to).toFloat()
        val tip = Offset(c.x + ax * r, c.y + ay * r); val tail = Offset(c.x - ax * r, c.y - ay * r)
        val w = size.minDimension * 0.1f
        drawLine(color, tail, tip, w, StrokeCap.Round)
        val back = r * 0.62f; val side = r * 0.42f
        for (s in listOf(-1f, 1f)) drawLine(color, tip, Offset(tip.x - ax * back + -ay * side * s, tip.y - ay * back + ax * side * s), w, StrokeCap.Round)
    }
}
