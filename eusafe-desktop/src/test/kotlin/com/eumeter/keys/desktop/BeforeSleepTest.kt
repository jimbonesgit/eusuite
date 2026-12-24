package com.eumeter.keys.desktop

import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/**
 * eusafe locks BEFORE the computer sleeps (docs/EUSAFE.md §14.35, finding 3 of the fourth read). Never the system's
 * bus, never logind, never a real sleep: a bus of this test's own (a `dbus-daemon` it starts and ends), a made-up
 * logind on it, and a stand-in for the hold on the sleep.
 */
class BeforeSleepTest {
    private var daemon: Process? = null
    private val opened = ArrayList<AutoCloseable>()

    @After fun end() { opened.forEach { runCatching { it.close() } }; daemon?.destroy(); daemon?.waitFor() }

    private fun bus(): String {
        val p = runCatching { ProcessBuilder("dbus-daemon", "--session", "--print-address", "--nofork").redirectError(ProcessBuilder.Redirect.DISCARD).start() }.getOrNull()
        assumeTrue("no dbus-daemon here", p != null)
        daemon = p
        return p!!.inputStream.bufferedReader().readLine().trim()
    }
    private fun connect(addr: String): DBusConnection = DBusConnectionBuilder.forAddress(addr).withShared(false).build().also { opened += it }
    private fun waitFor(what: String, ms: Long = 10_000, cond: () -> Boolean) {
        val until = System.currentTimeMillis() + ms
        while (!cond()) { check(System.currentTimeMillis() < until) { "timed out: $what" }; Thread.sleep(10) }
    }

    @Test fun theKeyIsGoneBeforeTheSleepIsLetGo() {
        val addr = bus()
        val logind = connect(addr).also { it.requestBusName(BeforeSleep.LOGIND) }
        val order = CopyOnWriteArrayList<String>()
        val key = java.util.concurrent.atomic.AtomicBoolean(true)
        var holds = 0
        val sleep = BeforeSleep(
            // (the lock is asked, and the key is wiped a little later, as the real one's is)
            lock = { order += "lock asked"; Thread { Thread.sleep(300); order += "key wiped"; key.set(false) }.start() },
            held = { key.get() },
            hold = { holds++; order += "sleep held back"; AutoCloseable { order += "sleep let go (key held: ${key.get()})" } },
            address = addr, note = { order += "note: $it" }).also { opened += it }
        assertTrue(sleep.start())
        sleep.arm()
        assertEquals(listOf("sleep held back"), order.toList())

        // somebody who is not logind says "about to sleep": not heard (a program of the account can only lock eusafe by it, and not even that)
        val other = connect(addr)
        other.sendMessage(Login1Manager.PrepareForSleep("/org/freedesktop/login1", true))
        Thread.sleep(600)
        assertEquals("only logind's word counts", listOf("sleep held back"), order.toList()); assertTrue(key.get())

        // logind says it: locked, the key seen gone, and only then is the sleep let go
        logind.sendMessage(Login1Manager.PrepareForSleep("/org/freedesktop/login1", true))
        waitFor("let go") { order.any { it.startsWith("sleep let go") } }
        assertEquals(listOf("sleep held back", "lock asked", "key wiped", "sleep let go (key held: false)"), order.toList())

        // awake, still locked: nothing is held back
        logind.sendMessage(Login1Manager.PrepareForSleep("/org/freedesktop/login1", false))
        Thread.sleep(400)
        assertEquals(1, holds)
        // unlocked again: held back again; locked by the person: let go at once
        key.set(true); sleep.arm(); assertEquals(2, holds)
        key.set(false); sleep.disarm()
        assertEquals("sleep let go (key held: false)", order.last())
        // locked, a sleep asks nothing of eusafe
        val n = order.size
        logind.sendMessage(Login1Manager.PrepareForSleep("/org/freedesktop/login1", true))
        Thread.sleep(400)
        assertEquals(n, order.size)
    }

    /** A key that is not wiped in time does not hold the computer for ever: the sleep is let go after [BeforeSleep.WIPE_MS], and the lock was asked. */
    @Test fun aLockThatDoesNotFinishHoldsTheSleepOnlySoLong() {
        val order = CopyOnWriteArrayList<String>()
        val sleep = BeforeSleep(lock = { order += "lock asked" }, held = { true }, hold = { AutoCloseable { order += "let go" } }, address = "unix:path=/nonexistent/eusafe-test-bus", note = { order += "note" })
        assertFalse("no bus: said, and nothing breaks", sleep.start()); assertEquals(listOf("note"), order.toList())
        sleep.arm()
        val t = System.nanoTime()
        sleep.goingToSleep()
        val ms = (System.nanoTime() - t) / 1_000_000
        assertEquals(listOf("note", "lock asked", "let go"), order.toList())
        assertTrue("held $ms ms", ms in BeforeSleep.WIPE_MS - 100..BeforeSleep.WIPE_MS + 2_000)
    }

    /** The real program's own way (the system's bus, logind's lock) is closed to every test, this one included. */
    @Test fun aTestNeverReachesTheSystemsBusOrLogind() {
        assertTrue(BeforeSleep.inTest())
        val notes = ArrayList<String>()
        assertFalse(BeforeSleep(lock = {}, held = { false }, note = { notes += it }).start())
        assertEquals(1, notes.size)
        assertEquals(null, BeforeSleep.inhibitor())
    }

    @Test fun theHoldIsLogindsDelayLockAroundAChildThatOnlyWaits() {
        assertEquals(listOf("/usr/bin/systemd-inhibit", "--what=sleep", "--mode=delay", "--who=eusafe", "--why=eusafe locks before the computer sleeps", "cat"),
            BeforeSleep.command("/usr/bin/systemd-inhibit"))
        // where the hold cannot be taken it is said once, and arming again says nothing more
        val notes = ArrayList<String>()
        val sleep = BeforeSleep(lock = {}, held = { true }, hold = { null }, address = "unix:path=/nonexistent/eusafe-test-bus", note = { notes += it })
        sleep.arm(); sleep.arm(); sleep.disarm(); sleep.arm()
        assertEquals(1, notes.size); assertTrue(notes[0], "cannot hold the computer's sleep back" in notes[0])
    }
}
