package com.eumeter.desktop.ui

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
 * THE OPEN WINDOW, NOT ANOTHER ONE (Jim, 2026-11-07: "open existing
 * instance of an app instead of new one from those buttons"). An app tile
 * on the desktop asks here first: if the program the tile launches already
 * has a window on this X display, the topmost one is brought to the front
 * and nothing is started; only without one does the command run.
 *
 * Plain Xlib through JNA, nothing installed: the window manager's own
 * `_NET_CLIENT_LIST_STACKING` says what is open, each window's `WM_CLASS`
 * and `_NET_WM_PID` say whose it is, and an `_NET_ACTIVE_WINDOW` client
 * message asks the window manager to raise it (desktop switch included).
 * A window belongs to the tile's program when its class matches the menu
 * entry's StartupWMClass, its id or the command's program name, or when
 * the process behind it IS that program (snaps and flatpaks dress their
 * classes up; the executable's name does not lie). Anywhere this cannot
 * work — no X display, Wayland-only, another OS — it says "no window" and
 * the launch goes ahead as before.
 */
internal object X11Windows {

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

    private val xlib: Xlib? by lazy {
        runCatching { Native.load("X11", Xlib::class.java) }.getOrNull()
    }

    private const val ANY_PROPERTY_TYPE = 0L
    private const val CLIENT_MESSAGE = 33
    private const val SUBSTRUCTURE_NOTIFY = 1L shl 19
    private const val SUBSTRUCTURE_REDIRECT = 1L shl 20

    private class Win(val id: Long, val resName: String, val resClass: String, val pid: Long)

    /** Possible on this machine at all: Linux with an X display to talk to. */
    private fun possible(): Boolean =
        !System.getProperty("os.name", "").lowercase().let { it.contains("win") || it.contains("mac") } &&
            !System.getenv("DISPLAY").isNullOrBlank()

    /**
     * Bring the window of the program [target] launches to the front.
     * True when one was found and asked to come forward; false otherwise
     * (then the caller launches as before).
     */
    fun focusExisting(target: String): Boolean {
        if (!possible()) return false
        val keys = keysFor(target)
        if (keys.isEmpty()) return false
        val x = xlib ?: return false
        val display = runCatching { x.XOpenDisplay(null) }.getOrNull() ?: return false
        try {
            val root = x.XDefaultRootWindow(display)
            val windows = clientList(x, display, root)
            // The best-fitting window, topmost among equals (the stacking
            // list is bottom-to-top): a window NAMED for the program over
            // one merely of its class — a browser's own window, not the web
            // app it also draws under the same class.
            val match = windows.asReversed()
                .map { w -> w to fit(w, keys) }
                .filter { it.second > 0 }
                .maxByOrNull { it.second }?.first ?: return false
            return activate(x, display, root, match.id)
        } finally {
            runCatching { x.XCloseDisplay(display) }
        }
    }

    /** For a probe or a test: what is open, as (class, name, pid). Empty when not possible. */
    fun openWindows(): List<Triple<String, String, Long>> {
        if (!possible()) return emptyList()
        val x = xlib ?: return emptyList()
        val display = runCatching { x.XOpenDisplay(null) }.getOrNull() ?: return emptyList()
        try {
            return clientList(x, display, x.XDefaultRootWindow(display)).map { Triple(it.resClass, it.resName, it.pid) }
        } finally {
            runCatching { x.XCloseDisplay(display) }
        }
    }

    // ── whose window is it ─────────────────────────────────────────────────

    private val WRAPPERS = setOf("env", "sh", "bash", "flatpak", "snap", "run", "exec", "nohup", "setsid", "gtk-launch", "gio", "launch")

    /** Lower-case names a window of [target]'s program may carry. */
    internal fun keysFor(target: String): Set<String> {
        val t = target.trim()
        if (t.isEmpty()) return emptySet()
        val keys = LinkedHashSet<String>()
        val app = DesktopApps.byExec(t)
        app?.wmClass?.let { keys += it.lowercase() }
        app?.id?.let { keys += it.lowercase() }
        // The program the command names, past wrappers ("flatpak run org.x.Y", "env FOO=1 code").
        val words = t.split(Regex("\\s+")).map { it.trim('"', '\'') }.filter { it.isNotBlank() }
        val program = words.firstOrNull { w -> !w.contains('=') && File(w).name.lowercase() !in WRAPPERS && !w.startsWith("-") }
        program?.let { keys += File(it).name.lowercase() }
        // A flatpak id is the whole reverse-DNS word; keep its last part too ("org.mozilla.firefox" → "firefox").
        keys.toList().forEach { k -> if (k.contains('.')) keys += k.substringAfterLast('.') }
        keys.removeAll(setOf("", "eumeter"))
        return keys
    }

    /** How well [w] fits [keys]: 0 = not its window; higher = surer. */
    private fun fit(w: Win, keys: Set<String>): Int {
        if (w.resClass.equals("eumeter", true)) return 0
        val name = w.resName.lowercase()
        val cls = w.resClass.lowercase()
        if (name in keys) return 4
        if (cls in keys) return 3
        // Snap classes read "code_code", "firefox_firefox": any part is the name.
        if (listOf(name, cls).any { n -> n.split('_', '.', '-').any { part -> part.length >= 3 && part in keys } }) return 2
        // The process itself: its executable or first argument.
        if (w.pid > 0) {
            val exe = runCatching { File("/proc/${w.pid}/exe").canonicalFile.name.lowercase() }.getOrNull()
            if (exe != null && exe in keys) return 1
            val arg0 = runCatching { File("/proc/${w.pid}/cmdline").readBytes().toString(Charsets.UTF_8).split('\u0000').firstOrNull() }
                .getOrNull()?.let { File(it).name.lowercase() }
            if (arg0 != null && arg0 in keys) return 1
        }
        return 0
    }

    // ── Xlib plumbing ──────────────────────────────────────────────────────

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
