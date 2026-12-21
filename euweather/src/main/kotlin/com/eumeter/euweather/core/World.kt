package com.eumeter.euweather.core

import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin

/**
 * THE WORLD AS DOTS, for Explore's map (2026-12-20): where there is land, every 2.5 degrees, from 82.5 north to 57.5
 * south. Nothing is fetched for it. Made once from the world outline in cairo's tests (perf/micro/world-map.h: Gary
 * Nicholson's, given for any use without attribution).
 */
object World {
    const val STEP = 2.5
    const val COLS = 144
    const val TOP = 82.5
    private val mask = """
        0000000013ffffff00000000000000000000
        000000001bcfffff00030000000000000000
        000000000707ffff000000000000f8000000
        00000380a7003fff00000002003ff8000000
        0000017c27f03ffe000000041bfffff7f000
        83fffffe3a380ffc0001fe01fbffffffffff
        e3fffffffc1e1fc00007ffffffffffffffff
        03fffffff21c0f00800f7ffffffffffffffe
        03ffffffe0700600003e7ffffffffffffef8
        00e07fffe07e0000001e3fffffffffff8080
        00001ffff87f00000204fffffffffffe0380
        00000ffffe7f80000d1fffffffffffff0300
        000007ffffffc00001ffffffffffffff8000
        000003fffffc400001ffffffffffffff0000
        000003fffffe000001fff7f7fffffffe0000
        000003fffff0000005e9e0e7fffffffc4000
        000003ffffe000000f82fff7fffffff00000
        000001ffffc000000f009ff3ffffff208000
        000001ffffc0000006f00fffffffff110000
        0000007fff80000007f803ffffffff000000
        0000007fff0000000ffeefffffffff800000
        0000001fc10000000fffffefffffff800000
        0000000f810000003ffffdf3ffffff000000
        00000007800000003ffffdfe1ffffe000000
        00000003880000007ffffeff0fe7e8000000
        00000003d80000003ffffe7e07c3e0000000
        00000000780000007fffff780781e0800000
        000000000e0000007fffffe00301f0000000
        00000000063000003fffffd0030070000000
        00000000007f00001ffffff0000000000000
        00000000007f80000ffffff0000080000000
        00000000007ff000000fffe00001c6000000
        0000000000fff000000fffc000018e000000
        0000000000fffc00000fff800000ce800000
        0000000000ffff80000fff0000004083c000
        0000000000ffffc00007ff0000000001e000
        00000000007fffc00007ff00000000008000
        00000000007fff800007ff00000000000000
        00000000003fff800007ff100000000c4000
        00000000001fff800007ff300000003e4000
        00000000000fff000007fe300000007fe000
        00000000000fff000003fc20000003fff000
        00000000000ffc000003fc60000007fff800
        00000000000ff8000003f800000003fff800
        00000000000ff8000001f800000003fffc00
        00000000001ff0000001f000000003fff800
        00000000001fe0000001e000000003c3f800
        00000000001f80000000000000000000f000
        00000000001f800000000000000000006002
        00000000001e000000000000000000000000
        00000000001c000000000000000000000008
        000000000018000000000000000000000010
        000000000038000000000000000000000000
        000000000018000000000000000000000000
        000000000008000000000000000000000000
        000000000000000000000000000000000000
    """.trim().lines().map { java.math.BigInteger(it.trim(), 16) }
    val rows: Int get() = mask.size
    val bottom: Double get() = TOP - rows * STEP

    fun land(col: Int, row: Int): Boolean = row in mask.indices && col in 0 until COLS && mask[row].testBit(COLS - 1 - col)
    fun lonOf(col: Int): Double = -180 + (col + 0.5) * STEP
    fun latOf(row: Int): Double = TOP - (row + 0.5) * STEP

    /** Where a spot stands on the map, 0..1 from its left and its top. */
    fun x(lon: Double): Float = ((lon + 180) / 360).toFloat()
    fun y(lat: Double): Float = ((TOP - lat) / (TOP - bottom)).toFloat()

    /** Is the sun up there at [at] (to a degree or so: no more is drawn). */
    fun day(lat: Double, lon: Double, at: Instant): Boolean {
        val t = at.atZone(ZoneOffset.UTC)
        val tilt = asin(0.39779 * sin(2 * PI * (t.dayOfYear - 80) / 365.25))
        val hour = (t.hour + t.minute / 60.0 + lon / 15 - 12) * PI / 12
        val la = lat * PI / 180
        return sin(la) * sin(tilt) + cos(la) * cos(tilt) * cos(hour) > 0
    }

    /** "12° N, 34° E": a spot without a name. */
    fun spoken(lat: Double, lon: Double): String =
        "${Math.round(kotlin.math.abs(lat))}° ${if (lat < 0) "S" else "N"}, ${Math.round(kotlin.math.abs(lon))}° ${if (lon < 0) "W" else "E"}"
}

/**
 * WHERE THE MAP IS LOOKED AT FROM (2026-12-21: "the map can be more interactive"): how far in ([zoom], 1 = the whole
 * world) and what is in the middle ([x], [y]: shares of the map from its left and its top). Plain arithmetic, so the
 * gestures can be tested without a screen.
 */
data class WorldView(val zoom: Float = 1f, val x: Float = 0.5f, val y: Float = 0.5f) {
    /** Never past the map's edge, never closer than [MAX_ZOOM]. */
    fun clamped(): WorldView {
        val z = zoom.coerceIn(1f, MAX_ZOOM); val half = 0.5f / z
        return WorldView(z, x.coerceIn(half, 1f - half), y.coerceIn(half, 1f - half))
    }
    /** Where the map's point ([fx], [fy]) is drawn on a canvas [w] by [h]. */
    fun sx(fx: Float, w: Float): Float = (fx - x) * zoom * w + w / 2
    fun sy(fy: Float, h: Float): Float = (fy - y) * zoom * h + h / 2
    /** The map's point under the canvas point. */
    fun fx(sx: Float, w: Float): Float = (sx - w / 2) / (zoom * w) + x
    fun fy(sy: Float, h: Float): Float = (sy - h / 2) / (zoom * h) + y
    /** The spot on Earth under a canvas point. */
    fun lat(sy: Float, h: Float): Double = (World.TOP - fy(sy, h) * (World.TOP - World.bottom)).coerceIn(World.bottom, World.TOP)
    fun lon(sx: Float, w: Float): Double = (fx(sx, w) * 360.0 - 180).coerceIn(-179.9, 179.9)
    /** [by] times closer (or further), the point under ([px], [py]) staying where it is. */
    fun zoomedAbout(by: Float, px: Float, py: Float, w: Float, h: Float): WorldView {
        val z = (zoom * by).coerceIn(1f, MAX_ZOOM)
        val ax = fx(px, w); val ay = fy(py, h)
        return WorldView(z, ax - (px - w / 2) / (z * w), ay - (py - h / 2) / (z * h)).clamped()
    }
    /** Dragged by ([dx], [dy]) canvas pixels: the map follows the finger. */
    fun panned(dx: Float, dy: Float, w: Float, h: Float): WorldView = copy(x = x - dx / (zoom * w), y = y - dy / (zoom * h)).clamped()

    companion object { const val MAX_ZOOM = 8f }
}

/** A PLACE WITH A WEATHER OF ITS OWN, to look at for the difference: what it is known for, in a few words, and its mark. */
class Elsewhere(val place: Place, val like: String, val sky: Sky)

/** Every sort of climate there is, all over the world, none of them near each other in the list. */
val ELSEWHERE: List<Elsewhere> = listOf(
    Elsewhere(Place("Tromsø", "Norway", 69.65, 18.96), "Arctic, yet mild", Sky.SNOW),
    Elsewhere(Place("Singapore", "Singapore", 1.35, 103.82), "Warm rain all year", Sky.RAIN),
    Elsewhere(Place("Aswan", "Egypt", 24.09, 32.90), "Almost never rains", Sky.CLEAR),
    Elsewhere(Place("Quito", "Ecuador", -0.18, -78.47), "Spring every day", Sky.PARTLY),
    Elsewhere(Place("Ulaanbaatar", "Mongolia", 47.89, 106.91), "The coldest capital", Sky.SNOW),
    Elsewhere(Place("Mumbai", "India", 19.08, 72.88), "The monsoon", Sky.THUNDER),
    Elsewhere(Place("Ushuaia", "Argentina", -54.80, -68.30), "The far south", Sky.CLOUD),
    Elsewhere(Place("Cape Town", "South Africa", -33.93, 18.42), "Dry summer, wet winter", Sky.PARTLY),
    Elsewhere(Place("Bergen", "Norway", 60.39, 5.32), "Rain more days than not", Sky.DRIZZLE),
    Elsewhere(Place("Alice Springs", "Australia", -23.70, 133.88), "Hot days, cold nights", Sky.CLEAR),
    Elsewhere(Place("Lima", "Peru", -12.05, -77.04), "Grey, and never any rain", Sky.FOG),
    Elsewhere(Place("Sapporo", "Japan", 43.06, 141.35), "Deep snow by the sea", Sky.SNOW),
    Elsewhere(Place("Yakutsk", "Russia", 62.03, 129.73), "Deep frost, hot summers", Sky.SNOW),
    Elsewhere(Place("Reykjavík", "Iceland", 64.15, -21.94), "Cool in every month", Sky.CLOUD),
)
