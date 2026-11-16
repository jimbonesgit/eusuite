package com.eumeter.keys.desktop

import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.ui.LockModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.ServerSocket
import java.security.MessageDigest

/**
 * The real thing end to end: this eulock (vault + bridge) and a real,
 * headless eubrowser in front of it, driven by
 * eubrowser/desktop/tests/eulock_fill_test.py --runtime.
 *
 * Needs the installed eubrowser engine, so it runs only when asked:
 *   EULOCK_E2E=1 … :eulock-desktop:test --tests '*EubrowserEndToEnd*'
 */
class EubrowserEndToEndTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun waitFor(what: String, cond: () -> Boolean) {
        val until = System.currentTimeMillis() + 20_000
        while (!cond()) { check(System.currentTimeMillis() < until) { "timed out: $what" }; Thread.sleep(20) }
    }

    @Test fun eubrowserFillsAndSavesThroughTheRealEulock() {
        assumeTrue(System.getenv("EULOCK_E2E") == "1")
        val harness = File("../eubrowser/desktop/tests/eulock_fill_test.py").absoluteFile
        assumeTrue(harness.isFile)

        val model = LockModel(DesktopPlatform(tmp.newFolder("config"), tmp.newFolder("data")),
            CoroutineScope(SupervisorJob() + Dispatchers.Default)).also { it.start() }
        waitFor("welcome") { model.screen == LockModel.Screen.Welcome }
        model.beginNew()
        val p = (model.screen as LockModel.Screen.NewPhrase).phrase
        model.establish(p, tmp.newFolder("Sync").path, "Sync")
        waitFor("quick") { model.screen is LockModel.Screen.Quick }
        model.skipQuick(p)
        waitFor("open") { model.screen == LockModel.Screen.Open }
        model.save(null, EntryDraft(title = "Test site", user = "me", password = "pw-123", urls = listOf("http://127.0.0.1"))) {}
        model.save(null, EntryDraft(title = "Elsewhere", user = "x", password = "never-here", urls = listOf("https://other.example"))) {}
        waitFor("saved") { model.vault.live.size == 2 }

        val runtime = tmp.newFolder("runtime")
        val bridge = Bridge(model, tmp.newFolder("bridge"), File(runtime, "eulock/agent.sock").toPath(), raise = {})
        // As if the person had allowed eubrowser once (the harness's profile holds this token).
        val hash = MessageDigest.getInstance("SHA-256").digest("test-token".toByteArray()).joinToString("") { "%02x".format(it) }
        bridge.update { it.copy(enabled = true, clients = listOf(BridgeSettings.Client("eubrowser", hash, 0))) }
        bridge.start()

        val port = ServerSocket(0).use { it.localPort }
        val proc = ProcessBuilder("python3", "-I", harness.path, "--runtime", runtime.path, "--port", port.toString())
            .redirectErrorStream(true).start()
        val out = proc.inputStream.bufferedReader().readText()
        val code = proc.waitFor()
        println(out)
        bridge.stop()
        assertEquals(out, 0, code)
        // The save bar's Save reached the real vault: the password changed, the old one is history.
        waitFor("updated") { model.vault.live.first { it.current.title == "Test site" }.current.password == "changed-pw" }
        assertEquals(listOf("pw-123", "changed-pw"), model.vault.live.first { it.current.title == "Test site" }.versions.map { it.password })
        assertEquals("never-here", model.vault.live.first { it.current.title == "Elsewhere" }.current.password)
    }
}
