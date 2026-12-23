package com.eumeter.keys.desktop

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.core.EntryVersion
import com.eumeter.keys.core.Layout
import com.eumeter.keys.ui.EulockApp
import com.eumeter.keys.ui.LockModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * An editor with unsaved changes survives the vault locking (2026-11-21,
 * Jim: "never have something lost after 30s idle"): sealed with the
 * vault's key at the lock, kept only in this device's private copy, never in
 * plain text anywhere, and back as it was after the unlock — also after the
 * process ended while locked.
 */
class EditorKeptTest {
    @get:Rule val tmp = TemporaryFolder()

    private val pass = "this computer!"
    private val typed = EntryDraft(EntryVersion.KIND_LOGIN, "Bank of PLAINTEXT", "me@example.org", "hunter2-PLAIN",
        listOf("https://bank.example"), "notes PLAIN", "", listOf(EntryVersion.Field("PIN", "4815162342", true)))
    private val secrets = listOf("hunter2-PLAIN", "PLAINTEXT", "notes PLAIN", "4815162342", "me@example.org")

    private fun waitFor(what: String, cond: () -> Boolean) {
        val until = System.currentTimeMillis() + 20_000
        while (!cond()) {
            check(System.currentTimeMillis() < until) { stuck("timed out waiting for $what") }
            Thread.sleep(20)
        }
    }

    private class Dirs(val config: File, val data: File, val sync: File) {
        val all get() = listOf(config, data, sync)
        val draftFile get() = File(data, "local/${Layout.DRAFT}")
    }

    private fun model(d: Dirs) = LockModel(DesktopPlatform(d.config, d.data), CoroutineScope(SupervisorJob() + Dispatchers.Default)).also { it.start() }

    /** A vault set up with a passphrase for this computer, open. */
    private fun setUp(name: String): Pair<Dirs, LockModel> {
        val d = Dirs(tmp.newFolder("$name-config"), tmp.newFolder("$name-data"), tmp.newFolder("$name-sync"))
        val m = model(d)
        waitFor("welcome") { m.screen == LockModel.Screen.Welcome }
        m.begin(null)
        val p = (m.screen as LockModel.Screen.Start).phrase
        m.establish(p, d.sync.path, "~/Sync")
        waitFor("quick") { m.screen is LockModel.Screen.Quick }
        m.enrolQuick(p, pass.toCharArray())
        waitFor("open") { m.screen == LockModel.Screen.Open }
        m.takeStartDoor()
        return d to m
    }

    private fun assertLocked(m: LockModel) {
        waitFor("locked") { m.screen == LockModel.Screen.Locked && runBlocking { m.saveNow(null, EntryDraft(title = "x")) } == null }
    }

    private fun unlock(m: LockModel) {
        waitFor("locked screen") { m.screen == LockModel.Screen.Locked }
        m.unlockQuick(pass.toCharArray())
        waitFor("open") { m.screen == LockModel.Screen.Open }
    }

    /** No file eusafe wrote, anywhere, holds any of the typed text. */
    private fun assertNoPlaintextOnDisk(d: Dirs) {
        for (dir in d.all) dir.walkTopDown().filter { it.isFile }.forEach { f ->
            val text = f.readText()
            for (s in secrets) assertFalse("\"$s\" in plain text in ${f.path}", text.contains(s))
        }
    }

    @Test fun aDraftSurvivesTheLockSealedAndComesBackAfterTheUnlock() {
        val (d, m) = setUp("lock")
        val editor: () -> LockModel.EditorNow? = { LockModel.EditorNow(null, typed) }
        m.editorOpened(editor)

        m.lock()
        assertLocked(m)
        m.editorGone(editor)                       // the screen goes after the lock: nothing to seal with, the copy stays

        // Sealed at rest: in the private copy, under the draft tag and this vault's key id; nowhere in plain text.
        assertTrue(d.draftFile.isFile)
        assertTrue(d.draftFile.readText().startsWith("ELD1 ${m.record!!.keyId} "))
        assertNoPlaintextOnDisk(d)
        assertTrue("never in the synced folder", d.sync.walkTopDown().none { it.name == Layout.DRAFT })

        unlock(m)
        val back = m.takeParked()
        assertNotNull(back)
        assertEquals(null, back!!.uid)
        assertEquals(typed, back.draft)
        assertFalse("taken once", d.draftFile.exists())
        assertNull(m.takeParked())
    }

    @Test fun aDraftSurvivesTheProcessEndingWhileLocked() {
        val (d, m) = setUp("death")
        m.editorOpened { LockModel.EditorNow("some-uid", typed) }
        m.lock()
        assertLocked(m)
        // The process ends (Android ending eusafe while away, the desktop's Quit): only the disk is left.
        m.closeNow()
        val again = model(d)
        unlock(again)
        val back = again.takeParked()
        assertEquals("some-uid", back?.uid)
        assertEquals(typed, back?.draft)

        // The desktop's Quit while OPEN keeps it the same way (closeNow seals before wiping).
        val n = model(d)
        unlock(n)
        n.editorOpened { LockModel.EditorNow(null, typed) }
        n.closeNow()
        assertNoPlaintextOnDisk(d)
        val third = model(d)
        unlock(third)
        assertEquals(typed, third.takeParked()?.draft)
    }

    @Test fun backToALiveEditorDropsTheCopyAndClosingKeepsNothing() {
        val (d, m) = setUp("live")
        m.editorOpened { LockModel.EditorNow(null, typed) }
        m.hidden()                                  // out of sight: sealed to disk at once (Android may end the process)
        assertTrue(d.draftFile.isFile)
        m.shown()                                   // back within the grace, the editor still on screen
        assertFalse(d.draftFile.exists())
        m.hidden(); m.editorClosed()                // saved or left: nothing kept
        assertFalse(d.draftFile.exists())
        m.lock(); assertLocked(m); unlock(m)
        assertNull(m.takeParked())

        // An unchanged editor holds nothing to keep.
        m.editorOpened { null }
        m.lock(); assertLocked(m)
        assertFalse(d.draftFile.exists())
    }

    @Test fun aDraftOfAnotherVaultIsNeverOpened() {
        val (d, m) = setUp("other")
        m.editorOpened { LockModel.EditorNow(null, typed) }
        m.lock(); assertLocked(m)
        val line = d.draftFile.readText()
        val (d2, m2) = setUp("other2")
        d2.draftFile.writeText(line)               // a stray copy from another vault
        m2.lock(); assertLocked(m2); unlock(m2)
        assertNull(m2.takeParked())
        assertFalse(d2.draftFile.exists())
    }

    /**
     * Through the real screens: after the unlock the editor comes back with the
     * text (it hands the same draft to the next lock), says so once, and
     * nothing of it is in Compose's saved state (what Android writes into the
     * activity's Bundle).
     */
    @Test fun theRealEditorReopensAndSavesNothingInSavedState() {
        val (d, m) = setUp("ui")
        m.editorOpened { LockModel.EditorNow(null, typed) }
        m.lock(); assertLocked(m); unlock(m)

        val registry = SaveableStateRegistry(null) { true }
        val scene = ImageComposeScene(540, 900, Density(1.5f)) {
            CompositionLocalProvider(LocalSaveableStateRegistry provides registry) { EulockApp(m) }
        }
        try {
            for (i in 0..5) scene.render(i * 50_000_000L)
            assertFalse("the editor took its draft", d.draftFile.exists())
            assertEquals("What you hadn't saved is back. Save to keep it.", m.notice)

            val saved = registry.performSave().toString()
            for (s in secrets) assertFalse("\"$s\" in saved state", saved.contains(s))

            // The editor on screen holds the restored text: locking again seals exactly it.
            m.lock()
            for (i in 6..8) scene.render(i * 50_000_000L)
            assertLocked(m)
        } finally { scene.close() }
        assertNoPlaintextOnDisk(d)
        unlock(m)
        assertEquals(typed, m.takeParked()?.draft)
    }

    /** Nothing in eusafe's screens or activities writes into saved state, which the system may put on disk in plain text. */
    @Test fun noSavedStateAnywhereInEulock() {
        val roots = listOf("../eusafe-ui/kotlin", "../eusafe/src/main", "src/main").map(::File)
        assertTrue(roots.all { it.isDirectory })
        for (root in roots) root.walkTopDown().filter { it.isFile && (it.extension == "kt" || it.extension == "java") }.forEach { f ->
            val code = f.readLines().map { it.substringBefore("//") }.joinToString("\n")
            for (bad in listOf("rememberSaveable", "onSaveInstanceState", "SavedStateHandle", "rememberSaveableStateHolder")) {
                assertFalse("$bad in ${f.path}", code.contains(bad))
            }
        }
    }
}
