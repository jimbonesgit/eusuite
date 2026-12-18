package com.eumeter.eumessages.desktop

import androidx.compose.material3.Text
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.use
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** A picture of the strip of apps (AppFrameView), only when EUMESSAGES_SHOT names a folder to write it to. */
class FrameShotTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun theStripOfApps() {
        val out = System.getenv("EUMESSAGES_SHOT")?.takeIf { it.isNotBlank() }
        assumeTrue(out != null)
        val store = Store(tmp.newFolder())
        store.ingest(Sources.SIGNAL, Parsed("sig-ada", "Ada", false, true, listOf(Incoming("Ada", "see you at 7", 1_000, false))))
        store.ingest(Sources.WHATSAPP, Parsed("t:Ann", "Ann", false, true, listOf(Incoming("Ann", "lunch?", 2_000, false), Incoming("Ann", "or later", 2_500, false))))
        store.ingest(Sources.WHATSAPP, Parsed("t:Bo", "Bo", false, true, listOf(Incoming("Bo", "hi", 3_000, false))))
        store.ingest("org.telegram.messenger", Parsed("t:Cy", "Cy", false, true, listOf(Incoming("Cy", "ok", 4_000, false))))
        store.markRead(store.conversations("org.telegram.messenger", "", false, false).first().conv.id)
        store.setPref("frame.shown", Sources.SIGNAL)
        for ((name, shown) in listOf("frame-together" to AppFrame.TOGETHER, "frame-signal" to Sources.SIGNAL)) {
            store.setPref("frame.shown", shown)
            ImageComposeScene(1080, 300) {
                EuTheme(Look.state.value) { androidx.compose.material3.Surface { AppFrameView(store) { Text("  eumessages' own inbox, as now") } } }
            }.use { s -> s.render(); s.render(1_000_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes.let { File(out, "$name.png").writeBytes(it) } }
        }
    }
}
