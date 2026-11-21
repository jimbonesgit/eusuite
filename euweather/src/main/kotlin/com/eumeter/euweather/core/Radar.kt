package com.eumeter.euweather.core

import org.json.JSONObject

/**
 * RADAR for the map: RainViewer's open composite of the world's weather
 * radars — what has actually been MEASURED falling, every ten minutes over
 * the last two hours. Not a forecast, and blank where no radar reaches.
 *
 * The index lists the frames; each frame is a set of ordinary map tiles.
 */
const val RADAR_INDEX = "https://api.rainviewer.com/public/weather-maps.json"

/** The service draws no finer than this; the map stretches it beyond. */
const val RADAR_MAX_ZOOM = 7

/**
 * SATELLITE for the map: NASA's GIBS serves each day's true-colour picture
 * from the VIIRS instrument on the NOAA-20 satellite as ordinary map tiles —
 * what the cloud actually looked like from orbit in the early afternoon,
 * local time, of [date]. One picture a day, not a loop; today's is still
 * being flown, so yesterday's is the last whole one.
 */
const val SATELLITE_MAX_ZOOM = 9

fun satelliteTiles(date: java.time.LocalDate): String =
    "https://gibs.earthdata.nasa.gov/wmts/epsg3857/best/VIIRS_NOAA20_CorrectedReflectance_TrueColor/default/$date/GoogleMapsCompatible_Level9/{z}/{y}/{x}.jpg"

/** [time] is epoch seconds; [tiles] a {z}/{x}/{y} tile address. [forecast] marks the service's own short extrapolation, when it gives one. */
class RadarFrame(val time: Long, val tiles: String, val forecast: Boolean)

fun parseRadar(json: String): List<RadarFrame> {
    val root = JSONObject(json)
    val host = root.optString("host").ifBlank { return emptyList() }
    val radar = root.optJSONObject("radar") ?: return emptyList()
    val out = ArrayList<RadarFrame>()
    for ((key, forecast) in listOf("past" to false, "nowcast" to true)) {
        val a = radar.optJSONArray(key) ?: continue
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val path = o.optString("path")
            if (path.isBlank() || !o.has("time")) continue
            // 256-px tiles, colour scheme 2, smoothed, snow shown apart.
            out += RadarFrame(o.getLong("time"), "$host$path/256/{z}/{x}/{y}/2/1_1.png", forecast)
        }
    }
    return out.sortedBy { it.time }
}

/**
 * What a radar picture says round a place, from its pixels: the share of the
 * ground within 25 and 50 km with an echo, and the nearest echo's distance
 * (km; NaN when none within [reachKm]) and compass bearing from the place.
 */
class RadarRead(val within25: Float, val within50: Float, val nearestKm: Float, val nearestBearing: Float)

/** A pixel counts as an echo from this opacity (the service draws faint fringes round every echo). */
const val ECHO_ALPHA = 40

/**
 * [pixels] (ARGB, [n] × [n]) of [patch], read round ([lat], [lon]): counted
 * over pixels as squares of the same size (the patch is small enough that a
 * pixel's ground size barely changes across it), distances along the ground.
 */
fun readRadar(pixels: IntArray, n: Int, patch: Patch, lat: Double, lon: Double, reachKm: Double = 150.0): RadarRead {
    val mpp = patch.metresPerPixel(lat) / 1000.0
    val px = (tileX(lon, patch.z) - patch.x0) * patch.tilePx
    val py = (tileY(lat, patch.z) - patch.y0) * patch.tilePx
    var in25 = 0; var wet25 = 0; var in50 = 0; var wet50 = 0
    var best = Double.MAX_VALUE; var bx = 0.0; var by = 0.0
    val r = (reachKm / mpp).toInt() + 1
    val x0 = (px - r).toInt().coerceAtLeast(0); val x1 = (px + r).toInt().coerceAtMost(n - 1)
    val y0 = (py - r).toInt().coerceAtLeast(0); val y1 = (py + r).toInt().coerceAtMost(n - 1)
    for (y in y0..y1) for (x in x0..x1) {
        val dx = (x + 0.5 - px) * mpp; val dy = (y + 0.5 - py) * mpp
        val d = kotlin.math.sqrt(dx * dx + dy * dy)
        if (d > reachKm) continue
        val wet = pixels[y * n + x] ushr 24 >= ECHO_ALPHA
        if (d <= 25.0) { in25++; if (wet) wet25++ }
        if (d <= 50.0) { in50++; if (wet) wet50++ }
        if (wet && d < best) { best = d; bx = dx; by = dy }
    }
    val bearing = if (best == Double.MAX_VALUE) Float.NaN else ((Math.toDegrees(kotlin.math.atan2(bx, -by)) + 360.0) % 360.0).toFloat()
    return RadarRead(if (in25 == 0) 0f else wet25.toFloat() / in25, if (in50 == 0) 0f else wet50.toFloat() / in50, if (best == Double.MAX_VALUE) Float.NaN else best.toFloat(), bearing)
}
