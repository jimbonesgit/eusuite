package com.eumeter.keys.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.ui.EulockApp
import com.eumeter.keys.ui.LockModel
import com.eumeter.keys.ui.handleKey
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.atomic.AtomicLong

/**
 * NOTHING A PAGE HELD WAITS BEHIND A CLOSED WINDOW, AND AN ENTER THAT LANDS WITH A WINDOW IS NOT A TRY
 * (docs/EUSAFE.md §14.35; the third hostile read, 2026-12-24).
 *
 * With filling switched on, closing eusafe's window does not lock it. The 24 words shown in Settings, a proof just
 * given for a new passphrase, words or a passphrase typed and not sent all stayed in the page, for whoever pressed
 * "Open eusafe" hours later. And the window comes to the front by itself, with the caret in the passphrase field:
 * the end of a line being typed elsewhere was taken as a wrong passphrase and counted.
 *
 * Made-up vaults in temp folders; the real screens (eusafe's root, as the window draws it), real key events.
 */
class ClosedWindowTest {
    @get:Rule val tmp = TemporaryFolder()
    private val quiet = CoroutineExceptionHandler { _, _ -> }
    private val models = ArrayList<LockModel>()
    @After fun end() { models.forEach { runCatching { it.closeNow() } } }

    private fun waitFor(what: String, cond: () -> Boolean) {
        val until = System.currentTimeMillis() + 30_000
        while (!cond()) { check(System.currentTimeMillis() < until) { stuck("timed out waiting for $what") }; Thread.sleep(10) }
    }

    private val PASS = "a made-up passphrase"
    private fun opened(name: String, clock: () -> Long = System::currentTimeMillis): LockModel {
        val m = LockModel(DesktopPlatform(tmp.newFolder("$name-config"), tmp.newFolder("$name-data")), CoroutineScope(SupervisorJob() + Dispatchers.Default + quiet), clock).also { it.start() }
        models += m
        waitFor("welcome") { m.screen == LockModel.Screen.Welcome }
        m.begin(null)
        val p = (m.screen as LockModel.Screen.Start).phrase
        m.establish(p, "", "")
        waitFor("quick") { m.screen is LockModel.Screen.Quick }
        m.enrolQuick(p, PASS.toCharArray())
        waitFor("open") { m.screen == LockModel.Screen.Open && !m.busy }
        m.takeStartDoor()
        return m
    }
    private fun locked(m: LockModel) { m.lock(); waitFor("locked") { m.screen == LockModel.Screen.Locked && !m.keyHeld && !m.busy } }
    private fun opens(m: LockModel, pass: String): Boolean {
        m.notice = null; m.unlockTyped(pass.toCharArray())
        waitFor("the try") { !m.busy && (m.screen == LockModel.Screen.Open || m.notice != null) }
        return m.screen == LockModel.Screen.Open
    }

    /** eusafe's root as the window draws it, driven by real keys (the window's own door for keys first, as in Main.kt). */
    private inner class Stage(val m: LockModel) {
        private val turns = java.util.concurrent.ConcurrentLinkedQueue<Runnable>()
        private val own = object : kotlinx.coroutines.CoroutineDispatcher() {
            override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) { turns += block }
        }
        private fun turn() { while (true) (turns.poll() ?: break).run() }
        val scene = ImageComposeScene(560, 760, Density(1f), own) { EulockApp(m) }
        private var t = 0L
        private var clock = 1_000L
        fun frame() { turn(); t += 16_000_000; scene.render(t); turn() }
        fun settle(ms: Long = 400) { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { frame(); Thread.sleep(8) } }
        private val toCompose = Class.forName("androidx.compose.ui.input.key.KeyEvent_desktopKt").getMethod("toComposeEvent", java.awt.event.KeyEvent::class.java)
        private val comp = java.awt.Canvas()
        private fun awt(id: Int, code: Int, ch: Char) = androidx.compose.ui.input.key.KeyEvent(toCompose.invoke(null, java.awt.event.KeyEvent(comp, id, clock, 0, code, ch))!!)
        private fun send(e: androidx.compose.ui.input.key.KeyEvent) { if (!handleKey(m.keys, e)) scene.sendKeyEvent(e) }
        fun type(text: String) {
            for (ch in text) {
                val code = java.awt.event.KeyEvent.getExtendedKeyCodeForChar(ch.code)
                send(awt(java.awt.event.KeyEvent.KEY_PRESSED, code, ch))
                send(awt(java.awt.event.KeyEvent.KEY_TYPED, java.awt.event.KeyEvent.VK_UNDEFINED, ch))
                send(awt(java.awt.event.KeyEvent.KEY_RELEASED, code, ch))
                frame()
            }
            frame()
        }
        fun enter() {
            send(awt(java.awt.event.KeyEvent.KEY_PRESSED, java.awt.event.KeyEvent.VK_ENTER, '\n'))
            send(awt(java.awt.event.KeyEvent.KEY_RELEASED, java.awt.event.KeyEvent.VK_ENTER, '\n')); frame()
        }
        fun click(x: Float, y: Float) {
            clock += 20
            scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Move, androidx.compose.ui.geometry.Offset(x, y), timeMillis = clock)
            scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Press, androidx.compose.ui.geometry.Offset(x, y), timeMillis = clock); frame()
            clock += 30
            scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Release, androidx.compose.ui.geometry.Offset(x, y), timeMillis = clock); frame()
        }
        fun close() = scene.close()
    }

    /** What a wrong try leaves: the count in this computer's record, and the page's line. */
    private fun tried(m: LockModel): Boolean { Thread.sleep(150); waitFor("the work") { !m.busy }; return (m.record?.fails ?: 0) > 0 || m.notice != null }

    /** Finding 3: a passphrase typed on the locked page and not sent is not in the field when the window is opened again. */
    @Test fun whatWasTypedAndNotSentIsGoneWhenTheWindowIsPutAway() {
        // first, that these keys do arrive in the field and Enter does send them: typed and sent, it is a wrong try
        run {
            val m = opened("sent"); locked(m)
            val s = Stage(m)
            try {
                s.settle(); s.type("not the passphrase"); s.settle(700); s.enter(); s.settle(200)
                assertTrue("typed and sent: a try", tried(m))
            } finally { s.close() }
        }
        // typed, not sent, the window closed and opened again: Enter finds an empty field
        val m = opened("unsent"); locked(m)
        val s = Stage(m)
        try {
            s.settle(); s.type("not the passphrase")
            val left = m.pagesLeft
            SafeStay.putAway(m, lockOnClose = false)
            assertEquals(left + 1, m.pagesLeft)
            s.settle(700); s.enter(); s.settle(200)
            assertFalse("nothing was in the field any more: ${m.notice}", tried(m))
            assertEquals(LockModel.Screen.Locked, m.screen)
        } finally { s.close() }
    }

    /** Finding 6: the window's own locked page, raised with the caret in its field, does not take the end of another line for a try. */
    @Test fun anEnterThatLandsAsTheWindowComesInFrontIsNotATry() {
        val m = opened("raise"); locked(m)
        val s = Stage(m)
        try {
            s.settle(); s.type("typed for another window")
            // the window comes to the front by itself (a browser asked, ssh asked): Main's focus listener says so
            m.front(); s.enter()
            assertFalse("the Enter that came with the window is not a wrong try: ${m.notice}", tried(m))
            // a moment later the same key is the person's own
            s.settle(LockModel.ASK_ARM_MS + 150); s.enter(); s.settle(200)
            assertTrue("after the moment it counts as it always did", tried(m))
        } finally { s.close() }
        // the rule itself: one clock for the window, the small box and a question's proof
        val r = LockModel(DesktopPlatform(tmp.newFolder("rule-config"), tmp.newFolder("rule-data")), CoroutineScope(SupervisorJob() + Dispatchers.Default + quiet)); models += r
        assertTrue("never raised", r.enterArmed(5_000))
        r.front(10_000); assertFalse(r.enterArmed(10_000)); assertFalse(r.enterArmed(10_000 + LockModel.ASK_ARM_MS - 1)); assertTrue(r.enterArmed(10_000 + LockModel.ASK_ARM_MS))
        r.askFront(20_000); assertFalse("a question came in front: its proof is not armed either", r.enterArmed(20_100)); assertTrue(r.enterArmed(20_000 + LockModel.ASK_ARM_MS))
        r.front(30_000); r.askFront(29_000); assertFalse("the later of the two", r.enterArmed(30_000 + LockModel.ASK_ARM_MS - 1))
        assertEquals("the small box waits as long", LockModel.ASK_ARM_MS, SafeTray.ENTER_MS)
    }

    /**
     * A question's giving answer, as the window draws it and a mouse presses it: dead for a moment after the question
     * came in front, and again each time it is brought forward (the press meant for the window underneath).
     */
    @Test fun aQuestionsYesIsDeadForAMomentAfterItComesInFront() {
        val m = opened("ask")
        val s = Stage(m)
        fun ask() = LockModel.FillAsk("a made-up browser", "Made-up Bank", "made.up@example.org", "https://bank.example.org", listOf("bank.example.org"),
            elsewhere = false, plain = false, many = true, mayRemember = false, shared = null, answer = kotlinx.coroutines.CompletableDeferred()).also { m.fillAsk = it }
        fun yes(a: LockModel.FillAsk) = a.answer.isCompleted && runBlocking { a.answer.await() }
        try {
            s.settle(200)
            // where "Fill" is: found by pressing, each time on a fresh question that has long been in front
            var at: Pair<Float, Float>? = null
            search@ for (y in 300..700 step 12) for (x in 540 downTo 280 step 20) {
                val a = ask(); repeat(3) { s.frame() }
                m.askFront(0); repeat(4) { s.frame() }
                s.click(x.toFloat(), y.toFloat())
                if (yes(a)) { at = x.toFloat() to y.toFloat(); break@search }
                if (m.fillAsk === a) m.fillAsk = null
                repeat(2) { s.frame() }
            }
            val (x, y) = checkNotNull(at) { "the question's Fill button was not found on the page" }
            // a question that has only just come in front: the same press gives nothing
            val a = ask(); repeat(4) { s.frame() }
            s.click(x, y)
            assertFalse("pressed as it arrived: not a yes", a.answer.isCompleted); assertTrue(m.fillAsk === a)
            s.settle(LockModel.ASK_ARM_MS + 200); s.click(x, y)
            assertTrue("a moment later it is the person's own press", yes(a))
            // brought forward again while it is up (a second program asked): dead again for the moment
            val b = ask(); s.settle(LockModel.ASK_ARM_MS + 200)
            m.askFront(); repeat(3) { s.frame() }; s.click(x, y)
            assertFalse("brought forward again: not a yes", b.answer.isCompleted)
            s.settle(LockModel.ASK_ARM_MS + 200); s.click(x, y); assertTrue(yes(b))
        } finally { s.close() }
    }

    /** Finding 1: a proof given before the window was closed sets nothing afterwards, and the words on show are wiped. */
    @Test fun aProofAndTheWordsOnShowDoNotWaitBehindAClosedWindow() {
        val m = opened("proof")
        // as it is meant: a proof, then the new passphrase at once
        m.setTyped(runBlocking { m.fresh(PASS.toCharArray()) }!!, "a second made-up one".toCharArray())
        waitFor("set") { !m.busy && m.notice?.contains("is set") == true }
        // the proof given, the window closed (filling is on: closing does not lock), and somebody else opens it
        val e = runBlocking { m.fresh("a second made-up one".toCharArray()) }!!
        assertTrue(m.provedWithin(60_000))
        SafeStay.putAway(m, lockOnClose = false)
        assertEquals("the vault stays as it was", LockModel.Screen.Open, m.screen); assertTrue(m.keyHeld)
        assertFalse("the proof no longer stands", m.provedWithin(60_000))
        m.notice = null
        m.setTyped(e, "somebody else's own".toCharArray())
        waitFor("refused") { !m.busy && m.notice != null }
        assertTrue(m.notice, "Nothing was changed" in m.notice!!)
        assertTrue("the proof's bytes are wiped", e.all { it == 0.toByte() })
        locked(m)
        assertFalse("no passphrase of somebody else's opens it", opens(m, "somebody else's own"))
        assertTrue(opens(m, "a second made-up one"))
        // where the person chose that closing locks, it locks
        SafeStay.putAway(m, lockOnClose = true)
        waitFor("locked with its window") { m.screen == LockModel.Screen.Locked && !m.keyHeld }
        assertEquals("Locked when you closed its window.", m.lockedWhy)
    }

    /** Finding 1: the 24 words that were on show are wiped when the window is put away. */
    @Test fun theWordsOnShowAreWipedWhenTheWindowIsPutAway() {
        val m = opened("words")
        val shown = m.wordsOf(runBlocking { m.fresh(PASS.toCharArray()) }!!)
        assertEquals(24, shown.words().size); assertFalse(shown.entropy().all { it == 0.toByte() })
        SafeStay.putAway(m, lockOnClose = false)
        assertTrue("the words that were on show are wiped", shown.entropy().all { it == 0.toByte() })
        assertEquals(LockModel.Screen.Open, m.screen)
    }

    /**
     * The window that goes away by itself a moment after an unlock another program asked for (a passkey sign-in on a
     * computer that opens with the 24 words): that unlock still stands for the program, which is not asked to prove
     * it twice; the pages are left all the same.
     */
    @Test fun theUnlockAnotherProgramAskedForStillStandsWhenTheWindowGoesAgain() {
        val m = opened("other")
        val before = m.pagesLeft
        assertTrue(m.provedWithin(60_000)); SafeStay.putAway(m, lockOnClose = false, proofStays = true)
        assertTrue("the unlock just given still stands", m.provedWithin(60_000)); assertEquals(before + 1, m.pagesLeft)
        SafeStay.putAway(m, lockOnClose = false); assertFalse("closed by the person: it does not", m.provedWithin(60_000))
    }

    /** A proof is held only so long, window or no window. */
    @Test fun aProofGrowsOld() {
        val now = AtomicLong(1_000_000)
        val m = opened("old", now::get)
        val e = runBlocking { m.fresh(PASS.toCharArray()) }!!
        now.addAndGet(m.shownMs + 1_000)
        m.notice = null; m.setTyped(e, "too late a one".toCharArray())
        waitFor("refused") { !m.busy && m.notice != null }
        assertTrue(m.notice, "too long ago" in m.notice!!)
        assertTrue(m.shownMs in 60_000L..10 * 60_000L)
        locked(m); assertFalse(opens(m, "too late a one")); assertTrue(opens(m, PASS))
    }

    /** An editor with unsaved text is put away sealed when the pages are left, and is there again with the new pages. */
    @Test fun anUnsavedEditorComesBackWithTheNewPages() {
        val m = opened("editor")
        val typed = EntryDraft(title = "Made-up Bank", user = "made.up@example.org", password = "made-up-unsaved")
        m.editorOpened { LockModel.EditorNow(null, typed) }
        SafeStay.putAway(m, lockOnClose = false)
        val back = m.takeParked()
        assertNotNull("put away, not lost", back); assertEquals("made-up-unsaved", back!!.draft.password); assertNull(back.uid)
    }

    /** The tray icon went and the window comes back unasked: locked first, and its pages left. */
    @Test fun aWindowThatComesBackByItselfComesBackLocked() {
        val m = opened("back")
        val left = m.pagesLeft
        SafeStay.cameBack(m)
        waitFor("locked first") { m.screen == LockModel.Screen.Locked && !m.keyHeld }
        assertEquals(left + 1, m.pagesLeft); assertTrue(m.lockedWhy!!.contains("tray icon went away"))
    }
}
