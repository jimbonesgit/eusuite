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
