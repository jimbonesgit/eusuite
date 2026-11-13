package com.eumeter.app.ui.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import kotlin.math.roundToInt

/**
 * HOW EUMETER MOVES (Jim, 2026-10-30 — chosen in Settings' animation
 * playground, AnimationPlayground.kt): an app ZOOMS out of its panel, a
 * drawer GROWS from its panel, a room opens through its DOOR (the panel
 * swings open on a dark opening), a cabinet PULLS open like a filing
 * drawer. Settings › Motion › Classic turns all of it back to the instant
 * overlays and the plain crossfade. Each is a couple of animated floats,
 * about a quarter second — Android's own grow-from-icon is the yardstick.
 */
val LocalExpressiveMotion = compositionLocalOf { true }

/**
 * Where the last panel was pressed, in window coordinates, and its colour:
 * what a launch, a drawer or a door animates out of. Set on every press on
 * home; read once, and only while fresh, so a stale press never animates
 * something it did not open.
 */
object MotionAnchor {
    private var rect: Rect? = null
    private var color: Color = Color.Unspecified
    private var at = 0L

    fun set(r: Rect, c: Color) { rect = r; color = c; at = System.currentTimeMillis() }

    /** The fresh press, left in place (the work task's launch reads it
     *  for its scale-up without stealing it from in-app motion). */
    fun peek(maxAgeMs: Long = 900): Rect? {
        val r = rect ?: return null
        return if (System.currentTimeMillis() - at > maxAgeMs) null else r
    }

    /** The fresh press, consumed. */
    fun take(maxAgeMs: Long = 900): Pair<Rect, Color>? {
        val r = rect ?: return null
        if (System.currentTimeMillis() - at > maxAgeMs) return null
        rect = null
        return r to color
    }
}

fun lerpRect(a: Rect, b: Rect, t: Float) =
    Rect(lerp(a.left, b.left, t), lerp(a.top, b.top, t), lerp(a.right, b.right, t), lerp(a.bottom, b.bottom, t))

fun ramp(t: Float, start: Float, end: Float) = ((t - start) / (end - start)).coerceIn(0f, 1f)

/** A rounded block at [r] (window px). */
@Composable
fun MotionBlock(r: Rect, color: Color, cornerDp: Float = 12f, alpha: Float = 1f) {
    val density = LocalDensity.current
    Box(
        Modifier.offset { IntOffset(r.left.roundToInt(), r.top.roundToInt()) }
            .size(with(density) { r.width.toDp() }, with(density) { r.height.toDp() })
            .graphicsLayer { this.alpha = alpha }
            .clip(RoundedCornerShape(cornerDp.dp))
            .background(color),
    )
}

/**
 * AN APP ZOOMS OUT OF ITS PANEL: the panel's colour swells from the panel
 * to the whole screen, then [onFilled] starts the app (which fades in over
 * it). Drawn over everything; touches nothing.
 */
@Composable
fun AppZoomOverlay(from: Rect, color: Color, onFilled: () -> Unit, onDone: () -> Unit, reverse: Boolean = false) {
    val p = remember { Animatable(if (reverse) 1f else 0f) }
    LaunchedEffect(Unit) {
        // BACK FROM THAT APP: its colour, still filling the screen as it
        // closes, shrinks back into the panel it came out of.
        if (reverse) { p.animateTo(0f, tween(240, easing = FastOutSlowInEasing)); onDone(); return@LaunchedEffect }
        p.animateTo(1f, tween(240, easing = FastOutSlowInEasing))
        onFilled()
        // The app's window comes up over the colour; the host clears this
        // when home stops (the app is on top). A launch that never lands
        // still lets go here.
        kotlinx.coroutines.delay(1500)
        onDone()
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val full = Rect(0f, 0f, with(density) { maxWidth.toPx() }, with(density) { maxHeight.toPx() })
        MotionBlock(lerpRect(from, full, p.value), color, cornerDp = lerp(12f, 0f, p.value))
    }
}

/**
 * A ROOM'S DOOR: the panel swings open on its left hinge over a dark
 * opening in its own outline — behind the door is the way in, never the
 * door again. [t] runs 0 → 1; the opening fades as [fadeOpening] rises.
 */
@Composable
fun DoorSwing(from: Rect, color: Color, t: Float, fadeOpening: Float) {
    val density = LocalDensity.current
    MotionBlock(from, Color(0xFF070504), alpha = 1f - fadeOpening)
    Box(
        Modifier
            .offset { IntOffset(from.left.roundToInt(), from.top.roundToInt()) }
            .size(with(density) { from.width.toDp() }, with(density) { from.height.toDp() })
            .graphicsLayer {
                transformOrigin = TransformOrigin(0f, 0.5f)
                rotationY = -100f * t
                cameraDistance = 10f * density.density
                alpha = 1f - ramp(t, 0.85f, 1f)
            }
            .clip(RoundedCornerShape(12.dp))
            .background(color),
    )
}

/**
 * A CABINET OPENS LIKE A FILING DRAWER: the panel is the drawer front; it
 * slides out and toward you, and the dark inside it leaves, folder tops
 * standing in it, is where the cabinet comes from. [t] runs 0 → 1.
 * Returns where the inside is, for the surface to grow out of.
 */
@Composable
fun DrawerPull(from: Rect, color: Color, t: Float, fadeInside: Float): Rect {
    val density = LocalDensity.current
    val drop = from.height * 0.55f * t
    val inside = Rect(from.left + from.width * 0.04f, from.top, from.right - from.width * 0.04f, from.top + drop + from.height * 0.15f)
    Canvas(
        Modifier.offset { IntOffset(inside.left.roundToInt(), inside.top.roundToInt()) }
            .size(with(density) { inside.width.toDp() }, with(density) { inside.height.toDp() })
            .graphicsLayer { alpha = 1f - fadeInside },
    ) {
        drawRect(Color(0xFF070504))
        for (i in 0 until 4) {
            val y = size.height * (0.18f + i * 0.2f)
            if (y > size.height - 4f) break
            val shade = Color(0xFFD9C9A8).copy(alpha = 0.55f - i * 0.1f)
            drawRect(shade, topLeft = Offset(size.width * 0.08f, y), size = Size(size.width * 0.84f, 2.5f * density.density))
            drawRect(shade, topLeft = Offset(size.width * (0.12f + (i % 3) * 0.26f), y - 5f * density.density), size = Size(size.width * 0.18f, 5f * density.density))
        }
    }
    val scale = 1f + 0.08f * t
    Box(
        Modifier
            .offset { IntOffset(from.left.roundToInt(), (from.top + drop).roundToInt()) }
            .size(with(density) { from.width.toDp() }, with(density) { from.height.toDp() })
            .graphicsLayer {
                scaleX = scale; scaleY = scale
                transformOrigin = TransformOrigin(0.5f, 0f)
                shadowElevation = 12f * density.density * t
                shape = RoundedCornerShape(12.dp); clip = true
                alpha = 1f - ramp(t, 0.85f, 1f)
            }
            .background(color),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(width = 28.dp, height = 5.dp).clip(RoundedCornerShape(3.dp)).background(Color(0xFFD9C9A8).copy(alpha = 0.8f)))
    }
    return inside
}
