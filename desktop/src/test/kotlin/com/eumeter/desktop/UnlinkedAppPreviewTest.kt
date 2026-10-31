package com.eumeter.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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

/** Apps linked only on the other device (no icon here): their own panels
 *  at 1×1, 2×1, 2×2, 4×1 and a drawer of them at 1×1, 2×1 and the 4×4 Icons
 *  page — build/icon-preview/unlinked-apps.png. */
class UnlinkedAppPreviewTest {
    @Test fun render() {
        val apps = listOf("Zomato" to "com.zomato.android", "WhatsApp" to "com.whatsapp", "App" to "com.rapido.passenger", "Spotify" to "com.spotify.music", "Uber" to "com.ubercab")
            .mapIndexed { i, (n, pkg) -> PanelMetric(i + 1L, n, PanelInputType.WIDGET, config = WidgetSpec(WidgetKind.APP, packageName = pkg).toConfig()) }
        fun single(id: Long, cs: Int, rs: Int, m: PanelMetric) = PanelWithContent(panel = PanelBox(id, 0, 0, cs, rs), metrics = listOf(m))
        fun drawer(id: Long, cs: Int, rs: Int, style: String = "list") = PanelWithContent(
            panel = PanelBox(id, 0, 0, cs, rs, displayConfig = """{"drawer":true,"showFrontPage":true,"panelName":"Apps","frontStyle":"$style"}"""),
            metrics = apps,
        )
        // Arranged: 3 columns, Zomato 2×2, Spotify 3×1.
        var acfg = com.eumeter.ui.model.DrawerGrid.withCols("""{"drawer":true,"showFrontPage":true,"panelName":"Apps","frontStyle":"icons"}""", 3)
        acfg = com.eumeter.ui.model.DrawerGrid.withMetricSpan(acfg, 1, 2, 2)
        acfg = com.eumeter.ui.model.DrawerGrid.withMetricSpan(acfg, 4, 3, 1)
        fun arranged(id: Long, cs: Int, rs: Int) = PanelWithContent(
            panel = PanelBox(id, 0, 0, cs, rs, displayConfig = acfg),
            metrics = apps, metricPositions = apps.mapIndexed { i, m -> m.id to i }.toMap(),
        )
        val scene = ImageComposeScene(width = 3 * 640, height = 3 * 300, density = Density(3f)) {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Column(Modifier.fillMaxSize().background(Color(0xFF14110E)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(38.dp, 36.dp)) { card(single(11, 1, 1, apps[0])) }
                        Box(Modifier.size(84.dp, 36.dp)) { card(single(12, 2, 1, apps[1])) }
                        Box(Modifier.size(84.dp, 80.dp)) { card(single(13, 2, 2, apps[2])) }
                        Box(Modifier.size(176.dp, 36.dp)) { card(single(14, 4, 1, apps[3])) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(38.dp, 36.dp)) { card(drawer(21, 1, 1)) }
                        Box(Modifier.size(84.dp, 36.dp)) { card(drawer(22, 2, 1)) }
                        Box(Modifier.size(176.dp, 168.dp)) { card(drawer(23, 4, 4, "icons")) }
                        Box(Modifier.size(84.dp, 80.dp)) { card(arranged(24, 2, 2)) }
                        Box(Modifier.size(38.dp, 36.dp)) { card(arranged(25, 1, 1)) }
                    }
                }
            }
        }
        val dir = File("build/icon-preview").apply { mkdirs() }
        File(dir, "unlinked-apps.png").writeBytes(scene.render().encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes)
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
