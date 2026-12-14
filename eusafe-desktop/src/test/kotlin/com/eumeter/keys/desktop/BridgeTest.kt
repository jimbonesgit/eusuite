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
        model.begin(null)
        val p = (model.screen as LockModel.Screen.Start).phrase
        model.establish(p, tmp.newFolder("Sync").path, "Sync")
        waitFor("quick") { model.screen is LockModel.Screen.Quick }
        model.enrolQuick(p, "computer pass".toCharArray())
        waitFor("open") { model.screen == LockModel.Screen.Open }
        model.save(null, EntryDraft(title = "Bank", user = "me", password = "bank-pw", urls = listOf("https://bank.example.com"))) {}
        model.save(null, EntryDraft(title = "Mail", user = "me@mail", password = "mail-pw", urls = listOf("mail.example.org"))) {}
        waitFor("saved") { model.vault.live.size == 2 }
        bridge = Bridge(model, tmp.newFolder("bridge"), File(tmp.newFolder("run"), "eusafe/agent.sock").toPath(), raise = { raised++ })
        bridge.start()
        // Pair: eusafe asks the person; here the "person" allows.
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

        // Locked: nothing comes out; eusafe comes forward; a save waits for the unlock.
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

    // ---- suggested passwords (2026-12-14) ----------------------------------------

    private val shop = "https://shop.example.com/signup"

    @Test fun aSuggestionFollowsTheBoxAndIsHeldTheMomentItIsFilled() {
        val token = setUp()
        fun req(op: String, url: String = shop) = JSONObject().put("op", op).put("token", token).put("url", url)
        assertTrue(ask(JSONObject().put("op", "status").put("token", token)).getBoolean("suggest"))
        assertEquals("not-allowed", ask(JSONObject().put("op", "suggest").put("url", shop).put("make", true)).getString("error"))

        // nothing held yet; asked to make one, the box's maxlength shapes it
        assertFalse(ask(req("suggest")).has("held"))
        assertFalse(ask(req("suggest")).has("candidate"))
        val first = ask(req("suggest").put("make", true).put("max", 16).put("min", -1)).getJSONObject("candidate")
        assertEquals(16, first.getString("password").length)
        assertEquals(16, first.getInt("length")); assertEquals(16, first.getInt("max"))
        assertTrue(first.getString("note").contains("at most 16"))
        assertFalse(first.getBoolean("remembered"))
        // a suggestion is only a suggestion: nothing is in the vault until it is used
        assertEquals(2, model.vault.live.size)

        // filled: held at once, for that site, and never as a login
        assertEquals("not-for-this-site", ask(req("hold", "https://shop.example.com.evil.net").put("id", first.getString("id"))).getString("error"))
        assertEquals("no-such-suggestion", ask(req("hold").put("id", "made-up")).getString("error"))
        val held = ask(req("hold").put("id", first.getString("id")))
        assertTrue(held.toString(), held.getBoolean("ok"))
        val heldId = held.getJSONObject("held").getString("id")
        assertFalse(held.getJSONObject("held").has("password"))
        assertEquals(0, held.getJSONArray("logins").length())
        val entry = model.vault.entry(heldId)!!
        assertEquals("made", entry.current.kind)
        assertEquals(first.getString("password"), entry.current.password)
        assertEquals("shop.example.com", entry.current.title)
        assertEquals(0, ask(req("logins")).getJSONArray("items").length())               // held is not a login
        assertEquals(0, ask(req("search").put("query", "shop")).getJSONArray("items").length())
        assertEquals("no-such-login", ask(req("secret").put("id", heldId)).getString("error"))

        // the dropdown again: THAT password is there (said, not sent), and comes when asked for, for its site only
        val again = ask(req("suggest"))
        assertEquals(heldId, again.getJSONObject("held").getString("id"))
        assertFalse(again.toString().contains(first.getString("password")))
        assertFalse(again.has("candidate"))
        assertEquals(first.getString("password"), ask(req("held").put("id", heldId)).getString("password"))
        assertEquals("not-for-this-site", ask(req("held", "https://bank.example.com").put("id", heldId)).getString("error"))
        assertEquals("no-such-password", ask(req("held").put("id", model.vault.live.first { it.current.title == "Bank" }.uid)).getString("error"))

        // adjusted at the box (shorter, no symbols), made again, filled: it replaces the held one, whose earlier password stays
        val second = ask(req("suggest").put("make", true).put("max", 16).put("adjusted", true).put("length", 12).put("symbols", false)
            .put("upper", true).put("digits", true)).getJSONObject("candidate")
        assertEquals(12, second.getString("password").length)
        assertFalse(second.getBoolean("symbols"))
        assertTrue(second.getString("password").none { it in com.eumeter.keys.core.Generator.SYMBOLS })
        assertEquals(heldId, ask(req("hold").put("id", second.getString("id"))).getJSONObject("held").getString("id"))
        val now = model.vault.entry(heldId)!!
        assertEquals(second.getString("password"), now.current.password)
        assertEquals(listOf(first.getString("password")), com.eumeter.keys.core.Made.earlier(now).map { it.password })
        assertEquals(1, model.vault.made.size)
        assertEquals(1, ask(req("suggest")).getJSONObject("held").getInt("earlier"))

        // remembered for THIS site: the next suggestion here starts from it, elsewhere from the default
        val third = ask(req("suggest").put("make", true)).getJSONObject("candidate")
        assertTrue(third.getBoolean("remembered"))
        assertEquals(12, third.getInt("length")); assertFalse(third.getBoolean("symbols"))
        val other = ask(req("suggest", "https://other.example.org/join").put("make", true)).getJSONObject("candidate")
        assertEquals(20, other.getInt("length")); assertTrue(other.getBoolean("symbols")); assertFalse(other.getBoolean("remembered"))
        // the settings are in the vault, nowhere else
        assertFalse(File(tmp.root, "bridge/bridge.json").readText().contains("shop.example"))
        assertEquals(1, model.vault.live.count { it.current.kind == "site" })

        // passwordrules are read too
        val ruled = ask(req("suggest", "https://ruled.example.org").put("make", true)
            .put("rules", "required: lower; required: digit; maxlength: 10")).getJSONObject("candidate")
        assertEquals(10, ruled.getString("password").length)
        assertTrue(ruled.getString("password").all { it in com.eumeter.keys.core.Generator.LOWER || it in com.eumeter.keys.core.Generator.DIGITS })
        assertFalse(ruled.getJSONObject("free").getBoolean("symbols"))
    }

    @Test fun aHeldPasswordBecomesTheLoginAndNeverASecondOne() {
        val token = setUp()
        fun req(op: String, url: String = shop) = JSONObject().put("op", op).put("token", token).put("url", url)
        fun make(url: String = shop): Pair<String, String> {
            val c = ask(req("suggest", url).put("make", true)).getJSONObject("candidate")
            return ask(req("hold", url).put("id", c.getString("id"))).getJSONObject("held").getString("id") to c.getString("password")
        }
        // "Not now" at the box, then the sign-up goes through with a username: the held entry is the login
        val (heldId, pw) = make()
        val check = ask(req("check").put("user", "me").put("password", pw))
        assertTrue(check.getBoolean("new")); assertTrue(check.getBoolean("held"))
        assertEquals("added", ask(req("save").put("user", "me").put("password", pw).put("title", "shop.example.com")).getString("saved"))
        assertEquals(3, model.vault.live.size)
        assertEquals("login", model.vault.entry(heldId)!!.current.kind)
        assertEquals("me", model.vault.entry(heldId)!!.current.user)
        assertTrue(model.vault.made.isEmpty())
        assertTrue(ask(req("check").put("user", "me").put("password", pw)).getBoolean("known"))

        // yes at the box before the username is typed; the sign-in then gives the username, with no second entry
        val join = "https://join.example.net/new"
        val (h2, pw2) = make(join)
        assertEquals("added", ask(req("keep", join).put("id", h2).put("user", "")).getString("saved"))
        assertEquals("login", model.vault.entry(h2)!!.current.kind)
        assertTrue(ask(req("check", join).put("user", "ann").put("password", pw2)).getBoolean("complete"))
        assertEquals("updated", ask(req("save", join).put("user", "ann").put("password", pw2)).getString("saved"))
        assertEquals("ann", model.vault.entry(h2)!!.current.user)
        assertEquals(4, model.vault.live.size)

        // changing the bank's password with a suggestion: "Update" at the box; the old password stays in the login's history
        val bankUrl = "https://bank.example.com/change-password"
        val bank = model.vault.live.first { it.current.title == "Bank" }.uid
        val c = ask(req("suggest", bankUrl).put("make", true)).getJSONObject("candidate")
        val held = ask(req("hold", bankUrl).put("id", c.getString("id")))
        assertEquals(bank, held.getJSONArray("logins").getJSONObject(0).getString("id"))
        val h3 = held.getJSONObject("held").getString("id")
        // never into another site's login, never from another site
        assertEquals("no-such-password", ask(req("keep", bankUrl).put("id", h3).put("into", h2)).getString("error"))
        assertEquals("no-such-password", ask(req("keep", shop).put("id", h3)).getString("error"))
        assertEquals("updated", ask(req("keep", bankUrl).put("id", h3).put("into", bank)).getString("saved"))
        assertEquals(listOf("bank-pw", c.getString("password")), model.vault.entry(bank)!!.versions.map { it.password })
        assertTrue(model.vault.entry(h3)!!.deleted)                                       // put away, restorable
        assertTrue(model.vault.made.isEmpty())
        assertTrue(ask(req("check", bankUrl).put("user", "me").put("password", c.getString("password"))).getBoolean("known"))

        // the same without a yes at the box: the change form (no username box) is submitted
        val mailUrl = "https://mail.example.org/password"
        val (h4, pw4) = make(mailUrl)
        assertEquals("Mail", ask(req("check", mailUrl).put("user", "").put("password", pw4)).getString("update"))
        assertEquals("updated", ask(req("save", mailUrl).put("user", "").put("password", pw4)).getString("saved"))
        assertEquals(listOf("mail-pw", pw4), model.vault.live.first { it.current.title == "Mail" }.versions.map { it.password })
        assertTrue(model.vault.entry(h4)!!.deleted)
        assertEquals(4, model.vault.live.size)
    }

    @Test fun suggestionsNeedAnUnlockedEusafeAndTheirSwitch() {
        val token = setUp()
        fun req(op: String, url: String = shop) = JSONObject().put("op", op).put("token", token).put("url", url)
        val c = ask(req("suggest").put("make", true)).getJSONObject("candidate")
        val heldId = ask(req("hold").put("id", c.getString("id"))).getJSONObject("held").getString("id")
        val c2 = ask(req("suggest").put("make", true)).getJSONObject("candidate")

        bridge.update { it.copy(suggest = false) }
        assertFalse(ask(JSONObject().put("op", "status").put("token", token)).getBoolean("suggest"))
        assertEquals("suggest-off", ask(req("suggest").put("make", true)).getString("error"))
        // what is already held stays said and reachable with the switch off
        assertEquals(heldId, ask(req("suggest")).getJSONObject("held").getString("id"))
        assertEquals(c.getString("password"), ask(req("held").put("id", heldId)).getString("password"))
        bridge.update { it.copy(suggest = true) }

        model.lock()
        waitFor("locked") { model.screen == LockModel.Screen.Locked }
        assertTrue(ask(req("suggest").put("make", true)).getBoolean("locked"))
        assertFalse(ask(req("suggest").put("make", true)).has("candidate"))
        assertTrue(ask(req("held").put("id", heldId)).getBoolean("locked"))
        assertTrue(ask(req("hold").put("id", c2.getString("id"))).getBoolean("locked"))
        assertTrue(ask(req("keep").put("id", heldId)).getBoolean("locked"))
        model.unlockQuick("computer pass".toCharArray())
        waitFor("open") { model.screen == LockModel.Screen.Open && model.vault.made.size == 1 }
        // nothing was written while locked
        assertEquals(c.getString("password"), model.vault.entry(heldId)!!.current.password)
    }

    /** Only logins are filled: another kind with the site's address is never offered, nor is an archived login. */
    @Test fun otherKindsAndArchivedLoginsAreNeverOffered() {
        val token = setUp()
        fun req(op: String, url: String) = JSONObject().put("op", op).put("token", token).put("url", url)
        model.save(null, EntryDraft(kind = "server", title = "Bank server", user = "root", password = "server-pw", urls = listOf("https://bank.example.com"))) {}
        model.save(null, EntryDraft(kind = "card", title = "Bank card", urls = listOf("https://bank.example.com"))) {}
        waitFor("saved") { model.vault.kept.size == 4 }

        val logins = ask(req("logins", "https://bank.example.com")).getJSONArray("items")
        assertEquals(1, logins.length())
        assertEquals("Bank", logins.getJSONObject(0).getString("title"))
        val found = ask(req("search", "https://bank.example.com").put("query", "bank")).getJSONArray("items")
        assertEquals(listOf("Bank"), (0 until found.length()).map { found.getJSONObject(it).getString("title") })
        val server = model.vault.kept.first { it.current.kind == "server" }.uid
        assertTrue(ask(req("secret", "https://bank.example.com").put("id", server)).has("error"))

        val bank = logins.getJSONObject(0).getString("id")
        model.archive(bank, true)
        waitFor("archived") { model.vault.archived.any { it.uid == bank } }
        assertEquals(0, ask(req("logins", "https://bank.example.com")).getJSONArray("items").length())
        assertEquals(0, ask(req("search", "https://bank.example.com").put("query", "bank")).getJSONArray("items").length())
        val refused = ask(req("secret", "https://bank.example.com").put("id", bank))
        assertTrue(refused.has("error")); assertFalse(refused.has("password"))

        model.archive(bank, false)
        waitFor("back") { model.vault.logins.any { it.uid == bank } }
        assertEquals("bank-pw", ask(req("secret", "https://bank.example.com").put("id", bank)).getString("password"))
    }

    @Test fun aRemovedBrowserIsRefused() {
        val token = setUp()
        bridge.update { it.copy(clients = emptyList()) }
        assertEquals("not-allowed", ask(JSONObject().put("op", "logins").put("token", token).put("url", "https://bank.example.com")).getString("error"))
    }

    @Test fun declinedPairingGivesNoToken() = runBlocking {
        val platform = DesktopPlatform(tmp.newFolder("c2"), tmp.newFolder("d2"))
        model = LockModel(platform, CoroutineScope(SupervisorJob() + Dispatchers.Default)).also { it.start() }
        bridge = Bridge(model, tmp.newFolder("b2"), File(tmp.newFolder("r2"), "eusafe/agent.sock").toPath(), raise = {})
        bridge.update { it.copy(enabled = true) }
        bridge.start()
        Thread { waitFor("ask") { model.pairAsk != null }; model.pairAsk!!.answer.complete(false) }.start()
        val r = ask(JSONObject().put("op", "pair").put("name", "eubrowser"))
        assertEquals("declined", r.getString("error"))
        assertTrue(bridge.settings.clients.isEmpty())
    }
}
