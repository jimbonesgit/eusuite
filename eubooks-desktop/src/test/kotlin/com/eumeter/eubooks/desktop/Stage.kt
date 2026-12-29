package com.eumeter.eubooks.desktop

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asComposeCanvas
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.platform.PlatformContext
import androidx.compose.ui.scene.CanvasLayersComposeScene
import androidx.compose.ui.scene.ComposeSceneContext
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsOwner
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import com.eumeter.eubooks.BooksApp
import com.eumeter.eubooks.LocalHost
import com.eumeter.eubooks.Store
import com.eumeter.look.EuFamily
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import java.nio.file.Files

/**
 * eubooks' whole window with no window under it, in a throwaway library and data folder: pressed by the words on it,
 * clicked, dragged, wheeled and typed at as a hand would, and its picture taken (to EUBOOKS_SHOTS when set). The page
 * itself is a drawing, so what it shows is read from what the store kept: the place, the highlights.
 */
@OptIn(InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
internal class Stage(val w: Int = 720, val h: Int = 1000, val touch: Boolean = false, /** The folder of a window that was closed ([leave]): this one opens on what it left. */ again: File? = null,
                     /** Shown in place of the whole of eubooks: one card of it. */ card: (@androidx.compose.runtime.Composable () -> Unit)? = null, books: (File) -> Unit = {}) {
    val root: File = again ?: Files.createTempDirectory("eubooks-stage").toFile()
    val lib = File(root, "library").apply { mkdirs() }
    val data = File(root, "data").apply { mkdirs() }
    private val shots = System.getenv("EUBOOKS_SHOTS")?.let { File(it).apply { mkdirs() } }
    val backs = DeskBack()
    val host: DeskHost
    val store: Store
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
    val scene: androidx.compose.ui.scene.ComposeScene

    /**
     * The window's own thread, as in the app: what a worker or a clock hands over is run when a frame is drawn, on the
     * thread the test runs on. (It ran there and then on the clock's thread, and once in many runs that thread and the one
     * drawing a frame waited for each other for ever.)
     */
    private val owner = Thread.currentThread(); private val handed = java.util.concurrent.ConcurrentLinkedQueue<Runnable>()
    private val window = object : kotlinx.coroutines.CoroutineDispatcher() {
        override fun isDispatchNeeded(context: kotlin.coroutines.CoroutineContext) = Thread.currentThread() !== owner
        override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) { handed += block }
    }

    init {
        System.setProperty("eubooks.library", lib.path)
        System.setProperty("eubooks.data", data.path)
        books(lib)
        // no program of this computer is ever run by a test: none is found unless a test puts its own in
        host = DeskHost(backs).apply { programs = { false }; start = { } }
        store = Store(host, "test").apply { chooseCarrying(false) }
        scene = CanvasLayersComposeScene(Density(1f), size = IntSize(w, h), coroutineContext = window,
            composeSceneContext = object : ComposeSceneContext { override val platformContext: PlatformContext get() = ctx })
        scene.setContent { CompositionLocalProvider(LocalHost provides host) { EuFamily(true) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { if (card != null) card() else BooksApp(store) } } } }
    }

    private fun draw() { var n = handed.size; while (n-- > 0) handed.poll()?.run(); surface.canvas.clear(0); scene.render(surface.canvas.asComposeCanvas(), t * 1_000_000) }
    /** Frames drawn, each a real moment long: what waits on the clock (a double click's time, a fade) passes. */
    fun pump(n: Int = 30) = repeat(n) { draw(); Thread.sleep(12); t += 16 }
    /** How long [act] and the frame that shows what it did take, in thousandths of a second: what a press costs the person. No waiting is counted. */
    fun cost(act: () -> Unit): Long { val t0 = System.nanoTime(); act(); draw(); t += 16; return (System.nanoTime() - t0) / 1_000_000 }
    /** A press and its release at a point, with nothing drawn between: for [cost]. */
    fun tap(x: Float, y: Float) { if (!touch) send(PointerEventType.Move, x, y); send(PointerEventType.Press, x, y, true); send(PointerEventType.Release, x, y, false) }
    /** The window's picture now, as bytes: two of them tell whether anything on it moved. */
    fun picture(): ByteArray { pump(2); return org.jetbrains.skia.Bitmap.makeFromImage(surface.makeImageSnapshot()).readPixels()!! }
    fun shot(name: String) { pump(4); val i = surface.makeImageSnapshot(); shots?.let { File(it, "$name.png").writeBytes(i.encodeToData(EncodedImageFormat.PNG)!!.bytes) } }

    private val kind get() = if (touch) PointerType.Touch else PointerType.Mouse
    fun send(e: PointerEventType, x: Float, y: Float, down: Boolean = false, shift: Boolean = false) =
        scene.sendPointerEvent(e, Offset(x, y), type = kind, buttons = if (touch) null else PointerButtons(isPrimaryPressed = down), keyboardModifiers = PointerKeyboardModifiers(isShiftPressed = shift))
    /** One click (a tap with [touch]); [wait]: frames after it, enough by default for a click on words to be known as single. */
    fun click(x: Float, y: Float, wait: Int = 40, shift: Boolean = false) {
        if (!touch) send(PointerEventType.Move, x, y, shift = shift)
        send(PointerEventType.Press, x, y, true, shift); pump(2); send(PointerEventType.Release, x, y, false, shift); pump(wait)
    }
    fun clicks(n: Int, x: Float, y: Float) { repeat(n) { if (!touch) send(PointerEventType.Move, x, y); send(PointerEventType.Press, x, y, true); pump(1); send(PointerEventType.Release, x, y, false); pump(2) }; pump(40) }
    fun drag(x: Float, y: Float, x2: Float, y2: Float, hold: Int = 0, steps: Int = 12) {
        if (!touch) send(PointerEventType.Move, x, y)
        send(PointerEventType.Press, x, y, true); pump(hold.coerceAtLeast(1))
        for (i in 1..steps) { send(PointerEventType.Move, x + (x2 - x) * i / steps, y + (y2 - y) * i / steps, true); pump(1) }
        send(PointerEventType.Release, x2, y2, false); pump(50)
    }
    /** The pointer moved with no button held. */
    fun move(x: Float, y: Float) { send(PointerEventType.Move, x, y); pump(6) }
    /** One push of the wheel as a touchpad gives it: [n] events a few thousandths apart, [dy] > 0 downward. */
    private var wheelAt = 100_000L
    fun wheel(dy: Float, n: Int = 1, still: Long = 600) {
        wheelAt += still
        repeat(n) { scene.sendPointerEvent(PointerEventType.Scroll, Offset(w / 2f, h / 2f), scrollDelta = Offset(0f, dy), timeMillis = wheelAt, type = PointerType.Mouse); wheelAt += 9; pump(1) }
        pump(50)
    }
    fun key(k: Key, ctrl: Boolean = false, shift: Boolean = false, alt: Boolean = false, wait: Int = 50) {
        val down = KeyEvent(k, KeyEventType.KeyDown, isCtrlPressed = ctrl, isShiftPressed = shift, isAltPressed = alt)
        // the window hands every key to the family's Back first, as Main.kt does
        sendKey(down)
        scene.sendKeyEvent(KeyEvent(k, KeyEventType.KeyUp, isCtrlPressed = ctrl, isShiftPressed = shift, isAltPressed = alt)); pump(wait)
    }
    /** A key as the window gives it (Main.kt): told to the keeper of early keys, then Back's, then the page's; one nothing took is told again. */
    private fun sendKey(e: KeyEvent) { host.early.before(e); if (!backs.key(e) && !scene.sendKeyEvent(e)) host.early.free(e) }
    /** Words typed into whatever has the keyboard; [between]: frames from one key to the next (0: faster than the window draws). */
    private val keySource = object : java.awt.Component() {}
    private val toCompose = Class.forName("androidx.compose.ui.input.key.KeyEvent_desktopKt").getMethod("toComposeEvent", java.awt.event.KeyEvent::class.java)
    private fun awt(id: Int, code: Int, ch: Char) = KeyEvent(toCompose.invoke(null, java.awt.event.KeyEvent(keySource, id, System.currentTimeMillis(), 0, code, ch))!!)
    fun type(words: String, between: Int = 1, after: Int = 20) {
        for (ch in words) { val code = java.awt.event.KeyEvent.getExtendedKeyCodeForChar(ch.code)
            sendKey(awt(java.awt.event.KeyEvent.KEY_PRESSED, code, ch))
            scene.sendKeyEvent(awt(java.awt.event.KeyEvent.KEY_TYPED, java.awt.event.KeyEvent.VK_UNDEFINED, ch))
            scene.sendKeyEvent(awt(java.awt.event.KeyEvent.KEY_RELEASED, code, ch)); pump(between) }
        pump(after)
    }
    /** The mouse's right button. */
    fun rightClick(x: Float, y: Float) {
        scene.sendPointerEvent(PointerEventType.Move, Offset(x, y), type = PointerType.Mouse)
        scene.sendPointerEvent(PointerEventType.Press, Offset(x, y), type = PointerType.Mouse, buttons = PointerButtons(isSecondaryPressed = true), button = androidx.compose.ui.input.pointer.PointerButton.Secondary)
        scene.sendPointerEvent(PointerEventType.Release, Offset(x, y), type = PointerType.Mouse, buttons = PointerButtons(), button = androidx.compose.ui.input.pointer.PointerButton.Secondary); pump(20)
    }
    /** A key held down: it repeats, faster than a page can turn. */
    fun hold(k: Key, times: Int) { repeat(times) { scene.sendKeyEvent(KeyEvent(k, KeyEventType.KeyDown)); pump(2) }; scene.sendKeyEvent(KeyEvent(k, KeyEventType.KeyUp)); pump(60) }

    /** Everything written on the screen (and what its pictures are called), with where it stands. */
    fun words(): List<Pair<String, Rect>> {
        val out = ArrayList<Pair<String, Rect>>()
        fun go(n: SemanticsNode) {
            for (x in n.config.getOrElse(SemanticsProperties.Text) { emptyList() }) out += x.text to n.boundsInRoot
            for (x in n.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() }) out += x to n.boundsInRoot
            n.config.getOrNull(SemanticsProperties.EditableText)?.let { if (it.text.isNotEmpty()) out += it.text to n.boundsInRoot }   // what stands typed in a field
            n.children.forEach(::go)
        }
        for (o in owners.toList()) go(o.unmergedRootSemanticsNode)
        return out
    }
    /** Where everything that carries [tag] stands: what is drawn without words (a mark on a cover). */
    fun tagged(tag: String): List<Rect> {
        val out = ArrayList<Rect>()
        fun go(n: SemanticsNode) { if (n.config.getOrNull(SemanticsProperties.TestTag) == tag) out += n.boundsInRoot; n.children.forEach(::go) }
        for (o in owners.toList()) go(o.unmergedRootSemanticsNode)
        return out
    }
    fun has(word: String) = words().any { it.first == word }
    fun hasPart(part: String) = words().any { it.first.contains(part) }
    fun at(word: String, n: Int = 0): Offset = words().filter { it.first == word }.let { l -> (l.getOrNull(n) ?: throw AssertionError("“$word” is not on the screen: ${words().map { it.first }}")).second.center }
    fun press(word: String, n: Int = 0) { val o = at(word, n); click(o.x, o.y) }
    /** Waits (in frames) until [what] holds. */
    fun until(what: String, frames: Int = 400, test: () -> Boolean) { var i = 0; while (!test()) { if (i++ > frames) throw AssertionError("never: $what. On the screen: ${words().map { it.first }}"); pump(1) } }

    /** The window is closed, as Main.kt closes it ([kept]), or eubooks is killed there and then; what it wrote stays for the next one. */
    fun leave(kept: Boolean = true): File { if (kept) store.keepAll(); runCatching { scene.close() }; return root }
    fun close() { runCatching { scene.close() }; root.deleteRecursively() }
    fun <T> use(body: Stage.() -> T): T = try { body() } finally { close() }
}

/** Made-up books for the tests: plain sentences, nothing of anyone's. */
internal object Made {
    fun epub(f: File, title: String = "A Sample", author: String? = "Nobody", chapters: Int = 4, paragraphs: Int = 30, rtl: Boolean = false, meta: String = "", ncxTitle: String? = null,
             /** A chapter's whole body in place of its paragraphs (a table, a list), by the chapter's number. */ body: ((Int) -> String?)? = null,
             text: (Int, Int) -> String = { c, p -> "Paragraph $p of chapter $c: the river ran on past the stone, and the light in the window stayed until morning, when the letter came at last and was read aloud in the garden." }) {
        java.util.zip.ZipOutputStream(f.outputStream()).use { z ->
            fun put(n: String, s: String) { z.putNextEntry(java.util.zip.ZipEntry(n)); z.write(s.toByteArray()); z.closeEntry() }
            put("mimetype", "application/epub+zip")
            put("META-INF/container.xml", """<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="c.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""")
            val chs = (1..chapters).map { c -> "ch$c.xhtml" }
            put("c.opf", """<?xml version="1.0"?><package xmlns="http://www.idpf.org/2007/opf" version="2.0"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>$title</dc:title>${author?.let { "<dc:creator>$it</dc:creator>" }.orEmpty()}$meta</metadata><manifest>""" +
                (if (ncxTitle != null) """<item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>""" else "") +
                chs.joinToString("") { """<item id="$it" href="$it" media-type="application/xhtml+xml"/>""" } + "</manifest><spine${if (ncxTitle != null) """ toc="ncx"""" else ""}${if (rtl) """ page-progression-direction="rtl"""" else ""}>" +
                chs.joinToString("") { """<itemref idref="$it"/>""" } + "</spine></package>")
            if (ncxTitle != null) put("toc.ncx", """<?xml version="1.0"?><ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1"><head/><docTitle><text>$ncxTitle</text></docTitle><navMap>""" +
                chs.mapIndexed { i, n -> """<navPoint id="n$i" playOrder="${i + 1}"><navLabel><text>Chapter ${i + 1}</text></navLabel><content src="$n"/></navPoint>""" }.joinToString("") + "</navMap></ncx>")
            for ((i, n) in chs.withIndex()) put(n, """<?xml version="1.0"?><html xmlns="http://www.w3.org/1999/xhtml"><body><h1>Chapter ${i + 1}</h1>""" +
                (body?.invoke(i + 1) ?: (1..paragraphs).joinToString("") { p -> "<p>${text(i + 1, p)}</p>" }) + "</body></html>")
        }
    }
}
