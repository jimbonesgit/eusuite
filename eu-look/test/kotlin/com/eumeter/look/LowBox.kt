package com.eumeter.look

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asComposeCanvas
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.platform.PlatformContext
import androidx.compose.ui.scene.CanvasLayersComposeScene
import androidx.compose.ui.scene.ComposeSceneContext
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsOwner
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

/**
 * ONE BOX OF AN APP, DRAWN WITH NO WINDOW, on a phone on its side with its keyboard up: the window is the whole phone,
 * 914 by 411, and [LocalEuCovered] says what the keyboard and the bars take of it, so 122 dp are [left] (measured on the
 * emulator, 2026-12-27, where eubooks' Keep and Cancel lay under the keyboard). Android lets a box run on past what is
 * left; a window as low as what is left would squeeze it and hide the fault. For each app's `LowBoxTest`
 * (FAMILY_UI §7): the box is typed into, measured against what is left, and its button pressed.
 *
 * [low] false: the keyboard is down and the box is the ordinary one. [around]: what the app's boxes need round them
 * (its own theme, its locals); the family's dark theme is there already.
 */
@OptIn(InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
class LowBox(low: Boolean = true, val w: Int = 914, val h: Int = 411, around: @Composable (@Composable () -> Unit) -> Unit = { it() }, box: @Composable () -> Unit) : AutoCloseable {
    val left = 122.dp
    /** What the keyboard and the bars cover; null: nothing, the phone's whole height is the box's. */
    val covered = mutableStateOf<Dp?>(if (low) h.dp - left else null)
    private var t = 0L
    private val owners = LinkedHashSet<SemanticsOwner>()
    private val ctx = object : PlatformContext by PlatformContext.Empty {
        override val windowInfo = object : androidx.compose.ui.platform.WindowInfo { override val isWindowFocused = true; override val containerSize = IntSize(w, h) }
        override val semanticsOwnerListener = object : PlatformContext.SemanticsOwnerListener {
            override fun onSemanticsOwnerAppended(semanticsOwner: SemanticsOwner) { owners += semanticsOwner }
            override fun onSemanticsOwnerRemoved(semanticsOwner: SemanticsOwner) { owners -= semanticsOwner }
            override fun onSemanticsChange(semanticsOwner: SemanticsOwner) {}
            override fun onLayoutChange(semanticsOwner: SemanticsOwner, semanticsNodeId: Int) {}
        }
    }
    private val surface = org.jetbrains.skia.Surface.makeRasterN32Premul(w, h)
    /** The window draws before the test has it in hand: the box waits for that. */
    private val ready = mutableStateOf(false)
    /**
     * The window's own thread, as in an app: what an effect starts is handed over and run with the next frame, never there
     * and then. (With nothing given the scene runs it there and then: a box's `LaunchedEffect` that asks for the keys for
     * its field then ran before the box had its field, and nothing typed arrived, with the material box as with ours.)
     */
    private val handed = java.util.concurrent.ConcurrentLinkedQueue<Runnable>()
    private val window = object : kotlinx.coroutines.CoroutineDispatcher() { override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) { handed += block } }
    private val scene = CanvasLayersComposeScene(Density(1f), size = IntSize(w, h), coroutineContext = window, composeSceneContext = object : ComposeSceneContext { override val platformContext: PlatformContext get() = ctx })

    init {
        scene.setContent { EuFamily(true) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { around { if (ready.value) CompositionLocalProvider(LocalEuCovered provides covered.value) { box() } } } } }
        pump(4); ready.value = true; pump(30)
    }

    /** Frames drawn, each a real moment long. */
    fun pump(n: Int = 20) = repeat(n) { var k = handed.size; while (k-- > 0) handed.poll()?.run(); surface.canvas.clear(0); scene.render(surface.canvas.asComposeCanvas(), t * 1_000_000); Thread.sleep(4); t += 16 }
    /** The picture, into the folder EU_SHOTS names (nothing is written without it). */
    fun shot(name: String) { pump(4); System.getenv("EU_SHOTS")?.let { java.io.File(it).apply { mkdirs() }.resolve("$name.png").writeBytes(surface.makeImageSnapshot().encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes) } }

    /** Everything written on the screen, what stands typed in a field too, with where it stands. */
    fun words(): List<Pair<String, Rect>> {
        val out = ArrayList<Pair<String, Rect>>()
        fun go(n: SemanticsNode) {
            for (x in n.config.getOrElse(SemanticsProperties.Text) { emptyList() }) out += x.text to n.boundsInRoot
            n.config.getOrNull(SemanticsProperties.EditableText)?.let { if (it.text.isNotEmpty()) out += it.text to n.boundsInRoot }
            n.children.forEach(::go)
        }
        for (o in owners.toList()) go(o.unmergedRootSemanticsNode)
        return out
    }
    fun has(word: String) = words().any { it.first == word }
    fun at(word: String): Rect = words().firstOrNull { it.first == word }?.second ?: throw AssertionError("“$word” is not on the screen: ${words().map { it.first }}")
    fun press(word: String) { val o = at(word).center
        scene.sendPointerEvent(PointerEventType.Move, o, type = PointerType.Mouse); scene.sendPointerEvent(PointerEventType.Press, o, type = PointerType.Mouse, buttons = PointerButtons(isPrimaryPressed = true)); pump(2)
        scene.sendPointerEvent(PointerEventType.Release, o, type = PointerType.Mouse, buttons = PointerButtons()); pump(20) }

    /** The wheel turned over the box, [dy] > 0 downward, until [word] is there in full (a list longer than what is left). */
    fun wheelTo(word: String, dy: Float = 1f) { val o = span().center
        repeat(60) { if (words().any { it.first == word && it.second.height >= 14 }) return; scene.sendPointerEvent(PointerEventType.Scroll, o, scrollDelta = Offset(0f, dy), type = PointerType.Mouse); pump(3) }
        throw AssertionError("“$word” never came into sight: ${words()}") }
    /** The keyboard comes up, or goes. */
    fun keyboard(up: Boolean) { covered.value = if (up) h.dp - left else null; pump(20) }

    private val keySource = object : java.awt.Component() {}
    private val toCompose = Class.forName("androidx.compose.ui.input.key.KeyEvent_desktopKt").getMethod("toComposeEvent", java.awt.event.KeyEvent::class.java)
    private fun awt(id: Int, code: Int, ch: Char) = KeyEvent(toCompose.invoke(null, java.awt.event.KeyEvent(keySource, id, System.currentTimeMillis(), 0, code, ch))!!)
    /** Words typed into whatever has the keyboard. */
    fun type(words: String) {
        for (ch in words) { val code = java.awt.event.KeyEvent.getExtendedKeyCodeForChar(ch.code)
            scene.sendKeyEvent(awt(java.awt.event.KeyEvent.KEY_PRESSED, code, ch)); scene.sendKeyEvent(awt(java.awt.event.KeyEvent.KEY_TYPED, java.awt.event.KeyEvent.VK_UNDEFINED, ch))
            scene.sendKeyEvent(awt(java.awt.event.KeyEvent.KEY_RELEASED, code, ch)); pump(1) }
        pump(20)
    }

    /** How high and how wide all that is shown is, from its first word to its last. */
    fun span(): Rect { val all = words().filter { it.second.height > 0f }; if (all.isEmpty()) throw AssertionError("nothing is on the screen")
        return Rect(all.minOf { it.second.left }, all.minOf { it.second.top }, all.maxOf { it.second.right }, all.maxOf { it.second.bottom }) }

    /** All that is shown is no higher than what the keyboard [left], and each of [whole] (a button, what was typed) is there in full. */
    fun fits(vararg whole: String) {
        val s = span(); if (s.height > left.value) throw AssertionError("${s.height} high, over the ${left.value} that are left: ${words()}")
        for (x in whole) { val r = at(x); if (r.height < 14 || r.width < 14) throw AssertionError("“$x” is not whole: $r") }
    }

    override fun close() { runCatching { scene.close() } }
}
