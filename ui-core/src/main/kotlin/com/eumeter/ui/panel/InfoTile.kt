package com.eumeter.ui.panel

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuSwitchRow
import com.eumeter.ui.gesture.LocalPointerDialect
import com.eumeter.ui.gesture.PanelGestureEvent
import com.eumeter.ui.gesture.PointerDialect
import com.eumeter.ui.gesture.panelGestures
import com.eumeter.ui.model.PanelMetric
import com.eumeter.ui.util.completeColor
import com.eumeter.ui.util.incompleteColor
import com.eumeter.ui.util.label
import com.eumeter.ui.model.TileChannels
import com.eumeter.ui.util.contrastingContentColor
import com.eumeter.ui.util.parseColorOrNull
import com.eumeter.ui.widget.WidgetKind
import com.eumeter.ui.widget.WidgetSpec
import org.json.JSONObject

/**
 * A TILE THAT ONLY SHOWS (WidgetKind.INFO; Jim, 2026-12-04). It records
 * nothing and a tap does nothing. Its colour and its bar are the two tile
 * channels (docs/TILE_COLOUR_CHANNELS.md), following whatever its person
 * composed: usually other tiles' goals, time, or several put together. The
 * look is stored where every tile's is, under `tileChannels` in the metric's
 * config, so both engines compute it with no code of its own.
 */
private const val FIGURE_KEY = "infoFigure"

fun isInfoTile(config: String?): Boolean =
    config != null && config.contains("\"info\"") && WidgetSpec.parse(config)?.kind == WidgetKind.INFO

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun InfoTileContent(
    metric: PanelMetric,
    displayConfig: String,
    /** The colour channel's level; null = nothing chosen, the tile stands in its colour. */
    goalSaturation: Float?,
    onLongPress: () -> Unit,
    /** The same level without the goal's dim, when the dim changed it: the figure printed (2026-12-08, a met goal read "85%"). */
    goalProgress: Float? = null,
    modifier: Modifier = Modifier,
) {
    // The colour chosen on the tile itself (its settings' swatches), as for every widget.
    val chosen = remember(displayConfig) {
        runCatching { JSONObject(displayConfig).optString("colorHex", "") }.getOrDefault("").let { parseColorOrNull(it) }
    }
    val full = chosen ?: metric.completeColor()
    val color = if (goalSaturation != null) lerp(metric.incompleteColor(), full, goalSaturation.coerceIn(0f, 1f)) else full
    val content = contrastingContentColor(color)
    val figure = remember(metric.config) { runCatching { JSONObject(metric.config ?: "{}").optBoolean(FIGURE_KEY) }.getOrDefault(false) }
    val level = LocalTileFill.current?.fill?.fraction ?: goalProgress ?: goalSaturation

    val gestures = if (LocalPointerDialect.current == PointerDialect.Mouse) {
        Modifier.panelGestures(key = metric.id) { event -> if (event is PanelGestureEvent.EditMode) onLongPress() }
    } else {
        Modifier.combinedClickable(onClick = {}, onLongClick = onLongPress, indication = null, interactionSource = null)
    }
    TileSurface(color = color, modifier = modifier.fillMaxSize().then(gestures)) {
        Column(
            Modifier.fillMaxSize().padding(10.dp),
            verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            PanelName(
                text = metric.label(), style = MaterialTheme.typography.bodySmall, displayConfig = displayConfig,
                color = content, textAlign = TextAlign.Center, maxLines = 2,
            )
            if (figure && level != null) Text(
                "${com.eumeter.ui.goal.levelPercent(level)}%", modifier = Modifier.tileBacking(color),
                style = MaterialTheme.typography.titleMedium, color = content, textAlign = TextAlign.Center, maxLines = 1,
            )
        }
    }
}

/**
 * The information tile's part of its tile settings, on the phone and the
 * desktop: the look editor every metric has, open from the start, and
 * whether the level is also written as a figure. [onConfig] gets the whole
 * metric config to save.
 */
@Composable
fun InfoTileSettings(config: String?, metricId: Long? = null, onConfig: (String) -> Unit) {
    var cfg by remember(config) { mutableStateOf(config ?: "{}") }
    val channels = remember(cfg) { TileChannels.of(cfg) }
    val figure = remember(cfg) { runCatching { JSONObject(cfg).optBoolean(FIGURE_KEY) }.getOrDefault(false) }
    fun save(next: String) { cfg = next; onConfig(next) }
    Column(Modifier.fillMaxWidth()) {
        Text(
            "This tile only shows. Choose what its colour or its bar follows: another tile's goal, time, or several put together.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        TileLookEditor(
            channels = channels,
            onChange = { save(TileChannels.write(cfg, it)) },
            completeColor = com.eumeter.ui.theme.AmberGlow,
            incompleteColor = com.eumeter.ui.theme.TileGround.unlit,
            name = "",
            startOpen = true,
            metricId = metricId,
        )
        EuSwitchRow("Show the figure", figure, { on ->
            val o = runCatching { JSONObject(cfg) }.getOrDefault(JSONObject())
            if (on) o.put(FIGURE_KEY, true) else o.remove(FIGURE_KEY)
            save(o.toString())
        }, about = "The level as a percentage, under the name")
    }
}
