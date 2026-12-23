package com.eumeter.euweather.core

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.roundToInt

/** A saved place. [lat]/[lon] are already rounded ([roundCoord]).
 *  [here] marks the one place that follows "Use my location". */
data class Place(val name: String, val detail: String, val lat: Double, val lon: Double, val here: Boolean = false) {
    /** Identity: two places at the same rounded spot are the same place. */
    val key: String get() = String.format(Locale.ROOT, "%.2f_%.2f", lat, lon)

    /** Identity as a PAGE: "here" is its own page even when it stands on a saved place's spot. */
    val page: String get() = if (here) "here" else key
}

/**
 * ALL that leaves the phone is a coordinate, and only this coarse: two
 * decimals ≈ 1 km, about the finest model grid there is — a sharper fix
 * would buy no better forecast, only a sharper record of where someone is.
 */
fun roundCoord(v: Double): Double = (v * 100).roundToInt() / 100.0

/**
 * Open-Meteo (open-meteo.com): open model data from the national weather
 * services behind one keyless JSON API, CC BY 4.0. No account, no key, no
 * identifying header — the User-Agent names the app and nothing else.
 */
object OpenMeteo {
    private const val HOURLY = "temperature_2m,apparent_temperature,precipitation,precipitation_probability," +
        "weather_code,wind_speed_10m,wind_gusts_10m,wind_direction_10m,cloud_cover,pressure_msl," +
        "relative_humidity_2m,dew_point_2m,uv_index,is_day,snowfall"
    // snowfall (cm): what of the precipitation fell as snow, so snow is said as snow and in its own unit (2026-11-26)
    private const val DAILY = "weather_code,temperature_2m_max,temperature_2m_min,precipitation_sum," +
        "precipitation_probability_max,sunrise,sunset,wind_speed_10m_max,snowfall_sum"

    const val ATTRIBUTION = "Weather data by Open-Meteo.com"

    /** [source] null = the service's best match for the place; otherwise that one model. */
    fun forecastUrl(place: Place, source: Model? = null): String = String.format(
        Locale.ROOT,
        "https://api.open-meteo.com/v1/forecast?latitude=%.2f&longitude=%.2f&hourly=%s&daily=%s&timezone=auto&forecast_days=8",
        place.lat, place.lon, HOURLY, DAILY,
    ) + (source?.let { "&models=${it.id}" } ?: "")

    /**
     * WEATHER HISTORY's own ask (core/History.kt): only the hourly columns
     * History keeps — the same names as [forecastUrl], so a filled-in hour
     * reads exactly like one kept from a forecast — for the last [pastDays]
     * days and today. No daily block, no forecast beyond today: it feeds the
     * history files and nothing else.
     */
    fun historyUrl(place: Place, source: Model? = null, pastDays: Int = 1): String = String.format(
        Locale.ROOT,
        "https://api.open-meteo.com/v1/forecast?latitude=%.2f&longitude=%.2f&hourly=%s&timezone=auto&past_days=%d&forecast_days=1",
        place.lat, place.lon, HISTORY_HOURLY, pastDays.coerceIn(1, History.MAX_PAST_DAYS),
    ) + (source?.let { "&models=${it.id}" } ?: "")

    /**
     * THE DAYS JUST GONE, by the day (Explore's "lately", core/Visit.kt): the forecast service's own reading of the
     * last [pastDays] days, in the daily columns the forecast already asks for (so no name here is new). It is the
     * forecast models' analysis of those days, not a station's record and not the archive's reanalysis, which
     * arrives about a week late; shown beside the reanalysis' past years, and said to be another source.
     */
    fun recentUrl(place: Place, pastDays: Int = 14): String = String.format(
        Locale.ROOT,
        "https://api.open-meteo.com/v1/forecast?latitude=%.2f&longitude=%.2f&daily=%s&timezone=auto&past_days=%d&forecast_days=1",
        place.lat, place.lon, RECENT_DAILY, pastDays.coerceIn(1, History.MAX_PAST_DAYS),
    )

    private const val RECENT_DAILY = "temperature_2m_max,temperature_2m_min,precipitation_sum,snowfall_sum,wind_speed_10m_max"

    private const val HISTORY_HOURLY = "temperature_2m,apparent_temperature,precipitation,cloud_cover," +
        "wind_speed_10m,pressure_msl,relative_humidity_2m"

    fun searchUrl(name: String, language: String): String =
        "https://geocoding-api.open-meteo.com/v1/search?name=" + URLEncoder.encode(name.trim(), "UTF-8") +
            "&count=10&format=json&language=" + URLEncoder.encode(language, "UTF-8")

    /**
     * THE WAY OUT, for tests: when set, every request of euweather ([get], [getBytes]) is answered by this instead
     * of the network — a kept answer, or a thrown failure. So a screen can be drawn whole in a test (the radar with
     * its tiles, a page with its forecast) and nothing asks a public service. Never set by the app itself; a DEBUG
     * build told to over adb sets it to a stand-in on the test computer (src/debug TestWeather), a release has no such door.
     */
    @Volatile var standIn: ((url: String) -> ByteArray)? = null

    /** Blocking GET; call off the main thread. Throws on any failure. */
    fun get(url: String): String {
        standIn?.let { return String(it(url), Charsets.UTF_8) }
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000
            c.readTimeout = 15_000
            c.setRequestProperty("User-Agent", "euweather")
            c.setRequestProperty("Accept", "application/json")
            val code = c.responseCode
            val body = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val reason = runCatching { JSONObject(body).optString("reason") }.getOrNull().orEmpty()
                throw IllegalStateException(reason.ifBlank { "The weather service answered $code" })
            }
            return body
        } finally {
            c.disconnect()
        }
    }

    /**
     * WHY A REQUEST FAILED, in a person's words (2026-11-21: offline, the
     * page said only "Couldn't update", the same as a refusing service):
     * no connection, no answer in time, or what the service itself said.
     */
    fun whyFailed(e: Throwable): String = when (e) {
        is java.net.UnknownHostException, is java.net.ConnectException, is java.net.NoRouteToHostException -> "no connection"
        is java.net.SocketTimeoutException -> "no answer in time"
        is IllegalStateException -> e.message?.ifBlank { null }?.replaceFirstChar { it.lowercase() } ?: "the service refused"
        is java.io.IOException -> "the connection broke off"
        else -> "an answer that couldn't be read"
    }

    /** Blocking GET of a picture (a map tile); call off the main thread. Throws on any failure. */
    fun getBytes(url: String): ByteArray {
        standIn?.let { return it(url) }
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000
            c.readTimeout = 15_000
            c.setRequestProperty("User-Agent", "euweather")
            if (c.responseCode !in 200..299) throw IllegalStateException("The service answered ${c.responseCode}")
            return c.inputStream.use { it.readBytes() }
        } finally {
            c.disconnect()
        }
    }

    /** The geocoder's answer as places; an unknown name is an empty list. */
    fun parsePlaces(json: String): List<Place> {
        val results = JSONObject(json).optJSONArray("results") ?: return emptyList()
        return (0 until results.length()).mapNotNull { i ->
            val o = results.optJSONObject(i) ?: return@mapNotNull null
            if (!o.has("latitude") || !o.has("longitude")) return@mapNotNull null
            val detail = listOf(o.optString("admin1"), o.optString("country")).filter { it.isNotBlank() }.distinct().joinToString(", ")
            Triple(Place(o.optString("name").ifBlank { "Place" }, detail, roundCoord(o.getDouble("latitude")), roundCoord(o.getDouble("longitude"))), o.optString("admin2"), o.optString("admin3"))
        }.let { found ->
            // Two answers that read the same (the same name, region and country) are told apart by the district
            // the service gives for each; in the service's own order, which is its relevance (never ours, never A to Z).
            val same = found.groupingBy { it.first.name + "\u0001" + it.first.detail }.eachCount()
            found.map { (p, a2, a3) ->
                val finer = listOf(a2, a3).firstOrNull { it.isNotBlank() && it != p.name && it !in p.detail.split(", ") }
                if ((same[p.name + "\u0001" + p.detail] ?: 0) > 1 && finer != null) p.copy(detail = listOf(finer, p.detail).filter { it.isNotBlank() }.joinToString(", ")) else p
            }
        }
    }
}
