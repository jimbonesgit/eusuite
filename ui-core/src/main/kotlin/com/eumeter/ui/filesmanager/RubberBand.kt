package com.eumeter.ui.filesmanager

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * SELECTING BY DRAWING A BOX (GNOME's rubber band): with the mouse, a drag
 * that starts on empty space draws a box, and whatever it touches is picked.
 * Plain: the box's things are the selection. Ctrl: each thing the box touches
 * turns over (picked ↔ not), from what was picked before. Shift: added to it.
 * Pure arithmetic over the boxes the screen measured.
 */
object RubberBand {
    /** A box on screen, in pixels: left, top, right, bottom. */
    data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
        fun touches(o: Box): Boolean = left < o.right && o.left < right && top < o.bottom && o.top < bottom
        fun contains(x: Float, y: Float): Boolean = x >= left && x < right && y >= top && y < bottom
    }

    /** The box from where the drag started to where it is now, whichever way it went. */
    fun box(x0: Float, y0: Float, x1: Float, y1: Float) = Box(min(x0, x1), min(y0, y1), max(x0, x1), max(y0, y1))

    /** A drag only starts once it has moved past [slop] pixels: a click on empty space stays a click. */
    fun started(dx: Float, dy: Float, slop: Float): Boolean = abs(dx) > slop || abs(dy) > slop

    /** The keys of the things [band] touches. */
    fun hits(band: Box, things: Map<String, Box>): Set<String> = things.filterValues { band.touches(it) }.keys

    /** Is ([x], [y]) on one of the things (a press there drags the thing, not a box)? */
    fun onThing(x: Float, y: Float, things: Map<String, Box>): Boolean = things.values.any { it.contains(x, y) }

    fun selection(before: Set<String>, hits: Set<String>, ctrl: Boolean, shift: Boolean): Set<String> = when {
        ctrl -> (before - hits) + (hits - before)
        shift -> before + hits
        else -> hits
    }
}
