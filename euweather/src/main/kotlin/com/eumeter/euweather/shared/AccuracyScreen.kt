package com.eumeter.euweather

import com.eumeter.euweather.core.TableCell
import com.eumeter.euweather.core.TableCol
import androidx.compose.material3.FilledTonalButton
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.eumeter.look.EuLabel
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import com.eumeter.euweather.core.ACCURACY_DAYS
import com.eumeter.euweather.core.ARCHIVE_LAG_DAYS
import com.eumeter.euweather.core.LEADS
import com.eumeter.euweather.core.Model
import com.eumeter.euweather.core.ModelScore
import com.eumeter.euweather.core.OpenMeteo
import com.eumeter.euweather.core.Place
import com.eumeter.euweather.core.RAIN_DAY_MM
import com.eumeter.euweather.core.STATION_MAX_KM
import com.eumeter.euweather.core.Station
import com.eumeter.euweather.core.Truth
import com.eumeter.euweather.core.metarUrl
import com.eumeter.euweather.core.parseMetar
import com.eumeter.euweather.core.parseStations
import com.eumeter.euweather.core.stationsUrl
import com.eumeter.euweather.core.zoneOf
import com.eumeter.euweather.core.parseTruth
import com.eumeter.euweather.core.previousRunsUrl
import com.eumeter.euweather.core.scoreModels
import com.eumeter.euweather.core.truthUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt
import com.eumeter.look.EuShapes

/** The scores are renewed at most this often: a day adds one day in thirty. */
private const val SCORES_FRESH_MS = 24 * 3_600_000L

/**
 * WHICH MODEL DOES BEST HERE (More): each model's forecasts for this place
 * over the last thirty days, one to three days ahead, measured against what
 * the archive says then happened — see core/Accuracy.kt. Two requests when
 * opened, kept a day. The yardstick and the counts are on the page with the
 * scores; a score is only as good as both.
 */
@Composable
fun AccuracyScreen(store: Store, place: Place, onDone: () -> Unit, header: Boolean = true) {
    var scores by remember { mutableStateOf<List<ModelScore>>(emptyList()) }
    var truth by remember { mutableStateOf<Truth?>(null) }
    var fetchedAt by remember { mutableStateOf(0L) }
    var busy by remember { mutableStateOf(true) }
    var problem by remember { mutableStateOf<String?>(null) }
    var lead by remember { mutableIntStateOf(1) }
    // The second yardstick: a weather station's own readings (core/Accuracy.kt). Asked for only on a tap.
    var runsJson by remember { mutableStateOf<String?>(null) }
    var station by remember { mutableStateOf<Station?>(null) }
    var stationTruth by remember { mutableStateOf<Truth?>(null) }
    var stationScores by remember { mutableStateOf<List<ModelScore>>(emptyList()) }
    var stationAt by remember { mutableStateOf(0L) }
    var stationBusy by remember { mutableStateOf(false) }
    var stationNote by remember { mutableStateOf<String?>(null) }
    var wantStation by remember { mutableIntStateOf(0) }
    var byStation by remember { mutableStateOf(false) }
    val end = remember { LocalDate.now().minusDays(ARCHIVE_LAG_DAYS.toLong()) }
    val start = remember { end.minusDays(ACCURACY_DAYS - 1L) }
    val models = Model.entries

    LaunchedEffect(place.key) {
        busy = true; problem = null
        try {
            var runs = withContext(Dispatchers.IO) { store.readKept(place, "accuracy_runs") }
            var was = withContext(Dispatchers.IO) { store.readKept(place, "accuracy_truth") }
            suspend fun show(): Boolean {
                val r = runs ?: return false; val w = was ?: return false
                return runCatching {
                    val t = parseTruth(w.first)
                    scores = withContext(Dispatchers.Default) { scoreModels(r.first, t, models) }
                    truth = t; fetchedAt = minOf(r.second, w.second); runsJson = r.first
                }.isSuccess
            }
            val had = show()
            if (!had || System.currentTimeMillis() - fetchedAt > SCORES_FRESH_MS) {
                val r = withContext(Dispatchers.IO) { OpenMeteo.get(previousRunsUrl(place, models)) }
                val w = withContext(Dispatchers.IO) { OpenMeteo.get(truthUrl(place, start, end)) }
                withContext(Dispatchers.IO) { store.keepAs(place, "accuracy_runs", r); store.keepAs(place, "accuracy_truth", w) }
                val now = System.currentTimeMillis()
                runs = r to now; was = w to now
                show()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            problem = if (scores.isEmpty()) "The past forecasts couldn't be had." else "Couldn't update: these are from ${stamp(fetchedAt)}."
        } finally {
            busy = false
        }
    }

    // The thermometer: what is kept is read; a station is looked for and its readings fetched only when asked (wantStation > 0).
    LaunchedEffect(place.key, runsJson, wantStation) {
        val runs = runsJson ?: return@LaunchedEffect
        suspend fun show(info: String, metar: String, at: Long): Boolean = runCatching {
            val st = parseStations(info, place).firstOrNull() ?: return@runCatching false
            val t = parseMetar(metar, zoneOf(runs))
            stationScores = withContext(Dispatchers.Default) { scoreModels(runs, t, models) }
            station = st; stationTruth = t; stationAt = at
            stationScores.isNotEmpty()
        }.getOrDefault(false)
        val info = withContext(Dispatchers.IO) { store.readKept(place, "accuracy_stations") }
        val metar = withContext(Dispatchers.IO) { store.readKept(place, "accuracy_metar") }
        val had = info != null && metar != null && show(info.first, metar.first, metar.second)
        if (wantStation == 0 || (had && System.currentTimeMillis() - stationAt < SCORES_FRESH_MS)) { if (had && wantStation > 0) byStation = true; return@LaunchedEffect }
        stationBusy = true; stationNote = null
        try {
            val i = withContext(Dispatchers.IO) { OpenMeteo.get(stationsUrl(place)) }
            val nearest = parseStations(i, place).firstOrNull()
            if (nearest == null) { stationNote = "No reporting weather station within $STATION_MAX_KM km of ${place.name}."; return@LaunchedEffect }
            val m = withContext(Dispatchers.IO) { OpenMeteo.get(metarUrl(nearest.id)) }
            withContext(Dispatchers.IO) { store.keepAs(place, "accuracy_stations", i); store.keepAs(place, "accuracy_metar", m) }
            if (show(i, m, System.currentTimeMillis())) byStation = true else stationNote = "${nearest.name} gave too few readings to score by."
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            stationNote = "The station service couldn't be reached."
        } finally {
            stationBusy = false
        }
    }

    val units = store.units
    val colors = graphColors()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp)) {
        // Inside Explore the page has the section chips above it in place of a bar.
        if (header) Header("Which model does best here", onDone)
        if (scores.isEmpty()) {
            Note(if (busy) "Getting what each model said about ${place.name} over the last $ACCURACY_DAYS days…" else problem ?: "No model could be scored for this place.")
            return@Column
        }
        // WHICH yardstick: the reanalysis (thirty days, rain too, but made by one of the runners) or a thermometer (fewer days, nobody's model).
        val st = station
        val useStation = byStation && st != null && stationScores.isNotEmpty()
        val shown = if (useStation) stationScores else scores
        val stTruth = stationTruth
        if (useStation && stTruth != null && stTruth.time.isNotEmpty()) Note(
            "${place.name}, ${com.eumeter.common.EuDate.date(stTruth.time.first().toLocalDate())} to ${com.eumeter.common.EuDate.date(stTruth.time.last().toLocalDate())}: what each model forecast, against the thermometer at ${st!!.name} (${st.id}), ${st.km} km away.",
        ) else Note("${place.name}, $start to $end: what each model forecast, against what the archive's reanalysis says happened.")
        if (st != null && stationScores.isNotEmpty()) ChipRow {
            FilterChip(selected = !useStation, onClick = { byStation = false }, label = { EuLabel("Reanalysis · $ACCURACY_DAYS days") })
            FilterChip(selected = useStation, onClick = { byStation = true }, label = { EuLabel("Thermometer · ${st.id}") })
        } else Fold("Measure against a thermometer instead", "An independent yardstick: a weather station's own readings", key = "accuracy-station") {
            Note(
                "The reanalysis is made with ECMWF's own forecasting system, so it tilts ECMWF's way. An airport weather station is nobody's model: " +
                    "its routine reports are the temperature as measured, for about the last eight days.",
            )
            Note(
                "This asks a second service (aviationweather.gov, the US weather service), which is sent a box about 150 km across around ${place.name} " +
                    "(to one decimal), to find the nearest station. Nothing is asked until you tap.",
            )
            FilledTonalButton(onClick = { wantStation++ }, enabled = !stationBusy, modifier = Modifier.padding(start = 8.dp)) { EuLabel(if (stationBusy) "Finding a station…" else "Find the nearest station") }
            stationNote?.let { Note(it) }
        }
        ChipRow {
            for (l in LEADS) FilterChip(selected = lead == l, onClick = { lead = l }, label = { EuLabel(if (l == 1) "1 day ahead" else "$l days ahead") })
        }
        val at = shown.filter { it.lead == lead }.sortedBy { it.mae }
        val worst = at.maxOfOrNull { it.mae } ?: 1f
        for ((rank, s) in at.withIndex()) {
            val lean = when { abs(s.bias) < 0.15f -> "no lean"; s.bias > 0 -> "runs ${units.tempDiff(s.bias)} warm"; else -> "runs ${units.tempDiff(s.bias)} cold" }
            Fold(s.model.title, "${units.tempDiff(s.mae)} off on average · $lean" + (if (store.source == s.model) " · your forecast" else ""), initiallyOpen = rank == 0, key = "accuracy-${s.model.id}") {
                // Shorter is better: the bar is the average miss, against the worst model's.
                Box(Modifier.padding(horizontal = 8.dp, vertical = 5.dp).fillMaxWidth().height(6.dp).clip(EuShapes.Pill).background(MaterialTheme.colorScheme.surfaceVariant)) {
                    Box(Modifier.fillMaxWidth((s.mae / worst).coerceIn(0.03f, 1f)).height(6.dp).background(Brush.horizontalGradient(listOf(colors.warmA, colors.warmB))))
                }
                Figures(listOfNotNull(
                    Triple("Off on average", units.tempDiff(s.mae), "over ${s.hours} hours"),
                    Triple("Leans", if (abs(s.bias) < 0.15f) "neither way" else "${units.tempDiff(s.bias)} ${if (s.bias > 0) "warm" else "cold"}", "on balance"),
                    if (s.days > 0 && !s.amountRatio.isNaN()) Triple("Rain it forecast", "${(s.amountRatio * 100).roundToInt()}%", "of what fell") else null,
                ))
                val grey = colors.muted.copy(alpha = 0.35f)
                val near = (s.within2 * s.hours).roundToInt()
                SharesBar("Hours within ${units.tempDiff(2f)} of what happened", listOf(Share("within", near, colors.warmA), Share("further off", s.hours - near, grey)))
                if (s.days > 0) {
                    SharesBar("Rain days (${units.rain(RAIN_DAY_MM)} or more), of ${s.hits + s.misses}", listOf(Share("${s.hits} foreseen,", s.hits, colors.rain), Share("${s.misses} missed,", s.misses, grey)))
                    Figures(listOf(Triple("False alarms", "${s.falseAlarms}", "over ${s.days} days")))
                }
                Note(s.model.about)
                if (store.source != s.model) TextButton(onClick = { store.useSource(s.model) }) { EuLabel("Take my forecast from ${s.model.title}") }
            }
        }

        Fold("How the miss grows with the days ahead", "Average miss at 1, 2 and 3 days, every model", key = "accuracy-leads") {
            // Every model at every lead, and the rest of its scores a ⋯ away; sortable (the best at 3 days first …).
            val leadRows = remember(shown, units) {
                models.mapNotNull { m ->
                    val row = LEADS.map { l -> shown.firstOrNull { it.model == m && it.lead == l } }
                    if (row.all { it == null }) null
                    else listOf(TableCell.label(m.title)) + row.map { it?.let { s -> units.diffCell(s.mae) } ?: TableCell("–") } +
                        row.map { it?.let { s -> units.diffCell(s.bias, (if (s.bias >= 0) "+" else "−") + units.tempDiff(s.bias)) } ?: TableCell("–") } +
                        row.map { it?.let { s -> TableCell.num("${(s.within2 * 100).roundToInt()}%", s.within2 * 100) } ?: TableCell("–") }
                }
            }
            DataTable(
                "accuracy-leads", "${place.name} model scores",
                listOf(TableCol("m", "Model", numeric = false)) + LEADS.map { TableCol("mae$it", if (it == 1) "1 day" else "$it days", units.temp.label) } +
                    LEADS.map { TableCol("bias$it", "Lean $it d", units.temp.label) } + LEADS.map { TableCol("w$it", "≤2° $it d", "%") },
                leadRows, first = 120.dp, hiddenAtFirst = LEADS.flatMap { listOf("bias$it", "w$it") }.toSet(),
                about = listOf("euweather · ${place.name} · mean absolute error of each model's temperature, hour by hour, against " + (if (useStation) "the station ${st?.id}" else "the ERA5 reanalysis") + " · Open-Meteo previous runs (CC BY 4.0)"),
            )
            Note("A model that is close a day ahead and far three days ahead is one to trust late, not early.")
        }
        problem?.let { Note(it) }

        val t = truth
        if (useStation && stTruth != null) Fold("How this is measured", "Against measured temperatures at ${st!!.name}, ${st.km} km away", key = "accuracy-method-station") {
            Facts(
                listOf(
                    "What each model said" to "Its forecast for every hour, as it stood one, two and three days before that hour: Open-Meteo keeps the models' earlier runs.",
                    "What happened" to "The air temperature measured at ${st.name} (${st.id}), ${coords(st.lat, st.lon)}${if (st.elevation.isNaN()) "" else ", ${st.elevation.roundToInt()} m above sea level"}, " +
                        "${st.km} km from ${place.name}. Its routine reports (METAR), one for each hour: ${stTruth.time.size} hours.",
                    "Its limits" to "Reported to the whole degree, so no model can score better than about a quarter of a degree here. " +
                        "It is the air at the airfield, not at ${place.name}: distance and height between them show up as a lean (“runs warm / cold”) shared by every model. " +
                        "It measures temperature only: for rain days, use the reanalysis. And eight days is a short stretch of weather.",
                    "“Off”" to "The mean absolute error: the average size of the miss, hour by hour, whichever way it went.",
                    "Fetched" to stamp(stationAt),
                    "Requests" to "${previousRunsUrl(place, models)}\n${stationsUrl(place)}\n${metarUrl(st.id)}",
                    "Sources" to "${OpenMeteo.ATTRIBUTION} (CC BY 4.0) for the forecasts; aviationweather.gov (US National Weather Service, public domain) for the station's reports.",
                ),
            )
        } else Fold("How this is measured", "Against the archive's reanalysis for the grid square, not a thermometer here", key = "accuracy-method") {
        Facts(
            listOf(
                "What each model said" to "Its forecast for every hour of the period, as it stood one, two and three days before that hour: Open-Meteo keeps the models' earlier runs.",
                "What happened" to "The archive's reanalysis (the record Climate uses): a weather model's reconstruction held to the observations, for the grid square" +
                    (if (t != null && !t.gridLat.isNaN()) " at ${coords(t.gridLat, t.gridLon)}${if (t.elevation.isNaN()) "" else ", ${t.elevation.roundToInt()} m"}" else "") +
                    ". It is not a thermometer at ${place.name}: a steady offset between the square and the spot shows up as “runs warm” or “runs cold” for every model alike. " +
                    "Compare the models with each other more than against zero.",
                "A known tilt" to "The reanalysis is produced with ECMWF's own forecasting system. A yardstick made by one of the runners is likely to flatter that runner: read ECMWF's lead here with that in mind, and weigh the others against each other.",
                "Period" to "$start to $end: $ACCURACY_DAYS days, ending where the archive ends (about ${ARCHIVE_LAG_DAYS - 1} days back).",
                "“Off”" to "The mean absolute error: the average size of the miss, hour by hour, whichever way it went.",
                "“Runs warm / cold”" to "The mean error with its sign kept: the lean that is left when the misses either way cancel.",
                "Rain days" to "A day counts as a rain day from ${units.rain(RAIN_DAY_MM)} in all. Foreseen: forecast and it came. False alarm: forecast and it stayed under. Days with fewer than 20 known hours are left out.",
                "What this cannot tell you" to "Thirty days is one stretch of weather: a model good in a settled month may not be in a stormy one. It is a reading to renew, not a verdict.",
                "Fetched" to stamp(fetchedAt),
                "Requests" to "${previousRunsUrl(place, models)}\n${truthUrl(place, start, end)}",
                "Licence" to "${OpenMeteo.ATTRIBUTION}, CC BY 4.0.",
            ),
        )
        }
        Spacer(Modifier.height(24.dp))
    }
}
