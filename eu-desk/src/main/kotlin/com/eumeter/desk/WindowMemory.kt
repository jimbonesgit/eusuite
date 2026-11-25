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
 * The kept place is a first guess before the window shows; once it is on
 * screen and has stopped moving it is set, where the frame landed is compared
 * with where it should be, and the difference is asked for again. Only after
 * that is anything saved. The same is done each time a hidden window (a tray
 * app's) is shown again, which is framed anew. (Where there is no X server to
 * ask, AWT's own bounds are the answer, as before.)
 *
 * Maximised is remembered as a state, never as a size: the size kept is the
 * one the window had while it floated, so un-maximising gives it back, in
 * its place, also after a restart.
 *
 * A place this computer's screens cannot show now (a monitor unplugged) is
 * brought into view for this run ([fit]); the kept place stays the person's
 * own until they move the window, so the monitor coming back gives it back.
 *
 * Plain AWT: no Compose (a Compose window is a java.awt.Frame).
 */
object WindowMemory {
    data class Saved(val x: Int?, val y: Int?, val width: Int, val height: Int, val maximized: Boolean) {
        val bounds: Rectangle? get() = if (x != null && y != null) Rectangle(x, y, width, height) else null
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
        return Saved(n("x"), n("y"), w, h, p.getProperty("maximized") == "true")
    }

    fun write(file: File, s: Saved) {
        val p = Properties()
        s.x?.let { p.setProperty("x", it.toString()) }
        s.y?.let { p.setProperty("y", it.toString()) }
        p.setProperty("width", s.width.toString())
        p.setProperty("height", s.height.toString())
        p.setProperty("maximized", s.maximized.toString())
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
        return Follower(frame, sizeOnly, file, read(file) ?: first).also { it.start() }
    }

    /** Everything here runs on the AWT thread. */
    private class Follower(val frame: Frame, val sizeOnly: Boolean, val file: File, saved: Saved?) : AutoCloseable {
        private var closed = false
        // what the window was while it floated: kept through a maximise, and through a screen that cannot show it
        private var floating = saved
        private var maximized = saved?.maximized ?: false
        // what the file holds
        private var kept = saved
        // nothing is saved until the window stands where it was left
        private var restored = false
        // where the restore left it: while it stands there, what is kept is what it was restored from
        private var left: Rectangle? = null
        private var settling: Timer? = null

        // a drag is many events, and a maximise is a size and a state in either order: looked at a beat after the last
        private val beat = Timer(400) { save() }.apply { isRepeats = false }

        private val moves = object : ComponentAdapter() {
            override fun componentResized(e: ComponentEvent?) = changed()
            override fun componentMoved(e: ComponentEvent?) = changed()
            override fun componentShown(e: ComponentEvent?) = restore()
            override fun componentHidden(e: ComponentEvent?) { settling?.stop(); restored = false }
        }
        private val states = WindowStateListener { changed() }
        // closing may end the program at once: what waits is written now
        private val closing = object : WindowAdapter() {
            override fun windowClosing(e: WindowEvent?) { runCatching { save() } }
        }

        fun start() {
            frame.addComponentListener(moves)
            frame.addWindowStateListener(states)
            frame.addWindowListener(closing)
            // the first guess, before the window is on screen
            if (!frame.isShowing) {
                floating?.let { runCatching { place(it) } }
            } else restore()
        }

        private fun target(s: Saved): Rectangle? = if (sizeOnly) null else s.bounds?.let { fit(it, screens()) }

        private fun place(s: Saved) {
            val b = target(s)
            if (b != null) frame.bounds = b
            else frame.size = sizeFor(s.width, s.height, s.bounds?.let { screens().firstOrNull() })
        }

        /** The window is on screen (again): once it stands still it is set where it was left, and checked. */
        private fun restore() {
            settling?.stop()
            restored = false
            left = null
            val s = floating
            if (s == null) { whenStill { restored = true }; return }
            if (frame.extendedState and Frame.MAXIMIZED_BOTH == Frame.MAXIMIZED_BOTH) { whenStill { restored = true }; return }
            whenStill { place(s); whenStill { correct(s, target(s), TRIES) } }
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
            val off = by.any { it > 1 } && by.all { it <= 80 }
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
            if (!restored || closed || sizeOnly || !frame.isShowing) return
            val state = frame.extendedState
            if (state and Frame.ICONIFIED != 0) return
            // full screen is a moment, not a way of leaving the app
            if (runCatching { frame.graphicsConfiguration?.device?.fullScreenWindow === frame }.getOrDefault(false)) return
            val max = state and Frame.MAXIMIZED_BOTH == Frame.MAXIMIZED_BOTH
            if (!max && state == Frame.NORMAL) {
                val b = where()
                if (b != left && b.width >= MIN_SIDE && b.height >= MIN_SIDE) { floating = Saved(b.x, b.y, b.width, b.height, false); left = b }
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
            frame.removeComponentListener(moves)
            frame.removeWindowStateListener(states)
            frame.removeWindowListener(closing)
        }
    }
}
