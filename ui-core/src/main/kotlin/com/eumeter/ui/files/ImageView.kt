package com.eumeter.ui.files

import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

/**
 * A PICTURE TO LOOK AT CLOSELY (V4). Fitted to the screen, never stretched;
 * pinch zooms about the fingers (up to 8×), a drag pans while zoomed and stops
 * at the picture's edges, a double tap zooms in to 2.5× where it lands or back
 * out to fit. At fit, a single finger is left alone (whatever holds the viewer
 * may scroll or page with it).
 */
@Composable
internal fun ZoomableImage(bmp: ImageBitmap, description: String, modifier: Modifier = Modifier) {
    var scale by remember(bmp) { mutableFloatStateOf(1f) }
    var ox by remember(bmp) { mutableFloatStateOf(0f) }
    var oy by remember(bmp) { mutableFloatStateOf(0f) }
    BoxWithConstraints(modifier.fillMaxSize().clipToBounds().semantics { contentDescription = description }, contentAlignment = Alignment.Center) {
        val vw = constraints.maxWidth.toFloat()
        val vh = constraints.maxHeight.toFloat()
        val (fw, fh) = ZoomMath.fit(bmp.width.toFloat(), bmp.height.toFloat(), vw, vh)
        fun settle(s: Float, x: Float, y: Float) {
            scale = s
            ox = if (s <= 1f) 0f else ZoomMath.clamp(x, fw, s, vw)
            oy = if (s <= 1f) 0f else ZoomMath.clamp(y, fh, s, vh)
        }
        val density = LocalDensity.current
        Image(
            bmp,
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            filterQuality = FilterQuality.High,
            modifier = with(density) { Modifier.size(fw.toDp(), fh.toDp()) }
                .graphicsLayer { scaleX = scale; scaleY = scale; translationX = ox; translationY = oy },
        )
        androidx.compose.foundation.layout.Box(
            Modifier.fillMaxSize()
                .pointerInput(fw, fh, vw, vh) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        do {
                            val ev = awaitPointerEvent()
                            val fingers = ev.changes.count { it.pressed }
                            if (fingers >= 2 || scale > 1f) {
                                val zoom = ev.calculateZoom()
                                val pan = ev.calculatePan()
                                val c = ev.calculateCentroid(useCurrent = true)
                                val s = (scale * zoom).coerceIn(ZoomMath.MIN, ZoomMath.MAX)
                                val z = s / scale
                                val fx = c.x - vw / 2f
                                val fy = c.y - vh / 2f
                                settle(s, ZoomMath.zoomAbout(ox, fx, z) + pan.x, ZoomMath.zoomAbout(oy, fy, z) + pan.y)
                                ev.changes.forEach { if (it.moved()) it.consume() }
                            }
                        } while (ev.changes.any { it.pressed })
                    }
                }
                .pointerInput(fw, fh, vw, vh) {
                    detectTapGestures(onDoubleTap = { p ->
                        if (scale > 1f) settle(1f, 0f, 0f)
                        else {
                            val z = ZoomMath.DOUBLE_TAP
                            settle(z, ZoomMath.zoomAbout(0f, p.x - vw / 2f, z), ZoomMath.zoomAbout(0f, p.y - vh / 2f, z))
                        }
                    })
                },
        )
    }
}

private fun androidx.compose.ui.input.pointer.PointerInputChange.moved(): Boolean = position != previousPosition
