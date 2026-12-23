package com.eumeter.keys.desktop

import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.ui.LockModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest

/**
 * PASSKEYS END TO END (docs/EUSAFE.md §14.10): this eusafe (a real vault and the real bridge) behind a real, headless
 * eubrowser, on local https pages whose relying party judges what eusafe signed with a check written apart from eusafe
 * (eubrowser/desktop/tests/eulock_passkey_test.py --runtime; eusafe-core fixtures/passkeys/rp_check.py). No real site,
 * nothing off this machine.
 *
 * Needs the installed eubrowser engine (the test works on a COPY of it), so it runs only when asked:
 *   EULOCK_E2E=1 … :eusafe-desktop:test --tests '*EubrowserPasskeyEndToEnd*'
 */
class EubrowserPasskeyEndToEndTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun waitFor(what: String, cond: () -> Boolean) {
        val until = System.currentTimeMillis() + 20_000
        while (!cond()) { check(System.currentTimeMillis() < until) { stuck("timed out: $what") }; Thread.sleep(20) }
    }

    @Test fun aPasskeyIsMadeAndSignsInThroughTheRealBrowserAndTheRealEusafe() {
        assumeTrue(System.getenv("EULOCK_E2E") == "1")
        val harness = File("../eubrowser/desktop/tests/eulock_passkey_test.py").absoluteFile
        assumeTrue(harness.isFile)
        val engine = engineArgs()

        val model = LockModel(DesktopPlatform(tmp.newFolder("config"), tmp.newFolder("data")), CoroutineScope(SupervisorJob() + Dispatchers.Default)).also { it.start() }
        waitFor("welcome") { model.screen == LockModel.Screen.Welcome }
        model.begin(null)
        val p = (model.screen as LockModel.Screen.Start).phrase
        model.establish(p, tmp.newFolder("Sync").path, "Sync")
        waitFor("quick") { model.screen is LockModel.Screen.Quick }
        model.enrolQuick(p, "computer pass".toCharArray())
        waitFor("open") { model.screen == LockModel.Screen.Open }
        model.save(null, EntryDraft(title = "The Shop", user = "anna", password = "shop-pw", urls = listOf("https://shop.localhost"))) {}
        model.save(null, EntryDraft(title = "Elsewhere", user = "anna", password = "x", urls = listOf("https://other.localhost"))) {}
        waitFor("saved") { model.vault.live.size == 2 }

        val runtime = tmp.newFolder("runtime")
        var raised = 0
        val bridge = Bridge(model, tmp.newFolder("bridge"), File(runtime, "eusafe/agent.sock").toPath(), raise = { raised++ })
        val hash = MessageDigest.getInstance("SHA-256").digest("test-token".toByteArray()).joinToString("") { "%02x".format(it) }
        bridge.update { it.copy(enabled = true, clients = listOf(BridgeSettings.Client("eubrowser", hash, 0))) }
        bridge.start()
        // the person at eusafe's window: yes to the passkey; where a proof is asked, the passphrase, as the window takes it
        val asked = java.util.concurrent.CopyOnWriteArrayList<LockModel.PasskeyAsk>()
        Thread {
            var last: LockModel.PasskeyAsk? = null
            while (true) {
                val a = model.passkeyAsk
                if (a != null && a !== last) {
                    last = a; asked += a
                    if (a.prove) runBlocking { model.fresh("computer pass".toCharArray())?.fill(0) }
                    a.answer.complete(true)
                }
                Thread.sleep(10)
            }
        }.apply { isDaemon = true }.start()

        val proc = ProcessBuilder(listOf("python3", "-E", "-s", harness.path, "--runtime", runtime.path) + engine).redirectErrorStream(true).start()
        val out = proc.inputStream.bufferedReader().readText()
        val code = proc.waitFor()
        println(out)
        bridge.stop()
        assertEquals(out, 0, code)
        assertTrue("the relying party judged eusafe's own bytes", out.contains("REAL eusafe:") && out.contains("all passed"))

        // what the yes in eusafe's window kept: one passkey, with the shop's login, the password untouched
        val shop = model.vault.live.single { it.current.title == "The Shop" }
        assertEquals("shop-pw", shop.current.password)
        val key = shop.passkeys.single()
        assertEquals("shop.localhost", key.rpId); assertEquals("anna", key.userName); assertEquals("The Shop", key.rpName)
        assertTrue("it was used", key.used > 0)
        assertTrue(model.vault.live.single { it.current.title == "Elsewhere" }.passkeys.isEmpty())
        val made = asked.first()
        assertEquals("shop.localhost", made.site); assertEquals("The Shop", made.into); assertEquals("eubrowser", made.from); assertTrue(!made.sign)
        assertEquals("eusafe's window came forward for each question it put, and for nothing else", asked.size, raised)
        assertTrue(out, Regex("\\[\"signin-required\", \"https://shop\\.localhost:\\d+\", true, 29,").containsMatchIn(out))
    }
}
