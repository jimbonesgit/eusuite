package com.eumeter.eufiles.desktop

import org.freedesktop.dbus.DBusPath
import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.DBus
import org.freedesktop.dbus.interfaces.DBusInterface
import org.freedesktop.dbus.messages.DBusSignal
import org.freedesktop.dbus.types.UInt32
import org.freedesktop.dbus.types.Variant
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/** The desktop's file-chooser service as a program asks it (the caller's side). */
@DBusInterfaceName("org.freedesktop.portal.FileChooser")
@JvmSuppressWildcards
interface PortalFileChooser : DBusInterface {
    fun OpenFile(parentWindow: String, title: String, options: Map<String, Variant<*>>): DBusPath
}

/** The answer it sends back to the asking program. */
@DBusInterfaceName("org.freedesktop.portal.Request")
@JvmSuppressWildcards
interface PortalRequest : DBusInterface {
    class Response(path: String, @JvmField val response: UInt32, @JvmField val results: Map<String, Variant<*>>) : DBusSignal(path, response, results)
}

/**
 * EUFILES AS THE DESKTOP'S FILE CHOOSER FOR OTHER PROGRAMS (Jim, 2026-12-27: "attach window opened by some apps
 * still brings up nautilus"), on a PRIVATE bus made for the test (its own dbus-daemon that knows no service of this
 * computer's, never the session's bus) in the test's throwaway home (docs/TESTS.md). The first test starts THE REAL
 * xdg-desktop-portal there, with the files the switch wrote, and asks it for files as any program would: the
 * question must reach eufiles, and eufiles' answer the asker. eufiles' chooser window itself is stood in for.
 */
class PortalChooserTest {
    private val started = ArrayList<Process>()
    private val opened = ArrayList<AutoCloseable>()
    private val tmp: File = Files.createTempDirectory("eufiles-portal").toFile()

    private fun bus(): String {
        assumeTrue("no dbus-daemon here", File("/usr/bin/dbus-daemon").canExecute())
        val sock = File(tmp, "bus"); File(tmp, "services").mkdirs()
        val conf = File(tmp, "bus.conf").apply { writeText("""<!DOCTYPE busconfig PUBLIC "-//freedesktop//DTD D-Bus Bus Configuration 1.0//EN" "http://www.freedesktop.org/standards/dbus/1.0/busconfig.dtd">
<busconfig><type>session</type><listen>unix:path=${sock.path}</listen><servicedir>${File(tmp, "services").path}</servicedir>
<policy context="default"><allow send_destination="*" eavesdrop="true"/><allow eavesdrop="true"/><allow own="*"/></policy></busconfig>
""") }
        started += ProcessBuilder("dbus-daemon", "--config-file=${conf.path}", "--nofork").redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        val end = System.currentTimeMillis() + 10_000
        while (!sock.exists() && System.currentTimeMillis() < end) Thread.sleep(50)
        assertTrue("the private bus never came up", sock.exists())
        return "unix:path=${sock.path}"
    }
    private fun connect(addr: String): DBusConnection = DBusConnectionBuilder.forAddress(addr).withShared(false).build().also { opened += it }
    private fun until(what: String, ms: Long = 30_000, ok: () -> Boolean) { val end = System.currentTimeMillis() + ms; while (!ok()) { if (System.currentTimeMillis() > end) throw AssertionError("never: $what"); Thread.sleep(50) } }

    @After fun end() {
        opened.reversed().forEach { runCatching { it.close() } }
        started.reversed().forEach { it.destroy(); if (!it.waitFor(5, TimeUnit.SECONDS)) it.destroyForcibly() }
        tmp.deleteRecursively()
    }

    private fun chooser(addr: String, fallback: String = "org.eu.test.gtk", choose: (PortalChooser.Ask, (Process) -> Unit) -> List<File>?) =
        PortalChooser(addr, choose, fallback).also { opened += AutoCloseable { it.stop() }; assertTrue(it.start()) }

    /** The desktop's own chooser program, stood in for: says what it was asked, answers with a made-up place. */
    private fun standInGtk(addr: String, asked: MutableList<String>) {
        val c = connect(addr)
        c.exportObject(PortalChooser.PATH, object : ImplFileChooser {
            override fun getObjectPath() = PortalChooser.PATH
            private fun answer(what: String, title: String) = Answer(UInt32(0), mapOf("uris" to Variant(listOf("file:///made-up/by-gtk/$what"), "as"))).also { asked += "$what: $title" }
            override fun OpenFile(handle: DBusPath, appId: String, parentWindow: String, title: String, options: Map<String, Variant<*>>) = answer("OpenFile", title)
            override fun SaveFile(handle: DBusPath, appId: String, parentWindow: String, title: String, options: Map<String, Variant<*>>) = answer("SaveFile", title)
            override fun SaveFiles(handle: DBusPath, appId: String, parentWindow: String, title: String, options: Map<String, Variant<*>>) = answer("SaveFiles", title)
        })
        c.getRemoteObject("org.freedesktop.DBus", "/org/freedesktop/DBus", DBus::class.java).RequestName("org.eu.test.gtk", UInt32(4))
    }
    private fun uris(a: Answer) = (a.results["uris"]?.value as? List<*>).orEmpty().map { it.toString() }

    @Test fun `the real desktop service, told by the switch's files, brings a program's ask to eufiles and eufiles' answer back`() {
        val xdp = File("/usr/libexec/xdg-desktop-portal")
        assumeTrue("no xdg-desktop-portal here", xdp.canExecute())
        val configHome = File(System.getenv("XDG_CONFIG_HOME") ?: ""); val dataHome = File(System.getenv("XDG_DATA_HOME") ?: "")
        assertTrue("not a test home: $configHome", configHome.path.contains("/build/eu-test/") && dataHome.path.contains("/build/eu-test/"))
        val addr = bus()
        val role = ChooserRole(File(configHome, "eufiles"), dataHome, configHome, launcher = { "/opt/eufiles/bin/eufiles" })
        role.turn(true); assertTrue(role.on)
        try {
            val asks = CopyOnWriteArrayList<PortalChooser.Ask>()
            chooser(addr) { ask, _ -> asks += ask; listOf(File("/made-up/One.pdf"), File("/made-up/Two with space.txt")) }
            val out = File(tmp, "xdp.out")
            started += ProcessBuilder(xdp.path, "-v").apply {
                environment()["DBUS_SESSION_BUS_ADDRESS"] = addr; environment()["XDG_CURRENT_DESKTOP"] = "GNOME"
                environment().remove("DISPLAY"); environment().remove("WAYLAND_DISPLAY")
            }.redirectErrorStream(true).redirectOutput(out).start()
            val c = connect(addr)
            val names = c.getRemoteObject("org.freedesktop.DBus", "/org/freedesktop/DBus", DBus::class.java)
            until("the desktop's service is on the private bus\n" + runCatching { out.readText() }.getOrDefault("")) { names.NameHasOwner("org.freedesktop.portal.Desktop") }
            val got = CopyOnWriteArrayList<PortalRequest.Response>()
            opened += c.addSigHandler(PortalRequest.Response::class.java) { got += it }
            val portal = c.getRemoteObject("org.freedesktop.portal.Desktop", "/org/freedesktop/portal/desktop", PortalFileChooser::class.java)
            val handle = portal.OpenFile("", "Attach files", mapOf("multiple" to Variant(true)))
            until("the answer comes back to the asking program\n" + runCatching { out.readText().lines().filter { "eufiles" in it || "WARNING" in it }.joinToString("\n") }.getOrDefault("")) { got.isNotEmpty() }
            assertEquals(handle.path, got[0].path)
            assertEquals(0, got[0].response.toInt())
            assertEquals(listOf("file:///made-up/One.pdf", "file:///made-up/Two%20with%20space.txt"), (got[0].results["uris"]?.value as List<*>).map { it.toString() })
            assertEquals(PortalChooser.Ask("Attach files", true, null, emptyList()), asks.single())
            assertTrue("the service chose eufiles by the person's portals.conf", out.readText().contains("Using eufiles.portal for org.freedesktop.impl.portal.FileChooser"))
        } finally { role.turn(false) }
        assertFalse(role.portalFile.exists()); assertFalse(role.serviceFile.exists()); assertFalse(role.portalsConf.exists())
    }

    @Test fun `a folder and where to save go on to the desktop's own chooser, and so does a file when eufiles' chooser cannot start`() {
        val addr = bus()
        val asked = CopyOnWriteArrayList<String>(); val eufilesAsked = CopyOnWriteArrayList<String>()
        standInGtk(addr, asked)
        var chosen: List<File>? = listOf(File("/made-up/a.txt"))
        chooser(addr) { ask, _ -> eufilesAsked += ask.title; chosen }
        val c = connect(addr)
        val eufiles = c.getRemoteObject(PortalChooser.NAME, PortalChooser.PATH, ImplFileChooser::class.java)
        val h = DBusPath("/org/freedesktop/portal/desktop/request/1_1/t")
        assertEquals(listOf("file:///made-up/by-gtk/OpenFile"), uris(eufiles.OpenFile(h, "", "", "Choose a folder", mapOf("directory" to Variant(true)))))
        assertEquals(listOf("file:///made-up/by-gtk/SaveFile"), uris(eufiles.SaveFile(h, "", "", "Save as", emptyMap())))
        assertEquals(listOf("file:///made-up/by-gtk/SaveFiles"), uris(eufiles.SaveFiles(h, "", "", "Save all", emptyMap())))
        assertEquals(emptyList<String>(), eufilesAsked.toList())
        // a file: eufiles' own
        assertEquals(listOf("file:///made-up/a.txt"), uris(eufiles.OpenFile(h, "", "", "Open", emptyMap())))
        // closed without a choice: 1, and the desktop's own chooser is not put up after it
        chosen = emptyList()
        val closed = eufiles.OpenFile(h, "", "", "Open", emptyMap()); assertEquals(1, closed.response.toInt()); assertEquals(emptyList<String>(), uris(closed))
        // it cannot start: the desktop's own
        chosen = null
        assertEquals(listOf("file:///made-up/by-gtk/OpenFile"), uris(eufiles.OpenFile(h, "", "", "Open again", emptyMap())))
        assertEquals(listOf("OpenFile: Choose a folder", "SaveFile: Save as", "SaveFiles: Save all", "OpenFile: Open again"), asked.toList())
        assertEquals(listOf("Open", "Open", "Open again"), eufilesAsked.toList())
    }

    @Test fun `with no other chooser on the bus a folder ask says it could not be shown, and nothing hangs`() {
        val addr = bus()
        chooser(addr, fallback = "org.eu.test.nobody") { _, _ -> null }
        val eufiles = connect(addr).getRemoteObject(PortalChooser.NAME, PortalChooser.PATH, ImplFileChooser::class.java)
        assertEquals(2, eufiles.OpenFile(DBusPath("/org/freedesktop/portal/desktop/request/1_1/u"), "", "", "Choose a folder", mapOf("directory" to Variant(true))).response.toInt())
    }

    @Test fun `the asking program giving up closes eufiles' chooser`() {
        val addr = bus()
        val begun = CopyOnWriteArrayList<Process>()
        chooser(addr) { _, onProcess ->
            val p = ProcessBuilder("sleep", "60").start(); started += p; onProcess(p); begun += p
            if (p.waitFor() == 0) listOf(File("/made-up/never")) else emptyList()
        }
        val c = connect(addr)
        val h = DBusPath("/org/freedesktop/portal/desktop/request/1_1/v")
        val eufiles = c.getRemoteObject(PortalChooser.NAME, PortalChooser.PATH, ImplFileChooser::class.java)
        val reply = c.callMethodAsync(eufiles, "OpenFile", h, "", "", "Attach", emptyMap<String, Variant<*>>())
        until("the chooser is open") { begun.isNotEmpty() }
        c.getRemoteObject(PortalChooser.NAME, h.path, ImplRequest::class.java).Close()
        until("the ask is answered") { reply.hasReply() }
        assertEquals(1, (reply.reply as ChooserAnswer<*, *>).response.toString().toInt())
        assertFalse(begun.single().isAlive)
    }

    @Test fun `the switch writes three files of the person's own and takes them away again, their portals conf otherwise as it was`() {
        val config = File(tmp, "config"); val data = File(tmp, "data")
        var reloads = 0
        val role = ChooserRole(File(config, "eufiles"), data, config, launcher = { "/opt/eufiles/bin/eufiles" }, reloadBus = { reloads++ })
        assertFalse(role.on)
        // the person already keeps a portals.conf, with a chooser of their own choice
        role.portalsConf.parentFile.mkdirs()
        role.portalsConf.writeText("# mine\n[preferred]\ndefault=gnome;gtk;\norg.freedesktop.impl.portal.FileChooser=kde\norg.freedesktop.impl.portal.Secret=gnome-keyring;\n")
        assertTrue(role.turn(true).contains("next time you log in")); assertTrue(role.on)
        assertEquals("[portal]\nDBusName=org.freedesktop.impl.portal.desktop.eufiles\nInterfaces=org.freedesktop.impl.portal.FileChooser;\n", role.portalFile.readText())
        assertEquals("[D-BUS Service]\nName=org.freedesktop.impl.portal.desktop.eufiles\nExec=/opt/eufiles/bin/eufiles --portal\n", role.serviceFile.readText())
        assertEquals(listOf("# mine", "[preferred]", "org.freedesktop.impl.portal.FileChooser=eufiles", "default=gnome;gtk;", "org.freedesktop.impl.portal.Secret=gnome-keyring;"), role.portalsConf.readLines())
        role.turn(true)   // twice: what was there before eufiles is still remembered
        assertTrue(role.turn(false).contains("desktop's own")); assertFalse(role.on)
        assertFalse(role.portalFile.exists()); assertFalse(role.serviceFile.exists())
        assertEquals(listOf("# mine", "[preferred]", "org.freedesktop.impl.portal.FileChooser=kde", "default=gnome;gtk;", "org.freedesktop.impl.portal.Secret=gnome-keyring;"), role.portalsConf.readLines())
        assertEquals(3, reloads)

        // no portals.conf of their own: made for the one line, gone with it
        role.portalsConf.delete()
        role.turn(true); assertEquals(listOf("[preferred]", "org.freedesktop.impl.portal.FileChooser=eufiles"), role.portalsConf.readLines())
        role.turn(false); assertFalse(role.portalsConf.exists())
        // a line they changed themselves meanwhile is theirs: left alone
        role.turn(true); role.portalsConf.writeText("[preferred]\norg.freedesktop.impl.portal.FileChooser=gtk\n")
        role.turn(false); assertEquals("gtk", role.preferred())

        // only a copy from a build runs: nothing is written
        val none = ChooserRole(File(tmp, "c2/eufiles"), File(tmp, "d2"), File(tmp, "c2"), launcher = { null })
        assertTrue(none.turn(true).contains("isn't installed")); assertFalse(none.on); assertFalse(File(tmp, "d2").exists()); assertFalse(File(tmp, "c2").exists())
    }

    @Test fun `what a program asks for is read as eufiles' chooser takes it`() {
        assertEquals(listOf("*.png", "*.jpg"), PortalChooser.acceptOf(listOf(arrayOf<Any>("Images", listOf(arrayOf<Any>(UInt32(0), "*.png"), arrayOf<Any>(UInt32(0), "*.jpg"))))))
        // a filter by kind, "all files", or a pattern that is no plain ending: everything is offered
        assertEquals(emptyList<String>(), PortalChooser.acceptOf(listOf(arrayOf<Any>("Images", listOf(arrayOf<Any>(UInt32(1), "image/png"))))))
        assertEquals(emptyList<String>(), PortalChooser.acceptOf(listOf(arrayOf<Any>("Text", listOf(arrayOf<Any>(UInt32(0), "*.txt"))), arrayOf<Any>("All", listOf(arrayOf<Any>(UInt32(0), "*"))))))
        assertEquals(emptyList<String>(), PortalChooser.acceptOf(listOf(arrayOf<Any>("Odd", listOf(arrayOf<Any>(UInt32(0), "report-*.pdf"))))))
        assertEquals(emptyList<String>(), PortalChooser.acceptOf(null))
        assertEquals(tmp, PortalChooser.folderOf((tmp.path + "\u0000").toByteArray()))
        assertEquals(tmp, PortalChooser.folderOf((tmp.path + "\u0000").toByteArray().toList()))
        assertNull(PortalChooser.folderOf("/nowhere/at/all\u0000".toByteArray())); assertNull(PortalChooser.folderOf(null))
        assertEquals("file:///made-up/Two%20with%20space.txt", PortalChooser.uriOf(File("/made-up/Two with space.txt")))
    }
}
