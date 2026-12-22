package com.eumeter.eumessages.desktop

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.eumeter.eumessages.ChatExportParser
import com.eumeter.eumessages.HomeView
import com.eumeter.eumessages.ImportView
import com.eumeter.eumessages.Places
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * PICTURES OF THE COMPUTER'S SECOND ROUND (the paperclip, what was dropped in, the picture behind, the new
 * settings, the import screen), only when EUMESSAGES_SHOT names a folder. Drawn off-screen, no window; every
 * name and text is made up, the picture behind is drawn here, and the store is thrown away.
 */
class CaughtUpShotTest {
    @get:Rule val tmp = TemporaryFolder()
    private val out = System.getenv("EUMESSAGES_SHOT")?.takeIf { it.isNotBlank() }
    private val now = System.currentTimeMillis()

    private fun shot(name: String, w: Int, h: Int, content: @Composable () -> Unit) {
        val s = ImageComposeScene(w, h, Density(1f)) { content() }
        try {
            var t = 0L
            repeat(20) { s.render(t); t += 120_000_000L; Thread.sleep(60) }
            File(out, "$name.png").writeBytes(s.render(t).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        } finally { s.close() }
    }

    @Test fun pictures() {
        assumeTrue(out != null)
        val s = Store(tmp.newFolder())
        val was = Look.state.value
        fun says(title: String, text: String, min: Long) =
            s.ingest(Sources.SIGNAL, Parsed("t:$title", title, false, true, listOf(Incoming(title, text, now - min * 60_000, false)))).conv
        try {
            var ana = 0L
            for (i in 1..120) ana = says("Ana", "Line $i of a long walk along the river", 500L - i)
            says("Tom", "Can I borrow the ladder?", 12)
            s.noteSkipped(Sources.SIGNAL, Parse.NOT_A_MESSAGE, Parse.describe(Note("Signal", "", "made up", ":1.5", 1)), now)
            Look.set(s) { it.copy(home = HomeView.LIST, inbox = true, motion = true, wallpaperAt = 0) }; s.place = Places.INBOX
            shot("round2-thread", 1100, 760) { App(s, null, startOpen = ana, canSend = { true }, eushell = { false }) }
            DeskFiles.shared.value = DeskFiles.SharedIn(files = listOf(File("map of the river.pdf")))
            shot("round2-dropped", 1100, 760) { App(s, null, eushell = { false }) }
            DeskFiles.shared.value = null
            // a picture drawn here, never a real one: bands of colour, so it is plain whether it shows through
            val img = java.awt.image.BufferedImage(1200, 800, java.awt.image.BufferedImage.TYPE_INT_RGB)
            img.createGraphics().apply { for (i in 0 until 12) { color = java.awt.Color.getHSBColor(i / 12f, 0.7f, 0.9f); fillRect(i * 100, 0, 100, 800) }; dispose() }
            val file = File(tmp.newFolder(), "bands.png").also { javax.imageio.ImageIO.write(img, "png", it) }
            check(Wallpaper.keep(s, file))
            Look.set(s) { it.copy(wallpaperAt = now, wallpaperDim = 0.6f) }
            shot("round2-behind", 1100, 760) { App(s, null, startOpen = ana, canSend = { true }, eushell = { false }) }
            shot("round2-settings", 620, 1000) {
                EuTheme(Look.state.value) { Surface { Column(Modifier.padding(horizontal = 24.dp).verticalScroll(rememberScrollState())) {
                    MessagesSwitch(s); PassedOverRow(s); RecordSwitch(s, eumeterHere = true); EarlierMessages(s) {}; BehindAndMotion(s) { Text(it) }
                } } }
            }
            val export = ChatExportParser.parse(sequenceOf("01/02/2024, 09:00 - Ana: Happy new month", "01/02/2024, 09:01 - Ben: And to you"), "WhatsApp Chat with Ana.txt", true)!!
            shot("round2-import", 620, 700) { EuTheme(Look.state.value) { Surface { ImportView(export, 0, working = false, cancel = {}, import = { _, _ -> }) } } }
        } finally { DeskFiles.shared.value = null; Look.set(s) { was } }
    }
}
