package com.eumeter.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import com.eumeter.desktop.store.PanelOps
import com.eumeter.desktop.ui.EumeterTheme
import com.eumeter.desktop.ui.LayoutGridScreen
import com.eumeter.ui.model.MetricForm
import com.eumeter.ui.model.PanelInputType
import org.jetbrains.skia.EncodedImageFormat
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** A picture of the home with search open — Jim: "things overlap each other". */
class HomeSearchShotTest {
    @Test
    fun `home search screenshot`() {
        val d = System.getenv("SHOT_DIR") ?: return
        val dir = Files.createTempDirectory("search").toFile()
        val s = DesktopStore(dir, writerId = "desk-1", deviceName = "desk").also { it.load() }
        s.adoptLayout(JSONObject().put("uid", "seed").put("writerId", "phone-1").put("panels", JSONArray()).put("panelMetrics", JSONArray()))
        for (n in listOf("Coffee", "Mood", "Water")) {
            val m = Ops.saveMetricForm(s, MetricForm(name = n, inputType = PanelInputType.BOOLEAN))
            PanelOps.addPanelForMetric(s, m.optString("uid"), m.optLong("id"))
        }
        val note = Ops.createMetric(s, "Morning pages", "NOTE"); Ops.appendStandingVersion(s, note, "coffee thoughts")
        val scene = ImageComposeScene(width = 1200, height = 700, density = Density(1f)) {
            EumeterTheme {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    LayoutGridScreen(s, roomStore = null, openSearch = true)
                }
            }
        }
        try {
            var now = 0L
            repeat(30) { now += 16; Thread.sleep(8); scene.render(now * 1_000_000L).close() }
            File(d, "home-search.png").writeBytes(scene.render((now + 1) * 1_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes)
            // type a query
            "co".forEach { ch ->
                scene.sendKeyEvent(androidx.compose.ui.input.key.KeyEvent(java.awt.event.KeyEvent(javax.swing.JPanel(), java.awt.event.KeyEvent.KEY_TYPED, now, 0, java.awt.event.KeyEvent.VK_UNDEFINED, ch)))
                now += 16; scene.render(now * 1_000_000L).close()
            }
            repeat(20) { now += 16; Thread.sleep(8); scene.render(now * 1_000_000L).close() }
            File(d, "home-search-typed.png").writeBytes(scene.render((now + 1) * 1_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        } finally { scene.close() }
    }
}
