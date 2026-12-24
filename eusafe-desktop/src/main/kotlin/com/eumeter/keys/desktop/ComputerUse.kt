package com.eumeter.keys.desktop

import com.eumeter.desk.BusLine
import com.eumeter.keys.ui.DeviceUse

/**
 * HOW LONG THE COMPUTER ITSELF HAS NOT BEEN USED, whether its screen is locked, and whether it slept (2026-12-20,
 * docs/EUSAFE.md §14.16): asked of the desktop over the session bus, every few seconds while the vault is open and
 * never while it is locked. Only three questions, nothing is told: GNOME's idle time, and "is the screen locked" of
 * GNOME or of any desktop with the common screen-saver door. Where the desktop answers neither, [now] has no idle time
 * and eusafe counts its own use. A program running as the person could answer falsely, but such a program could as well
 * press a key; it is outside what eusafe keeps out (§2).
 */
class ComputerUse(
    private val clock: () -> Long, private val bus: BusLine = BusLine(),
    /** How often the desktop is asked (ms). */
    private val everyMs: Long = EVERY_MS,
    /** One question that answers one number, of the session bus. (A test answers here itself: the tests have no session bus.) */
    private val number: (dest: String, path: String, iface: String, method: String) -> Long? = { d, p, i, m -> bus.number(d, p, i, m) },
) {
    private class Said(val at: Long, val idleMs: Long?, val locked: Boolean)
    @Volatile private var said: Said? = null
    @Volatile private var askedAt = Long.MIN_VALUE / 2
    @Volatile private var sleptAt = 0L

    init {
        Thread({
            var last = clock()
            while (true) {
                try { Thread.sleep(everyMs) } catch (_: InterruptedException) { return@Thread }
                val now = clock()
                // the clock goes on while the computer sleeps and this thread does not
                if (now - last > SLEPT_MS) sleptAt = now
                last = now
                if (now - askedAt > FRESH_MS) { said = null; continue }
                val idle = number("org.gnome.Mutter.IdleMonitor", "/org/gnome/Mutter/IdleMonitor/Core", "org.gnome.Mutter.IdleMonitor", "GetIdletime")
                val locked = number("org.gnome.ScreenSaver", "/org/gnome/ScreenSaver", "org.gnome.ScreenSaver", "GetActive")
                    ?: number("org.freedesktop.ScreenSaver", "/org/freedesktop/ScreenSaver", "org.freedesktop.ScreenSaver", "GetActive")
                said = Said(clock(), idle, locked == 1L)
            }
        }, "eusafe-computer-use").apply { isDaemon = true }.start()
    }

    /** The last answers, while they are fresh; asking keeps them coming. */
    fun now(): DeviceUse? {
        val t = clock(); askedAt = t
        val s = said?.takeIf { t - it.at in 0..FRESH_MS }
        return DeviceUse(s?.idleMs?.let { it + (t - s.at) }, s?.locked == true, sleptAt)
    }

    internal companion object { const val EVERY_MS = 4_000L; const val FRESH_MS = 20_000L; const val SLEPT_MS = 60_000L }
}
