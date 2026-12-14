package com.eumeter.keys.desktop

import com.eumeter.common.SafeFile
import com.eumeter.keys.core.DeviceRecord
import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.core.Tries
import com.eumeter.keys.ui.LockModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.CoroutineContext

/**
 * THE DOOR AND THE LOCKS (docs/EUSAFE.md §14.3), on the real desktop platform in temporary folders: the wait
 * after wrong tries through restarts and clock changes, the two ways of locking by itself, what is left in
 * memory after a lock, this computer's record killed at every point of every save, and who may read the
 * files eusafe writes.
 */
class DoorTest {
    @get:Rule val tmp = TemporaryFolder()

    @After fun noFaultsLeft() { SafeFile.faults = null }

    private fun waitFor(what: String, ms: Long = 30_000, cond: () -> Boolean) {
        val until = System.currentTimeMillis() + ms
        while (!cond()) { check(System.currentTimeMillis() < until) { "timed out waiting for $what" }; Thread.sleep(10) }
    }

    private val quiet = CoroutineExceptionHandler { _, _ -> }
    private fun scope(d: CoroutineDispatcher = Dispatchers.Default) = CoroutineScope(SupervisorJob() + d + quiet)

    private class Home(val config: File, val data: File, val sync: File) { fun platform() = DesktopPlatform(config, data) }
    private fun home(name: String) = Home(tmp.newFolder("$name-config"), tmp.newFolder("$name-data"), tmp.newFolder("$name-sync"))

    /** A vault set up on [h], open, with [pass] as this computer's passphrase and one entry in it. */
    private fun opened(h: Home, clock: () -> Long = System::currentTimeMillis, pass: String = PASS, scope: CoroutineScope = scope(), grace: Long = LockModel.HIDDEN_GRACE_MS): LockModel {
        val m = LockModel(h.platform(), scope, clock, grace).also { it.start() }
        waitFor("welcome") { m.screen == LockModel.Screen.Welcome }
        m.begin(null)
        val p = (m.screen as LockModel.Screen.Start).phrase
        m.establish(p, h.sync.path, "Sync")
        waitFor("quick") { m.screen is LockModel.Screen.Quick }
        m.enrolQuick(p, pass.toCharArray())
        waitFor("open") { m.screen == LockModel.Screen.Open }
        waitFor("saved") { runBlocking { m.saveNow(null, EntryDraft(title = "Bank", password = "s3cret")) } != null && m.vault.live.size == 1 }
        return m
    }

    /** eusafe started again on [h] (a new process, as far as it can tell). */
    private fun started(h: Home, clock: () -> Long = System::currentTimeMillis, scope: CoroutineScope = scope()): LockModel =
        LockModel(h.platform(), scope, clock).also { it.start(); waitFor("started") { it.screen != LockModel.Screen.Loading } }

    private fun locked(m: LockModel) { m.lock(); waitFor("locked") { m.screen == LockModel.Screen.Locked && m.openState() == null }; Thread.sleep(100) }

    /** One typed try, waited for: true when it opened. */
    private fun tryPass(m: LockModel, pass: String): Boolean {
        m.notice = null
        m.unlockTyped(pass.toCharArray())
        waitFor("the try to end") { m.screen == LockModel.Screen.Open || m.notice != null }
        waitFor("work to end") { !m.busy }
        return m.screen == LockModel.Screen.Open
    }

    // ── wrong tries ──────────────────────────────────────────────────────────────────────────────────

    @Test fun theWaitAfterWrongTriesOutlastsARestartAndAnyChangeOfTheClock() {
        val h = home("tries")
        val now = AtomicLong(5_000_000)
        val m = opened(h, now::get)
        locked(m)
        repeat(Tries.FREE) { i ->
            assertEquals("no wait before try ${i + 1}", 0L, m.waitLeft())
            assertFalse(tryPass(m, "wrong $i"))
        }
        assertEquals("the count is in this computer's record", Tries.FREE, h.platform().loadDevice()!!.fails)
        assertEquals(30_000L, m.waitLeft())
        assertFalse("the right passphrase waits too", tryPass(m, PASS))
        assertTrue(m.notice, m.notice!!.contains("Too many wrong tries"))
        assertEquals("a refused try is not counted as a wrong one", Tries.FREE, h.platform().loadDevice()!!.fails)

        // the clock set forward by a year would end the wait, if the clock given were one that can be set: here
        // the model is given time that only passes (the desktop's SteadyClock, the phone's time since start)
        now.addAndGet(29_999)
        assertEquals(1L, m.waitLeft())
        assertFalse(tryPass(m, PASS))

        // quit and started again: the whole wait again, whatever the new process's clock says
        for (startAt in listOf(0L, 5_000_000L, Long.MAX_VALUE / 4)) {
            val again = started(h, AtomicLong(startAt)::get)
            assertEquals(LockModel.Screen.Locked, again.screen)
            assertEquals("after a restart at $startAt", 30_000L, again.waitLeft())
            assertFalse(tryPass(again, PASS))
        }
        // a clock that goes back never makes the wait longer than the wait
        val back = AtomicLong(9_000_000)
        val m2 = started(h, back::get)
        back.addAndGet(-8_000_000)
        assertEquals(30_000L, m2.waitLeft())
        // …and once it has really passed, the right passphrase opens and the count is cleared
        back.addAndGet(8_000_000 + 30_000)
        assertEquals(0L, m2.waitLeft())
        assertTrue(tryPass(m2, PASS))
        assertEquals(0, h.platform().loadDevice()!!.fails)

        // each further wrong try doubles it, to a quarter of an hour and no further
        assertEquals(listOf(0L, 30_000L, 60_000L, 120_000L, 240_000L, 480_000L, 900_000L, 900_000L, 900_000L),
            listOf(4, 5, 6, 7, 8, 9, 10, 11, 500).map { Tries.waitMs(it) })
    }

    @Test fun theSteadyClockPassesWithTimeAndIsNotTheSettableOne() {
        val a = SteadyClock.now(); Thread.sleep(120); val b = SteadyClock.now()
        assertTrue("it passes with time ($a, $b)", b - a in 100..5_000)
        assertNotNull("this computer says how long it has been running", SteadyClock.sinceStart())
        assertTrue("it is not the date", SteadyClock.now() < System.currentTimeMillis() / 2)
    }

    // ── locking by itself ────────────────────────────────────────────────────────────────────────────

    /** Runs what it is given on one thread, or keeps it until [release]: a timer whose turn comes late. */
    private class Gate : CoroutineDispatcher() {
        private val one = Executors.newSingleThreadExecutor { r -> Thread(r, "gate").apply { isDaemon = true } }
        private val kept = ConcurrentLinkedQueue<Runnable>()
        @Volatile var held = false
        override fun dispatch(context: CoroutineContext, block: Runnable) { if (held) kept += block else one.execute(block) }
        fun release() { held = false; while (true) one.execute(kept.poll() ?: break); settle() }
        fun settle() { one.submit {}.get() }
    }

    /**
     * The race that failed ModelFlowTest twice under load, made to happen every time: the grace's timer gets
     * its first turn only when exactly the grace has gone by. It must not lock (coming back at that moment
     * keeps the vault open, and the timer must agree with that); it must lock once more than the grace has
     * passed, by the clock it is given and without being looked at.
     */
    @Test fun theGraceTimerAgreesWithComingBackHoweverLateItsTurnComes() {
        val gate = Gate()
        val now = AtomicLong(1_000_000)
        val m = opened(home("gate"), now::get, scope = scope(gate))
        repeat(20) { round ->
            gate.settle(); gate.held = true
            m.hidden()
            now.addAndGet(LockModel.HIDDEN_GRACE_MS)          // exactly the grace, before the timer has run at all
            gate.release()
            Thread.sleep(15); gate.settle()
            assertEquals("round $round: at exactly the grace the timer does not lock", LockModel.Screen.Open, m.screen)
            m.shown()
            assertEquals("round $round: and coming back then finds it open", LockModel.Screen.Open, m.screen)
            assertNotNull(m.openState())
        }
        // one millisecond more, and nobody looking: the timer locks by itself
        m.hidden()
        now.addAndGet(LockModel.HIDDEN_GRACE_MS)
        Thread.sleep(50)
        assertEquals(LockModel.Screen.Open, m.screen)
        now.addAndGet(1)
        waitFor("the timer to lock it", 5_000) { m.screen == LockModel.Screen.Locked && m.openState() == null }
        // a timer left over from an absence that ended locks nothing in the next one
        m.shown()
        assertTrue(tryPass(m, PASS))
        m.hidden(); m.shown(); m.hidden()
        Thread.sleep(50)
        assertEquals(LockModel.Screen.Open, m.screen)
    }

    @Test fun aClockThatGoesBackLocksRatherThanKeepsTheVaultOpen() {
        val now = AtomicLong(50_000_000)
        val m = opened(home("back"), now::get)
        m.touched(); m.tick()
        assertEquals(LockModel.Screen.Open, m.screen)
        now.addAndGet(5 * 60_000L); m.tick()
        assertEquals("right up to the time set: open", LockModel.Screen.Open, m.screen)
        now.addAndGet(-3_600_000); m.tick()
        assertEquals("idle time that cannot be counted: locked", LockModel.Screen.Locked, m.screen)
        waitFor("keys gone") { m.openState() == null }
        // the same out of sight
        assertTrue(tryPass(m, PASS))
        m.hidden(); now.addAndGet(-1_000); m.shown()
        assertEquals(LockModel.Screen.Locked, m.screen)
    }

    // ── what a lock leaves in memory ─────────────────────────────────────────────────────────────────

    private fun field(o: Any, name: String): Any? = generateSequence<Class<*>>(o.javaClass) { it.superclass }
        .firstNotNullOf { c -> runCatching { c.getDeclaredField(name) }.getOrNull() }.also { it.isAccessible = true }.get(o)

    @Test fun aLockWipesTheKeyAndEmptiesWhatWasShown() {
        for (how in listOf("lock", "closeNow")) {
            val m = opened(home("wipe-$how"))
            val session = field(m, "session")!!
            val keys = field(session, "keys")!!
            val key = field(keys, "key") as ByteArray
            assertTrue("the key is there while open", key.any { it != 0.toByte() })
            if (how == "lock") locked(m) else { m.closeNow(); Thread.sleep(50) }
            assertArrayEquals("$how: the vault key's bytes are zero", ByteArray(32), key)
            assertNull("$how: the session is let go", field(m, "session"))
            assertEquals("$how: nothing of the vault left to show", 0, m.vault.entries.size)
            assertNull(m.openState())
            assertNull("$how: nothing can be saved", runBlocking { m.saveNow(null, EntryDraft(title = "x")) })
            assertTrue("$how: the wiped key seals nothing", runCatching { (session as com.eumeter.keys.core.VaultSession).save(null, EntryDraft(title = "y")) }.isFailure)
        }
    }

    // ── this computer's record ───────────────────────────────────────────────────────────────────────

    /** Ends the "process" before step [killAt] of the safe writes, or after [cut] bytes of that step's write. */
    private class Crash(private val under: File, private val killAt: Int = -1, private val cut: Int = -1) : SafeFile.Faults {
        val steps = ArrayList<Pair<String, File>>(); val sizes = HashMap<Int, Int>()
        @Volatile var dead = false
        /** Only the writes under [under] are this "process": another model alive in this test's JVM is not it. */
        private fun mine(file: File) = file.absoluteFile.startsWith(under.absoluteFile)
        @Synchronized override fun before(step: String, file: File) {
            if (!mine(file)) return
            if (dead) throw SafeFile.Killed("already dead")
            steps += step to file
            if (steps.size - 1 == killAt && !(step == "write" && cut >= 0)) { dead = true; throw SafeFile.Killed("killed before $step of ${file.name}") }
        }
        @Synchronized override fun cut(file: File, n: Int): Int {
            if (!mine(file)) return n
            sizes[steps.size - 1] = n
            if (steps.size - 1 != killAt || cut < 0) return n
            dead = true; return minOf(cut, n)
        }
    }

    private fun record(n: Int) = DeviceRecord("0011223344556677", "a85b1cc58c8c556e", "/sync/$n", "Sync $n", null, n)

    @Test fun theRecordIsTheOldOneOrTheNewOneAtEveryKill() {
        val h = home("record")
        val p = h.platform()
        val old = record(1); val new = record(2)
        p.saveDevice(old)
        val probe = Crash(h.config); SafeFile.faults = probe
        p.saveDevice(new); SafeFile.faults = null
        assertTrue("both the record and its copy are written: ${probe.steps.map { it.first + " " + it.second.name }}", probe.steps.any { it.second.name.contains("device.json.bak") })
        var kills = 0
        for (k in probe.steps.indices) {
            val cuts = if (probe.steps[k].first == "write") listOf(-1) + (0 until probe.sizes.getValue(k)) else listOf(-1)
            for (cut in cuts) {
                p.saveDevice(old)                                     // (both files as before the save)
                SafeFile.faults = Crash(h.config, k, cut)
                try { p.saveDevice(new) } catch (_: SafeFile.Killed) {} finally { SafeFile.faults = null }
                val at = "killed at step $k (${probe.steps[k].first} ${probe.steps[k].second.name}) cut $cut"
                val found = h.platform().loadDevice()
                assertNotNull("$at: the record can be read", found)
                assertTrue("$at: it is the old one or the new one", found!!.toJson() == old.toJson() || found.toJson() == new.toJson())
                assertFalse("$at: not taken for damage", h.platform().deviceDamaged())
                kills++
            }
        }
        assertTrue("every step and every byte ($kills)", kills > 400)

        // the record itself cut at every length, or turned to rubbish: its copy answers
        p.saveDevice(new)
        val file = File(h.config, "device.json"); val whole = file.readBytes()
        for (n in whole.indices) {
            file.writeBytes(whole.copyOf(n))
            assertEquals("the record cut to $n bytes: the copy is read", new.toJson(), h.platform().loadDevice()?.toJson())
        }
        file.writeBytes(ByteArray(300) { (it * 37).toByte() })
        assertEquals(new.toJson(), h.platform().loadDevice()?.toJson())
        file.delete()
        assertEquals("the record gone: the copy is read", new.toJson(), h.platform().loadDevice()?.toJson())
        // both unreadable: that is damage, said as damage, and never a first run offering a new vault
        file.writeText("{"); File(h.config, "device.json.bak").writeText("")
        assertNull(h.platform().loadDevice()); assertTrue(h.platform().deviceDamaged())
        assertEquals(LockModel.Screen.Damaged, started(h).screen)
        // no record at all but a private copy of a vault: damage too
        val h2 = home("orphan")
        opened(h2).also { locked(it) }
        File(h2.config, "device.json").delete(); File(h2.config, "device.json.bak").delete()
        assertEquals(LockModel.Screen.Damaged, started(h2).screen)
    }

    /** The passphrase changed, the process killed at every step of the save: afterwards one of the two opens, never neither. */
    @Test fun aPassphraseChangeKilledAnywhereLeavesAPassphraseThatOpens() {
        val base = home("change")
        opened(base).also { locked(it) }
        fun copyOfBase(i: Int) = Home(File(tmp.root, "c$i-config"), File(tmp.root, "c$i-data"), base.sync).also {
            base.config.copyRecursively(it.config); base.data.copyRecursively(it.data) }

        fun change(h: Home, crash: Crash): LockModel {
            val m = started(h)
            assertTrue(tryPass(m, PASS))
            val e = runBlocking { m.fresh(secret = PASS.toCharArray()) }!!
            SafeFile.faults = crash
            m.notice = null
            m.setTyped(e, NEW.toCharArray())
            waitFor("set or killed") { m.notice?.contains("is set") == true || crash.dead }
            waitFor("work to end") { !m.busy }
            SafeFile.faults = null
            return m
        }
        val h0 = copyOfBase(0)
        val probe = Crash(h0.config)
        change(h0, probe)                   // (never killed: it counts the steps)
        val steps = probe.steps.size
        assertTrue("the change writes the record and its copy ($steps steps)", steps >= 8)
        var old = 0; var new = 0
        for (k in 0 until steps) {
            val h = copyOfBase(k + 1)
            val crash = Crash(h.config, k)
            change(h, crash)
            assertTrue("step $k was reached", crash.dead)
            val after = started(h)                      // the process is gone; eusafe is started again
            assertEquals("killed at step $k: the record is there", LockModel.Screen.Locked, after.screen)
            val opens = if (tryPass(after, PASS)) { old++; true } else if (tryPass(after, NEW)) { new++; true } else false
            assertTrue("killed at step $k (${probe.steps[k].first} ${probe.steps[k].second.name}): the old passphrase or the new one opens the vault", opens)
            assertEquals("…with what was in it", 1, after.vault.live.size)
        }
        assertTrue("both outcomes were seen (old $old, new $new)", old > 0 && new > 0)
    }

    // ── who may read what is written ─────────────────────────────────────────────────────────────────

    private fun perms(f: File) = PosixFilePermissions.toString(Files.getPosixFilePermissions(f.toPath()))

    @Test fun whatIsWrittenIsThisAccountsOnly() {
        val h = home("perms")
        // (folders made as any program would make them, open to all, before eusafe first uses them)
        for (d in listOf(h.config, h.data)) Files.setPosixFilePermissions(d.toPath(), PosixFilePermissions.fromString("rwxr-xr-x"))
        val m = opened(h)
        assertEquals("rw-------", perms(File(h.config, "device.json")))
        assertEquals("rw-------", perms(File(h.config, "device.json.bak")))
        assertEquals("rwx------", perms(h.config))
        assertEquals("rwx------", perms(h.data))
        assertEquals("rwx------", perms(File(h.data, "local")))
        // the record holds no word of the phrase and no passphrase: only the wrapped bytes
        val text = File(h.config, "device.json").readText()
        assertFalse(text.contains(PASS))
        locked(m)

        // an export: this account's from its first byte, also where a file open to all was there before
        val out = File(tmp.newFolder("exports"), "eusafe-export.csv")
        out.writeText("old"); Files.setPosixFilePermissions(out.toPath(), PosixFilePermissions.fromString("rw-r--r--"))
        val seen = ArrayList<String>()
        SafeFile.faults = object : SafeFile.Faults {
            override fun before(step: String, file: File) { if (file.exists()) seen += step + " " + file.name + " " + perms(file) }
        }
        DesktopPlatform.writePrivate(out, "title,password\nBank,s3cret\n".toByteArray())
        SafeFile.faults = null
        assertEquals("rw-------", perms(out))
        assertTrue("while it was being written: $seen", seen.any { ".part " in it } && seen.filter { ".part " in it }.all { it.endsWith("rw-------") })
        assertEquals("title,password\nBank,s3cret\n", out.readText())
        assertEquals("nothing else left beside it", listOf(out.name), out.parentFile.list()!!.toList())
    }

    companion object { const val PASS = "computer pass"; const val NEW = "another passphrase" }
}
