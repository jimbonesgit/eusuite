package com.eumeter.keys.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.core.Export
import com.eumeter.keys.core.Passkeys
import com.eumeter.keys.ui.LockModel
import com.eumeter.keys.ui.passkeyWords
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * PASSKEYS ON THE ENTRY'S PAGE AND THROUGH THE MODEL both apps share (docs/EUSAFE.md §14.10), on the real desktop
 * platform with temporary folders: what the row says, Remove and Put back, what an export carries, and the question
 * eusafe's own window puts. The pages are drawn off screen (kept as pictures with -Peusafe.shots=<dir>).
 */
class PasskeyFlowTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun waitFor(what: String, cond: () -> Boolean) {
        val until = System.currentTimeMillis() + 20_000
        while (!cond()) { check(System.currentTimeMillis() < until) { stuck("timed out waiting for $what") }; Thread.sleep(20) }
    }
    private fun settle(m: LockModel) { Thread.sleep(40); waitFor("the work") { !m.busy } }

    private fun opened(): LockModel {
        val m = LockModel(DesktopPlatform(tmp.newFolder("config"), tmp.newFolder("data")), CoroutineScope(SupervisorJob() + Dispatchers.Default)).also { it.start() }
        waitFor("welcome") { m.screen == LockModel.Screen.Welcome }
        m.begin(null)
        val phrase = (m.screen as LockModel.Screen.Start).phrase
        m.establish(phrase, tmp.newFolder("sync").path, "~/Sync")
        waitFor("quick") { m.screen is LockModel.Screen.Quick }
        m.enrolQuick((m.screen as LockModel.Screen.Quick).phrase, "computer pass".toCharArray())
        waitFor("open") { m.screen == LockModel.Screen.Open }
        return m
    }

    private fun shot(name: String, w: Int = 720, h: Int = 1800, content: @androidx.compose.runtime.Composable () -> Unit) {
        val dir = System.getProperty("eusafe.shots")?.let(::File)
        val scene = ImageComposeScene(w, h, Density(2f)) {
            com.eumeter.keys.ui.EuLockTheme { androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background) { content() } }
        }
        try {
            var t = 0L
            scene.render(t); t += 100_000_000; scene.render(t); t += 100_000_000
            val png = scene.render(t).encodeToData(EncodedImageFormat.PNG)!!.bytes
            assertTrue("the page draws", png.size > 2_000)
            if (dir != null) { dir.mkdirs(); File(dir, "passkey-$name.png").writeBytes(png) }
        } finally { scene.close() }
    }

    @Test fun thePageSaysWhatAPasskeyIsForAndRemovingAsksAndIsUndone() {
        val m = opened()
        m.save(null, EntryDraft(title = "The Shop", user = "anna", password = "shop-pw", urls = listOf("https://shop.example.com"))) {}
        waitFor("saved") { m.vault.live.size == 1 }
        val uid = m.vault.live.single().uid
        val made = Passkeys.make("shop.example.com", "The Shop Ltd", byteArrayOf(1), "anna@example.com", "Anna", true, true, 1_797_000_000_000L)
        runBlocking { m.changeNow { s -> s.addPasskey(uid, made.passkey) } }
        val p = m.vault.entry(uid)!!.passkeys.single()
        val (first, second) = passkeyWords(p) { "the day" }
        assertEquals("Passkey for shop.example.com · anna@example.com", first)
        assertEquals("made the day · not used yet", second)
        runBlocking { m.changeNow { s -> s.usedPasskey(uid, p.id) } }
        assertEquals("made the day · last used the day", passkeyWords(m.vault.entry(uid)!!.passkeys.single()) { "the day" }.second)
        assertFalse("what the page says holds no key", (first + second).contains(p.json.getString("key")))
        shot("entry") { com.eumeter.keys.ui.EntryScreen(m, uid, {}, {}) }

        m.removePasskey(uid, p.id); settle(m)
        assertTrue(m.vault.entry(uid)!!.passkeys.isEmpty())
        assertEquals("kept under Removed passkeys", listOf(p.id), m.vault.entry(uid)!!.passkeySet.removed.map { it.id })
        assertTrue("taken off, it is offered to no site", Passkeys.forSite(m.vault, "shop.example.com").isEmpty())
        shot("entry-removed") { com.eumeter.keys.ui.EntryScreen(m, uid, {}, {}) }
        m.putBackPasskey(uid, p.id); settle(m)
        assertEquals(listOf(p.id), m.vault.entry(uid)!!.passkeys.map { it.id })
        assertEquals("the login itself was never touched", "shop-pw", m.vault.entry(uid)!!.current.password)

        // out: the CSV has no passkey; the sealed export has it, and only sealed
        val key = p.json.getString("key")
        val csv = String(m.exportCsv()!!)
        assertFalse(csv.contains(key) || csv.contains(p.id))
        val sealed = Export.sealed(m.vault.entries, "an export passphrase".toCharArray(), 5)
        assertFalse(sealed.contains(key))
        assertEquals(listOf(p.id), Export.openSealed(sealed, "an export passphrase".toCharArray())!!.items.single().passkeys.map { it.id })

        // the questions eusafe's own window puts
        for ((name, ask) in listOf(
            "ask-make" to LockModel.PasskeyAsk("eubrowser", "shop.example.com", "The Shop Ltd", "anna@example.com", "The Shop", prove = false, sign = false, answer = kotlinx.coroutines.CompletableDeferred()),
            "ask-make-new-proved" to LockModel.PasskeyAsk("eubrowser", "shop.example.com", "", "", null, prove = true, sign = false, answer = kotlinx.coroutines.CompletableDeferred()),
            "ask-sign-proved" to LockModel.PasskeyAsk("eubrowser", "shop.example.com", "The Shop Ltd", "anna@example.com", null, prove = true, sign = true, answer = kotlinx.coroutines.CompletableDeferred()))) {
            m.passkeyAsk = ask
            shot(name, 900, 1200) { com.eumeter.keys.ui.EulockApp(m) }
        }
        m.passkeyAsk = null
    }
}
