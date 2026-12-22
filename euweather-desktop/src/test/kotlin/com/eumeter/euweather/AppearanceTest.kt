package com.eumeter.euweather

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import com.eumeter.euweather.desktop.DeskEnv
import com.eumeter.euweather.desktop.DeskPrefs
import com.eumeter.look.EuThemeChoice
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * Settings › Appearance draws the family's theme row (eu-look `EuThemeRow`), and pressing its chips is what
 * changes euweather's own kept choice. The rows are drawn as the settings page draws them and pressed all
 * over: where each chip sits is the shared row's business, that all three can be reached and kept is ours.
 */
@OptIn(ExperimentalComposeUiApi::class)
class AppearanceTest {
    @Test fun theFamilysThemeRowSetsAndKeepsTheChoice() {
        val home = kotlin.io.path.createTempDirectory("euweather-appearance").toFile()
        val tones = com.eumeter.look.EuTones.save
        com.eumeter.look.EuTones.save = null                          // the tones switch below the row keeps nothing from this test
        try {
            File(home, "euweather.properties").writeText("theme=light\n")     // chosen with the old control
            val store = Store(DeskEnv(home))
            assertEquals(EuThemeChoice.LIGHT, store.theme)
            val w = 520; val h = 260
            val scene = ImageComposeScene(w, h, Density(1f)) {
                com.eumeter.look.EuFamily(false) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { Column { AppearanceChoices(store) } } }
            }
            var t = 0L
            val tick = { scene.render(t); t += 16_000_000L }
            repeat(10) { tick() }
            assertEquals("drawing the page changes nothing", EuThemeChoice.LIGHT, store.theme)
            val seen = LinkedHashSet<EuThemeChoice>()
            val keptAs = HashMap<EuThemeChoice, String?>()
            for (y in 4 until h step 8) for (x in 4 until w step 12) {
                val at = Offset(x.toFloat(), y.toFloat())
                scene.sendPointerEvent(PointerEventType.Move, at)
                scene.sendPointerEvent(PointerEventType.Press, at); tick()
                scene.sendPointerEvent(PointerEventType.Release, at); tick()
                if (seen.add(store.theme)) keptAs[store.theme] = DeskPrefs(File(home, "euweather.properties")).getString("theme", null)
            }
            scene.close()
            assertEquals("every choice of the family's row can be pressed", EuThemeChoice.entries.toSet(), seen)
            assertEquals(mapOf(EuThemeChoice.DARK to "dark", EuThemeChoice.SYSTEM to "system"), keptAs.filterKeys { it != EuThemeChoice.LIGHT })
            assertEquals(store.theme, Store(DeskEnv(home)).theme)      // what was pressed last is what a restart shows
        } finally {
            com.eumeter.look.EuTones.save = tones
            home.deleteRecursively()
        }
    }
}
