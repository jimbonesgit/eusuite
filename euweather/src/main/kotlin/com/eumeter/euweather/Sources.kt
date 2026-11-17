package com.eumeter.euweather

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.eumeter.euweather.core.BEST_MATCH_ABOUT
import com.eumeter.euweather.core.Forecast
import com.eumeter.euweather.core.ModelRun
import com.eumeter.euweather.core.OpenMeteo
import com.eumeter.euweather.core.Place
import com.eumeter.euweather.core.WET_MM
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
    val ctx = LocalContext.current
    val h24 = remember { DateFormat.is24HourFormat(ctx) }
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
            Fold("Where this forecast comes from", "${source?.title ?: "Best match of models"} via Open-Meteo · fetched ${stamp(f.fetchedAt)}", initiallyOpen = true, key = "source-where") {
                ForecastFacts(store, place, f)
            }
        }
        if (now >= 0) item {
            Fold("The sentence", "“${phrase(f, now) { clockText(it.hour, it.minute, h24) }}” — what it was made from", key = "source-sentence") {
                Facts(
                    listOf(
                        "Made from" to "The next 24 hours of precipitation. An hour counts as wet from ${units.rain(WET_MM)}; rain is over at the first two dry hours running. " +
                            "Under 0.5 mm an hour is light, 4 mm or more heavy; snow, drizzle and thunder are taken from the model's weather code.",
                        "Wet hours it found" to if (wetHours.isEmpty()) "None." else wetHours.joinToString(" · ") { "${clock(it - 1)} ${units.rain(h.rain[it])}" },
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
            Note("The forecast as it was received, a fold per day. Rain is what falls in the hour starting at the time shown.")
        }
        // A fold per day; today's open.
        val byDay = (0 until h.size).groupBy { h.time[it].toLocalDate() }.toList()
        items(byDay, key = { it.first.toString() }) { (date, hours) ->
            val temps = hours.map { h.temp[it] }.filter { !it.isNaN() }
            val rain = hours.sumOf { i -> h.rain.getOrNull(i + 1)?.takeIf { !it.isNaN() }?.toDouble() ?: 0.0 }.toFloat()
            Fold(
                "${date.dayOfWeek.getDisplayName(DateTextStyle.FULL, Locale.getDefault())} ${date.dayOfMonth} ${date.month.getDisplayName(DateTextStyle.FULL, Locale.getDefault())}",
                (if (temps.isEmpty()) "" else "${units.temp(temps.min())} to ${units.temp(temps.max())}") + " · ${units.rain(rain)}",
                initiallyOpen = now >= 0 && h.time[now].toLocalDate() == date, key = "source-day-$date",
            ) {
                SelectionContainer {
                    Column {
                        NumberRow(listOf("", "Temp", "Feels", units.rain.label, "Chance", units.wind.label, "Gusts"), first = 60, head = true)
                        for (r in hours) NumberRow(
                            listOf(
                                clock(r), units.temp(h.temp[r]), units.temp(h.feels[r]),
                                h.rain.getOrNull(r + 1)?.let { if (it.isNaN()) "–" else if (it <= 0f) "0" else units.rain(it).substringBefore(' ') } ?: "–",
                                percent(h.rainChance[r]), if (h.wind[r].isNaN()) "–" else "${units.windValue(h.wind[r]).roundToInt()}", if (h.gusts[r].isNaN()) "–" else "${units.windValue(h.gusts[r]).roundToInt()}",
                            ),
                            first = 60, tint = if (r == now) MaterialTheme.colorScheme.primary else null,
                        )
                    }
                }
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
            "dew point" to h.dew, "UV" to h.uv,
        ).filter { (_, a) -> a.all { it.isNaN() } }.map { it.first } + (if (h.code.all { it < 0 }) listOf("weather code (the sky's word and glyph)") else emptyList())
    }
    Facts(
        listOf(
            "Model" to (source?.let { "${it.title} — ${it.about}" } ?: "Best match — $BEST_MATCH_ABOUT The service does not say which model each hour came from; choose one under Settings › Forecast from to know exactly."),
            "Served by" to "${OpenMeteo.ATTRIBUTION} (CC BY 4.0), from the open data of the national weather services. No account, no key.",
            "Model grid point" to "${coords(f.gridLat, f.gridLon)}${if (f.elevation.isNaN()) "" else ", ${f.elevation.roundToInt()} m above sea level"} — the forecast is for this cell of the model, the nearest to the place.",
            "Place asked" to "${coords(place.lat, place.lon)} (${place.name}; rounded to two decimals, about a kilometre, before sending)",
            "Fetched" to stamp(f.fetchedAt),
            "Covers" to if (h.size > 0) "${h.size} hours: ${h.time.first().toLocalDate()} to ${h.time.last().toLocalDate()}, in the place's own time (${f.zone})" else "",
            "Not given by this model" to absent.joinToString(", "),
            "Request" to OpenMeteo.forecastUrl(place, source),
        ),
    )
}
