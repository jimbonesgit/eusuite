package com.eumeter.euweather.core

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.time.LocalDateTime
import java.util.Locale
import kotlin.math.cos
import kotlin.math.max

/**
 * AROUND HERE, the basic kind: the forecast at the place and at the eight
 * compass points [AROUND_KM] away — nine points, one request. Enough to see
 * that it is raining to the west and dry to the east, and so what is on its
 * way; nothing like a map, and priced accordingly (Jim, 2026-11-13: the
 * 49-point field was "way overdone … if so costly").
 */
const val AROUND_KM = 100

/** The nine points in the order asked and drawn: rows north → south, west → east. */
val AROUND_NAMES = listOf("NW", "N", "NE", "W", "Here", "E", "SW", "S", "SE")

/**
 * Every column is [point][hour]. [time] is UTC — nine points can straddle
 * time zones, so they are asked for in one clock and shown in the place's.
 */
class Around(
    val lats: DoubleArray,
    val lons: DoubleArray,
    val time: List<LocalDateTime>,
    val temp: Array<FloatArray>,
    val rain: Array<FloatArray>,
    val wind: Array<FloatArray>,
    val dir: Array<FloatArray>,
    val code: Array<IntArray>,
    val fetchedAt: Long,
)

/** The three latitudes (north → south) and longitudes (west → east): [km] apart on the ground, not in degrees. */
fun aroundGrid(place: Place, km: Int = AROUND_KM): Pair<DoubleArray, DoubleArray> {
    val dLat = km / 111.0
    val dLon = dLat / max(0.2, cos(Math.toRadians(place.lat)))
    val lats = DoubleArray(3) { r -> roundCoord((place.lat + (1 - r) * dLat).coerceIn(-89.0, 89.0)) }
    val lons = DoubleArray(3) { c -> roundCoord(((place.lon + (c - 1) * dLon + 540.0) % 360.0) - 180.0) }
    return lats to lons
}

fun aroundUrl(place: Place): String {
    val (lats, lons) = aroundGrid(place)
    val la = (0 until 9).joinToString(",") { String.format(Locale.ROOT, "%.2f", lats[it / 3]) }
    val lo = (0 until 9).joinToString(",") { String.format(Locale.ROOT, "%.2f", lons[it % 3]) }
    return "https://api.open-meteo.com/v1/forecast?latitude=$la&longitude=$lo" +
        "&hourly=temperature_2m,precipitation,weather_code,wind_speed_10m,wind_direction_10m&forecast_days=2&timezone=GMT"
}

/** Reads a many-places answer (a JSON list, one forecast per point, in the order asked). */
fun parseAround(json: String, place: Place, fetchedAt: Long): Around {
    val (lats, lons) = aroundGrid(place)
    val root = JSONTokener(json).nextValue()
    val list: List<JSONObject> = when (root) {
        is JSONArray -> (0 until root.length()).map { root.getJSONObject(it) }
        is JSONObject -> if (root.optBoolean("error")) throw IllegalStateException(root.optString("reason")) else listOf(root)
        else -> emptyList()
    }
    if (list.size != 9) throw IllegalStateException("Expected 9 points, got ${list.size}")
    val times = list[0].getJSONObject("hourly").getJSONArray("time")
    val hours = times.length()
    fun column(key: String): Array<FloatArray> = Array(9) { p ->
        val a = list[p].optJSONObject("hourly")?.optJSONArray(key)
        FloatArray(hours) { i -> if (a == null || i >= a.length() || a.isNull(i)) Float.NaN else a.getDouble(i).toFloat() }
    }
    val codes = Array(9) { p ->
        val a = list[p].optJSONObject("hourly")?.optJSONArray("weather_code")
        IntArray(hours) { i -> if (a == null || i >= a.length() || a.isNull(i)) -1 else a.getInt(i) }
    }
    return Around(
        lats, lons, List(hours) { LocalDateTime.parse(times.getString(it)) },
        column("temperature_2m"), column("precipitation"), column("wind_speed_10m"), column("wind_direction_10m"), codes, fetchedAt,
    )
}
