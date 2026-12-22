package com.eumeter.desk

import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.NativeLong
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.NativeLongByReference
import com.sun.jna.ptr.PointerByReference
import java.io.File

/**
 * OTHER PROGRAMS' WINDOWS on this X display: what is open, and bringing one
 * to the front. Plain Xlib through JNA, nothing installed: the window
 * manager's `_NET_CLIENT_LIST_STACKING` says what is open, each window's
 * `WM_CLASS` and `_NET_WM_PID` say whose it is, and an `_NET_ACTIVE_WINDOW`
 * client message asks the window manager to raise it (desktop switch
 * included).
 *
 * The plumbing only; WHICH window is a caller's choice (eumeter's app tiles
 * match by class and name, eumessages by executable). Until 2026-11-18 this
 * lived twice, in eumeter desktop's X11Windows and eumessages' Hand.kt.
 * Anywhere it cannot work — no X display, Wayland-only, another OS — it
 * finds no windows and raises nothing, and callers launch as before.
 */
object X11 {

    /** One open window: its id, WM_CLASS (instance name, class) and the process behind it. */
    class Win(val id: Long, val resName: String, val resClass: String, val pid: Long) {
        /** The canonical path of the process's executable, when readable. */
        val exe: String? get() = if (pid > 0) runCatching { File("/proc/$pid/exe").canonicalPath }.getOrNull() else null
    }

    /** Possible on this machine at all: Linux with an X display to talk to. */
    fun possible(): Boolean =
        !System.getProperty("os.name", "").lowercase().let { it.contains("win") || it.contains("mac") } &&
            !System.getenv("DISPLAY").isNullOrBlank()

    /** The open windows, bottom to top. Empty when not possible. */
    fun windows(): List<Win> = withDisplay(emptyList()) { x, display, root -> clientList(x, display, root) }

    /** Asks the window manager to bring window [id] forward. */
    fun activate(id: Long): Boolean = withDisplay(false) { x, display, root -> activate(x, display, root, id) }

    /** The topmost window [choose] picks comes forward; false when none (or no display). */
    fun raise(choose: (List<Win>) -> Win?): Boolean = withDisplay(false) { x, display, root ->
        val w = choose(clientList(x, display, root)) ?: return@withDisplay false
        activate(x, display, root, w.id)
    }

    /** The topmost window of the program [exe] (or one beside it in its folder) comes forward. */
    fun raiseExe(exe: String): Boolean {
        val dir = File(exe).parent ?: return false
        return raise { ws ->
            ws.asReversed().firstOrNull { w -> w.exe?.let { it == exe || File(it).parent == dir } == true }
        }
    }

    /**
     * Where [w]'s frame stands on the screen, title bar and all, in the units AWT uses (scaled pixels); null where
     * the X server cannot say (no X display, not shown). The X server's own word: AWT's is not to be trusted about
     * the title bar (see [WindowMemory]).
     */
    fun frameRect(w: java.awt.Window): java.awt.Rectangle? {
        if (!w.isShowing) return null
        val id = runCatching { Native.getWindowID(w) }.getOrNull()?.takeIf { it != 0L } ?: return null
        val t = w.graphicsConfiguration?.defaultTransform ?: return null
        val sx = t.scaleX.takeIf { it > 0 } ?: return null
        val sy = t.scaleY.takeIf { it > 0 } ?: return null
        return withDisplay(null) { x, display, root ->
            val win = NativeLong(id)
            val geo = List(7) { Memory(8).also { m -> m.clear() } }
            if (x.XGetGeometry(display, win, geo[0], geo[1], geo[2], geo[3], geo[4], geo[5], geo[6]) == 0) return@withDisplay null
            if (x.XTranslateCoordinates(display, win, root, 0, 0, geo[1], geo[2], geo[0]) == 0) return@withDisplay null
            // left, right, top, bottom
            val ext = longs(x, display, win, "_NET_FRAME_EXTENTS").takeIf { it.size == 4 } ?: listOf(0L, 0L, 0L, 0L)
            fun px(v: Long, by: Double) = Math.round(v / by).toInt()
            java.awt.Rectangle(
                px(geo[1].getInt(0) - ext[0], sx), px(geo[2].getInt(0) - ext[2], sy),
                px(geo[3].getInt(0) + ext[0] + ext[1], sx), px(geo[4].getInt(0) + ext[2] + ext[3], sy),
            )
        }
    }

    /**
     * The part of each screen a window may use — the bar and the dock left out — as the window manager itself
     * says it, a rectangle per screen in X's pixels (`_GTK_WORKAREAS_D<desktop>`, which mutter keeps). Empty where
     * the manager does not say (another desktop, no X): Java's own insets are the only word then, and with several
     * screens they are not to be trusted ([PopPlace]).
     */
    fun workAreas(): List<java.awt.Rectangle> = withDisplay(emptyList()) { x, display, root ->
        val desk = longs(x, display, root, "_NET_CURRENT_DESKTOP").firstOrNull() ?: 0L
        longs(x, display, root, "_GTK_WORKAREAS_D$desk").chunked(4).filter { it.size == 4 }
            .map { java.awt.Rectangle(it[0].toInt(), it[1].toInt(), it[2].toInt(), it[3].toInt()) }
    }

    /** Window [id] see-through ([on]) or as it is, by the window manager's own opacity (`_NET_WM_WINDOW_OPACITY`); false where it cannot be asked. */
    fun veil(id: Long, on: Boolean): Boolean {
        return withDisplay(false) { x, d, _ ->
            val atom = x.XInternAtom(d, "_NET_WM_WINDOW_OPACITY", 0)
            if (on) {
                val v = Memory(8).also { it.setLong(0, 0L) }
                x.XChangeProperty(d, NativeLong(id), atom, NativeLong(XA_CARDINAL), 32, 0, v, 1)
            } else x.XDeleteProperty(d, NativeLong(id), atom)
            x.XFlush(d)
            true
        }
    }
    private const val XA_CARDINAL = 6L

    // ── one window of this program's, asked of the window manager ──────────

    /** The directions of [moveResize], as EWMH numbers them. */
    const val TOP_LEFT = 0; const val TOP = 1; const val TOP_RIGHT = 2; const val RIGHT = 3
    const val BOTTOM_RIGHT = 4; const val BOTTOM = 5; const val BOTTOM_LEFT = 6; const val LEFT = 7; const val MOVE = 8

    private fun idOf(w: java.awt.Window): Long? = runCatching { Native.getWindowID(w) }.getOrNull()?.takeIf { it != 0L }

    /** [w]'s X id, once it has one. */
    fun windowId(w: java.awt.Window): Long? = idOf(w)

    private fun pointer(w: java.awt.Window): Pair<Long, Long>? = runCatching {
        val p = java.awt.MouseInfo.getPointerInfo().location
        val t = w.graphicsConfiguration.defaultTransform
        Math.round(p.x * t.scaleX) to Math.round(p.y * t.scaleY)
    }.getOrNull()

    /**
     * The window manager moves or resizes [w] with the pointer, from a press
     * on it: a window that draws its own bar gets the desktop's moving,
     * snapping, tiling and edge resizing (GNOME on XWayland, run 2026-11-24).
     */
    fun moveResize(w: java.awt.Window, direction: Int): Boolean {
        val id = idOf(w) ?: return false
        val (px, py) = pointer(w) ?: return false
        return withDisplay(false) { x, d, root -> message(x, d, root, id, "_NET_WM_MOVERESIZE", px, py, direction.toLong(), 1, 1) }
    }

    /** The desktop's own window menu for [w], at the pointer. */
    fun windowMenu(w: java.awt.Window): Boolean {
        val id = idOf(w) ?: return false
        val (px, py) = pointer(w) ?: return false
        return withDisplay(false) { x, d, root -> message(x, d, root, id, "_GTK_SHOW_WINDOW_MENU", 0, px, py) }
    }

    /** [w] stands in for a page of window [host] (0: of none the X server knows): above it, and not a window of its own in the task list; null: ordinary again. */
    fun asPageOf(w: java.awt.Window, host: Long?) {
        val id = idOf(w) ?: return
        withDisplay(Unit) { x, d, root ->
            val atom = x.XInternAtom(d, "WM_TRANSIENT_FOR", 0)
            if (host != null && host != 0L) {
                val v = Memory(8).also { it.setLong(0, host) }
                x.XChangeProperty(d, NativeLong(id), atom, NativeLong(XA_WINDOW), 32, 0, v, 1)
            } else x.XDeleteProperty(d, NativeLong(id), atom)
            fun a(n: String) = x.XInternAtom(d, n, 0).toLong()
            message(x, d, root, id, "_NET_WM_STATE", if (host != null) 1 else 0, a("_NET_WM_STATE_SKIP_TASKBAR"), a("_NET_WM_STATE_SKIP_PAGER"), 1)
        }
    }

    private const val XA_WINDOW = 33L

    /** A client message about [id] to the root window, as a program asks the window manager. */
    private fun message(x: Xlib, display: Pointer, root: NativeLong, id: Long, type: String, vararg data: Long): Boolean {
        val ev = Memory(24L * 8).also { it.clear() }
        ev.setInt(0, CLIENT_MESSAGE)
        ev.setInt(16, 1)
        ev.setPointer(24, display)
        ev.setLong(32, id)
        ev.setLong(40, x.XInternAtom(display, type, 0).toLong())
        ev.setInt(48, 32)
        data.take(5).forEachIndexed { i, v -> ev.setLong(56L + 8 * i, v) }
        val sent = x.XSendEvent(display, root, 0, NativeLong(SUBSTRUCTURE_REDIRECT or SUBSTRUCTURE_NOTIFY), ev)
        x.XFlush(display)
        return sent != 0
    }

    // ── following another program's window ─────────────────────────────────

    /** A connection of its own, for [WindowFollow]; its windows may vanish at any moment, which is never an error here. */
    class Watch internal constructor(private val x: Any, private val display: Pointer, private val root: NativeLong) : AutoCloseable {
        private val lib get() = x as Xlib
        private val geo = List(7) { Memory(8).also { m -> m.clear() } }

        /** The inside of window [id] on the screen, in pixels; null when it is gone. */
        @Synchronized
        fun inside(id: Long): java.awt.Rectangle? {
            val w = NativeLong(id)
            if (lib.XGetGeometry(display, w, geo[0], geo[1], geo[2], geo[3], geo[4], geo[5], geo[6]) == 0) return null
            val ww = geo[3].getInt(0); val h = geo[4].getInt(0)
            if (lib.XTranslateCoordinates(display, w, root, 0, 0, geo[1], geo[2], geo[0]) == 0) return null
            return java.awt.Rectangle(geo[1].getInt(0), geo[2].getInt(0), ww, h)
        }

        @Synchronized
        fun put(id: Long, r: java.awt.Rectangle) {
            lib.XMoveResizeWindow(display, NativeLong(id), r.x, r.y, r.width.coerceAtLeast(1), r.height.coerceAtLeast(1))
            lib.XFlush(display)
        }

        @Synchronized
        override fun close() { forget(display); runCatching { lib.XCloseDisplay(display) } }
    }

    fun watch(): Watch? {
        if (!possible()) return null
        val x = xlib ?: return null
        val d = runCatching { x.XOpenDisplay(null) }.getOrNull() ?: return null
        quiet(x, d)
        return Watch(x, d, x.XDefaultRootWindow(d))
    }

    // ── a drag out of one of our windows, onto a Wayland program ───────────────────────

    /**
     * THE COMPOSITOR'S STAND-IN FOR A DROP, PUT WHERE THE POINTER IS (found 2026-12-21, for eufiles: Jim, "from eufiles
     * dragdrop … it just doesnt go", on a dense screen). Our windows are X programs under GNOME's Wayland. When one drags
     * something over a Wayland program, mutter maps a window of its own for the drag to land on (XDND needs an X window
     * under the pointer) and hands the drop on. With the screen at a scale other than 1 and X programs drawing at the
     * screen's own pixels (`xwayland-native-scaling`), mutter puts that window at the Wayland program's place counted in
     * the desktop's units while the pointer is counted in pixels: at 2 it lies at half the distance and half the size
     * (measured: the window under the pointer at 2486,1004, the stand-in at 900,40 690×900). The drag finds nothing under
     * the pointer and the drop goes nowhere, except near the screen's top left corner.
     *
     * [cover], called as the drag moves: where a stand-in is mapped and the pointer is not in it, it is made to cover the
     * screen. Mutter maps it only while the pointer is over a Wayland program and takes it away again itself, so that is
     * what it should have been. Where mutter is right (scale 1, or a mutter that has this put right) nothing is touched;
     * where there is no mutter nothing is found. Never an error to the caller.
     */
    class DropPeers internal constructor(private val x: Any, private val display: Pointer, private val root: NativeLong) : AutoCloseable {
        private val lib get() = x as Xlib
        private var peers: List<Long>? = null
        private val attrs = Memory(192).also { it.clear() }
        private val out = List(7) { Memory(8).also { m -> m.clear() } }
        /** How many times a stand-in had to be put right. */
        @Volatile var moved = 0; private set

        @Synchronized
        fun cover(): Boolean = runCatching {
            val ids = peers ?: find().also { peers = it }
            var did = false
            for (id in ids) {
                val w = NativeLong(id)
                if (lib.XGetWindowAttributes(display, w, attrs) == 0 || attrs.getInt(MAP_STATE) != VIEWABLE) continue
                if (lib.XQueryPointer(display, root, out[0], out[1], out[2], out[3], out[4], out[5], out[6]) == 0) continue
                val px = out[2].getInt(0); val py = out[3].getInt(0)
                val gx = attrs.getInt(0); val gy = attrs.getInt(4); val gw = attrs.getInt(8); val gh = attrs.getInt(12)
                if (px >= gx && px < gx + gw && py >= gy && py < gy + gh) continue
                val screen = lib.XDefaultScreen(display)
                lib.XMoveResizeWindow(display, w, 0, 0, lib.XDisplayWidth(display, screen), lib.XDisplayHeight(display, screen))
                did = true; moved++
            }
            if (did) lib.XSync(display, 0)
            did
        }.getOrDefault(false)

        /** Mutter's stand-ins: its own top windows (the same owner as its "guard window") that take drops and are not managed. */
        private fun find(): List<Long> {
            val kids = PointerByReference(); val n = IntByReference()
            if (lib.XQueryTree(display, root, out[0], out[1], kids, n) == 0) return emptyList()
            val p = kids.value ?: return emptyList()
            val ids = try { if (NativeLong.SIZE == 8) p.getLongArray(0, n.value).toList() else p.getIntArray(0, n.value).map { it.toLong() and 0xffffffffL } } finally { lib.XFree(p) }
            val guard = ids.firstOrNull { bytes(lib, display, NativeLong(it), "WM_NAME")?.toString(Charsets.ISO_8859_1) == "mutter guard window" } ?: return emptyList()
            return ids.filter { id ->
                (id xor guard) < 0x200000L && lib.XGetWindowAttributes(display, NativeLong(id), attrs) != 0 && attrs.getInt(OVERRIDE_REDIRECT) != 0 &&
                    property(lib, display, NativeLong(id), "XdndAware")?.also { lib.XFree(it.first) } != null
            }
        }

        @Synchronized
        override fun close() { forget(display); runCatching { lib.XCloseDisplay(display) } }

        private companion object {
            // XWindowAttributes, 64-bit: x, y, width, height at 0, 4, 8, 12; map_state at 92; override_redirect at 120
            const val MAP_STATE = 92L; const val OVERRIDE_REDIRECT = 120L; const val VIEWABLE = 2
        }
    }

    /** For one drag out of a window of ours; null where it cannot be (no X display). Close it when the drag ends. */
    fun dropPeers(): DropPeers? {
        if (!possible() || NativeLong.SIZE != 8) return null
        val x = xlib ?: return null
        val d = runCatching { x.XOpenDisplay(null) }.getOrNull() ?: return null
        quiet(x, d)
        return DropPeers(x, d, x.XDefaultRootWindow(d))
    }

    /** Xlib ends the program on an error nobody handles (a window that closed as it was asked about): on our own connections it is nothing. */
    private interface OnError : com.sun.jna.Callback { fun invoke(display: Pointer?, event: Pointer?): Int }
    private val ours = java.util.concurrent.ConcurrentHashMap.newKeySet<Pointer>()
    private var handler: OnError? = null          // kept: the X library calls it
    private var before: Pointer? = null

    @Synchronized
    private fun quiet(x: Xlib, d: Pointer) {
        ours.add(d)
        if (handler != null) return
        val h = object : OnError {
            override fun invoke(display: Pointer?, event: Pointer?): Int {
                if (display != null && display in ours) return 0
                val b = before ?: return 0
                return com.sun.jna.Function.getFunction(b).invokeInt(arrayOf(display, event))
            }
        }
        handler = h
        before = x.XSetErrorHandler(h)
    }
    private fun forget(d: Pointer) { ours.remove(d) }

    // ── Xlib plumbing ──────────────────────────────────────────────────────

    @Suppress("FunctionName")
    private interface Xlib : Library {
        fun XOpenDisplay(name: String?): Pointer?
        fun XCloseDisplay(display: Pointer): Int
        fun XDefaultRootWindow(display: Pointer): NativeLong
        fun XInternAtom(display: Pointer, name: String, onlyIfExists: Int): NativeLong
        fun XGetWindowProperty(
            display: Pointer, window: NativeLong, property: NativeLong, offset: NativeLong, length: NativeLong,
            delete: Int, requestedType: NativeLong, actualType: NativeLongByReference, actualFormat: IntByReference,
            itemCount: NativeLongByReference, bytesAfter: NativeLongByReference, data: PointerByReference,
        ): Int
        fun XFree(data: Pointer): Int
        fun XSetErrorHandler(handler: com.sun.jna.Callback): Pointer?
        fun XMoveResizeWindow(display: Pointer, window: NativeLong, x: Int, y: Int, width: Int, height: Int): Int
        fun XDeleteProperty(display: Pointer, window: NativeLong, property: NativeLong): Int
        fun XChangeProperty(
            display: Pointer, window: NativeLong, property: NativeLong, type: NativeLong, format: Int, mode: Int, data: Pointer, count: Int,
        ): Int
        fun XGetGeometry(
            display: Pointer, drawable: NativeLong, root: Pointer, x: Pointer, y: Pointer,
            width: Pointer, height: Pointer, border: Pointer, depth: Pointer,
        ): Int
        fun XTranslateCoordinates(
            display: Pointer, from: NativeLong, to: NativeLong, x: Int, y: Int, toX: Pointer, toY: Pointer, child: Pointer,
        ): Int
        fun XSendEvent(display: Pointer, window: NativeLong, propagate: Int, mask: NativeLong, event: Pointer): Int
        fun XFlush(display: Pointer): Int
        fun XSync(display: Pointer, discard: Int): Int
        fun XQueryTree(display: Pointer, window: NativeLong, root: Pointer, parent: Pointer, children: PointerByReference, count: IntByReference): Int
        fun XGetWindowAttributes(display: Pointer, window: NativeLong, attributes: Pointer): Int
        fun XQueryPointer(display: Pointer, window: NativeLong, root: Pointer, child: Pointer, rootX: Pointer, rootY: Pointer, winX: Pointer, winY: Pointer, mask: Pointer): Int
        fun XDefaultScreen(display: Pointer): Int
        fun XDisplayWidth(display: Pointer, screen: Int): Int
        fun XDisplayHeight(display: Pointer, screen: Int): Int
    }

    private val xlib: Xlib? by lazy { runCatching { Native.load("X11", Xlib::class.java) }.getOrNull() }

    private const val ANY_PROPERTY_TYPE = 0L
    private const val CLIENT_MESSAGE = 33
    private const val SUBSTRUCTURE_NOTIFY = 1L shl 19
    private const val SUBSTRUCTURE_REDIRECT = 1L shl 20

    private inline fun <T> withDisplay(otherwise: T, block: (Xlib, Pointer, NativeLong) -> T): T {
        if (!possible()) return otherwise
        val x = xlib ?: return otherwise
        val display = runCatching { x.XOpenDisplay(null) }.getOrNull() ?: return otherwise
        try {
            return block(x, display, x.XDefaultRootWindow(display))
        } catch (_: Throwable) {
            return otherwise
        } finally {
            runCatching { x.XCloseDisplay(display) }
        }
    }

    private fun clientList(x: Xlib, display: Pointer, root: NativeLong): List<Win> {
        val ids = longs(x, display, root, "_NET_CLIENT_LIST_STACKING").ifEmpty { longs(x, display, root, "_NET_CLIENT_LIST") }
        return ids.map { id ->
            val w = NativeLong(id)
            val cls = bytes(x, display, w, "WM_CLASS")?.toString(Charsets.ISO_8859_1)?.split('\u0000')?.filter { it.isNotEmpty() }.orEmpty()
            val pid = longs(x, display, w, "_NET_WM_PID").firstOrNull() ?: 0L
            Win(id, cls.getOrElse(0) { "" }, cls.getOrElse(1) { "" }, pid)
        }
    }

    private fun longs(x: Xlib, display: Pointer, window: NativeLong, property: String): List<Long> {
        val (ptr, n, format) = property(x, display, window, property) ?: return emptyList()
        try {
            if (format != 32 || n <= 0) return emptyList()
            // Xlib hands 32-bit items back as C longs: 8 bytes each on a 64-bit JVM.
            return if (NativeLong.SIZE == 8) ptr.getLongArray(0, n).toList() else ptr.getIntArray(0, n).map { it.toLong() and 0xffffffffL }
        } finally { x.XFree(ptr) }
    }

    private fun bytes(x: Xlib, display: Pointer, window: NativeLong, property: String): ByteArray? {
        val (ptr, n, format) = property(x, display, window, property) ?: return null
        try {
            if (format != 8 || n <= 0) return null
            return ptr.getByteArray(0, n)
        } finally { x.XFree(ptr) }
    }

    /** (data, item count, format) of [property], or null when absent. */
    private fun property(x: Xlib, display: Pointer, window: NativeLong, property: String): Triple<Pointer, Int, Int>? {
        val atom = x.XInternAtom(display, property, 1)
        if (atom.toLong() == 0L) return null
        val type = NativeLongByReference(); val format = IntByReference()
        val count = NativeLongByReference(); val after = NativeLongByReference(); val data = PointerByReference()
        val ok = runCatching {
            x.XGetWindowProperty(
                display, window, atom, NativeLong(0), NativeLong(1L shl 20), 0, NativeLong(ANY_PROPERTY_TYPE),
                type, format, count, after, data,
            )
        }.getOrDefault(1)
        val ptr = data.value
        if (ok != 0 || ptr == null) return null
        val n = count.value.toLong().toInt()
        if (n <= 0) { x.XFree(ptr); return null }
        return Triple(ptr, n, format.value)
    }

    /** `_NET_ACTIVE_WINDOW` to the root, as a pager would: source 2, no timestamp, no requestor. */
    private fun activate(x: Xlib, display: Pointer, root: NativeLong, window: Long): Boolean {
        val atom = x.XInternAtom(display, "_NET_ACTIVE_WINDOW", 0)
        if (atom.toLong() == 0L) return false
        // XEvent is a union 24 longs wide; the ClientMessage fields sit at
        // the 64-bit offsets written here. type @0, serial @8, send_event @16,
        // display @24, window @32, message_type @40, format @48, data.l @56.
        val ev = Memory(24L * 8).also { it.clear() }
        ev.setInt(0, CLIENT_MESSAGE)
        ev.setLong(8, 0L)
        ev.setInt(16, 1)
        ev.setPointer(24, display)
        ev.setLong(32, window)
        ev.setLong(40, atom.toLong())
        ev.setInt(48, 32)
        ev.setLong(56, 2L)      // source: a pager / direct user action
        ev.setLong(64, 0L)      // timestamp: CurrentTime
        ev.setLong(72, 0L)      // the requestor's currently active window: none
        val sent = x.XSendEvent(display, root, 0, NativeLong(SUBSTRUCTURE_REDIRECT or SUBSTRUCTURE_NOTIFY), ev)
        x.XFlush(display)
        return sent != 0
    }
}
