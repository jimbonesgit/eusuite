package com.eumeter.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.eumeter.ui.model.FillFrom
import com.eumeter.ui.model.PanelBox
import com.eumeter.ui.model.PanelEntry
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.model.PanelMetric
import com.eumeter.ui.model.PanelWithContent
import com.eumeter.ui.model.TileChannel
import com.eumeter.ui.model.TileChannels
import com.eumeter.ui.model.TileSource
import com.eumeter.ui.model.enrichPanels
import com.eumeter.ui.panel.PanelCard
import com.eumeter.ui.panel.TileLookEditor
import org.junit.Test
import java.io.File

/**
 * Tile channels as they draw (docs/TILE_COLOUR_CHANNELS.md), through the real
 * engine and the real tiles: build/icon-preview/tile-fill.png (plain, bar,
 * both, each edge, a light colour of the person's own) and
 * tile-look-editor.png (the settings section, plain and opened).
 */
class TileFillPreviewTest {
    private val now = System.currentTimeMillis()
    private fun metric(id: Long, name: String, type: PanelInputType, ch: TileChannels?, extra: String = "", colour: String? = null) = PanelMetric(
        id, name, type, completeColorHex = colour,
        config = TileChannels.write("{\"resetMode\":\"none\",\"goalCount\":10$extra}", ch ?: TileChannels.DEFAULT),
    )

    @Test fun render() {
        val bar = TileChannels(TileChannel(on = false), TileChannel(on = true))
        val both = TileChannels(fill = TileChannel(on = true))
        fun from(f: FillFrom) = TileChannels(TileChannel(on = false), TileChannel(on = true, from = f))
        val metrics = listOf(
            metric(1, "Plain", PanelInputType.NUMERIC, null),
            metric(2, "Bar", PanelInputType.NUMERIC, bar),
            metric(3, "Both", PanelInputType.NUMERIC, both),
            metric(4, "From right", PanelInputType.NUMERIC, from(FillFrom.RIGHT)),
            metric(5, "From below", PanelInputType.NUMERIC, from(FillFrom.BOTTOM)),
            metric(6, "From top", PanelInputType.NUMERIC, from(FillFrom.TOP)),
            metric(7, "Yes / no", PanelInputType.BOOLEAN, TileChannels(TileChannel(on = false), TileChannel(on = true, follow = TileSource.Count(10.0)))),
            metric(8, "Text", PanelInputType.STRING, bar),
            metric(9, "Light", PanelInputType.NUMERIC, bar, colour = "#F2E36B"),
            metric(10, "Time left", PanelInputType.NUMERIC,
                TileChannels(TileChannel(on = false), TileChannel(on = true, follow = TileSource.Reversed(TileSource.PeriodPassed)))),
        )
        // Six entries each: 6 of 10.
        val entries = metrics.flatMap { m -> (1..6).map { i ->
            PanelEntry(id = m.id * 100 + i, metricId = m.id, timestamp = now - i * 60_000L,
                valueNumeric = if (m.inputType == PanelInputType.NUMERIC) i.toDouble() else null,
                valueBool = if (m.inputType == PanelInputType.BOOLEAN) true else null,
                valueText = if (m.inputType == PanelInputType.STRING) "note $i" else null)
        } }
        val panels = enrichPanels(metrics.map { PanelWithContent(PanelBox(it.id, 0, 0, 2, 1), listOf(it)) }, entries, now)

        shot("tile-fill.png", 640, 260) {
            Column(Modifier.fillMaxSize().background(Color(0xFF14110E)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                panels.chunked(5).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEach { p -> Box(Modifier.size(110.dp, 64.dp)) { card(p) } }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(52.dp, 52.dp)) { card(panels[1].copy(panel = PanelBox(21, 0, 0, 1, 1))) }
                    Box(Modifier.size(232.dp, 52.dp)) { card(panels[2].copy(panel = PanelBox(22, 0, 0, 4, 1))) }
                }
            }
        }
        shot("tile-look-editor.png", 760, 760) {
            Row(Modifier.fillMaxSize().background(Color(0xFF14110E)).padding(16.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                listOf(
                    TileChannels.DEFAULT,
                    TileChannels(TileChannel(follow = TileSource.Reversed(TileSource.Fresh(6.0))),
                        TileChannel(on = true, follow = TileSource.AllOf(listOf(TileSource.Goal, TileSource.Value(0.0, 10.0))), from = FillFrom.BOTTOM)),
                ).forEach { ch ->
                    Column(Modifier.width(340.dp).verticalScroll(rememberScrollState())) {
                        TileLookEditor(ch, {}, Color(0xFFD4860A), Color(0xFF3A3530), "Steps", "steps")
                    }
                }
            }
        }
    }

    /** Tiles that only show (WidgetKind.INFO), following two ordinary tiles: build/icon-preview/info-tile.png. */
    @Test fun infoTiles() {
        fun goal(id: Long, name: String) = PanelMetric(id, name, PanelInputType.NUMERIC, uid = "u$id", config = "{\"resetMode\":\"none\",\"goalCount\":10}")
        val steps = goal(1, "Steps"); val water = goal(2, "Water")
        val both = TileSource.AllOf(listOf(TileSource.Of("u1", TileSource.Goal), TileSource.Of("u2", TileSource.Goal)))
        fun info(id: Long, name: String, ch: TileChannels, figure: Boolean = false) = PanelMetric(
            id, name, PanelInputType.WIDGET, uid = "u$id",
            config = TileChannels.write(
                com.eumeter.ui.widget.WidgetSpec(com.eumeter.ui.widget.WidgetKind.INFO).toConfig(if (figure) "{\"infoFigure\":true}" else null), ch),
        )
        val composed = TileChannels(TileChannel(follow = TileSource.Of("u1", TileSource.Goal)), TileChannel(on = true, follow = both, from = FillFrom.BOTTOM))
        val metrics = listOf(
            steps, water,
            info(3, "New, untouched", TileChannels.DEFAULT),
            info(4, "Steps, as colour", TileChannels(TileChannel(follow = TileSource.Of("u1", TileSource.Goal)))),
            info(5, "Both goals", TileChannels(TileChannel(on = false), TileChannel(on = true, follow = both)), figure = true),
            info(6, "Today", composed, figure = true),
        )
        val entries = (1..8).map { PanelEntry(id = 100L + it, metricId = 1, timestamp = now - it * 60_000L, valueNumeric = 1.0) } +
            (1..4).map { PanelEntry(id = 200L + it, metricId = 2, timestamp = now - it * 60_000L, valueNumeric = 1.0) }
        val panels = enrichPanels(metrics.mapIndexed { i, m -> PanelWithContent(PanelBox(m.id, i, 0, 2, 1), listOf(m)) }, entries, now)
        shot("info-tile.png", 760, 900) {
            Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    panels.forEach { p -> Box(Modifier.size(110.dp, 64.dp)) { card(p) } }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Column(Modifier.width(340.dp).verticalScroll(rememberScrollState())) {
                        com.eumeter.ui.panel.InfoTileSettings(metrics[2].config) {}
                    }
                    Column(Modifier.width(340.dp).verticalScroll(rememberScrollState())) {
                        com.eumeter.ui.panel.InfoTileSettings(metrics[5].config) {}
                    }
                }
            }
        }
    }

    private fun shot(name: String, w: Int, h: Int, content: @androidx.compose.runtime.Composable () -> Unit) {
        val scene = ImageComposeScene(width = 2 * w, height = 2 * h, density = Density(2f)) {
            com.eumeter.look.EuFamily(dark = true) { androidx.compose.material3.Surface(color = Color(0xFF14110E)) { content() } }
        }
        // Past the fill's and the colour's animations.
        scene.render(0); scene.render(4_000_000_000L)
        val dir = File("build/icon-preview").apply { mkdirs() }
        File(dir, name).writeBytes(scene.render(8_000_000_000L).encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes)
        scene.close()
    }

    @androidx.compose.runtime.Composable
    private fun card(p: PanelWithContent) = PanelCard(
        panelWithMetrics = p, allMetrics = p.metrics,
        onTapBoolean = { _, _ -> }, onTapIncrement = { _, _, _ -> }, onTapIncrementInt = { _, _, _ -> },
        onLogString = { _, _ -> }, onLogChoice = { _, _ -> }, onSliderRelease = { _, _ -> }, onSliderReleaseInt = { _, _ -> },
        onSliderActivate = { _, _, _, _, _, _ -> }, onSizeChange = { _, _ -> }, onMetricsChange = {},
        onDisplayConfigChange = {}, onDelete = {},
    )
}
