package com.eumeter.desk

import com.eumeter.common.SafeFile
import java.awt.Dimension
import java.awt.Frame
import java.awt.GraphicsEnvironment
import java.awt.Insets
import java.awt.Rectangle
import java.awt.Toolkit
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.awt.event.WindowStateListener
import java.io.File
import java.util.Properties
import javax.swing.Timer

/**
 * A FAMILY APP'S WINDOW REOPENS AS IT WAS LEFT: its size, its place, and
 * whether it was maximised (Jim, 2026-11-23: "open full size don't
 * remember sizing"). One line in each desktop app, inside its Window:
 *
 *     DisposableEffect(window) { val m = WindowMemory.follow(window, "eufiles"); onDispose { m.close() } }
 *
 * Kept in ~/.config/<app>/window.properties, on this computer only.
 *
 * THE SAME DOOR IN AND OUT, AND CHECKED. AWT cannot be asked where the window
 * is: under GNOME's XWayland frames the title bar is there while AWT's insets
 * say 0, so what it reports is sometimes the frame and sometimes the inside,
 * and a window set where it was reported came back one title bar lower at
 * every start (measured 2026-11-24: 119, 138, 157, 176…). So the X server is
 * asked where the FRAME stands ([X11.frameRect]), and that is what is kept.
 * The window is made at the kept place (see below); once it is on screen and
 * has stopped moving, where the frame landed is compared with where it should
 * be, and only a difference is asked for again. Only after that is anything
 * saved. The same check is made each time a hidden window (a tray app's) is
 * shown again. (Where there is no X server to
 * ask, AWT's own bounds are the answer, as before.)
 *
 * OPENED THERE, NOT MOVED THERE (Jim, 2026-11-27: "works ish but only
 * after flashing in a different place and size first"). The window was made
 * at the app's default size and the window manager's place, shown, and only
 * then moved: two or three frames, each seen. Now [opening] is read before the
 * window is made and given to it (Compose's WindowState), so the first frame
 * is already the kept one, maximised included. What AWT is asked for and
 * where the frame then stands differ by the title bar, and differently before
 * and after the window is on screen; the difference seen at each opening is
 * kept beside the place (`asked.*`, one for a window with the system's title
 * bar and one for a window that draws its own) and taken off the next time.
 * The check after showing stays, and does nothing when the frame stands
 * right (the first start after this change may still move once: nothing was
 * learnt yet).
 *
 * Maximised is remembered as a state, never as a size: the size kept is the
 * one the window had while it floated, so un-maximising gives it back, in
 * its place, also after a restart.
 *
 * The screens it was left on are kept with the place (only the latest).
 * The same screens: it opens exactly there. Other screens (a monitor
 * unplugged, or plugged in): it opens on the corresponding screen at the same
 * share of it, wholly on it ([placeFor]), before it is shown, never moved
 * there. The kept place stays the person's own until they move the window,
 * so the monitor coming back gives it back.
 *
 * Plain AWT: no Compose (a Compose window is a java.awt.Frame).
 */
object WindowMemory {
    /**
     * [titled] / [bare]: where the frame stood against what AWT was asked for before it was shown (x, y, width,
     * height differences), learnt at the last opening of a window with the system's title bar / of one that draws
     * its own; null: not learnt yet.
     */
    data class Saved(
        val x: Int?, val y: Int?, val width: Int, val height: Int, val maximized: Boolean,
        val titled: Rectangle? = null, val bare: Rectangle? = null,
        /** The insets AWT itself settled on for a window with a title bar (device pixels), see [seedInsets]. */
        val awtInsets: Insets? = null,
        /**
         * The screens the place was kept on: each one's whole [setup] and the part a window may use ([work]), in
         * the same order; null for a place kept before this was (it is then taken as it is, see [placeFor]).
         */
        val setup: List<Rectangle>? = null,
        val work: List<Rectangle>? = null,
    ) {
        val bounds: Rectangle? get() = if (x != null && y != null) Rectangle(x, y, width, height) else null
        fun asked(decorated: Boolean): Rectangle? = if (decorated) titled else bare
        fun learnt(decorated: Boolean, d: Rectangle): Saved = if (decorated) copy(titled = d) else copy(bare = d)
    }

    /**
     * What to make the window with, so it opens where it was left: in AWT's units (a Compose window's dp), [x]/[y]
     * null for the window manager's place. Size and place are the FLOATING ones, also when [maximized].
     */
    data class Opening(val x: Int?, val y: Int?, val width: Int, val height: Int, val maximized: Boolean)

    /**
     * How [app]'s window is to be made (before it is: the place to call it is where its WindowState is
     * remembered). [width]×[height]: the app's own first size when nothing is kept; [decorated]: false for a
     * window that draws its own bar; [first]: as in [follow].
     */
    fun opening(app: String, width: Int, height: Int, decorated: Boolean = true, first: Saved? = null, file: File = file(app)): Opening {
        val own = read(file) ?: first ?: return Opening(null, null, width, height, false)
        val s = withSiblings(own, decorated, file)
        if (decorated) s.awtInsets?.let { seedInsets(it) }
        return openingFor(s, decorated, screens(), setup())
    }

    /**
     * WHERE THE FRAME IS TO STAND ON THE SCREENS THERE ARE NOW (Jim, 2026-12-01: left big on an external monitor,
     * reopened without it, the window ran past the laptop's screen; and the other way round). Only the latest
     * setup is kept, with the place ([Saved.setup], [Saved.work]):
     *  - the same screens as when it was kept (or a place kept before the setup was): exactly where it was left
     *    (only ever brought into view, [fit]);
     *  - the screen it was on is still there, unchanged: exactly where it was left too;
     *  - otherwise: on the corresponding screen (the same screen moved elsewhere, else the one in the same
     *    position in the list, else the first), at the same place and the same share of it, made smaller where
     *    needed and wholly on that screen.
     * [screens]: the part of each screen a window may use now; [setup]: the screens whole now (null: unknown,
     * taken as the same). Null when there is no place to go to (the window manager places it).
     */
    fun placeFor(s: Saved, screens: List<Rectangle>, setup: List<Rectangle>?): Rectangle? {
        val b = s.bounds ?: return null
        val was = s.setup
        val wasWork = s.work
        // the same screens: exactly where it was left, also across two screens, while a part of its top (what it is
        // moved by) is on one; else brought into view
        if (setup != null && was == setup && screens.isNotEmpty() && gripped(b, screens)) return Rectangle(b)
        if (setup == null || was == null || wasWork == null || was.size != wasWork.size || was == setup || screens.isEmpty()) return fit(b, screens)
        fun area(r: Rectangle) = if (r.isEmpty) 0L else r.width.toLong() * r.height
        val from = wasWork.indices.maxByOrNull { area(wasWork[it].intersection(b)) }?.takeIf { wasWork[it].intersects(b) } ?: return fit(b, screens)
        val fromWork = wasWork[from]
        val fromWhole = was[from]
        val to = setup.indexOf(fromWhole).takeIf { it >= 0 && it < screens.size }
            ?: setup.indexOfFirst { it.width == fromWhole.width && it.height == fromWhole.height }.takeIf { it >= 0 && it < screens.size && setup.count { s2 -> s2.size == fromWhole.size } == 1 }
            ?: from.takeIf { it < screens.size } ?: 0
        val toWork = screens[to]
        // the same screen, where it was and as big: the place as it was
        if (toWork == fromWork) return fit(b, screens)
        // the same monitor (as big), elsewhere among the screens: the same place on it, only kept within what a
        // window may use there (a top bar that moved with the primary screen)
        val toWhole = setup.getOrNull(to)
        if (toWhole != null && toWhole.width == fromWhole.width && toWhole.height == fromWhole.height) {
            val w = minOf(b.width, toWork.width)
            val h = minOf(b.height, toWork.height)
            val x = (toWhole.x + b.x - fromWhole.x).coerceIn(toWork.x, toWork.x + toWork.width - w)
            val y = (toWhole.y + b.y - fromWhole.y).coerceIn(toWork.y, toWork.y + toWork.height - h)
            return Rectangle(x, y, w, h)
        }
        if (fromWork.width <= 0 || fromWork.height <= 0) return fit(b, screens)
        val fx = toWork.width.toDouble() / fromWork.width
        val fy = toWork.height.toDouble() / fromWork.height
        val w = Math.round(b.width * fx).toInt().coerceAtMost(toWork.width).coerceAtLeast(minOf(MIN_SIDE, toWork.width))
        val h = Math.round(b.height * fy).toInt().coerceAtMost(toWork.height).coerceAtLeast(minOf(MIN_SIDE, toWork.height))
        val x = (toWork.x + Math.round((b.x - fromWork.x) * fx).toInt()).coerceIn(toWork.x, toWork.x + toWork.width - w)
        val y = (toWork.y + Math.round((b.y - fromWork.y) * fy).toInt()).coerceIn(toWork.y, toWork.y + toWork.height - h)
        return Rectangle(x, y, w, h)
    }

    /**
     * AWT ON X11 GUESSES ITS TITLE BAR BEFORE THE WINDOW IS SHOWN, and maps the window by that guess: under GNOME
     * a fixed 37 pixels (XWM.guessInsets), which on XWayland it then corrects to what it really uses (0 there),
     * resizing and moving a window already on screen: one frame at a wrong place and size at every start. The
     * insets it settled on at the last run are handed to it as the guess (its own per-WM store, XWM.storedInsets,
     * which it otherwise fills only in one rarer path), so it maps the window as it will stay. Needs
     * `--add-opens java.desktop/sun.awt.X11=ALL-UNNAMED` (every family app's launcher has it); without, nothing.
     */
    internal fun seedInsets(device: Insets) {
        runCatching {
            val xwm = Class.forName("sun.awt.X11.XWM")
            val wm = xwm.getDeclaredMethod("getWM").also { it.isAccessible = true }.invoke(null) ?: return
            @Suppress("UNCHECKED_CAST")
            val stored = xwm.getDeclaredField("storedInsets").also { it.isAccessible = true }.get(wm) as? MutableMap<Class<*>, Insets> ?: return
            val peer = Class.forName("sun.awt.X11.XFramePeer")
            synchronized(stored) { if (stored[peer] == null) stored[peer] = Insets(device.top, device.left, device.bottom, device.right) }
        }
    }

    /**
     * Nothing learnt yet for this app (its first start after this was built): what another family app on this
     * computer learnt is the same window manager's frame, and better than nothing.
     */
    internal fun withSiblings(s: Saved, decorated: Boolean, file: File, apps: List<File>? = null): Saved {
        if (s.asked(decorated) != null && (!decorated || s.awtInsets != null)) return s
        val others = apps ?: runCatching { XdgPaths.config.listFiles()?.map { File(it, "window.properties") } }.getOrNull() ?: return s
        val o = others.asSequence().filter { it != file }.mapNotNull { read(it) }
            .firstOrNull { it.asked(decorated) != null && (!decorated || it.awtInsets != null) } ?: return s
        return s.learnt(decorated, s.asked(decorated) ?: o.asked(decorated)!!).let { if (decorated && it.awtInsets == null) it.copy(awtInsets = o.awtInsets) else it }
    }

    /**
     * [s] as the window is to be asked for on [screens] (the part of each a window may use; [setup]: the screens
     * whole, null for unknown = taken as the same), the difference learnt taken off.
     */
    fun openingFor(s: Saved, decorated: Boolean, screens: List<Rectangle>, setup: List<Rectangle>? = null): Opening {
        val d = s.asked(decorated) ?: Rectangle(0, 0, 0, 0)
        val b = placeFor(s, screens, setup)
        if (b == null) {
            val z = sizeFor(s.width, s.height, s.bounds?.let { screens.firstOrNull() })
            return Opening(null, null, z.width - d.width, z.height - d.height, s.maximized)
        }
        return Opening(b.x - d.x, b.y - d.y, b.width - d.width, b.height - d.height, s.maximized)
    }

    /** What [follow] asks of the screens: the part of each a window may use (the top bar and dock left out). */
    internal var screens: () -> List<Rectangle> = {
        runCatching {
            GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.map { d ->
                val c = d.defaultConfiguration
                val i = runCatching { Toolkit.getDefaultToolkit().getScreenInsets(c) }.getOrDefault(Insets(0, 0, 0, 0))
                Rectangle(c.bounds.x + i.left, c.bounds.y + i.top, c.bounds.width - i.left - i.right, c.bounds.height - i.top - i.bottom)
            }
        }.getOrDefault(emptyList())
    }

    /** The screens whole, in the same order as [screens]: the setup a place is kept under. */
    internal var setup: () -> List<Rectangle> = {
        runCatching { GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.map { Rectangle(it.defaultConfiguration.bounds) } }
            .getOrDefault(emptyList())
    }

    /** Smaller than this is a slip (or a broken file), not a size someone chose. */
    const val MIN_SIDE = 200

    fun file(app: String): File = File(XdgPaths.config, "$app/window.properties")

    fun read(file: File): Saved? {
        if (!file.exists()) return null
        val p = runCatching { SafeFile.readProperties(file) }.getOrNull() ?: return null
        fun n(k: String) = p.getProperty(k)?.trim()?.toIntOrNull()
        val w = n("width") ?: return null
        val h = n("height") ?: return null
        if (w < MIN_SIDE || h < MIN_SIDE) return null
        fun d(k: String): Rectangle? {
            val v = listOf("x", "y", "width", "height").map { n("asked.$k.$it") ?: return null }
            // a frame's difference, never more (see [Follower.learn])
            if (v.any { kotlin.math.abs(it) > FRAME_MOST }) return null
            return Rectangle(v[0], v[1], v[2], v[3])
        }
        val insets = listOf("top", "left", "bottom", "right").map { n("awt.insets.$it") }
            .takeIf { v -> v.all { it != null && it in 0..FRAME_MOST * 4 } }?.let { v -> Insets(v[0]!!, v[1]!!, v[2]!!, v[3]!!) }
        fun r(k: String): Rectangle? = p.getProperty(k)?.split(',')?.mapNotNull { it.trim().toIntOrNull() }
            ?.takeIf { it.size == 4 && it[2] > 0 && it[3] > 0 }?.let { Rectangle(it[0], it[1], it[2], it[3]) }
        val count = n("screens") ?: 0
        val setup = (0 until count).map { r("screen.$it") ?: return@map null }
        val work = (0 until count).map { r("screen.$it.work") ?: return@map null }
        val ok = count > 0 && setup.all { it != null } && work.all { it != null }
        return Saved(n("x"), n("y"), w, h, p.getProperty("maximized") == "true", d("titled"), d("bare"), insets,
            setup = if (ok) setup.filterNotNull() else null, work = if (ok) work.filterNotNull() else null)
    }

    fun write(file: File, s: Saved) {
        val p = Properties()
        s.x?.let { p.setProperty("x", it.toString()) }
        s.y?.let { p.setProperty("y", it.toString()) }
        p.setProperty("width", s.width.toString())
        p.setProperty("height", s.height.toString())
        p.setProperty("maximized", s.maximized.toString())
        fun d(k: String, r: Rectangle?) = r?.let {
            p.setProperty("asked.$k.x", it.x.toString()); p.setProperty("asked.$k.y", it.y.toString())
            p.setProperty("asked.$k.width", it.width.toString()); p.setProperty("asked.$k.height", it.height.toString())
        }
        d("titled", s.titled); d("bare", s.bare)
        s.awtInsets?.let {
            p.setProperty("awt.insets.top", it.top.toString()); p.setProperty("awt.insets.left", it.left.toString())
            p.setProperty("awt.insets.bottom", it.bottom.toString()); p.setProperty("awt.insets.right", it.right.toString())
        }
        val setup = s.setup
        val work = s.work
        if (setup != null && work != null && setup.size == work.size && setup.isNotEmpty()) {
            fun r(v: Rectangle) = "${v.x},${v.y},${v.width},${v.height}"
            p.setProperty("screens", setup.size.toString())
            setup.forEachIndexed { i, v -> p.setProperty("screen.$i", r(v)); p.setProperty("screen.$i.work", r(work[i])) }
        }
        runCatching { SafeFile.writeProperties(file, p, "where the window was left") }
    }

    /**
     * [b] as [screens] can show it: no bigger than the screen it is mostly on, and with a part of its top
     * (what it is moved by) to take hold of. Where no screen shows any of it: null, the window manager places it.
     */
    fun fit(b: Rectangle, screens: List<Rectangle>): Rectangle? {
        fun area(r: Rectangle) = if (r.isEmpty) 0L else r.width.toLong() * r.height
        val s = screens.maxByOrNull { area(it.intersection(b)) }?.takeIf { it.intersects(b) } ?: return null
        val grip = Rectangle(b.x, b.y, b.width, GRIP_HIGH)
        val held = screens.any { val g = it.intersection(grip); !g.isEmpty && g.width >= GRIP_WIDE && g.height >= GRIP_HIGH / 2 }
        val w = minOf(b.width, s.width)
        val h = minOf(b.height, s.height)
        if (held && w == b.width && h == b.height) return Rectangle(b)
        return Rectangle(b.x.coerceIn(s.x, s.x + s.width - w), b.y.coerceIn(s.y, s.y + s.height - h), w, h)
    }

    private fun gripped(b: Rectangle, screens: List<Rectangle>): Boolean {
        val grip = Rectangle(b.x, b.y, b.width, GRIP_HIGH)
        return screens.any { val g = it.intersection(grip); !g.isEmpty && g.width >= GRIP_WIDE && g.height >= GRIP_HIGH / 2 }
    }

    /** The size for a window whose kept place no screen shows: its own, but never more than the screen can show with a little room round it. */
    fun sizeFor(width: Int, height: Int, screen: Rectangle?): Dimension {
        if (screen == null || screen.width < MIN_SIDE || screen.height < MIN_SIDE) return Dimension(width, height)
        return Dimension(minOf(width, screen.width - ROOM), minOf(height, screen.height - ROOM))
    }

    private const val GRIP_WIDE = 120
    private const val GRIP_HIGH = 40
    private const val ROOM = 48
    private const val SETTLED_AFTER = 4     // × TICK without a change
    private const val TICK = 50
    private const val GIVE_UP_AFTER = 60    // × TICK
    private const val TRIES = 3
    /** The most a frame (a title bar, a border) can account for; a bigger difference is the person's hand or the window manager's word. */
    private const val FRAME_MOST = 80
    /** The longest a new window stays see-through waiting for its first frame (see Follower.firstShow). */
    private const val FIRST_SHOW_MOST = 3000

    /** A window of this program has been uncovered (see [Follower.veilFirst]): work that would hold its first picture back may begin. */
    @Volatile var shown = false
        private set

    /**
     * Puts [frame] back as [app]'s window was left and keeps what the person
     * does to it from then on, until closed. [sizeOnly]: a further window of
     * an app that opens several: it takes the size, not the place, and what
     * is done to it is not kept (the first window is the one remembered).
     * [first]: where to start when nothing is kept yet (an app whose own
     * older settings held it).
     */
    fun follow(frame: Frame, app: String, sizeOnly: Boolean = false, file: File = file(app), first: Saved? = null): AutoCloseable {
        // the family's dark ground until Compose paints (WindowGround), never Swing's pale grey
        WindowGround.lay(frame)
        val own = read(file) ?: first
        return Follower(frame, sizeOnly, file, own?.let { withSiblings(it, !frame.isUndecorated, file) }, own).also { it.start() }
    }

    /** Everything here runs on the AWT thread. */
    private class Follower(val frame: Frame, val sizeOnly: Boolean, val file: File, saved: Saved?, own: Saved?) : AutoCloseable {
        private var closed = false
        // what the window was while it floated: kept through a maximise, and through a screen that cannot show it
        private var floating = saved
        // what AWT was asked for before the window was first shown (the opening): the frame is compared with it once it shows
        private var opened: Opening? = null
        // AWT was told its title bar before the window was made (or the window has none): it mapped it as it stays
        private var guessed = false
        private var maximized = saved?.maximized ?: false
        // what the file holds
        private var kept = own
        // nothing is saved until the window stands where it was left
        private var restored = false
            set(v) { field = v; if (v && drawn) lift() }
        // hidden, to be shown again: see-through until it stands where it was left (see componentHidden); and opened
        // for the first time: see-through until its first frame is drawn too (see [firstShow])
        private var veiled = false
        // the window's X id, taken while it is shown
        private var xid: Long? = null
        private val unveil = Timer(2000) { lift() }.apply { isRepeats = false }
        private fun lift() {
            unveil.stop()
            if (veiled) { veiled = false; xid?.let { id -> runCatching { X11.veil(id, false) } }; shown = true }
        }

        /**
         * THE FIRST FRAME IS THE APP'S, NOT AN EMPTY BLACK BOX (2026-12-02, docs/FIRST_FRAME_2026-12.md). A window
         * is mapped at once, but Compose's first frame comes only once its renderer has started (measured: 1.2 s
         * of plain black at a cold start, then the app), and AWT on XWayland may still correct its title bar in
         * that time (the window seen to change size). So the window is made see-through as it is made, before it
         * is mapped (the window manager's own opacity, set on the X window AWT has just created), and uncovered
         * once Compose has drawn its first frame and the window stands where it was left: it appears once, as it
         * is. Never longer than [FIRST_SHOW_MOST] after it is shown. Where the X server or Compose's renderer
         * cannot be asked, nothing changes.
         */
        private var drawn = true
        private var firstSeen = false
        private val firstShow = java.awt.event.HierarchyListener { e ->
            if (e.changeFlags and java.awt.event.HierarchyEvent.DISPLAYABILITY_CHANGED.toLong() != 0L) veilFirst()
        }

        /** Made (its X window exists) and not yet shown: see-through until it is ready (see above). */
        private fun veilFirst() {
            if (firstSeen || closed || !frame.isDisplayable || frame.isShowing) return
            firstSeen = true
            val id = runCatching { X11.windowId(frame) }.getOrNull() ?: return
            if (!runCatching { X11.veil(id, true) }.getOrDefault(false)) return
            xid = id
            veiled = true
            drawn = !watchFirstFrame()
            unveil.initialDelay = FIRST_SHOW_MOST
            unveil.restart()
        }

        /** Calls [painted] once Compose's renderer (skiko's SkiaLayer) has drawn its first frame; false when it cannot be watched. */
        private fun watchFirstFrame(): Boolean = runCatching {
            val layer = skiaLayer(frame) ?: return false
            val get = layer.javaClass.getMethod("getRenderDelegate")
            val set = layer.javaClass.methods.firstOrNull { it.name == "setRenderDelegate" && it.parameterCount == 1 } ?: return false
            val kind = set.parameterTypes[0]
            if (!kind.isInterface) return false
            val own = get.invoke(layer) ?: return false
            val once = java.util.concurrent.atomic.AtomicBoolean(false)
            var proxy: Any? = null
            proxy = java.lang.reflect.Proxy.newProxyInstance(kind.classLoader, arrayOf(kind)) { _, m, args ->
                val r = try { if (args == null) m.invoke(own) else m.invoke(own, *args) } catch (e: java.lang.reflect.InvocationTargetException) { throw e.cause ?: e }
                if (m.name == "onRender" && once.compareAndSet(false, true)) java.awt.EventQueue.invokeLater {
                    // Compose's own again: nothing in between from now on
                    runCatching { if (get.invoke(layer) === proxy) set.invoke(layer, own) }
                    painted()
                }
                r
            }
            set.invoke(layer, proxy)
            true
        }.getOrDefault(false)

        private fun skiaLayer(c: java.awt.Component): java.awt.Component? {
            var k: Class<*>? = c.javaClass
            while (k != null) { if (k.name == "org.jetbrains.skiko.SkiaLayer") return c; k = k.superclass }
            if (c is java.awt.Container) for (child in c.components) skiaLayer(child)?.let { return it }
            return null
        }

        private fun painted() {
            if (drawn) return
            drawn = true
            // (Swing's own look, left out of the start, is set from now on: SwingLook)
            SwingLook.afterFirstFrame()
            // a beat for the drawn frame to reach the screen
            if (restored) Timer(40) { lift() }.apply { isRepeats = false }.start()
        }
        // where the restore left it: while it stands there, what is kept is what it was restored from
        private var left: Rectangle? = null
        private var settling: Timer? = null

        // a drag is many events, and a maximise is a size and a state in either order: looked at a beat after the last
        private val beat = Timer(400) { save() }.apply { isRepeats = false }

        private val moves = object : ComponentAdapter() {
            override fun componentResized(e: ComponentEvent?) = changed()
            override fun componentMoved(e: ComponentEvent?) = changed()
            override fun componentShown(e: ComponentEvent?) { if (veiled) unveil.restart(); restore() }
            override fun componentHidden(e: ComponentEvent?) {
                settling?.stop(); restored = false
                val id = xid
                // SHOWN AGAIN, AWT STILL MOVES IT (a tray app's window, run 2026-11-27: one showing in two put the
                // frame a title bar off for a moment, which the check then undid). So the window comes back
                // see-through and is uncovered once it stands where it was left (at most [unveil] later).
                unveil.initialDelay = 2000
                if (!closed && frame.isDisplayable && id != null) veiled = runCatching { X11.veil(id, true) }.getOrDefault(false)
            }
        }
        private val states = WindowStateListener { e ->
            // opened maximised: the window manager never saw the floating place (it keeps the size), so the first
            // un-maximise is followed by putting it back where it was left
            if (unmax && !sizeOnly && e.oldState and Frame.MAXIMIZED_BOTH != 0 && e.newState == Frame.NORMAL) {
                unmax = false
                maximized = false
                floating?.let { s -> target(s)?.let { want -> backing = true; whenStill { putBack(s, want) } } }
            }
            changed()
        }
        // opened maximised, not yet un-maximised; putting it back after the first un-maximise
        private var unmax = false
        private var backing = false

        private fun putBack(s: Saved, want: Rectangle) {
            val now = where()
            if (frame.extendedState == Frame.NORMAL && now.location != want.location) {
                val d = s.asked(decorated) ?: Rectangle(0, 0, 0, 0)
                val r = Rectangle(want.x - d.x, want.y - d.y, now.width - d.width, now.height - d.height)
                frame.bounds = r
                asked = r
                whenStill { backing = false; correct(s, Rectangle(want.x, want.y, now.width, now.height), TRIES) }
            } else backing = false
        }
        // closing may end the program at once: what waits is written now
        private val closing = object : WindowAdapter() {
            override fun windowClosing(e: WindowEvent?) { runCatching { save() } }
        }

        fun start() {
            SidewaysPush.install()   // (every window of the family that has a place has this too)
            // (where no first frame can be watched, a window without Compose's renderer, Swing's look is set a moment later all the same)
            Timer(4000) { SwingLook.afterFirstFrame() }.apply { isRepeats = false }.start()
            // made but not yet shown (a Compose window is made displayable before it is shown): see-through now;
            // not yet made: as soon as it is, before it is shown
            if (!frame.isShowing) { if (frame.isDisplayable) veilFirst() else frame.addHierarchyListener(firstShow) }
            frame.addComponentListener(moves)
            frame.addWindowStateListener(states)
            frame.addWindowListener(closing)
            // before the window is on screen: made as it is to open (the same as the app's WindowState was given, from
            // [opening]), so it is mapped there and never moved there
            if (!frame.isShowing) {
                floating?.let { s -> runCatching { open(s) } }
            } else restore()
        }

        private fun target(s: Saved): Rectangle? = if (sizeOnly) null else placeFor(s, screens(), setup())

        private val decorated get() = !frame.isUndecorated

        private fun open(s: Saved) {
            if (decorated) s.awtInsets?.let { seedInsets(it) }
            guessed = !decorated || s.awtInsets != null
            val o = if (sizeOnly) openingFor(s.copy(x = null, y = null), decorated, screens()) else openingFor(s, decorated, screens(), setup())
            if (o.x != null && o.y != null) frame.setBounds(o.x, o.y, o.width, o.height) else frame.setSize(o.width, o.height)
            if (o.maximized && !sizeOnly) frame.extendedState = frame.extendedState or Frame.MAXIMIZED_BOTH
            opened = o
        }

        /** The window is on screen (again): once it stands still it is set where it was left, and checked. */
        private fun restore() {
            runCatching { X11.windowId(frame) }.getOrNull()?.let { xid = it }
            settling?.stop()
            restored = false
            left = null
            val s = floating
            val o = opened
            opened = null
            if (s == null) { whenStill { restored = true }; return }
            if (frame.extendedState and Frame.MAXIMIZED_BOTH == Frame.MAXIMIZED_BOTH) { unmax = o != null; whenStill { restored = true }; return }
            // opened where it was left: what the frame shows against what was asked is learnt for next time, and the
            // check finds nothing to do. Shown again later (a tray app's window): it comes back where AWT kept it, which
            // is where it was; only checked (setting it first moved a window that stood right, 2026-11-27).
            if (o != null) whenStill { learn(o); asked = o.x?.let { Rectangle(it, o.y!!, o.width, o.height) }; correct(s, target(s), TRIES) }
            else whenStill { reshown(s) }
        }

        /**
         * Shown again: nobody could move it while hidden, so any difference is AWT's or the window manager's (seen:
         * a title bar off, and once the window manager's own place, 2026-11-27). Asked for again, as at an opening.
         */
        private fun reshown(s: Saved) {
            val want = target(s)
            val now = where()
            if (want != null && frame.extendedState == Frame.NORMAL && now != want) {
                val o = openingFor(s, decorated, screens(), setup())
                if (o.x != null && o.y != null) {
                    val r = Rectangle(o.x, o.y, o.width, o.height)
                    frame.bounds = r
                    asked = r
                    whenStill { correct(s, want, TRIES) }
                    return
                }
            }
            asked = frame.bounds
            correct(s, want, TRIES)
        }

        /** The difference between where the frame stands and what AWT was asked for at [o], kept for the next opening. */
        private fun learn(o: Opening) {
            if (frame.extendedState != Frame.NORMAL) return
            val now = runCatching { X11.frameRect(frame) }.getOrNull() ?: return
            // what AWT settled on for its title bar, for its guess next time (device pixels, as it keeps them)
            val i = if (decorated) runCatching {
                val t = frame.graphicsConfiguration.defaultTransform
                frame.insets.let { Insets(Math.round(it.top * t.scaleY).toInt(), Math.round(it.left * t.scaleX).toInt(), Math.round(it.bottom * t.scaleY).toInt(), Math.round(it.right * t.scaleX).toInt()) }
            }.getOrNull() else null
            // AWT guessed its title bar wrong this time (nothing learnt yet): the frame went where AWT's correction put
            // it, which is not where it goes once the guess is right. Then the frame's place is what was asked, and only
            // the title bar AWT does not count is added to the size (XWayland: 0 counted, the whole bar added).
            val d = if (guessed) Rectangle(if (o.x != null) now.x - o.x else 0, if (o.y != null) now.y - o.y!! else 0, now.width - o.width, now.height - o.height)
            else frame.bounds.let { Rectangle(0, 0, now.width - it.width, now.height - it.height) }
            if (listOf(d.x, d.y, d.width, d.height).any { kotlin.math.abs(it) > FRAME_MOST }) return
            val s = floating ?: return
            fun Saved.with() = learnt(decorated, d).let { if (i != null) it.copy(awtInsets = i) else it }
            floating = s.with()
            if (!sizeOnly) kept?.let { k -> val n = k.with(); if (n != k) { write(file, n); kept = n } }
        }

        /** Where the frame stands: the X server's word, else AWT's. */
        private fun where(): Rectangle = runCatching { X11.frameRect(frame) }.getOrNull() ?: frame.bounds

        private fun correct(s: Saved, want: Rectangle?, tries: Int) {
            val now = where()
            val dx = if (want != null) now.x - want.x else 0
            val dy = if (want != null) now.y - want.y else 0
            val dw = now.width - (want?.width ?: s.width)
            val dh = now.height - (want?.height ?: s.height)
            // the difference of a frame; a bigger one is the person's hand or the window manager's word
            val by = listOf(dx, dy, dw, dh).map { kotlin.math.abs(it) }
            val off = by.any { it > 1 } && by.all { it <= FRAME_MOST }
            if (off && tries > 0 && frame.extendedState == Frame.NORMAL) {
                val asked = asked ?: (want ?: Rectangle(now.x, now.y, s.width, s.height))
                val next = Rectangle(asked.x - dx, asked.y - dy, asked.width - dw, asked.height - dh)
                if (want != null) frame.bounds = next else frame.setSize(next.width, next.height)
                this.asked = next
                whenStill { correct(s, want, tries - 1) }
                return
            }
            asked = null
            left = where()
            if (maximized && !sizeOnly) { frame.extendedState = frame.extendedState or Frame.MAXIMIZED_BOTH; whenStill { restored = true } }
            else restored = true
        }
        private var asked: Rectangle? = null

        /** Runs [then] once the window's bounds have not changed for a moment (or it never stops). */
        private fun whenStill(then: () -> Unit) {
            settling?.stop()
            var last = where()
            var still = 0
            var ticks = 0
            settling = Timer(TICK) { e ->
                if (closed || !frame.isDisplayable) { (e.source as Timer).stop(); return@Timer }
                if (frame.isShowing) {
                    val b = where()
                    if (b == last) still++ else { still = 0; last = b }
                    if (still >= SETTLED_AFTER || ++ticks >= GIVE_UP_AFTER) { (e.source as Timer).stop(); runCatching(then) }
                }
            }.apply { start() }
        }

        private fun changed() { if (restored && !closed) beat.restart() }

        private fun save() {
            beat.stop()
            if (!restored || closed || sizeOnly || !frame.isShowing || backing) return
            val state = frame.extendedState
            if (state and Frame.ICONIFIED != 0) return
            // full screen is a moment, not a way of leaving the app
            if (runCatching { frame.graphicsConfiguration?.device?.fullScreenWindow === frame }.getOrDefault(false)) return
            val max = state and Frame.MAXIMIZED_BOTH == Frame.MAXIMIZED_BOTH
            if (!max && state == Frame.NORMAL) {
                val b = where()
                if (b != left && b.width >= MIN_SIDE && b.height >= MIN_SIDE) {
                    // kept with the screens it was left on: the same screens give it back exactly (placeFor)
                    floating = (floating ?: Saved(b.x, b.y, b.width, b.height, false)).copy(x = b.x, y = b.y, width = b.width, height = b.height, maximized = false,
                        setup = setup().takeIf { it.isNotEmpty() }, work = screens().takeIf { it.isNotEmpty() })
                    left = b
                }
            }
            maximized = max
            val f = floating ?: return
            val now = f.copy(maximized = max)
            if (now != kept) { write(file, now); kept = now }
        }

        override fun close() {
            if (closed) return
            runCatching { save() }
            closed = true
            beat.stop()
            settling?.stop()
            lift()
            frame.removeHierarchyListener(firstShow)
            frame.removeComponentListener(moves)
            frame.removeWindowStateListener(states)
            frame.removeWindowListener(closing)
        }
    }
}
