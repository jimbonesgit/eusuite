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
    private lateinit var bridge: Bridge
    private lateinit var sync: File
    private lateinit var data: File
    private lateinit var config: File
    private var raised = 0
    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "hostile").apply { isDaemon = true } }

    @After fun stop() { runCatching { bridge.stop() }; pool.shutdownNow() }

    private fun waitFor(what: String, ms: Long = 20_000, cond: () -> Boolean) {
        val until = System.currentTimeMillis() + ms
        while (!cond()) { check(System.currentTimeMillis() < until) { "timed out: $what" }; Thread.sleep(10) }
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
        bridge.update { it.copy(enabled = true) }
        Thread { waitFor("ask") { model.pairAsk != null }; model.pairAsk!!.answer.complete(true) }.start()
        return ask(JSONObject().put("op", "pair").put("name", "eubrowser")).getString("token")
    }

    private fun tree(d: File) = d.walkTopDown().filter { it.isFile }.associate { it.relativeTo(d).path to it.readBytes().toList() }.toSortedMap()

    private fun assertNothingOfTheVault(what: String, answer: String?) {
        if (answer == null) return
        for (s in secrets + names) assertFalse("$what: the answer carries \"$s\": ${answer.take(300)}", answer.contains(s))
    }

    private val ops = listOf("logins", "search", "secret", "check", "save", "suggest", "hold", "held", "keep", "unknown", "")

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
            if (t != null) req.put("token", t)
            val a = raw((req.toString() + "\n").toByteArray())
            assertTrue("token $t, op \"$op\": refused as not allowed: $a", a != null && JSONObject(a.trim()).let { !it.getBoolean("ok") && it.getString("error") == "not-allowed" })
            assertNothingOfTheVault("token $t, op \"$op\"", a)
            asked++
        }
        // what an unallowed program does learn: that eusafe runs, whether filling is on, whether it is locked
        val status = ask(JSONObject().put("op", "status"))
        assertEquals(setOf("ok", "enabled", "locked", "paired", "offerSave", "inline", "suggest"), status.keySet())
        assertFalse(status.getBoolean("paired"))
        // switched off: not even that it is locked matters; nothing but "off", to the allowed browser too
        bridge.update { it.copy(enabled = false) }
        for (op in ops) assertEquals("off", ask(JSONObject().put("op", op).put("token", token).put("url", "https://bank.example.com").put("id", id)).getString("error"))
        assertFalse("a switched-off bridge calls nobody allowed", ask(JSONObject().put("op", "status").put("token", token)).getBoolean("paired"))
        assertEquals("nothing was written by any of it ($asked requests)", before, tree(sync) to tree(data))
        assertEquals("…and nobody was added", 1, bridge.settings.clients.size)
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
        // and it still answers, as before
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

        // THE RULE'S LIMITS, as they are (docs/EUSAFE_FORMAT.md): the site above the entry's own, http, any port
        for (u in listOf("https://example.com", "http://bank.example.com", "https://bank.example.com:8443", "https://login.bank.example.com"))
            assertEquals("limit: \"$u\" is taken for the bank's site", "bank-pw", ask(req("secret", u)).optString("password"))
        // …and "elsewhere" is the browser saying the person chose it knowingly: an allowed browser is believed
        assertEquals("bank-pw", ask(req("secret", "https://evil.net").put("elsewhere", true)).getString("password"))

        // locked: nothing, for the right site and the allowed browser too
        model.lock(); waitFor("locked") { model.openState() == null }
        for (op in ops) {
            val a = raw((req(op, "https://bank.example.com").put("query", "").put("user", "bank-user").put("password", "x").put("elsewhere", true).toString() + "\n").toByteArray())
            assertNothingOfTheVault("locked, op \"$op\"", a)
        }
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
