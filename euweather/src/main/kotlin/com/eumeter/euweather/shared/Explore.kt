package com.eumeter.euweather

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.euweather.core.Forecast
import com.eumeter.euweather.core.Glyph
import com.eumeter.euweather.core.Place

/**
 * EXPLORE, THE PAGE ONE SWIPE LEFT OF THE PLACES: the past of any places, asked any way ([ExploreScreen]).
 * THE MAP IS NOT IN IT (Jim, 2026-11-21: "the map and around here are not explore"; 2026-12-16: "distinguishing
 * the radar is NOT the same as explore"): it is a screen of its own ([MapPage]). Begun once settled on ([live]).
 */
@Composable
internal fun ExplorePage(store: Store, place: Place, zone: java.time.ZoneId?, live: Boolean, onClimate: () -> Unit, onModels: () -> Unit) {
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(live) { if (live) started = true }
    if (started) ExploreScreen(store, place, zone, onDone = null, onClimate = onClimate, onModels = onModels)
    else Box(Modifier.fillMaxSize())
}

/**
 * THE MAP, a screen of its own over the pages (until 2026-12-16 it was the first thing on the Explore page, which
 * Jim had asked it not to be). The radar for ANY place: on the phone the real map (eumaps' base, radar, the next
 * hour, satellite) with every saved place a tap away and any town found by name; on the desktop, where there is no
 * map, the radar round any saved place or any town ([RadarPage]). Opened from a place's Radar and from Explore's
 * bar. Every place's page also has its own radar fold, and AROUND HERE.
 */
@Composable
internal fun MapPage(store: Store, place: Place, forecastOf: (Place) -> Forecast?, onOpen: (Place) -> Unit, onExplore: () -> Unit) {
    val host = LocalHost.current
    // A spot held on the map, looked at for its climate (any spot on Earth, saved or not).
    var spot by remember { mutableStateOf<Place?>(null) }
    val scheme = MaterialTheme.colorScheme

    Box(Modifier.fillMaxSize()) {
        if (host.hasMap) host.ExploreMap(store, place, forecastOf(place), onOpen, onClimate = { spot = it })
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
