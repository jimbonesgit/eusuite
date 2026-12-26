package com.eumeter.keys.desktop

import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.ui.LockModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.SocketChannel
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.util.Random
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * THE BRIDGE AGAINST WHAT IS NOT eubrowser (docs/EUSAFE.md §14.3): everything a program that can reach the
 * socket may send, over the real socket. Whatever it is, eusafe must not stop, hang, grow without bound or
 * write anything, and no answer may carry a secret, a title or a username unless the asker is a browser the
 * person allowed AND the site is the entry's own.
 */
class BridgeHostileTest {
    @get:Rule val tmp = TemporaryFolder()

    private lateinit var model: LockModel
    /** The entries' own names, for the looks through an answer for a secret ([withoutIds]). */
    private val ids = SeenIds { model.vault.entries.map { it.uid } }
    private lateinit var bridge: Bridge
    private lateinit var sync: File
    private lateinit var data: File
    private lateinit var config: File
    private var raised = 0
    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "hostile").apply { isDaemon = true } }

    @After fun stop() { runCatching { bridge.stop() }; pool.shutdownNow(); Bridge.clock = System::currentTimeMillis }

    private fun waitFor(what: String, ms: Long = 20_000, cond: () -> Boolean) {
        val until = System.currentTimeMillis() + ms
        while (!cond()) { check(System.currentTimeMillis() < until) { stuck("timed out: $what") }; Thread.sleep(10) }
    }

    /** What the socket answers to [bytes] (then end of sending when [end]); null when nothing came within [ms]. "" = closed without a word. */
    private fun raw(bytes: ByteArray, end: Boolean = true, ms: Long = 5_000): String? {
        val c = SocketChannel.open(StandardProtocolFamily.UNIX)
        val f = pool.submit(Callable {
            c.connect(UnixDomainSocketAddress.of(bridge.socketPath))
            runCatching { val b = ByteBuffer.wrap(bytes); while (b.hasRemaining()) c.write(b); if (end) c.shutdownOutput() }
            val out = java.io.ByteArrayOutputStream(); val b = ByteBuffer.allocate(8192)
            runCatching { while (true) { b.clear(); val n = c.read(b); if (n < 0) break; out.write(b.array(), 0, n) } }
            out.toString(Charsets.UTF_8)
        })
        return try { f.get(ms, TimeUnit.MILLISECONDS) } catch (_: java.util.concurrent.TimeoutException) { null } finally { runCatching { c.close() } }
    }

    private fun ask(req: JSONObject): JSONObject = JSONObject(raw((req.toString() + "\n").toByteArray())!!.trim())

    private val secrets = listOf("bank-pw", "mail-pw", "GEZDGNBVGY3TQOJQ")
    private val names = listOf("Bank", "Mail", "me@mail", "bank-user")

    /** Set up, open, two logins, the bridge on and one browser allowed: its token. */
    private fun setUp(): String {
        config = tmp.newFolder("config"); data = tmp.newFolder("data"); sync = tmp.newFolder("Sync")
        model = LockModel(DesktopPlatform(config, data), CoroutineScope(SupervisorJob() + Dispatchers.Default)).also { it.start() }
        waitFor("welcome") { model.screen == LockModel.Screen.Welcome }
        model.begin(null)
        val p = (model.screen as LockModel.Screen.Start).phrase
        model.establish(p, sync.path, "Sync")
        waitFor("quick") { model.screen is LockModel.Screen.Quick }
        model.skipQuick(p)
        model.save(null, EntryDraft(title = "Bank", user = "bank-user", password = "bank-pw", urls = listOf("https://bank.example.com"), totp = "GEZDGNBVGY3TQOJQ")) {}
        model.save(null, EntryDraft(title = "Mail", user = "me@mail", password = "mail-pw", urls = listOf("mail.example.org"))) {}
        waitFor("saved") { model.vault.live.size == 2 }
        bridge = Bridge(model, config, File(tmp.newFolder("run"), "eusafe/agent.sock").toPath(), raise = { raised++ })
        bridge.start()
        bridge.trusted()        // (what is kept is looked at first, as the running program does at every unlock)
        bridge.update { it.copy(enabled = true) }
        Thread { waitFor("ask") { model.pairAsk != null }; model.pairAsk!!.answer.complete(true) }.start()
        val token = ask(JSONObject().put("op", "pair").put("name", "eubrowser")).getString("token")
        // (eusafe's own writing of the yes is sealed and counted in the vault a moment later, off the asker's thread:
        // waited for, so that what a test then calls "written by a request" is not this)
        waitFor("sealed") { JSONObject(File(config, "bridge.json").readText()).optString("seal").isNotEmpty() }
        kotlinx.coroutines.runBlocking { model.changeNow { } }
        return token
    }

    private fun tree(d: File) = d.walkTopDown().filter { it.isFile }.associate { it.relativeTo(d).path to it.readBytes().toList() }.toSortedMap()

    private fun assertNothingOfTheVault(what: String, answer: String?) {
        if (answer == null) return
        for (s in secrets + names) assertFalse("$what: the answer carries \"$s\": ${answer.take(300)}", answer.contains(s))
    }

    private val ops = listOf("logins", "search", "secret", "check", "save", "suggest", "hold", "held", "keep", "forms", "form", "formCheck", "formSave", "breachWork", "breachAnswer", "passkeys", "passkeyGet", "passkeyCreate", "unknown", "")

    @Test fun aProgramThePersonNeverAllowedGetsNothing() {
        val token = setUp()
        val id = model.vault.live.first { it.current.title == "Bank" }.uid
        val before = tree(sync) to tree(data)
        val hashOnDisk = JSONObject(File(config, "bridge.json").readText()).getJSONArray("clients").getJSONObject(0).getString("tokenHash")
        val wrong = listOf<Any?>(null, "", "0".repeat(64), token.dropLast(1), token + "0", token.uppercase(), token.reversed(), " $token", hashOnDisk,
            token.dropLast(1) + (if (token.last() == '0') '1' else '0'), 12345, true, JSONObject().put("token", token), JSONArray().put(token), "null")
        var asked = 0
        for (t in wrong) for (op in ops) {
            val req = JSONObject().put("op", op).put("url", "https://bank.example.com").put("id", id).put("query", "").put("elsewhere", true)
                .put("user", "bank-user").put("password", "bank-pw").put("make", true).put("title", "X")
                .put("kind", "card").put("top", "https://bank.example.com").put("fields", JSONArray(com.eumeter.keys.core.Forms.CARD_NAMES + com.eumeter.keys.core.Forms.IDENTITY_NAMES))
                .put("values", JSONObject().put("cc-number", "4111111111111111").put("cc-exp", "04/31"))
            if (t != null) req.put("token", t)
            val a = raw((req.toString() + "\n").toByteArray())
            assertTrue("token $t, op \"$op\": refused as not allowed: $a", a != null && JSONObject(a.trim()).let { !it.getBoolean("ok") && it.getString("error") == "not-allowed" })
            assertNothingOfTheVault("token $t, op \"$op\"", a)
            asked++
        }
        // what an unallowed program does learn: that eusafe runs, whether filling is on, whether it is locked
        val status = ask(JSONObject().put("op", "status"))
        // ("door" and "needs": which eubrowser this eusafe can work with, a number each and the same on every computer; 2026-12-26)
        assertEquals(setOf("ok", "enabled", "locked", "paired", "offerSave", "inline", "suggest", "forms", "door", "needs"), status.keySet())
        assertFalse(status.getBoolean("paired"))
        // switched off: not even that it is locked matters; nothing but "off", to the allowed browser too
        assertEquals("nothing was written by any of it ($asked requests)", before, tree(sync) to tree(data))
        // (the person's own switch is a writing of eusafe's: sealed and counted in the vault, 2026-12-25; looked at apart)
        bridge.update { it.copy(enabled = false) }
        waitFor("sealed") { JSONObject(File(config, "bridge.json").readText()).let { it.optString("seal").isNotEmpty() && !it.optBoolean("enabled") } }
        kotlinx.coroutines.runBlocking { model.changeNow { } }
        val off = tree(sync) to tree(data)
        for (op in ops) assertEquals("off", ask(JSONObject().put("op", op).put("token", token).put("url", "https://bank.example.com").put("id", id)).getString("error"))
        assertFalse("a switched-off bridge calls nobody allowed", ask(JSONObject().put("op", "status").put("token", token)).getBoolean("paired"))
        assertEquals("and nothing by what was asked of a switched-off bridge", off, tree(sync) to tree(data))
        assertEquals("…and nobody was added", 1, bridge.settings.clients.size)
    }

    /** Switched off, one question may still be asked: to be connected. A no changes nothing and is not asked again at once; a yes allows that one browser. */
    @Test fun whileOffOnlyTheOneQuestionComesAndANoStands() {
        val token = setUp()
        bridge.update { BridgeSettings() }
        val before = raised
        Thread { waitFor("ask") { model.pairAsk != null }; assertTrue("the question says that it switches the filling on", model.pairAsk!!.switchesOn); model.pairAsk!!.answer.complete(false) }.start()
        assertEquals("declined", ask(JSONObject().put("op", "pair").put("name", "eubrowser")).getString("error"))
        assertEquals(before + 1, raised)
        repeat(20) { assertEquals("declined", ask(JSONObject().put("op", "pair").put("name", "eubrowser")).getString("error")) }
        assertEquals("a no stands: no window comes forward for each try", before + 1, raised)
        assertEquals(BridgeSettings(), bridge.settings)
        // switched off by the person with a browser still in the list: its token alone switches nothing back on
        bridge.againMs = 0
        bridge.update { it.copy(enabled = true) }
        Thread { waitFor("ask") { model.pairAsk != null }; model.pairAsk!!.answer.complete(true) }.start()
        val t = ask(JSONObject().put("op", "pair").put("name", "eubrowser")).getString("token")
        bridge.update { it.copy(enabled = false) }
        bridge.pairMs = 200
        assertEquals("declined", ask(JSONObject().put("op", "pair").put("name", "eubrowser").put("token", t)).getString("error"))
        assertFalse(bridge.settings.enabled)
        bridge.pairMs = 120_000
        Thread { waitFor("ask") { model.pairAsk != null }; model.pairAsk!!.answer.complete(true) }.start()
        assertTrue(ask(JSONObject().put("op", "pair").put("name", "eubrowser").put("token", t)).getBoolean("ok"))
        assertTrue(bridge.settings.enabled); assertEquals("one browser, one line", 1, bridge.settings.clients.size)
        assertEquals("not-allowed", ask(JSONObject().put("op", "logins").put("token", token).put("url", "https://bank.example.com")).getString("error"))
    }

    @Test fun whatIsNoRequestAtAllNeverStopsOrHangsIt() {
        val token = setUp()
        val before = tree(sync) to tree(data)
        val r = Random(20261214)
        val good = JSONObject().put("op", "logins").put("token", token).put("url", "https://bank.example.com").toString()
        val frames = ArrayList<ByteArray>()
        for (t in listOf("", "\n", "\n\n\n", " ", "{", "}", "[]", "null", "true", "0", "\"op\"", "{\"op\":", "{\"op\":\"logins\"", "{\"op\":[\"logins\"]}", "{\"op\":{\"op\":\"logins\"}}",
            "{\"op\":null,\"token\":null}", "{\"op\":\"secret\",\"token\":{}}", "{\"op\":\"secret\",\"id\":[],\"url\":{},\"token\":\"$token\"}", "{\"op\":\"save\",\"token\":\"$token\",\"url\":17,\"password\":{}}",
            "{\"op\":\"suggest\",\"token\":\"$token\",\"url\":\"https://bank.example.com\",\"make\":true,\"max\":\"x\",\"min\":-5,\"rules\":17,\"length\":1e99,\"adjusted\":true}",
            "{\"op\":\"suggest\",\"token\":\"$token\",\"url\":\"https://bank.example.com\",\"make\":true,\"max\":2147483647,\"min\":2147483647,\"length\":2147483647,\"adjusted\":true}",
            "{\"op\":\"suggest\",\"token\":\"$token\",\"url\":\"https://bank.example.com\",\"make\":true,\"rules\":\"${"required: [".repeat(2000)}\"}",
            "{\"op\":\"logins\",\"token\":\"$token\",\"url\":\"${"a.".repeat(20_000)}com\"}", "{\"op\":\"search\",\"token\":\"$token\",\"query\":\"${"\\u0000".repeat(5000)}\"}",
            "[".repeat(60_000), "{\"a\":".repeat(10_000) + "1" + "}".repeat(10_000), "{\"op\":\"logins\",\"op\":\"secret\"}", "\u0000\u0000\u0000\u0000", "GET / HTTP/1.1\r\nHost: x\r\n\r\n",
            good.dropLast(1), good.replace("logins", "LOGINS"), "\uFEFF$good", good + good)) frames += (t + "\n").toByteArray()
        repeat(300) { frames += ByteArray(r.nextInt(3000)).also { b -> r.nextBytes(b) } }                                   // noise
        repeat(300) { val b = good.toByteArray(); b[r.nextInt(b.size)] = r.nextInt(256).toByte(); frames += b + '\n'.code.toByte() }   // one byte off
        frames += ByteArray(Bridge.MAX_REQUEST + 1) { 'a'.code.toByte() } + '\n'.code.toByte()                              // one over the longest
        frames += ByteArray(4 * 1024 * 1024) { '['.code.toByte() }                                                          // megabytes, no end
        val t0 = System.currentTimeMillis()
        for ((i, f) in frames.withIndex()) {
            val a = raw(f)
            assertTrue("frame $i (${f.size} bytes) was answered or closed, not left hanging", a != null)
            if (a!!.isNotBlank()) {
                val o = runCatching { JSONObject(a.trim()) }.getOrNull()
                assertTrue("frame $i: the answer is one JSON line: ${a.take(200)}", o != null && o.has("ok"))
            }
            // a damaged request is never answered with more than the whole one would get: names for this site, no secret
            for (s in secrets) assertFalse("frame $i: a secret in the answer", a.contains(s))
        }
        assertEquals("too-long", JSONObject(raw(ByteArray(Bridge.MAX_REQUEST + 1) { 'a'.code.toByte() } + '\n'.code.toByte())!!.trim()).getString("error"))
        assertTrue("all of it within bounds (${System.currentTimeMillis() - t0} ms for ${frames.size} frames)", System.currentTimeMillis() - t0 < 60_000)
        // and it still answers, as before (the frames were more listings than a minute allows: a little later)
        Bridge.clock = { System.currentTimeMillis() + 2 * Bridge.HOUR_MS }
        assertEquals("Bank", ask(JSONObject(good)).getJSONArray("items").getJSONObject(0).getString("title"))
        assertEquals("nothing was written by any of it", before, tree(sync) to tree(data))
    }

    @Test fun connectionsThatSayNothingOrHalfAreClosedAndNeverCrowdOutTheBrowser() {
        val token = setUp()
        bridge.requestMs = 400
        val good = JSONObject().put("op", "logins").put("token", token).put("url", "https://bank.example.com")
        // half a request, then silence: closed by eusafe, not kept
        val t0 = System.currentTimeMillis()
        val half = raw(good.toString().take(20).toByteArray(), end = false, ms = 5_000)
        assertTrue("a half request is closed (${System.currentTimeMillis() - t0} ms): $half", half != null && System.currentTimeMillis() - t0 in 300..3_000)
        assertNothingOfTheVault("a half request", half)
        // a request dripped a byte at a time, slower than it may take: closed the same
        val drip = SocketChannel.open(StandardProtocolFamily.UNIX).also { it.connect(UnixDomainSocketAddress.of(bridge.socketPath)) }
        val sent = runCatching { for (b in good.toString().toByteArray()) { drip.write(ByteBuffer.wrap(byteArrayOf(b))); Thread.sleep(40) }; drip.write(ByteBuffer.wrap("\n".toByteArray()))
            val bb = ByteBuffer.allocate(4096); val n = drip.read(bb); if (n > 0) String(bb.array(), 0, n) else "" }
        assertTrue("a request that takes longer than it may is not answered: $sent", sent.isFailure || !sent.getOrThrow().contains("Bank"))
        drip.close()

        // hundreds of connections opened and left open: the browser is still answered at once
        val idle = (1..400).mapNotNull { runCatching { SocketChannel.open(StandardProtocolFamily.UNIX).also { it.connect(UnixDomainSocketAddress.of(bridge.socketPath)) } }.getOrNull() }
        assertTrue("they were opened (${idle.size})", idle.size >= 300)
        Thread.sleep(100)
        val threads = Thread.getAllStackTraces().keys.count { it.name == "eusafe-bridge-client" }
        assertTrue("no more threads than the bound ($threads)", threads <= Bridge.MAX_CONNECTIONS)
        waitFor("the idle ones to be closed and the browser answered", 6_000) {
            runCatching { raw((good.toString() + "\n").toByteArray(), ms = 1_500)?.contains("Bank") == true }.getOrDefault(false)
        }
        waitFor("no threads left waiting", 5_000) { Thread.getAllStackTraces().keys.none { it.name == "eusafe-bridge-client" } }
        idle.forEach { runCatching { it.close() } }
        // an answer nobody reads does not hold a thread either
        val deaf = (1..40).map { SocketChannel.open(StandardProtocolFamily.UNIX).also { c -> c.connect(UnixDomainSocketAddress.of(bridge.socketPath)); c.write(ByteBuffer.wrap((good.toString() + "\n").toByteArray())) } }
        waitFor("answered and gone", 5_000) { Thread.getAllStackTraces().keys.none { it.name == "eusafe-bridge-client" } }
        deaf.forEach { it.close() }
        assertEquals("Bank", ask(good).getJSONArray("items").getJSONObject(0).getString("title"))
    }

    @Test fun anAllowedBrowserGetsASecretOnlyForTheEntrysOwnSite() {
        val token = setUp()
        val id = model.vault.live.first { it.current.title == "Bank" }.uid
        fun req(op: String, url: Any?) = JSONObject().put("op", op).put("token", token).put("url", url).put("id", id)
        assertEquals("bank-pw", ask(req("secret", "https://bank.example.com/login")).getString("password"))
        val elsewhere = listOf(
            "https://bank.example.com.evil.net", "https://bank.example.com@evil.net", "https://bank.example.com:pw@evil.net/", "https://evil.net\\@bank.example.com",
            "https://evil.net/?next=https://bank.example.com", "evil.net/https://bank.example.com", "evil.net?https://bank.example.com", "https://evil.net#@bank.example.com",
            "data:text/html,https://bank.example.com/", "javascript://bank.example.com/%0aalert(1)", "blob:https://bank.example.com/1", "view-source:https://bank.example.com",
            "https://bank.example.co", "https://bank.example.comm", "https://xbank.example.com", "https://bank-example.com", "https://bank.examp1e.com", "https://bаnk.example.com",
            "https://bank.example.com\u3002evil.net", "https://bank.example.com%2eevil.net", "https://bank.example.com\u0000.evil.net", "https://other.example.com", "https://example.org",
            "https://com", "http://localhost", "https://[::1]", "about:blank", "", " ", 17, JSONObject.NULL, JSONObject(), JSONArray(),
        )
        for (u in elsewhere) {
            val a = raw((req("secret", u).toString() + "\n").toByteArray())!!
            assertEquals("asked from \"$u\": refused", "not-for-this-site", JSONObject(a.trim()).optString("error"))
            for (s in secrets) assertFalse("asked from \"$u\": no secret", a.contains(s))
            val l = raw((req("logins", u).toString() + "\n").toByteArray())!!
            assertFalse("\"$u\" is offered no login of the bank's: $l", l.contains("Bank") || l.contains("bank-user"))
            val h = raw((req("held", u).toString() + "\n").toByteArray())!!
            for (s in secrets) assertFalse(h.contains(s))
        }
        assertEquals("…and the entry was given no new address by any of it", listOf("https://bank.example.com"), model.vault.entry(id)!!.current.urls)
        // other entries' ids, deleted and unknown ones
        assertEquals("no-such-login", ask(req("secret", "https://bank.example.com").put("id", "nope")).getString("error"))
        assertEquals("no-such-login", ask(req("secret", "https://bank.example.com").put("id", "")).getString("error"))
        val mail = model.vault.live.first { it.current.title == "Mail" }.uid
        assertEquals("another entry's id, from the bank's page", "not-for-this-site", ask(req("secret", "https://bank.example.com").put("id", mail)).getString("error"))
        // lists never carry a secret, whatever is asked
        for (q in listOf("", "bank", "pw", "bank-pw", "GEZ")) {
            val a = raw((req("search", "https://bank.example.com").put("query", q).toString() + "\n").toByteArray())!!
            for (s in secrets) assertFalse("a search for \"$q\"", a.contains(s))
        }
        assertEquals("a search does not find by what is secret", 0, ask(req("search", "https://x.example").put("query", "bank-pw")).getJSONArray("items").length())

        // THE RULE'S LIMITS, as they are (docs/EUSAFE_FORMAT.md): the site above the entry's own, any port
        for (u in listOf("https://example.com", "https://bank.example.com:8443", "https://login.bank.example.com"))
            assertEquals("limit: \"$u\" is taken for the bank's site", "bank-pw", ask(req("secret", u)).optString("password"))
        // a login saved for https is not the http page's (2026-12-15, docs/EUSAFE.md §14.12; a limit until then)
        assertEquals("not-for-this-site", ask(req("secret", "http://bank.example.com")).optString("error"))
        assertEquals(0, ask(req("logins", "http://bank.example.com")).getJSONArray("items").length())

        // locked: nothing, for the right site and the allowed browser too
        model.lock(); waitFor("locked") { model.openState() == null }
        for (op in ops) {
            val a = raw((req(op, "https://bank.example.com").put("query", "").put("user", "bank-user").put("password", "x").put("elsewhere", true).toString() + "\n").toByteArray())
            assertNothingOfTheVault("locked, op \"$op\"", a)
        }
    }

    /**
     * IDENTITIES AND CARDS (docs/EUSAFE.md §14.7) belong to no site, so the site rule cannot guard them. What must
     * hold instead, whatever is sent: a program the person never allowed gets nothing; a list never carries a value;
     * a card's number and code leave only for an https frame in an https page; only an identity or a card is ever
     * handed out or written to by these requests; and nothing a request says can write anything but one entry of
     * the kind it names.
     */
    @Test fun identitiesAndCardsAgainstWhatIsNotEubrowser() {
        val token = setUp()
        fun f(name: String, value: String, hidden: Boolean = false) = com.eumeter.keys.core.EntryVersion.Field(name, value, hidden)
        model.save(null, EntryDraft(kind = "identity", title = "Anna", fields = listOf(f("First names", "Anna"), f("Last name", "Dykeworth"), f("Address line 1", "12 Longlane"),
            f("City", "Exampleton"), f("Postcode", "EX1 2MP"), f("Phone", "+353 1 555 0100"), f("Email", "anna@secret.example")))) {}
        model.save(null, EntryDraft(kind = "card", title = "Card", fields = listOf(f("Cardholder", "Anna Dykeworth"), f("Card number", "4111111111111111", true), f("Expires", "04/31"),
            f("Security code", "737", true), f("PIN", "9731", true)))) {}
        waitFor("saved") { model.vault.kept.size == 4 }
        val card = model.vault.kept.first { it.current.kind == "card" }.uid
        val anna = model.vault.kept.first { it.current.kind == "identity" }.uid
        val bank = model.vault.kept.first { it.current.title == "Bank" }.uid
        val cardSecrets = listOf("4111111111111111", "4111 1111", "737", "9731")
        val personal = listOf("Dykeworth", "Longlane", "EX1 2MP", "555 0100", "anna@secret.example")
        val shop = "https://shop.example.com/pay"
        val allNames = JSONArray(com.eumeter.keys.core.Forms.CARD_NAMES + com.eumeter.keys.core.Forms.IDENTITY_NAMES)
        fun req(op: String, url: Any? = shop, top: Any? = url) = JSONObject().put("op", op).put("token", token).put("url", url).put("top", top)
        val before = tree(sync) to tree(data)

        // never allowed: nothing, for every one of the requests
        for (t in listOf<Any?>(null, "", token.dropLast(1), token.uppercase(), 7)) for (op in listOf("forms", "form", "formCheck", "formSave")) for (id in listOf(card, anna)) {
            val r = req(op).put("id", id).put("fields", allNames).put("kind", "card").put("values", JSONObject().put("cc-number", "4111111111111111"))
            if (t == null) r.remove("token") else r.put("token", t)
            val a = raw((r.toString() + "\n").toByteArray())!!
            assertEquals("not-allowed", JSONObject(a.trim()).optString("error"))
            for (s in cardSecrets + personal + secrets) assertFalse("unallowed \"$op\": \"$s\"", a.withoutIds(ids.all()).contains(s))
        }

        // a list never carries a value, whatever it is asked with
        for (kinds in listOf<Any?>(null, JSONArray(), JSONArray().put("card").put("identity"), "card", 7, JSONArray().put(JSONObject()), JSONArray(List(5000) { "card" }))) {
            val a = raw((req("forms").put("kinds", kinds).put("fields", allNames).put("id", card).toString() + "\n").toByteArray())!!
            for (s in cardSecrets + personal + secrets) assertFalse("a list with kinds $kinds carries \"$s\": ${a.take(300)}", a.withoutIds(ids.all()).contains(s))
            assertTrue(JSONObject(a.trim()).getBoolean("ok"))
        }

        // the card's number and code: only an https frame in an https page, however the addresses are dressed
        val notHttps = listOf<Any?>("http://shop.example.com/pay", "HTTP://shop.example.com", "ftp://shop.example.com", "shop.example.com", "//shop.example.com", "https:shop.example.com",
            "https:/shop.example.com", " https://shop.example.com", "data:text/html,https://shop.example.com", "javascript:https://shop.example.com", "blob:https://shop.example.com/1",
            "view-source:https://shop.example.com", "about:blank", "file:///home/x/https://shop.example.com", "https://", "https:///pay", "https://localhost", "", 17, JSONObject.NULL,
            JSONObject().put("https", true), JSONArray().put(shop), "wss://shop.example.com", "http://https://shop.example.com", "https\u0000://shop.example.com")
        for (u in notHttps) for ((url, top) in listOf(u to u, u to shop, shop to u)) {
            val a = raw((req("form", url, top).put("id", card).put("fields", allNames).toString() + "\n").toByteArray())!!
            assertEquals("frame $url in page $top", "not-https", JSONObject(a.trim()).optString("error"))
            for (s in cardSecrets) assertFalse("frame $url in page $top: \"$s\"", a.withoutIds(ids.all()).contains(s))
            val l = raw((req("forms", url, top).toString() + "\n").toByteArray())!!
            assertFalse("frame $url in page $top lists no card", l.contains("\"card\"") || l.withoutIds(ids.all()).contains("1111"))
        }
        Thread { waitFor("eusafe's own question") { model.fillAsk != null }; model.fillAsk!!.answer.complete(true) }.start()
        assertEquals("…and for https in https it does", "4111111111111111", ask(req("form").put("id", card).put("fields", allNames)).getJSONObject("values").getJSONObject("cc-number").getString("v"))
        // the PIN is no form field: it never leaves by this door, and neither does anything of another kind
        for (id in listOf(card, anna)) {
            val a = raw((req("form").put("id", id).put("fields", JSONArray(listOf("PIN", "pin", "Security code", "password", "notes", "cc-pin") + List(3000) { "x$it" })).toString() + "\n").toByteArray())!!
            assertEquals(0, JSONObject(a.trim()).getJSONObject("values").length())
        }
        assertFalse(ask(req("form").put("id", card).put("fields", allNames)).toString().withoutIds(ids.all()).contains("9731"))
        for (id in listOf<Any?>(bank, "", "nope", 7, JSONObject.NULL, JSONArray().put(card), "$card ", card.uppercase() + "x")) {
            val a = raw((req("form").put("id", id).put("fields", allNames).toString() + "\n").toByteArray())!!
            assertEquals("id $id", "no-such-entry", JSONObject(a.trim()).optString("error"))
            for (s in cardSecrets + personal + secrets) assertFalse(a.withoutIds(ids.all()).contains(s))
        }
        // fields that are no list of names
        for (fields in listOf<Any?>(null, "cc-number", 7, JSONObject().put("cc-number", true), JSONArray().put(JSONArray().put("cc-number")), JSONArray().put(7).put(JSONObject.NULL))) {
            val a = ask(req("form").put("id", card).put("fields", fields))
            assertEquals("fields $fields", 0, a.getJSONObject("values").length())
        }
        assertEquals("none of that wrote anything", before, tree(sync) to tree(data))

        // a check answers with a title, field names and (§14.13) what the entry holds in those that differ, never a hidden one; what is no form is nothing
        val check = raw((req("formCheck").put("kind", "card").put("values", JSONObject().put("cc-number", "4111111111111111").put("cc-exp", "05/33")).toString() + "\n").toByteArray())!!
        assertEquals("Card", JSONObject(check.trim()).getString("update"))
        for (s in cardSecrets) assertFalse(check.withoutIds(ids.all()).contains(s))
        assertEquals(setOf("Expires"), JSONObject(check.trim()).getJSONObject("was").keySet())
        val r = Random(20261215)
        val odd = listOf<Any?>(null, "", "x", 7, true, JSONObject.NULL, JSONArray(), JSONArray().put("4111111111111111"), JSONObject(), JSONObject().put("cc-number", 4111111111111111L),
            JSONObject().put("cc-number", JSONObject().put("v", "4111111111111111")), JSONObject().put("cc-number", JSONArray().put("4111111111111111")),
            JSONObject().put("cc-number", "4111111111111111".repeat(500)), JSONObject().put("cc-number", "4".repeat(50_000)), JSONObject().put("Card number", "4111111111111111"),
            JSONObject().put("cc-number", "4111111111111112"), JSONObject().put("cc-number", "４１１１１１１１１１１１１１１１"), JSONObject().put("name", "\u0000").put("street-address", "\n\n\n"),
            JSONObject(List(3000) { "k$it" to "v" }.toMap()), JSONObject().put("name", "A B").put("postal-code", "1"), JSONObject().put("cc-exp", "04/31").put("cc-csc", "737"))
        for (kind in listOf<Any?>("card", "identity", "login", "note", "", null, 7, "CARD", "card ", JSONArray().put("card"))) for (values in odd) for (op in listOf("formCheck", "formSave")) {
            val a = raw((req(op).put("kind", kind).put("values", values).put("into", if (r.nextBoolean()) bank else "").put("fresh", r.nextBoolean()).put("code", r.nextBoolean()).toString() + "\n").toByteArray())
            assertTrue("$op $kind $values was answered", a != null && JSONObject(a.trim()).has("ok"))
            for (s in cardSecrets + personal + secrets) assertFalse("$op $kind: \"$s\"", a!!.withoutIds(ids.all()).contains(s))
        }
        assertEquals("none of that wrote anything either", before, tree(sync) to tree(data))

        // "into" can only be a kept entry of the kind named: a login is never written to through this door
        val real = JSONObject().put("cc-number", "5555555555554444").put("cc-exp", "01/30").put("cc-name", "X")
        for (into in listOf(bank, anna, "nope")) assertEquals("into $into", "nothing", ask(req("formSave").put("kind", "card").put("values", real).put("into", into)).getString("saved"))
        assertEquals("bank-pw", model.vault.entry(bank)!!.current.password); assertEquals("card kind untouched", "identity", model.vault.entry(anna)!!.current.kind)
        assertEquals("none of that wrote anything either", before, tree(sync) to tree(data))
        // a real yes writes ONE entry of that kind, with nothing but the kind's own fields in it
        assertEquals("added", ask(req("formSave").put("kind", "card").put("values", real.put("title", "evil").put("password", "evil").put("urls", "https://bank.example.com").put("Notes", "evil"))).getString("saved"))
        val made = model.vault.kept.single { it.current.field("Card number") == "5555555555554444" }.current
        assertEquals("card", made.kind); assertEquals("", made.password); assertEquals(emptyList<String>(), made.urls); assertEquals("", made.notes)
        assertEquals(setOf("Cardholder", "Card number", "Expires"), made.fields.map { it.name }.toSet())
        assertEquals("…and the bank's login is still the only thing offered on the bank's page", 1, ask(req("logins", "https://bank.example.com")).getJSONArray("items").length())

        // locked: nothing of any of it, to the allowed browser too
        model.lock(); waitFor("locked") { model.openState() == null }
        for (op in listOf("forms", "form", "formCheck")) {
            val a = raw((req(op).put("id", card).put("fields", allNames).put("kind", "card").put("values", real).toString() + "\n").toByteArray())!!
            assertTrue(JSONObject(a.trim()).optBoolean("locked"))
            for (s in cardSecrets + personal + secrets + listOf("Card", "Anna")) assertFalse("locked \"$op\": \"$s\"", a.withoutIds(ids.all()).contains(s))
        }
    }

    /**
     * docs/EUSAFE.md §14.12, finding 5. Until 2026-12-15 an allowed browser that said "elsewhere" was believed and
     * handed any login. Now that word only makes eusafe ask, in its own window, naming the entry and the asking site.
     */
    @Test fun aLoginOfAnotherSiteIsGivenOnlyOnAYesInEusafesOwnWindow() {
        val token = setUp()
        bridge.fillMs = 700
        val id = model.vault.live.first { it.current.title == "Bank" }.uid
        fun bytes(url: String, elsewhere: Boolean = true) = (JSONObject().put("op", "secret").put("token", token).put("url", url).put("id", id)
            .also { if (elsewhere) it.put("elsewhere", true).put("remember", true) }.toString() + "\n").toByteArray()
        fun send(url: String) = pool.submit(Callable { raw(bytes(url), ms = 8_000) })
        fun urls() = model.vault.entry(id)!!.current.urls

        // nobody answers eusafe's window: nothing is given, and the question is put away
        var f = send("https://evil.net")
        waitFor("eusafe's own question") { model.fillAsk != null }
        val q = model.fillAsk!!
        assertEquals("Bank", q.title); assertEquals("bank-user", q.user); assertEquals("https://evil.net", q.site)
        assertEquals("what it is saved for is said", listOf("bank.example.com"), q.savedFor)
        assertTrue(q.elsewhere && !q.plain && !q.many && q.mayRemember)
        assertTrue("eusafe came forward to ask", raised > 0)
        // a second one meanwhile is told "busy" at once: it cannot put its own question over the one being read
        assertEquals("busy", JSONObject(raw(bytes("https://other.net"))!!.trim()).getString("error"))
        var a = f.get(10, TimeUnit.SECONDS)!!
        assertEquals("declined", JSONObject(a.trim()).getString("error"))
        for (s in secrets) assertFalse("unanswered: no secret", a.contains(s))
        assertNull(model.fillAsk)

        // the person says no
        f = send("https://evil.net"); waitFor("the question") { model.fillAsk != null }; model.fillAsk!!.answer.complete(false)
        a = f.get(10, TimeUnit.SECONDS)!!
        assertEquals("declined", JSONObject(a.trim()).getString("error")); for (s in secrets) assertFalse(a.contains(s))

        // yes: given. What the BROWSER said of "remember" is not read: the entry gets no new address
        f = send("https://evil.net"); waitFor("the question") { model.fillAsk != null }; model.fillAsk!!.answer.complete(true)
        assertEquals("bank-pw", JSONObject(f.get(10, TimeUnit.SECONDS)!!.trim()).getString("password"))
        assertEquals(listOf("https://bank.example.com"), urls())

        // yes, with the person's own tick in eusafe's window: remembered for that site, and from then on it is that site's
        f = send("https://elsewhere.example.net"); waitFor("the question") { model.fillAsk != null }; model.fillAsk!!.let { it.remember = true; it.answer.complete(true) }
        assertEquals("bank-pw", JSONObject(f.get(10, TimeUnit.SECONDS)!!.trim()).getString("password"))
        waitFor("remembered") { urls().contains("https://elsewhere.example.net") }
        assertEquals("bank-pw", ask(JSONObject().put("op", "secret").put("token", token).put("url", "https://elsewhere.example.net").put("id", id)).getString("password"))

        // saved for https, asked for on the http page: the same question, said as that; without "elsewhere" no question at all
        assertEquals("not-for-this-site", JSONObject(raw(bytes("http://bank.example.com", elsewhere = false))!!.trim()).getString("error"))
        assertNull(model.fillAsk)
        f = send("http://bank.example.com"); waitFor("the question") { model.fillAsk != null }
        assertTrue("said as the unprotected page of the same site", model.fillAsk!!.plain && model.fillAsk!!.site == "http://bank.example.com")
        model.fillAsk!!.answer.complete(false)
        assertEquals("declined", JSONObject(f.get(10, TimeUnit.SECONDS)!!.trim()).getString("error"))
    }

    /** docs/EUSAFE.md §14.12, finding 5: a search is bounded as what a person types, and so is how many logins go out in a short time. */
    @Test fun searchingAndReadingManyLoginsAreBounded() {
        val token = setUp()
        bridge.fillMs = 250
        val n = Bridge.MAX_RELEASED + 6
        for (i in 1..n) { model.save(null, EntryDraft(title = "Shop $i", user = "u$i", password = "shop-pw-$i", urls = listOf("https://shop$i.example.com"))) {}; waitFor("saved $i") { model.vault.live.size == 2 + i } }
        fun search(q: String) = ask(JSONObject().put("op", "search").put("token", token).put("url", "https://x.example").put("query", q))
        assertEquals("an empty question lists nothing", 0, search("").getJSONArray("items").length())
        assertEquals("nor does one letter", 0, search("s").getJSONArray("items").length())
        assertEquals("a few rows, never all", Bridge.MAX_SEARCH_ROWS, search("shop").getJSONArray("items").length())
        var slow = 0
        repeat(Bridge.MAX_SEARCHES + 5) { if (search("shop").optString("error") == "slow-down") slow++ }
        assertTrue("past ${Bridge.MAX_SEARCHES} a minute: \"slow-down\" ($slow)", slow >= 5)

        // a program that learned the names asks for each login from "its own site", one after the other
        var given = 0; var asked = 0
        for (i in 1..n) {
            val id = model.vault.live.first { it.current.title == "Shop $i" }.uid
            val a = raw((JSONObject().put("op", "secret").put("token", token).put("url", "https://shop$i.example.com").put("id", id).toString() + "\n").toByteArray())!!
            if (a.contains("shop-pw-$i")) given++ else { assertEquals("declined", JSONObject(a.trim()).getString("error")); asked++ }
        }
        assertEquals("so many go out unasked", Bridge.MAX_RELEASED, given)
        assertEquals("each further one was asked about in eusafe's window, and nobody said yes", n - Bridge.MAX_RELEASED, asked)
        // one that already went out goes out again without a question (filling the same login again is ordinary)
        val first = model.vault.live.first { it.current.title == "Shop 1" }.uid
        assertEquals("shop-pw-1", ask(JSONObject().put("op", "secret").put("token", token).put("url", "https://shop1.example.com").put("id", first)).getString("password"))
    }

    /** docs/EUSAFE.md §14.12, finding 5: the question to allow a browser shows which program is at the other end, as the kernel says it. */
    @Test fun theQuestionToAllowABrowserSaysWhichProgramIsAsking() {
        setUp()
        val f = pool.submit(Callable { raw((JSONObject().put("op", "pair").put("name", "eubrowser").toString() + "\n").toByteArray(), ms = 8_000) })
        waitFor("the question") { model.pairAsk != null }
        val q = model.pairAsk!!
        // (this test's own process is the one connected: its file is the Java it runs on)
        if (listOf("/usr/bin/ss", "/usr/sbin/ss", "/bin/ss", "/sbin/ss").any { File(it).canExecute() }) {
            assertNotNull("the program is named", q.program)
            assertTrue("by its process: ${q.program}", q.program!!.contains("(process ${ProcessHandle.current().pid()})"))
            assertTrue("and its file: ${q.program}", q.program!!.contains("java"))
        }
        q.answer.complete(false)
        assertEquals("declined", JSONObject(f.get(10, TimeUnit.SECONDS)!!.trim()).getString("error"))
    }

    @Test fun askingToBeAllowedCannotBeForcedFloodedOrDressedUp() {
        setUp()
        bridge.pairMs = 1_500
        val before = bridge.settings.clients.size
        // ten ask at once: the person is asked one question; the others are told "busy" at once
        val asks = (1..10).map { i -> pool.submit(Callable { raw((JSONObject().put("op", "pair").put("name", "browser $i").toString() + "\n").toByteArray(), ms = 6_000) }) }
        waitFor("the question") { model.pairAsk != null }
        val first = model.pairAsk
        Thread.sleep(300)
        assertTrue("the question on screen is still the first one", model.pairAsk === first)
        val answers = asks.map { it.get(8, TimeUnit.SECONDS)!!.trim() }.map { JSONObject(it) }
        assertEquals("nine were told it is busy, one waited and was not answered yes: $answers", 9, answers.count { it.optString("error") == "busy" })
        assertEquals(1, answers.count { it.optString("error") == "declined" })
        assertTrue(answers.none { it.has("token") })
        assertNull("the question is put away when its time is up", model.pairAsk)
        assertEquals("nobody was allowed", before, bridge.settings.clients.size)

        // said no: no token; a name made to look like something else is shown as letters only
        val no = pool.submit(Callable { raw((JSONObject().put("op", "pair").put("name", "eubrowser\n\nALLOW? [Yes] <b>x</b> \u202Eevil" + "x".repeat(500)).toString() + "\n").toByteArray(), ms = 6_000) })
        waitFor("the question") { model.pairAsk != null }
        val shown = model.pairAsk!!.name
        assertTrue("the name as shown: \"$shown\"", shown.length <= 60 && shown.all { it.isLetterOrDigit() || it in " .-_" })
        model.pairAsk!!.answer.complete(false)
        assertEquals("declined", JSONObject(no.get(8, TimeUnit.SECONDS)!!.trim()).getString("error"))
        assertEquals(before, bridge.settings.clients.size)
        // "show" brings eusafe forward and nothing else
        val r = raised
        assertEquals(setOf("ok"), ask(JSONObject().put("op", "show")).keySet())
        assertEquals(r + 1, raised)
    }

    @Test fun theSocketAndTheSettingsAreThisAccountsOnlyAndTheTokenIsNotKept() {
        val token = setUp()
        fun perms(f: File) = PosixFilePermissions.toString(Files.getPosixFilePermissions(f.toPath()))
        assertEquals("rw-------", perms(bridge.socketPath.toFile()))
        assertEquals("rwx------", perms(bridge.socketPath.parent.toFile()))
        val settings = File(config, "bridge.json")
        assertEquals("rw-------", perms(settings))
        assertFalse("the token itself is not on disk, only its hash", settings.readText().contains(token))
        assertEquals(64, token.length)
        // a folder for the socket that is open to others is closed before anything listens there
        val open = tmp.newFolder("open-run").also { File(it, "eusafe").mkdirs(); Files.setPosixFilePermissions(File(it, "eusafe").toPath(), PosixFilePermissions.fromString("rwxrwxrwx")) }
        val b2 = Bridge(model, tmp.newFolder("c2"), File(open, "eusafe/agent.sock").toPath(), raise = {})
        b2.start()
        assertEquals("rwx------", perms(File(open, "eusafe")))
        b2.stop()
        // a browser taken off the list is refused from then on
        bridge.update { it.copy(clients = emptyList()) }
        assertEquals("not-allowed", ask(JSONObject().put("op", "logins").put("token", token).put("url", "https://bank.example.com")).getString("error"))
    }
}
