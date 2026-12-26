package com.eumeter.eureferences.desktop

import com.eumeter.eureferences.shared.*
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.graphics.asComposeCanvas
import androidx.compose.ui.platform.PlatformContext
import androidx.compose.ui.scene.CanvasLayersComposeScene
import androidx.compose.ui.scene.ComposeSceneContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import com.eumeter.eureferences.WordFile
import com.eumeter.eureferences.ZoteroAnswer
import com.eumeter.eureferences.ZoteroFetch
import com.eumeter.look.EuFamily
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import java.util.concurrent.Executor

/** The whole window with nothing under it: pressed by the words on it, dragged over, and its picture taken. For the tests and the store's pictures. */
@OptIn(InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
internal class Screen(val s: Store, val w: Int, val h: Int, val k: Float = 1f, dark: Boolean = true, val shots: File? = System.getenv("EUREFERENCES_SHOTS")?.let { File(it).apply { mkdirs() } }) {
    val backs = DeskBack(); private var t = 0L
    private val owners = LinkedHashSet<androidx.compose.ui.semantics.SemanticsOwner>()
    private val ctx = object : PlatformContext by PlatformContext.Empty {
        override val windowInfo = object : androidx.compose.ui.platform.WindowInfo { override val isWindowFocused = true; override val containerSize = androidx.compose.ui.unit.IntSize((w * k).toInt(), (h * k).toInt()) }
        override val semanticsOwnerListener = object : PlatformContext.SemanticsOwnerListener {
            override fun onSemanticsOwnerAppended(semanticsOwner: androidx.compose.ui.semantics.SemanticsOwner) { owners += semanticsOwner }
            override fun onSemanticsOwnerRemoved(semanticsOwner: androidx.compose.ui.semantics.SemanticsOwner) { owners -= semanticsOwner }
            override fun onSemanticsChange(semanticsOwner: androidx.compose.ui.semantics.SemanticsOwner) {}
            override fun onLayoutChange(semanticsOwner: androidx.compose.ui.semantics.SemanticsOwner, semanticsNodeId: Int) {}
        }
    }
    private val surface = org.jetbrains.skia.Surface.makeRasterN32Premul((w * k).toInt(), (h * k).toInt())
    val scene = CanvasLayersComposeScene(Density(k), size = androidx.compose.ui.unit.IntSize((w * k).toInt(), (h * k).toInt()), coroutineContext = kotlinx.coroutines.Dispatchers.Unconfined,
        composeSceneContext = object : ComposeSceneContext { override val platformContext: PlatformContext get() = ctx }).apply { setContent { EuFamily(dark) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { ReferencesApp(s, backs) } } } }
    private fun draw() { surface.canvas.clear(0); scene.render(surface.canvas.asComposeCanvas(), t * 1_000_000) }
    /** The phone is turned: the same screen, wide where it was high (never larger than it was made). */
    fun turn(w: Int, h: Int) { scene.size = androidx.compose.ui.unit.IntSize((w * k).toInt(), (h * k).toInt()); pump() }
    fun pump(n: Int = 40) = repeat(n) { draw(); Thread.sleep(3); t += 16 }
    /** One frame and nothing else, for timing: how long the window takes to draw what was just asked of it, in milliseconds. */
    fun frame(): Double { val a = System.nanoTime(); draw(); t += 16; return (System.nanoTime() - a) / 1e6 }
    private val keySource = object : java.awt.Component() {}
    /** A key pressed and let go, as the keyboard sends it ([code] one of java.awt.event.KeyEvent's VK_ values), with Ctrl or Shift held when asked. */
    fun key(code: Int, ctrl: Boolean = false, shift: Boolean = false) { val k = androidx.compose.ui.input.key.Key(code)
        // (as the program's window does: what nothing on the screen took is the window's own key)
        for (t in listOf(androidx.compose.ui.input.key.KeyEventType.KeyDown, androidx.compose.ui.input.key.KeyEventType.KeyUp)) { val e = androidx.compose.ui.input.key.KeyEvent(k, t, isCtrlPressed = ctrl, isShiftPressed = shift); if (!scene.sendKeyEvent(e)) com.eumeter.eureferences.shared.windowKey(s, e) } }
    /** Letters typed, as the keyboard sends them. */
    fun type(text: String) { for (ch in text) { val k = androidx.compose.ui.input.key.Key(java.awt.event.KeyEvent.getExtendedKeyCodeForChar(ch.code))
        scene.sendKeyEvent(androidx.compose.ui.input.key.KeyEvent(k, androidx.compose.ui.input.key.KeyEventType.KeyDown, codePoint = ch.code))
        // (a text field takes a letter from the keyboard's own "typed" event, which follows the key going down)
        scene.sendKeyEvent(androidx.compose.ui.input.key.KeyEvent(androidx.compose.ui.input.key.Key.Unknown, androidx.compose.ui.input.key.KeyEventType.Unknown, codePoint = ch.code,
            nativeEvent = java.awt.event.KeyEvent(keySource, java.awt.event.KeyEvent.KEY_TYPED, System.currentTimeMillis(), 0, java.awt.event.KeyEvent.VK_UNDEFINED, ch)))
        scene.sendKeyEvent(androidx.compose.ui.input.key.KeyEvent(k, androidx.compose.ui.input.key.KeyEventType.KeyUp, codePoint = ch.code)) } }
    fun wheel(x: Float, y: Float, by: Float) = scene.sendPointerEvent(PointerEventType.Scroll, Offset(x * k, y * k), scrollDelta = Offset(0f, by), type = PointerType.Mouse)
    fun shot(name: String) { pump(); draw(); val i = surface.makeImageSnapshot(); shots?.let { File(it, "$name.png").writeBytes(i.encodeToData(EncodedImageFormat.PNG)!!.bytes) } }
    fun send(e: PointerEventType, x: Float, y: Float, down: Boolean? = null, ctrl: Boolean = false) = scene.sendPointerEvent(e, Offset(x * k, y * k), type = PointerType.Mouse, buttons = down?.let { androidx.compose.ui.input.pointer.PointerButtons(isPrimaryPressed = it) },
        keyboardModifiers = if (ctrl) androidx.compose.ui.input.pointer.PointerKeyboardModifiers(isCtrlPressed = true) else null)
    /** The right button pressed and let go. */
    fun right(x: Float, y: Float) { send(PointerEventType.Move, x, y)
        scene.sendPointerEvent(PointerEventType.Press, Offset(x * k, y * k), type = PointerType.Mouse, buttons = androidx.compose.ui.input.pointer.PointerButtons(isSecondaryPressed = true), button = androidx.compose.ui.input.pointer.PointerButton.Secondary)
        scene.sendPointerEvent(PointerEventType.Release, Offset(x * k, y * k), type = PointerType.Mouse, buttons = androidx.compose.ui.input.pointer.PointerButtons(), button = androidx.compose.ui.input.pointer.PointerButton.Secondary); pump() }
    fun click(x: Float, y: Float) { for (e in listOf(PointerEventType.Move, PointerEventType.Press, PointerEventType.Release)) send(e, x, y); pump() }
    fun drag(x: Float, y: Float, x2: Float, y2: Float, held: (() -> Unit)? = null) { send(PointerEventType.Move, x, y); send(PointerEventType.Press, x, y, true); for (i in 1..12) { send(PointerEventType.Move, x + (x2 - x) * i / 12, y + (y2 - y) * i / 12, true); pump(2) }; held?.invoke(); send(PointerEventType.Release, x2, y2, false); pump() }
    /** Everything written on the screen, with where it stands. */
    fun words(): List<Pair<String, androidx.compose.ui.geometry.Rect>> { val out = ArrayList<Pair<String, androidx.compose.ui.geometry.Rect>>()
        fun go(n: androidx.compose.ui.semantics.SemanticsNode) { val c = n.config; for (x in c.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.Text) { emptyList() }) out += x.text to n.boundsInRoot; for (x in c.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription) { emptyList() }) out += x to n.boundsInRoot; n.children.forEach(::go) }
        for (o in owners.toList()) go(o.unmergedRootSemanticsNode); return out }
    fun at(word: String, n: Int = 0): Offset = words().filter { it.first == word }.let { l -> (l.getOrNull(n) ?: throw AssertionError("“$word” is not there: ${words().map { it.first }}")).second.center / k }
    fun press(word: String, n: Int = 0) { val o = at(word, n); click(o.x, o.y) }
    fun has(word: String) = words().any { it.first == word }
    /** What has the keyboard: the words on it (and in it) and where it stands; the innermost such thing, null when nothing has it. */
    fun focused(): Pair<String, androidx.compose.ui.geometry.Rect>? { var out: Pair<String, androidx.compose.ui.geometry.Rect>? = null
        fun text(n: androidx.compose.ui.semantics.SemanticsNode, to: ArrayList<String>) { val c = n.config; for (x in c.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.Text) { emptyList() }) to += x.text; for (x in c.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription) { emptyList() }) to += x; n.children.forEach { text(it, to) } }
        fun go(n: androidx.compose.ui.semantics.SemanticsNode) { if (n.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.Focused) { false }) { val b = n.boundsInRoot; if (out == null || b.width * b.height <= out!!.second.width * out!!.second.height) out = ArrayList<String>().also { text(n, it) }.joinToString(" ") to b }; n.children.forEach(::go) }
        for (o in owners.toList()) go(o.unmergedRootSemanticsNode); return out }
    /**
     * [body] with this screen, which is closed after it. It runs on the thread Compose itself tells of changes on (the
     * window's own thread in the program): on the test's thread the two met now and then, a press was lost and once
     * each held what the other waited for (2026-12-25, SpeedTest stood still for forty minutes).
     */
    fun <T> use(body: Screen.() -> T): T = try { onWindowThread { body() } } finally { onWindowThread { scene.close() } }
    private fun <T> onWindowThread(f: () -> T): T {
        if (java.awt.EventQueue.isDispatchThread()) return f()
        var out: Result<T>? = null
        java.awt.EventQueue.invokeAndWait { out = runCatching(f) }
        return out!!.getOrThrow()
    }
}
