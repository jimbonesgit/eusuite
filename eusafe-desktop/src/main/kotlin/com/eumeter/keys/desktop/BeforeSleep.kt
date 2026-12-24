package com.eumeter.keys.desktop

import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.DBusInterface
import org.freedesktop.dbus.messages.DBusSignal
import java.io.File

/** logind's word that the computer is about to sleep (true) or has woken (false): a signal on the system's bus, heard and never answered. */
@DBusInterfaceName("org.freedesktop.login1.Manager")
interface Login1Manager : DBusInterface {
    class PrepareForSleep(path: String, @JvmField val start: Boolean) : DBusSignal(path, start)
}

/**
 * EUSAFE LOCKS BEFORE THE COMPUTER SLEEPS, NOT AFTER IT WAKES (2026-12-24, docs/EUSAFE.md §14.35).
 *
 * Until this date eusafe learnt of a sleep only afterwards (its clock had jumped: [ComputerUse]) and locked then.
 * Through the sleep the key stayed in memory, and a sleep to disk (hibernation, or a suspend that turns into one)
 * wrote that memory, key and all, into the picture on the disk.
 *
 * Now, while the vault is unlocked ([arm]):
 *  - eusafe HOLDS THE SLEEP BACK A MOMENT: logind's delay lock, taken by `systemd-inhibit --what=sleep --mode=delay`
 *    with a child that only waits. (The lock is a file handed over the bus, which the bus library eusafe carries
 *    cannot take, so the system's own tool holds it.) logind waits for it, as long as its own limit says (5 s
 *    unless the computer's owner changed it), before it sleeps;
 *  - it HEARS logind say the computer is about to sleep (`PrepareForSleep(true)` on the system's bus), LOCKS, waits
 *    until the key is wiped ([held], at most [WIPE_MS]), and only then lets the sleep go;
 *  - locked, it holds nothing back ([disarm]) and has nothing to do.
 * Where the bus or the tool is not there (no systemd), or the lock is not waited for, eusafe still locks when it
 * hears of the sleep if it gets the time, and locks on waking as before; nothing is promised there, and [start]
 * says on the error output what was missing. A program of this account can send eusafe nothing here: only the
 * system's logind may send that signal on the system's bus.
 */
class BeforeSleep(
    private val lock: () -> Unit,
    /** Whether the vault's key is in memory. */
    private val held: () -> Boolean,
    /** Takes the delay lock; closing it lets the sleep go. Null: it could not be taken. */
    private val hold: () -> AutoCloseable? = ::inhibitor,
    /** The bus to listen on; null: the system's. (The tests give a bus of their own, never the system's.) */
    private val address: String? = null,
    private val note: (String) -> Unit = { System.err.println("eusafe: $it") },
) : AutoCloseable {
    private var conn: DBusConnection? = null
    private var handler: AutoCloseable? = null
    private var holding: AutoCloseable? = null
    @Volatile private var armed = false

    /** Listen for the sleep. False: this computer gives no way to (said once). */
    @Synchronized fun start(): Boolean = runCatching {
        // (a test never reaches the system's bus: it gives one of its own, or hears nothing)
        check(address != null || !inTest()) { "a test" }
        val c = (if (address != null) DBusConnectionBuilder.forAddress(address) else DBusConnectionBuilder.forSystemBus()).withShared(false).build()
        conn = c
        handler = c.addSigHandler(Login1Manager.PrepareForSleep::class.java) { s -> if (fromLogind(c, s.source)) { if (s.start) goingToSleep() else woke() } }
        true
    }.getOrElse { note("cannot hear the computer going to sleep (${it.javaClass.simpleName}): eusafe locks when it wakes, as before"); false }

    /**
     * ONLY LOGIND'S WORD COUNTS. On the system's bus any program may send a signal under any interface's name; what it
     * cannot do is be the one that owns logind's name there. So the sender is asked of the bus itself each time: a
     * signal from anyone else is not heard (it could only have locked eusafe; it does not even do that).
     */
    private fun fromLogind(c: DBusConnection, source: String?): Boolean = runCatching {
        source != null && c.getRemoteObject("org.freedesktop.DBus", "/org/freedesktop/DBus", org.freedesktop.dbus.interfaces.DBus::class.java).GetNameOwner(LOGIND) == source
    }.getOrDefault(false)

    /** The vault was unlocked: the sleep is held back until eusafe has locked. */
    @Synchronized fun arm() {
        armed = true
        if (holding == null) holding = runCatching(hold).getOrNull().also { if (it == null && !said) { said = true; note("cannot hold the computer's sleep back: eusafe locks as it hears of the sleep, if there is time") } }
    }
    private var said = false

    /** The vault is locked: nothing is held back. */
    @Synchronized fun disarm() { armed = false; release() }

    private fun release() { holding?.let { runCatching { it.close() } }; holding = null }

    /** logind said the computer is about to sleep: lock, see the key gone, then let it. */
    internal fun goingToSleep() {
        try {
            if (held()) lock()
            val until = System.nanoTime() + WIPE_MS * 1_000_000
            while (held() && System.nanoTime() < until) Thread.sleep(20)
        } finally { synchronized(this) { release() } }
    }

    /** Awake again: where the vault was unlocked in between (or never locked in time), the hold is taken again. */
    internal fun woke() { synchronized(this) { if (armed && held()) arm() } }

    @Synchronized override fun close() {
        release()
        runCatching { handler?.close() }; handler = null
        runCatching { conn?.close() }; conn = null
    }

    companion object {
        /** How long the sleep is held for the key to be wiped after the lock (well inside logind's own 5 s). */
        const val WIPE_MS = 3_000L

        /** logind's name on the system's bus, which only the system's logind can own there. */
        const val LOGIND = "org.freedesktop.login1"

        /** Run by a test (the root build marks every test's Java so): the system's bus and logind are never reached from one. */
        internal fun inTest(): Boolean = System.getProperty("eu.test.home") != null

        /** The command that holds logind's delay lock for as long as its input stays open. */
        internal fun command(tool: String): List<String> =
            listOf(tool, "--what=sleep", "--mode=delay", "--who=eusafe", "--why=eusafe locks before the computer sleeps", "cat")

        /**
         * The delay lock, held by the system's own tool around a child that waits for the end of its input: closed
         * here, or eusafe gone, the input ends, the child ends, and the lock is let go. Nothing is left running.
         */
        fun inhibitor(): AutoCloseable? {
            if (inTest()) return null
            val tool = listOf("/usr/bin/systemd-inhibit", "/bin/systemd-inhibit").firstOrNull { File(it).canExecute() } ?: return null
            val p = ProcessBuilder(command(tool)).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start()
            // (refused, or no logind: the tool ends at once, and nothing is held)
            if (p.waitFor(300, java.util.concurrent.TimeUnit.MILLISECONDS)) return null
            return AutoCloseable { runCatching { p.outputStream.close() }; if (!p.waitFor(1, java.util.concurrent.TimeUnit.SECONDS)) p.destroy() }
        }
    }
}
