package com.eumeter.look

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp

/**
 * THE GLOWING ORB: eumeter's notification orb, and the piece dragged on the
 * family's ring screen (ui-core/src/phone …/alarm/RingScreen.kt). Here, in
 * the family look, since 2026-11-21 so euclock — which compiles eu-look but
 * not ui-core's home surface — draws the very same orb when it rings alone.
 * ui-core's `drawNotificationOrb` is this.
 *
 * Centred on [center]; free to spill past the bounds it is drawn in.
 */
fun DrawScope.drawEuOrb(center: Offset, radius: Float, alpha: Float = 1f) = drawCircle(
    brush = Brush.radialGradient(*EU_ORB_STOPS, center = center, radius = radius),
    radius = radius, center = center, alpha = alpha,
)

/**
 * The orb's colour along its radius: cream heart → yellow → gold → amber.
 * NO ORANGE (Jim, 2026-11-17: the "orange clouds … a bit too orange").
 * It used to run yellow → amber → the logo's orange-red at the rim, and
 * since the rim is where the light is thinnest and widest, the haze each
 * orb threw over its corner was the reddest thing on the home. Now the
 * haze is the amber every other accent is; the logo's orange stays in
 * the marks.
 */
val EU_ORB_HUES = listOf(
    0f to Color(0xFFFFF6C8),
    0.18f to EuPalette.ArcHigh,
    0.45f to EuPalette.GoldBright,
    0.8f to EuPalette.AmberGlow,
)

/** Light falls off smoothly from a strong, solid centre to nothing at the
 *  rim (a Gaussian, pinned to zero at the edge) — sampled finely so no
 *  step reads as a ring. */
private val EU_ORB_STOPS: Array<Pair<Float, Color>> = Array(33) { i ->
    val t = i / 32f
    val k = EU_ORB_HUES.indexOfLast { it.first <= t }
    val hue = if (k == EU_ORB_HUES.lastIndex) EU_ORB_HUES[k].second else {
        val (t0, c0) = EU_ORB_HUES[k]; val (t1, c1) = EU_ORB_HUES[k + 1]
        lerp(c0, c1, (t - t0) / (t1 - t0))
    }
    val a = (1.25f * kotlin.math.exp(-3.2f * t * t) * (1f - t * t)).coerceIn(0f, 1f)
    t to hue.copy(alpha = a)
}
