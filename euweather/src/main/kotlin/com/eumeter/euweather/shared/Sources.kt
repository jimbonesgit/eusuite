package com.eumeter.euweather

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.euweather.core.BEST_MATCH_ABOUT
import com.eumeter.euweather.core.Forecast
import com.eumeter.euweather.core.ModelRun
import com.eumeter.euweather.core.OpenMeteo
import com.eumeter.euweather.core.compass
import com.eumeter.euweather.core.pressure
import com.eumeter.euweather.core.uv
import com.eumeter.euweather.core.TableCell
import com.eumeter.euweather.core.TableCol
import com.eumeter.euweather.core.Place
import com.eumeter.euweather.core.WET_MM
import com.eumeter.euweather.core.MIXED_SHARE
import com.eumeter.euweather.core.SNOW_SHARE
import com.eumeter.euweather.core.fall
import com.eumeter.euweather.core.hourFall
import com.eumeter.euweather.core.modelsUrl
import com.eumeter.euweather.core.percent
import com.eumeter.euweather.core.phrase
import java.time.format.TextStyle as DateTextStyle
import java.util.Locale
import kotlin.math.roundToInt

/**
 * SOURCE AND NUMBERS for the forecast (the line under the days, and More):
 * whose forecast this is and for which model grid point; what the one plain
 * sentence was made from; and the forecast itself as a table, hour by hour —
 * the graph is a drawing of exactly these figures.
 */
@Composable
fun SourceScreen(store: Store, place: Place, f: Forecast, runs: List<ModelRun>, onDone: () -> Unit) {
    val h24 = LocalHost.current.is24Hour
    val units = store.units
    val h = f.hourly
    val source = store.source
    val nowF = f.indexAt(System.currentTimeMillis())
    val now = if (nowF.isNaN()) -1 else nowF.toInt()
    fun clock(i: Int) = clockText(h.time[i].hour, h.time[i].minute, h24)

    val wetHours = remember(f, now) { if (now < 0) emptyList() else (now + 1..minOf(h.size - 1, now + 24)).filter { !h.rain[it].isNaN() && h.rain[it] >= WET_MM } }
    val known = runs.filter { it.known }

    // The gutter is the list's CONTENT padding, so the bar (its first row) can reach the screen's edges.
    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
        item { Header("Source and numbers", onDone) }
        item {
            Fold("Where this forecast comes from", "${source?.title ?: com.eumeter.euweather.core.BEST_MATCH_LONG} via Open-Meteo · fetched ${stamp(f.fetchedAt)}", initiallyOpen = true, key = "source-where") {
                ForecastFacts(store, place, f)
            }
        }
        if (now >= 0) item {
            Fold("The sentence", "“${phrase(f, now) { clockText(it.hour, it.minute, h24) }}” — what it was made from", key = "source-sentence") {
                Facts(
                    listOf(
                        "Made from" to "The next 24 hours of precipitation (all that falls, snow as its water). An hour counts as wet from ${units.rain(WET_MM)}; it is over at the first two dry hours running. " +
                            "What falls is named from the model's weather code (drizzle, showers, freezing rain or drizzle, thunder, hail) and from how much of the hour's water fell as snow " +
                            "(snowfall, cm, against precipitation, mm, at the service's 7 cm of snow to 10 mm of water): ${(SNOW_SHARE * 100).toInt()}% or more is snow, " +
                            "${(MIXED_SHARE * 100).toInt()}% or more is rain and snow. Rain under 0.5 mm an hour is light, 4 mm or more heavy; snow under 0.5 cm an hour is light, 2.5 cm or more heavy.",
                        "Wet hours it found" to if (wetHours.isEmpty()) "None." else wetHours.joinToString(" · ") { "${clock(it - 1)} ${h.fall(it).word} ${hourFall(h, it, units).orEmpty()}" },
                    ),
                )
            }
        }
        item {
            Fold("Models compared", store.models.joinToString(", ") { it.title }, key = "source-models") {
                Facts(
                    store.models.map { m ->
                        m.title to (m.about + if (known.none { it.model == m }) " — gave no temperature for this place." else "")
                    } + ("Request" to modelsUrl(place, store.models)),
                )
            }
        }
        item {
            Section("The numbers")
            Note("The forecast as it was received, a fold per day. ${units.rain.label}: all that falls in the hour starting at the time shown, snow as its water; Snow: the fresh snow in that hour (Open-Meteo counts 7 cm of it as 10 mm).")
        }
        // A fold per day; today's open.
        val byDay = (0 until h.size).groupBy { h.time[it].toLocalDate() }.toList()
        items(byDay, key = { it.first.toString() }) { (date, hours) ->
            val temps = hours.map { h.temp[it] }.filter { !it.isNaN() }
            val rain = hours.sumOf { i -> h.rain.getOrNull(i + 1)?.takeIf { !it.isNaN() }?.toDouble() ?: 0.0 }.toFloat()
            val snowCm = hours.mapNotNull { i -> h.snow.getOrNull(i + 1)?.takeIf { !it.isNaN() } }.let { if (it.isEmpty()) Float.NaN else it.sum() }
            Fold(
                "${date.dayOfWeek.getDisplayName(DateTextStyle.FULL, Locale.getDefault())} ${date.dayOfMonth} ${date.month.getDisplayName(DateTextStyle.FULL, Locale.getDefault())}",
                (if (temps.isEmpty()) "" else "${units.temp(temps.min())} to ${units.temp(temps.max())}") + " · ${units.rain(rain)}" +
                    (if (!snowCm.isNaN() && snowCm >= 0.1f) " · snow ${units.snow(snowCm)}" else ""),
                initiallyOpen = now >= 0 && h.time[now].toLocalDate() == date, key = "source-day-$date",
            ) {
                // Every column the forecast holds; the plain ones shown, the rest a ⋯ away. Sortable: the windiest hour, the wettest.
                val nowTint = MaterialTheme.colorScheme.primary
                DataTable(
                    "source-day", "${place.name} ${date}",
                    listOf(
                        TableCol("t", "Time", numeric = false), TableCol("temp", "Temp", units.temp.label), TableCol("feels", "Feels", units.temp.label),
                        TableCol("rain", units.rain.label, units.rain.label), TableCol("snow", "Snow", units.snow(1f).substringAfter(' ')), TableCol("chance", "Chance", "%"), TableCol("wind", units.wind.label, units.wind.label),
                        TableCol("gust", "Gusts", units.wind.label), TableCol("dir", "From", numeric = false), TableCol("cloud", "Cloud", "%"),
                        TableCol("hum", "Humidity", "%"), TableCol("dew", "Dew point", units.temp.label), TableCol("hpa", "Pressure", "hPa"), TableCol("uv", "UV"),
                    ),
                    hours.map { r ->
                        val wet = h.rain.getOrNull(r + 1) ?: Float.NaN
                        listOf(
                            TableCell(clock(r), r.toDouble()), units.tempWholeCell(h.temp[r]), units.tempWholeCell(h.feels[r]),
                            TableCell.num(if (wet.isNaN()) "–" else if (wet <= 0f) "0" else units.rain(wet).substringBefore(' '), units.rainValue(wet)),
                            (h.snow.getOrNull(r + 1) ?: Float.NaN).let { s -> TableCell.num(if (s.isNaN()) "–" else if (s <= 0f) "0" else units.snow(s).substringBefore(' '), units.snowValue(s)) },
                            TableCell.num(percent(h.rainChance[r]), h.rainChance[r]), units.windCell(h.wind[r]), units.windCell(h.gusts[r]),
                            TableCell(compass(h.windDir[r]), h.windDir[r].toDouble()), TableCell.num(percent(h.cloud[r]), h.cloud[r]),
                            TableCell.num(percent(h.humidity[r]), h.humidity[r]), units.tempWholeCell(h.dew[r]), TableCell.num(pressure(h.pressure[r]), h.pressure[r]),
                            TableCell.num(uv(h.uv[r]), h.uv[r]),
                        )
                    },
                    first = 60.dp, look = { i -> RowLook(tint = if (hours[i] == now) nowTint else null) },
                    // snow shown where there is some in the forecast; a ⋯ away otherwise
                    hiddenAtFirst = setOf("dir", "cloud", "hum", "dew", "hpa", "uv") + (if (h.snow.any { it > 0f }) emptySet() else setOf("snow")), page = 30,
                    about = listOf("euweather · ${place.name} · ${store.source?.title ?: com.eumeter.euweather.core.BEST_MATCH} via Open-Meteo (${OpenMeteo.ATTRIBUTION}, CC BY 4.0)", "Fetched ${stamp(f.fetchedAt)} · ${units.rain.label} = all precipitation, snow as its water; snow = fresh snow; both the hour starting at the time shown"),
                )
            }
        }
    }
}

/**
 * Where the forecast on screen comes from, as facts: the model, who serves
 * it, the model's grid point and height, the place asked, when, what this
 * model does not give, and the request itself. Shared by the Source fold on
 * the weather screen and the Source screen.
 */
@Composable
internal fun ForecastFacts(store: Store, place: Place, f: Forecast) {
    val h = f.hourly
    val source = store.source
    // What this model did not give at all — said, not papered over.
    val absent = remember(f) {
        listOf(
            "temperature" to h.temp, "feels-like" to h.feels, "precipitation" to h.rain, "rain chance" to h.rainChance, "wind" to h.wind,
            "gusts" to h.gusts, "wind direction" to h.windDir, "cloud" to h.cloud, "pressure" to h.pressure, "humidity" to h.humidity,
            "dew point" to h.dew, "UV" to h.uv, "snowfall" to h.snow,
        ).filter { (_, a) -> a.all { it.isNaN() } }.map { it.first } + (if (h.code.all { it < 0 }) listOf("weather code (the sky's word and glyph)") else emptyList())
    }
    Facts(
        listOf(
            "Model" to (source?.let { "${it.title} — ${it.about}" } ?: "Best match — $BEST_MATCH_ABOUT The service does not say which model each hour came from; choose one under Settings › Forecast from to know exactly."),
            "Served by" to "${OpenMeteo.ATTRIBUTION} (CC BY 4.0), from the open data of the national weather services. No account, no key.",
            "Model grid point" to "${coords(f.gridLat, f.gridLon)}${if (f.elevation.isNaN()) "" else ", ${f.elevation.roundToInt()} m above sea level"} — the forecast is for this cell of the model, the nearest to the place.",
            "Place asked" to "${coords(place.lat, place.lon)} (${place.name}; rounded to two decimals, about a kilometre, before sending)",
            "Fetched" to stamp(f.fetchedAt),
            "Covers" to if (h.size > 0) "${h.size} hours: ${com.eumeter.common.EuDate.date(h.time.first().toLocalDate())} to ${com.eumeter.common.EuDate.date(h.time.last().toLocalDate())}, in the place's own time (${f.zone})" else "",
            "Not given by this model" to absent.joinToString(", "),
            "Request" to OpenMeteo.forecastUrl(place, source),
        ),
    )
}
