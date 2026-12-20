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
import com.eumeter.eureferences.Style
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
    fun pump(n: Int = 40) = repeat(n) { draw(); Thread.sleep(3); t += 16 }
    fun shot(name: String) { pump(); draw(); val i = surface.makeImageSnapshot(); shots?.let { File(it, "$name.png").writeBytes(i.encodeToData(EncodedImageFormat.PNG)!!.bytes) } }
    fun send(e: PointerEventType, x: Float, y: Float, down: Boolean? = null) = scene.sendPointerEvent(e, Offset(x * k, y * k), type = PointerType.Mouse, buttons = down?.let { androidx.compose.ui.input.pointer.PointerButtons(isPrimaryPressed = it) })
    fun click(x: Float, y: Float) { for (e in listOf(PointerEventType.Move, PointerEventType.Press, PointerEventType.Release)) send(e, x, y); pump() }
    fun drag(x: Float, y: Float, x2: Float, y2: Float, held: (() -> Unit)? = null) { send(PointerEventType.Move, x, y); send(PointerEventType.Press, x, y, true); for (i in 1..12) { send(PointerEventType.Move, x + (x2 - x) * i / 12, y + (y2 - y) * i / 12, true); pump(2) }; held?.invoke(); send(PointerEventType.Release, x2, y2, false); pump() }
    /** Everything written on the screen, with where it stands. */
    fun words(): List<Pair<String, androidx.compose.ui.geometry.Rect>> { val out = ArrayList<Pair<String, androidx.compose.ui.geometry.Rect>>()
        fun go(n: androidx.compose.ui.semantics.SemanticsNode) { val c = n.config; for (x in c.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.Text) { emptyList() }) out += x.text to n.boundsInRoot; for (x in c.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription) { emptyList() }) out += x to n.boundsInRoot; n.children.forEach(::go) }
        for (o in owners.toList()) go(o.unmergedRootSemanticsNode); return out }
    fun at(word: String, n: Int = 0): Offset = words().filter { it.first == word }.let { l -> (l.getOrNull(n) ?: throw AssertionError("“$word” is not there: ${words().map { it.first }}")).second.center / k }
    fun press(word: String, n: Int = 0) { val o = at(word, n); click(o.x, o.y) }
    fun has(word: String) = words().any { it.first == word }
    fun <T> use(body: Screen.() -> T) = try { body() } finally { scene.close() }
}
