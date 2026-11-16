package com.eumeter.keys.desktop

import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.ui.LockModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.SocketChannel

/** The eubrowser bridge, spoken to over its real socket exactly as eubrowser speaks to it. */
class BridgeTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun waitFor(what: String, cond: () -> Boolean) {
        val until = System.currentTimeMillis() + 20_000
        while (!cond()) { check(System.currentTimeMillis() < until) { "timed out: $what" }; Thread.sleep(20) }
    }

    private lateinit var model: LockModel
    private lateinit var bridge: Bridge
    private var raised = 0

    private fun ask(req: JSONObject): JSONObject =
        SocketChannel.open(StandardProtocolFamily.UNIX).use { c ->
            c.connect(UnixDomainSocketAddress.of(bridge.socketPath))
            c.write(ByteBuffer.wrap((req.toString() + "\n").toByteArray()))
            val out = java.io.ByteArrayOutputStream(); val b = ByteBuffer.allocate(4096)
            while (true) { b.clear(); val n = c.read(b); if (n < 0) break; out.write(b.array(), 0, n) }
            JSONObject(out.toString(Charsets.UTF_8).trim())
        }

    private fun setUp(): String {
        val platform = DesktopPlatform(tmp.newFolder("config"), tmp.newFolder("data"))
        model = LockModel(platform, CoroutineScope(SupervisorJob() + Dispatchers.Default)).also { it.start() }
        waitFor("welcome") { model.screen == LockModel.Screen.Welcome }
        model.beginNew()
        val p = (model.screen as LockModel.Screen.NewPhrase).phrase
        model.establish(p, tmp.newFolder("Sync").path, "Sync")
        waitFor("quick") { model.screen is LockModel.Screen.Quick }
        model.enrolQuick(p, "computer pass".toCharArray())
        waitFor("open") { model.screen == LockModel.Screen.Open }
        model.save(null, EntryDraft(title = "Bank", user = "me", password = "bank-pw", urls = listOf("https://bank.example.com"))) {}
        model.save(null, EntryDraft(title = "Mail", user = "me@mail", password = "mail-pw", urls = listOf("mail.example.org"))) {}
        waitFor("saved") { model.vault.live.size == 2 }
        bridge = Bridge(model, tmp.newFolder("bridge"), File(tmp.newFolder("run"), "eulock/agent.sock").toPath(), raise = { raised++ })
        bridge.start()
        // Pair: eulock asks the person; here the "person" allows.
        Thread { waitFor("ask") { model.pairAsk != null }; model.pairAsk!!.answer.complete(true) }.start()
        assertEquals("off", ask(JSONObject().put("op", "pair").put("name", "eubrowser")).getString("error"))
        bridge.update { it.copy(enabled = true) }
        val token = ask(JSONObject().put("op", "pair").put("name", "eubrowser")).getString("token")
        assertEquals("eubrowser", bridge.settings.clients.single().name)
        return token
    }

    @Test fun pairsThenFillsOnlyForTheRightSite() {
        val token = setUp()
        fun req(op: String, url: String) = JSONObject().put("op", op).put("token", token).put("url", url)

        assertEquals("not-allowed", ask(JSONObject().put("op", "logins").put("url", "https://bank.example.com")).getString("error"))
        val status = ask(JSONObject().put("op", "status").put("token", token))
        assertTrue(status.getBoolean("paired")); assertFalse(status.getBoolean("locked"))

        val logins = ask(req("logins", "https://login.bank.example.com/signin")).getJSONArray("items")
        assertEquals(1, logins.length())
        assertEquals("Bank", logins.getJSONObject(0).getString("title"))
        assertFalse(logins.getJSONObject(0).has("password"))           // lists never carry secrets
        val id = logins.getJSONObject(0).getString("id")

        val secret = ask(req("secret", "https://bank.example.com").put("id", id))
        assertEquals("bank-pw", secret.getString("password"))
        // The same login asked for by another site: refused unless chosen knowingly.
        assertEquals("not-for-this-site", ask(req("secret", "https://bank.example.com.evil.net").put("id", id)).getString("error"))
        val knowingly = ask(req("secret", "https://new-bank.example.net").put("id", id).put("elsewhere", true).put("remember", true))
        assertEquals("bank-pw", knowingly.getString("password"))
        waitFor("remembered") { model.vault.entry(id)!!.current.urls.contains("https://new-bank.example.net") }

        val search = ask(req("search", "https://x.example").put("query", "mail")).getJSONArray("items")
        assertEquals("Mail", search.getJSONObject(0).getString("title"))
        assertFalse(search.getJSONObject(0).getBoolean("matches"))
    }

    @Test fun savesNewAndChangedLoginsAndWaitsForUnlock() {
        val token = setUp()
        fun req(op: String, url: String) = JSONObject().put("op", op).put("token", token).put("url", url)
        assertTrue(ask(req("check", "https://bank.example.com").put("user", "me").put("password", "bank-pw")).getBoolean("known"))
        assertEquals("Bank", ask(req("check", "https://bank.example.com").put("user", "me").put("password", "new")).getString("update"))
        assertTrue(ask(req("check", "https://shop.example.com").put("user", "a").put("password", "b")).getBoolean("new"))

        assertEquals("updated", ask(req("save", "https://bank.example.com").put("user", "me").put("password", "bank-pw-2")).getString("saved"))
        assertEquals("added", ask(req("save", "https://shop.example.com").put("user", "a").put("password", "b").put("title", "Shop")).getString("saved"))
        waitFor("three") { model.vault.live.size == 3 }
        assertEquals(listOf("bank-pw", "bank-pw-2"), model.vault.live.first { it.current.title == "Bank" }.versions.map { it.password })

        // Locked: nothing comes out; eulock comes forward; a save waits for the unlock.
        model.lock()
        waitFor("locked") { model.screen == LockModel.Screen.Locked }
        val before = raised
        assertTrue(ask(req("logins", "https://bank.example.com")).getBoolean("locked"))
        assertTrue(raised > before)
        assertTrue(model.attention!!.contains("bank.example.com"))
        assertTrue(ask(req("save", "https://later.example.com").put("user", "x").put("password", "y")).getBoolean("queued"))
        model.unlockQuick("computer pass".toCharArray())
        waitFor("saved after unlock") { model.vault.live.any { it.current.title == "later.example.com" } }
        assertEquals(null, model.attention)
    }

    @Test fun aRemovedBrowserIsRefused() {
        val token = setUp()
        bridge.update { it.copy(clients = emptyList()) }
        assertEquals("not-allowed", ask(JSONObject().put("op", "logins").put("token", token).put("url", "https://bank.example.com")).getString("error"))
    }

    @Test fun declinedPairingGivesNoToken() = runBlocking {
        val platform = DesktopPlatform(tmp.newFolder("c2"), tmp.newFolder("d2"))
        model = LockModel(platform, CoroutineScope(SupervisorJob() + Dispatchers.Default)).also { it.start() }
        bridge = Bridge(model, tmp.newFolder("b2"), File(tmp.newFolder("r2"), "eulock/agent.sock").toPath(), raise = {})
        bridge.update { it.copy(enabled = true) }
        bridge.start()
        Thread { waitFor("ask") { model.pairAsk != null }; model.pairAsk!!.answer.complete(false) }.start()
        val r = ask(JSONObject().put("op", "pair").put("name", "eubrowser"))
        assertEquals("declined", r.getString("error"))
        assertTrue(bridge.settings.clients.isEmpty())
    }
}
