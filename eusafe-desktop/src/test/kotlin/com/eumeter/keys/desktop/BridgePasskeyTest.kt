package com.eumeter.keys.desktop

import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.core.Passkeys
import com.eumeter.keys.ui.LockModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.SocketChannel
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * PASSKEYS THROUGH THE BROWSER'S DOOR (docs/EUSAFE.md §14.10), over the real socket, against a real vault: a passkey
 * made and used to sign in, judged by a relying party's check written apart from eusafe (eusafe-core's
 * fixtures/passkeys/rp_check.py) and by the JDK; then everything a browser that is NOT eubrowser, or an eubrowser
 * that has been taken over, could ask for instead.
 */
class BridgePasskeyTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun waitFor(what: String, cond: () -> Boolean) {
        val until = System.currentTimeMillis() + 20_000
        while (!cond()) { check(System.currentTimeMillis() < until) { stuck("timed out: $what") }; Thread.sleep(20) }
    }

    private lateinit var model: LockModel
    private lateinit var bridge: Bridge
    private lateinit var token: String
    private var raised = 0
    private val time = AtomicLong(1_000_000)
    /** What the "person" at eusafe's window does with the next question: yes, no, or (null) nothing. */
    @Volatile private var person: ((LockModel.PasskeyAsk) -> Unit)? = { it.answer.complete(true) }
    private val asked = java.util.concurrent.CopyOnWriteArrayList<LockModel.PasskeyAsk>()

    private fun ask(req: JSONObject): JSONObject =
        SocketChannel.open(StandardProtocolFamily.UNIX).use { c ->
            c.connect(UnixDomainSocketAddress.of(bridge.socketPath))
            c.write(ByteBuffer.wrap((req.toString() + "\n").toByteArray()))
            val out = java.io.ByteArrayOutputStream(); val b = ByteBuffer.allocate(4096)
            while (true) { b.clear(); val n = c.read(b); if (n < 0) break; out.write(b.array(), 0, n) }
            JSONObject(out.toString(Charsets.UTF_8).trim())
        }

    private fun setUp() {
        val platform = DesktopPlatform(tmp.newFolder("config"), tmp.newFolder("data"))
        model = LockModel(platform, CoroutineScope(SupervisorJob() + Dispatchers.Default), clock = { time.get() }).also { it.start() }
        waitFor("welcome") { model.screen == LockModel.Screen.Welcome }
        model.begin(null)
        val p = (model.screen as LockModel.Screen.Start).phrase
        model.establish(p, tmp.newFolder("Sync").path, "Sync")
        waitFor("quick") { model.screen is LockModel.Screen.Quick }
        model.enrolQuick(p, "computer pass".toCharArray())
        waitFor("open") { model.screen == LockModel.Screen.Open }
        model.save(null, EntryDraft(title = "Shop", user = "anna", password = "shop-pw", urls = listOf("https://www.shop.example.com/login"))) {}
        waitFor("saved") { model.vault.live.size == 1 }
        bridge = Bridge(model, tmp.newFolder("bridge"), File(tmp.newFolder("run"), "eusafe/agent.sock").toPath(), raise = { raised++ })
        bridge.start()
        bridge.update { it.copy(enabled = true) }
        Thread { waitFor("ask") { model.pairAsk != null }; model.pairAsk!!.answer.complete(true) }.start()
        token = ask(JSONObject().put("op", "pair").put("name", "eubrowser")).getString("token")
        // the person at eusafe's window, for as long as the test runs
        Thread {
            var last: LockModel.PasskeyAsk? = null
            while (true) {
                val a = model.passkeyAsk
                if (a != null && a !== last) { last = a; asked += a; person?.invoke(a) }
                Thread.sleep(5)
            }
        }.apply { isDaemon = true }.start()
        raised = 0
    }

    private fun req(op: String, url: String, top: String? = url) = JSONObject().put("op", op).put("token", token).put("url", url).also { if (top != null) it.put("top", top) }
    private fun challenge(n: Int) = ByteArray(32) { (it * 7 + n).toByte() }
    private fun create(url: String, rpId: String?, user: String = "anna", n: Int = 1, uv: String = "preferred", exclude: List<String> = emptyList(), top: String? = url) =
        ask(req("passkeyCreate", url, top).put("rpName", "The Shop").put("userId", Passkeys.b64("id-of-$user".toByteArray())).put("userName", user).put("displayName", "Anna A.")
            .put("challenge", Passkeys.b64(challenge(n))).put("algs", JSONArray(listOf(-257, -7))).put("uv", uv).put("exclude", JSONArray(exclude)).also { if (rpId != null) it.put("rpId", rpId) })
    private fun get(url: String, rpId: String?, id: String, n: Int = 2, uv: String = "preferred", allow: List<String> = emptyList(), top: String? = url) =
        ask(req("passkeyGet", url, top).put("id", id).put("challenge", Passkeys.b64(challenge(n))).put("uv", uv).put("allow", JSONArray(allow)).also { if (rpId != null) it.put("rpId", rpId) })

    private fun python(): Boolean = runCatching {
        ProcessBuilder("python3", "-c", "import cryptography").redirectErrorStream(true).start().let { it.waitFor(30, TimeUnit.SECONDS) && it.exitValue() == 0 }
    }.getOrDefault(false)

    private fun judged(cases: List<JSONObject>): List<JSONObject> {
        val p = ProcessBuilder("python3", "-I", File("../eusafe-core/src/test/resources/fixtures/passkeys/rp_check.py").path).start()
        p.outputStream.use { it.write(JSONArray(cases).toString().toByteArray()) }
        val out = p.inputStream.readBytes().toString(Charsets.UTF_8)
        assertTrue(p.waitFor(60, TimeUnit.SECONDS) && p.exitValue() == 0)
        return JSONArray(out).let { a -> List(a.length()) { a.getJSONObject(it) } }
    }

    @Test fun aPasskeyIsMadeAndSignsInAndASiteWrittenApartAcceptsBoth() {
        setUp()
        val page = "https://www.shop.example.com/account/security?x=1#y"
        // nothing yet; and asking for the list brings nothing forward
        assertEquals(0, ask(req("passkeys", page).put("rpId", "shop.example.com")).getJSONArray("items").length())
        val made = create(page, "shop.example.com")
        assertTrue(made.toString(), made.getBoolean("ok"))
        val a = asked.single()
        assertEquals("the window named the site as eusafe checked it", "shop.example.com", a.site); assertEquals("anna", a.account); assertEquals("eubrowser", a.from)
        assertEquals("and the login it goes into", "Shop", a.into); assertFalse(a.sign); assertFalse("just unlocked: no second proof asked", a.prove)
        assertTrue("just unlocked: verified", made.getBoolean("uv"))
        assertEquals(-7, made.getInt("publicKeyAlgorithm")); assertEquals("internal", made.getJSONArray("transports").getString(0))
        // kept with the login that was there, the password untouched
        val h = model.vault.live.single()
        assertEquals("shop-pw", h.current.password)
        val p = h.passkeys.single()
        assertEquals(made.getString("id"), p.id); assertEquals("shop.example.com", p.rpId); assertEquals("The Shop", p.rpName)
        val key = p.json.getString("key")
        assertFalse("the answer carries no private key", made.toString().contains(key))
        // the list, then a sign-in
        val items = ask(req("passkeys", page).put("rpId", "shop.example.com")).getJSONArray("items")
        assertEquals(1, items.length()); assertEquals(p.id, items.getJSONObject(0).getString("id")); assertEquals("anna", items.getJSONObject(0).getString("user"))
        assertFalse(items.toString().contains(key))
        val got = get("https://shop.example.com/login", "shop.example.com", p.id)
        assertTrue(got.toString(), got.getBoolean("ok"))
        assertFalse(got.toString().contains(key))
        assertEquals(Passkeys.b64("id-of-anna".toByteArray()), got.getString("userHandle"))
        assertTrue("last used is written", model.vault.live.single().passkeys.single().used > 0)
        // the JDK: the signature is that public key's over authenticator data and the hash of the client data eusafe wrote
        val client = Passkeys.unb64(got.getString("clientDataJSON"))!!
        assertEquals("""{"type":"webauthn.get","challenge":"${Passkeys.b64(challenge(2))}","origin":"https://shop.example.com","crossOrigin":false}""", String(client))
        val pub = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Passkeys.unb64(made.getString("publicKey"))!!))
        assertTrue(Signature.getInstance("SHA256withECDSA").apply { initVerify(pub); update(Passkeys.unb64(got.getString("authenticatorData"))!!); update(Passkeys.sha256(client)) }
            .verify(Passkeys.unb64(got.getString("signature"))!!))
        assertEquals("nothing was brought forward but the one question", 1, raised)
        // the site written apart from eusafe
        assumeTrue("python3 with cryptography is not here: the independent check is skipped", python())
        val r = judged(listOf(
            JSONObject().put("what", "registration").put("attestationObject", made.getString("attestationObject")).put("clientDataJSON", made.getString("clientDataJSON"))
                .put("challenge", Passkeys.b64(challenge(1))).put("origin", "https://www.shop.example.com").put("rpId", "shop.example.com").put("requireUv", true)))
        assertTrue(r[0].toString(), r[0].getBoolean("ok")); assertEquals(p.id, r[0].getString("credentialId"))
        fun signIn(origin: String, n: Int, rp: String = "shop.example.com") = JSONObject().put("what", "assertion").put("cose", r[0].getString("cose")).put("authenticatorData", got.getString("authenticatorData"))
            .put("clientDataJSON", got.getString("clientDataJSON")).put("signature", got.getString("signature")).put("challenge", Passkeys.b64(challenge(n))).put("origin", origin).put("rpId", rp).put("requireUv", true)
        val s = judged(listOf(signIn("https://shop.example.com", 2), signIn("https://www.shop.example.com", 2), signIn("https://shop.example.com", 3), signIn("https://shop.example.com", 2, "example.com")))
        assertEquals("accepted as itself; refused as another origin's, another challenge's, another site id's", listOf(true, false, false, false), s.map { it.getBoolean("ok") })
    }

    @Test fun whatAPageMayNotHaveItDoesNotGetWhateverTheBrowserSays() {
        setUp()
        val id = create("https://shop.example.com/", "shop.example.com").getString("id")
        val before = model.vault.versionCount
        fun refused(what: String, why: String, r: JSONObject) { assertFalse("$what: $r", r.getBoolean("ok")); assertEquals(what, why, r.getString("error")) }
        // another site, look-alikes, a parent, a shared ending, a number, plain http, no page at all
        for (page in listOf("https://evil.example.net/", "https://shop.example.com.evil.net/", "https://evilshop.example.com/", "https://example.com/", "http://shop.example.com/",
            "https://shop.example.com@evil.net/", "https://shop.example.com./", "file:///tmp/x.html", "about:blank", "", "javascript:1", "moz-extension://abc/x.html")) {
            refused("a list on $page", "not-for-this-site", ask(req("passkeys", page).put("rpId", "shop.example.com")))
            refused("a sign-in on $page", "not-for-this-site", get(page, "shop.example.com", id))
            refused("a passkey made on $page", "not-for-this-site", create(page, "shop.example.com", n = 5))
        }
        for (rp in listOf("com", "example.com.", "co.uk", "SHOP.example.com", "shop.example.com:443", "https://shop.example.com", "other.shop.example.com", "hop.example.com", "127.0.0.1", " "))
            refused("the id \"$rp\" on the shop's page", "not-for-this-site", create("https://shop.example.com/", rp, n = 6))
        refused("a shared ending as the id", "not-for-this-site", create("https://someone.github.io/", "github.io", n = 7))
        // a frame of another origin, or no top page said
        refused("in another site's frame", "cross-origin", get("https://shop.example.com/", "shop.example.com", id, top = "https://evil.example.net/"))
        refused("in a frame of its own parent domain", "cross-origin", get("https://shop.example.com/", "shop.example.com", id, top = "https://example.com/"))
        refused("on another port's page", "cross-origin", create("https://shop.example.com/", "shop.example.com", top = "https://shop.example.com:8443/"))
        refused("with no top page", "cross-origin", get("https://shop.example.com/", "shop.example.com", id, top = null))
        // the right page, the wrong things
        refused("another passkey's id", "no-such-passkey", get("https://shop.example.com/", "shop.example.com", Passkeys.b64(ByteArray(32))))
        refused("an id the site did not name", "no-such-passkey", get("https://shop.example.com/", "shop.example.com", id, allow = listOf(Passkeys.b64(ByteArray(16)))))
        refused("the entry's id in place of the passkey's", "no-such-passkey", get("https://shop.example.com/", "shop.example.com", model.vault.live.first().uid))
        refused("a short challenge", "bad request", ask(req("passkeyGet", "https://shop.example.com/").put("id", id).put("challenge", "AAAA")))
        refused("no challenge", "bad request", ask(req("passkeyGet", "https://shop.example.com/").put("id", id)))
        refused("a challenge that is not base64url", "bad request", ask(req("passkeyGet", "https://shop.example.com/").put("id", id).put("challenge", "+".repeat(44))))
        refused("an algorithm eusafe does not make", "no-algorithm", ask(req("passkeyCreate", "https://shop.example.com/").put("userId", "AQ").put("challenge", Passkeys.b64(challenge(1))).put("algs", JSONArray(listOf(-257, -8)))))
        refused("no account id", "bad request", ask(req("passkeyCreate", "https://shop.example.com/").put("challenge", Passkeys.b64(challenge(1))).put("algs", JSONArray(listOf(-7)))))
        refused("an account id of 65 bytes", "bad request", ask(req("passkeyCreate", "https://shop.example.com/").put("userId", Passkeys.b64(ByteArray(65))).put("challenge", Passkeys.b64(challenge(1))).put("algs", JSONArray(listOf(-7)))))
        // a browser that was never allowed, and one that says another's token
        refused("no token", "not-allowed", ask(JSONObject().put("op", "passkeyGet").put("url", "https://shop.example.com/").put("top", "https://shop.example.com/").put("id", id).put("challenge", Passkeys.b64(challenge(1)))))
        refused("a made-up token", "not-allowed", ask(req("passkeys", "https://shop.example.com/").put("token", "0".repeat(64))))
        assertEquals("none of that wrote a line, and none asked the person anything", before, model.vault.versionCount)
        assertEquals(1, asked.size)
        // excluded: the site says the account already has that passkey. Said after the person's yes, and nothing is made
        refused("a second passkey where the site excludes the first", "already-there", create("https://shop.example.com/", "shop.example.com", n = 8, exclude = listOf(id)))
        assertEquals(1, model.vault.live.sumOf { it.passkeys.size })
        // the person says no; then does not answer at all
        person = { it.answer.complete(false) }
        refused("declined", "declined", create("https://shop.example.com/", "shop.example.com", user = "bob", n = 9))
        person = null; bridge.passkeyMs = 300
        refused("unanswered", "declined", create("https://shop.example.com/", "shop.example.com", user = "bob", n = 10))
        assertNull("the question is taken down when its time is up", model.passkeyAsk)
        assertEquals(1, model.vault.live.sumOf { it.passkeys.size })
        // switched off: nothing, and status says so
        bridge.update { it.copy(passkeys = false) }
        assertFalse(ask(JSONObject().put("op", "status").put("token", token)).getBoolean("passkeys"))
        for (op in listOf("passkeys", "passkeyGet", "passkeyCreate")) refused("$op while off", "passkeys-off", ask(req(op, "https://shop.example.com/").put("id", id)))
    }

    @Test fun verifiedIsSaidOnlyWhenEusafeCheckedThePersonJustNow() {
        setUp()
        val url = "https://shop.example.com/"
        val id = create(url, null).getString("id")      // no id said: the page's own host
        assertEquals("shop.example.com", model.vault.live.single().passkeys.single().rpId)
        fun flags(r: JSONObject) = Passkeys.unb64(r.getString("authenticatorData"))!![32].toInt()
        val fresh = get(url, null, id)
        assertTrue(fresh.getBoolean("uv")); assertEquals(Passkeys.FLAG_UP or Passkeys.FLAG_UV or Passkeys.FLAG_BE or Passkeys.FLAG_BS, flags(fresh))
        // two minutes and a little later: eusafe is still open, but nobody has been checked lately
        time.addAndGet(Passkeys.UV_FRESH_MS + 5_000)
        assertNotNull(model.openState())
        for (word in listOf("preferred", "discouraged", "", "REQUIRED", "true")) {
            val r = get(url, null, id, uv = word)
            assertTrue(r.toString(), r.getBoolean("ok"))
            assertFalse("\"$word\": signed, and not called verified", r.getBoolean("uv")); assertEquals(0, flags(r) and Passkeys.FLAG_UV)
        }
        assertEquals("nothing asked for those", 1, asked.size)
        // required: eusafe's window asks for the proof. The person closes it: no signature at all
        person = { it.answer.complete(false) }
        assertEquals("declined", get(url, null, id, uv = "required").getString("error"))
        assertTrue(asked.last().sign && asked.last().prove); assertEquals("anna", asked.last().account)
        // a "yes" that is not a proof (the window's button is not there, but suppose) gives no verified signature either
        person = { it.answer.complete(true) }
        assertEquals("declined", get(url, null, id, uv = "required").getString("error"))
        // the proof given as the window gives it: the passphrase, checked by eusafe
        person = { a -> runBlocking { model.fresh("computer pass".toCharArray())?.fill(0) }; a.answer.complete(true) }
        val proved = get(url, null, id, uv = "required")
        assertTrue(proved.toString(), proved.getBoolean("ok")); assertTrue(proved.getBoolean("uv")); assertEquals(Passkeys.FLAG_UV, flags(proved) and Passkeys.FLAG_UV)
        // a wrong passphrase is no proof
        time.addAndGet(Passkeys.UV_FRESH_MS + 5_000)
        person = { a -> runBlocking { model.fresh("not the pass".toCharArray())?.fill(0) }; a.answer.complete(true) }
        assertEquals("declined", get(url, null, id, uv = "required").getString("error"))
        // the same at a creation
        person = { it.answer.complete(true) }
        assertEquals("declined", create(url, null, user = "bob", n = 3, uv = "required").getString("error"))
        assertTrue(asked.last().prove && !asked.last().sign)
        val made = create(url, null, user = "bob", n = 4, uv = "preferred")
        assertTrue(made.getBoolean("ok")); assertFalse("made, and not called verified", made.getBoolean("uv"))
        assertEquals(0, Passkeys.unb64(made.getString("authenticatorData"))!![32].toInt() and Passkeys.FLAG_UV)
        assertEquals("bob had no login here: one of his own", 2, model.vault.live.size)
        assertEquals("", model.vault.live.single { it.current.user == "bob" }.current.password)
    }

    @Test fun lockedNothingIsListedSignedOrMade() {
        setUp()
        val url = "https://shop.example.com/"
        val id = create(url, null).getString("id")
        model.lock()
        waitFor("locked") { model.openState() == null }
        raised = 0
        val list = ask(req("passkeys", url))
        assertTrue(list.getBoolean("locked")); assertFalse(list.has("items"))
        assertEquals("a page's own asking does not bring eusafe forward", 0, raised)
        val g = get(url, null, id)
        assertTrue(g.getBoolean("locked")); assertFalse(g.has("signature")); assertEquals("the person's choosing does", 1, raised)
        assertTrue(model.attention!!.contains("shop.example.com"))
        val c = create(url, null, user = "bob", n = 3)
        assertTrue(c.getBoolean("locked")); assertFalse(c.has("attestationObject"))
        assertEquals(1, asked.size)
    }

    /** Requests of any shape under the three words: an answer every time, never a key, and a vault that only grows by what the person said yes to. */
    @Test fun requestsOfAnyShapeGetAnAnswerAndNeverAKey() {
        setUp()
        val url = "https://shop.example.com/"
        val id = create(url, null).getString("id")
        val key = model.vault.live.single().passkeys.single().json.getString("key")
        person = { it.answer.complete(false) }
        bridge.passkeyMs = 2_000
        val r = java.util.Random(20261215)
        val odd = listOf<Any>("", " ", 0, -1, 1.5, true, JSONObject.NULL, JSONArray(), JSONObject(), "x".repeat(5000), "https://shop.example.com/", "https://evil.example.net/", id, "shop.example.com", "com", "required",
            JSONArray(listOf(id, 5, JSONObject())), Passkeys.b64(ByteArray(32)), "\u0000", "\uD83D", Long.MAX_VALUE)
        val names = listOf("url", "top", "rpId", "id", "challenge", "uv", "allow", "exclude", "userId", "userName", "displayName", "rpName", "algs", "token")
        var n = 0; var ok = 0
        repeat(600) {
            val op = listOf("passkeys", "passkeyGet", "passkeyCreate")[r.nextInt(3)]
            val q = req(op, url).put("id", id).put("challenge", Passkeys.b64(challenge(it))).put("userId", "AQ").put("algs", JSONArray(listOf(-7)))
            repeat(1 + r.nextInt(3)) { val k = names[r.nextInt(names.size)]; if (r.nextInt(6) == 0) q.remove(k) else q.put(k, odd[r.nextInt(odd.size)]) }
            val a = ask(q)
            assertTrue("an answer: $q", a.has("ok"))
            assertFalse("never the key: $q", a.toString().contains(key))
            if (a.getBoolean("ok")) ok++
            n++
        }
        assertEquals("nothing was made: the person said no every time", 1, model.vault.live.sumOf { it.passkeys.size })
        assertEquals(1, model.vault.live.size)
        assertTrue("some of them were real requests ($ok of $n)", ok > 50)
        assertTrue("and the door still answers", ask(JSONObject().put("op", "status").put("token", token)).getBoolean("ok"))
    }
}
