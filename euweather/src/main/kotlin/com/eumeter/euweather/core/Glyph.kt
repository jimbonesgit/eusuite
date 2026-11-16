package com.eumeter.euweather.core

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.cos
import kotlin.math.sin

/**
 * The sky as a small mark in the family's own parts — the same cloud, sun
 * and dial dots as the app's icon: a sun is the dial ringed by its dots,
 * rain is the dots falling. Drawn, not a font, so it is the same everywhere.
 *
 * [trace] (a day's — see [daySky]): a little falls from this sky. One drop
 * (a flake for SNOW) under a partly or a cloudy sky, where rain proper has
 * three under a cloud alone.
 */
@Composable
fun SkyGlyph(sky: Sky, warmA: Color, warmB: Color, cool: Color, modifier: Modifier = Modifier, night: Boolean = false, trace: Sky? = null) {
    Canvas(modifier) {
        val u = size.minDimension
        val warm = Brush.horizontalGradient(listOf(warmA, warmB), 0f, size.width)
        if (trace != null) {
            // Drawn a little higher than the dry marks, to leave the drop its room.
            val x = if (sky == Sky.PARTLY) {
                if (night) moon(u * 0.64f, u * 0.28f, u * 0.17f, warm) else sun(u * 0.64f, u * 0.29f, u * 0.13f, u * 0.25f, 8, warm, warmB)
                cloud(u * 0.42f, u * 0.5f, u * 0.6f, warm)
                u * 0.42f
            } else {
                cloud(u * 0.5f, u * 0.4f, u * 0.76f, warm)
                u * 0.5f
            }
            if (trace == Sky.SNOW) drawCircle(cool, u * 0.05f, Offset(x, u * 0.84f), style = Stroke(u * 0.035f))
            else drawCircle(cool, u * 0.06f, Offset(x, u * 0.84f))
            return@Canvas
        }
        when (sky) {
            // At night a clear sky is a moon, not a sun: the same disc with a bite out of it, and no rays.
            Sky.CLEAR -> if (night) moon(u * 0.5f, u * 0.5f, u * 0.27f, warm) else sun(u * 0.5f, u * 0.5f, u * 0.2f, u * 0.38f, 8, warm, warmB)
            Sky.PARTLY -> {
                if (night) moon(u * 0.62f, u * 0.36f, u * 0.19f, warm) else sun(u * 0.62f, u * 0.36f, u * 0.15f, u * 0.28f, 8, warm, warmB)
                cloud(u * 0.42f, u * 0.62f, u * 0.62f, warm)
            }
            Sky.CLOUD, Sky.UNKNOWN -> cloud(u * 0.5f, u * 0.52f, u * 0.8f, warm)
            Sky.FOG -> for (k in 0..2) {
                val y = u * (0.32f + 0.18f * k)
                drawLine(warm, Offset(u * (0.18f + 0.06f * (k % 2)), y), Offset(u * (0.82f - 0.06f * ((k + 1) % 2)), y), u * 0.08f, StrokeCap.Round)
            }
            Sky.DRIZZLE, Sky.RAIN, Sky.SNOW, Sky.THUNDER -> {
                cloud(u * 0.5f, u * 0.4f, u * 0.76f, warm)
                when (sky) {
                    Sky.THUNDER -> drawPath(Path().apply {
                        moveTo(u * 0.54f, u * 0.6f); lineTo(u * 0.4f, u * 0.8f); lineTo(u * 0.5f, u * 0.8f)
                        lineTo(u * 0.44f, u * 0.98f); lineTo(u * 0.62f, u * 0.74f); lineTo(u * 0.52f, u * 0.74f); close()
                    }, warmB)
                    Sky.SNOW -> for (k in 0..2) drawCircle(cool, u * 0.045f, Offset(u * (0.3f + 0.2f * k), u * 0.8f), style = Stroke(u * 0.03f))
                    else -> {
                        val n = if (sky == Sky.DRIZZLE) 2 else 3
                        for (k in 0 until n) drawCircle(cool, u * 0.055f, Offset(u * ((if (n == 2) 0.4f else 0.3f) + 0.2f * k), u * 0.8f))
                    }
                }
            }
        }
    }
}

/** A crescent: a disc less a second disc set off to its upper right. */
private fun DrawScope.moon(cx: Float, cy: Float, r: Float, body: Brush) {
    val disc = Path().apply { addOval(androidx.compose.ui.geometry.Rect(cx - r, cy - r, cx + r, cy + r)) }
    val bite = Path().apply { addOval(androidx.compose.ui.geometry.Rect(cx - r * 0.45f, cy - r * 1.25f, cx + r * 1.45f, cy + r * 0.65f)) }
    drawPath(Path().apply { op(disc, bite, androidx.compose.ui.graphics.PathOperation.Difference) }, body)
}

private fun DrawScope.sun(cx: Float, cy: Float, r: Float, ring: Float, dots: Int, body: Brush, dot: Color) {
    drawCircle(body, r, Offset(cx, cy))
    for (k in 0 until dots) {
        val a = Math.toRadians(360.0 / dots * k - 90.0)
        drawCircle(dot, r * 0.22f, Offset(cx + ring * cos(a).toFloat(), cy + ring * sin(a).toFloat()))
    }
}

/** The icon's cloud: three bumps on a flat base, [w] wide, centred on ([cx], [cy]). */
private fun DrawScope.cloud(cx: Float, cy: Float, w: Float, body: Brush) {
    // The icon's proportions: bumps r 9 / 12 / 10 on a 44-wide, 28-tall cloud.
    val k = w / 44f
    val left = cx - w / 2; val top = cy - 14f * k
    drawCircle(body, 9f * k, Offset(left + 9f * k, top + 19f * k))
    drawCircle(body, 12f * k, Offset(left + 21f * k, top + 12f * k))
    drawCircle(body, 10f * k, Offset(left + 34f * k, top + 18f * k))
    drawRoundRect(body, Offset(left + 9f * k, top + 16f * k), Size(25f * k, 12f * k), CornerRadius(1f, 1f))
}
