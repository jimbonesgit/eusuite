package com.eumeter.euweather

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.eumeter.euweather.core.ALERT_FROST
import com.eumeter.euweather.core.ALERT_RAIN
import com.eumeter.euweather.core.Alert
import com.eumeter.euweather.core.Condition
import com.eumeter.euweather.core.Forecast
import com.eumeter.euweather.core.Model
import com.eumeter.euweather.core.ModelRun
import com.eumeter.euweather.core.parseModels
import com.eumeter.euweather.core.Line
import com.eumeter.euweather.core.Place
import com.eumeter.euweather.core.RainUnit
import com.eumeter.euweather.core.TempUnit
import com.eumeter.euweather.core.Units
import com.eumeter.euweather.core.WindUnit
import com.eumeter.euweather.core.parseForecast
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDateTime

/**
 * What euweather keeps, all of it on this device: the saved places, which
 * lines and units are on (SharedPreferences), and the LAST forecast per
 * place as the service sent it (a file each) — so the app opens on
 * something at once and still reads with no connection.
 */
class Store(private val ctx: Context) {
    private val prefs = ctx.getSharedPreferences("euweather", Context.MODE_PRIVATE)

    var places by mutableStateOf(loadPlaces()); private set
    var selectedKey by mutableStateOf(prefs.getString("selected", null)); private set
    var lines by mutableStateOf(
        prefs.getStringSet("lines", emptySet()).orEmpty().mapNotNull { k -> Line.entries.firstOrNull { it.key == k } }.toSet(),
    ); private set
    var units by mutableStateOf(
        Units(
            TempUnit.entries.firstOrNull { it.key == prefs.getString("temp", null) } ?: TempUnit.C,
            WindUnit.entries.firstOrNull { it.key == prefs.getString("wind", null) } ?: WindUnit.KMH,
            RainUnit.entries.firstOrNull { it.key == prefs.getString("rain", null) } ?: RainUnit.MM,
        ),
    ); private set

    var theme by mutableStateOf(ThemeMode.entries.firstOrNull { it.key == prefs.getString("theme", null) } ?: ThemeMode.DARK); private set

    fun useTheme(t: ThemeMode) { theme = t; prefs.edit().putString("theme", t.key).apply() }

    /** The one model the forecast is taken from; null = the service's best match (More › Forecast from). */
    var source by mutableStateOf(Model.entries.firstOrNull { it.id == prefs.getString("source", null) }); private set

    fun useSource(m: Model?) { source = m; prefs.edit().putString("source", m?.id).apply() }

    /** Moves [p] one up the list — the order is the person's, never A–Z. */
    fun moveUp(p: Place) {
        val i = places.indexOfFirst { it.key == p.key }
        if (i <= 0) return
        places = places.toMutableList().apply { add(i - 1, removeAt(i)) }
        savePlaces()
    }

    /** The models drawn over the forecast (More › Compare models). */
    var models by mutableStateOf(
        prefs.getStringSet("models", emptySet()).orEmpty().mapNotNull { k -> Model.entries.firstOrNull { it.id == k } }.toSet(),
    ); private set

    /** Your conditions, in the order they were made. */
    var conditions by mutableStateOf(
        runCatching {
            val a = JSONArray(prefs.getString("conditions", "[]"))
            (0 until a.length()).map { Condition.fromJson(a.getJSONObject(it)) }
        }.getOrDefault(emptyList()),
    ); private set

    var tellRain by mutableStateOf(prefs.getBoolean("tell_rain", false)); private set
    var tellFrost by mutableStateOf(prefs.getBoolean("tell_frost", false)); private set

    /** Is there anything to tell unasked? (Decides whether a background refresh runs at all.) */
    val anyTelling: Boolean get() = tellRain || tellFrost || conditions.any { it.notify }

    val selected: Place? get() = places.firstOrNull { it.key == selectedKey } ?: places.firstOrNull()

    fun select(p: Place) { selectedKey = p.key; prefs.edit().putString("selected", p.key).apply() }

    /** Adds (or re-finds) [p] and makes it the place shown. Order = the order added. */
    fun add(p: Place) {
        // "Here" is ONE place that moves; the same spot twice is one place.
        val kept = places.filterNot { it.key == p.key || (p.here && it.here) }
        if (p.here) places.firstOrNull { it.here && it.key != p.key }?.let { old -> ctx.filesDir.listFiles()?.filter { it.name.contains("_${old.key}") }?.forEach { it.delete() } }
        places = kept + p
        savePlaces(); select(p)
    }

    fun remove(p: Place) {
        places = places.filterNot { it.key == p.key }
        // Everything kept for it: forecasts (one per source), models, field, past years.
        ctx.filesDir.listFiles()?.filter { it.name.contains("_${p.key}") }?.forEach { it.delete() }
        savePlaces()
        if (selectedKey == p.key) { selectedKey = places.firstOrNull()?.key; prefs.edit().putString("selected", selectedKey).apply() }
    }

    fun setLine(line: Line, on: Boolean) {
        lines = if (on) lines + line else lines - line
        prefs.edit().putStringSet("lines", lines.map { it.key }.toSet()).apply()
    }

    fun useUnits(u: Units) {
        units = u
        prefs.edit().putString("temp", u.temp.key).putString("wind", u.wind.key).putString("rain", u.rain.key).apply()
    }

    fun useModel(m: Model, on: Boolean) {
        models = if (on) models + m else models - m
        prefs.edit().putStringSet("models", models.map { it.id }.toSet()).apply()
    }

    /** Adds a condition, or replaces the one with its id (keeping its place in the order). */
    fun putCondition(c: Condition) {
        conditions = if (conditions.any { it.id == c.id }) conditions.map { if (it.id == c.id) c else it } else conditions + c
        saveConditions()
    }

    fun removeCondition(id: String) { conditions = conditions.filterNot { it.id == id }; saveConditions() }

    private fun saveConditions() {
        val a = JSONArray()
        for (c in conditions) a.put(c.toJson())
        prefs.edit().putString("conditions", a.toString()).apply()
    }

    fun useTellRain(on: Boolean) { tellRain = on; prefs.edit().putBoolean("tell_rain", on).apply() }
    fun useTellFrost(on: Boolean) { tellFrost = on; prefs.edit().putBoolean("tell_frost", on).apply() }

    /**
     * Has this event been told already? Rain is the same rain if it starts
     * within three hours of the one last told — forecasts shuffle a shower's
     * start by an hour between runs, and that is not news.
     */
    fun told(a: Alert): Boolean = when (a.kind) {
        ALERT_RAIN -> prefs.getString("told_rain", null)?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }
            ?.let { last -> !a.at.isBefore(last.minusHours(3)) && !a.at.isAfter(last.plusHours(3)) } ?: false
        ALERT_FROST -> prefs.getString("told_frost", null) == a.key
        else -> a.key in prefs.getStringSet("told_condition", emptySet()).orEmpty()
    }

    fun markTold(a: Alert) {
        when (a.kind) {
            ALERT_RAIN -> prefs.edit().putString("told_rain", a.at.toString()).apply()
            ALERT_FROST -> prefs.edit().putString("told_frost", a.key).apply()
            else -> {
                val old = prefs.getStringSet("told_condition", emptySet()).orEmpty()
                prefs.edit().putStringSet("told_condition", (if (old.size > 60) emptySet() else old) + a.key).apply()
            }
        }
    }

    private fun modelsFile(p: Place) = File(ctx.filesDir, "models_${p.key}.json")

    /** The kept model comparison for [p] laid on [onto], and when it was fetched; null if none. Blocking. */
    fun cachedModels(p: Place, models: Set<Model>, onto: Forecast): Pair<List<ModelRun>, Long>? {
        val f = modelsFile(p)
        if (!f.exists()) return null
        return runCatching { parseModels(f.readText(), models, onto) to f.lastModified() }.getOrNull()
    }

    fun keepModels(p: Place, json: String) {
        val tmp = File(ctx.filesDir, "models_${p.key}.json.tmp")
        tmp.writeText(json)
        if (!tmp.renameTo(modelsFile(p))) tmp.delete()
    }

    private fun cacheFile(p: Place, src: Model?) = File(ctx.filesDir, "forecast_${p.key}${src?.let { "_" + it.id }.orEmpty()}.json")

    /** The last forecast kept for [p], or null (none, or unreadable). Blocking. */
    fun cached(p: Place, src: Model? = source): Forecast? {
        val f = cacheFile(p, src)
        if (!f.exists()) return null
        return runCatching { parseForecast(f.readText(), f.lastModified(), src) }.getOrNull()
    }

    /** A kept file of another kind for [p] ("field_near", "climate_2016_2025"…), or null. */
    fun readKept(p: Place, kind: String): Pair<String, Long>? {
        val f = File(ctx.filesDir, "${kind}_${p.key}.json")
        return if (f.exists()) runCatching { f.readText() to f.lastModified() }.getOrNull() else null
    }

    fun keepAs(p: Place, kind: String, json: String) {
        val tmp = File(ctx.filesDir, "${kind}_${p.key}.json.tmp")
        tmp.writeText(json)
        if (!tmp.renameTo(File(ctx.filesDir, "${kind}_${p.key}.json"))) tmp.delete()
    }

    /** Keeps the service's answer for [p]; written whole or not at all. Blocking. */
    fun keep(p: Place, json: String, src: Model? = source) {
        val tmp = File(cacheFile(p, src).path + ".tmp")
        tmp.writeText(json)
        if (!tmp.renameTo(cacheFile(p, src))) tmp.delete()
    }

    private fun loadPlaces(): List<Place> = runCatching {
        val a = JSONArray(prefs.getString("places", "[]"))
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Place(o.getString("name"), o.optString("detail"), o.getDouble("lat"), o.getDouble("lon"), o.optBoolean("here"))
        }
    }.getOrDefault(emptyList())

    private fun savePlaces() {
        val a = JSONArray()
        for (p in places) a.put(JSONObject().put("name", p.name).put("detail", p.detail).put("lat", p.lat).put("lon", p.lon).put("here", p.here))
        prefs.edit().putString("places", a.toString()).apply()
    }
}
