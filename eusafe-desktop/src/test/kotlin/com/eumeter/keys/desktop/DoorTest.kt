package com.eumeter.keys.desktop

import com.eumeter.common.SafeFile
import com.eumeter.keys.core.DeviceRecord
import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.core.PassphraseWrap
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
        while (!cond()) { check(System.currentTimeMillis() < until) { stuck("timed out waiting for $what") }; Thread.sleep(10) }
    }

    private val quiet = CoroutineExceptionHandler { _, _ -> }
    private fun scope(d: CoroutineDispatcher = Dispatchers.Default) = CoroutineScope(SupervisorJob() + d + quiet)

    private class Home(val config: File, val data: File, val sync: File) { fun platform() = DesktopPlatform(config, data) }
    private fun home(name: String) = Home(tmp.newFolder("$name-config"), tmp.newFolder("$name-data"), tmp.newFolder("$name-sync"))

    /** A vault set up on [h], open, with [pass] as this computer's passphrase and one entry in it. */
    private fun opened(h: Home, clock: () -> Long = System::currentTimeMillis, pass: String = PASS, scope: CoroutineScope = scope(), grace: Long = LockModel.HIDDEN_GRACE_MS, keptIn: String = h.sync.path): LockModel {
        val m = LockModel(h.platform(), scope, clock, grace).also { it.start() }
        waitFor("welcome") { m.screen == LockModel.Screen.Welcome }
        m.begin(null)
        val p = (m.screen as LockModel.Screen.Start).phrase
        m.establish(p, keptIn, if (keptIn.isEmpty()) "" else "Sync")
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
        // (its first look held until the clock has moved: on a busy machine it came before that, and slept half a real minute)
        gate.settle(); gate.held = true
        m.hidden()
        now.addAndGet(LockModel.HIDDEN_GRACE_MS)
        gate.release()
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

    /**
     * docs/EUSAFE.md §14.41, 3: a phone asleep runs no timers. A vault left open with its half minute running was
     * still "open" hours later, for a fill in whatever app woke the phone. Whoever is served from an open vault
     * without bringing its window back asks [LockModel.stillOpen], which asks the clock.
     */
    @Test fun aVaultOutOfSightIsAskedOfTheClockAndNotOfATimerThatNeverRan() {
        val gate = Gate()
        val now = AtomicLong(1_000_000)
        val m = opened(home("asleep"), now::get, scope = scope(gate))
        assertTrue("in sight: open, whatever the clock", m.stillOpen())
        gate.settle(); gate.held = true                    // from here no timer of the model gets a turn: the phone sleeps
        m.hidden()
        now.addAndGet(5_000)
        assertTrue("five seconds out of sight: within the grace", m.stillOpen())
        now.addAndGet(3 * 3_600_000L)                      // three hours asleep
        assertTrue("what the old question answered: the timer has not run, so it still reads as open", m.isOpen)
        assertFalse("asked of the clock, it is not", m.stillOpen())
        assertEquals("and it is locked by the asking, not later", LockModel.Screen.Locked, m.screen)
        assertFalse(m.stillOpen())
        gate.release()
        waitFor("keys gone") { m.openState() == null }
        // exactly the grace is still within it (as coming back at that moment is); a clock that went back is not
        m.shown(); assertTrue(tryPass(m, PASS))
        m.hidden(); now.addAndGet(LockModel.HIDDEN_GRACE_MS); assertTrue(m.stillOpen())
        now.addAndGet(-LockModel.HIDDEN_GRACE_MS - 1_000); assertFalse(m.stillOpen())
        // asking starts nothing over: only coming back into sight ends an absence
        m.shown(); assertTrue(tryPass(m, PASS))
        m.hidden(); now.addAndGet(20_000); assertTrue(m.stillOpen()); now.addAndGet(20_000); assertFalse(m.stillOpen())
    }

    /**
     * docs/EUSAFE.md §14.44, 3: the page that offers an easier way in after the 24 words holds the key and the words.
     * Left by Home it was no "open page", so the half minute, the asking of the clock and coming back all passed it
     * over: three hours later the key was still there, and whoever came back set a new way in.
     */
    @Test fun theOfferAfterTheWordsLocksWhenLeftAsTheOpenPageDoes() {
        fun atTheOffer(name: String, now: AtomicLong, gate: Gate, grace: Long = LockModel.HIDDEN_GRACE_MS): LockModel {
            val h = home(name)
            val m = LockModel(h.platform(), scope(gate), now::get, grace).also { it.start() }
            waitFor("welcome") { m.screen == LockModel.Screen.Welcome }
            m.begin(null)
            m.establish((m.screen as LockModel.Screen.Start).phrase, h.sync.path, "~/Sync")
            waitFor("the offer") { m.screen is LockModel.Screen.Quick }
            return m
        }
        // asked of the clock (the phone's fill, the tile): the key counts, not the page
        val now = AtomicLong(1_000_000); val gate = Gate()
        val m = atTheOffer("offer-asked", now, gate)
        assertTrue(m.keyHeld); assertFalse(m.isOpen)
        assertTrue("the key is here: unlocked, whatever page shows", m.stillUnlocked())
        assertFalse("and nothing is filled from a vault that is not on its open page", m.stillOpen())
        gate.settle(); gate.held = true                    // no timer gets a turn: the phone sleeps
        m.hidden()
        now.addAndGet(5_000); assertTrue(m.stillUnlocked())
        now.addAndGet(3 * 3_600_000L)
        assertFalse("three hours out of sight", m.stillUnlocked())
        assertEquals(LockModel.Screen.Locked, m.screen)
        gate.release()
        waitFor("keys gone") { !m.keyHeld }
        // coming back after the grace finds it locked, not the offer with the key
        val now2 = AtomicLong(1_000_000); val gate2 = Gate()
        val b = atTheOffer("offer-back", now2, gate2)
        gate2.settle(); gate2.held = true
        b.hidden(); now2.addAndGet(LockModel.HIDDEN_GRACE_MS + 1_000)
        b.shown()
        assertEquals(LockModel.Screen.Locked, b.screen)
        gate2.release()
        waitFor("keys gone") { !b.keyHeld }
        // and the timer, where it does get its turn, locks the offer as it locks the open page
        val now3 = AtomicLong(1_000_000)
        val t = atTheOffer("offer-timer", now3, Gate(), grace = 200)
        t.hidden(); now3.addAndGet(5_000)
        waitFor("locked by the timer") { t.screen == LockModel.Screen.Locked && !t.keyHeld }
    }

    // ── the whole computer's use (docs/EUSAFE.md §14.16) ─────────────────────────────────────────────
    // ── the whole computer's use (docs/EUSAFE.md §14.16) ─────────────────────────────────────────────

    @Test fun theComputersOwnUseKeepsItOpenAndItSaysWhyItLocks() {
        val h = home("use"); val now = AtomicLong(50_000_000)
        val p = h.platform(); var use: com.eumeter.keys.ui.DeviceUse? = com.eumeter.keys.ui.DeviceUse(0); p.use = { use }
        opened(h, now::get).closeNow()
        val m = LockModel(p, scope(), now::get).also { it.start(); waitFor("locked") { it.screen == LockModel.Screen.Locked } }
        assertNull("nothing is said of a lock nobody saw", m.lockedWhy)
        fun open() { assertTrue(tryPass(m, PASS)); m.touched(); m.tick(); assertEquals(LockModel.Screen.Open, m.screen) }
        fun gone(why: String) { m.tick(); assertEquals(LockModel.Screen.Locked, m.screen); assertTrue("${m.lockedWhy}", m.lockedWhy!!.contains(why)); waitFor("keys gone") { m.openState() == null } }
        open()
        assertEquals("a new computer starts at ten minutes", 10, m.record!!.lockMinutes)
        // an hour of work in other programs: somebody is there
        repeat(60) { now.addAndGet(60_000); use = com.eumeter.keys.ui.DeviceUse(2_000); m.tick(); assertEquals(LockModel.Screen.Open, m.screen) }
        // nobody: said in the last half minute, then locked, with the reason
        use = com.eumeter.keys.ui.DeviceUse(10 * 60_000L - 10_000); m.tick(); assertTrue(m.locksSoon)
        use = com.eumeter.keys.ui.DeviceUse(10 * 60_000L + 1); gone("the computer was not used for 10 min"); assertFalse(m.locksSoon)
        use = com.eumeter.keys.ui.DeviceUse(0); open()
        use = com.eumeter.keys.ui.DeviceUse(0, screenLocked = true); gone("screen")
        use = com.eumeter.keys.ui.DeviceUse(0, sleptAt = now.get()); now.addAndGet(5_000); open()   // it slept BEFORE this unlocking
        now.addAndGet(5_000); use = com.eumeter.keys.ui.DeviceUse(0, sleptAt = now.get()); gone("sleep")
        // the computer stops saying: eusafe's own use counts, from the last touch
        use = com.eumeter.keys.ui.DeviceUse(null); now.addAndGet(5_000); open()
        now.addAndGet(10 * 60_000L + 1); gone("eusafe was not used")
        open(); m.lock(); assertNull("locked by the person: nothing to explain", m.lockedWhy)
    }

    /**
     * LOCKED, THEN OPENED AT ONCE (2026-12-23). A lock empties the screen at once and wipes the key "as soon as running
     * work lets go", in a turn of its own. Where that turn came after the turn of an unlock asked after the lock, the
     * unlock opened the vault and the lock's late turn then closed it again: the right passphrase, and a locked page
     * with no word said. The model's turns here are given in the worst order on purpose: the lock's own is held back
     * until the unlock has had time to finish. (The windows give the model one thread, where turns keep their order;
     * the tests give it several, and met this in most of their runs.)
     */
    @Test fun anUnlockAskedAfterALockIsNotUndoneByThatLock() {
        val pool = Executors.newScheduledThreadPool(4)
        val heldBack = java.util.concurrent.atomic.AtomicBoolean(false)
        val turns = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                if (heldBack.getAndSet(false)) pool.schedule(block, 1_500, java.util.concurrent.TimeUnit.MILLISECONDS) else pool.execute(block)
            }
        }
        try {
            val m = opened(home("at-once"), scope = scope(turns))
            waitFor("idle") { !m.busy }; Thread.sleep(200)
            repeat(3) { round ->
                heldBack.set(true); m.lock()
                assertFalse("the lock's own turn is the one held back", heldBack.get())
                assertEquals(LockModel.Screen.Locked, m.screen); assertNull("nothing is shown from the lock on", m.openState())
                m.unlockTyped(PASS.toCharArray())
                waitFor("open again (round $round)") { m.screen == LockModel.Screen.Open && !m.busy }
                Thread.sleep(2_000)   // the lock's late turn has come and gone
                assertEquals("round $round: it stays open", LockModel.Screen.Open, m.screen)
                assertEquals("round $round: and what is in it is there", 1 + round, m.openState()?.live?.size)
                assertNotNull("round $round: and it can be written", runBlocking { m.saveNow(null, EntryDraft(title = "Note $round", password = "x")) })
            }
            // and a lock with nothing asked after it still wipes, late turn or not
            heldBack.set(true); m.lock()
            assertNull("nothing is written from the lock on, its own turn come or not", runBlocking { m.saveNow(null, EntryDraft(title = "No", password = "x")) })
            Thread.sleep(2_000); assertEquals(LockModel.Screen.Locked, m.screen); assertNull(m.openState())
            // a wrong passphrase asked after a lock opens nothing, and the key of before the lock is gone all the same
            assertTrue(tryPass(m, PASS))
            heldBack.set(true); m.lock()
            assertFalse(tryPass(m, "not the passphrase"))
            assertNull("the earlier session is not left behind a locked page", runBlocking { m.saveNow(null, EntryDraft(title = "No", password = "x")) })
            Thread.sleep(2_000)
            assertTrue("and it opens as ever afterwards", tryPass(m, PASS)); assertEquals("with nothing written while it was locked", 4, m.openState()?.live?.size)
        } finally { pool.shutdownNow() }
    }

    /**
     * NO LOCK IS EVER LOST (2026-12-23), whatever order the turns come in and whichever threads ask. The number a lock
     * takes and the mark it leaves were two steps: a lock on one thread could set its lower number over a later
     * lock's, an unlock between the two cleared the mark and opened, and the later lock was gone: open, key in
     * memory, after a lock. First the orders that can be given on purpose (the held-back turns), then many rounds
     * of locks asked from two threads at once around an unlock: each must end locked, the key's bytes zero.
     */
    @Test fun aLockIsNeverLostWhateverTheOrderOfTheTurns() {
        val pool = Executors.newScheduledThreadPool(4)
        // how many of the next turns are held back (1.5 s)
        val heldBack = java.util.concurrent.atomic.AtomicInteger(0)
        val turns = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                if (heldBack.getAndUpdate { if (it > 0) it - 1 else 0 } > 0) pool.schedule(block, 1_500, java.util.concurrent.TimeUnit.MILLISECONDS) else pool.execute(block)
            }
        }
        fun keyOf(m: LockModel) = field(field(field(m, "session")!!, "keys")!!, "key") as ByteArray
        fun endsLocked(m: LockModel, key: ByteArray, what: String) {
            waitFor("$what: idle") { !m.busy }; Thread.sleep(2_200)   // every held-back turn has come and gone
            assertEquals("$what: the page", LockModel.Screen.Locked, m.screen)
            assertNull("$what: the session is let go", field(m, "session"))
            assertArrayEquals("$what: the key's bytes are zero", ByteArray(32), key)
            assertNull("$what: Protect's keys are let go", field(m.protect!!, "openKeys"))
        }
        try {
            val m = opened(home("never-lost"), scope = scope(turns))
            waitFor("idle") { !m.busy }; Thread.sleep(200)

            // lock, unlock, lock: both locks' own turns held back, the unlock's first
            var key = keyOf(m)
            heldBack.set(1); m.lock(); m.unlockTyped(PASS.toCharArray())
            waitFor("open between the two") { m.screen == LockModel.Screen.Open && !m.busy }
            val second = keyOf(m)
            heldBack.set(1); m.lock()
            endsLocked(m, second, "lock, unlock, lock"); assertArrayEquals(ByteArray(32), key)

            // an unlock asked BEFORE a lock, its turn held back until after the lock's own: the lock still holds
            heldBack.set(1); m.unlockTyped(PASS.toCharArray()); m.lock()
            waitFor("the unlock's late turn has come and gone") { !m.busy }; Thread.sleep(300)
            assertEquals("an unlock asked before a lock does not outlast it", LockModel.Screen.Locked, m.screen)
            assertNull(field(m, "session")); assertNull(m.openState())

            // a lock WHILE an unlock is deriving the key: the unlock ends, hands Protect its keys, and all of it goes
            assertTrue(tryPass(m, PASS)); locked(m)
            m.unlockTyped(PASS.toCharArray()); m.lock()
            waitFor("idle") { !m.busy }; Thread.sleep(500)
            assertEquals(LockModel.Screen.Locked, m.screen); assertNull(field(m, "session")); assertNull("Protect's keys behind a locked page", field(m.protect!!, "openKeys"))

            // a lock on another thread, an unlock in the middle of it, and a lock after: over and over, it ends locked
            repeat(12) { round ->
                assertTrue("round $round opens", tryPass(m, PASS)); key = keyOf(m)
                val a = Thread { m.lock() }.apply { start() }
                while (m.screen != LockModel.Screen.Locked) Thread.onSpinWait()   // (the first lock has begun; it may not have taken its number yet)
                m.unlockTyped(PASS.toCharArray()); repeat(round * 20) { Thread.onSpinWait() }; m.lock(); a.join()
                waitFor("round $round: idle") { !m.busy }
                waitFor("round $round: locked, the last thing asked") { m.screen == LockModel.Screen.Locked && field(m, "session") == null }
                Thread.sleep(150)
                assertEquals("round $round", LockModel.Screen.Locked, m.screen); assertNull("round $round", field(m, "session")); assertArrayEquals("round $round", ByteArray(32), key)
            }
        } finally { pool.shutdownNow() }
    }

    /**
     * REMOVE THIS DEVICE, AND A LOCK FIRST: NOTHING IS REMOVED (2026-12-23). Its refusals read what the pages show,
     * which a lock empties at once: locked while it waited (for eusync, or behind other work), a full vault looked
     * empty with nothing waiting, every refusal passed, and the record and the vault on this computer were deleted.
     * Here the vault is kept on this computer only, so Remove is refused while open; locked first, it used to go.
     */
    @Test fun removeThisDeviceAfterALockRemovesNothing() {
        val pool = Executors.newScheduledThreadPool(4)
        val heldBack = java.util.concurrent.atomic.AtomicBoolean(false)
        val turns = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                if (heldBack.getAndSet(false)) pool.schedule(block, 1_500, java.util.concurrent.TimeUnit.MILLISECONDS) else pool.execute(block)
            }
        }
        try {
            val h = home("remove"); val m = opened(h, scope = scope(turns), keptIn = "")
            waitFor("idle") { !m.busy }; Thread.sleep(200)
            val before = tree(h.data)
            // open: refused for what is only here, in its own words
            m.notice = null; m.forget(); waitFor("refused") { m.notice != null && !m.busy }
            assertTrue(m.notice, m.notice!!.contains("aren't in a backup folder")); assertNotNull(m.record)

            // asked, its turn held back, and locked meanwhile (as while eusync is waited for)
            m.notice = null; heldBack.set(true); m.forget(); m.lock()
            waitFor("said") { m.notice != null && !m.busy }; Thread.sleep(1_800)
            assertEquals("eusafe locked first; nothing was removed.", m.notice); assertTrue("and it stays said", m.noticeStays)
            assertNotNull("this computer's record is there", m.record); assertNotNull(h.platform().loadDevice())
            assertEquals("and everything kept on it", before.keys, tree(h.data).keys)
            assertEquals(LockModel.Screen.Locked, m.screen)

            // locked, then asked (a work queued after the lock)
            m.notice = null; m.forget(); waitFor("said again") { m.notice != null && !m.busy }
            assertEquals("eusafe locked first; nothing was removed.", m.notice); assertNotNull(h.platform().loadDevice())
            assertEquals(before.keys, tree(h.data).keys)

            // and it all opens as ever
            assertTrue(tryPass(m, PASS)); assertEquals(1, m.openState()?.live?.size)

            // a save the person pressed, and the lock first: said, not silent
            m.lock(); m.notice = null; m.save(null, EntryDraft(title = "Late", password = "x")) {}
            waitFor("said") { m.notice != null && !m.busy }
            assertEquals(LockModel.LOCKED_FIRST, m.notice)
            assertTrue(tryPass(m, PASS)); assertEquals("and nothing was written", 1, m.openState()?.live?.size)
        } finally { pool.shutdownNow() }
    }

    private fun tree(d: File) = d.walkTopDown().filter { it.isFile }.associate { it.relativeTo(d).path to it.length() }.toSortedMap()

    @Test fun aTouchInTheLastHalfMinuteKeepsItOpen() {
        val now = AtomicLong(50_000_000); val m = opened(home("soon"), now::get)
        m.touched(); m.tick(); assertFalse(m.locksSoon)
        now.addAndGet(10 * 60_000L - 20_000); m.tick(); assertTrue(m.locksSoon)
        m.touched(); assertFalse(m.locksSoon)
        now.addAndGet(60_000); m.tick(); assertEquals(LockModel.Screen.Open, m.screen)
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

    private fun record(n: Int) = DeviceRecord("0011223344556677", "a85b1cc58c8c556e", "/sync/$n", "Sync $n", null,
        // (one of the times the page offers, a different one for each: any other is no longer read as written, 2026-12-25)
        DeviceRecord.LOCK_CHOICES[n % DeviceRecord.LOCK_CHOICES.size])

    /**
     * THE COPY LEFT BEHIND (2026-12-15). The record is written, the process dies before its copy is: the copy is
     * whole but older (after a passphrase change it holds the OLD passphrase's wrap). The next start brings it up
     * to the record, whatever that start then does; a kill in the middle of that leaves the copy old or new,
     * never broken, and the record untouched; and a record that does not read is never copied over a good copy.
     */
    @Test fun aCopyLeftBehindIsBroughtUpToTheRecordAtTheNextStartAtEveryKill() {
        val h = home("copy")
        val file = File(h.config, "device.json"); val copy = File(h.config, "device.json.bak")
        val old = record(1); val new = record(2)
        fun leftBehind() { h.platform().saveDevice(old); file.writeText(new.toJson()); assertEquals(old.toJson(), copy.readText()) }

        leftBehind()
        val probe = Crash(h.config); SafeFile.faults = probe
        assertEquals(new.toJson(), h.platform().loadDevice()!!.toJson())
        SafeFile.faults = null
        assertEquals("the copy is the record again", new.toJson(), copy.readText())
        assertEquals("rw-------", perms(copy))
        assertTrue("the mend is a safe write of the copy alone: ${probe.steps.map { it.first + " " + it.second.name }}",
            probe.steps.isNotEmpty() && probe.steps.none { it.second.name == "device.json" })
        // nothing is written when there is nothing to mend
        val quiet = Crash(h.config); SafeFile.faults = quiet
        h.platform().loadDevice(); SafeFile.faults = null
        assertEquals(emptyList<Pair<String, File>>(), quiet.steps)

        var kills = 0
        for (k in probe.steps.indices) {
            val cuts = if (probe.steps[k].first == "write") probe.sizes.getValue(k).let { n -> listOf(-1, 0, 1, n / 2, n - 1) } else listOf(-1)
            for (cut in cuts) {
                leftBehind()
                SafeFile.faults = Crash(h.config, k, cut)
                val got = try { h.platform().loadDevice() } catch (_: SafeFile.Killed) { null } finally { SafeFile.faults = null }
                val at = "killed at step $k (${probe.steps[k].first} ${probe.steps[k].second.name}) cut $cut"
                // (the mend swallows its own failure, as a full disk must not keep eusafe from starting: the record was read all the same)
                assertEquals("$at: the record is read", new.toJson(), got?.toJson() ?: file.readText())
                assertEquals("$at: the record is untouched", new.toJson(), file.readText())
                assertTrue("$at: the copy is whole, old or new", copy.readText() == old.toJson() || copy.readText() == new.toJson())
                assertEquals("$at: the next start finishes it", new.toJson(), h.platform().loadDevice()!!.toJson())
                assertEquals("$at: the copy is the record", new.toJson(), copy.readText())
                kills++
            }
        }
        // a record that cannot be read is not copied: the good copy opens, and stays
        h.platform().saveDevice(old); file.writeText("{\"deviceId\":")
        assertEquals(old.toJson(), h.platform().loadDevice()!!.toJson())
        assertEquals("a broken record never overwrites the copy", old.toJson(), copy.readText())
        // no copy at all (a record from before there was one): made
        h.platform().saveDevice(new); copy.delete()
        h.platform().loadDevice()
        assertEquals(new.toJson(), copy.readText())
        println("[hardening] door/copy left behind: ${probe.steps.size} steps, $kills kills, each mended at the next start")
    }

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

    // ── a record of before Argon2id (docs/EUSAFE.md §14.5) ───────────────────────────────────────────

    /**
     * A passphrase wrap as eusafe wrote it until 2026-12-15, made here from docs/EUSAFE_FORMAT.md §8 with the
     * JDK's own PBKDF2 and AES-GCM and nothing of eusafe's.
     */
    private fun wrapOfBefore(entropy: ByteArray, pass: String, deviceId: String, rounds: Int = 600_000): org.json.JSONObject {
        val salt = ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }
        val iv = ByteArray(12).also { java.security.SecureRandom().nextBytes(it) }
        val key = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(javax.crypto.spec.PBEKeySpec(pass.toCharArray(), salt, rounds, 256)).encoded
        val c = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        c.init(javax.crypto.Cipher.ENCRYPT_MODE, javax.crypto.spec.SecretKeySpec(key, "AES"), javax.crypto.spec.GCMParameterSpec(128, iv))
        c.updateAAD("eulock-device $deviceId".toByteArray())
        val b64 = java.util.Base64.getEncoder()
        return org.json.JSONObject().put("type", "passphrase-pbkdf2").put("rounds", rounds)
            .put("salt", b64.encodeToString(salt)).put("iv", b64.encodeToString(iv)).put("blob", b64.encodeToString(c.doFinal(entropy)))
            .put("digits", pass.all { it.isDigit() })
    }

    /** [h]'s record (and its copy) put back to a wrap of [how]; the vault and its passphrase are as they were. */
    private fun putBack(h: Home, pass: String = PASS, how: (ByteArray, String) -> org.json.JSONObject) {
        val p = h.platform()
        val r = p.loadDevice()!!
        val e = PassphraseWrap.unwrap(r.quick!!, pass.toCharArray(), r.deviceId)!!
        p.saveDevice(r.copy(quick = how(e, r.deviceId)))
    }

    private fun wrapIn(f: File): org.json.JSONObject = org.json.JSONObject(f.readText()).getJSONObject("quick")
    private fun isWrittenNow(w: org.json.JSONObject) = w.getString("type") == "passphrase-argon2id" && w.getString("kdf") == "argon2id" &&
        w.getInt("m") == 65_536 && w.getInt("t") == 3 && w.getInt("p") == 1 && !w.has("rounds")

    @Test fun aRecordOfBeforeArgon2idOpensAndIsMadeAgainAtTheNextRightPassphrase() {
        val h = home("before")
        opened(h).also { locked(it) }
        val file = File(h.config, "device.json"); val copy = File(h.config, "device.json.bak")
        assertTrue("a new vault's wrap is Argon2id at the written cost", isWrittenNow(wrapIn(file)))

        putBack(h) { e, dev -> wrapOfBefore(e, PASS, dev) }
        val old = file.readText()
        assertEquals("passphrase-pbkdf2", wrapIn(file).getString("type")); assertEquals(600_000, wrapIn(file).getInt("rounds"))

        // a wrong passphrase: counted as ever, and the record's wrap is not touched
        val m = started(h)
        assertFalse(tryPass(m, "not the passphrase"))
        assertEquals(1, h.platform().loadDevice()!!.fails)
        assertEquals("the old wrap is still the record's", org.json.JSONObject(old).getJSONObject("quick").toString(), wrapIn(file).toString())

        // the right one: it opens, with what was in it, and the record now holds Argon2id
        assertTrue("the record of before opens", tryPass(m, PASS))
        assertEquals(1, m.vault.live.size)
        assertTrue("made again in the record: ${wrapIn(file)}", isWrittenNow(wrapIn(file)))
        assertTrue("and in its copy", isWrittenNow(wrapIn(copy)))
        assertEquals("rw-------", perms(file)); assertEquals("rw-------", perms(copy))
        val now = h.platform().loadDevice()!!
        val was = com.eumeter.keys.core.DeviceRecord.parse(old)!!
        assertEquals("nothing else of the record changed", was.copy(quick = null).toString(), now.copy(quick = null).toString())
        assertFalse("the mark of a number-only secret is kept as it was", now.quick!!.getBoolean("digits"))
        locked(m)

        // started again: the same passphrase, no other; and nothing is made again a second time
        val before = file.readText()
        val again = started(h)
        assertFalse(tryPass(again, NEW))
        assertTrue(tryPass(again, PASS))
        assertEquals(1, again.vault.live.size)
        assertEquals("a wrap as written now is left alone", org.json.JSONObject(before).getJSONObject("quick").toString(), wrapIn(file).toString())
        locked(again)

        // Argon2id at a lower cost than is written now is raised the same way (how the cost is raised later)
        putBack(h) { e, dev -> PassphraseWrap.wrap(e, PASS.toCharArray(), dev, cost = PassphraseWrap.Cost(1_024, 1, 1)).put("digits", false) }
        assertEquals(1_024, wrapIn(file).getInt("m"))
        val raised = started(h)
        assertTrue(tryPass(raised, PASS))
        assertTrue("raised to the written cost: ${wrapIn(file)}", isWrittenNow(wrapIn(file)))
        locked(raised)

        // a number-only secret of before (a PIN's shape): the same, and still marked as numbers
        val h2 = home("before-digits")
        opened(h2, pass = "27182818").also { locked(it) }
        putBack(h2, "27182818") { e, dev -> wrapOfBefore(e, "27182818", dev) }
        val m2 = started(h2)
        assertTrue(tryPass(m2, "27182818"))
        assertTrue(isWrittenNow(wrapIn(File(h2.config, "device.json"))))
        assertTrue(wrapIn(File(h2.config, "device.json")).getBoolean("digits"))
    }

    /**
     * The record cannot be written when the wrap is to be made again: the vault opens all the same, and the next
     * unlock does it. Since 2026-12-25 (docs/EUSAFE.md §14.48, 2) a try is COUNTED ON DISK BEFORE IT IS JUDGED, so
     * the disk here fills after that one write: the count's taking off and the new wrap both fail, the vault
     * opens, the old wrap stays and the count stays one too high (the safe side) until a write lands. With the
     * disk full from the start no try is judged at all, the right passphrase included, and that is said.
     */
    @Test fun aWrapThatCannotBeMadeAgainNowStillOpensAndIsMadeAgainLater() {
        val h = home("later")
        opened(h).also { locked(it) }
        putBack(h) { e, dev -> wrapOfBefore(e, PASS, dev, rounds = 1_000) }
        val file = File(h.config, "device.json")
        val old = file.readText()
        // full from the start: not judged, said, nothing written
        SafeFile.faults = object : SafeFile.Faults {
            override fun before(step: String, file: File) { if (file.absoluteFile.startsWith(h.config.absoluteFile)) throw java.io.IOException("the disk is full") }
        }
        val refused = started(h)
        assertFalse("a try that cannot be counted is not judged", tryPass(refused, PASS))
        assertEquals(LockModel.TRY_NOT_COUNTED, refused.notice)
        assertEquals("the record is as it was", old, file.readText())
        // full after the count landed: every write to the record after the first fails
        var writes = 0
        SafeFile.faults = object : SafeFile.Faults {
            override fun before(step: String, file: File) {
                if (!file.absoluteFile.startsWith(h.config.absoluteFile)) return
                if (step == "open") writes++
                if (writes >= 2) throw java.io.IOException("the disk is full")
            }
        }
        val m = started(h)
        assertTrue("it opens", tryPass(m, PASS))
        SafeFile.faults = null
        assertEquals(1, m.vault.live.size)
        assertEquals("the old wrap is as it was", org.json.JSONObject(old).getJSONObject("quick").toString(), wrapIn(file).toString())
        assertEquals("the count that could not be taken off stays, one too high", 1, org.json.JSONObject(file.readText()).optInt("fails"))
        locked(m)
        val later = started(h)
        assertTrue(tryPass(later, PASS))
        assertTrue(isWrittenNow(wrapIn(file)))
        assertEquals("and the count is nought again", 0, org.json.JSONObject(file.readText()).optInt("fails"))
    }

    /**
     * The wrap being made again, the process killed before every step of the record's save and after bytes of
     * every write: eusafe started again finds a record, the SAME passphrase opens it, with what was in it.
     */
    @Test fun theWrapMadeAgainKilledAnywhereLeavesARecordThePassphraseOpens() {
        val base = home("remake")
        opened(base).also { locked(it) }
        putBack(base) { e, dev -> wrapOfBefore(e, PASS, dev, rounds = 1_000) }
        var copies = 0
        fun copyOfBase() = (copies++).let { i -> Home(File(tmp.root, "r$i-config"), File(tmp.root, "r$i-data"), base.sync).also {
            base.config.copyRecursively(it.config); base.data.copyRecursively(it.data) } }

        /** One unlock with the right passphrase under [crash]: true when it opened (it was not killed). */
        fun unlock(h: Home, crash: Crash): Boolean {
            val m = started(h)
            SafeFile.faults = crash
            m.notice = null
            m.unlockTyped(PASS.toCharArray())
            waitFor("opened or killed") { m.screen == LockModel.Screen.Open || crash.dead }
            waitFor("work to end") { !m.busy }
            SafeFile.faults = null
            return !crash.dead
        }
        val h0 = copyOfBase()
        val probe = Crash(h0.config)
        assertTrue(unlock(h0, probe))                     // (never killed: it counts the steps)
        assertTrue("made again", isWrittenNow(wrapIn(File(h0.config, "device.json"))))
        val steps = probe.steps.size
        assertTrue("making it again writes the record and its copy ($steps steps: ${probe.steps.map { it.first + " " + it.second.name }})", steps >= 8)

        var kills = 0; var old = 0; var new = 0; var behind = 0
        for (k in 0 until steps) {
            val cuts = if (probe.steps[k].first == "write") probe.sizes.getValue(k).let { n -> listOf(-1, 0, 1, n / 3, n / 2, n - 1) } else listOf(-1)
            for (cut in cuts) {
                val h = copyOfBase()
                val crash = Crash(h.config, k, cut)
                assertFalse("step $k was reached", unlock(h, crash))
                val at = "killed at step $k (${probe.steps[k].first} ${probe.steps[k].second.name}) cut $cut"
                // The copy as the kill left it: whole, old or new. Killed between the two writes it holds the old wrap
                // beside a new record. The same passphrase opens it.
                val left = wrapIn(File(h.config, "device.json.bak"))
                val found = h.platform().loadDevice()
                assertNotNull("$at: the record can be read", found)
                assertFalse("$at: not taken for damage", h.platform().deviceDamaged())
                when (found!!.quick!!.getString("type")) { "passphrase-pbkdf2" -> old++; "passphrase-argon2id" -> new++; else -> throw AssertionError("$at: ${found.quick}") }
                if (isWrittenNow(found.quick!!) && !isWrittenNow(left)) behind++
                assertNotNull("$at: the copy opens with the same passphrase", PassphraseWrap.unwrap(left, PASS.toCharArray(), found.deviceId))
                // … and reading the record has brought the copy up to it (2026-12-15): it no longer waits for the next save
                assertEquals("$at: the copy is the record again once eusafe has read it", File(h.config, "device.json").readText(), File(h.config, "device.json.bak").readText())
                val after = started(h)                    // the process is gone; eusafe is started again
                assertEquals("$at: the record is there", LockModel.Screen.Locked, after.screen)
                assertFalse("$at: no other passphrase opens it", tryPass(after, NEW))
                assertTrue("$at: the same passphrase opens the vault", tryPass(after, PASS))
                assertEquals("$at: with what was in it", 1, after.vault.live.size)
                assertTrue("$at: and by now it is made again, in the record and (the record having been saved since) its copy",
                    isWrittenNow(wrapIn(File(h.config, "device.json"))) && isWrittenNow(wrapIn(File(h.config, "device.json.bak"))))
                kills++
            }
        }
        assertTrue("both outcomes were seen (old $old, new $new, $kills kills)", old > 0 && new > 0)
        println("[hardening] door/wrap made again: $steps steps, $kills kills (the record held the old wrap $old times, the new one $new; its copy was left behind $behind times)")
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
