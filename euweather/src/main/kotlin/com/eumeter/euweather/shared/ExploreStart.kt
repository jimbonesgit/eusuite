package com.eumeter.euweather

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.eumeter.euweather.core.Exploration
import com.eumeter.euweather.core.OpenMeteo
import com.eumeter.euweather.core.Place
import com.eumeter.euweather.core.Preset
import com.eumeter.euweather.core.TOPICS
import com.eumeter.euweather.core.climateBox
import com.eumeter.euweather.core.climateRows
import com.eumeter.look.EuLabel
import com.eumeter.look.EuNavRow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * WHERE EXPLORE BEGINS (Jim, 2026-12-20: "should start more open ended
 * like what do you want to explore and where not jumping to one question").
 * Until then it opened on whichever question was asked last, or on this year
 * against the usual. Now, top to bottom:
 *
 *  - WHERE: the places, any of them added or taken out;
 *  - AS YOU LEFT IT: the last question, with its own places, one tap away;
 *  - THE CLIMATE, MONTH BY MONTH: the table every city's Wikipedia article
 *    has ([climateBox]), what most people want first;
 *  - WHAT: the questions by subject ([TOPICS]), each a fold closed until
 *    opened, a line of plain words each;
 *  - ASK YOUR OWN: the same screen with its choosers open.
 *
 * Nothing is asked of the archive here but the thirty years the Climate page
 * keeps anyway, for the first place, once.
 */
@Composable
internal fun ExploreStart(
    store: Store, where: List<Place>, onWhere: (List<Place>) -> Unit, left: Exploration?, leftSaid: String,
    onLeft: () -> Unit, onAsk: (Preset) -> Unit, onOwn: () -> Unit,
    onClimate: () -> Unit, onModels: () -> Unit, today: LocalDate, preloaded: Map<String, Loaded>? = null, openFolds: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    var adding by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp)) {
        Text("What do you want to explore, and where?", Modifier.padding(horizontal = 8.dp, vertical = 6.dp), style = MaterialTheme.typography.titleMedium, color = scheme.onBackground)
        ChipRow {
            for (p in where) FilterChip(
                selected = true, onClick = { if (where.size > 1) onWhere(where - p) },
                label = { EuLabel(p.name, Modifier.widthIn(max = 170.dp)) },
                trailingIcon = if (where.size > 1) ({ Icon(Icons.Outlined.Close, contentDescription = "Remove ${p.name}", Modifier.size(18.dp)) }) else null,
            )
            if (where.size < MAX_PLACES) FilterChip(selected = adding, onClick = { adding = !adding }, label = { EuLabel("+ Place") })
        }
        if (adding) PlacePicker(store, where, onPick = { p -> adding = false; if (where.none { it.key == p.key }) onWhere(where + p) }, onClose = { adding = false })
        if (left != null) EuNavRow("As you left it", onClick = onLeft, modifier = Modifier.padding(horizontal = 8.dp), about = leftSaid)

        where.firstOrNull()?.let { p -> Fold("The climate of ${p.name}, month by month", "Highs and lows, records, rain, days with rain", key = "explore-box", initiallyOpen = true) { ClimateBoxOf(store, p, today, preloaded) } }

        for (t in TOPICS) Fold(t.title, t.about, key = "explore-topic-${t.id}", initiallyOpen = openFolds) {
            for (pr in t.presets) EuNavRow(pr.title, onClick = { onAsk(pr) }, modifier = Modifier.padding(horizontal = 8.dp), about = pr.about)
        }
        EuNavRow("Ask your own", onClick = onOwn, modifier = Modifier.padding(horizontal = 8.dp), about = "Any quantity, over any days, by the hour to the decade, or against another")
        where.firstOrNull()?.let { p ->
            EuNavRow("This date and this year at ${p.name}", onClick = onClimate, modifier = Modifier.padding(horizontal = 8.dp), about = "What today usually brings, the year so far, every year's figures, records")
            EuNavRow("How the models have done at ${p.name}", onClick = onModels, modifier = Modifier.padding(horizontal = 8.dp), about = "Each model's last 30 days of forecasts, measured")
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** The climate table of [p]: what is kept at once; the thirty years fetched once if they are not; snow and sunshine by an ask (one request more). */
@Composable
private fun ClimateBoxOf(store: Store, p: Place, today: LocalDate, preloaded: Map<String, Loaded>?) {
    var more by rememberSaveable(p.key) { mutableStateOf(false) }
    var got by remember(p.key) { mutableStateOf(preloaded?.get(p.key)) }
    var busy by remember(p.key) { mutableStateOf(false) }
    var failed by remember(p.key) { mutableStateOf<String?>(null) }
    if (preloaded == null) LaunchedEffect(p.key, more) {
        busy = true
        try {
            // what was fetched before for another question is used, its extra columns too, with nothing asked
            val l = loadDays(store, p, today, extras = more, older = false, fetch = true)
            failed = if (l == null) "The archive couldn't be reached." else l.problems.firstOrNull()
            if (l != null) got = l
        } catch (e: CancellationException) { throw e } catch (e: Exception) { failed = "The archive couldn't be reached." }
        busy = false
    }
    val units = store.units
    val last = today.year - 1
    val first = today.year - CLIMATE_YEARS
    val table = got?.table
    val made by produceState<Pair<List<com.eumeter.euweather.core.TableCol>, List<List<com.eumeter.euweather.core.TableCell>>>?>(null, table, units) {
        value = table?.let { t -> withContext(Dispatchers.Default) { climateRows(climateBox(t, first, last), units) } }
    }
    failed?.let { Note(it) }
    val m = made
    if (m == null) { if (failed == null) Note("Getting $CLIMATE_YEARS years of daily weather for ${p.name}, once; it is kept after this."); return }
    DataTable("explore-box", "Climate of ${p.name}", m.first, m.second, first = 64.dp, pinned = setOf(12), look = { if (it == 12) RowLook(strong = true) else RowLook() },
        about = listOf("euweather · climate of ${p.name}, $first–$last · ERA5 reanalysis via the Open-Meteo archive (${OpenMeteo.ATTRIBUTION}, CC BY 4.0)"))
    if (!more && m.first.none { it.id == "sun" }) TextButton(onClick = { more = true }, enabled = !busy, modifier = Modifier.padding(start = 4.dp)) { EuLabel("Add snowfall and sunshine") }
    if (busy && more) Note("Getting snowfall and sunshine, once…")
    Note("$first–$last, from the Open-Meteo archive (ERA5 reanalysis): the grid square's weather, not a station's, so a record a station noted can lie beyond these. Wet days: 1 mm or more. Tap a column's name for the warmest month, the wettest…")
}
