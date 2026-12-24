package com.eumeter.keys.desktop

import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.ui.LockModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.datatransfer.Clipboard
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.util.concurrent.atomic.AtomicLong

/**
 * What eusafe reads of the computer to lock by (its idle time, its screen lock, its sleep: ComputerUse), and what it
 * takes off the clipboard again (a copied secret: at the lock, at Quit, and by its timer). Neither had a test until
 * the third hostile read (2026-12-24). The desktop is stood in for: the tests have no session bus and no display.
 */
class DeskUseTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun waitFor(what: String, ms: Long = 20_000, cond: () -> Boolean) {
        val until = System.currentTimeMillis() + ms
        while (!cond()) { check(System.currentTimeMillis() < until) { stuck("timed out waiting for $what") }; Thread.sleep(10) }
    }

    @Test fun theComputersIdleTimeScreenLockAndSleepAreRead() {
        val now = AtomicLong(1_000_000)
        val asked = java.util.concurrent.CopyOnWriteArrayList<String>()
        val idle = java.util.concurrent.atomic.AtomicReference<Long?>(5_000L)
        val gnomeLocked = java.util.concurrent.atomic.AtomicReference<Long?>(null); val commonLocked = java.util.concurrent.atomic.AtomicReference<Long?>(0L)
        val use = ComputerUse(now::get, everyMs = 15) { dest, _, _, method ->
            asked += "$dest.$method"
            when (dest) { "org.gnome.Mutter.IdleMonitor" -> idle.get(); "org.gnome.ScreenSaver" -> gnomeLocked.get(); else -> commonLocked.get() }
        }
        // asked for, the answers come; the idle time is the desktop's own
        waitFor("the desktop's answers") { use.now()?.idleMs != null }
        use.now()!!.let { assertTrue("${it.idleMs}", it.idleMs!! in 5_000L..6_000L); assertFalse(it.screenLocked); assertEquals(0L, it.sleptAt) }
        // GNOME's screen-saver door did not answer: the common one was asked, and its yes is read
        assertTrue(asked.toString(), "org.freedesktop.ScreenSaver.GetActive" in asked)
        commonLocked.set(1)
        waitFor("the screen lock, by the common door") { use.now()!!.screenLocked }
        commonLocked.set(0); gnomeLocked.set(1)
        waitFor("the screen lock, by GNOME's door") { use.now()!!.screenLocked }
        gnomeLocked.set(0)
        waitFor("unlocked again") { !use.now()!!.screenLocked }
        // a desktop that answers no idle time: none is made up (eusafe then counts its own use)
        idle.set(null)
        waitFor("no idle time") { use.now()!!.idleMs == null }
        // the clock went on by more than a minute between two looks: the computer slept, and when is kept
        assertEquals(0L, use.now()!!.sleptAt)
        val woke = now.addAndGet(ComputerUse.SLEPT_MS + 5_000)
        waitFor("the sleep") { use.now()!!.sleptAt == woke }
        // nobody asks any more (the vault is locked): after a while the desktop is not asked either
        now.addAndGet(ComputerUse.FRESH_MS + 1_000)
        Thread.sleep(100); val n = asked.size; Thread.sleep(200)
        assertEquals("not asked while nobody wants to know", n, asked.size)
    }

    private fun text(c: Clipboard): String? = runCatching { c.getData(DataFlavor.stringFlavor) as? String }.getOrNull()

    /**
     * Finding 7 of the fourth read: the time was counted by a Java timer, which stands still while the computer
     * sleeps, so a password copied before the lid was closed stayed on the clipboard for the rest of its time after
     * it was opened. Counted now by the clock that goes on through a sleep: over the moment the computer wakes.
     */
    @Test fun aCopiedSecretsTimeGoesOnWhileTheComputerSleeps() {
        val clip = Clipboard("a made-up clipboard")
        val clock = java.util.concurrent.atomic.AtomicLong(5_000_000L)
        val pl = DesktopPlatform(tmp.newFolder("config"), tmp.newFolder("data")).also { it.clipboard = { clip }; it.steady = { clock.get() }; it.clearTickMs = 20 }
        pl.copy("made-up-s3cret", sensitive = true, clearSeconds = 600)
        Thread.sleep(400)
        assertEquals("its time is not over: still there", "made-up-s3cret", text(clip))
        // the lid is closed for a quarter of an hour: no thread of eusafe's ran, and the clock went on
        clock.addAndGet(15 * 60_000L)
        waitFor("cleared as the computer wakes") { text(clip) == "" }
        // one that is not due is not touched by another's waking
        pl.copy("made-up-s3cret-2", sensitive = true, clearSeconds = 600)
        clock.addAndGet(599_000L); Thread.sleep(200)
        assertEquals("made-up-s3cret-2", text(clip))
        clock.addAndGet(2_000L)
        waitFor("cleared at its time") { text(clip) == "" }
        assertFalse("no Java timer counts it", "java.util.Timer" in java.io.File("src/main/kotlin/com/eumeter/keys/desktop/Main.kt").readText())
    }

    @Test fun aCopiedSecretLeavesTheClipboardAtTheLockAtQuitAndByItsTimer() {
        val clip = Clipboard("a made-up clipboard")
        val pl = DesktopPlatform(tmp.newFolder("config"), tmp.newFolder("data")).also { it.clipboard = { clip } }
        val m = LockModel(pl, CoroutineScope(SupervisorJob() + Dispatchers.Default)).also { it.start() }
        waitFor("welcome") { m.screen == LockModel.Screen.Welcome }
        m.begin(null)
        val p = (m.screen as LockModel.Screen.Start).phrase
        m.establish(p, "", "")
        waitFor("quick") { m.screen is LockModel.Screen.Quick }
        m.enrolQuick(p, "a made-up passphrase".toCharArray())
        waitFor("open") { m.screen == LockModel.Screen.Open && !m.busy }
        try {
            // by its timer
            pl.copy("made-up-s3cret", sensitive = true, clearSeconds = 1)
            assertEquals("made-up-s3cret", text(clip))
            waitFor("cleared by its timer") { text(clip) == "" }
            // a name is not a secret and stays
            pl.copy("made.up@example.org", sensitive = false, clearSeconds = 1)
            Thread.sleep(1_400); assertEquals("made.up@example.org", text(clip))
            // at the lock
            pl.copy("made-up-s3cret-2", sensitive = true, clearSeconds = 600)
            m.lock(); waitFor("locked") { m.screen == LockModel.Screen.Locked && !m.keyHeld && !m.busy }
            assertEquals("cleared at the lock", "", text(clip))
            // what the person copied since, anywhere, is theirs and stays
            m.unlockTyped("a made-up passphrase".toCharArray()); waitFor("open again") { m.screen == LockModel.Screen.Open && !m.busy }
            pl.copy("made-up-s3cret-3", sensitive = true, clearSeconds = 600)
            clip.setContents(StringSelection("the person's own line"), null)
            m.lock(); waitFor("locked") { m.screen == LockModel.Screen.Locked && !m.keyHeld && !m.busy }
            assertEquals("the person's own line", text(clip))
            // at Quit
            m.unlockTyped("a made-up passphrase".toCharArray()); waitFor("open again") { m.screen == LockModel.Screen.Open && !m.busy }
            pl.copy("made-up-s3cret-4", sensitive = true, clearSeconds = 600)
            m.closeNow()
            assertEquals("cleared when eusafe ends", "", text(clip))
        } finally { m.closeNow() }
    }
}
