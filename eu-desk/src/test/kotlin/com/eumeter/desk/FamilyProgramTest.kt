package com.eumeter.desk

import com.eumeter.desk.FamilyProgram.Place
import com.eumeter.desk.FamilyProgram.Seen
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.types.UInt32
import org.freedesktop.dbus.types.Variant
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.image.BufferedImage
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Which program a process runs, by its file and not by a name it can arrange (docs/EUSAFE.md §14.50). The seventh
 * reader's own trick is played here, on processes this test starts and ends itself: a program bound over another's
 * path in a user and mount namespace of its own, which needs no administrator. Where this computer does not allow
 * that, those tests are skipped and say so.
 */
class FamilyProgramTest {
    @get:Rule val tmp = TemporaryFolder()
    private val ended = ArrayList<Process>()
    private val opened = ArrayList<AutoCloseable>()
    @After fun end() {
        opened.reversed().forEach { runCatching { it.close() } }
        ended.forEach { it.destroyForcibly(); it.waitFor(5, TimeUnit.SECONDS) }
    }

    private fun real(p: String) = File(p).toPath().toRealPath().toString()
    private fun python(): String { val p = File("/usr/bin/python3"); assumeTrue("no python3 here", p.canExecute()); return real(p.path) }

    /** [program] bound over [over] in namespaces of its own and started under that name; it must print a line first. */
    private fun arranged(program: String, over: String, vararg args: String): Process {
        assumeTrue("no unshare here", File("/usr/bin/unshare").canExecute())
        // (only "not allowed" skips: tried first with nothing started under the name. Anything else that goes wrong fails.)
        val trial = ProcessBuilder("/usr/bin/unshare", "-Urm", "sh", "-c", "mount --bind \"$1\" \"$2\" && echo may", "sh", program, over).redirectErrorStream(true).start()
        val may = trial.inputStream.bufferedReader().readText().trim(); trial.waitFor()
        if (may != "may") System.err.println("SKIPPED: this computer does not let a program make mounts of its own: $may")
        assumeTrue("SKIPPED: this computer does not let a program make mounts of its own: $may", may == "may")
        val p = ProcessBuilder(listOf("/usr/bin/unshare", "-Urm", "sh", "-c", "mount --bind \"$1\" \"$2\" && shift 2 && exec \"$@\"", "sh", program, over) + args)
            .redirectErrorStream(true).start().also { ended += it }
        assertEquals("the program under the arranged name runs", "up", p.inputStream.bufferedReader().readLine())
        return p
    }

    @Test fun aProgramIsKnownByItsFileAndItsStart() {
        val me = FamilyProgram.look(ProcessHandle.current().pid())
        assertEquals(Place.HERE, me.place); assertNotNull(me.started); assertTrue(me.named); assertTrue(me.runs(me.exe!!))
        assertEquals("what it runs is the file at that place", FamilyProgram.idOf(me.exe!!), me.file)
        assertFalse("not another program's place", me.runs("/usr/bin/env")); assertFalse(me.runs(""))
        assertTrue(me.same(FamilyProgram.look(me.pid)))
        assertFalse("another start under the same number", me.same(Seen(me.pid, "1", me.exe, me.file, me.place)))
        assertFalse("another file", me.same(Seen(me.pid, me.started, me.exe, "1:2", me.place)))
        // a second name of the same file is not the place that was meant
        val link = File(tmp.root, "other-name"); java.nio.file.Files.createSymbolicLink(link.toPath(), File(me.exe!!).toPath())
        assertEquals(FamilyProgram.idOf(link.path), me.file); assertFalse(me.runs(link.path))
        // gone, or not to be looked at: never "here", never named
        val gone = FamilyProgram.look(999_999_999)
        assertEquals(Place.UNKNOWN, gone.place); assertNull(gone.started); assertFalse(gone.named); assertFalse(gone.same(gone))
        assertFalse("nothing is vouched for without a file", Seen(1, "1", "/usr/bin/env", null, Place.HERE).named)
    }

    /** An update replaces a program's file while it runs: it is no longer the file at that place, whatever stands there now. */
    @Test fun aProgramWhoseFileWasReplacedIsNoLongerTheOneAtThatPlace() {
        val at = File(tmp.root, "program"); File(python()).copyTo(at); at.setExecutable(true)
        val p = ProcessBuilder(at.path, "-c", "import time; print('up', flush=True); time.sleep(60)").redirectErrorStream(true).start().also { ended += it }
        assumeTrue("a copy of python runs", p.inputStream.bufferedReader().readLine() == "up")
        assertTrue(FamilyProgram.look(p.pid()).runs(at.path))
        val next = File(tmp.root, "next"); File(python()).copyTo(next); next.renameTo(at)
        val now = FamilyProgram.look(p.pid())
        assertFalse(now.runs(at.path)); assertFalse(now.named); assertEquals("${at.path} (deleted)", now.exe)
    }

    @Test fun aNameArrangedInMountsOfItsOwnIsNotTheProgram() {
        val python = python(); val over = "/usr/bin/xz"
        assumeTrue("no $over here", File(over).isFile && real(over) == over)
        val p = arranged(python, over, over, "-c", "import time; print('up', flush=True); time.sleep(60)")
        val seen = FamilyProgram.look(p.pid())
        assertEquals("the kernel's link says the arranged name: what used to be believed", over, seen.exe)
        // each of the two looks sees it by itself
        assertEquals("it lives in namespaces of its own", Place.ELSEWHERE, seen.place)
        assertEquals("what it runs is python", FamilyProgram.idOf(python), seen.file)
        assertNotEquals("and not the file at that place", FamilyProgram.idOf(over), seen.file)
        assertFalse(seen.runs(over)); assertFalse(seen.named)
        assertFalse("the file alone gives it away", Seen(seen.pid, seen.started, seen.exe, seen.file, Place.HERE).runs(over))
        assertFalse("so does the place alone, were the file the right one", Seen(seen.pid, seen.started, seen.exe, FamilyProgram.idOf(over), Place.ELSEWHERE).runs(over))
        assertTrue("(both right: it is the program)", Seen(seen.pid, seen.started, seen.exe, FamilyProgram.idOf(over), Place.HERE).runs(over))
    }

    /**
     * The tray's side of it, on a private bus: a program that is not the desktop's panel but is called
     * /usr/bin/gnome-shell (or another of [FamilyTray.HOSTS] that is on this computer) presses "Open".
     */
    @Test fun aPressByAProgramThatArrangedThePanelsNameIsFromOutside() {
        val gdbus = "/usr/bin/gdbus"; assumeTrue("no gdbus here", File(gdbus).canExecute())
        val host = FamilyTray.HOSTS.map { "/usr/bin/$it" }.firstOrNull { File(it).isFile && real(it) == it }
        assumeTrue("SKIPPED: none of the desktop's panel programs is on this computer", host != null)
        val d = runCatching { ProcessBuilder("dbus-daemon", "--session", "--print-address", "--nofork").redirectError(ProcessBuilder.Redirect.DISCARD).start() }.getOrNull()
        assumeTrue("no dbus-daemon here", d != null); ended += d!!
        val addr = d.inputStream.bufferedReader().readLine().trim()
        fun connect(): DBusConnection = DBusConnectionBuilder.forAddress(addr).withShared(false).build().also { opened += it }
        val opens = AtomicInteger(); val out = AtomicInteger()
        val mark = { BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB).also { g -> for (y in 20 until 44) for (x in 20 until 44) g.setRGB(x, y, 0xFFFFA040.toInt()) } }
        // (another program holds the watcher's name, as kded does beside plasmashell: the panel is then known by its program)
        val w = object : Watcher { override fun getObjectPath() = FamilyTray.WATCHER_PATH; @Volatile var got: String? = null; override fun RegisterStatusNotifierItem(service: String) { got = service } }
        connect().let { it.exportObject(FamilyTray.WATCHER_PATH, w); it.requestBusName(FamilyTray.WATCHER) }
        val t = StayTray("eutest", mark, onOpen = { opens.incrementAndGet() }, onQuit = {}, hidden = { true }, locked = { false },
            address = addr, goneMs = 60_000, onOpenOutside = { out.incrementAndGet() }, onQuitOutside = {})
        opened += t; t.set(true)
        fun until(what: String, ok: () -> Boolean) { val end = System.currentTimeMillis() + 10_000; while (!ok()) { assertTrue("timed out: $what", System.currentTimeMillis() < end); Thread.sleep(20) } }
        until("in the tray") { t.up && w.got != null }
        val name = w.got!!
        val menu = connect().getRemoteObject(name, FamilyTray.MENU_PATH, DbusMenu::class.java)
        until("the menu") { runCatching { menu.GetLayout(0, -1, emptyList()).b.children.size }.getOrNull() == 2 }
        // (the second unshare gives it back this account's number, by which the bus lets it in; the mounts stay)
        val press = listOf("call", "--address", addr, "--dest", name, "--object-path", FamilyTray.MENU_PATH, "--method", "com.canonical.dbusmenu.Event", "1", "clicked", "<int32 0>", "uint32 0")
        val uid = java.nio.file.Files.getAttribute(File("/proc/self").toPath(), "unix:uid").toString()
        arranged(gdbus, host!!, "sh", "-c", "echo up; exec unshare -U --map-user=$uid --map-group=$uid \"$@\"", "sh", host, *press.toTypedArray())
        until("the press arrives") { opens.get() + out.get() > 0 }
        Thread.sleep(200)
        assertEquals("called ${host}, it is not the person's press", 0, opens.get()); assertEquals(1, out.get())
        // and the panel itself, were it the one that asks, is known: by its own file at its own place
        assertTrue(FamilyTray.isHost(Seen(5, "9", host, FamilyProgram.idOf(host), Place.HERE)))
        assertFalse(FamilyTray.isHost(Seen(5, "9", host, FamilyProgram.idOf(gdbus), Place.HERE)))
        assertFalse(FamilyTray.isHost(Seen(5, "9", host, FamilyProgram.idOf(host), Place.ELSEWHERE)))
        assertFalse(FamilyTray.isHost(Seen(5, null, host, FamilyProgram.idOf(host), Place.HERE)))
        assertFalse("the right file at a place that is no panel's", FamilyTray.isHost(Seen(5, "9", gdbus, FamilyProgram.idOf(gdbus), Place.HERE)))
    }
}
