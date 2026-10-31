package com.eumeter.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.eumeter.ui.model.PanelBox
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.model.PanelMetric
import com.eumeter.ui.model.PanelWithContent
import com.eumeter.ui.panel.PanelCard
import com.eumeter.ui.widget.WidgetKind
import com.eumeter.ui.widget.WidgetSpec
import org.junit.Test
import java.io.File

/** Drawer front faces at phone scale — a 1×1, a 2×1 and a 4×4 on the Icons
 *  page: build/icon-preview/drawer-faces.png. */
class DrawerFacePreviewTest {
    @Test fun render() {
        val metrics = listOf(
            PanelMetric(1, "Camera", PanelInputType.WIDGET, config = WidgetSpec(WidgetKind.CAMERA).toConfig()),
            PanelMetric(2, "Music", PanelInputType.WIDGET, config = WidgetSpec(WidgetKind.MUSIC).toConfig()),
            PanelMetric(3, "yoga", PanelInputType.BOOLEAN, completeColorHex = "#F6B73C"),
            PanelMetric(4, "walk", PanelInputType.BOOLEAN),
            PanelMetric(5, "Maps", PanelInputType.WIDGET, config = WidgetSpec(WidgetKind.MAPS).toConfig()),
        )
        fun drawer(id: Long, cs: Int, rs: Int, style: String = "list") = PanelWithContent(
            panel = PanelBox(id, 0, 0, cs, rs, displayConfig = """{"drawer":true,"showFrontPage":true,"panelName":"Apps","frontStyle":"$style"}"""),
            metrics = metrics,
            metricSatisfied = mapOf(3L to true),
        )
        val scene = ImageComposeScene(width = 3 * 420, height = 3 * 240, density = Density(3f)) {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Row(Modifier.fillMaxSize().background(Color(0xFF14110E)).padding(20.dp)) {
                    listOf(Triple(1, 1, Modifier.size(38.dp, 36.dp)), Triple(2, 1, Modifier.size(84.dp, 36.dp))).forEach { (cs, rs, m) ->
                        Box(m.padding(end = 0.dp)) { card(drawer(cs.toLong(), cs, rs)) }
                        Box(Modifier.size(20.dp))
                    }
                    Box(Modifier.size(176.dp, 168.dp)) { card(drawer(9, 4, 4, "icons")) }
                }
            }
        }
        val dir = File("build/icon-preview").apply { mkdirs() }
        File(dir, "drawer-faces.png").writeBytes(scene.render().encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes)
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
