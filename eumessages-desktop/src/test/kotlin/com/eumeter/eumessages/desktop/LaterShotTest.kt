package com.eumeter.eumessages.desktop

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.eumeter.eumessages.HomeView
import com.eumeter.eumessages.Places
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * PICTURES OF WHAT WAITS ON THE COMPUTER (Answer later, Send later, rounds, the mirror), only when EUMESSAGES_SHOT
 * names a folder. Drawn off-screen, no window; every name and text here is made up and the store is thrown away.
 */
class LaterShotTest {
    @get:Rule val tmp = TemporaryFolder()
    private val out = System.getenv("EUMESSAGES_SHOT")?.takeIf { it.isNotBlank() }
    private val now = System.currentTimeMillis()

    private fun shot(name: String, w: Int, h: Int, content: @Composable () -> Unit) {
        val s = ImageComposeScene(w, h, Density(1f)) { content() }
        try {
            var t = 0L
            repeat(14) { s.render(t); t += 120_000_000L; Thread.sleep(50) }
            File(out, "$name.png").writeBytes(s.render(t).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        } finally { s.close() }
    }

    @Test fun pictures() {
        assumeTrue(out != null)
        val s = Store(tmp.newFolder())
        fun says(pkg: String, title: String, text: String, min: Long, addr: String = "") =
            s.ingest(pkg, Parsed("t:$title", title, false, true, listOf(Incoming(title, text, now - min * 60_000, false)), addr = addr)).conv
        try {
            val ana = says(Sources.SIGNAL, "Ana", "Shall we walk after lunch?", 130, "+44 7700 900123")
            says(Sources.SIGNAL, "Ana", "And bring the map", 125, "+44 7700 900123")
            says(Sources.WHATSAPP, "Ana", "The same Ana, here", 400, "07700 900123")
            val tom = says(Sources.WHATSAPP, "Tom", "Can I borrow the ladder?", 12)
            for (d in 0..40) for (k in 0..(d % 5)) says(Sources.WHATSAPP, "Grandma", "Picture $d.$k of the garden", d * 1440L + 60 * (k * 4 + 2))
            s.setRemind(ana, now + 5 * 3_600_000, "about Sunday")
            s.addPending(ana, "Yes, by the river at two", now + 3 * 3_600_000)
            s.setNotify(tom, 1)
            val later = DeskLater(s, canSend = { true }, send = { _, _ -> }, tell = { _, _, _ -> }, now = { now })
            Look.set(s) { it.copy(home = HomeView.LIST, inbox = true) }; s.place = Places.INBOX
            shot("later-thread", 1100, 760) { App(s, null, startOpen = ana, canSend = { true }, later = later) }
            s.deliver = true; s.rounds = "08:30,13:00,18:30"; later.hold(tom); later.hold(tom); later.hold(ana)
            shot("later-held", 1100, 760) { App(s, null, later = later) }
            shot("later-settings", 620, 900) { EuTheme(Look.state.value) { Surface { Column(Modifier.padding(horizontal = 24.dp).verticalScroll(rememberScrollState())) { SendingSettings(s); RoundsSettings(s) } } } }
            shot("later-mirror", 620, 1100) { EuTheme(Look.state.value) { Surface { DeskMirror(s, open = {}, step = {}, back = {}) } } }
        } finally { Look.set(s) { it.copy(home = HomeView.LIST, inbox = true) } }
    }
}
