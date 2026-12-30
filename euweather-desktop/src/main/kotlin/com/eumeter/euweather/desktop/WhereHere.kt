package com.eumeter.euweather.desktop

import org.freedesktop.dbus.DBusPath
import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.DBusInterface
import org.freedesktop.dbus.interfaces.Properties
import org.freedesktop.dbus.types.UInt32
import org.freedesktop.dbus.types.Variant
import java.io.File

/** GeoClue, the computer's own location service: hands out a client of one's own. */
@DBusInterfaceName("org.freedesktop.GeoClue2.Manager")
interface GeoManager : DBusInterface { fun GetClient(): DBusPath }

@DBusInterfaceName("org.freedesktop.GeoClue2.Client")
interface GeoClient : DBusInterface { fun Start(); fun Stop() }

/**
 * WHERE THIS COMPUTER IS (Jim, 2026-12-30: "when traveling want to see local first thing"; until then the computer had
 * no "Here"). Asked of the system's own location service (GeoClue on the system's bus, the one GNOME's Settings ›
 * Privacy › Location switches), once per call, and only after "Use my location" was pressed ([DeskHost]). euweather asks
 * nobody else, and closing the connection ends the service's work for it.
 */
class WhereHere(
    /** The bus; null: the system's. (The tests give one of their own, never the system's.) */
    private val address: String? = null,
    private val waitMs: Long = 20_000,
) {
    sealed interface Answer
    data class Found(val lat: Double, val lon: Double) : Answer
    /** [off]: the computer said no (its location is switched off, or not for euweather); else it just had no answer now. */
    data class No(val words: String, val off: Boolean) : Answer

    /** Blocking: off the window's thread. */
    fun read(): Answer {
        if (address == null && System.getProperty("eu.test.home") != null) return No(NOT_NOW, off = false)   // (a test never reaches the system's bus)
        return try {
            (if (address != null) DBusConnectionBuilder.forAddress(address) else DBusConnectionBuilder.forSystemBus()).withShared(false).build().use { c ->
                val path = c.getRemoteObject(NAME, "/org/freedesktop/GeoClue2/Manager", GeoManager::class.java).GetClient().path
                val its = c.getRemoteObject(NAME, path, Properties::class.java)
                its.Set(CLIENT, "DesktopId", "euweather")
                // (street: the only level at which it looks at the networks around; below it, it goes by the internet
                // address, which can be another city's. What it says is rounded to about a kilometre before any use.)
                its.Set(CLIENT, "RequestedAccuracyLevel", UInt32(6))
                val client = c.getRemoteObject(NAME, path, GeoClient::class.java)
                client.Start()
                val until = System.nanoTime() + waitMs * 1_000_000
                var at = "/"
                while (true) {
                    at = its.Get<Any>(CLIENT, "Location").let(::plain).let { (it as? DBusPath)?.path ?: it.toString() }
                    if (at.length > 1 || System.nanoTime() > until) break
                    Thread.sleep(200)
                }
                if (at.length <= 1) { runCatching { client.Stop() }; return No(NOT_NOW, off = false) }
                val spot = c.getRemoteObject(NAME, at, Properties::class.java)
                fun number(n: String) = (plain(spot.Get<Any>("org.freedesktop.GeoClue2.Location", n)) as Number).toDouble()
                val found = Found(number("Latitude"), number("Longitude"))
                runCatching { client.Stop() }
                if (found.lat in -90.0..90.0 && found.lon in -180.0..180.0) found else No(NOT_NOW, off = false)
            }
        } catch (e: Exception) {
            if ("AccessDenied" in "${e.javaClass.name} ${(e as? org.freedesktop.dbus.exceptions.DBusExecutionException)?.type} ${e.message}") No(OFF, off = true) else No(NOT_NOW, off = false)
        }
    }

    private fun plain(v: Any): Any = if (v is Variant<*>) v.value as Any else v

    companion object {
        private const val NAME = "org.freedesktop.GeoClue2"
        private const val CLIENT = "org.freedesktop.GeoClue2.Client"
        const val OFF = "This computer didn't give its location. Switch it on in the computer's settings (Privacy, Location), or type a town's name."
        const val NOT_NOW = "Couldn't find where this computer is just now. Try again with Wi-Fi on, or type a town's name."
        /** Is there a location service on this computer at all? */
        val present: Boolean by lazy { File("/usr/share/dbus-1/system-services/org.freedesktop.GeoClue2.service").exists() }
    }
}
