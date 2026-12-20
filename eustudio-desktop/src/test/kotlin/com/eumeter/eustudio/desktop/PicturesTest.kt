package com.eumeter.eustudio.desktop

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import com.eumeter.eustudio.Walk
import com.eumeter.eustudio.madeUpSong
import com.eumeter.look.EuFamily
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/** The computer's window on a made-up song, every tab, its menus and settings; and narrow, where the bar keeps its buttons. */
class PicturesTest {
    private fun window(wide: Int, high: Int, density: Float, body: Walk.(com.eumeter.eustudio.studio.Studio) -> Unit) {
        val home = Files.createTempDirectory("eustudio-window").toFile()
        val s = deskStudio(CoroutineScope(SupervisorJob() + Dispatchers.Main), quiet = true)
        val scene = ImageComposeScene(wide, high, Density(density)) {
            EuFamily(true) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { StudioScreen(s) } }
        }
        try { Walk(scene, false, wide).apply { pump(); madeUpSong(s, home); settle(); s.line = ""; body(s) } } finally { scene.close(); home.deleteRecursively() }
    }

    @Test fun everyTabOfTheWindow() = window(1600, 1060, 1.25f) { s ->
        shot("computer-1-notes")
        press("Sound"); press("Hear it"); shot("computer-2-hear-it"); s.stopHearing()
        press("Mix"); shot("computer-3-mix")
        press("Record"); shot("computer-4-record")
        press("Add a track"); shot("computer-5-add-a-track"); press("Cancel")
        // a track removed from the Sound tab's dots, and the Undo of the bar, the same on every tab
        val whole = s.project
        press("Sound"); press("More for Your tune"); press("Remove track…"); press("Remove"); assertTrue(s.project != whole)
        press("Mix"); press("Undo"); assertEquals(whole, s.project); press("Redo"); press("Undo"); assertEquals(whole, s.project)
        press("Quick settings"); press("Open settings"); shot("computer-settings"); assertTrue(sees("MIDI keyboard"))
    }

    @Test fun aNarrowWindowKeepsTheBar() = window(820, 700, 1f) { _ ->
        for (tab in listOf("Record", "Notes", "Sound", "Mix")) { press(tab); shot("narrow-$tab"); for (w in listOf("Undo (Ctrl+Z)", "Redo (Ctrl+Shift+Z)", "Play", "Quick settings")) where(w) }
        assertNothingBeyondTheSides("the window")
    }
}
