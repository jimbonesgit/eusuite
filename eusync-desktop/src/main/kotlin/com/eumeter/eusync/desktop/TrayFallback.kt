package com.eumeter.eusync.desktop

import com.sun.jna.Callback
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.NativeLong
import com.sun.jna.Pointer
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * NO LEGACY GHOST, WHATEVER THE BUS DOES.
 *
 * The second eusync icon at login (Jim, 2026-09-16 and again 2026-09-21:
 * "2 tray icons on boot — both visible even right now") is drawn by
 * libayatana-appindicator itself. The library has a fallback: whenever it
 * believes there is no StatusNotifier watcher — the name has no owner when
 * it first looks, the name vanishes, the watcher proxy cannot be built, or
 * RegisterStatusNotifierItem comes back as an error — it waits 100 ms and
 * draws a legacy GtkStatusIcon, an XEmbed window in the top bar. GNOME's
 * appindicator extension hosts XEmbed icons too, so that icon is SHOWN, and
 * the library only takes it down again on its own NEXT successful
 * registration. On 2026-09-21 the X tree held exactly that window — 16x16,
 * mapped, WM_CLASS = dorkbox's indicator id — beside the live SNI item with
 * the same id, and it survived a whole day of icon changes, each of which
 * re-registers. So whatever tripped the fallback at login also left the
 * library without a working watcher proxy afterwards. Which trigger it was
 * cannot be read back: dorkbox mutes GLib's default log handler for the life
 * of the tray, so the library's own warning never reached any log, and the
 * wait for the watcher in [TrayHost] — which does hold — did not stop it.
 *
 * The fallback is a class virtual function that the library checks for NULL
 * before calling. Clearing that slot on the class, before the first
 * indicator is created, means the library cannot draw the legacy icon on
 * ANY trigger. Nothing is lost on GNOME: without the extension there is no
 * XEmbed host either, so the fallback icon was never visible there.
 *
 * The write is guarded. The two slots (fallback, unfallback) must currently
 * hold code addresses inside the appindicator library's own executable
 * mapping; if not, the layout is not the one the installed typelib
 * describes and nothing is touched.
 *
 * And the next boot is made observable ([observe]): the indicator's
 * `connection-changed` signal is logged, GLib warnings are captured into
 * eusync.log past dorkbox's mute, and 15 s after creation the X tree is
 * checked for a legacy window — so the log says what happened instead of
 * anyone guessing.
 */
object TrayFallback {
    /** Byte offsets in AppIndicatorClass, read from the installed typelib. */
    const val FALLBACK_OFFSET = 200L
    const val UNFALLBACK_OFFSET = 208L

    private interface Ayatana : Library {
        fun app_indicator_get_type(): NativeLong
    }

    private interface GObjectLib : Library {
        fun g_type_class_ref(type: NativeLong): Pointer?
    }

    private interface ConnectionChanged : Callback {
        fun callback(indicator: Pointer?, connected: Int, data: Pointer?)
    }

    /** Native callbacks must outlive the call that registered them. */
    private val keep = CopyOnWriteArrayList<Any>()

    /**
     * Clear the library's fallback hook. Returns one line for the log.
     * Never throws: a library that cannot be found or a layout that is not
     * recognised leaves everything as it was.
     */
    fun disable(): String = runCatching {
        val lib = load(
            Ayatana::class.java,
            "libayatana-appindicator3.so.1", "libappindicator3.so.1",
            "ayatana-appindicator3", "appindicator3",
        ) ?: return "tray: legacy fallback left in place — appindicator library not found"
        val gobject = load(GObjectLib::class.java, "libgobject-2.0.so.0", "gobject-2.0")
            ?: return "tray: legacy fallback left in place — gobject library not found"
        val klass = gobject.g_type_class_ref(lib.app_indicator_get_type())
            ?: return "tray: legacy fallback left in place — no class for the indicator type"
        val fallback = Pointer.nativeValue(klass.getPointer(FALLBACK_OFFSET))
        val unfallback = Pointer.nativeValue(klass.getPointer(UNFALLBACK_OFFSET))
        val maps = runCatching { File("/proc/self/maps").readLines() }.getOrDefault(emptyList())
        if (fallback == 0L && pointersInsideLibrary(maps, "appindicator3", unfallback)) {
            return "tray: legacy fallback already disabled"
        }
        if (!pointersInsideLibrary(maps, "appindicator3", fallback, unfallback)) {
            return "tray: legacy fallback left in place — class layout not recognised"
        }
        klass.setPointer(FALLBACK_OFFSET, null)
        "tray: legacy fallback disabled"
    }.getOrElse { "tray: legacy fallback left in place — ${it.javaClass.simpleName}: ${it.message}" }

    /**
     * Are all [addresses] inside an executable mapping of the library whose
     * path contains [libraryHint]? [maps] is /proc/self/maps, one line each.
     * A null slot never qualifies.
     */
    fun pointersInsideLibrary(maps: List<String>, libraryHint: String, vararg addresses: Long): Boolean {
        if (addresses.isEmpty()) return false
        val ranges = maps.mapNotNull { line ->
            val parts = line.trim().split(Regex("\\s+"), limit = 6)
            if (parts.size < 6 || !parts[5].contains(libraryHint) || 'x' !in parts[1]) return@mapNotNull null
            val bounds = parts[0].split('-')
            if (bounds.size != 2) return@mapNotNull null
            val start = bounds[0].toULongOrNull(16) ?: return@mapNotNull null
            val end = bounds[1].toULongOrNull(16) ?: return@mapNotNull null
            start to end
        }
        return addresses.all { address ->
            val u = address.toULong()
            u != 0uL && ranges.any { (start, end) -> u >= start && u < end }
        }
    }

    /**
     * Make the tray's fate readable in eusync.log: connection changes as the
     * library reports them, GLib warnings dorkbox would otherwise swallow,
     * and — 15 s on — whether a legacy XEmbed window exists at all.
     */
    fun observe(tray: dorkbox.systemTray.SystemTray, note: (String) -> Unit) {
        val connected = AtomicBoolean(false)
        runCatching { hookConnection(tray, connected, note) }
            .onFailure { note("tray: connection watch unavailable — ${it.javaClass.simpleName}: ${it.message}") }
        runCatching { captureGlibWarnings(note) }
            .onFailure { note("tray: GLib warning capture unavailable — ${it.javaClass.simpleName}: ${it.message}") }
        Thread({
            runCatching { Thread.sleep(15_000L) }
            if (!connected.get()) note("tray: indicator has not reported a StatusNotifier connection 15 s after creation")
            legacyWindow()?.let { note("tray: a legacy XEmbed tray window exists — the library fell back: $it") }
        }, "eusync-tray-check").apply { isDaemon = true; start() }
    }

    private fun hookConnection(tray: dorkbox.systemTray.SystemTray, seenConnected: AtomicBoolean, note: (String) -> Unit) {
        val inner: Any = tray.menu
        val field = inner.javaClass.getDeclaredField("appIndicator").apply { isAccessible = true }
        val struct = field.get(inner) as? com.sun.jna.Structure
            ?: throw IllegalStateException("no native indicator behind the tray")
        val instance = struct.pointer
        // The library emits connection-changed(TRUE) on EVERY successful
        // registration, and it registers again on every icon change — so
        // only transitions are written down, not every frame.
        var last: Boolean? = null
        val cb = object : ConnectionChanged {
            override fun callback(indicator: Pointer?, connected: Int, data: Pointer?) {
                runCatching {
                    val now = connected != 0
                    if (now) seenConnected.set(true)
                    if (last == now) return
                    last = now
                    note(
                        if (now) "tray: indicator connected to the StatusNotifier watcher"
                        else "tray: indicator LOST the StatusNotifier watcher",
                    )
                }
            }
        }
        keep += cb
        dorkbox.jna.linux.GObject.g_signal_connect_object(instance, "connection-changed", cb, null, 0)
    }

    private val seen = java.util.Collections.synchronizedSet(HashSet<String>())
    private val logged = AtomicInteger()

    private fun captureGlibWarnings(note: (String) -> Unit) {
        val levels = dorkbox.jna.linux.Glib.GLogLevelFlags.ERROR or
            dorkbox.jna.linux.Glib.GLogLevelFlags.CRITICAL or
            dorkbox.jna.linux.Glib.GLogLevelFlags.WARNING
        val func = object : dorkbox.jna.linux.Glib.GLogFunc {
            override fun callback(domain: String?, level: Int, message: String?, data: Pointer?) {
                runCatching {
                    if (level and levels == 0) return
                    val line = "${domain ?: "glib"}: ${message ?: ""}"
                    if (!seen.add(line) || logged.incrementAndGet() > 60) return
                    note("glib warning — $line")
                }
            }
        }
        keep += func
        dorkbox.jna.linux.Glib.g_log_set_default_handler(func, null)
    }

    /** The fallback GtkStatusIcon, if one exists: an X window titled after the tray with dorkbox's id as its class. */
    private fun legacyWindow(): String? = runCatching {
        val p = ProcessBuilder("xwininfo", "-root", "-tree")
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
        val out = p.inputStream.bufferedReader().readText()
        p.waitFor()
        out.lineSequence().map { it.trim() }.firstOrNull { "\"DBST" in it }
    }.getOrNull()

    private fun <T : Library> load(cls: Class<T>, vararg names: String): T? {
        for (name in names) {
            // held for the program's life: a freed handle under the starting tray is a native crash (seen in euweather)
            runCatching { return Native.load(name, cls).also { keep += it } }
        }
        return null
    }
}
