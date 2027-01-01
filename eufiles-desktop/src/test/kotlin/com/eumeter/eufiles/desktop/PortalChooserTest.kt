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
import org.junit.Assume.assumeFalse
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
 * xdg-desktop-portal there, with the package's files and the one the switch wrote, and asks it for files as any program would: the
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

    /** Ends [p] and what it started: the service inside bwrap is a program of its own, and stays when only bwrap is ended. */
    private fun stop(p: Process) {
        val all = p.descendants().toList() + p.toHandle()
        all.forEach { it.destroy() }
        all.forEach { h -> runCatching { h.onExit().get(5, TimeUnit.SECONDS) }.onFailure { h.destroyForcibly() } }
    }

    @After fun end() {
        opened.reversed().forEach { runCatching { it.close() } }
        started.reversed().forEach { stop(it) }
        tmp.deleteRecursively()
    }

    private fun chooser(addr: String, fallback: String = "org.eu.test.gtk", choose: (PortalChooser.Ask, (Process) -> Unit) -> List<File>?) =
        PortalChooser(addr, choose, listOf("org.eu.test.gone", fallback)).also { opened += AutoCloseable { it.stop() }; assertTrue(it.start()) }

    /** The desktop's own chooser program, stood in for: says what it was asked, answers with a made-up place. */
    private fun standInGtk(addr: String, asked: MutableList<String>, name: String = "org.eu.test.gtk", file: File? = null, writable: Boolean? = null) {
        val c = connect(addr)
        c.exportObject(PortalChooser.PATH, object : ImplFileChooser {
            override fun getObjectPath() = PortalChooser.PATH
            private fun answer(what: String, title: String): Answer {
                asked += "$what: $title"
                return Answer(UInt32(0), mapOf<String, Variant<*>>("uris" to Variant(listOf(if (file != null) "file://${file.toURI().rawPath}" else "file:///made-up/by-gtk/$what"), "as")) + (if (writable != null) mapOf("writable" to Variant(writable)) else emptyMap()))
            }
            override fun OpenFile(handle: DBusPath, appId: String, parentWindow: String, title: String, options: Map<String, Variant<*>>) = answer("OpenFile", title)
            override fun SaveFile(handle: DBusPath, appId: String, parentWindow: String, title: String, options: Map<String, Variant<*>>) = answer("SaveFile", title)
            override fun SaveFiles(handle: DBusPath, appId: String, parentWindow: String, title: String, options: Map<String, Variant<*>>) = answer("SaveFiles", title)
        })
        c.getRemoteObject("org.freedesktop.DBus", "/org/freedesktop/DBus", DBus::class.java).RequestName(name, UInt32(4))
    }
    private fun uris(a: Answer) = (a.results["uris"]?.value as? List<*>).orEmpty().map { it.toString() }

    // ── the real service ──────────────────────────────────────────────────────────────────────────────────────────

    private val packageShare = File("package/usr/share")
    /** This test's own /usr/share: the desktop's files as GNOME ships them, and eufiles' package's when [withEufiles]. */
    private fun share(withEufiles: Boolean): File = File(tmp, "share").apply {
        deleteRecursively(); val d = File(this, "xdg-desktop-portal"); File(d, "portals").mkdirs()
        val gtk = listOf("FileChooser", "AppChooser", "Print", "Notification", "Inhibit", "Access", "Account", "Email", "DynamicLauncher", "Lockdown", "Settings")
        val gnome = gtk - setOf("Inhibit", "Email") + listOf("Background", "Clipboard", "GlobalShortcuts", "InputCapture", "RemoteDesktop", "ScreenCast", "Screenshot", "Usb", "Wallpaper")
        for ((name, bus, has) in listOf(Triple("gnome", "org.eu.test.gnome", gnome), Triple("gtk", "org.eu.test.gtk", gtk), Triple("gnome-keyring", "org.eu.test.secrets", listOf("Secret"))))
            File(d, "portals/$name.portal").writeText("[portal]\nDBusName=$bus\nInterfaces=${has.joinToString(";") { "org.freedesktop.impl.portal.$it" }};\nUseIn=gnome\n")
        File(d, "gnome-portals.conf").writeText("[preferred]\ndefault=gnome;gtk;\norg.freedesktop.impl.portal.Secret=gnome-keyring;\n")
        if (withEufiles) packageShare.copyRecursively(this, overwrite = true)
    }
    private fun role(config: File, desktop: String? = "ubuntu:GNOME", launcher: () -> String? = { "/opt/eufiles/bin/eufiles" }) = ChooserRole(File(config, "eufiles"), config, File(tmp, "data"), launcher,
        env = { mapOf("XDG_CURRENT_DESKTOP" to desktop, "XDG_DATA_DIRS" to File(tmp, "share").path, "XDG_CONFIG_DIRS" to File(tmp, "xdg").path)[it] }, etc = File(tmp, "etc"), share = File(tmp, "share"))

    /** The service's own runtime folder, where the desktop's document store hands files to sandboxed programs. */
    private val runtime = File(tmp, "run").apply { mkdirs() }

    private class Service(val process: Process, val out: File) {
        /** Which program it chose for each part of the desktop. */
        fun chose(): Map<String, String> = Regex("""Using (\S+)\.portal for org\.freedesktop\.impl\.portal\.(\w+)""").findAll(out.readText()).groupBy({ it.groupValues[2] }, { it.groupValues[1] }).mapValues { it.value.distinct().joinToString("+") }
    }
    /**
     * The real xdg-desktop-portal on the private bus, with [config] as the person's ~/.config.
     * [alone]: without the computer's own /usr/share/xdg-desktop-portal, which the service reads besides the folders it is
     * given: once eufiles is installed here, "eufiles removed" would find the installed one (2027-01-01). A service
     * hidden so can say what it chose, and answer nobody: it may not look at who asks.
     * [only]: everything from this one folder instead, the .portal files and the settings file: such a one answers.
     */
    private fun service(addr: String, config: File, alone: Boolean = false, only: File? = null): Service {
        val xdp = File("/usr/libexec/xdg-desktop-portal"); assumeTrue("no xdg-desktop-portal here", xdp.canExecute())
        val out = File(tmp, "xdp${started.size}.out")
        val own = "/usr/share/xdg-desktop-portal"
        val hide = if (alone && File(own).isDirectory) listOf("bwrap", "--dev-bind", "/", "/", "--tmpfs", own, "--die-with-parent", "--") else emptyList()
        val p = ProcessBuilder(hide + listOf(xdp.path, "-v")).apply {
            environment() += mapOf("DBUS_SESSION_BUS_ADDRESS" to addr, "XDG_CURRENT_DESKTOP" to "ubuntu:GNOME", "XDG_DATA_DIRS" to File(tmp, "share").path, "XDG_CONFIG_HOME" to config.path,
                "XDG_CONFIG_DIRS" to File(tmp, "xdg").path, "XDG_DATA_HOME" to File(tmp, "data").path, "GSETTINGS_SCHEMA_DIR" to "/usr/share/glib-2.0/schemas", "GSETTINGS_BACKEND" to "memory", "XDG_RUNTIME_DIR" to runtime.path)
            if (only != null) environment()["XDG_DESKTOP_PORTAL_DIR"] = only.path
            environment().remove("DISPLAY"); environment().remove("WAYLAND_DISPLAY")
        }.redirectErrorStream(true).redirectOutput(out).start().also { started += it }
        val names = connect(addr).getRemoteObject("org.freedesktop.DBus", "/org/freedesktop/DBus", DBus::class.java)
        runCatching { until("the desktop's service is on the private bus") { names.NameHasOwner("org.freedesktop.portal.Desktop") } }.onFailure { throw AssertionError("${it.message}; it said\n" + out.readText().takeLast(900)) }
        return Service(p, out)
    }
    private fun ask(addr: String, title: String): PortalRequest.Response {
        val c = connect(addr); val got = CopyOnWriteArrayList<PortalRequest.Response>()
        opened += c.addSigHandler(PortalRequest.Response::class.java) { got += it }
        val handle = c.getRemoteObject("org.freedesktop.portal.Desktop", "/org/freedesktop/portal/desktop", PortalFileChooser::class.java).OpenFile("", title, mapOf("multiple" to Variant(true)))
        until("the answer to '$title' comes back") { got.any { it.path == handle.path } }
        return got.first { it.path == handle.path }
    }
    private fun chosen(r: PortalRequest.Response) = (r.results["uris"]?.value as? List<*>).orEmpty().map { it.toString() }

    @Test fun `the real desktop service - on, a program's ask comes to eufiles - eufiles removed with the switch still on, the desktop's own answers - and nothing else ever changes`() {
        val config = File(tmp, "config"); val addr = bus()
        fun restarted(old: Service, alone: Boolean = false, only: File? = null): Service {
            stop(old.process)
            val names = connect(addr).getRemoteObject("org.freedesktop.DBus", "/org/freedesktop/DBus", DBus::class.java)
            until("the old one left") { !names.NameHasOwner("org.freedesktop.portal.Desktop") }
            return service(addr, config, alone, only)
        }
        // installed, the switch off: as without eufiles
        share(withEufiles = true)
        var s = service(addr, config, alone = true); val before = s.chose()
        assertEquals(mapOf("FileChooser" to "gnome", "ScreenCast" to "gnome", "Screenshot" to "gnome", "Settings" to "gnome+gtk", "Secret" to "gnome-keyring"), before.filterKeys { it in setOf("FileChooser", "ScreenCast", "Screenshot", "Settings", "Secret") })
        // on: only the file chooser is another
        val role = role(config); assertTrue(role.turn(true).contains("next time you log in")); assertTrue(role.on)
        val asks = CopyOnWriteArrayList<PortalChooser.Ask>()
        val eufiles = chooser(addr) { ask, _ -> asks += ask; listOf(File("/made-up/One.pdf"), File("/made-up/Two with space.txt")) }
        s = restarted(s); assertEquals(before + ("FileChooser" to "eufiles"), s.chose())
        val r = ask(addr, "Attach files"); assertEquals(0, r.response.toInt())
        assertEquals(listOf("file:///made-up/One.pdf", "file:///made-up/Two%20with%20space.txt"), chosen(r))
        assertEquals(PortalChooser.Ask("Attach files", true, null, emptyList()), asks.single())
        // eufiles removed, the switch and its line still there
        eufiles.stop(); share(withEufiles = false); assertTrue(role.on)
        // (the service that runs since the login still names eufiles: it says the chooser could not be shown, and hangs nobody)
        assertEquals(2, ask(addr, "Attach now").response.toInt())
        s = restarted(s, alone = true); assertEquals(before, s.chose())
        // (the same files in one folder: the desktop's, and the settings file the switch left)
        val one = File(tmp, "one"); File(tmp, "share/xdg-desktop-portal/portals").copyRecursively(one)
        File(config, "xdg-desktop-portal").listFiles().orEmpty().also { assertTrue(it.isNotEmpty()) }.forEach { it.copyTo(File(one, it.name)) }
        s = restarted(s, only = one); assertEquals(before, s.chose())
        val asked = CopyOnWriteArrayList<String>(); standInGtk(addr, asked, "org.eu.test.gnome")
        assertEquals(listOf("file:///made-up/by-gtk/OpenFile"), chosen(ask(addr, "Attach again"))); assertEquals(listOf("OpenFile: Attach again"), asked.toList())
    }

    /** The desktop's own document store, on the private bus and in the test's folders: what stands between a sandboxed program and a file. */
    private fun documents(addr: String) {
        val names = connect(addr).getRemoteObject("org.freedesktop.DBus", "/org/freedesktop/DBus", DBus::class.java)
        for ((program, name) in listOf("xdg-permission-store" to "org.freedesktop.impl.portal.PermissionStore", "xdg-document-portal" to "org.freedesktop.portal.Documents")) {
            val exe = File("/usr/libexec/$program"); assumeTrue("no $program here", exe.canExecute())
            val out = File(tmp, "$program.out")
            started += ProcessBuilder(exe.path).apply {
                environment() += mapOf("DBUS_SESSION_BUS_ADDRESS" to addr, "XDG_RUNTIME_DIR" to runtime.path, "XDG_DATA_HOME" to File(tmp, "data").path)
            }.redirectErrorStream(true).redirectOutput(out).start()
            runCatching { until("$program is on the private bus", 10_000) { names.NameHasOwner(name) || "fuse init failed" in out.readText() } }.onFailure { throw AssertionError("${it.message}; it said\n" + out.readText()) }
            // no document store where it may not mount its folder (from a terminal inside a snap, VS Code's for one: AppArmor says no to fusermount3)
            assumeFalse("the document store may not mount its folder from here", "fuse init failed" in out.readText())
        }
    }

    /**
     * A program in a sandbox as Flatpak makes one (bubblewrap, a `/.flatpak-info` that names the program, its own view of
     * the document store and nothing else of the test's folders): asks for a file, then adds a line to it.
     * What it says: where the file is for it, then "saved" or why not.
     */
    private fun sandboxed(addr: String, title: String): List<String> {
        val app = "org.eu.test.Editor"
        val info = File(tmp, "flatpak-info").apply { writeText("[Application]\nname=$app\nruntime=runtime/org.eu.test.Platform/x86_64/1\n\n[Instance]\ninstance-id=4711\n") }
        val program = File(tmp, "editor.py").apply { writeText("""
            |import sys
            |from urllib.parse import unquote, urlparse
            |from gi.repository import Gio, GLib
            |F = Gio.DBusConnectionFlags
            |bus = Gio.DBusConnection.new_for_address_sync(sys.argv[1], F.AUTHENTICATION_CLIENT | F.MESSAGE_BUS_CONNECTION, None, None)
            |loop = GLib.MainLoop(); got = []
            |bus.signal_subscribe(None, 'org.freedesktop.portal.Request', 'Response', None, None, 0, lambda *a: (got.append(a[5].unpack()), loop.quit()))
            |bus.call_sync('org.freedesktop.portal.Desktop', '/org/freedesktop/portal/desktop', 'org.freedesktop.portal.FileChooser', 'OpenFile',
            |              GLib.Variant('(ssa{sv})', ('', sys.argv[2], {})), None, 0, 20000, None)
            |GLib.timeout_add_seconds(30, loop.quit)
            |if not got: loop.run()
            |if not got: sys.exit('no answer')
            |path = unquote(urlparse(got[0][1]['uris'][0]).path)
            |print(path); print(open(path).readline().strip())
            |try:
            |    with open(path, 'a') as f: f.write('a line by the sandboxed program\n')
            |    print('saved')
            |except OSError as e: print('not saved:', type(e).__name__)
            |""".trimMargin()) }
        // what bubblewrap says of the sandbox it made, kept where Flatpak keeps it: the service looks the program up there
        val instance = File(runtime, ".flatpak/4711/bwrapinfo.json").apply { parentFile.mkdirs() }
        val out = File(tmp, "editor.out")
        val p = ProcessBuilder("sh", "-c", "exec bwrap --info-fd 9 \"\$@\" 9>'${instance.path}'", "sh", "--ro-bind", "/usr", "/usr", "--symlink", "usr/lib", "/lib", "--symlink", "usr/lib64", "/lib64", "--symlink", "usr/bin", "/bin", "--ro-bind", "/etc", "/etc",
            "--proc", "/proc", "--dev", "/dev", "--ro-bind", info.path, "/.flatpak-info", "--ro-bind", program.path, "/app/editor.py", "--ro-bind", File(tmp, "bus").path, "/run/bus",
            "--bind", File(runtime, "doc/by-app/$app").path, "/run/flatpak/doc", "--bind", File(runtime, "doc/by-app/$app").path, File(runtime, "doc").path,
            "--die-with-parent", "--unshare-pid", "--clearenv", "--setenv", "PATH", "/usr/bin", "python3", "/app/editor.py", "unix:path=/run/bus", title)
            .redirectErrorStream(true).redirectOutput(out).start().also { started += it }
        assertTrue("the sandboxed program never ended", p.waitFor(60, TimeUnit.SECONDS))
        assertEquals(out.readText(), 0, p.exitValue())
        return out.readLines()
    }

    /** A Flatpak editor that opened a document through eufiles' chooser must be able to save it (asked by the audit of 2026-12-29). */
    @Test fun `a sandboxed program can save the file eufiles' chooser gave it`() {
        assumeTrue("no bwrap here", File("/usr/bin/bwrap").canExecute())
        assumeTrue("no python3 with GLib here", runCatching { ProcessBuilder("python3", "-c", "from gi.repository import Gio").start().waitFor() == 0 }.getOrDefault(false))
        val config = File(tmp, "config"); val addr = bus(); share(withEufiles = true); assertTrue(role(config).turn(true).isNotEmpty())
        documents(addr); val s = service(addr, config)
        val letter = File(tmp, "home/My letter.txt").apply { parentFile.mkdirs(); writeText("Dear made-up friend\n") }
        var own = true
        chooser(addr) { _, _ -> if (own) listOf(letter) else null }

        val said = sandboxed(addr, "Open a letter")
        assertEquals("the file as the sandbox sees it, not where it is: $said\n${s.out.readText().takeLast(900)}", "My letter.txt" to false, File(said[0]).name to (said[0] == letter.path))
        assertEquals(listOf("Dear made-up friend", "saved"), said.drop(1))
        assertEquals("Dear made-up friend\na line by the sandboxed program\n", letter.readText())

        // the desktop's own chooser with "read-only" picked in it: the same service gives that file to read only, so the word is what decides
        val other = File(tmp, "home/Another.txt").apply { writeText("Only to read\n") }
        own = false; standInGtk(addr, CopyOnWriteArrayList(), file = other, writable = false)
        assertEquals(listOf("Only to read", "not saved: PermissionError"), sandboxed(addr, "Open another").drop(1))
        assertEquals("Only to read\n", other.readText())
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
        val given = eufiles.OpenFile(h, "", "", "Open", emptyMap())
        assertEquals(listOf("file:///made-up/a.txt"), uris(given)); assertEquals(true, given.results["writable"]?.value)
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

    private val key = "org.freedesktop.impl.portal.FileChooser"

    @Test fun `the switch copies the system's file with its one line, and takes the copy away again`() {
        share(withEufiles = true); val config = File(tmp, "config"); val role = role(config); val made = File(config, "xdg-desktop-portal/gnome-portals.conf")
        assertFalse(role.on); role.turn(true); role.turn(true)
        assertEquals(listOf("[preferred]", "$key=eufiles;gnome;gtk;", "default=gnome;gtk;", "org.freedesktop.impl.portal.Secret=gnome-keyring;"), made.readLines().filter { !it.startsWith("#") })
        assertEquals(listOf("org.eu.test.gnome", "org.eu.test.gtk", PortalChooser.GTK), role.others())
        role.turn(false); assertFalse(role.on); assertFalse(made.exists())
        assertEquals("off, an ask that still comes is passed on", listOf("org.eu.test.gnome", "org.eu.test.gtk", PortalChooser.GTK), role.others())
        // the person wrote in the copy meanwhile: only the line goes
        role.turn(true); made.appendText("org.freedesktop.impl.portal.Print=gtk\n"); role.turn(false)
        assertFalse(made.readText().contains(key)); assertTrue(made.readText().contains("Print=gtk")); assertTrue(made.readText().contains("default=gnome;gtk;"))
    }

    @Test fun `a file of the person's own is the one it writes in, the desktop's before the general one`() {
        share(withEufiles = true); val config = File(tmp, "config"); val role = role(config)
        val general = File(config, "xdg-desktop-portal/portals.conf"); val gnome = File(config, "xdg-desktop-portal/gnome-portals.conf"); general.parentFile.mkdirs()
        val mine = "# mine\n[preferred]\ndefault=gnome;gtk;\n$key=kde\norg.freedesktop.impl.portal.Secret=gnome-keyring;\n"
        general.writeText(mine)
        role.turn(true)
        assertEquals(listOf("# mine", "[preferred]", "$key=eufiles;kde;gnome;gtk;", "default=gnome;gtk;", "org.freedesktop.impl.portal.Secret=gnome-keyring;"), general.readLines()); assertFalse(gnome.exists())
        role.turn(false); assertEquals(mine.lines().toSet(), general.readText().lines().toSet())
        // both: the service reads the desktop's own first, so the line goes there
        gnome.writeText("[preferred]\ndefault=gtk\n"); val g = general.readText()
        role.turn(true); assertEquals(listOf("[preferred]", "$key=eufiles;gtk;gnome;", "default=gtk"), gnome.readLines()); assertEquals(g, general.readText())
        // they name another chooser themselves meanwhile: theirs, left alone
        gnome.writeText("[preferred]\n$key=kde\n"); role.turn(false); assertEquals("[preferred]\n$key=kde\n", gnome.readText())
    }

    @Test fun `it is not turned on where it could not work, and nothing is written`() {
        share(withEufiles = true); val config = File(tmp, "config")
        assertTrue(role(config, launcher = { null }).turn(true).contains("isn't installed"))
        File(tmp, "share/xdg-desktop-portal/gnome-portals.conf").delete()
        assertTrue(role(config, desktop = null).turn(true).contains("can't tell which desktop"))
        share(withEufiles = false); assertTrue(role(config).turn(true).contains("without the part"))
        assertFalse(File(config, "xdg-desktop-portal").exists()); assertFalse(role(config).on)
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
