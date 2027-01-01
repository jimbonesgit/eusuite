package com.eumeter.euweather

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.euweather.core.BoxCol
import com.eumeter.euweather.core.Glyph
import com.eumeter.euweather.core.Kind
import com.eumeter.euweather.core.Place
import com.eumeter.euweather.core.WorldView
import com.eumeter.euweather.core.at
import com.eumeter.euweather.core.say
import com.eumeter.euweather.core.unitOf
import com.eumeter.look.EuLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale

/**
 * WHAT THE MAP CAN SHOW AT THE PLACES (2026-12-21): only what euweather already holds for them. Nothing is fetched
 * for a layer: a place whose forecast or whose years were never opened stays a plain ring, and the layer says how
 * many it could speak for.
 */
internal enum class MapLayer(val title: String) {
    DAY("Day and night"), NOW("Now"), HIGH("Usual high"), LOW("Usual low"), RAIN("Usual rain"), SNOW("Usual snow")
}

/** The figures of [layer] for [places], from what is kept on the device. Blocking; nothing is asked of the network. */
internal suspend fun marksOf(store: Store, layer: MapLayer, places: List<Place>, today: LocalDate, nowMs: Long = System.currentTimeMillis()): Map<String, MapMark> {
    val units = store.units
    val out = LinkedHashMap<String, MapMark>()
    for (p in places.distinctBy { it.key }) when (layer) {
        MapLayer.DAY -> {}
        MapLayer.NOW -> {
            val f = store.cached(p) ?: continue
            val t = f.hourly.temp.at(f.indexAt(nowMs)); if (t.isNaN()) continue
            out[p.key] = MapMark("${units.say(Kind.TEMP, t)}°", heatColor(t))
        }
        else -> {
            val l = runCatching { loadDays(store, p, today, extras = false, older = false, fetch = false) }.getOrNull() ?: continue
            val box = lookOf(l.table, today).box
            val col = when (layer) { MapLayer.HIGH -> BoxCol.HIGH; MapLayer.LOW -> BoxCol.LOW; MapLayer.SNOW -> BoxCol.SNOW; else -> BoxCol.RAIN }
            val v = box.of(col)?.get(today.monthValue - 1) ?: continue; if (v.isNaN()) continue
            out[p.key] = if (col == BoxCol.RAIN) MapMark("${units.say(Kind.RAIN, v)} ${units.unitOf(Kind.RAIN)}", androidx.compose.ui.graphics.Color(0xFF7FD1E8)) else if (col == BoxCol.SNOW) MapMark("${units.say(Kind.SNOW, v)} ${units.unitOf(Kind.SNOW)}", androidx.compose.ui.graphics.Color(0xFFB8E4F0)) else MapMark("${units.say(Kind.TEMP, v)}°", heatColor(v))
        }
    }
    return out
}

/**
 * THE MAP AND ITS TOOLS. At first it is the map alone, as it was, with one quiet button in its empty corner; that
 * button opens what the map can do beyond a tap: the layers, coming closer and going back out, and what a hold does.
 */
@Composable
internal fun WorldBox(
    store: Store, chosen: List<Place>, today: LocalDate, onPlace: (Place) -> Unit, onSpot: (Double, Double) -> Unit, onHold: (Place?, Double, Double) -> Unit,
    modifier: Modifier = Modifier, toolsOpen: Boolean = false, firstLayer: MapLayer = MapLayer.DAY,
) {
    var zoom by rememberSaveable { mutableFloatStateOf(1f) }; var x by rememberSaveable { mutableFloatStateOf(0.5f) }; var y by rememberSaveable { mutableFloatStateOf(0.5f) }
    val view = WorldView(zoom, x, y)
    fun use(v: WorldView) { zoom = v.zoom; x = v.x; y = v.y }
    var tools by rememberSaveable { mutableStateOf(toolsOpen) }
    var layerName by rememberSaveable { mutableStateOf(firstLayer.name) }
    val layer = MapLayer.valueOf(layerName)
    val saved = store.places
    val marks by produceState(emptyMap<String, MapMark>(), layer, saved, chosen, store.units) {
        value = if (layer == MapLayer.DAY) emptyMap() else withContext(Dispatchers.IO) { marksOf(store, layer, saved + chosen, today) }
    }
    val month = Month.of(today.monthValue).getDisplayName(TextStyle.FULL_STANDALONE, Locale.getDefault())
    Column(modifier) {
        Box {
            WorldMap(saved, chosen, onPlace, onSpot, view = view, onView = ::use, onHold = onHold, marks = marks, daylight = layer == MapLayer.DAY)
            IconBtn(Glyph.MORE, if (tools) "Close the map's tools" else "The map's tools: layers, closer, compare", { tools = !tools }, Modifier.align(Alignment.BottomStart), size = 40.dp)
        }
        AnimatedVisibility(tools) {
            Column(Modifier.fillMaxWidth()) {
                ChipRow(Modifier.padding(top = 4.dp)) {
                    for (l in MapLayer.entries) FilterChip(selected = l == layer, onClick = { layerName = l.name }, label = { EuLabel(if (l == MapLayer.DAY || l == MapLayer.NOW) l.title else "${l.title}, $month") })
                }
                ChipRow {
                    TextButton(onClick = { use(view.copy(zoom = view.zoom * 2f).clamped()) }, enabled = zoom < WorldView.MAX_ZOOM) { EuLabel("Closer") }
                    TextButton(onClick = { use(view.copy(zoom = view.zoom / 2f).clamped()) }, enabled = zoom > 1f) { EuLabel("Further") }
                    TextButton(onClick = { use(WorldView()) }, enabled = zoom > 1f) { EuLabel("Whole world") }
                }
                val n = (saved + chosen).distinctBy { it.key }.size
                Note(when (layer) {
                    MapLayer.DAY -> "Brighter where the sun is up now, worked out from the date and the hour."
                    MapLayer.NOW -> "The temperature now in each place's kept forecast (Open-Meteo), for ${marks.size} of $n places. Nothing is fetched for the map: a place never opened has no figure."
                    else -> "${layer.title} in $month over the last $CLIMATE_YEARS whole years (Open-Meteo archive, ERA5), for ${marks.size} of $n places. Nothing is fetched for the map: a place gets its figure once its years have been opened."
                })
                Note("Tap a place or any spot for its year. Hold one to put it beside ${chosen.firstOrNull()?.name ?: "this place"}. Two fingers come closer; with a mouse, Ctrl and the wheel.")
            }
        }
    }
}
