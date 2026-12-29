package com.eumeter.keys.desktop

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import com.eumeter.keys.core.DeviceRecord
import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.core.VaultFolder
import com.eumeter.keys.ui.LockModel
import com.eumeter.keys.ui.LockPlatform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Base64
import java.util.concurrent.atomic.AtomicLong

/**
 * The phone's rules, on a stand-in phone: usable at once with a PIN (the
 * words wait, wrapped); a fingerprint opens the vault and is asked again to
 * show or copy a password; a fresh PIN is what changes how it opens, and what
 * takes over when the phone throws the fingerprint's key away.
 * Storage is the desktop's real one (temporary folders); the "finger" is a
 * switch, the "keystore" a flag.
 */
class PhoneFlowTest {
    @get:Rule val tmp = TemporaryFolder()

    class FakePhone(config: File, data: File) : LockPlatform {
        private val files = DesktopPlatform(config, data)
        /** A fingerprint is enrolled on the phone. */
        var hasFinger = true
        /** The finger on the sensor is the owner's (false: refused or cancelled). */
        var fingerOk = true
        /** The phone destroyed the key (a fingerprint was added, the screen lock removed). */
        var keyGone = false
        var prompts = 0
        val copies = mutableListOf<Pair<String, Boolean>>()
        /** How long each copy was given before it is cleared. */
        val clears = mutableListOf<Int>()

        override val deviceWord = "phone"
        /** eusafe › Protect on the stand-in phone (null: none, as before 2026-11-26's record card). */
        var protectWith: com.eumeter.keys.ui.ProtectPlatform? = null
        override val protect: com.eumeter.keys.ui.ProtectPlatform? get() = protectWith
        override val quickName = "fingerprint"
        override val quickSwitchLabel = "Unlock with fingerprint"
        override val quickNeedsSecret = false
        override val offersPin = true
        override val typedMin = 6
        override fun quickAvailable() = hasFinger
        /** The folder its files are in, for tests that damage them. */
        val configDir = config

        override fun loadDevice() = files.loadDevice()
        /** The storage is full: the record cannot be written (the sixth read's probe, docs/EUSAFE.md §14.48). */
        @Volatile var full = false
        override fun saveDevice(record: DeviceRecord) { if (full) throw java.io.IOException("No space left on device"); files.saveDevice(record) }
        override fun forgetDevice() = files.forgetDevice()
        override fun forgetRecord() = files.forgetRecord()
        override fun localFolder(): VaultFolder = files.localFolder()
        override fun setAsideLocal() = files.setAsideLocal()
        override fun openFolder(ref: String) = files.openFolder(ref)
        /** eusync is on the stand-in phone (its carry folder is then the stand-in computer's: data/carry). */
        var eusync = false
        override val eusyncHere: Boolean get() = eusync
        /** eusync answers (a pass ends at every carry) that the record holds no vault; off: it doesn't answer. */
        var eusyncSaysNone = false
        private var passAt = 1L
        override suspend fun eusyncVault(carry: Boolean): com.eumeter.common.VaultCarry.State? =
            if (!eusync || !eusyncSaysNone) null else { if (carry) passAt++; com.eumeter.common.VaultCarry.State(true, false, null, passAt, stored = false) }
        val dataDir = data
        var said: Boolean? = null
        override val peopleCarry: Boolean? get() = said
        override fun setPeopleCarry(on: Boolean) { said = on }
        override fun forgetPeopleCarry() { said = null }
        override fun dropRooms(): Boolean = com.eumeter.keys.core.CarryFolder.dropRooms(File(dataDir, "carry"))
        override fun roomsDir(): File? = if (eusync && said == true) File(dataDir, "carry/with").also { it.mkdirs() } else null

        override suspend fun enrolQuick(entropy: ByteArray, deviceId: String, secret: CharArray?): JSONObject? {
            prompts++
            if (!fingerOk) return null
            keyGone = false
            return JSONObject().put("type", "fake").put("blob", Base64.getEncoder().encodeToString(entropy))
        }

        /** The phone's screen is dark: Android refuses the prompt. And a prompt that stands until it is answered. */
        @Volatile var dark = false
        @Volatile var stands: kotlinx.coroutines.CompletableDeferred<Unit>? = null
        override suspend fun unlockQuick(quick: JSONObject, deviceId: String, secret: CharArray?): ByteArray? {
            if (keyGone || dark) return null
            prompts++
            stands?.await()
            return if (fingerOk) Base64.getDecoder().decode(quick.getString("blob")) else null
        }

        override fun dropQuick(quick: JSONObject?) {}
        override fun quickUsable(quick: JSONObject) = !keyGone
        /** Unsealed copies in the stand-in's place for opened files, and a cleaning of it that can be held up. */
        val openedHere: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
        @Volatile var sweepHeld: java.util.concurrent.CountDownLatch? = null
        override val opensFiles get() = true
        override fun openFile(name: String, type: String, write: (java.io.OutputStream) -> Unit): String? { write(java.io.ByteArrayOutputStream()); openedHere += name; return null }
        override fun clearOpened() { sweepHeld?.await(); openedHere.clear() }
        override fun copy(text: String, sensitive: Boolean, clearSeconds: Int) { copies += text to sensitive; clears += clearSeconds }

        @Composable override fun FolderButton(text: String, startAt: String, weighty: Boolean, onPicked: (ref: String, label: String) -> Unit) {
            // Drawn as the phone draws it, for the pictures.
            androidx.compose.material3.FilledTonalButton(onClick = {}, modifier = androidx.compose.ui.Modifier.fillMaxWidth()) {
                com.eumeter.keys.ui.IconLabel(androidx.compose.material.icons.Icons.Outlined.Folder, text)
            }
        }
        @Composable override fun FileButton(text: String, onPicked: (name: String, open: () -> java.io.InputStream) -> Unit) {
            androidx.compose.material3.FilledTonalButton(onClick = {}, modifier = androidx.compose.ui.Modifier.fillMaxWidth()) { com.eumeter.keys.ui.Label(text) }
        }
        /** The file the chooser "handed over" (ImportFlowTest sets it), and the sheets sent to the "printer". */
        var picked: LockPlatform.PickedFile? = null
        override fun pickedFile() = picked
        var printer = false
        val printed = mutableListOf<com.eumeter.keys.core.RecoverySheet>()
        override val canPrint get() = printer
        override fun printSheet(sheet: com.eumeter.keys.core.RecoverySheet, onDone: (error: String?) -> Unit) { printed += sheet; onDone(null) }
    }

    private val now = AtomicLong(1_000_000)

    private fun waitFor(what: String, cond: () -> Boolean) {
        val until = System.currentTimeMillis() + 20_000
        while (!cond()) {
            check(System.currentTimeMillis() < until) { stuck("timed out waiting for $what") }
            Thread.sleep(20)
        }
    }

    private fun phone(name: String) = FakePhone(tmp.newFolder("$name-config"), tmp.newFolder("$name-data"))

    private fun modelOn(p: FakePhone, offersQuick: Boolean = true) =
        LockModel(p, CoroutineScope(SupervisorJob() + Dispatchers.Default), now::get, offersQuick = offersQuick).also { it.start() }

    private val pin = "271828"

    /**
     * A vault set up on [p] with one login, as a person does it now: a door on the welcome page, then the one step —
     * a PIN, and the fingerprint with it when [accept] (and the phone has one). Returns the model and the words
     * (which no screen has shown yet: they wait).
     */
    private fun setUp(p: FakePhone, accept: Boolean): Pair<LockModel, String> {
        val m = modelOn(p)
        waitFor("welcome") { m.screen == LockModel.Screen.Welcome }
        m.begin(null)
        val phrase = (m.screen as LockModel.Screen.Start).phrase
        val words = phrase.words().joinToString(" ")
        m.startVault(phrase, pin.toCharArray(), finger = accept)
        waitFor("open") { m.screen == LockModel.Screen.Open }
        waitFor("saved") { runBlocking { m.saveNow(null, EntryDraft(title = "Bank", password = "s3cret")) } != null && m.vault.live.size == 1 }
        return m to words
    }

    /** A vault from before the PIN existed: brought here with its words, the fingerprint its only quick way in. */
    private fun setUpWithoutPin(p: FakePhone): Pair<LockModel, String> {
        val m = modelOn(p)
        waitFor("welcome") { m.screen == LockModel.Screen.Welcome }
        m.begin(null)
        val phrase = (m.screen as LockModel.Screen.Start).phrase
        val words = phrase.words().joinToString(" ")
        m.establish(phrase, "", "")
        waitFor("offer") { m.screen is LockModel.Screen.Quick }
        m.enrolQuick(phrase, null)
        waitFor("open") { m.screen == LockModel.Screen.Open && m.record!!.quick != null }
        return m to words
    }

    /**
     * Locked, and the wipe that follows it done. No probing save here (as
     * ModelFlowTest's assertLocked does, to prove the keys are gone): a probe
     * that wins the race against the wipe adds an entry to the vault.
     */
    private fun lock(m: LockModel) {
        m.lock()
        waitFor("locked") { m.screen == LockModel.Screen.Locked && m.openState() == null }
        Thread.sleep(150)
    }

    @Test fun offeredOnceAfterTheWordsAndNeverTurnedOnByItself() {
        // Set up before the phone had a fingerprint: nothing to offer then.
        val p = phone("offer").apply { hasFinger = false }
        val (m, words) = setUp(p, accept = false)
        assertNull(m.record!!.quick)
        assertFalse(m.record!!.quickOffered)

        // A fingerprint exists now. The next unlock with the words offers it — once.
        p.hasFinger = true
        lock(m)
        m.unlockPhrase(words)
        waitFor("offer") { m.screen is LockModel.Screen.Quick }
        assertNull("offering is not enabling", m.record!!.quick)
        assertEquals(0, p.prompts)
        m.skipQuick((m.screen as LockModel.Screen.Quick).phrase)
        waitFor("open") { m.screen == LockModel.Screen.Open }
        assertEquals(1, m.vault.live.size)

        lock(m)
        m.unlockPhrase(words)
        waitFor("renew offered") { (m.screen as? LockModel.Screen.Quick)?.renew == true }
        m.skipQuick((m.screen as LockModel.Screen.Quick).phrase)
        waitFor("open again") { m.screen == LockModel.Screen.Open }
        assertNull(m.record!!.quick)

        // The declined offer survives a restart of the app.
        val again = modelOn(p)
        waitFor("locked") { again.screen == LockModel.Screen.Locked }
        again.unlockPhrase(words)
        // the fingerprint is not offered again; only a new PIN (the words were typed while one exists), declined
        waitFor("renew only") { (again.screen as? LockModel.Screen.Quick)?.renew == true }
        again.skipQuick((again.screen as LockModel.Screen.Quick).phrase)
        waitFor("open after restart") { again.screen == LockModel.Screen.Open }
        assertNull(again.record!!.quick)
    }

    /** 2026-12-21: brought to the phone with its words, the PIN chosen on the same page first: the words are typed once, ever. */
    @Test fun broughtHereThePinComesFirstAndTheWordsOnce() {
        val (made, words) = setUp(phone("source"), accept = false)
        lock(made)
        val p = phone("brought").apply { hasFinger = false }
        val m = modelOn(p)
        waitFor("welcome") { m.screen == LockModel.Screen.Welcome }
        val phrase = m.phraseFor(words, setOf(made.record!!.keyId))!!.first
        m.establish(phrase, "", "", pin.toCharArray(), finger = false)
        waitFor("open, no page after") { m.screen == LockModel.Screen.Open }
        assertNotNull("the PIN was set with the vault", m.record!!.pin)
        lock(m)
        val again = modelOn(p)
        waitFor("locked") { again.screen == LockModel.Screen.Locked }
        assertTrue(again.hasTyped)
        again.unlockTyped(pin.toCharArray())
        waitFor("open with the PIN") { again.screen == LockModel.Screen.Open }
    }

    /** 2026-12-21: a phone left with the vault and no way in but the words (the offer after them skipped): asked every time, and the locked page sets one with the words. */
    @Test fun aPhoneWithOnlyTheWordsIsGivenAWayInWithThem() {
        val p = phone("stranded").apply { hasFinger = false }
        val m = modelOn(p)
        waitFor("welcome") { m.screen == LockModel.Screen.Welcome }
        m.begin(null)
        val phrase = (m.screen as LockModel.Screen.Start).phrase
        val words = phrase.words().joinToString(" ")
        m.establish(phrase, "", "")
        waitFor("offer") { m.screen is LockModel.Screen.Quick }
        m.skipQuick((m.screen as LockModel.Screen.Quick).phrase)
        waitFor("open") { m.screen == LockModel.Screen.Open }
        assertNull(m.record!!.pin); assertNull(m.record!!.quick)
        // the words again: the page to choose a way in comes again, not "never offered again"
        lock(m)
        m.unlockPhrase(words)
        waitFor("offered again") { m.screen is LockModel.Screen.Quick }
        m.skipQuick((m.screen as LockModel.Screen.Quick).phrase)
        waitFor("open") { m.screen == LockModel.Screen.Open }
        // the locked page: a PIN with the words, once
        lock(m)
        val again = modelOn(p)
        waitFor("locked") { again.screen == LockModel.Screen.Locked }
        again.unlockPhraseSetting(words, pin.toCharArray(), finger = false)
        waitFor("open") { again.screen == LockModel.Screen.Open }
        assertNotNull(again.record!!.pin)
        lock(again)
        again.unlockTyped(pin.toCharArray())
        waitFor("open with the PIN") { again.screen == LockModel.Screen.Open }
    }

    @Test fun acceptedOfferThenTheFingerOpensIt() {
        val p = phone("accept").apply { hasFinger = false }
        val (m, words) = setUp(p, accept = false)
        p.hasFinger = true
        lock(m)
        m.unlockPhrase(words)
        waitFor("offer") { m.screen is LockModel.Screen.Quick }

        // A cancelled prompt turns nothing on and leaves the offer on screen.
        p.fingerOk = false
        m.enrolQuick((m.screen as LockModel.Screen.Quick).phrase, null)
        waitFor("said so") { m.notice != null }
        assertNull(m.record!!.quick)
        assertTrue(m.screen is LockModel.Screen.Quick)
        m.notice = null

        p.fingerOk = true
        m.enrolQuick((m.screen as LockModel.Screen.Quick).phrase, null)
        waitFor("open") { m.screen == LockModel.Screen.Open }
        assertNotNull(m.record!!.quick)

        // From now on: the finger. A wrong one opens nothing.
        lock(m)
        p.fingerOk = false
        m.unlockQuick(null)
        waitFor("asked") { !m.busy && p.prompts >= 3 }
        assertEquals(LockModel.Screen.Locked, m.screen)
        assertNull(m.openState())
        p.fingerOk = true
        m.unlockQuick(null)
        waitFor("opened by finger") { m.screen == LockModel.Screen.Open && m.vault.live.size == 1 }

        // The words still open it, and are not met with a second offer.
        lock(m)
        m.unlockPhrase(words)
        waitFor("renew offered, nothing else") { (m.screen as? LockModel.Screen.Quick)?.renew == true }
        m.skipQuick((m.screen as LockModel.Screen.Quick).phrase)
        waitFor("opened by words") { m.screen == LockModel.Screen.Open }
    }

    @Test fun showingOrCopyingAPasswordTakesAFingerUnlessOneWasJustGiven() = runBlocking {
        val p = phone("gate")
        val (m, _) = setUp(p, accept = true)
        lock(m)
        m.unlockQuick(null)
        waitFor("open") { m.screen == LockModel.Screen.Open }
        val before = p.prompts

        // Straight after the unlock: that finger stands.
        assertTrue(m.confirmSecret())
        assertEquals(before, p.prompts)
        now.addAndGet(LockModel.CONFIRM_MS)
        assertTrue(m.confirmSecret())
        assertEquals(before, p.prompts)

        // Later: asked again, and a refused finger shows nothing.
        now.addAndGet(LockModel.CONFIRM_MS + 1)
        p.fingerOk = false
        assertFalse(m.confirmSecret())
        assertEquals(before + 1, p.prompts)
        p.fingerOk = true
        assertTrue(m.confirmSecret())
        assertEquals(before + 2, p.prompts)
        assertTrue(m.confirmSecret())                       // and that one stands for a while too
        assertEquals(before + 2, p.prompts)

        // Locked: nothing to confirm, and no prompt.
        lock(m)
        assertFalse(m.confirmSecret())
        assertEquals(before + 2, p.prompts)

        // Without fingerprint unlock the vault was opened by typing the words: being open is the answer.
        val q = phone("gate-words")
        val (w, _) = setUp(q, accept = false)
        now.addAndGet(10 * LockModel.CONFIRM_MS)
        assertTrue(w.confirmSecret())
        assertEquals(0, q.prompts)
    }

    /** U38: turning the fingerprint on later takes a fresh PIN — not the 24 words. Off takes nothing. */
    @Test fun turningTheFingerprintOnLaterTakesAFreshPinNotTheWords() = runBlocking {
        val p = phone("switch")
        val (m, words) = setUp(p, accept = true)
        assertNotNull(m.record!!.quick)

        m.fingerOff()
        waitFor("off") { m.record!!.quick == null }
        assertEquals(LockModel.Screen.Open, m.screen)
        assertNotNull("the PIN stays", m.record!!.pin)

        // A wrong PIN turns nothing on, and no fingerprint prompt appears before the PIN is right.
        m.notice = null
        val prompts = p.prompts
        assertNull(m.fresh("000000".toCharArray()))
        assertTrue(m.notice!!.contains("didn't open"))
        assertEquals(prompts, p.prompts)
        assertNull(m.record!!.quick)
        assertEquals(1, m.record!!.fails)

        m.fingerOn(m.fresh(pin.toCharArray())!!)
        waitFor("on") { m.record!!.quick != null }
        assertEquals(prompts + 1, p.prompts)
        assertEquals("a right PIN forgets the slips", 0, m.record!!.fails)

        // The words are a fresh proof too (a phone with neither PIN nor fingerprint has only them), and a fingerprint is one.
        m.fresh(words = words)!!.fill(0)
        m.fresh()!!.fill(0)
        assertNull(m.fresh(words = "abandon ability able about above absent absorb abstract absurd abuse access accident"))
    }

    /** U14: the phone throws the fingerprint's key away — the PIN opens eusafe, not "type 24 words". */
    @Test fun aNewFingerprintFallsBackToThePin() {
        val p = phone("enrolled")
        val (m, _) = setUp(p, accept = true)
        lock(m)

        // Someone adds a fingerprint: the phone destroys the key.
        p.keyGone = true
        val prompts = p.prompts
        m.notice = null
        m.unlockQuick(null)
        waitFor("switched off") { m.record!!.quick == null }
        assertEquals(LockModel.Screen.Locked, m.screen)
        assertEquals(prompts, p.prompts)
        assertTrue(m.notice!!.contains("PIN"))
        assertFalse("nobody is sent to words they may not have written down", m.notice!!.contains("24 words"))
        assertTrue("it stays until seen", m.noticeStays)
        assertNull(m.openState())
        assertNotNull(m.record!!.pin)

        // The PIN opens it, and — the switch having been on — the fingerprint is offered again, once.
        m.unlockTyped(pin.toCharArray())
        waitFor("offered again") { m.screen is LockModel.Screen.Quick }
        m.enrolQuick((m.screen as LockModel.Screen.Quick).phrase, null)
        waitFor("open") { m.screen == LockModel.Screen.Open && m.record!!.quick != null }
        assertEquals(1, m.vault.live.size)

        // The same, found when the app starts.
        p.keyGone = true
        val fresh = modelOn(p)
        waitFor("locked") { fresh.screen == LockModel.Screen.Locked }
        assertNull(fresh.record!!.quick)
        assertFalse(fresh.record!!.quickOffered)
        assertNotNull(fresh.record!!.pin)

        // A vault that never had a PIN (the words were written at set-up, as they then had to be): the words take over.
        val q = phone("enrolled-old")
        val (o, words) = setUpWithoutPin(q)
        assertTrue(o.record!!.wordsKept)
        lock(o)
        q.keyGone = true
        o.notice = null
        o.unlockQuick(null)
        waitFor("switched off") { o.record!!.quick == null }
        assertTrue(o.notice!!.contains("24 words"))
        o.unlockPhrase(words)
        waitFor("offered again") { o.screen is LockModel.Screen.Quick }
    }

    /** U13/U15: usable at once with a PIN; the words wait, wrapped; the PIN is what is typed from then on. */
    @Test fun usableAtOnceWithAPinAndTheWordsWait() = runBlocking {
        val p = phone("pin").apply { hasFinger = false }          // no reader: the PIN is the normal way in
        val (m, words) = setUp(p, accept = true)
        val r = m.record!!
        assertNotNull(r.pin); assertNull(r.quick)
        assertFalse(r.wordsKept)
        assertEquals("digits bring up the number pad", true, m.typedIsDigits)
        assertEquals(0, p.prompts)
        // At rest: the wrap only — no PIN, no words, in the record or its copy.
        for (f in listOf("device.json", "device.json.bak")) {
            val text = File(p.configDir, f).readText()
            assertFalse(text.contains(pin))
            for (pair in words.split(" ").windowed(2)) assertFalse(text.contains(pair.joinToString(" ")))
        }

        // Locked: the PIN opens it (a wrong one doesn't, and says so until put away). No offer where there is no reader.
        lock(m)
        m.unlockTyped("123456".toCharArray())
        waitFor("refused") { m.notice != null }
        assertTrue(m.noticeStays)
        assertEquals(LockModel.Screen.Locked, m.screen)
        m.notice = null
        m.unlockTyped(pin.toCharArray())
        waitFor("open") { m.screen == LockModel.Screen.Open && m.vault.live.size == 1 }
        // Opened by typing: being open is the answer for showing a password (as on the desktop).
        assertTrue(m.confirmSecret())

        // While the words wait, the PIN can't be turned off and the phone can't be left.
        m.removeTyped()
        waitFor("refused") { m.notice != null }
        assertNotNull(m.record!!.pin)
        m.notice = null
        m.forget()
        waitFor("refused") { m.notice != null }
        assertEquals(LockModel.Screen.Open, m.screen)
        m.notice = null

        // "Show my recovery words": behind a fresh PIN, the vault's own words — the same every time.
        assertEquals(words, m.wordsOf(m.fresh(pin.toCharArray())!!).words().joinToString(" "))
        assertEquals(words, m.wordsOf(m.fresh(pin.toCharArray())!!).words().joinToString(" "))
        m.wordsWritten(m.wordsOf(kotlinx.coroutines.runBlocking { m.fresh(pin.toCharArray()) }!!))
        waitFor("kept") { m.record!!.wordsKept }

        // Changing the PIN: the new one opens, the old one no longer does.
        m.setTyped(m.fresh(pin.toCharArray())!!, "a longer passphrase".toCharArray())
        waitFor("changed") { m.notice != null && m.record!!.pin!!.optBoolean("digits") == false }
        m.notice = null
        lock(m)
        m.unlockTyped(pin.toCharArray())
        waitFor("refused") { m.notice != null }
        assertEquals(LockModel.Screen.Locked, m.screen)
        m.unlockTyped("a longer passphrase".toCharArray())
        waitFor("open") { m.screen == LockModel.Screen.Open }
        // "Users can choose more secure when wanted": with the words on paper, the PIN may go; the words then open it.
        m.removeTyped()
        waitFor("off") { m.record!!.pin == null }
        lock(m)
        m.unlockPhrase(words)
        waitFor("open by words") { m.screen == LockModel.Screen.Open && m.vault.live.size == 1 }
    }

    /** A PIN is short: wrong tries in a row earn a wait, kept across a restart, and a right PIN meanwhile is not even tried. */
    @Test fun wrongPinsEarnAWait() {
        val p = phone("wait").apply { hasFinger = false }
        val (m, _) = setUp(p, accept = false)
        lock(m)
        repeat(com.eumeter.keys.core.Tries.FREE) { i ->
            m.notice = null
            m.unlockTyped("00000$i".toCharArray())
            waitFor("refused $i") { m.record!!.fails == i + 1 && m.notice != null }
        }
        assertTrue(m.notice!!.contains("wait"))
        assertTrue(m.waitLeft() > 0)
        m.notice = null
        m.unlockTyped(pin.toCharArray())
        waitFor("made to wait") { m.notice != null }
        assertTrue(m.notice!!.contains("Too many"))
        assertEquals(LockModel.Screen.Locked, m.screen)
        assertEquals("a refused try is not a wrong one", com.eumeter.keys.core.Tries.FREE, m.record!!.fails)

        // Restarting eusafe doesn't skip the wait.
        val again = modelOn(p)
        waitFor("locked") { again.screen == LockModel.Screen.Locked }
        assertTrue(again.waitLeft() > 0)

        now.addAndGet(com.eumeter.keys.core.Tries.waitMs(com.eumeter.keys.core.Tries.FREE) + 1)
        m.notice = null
        m.unlockTyped(pin.toCharArray())
        waitFor("open") { m.screen == LockModel.Screen.Open }
        assertEquals(0, m.record!!.fails)
    }

    /**
     * Two screens of eusafe in sight at once (the app and a fill prompt, side by side) are two models on one
     * record. They share one count of wrong tries, the one on disk: the second has no tries of its own, its wrong
     * try is written as what is on disk + 1, and neither writes back what it happened to hold (2026-12-25, the
     * fifth read's finding 4; docs/EUSAFE.md §14.47).
     */
    @Test fun twoScreensInSightShareOneCountOfWrongTries() {
        val free = com.eumeter.keys.core.Tries.FREE
        val p = phone("two").apply { hasFinger = false }
        val (a, _) = setUp(p, accept = false)
        lock(a)
        // the second screen came into sight before the first one's wrong tries: what it holds says nought
        val b = modelOn(p, offersQuick = false)
        waitFor("locked") { b.screen == LockModel.Screen.Locked && b.record != null }
        repeat(free) { i ->
            a.notice = null
            a.unlockTyped("00000$i".toCharArray())
            waitFor("refused $i") { a.record!!.fails == i + 1 && a.notice != null }
        }
        assertTrue(a.waitLeft() > 0)
        assertEquals("the second screen was not told", 0, b.record!!.fails)

        // even the right PIN waits there: the count is the disk's, read inside the try
        b.notice = null
        b.unlockTyped(pin.toCharArray())
        waitFor("made to wait") { b.notice != null }
        assertTrue(b.notice!!, b.notice!!.contains("Too many"))
        assertEquals(LockModel.Screen.Locked, b.screen)
        assertEquals("a refused try is not a wrong one, and nothing was written over", free, p.loadDevice()!!.fails)
        assertTrue("its wait is the other screen's", b.waitLeft() in 1..a.waitLeft())

        // a setting changed on the first screen while the second holds the old one
        a.setLockMinutes(15)
        waitFor("kept") { p.loadDevice()!!.lockMinutes == 15 }

        // after the wait a wrong try on the second screen is the sixth, not the first
        now.addAndGet(com.eumeter.keys.core.Tries.waitMs(free) + 1)
        b.notice = null
        b.unlockTyped("999999".toCharArray())
        waitFor("refused on the second") { b.notice != null }
        assertEquals(free + 1, p.loadDevice()!!.fails)
        assertEquals("what the second screen held is not written back", 15, p.loadDevice()!!.lockMinutes)
        // and the first screen, which still holds five, waits for the sixth's longer time
        a.notice = null
        a.unlockTyped(pin.toCharArray())
        waitFor("the first waits too") { a.notice != null }
        assertTrue(a.notice!!, a.notice!!.contains("Too many"))
        assertEquals(free + 1, p.loadDevice()!!.fails)

        // the right PIN, after the wait, clears the count whichever screen takes it
        now.addAndGet(com.eumeter.keys.core.Tries.waitMs(free + 1) + 1)
        b.notice = null
        b.unlockTyped(pin.toCharArray())
        waitFor("open") { b.screen == LockModel.Screen.Open }
        assertEquals(0, p.loadDevice()!!.fails)
    }

    /**
     * WITH THE STORAGE FULL THE 24 WORDS STILL OPEN (2026-12-25, the seventh read's finding 5; docs/EUSAFE.md §14.51): one
     * wrong PIN counted, then no space. The PIN is not judged, whichever it is; the words are, with nothing written,
     * and every way the words are taken opens; the count is put right by the next write that can be made.
     */
    @Test fun withTheStorageFullTheWordsStillOpen() {
        val p = phone("full-words").apply { hasFinger = false }
        val (m, words) = setUp(p, accept = false)
        lock(m)
        m.unlockTyped("111111".toCharArray()); waitFor("refused") { m.notice != null && !m.busy }
        assertEquals(1, p.loadDevice()!!.fails)
        p.full = true; m.notice = null
        m.unlockTyped(pin.toCharArray()); waitFor("answered") { m.notice != null && !m.busy }
        assertEquals(LockModel.TRY_NOT_COUNTED, m.notice)
        // (after the bare words the page to choose a new PIN comes, with the vault open behind it: passed by here, as a person may)
        fun openBy(what: String) {
            waitFor("open by $what") { !m.busy && (m.isOpen || m.screen is LockModel.Screen.Quick) }
            (m.screen as? LockModel.Screen.Quick)?.let { m.skipQuick(it.phrase) }
            waitFor("in by $what") { m.isOpen && m.vault.live.any { it.current.title == "Bank" } }
        }
        val ways = listOf<Pair<String, () -> Unit>>("the words" to { m.unlockPhrase(words) }, "the words by choice" to { m.unlockPhraseByChoice(words) },
            "the words and a new PIN" to { m.unlockPhraseSetting(words, "654321".toCharArray(), finger = false) })
        for ((what, way) in ways) {
            m.notice = null; way()
            openBy(what)
            assertEquals("$what: the record is as the disk has it", 1, p.loadDevice()!!.fails)
            if (what != "the words") assertTrue("$what: ${m.notice}", m.notice!!.contains("full"))
            lock(m)
        }
        // wrong words open nothing, full or not
        m.notice = null; m.unlockPhrase(words.split(' ').reversed().joinToString(" ")); waitFor("answered") { m.notice != null && !m.busy }
        assertFalse(m.isOpen)
        // space again: the words open, and the count is taken off with them
        p.full = false; m.notice = null; m.unlockPhrase(words); openBy("the words with space again")
        assertEquals(0, p.loadDevice()!!.fails); assertTrue(p.loadDevice()!!.wordsKept)
        lock(m); m.unlockTyped(pin.toCharArray()); waitFor("the PIN as before") { m.screen == LockModel.Screen.Open }
    }

    /**
     * WITH THE STORAGE FULL NO TRY IS JUDGED (2026-12-25, the sixth read's finding 2; docs/EUSAFE.md §14.48). The
     * count was written after a wrong answer and a failed write was passed over: twelve wrong PINs in a row were
     * each judged, none counted, no wait ever started, and the right one then opened at once. Now the try is
     * counted BEFORE it is judged, read back, and refused in plain words when the count did not land: the right
     * PIN is not judged either, so nothing is learnt from a try that costs nothing.
     */
    @Test fun withTheStorageFullATryIsNotJudgedAndThatIsSaid() {
        val free = com.eumeter.keys.core.Tries.FREE
        val p = phone("full").apply { hasFinger = false }
        val (m, _) = setUp(p, accept = false)
        lock(m)
        p.full = true
        repeat(12) { i ->
            m.notice = null
            m.unlockTyped("11111${i % 10}".toCharArray())
            waitFor("answered $i") { m.notice != null && !m.busy }
            assertEquals("try $i", LockModel.TRY_NOT_COUNTED, m.notice)
            assertEquals(0, p.loadDevice()!!.fails)
        }
        // the right PIN is not judged either: opening is not what a try that cannot be counted may answer
        m.notice = null
        m.unlockTyped(pin.toCharArray())
        waitFor("answered") { m.notice != null && !m.busy }
        assertEquals(LockModel.TRY_NOT_COUNTED, m.notice)
        assertEquals(LockModel.Screen.Locked, m.screen)
        // space again: wrong tries are counted from the first, on disk before they are answered, and the wait starts
        p.full = false
        repeat(free) { i ->
            m.notice = null
            m.unlockTyped("22222$i".toCharArray())
            waitFor("refused $i") { m.notice != null && !m.busy }
            assertTrue(m.notice!!, m.notice!!.contains("didn't open it"))
            assertEquals(i + 1, p.loadDevice()!!.fails)
        }
        assertTrue(m.waitLeft() > 0)
        // full again in the middle of a wait: the wait holds, and after it nothing is judged
        p.full = true
        now.addAndGet(com.eumeter.keys.core.Tries.waitMs(free) + 1)
        m.notice = null
        m.unlockTyped(pin.toCharArray())
        waitFor("answered") { m.notice != null && !m.busy }
        assertEquals(LockModel.TRY_NOT_COUNTED, m.notice)
        assertEquals(free, p.loadDevice()!!.fails)
        // and with space the right PIN opens and sets the count to nought
        p.full = false
        m.notice = null
        m.unlockTyped(pin.toCharArray())
        waitFor("open") { m.screen == LockModel.Screen.Open }
        assertEquals(0, p.loadDevice()!!.fails)
        // nothing else in the shared model passes over a record that could not be written
        val src = File("..", "eusafe-ui/kotlin/com/eumeter/keys/ui/Model.kt").readText()
        assertFalse(Regex("runCatching \\{ saveRecord\\([^}]*\\}\\.getOrDefault").containsMatchIn(src))
    }

    /** An authenticator app's export: its codes are added as logins once, and a second scan adds nothing. */
    @Test fun anAuthenticatorExportIsAddedOnce() {
        val p = phone("batch")
        val (m, _) = setUp(p, accept = false)
        fun varint(o: java.io.ByteArrayOutputStream, v: Int) { var x = v; while (x >= 0x80) { o.write((x and 0x7f) or 0x80); x = x ushr 7 }; o.write(x) }
        fun bytes(o: java.io.ByteArrayOutputStream, n: Int, b: ByteArray) { varint(o, (n shl 3) or 2); varint(o, b.size); o.write(b) }
        fun num(o: java.io.ByteArrayOutputStream, n: Int, v: Int) { varint(o, n shl 3); varint(o, v) }
        fun otp(secret: String, name: String, issuer: String) = java.io.ByteArrayOutputStream().also { o ->
            bytes(o, 1, secret.toByteArray()); bytes(o, 2, name.toByteArray()); bytes(o, 3, issuer.toByteArray()); num(o, 4, 1); num(o, 5, 1); num(o, 6, 2)
        }.toByteArray()
        val top = java.io.ByteArrayOutputStream().also { o -> bytes(o, 1, otp("12345678901234567890", "Example:me@example.org", "Example")); bytes(o, 1, otp("abcdefghij", "Shop:me", "Shop")) }
        val code = "otpauth-migration://offline?data=" + java.net.URLEncoder.encode(Base64.getEncoder().encodeToString(top.toByteArray()), "UTF-8")

        m.offerCode(code)
        val batch = m.scannedBatch!!
        assertEquals(2, batch.keys.size)
        assertEquals(2, m.newInBatch(batch).size)
        assertEquals("arriving saved nothing", 1, m.vault.live.size)
        m.addScannedBatch()
        waitFor("added") { m.vault.live.size == 3 && m.scannedBatch == null }
        val ex = m.vault.live.first { it.current.title == "Example" }.current
        assertEquals("me@example.org", ex.user)
        assertEquals("287082", com.eumeter.keys.core.Totp.code(com.eumeter.keys.core.Totp.parse(ex.totp)!!, 59))

        // The person adds the password to that login; scanning the export again must not undo it.
        runBlocking { m.saveNow(ex.uid, EntryDraft.of(ex).copy(password = "added later")) }
        m.offerCode(code)
        assertEquals(0, m.newInBatch(m.scannedBatch!!).size)
        m.addScannedBatch()
        waitFor("nothing new") { m.scannedBatch == null }
        assertEquals(3, m.vault.live.size)
        assertEquals("added later", m.vault.live.first { it.current.title == "Example" }.current.password)
    }

    @Test fun theSheetThatFillsOtherAppsNeverOffersIt() {
        val p = phone("fill").apply { hasFinger = false }
        val (m, words) = setUp(p, accept = false)
        lock(m)
        p.hasFinger = true
        val fill = modelOn(p, offersQuick = false)
        waitFor("locked") { fill.screen == LockModel.Screen.Locked }
        fill.unlockPhrase(words)
        waitFor("open") { fill.screen == LockModel.Screen.Open }
        assertFalse("still to be offered in eusafe itself", fill.record!!.quickOffered)
    }

    @Test fun anErrandEulockStartedMayOutlastTheGraceOnce() {
        val p = phone("errand")
        val (m, _) = setUp(p, accept = false)

        // Out to the camera for a QR code: a minute away, still open.
        m.expectBack()
        m.hidden(); now.addAndGet(60_000); m.shown()
        assertEquals(LockModel.Screen.Open, m.screen)

        // The next absence is an ordinary one again.
        m.hidden(); now.addAndGet(LockModel.HIDDEN_GRACE_MS + 1); m.shown()
        assertEquals(LockModel.Screen.Locked, m.screen)

        // And an errand is not for ever.
        val q = phone("errand-long")
        val (n, _) = setUp(q, accept = false)
        n.expectBack()
        n.hidden(); now.addAndGet(LockModel.ERRAND_MS + 1); n.shown()
        assertEquals(LockModel.Screen.Locked, n.screen)
    }

    /** 2026-12-24, docs/EUSAFE.md §14.46: the two minutes were for "the next absence", whenever it came, and a fill was served on them. */
    @Test fun theErrandsLongerGraceIsThatErrandsOnlyAndServesNoFill() {
        // An errand that never left the screen (no camera app): an absence that begins later is an ordinary one.
        val (m, _) = setUp(phone("errand-never"), accept = false)
        m.expectBack(); now.addAndGet(LockModel.ERRAND_START_MS + 1)
        m.hidden(); now.addAndGet(LockModel.HIDDEN_GRACE_MS + 1); m.shown()
        assertEquals(LockModel.Screen.Locked, m.screen)

        // One that failed at once and said so.
        val (n, _) = setUp(phone("errand-failed"), accept = false)
        n.expectBack(); n.errandOver()
        n.hidden(); now.addAndGet(LockModel.HIDDEN_GRACE_MS + 1); n.shown()
        assertEquals(LockModel.Screen.Locked, n.screen)

        // On an errand the vault waits for the errand's answer, and serves another app's fill for the plain half minute only.
        val (r, _) = setUp(phone("errand-fill"), accept = false)
        r.expectBack(); r.hidden()
        now.addAndGet(10_000); assertTrue(r.stillOpen())
        now.addAndGet(LockModel.HIDDEN_GRACE_MS); assertFalse("a fill is served on the errand's grace", r.stillOpen())
        assertTrue("asking did not lock it: the errand goes on", r.isOpen)
        r.shown(); assertEquals(LockModel.Screen.Open, r.screen)
    }

    /** 2026-12-24, docs/EUSAFE.md §14.46: a key from a link is marked as one, is a key only, and does not outlive a lock. */
    @Test fun aKeyHandedOverFromOutsideIsMarkedAndDoesNotOutliveALock() {
        val link = "otpauth://totp/Example:me%40example.org?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ&issuer=Example"
        val (m, _) = setUp(phone("linked"), accept = false)
        m.offerCode(link)
        assertNull("the person's own scan", m.codeFrom)
        val other = "otpauth://totp/Example:me%40example.org?secret=JBSWY3DPEHPK3PXP&issuer=Example"
        m.offerCode(link, from = "the app net.madeup.evil")
        assertNull("the same key again changes nothing", m.codeFrom); assertNull(m.notice)
        // 2026-12-26, §14.54: a link that slips in while one waits takes nobody's place, and it is said
        m.offerCode(other, from = "the app net.madeup.evil")
        assertEquals(link, m.scannedCode!!.text); assertNull(m.codeFrom); assertEquals(com.eumeter.keys.ui.CodeWords.SECOND, m.notice)
        m.notice = null; m.dropCode()
        m.offerCode(other, from = "the app net.madeup.evil")
        assertEquals("the app net.madeup.evil", m.codeFrom); assertEquals(other, m.scannedCode!!.text)
        assertTrue("nothing is saved by arriving", m.vault.live.none { it.current.totp.isNotEmpty() })
        // broken, foreign and far too long: said or passed over, never thrown, and what waits stays
        for (bad in listOf("", "otpauth:", "otpauth://", "otpauth://totp", "otpauth://totp/?secret=%", "otpauth://totp/%ZZ?secret=0189",
            "otpauth://totp/x?secret=", "otpauth://totp/x?secret=JBSWY3DPEHPK3PXP&period=99999999999", "otpauth://totp/x?secret=JBSWY3DPEHPK3PXP&digits=-1",
            "otpauth-migration://offline?data=%%%", "otpauth://totp/" + "A".repeat(500_000))) { m.offerCode(bad, from = "the app net.madeup.evil"); assertEquals(other, m.scannedCode!!.text) }
        m.notice = null
        m.offerCode(link); assertEquals("the person's own new scan does take its place", link, m.scannedCode!!.text); assertNull(m.codeFrom)
        m.offerCode("WIFI:S:madeup;T:WPA;P:madeup-pass;;", from = "the app net.madeup.evil")
        assertNull("a link is taken for a one-time-code key only", m.scannedWifi)
        lock(m)
        assertNull(m.scannedCode); assertNull(m.scannedBatch); assertNull(m.codeFrom)
    }

    /** 2026-12-27, docs/EUSAFE.md §14.59: the unlock does not wait for the cleaning up after a killed run, and a file opened meanwhile is not taken by it. */
    @Test fun theCleaningAfterAKilledRunHoldsUpNoUnlockAndTakesNoFileOpenedSince() {
        val p = phone("sweep"); val (m, words) = setUp(p, accept = false); val uid = m.vault.live.single().uid
        m.addFile(uid, "deed.pdf", { ByteArray(3000) { 7 }.inputStream() }); waitFor("the file") { !m.busy && m.vault.entry(uid)!!.files.size == 1 }; m.closeNow()
        p.openedHere += "left by a killed run"; val held = java.util.concurrent.CountDownLatch(1); p.sweepHeld = held
        val n = modelOn(p)
        try {
            waitFor("the locked page") { n.screen == LockModel.Screen.Locked }; assertEquals("not cleaned yet", setOf("left by a killed run"), p.openedHere.toSet())
            n.unlockPhrase(words); waitFor("open") { if (n.screen is LockModel.Screen.Quick) n.skipQuick((n.screen as LockModel.Screen.Quick).phrase); n.screen == LockModel.Screen.Open }
            n.openFile(n.vault.entry(uid)!!.files.single()); Thread.sleep(300); assertEquals("it waits: it would be taken away", setOf("left by a killed run"), p.openedHere.toSet())
        } finally { held.countDown() }
        waitFor("opened") { !n.busy && n.filesOpened }; assertEquals("the old one gone, the new one there", setOf("deed.pdf"), p.openedHere.toSet())
        p.sweepHeld = null; lock(n); waitFor("and gone with the lock") { p.openedHere.isEmpty() }
    }

    /** 2026-12-27, docs/EUSAFE.md §14.54, found on the walk: the screen went off, eusafe locked and asked for the finger in the dark, and never again. */
    @Test fun theFingerIsAskedForAgainWhenThePersonComesBackAndNeverTwiceAtOnce() {
        val p = phone("dark").apply { hasFinger = true }; val (m, _) = setUp(p, accept = true); waitFor("a finger") { m.hasFinger }
        val scene = androidx.compose.ui.ImageComposeScene(720, 1560, androidx.compose.ui.unit.Density(2f)) { com.eumeter.keys.ui.EuLockTheme { if (m.screen == LockModel.Screen.Locked) com.eumeter.keys.ui.LockedScreen(m) } }
        var t = 0L; fun look(n: Int = 5) = repeat(n) { scene.render(t); t += 100_000_000; Thread.sleep(40) }
        try {
            look(); val before = p.prompts
            p.dark = true; m.hidden(); lock(m); look(); assertEquals("refused in the dark", before, p.prompts)
            // back: asked by itself, once, however often the page is drawn or eusafe is said to be in front
            p.stands = kotlinx.coroutines.CompletableDeferred(); p.dark = false; m.shown(); look(); m.shown(); look(); assertEquals(before + 1, p.prompts)
            p.fingerOk = false; p.stands!!.complete(Unit); p.stands = null; look(8); assertEquals("a no is a no while they stay", before + 1, p.prompts); assertEquals(LockModel.Screen.Locked, m.screen)
            p.fingerOk = true; m.hidden(); m.shown(); look(); waitFor("open") { look(1); m.screen == LockModel.Screen.Open }; assertEquals(before + 2, p.prompts)
        } finally { scene.close() }
    }

    /** 2026-12-26, the ninth read's finding 3: a stranger's key that came while eusafe was locked stood there days later and kept the person's own out. */
    @Test fun aKeyThatCameWhileLockedWaitsAMinuteAndTheNewestWins() {
        fun link(s: String) = "otpauth://totp/Google:jim?secret=$s&issuer=Google"
        val theirs = link("JBSWY3DPEHPK3PXP"); val own = link("GEZDGNBVGY3TQOJQ")
        val (m, words) = setUp(phone("while-locked"), accept = false)
        fun open() { m.unlockPhrase(words); waitFor("open") { if (m.screen is LockModel.Screen.Quick) m.skipQuick((m.screen as LockModel.Screen.Quick).phrase); m.screen == LockModel.Screen.Open } }
        lock(m); m.offerCode(theirs, from = "a link"); m.offerCode(own, from = "a link")
        assertEquals("nobody has seen a page yet: the one just opened", own, m.scannedCode!!.text); assertNull(m.notice?.takeIf { it == com.eumeter.keys.ui.CodeWords.SECOND })
        now.addAndGet(LockModel.CODE_WAITS_MS - 1_000); open()
        assertEquals(own, m.scannedCode!!.text); assertTrue(m.codeAt > 0)
        assertTrue(Regex("by a link at \\d\\d:\\d\\d\\.").containsMatchIn(com.eumeter.keys.ui.CodeWords.linked(m.codeFrom!!, m.codeAt)))
        now.addAndGet(10 * LockModel.CODE_WAITS_MS); assertEquals("on the page of an open vault it stays until answered", own, m.scannedCode!!.text)
        m.dropCode(); lock(m); m.notice = null
        m.offerCode(theirs, from = "a link"); now.addAndGet(LockModel.CODE_WAITS_MS + 1); open()
        assertNull(m.scannedCode); assertNull(m.codeFrom); assertEquals(com.eumeter.keys.ui.CodeWords.LATE, m.notice)
        m.offerCode(own, from = "a link"); assertEquals(own, m.scannedCode!!.text)
    }

    @Test fun aScannedKeyWaitsToBePlacedAndARefusalIsSaid() {
        val p = phone("scan")
        val (m, _) = setUp(p, accept = false)
        m.offerCode("otpauth://hotp/Example:me?secret=GEZDGNBVGY3TQOJQ&counter=1")
        assertNull(m.scannedCode)
        assertTrue(m.notice!!.contains("counter"))
        m.notice = null
        m.offerCode("otpauth://totp/Example:me%40example.org?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ&issuer=Example")
        assertEquals("Example", m.scannedCode!!.title)
        assertEquals("me@example.org", m.scannedCode!!.account)
        assertNull(m.notice)
        // Arriving saved nothing.
        assertEquals(1, m.vault.live.size)
        assertTrue(m.vault.live.single().current.totp.isEmpty())
    }

    @Test fun theFirstRunIsOneStepAndEndsAtTheDoorItStartedFrom() {
        val p = phone("door")
        val m = modelOn(p)
        waitFor("welcome") { m.screen == LockModel.Screen.Welcome }

        // Changing one's mind at the first step forgets the door.
        m.begin("note")
        m.backToWelcome()
        assertEquals(LockModel.Screen.Welcome, m.screen)
        assertNull(m.takeStartDoor())

        // "Keep something safe": one step (a PIN, the fingerprint with it) → the new secret's page. No words, no folder asked.
        m.begin("note")
        val phrase = (m.screen as LockModel.Screen.Start).phrase
        m.startVault(phrase, pin.toCharArray(), finger = true)
        waitFor("open") { m.screen == LockModel.Screen.Open }
        assertEquals("note", m.takeStartDoor())
        assertNull("taken once", m.takeStartDoor())
        assertNotNull(m.record!!.pin); assertNotNull(m.record!!.quick)
        assertFalse(m.record!!.wordsKept)
        assertEquals("", m.record!!.folderRef)

        // A cancelled fingerprint at that step loses nothing: the vault is open with its PIN, and it is said.
        val c = phone("door-cancel").apply { fingerOk = false }
        val cm = modelOn(c)
        waitFor("welcome") { cm.screen == LockModel.Screen.Welcome }
        cm.begin(null)
        cm.startVault((cm.screen as LockModel.Screen.Start).phrase, pin.toCharArray(), finger = true)
        waitFor("open") { cm.screen == LockModel.Screen.Open }
        assertNull(cm.record!!.quick); assertNotNull(cm.record!!.pin)
        assertTrue(cm.notice!!.contains("Fingerprint wasn't turned on"))

        // The later offer (after an unlock with the words) is not a set-up step.
        val q = phone("door-later").apply { hasFinger = false }
        val (n, words) = setUp(q, accept = false)
        assertNull(n.takeStartDoor())
        q.hasFinger = true
        lock(n)
        n.unlockPhrase(words)
        waitFor("offer") { n.screen is LockModel.Screen.Quick }
        assertFalse((n.screen as LockModel.Screen.Quick).settingUp)

        // A vault brought here with its words is offered a PIN (and the fingerprint with it) in one go.
        val b = phone("door-brought")
        val bm = modelOn(b)
        waitFor("welcome") { bm.screen == LockModel.Screen.Welcome }
        bm.begin(null)
        val bp = (bm.screen as LockModel.Screen.Start).phrase
        bm.establish(bp, "", "")
        waitFor("offer") { bm.screen is LockModel.Screen.Quick }
        assertTrue((bm.screen as LockModel.Screen.Quick).settingUp)
        bm.enrolPin(bp, pin.toCharArray(), finger = true)
        waitFor("open") { bm.screen == LockModel.Screen.Open }
        assertNotNull(bm.record!!.pin); assertNotNull(bm.record!!.quick)
        assertTrue("its words were in hand", bm.record!!.wordsKept)
    }

    @Test fun homeLeadsWithWhatWasUsedNotWithTheAlphabet() = runBlocking {
        val p = phone("recent")
        val (m, _) = setUp(p, accept = false)                 // holds "Bank"
        Thread.sleep(5)
        val apple = m.saveNow(null, EntryDraft(title = "Apple", password = "a"))!!
        Thread.sleep(5)
        val zebra = m.saveNow(null, EntryDraft(title = "Zebra", password = "z"))!!
        waitFor("three") { m.vault.live.size == 3 }
        val bank = m.vault.live.first { it.current.title == "Bank" }.uid

        // Nothing opened yet: the most recently changed first.
        assertEquals(listOf("Zebra", "Apple", "Bank"), m.byUse(m.vault.live).map { it.current.title })

        // Opened ones lead, newest first; the rest keep their order.
        m.used(bank)
        waitFor("bank") { m.record!!.recent == listOf(bank) }
        m.used(apple)
        waitFor("apple") { m.record!!.recent == listOf(apple, bank) }
        assertEquals(listOf("Apple", "Bank", "Zebra"), m.byUse(m.vault.live).map { it.current.title })
        m.used(bank)
        waitFor("bank again") { m.record!!.recent == listOf(bank, apple) }

        // Kept on the phone (ids only), so it is there after a restart.
        val again = modelOn(p)
        waitFor("loaded") { again.record != null }
        assertEquals(listOf(bank, apple), again.record!!.recent)
        assertFalse(p.loadDevice()!!.toJson().contains("Bank"))
        assertTrue(zebra.isNotEmpty())
    }

    /**
     * A password eusafe made and holds (2026-12-14) is neither a login nor lost: home keeps it in a fold of its
     * own, its page says what it is, and its editor saves it as a login (the same entry). The screens are drawn
     * for real here, and kept as pictures with -Peusafe.shots=<dir>.
     */
    @Test fun aMadePasswordHasAQuietPlaceOfItsOwnAndBecomesALogin() = runBlocking {
        val p = phone("made")
        val (m, _) = setUp(p, accept = false)                 // holds "Bank"
        val uid = m.changeNow { s ->
            com.eumeter.keys.core.Made.hold(s, "https://shop.example.com/signup", null, "first-Made-0001")
            com.eumeter.keys.core.SiteMemory.remember(s, "https://shop.example.com/signup", null, com.eumeter.keys.core.Choice(14, symbols = false))
            com.eumeter.keys.core.Made.hold(s, "https://shop.example.com/signup", null, "second-Made-0002")!!
        }!!
        assertEquals(listOf("Bank"), m.vault.kept.map { it.current.title })
        assertEquals(listOf(uid), m.vault.made.map { it.uid })
        // the site's settings are in the vault and are no row anywhere: not kept, not made, not in the CSV
        assertEquals(3, m.vault.live.size)
        m.fresh(pin.toCharArray())
        val csv = String(m.exportCsv()!!)
        assertTrue(csv.contains("second-Made-0002")); assertFalse(csv.contains("Passwords for"))

        val dir = System.getProperty("eusafe.shots")?.let(::File)?.also { it.mkdirs() }
        fun shot(name: String, taps: List<Offset> = emptyList(), content: @Composable () -> Unit) {
            val scene = androidx.compose.ui.ImageComposeScene(720, 1560, androidx.compose.ui.unit.Density(2f)) {
                com.eumeter.keys.ui.EuLockTheme {
                    androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background) { content() }
                }
            }
            try {
                var t = 0L
                scene.render(t); t += 100_000_000; scene.render(t)
                for (tap in taps) {
                    val at = androidx.compose.ui.geometry.Offset(tap.x * 2, tap.y * 2)
                    scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Press, at)
                    scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Release, at)
                    repeat(6) { t += 100_000_000; scene.render(t) }
                }
                t += 100_000_000
                val bytes = scene.render(t).encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes
                if (dir != null) File(dir, "phone-$name.png").writeBytes(bytes)
            } finally { scene.close() }
        }
        shot("made-01-home") { com.eumeter.keys.ui.HomeScreen(m, {}, {}, {}) }
        shot("made-02-entry") { com.eumeter.keys.ui.EntryScreen(m, uid, {}, {}) }
        shot("made-03-save-as-login") { com.eumeter.keys.ui.EditScreen(m, uid, "login") {} }
        val limits = com.eumeter.keys.core.Limits.of(com.eumeter.keys.core.SiteRules(maxLength = 16))
        val recipe = com.eumeter.keys.core.Suggest.recipe(com.eumeter.keys.core.Choice(), limits)
        shot("made-04-suggest") {
            com.eumeter.keys.ui.Page("A password for shop.example.com", onBack = {}) {
                com.eumeter.keys.ui.SuggestControls(recipe, com.eumeter.keys.core.Suggest.make(recipe), {}, {}, {})
            }
        }

        // its editor's Save is the person's yes: the SAME entry is then the login, the earlier one in its history
        m.save(uid, EntryDraft.of(m.vault.entry(uid)!!.current).copy(kind = "login", user = "me@example.org")) {}
        waitFor("login") { m.vault.entry(uid)!!.current.kind == "login" }
        assertTrue(m.vault.made.isEmpty())
        assertEquals(listOf("first-Made-0001", "second-Made-0002", "second-Made-0002"), m.vault.entry(uid)!!.versions.map { it.password })
        assertEquals(setOf("Bank", "shop.example.com"), m.vault.kept.map { it.current.title }.toSet())
    }

    @Test fun aCopyIsClearedAfterTheChosenTime() {
        val p = phone("clip")
        val (m, _) = setUp(p, accept = false)
        m.copy("s3cret", sensitive = true)
        assertEquals(listOf(45), p.clears)
        m.setClipSeconds(120)
        waitFor("set") { m.record!!.clipSeconds == 120 }
        m.copy("s3cret", sensitive = true)
        assertEquals(listOf(45, 120), p.clears)
        // Only the times offered: there is no "never".
        m.setClipSeconds(0); m.setClipSeconds(100_000)
        m.setLockMinutes(15)
        waitFor("minutes") { m.record!!.lockMinutes == 15 }
        assertEquals(120, m.record!!.clipSeconds)
        assertEquals("2 min", LockModel.clipWords(120))
        assertEquals("45 s", LockModel.clipWords(45))
    }

    /**
     * The phone's screens as pictures (-Peusafe.shots=<dir>): eusafe blocks
     * screenshots on the phone, so this is how its look can be checked.
     * [tap]: a place to press first (dp), for what only shows once pressed.
     */
    @Test fun picturesOfThePhoneScreens() {
        val dir = System.getProperty("eusafe.shots")?.let(::File) ?: return
        dir.mkdirs()
        fun shot(name: String, taps: List<Offset> = emptyList(), content: @Composable () -> Unit) {
            val scene = androidx.compose.ui.ImageComposeScene(720, 1560, androidx.compose.ui.unit.Density(2f)) {
                com.eumeter.keys.ui.EuLockTheme {
                    androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background) { content() }
                }
            }
            try {
                var t = 0L
                scene.render(t); t += 100_000_000; scene.render(t)
                for (tap in taps) {
                    val at = androidx.compose.ui.geometry.Offset(tap.x * 2, tap.y * 2)
                    scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Press, at)
                    scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Release, at)
                    repeat(6) { t += 100_000_000; scene.render(t) }
                }
                t += 100_000_000
                File(dir, "phone-$name.png").writeBytes(scene.render(t).encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes)
            } finally { scene.close() }
        }
        val gear = androidx.compose.ui.geometry.Offset(332f, 26f)

        // The first run: welcome, the one step, home, the editor.
        val f = phone("first")
        val fm = modelOn(f)
        waitFor("welcome") { fm.screen == LockModel.Screen.Welcome }
        shot("01-welcome") { com.eumeter.keys.ui.WelcomeScreen(fm) }
        fm.begin("login")
        val fp = (fm.screen as LockModel.Screen.Start).phrase
        val fwords = com.eumeter.keys.core.Phrase(fp.entropy())
        shot("02-start") { com.eumeter.keys.ui.StartScreen(fm, fp) }
        fm.startVault(fp, pin.toCharArray(), finger = true)
        waitFor("open") { fm.screen == LockModel.Screen.Open }
        fm.takeStartDoor()
        shot("03-home-empty") { com.eumeter.keys.ui.HomeScreen(fm, {}, {}, {}) }
        shot("04-new-login") { com.eumeter.keys.ui.EditScreen(fm, null, "login") {} }
        shot("05-new-secret") { com.eumeter.keys.ui.EditScreen(fm, null, "note") {} }
        // The words, when the person comes to them.
        shot("06-why-words") { com.eumeter.keys.ui.WhyWordsScreen(fm, {}, onProof = {}) }
        shot("07-words") { com.eumeter.keys.ui.NewPhraseScreen(fwords, {}, {}) }
        shot("08-check") { com.eumeter.keys.ui.ConfirmScreen(fwords, {}, {}) }
        shot("09-backup-folder") { com.eumeter.keys.ui.BackupFolderScreen(fm, afterWords = true) {} }

        val p = phone("shots")
        val (m, words) = setUp(p, accept = true)
        runBlocking {
            m.saveNow(null, EntryDraft(title = "Example mail", user = "me@example.org", password = "correct-horse-battery",
                urls = listOf("https://mail.example.org"), totp = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ", notes = "Recovery address: other@example.org"))
            m.saveNow(null, EntryDraft(kind = "note", title = "Locker", notes = "code 4815"))
            for (i in 1..8) m.saveNow(null, EntryDraft(title = "Shop $i", user = "me@example.org", password = "p$i"))
        }
        waitFor("all") { m.vault.live.size == 11 }
        val mail = m.vault.live.first { it.current.title == "Example mail" }.uid
        val locker = m.vault.live.first { it.current.title == "Locker" }.uid
        m.used(mail)
        waitFor("used") { m.record!!.recent.firstOrNull() == mail }
        shot("10-home-words-waiting") { com.eumeter.keys.ui.HomeScreen(m, {}, {}, {}) }
        m.wordsWritten(m.wordsOf(kotlinx.coroutines.runBlocking { m.fresh(pin.toCharArray()) }!!))
        waitFor("kept") { m.record!!.wordsKept }
        shot("10b-home") { com.eumeter.keys.ui.HomeScreen(m, {}, {}, {}) }
        shot("11-gear", listOf(gear)) { com.eumeter.keys.ui.HomeScreen(m, {}, {}, {}) }
        shot("12-codes") { com.eumeter.keys.ui.CodesScreen(m, {}, {}) }
        shot("13-entry") { com.eumeter.keys.ui.EntryScreen(m, mail, {}, {}) }
        shot("14-secret") { com.eumeter.keys.ui.EntryScreen(m, locker, {}, {}) }
        shot("15-edit") { com.eumeter.keys.ui.EditScreen(m, mail, "login") {} }
        shot("16-settings") { com.eumeter.keys.ui.SettingsScreen(m, {}) }
        shot("17-this-phone") { com.eumeter.keys.ui.DevicePage(m, back = {}) }
        shot("19-recovery") { com.eumeter.keys.ui.RecoveryPage(m, {}) }
        shot("20-export") { com.eumeter.keys.ui.ExportPage(m) {} }
        shot("21-bring-in") { com.eumeter.keys.ui.ImportPage(m, back = {}) }
        m.offerCode("otpauth://totp/Example:me%40example.org?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ&issuer=Example")
        shot("22-place-code") { com.eumeter.keys.ui.PlaceCodeScreen(m, m.scannedCode!!, {}, {}) }
        m.scannedCode = null
        lock(m)
        p.fingerOk = false
        shot("23-locked") { com.eumeter.keys.ui.LockedScreen(m) }
        waitFor("prompt over") { !m.busy }
        p.keyGone = true
        m.unlockQuick(null)
        waitFor("pin") { m.record!!.quick == null }
        m.notice = null
        shot("24-locked-pin") { com.eumeter.keys.ui.LockedScreen(m) }
        p.fingerOk = true
        m.unlockPhrase(words)
        waitFor("offer") { m.screen is LockModel.Screen.Quick }
        shot("25-offer-later") { com.eumeter.keys.ui.QuickScreen(m, (m.screen as LockModel.Screen.Quick).phrase) }
    }

    /** A stand-in phone where eumeter is installed (and answers nothing: no backup is ever really taken here). */
    private fun phoneWithEumeter(name: String) = phone(name).also { f ->
        f.protectWith = DesktopProtect(tmp.newFolder("$name-protect"), { _, _, _ -> null }, isInstalled = { it == com.eumeter.common.EuApps.EUMETER },
            workRoot = tmp.newFolder("$name-work"))
    }

    /**
     * 2026-11-26: eusafe leads with keeping eumeter's record safe. The welcome's record door ends its one set-up
     * step on Protect (not an editor); home's card then asks for ONE next thing — switch it on, then the words —
     * and the words task under it is not asked twice. No card where eumeter isn't installed.
     */
    @Test fun theRecordDoorLeadsToProtectAndHomeAsksOneThingAtATime() {
        val f = phoneWithEumeter("record")
        val m = modelOn(f)
        waitFor("welcome") { m.screen == LockModel.Screen.Welcome }
        m.protect!!.lookInstalled()
        waitFor("looked") { m.protect!!.lookedInstalled }
        assertEquals(com.eumeter.keys.ui.RecordStep.SwitchOn, com.eumeter.keys.ui.recordStep(m))
        m.begin(com.eumeter.keys.ui.DOOR_PROTECT)
        val phrase = (m.screen as LockModel.Screen.Start).phrase
        m.startVault(phrase, pin.toCharArray(), finger = false)
        waitFor("open") { m.screen == LockModel.Screen.Open }
        assertEquals(com.eumeter.keys.ui.DOOR_PROTECT, m.takeStartDoor())
        val pm = m.protect!!
        pm.runner.update { it.with("eumeter") { a -> a.copy(on = true, lastOk = System.currentTimeMillis(), lastWhere = "eusync") }.copy(carry = true) }
        pm.seen(); waitFor("state") { pm.state.app("eumeter").on }
        assertEquals(com.eumeter.keys.ui.RecordStep.Words, com.eumeter.keys.ui.recordStep(m))
        m.wordsWritten(m.wordsOf(kotlinx.coroutines.runBlocking { m.fresh(pin.toCharArray()) }!!)); waitFor("kept") { m.record!!.wordsKept }
        assertEquals(com.eumeter.keys.ui.RecordStep.Done, com.eumeter.keys.ui.recordStep(m))
        pm.runner.update { it.with("eumeter") { a -> a.copy(lastError = "eumeter didn't answer", lastErrorAt = System.currentTimeMillis() + 1) } }
        pm.seen(); waitFor("failed") { pm.state.app("eumeter").lastError.isNotEmpty() }
        assertEquals(com.eumeter.keys.ui.RecordStep.Fix, com.eumeter.keys.ui.recordStep(m))

        val bare = phone("bare")
        bare.protectWith = DesktopProtect(tmp.newFolder("bare-protect"), { _, _, _ -> null }, isInstalled = { false }, workRoot = tmp.newFolder("bare-work"))
        val b = modelOn(bare)
        b.protect!!.lookInstalled(); waitFor("looked") { b.protect!!.lookedInstalled }
        assertNull("no eumeter here: no card", com.eumeter.keys.ui.recordStep(b))
    }

    /** The record card's pictures, phone and desktop widths ( -Peusafe.shots=<dir> ). */
    @Test fun picturesOfTheRecordCard() {
        val dir = System.getProperty("eusafe.shots")?.let(::File) ?: return
        dir.mkdirs()
        fun shot(name: String, w: Int = 720, h: Int = 1560, content: @Composable () -> Unit) {
            val scene = androidx.compose.ui.ImageComposeScene(w, h, androidx.compose.ui.unit.Density(2f)) {
                com.eumeter.keys.ui.EuLockTheme {
                    androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background) { content() }
                }
            }
            try {
                var t = 0L
                repeat(4) { scene.render(t); t += 100_000_000; Thread.sleep(150) }
                File(dir, "record-$name.png").writeBytes(scene.render(t).encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes)
            } finally { scene.close() }
        }
        val f = phoneWithEumeter("recshots")
        val m = modelOn(f)
        waitFor("welcome") { m.screen == LockModel.Screen.Welcome }
        m.protect!!.lookInstalled(); waitFor("looked") { m.protect!!.lookedInstalled }
        shot("01-welcome") { com.eumeter.keys.ui.WelcomeScreen(m) }
        shot("01w-welcome-desktop", 1800, 1300) { com.eumeter.keys.ui.WelcomeScreen(m) }
        m.begin(com.eumeter.keys.ui.DOOR_PROTECT)
        val phrase = (m.screen as LockModel.Screen.Start).phrase
        m.startVault(phrase, pin.toCharArray(), finger = false)
        waitFor("open") { m.screen == LockModel.Screen.Open }
        m.takeStartDoor()
        shot("02-home-off") { com.eumeter.keys.ui.HomeScreen(m, {}, {}, {}) }
        val pm = m.protect!!
        pm.runner.update { it.with("eumeter") { a -> a.copy(on = true, lastOk = System.currentTimeMillis(), lastWhere = "eusync") }.copy(carry = true) }
        pm.seen(); waitFor("state") { pm.state.app("eumeter").on }
        runBlocking { m.saveNow(null, EntryDraft(title = "Bank", user = "me@example.org", password = "s3cret")) }
        waitFor("saved") { m.vault.live.size == 1 }
        shot("03-home-words") { com.eumeter.keys.ui.HomeScreen(m, {}, {}, {}) }
        shot("03w-home-words-desktop", 1800, 1300) { com.eumeter.keys.ui.HomeScreen(m, {}, {}, {}) }
        m.wordsWritten(m.wordsOf(kotlinx.coroutines.runBlocking { m.fresh(pin.toCharArray()) }!!)); waitFor("kept") { m.record!!.wordsKept }
        shot("04-home-done") { com.eumeter.keys.ui.HomeScreen(m, {}, {}, {}) }
        pm.runner.update { it.with("eumeter") { a -> a.copy(lastError = "eumeter didn't answer (is it set up?)", lastErrorAt = System.currentTimeMillis() + 1) } }
        pm.seen(); waitFor("failed") { pm.state.app("eumeter").lastError.isNotEmpty() }
        shot("05-home-failed") { com.eumeter.keys.ui.HomeScreen(m, {}, {}, {}) }
    }

    @Test fun aCopiedSecretIsSaidToBeClearedOnce() {
        val p = phone("copy")
        val (m, _) = setUp(p, accept = false)
        m.copy("s3cret", sensitive = true)
        assertTrue(m.notice!!.contains("${LockPlatform.CLEAR_SECONDS} s"))
        waitFor("remembered") { m.record!!.clipTold }
        m.copy("s3cret", sensitive = true)
        assertEquals("Copied.", m.notice)
        m.copy("me", sensitive = false)
        assertEquals(listOf("s3cret" to true, "s3cret" to true, "me" to false), p.copies)
        // Told once per device, not once per run.
        assertTrue(modelOn(p).let { again -> waitFor("loaded") { again.record != null }; again.record!!.clipTold })
    }
}
