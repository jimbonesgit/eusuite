package com.eumeter.eufiles.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import androidx.compose.ui.graphics.asComposeCanvas
import androidx.compose.ui.platform.PlatformContext
import androidx.compose.ui.scene.CanvasLayersComposeScene
import androidx.compose.ui.scene.ComposeScene
import androidx.compose.ui.scene.ComposeSceneContext
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsOwner
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import com.eumeter.ui.filesmanager.FilesManager
import com.eumeter.ui.filesmanager.Loc
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.swing.Swing
import java.io.File
import java.nio.file.Files

/**
 * EUFILES ON A STAGE, for tests: the real screens over a made-up home in a temporary folder (its own trash, its own
 * settings), drawn off screen and driven with real pointer and key events. What is on the screen is found by its words.
 */
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
internal class Stage(val scene: ComposeScene, private val seen: Seen, size: IntSize, val lib: DesktopLibrary, val home: File,
                     /** The files that were opened, in order (nothing is started). */
                     val opened: List<String>) {
    private var t = 1_000L
    private val surface = org.jetbrains.skia.Surface.makeRasterN32Premul(size.width, size.height)

    /** What the scene tells the window it is in: what can be read on it (a menu and a dialog have trees of their own), the pointer's shape. */
    class Seen(private val plain: PlatformContext = PlatformContext.Empty, size: IntSize = IntSize.Zero) : PlatformContext by plain {
        // (the window's size: a dialog is centred in it)
        override val windowInfo = object : androidx.compose.ui.platform.WindowInfo { override val isWindowFocused = true; override val containerSize = size }
        val owners = LinkedHashSet<SemanticsOwner>()
        var pointer: androidx.compose.ui.input.pointer.PointerIcon? = null
        override val semanticsOwnerListener = object : PlatformContext.SemanticsOwnerListener {
            override fun onSemanticsOwnerAppended(semanticsOwner: SemanticsOwner) { owners += semanticsOwner }
            override fun onSemanticsOwnerRemoved(semanticsOwner: SemanticsOwner) { owners -= semanticsOwner }
            override fun onSemanticsChange(semanticsOwner: SemanticsOwner) {}
            override fun onLayoutChange(semanticsOwner: SemanticsOwner, semanticsNodeId: Int) {}
        }
        override fun setPointerIcon(pointerIcon: androidx.compose.ui.input.pointer.PointerIcon) { pointer = pointerIcon }
    }
    val pointer get() = seen.pointer
    private fun draw() { surface.canvas.clear(0xFF000000.toInt()); scene.render(surface.canvas.asComposeCanvas(), System.nanoTime()) }

    suspend fun settle(ms: Long = 300) { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { draw(); delay(8) } }
    /** Waits until [ok], up to a few seconds: the file work runs on threads of its own. */
    suspend fun until(what: String, ms: Long = 8_000, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!ok()) { if (System.currentTimeMillis() > end) throw AssertionError("never: $what. On the screen: " + words()); settle(40) }
        settle(40)
    }

    private fun nodes(): List<SemanticsNode> = seen.owners.toList().flatMap { r ->
        val l = ArrayList<SemanticsNode>(); fun go(n: SemanticsNode) { l += n; n.children.forEach(::go) }
        go(r.unmergedRootSemanticsNode); l }
    private fun SemanticsNode.words(): List<String> = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
        config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
    fun words(): List<String> = nodes().flatMap { it.words() }
    /** Where the [nth] thing that reads exactly [text] is; null when it isn't on the screen. */
    fun find(text: String, nth: Int = 0): Rect? = nodes().filter { text in it.words() && it.boundsInRoot.width > 0 }.getOrNull(nth)?.boundsInRoot
    fun place(text: String, nth: Int = 0): Rect = find(text, nth) ?: throw AssertionError("“$text” isn't on the screen: ${words()}")
    fun shows(text: String) = find(text) != null

    fun at(type: PointerEventType, p: Offset, button: PointerButton? = null, down: Boolean = false, mods: PointerKeyboardModifiers = PointerKeyboardModifiers()) {
        scene.sendPointerEvent(type, p, timeMillis = t, button = button, keyboardModifiers = mods,
            buttons = PointerButtons(isPrimaryPressed = down && button != PointerButton.Secondary, isSecondaryPressed = down && button == PointerButton.Secondary))
        t += 15
    }
    suspend fun move(p: Offset) { at(PointerEventType.Move, p); settle(40) }
    suspend fun click(p: Offset, ctrl: Boolean = false, shift: Boolean = false, button: PointerButton = PointerButton.Primary,
                      /** At once after the last click: the second half of a double click. */
                      soon: Boolean = false) {
        if (!soon) settle(450)
        val mods = PointerKeyboardModifiers(isCtrlPressed = ctrl, isShiftPressed = shift)
        // far enough in time from the last one that two clicks are never taken for a double
        t += 1_000; at(PointerEventType.Move, p, mods = mods); settle(20)
        at(PointerEventType.Press, p, button, true, mods); settle(20); at(PointerEventType.Release, p, button, false, mods); settle(150)
    }
    /** (looked for once what was clicked before has opened and stands still: a menu grows into its place) */
    suspend fun click(text: String, nth: Int = 0) { settle(450); click(place(text, nth).center, soon = true) }
    /** Press at [from], move in steps to [to], and let go unless [hold]. */
    suspend fun drag(from: Offset, to: Offset, hold: Boolean = false) {
        t += 1_000; at(PointerEventType.Move, from); settle(40)
        at(PointerEventType.Press, from, PointerButton.Primary, true); settle(20)
        val n = 20
        for (i in 1..n) { at(PointerEventType.Move, from + (to - from) * (i / n.toFloat()), null, true); settle(10) }
        if (!hold) { at(PointerEventType.Release, to, PointerButton.Primary); settle(250) }
    }
    suspend fun key(k: Key, ctrl: Boolean = false, shift: Boolean = false) {
        scene.sendKeyEvent(KeyEvent(k, KeyEventType.KeyDown, isCtrlPressed = ctrl, isShiftPressed = shift))
        scene.sendKeyEvent(KeyEvent(k, KeyEventType.KeyUp, isCtrlPressed = ctrl, isShiftPressed = shift)); settle(120)
    }
    /** [text] written in the field that has the cursor (the first one on the screen). */
    suspend fun write(text: String) {
        val field = nodes().firstOrNull { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.SetText) != null } ?: throw AssertionError("no field: ${words()}")
        field.config[androidx.compose.ui.semantics.SemanticsActions.SetText].action!!.invoke(androidx.compose.ui.text.AnnotatedString(text)); settle(200)
    }
    /** Does a field have the keys, so that what is typed now goes into it? */
    fun typing(): Boolean = nodes().any { it.config.getOrNull(SemanticsProperties.EditableText) != null && it.config.getOrNull(SemanticsProperties.Focused) == true }
    /** What is picked in the field that has the cursor: from where to where. */
    fun selection(): Pair<Int, Int>? = nodes().firstNotNullOfOrNull { it.config.getOrNull(SemanticsProperties.TextSelectionRange) }?.let { it.min to it.max }
    /** How many of [r]'s pixels are not the colour of its middle: more than a few means something is drawn round it (a circle's line). */
    fun ink(r: Rect): Int {
        draw(); val bmp = org.jetbrains.skia.Bitmap.makeFromImage(surface.makeImageSnapshot())
        val mid = bmp.getColor(r.center.x.toInt(), r.center.y.toInt()); var n = 0
        for (y in r.top.toInt() until r.bottom.toInt()) for (x in r.left.toInt() until r.right.toInt()) if (bmp.getColor(x, y) != mid) n++
        return n
    }
    /** A picture of it, for looking at by hand: only where EUFILES_SHOTS names a folder. */
    fun shot(name: String) { val d = System.getenv("EUFILES_SHOTS") ?: return
        draw(); surface.makeImageSnapshot().use { im -> File(d, "$name.png").writeBytes(im.encodeToData()!!.bytes) } }

    companion object {
        /** [set]: the made-up home's files; [open]: the folder to start in, from the home folder. */
        fun play(open: String?, w: Int = 1200, h: Int = 800, prefs: Map<String, String> = emptyMap(), density: Float = 1f, set: (File) -> Unit,
                 /** What the screens are given in place of the library itself (PickModeTest: the chooser's). */
                 host: (DesktopLibrary) -> com.eumeter.ui.filesmanager.FilesHost = { it },
                 /** The desktop's clipboard: one of the test's own, never the real one. None: the window keeps what is copied, as on a phone. */
                 board: java.awt.datatransfer.Clipboard? = null,
                 /** The size the window has at first, and after how many pictures it takes its own. */
                 grows: Pair<IntSize, Int>? = null,
                 /** What the window draws beside the screens (Main's "Open with…" menu: OpenWithTest). */
                 beside: @androidx.compose.runtime.Composable (DesktopLibrary) -> Unit = {}, act: suspend Stage.() -> Unit) {
            val home = Files.createTempDirectory("eufiles-stage").toFile()
            val before = System.getProperty("user.home")
            System.setProperty("user.home", home.absolutePath)
            try {
                set(home)
                val cfg = DeskConfig(File(home, ".config/eufiles/desktop.properties")).apply {
                    eumeterFolder = File(home, ".nowhere").apply { mkdirs() }.absolutePath; prefs.forEach { (k, v) -> setPref(k, v) } }
                runBlocking(Dispatchers.Swing) {
                    val job = SupervisorJob()
                    val opened = java.util.concurrent.CopyOnWriteArrayList<String>()
                    val lib = DesktopLibrary(CoroutineScope(Dispatchers.Swing + job), cfg, opener = { f -> opened += f.name }, board = board)
                    val seen = Seen(size = IntSize(w, h))
                    val scene = CanvasLayersComposeScene(Density(density), size = grows?.first ?: IntSize(w, h), coroutineContext = Dispatchers.Swing,
                        composeSceneContext = object : ComposeSceneContext { override val platformContext: PlatformContext get() = seen })
                    scene.setContent {
                        com.eumeter.look.EuFamily(true) { Surface(color = MaterialTheme.colorScheme.background) {
                            FilesManager(remember { host(lib) }, start = open?.let { Loc("fs", File(home, it).absolutePath) }) }
                            beside(lib) }
                    }
                    try { Stage(scene, seen, IntSize(w, h), lib, home, opened).apply {
                        grows?.let { (_, after) -> repeat(after) { draw(); delay(2) }; scene.size = IntSize(w, h) }
                        settle(1_000)
                        // the folder is read on a thread of its own: the play starts once what it holds is there
                        // (any one of them: a folder longer than the window shows only its first rows)
                        open?.let { o -> File(home, o).listFiles()?.filter { !it.name.startsWith(".") }?.takeIf { it.isNotEmpty() }?.let { fs -> until("$o is listed") { fs.any { shows(it.name) } } } }
                    }.act() } finally { scene.close(); job.cancel() }
                }
                cfg.flush()
            } finally { System.setProperty("user.home", before); home.deleteRecursively() }
        }
    }
}
