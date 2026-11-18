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
        fun XSendEvent(display: Pointer, window: NativeLong, propagate: Int, mask: NativeLong, event: Pointer): Int
        fun XFlush(display: Pointer): Int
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
