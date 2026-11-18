package com.eumeter.ui.files

/**
 * THE ARITHMETIC OF LOOKING CLOSER — shared by the picture viewer and the
 * PDF viewer, pure so the JVM tests hold it. Content is scaled about the
 * centre of its viewport and then shifted by an offset (graphicsLayer with
 * the default transform origin).
 */
object ZoomMath {
    const val MIN = 1f
    const val MAX = 8f
    /** Where a double tap zooms in to. */
    const val DOUBLE_TAP = 2.5f

    /** The largest [contentW]×[contentH] box that fits [boxW]×[boxH] without stretching. */
    fun fit(contentW: Float, contentH: Float, boxW: Float, boxH: Float): Pair<Float, Float> {
        if (contentW <= 0f || contentH <= 0f || boxW <= 0f || boxH <= 0f) return 0f to 0f
        val a = contentW / contentH
        return if (boxW / boxH > a) (boxH * a) to boxH else boxW to (boxW / a)
    }

    /**
     * The offset after zooming by [zoom] about the point [focus] (measured
     * from the viewport's centre), from [offset]: the content under the
     * fingers stays under them.
     */
    fun zoomAbout(offset: Float, focus: Float, zoom: Float): Float = focus - (focus - offset) * zoom

    /**
     * How far content [size] px long, scaled by [scale], may shift in a
     * viewport [viewport] px long before an edge comes away from its side.
     */
    fun maxShift(size: Float, scale: Float, viewport: Float): Float = ((size * scale - viewport) / 2f).coerceAtLeast(0f)

    fun clamp(offset: Float, size: Float, scale: Float, viewport: Float): Float {
        val m = maxShift(size, scale, viewport)
        return offset.coerceIn(-m, m)
    }

    /**
     * The width a PDF page is rendered at for [scale]: the viewport's
     * [baseWidth] times a step (1×, 2×, 3×) so a zoom re-renders sharp
     * without a new bitmap for every frame of a pinch; never past [cap].
     */
    fun renderWidth(baseWidth: Int, scale: Float, cap: Int = 2400): Int {
        val step = when {
            scale < 1.3f -> 1f
            scale < 2.3f -> 2f
            else -> 3f
        }
        return (baseWidth * step).toInt().coerceIn(1, maxOf(cap, baseWidth))
    }
}
