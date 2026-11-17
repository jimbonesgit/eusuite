package com.eumeter.keys.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.core.FileFolder
import com.eumeter.keys.core.Layout
import com.eumeter.keys.ui.EulockApp
import com.eumeter.keys.ui.LockModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * The shared app, driven through its model on the real desktop platform
 * (temporary folders): set up, save, lock, unlock, then recover on a second
 * "computer" from the synced folder and the words alone.
 */
class ModelFlowTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun waitFor(what: String, cond: () -> Boolean) {
        val until = System.currentTimeMillis() + 20_000
        while (!cond()) {
            check(System.currentTimeMillis() < until) { "timed out waiting for $what" }
            Thread.sleep(20)
        }
    }

    private fun model(name: String): LockModel {
        val p = DesktopPlatform(tmp.newFolder("$name-config"), tmp.newFolder("$name-data"))
        return LockModel(p, CoroutineScope(SupervisorJob() + Dispatchers.Default)).also { it.start() }
    }

    private fun shot(model: LockModel, name: String) {
        val dir = System.getProperty("eulock.shots")?.let(::File) ?: return
        dir.mkdirs()
        val scene = ImageComposeScene(540, 900, Density(1.5f)) { EulockApp(model) }
        try {
            scene.render(0); scene.render(100_000_000)
            val img = scene.render(200_000_000)
            File(dir, "$name.png").writeBytes(img.encodeToData(EncodedImageFormat.PNG)!!.bytes)
        } finally { scene.close() }
    }

    /** A model with a vault set up and open, on the given clock and grace. */
    private fun opened(name: String, clock: () -> Long = System::currentTimeMillis, grace: Long = LockModel.HIDDEN_GRACE_MS): LockModel {
        val p = DesktopPlatform(tmp.newFolder("$name-config"), tmp.newFolder("$name-data"))
        val m = LockModel(p, CoroutineScope(SupervisorJob() + Dispatchers.Default), clock, grace).also { it.start() }
        waitFor("welcome") { m.screen == LockModel.Screen.Welcome }
        m.beginNew()
        m.establish((m.screen as LockModel.Screen.NewPhrase).phrase, tmp.newFolder("$name-sync").path, "~/Sync")
        waitFor("quick") { m.screen is LockModel.Screen.Quick }
        m.skipQuick((m.screen as LockModel.Screen.Quick).phrase)
        waitFor("saved") { runBlocking { m.saveNow(null, EntryDraft(title = "Bank", password = "s3cret")) } != null && m.vault.live.size == 1 }
        return m
    }

    /** Locked for real: the screen, nothing of the vault left to show, and no keys to save with. */
    private fun assertLocked(m: LockModel) {
        waitFor("locked") { m.screen == LockModel.Screen.Locked && runBlocking { m.saveNow(null, EntryDraft(title = "x")) } == null }
        assertEquals(0, m.vault.live.size)
        assertEquals(null, m.openState())
    }

    /**
     * The stated rule — "leaving eulock for more than 30 s also locks it" —
     * whichever way it was left. On the phone Back ends the screen
     * ([LockModel.windowGone]) where Home only stops it; both are [LockModel.hidden].
     */
    @Test fun leavingKeepsTheVaultOpenForTheGraceAndNoLonger() {
        val now = java.util.concurrent.atomic.AtomicLong(1_000_000)
        val m = opened("grace", now::get)

        // Back, and straight in again: still open, nothing retyped.
        m.hidden(); m.windowGone()
        now.addAndGet(1_000)
        m.shown()
        assertEquals(LockModel.Screen.Open, m.screen)
        assertEquals(1, m.vault.live.size)
        assertNotNull(runBlocking { m.saveNow(null, EntryDraft(title = "Second")) })

        // Right up to the grace: open.
        m.hidden(); now.addAndGet(LockModel.HIDDEN_GRACE_MS); m.shown()
        assertEquals(LockModel.Screen.Open, m.screen)

        // Past it: locked the moment it is looked at, keys gone. Saying "hidden" again never restarted the count.
        m.hidden(); now.addAndGet(20_000); m.hidden(); m.windowGone(); now.addAndGet(10_001)
        m.shown()
        assertEquals(LockModel.Screen.Locked, m.screen)     // at once, before any frame could show the vault
        assertLocked(m)
    }

    @Test fun leftAndNeverReopenedItLocksByItself() {
        val m = opened("timer", grace = 300)
        m.hidden(); m.windowGone()
        assertLocked(m)                                      // no shown(): the timer alone did it

        // "Lock" needs no grace, in sight or out of it.
        val n = opened("lock-now")
        n.hidden(); n.lock()
        assertLocked(n)
    }

    @Test fun aSetUpLeftHalfWayDoesNotWaitInMemory() {
        val p = DesktopPlatform(tmp.newFolder("half-config"), tmp.newFolder("half-data"))
        val m = LockModel(p, CoroutineScope(SupervisorJob() + Dispatchers.Default)).also { it.start() }
        waitFor("welcome") { m.screen == LockModel.Screen.Welcome }
        m.beginNew()
        val phrase = (m.screen as LockModel.Screen.NewPhrase).phrase
        m.establish(phrase, tmp.newFolder("half-sync").path, "~/Sync")
        waitFor("quick") { m.screen is LockModel.Screen.Quick }
        // The vault exists, the last set-up step is on screen, and the screen goes: locked, never open unseen.
        m.hidden(); m.windowGone()
        assertLocked(m)

        val fresh = LockModel(DesktopPlatform(tmp.newFolder("new-config"), tmp.newFolder("new-data")), CoroutineScope(SupervisorJob() + Dispatchers.Default)).also { it.start() }
        waitFor("welcome") { fresh.screen == LockModel.Screen.Welcome }
        fresh.beginNew()
        fresh.windowGone()
        assertEquals(LockModel.Screen.Welcome, fresh.screen)
    }

    @Test fun setUpSaveLockUnlockAndRecoverElsewhere() = runBlocking {
        val sync = tmp.newFolder("Sync")
        val a = model("a")
        waitFor("welcome") { a.screen == LockModel.Screen.Welcome }
        shot(a, "1-welcome")

        // The door "Keep passwords": first why there are words, then the words.
        a.begin("login")
        assertEquals(LockModel.Screen.Intro, a.screen)
        shot(a, "1b-why-words")
        a.beginNew()
        val phrase = (a.screen as LockModel.Screen.NewPhrase).phrase
        val words = phrase.words()
        shot(a, "2-new-phrase")
        a.writtenDown(phrase)
        shot(a, "3-confirm")
        a.confirmed(phrase)
        a.establish(phrase, sync.path, "~/Sync")
        waitFor("quick") { a.screen is LockModel.Screen.Quick }
        shot(a, "3b-passphrase")
        a.enrolQuick(phrase, "this computer!".toCharArray())
        waitFor("open") { a.screen == LockModel.Screen.Open }
        // Set-up ends at the door it began from — told once.
        assertEquals("login", a.takeStartDoor())
        assertEquals(null, a.takeStartDoor())
        shot(a, "3c-home-empty")
        assertTrue(File(sync, "eulock/${Layout.HEADER}").isFile)
        assertTrue(File(sync, "eulock/${Layout.README}").isFile)

        var saved: String? = null
        a.save(null, EntryDraft(title = "Bank", user = "me", password = "s3cret", totp = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ")) { saved = it }
        waitFor("saved") { saved != null && a.vault.live.size == 1 }
        a.save(null, EntryDraft(kind = "note", title = "Locker", notes = "code 4815")) {}
        waitFor("two") { a.vault.live.size == 2 }
        assertTrue(!a.pending)
        shot(a, "4-list")

        a.lock()
        waitFor("locked") { a.screen == LockModel.Screen.Locked }
        assertEquals(0, a.vault.live.size)
        shot(a, "5-locked")
        a.unlockQuick("wrong one".toCharArray())
        waitFor("refused") { a.notice != null }
        assertEquals(LockModel.Screen.Locked, a.screen)
        a.notice = null
        a.unlockQuick("this computer!".toCharArray())
        waitFor("reopened") { a.screen == LockModel.Screen.Open && a.vault.live.size == 2 }

        // A second computer: only the synced folder and the paper.
        val b = model("b")
        waitFor("welcome b") { b.screen == LockModel.Screen.Welcome }
        b.beginRecover()
        val ids = b.keyIdsIn(sync.path)
        assertEquals(setOf(a.record!!.keyId), ids)
        val paper = words.toMutableList().also { it[6] = "?" }.mapIndexed { i, w -> "${i + 1} $w" }.joinToString("\n")
        val found = b.phraseFor(paper, ids)
        assertNotNull(found)
        assertTrue(found!!.second!!.contains("word 7"))
        b.establish(found.first, sync.path, "~/Sync")
        waitFor("quick b") { b.screen is LockModel.Screen.Quick }
        b.skipQuick((b.screen as LockModel.Screen.Quick).phrase)
        waitFor("open b") { b.screen == LockModel.Screen.Open }
        assertEquals("a recovered vault opens at home", null, b.takeStartDoor())
        assertEquals(setOf("Bank", "Locker"), b.vault.live.map { it.current.title }.toSet())
        assertEquals("s3cret", b.vault.live.first { it.current.title == "Bank" }.current.password)

        // Both write; each sees the other's after a refresh; two files, never one shared.
        b.save(null, EntryDraft(title = "From b")) {}
        waitFor("b saved") { b.vault.live.size == 3 }
        a.refresh()
        waitFor("a sees b") { a.vault.live.size == 3 }
        assertEquals(2, FileFolder(File(sync, "eulock")).vaultFiles().size)

        // The practice check.
        assertTrue(a.checkWords(words.joinToString(" ")).startsWith("Correct"))
        assertTrue(a.checkWords(words.toMutableList().also { it[0] = "?" }.joinToString(" ")).startsWith("Nearly"))

        // Leaving b leaves the folder exactly as it was.
        val before = File(sync, "eulock").walkTopDown().filter { it.isFile }.associate { it.path to it.readText() }
        b.forget()
        waitFor("b forgot") { b.screen == LockModel.Screen.Welcome }
        val after = File(sync, "eulock").walkTopDown().filter { it.isFile }.associate { it.path to it.readText() }
        assertEquals(before, after)
    }

    @Test fun refusesToLeaveWhileChangesExistOnlyHere() = runBlocking {
        val a = model("solo")
        waitFor("welcome") { a.screen == LockModel.Screen.Welcome }
        a.beginNew()
        val p = (a.screen as LockModel.Screen.NewPhrase).phrase
        a.establish(p, "", "")
        waitFor("quick") { a.screen is LockModel.Screen.Quick }
        a.skipQuick(p)
        waitFor("open") { a.screen == LockModel.Screen.Open }
        a.save(null, EntryDraft(title = "Only here")) {}
        waitFor("saved") { a.vault.live.size == 1 }
        a.forget()
        waitFor("refusal") { a.notice != null }
        assertEquals(LockModel.Screen.Open, a.screen)
        assertEquals(1, a.vault.live.size)
    }

    @Test fun neverJoinsAFolderHoldingAnotherVault() = runBlocking {
        val sync = tmp.newFolder("Shared")
        val a = model("x")
        waitFor("welcome") { a.screen == LockModel.Screen.Welcome }
        a.beginNew()
        val p1 = (a.screen as LockModel.Screen.NewPhrase).phrase
        a.establish(p1, sync.path, "Shared")
        waitFor("quick") { a.screen is LockModel.Screen.Quick }

        val b = model("y")
        waitFor("welcome y") { b.screen == LockModel.Screen.Welcome }
        b.beginNew()
        val p2 = (b.screen as LockModel.Screen.NewPhrase).phrase
        b.confirmed(p2)
        b.establish(p2, sync.path, "Shared")
        waitFor("refusal") { b.notice != null }
        assertTrue(b.notice!!.contains("different recovery phrase"))
        assertTrue(b.screen is LockModel.Screen.Folder)
        assertEquals(null, b.record)
    }
}
