package com.eumeter.euview

/**
 * THE CROP FRAME'S MATHS, pure (CropTest; docs/EUVIEW.md "Pictures"). The
 * frame is kept as FRACTIONS of the picture as it is shown (upright, after
 * the camera's orientation), so it means the same at any screen size; only
 * at the end is it turned into whole pixels, and into the rectangle of the
 * file's STORED pixels that hold it (a photo's file lies on its side and
 * says so in its orientation tag).
 */
object Crop {
    /** Left, top, right, bottom, each 0..1 of the shown picture. */
    data class Frame(val l: Float, val t: Float, val r: Float, val b: Float) {
        val width: Float get() = r - l
        val height: Float get() = b - t
        /** The whole picture: nothing to crop. */
        val whole: Boolean get() = l <= 0f && t <= 0f && r >= 1f && b >= 1f
    }

    val WHOLE = Frame(0f, 0f, 1f, 1f)

    /** What a finger takes hold of: a corner, an edge, or the frame itself. */
    enum class Handle(val left: Boolean = false, val top: Boolean = false, val right: Boolean = false, val bottom: Boolean = false) {
        TOP_LEFT(left = true, top = true), TOP(top = true), TOP_RIGHT(top = true, right = true), RIGHT(right = true),
        BOTTOM_RIGHT(right = true, bottom = true), BOTTOM(bottom = true), BOTTOM_LEFT(left = true, bottom = true), LEFT(left = true),
        MOVE,
    }

    /**
     * The handle under a touch at ([x], [y]) (fractions of the picture), a
     * touch counting within [slopX] / [slopY] of a line: a corner before an
     * edge, an edge before the inside; null outside the frame and its reach.
     */
    fun handleAt(f: Frame, x: Float, y: Float, slopX: Float, slopY: Float): Handle? {
        val nearL = kotlin.math.abs(x - f.l) <= slopX; val nearR = kotlin.math.abs(x - f.r) <= slopX
        val nearT = kotlin.math.abs(y - f.t) <= slopY; val nearB = kotlin.math.abs(y - f.b) <= slopY
        val inX = x >= f.l - slopX && x <= f.r + slopX
        val inY = y >= f.t - slopY && y <= f.b + slopY
        // a small frame's two lines are both "near": the nearer one takes the touch
        val left = nearL && (!nearR || kotlin.math.abs(x - f.l) <= kotlin.math.abs(x - f.r))
        val right = nearR && !left
        val top = nearT && (!nearB || kotlin.math.abs(y - f.t) <= kotlin.math.abs(y - f.b))
        val bottom = nearB && !top
        return when {
            left && top -> Handle.TOP_LEFT
            right && top -> Handle.TOP_RIGHT
            left && bottom -> Handle.BOTTOM_LEFT
            right && bottom -> Handle.BOTTOM_RIGHT
            top && inX -> Handle.TOP
            bottom && inX -> Handle.BOTTOM
            left && inY -> Handle.LEFT
            right && inY -> Handle.RIGHT
            x > f.l && x < f.r && y > f.t && y < f.b -> Handle.MOVE
            else -> null
        }
    }

    /**
     * [f] after [h] was dragged by ([dx], [dy]) (fractions). A line stops
     * at the picture's edge and [min] short of the line opposite; the frame
     * moved as a whole keeps its size and stops at the edges.
     */
    fun drag(f: Frame, h: Handle, dx: Float, dy: Float, min: Float = MIN): Frame {
        if (h == Handle.MOVE) {
            val mx = dx.coerceIn(-f.l, 1f - f.r); val my = dy.coerceIn(-f.t, 1f - f.b)
            return Frame(f.l + mx, f.t + my, f.r + mx, f.b + my)
        }
        val mw = min.coerceAtMost(f.width); val mh = min.coerceAtMost(f.height)
        val l = if (h.left) (f.l + dx).coerceIn(0f, f.r - mw) else f.l
        val r = if (h.right) (f.r + dx).coerceIn(f.l + mw, 1f) else f.r
        val t = if (h.top) (f.t + dy).coerceIn(0f, f.b - mh) else f.t
        val b = if (h.bottom) (f.b + dy).coerceIn(f.t + mh, 1f) else f.b
        return Frame(l, t, r, b)
    }

    /** The smallest side a frame is dragged down to, as a fraction of the picture. */
    const val MIN = 0.04f

    /** Whole pixels: left, top, width, height. */
    data class Pixels(val x: Int, val y: Int, val w: Int, val h: Int)

    /** [f] in the pixels of a picture [w] × [h]: rounded to the nearest pixel, never empty, never outside. */
    fun pixels(f: Frame, w: Int, h: Int): Pixels {
        val x0 = Math.round(f.l * w).coerceIn(0, (w - 1).coerceAtLeast(0))
        val y0 = Math.round(f.t * h).coerceIn(0, (h - 1).coerceAtLeast(0))
        val x1 = Math.round(f.r * w).coerceIn(x0 + 1, w.coerceAtLeast(x0 + 1))
        val y1 = Math.round(f.b * h).coerceIn(y0 + 1, h.coerceAtLeast(y0 + 1))
        return Pixels(x0, y0, x1 - x0, y1 - y0)
    }

    /** Does EXIF [orientation] (1..8) show the stored picture turned a quarter (its sides swapped)? */
    fun quarterTurned(orientation: Int): Boolean = orientation in 5..8

    /** The size a stored [w] × [h] picture is SHOWN at under EXIF [orientation]. */
    fun shownSize(w: Int, h: Int, orientation: Int): Pair<Int, Int> = if (quarterTurned(orientation)) h to w else w to h

    /**
     * The rectangle of STORED pixels (a file [w] × [h] as written) that
     * holds [shown], a rectangle of the picture as shown under EXIF
     * [orientation] (1 = as stored, 3 = upside down, 6 = a quarter turn
     * clockwise to show, 8 = anticlockwise; 2, 4, 5, 7 the mirrored ones).
     */
    fun stored(shown: Pixels, orientation: Int, w: Int, h: Int): Pixels {
        val u0 = shown.x; val v0 = shown.y; val u1 = shown.x + shown.w; val v1 = shown.y + shown.h
        // one shown point (u, v) back to its stored point (x, y)
        fun back(u: Int, v: Int): Pair<Int, Int> = when (orientation) {
            2 -> (w - u) to v
            3 -> (w - u) to (h - v)
            4 -> u to (h - v)
            5 -> v to u
            6 -> v to (h - u)
            7 -> (w - v) to (h - u)
            8 -> (w - v) to u
            else -> u to v
        }
        val (xa, ya) = back(u0, v0); val (xb, yb) = back(u1, v1)
        val x = minOf(xa, xb); val y = minOf(ya, yb)
        return Pixels(x, y, maxOf(xa, xb) - x, maxOf(ya, yb) - y)
    }

    /** "1200 × 800 pixels", the frame's size in the picture's own pixels. */
    fun words(p: Pixels): String = "${p.w} × ${p.h} pixels"
}
