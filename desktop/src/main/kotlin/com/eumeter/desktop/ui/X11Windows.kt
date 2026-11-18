package com.eumeter.desktop.ui

import java.io.File

/**
 * THE OPEN WINDOW, NOT ANOTHER ONE (Jim, 2026-11-07: "open existing
 * instance of an app instead of new one from those buttons"). An app tile
 * on the desktop asks here first: if the program the tile launches already
 * has a window on this X display, the topmost one is brought to the front
 * and nothing is started; only without one does the command run.
 *
 * The Xlib plumbing is the family's (eu-desk's X11); the choosing is here.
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

    /** Possible on this machine at all: Linux with an X display to talk to. */
    private fun possible(): Boolean = com.eumeter.desk.X11.possible()

    /**
     * Bring the window of the program [target] launches to the front.
     * True when one was found and asked to come forward; false otherwise
     * (then the caller launches as before).
     */
    fun focusExisting(target: String): Boolean {
        if (!possible()) return false
        val keys = keysFor(target)
        if (keys.isEmpty()) return false
        // The best-fitting window, topmost among equals (the stacking
        // list is bottom-to-top): a window NAMED for the program over
        // one merely of its class — a browser's own window, not the web
        // app it also draws under the same class.
        return com.eumeter.desk.X11.raise { windows ->
            windows.asReversed()
                .map { w -> w to fit(w, keys) }
                .filter { it.second > 0 }
                .maxByOrNull { it.second }?.first
        }
    }

    /** For a probe or a test: what is open, as (class, name, pid). Empty when not possible. */
    fun openWindows(): List<Triple<String, String, Long>> =
        com.eumeter.desk.X11.windows().map { Triple(it.resClass, it.resName, it.pid) }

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
    private fun fit(w: com.eumeter.desk.X11.Win, keys: Set<String>): Int {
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
}
