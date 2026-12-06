package com.eumeter.eufiles.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.unit.Density
import com.eumeter.ui.filesmanager.FilesManager
import com.eumeter.ui.filesmanager.Loc
import com.eumeter.ui.filesmanager.TabActs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.swing.Swing
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * A TAB'S OWN MENU (docs/FILES_ROADMAP.md §9.2), against the real eufiles off
 * screen over a throw-away home: tabs are opened with the keyboard, and the
 * menu's rows are run as the strip runs them (the closures eufiles' window
 * hands to the family strip's menu: Main.kt, `host.tabActs.menu(i)`).
 * Duplicate puts a twin beside the tab, Close other tabs leaves that one, and
 * Ctrl+Shift+T brings a closed one back, as the note promises.
 */
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class TabMenuTest {
    private suspend fun ImageComposeScene.settle(ms: Long = 400) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) { render(System.nanoTime()).close(); delay(8) }
    }
    private fun ImageComposeScene.key(k: Key, ctrl: Boolean = false, shift: Boolean = false) {
        sendKeyEvent(KeyEvent(k, KeyEventType.KeyDown, isCtrlPressed = ctrl, isShiftPressed = shift))
        sendKeyEvent(KeyEvent(k, KeyEventType.KeyUp, isCtrlPressed = ctrl, isShiftPressed = shift))
    }

    @Test fun `duplicate, close others, and a closed tab back`() {
        val home = Files.createTempDirectory("eufiles-tabmenu").toFile()
        val before = System.getProperty("user.home")
        System.setProperty("user.home", home.absolutePath)
        try {
            val docs = File(home, "Docs").apply { mkdirs() }
            File(docs, "a.txt").writeText("a")
            val cfg = DeskConfig(File(home, "cfg.properties")).apply { eumeterFolder = File(home, "nowhere").apply { mkdirs() }.absolutePath }
            val lib = DesktopLibrary(CoroutineScope(Dispatchers.Swing + SupervisorJob()), cfg)
            runBlocking(Dispatchers.Swing) {
                val scene = ImageComposeScene(1200, 800, Density(1f), coroutineContext = Dispatchers.Swing) {
                    com.eumeter.look.EuFamily(true) { Surface(color = MaterialTheme.colorScheme.background) { FilesManager(lib, start = Loc("fs", docs.absolutePath)) } }
                }
                try {
                    scene.settle(2_000)
                    val acts = lib.tabActs
                    val started = acts.count()
                    // one tab alone: no "Close other tabs"
                    if (started == 1) assertEquals(listOf(TabActs.DUPLICATE, TabActs.CLOSE), acts.menu(0).map { it.first })
                    scene.key(Key.T, ctrl = true); scene.settle(); scene.key(Key.T, ctrl = true); scene.settle()
                    assertEquals(started + 2, acts.count())
                    assertEquals(listOf(TabActs.DUPLICATE, TabActs.CLOSE, TabActs.CLOSE_OTHERS), acts.menu(0).map { it.first })
                    fun run(i: Int, words: String) = acts.menu(i).first { it.first == words }.second()

                    run(0, TabActs.DUPLICATE); scene.settle()
                    assertEquals(started + 3, acts.count())

                    run(0, TabActs.CLOSE_OTHERS); scene.settle()
                    assertEquals(1, acts.count())
                    assertEquals(TabActs.closedNote(started + 2), lib.lastNote)

                    // the way back the note names
                    scene.key(Key.T, ctrl = true, shift = true); scene.settle()
                    assertEquals(2, acts.count())

                    run(1, TabActs.CLOSE); scene.settle()
                    assertEquals(1, acts.count())
                } finally { scene.close() }
            }
        } finally { System.setProperty("user.home", before) }
    }
}
