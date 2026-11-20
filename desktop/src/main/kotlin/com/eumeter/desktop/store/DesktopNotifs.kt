package com.eumeter.desktop.store

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

/**
 * THE DESKTOP'S OWN NOTIFICATIONS, and the reminder dots that follow them
 * (Jim, 2026-11-03: "add the reminder dot to the reminder panels in
 * desktop … time out after like an hour if not explicitly closed … also
 * gone when notif manually dismissed").
 *
 * A reminder that notifies here puts the dot on its panels. The dot goes
 * when the firing is answered (here, or on the phone and synced), when the
 * notification is dismissed, or an hour on, whichever is first. The
 * notification itself stays in the system's list as long as the system
 * keeps it. Dismissals are not synced: each device's dot is its own.
 *
 * HOW: eumeter posts each notification itself over the session bus
 * (dbus-java), on one connection it keeps open — GNOME tells only the
 * connection that POSTED a notification that it was closed, so a one-shot
 * sender (gdbus, notify-send) could never hear the dismissal. Where the
 * bus can't be reached, notifications go out one-shot as before and the
 * dot just times out. Every notification carries the desktop-entry hint,
 * so the shell names it eumeter.
 */
object DesktopNotifs {
    private const val DOT_MS = 60 * 60_000L

    /** A reminder's notification: its firing row, when, and the system's id once known. */
    data class Shown(val fireUid: String, val at: Long, val notifId: Int? = null)

    /** Metric id → its showing notification. Snapshot state: the dots follow. */
    var shown by mutableStateOf<Map<Long, Shown>>(emptyMap())
        private set

    /** The firing the next post belongs to (set by [fired] just before it). */
    private val pendingTag = AtomicReference<String?>(null)
    private val lock = Any()

    /** A reminder of [metricId] is about to notify, for firing [fireUid]. */
    fun fired(metricId: Long, fireUid: String) {
        pendingTag.set(fireUid)
        synchronized(lock) { shown = shown + (metricId to Shown(fireUid, System.currentTimeMillis())) }
    }

    /** Dots older than an hour go (the reminder ticker calls this each pass). */
    fun expire(now: Long) = synchronized(lock) {
        val next = shown.filterValues { now - it.at < DOT_MS }
        if (next.size != shown.size) shown = next
    }

    /** Posts a notification — through the helper when it runs, one-shot otherwise. */
    fun post(title: String, body: String, icon: String) {
        val tag = pendingTag.getAndSet(null) ?: ""
        val id = Bus.notify(title, body, icon)
        if (id == null) { oneShot(title, body, icon); return }
        idFor(tag, id)
    }

    /** Withdraws [metricId]'s notification, if this run posted it. */
    internal fun withdraw(metricId: Long) {
        shown[metricId]?.notifId?.let { Bus.close(it) }
    }

    private fun idFor(tag: String, id: Int) = synchronized(lock) {
        if (tag.isEmpty()) return@synchronized
        val e = shown.entries.firstOrNull { it.value.fireUid == tag } ?: return@synchronized
        shown = shown + (e.key to e.value.copy(notifId = id))
    }

    /** Reason 1 is the banner timing out — the notification is still in the
     *  list then, so the dot stays; dismissed (2) or closed (3) takes it. */
    private fun closed(id: Int, reason: Int) = synchronized(lock) {
        if (reason == 1) return@synchronized
        val next = shown.filterValues { it.notifId != id }
        if (next.size != shown.size) shown = next
    }

    /** eumeter's own connection to the notification service, opened on
     *  first use and kept; reopened after a failure. */
    private object Bus {
        @Volatile private var conn: org.freedesktop.dbus.connections.impl.DBusConnection? = null
        @Volatile private var service: Notifications? = null
        private val linux = System.getProperty("os.name", "").lowercase().contains("linux")

        @Synchronized fun notify(title: String, body: String, icon: String): Int? {
            if (!linux) return null
            return runCatching {
                val svc = service ?: open()
                val hints: Map<String, org.freedesktop.dbus.types.Variant<*>> =
                    mapOf("desktop-entry" to org.freedesktop.dbus.types.Variant("eumeter")) +
                        (if (quietHeld()) mapOf("urgency" to org.freedesktop.dbus.types.Variant(2.toByte())) else emptyMap())
                svc.Notify("eumeter", org.freedesktop.dbus.types.UInt32(0), icon, title, body, emptyList(), hints, -1).toInt()
            }.getOrElse { drop(); null }
        }

        /** Takes a notification this connection posted away. */
        @Synchronized fun close(id: Int) {
            runCatching { service?.CloseNotification(org.freedesktop.dbus.types.UInt32(id.toLong())) }
        }

        private fun open(): Notifications {
            val c = org.freedesktop.dbus.connections.impl.DBusConnectionBuilder.forSessionBus().build()
            c.addSigHandler(Notifications.NotificationClosed::class.java) { sig ->
                closed(sig.id.toInt(), sig.reason.toInt())
            }
            val svc = c.getRemoteObject(NAME, PATH, Notifications::class.java)
            conn = c
            service = svc
            return svc
        }

        private fun drop() {
            runCatching { conn?.close() }
            conn = null
            service = null
        }
    }

    /**
     * The bell holds the desktop's do-not-disturb (eumessages desktop's
     * DndHold, "only in the bell"): eumeter's alarms and reminders are then
     * posted critical, which do-not-disturb lets through — an alarm always
     * shows, as the phone's priority mode lets alarms ring.
     */
    private fun quietHeld(): Boolean = runCatching {
        java.io.File(com.eumeter.desk.XdgPaths.familyRuntime(), com.eumeter.common.DeskBell.DND_HELD_FILE).exists()
    }.getOrDefault(false)

    private fun oneShot(title: String, body: String, icon: String) {
        val direct = runCatching {
            ProcessBuilder(
                "gdbus", "call", "--session",
                "--dest", "org.freedesktop.Notifications",
                "--object-path", "/org/freedesktop/Notifications",
                "--method", "org.freedesktop.Notifications.Notify",
                "eumeter", "0", icon, title, body, "[]",
                if (quietHeld()) "{'desktop-entry': <'eumeter'>, 'urgency': <byte 2>}" else "{'desktop-entry': <'eumeter'>}", "-1",
            )
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start().waitFor() == 0
        }.getOrDefault(false)
        if (direct) return
        runCatching {
            ProcessBuilder(
                "notify-send", "--app-name=eumeter",
                "--hint=string:desktop-entry:eumeter",
                "--icon=$icon", title, body,
            )
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start()
        }
    }

    private const val NAME = "org.freedesktop.Notifications"
    private const val PATH = "/org/freedesktop/Notifications"
}

/** The freedesktop notification service, as much of it as eumeter speaks. */
@org.freedesktop.dbus.annotations.DBusInterfaceName("org.freedesktop.Notifications")
interface Notifications : org.freedesktop.dbus.interfaces.DBusInterface {
    @Suppress("FunctionName")
    fun Notify(
        appName: String,
        replacesId: org.freedesktop.dbus.types.UInt32,
        appIcon: String,
        summary: String,
        body: String,
        actions: List<String>,
        hints: @JvmSuppressWildcards Map<String, org.freedesktop.dbus.types.Variant<*>>,
        expireTimeout: Int,
    ): org.freedesktop.dbus.types.UInt32

    @Suppress("FunctionName")
    fun CloseNotification(id: org.freedesktop.dbus.types.UInt32)

    /** Sent to the posting connection when a notification goes:
     *  reason 1 expired, 2 dismissed, 3 closed by call, 4 other. */
    class NotificationClosed(
        path: String,
        val id: org.freedesktop.dbus.types.UInt32,
        val reason: org.freedesktop.dbus.types.UInt32,
    ) : org.freedesktop.dbus.messages.DBusSignal(path, id, reason)
}
