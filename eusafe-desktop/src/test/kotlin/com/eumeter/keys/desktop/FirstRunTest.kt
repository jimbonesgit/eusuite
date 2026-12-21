package com.eumeter.keys.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.graphics.asComposeCanvas
import androidx.compose.ui.platform.PlatformContext
import androidx.compose.ui.scene.CanvasLayersComposeScene
import androidx.compose.ui.scene.ComposeScene
import androidx.compose.ui.scene.ComposeSceneContext
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsOwner
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.core.Phrase
import com.eumeter.keys.ui.EulockApp
import com.eumeter.keys.ui.LockModel
import com.eumeter.keys.ui.LockPlatform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.swing.Swing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.atomic.AtomicLong

/**
 * THE FIRST RUN, walked through as a person does (2026-12-20; Jim, coming from 1Password: "if the recovery phrase is so
 * important should be presented earlier"): each door of the welcome page with a throwaway vault, at a phone's and a
 * window's size, pressed by the words on the buttons. The passphrase, the 24 words, then what the person came for.
 * Pictures of every step with -Peusafe.shots=<dir>.
 */
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class FirstRunTest {
    @get:Rule val tmp = TemporaryFolder()
    private val shots = System.getProperty("eusafe.shots")?.let(::File)?.also { it.mkdirs() }
    private val now = AtomicLong(1_797_700_000_000)
    private val pass = "lantern river moss"

    /** The real app over [m], drawn off screen; what is on it is found by its words. */
    private inner class Walk(val m: LockModel, val scene: ComposeScene, val seen: MutableSet<SemanticsOwner>, val size: IntSize, val name: String) {
        private val surface = org.jetbrains.skia.Surface.makeRasterN32Premul(size.width, size.height)
        private fun draw() { surface.canvas.clear(0xFF000000.toInt()); scene.render(surface.canvas.asComposeCanvas(), System.nanoTime()) }
        suspend fun settle(ms: Long = 350) { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { draw(); delay(8) } }
        private fun nodes(): List<SemanticsNode> = seen.toList().flatMap { o ->
            val l = ArrayList<SemanticsNode>(); fun go(n: SemanticsNode) { l += n; n.children.forEach(::go) }
            go(o.unmergedRootSemanticsNode); l }
        private fun SemanticsNode.words() = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        fun words() = nodes().flatMap { it.words() }
        fun shows(part: String) = words().any { part in it }
        suspend fun until(part: String) { val end = System.currentTimeMillis() + 15_000
            while (!shows(part)) { if (System.currentTimeMillis() > end) throw AssertionError("never shown: “$part”. On the screen: ${words()}"); settle(40) }
            settle() }
        suspend fun press(text: String) {
            var n: SemanticsNode? = nodes().lastOrNull { text in it.words() } ?: throw AssertionError("no “$text”: ${words()}")
            while (n != null && n.config.getOrNull(SemanticsActions.OnClick) == null) n = n.parent
            assertNotNull("“$text” can't be pressed", n)
            n!!.config[SemanticsActions.OnClick].action!!.invoke(); settle()
        }
        fun fields() = nodes().filter { it.config.getOrNull(SemanticsActions.SetText) != null }
        suspend fun write(i: Int, text: String) { fields()[i].config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(text)); settle(80) }
        fun shot(step: String) { if (shots == null) return; draw(); surface.makeImageSnapshot().use { File(shots, "$name-$step.png").writeBytes(it.encodeToData()!!.bytes) } }

        suspend fun choosePass(door: String) {
            until("The safe of the eu family."); shot("1-welcome")
            // (no eusync here: a new vault is always asked about first, 2026-12-21)
            press(door); until("Do you already use eusafe?"); press("I'm new: set up eusafe")
            until("recovery words to write on paper"); shot("2-passphrase")
            write(0, pass); write(1, pass); press("Done")
            until("The key to your vault is 24 words")
        }
        /** The words as the page shows them. */
        fun shown(): List<String> { val r = Regex("""^\s*(\d+)\.\s+([a-z]+)$""")
            return words().mapNotNull { r.find(it)?.let { m -> m.groupValues[1].toInt() to m.groupValues[2] } }.toMap().toSortedMap().values.toList() }
        suspend fun writeThemDown() {
            assertFalse("the passphrase was chosen a moment ago", shows("show it is you")); shot("3-why")
            press("Show my 24 words"); until("Copy these 24 words onto paper"); shot("4-words")
            val paper = shown(); assertEquals(24, paper.size)
            press("I've written them down"); until("Type these four words"); shot("5-check")
            val asked = words().mapNotNull { Regex("^Word (\\d+)$").find(it)?.groupValues?.get(1)?.toInt() }.distinct()
            assertEquals(4, asked.size)
            asked.forEachIndexed { i, n -> write(i, paper[n - 1]) }
            press("Check")
        }
    }

    private fun walk(name: String, p: LockPlatform, phone: Boolean, act: suspend Walk.() -> Unit) = runBlocking(Dispatchers.Swing) {
        val m = LockModel(p, CoroutineScope(SupervisorJob() + Dispatchers.Default), now::get, offersQuick = true).also { it.start() }
        val size = if (phone) IntSize(720, 1560) else IntSize(1100, 800)
        val owners = LinkedHashSet<SemanticsOwner>()
        val ctx = object : PlatformContext by PlatformContext.Empty {
            override val semanticsOwnerListener = object : PlatformContext.SemanticsOwnerListener {
                override fun onSemanticsOwnerAppended(semanticsOwner: SemanticsOwner) { owners += semanticsOwner }
                override fun onSemanticsOwnerRemoved(semanticsOwner: SemanticsOwner) { owners -= semanticsOwner }
                override fun onSemanticsChange(semanticsOwner: SemanticsOwner) {}
                override fun onLayoutChange(semanticsOwner: SemanticsOwner, semanticsNodeId: Int) {}
            }
        }
        val scene = CanvasLayersComposeScene(Density(if (phone) 2f else 1f), size = size, coroutineContext = Dispatchers.Swing,
            composeSceneContext = object : ComposeSceneContext { override val platformContext: PlatformContext get() = ctx })
        scene.setContent { EulockApp(m) }
        try { Walk(m, scene, owners, size, name).act() } finally { scene.close(); m.closeNow() }
    }

    /** The computer's platform on throwaway folders, its Protect a stand-in too: no app running on this computer is asked anything. */
    private fun desk(n: String): LockPlatform {
        val prot = DesktopProtect(tmp.newFolder("$n-p"), { _, _, _ -> null }, isInstalled = { it == com.eumeter.common.EuApps.EUMETER }, workRoot = tmp.newFolder("$n-w"))
        return object : LockPlatform by DesktopPlatform(tmp.newFolder("$n-c"), tmp.newFolder("$n-d")) { override val protect get() = prot }
    }
    private fun phone(n: String) = PhoneFlowTest.FakePhone(tmp.newFolder("$n-c"), tmp.newFolder("$n-d")).also { it.hasFinger = false }

    private val ASK = "Write down your 24 recovery words"
    private suspend fun Walk.waitKept() { val end = System.currentTimeMillis() + 5_000; while (m.record?.wordsKept != true) { check(System.currentTimeMillis() < end) { "not kept" }; settle(40) } }

    @Test fun comingFromAnotherPasswordManagerTheWordsThenStraightToTheImport() {
        for ((n, p, ph) in listOf(Triple("import-computer", desk("i1"), false), Triple("import-phone", phone("i2"), true))) walk(n, p, ph) {
            choosePass("Bring in passwords")
            assertFalse("no import before the words", shows("Choose the export file"))
            writeThemDown()
            until("How to export"); shot("6-import")
            assertEquals(0, m.vault.versionCount); waitKept()
            press("Back"); until("Your other devices"); assertFalse(shows(ASK)); shot("7-home")
        }
    }

    @Test fun keepingPasswordsTheWordsThenTheFirstLoginSaidForWhatItIsWithAWayPast() {
        for ((n, p, ph) in listOf(Triple("login-computer", desk("l1"), false), Triple("login-phone", phone("l2"), true))) walk(n, p, ph) {
            choosePass("Passwords"); writeThemDown()
            until("Your first login"); assertTrue(shows("eusafe is set up")); shot("6-first"); waitKept()
            press("Skip for now"); until("Your other devices")
            assertEquals("nothing was made", 0, m.vault.versionCount); assertFalse(shows(ASK))
            // an entry added later is an ordinary one
            press("Passwords"); until("Add an authenticator code"); shot("7-passwords"); press("Add a login"); until("New login"); assertFalse(shows("Skip for now"))
        }
    }

    @Test fun keepingASecretGoesToTheFirstSecret() = walk("secret-phone", phone("s"), true) {
        choosePass("Other things to keep"); writeThemDown()
        until("Your first secret"); assertTrue(shows("Skip for now")); shot("6-first")
    }

    @Test fun laterGoesOnToTheDoorAndHomeAsksFirstWhileTheVaultIsEmpty() = walk("later-computer", desk("later"), false) {
        choosePass("Bring in passwords")
        assertTrue(shows("is the only way in")); press("Later")
        until("How to export"); press("Back")
        until(ASK); shot("7-home-asks"); assertEquals(false, m.record!!.wordsKept); assertEquals(0, m.vault.versionCount)
        // from home the passphrase is asked again: a fresh proof, as everywhere but right after set-up
        press("Show my 24 words"); until("First, show it is you"); assertEquals(1, fields().size); assertFalse(shows("Later"))
        write(0, pass); press("Show my 24 words"); until("Copy these 24 words onto paper"); assertEquals(24, shown().size)
    }

    @Test fun theRecordDoorShowsTheWordsThenTheBackups() {
        val p = phone("rec").also { f -> f.protectWith = DesktopProtect(tmp.newFolder("rec-p"), { _, _, _ -> null }, isInstalled = { it == com.eumeter.common.EuApps.EUMETER }, workRoot = tmp.newFolder("rec-w")) }
        walk("record-phone", p, true) {
            until("Your eumeter record"); choosePass("Your eumeter record"); press("Later")
            settle(600); shot("6-protect"); press("Back"); until(ASK); assertTrue(shows("Your eumeter record")); shot("7-home-asks")
        }
    }

    @Test fun lockedWhileTheWordsAreShownNothingIsLostAndTheSameWordsComeBack() {
        val p = desk("mid")
        var first = emptyList<String>()
        walk("mid-computer", p, false) {
            choosePass("Passwords"); press("Show my 24 words"); until("Copy these 24 words onto paper"); first = shown()
            m.lock(); until("eusafe is locked"); assertNull("not in memory any more", m.takeFirstWords())
            write(0, pass); press("Unlock"); until(ASK)
            assertFalse("no blank form after the lock", shows("New login"))
        }
        // eusafe closed and started again: an EXISTING vault, empty, its words not written (what an update finds)
        walk("existing-computer", p, false) {
            until("eusafe is locked"); write(0, pass); press("Unlock"); until(ASK); shot("1-home")
            assertEquals(0, m.vault.versionCount); assertEquals(false, m.record!!.wordsKept)
            press("Show my 24 words"); until("First, show it is you"); write(0, pass); press("Show my 24 words"); until("Copy these 24 words onto paper")
            assertEquals("the same words", first, shown())
            // and the paper opens it
            assertTrue(m.checkWords(first.joinToString(" ")).startsWith("Correct"))
        }
    }

    @Test fun theWordsInHandGrowOldAndTheyAreKeptByNobody() = walk("old-computer", desk("old"), false) {
        choosePass("Passwords")
        now.addAndGet(LockModel.FRESH_MS + 1); m.touched()
        press("Show my 24 words"); until("First, show it is you")
        assertFalse(shows("Copy these 24 words"))
        write(0, "not the passphrase"); press("Show my 24 words"); settle(800); assertFalse(shows("Copy these 24 words"))
    }

    @Test fun theWordsInHandGoWithTheLockTheWindowAndTheClose() {
        fun made(n: String): LockModel {
            val m = LockModel(desk(n), CoroutineScope(SupervisorJob() + Dispatchers.Default), now::get).also { it.start() }
            wait { m.screen == LockModel.Screen.Welcome }
            m.begin("login"); m.startVault((m.screen as LockModel.Screen.Start).phrase, pass.toCharArray(), false)
            wait { m.screen == LockModel.Screen.Open && !m.busy }
            return m
        }
        fun inHand(m: LockModel) = LockModel::class.java.getDeclaredField("firstWords").apply { isAccessible = true }.get(m) as Phrase?
        for (go in listOf<(LockModel) -> Unit>({ it.lock() }, { it.windowGone() }, { it.closeNow() })) {
            val m = made("w" + System.nanoTime()); val p = inHand(m)!!
            go(m); assertNull(inHand(m)); assertTrue("wiped", p.entropy().all { it == 0.toByte() })
        }
        // taken by the page that shows them, they go with the lock all the same: a window out of sight draws nothing
        for (go in listOf<(LockModel) -> Unit>({ it.lock() }, { it.windowGone() }, { it.closeNow() })) {
            val m = made("t" + System.nanoTime()); val p = m.takeFirstWords()!!
            assertTrue(p.entropy().any { it != 0.toByte() }); go(m); assertTrue("wiped on the page too", p.entropy().all { it == 0.toByte() })
        }
        // taken once
        val m = made("once"); assertNotNull(m.takeFirstWords()); assertNull(m.takeFirstWords())
    }

    /** The lock asked for while the vault is still being made: its words are in nobody's hands afterwards, and the vault is there, locked. */
    @Test fun lockedWhileItIsBeingMadeItsWordsAreKeptByNobody() {
        val p = desk("during")
        val m = LockModel(p, CoroutineScope(SupervisorJob() + Dispatchers.Default), now::get).also { it.start() }
        wait { m.screen == LockModel.Screen.Welcome }
        m.begin("login"); m.startVault((m.screen as LockModel.Screen.Start).phrase, pass.toCharArray(), false)
        wait { m.busy }; m.lock(); wait { !m.busy && m.record != null }; Thread.sleep(300)
        assertEquals(LockModel.Screen.Locked, m.screen); assertNull(m.takeFirstWords())
        assertEquals(false, p.loadDevice()!!.wordsKept)
    }

    /** "Written down" is taken only for this vault's own words. */
    @Test fun anotherVaultsWordsAreNotThisOnesPaper() {
        val m = LockModel(desk("other"), CoroutineScope(SupervisorJob() + Dispatchers.Default), now::get).also { it.start() }
        wait { m.screen == LockModel.Screen.Welcome }
        m.begin(null); m.startVault((m.screen as LockModel.Screen.Start).phrase, pass.toCharArray(), false); wait { m.screen == LockModel.Screen.Open && !m.busy }
        m.wordsWritten(Phrase.generate()); Thread.sleep(200); assertEquals(false, m.record!!.wordsKept)
        m.wordsWritten(m.takeFirstWords()!!); wait { m.record!!.wordsKept }
    }

    /** The window gone between the press and the work: no vault is made of a wiped phrase. */
    @Test fun aPhraseWipedBeforeSetUpBeganMakesNoVault() {
        val p = desk("zero")
        val m = LockModel(p, CoroutineScope(SupervisorJob() + Dispatchers.Default), now::get).also { it.start() }
        wait { m.screen == LockModel.Screen.Welcome }
        m.begin("login"); val ph = (m.screen as LockModel.Screen.Start).phrase; ph.wipe()
        m.startVault(ph, pass.toCharArray(), false); wait { m.screen == LockModel.Screen.Welcome && !m.busy }
        assertNull(m.record); assertNull(p.loadDevice()); assertTrue(p.localFolder().vaultFiles().isEmpty())
    }

    private fun wait(ok: () -> Boolean) { val end = System.currentTimeMillis() + 15_000; while (!ok()) { check(System.currentTimeMillis() < end) { "never" }; Thread.sleep(15) } }
}
