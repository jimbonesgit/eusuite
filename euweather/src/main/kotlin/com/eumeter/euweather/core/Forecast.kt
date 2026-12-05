package com.eumeter.euweather.core

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * THE FORECAST, as euweather holds it: hour-by-hour columns (one array per
 * quantity, all the same length) and a row per day. Times are the PLACE's
 * local clock ([zone]) — a forecast for Lima reads in Lima's hours.
 *
 * Values are kept in the units the service sends (°C, km/h, mm, hPa, %);
 * [Units] converts at the moment of showing. A value the model doesn't give
 * for an hour is NaN, never 0 — "no rain" and "unknown" are different facts.
 *
 * Platform-neutral (see build.gradle.kts): no android.* in this package.
 */
class Hourly(
    val time: List<LocalDateTime>,
    val temp: FloatArray,
    val feels: FloatArray,
    /** mm fallen in the hour ENDING at [time]. */
    val rain: FloatArray,
    val rainChance: FloatArray,
    val code: IntArray,
    val wind: FloatArray,
    val gusts: FloatArray,
    /** Degrees the wind comes FROM. */
    val windDir: FloatArray,
    val cloud: FloatArray,
    val pressure: FloatArray,
    val humidity: FloatArray,
    val dew: FloatArray,
    val uv: FloatArray,
    val isDay: BooleanArray,
    /**
     * cm of fresh snow fallen in the hour ENDING at [time] (Open-Meteo `snowfall`); NaN = not given (a kept
     * answer from before it was asked for, or a model without it). Its water is already IN [rain], which is
     * all precipitation — rain, showers and melted snow — in mm: see [snowWater].
     */
    val snow: FloatArray = FloatArray(time.size) { Float.NaN },
) {
    val size: Int get() = time.size
}

class Day(
    val date: LocalDate,
    val code: Int,
    val max: Float,
    val min: Float,
    val rain: Float,
    val rainChance: Float,
    val sunrise: LocalDateTime?,
    val sunset: LocalDateTime?,
    val windMax: Float,
    /** cm of fresh snow over the day (`snowfall_sum`); NaN = not given. Its water is in [rain]. */
    val snow: Float = Float.NaN,
)

class Forecast(
    val zone: ZoneId,
    val hourly: Hourly,
    val days: List<Day>,
    /** When this was fetched, epoch millis. */
    val fetchedAt: Long,
    /**
     * The MODEL GRID POINT the answer is for — not the place asked about, but
     * the nearest cell of the model, and that cell's height. Shown as it is:
     * a forecast for a valley town read off a cell 300 m higher is a fact
     * worth knowing.
     */
    val gridLat: Double = Double.NaN,
    val gridLon: Double = Double.NaN,
    val elevation: Float = Float.NaN,
) {
    /**
     * Where [atMillis] falls on the hourly columns, as a fractional index
     * (3.5 = half past the fourth hour); NaN when outside the forecast.
     */
    fun indexAt(atMillis: Long): Float {
        if (hourly.size == 0) return Float.NaN
        val first = hourly.time.first().atZone(zone).toInstant().toEpochMilli()
        val i = (atMillis - first) / 3_600_000f
        return if (i < 0f || i > hourly.size - 1) Float.NaN else i
    }

    /** First hourly index of [date], or -1. */
    fun indexOfDay(date: LocalDate): Int = hourly.time.indexOfFirst { it.toLocalDate() == date }
}

/** Linear read between two hours; falls back to whichever side is known. */
fun FloatArray.at(i: Float): Float {
    if (i.isNaN() || isEmpty()) return Float.NaN
    val a = i.toInt().coerceIn(0, size - 1)
    val b = (a + 1).coerceAtMost(size - 1)
    val t = i - a
    val va = this[a]; val vb = this[b]
    return when {
        va.isNaN() -> vb
        vb.isNaN() -> va
        else -> va + (vb - va) * t
    }
}

/**
 * Parses an Open-Meteo `/v1/forecast` answer (iso8601 times, `timezone=auto`).
 * [source] is the single model it was asked of, if any: its columns are read
 * by their bare names, or with the model's id as a suffix — whichever the
 * answer carries.
 */
fun parseForecast(json: String, fetchedAt: Long, source: Model? = null): Forecast {
    val root = JSONObject(json)
    if (root.optBoolean("error")) throw IllegalStateException(root.optString("reason", "The weather service refused the request"))
    val zone = runCatching { ZoneId.of(root.optString("timezone", "UTC")) }.getOrDefault(ZoneId.of("UTC"))

    val h = root.getJSONObject("hourly")
    val times = h.getJSONArray("time")
    val n = times.length()
    fun col(o: JSONObject, key: String): JSONArray? = o.optJSONArray(key) ?: source?.let { o.optJSONArray("${key}_${it.id}") }
    fun floats(o: JSONObject, key: String, len: Int): FloatArray {
        val a: JSONArray? = col(o, key)
        return FloatArray(len) { i -> if (a == null || i >= a.length() || a.isNull(i)) Float.NaN else a.getDouble(i).toFloat() }
    }
    val codes = col(h, "weather_code")
    val day = col(h, "is_day")
    val hourly = Hourly(
        time = List(n) { LocalDateTime.parse(times.getString(it)) },
        temp = floats(h, "temperature_2m", n),
        feels = floats(h, "apparent_temperature", n),
        rain = floats(h, "precipitation", n),
        rainChance = floats(h, "precipitation_probability", n),
        code = IntArray(n) { i -> if (codes == null || i >= codes.length() || codes.isNull(i)) -1 else codes.getInt(i) },
        wind = floats(h, "wind_speed_10m", n),
        gusts = floats(h, "wind_gusts_10m", n),
        windDir = floats(h, "wind_direction_10m", n),
        cloud = floats(h, "cloud_cover", n),
        pressure = floats(h, "pressure_msl", n),
        humidity = floats(h, "relative_humidity_2m", n),
        dew = floats(h, "dew_point_2m", n),
        uv = floats(h, "uv_index", n),
        isDay = BooleanArray(n) { i -> day == null || i >= day.length() || day.isNull(i) || day.getInt(i) != 0 },
        snow = floats(h, "snowfall", n),
    )

    val days = ArrayList<Day>()
    val d = root.optJSONObject("daily")
    if (d != null) {
        val dates = d.getJSONArray("time")
        val m = dates.length()
        val max = floats(d, "temperature_2m_max", m); val min = floats(d, "temperature_2m_min", m)
        val rain = floats(d, "precipitation_sum", m); val chance = floats(d, "precipitation_probability_max", m)
        val wind = floats(d, "wind_speed_10m_max", m)
        val snow = floats(d, "snowfall_sum", m)
        val dc = col(d, "weather_code")
        fun stamp(key: String, i: Int): LocalDateTime? {
            val a = col(d, key) ?: return null
            if (i >= a.length() || a.isNull(i)) return null
            return runCatching { LocalDateTime.parse(a.getString(i)) }.getOrNull()
        }
        for (i in 0 until m) days += Day(
            date = LocalDate.parse(dates.getString(i)),
            code = if (dc == null || i >= dc.length() || dc.isNull(i)) -1 else dc.getInt(i),
            max = max[i], min = min[i], rain = rain[i], rainChance = chance[i],
            sunrise = stamp("sunrise", i), sunset = stamp("sunset", i), windMax = wind[i], snow = snow[i],
        )
    }
    return Forecast(
        zone, hourly, days, fetchedAt,
        root.optDouble("latitude", Double.NaN), root.optDouble("longitude", Double.NaN), root.optDouble("elevation", Double.NaN).toFloat(),
    )
}
