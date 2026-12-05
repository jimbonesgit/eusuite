package com.eumeter.eutube.phone.core

/**
 * A grid of equal tiles, counted row by row, in pixels: where a tile sits, which place a finger
 * is over, and how fast to scroll when a dragged tile nears the top or the bottom. Only numbers:
 * the view lays its tiles where this says and nothing else.
 */
class TileGrid(val columns: Int, val tileWidth: Int, val tileHeight: Int, val gap: Int) {
    init { require(columns > 0 && tileWidth > 0 && tileHeight > 0 && gap >= 0) }

    fun x(index: Int): Int = (index % columns) * (tileWidth + gap)
    fun y(index: Int): Int = (index / columns) * (tileHeight + gap)
    val width: Int get() = columns * tileWidth + (columns - 1) * gap
    fun height(count: Int): Int = if (count <= 0) 0 else ((count - 1) / columns + 1) * (tileHeight + gap) - gap

    /**
     * The place a point is over among [count] tiles: the cell it is in (a point in a gap belongs
     * to the cell before it), held to the grid on every side, and to the last tile when it is past
     * the end of the last row.
     */
    fun placeAt(x: Int, y: Int, count: Int): Int {
        if (count <= 0) return 0
        val column = (x.coerceAtLeast(0) / (tileWidth + gap)).coerceIn(0, columns - 1)
        val row = (y.coerceAtLeast(0) / (tileHeight + gap)).coerceIn(0, (count - 1) / columns)
        return (row * columns + column).coerceIn(0, count - 1)
    }

    companion object {
        /** As many columns as fit [width] with tiles at least [least] wide; one at least. */
        fun fit(width: Int, least: Int, tileHeight: Int, gap: Int): TileGrid {
            val columns = ((width + gap) / (least + gap)).coerceAtLeast(1)
            return TileGrid(columns, ((width - (columns - 1) * gap) / columns).coerceAtLeast(1), tileHeight, gap)
        }

        /**
         * Pixels to scroll this moment while a tile is held at [y] in a window from [top] to
         * [bottom]: nothing in the middle; within [edge] of an end, towards that end, faster the
         * nearer (up to [most]); past the end, [most]. Negative is up.
         */
        fun edgeScroll(y: Int, top: Int, bottom: Int, edge: Int, most: Int): Int {
            if (edge <= 0 || bottom - top < edge * 2) return 0
            return when {
                y < top + edge -> -(most * (top + edge - y).coerceAtMost(edge) / edge).coerceAtLeast(1)
                y > bottom - edge -> (most * (y - (bottom - edge)).coerceAtMost(edge) / edge).coerceAtLeast(1)
                else -> 0
            }
        }
    }
}

/**
 * One tile being dragged among others: the order as it would be if it were let go now, so the
 * others can step aside while it moves. Nothing is kept until [drop]; [cancel] is the order
 * before it began.
 */
class TileDrag(private val before: List<String>, val key: String) {
    init { require(key in before) }
    var order: List<String> = before
        private set

    /** The dragged tile is over place [index]. True when the order changed. */
    fun over(index: Int): Boolean {
        val to = index.coerceIn(0, before.lastIndex)
        if (order.indexOf(key) == to) return false
        order = order.filter { it != key }.toMutableList().also { it.add(to, key) }
        return true
    }

    /** Let go: where the tile now is, or null when it is where it began (nothing to keep). */
    fun drop(): Int? = order.indexOf(key).takeIf { order != before }

    /** The drag is called off (the touch was taken away, Back): the order before it began. */
    fun cancel(): List<String> { order = before; return before }
}
