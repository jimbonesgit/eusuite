package com.eumeter.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Prefs
import com.eumeter.desktop.ui.EumeterTheme
import com.eumeter.desktop.ui.MainScaffold
import org.jetbrains.skia.EncodedImageFormat
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** A picture of the calendar a click on the greeting opens (SHOT_DIR), and
 *  a crash guard for opening and closing it in the real scaffold. */
class GreetingCalendarShotTest {
    @Test
    fun `the greeting opens and closes the calendar`() {
        val dir = Files.createTempDirectory("greeting").toFile()
        val s = DesktopStore(dir, writerId = "desk-1", deviceName = "desk").also { it.load() }
        s.adoptLayout(
            JSONObject().put("uid", "seed").put("writerId", "phone-1")
                .put("panels", JSONArray()).put("panelMetrics", JSONArray()),
        )
        Prefs.setWorkspacesJson(JSONArray().put(JSONObject().put("tab", "HOME").put("active", true)).toString())
        val scene = ImageComposeScene(width = 1200, height = 800, density = Density(1f)) {
            EumeterTheme { MainScaffold(s, onRelink = {}) }
        }
        try {
            var now = 0L
            fun frames(ms: Long) { var t = 0L; while (t < ms) { t += 16; scene.render((now + t) * 1_000_000L).close() }; now += ms }
            fun click(x: Float, y: Float) {
                scene.sendPointerEvent(PointerEventType.Move, Offset(x, y), timeMillis = now); frames(16)
                scene.sendPointerEvent(PointerEventType.Press, Offset(x, y), timeMillis = now); frames(16)
                scene.sendPointerEvent(PointerEventType.Release, Offset(x, y), timeMillis = now); frames(32)
            }
            fun shot(name: String) {
                val d = System.getenv("SHOT_DIR") ?: return
                File(d, "$name.png").writeBytes(scene.render((now + 1) * 1_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes)
            }
            Thread.sleep(300); frames(600)
            click(170f, 30f); Thread.sleep(200); frames(400); shot("calendar-open")
            click(1080f, 190f); frames(200); shot("calendar-next-month")
            click(700f, 600f); frames(300); shot("calendar-closed")
        } finally { scene.close() }
    }
}
