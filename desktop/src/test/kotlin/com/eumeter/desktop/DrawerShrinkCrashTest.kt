package com.eumeter.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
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

/** A drawer on its Icons page squeezed into a tiny cell — what a shrink to
 *  1×1 draws for a frame before the span catches up (2026-10-31 crash). */
class DrawerShrinkCrashTest {
    @Test fun squeezedIconsPageDoesNotCrash() {
        val apps = (1..9).map { PanelMetric(it.toLong(), "App$it", PanelInputType.WIDGET, config = WidgetSpec(WidgetKind.APP, packageName = "com.x$it").toConfig()) }
        val sizes = listOf(38 to 36, 20 to 12, 4 to 4, 84 to 36, 38 to 80)
        for ((cs, rs) in listOf(4 to 4, 2 to 2, 1 to 1, 2 to 1)) for ((w, h) in sizes) {
            val p = PanelWithContent(
                panel = PanelBox(1, 0, 0, cs, rs, displayConfig = """{"drawer":true,"showFrontPage":true,"panelName":"Apps","frontStyle":"icons"}"""),
                metrics = apps,
            )
            val scene = ImageComposeScene(width = 300, height = 300, density = Density(3f)) {
                MaterialTheme(colorScheme = darkColorScheme()) {
                    Row { Box(Modifier.size(w.dp, h.dp)) {
                        PanelCard(
                            panelWithMetrics = p, allMetrics = p.metrics,
                            onTapBoolean = { _, _ -> }, onTapIncrement = { _, _, _ -> }, onTapIncrementInt = { _, _, _ -> },
                            onLogString = { _, _ -> }, onLogChoice = { _, _ -> }, onSliderRelease = { _, _ -> }, onSliderReleaseInt = { _, _ -> },
                            onSliderActivate = { _, _, _, _, _, _ -> }, onSizeChange = { _, _ -> }, onMetricsChange = {},
                            onDisplayConfigChange = {}, onDelete = {},
                        )
                    } }
                }
            }
            scene.render().close(); scene.close()
        }
    }
}
