package com.eumeter.eufiles.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import com.eumeter.ui.filesmanager.FilesManager
import com.eumeter.ui.filesmanager.Loc
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.swing.Swing
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * A TAB COMES BACK AS IT WAS LEFT (Jim, 2026-11-27: "jumping between tabs … jumps between scroll levels"):
 * the real eufiles, off screen, over a throw-away home. A folder is scrolled and a row chosen in the first tab,
 * a second tab is opened and the first brought back — the first must be drawn exactly as it was left, from its
 * first frame back (no frame at the top, then a jump). Then eufiles is started again: the kept tab opens at its
 * scroll. A control proves the scroll moved the picture.
 */
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class TabsKeptTest {

    private class Rig(val scene: ImageComposeScene) {
        var t = 1_000L
        suspend fun settle(ms: Long = 600) { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { scene.render(System.nanoTime()).close(); delay(8) } }
        fun at(type: PointerEventType, p: Offset, down: Boolean = false, scroll: Offset = Offset.Zero) {
            scene.sendPointerEvent(type, p, scrollDelta = scroll, timeMillis = t, button = if (type == PointerEventType.Press || type == PointerEventType.Release) PointerButton.Primary else null,
                buttons = PointerButtons(isPrimaryPressed = down))
        }
        suspend fun click(p: Offset) {
            at(PointerEventType.Move, p); t += 10
            at(PointerEventType.Press, p, true); t += 40; settle(20)
            at(PointerEventType.Release, p); t += 40; settle(120)
        }
        suspend fun key(k: Key, ctrl: Boolean = false) {
            scene.sendKeyEvent(KeyEvent(k, KeyEventType.KeyDown, isCtrlPressed = ctrl))
            scene.sendKeyEvent(KeyEvent(k, KeyEventType.KeyUp, isCtrlPressed = ctrl))
        }
        /** The folder's own area: below the tab strip and the folder's bar, right of the side list, above the chips. */
        fun body(name: String? = null): IntArray {
            val img = scene.render(System.nanoTime())
            if (name != null) File("build/tabskept").apply { mkdirs() }.resolve("$name.png").writeBytes(img.encodeToData()!!.bytes)
            val bmp = org.jetbrains.skia.Bitmap.makeFromImage(img)
            val out = IntArray((bmp.width - X0) * (Y1 - Y0)); var n = 0
            for (y in Y0 until Y1) for (x in X0 until bmp.width) out[n++] = bmp.getColor(x, y)
            img.close(); return out
        }
        companion object { const val X0 = 300; const val Y0 = 160; const val Y1 = 640 }
    }

    private fun run(lib: DesktopLibrary, start: Loc?, block: suspend Rig.() -> Unit) = runBlocking(Dispatchers.Swing) {
        val scene = ImageComposeScene(1200, 800, Density(1f), coroutineContext = Dispatchers.Swing) {
            com.eumeter.look.EuFamily(true) { Surface(color = MaterialTheme.colorScheme.background) { FilesManager(lib, start = start) } }
        }
        try { Rig(scene).block() } finally { scene.close() }
    }

    @Test fun `a tab switched away from and back keeps its scroll and selection, and a restart its scroll`() {
        val home = Files.createTempDirectory("eufiles-tabs").toFile()
        val before = System.getProperty("user.home")
        System.setProperty("user.home", home.absolutePath)
        try {
            val big = File(home, "Big").apply { mkdirs() }
            repeat(300) { i -> File(big, "file %03d.txt".format(i)).writeText("hello $i") }
            // TWO CLICKS OPEN (a computer's other way): the one click below only chooses — nothing is ever handed to the desktop's apps
            val cfg = DeskConfig(File(home, "cfg.properties")).apply { eumeterFolder = File(home, "nowhere").apply { mkdirs() }.absolutePath
                setPref("click.files", "2"); setPref("click.folders", "2") }
            val lib = DesktopLibrary(CoroutineScope(Dispatchers.Swing + SupervisorJob()), cfg)
            val away = Offset(100f, 600f)  // the side list's empty space: no row is hovered in any picture
            lateinit var scrolled: IntArray
            run(lib, Loc("fs", big.absolutePath)) {
                settle(2_500)
                val top = body("0-top")
                repeat(10) { at(PointerEventType.Move, Offset(700f, 400f)); at(PointerEventType.Scroll, Offset(700f, 400f), scroll = Offset(0f, 4f)); settle(40) }
                at(PointerEventType.Move, away); settle(800)
                scrolled = body("1-scrolled")
                assertTrue("the folder did not scroll (the control)", !top.contentEquals(scrolled))
                click(Offset(700f, 400f)); at(PointerEventType.Move, away); settle(600)
                val chosen = body("2-chosen")
                assertTrue("the row was not chosen (the control)", !scrolled.contentEquals(chosen))
                key(Key.T, ctrl = true); settle(1_000)
                body("3-other-tab")
                key(Key.Tab, ctrl = true)
                // THE FIRST FRAME BACK is already the tab as it was left
                val first = body("4-first-frame-back")
                settle(1_000)
                val back = body("5-back")
                assertTrue("the tab came back changed: " + chosen.indices.count { chosen[it] != back[it] } + " pixels", chosen.contentEquals(back))
                assertTrue("the tab's first frame back was not as left: " + chosen.indices.count { chosen[it] != first[it] } + " pixels", chosen.contentEquals(first))
                // the choice put away (Escape), so what is compared after the restart is the scroll alone
                key(Key.Escape); at(PointerEventType.Move, away); settle(600)
                assertTrue("Escape did not leave the tab as scrolled", scrolled.contentEquals(body("6-unchosen")))
            }
            println("kept: " + lib.pref("tabs"))
            // THE WINDOW MADE AGAIN while eufiles runs (its bar changed): its tabs are still there, at their scroll
            lib.windowRemade = true
            run(lib, null) {
                settle(2_500)
                val again = body("7-window-made-again")
                assertTrue("the window made again brought the tab back elsewhere: " + scrolled.indices.count { scrolled[it] != again[it] } + " pixels", scrolled.contentEquals(again))
            }
            // A NEW START (Jim, 2026-12-21: "tabs dont need to be remembered thru closing and reopening"): eufiles' home, one tab
            fun fresh() = DesktopLibrary(CoroutineScope(Dispatchers.Swing + SupervisorJob()), DeskConfig(File(home, "cfg.properties")))
            cfg.flush()
            val second = fresh()
            assertTrue("a new start reopens tabs without being asked to", !second.reopensTabs)
            run(second, null) {
                settle(2_500)
                assertTrue("a new start opened last time's folder", !scrolled.contentEquals(body("8-new-start")))
            }
            // ...and on the folder it was asked for, alone
            val third = fresh()
            run(third, Loc("fs", File(home, "Big").absolutePath)) {
                settle(2_500)
                assertTrue("a new start on a folder did not open it", !scrolled.contentEquals(body("9-new-start-on-a-folder")))
                assertTrue("a new start on a folder kept last time's tabs beside it: " + third.pref("tabs"), third.pref("tabs").orEmpty().let { "Big" in it && "],[" !in it })
            }
            // WHERE THE PERSON TURNED IT ON (Settings › Reopen last time's tabs), they come back as before
            third.setPref("tabs.reopen", "1")
            assertTrue(third.reopensTabs)
        } finally { System.setProperty("user.home", before) }
    }
}
