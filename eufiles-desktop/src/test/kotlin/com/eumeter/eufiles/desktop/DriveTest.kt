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
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import androidx.compose.ui.unit.Density
import com.eumeter.ui.filesmanager.FilesManager
import com.eumeter.ui.filesmanager.Loc
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.swing.Swing
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * eufiles DRIVEN, off screen: the real screens over a throw-away home, clicked and timed, with pictures of what
 * they drew. Not part of an ordinary test run: EUFILES_DRIVE=<a folder to work in> turns it on.
 */
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class DriveTest {
    private val out = System.getenv("EUFILES_DRIVE")?.let(::File)
    private fun say(s: String) { File(out!!, "drive.log").appendText(s + "\n") }

    private fun home(): File {
        val home = File(out!!, "home").apply { mkdirs() }
        val big = File(home, "Big")
        if (!big.exists()) {
            big.mkdirs()
            val jpg = java.io.ByteArrayOutputStream().also { o -> javax.imageio.ImageIO.write(java.awt.image.BufferedImage(1600, 1200, java.awt.image.BufferedImage.TYPE_INT_RGB), "jpg", o) }.toByteArray()
            val kinds = listOf("txt", "md", "pdf", "py", "docx", "zip", "mp3", "unknownkind")
            repeat(4700) { i -> File(big, "file %04d.%s".format(i, if (i % 10 == 0) "jpg" else kinds[i % kinds.size])).let { f -> if (i % 10 == 0) f.writeBytes(jpg) else f.writeText("hello $i") } }
            repeat(300) { i -> File(big, "folder %03d".format(i)).apply { mkdirs() }.let { d -> repeat(20) { File(d, "in $it.txt").createNewFile() } } }
            listOf("Documents", "Downloads", "Pictures", "Music", "Videos", "Desktop").forEach { File(home, it).mkdirs() }
        }
        System.setProperty("user.home", home.absolutePath)
        return home
    }

    class Rig(val scene: ImageComposeScene, val lib: DesktopLibrary) {
        var t = 1_000L
        suspend fun settle(ms: Long = 600) { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { scene.render(System.nanoTime()).close(); delay(8) } }
        fun shot(f: File) { scene.render(System.nanoTime()).use { im -> f.writeBytes(im.encodeToData()!!.bytes) } }
        fun at(type: PointerEventType, p: Offset, button: PointerButton? = null, down: Boolean = false, mods: PointerKeyboardModifiers = PointerKeyboardModifiers(), scroll: Offset = Offset.Zero) {
            scene.sendPointerEvent(type, p, scrollDelta = scroll, timeMillis = t, button = button, keyboardModifiers = mods,
                buttons = PointerButtons(isPrimaryPressed = down && button == PointerButton.Primary, isSecondaryPressed = down && button == PointerButton.Secondary, isTertiaryPressed = down && button == PointerButton.Tertiary))
        }
        suspend fun click(p: Offset, button: PointerButton = PointerButton.Primary, mods: PointerKeyboardModifiers = PointerKeyboardModifiers(), after: Long = 60) {
            at(PointerEventType.Move, p); t += 10
            at(PointerEventType.Press, p, button, true, mods); t += 40; settle(20)
            at(PointerEventType.Release, p, button, false, mods); t += 40; settle(after)
        }
        suspend fun key(k: Key, ctrl: Boolean = false, shift: Boolean = false) {
            scene.sendKeyEvent(KeyEvent(k, KeyEventType.KeyDown, isCtrlPressed = ctrl, isShiftPressed = shift))
            scene.sendKeyEvent(KeyEvent(k, KeyEventType.KeyUp, isCtrlPressed = ctrl, isShiftPressed = shift)); settle(60)
        }
    }

    private fun rig(start: String, w: Int = 1200, h: Int = 800, block: suspend Rig.() -> Unit) {
        val home = home()
        val cfgFile = File(out, "cfg.properties")
        val cfg = DeskConfig(cfgFile).apply { eumeterFolder = File(out, "nowhere").apply { mkdirs() }.absolutePath }
        runBlocking(Dispatchers.Swing) {
            val t0 = System.nanoTime()
            val lib = DesktopLibrary(CoroutineScope(Dispatchers.Swing + SupervisorJob()), cfg)
            val scene = ImageComposeScene(w, h, Density(1f), coroutineContext = Dispatchers.Swing) {
                com.eumeter.look.EuFamily(true) { Surface(color = MaterialTheme.colorScheme.background) { FilesManager(lib, start = if (start.isEmpty()) null else Loc("fs", File(home, start).absolutePath)); OpenWithDialog(lib) } }
            }
            say("library made and scene set: ${(System.nanoTime() - t0) / 1_000_000} ms")
            try { Rig(scene, lib).block() } finally { scene.close() }
        }
    }

    private fun gio(): List<String> = File(out, "gio.log").takeIf { it.exists() }?.readLines().orEmpty().filter { it.startsWith("open") }

    /** The whole of it by hand, with pictures. PATH must start with a folder whose `gio` only writes down what it was asked. */
    @Test fun ui() {
        assumeTrue(out != null && System.getenv("PATH").startsWith(out.path))
        File(out, "drive.log").appendText("\n== ui ${java.time.LocalTime.now()}\n"); File(out, "gio.log").delete(); File(out, "cfg.properties").delete()
        val home = home()
        val docs = File(home, "Docs").apply { deleteRecursively(); mkdirs() }
        File(docs, "A folder/Inner").mkdirs(); File(docs, "A folder/inner.txt").writeText("x"); File(docs, "B folder").mkdirs()
        listOf("alpha.txt", "beta.md", "gamma.pdf").forEach { File(docs, it).writeText("hello") }
        File(home, ".config/gtk-3.0").mkdirs(); File(home, ".config/gtk-3.0/bookmarks").writeText("file://${home}/Docs/B%20folder Bee\nsftp://nas/x\n")
        val row = { n: Int -> Offset(420f, 208f + 32f + n * 56f) }
        rig("Docs") {
            settle(2500); shot(File(out, "ui1.png"))
            at(PointerEventType.Move, row(2)); t += 10; at(PointerEventType.Press, row(2), PointerButton.Primary, true); t += 10
            at(PointerEventType.Move, row(2) + Offset(3f, 1f), PointerButton.Primary, true); t += 10; settle(30); at(PointerEventType.Release, row(2) + Offset(3f, 1f), PointerButton.Primary); settle(500)
            say("a click with a tremble opened: ${gio()}")
            click(row(3)); click(row(3)); settle(500); say("double click on beta: ${gio().drop(1)}")
            click(row(0), after = 120); click(row(0)); settle(600); say("double click on a folder: ${gio().drop(2)}"); shot(File(out, "ui2.png"))
            key(Key.Backspace); settle(600)
            click(row(2), PointerButton.Secondary); settle(500); shot(File(out, "ui3-menu.png"))
            click(row(0), PointerButton.Secondary); settle(500); shot(File(out, "ui4-menu-again.png")); val n = gio().size; click(row(3) - Offset(110f, 0f)); settle(400); shot(File(out, "ui4b.png")); say("a click that puts the menu away opened: ${gio().size - n}"); click(row(0), PointerButton.Secondary); settle(300)
            key(Key.Escape); settle(300)
            click(Offset(700f, 720f), PointerButton.Secondary); settle(500); shot(File(out, "ui5-menu-empty.png")); key(Key.Escape); settle(300)
            click(row(4), PointerButton.Secondary, after = 400); shot(File(out, "ui5b.png")); key(Key.Escape); settle(300)
            click(Offset(120f, 700f), PointerButton.Secondary); settle(400); shot(File(out, "ui5c-side.png")); click(Offset(120f, 760f), after = 400)
            // a column's edge
            val edge = Offset(0f, 0f) + Offset(colX(), colY())
            at(PointerEventType.Move, edge); settle(60); t += 20; at(PointerEventType.Press, edge, PointerButton.Primary, true)
            repeat(10) { t += 10; at(PointerEventType.Move, edge - Offset(8f * (it + 1), 0f), PointerButton.Primary, true); settle(10) }
            shot(File(out, "ui6-dragging.png")); at(PointerEventType.Release, edge - Offset(80f, 0f), PointerButton.Primary); settle(200)
            say("columns: ${lib.pref("list.columns")}")
            at(PointerEventType.Move, row(2)); settle(200); shot(File(out, "ui7-hover.png"))
            lib.openItemWith(com.eumeter.ui.filesmanager.Item(Loc("fs", File(docs, "beta.md").path), "beta.md", false)); settle(1500); shot(File(out, "ui8-openwith.png"))
            say("open with beta.md: ${lib.openWithAsk?.choice?.mime} default ${lib.openWithAsk?.choice?.default?.name} of ${lib.openWithAsk?.choice?.forType?.map { it.name }}"); lib.openWithAsk = null; settle(200)
            key(Key.T, ctrl = true); key(Key.T, ctrl = true); settle(300); click(row(0), PointerButton.Tertiary); settle(400); shot(File(out, "ui9-tabs.png")); say("tabs: ${lib.pref("tabs")}")
            key(Key.W, ctrl = true); settle(200); say("after Ctrl+W: ${lib.pref("tabs")}")
        }
        Thread.sleep(500)
        rig("") { settle(1500); shot(File(out, "ui10-reopened.png")) }
        DeskConfig(File(out, "cfg.properties")).apply { setPref("click.files", "2"); setPref("click.folders", "2"); setPref("tabs", null); flush() }
        File(out, "gio.log").delete()
        rig("Docs") {
            settle(1500)
            click(row(2)); settle(700); say("two-click, one click: ${gio()}"); shot(File(out, "ui11-chosen.png"))
            click(row(2)); click(row(2)); settle(500); say("two-click, double click: ${gio()}")
            click(row(0)); settle(700); shot(File(out, "ui12.png")); click(row(0)); click(row(0)); settle(600); shot(File(out, "ui13-in.png")); say("after folder double click: ${gio()}")
        }
    }
    @Test fun columns() {
        assumeTrue(out != null)
        File(out, "cfg.properties").delete()
        home(); rig("Docs") {
            settle(1500)
            for (x in listOf(694f, 698f, 703f, 930f, 935f)) {
                at(PointerEventType.Move, Offset(x, 190f)); settle(300); shot(File(out, "col-${x.toInt()}.png"))
                at(PointerEventType.Press, Offset(x, 190f), PointerButton.Primary, true)
                repeat(10) { t += 10; at(PointerEventType.Move, Offset(x - 4f * it, 190f), PointerButton.Primary, true); settle(10) }
                shot(File(out, "coldrag-${x.toInt()}.png"))
                at(PointerEventType.Release, Offset(x - 36f, 190f), PointerButton.Primary); t += 900; settle(700)
                say("from $x columns: ${lib.pref("list.columns")}, sort ${lib.pref("browse.sort")}"); lib.setPref("list.columns", null)
            }
        }
    }
    private fun Rig.colX() = 739f - 36f
    private fun Rig.colY() = 190f

    /** Where the UI thread spends its time while [block] runs, by the first frame that names one of [words]. */
    private suspend fun sampled(what: String, block: suspend () -> Unit) {
        val edt = Thread.currentThread(); val hits = HashMap<String, Int>(); var n = 0; var go = true
        val th = Thread { while (go) { val st = edt.stackTrace; n++
            st.map { it.className.substringAfterLast('.').substringBefore('$') + "." + it.methodName }.distinct().forEach { hits.merge(it, 1, Int::plus) }; Thread.sleep(1) } }.apply { isDaemon = true; start() }
        val t = System.nanoTime(); block(); go = false; th.join()
        say("$what: ${(System.nanoTime() - t) / 1_000_000} ms, $n samples\n" + hits.entries.sortedByDescending { it.value }.take(90).joinToString("\n") { "   ${it.value} ${it.key}" })
    }

    @Test fun profile() {
        assumeTrue(System.getenv("EUFILES_PROFILE") != null)
        home()
        rig("Big") {
            settle(3000)
            sampled("blank") { repeat(40) { scene.render(System.nanoTime()).close() } }
            sampled("scroll") { repeat(150) { at(PointerEventType.Scroll, Offset(700f, 500f), scroll = Offset(0f, 6f)); scene.render(System.nanoTime()).close(); delay(1) } }
            sampled("click") { repeat(40) { at(PointerEventType.Press, Offset(500f, 400f), PointerButton.Primary, true, PointerKeyboardModifiers(isCtrlPressed = true)); at(PointerEventType.Release, Offset(500f, 400f), PointerButton.Primary, false, PointerKeyboardModifiers(isCtrlPressed = true)); delay(1); scene.render(System.nanoTime()).close(); t += 500 } }
        }
    }

    @Test fun speed() {
        assumeTrue(out != null)
        File(out, "drive.log").appendText("\n== speed ${java.time.LocalTime.now()}\n")
        home()
        rig("Big") {
            val big = Loc("fs", File(System.getProperty("user.home"), "Big").absolutePath)
            repeat(3) { val t = System.nanoTime(); val n = kotlinx.coroutines.withContext(Dispatchers.IO) { lib.list(big, false).size }; say("list $n: ${(System.nanoTime() - t) / 1_000_000} ms") }
            val t = System.nanoTime(); val end = t + 4_000_000_000L; var worst = 0L; var worstAt = 0L
            while (System.nanoTime() < end) { val a = System.nanoTime(); scene.render(a).close(); val d = System.nanoTime() - a; if (d > worst) { worst = d; worstAt = a - t }; delay(4) }
            say("opening: longest frame ${worst / 1_000_000} ms at ${worstAt / 1_000_000} ms")
            shot(File(out, "big.png"))
            val frames = ArrayList<Long>()
            repeat(120) { at(PointerEventType.Scroll, Offset(700f, 500f), scroll = Offset(0f, 6f)); val a = System.nanoTime(); scene.render(a).close(); frames += (System.nanoTime() - a) / 1000; delay(2) }
            frames.sort(); say("scroll frames us: median ${frames[60]} p95 ${frames[113]} max ${frames.last()}")
            val c = ArrayList<Long>()
            repeat(10) { i -> val a = System.nanoTime(); at(PointerEventType.Press, Offset(500f, 400f), PointerButton.Primary, true, PointerKeyboardModifiers(isCtrlPressed = true)); at(PointerEventType.Release, Offset(500f, 400f), PointerButton.Primary, false, PointerKeyboardModifiers(isCtrlPressed = true)); delay(1); scene.render(System.nanoTime()).close(); c += (System.nanoTime() - a) / 1000; settle(30) }
            c.sort(); say("ctrl-click to drawn us: median ${c[5]} max ${c.last()}")
            val r = System.nanoTime(); repeat(50) { lib.browseRoots }; say("browseRoots x50: ${(System.nanoTime() - r) / 1000} us")
            val s = System.nanoTime(); lib.setPref("bench", "${System.nanoTime()}"); say("setPref: ${(System.nanoTime() - s) / 1000} us")
        }
    }
}
