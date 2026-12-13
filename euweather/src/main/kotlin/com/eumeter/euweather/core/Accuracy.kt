package com.eumeter.euweather.core

import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale
import kotlin.math.abs

/**
 * WHICH MODEL DOES BEST HERE — measured, not asserted. For the last
 * [ACCURACY_DAYS] days at this place, what each model SAID one, two and
 * three days ahead (Open-Meteo keeps every model's earlier runs) is set
 * against what then happened.
 *
 * "What happened" is the archive's reanalysis — the same record Climate is
 * built on: a model's reconstruction constrained by the observations, on a
 * grid; not a thermometer at the place. It is one common yardstick for all
 * the models, and is said to be what it is wherever a score is shown.
 */
const val ACCURACY_DAYS = 30

/** The archive runs about five days behind; the scored window ends there. */
const val ARCHIVE_LAG_DAYS = 6

val LEADS = listOf(1, 2, 3)

/** A day counts as a rain day from this much, for calling rain right or wrong. */
const val RAIN_DAY_MM = 1f

fun previousRunsUrl(place: Place, models: Collection<Model>): String {
    val vars = LEADS.joinToString(",") { "temperature_2m_previous_day$it,precipitation_previous_day$it" }
    return String.format(
        Locale.ROOT,
        "https://previous-runs-api.open-meteo.com/v1/forecast?latitude=%.2f&longitude=%.2f&hourly=%s&models=%s&past_days=%d&forecast_days=1&timezone=auto",
        place.lat, place.lon, vars, models.joinToString(",") { it.id }, ACCURACY_DAYS + ARCHIVE_LAG_DAYS + 1,
    )
}

fun truthUrl(place: Place, start: LocalDate, end: LocalDate): String = String.format(
    Locale.ROOT,
    "https://archive-api.open-meteo.com/v1/archive?latitude=%.2f&longitude=%.2f&start_date=%s&end_date=%s&hourly=temperature_2m,precipitation&timezone=auto",
    place.lat, place.lon, start, end,
)

/** What happened, hour by hour, by the archive. */
class Truth(val time: List<LocalDateTime>, val temp: FloatArray, val rain: FloatArray, val gridLat: Double, val gridLon: Double, val elevation: Float)

fun parseTruth(json: String): Truth {
    val root = JSONObject(json)
    if (root.optBoolean("error")) throw IllegalStateException(root.optString("reason", "The archive refused the request"))
    val h = root.getJSONObject("hourly")
    val t = h.getJSONArray("time")
    val n = t.length()
    fun floats(key: String): FloatArray {
        val a = h.optJSONArray(key)
        return FloatArray(n) { i -> if (a == null || i >= a.length() || a.isNull(i)) Float.NaN else a.getDouble(i).toFloat() }
    }
    return Truth(
        List(n) { LocalDateTime.parse(t.getString(it)) }, floats("temperature_2m"), floats("precipitation"),
        root.optDouble("latitude", Double.NaN), root.optDouble("longitude", Double.NaN), root.optDouble("elevation", Double.NaN).toFloat(),
    )
}

/**
 * One model, one lead time, scored. Every figure comes with what it was
 * counted over ([hours], [days]) — a score on forty hours is not one on
 * seven hundred.
 */
class ModelScore(
    val model: Model,
    /** Days ahead the forecast was made. */
    val lead: Int,
    val hours: Int,
    /** Mean absolute error of the hourly temperature: how far off, on average, either way. */
    val mae: Float,
    /** Mean error, signed: above 0 the model runs warm, below it runs cold. */
    val bias: Float,
    /** The share of hours it was within 2 °C. */
    val within2: Float,
    val days: Int,
    /** Rain days ([RAIN_DAY_MM] or more) it forecast and that came. */
    val hits: Int,
    /** Rain days it forecast that stayed dry. */
    val falseAlarms: Int,
    /** Rain days it did not forecast. */
    val misses: Int,
    /** All the rain it forecast over all that fell: above 1 it forecasts too much, below too little. NaN when none fell. */
    val amountRatio: Float,
)

/**
 * Scores each of [models] at each lead in [LEADS] from a previous-runs
 * answer and the [truth]. A model with fewer than five days of hours to go
 * on at a lead is left out at that lead rather than scored on scraps.
 */
fun scoreModels(previous: String, truth: Truth, models: Collection<Model>): List<ModelScore> {
    val h = JSONObject(previous).optJSONObject("hourly") ?: return emptyList()
    val times = h.optJSONArray("time") ?: return emptyList()
    val at = HashMap<LocalDateTime, Int>(truth.time.size * 2)
    truth.time.forEachIndexed { i, t -> at[t] = i }
    val stamps = List(times.length()) { runCatching { LocalDateTime.parse(times.getString(it)) }.getOrNull() }
    val out = ArrayList<ModelScore>()
    for (m in models) for (lead in LEADS) {
        fun col(name: String) = h.optJSONArray("${name}_previous_day${lead}_${m.id}") ?: (if (models.size == 1) h.optJSONArray("${name}_previous_day$lead") else null)
        val temp = col("temperature_2m") ?: continue
        val rain = col("precipitation")
        var n = 0; var absSum = 0.0; var sum = 0.0; var close = 0
        // Per local day: (hours known, forecast total, fallen total).
        val daily = HashMap<LocalDate, DoubleArray>()
        for (i in stamps.indices) {
            val t = stamps[i] ?: continue
            val j = at[t] ?: continue
            if (i < temp.length() && !temp.isNull(i) && !truth.temp[j].isNaN()) {
                val e = temp.getDouble(i) - truth.temp[j]
                n++; absSum += abs(e); sum += e; if (abs(e) <= 2.0) close++
            }
            if (rain != null && i < rain.length() && !rain.isNull(i) && !truth.rain[j].isNaN()) {
                val d = daily.getOrPut(fellOnDay(t)) { DoubleArray(3) }       // the hour ENDING at t: the day it fell on
                d[0] += 1.0; d[1] += rain.getDouble(i); d[2] += truth.rain[j]
            }
        }
        if (n < 24 * 5) continue
        var hits = 0; var alarms = 0; var misses = 0; var days = 0; var said = 0.0; var fell = 0.0
        for (d in daily.values) {
            if (d[0] < 20) continue                    // a part-day's total is not a day's
            days++; said += d[1]; fell += d[2]
            val f = d[1] >= RAIN_DAY_MM; val o = d[2] >= RAIN_DAY_MM
            if (f && o) hits++ else if (f) alarms++ else if (o) misses++
        }
        out += ModelScore(
            m, lead, n, (absSum / n).toFloat(), (sum / n).toFloat(), close.toFloat() / n,
            days, hits, alarms, misses, if (fell > 0.0) (said / fell).toFloat() else Float.NaN,
        )
    }
    return out
}

// ── A second yardstick: a thermometer ──────────────────────────────────────
//
// The reanalysis is made with ECMWF's own forecasting system, so judging
// the models by it tilts ECMWF's way. An airport's weather station is
// nobody's model: its routine reports (METAR) are the air temperature as
// measured, to the whole degree, about every half hour. aviationweather.gov
// (the US weather service) serves the world's, without a key, for roughly
// the last eight days. Fewer days and temperature only — but independent.
//
// It is a SECOND service, so it is asked only when the person chooses to,
// and what it is sent is coarser than anything else: a box about 150 km
// across round the place, to one decimal.

/** How far a station may be and still stand for the place. */
const val STATION_MAX_KM = 80

class Station(val id: String, val name: String, val lat: Double, val lon: Double, val elevation: Float, val km: Int)

fun stationsUrl(place: Place): String {
    val dLat = 0.7; val dLon = 0.7 / kotlin.math.max(0.3, kotlin.math.cos(Math.toRadians(place.lat)))
    return String.format(
        Locale.ROOT, "https://aviationweather.gov/api/data/stationinfo?bbox=%.1f,%.1f,%.1f,%.1f&format=json",
        place.lat - dLat, place.lon - dLon, place.lat + dLat, place.lon + dLon,
    )
}

/** The stations in the answer that report measurements, nearest first, within [STATION_MAX_KM]. */
fun parseStations(json: String, place: Place): List<Station> {
    val a = org.json.JSONArray(json)
    val out = ArrayList<Station>()
    for (i in 0 until a.length()) {
        val o = a.optJSONObject(i) ?: continue
        val kinds = o.optJSONArray("siteType")
        if (kinds == null || (0 until kinds.length()).none { kinds.optString(it) == "METAR" }) continue
        if (!o.has("lat") || !o.has("lon")) continue
        val lat = o.getDouble("lat"); val lon = o.getDouble("lon")
        // Great-circle distance.
        val p1 = Math.toRadians(place.lat); val p2 = Math.toRadians(lat)
        val h = Math.pow(Math.sin((p2 - p1) / 2), 2.0) + Math.cos(p1) * Math.cos(p2) * Math.pow(Math.sin(Math.toRadians(lon - place.lon) / 2), 2.0)
        val km = (2 * 6371.0 * Math.asin(Math.sqrt(h))).toInt()
        if (km <= STATION_MAX_KM) out += Station(o.optString("icaoId"), o.optString("site"), lat, lon, o.optDouble("elev", Double.NaN).toFloat(), km)
    }
    return out.filter { it.id.isNotBlank() }.sortedBy { it.km }
}

fun metarUrl(stationId: String): String = "https://aviationweather.gov/api/data/metar?ids=$stationId&format=json&hours=360"

/**
 * A station's reports as hourly [Truth] in [zone] (the place's clock, as the
 * forecasts are in): each hour takes the report nearest it, if within 20
 * minutes. Rain is left unknown — a METAR is not a rain gauge.
 */
fun parseMetar(json: String, zone: java.time.ZoneId): Truth {
    val a = org.json.JSONArray(json)
    // hour (epoch hours) → (seconds off the hour, temperature)
    val best = HashMap<Long, Pair<Long, Float>>()
    var lat = Double.NaN; var lon = Double.NaN; var elev = Float.NaN
    for (i in 0 until a.length()) {
        val o = a.optJSONObject(i) ?: continue
        if (!o.has("obsTime") || o.isNull("temp")) continue
        val t = o.getLong("obsTime")
        val hour = (t + 1800) / 3600
        val off = abs(t - hour * 3600)
        if (off > 20 * 60) continue
        val had = best[hour]
        if (had == null || off < had.first) best[hour] = off to o.getDouble("temp").toFloat()
        if (lat.isNaN()) { lat = o.optDouble("lat", Double.NaN); lon = o.optDouble("lon", Double.NaN); elev = o.optDouble("elev", Double.NaN).toFloat() }
    }
    val hours = best.keys.sorted()
    return Truth(
        hours.map { java.time.Instant.ofEpochSecond(it * 3600).atZone(zone).toLocalDateTime() },
        FloatArray(hours.size) { best[hours[it]]!!.second }, FloatArray(hours.size) { Float.NaN }, lat, lon, elev,
    )
}

/** The time zone a previous-runs (or any forecast) answer is in. */
fun zoneOf(json: String): java.time.ZoneId =
    runCatching { java.time.ZoneId.of(JSONObject(json).optString("timezone", "UTC")) }.getOrDefault(java.time.ZoneId.of("UTC"))
