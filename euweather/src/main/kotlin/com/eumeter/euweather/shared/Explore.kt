package com.eumeter.euweather

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.eumeter.euweather.core.Forecast
import com.eumeter.euweather.core.Glyph
import com.eumeter.euweather.core.GlyphIcon
import com.eumeter.euweather.core.Place
import com.eumeter.look.EuLabel

/**
 * The parts of EXPLORE, in the order they are reached for: the map first
 * (radar now and the hour after it), then the past (climate), then how the
 * models have done, then the land around. Never A–Z.
 */
internal enum class ExploreSection(val title: String, val about: (String) -> String) {
    MAP("Map", { "Radar now and the next hour, satellite, your places. Hold any spot on Earth for its weather and its climate." }),
    DATA("Data", { "Daily weather since 1940 for any places, side by side: choose the days, the quantities and the drawing; every figure as a table." }),
    CLIMATE("Climate", { "Thirty years of daily weather at $it: what is usual for each date, this year against it, records, the trend." }),
    MODELS("Models", { "What each model forecast for $it over the last 30 days, set against what then happened." }),
    AROUND("Around", { "$it and the eight compass points 100 km off, hour by hour: weather on its way." }),
}

/**
 * EXPLORE — the page at the far left (Jim, 2026-11-18: "getting past
 * data and visualisations about weather and climate around the world and
 * over time is a key value… and not findable yet"). One page with two rows
 * of chips: WHICH place (any saved one, in the person's order, Here first)
 * and WHAT of it — the map, its climate, how the models have done there,
 * the land around it. Each part is the full view it always was, here a
 * tap away for every place, not only the one the phone is at.
 *
 * Nothing starts until the page is settled on ([live]): a peek mid-swipe
 * shows what the page is and makes no request. A part that costs a request
 * (climate, the models' scores, around) is fetched when its chip is tapped,
 * as when it was opened from its fold.
 */
@Composable
internal fun ExplorePage(store: Store, place: Place, forecastOf: (Place) -> Forecast?, live: Boolean, onOpen: (Place) -> Unit) {
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(live) { if (live) started = true }
    val host = LocalHost.current
    // Where there is no map (the desktop), Explore opens on Data and has no Map chip.
    val first = if (host.hasMap) ExploreSection.MAP else ExploreSection.DATA
    var section by rememberSaveable { mutableStateOf(first) }
    // A spot held on the map, being explored for its climate (any spot on Earth, saved or not).
    var spot by remember { mutableStateOf<Place?>(null) }
    val scheme = MaterialTheme.colorScheme

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            // WHICH place: the saved ones in the person's order. (Data chooses its own places — several at once.)
            if (store.places.size > 1 && section != ExploreSection.DATA) ChipRow(Modifier.padding(top = 2.dp)) {
                for (p in store.places) FilterChip(
                    selected = p.page == place.page, onClick = { store.select(p) },
                    label = { EuLabel(p.name) },
                    leadingIcon = if (p.here) ({ GlyphIcon(Glyph.HERE, if (p.page == place.page) scheme.primary else scheme.onSurfaceVariant, Modifier.size(14.dp)) }) else null,
                )
            }
            // WHAT of it.
            ChipRow {
                for (s in ExploreSection.entries) if (s != ExploreSection.MAP || host.hasMap) FilterChip(selected = s == section, onClick = { section = s }, label = { EuLabel(s.title) })
            }
            Text(
                section.about(place.name), Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 2.dp),
                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 2,
            )
            Box(Modifier.fillMaxWidth().weight(1f)) {
                if (!started) Column(
                    Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
                ) {
                    GlyphIcon(Glyph.MAP, scheme.onSurfaceVariant, Modifier.size(44.dp))
                    Text(if (host.hasMap) "Radar, climate, the models' record and the land around — for each of your places."
                        else "Data since 1940, climate, the models' record and the land around — for each of your places.", color = scheme.onSurfaceVariant, textAlign = TextAlign.Center)
                }
                // Keyed by the place: each view's state is its place's, never the last one's under a new name.
                else key(place.page, section) {
                    when (section) {
                        // The map keeps one WebView across places: it moves to the place chosen.
                        ExploreSection.MAP -> Unit
                        ExploreSection.DATA -> DataExplorer(store, place, forecastOf(place)?.zone)
                        ExploreSection.CLIMATE -> ClimateScreen(store, place, forecastOf(place), null, onDone = { section = first }, header = false)
                        ExploreSection.MODELS -> AccuracyScreen(store, place, onDone = { section = first }, header = false)
                        ExploreSection.AROUND -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp)) {
                            AroundContent(store, place, forecastOf(place)?.zone)
                        }
                    }
                }
                if (started && section == ExploreSection.MAP && host.hasMap) host.ExploreMap(store, place, forecastOf(place), onOpen, onClimate = { spot = it })
            }
        }

        // A held spot's climate, over the page; Back (or the bar's arrow) returns to the map as it was.
        spot?.let { s ->
            Surface(Modifier.fillMaxSize(), color = scheme.background) {
                BackHandler { spot = null }
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f)) { key(s.key) { ClimateScreen(store, s, null, null, onDone = { spot = null }) } }
                    // The held spot beside the places in Data — any point on Earth, compared.
                    Pill("Compare its data beside your places", onClick = {
                        val e = store.exploration
                        val with = (e.places.ifEmpty { listOf(place) }.filterNot { it.key == s.key } + s).takeLast(6)
                        store.useExploration(e.copy(places = with)); section = ExploreSection.DATA; spot = null
                    }, glyph = Glyph.ADD, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                }
            }
        }
    }
}
