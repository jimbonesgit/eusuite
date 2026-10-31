package com.eumeter.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.model.PanelMetric
import com.eumeter.ui.widget.LocalWidgetHost
import com.eumeter.ui.widget.WidgetHost
import com.eumeter.ui.widget.WidgetKind
import com.eumeter.ui.widget.WidgetSpec
import org.junit.Test
import java.io.File

/** The REAL widget panel with a notification, at phone scale, so the orb's
 *  placement on the panel's corner can be seen: build/icon-preview/orb-placement.png. */
class OrbPlacementPreviewTest {
    @Test fun render() {
        val host = object : WidgetHost {
            override fun available(spec: WidgetSpec) = true
            override fun run(metricId: Long, name: String, spec: WidgetSpec) {}
            override fun hasNotification(spec: WidgetSpec) = true
        }
        val metric = PanelMetric(id = 1, name = "Calc", inputType = PanelInputType.WIDGET,
            config = WidgetSpec(WidgetKind.CALCULATOR).toConfig())
        val scene = ImageComposeScene(width = 3 * 300, height = 3 * 140, density = Density(3f)) {
            CompositionLocalProvider(LocalWidgetHost provides host) {
                Row(Modifier.fillMaxSize().background(Color(0xFF14110E)).padding(30.dp)) {
                    Box(Modifier.size(37.dp, 36.dp)) {
                        com.eumeter.ui.panel.WidgetPanelContent(metric, onLongPress = {}, single = true)
                    }
                    Box(Modifier.padding(start = 30.dp).size(82.dp, 36.dp)) {
                        com.eumeter.ui.panel.WidgetPanelContent(metric, onLongPress = {})
                    }
                }
            }
        }
        val dir = File("build/icon-preview").apply { mkdirs() }
        File(dir, "orb-placement.png").writeBytes(scene.render().encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes)
        scene.close()
    }
}
