package com.eumeter.eusync.desktop

import com.eumeter.desk.FamilyTray
import com.eumeter.desk.Pixmap
import com.eumeter.desk.Watcher

import org.freedesktop.dbus.Struct
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.Properties
import org.freedesktop.dbus.types.Variant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * A TRAY THAT LISTENS AS UBUNTU'S DOES, for tests, on a bus of the test's own (never the session's).
 *
 * It is the watcher, and it follows an item the way the AppIndicator extension does (appIndicator.js,
 * `_onSignalAsync`, read 2026-12-24): a NewIcon or NewToolTip is NOTED; if nothing is under way, what is noted is
 * asked for [accumulateMs] later, and shown [holdMs] after that; a signal that comes while that is under way is only
 * noted, and is asked for when some later signal comes. That last part is what left eusync's icon on a frame of its
 * animation (Jim, 2026-12-24): [icon] and [tooltip] are what such a tray SHOWS, which is not always what it was told.
 *
 * (A copy of eu-desk's test file of the same name, a test's classes not being shared between modules: keep the two alike.)
 */
class HostLikeUbuntu(addr: String, private val accumulateMs: Long = 30, private val holdMs: Long = 300) : AutoCloseable {
    private val c: DBusConnection = DBusConnectionBuilder.forAddress(addr).withShared(false).build()
    private val pool = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "host-like-ubuntu").apply { isDaemon = true } }
    private var monitor: Process? = null
    private val noted = LinkedHashSet<String>()
    private var underWay = false

    /** The items registered, as the watcher keeps them. */
    val got = CopyOnWriteArrayList<String>()
    /** The biggest size of the icon it shows, as bytes; null before the first. */
    @Volatile var icon: ByteArray? = null; private set
    /** The tooltip's words it shows. */
    @Volatile var tooltip: String? = null; private set
    /** How many times it has asked the item for what was noted. */
    val asks = AtomicInteger()

    private inner class TheWatcher : Watcher, Properties {
        override fun getObjectPath() = FamilyTray.WATCHER_PATH
        override fun RegisterStatusNotifierItem(service: String) { got += service; note("IconPixmap"); note("ToolTip") }
        @Suppress("UNCHECKED_CAST")
        override fun <A : Any?> Get(iface: String, name: String): A = Variant(got.toList(), "as") as A
        override fun <A : Any?> Set(iface: String, name: String, value: A) = Unit
        override fun GetAll(iface: String): Map<String, Variant<*>> = mapOf("RegisteredStatusNotifierItems" to Variant(got.toList(), "as"))
    }

    init {
        c.exportObject(FamilyTray.WATCHER_PATH, TheWatcher())
        // It hears the item's signals through dbus-monitor on the same private bus: the bus library, in one program
        // with the item itself, does not hand them to a listener.
        val m = runCatching { ProcessBuilder("dbus-monitor", "--address", addr, "type='signal',interface='${FamilyTray.SNI}'").redirectError(ProcessBuilder.Redirect.DISCARD).start() }.getOrNull()
        org.junit.Assume.assumeTrue("no dbus-monitor here", m != null)
        monitor = m
        val listening = java.util.concurrent.CountDownLatch(1)
        Thread({
            runCatching {
                m!!.inputStream.bufferedReader().forEachLine { line ->
                    listening.countDown()
                    if ("member=NewIcon" in line) note("IconPixmap")
                    if ("member=NewToolTip" in line) note("ToolTip")
                }
            }
        }, "host-like-ubuntu-ears").apply { isDaemon = true }.start()
        org.junit.Assume.assumeTrue("dbus-monitor did not start", listening.await(5, TimeUnit.SECONDS))
        c.requestBusName(FamilyTray.WATCHER)
    }

    /** Nothing under way and nothing noted: what it shows is what it will go on showing until it is told more. */
    val quiet: Boolean get() = synchronized(noted) { !underWay && noted.isEmpty() }

    private fun note(property: String) {
        synchronized(noted) {
            noted += property
            if (underWay) return
            underWay = true
        }
        pool.schedule({ runCatching { ask() }; synchronized(noted) { underWay = false } }, accumulateMs, TimeUnit.MILLISECONDS)
    }

    private fun ask() {
        val wanted = synchronized(noted) { noted.toList().also { noted.clear() } }
        val item = c.getRemoteObject(got.last(), FamilyTray.ITEM_PATH, Properties::class.java)
        val answers = wanted.associateWith { p -> leaves(item.Get<Any?>(FamilyTray.SNI, p)) }
        asks.incrementAndGet()
        Thread.sleep(holdMs)
        answers["IconPixmap"]?.filterIsInstance<ByteArray>()?.maxByOrNull { it.size }?.let { icon = it }
        answers["ToolTip"]?.filterIsInstance<String>()?.lastOrNull()?.let { tooltip = it }
    }

    /** Is the icon it shows this one? */
    fun shows(p: List<Pixmap>): Boolean = icon?.contentEquals(p.maxByOrNull { it.argb.size }!!.argb) == true

    /** Every text and run of bytes in an answer, in order, whatever shapes the bus library gave it. */
    private fun leaves(x: Any?): List<Any> = when (x) {
        null -> emptyList()
        is Variant<*> -> leaves(x.value)
        is ByteArray -> listOf(x)
        is String -> listOf(x)
        is Struct -> leaves(x.parameters)
        is Array<*> -> x.flatMap(::leaves)
        is List<*> -> if (x.isNotEmpty() && x.all { it is Byte }) listOf(ByteArray(x.size) { i -> x[i] as Byte }) else x.flatMap(::leaves)
        else -> emptyList()
    }

    override fun close() {
        pool.shutdownNow()
        monitor?.destroy(); monitor?.waitFor(5, TimeUnit.SECONDS); monitor?.destroyForcibly()
        runCatching { c.close() }
    }
}
