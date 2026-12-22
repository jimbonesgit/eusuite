package com.eumeter.eufiles.desktop

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.toPath
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.eumeter.ui.filesmanager.DropRules
import com.eumeter.ui.filesmanager.Item
import com.eumeter.ui.filesmanager.itemIconOf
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
 * DRAGGING FILES (Jim, 2026-11-26: "dragging file to attach to email … or drop into presentation … should work.
 * drag and drop is key … the drag isnt visualized only the destination highlighted").
 *
 * The drag itself is the system's (AWT's XDND under X11/XWayland; mutter hands it on to Wayland apps), started by
 * Compose's dragAndDropSource in [DesktopLibrary.dragSource]. This file adds what that leaves out:
 *
 * - **The picture under the pointer.** AWT on X11 has no drag images (`DragSource.isDragImageSupported()` is false),
 *   so Compose's drag decoration is never shown there. A small window of our own follows the pointer instead: the
 *   first thing's icon and name, and "3 items" when there are more. It sits beside the pointer, never under it: XDND
 *   finds the target as the window under the pointer, and the picture must not become it.
 * - **Copy by default, as GNOME's apps drag.** AWT suggests "move" whenever move is allowed and no key is held (its
 *   own rule, `SunDragSourceContextPeer.convertModifiersToDropAction`), so a file manager would take the file away
 *   from where it was. GTK suggests copy; Shift moves; Ctrl+Shift links. [steer] sets the suggestion GTK's way on
 *   AWT's drag (by reflection; `java.desktop/sun.awt.X11` is opened for the window class already). Move stays among
 *   the actions offered, so Shift still works anywhere. Inside eufiles the keys held are read here ([keys]) and
 *   [DropRules] decides, as before.
 * - **What other apps read** ([FileListTransfer]): `text/uri-list` (file:///…, made by AWT from the file list),
 *   `x-special/gnome-copied-files` (GNOME's own), and Java's file list for Java apps.
 */
internal object FileDrag {
    /** A drag of eufiles' own is under way (from its start until the system says it ended). */
    @Volatile var active = false; private set
    /** What it carries, as absolute paths. */
    @Volatile var paths: Set<String> = emptySet(); private set
    /** The keys held, as the drag last saw them (InputEvent's *_DOWN_MASK). */
    @Volatile private var mods = 0

    private var picture: JWindow? = null
    private var pictureImage: BufferedImage? = null
    private var installed = false

    /** The keys as they stand, for a drop inside eufiles. */
    fun keys(): DropRules.Keys = if (copyOnly) DropRules.Keys(ctrl = true)
        else DropRules.Keys(ctrl = mods and InputEvent.CTRL_DOWN_MASK != 0, shift = mods and InputEvent.SHIFT_DOWN_MASK != 0)
    /** From a place never changed here: a drop in eufiles copies, whatever is held. */
    @Volatile private var copyOnly = false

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

    /** Before the system drag starts: what it carries and the keys held then. Call on the AWT thread. */
    fun starting(files: List<File>, ctrl: Boolean, shift: Boolean, copyOnly: Boolean = false) {
        install()
        this.copyOnly = copyOnly
        entered = 0; carried = DragNotes.kinds(files)
        // (the compositor's stand-in for a drop on a Wayland program is put right as the drag moves: eu-desk X11.DropPeers)
        runCatching { peers?.close() }; peers = runCatching { com.eumeter.desk.X11.dropPeers() }.getOrNull()
        paths = files.mapTo(HashSet()) { it.absolutePath }
        mods = (if (ctrl) InputEvent.CTRL_DOWN_MASK else 0) or (if (shift) InputEvent.SHIFT_DOWN_MASK else 0)
        active = true
    }

    /** Right after the system drag started: the picture shown, and the suggestion set GNOME's way. */
    fun started(card: BufferedImage?, scale: Float) {
        if (!active) return
        steer()
        if (card != null && !DragSource.isDragImageSupported()) runCatching { show(card, scale) }
    }

    /** The system drag never began (nothing to carry, or it refused). */
    fun abandoned() { active = false; hide(); runCatching { peers?.close() }; peers = null; DragNotes.say("out: $carried; the drag never began") }
    private var peers: com.eumeter.desk.X11.DropPeers? = null

    /** How many times this drag came over something that takes drops, and what it carries (kinds and counts, never names). */
    @Volatile private var entered = 0
    @Volatile private var carried = ""

    private fun install() {
        if (installed) return
        installed = true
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
                DragNotes.say("out: $carried; offered ${DragNotes.OFFERED}; came over a place that takes drops ${entered}x; " +
                    (if (righted > 0) "the screen's stand-in for the drop was put right ${righted}x; " else "") +
                    (if (e.dropSuccess) "taken (${DragNotes.action(e.dropAction)})" else if (entered == 0) "not taken: no program took notice of it" else "not taken"))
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

    // ── drawing the card (Compose's own drawing, the window's colours) ──
    /** The card: the first thing's icon and name, and "N items" when there are more; [density]'s pixels. */
    fun card(items: List<Item>, colors: ColorScheme, text: TextStyle, label: TextStyle, measurer: TextMeasurer, density: Density): BufferedImage? {
        val first = items.firstOrNull() ?: return null
        val d = density.density
        fun dp(v: Float) = v * d
        val name = measurer.measure(first.name, text.copy(color = colors.onSurface), overflow = TextOverflow.Ellipsis, maxLines = 1,
            constraints = Constraints(maxWidth = dp(240f).toInt()), density = density)
        val badge = if (items.size > 1) measurer.measure("${items.size} items", label.copy(color = colors.onPrimary), maxLines = 1, density = density) else null
        val pad = dp(10f); val icon = dp(24f); val gap = dp(8f); val bPadX = dp(8f); val bPadY = dp(3f)
        val stack = if (items.size > 1) dp(4f) else 0f
        val h = dp(44f)
        val body = pad + icon + gap + name.size.width + (if (badge != null) gap + badge.size.width + 2 * bPadX else 0f) + pad
        val w = body + stack
        val bmp = ImageBitmap(Math.ceil(w.toDouble()).toInt(), Math.ceil((h + stack).toDouble()).toInt())
        CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(bmp), Size(bmp.width.toFloat(), bmp.height.toFloat())) {
            val r = CornerRadius(dp(12f))
            // several: a second card showing behind, as a stack
            if (stack > 0f) {
                drawRoundRect(colors.surfaceContainerHigh, Offset(stack, stack), Size(body, h), r)
                drawRoundRect(colors.outlineVariant, Offset(stack, stack), Size(body, h), r, style = Stroke(dp(1f)))
            }
            drawRoundRect(colors.surfaceContainerHighest.copy(alpha = 0.97f), Offset.Zero, Size(body, h), r)
            drawRoundRect(colors.primary, Offset(dp(0.75f), dp(0.75f)), Size(body - dp(1.5f), h - dp(1.5f)), r, style = Stroke(dp(1.5f)))
            translate(pad, (h - icon) / 2) { drawVector(itemIconOf(first), icon, if (first.isDir) colors.primary else colors.onSurfaceVariant) }
            drawText(name, topLeft = Offset(pad + icon + gap, (h - name.size.height) / 2))
            if (badge != null) {
                val bx = pad + icon + gap + name.size.width + gap
                val bh = badge.size.height + 2 * bPadY
                drawRoundRect(colors.primary, Offset(bx, (h - bh) / 2), Size(badge.size.width + 2 * bPadX, bh), CornerRadius(bh / 2))
                drawText(badge, topLeft = Offset(bx + bPadX, (h - badge.size.height) / 2))
            }
        }
        return bmp.toAwtImage()
    }

    /** A Material icon's paths, filled with [color], [size] pixels square at the origin. */
    private fun DrawScope.drawVector(v: ImageVector, size: Float, color: Color) {
        val s = size / v.viewportWidth
        scale(s, s, pivot = Offset.Zero) { drawGroup(v.root, color) }
    }

    private fun DrawScope.drawGroup(g: VectorGroup, color: Color) {
        for (n in g) when (n) {
            is VectorPath -> drawPath(n.pathData.toPath().apply { fillType = n.pathFillType }, color)
            is VectorGroup -> translate(n.translationX, n.translationY) { drawGroup(n, color) }
        }
    }
}

/**
 * THE LAST DRAGS, FOR WHEN ONE DOES NOT WORK (Jim, 2026-12-21: "from eufiles dragdrop … it just doesnt go"): one line for
 * each drag out of eufiles and each drop into it, in `~/.local/share/eufiles/last-drags.txt`: the time, how many things
 * of which kinds (a file's ending, "folder"), what was offered, and how it ended. Never a name, never a path. The last
 * forty are kept. It is only ever read by a person who opens it.
 */
internal object DragNotes {
    const val OFFERED = "text/uri-list, x-special/gnome-copied-files, a Java file list; copy, move or link"
    var file: File = File(com.eumeter.desk.XdgPaths.data, "eufiles/last-drags.txt")
    private val writer = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "eufiles-drag-notes").apply { isDaemon = true } }

    /** "3 things: 2 pdf, 1 folder". */
    fun kinds(files: List<File>): String {
        val by = files.groupingBy { f -> if (f.isDirectory) "folder" else f.name.substringAfterLast('.', "").lowercase().filter { it.isLetterOrDigit() }.take(8).ifEmpty { "no ending" } }.eachCount()
        return (if (files.size == 1) "1 thing" else "${files.size} things") + ": " + by.entries.joinToString(", ") { "${it.value} ${it.key}" }
    }

    fun action(a: Int) = when (a) { DnDConstants.ACTION_COPY -> "copy"; DnDConstants.ACTION_MOVE -> "move"; DnDConstants.ACTION_LINK -> "link"; else -> "no action" }

    fun say(line: String) {
        val at = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss"))
        val f = file
        runCatching { writer.execute { runCatching {
            f.parentFile?.mkdirs()
            val kept = (if (f.exists()) f.readLines() else emptyList()).takeLast(39) + "$at  $line"
            com.eumeter.common.SafeFile.write(f, (kept.joinToString("\n") + "\n").toByteArray())
        } } }
    }
}

/**
 * What a drag of files offers other apps. Java's file list first: AWT makes `text/uri-list` from it (file:///…, the
 * form GTK, Qt and Firefox read). Then GNOME's own `x-special/gnome-copied-files` ("copy" and the same URIs).
 * No plain text: a page or an editor would take the paths as words instead of the files.
 */
internal class FileListTransfer(private val files: List<File>) : Transferable {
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
    }
}
