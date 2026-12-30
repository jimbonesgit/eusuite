package com.eumeter.euweather.desktop

import com.eumeter.euweather.core.Place
import com.eumeter.euweather.farFrom
import org.freedesktop.dbus.DBusPath
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.exceptions.DBusExecutionException
import org.freedesktop.dbus.interfaces.Properties
import org.freedesktop.dbus.types.Variant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap

/** "Use my location" on the computer, against a made-up location service on a bus of the test's own: never the system's, never a real place. */
class WhereHereTest {
    class No(m: String) : DBusExecutionException(m) { init { type = "org.freedesktop.DBus.Error.AccessDenied" } }

    class Manager : GeoManager {
        override fun getObjectPath() = "/org/freedesktop/GeoClue2/Manager"
        override fun GetClient() = DBusPath("/org/freedesktop/GeoClue2/Client/1")
    }
    @Suppress("UNCHECKED_CAST")
    class Client(private val refuses: Boolean, private val knows: Boolean) : GeoClient, Properties {
        val set = ConcurrentHashMap<String, String>()
        @Volatile private var asked = 0
        override fun getObjectPath() = "/org/freedesktop/GeoClue2/Client/1"
        override fun Start() { if (refuses) throw No("not for you") }
        override fun Stop() = Unit
        // (as the real one: no location at first, "/")
        override fun <A : Any?> Get(i: String, n: String): A = Variant(DBusPath(if (knows && ++asked > 2) "/org/freedesktop/GeoClue2/Location/0" else "/"), "o") as A
        override fun <A : Any?> Set(i: String, n: String, v: A) { set[n] = (if (v is Variant<*>) v.value else v).toString() }
        override fun GetAll(i: String): Map<String, Variant<*>> = emptyMap()
    }
    @Suppress("UNCHECKED_CAST")
    class Spot : Properties {
        override fun getObjectPath() = "/org/freedesktop/GeoClue2/Location/0"
        override fun <A : Any?> Get(i: String, n: String): A = Variant(if (n == "Latitude") 35.01 else 135.77) as A
        override fun <A : Any?> Set(i: String, n: String, v: A) = Unit
        override fun GetAll(i: String): Map<String, Variant<*>> = emptyMap()
    }

    private fun ask(client: Client): WhereHere.Answer {
        val p = runCatching { ProcessBuilder("dbus-daemon", "--session", "--print-address", "--nofork").redirectError(ProcessBuilder.Redirect.DISCARD).start() }.getOrNull()
        assumeTrue("no dbus-daemon here", p != null)
        try {
            val addr = p!!.inputStream.bufferedReader().readLine()
            DBusConnectionBuilder.forAddress(addr).withShared(false).build().use { c ->
                for (o in listOf(Manager(), client, Spot())) c.exportObject(o.objectPath, o)
                c.requestBusName("org.freedesktop.GeoClue2")
                return WhereHere(addr, waitMs = 1_500).read()
            }
        } finally { p!!.destroy() }
    }

    @Test fun `the service's answer is where the computer is, and it is told who asks`() {
        val client = Client(refuses = false, knows = true)
        assertEquals(WhereHere.Found(35.01, 135.77), ask(client))
        assertEquals("euweather", client.set["DesktopId"])
        assertEquals("6", client.set["RequestedAccuracyLevel"])
    }

    @Test fun `switched off says where to switch it on`() = assertEquals(WhereHere.No(WhereHere.OFF, off = true), ask(Client(refuses = true, knows = false)))

    @Test fun `no answer in time is only said`() = assertEquals(WhereHere.No(WhereHere.NOT_NOW, off = false), ask(Client(refuses = false, knows = false)))

    @Test fun `without a bus of its own a test asks nobody`() = assertEquals(WhereHere.No(WhereHere.NOT_NOW, off = false), WhereHere().read())

    @Test fun `another town turns the page, another street does not`() {
        val lyon = Place("Here", "", 45.76, 4.84, here = true)
        assertFalse(farFrom(lyon, lyon.copy(lat = 45.80, lon = 4.90)))
        assertTrue(farFrom(lyon, lyon.copy(lat = 45.19, lon = 5.72)))
        assertFalse("across the date line", farFrom(lyon.copy(lat = 0.0, lon = 179.95), lyon.copy(lat = 0.0, lon = -179.95)))
    }
}
