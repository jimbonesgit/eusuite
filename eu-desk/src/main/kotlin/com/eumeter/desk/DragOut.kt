package com.eumeter.desk

import java.awt.Component
import java.awt.GraphicsDevice
import java.awt.GraphicsEnvironment
import java.awt.RenderingHints
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.awt.datatransfer.UnsupportedFlavorException
import java.awt.dnd.DnDConstants
import java.awt.dnd.DragSource
import java.awt.dnd.DragSourceAdapter
import java.awt.dnd.DragSourceDragEvent
import java.awt.dnd.DragSourceDropEvent
import java.awt.dnd.DragSourceMotionListener
import java.awt.event.InputEvent
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.File
import javax.swing.JComponent
import javax.swing.JWindow

/**
 * A THING DRAGGED OUT OF A FAMILY WINDOW INTO ANOTHER PROGRAM, the one way (Jim, 2026-12-21: "from eufiles dragdrop
 * … it just doesnt go … its an issue with all eufiles dragdrops"; then: every family app). It was eufiles' own
 * (`FileDrag`), and is here so that the next app to drag a file, a picture or words out does not write it again and
 * meet the same faults again.
 *
 * The drag itself is the system's (AWT's XDND under X11/XWayland; mutter hands it on to Wayland programs). A Compose
 * window starts it with eu-look's `Modifier.dragOut`, a plain AWT one with [from]; both go through [starting],
 * [started] and [abandoned] here, which add what AWT leaves out:
 *
 * - **It lands on a dense screen.** On GNOME's Wayland at 200% with X programs at the screen's own pixels, mutter
 *   maps its stand-in window for the drop at half the distance and half the size, so the drag finds nothing under the
 *   pointer. While a drag is out, a stand-in the pointer is not in is made to cover the screen ([X11.DropPeers]); at
 *   scale 1 nothing is touched.
 * - **Copy by default, as GNOME's apps drag.** AWT suggests "move" whenever move is allowed and no key is held (its
 *   own rule, `SunDragSourceContextPeer.convertModifiersToDropAction`), so a file manager would take the file away
 *   from where it was. GTK suggests copy; Shift moves; Ctrl+Shift links. [steer] sets the suggestion GTK's way on
 *   AWT's drag (by reflection; `java.desktop/sun.awt.X11` is opened for the window class in every family program).
 *   Move stays among the actions offered, so Shift still works anywhere.
 * - **What other programs read**: [Files] (`text/uri-list` as RFC 2483 has it, file:///…, percent-encoded, CRLF, made
 *   by AWT from Java's file list; `x-special/gnome-copied-files`; no plain text, on purpose) and [Text] (plain words,
 *   and the same as HTML where the app has it), or both at once ([FilesAndText]) where the words are not the files' paths.
 * - **The picture under the pointer.** AWT on X11 has no drag images, so a small window of our own follows the
 *   pointer, beside it and never under it (XDND finds the target as the window under the pointer).
 * - **A note of each drag** ([Notes]): kinds and counts only, never a name, for when one does not work on somebody's
 *   own screen.
 *
 * One drag at a time, as the pointer has it.
 */
object DragOut {
    /** What one drag carries: the data, and how the note names it ("2 things: 1 pdf, 1 folder"; never a name). */
    class Carried(
        val transfer: Transferable,
        val kinds: String,
        /** What is offered, for the note. */
        val offered: String,
        /** From a place that must not change: copy is the only suggestion, whatever is held. */
        val copyOnly: Boolean = false,
        /** Drawn beside the pointer while the drag is out (in the screen's own pixels), with the scale it was drawn at. */
        val picture: BufferedImage? = null,
        val pictureScale: Float = 1f,
    )

    /** Files and folders, as other programs take them. */
    fun files(files: List<File>, copyOnly: Boolean = false, picture: BufferedImage? = null, pictureScale: Float = 1f) =
        Carried(Files(files), Notes.kinds(files), Files.OFFERED, copyOnly, picture, pictureScale)

    /** Words, and the same as HTML where there is such a form. Always a copy: the words stay where they were. */
    fun text(plain: String, html: String? = null, picture: BufferedImage? = null, pictureScale: Float = 1f) =
        Carried(Text(plain, html), "text", if (html != null) "text/plain, text/html; copy" else "text/plain; copy", true, picture, pictureScale)

    /**
     * Files that also have words (a reference: its PDF, and its citation): a mail, a page that takes files or a file
     * manager gets the files, a text editor the words. Always a copy.
     */
    fun filesAndText(files: List<File>, plain: String, html: String? = null, picture: BufferedImage? = null, pictureScale: Float = 1f) =
        Carried(FilesAndText(files, plain, html), Notes.kinds(files) + ", with words", "text/uri-list, x-special/gnome-copied-files, text/plain" + (if (html != null) ", text/html" else "") + "; copy", true, picture, pictureScale)

    /** A drag of this program's own is under way (from its start until the system says it ended). */
    @Volatile var active = false; private set
    /** The keys held, as the drag last saw them (InputEvent's *_DOWN_MASK). */
    @Volatile var mods = 0; private set
    /** The running drag may only copy. */
    @Volatile var copyOnly = false; private set

    @Volatile private var app = ""
    @Volatile private var entered = 0
    @Volatile private var carried = ""
    @Volatile private var offered = ""
    private var peers: X11.DropPeers? = null
    private var picture: JWindow? = null
    private var pictureImage: BufferedImage? = null
    private var installed = false

    /** GNOME's suggestion for the keys held: Ctrl+Shift links, Shift moves, anything else copies. */
    fun gnomeAction(mods: Int): Int {
        val ctrl = mods and InputEvent.CTRL_DOWN_MASK != 0
        val shift = mods and InputEvent.SHIFT_DOWN_MASK != 0
        return when {
            ctrl && shift -> DnDConstants.ACTION_LINK
            shift -> DnDConstants.ACTION_MOVE
            else -> DnDConstants.ACTION_COPY
        }
    }

    /** Before the system drag starts: what [app] (its folder's name: "eufiles") drags and the keys held then. Call on the AWT thread. */
    fun starting(app: String, what: Carried, ctrl: Boolean = false, shift: Boolean = false) {
        install()
        this.app = app
        copyOnly = what.copyOnly
        entered = 0; carried = what.kinds; offered = what.offered
        // (the compositor's stand-in for a drop on a Wayland program is put right as the drag moves: X11.DropPeers)
        runCatching { peers?.close() }; peers = runCatching { X11.dropPeers() }.getOrNull()
        mods = (if (ctrl) InputEvent.CTRL_DOWN_MASK else 0) or (if (shift) InputEvent.SHIFT_DOWN_MASK else 0)
        active = true
    }

    /** Right after the system drag started: the picture shown, and the suggestion set GNOME's way. */
    fun started(what: Carried) {
        if (!active) return
        steer()
        val card = what.picture
        if (card != null && !DragSource.isDragImageSupported()) runCatching { show(card, what.pictureScale) }
        watch()
    }

    /**
     * A PROGRAM THAT TAKES A DROP AND NEVER SAYS IT IS DONE (GNOME's Text Editor, given a file) left AWT waiting for ever: the
     * picture stayed on the screen and no drag could start again until the app was started anew (seen 2026-12-29). So the
     * picture goes when the button is let go, and five seconds later such a drag is ended here. What was dropped can still be read.
     */
    private fun watch() {
        val p = peer ?: return
        val held = runCatching { p.javaClass.getDeclaredField("dragInProgress").apply { isAccessible = true } }.getOrNull() ?: return
        var gone = 0L
        javax.swing.Timer(200) { e ->
            val timer = e.source as javax.swing.Timer
            if (!active) timer.stop()
            else if (!held.getBoolean(p)) {
                hide(); if (gone == 0L) gone = System.nanoTime()
                if (System.nanoTime() - gone > 5_000_000_000L) { timer.stop(); runCatching { release(p) } }
            }
        }.start()
    }

    /** AWT's own end of a drag, on its own thread and under its lock ([XToolkit.schedule]); no word to the other program, which has its drop. */
    private fun release(p: Any) {
        val end = Runnable {
            p.javaClass.getDeclaredField("dragProtocol").apply { isAccessible = true }.set(p, null)
            p.javaClass.getMethod("cleanup", Long::class.javaPrimitiveType).apply { isAccessible = true }.invoke(p, 0L)
        }
        Class.forName("sun.awt.X11.XToolkit").getDeclaredMethod("schedule", Runnable::class.java, Long::class.javaPrimitiveType).apply { isAccessible = true }.invoke(null, end, 1L)
    }

    /** The system drag never began (nothing to carry, or it refused). */
    fun abandoned() {
        active = false; hide(); runCatching { peers?.close() }; peers = null
        Notes.say(app, "out: $carried; the drag never began")
    }

    /**
     * A PLAIN AWT WINDOW'S PART ([component] is what is pressed): [what] is asked when a drag is recognised, and null
     * leaves the press alone. Compose windows use eu-look's `Modifier.dragOut` instead.
     */
    fun from(component: Component, app: String, what: (java.awt.dnd.DragGestureEvent) -> Carried?) {
        val ds = DragSource.getDefaultDragSource()
        ds.createDefaultDragGestureRecognizer(component, DnDConstants.ACTION_COPY_OR_MOVE or DnDConstants.ACTION_LINK) { e ->
            val c = what(e) ?: return@createDefaultDragGestureRecognizer
            val m = e.triggerEvent?.modifiersEx ?: 0
            starting(app, c, ctrl = !c.copyOnly && m and InputEvent.CTRL_DOWN_MASK != 0, shift = !c.copyOnly && m and InputEvent.SHIFT_DOWN_MASK != 0)
            if (runCatching { e.startDrag(null, c.transfer) }.isSuccess) started(c) else abandoned()
        }
    }

    private fun install() {
        if (installed) return
        installed = true
        // With no screen there is no system drag to listen to, and asking for one throws (a test's JVM has no display:
        // docs/TESTS.md). The first drag there used to fail in here and the ones after it went on half set up.
        if (java.awt.GraphicsEnvironment.isHeadless()) return
        val ds = DragSource.getDefaultDragSource()
        ds.addDragSourceMotionListener(object : DragSourceMotionListener {
            override fun dragMouseMoved(e: DragSourceDragEvent) {
                if (!active) return
                mods = e.gestureModifiersEx
                follow(e.x, e.y)
                steer()
                peers?.cover()
            }
        })
        ds.addDragSourceListener(object : DragSourceAdapter() {
            override fun dragEnter(e: DragSourceDragEvent) { if (active) { entered++; mods = e.gestureModifiersEx; steer() } }
            override fun dragOver(e: DragSourceDragEvent) { if (active) { mods = e.gestureModifiersEx; steer() } }
            override fun dropActionChanged(e: DragSourceDragEvent) { if (active) { mods = e.gestureModifiersEx; steer() } }
            override fun dragDropEnd(e: DragSourceDropEvent) {
                if (!active) return
                active = false; hide()
                val righted = peers?.moved ?: 0
                runCatching { peers?.close() }; peers = null
                Notes.say(app, "out: $carried; offered $offered; came over a place that takes drops ${entered}x; " +
                    (if (righted > 0) "the screen's stand-in for the drop was put right ${righted}x; " else "") +
                    (if (e.dropSuccess) "taken (${Notes.action(e.dropAction)})" else if (entered == 0) "not taken: no program took notice of it" else "not taken"))
            }
        })
    }

    // ── the suggestion, GNOME's way, on AWT's X11 drag ──
    private val peer: Any? by lazy {
        runCatching {
            val c = Class.forName("sun.awt.X11.XDragSourceContextPeer")
            c.getDeclaredField("theInstance").apply { isAccessible = true }.get(null)
        }.getOrNull()
    }
    private val fSourceAction by lazy { runCatching { Class.forName("sun.awt.X11.XDragSourceContextPeer").getDeclaredField("sourceAction").apply { isAccessible = true } }.getOrNull() }
    private val fSourceActions by lazy { runCatching { Class.forName("sun.awt.X11.XDragSourceContextPeer").getDeclaredField("sourceActions").apply { isAccessible = true } }.getOrNull() }

    /**
     * AWT recomputes its suggestion only when a key changes, and then by its own rule (move first); this puts GNOME's
     * in its place each time the drag reports the keys. The value AWT sends next (XdndPosition, XdndDrop) is this one.
     */
    private fun steer() {
        val p = peer ?: return
        val f = fSourceAction ?: return
        runCatching {
            val offered = fSourceActions?.getInt(p) ?: return
            if (offered == 0) return
            val want = (if (copyOnly) DnDConstants.ACTION_COPY else gnomeAction(mods)) and offered
            val now = f.getInt(p)
            if (want != 0 && want != now) f.setInt(p, want)
        }
    }

    // ── the picture beside the pointer ──
    /** Where the picture sits from the pointer (user-space pixels): right and below, clear of the hotspot. */
    private const val NUDGE_X = 14
    private const val NUDGE_Y = 18

    private fun show(card: BufferedImage, scale: Float) {
        val w = picture ?: JWindow().also { w ->
            w.type = java.awt.Window.Type.POPUP
            w.focusableWindowState = false
            w.isAutoRequestFocus = false
            runCatching {
                val gd = GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice
                if (gd.isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSLUCENT)) w.background = java.awt.Color(0, 0, 0, 0)
            }
            w.contentPane = object : JComponent() {
                override fun paintComponent(g: java.awt.Graphics) {
                    val img = pictureImage ?: return
                    val g2 = g as java.awt.Graphics2D
                    g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
                    g2.drawImage(img, 0, 0, width, height, null)
                }
            }
            picture = w
        }
        pictureImage = card
        val s = if (scale > 0f) scale else 1f
        w.setSize(Math.round(card.width / s), Math.round(card.height / s))
        // no translucency: at least the card's own rounded shape
        if (w.background.alpha != 0) runCatching { w.shape = java.awt.geom.RoundRectangle2D.Float(0f, 0f, w.width.toFloat(), w.height.toFloat(), 24f, 24f) }
        java.awt.MouseInfo.getPointerInfo()?.location?.let { follow(it.x, it.y) }
        w.isVisible = true
        w.repaint()
    }

    private fun follow(x: Int, y: Int) {
        val w = picture ?: return
        if (!w.isVisible && pictureImage == null) return
        w.setLocation(x + NUDGE_X, y + NUDGE_Y)
    }

    private fun hide() {
        picture?.isVisible = false
        pictureImage = null
    }

    /**
     * What a drag of files offers other programs. Java's file list first: AWT makes `text/uri-list` from it
     * (file:///…, percent-encoded, CRLF between them: the form GTK, Qt, Firefox and Chrome read). Then GNOME's own
     * `x-special/gnome-copied-files` ("copy" and the same URIs). No plain text: a page or an editor would take the
     * paths as words instead of the files.
     */
    class Files(private val files: List<File>) : Transferable {
        private val uris: List<String> get() = files.map { it.toPath().toUri().toASCIIString() }
        override fun getTransferDataFlavors() = arrayOf(DataFlavor.javaFileListFlavor, GNOME_COPIED)
        override fun isDataFlavorSupported(f: DataFlavor) = transferDataFlavors.any { it == f }
        override fun getTransferData(f: DataFlavor): Any = when (f) {
            DataFlavor.javaFileListFlavor -> files
            GNOME_COPIED -> ByteArrayInputStream(("copy\n" + uris.joinToString("\n")).toByteArray(Charsets.UTF_8))
            else -> throw UnsupportedFlavorException(f)
        }

        companion object {
            val GNOME_COPIED = DataFlavor("x-special/gnome-copied-files;class=java.io.InputStream")
            const val OFFERED = "text/uri-list, x-special/gnome-copied-files, a Java file list; copy, move or link"
        }
    }

    /**
     * Words dragged out: Java's string (AWT offers it as `text/plain;charset=utf-8`, `UTF8_STRING` and the older
     * names), and the same as `text/html` where [html] is given, first, so that a document takes the richer form.
     */
    class Text(private val plain: String, private val html: String? = null) : Transferable {
        override fun getTransferDataFlavors(): Array<DataFlavor> = if (html != null) arrayOf(HTML, DataFlavor.stringFlavor) else arrayOf(DataFlavor.stringFlavor)
        override fun isDataFlavorSupported(f: DataFlavor) = transferDataFlavors.any { it == f }
        override fun getTransferData(f: DataFlavor): Any = when {
            f == DataFlavor.stringFlavor -> plain
            html != null && f == HTML -> html
            else -> throw UnsupportedFlavorException(f)
        }

        companion object {
            val HTML = DataFlavor("text/html;class=java.lang.String")
        }
    }

    /** [Files] and [Text] at once, the files first. */
    class FilesAndText(files: List<File>, plain: String, html: String? = null) : Transferable {
        private val parts = listOf(Files(files), Text(plain, html))
        override fun getTransferDataFlavors(): Array<DataFlavor> = parts.flatMap { it.transferDataFlavors.toList() }.toTypedArray()
        override fun isDataFlavorSupported(f: DataFlavor) = parts.any { it.isDataFlavorSupported(f) }
        override fun getTransferData(f: DataFlavor): Any = (parts.firstOrNull { it.isDataFlavorSupported(f) } ?: throw UnsupportedFlavorException(f)).getTransferData(f)
    }

    /**
     * THE LAST DRAGS, FOR WHEN ONE DOES NOT WORK: one line for each drag out of an app and each drop into it, in
     * `~/.local/share/<app>/last-drags.txt`: the time, how many things of which kinds (a file's ending, "folder",
     * "text"), what was offered, and how it ended. Never a name, never a path, never the words. The last forty are
     * kept. It is only ever read by a person who opens it.
     */
    object Notes {
        /** Where [app]'s lines go; a test may put them elsewhere. */
        var fileOf: (app: String) -> File = { File(XdgPaths.data, "$it/last-drags.txt") }
        private val writer = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "eu-drag-notes").apply { isDaemon = true } }

        /** "3 things: 2 pdf, 1 folder". */
        fun kinds(files: List<File>): String {
            val by = files.groupingBy { f -> if (f.isDirectory) "folder" else f.name.substringAfterLast('.', "").lowercase().filter { it.isLetterOrDigit() }.take(8).ifEmpty { "no ending" } }.eachCount()
            return (if (files.size == 1) "1 thing" else "${files.size} things") + ": " + by.entries.joinToString(", ") { "${it.value} ${it.key}" }
        }

        fun action(a: Int) = when (a) { DnDConstants.ACTION_COPY -> "copy"; DnDConstants.ACTION_MOVE -> "move"; DnDConstants.ACTION_LINK -> "link"; else -> "no action" }

        fun say(app: String, line: String) {
            if (app.isEmpty()) return
            val at = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss"))
            val f = fileOf(app)
            runCatching { writer.execute { runCatching {
                f.parentFile?.mkdirs()
                val kept = (if (f.exists()) f.readLines() else emptyList()).takeLast(39) + "$at  $line"
                com.eumeter.common.SafeFile.write(f, (kept.joinToString("\n") + "\n").toByteArray())
            } } }
        }
    }
}
