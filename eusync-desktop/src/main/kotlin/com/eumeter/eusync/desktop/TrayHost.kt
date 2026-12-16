package com.eumeter.eusync.desktop

import java.util.concurrent.TimeUnit

/**
 * IS THERE A TRAY TO STAND IN YET?
 *
 * The ghost icon at login (Jim, 2026-09-16: "an old eusync tray icon
 * seems to start, duplicating the actual one, but couldn't close") is the
 * Dropbox dual-icon bug, and it has one cause. gnome-session launches the
 * autostart entries in the same second GNOME Shell comes up — the journal
 * shows eusync started at 11:46:54 and the shell "started" at 11:46:54 —
 * so eusync creates its AppIndicator BEFORE the shell's appindicator
 * extension has put `org.kde.StatusNotifierWatcher` on the session bus.
 * libayatana-appindicator then does what it was written to do without a
 * watcher: its fallback timer fires and it draws a legacy GtkStatusIcon
 * (an XEmbed tray icon) instead. Seconds later the extension appears, the
 * library registers the real item with it and "unfallbacks" — but the
 * shell keeps the legacy icon's slot, so two icons stand there: the live
 * one, and a dead one with no menu behind it and nothing to close it.
 *
 * The fix is to never create the indicator into an empty room: at an
 * autostart launch, wait (bounded) until the watcher is on the bus AND
 * says a host is registered — the exact two conditions the library
 * itself checks before deciding to fall back. A manual launch finds them
 * true on the first poll and pays one short dbus call. A desktop with no
 * StatusNotifier host at all (extension disabled) waits out the bound and
 * then proceeds exactly as before.
 *
 * Asked through `gdbus` (glib, present wherever GNOME is), `busctl`
 * (systemd) as the fallback; with neither on the machine the answer is
 * "cannot tell" and nothing waits — the old behaviour, never a hang.
 */
object TrayHost {
    /** The freedesktop name the shell's appindicator extension owns. */
    const val WATCHER = "org.kde.StatusNotifierWatcher"
    const val WATCHER_PATH = "/StatusNotifierWatcher"

    /**
     * `(<true>,)` is gdbus's rendering of a boxed boolean property,
     * `b true` is busctl's. Anything else — an error text, empty output
     * because the name has no owner, `false` — is "not ready".
     */
    fun parseAnswer(output: String?): Boolean {
        val s = output?.trim()?.lowercase() ?: return false
        return s == "(<true>,)" || s == "b true" || s == "(true,)" || s == "true"
    }

    /**
     * Ask the bus once. `true` = a host is registered; `false` = watcher
     * absent or no host yet; `null` = no tool to ask with.
     */
    fun hostRegistered(): Boolean? {
        val gdbus = run(
            "gdbus", "call", "--session", "--dest", WATCHER, "--object-path", WATCHER_PATH,
            "--method", "org.freedesktop.DBus.Properties.Get", WATCHER, "IsStatusNotifierHostRegistered",
        )
        if (gdbus != null) return parseAnswer(gdbus)
        val busctl = run(
            "busctl", "--user", "get-property", WATCHER, WATCHER_PATH, WATCHER, "IsStatusNotifierHostRegistered",
        )
        if (busctl != null) return parseAnswer(busctl)
        return null
    }

    /**
     * Poll until a host is registered or [maxMs] has passed. Returns true
     * when a host was seen, false when the wait ran out, and true at once
     * when there is no way to ask (nothing to wait for). [wanted]: somebody is
     * asking to see eusync meanwhile (its window, or its page in another app's
     * strip); no icon is worth keeping them waiting, so the wait ends.
     */
    fun await(maxMs: Long, pollMs: Long = 500L, wanted: () -> Boolean = { false }): Boolean {
        val deadline = System.currentTimeMillis() + maxMs
        while (true) {
            if (wanted()) return false
            when (hostRegistered()) {
                true -> return true
                null -> return true
                false -> Unit
            }
            if (System.currentTimeMillis() >= deadline) return false
            runCatching { Thread.sleep(pollMs) }
        }
    }

    /**
     * Run a command and hand back its stdout — or null when the tool is
     * not installed (the one case that is not an answer). A dbus error
     * (no such name) prints to stderr and exits non-zero: that comes back
     * as empty stdout, which [parseAnswer] reads as "not ready".
     */
    private fun run(vararg cmd: String): String? = try {
        val p = ProcessBuilder(*cmd)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .redirectInput(ProcessBuilder.Redirect.from(java.io.File("/dev/null")))
            .start()
        val out = p.inputStream.bufferedReader().readText()
        if (!p.waitFor(5, TimeUnit.SECONDS)) p.destroyForcibly()
        out
    } catch (_: java.io.IOException) {
        null
    }
}
