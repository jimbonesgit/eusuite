package com.eumeter.euweather.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sinh
import kotlin.math.tan

/**
 * THE NEXT HOUR OF RADAR, the cheapest honest way (Jim, 2026-11-17:
 * "state exactly what the prediction is … draw predicted frames visibly
 * different from observed"). The radar service gives no forecast frames of
 * its own any more (its index's "nowcast" list is empty), so this is ours,
 * and it is exactly this:
 *
 *  1. Two MEASURED pictures are compared — the newest and one about half an
 *     hour older — over the same patch of map.
 *  2. ONE shift is found for the whole patch: the number of pixels east and
 *     south by which the older picture, slid, lies best on the newer
 *     ([estimateMotion]). That is the rain's motion over that half hour.
 *  3. The newest picture is slid on by the same motion, ten minutes at a
 *     time, for an hour.
 *
 * Nothing grows, fades, turns or forms in it; everything moves together at
 * one speed. It is a ruler laid along the last half hour, not a model — and
 * the map says so wherever it shows one of these frames.
 */

/** A predicted frame's hatch: one line in this many pixels, along the diagonal. */
const val PREDICT_HATCH = 8
/** How far a hatch line's colour is taken toward the pale mark colour (0 = not at all, 1 = replaced). */
const val PREDICT_HATCH_MIX = 0.5f
/** The pale colour of the hatch and the frame (the family's off-white text colour). */
const val PREDICT_MARK_RGB = 0xE4DACD

/**
 * THE PREDICTED FRAMES' PICTURE: the newest radar picture ([pixels], ARGB,
 * [n]×[n]) WITH ITS OWN COLOURS — heavy rain still reads heavy, light still
 * light — and marked as predicted in ways that cover almost none of it:
 *
 *  - a thin diagonal hatch: one pixel line in [PREDICT_HATCH], its colour
 *    taken half-way to the pale mark colour (the rain under it still shows);
 *  - a dashed frame round the patch the prediction covers (it travels with
 *    the picture, so it also shows where the prediction ends);
 *  - the map draws the whole picture fainter than a measured frame.
 *
 * It used to be ONE pale colour in broad stripes wherever there was rain:
 * widespread rain became a sheet of stripes with no intensity in it (found
 * on the emulator, 2026-11-17). Pixels fainter than [rainAlpha] are no rain
 * and stay empty.
 */
fun predictedPixels(pixels: IntArray, n: Int, rainAlpha: Int): IntArray {
    require(pixels.size == n * n)
    fun toward(c: Int, shift: Int): Int {
        val from = (c ushr shift) and 0xff; val to = (PREDICT_MARK_RGB ushr shift) and 0xff
        return (from + (to - from) * PREDICT_HATCH_MIX).roundToInt() shl shift
    }
    val out = IntArray(n * n)
    for (i in out.indices) {
        val c = pixels[i]
        if (c ushr 24 < rainAlpha) continue
        out[i] = if ((i % n + i / n) % PREDICT_HATCH != 0) c
                 else (c and (0xff shl 24)) or toward(c, 16) or toward(c, 8) or toward(c, 0)
    }
    // the dashed frame: two pixels wide, ten drawn and eight left open
    val frame = (0xC0 shl 24) or PREDICT_MARK_RGB
    for (k in 0 until n) {
        if (k % 18 >= 10) continue
        for (t in 0 until minOf(2, n)) {
            out[t * n + k] = frame; out[(n - 1 - t) * n + k] = frame
            out[k * n + t] = frame; out[k * n + n - 1 - t] = frame
        }
    }
    return out
}

/** A patch of rain's motion between two pictures: [dx] cells east and [dy] cells south (may be negative). */
class Motion(
    val dx: Int,
    val dy: Int,
    /** How badly the slid older picture still differs from the newer (mean difference per cell, 0..1) … */
    val miss: Float,
    /** … and how badly it differs when not slid at all. [miss] well under [still] = a motion worth believing. */
    val still: Float,
    /** Share of the patch with rain on it in the newer picture. */
    val wet: Float,
)

/**
 * The shift of [a] (older) that lies best on [b] (newer); both [w]×[h]
 * grids of 0..1 (rain or not, or how much). Every whole shift within
 * [radius] cells of ([cx], [cy]) is tried; the one with the smallest mean
 * difference over the overlapping cells wins. Null when there is too little
 * rain to match (under half a percent of the patch in either picture).
 */
fun estimateMotion(a: FloatArray, b: FloatArray, w: Int, h: Int, radius: Int, cx: Int = 0, cy: Int = 0): Motion? {
    require(a.size == w * h && b.size == w * h)
    val wetA = a.count { it > 0.1f }.toFloat() / a.size; val wetB = b.count { it > 0.1f }.toFloat() / b.size
    if (wetA < 0.005f || wetB < 0.005f) return null
    fun miss(dx: Int, dy: Int): Float {
        var sum = 0.0; var n = 0
        val x0 = maxOf(0, dx); val x1 = minOf(w, w + dx); val y0 = maxOf(0, dy); val y1 = minOf(h, h + dy)
        for (y in y0 until y1) {
            val rb = y * w; val ra = (y - dy) * w - dx
            for (x in x0 until x1) { sum += abs(b[rb + x] - a[ra + x]); n++ }
        }
        return if (n < w * h / 4) Float.MAX_VALUE else (sum / n).toFloat()
    }
    var best = Float.MAX_VALUE; var bx = 0; var by = 0
    for (dy in cy - radius..cy + radius) for (dx in cx - radius..cx + radius) {
        val m = miss(dx, dy)
        // Ties go to the smaller shift: with nothing to tell them apart, the rain is taken to have moved less.
        if (m < best - 1e-7f || (abs(m - best) <= 1e-7f && dx * dx + dy * dy < bx * bx + by * by)) { best = m; bx = dx; by = dy }
    }
    if (best == Float.MAX_VALUE) return null
    return Motion(bx, by, best, miss(0, 0), wetB)
}

/** [src] ([w]×[h], 0..1) averaged down by [factor] in each direction. */
fun downsample(src: FloatArray, w: Int, h: Int, factor: Int): FloatArray {
    val ow = w / factor; val oh = h / factor
    return FloatArray(ow * oh) { i ->
        val ox = i % ow; val oy = i / ow
        var s = 0f
        for (y in 0 until factor) for (x in 0 until factor) s += src[(oy * factor + y) * w + ox * factor + x]
        s / (factor * factor)
    }
}

/**
 * The motion between two full-size pictures, coarse first and then fine:
 * found at a quarter of the size (cheap, wide), then looked for again at
 * half size within two cells of that. In PIXELS of the full picture.
 */
fun motionBetween(older: FloatArray, newer: FloatArray, w: Int, h: Int, reach: Int = 64): Motion? {
    val a4 = downsample(older, w, h, 4); val b4 = downsample(newer, w, h, 4)
    val coarse = estimateMotion(a4, b4, w / 4, h / 4, reach / 4) ?: return null
    val a2 = downsample(older, w, h, 2); val b2 = downsample(newer, w, h, 2)
    val fine = estimateMotion(a2, b2, w / 2, h / 2, 2, coarse.dx * 2, coarse.dy * 2) ?: return null
    return Motion(fine.dx * 2, fine.dy * 2, fine.miss, fine.still, fine.wet)
}

// ── The map's tiles, as numbers (the usual web-map grid: zoom z has 2^z tiles each way). ──

fun tileX(lon: Double, z: Int): Double = (lon + 180.0) / 360.0 * 2.0.pow(z)
fun tileY(lat: Double, z: Int): Double {
    val r = Math.toRadians(lat.coerceIn(-85.05, 85.05))
    return (1.0 - ln(tan(r) + 1.0 / cos(r)) / PI) / 2.0 * 2.0.pow(z)
}
fun tileLon(x: Double, z: Int): Double = x / 2.0.pow(z) * 360.0 - 180.0
fun tileLat(y: Double, z: Int): Double = Math.toDegrees(atan(sinh(PI * (1.0 - 2.0 * y / 2.0.pow(z)))))

/** A square patch of [tiles]×[tiles] map tiles at zoom [z] whose top-left tile is ([x0], [y0]); each tile [tilePx] pixels. */
class Patch(val z: Int, val x0: Int, val y0: Int, val tiles: Int = 3, val tilePx: Int = 256) {
    val px: Int get() = tiles * tilePx

    /**
     * The patch's four corners as [lon, lat] — top-left, top-right,
     * bottom-right, bottom-left, the order a map's picture layer wants —
     * after sliding it [dxPx] pixels east and [dyPx] south.
     */
    fun corners(dxPx: Float = 0f, dyPx: Float = 0f): List<DoubleArray> {
        val l = x0 + dxPx / tilePx.toDouble(); val t = y0 + dyPx / tilePx.toDouble()
        val r = l + tiles; val b = t + tiles
        return listOf(l to t, r to t, r to b, l to b).map { (x, y) -> doubleArrayOf(tileLon(x, z), tileLat(y, z)) }
    }

    /** Is ([lat], [lon]) on this patch? (A prediction worked out here says nothing about a spot that is not.) */
    fun holds(lat: Double, lon: Double): Boolean {
        val n = 2.0.pow(z)
        // The column wrapped round the world onto the patch's own run of columns.
        val x = ((tileX(lon, z) - x0) % n + n) % n
        val y = tileY(lat, z) - y0
        return x < tiles && y >= 0.0 && y < tiles
    }

    /** Metres to a pixel at latitude [lat]. */
    fun metresPerPixel(lat: Double): Double = 40_075_016.686 * cos(Math.toRadians(lat)) / (2.0.pow(z) * tilePx)

    companion object {
        /** The patch centred on the tile that holds ([lat], [lon]). */
        fun around(lat: Double, lon: Double, z: Int, tiles: Int = 3): Patch {
            val n = 1 shl z
            val cx = tileX(lon, z).toInt().coerceIn(0, n - 1); val cy = tileY(lat, z).toInt().coerceIn(0, n - 1)
            return Patch(z, cx - tiles / 2, (cy - tiles / 2).coerceIn(0, maxOf(0, n - tiles)), tiles)
        }
    }
}

/** A tile address from the service's pattern (`…/{z}/{x}/{y}/…`), the column wrapped round the world. */
fun tileUrl(pattern: String, z: Int, x: Int, y: Int): String {
    val n = 1 shl z
    return pattern.replace("{z}", "$z").replace("{x}", "${((x % n) + n) % n}").replace("{y}", "$y")
}

/** How fast and which way: km/h, and the compass bearing the rain is heading TO (0 = north), from a shift of ([dxPx], [dyPx]) over [minutes]. */
fun motionSpeed(dxPx: Float, dyPx: Float, minutes: Float, metresPerPixel: Double): Pair<Float, Float> {
    val kmh = (hypot(dxPx, dyPx) * metresPerPixel / 1000.0 / (minutes / 60.0)).toFloat()
    val to = ((Math.toDegrees(atan2(dxPx.toDouble(), -dyPx.toDouble())) + 360.0) % 360.0).toFloat()
    return kmh to to
}

private val POINTS = arrayOf("north", "north-east", "east", "south-east", "south", "south-west", "west", "north-west")

/** A bearing in words: "north-east". */
fun bearingWord(deg: Float): String = if (deg.isNaN()) "" else POINTS[(((deg % 360f + 360f) % 360f) / 45f).roundToInt() % 8]

/** Kilometres between two points on the ground (great circle). */
fun kmBetween(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val p1 = Math.toRadians(lat1); val p2 = Math.toRadians(lat2)
    val a = kotlin.math.sin((p2 - p1) / 2).pow(2) + cos(p1) * cos(p2) * kotlin.math.sin(Math.toRadians(lon2 - lon1) / 2).pow(2)
    return 2 * 6371.0 * kotlin.math.asin(kotlin.math.sqrt(a.coerceIn(0.0, 1.0)))
}

/** The compass bearing from the first point to the second, degrees. */
fun bearingBetween(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Float {
    val p1 = Math.toRadians(lat1); val p2 = Math.toRadians(lat2); val dl = Math.toRadians(lon2 - lon1)
    val y = kotlin.math.sin(dl) * cos(p2); val x = cos(p1) * kotlin.math.sin(p2) - kotlin.math.sin(p1) * cos(p2) * cos(dl)
    return ((Math.toDegrees(atan2(y, x)) + 360.0) % 360.0).toFloat()
}

/**
 * A held spot, named without asking anyone: "Leipzig" when it is on a known
 * name, "12 km north-east of Leipzig" when it is near one, null when nothing
 * known is within [within] km. [known] is whatever names are at hand — the
 * person's saved places, the town names the map has already drawn.
 */
fun nearName(lat: Double, lon: Double, known: List<Triple<String, Double, Double>>, within: Double = 60.0): String? {
    val (name, la, lo) = known.filter { it.first.isNotBlank() }.minByOrNull { kmBetween(lat, lon, it.second, it.third) } ?: return null
    val km = kmBetween(lat, lon, la, lo)
    return when {
        km > within -> null
        km < 2.0 -> name
        else -> "${km.roundToInt()} km ${bearingWord(bearingBetween(la, lo, lat, lon))} of $name"
    }
}
