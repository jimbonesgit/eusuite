package com.eumeter.desk

import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.DBus
import org.freedesktop.dbus.interfaces.DBusInterface

/**
 * IS THE SCREEN LOCKED? (Jim, 2026-12-03: "euweather on unlock is always
 * reopened". euweather's until 2026-12-23; here since every program that
 * stays in the tray needs it: [StayTray].) GNOME turns its AppIndicator extension off while the screen is
 * locked and on again at the unlock, so the tray's watcher leaves the bus at
 * every lock: the tray "goes". The program brings the window back when the tray is
 * gone and the window is closed (never a program running where nobody can see
 * it) — and did so behind the lock screen, to be found open after unlocking.
 * It now waits while this says the screen is locked.
 *
 * Asked of the desktop's screensaver on the session bus: GNOME's own
 * (org.gnome.ScreenSaver), else the freedesktop one (KDE and others). GNOME's
 * is started on demand (a small gjs service, /usr/share/dbus-1/services): it
 * owns no name until first asked, so "is it there?" must count a name that can
 * be started, or the lock is never seen (found in the test shell 2026-12-03).
 * No answer, or no such service, is "not locked" (the window is brought back
 * as before). Called off the window's thread; one connection, kept.
 */
object ScreenLock {
    /** Where a failed ask is said (the program's own log line); nothing by default. */
    @Volatile var note: (String) -> Unit = {}
    @Volatile private var conn: DBusConnection? = null

    fun locked(): Boolean = runCatching {
        val c = conn ?: DBusConnectionBuilder.forSessionBus().withShared(false).build().also { conn = it }
        val bus = c.getRemoteObject("org.freedesktop.DBus", "/org/freedesktop/DBus", DBus::class.java)
        when {
            bus.NameHasOwner(GNOME) || GNOME in bus.ListActivatableNames() -> c.getRemoteObject(GNOME, "/org/gnome/ScreenSaver", GnomeScreenSaver::class.java).GetActive()
            bus.NameHasOwner(FDO) -> c.getRemoteObject(FDO, "/org/freedesktop/ScreenSaver", FdoScreenSaver::class.java).GetActive()
            else -> false
        }
    }.getOrElse { e ->
        note("screen lock: no answer (${e.javaClass.simpleName}: ${e.message}), taken as unlocked")
        runCatching { conn?.close() }; conn = null; false
    }

    private const val GNOME = "org.gnome.ScreenSaver"
    private const val FDO = "org.freedesktop.ScreenSaver"
}

@DBusInterfaceName("org.gnome.ScreenSaver")
interface GnomeScreenSaver : DBusInterface { fun GetActive(): Boolean }

@DBusInterfaceName("org.freedesktop.ScreenSaver")
interface FdoScreenSaver : DBusInterface { fun GetActive(): Boolean }
