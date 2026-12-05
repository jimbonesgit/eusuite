package com.eumeter.euweather

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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

/** What the Explore page shows: the map (where it opens), or the past of any places. */
internal enum class ExploreView { MAP, PAST }

/**
 * EXPLORE, THE PAGE ONE SWIPE LEFT OF THE PLACES (Jim, 2026-12-03: "swipe
 * to the left should be the explore window, which can start on the map but
 * is broader than just map"). It opens on the map ([MapPage]: the real map
 * on the phone, the radar round any place on the desktop) and holds the rest
 * of Explore beside it — the past of any places, asked any way
 * ([ExploreScreen], until then a screen of its own) — one chip apart. The
 * chip chosen is kept while euweather is open ([view]).
 */
@Composable
internal fun ExplorePage(
    store: Store, place: Place, forecastOf: (Place) -> Forecast?, live: Boolean,
    view: ExploreView, onView: (ExploreView) -> Unit, onOpen: (Place) -> Unit, onClimate: () -> Unit, onModels: () -> Unit,
    onExplore: () -> Unit = { onView(ExploreView.PAST) },
) {
    val host = LocalHost.current
    Column(Modifier.fillMaxSize()) {
        ChipRow(Modifier.padding(horizontal = 12.dp)) {
            FilterChip(selected = view == ExploreView.MAP, onClick = { onView(ExploreView.MAP) }, label = { EuLabel(if (host.hasMap) "Map" else "Radar") })
            FilterChip(selected = view == ExploreView.PAST, onClick = { onView(ExploreView.PAST) }, label = { EuLabel("The past") })
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            when (view) {
                ExploreView.MAP -> MapPage(store, place, forecastOf, live, onOpen, onExplore = onExplore)
                ExploreView.PAST -> ExploreScreen(store, place, forecastOf(place)?.zone, onDone = null, onClimate = onClimate, onModels = onModels)
            }
        }
    }
}

/**
 * THE MAP PAGE, at the far left (redesign of 2026-11-21: Jim, "the map
 * and around here are not explore … every place you might want radar not
 * only local"). The radar for ANY place: on the phone the real map (eumaps'
 * base, radar, the next hour, satellite) with every saved place a tap away
 * and any town found by name; on the desktop, where there is no map, the
 * radar round any saved place or any town ([RadarPage]). Every place's page
 * also has its own radar fold. It is the first view of the Explore page
 * ([ExplorePage]), the past of any places the other; AROUND HERE is a fold
 * of each place's page.
 *
 * Nothing starts until the page is settled on ([live]): a peek mid-swipe
 * shows what the page is and makes no request.
 */
@Composable
internal fun MapPage(store: Store, place: Place, forecastOf: (Place) -> Forecast?, live: Boolean, onOpen: (Place) -> Unit, onExplore: () -> Unit) {
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(live) { if (live) started = true }
    val host = LocalHost.current
    // A spot held on the map, looked at for its climate (any spot on Earth, saved or not).
    var spot by remember { mutableStateOf<Place?>(null) }
    val scheme = MaterialTheme.colorScheme

    Box(Modifier.fillMaxSize()) {
        if (!started) Column(
            Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
        ) {
            GlyphIcon(Glyph.MAP, scheme.onSurfaceVariant, Modifier.size(44.dp))
            Text("Radar for any place: your places, any town, ${if (host.hasMap) "anywhere you move the map" else "found by name"}.", color = scheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        else if (host.hasMap) host.ExploreMap(store, place, forecastOf(place), onOpen, onClimate = { spot = it })
        else RadarPage(store, place, zoneOf = { forecastOf(it)?.zone })

        // A held spot's climate, over the page; Back (or the bar's arrow) returns to the map as it was.
        spot?.let { s ->
            Surface(Modifier.fillMaxSize(), color = scheme.background) {
                BackHandler { spot = null }
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f)) { key(s.key) { ClimateScreen(store, s, null, null, onDone = { spot = null }) } }
                    // The held spot beside the places in Explore — any point on Earth, compared.
                    Pill("Explore its past beside your places", onClick = {
                        val e = store.exploration
                        val with = (e.places.ifEmpty { listOf(place) }.filterNot { it.key == s.key } + s).takeLast(6)
                        store.useExploration(e.copy(places = with)); spot = null; onExplore()
                    }, glyph = Glyph.ADD, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                }
            }
        }
    }
}
