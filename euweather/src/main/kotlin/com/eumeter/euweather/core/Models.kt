package com.eumeter.euweather.core

import org.json.JSONObject
import java.time.LocalDateTime
import java.util.Locale

/**
 * The weather models a forecast can be compared across. The plain forecast
 * is the service's own best pick for the place; these are single models,
 * drawn over it — where they agree the forecast is firm, where they fan out
 * it is not.
 */
enum class Model(val id: String, val title: String, val about: String) {
    ECMWF("ecmwf_ifs025", "ECMWF", "The European Centre for Medium-Range Weather Forecasts. Global, about 25 km as open data; widely the most reliable beyond three days."),
    ICON("icon_seamless", "ICON", "Germany's weather service (DWD). Global at 13 km, 7 km over Europe and 2 km over central Europe; strong on European detail."),
    GFS("gfs_seamless", "GFS", "The United States' NOAA. Global at 13–25 km, with a 3 km model over North America."),
    METEOFRANCE("meteofrance_seamless", "Météo-France", "France's weather service. Global ARPEGE, with AROME at about 1.5 km over France and its neighbours."),
    GEM("gem_seamless", "GEM", "Canada's weather service. Global at 15 km, 2.5 km over Canada."),
}

/** The forecast when no model is chosen, as a word on a chip; [BEST_MATCH_ABOUT] says what it is. */
const val AUTO_MODEL = "Automatic"

/** The same where there is room to say it: what "automatic" picks. */
const val AUTO_MODEL_LONG = "Automatic (the finest model for each hour)"

/** What the plain forecast is when no model is chosen. */
const val BEST_MATCH_ABOUT = "Automatic is what Open-Meteo calls its “best match”: the service picks, hour by hour, the finest model that covers this place — local high-resolution " +
    "models for the first days, global ones further out."

/** One model's hours, laid on the SAME index as the forecast it is compared with. */
class ModelRun(val model: Model, val temp: FloatArray, val rain: FloatArray) {
    val known: Boolean get() = temp.any { !it.isNaN() }
}

fun modelsUrl(place: Place, models: Collection<Model>): String = String.format(
    Locale.ROOT,
    "https://api.open-meteo.com/v1/forecast?latitude=%.2f&longitude=%.2f&hourly=temperature_2m,precipitation&models=%s&timezone=auto&forecast_days=8",
    place.lat, place.lon, models.joinToString(",") { it.id },
)

/**
 * Reads a multi-model answer onto [onto]'s hours. With several models asked
 * for, each column carries the model's id as a suffix
 * (`temperature_2m_icon_seamless`); with one, the bare name. A model the
 * answer doesn't carry comes back all-unknown, never as an error — the
 * comparison is an extra, and must not be able to break the forecast.
 */
fun parseModels(json: String, models: Collection<Model>, onto: Forecast): List<ModelRun> {
    val hourly = JSONObject(json).optJSONObject("hourly") ?: return emptyList()
    val times = hourly.optJSONArray("time") ?: return emptyList()
    val index = HashMap<LocalDateTime, Int>(onto.hourly.size * 2)
    onto.hourly.time.forEachIndexed { i, t -> index[t] = i }
    val at = IntArray(times.length()) { i -> runCatching { index[LocalDateTime.parse(times.getString(i))] }.getOrNull() ?: -1 }
    fun column(name: String, model: Model): FloatArray {
        val out = FloatArray(onto.hourly.size) { Float.NaN }
        val a = hourly.optJSONArray("${name}_${model.id}") ?: (if (models.size == 1) hourly.optJSONArray(name) else null) ?: return out
        for (i in 0 until minOf(a.length(), at.size)) if (at[i] >= 0 && !a.isNull(i)) out[at[i]] = a.getDouble(i).toFloat()
        return out
    }
    return models.map { ModelRun(it, column("temperature_2m", it), column("precipitation", it)) }
}
