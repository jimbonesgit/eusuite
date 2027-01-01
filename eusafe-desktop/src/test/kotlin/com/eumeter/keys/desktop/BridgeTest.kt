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
        while (!cond()) { check(System.currentTimeMillis() < until) { stuck("timed out: $what") }; Thread.sleep(20) }
    }

    private lateinit var model: LockModel
    /** The entries' own names, for the looks through an answer for a secret ([withoutIds]). */
    private val ids = SeenIds { model.vault.entries.map { it.uid } }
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

    private val places = java.util.concurrent.CopyOnWriteArrayList<com.eumeter.desk.PopPlace.Edge?>()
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
        bridge = Bridge(model, tmp.newFolder("bridge"), File(tmp.newFolder("run"), "eusafe/agent.sock").toPath(), raise = { raised++ }, place = { places += it })
        bridge.start()
        // Pair: eusafe asks the person; here the "person" allows.
        Thread { waitFor("ask") { model.pairAsk != null }; model.pairAsk!!.answer.complete(true) }.start()
        // switched off, and one yes is the whole of it: the filling is on and this browser is allowed
        assertFalse(bridge.settings.enabled)
        val token = ask(JSONObject().put("op", "pair").put("name", "eubrowser")).getString("token")
        assertEquals("eubrowser", bridge.settings.clients.single().name); assertTrue(bridge.settings.enabled)
        return token
    }

    /** docs/EUSAFE.md §14.63: where eubrowser was pressed is heard from the browser that is allowed here, for the unlock it asks for, and from nobody else. */
    @Test fun whereItWasAskedFromIsHeardFromTheAllowedBrowserOnly() {
        val token = setUp(); val at = JSONObject().put("x", 900).put("y", 80.4).put("end", true); places.clear()
        fun logins(t: String, at: Any?) = ask(JSONObject().put("op", "logins").put("token", t).put("url", "https://bank.example.com").put("at", at))
        assertEquals("unlocked, nothing comes up and nothing is said", 1, logins(token, at).getJSONArray("items").length()); assertTrue(places.isEmpty())
        model.lock(); waitFor("locked") { model.openState() == null && !model.keyHeld }; val before = raised
        assertEquals("not-allowed", logins("made-up", at).optString("error")); assertTrue(places.isEmpty()); assertEquals(before, raised)
        assertTrue(logins(token, at).getBoolean("locked")); assertEquals(listOf(com.eumeter.desk.PopPlace.Edge(900, 80, true)), places.toList()); assertEquals(before + 1, raised)
        // said by nobody, or said in nonsense: none, and the unlock comes all the same
        assertTrue(logins(token, null).getBoolean("locked")); assertTrue(logins(token, JSONObject().put("x", "here")).getBoolean("locked")); assertEquals(listOf(null, null), places.drop(1)); assertEquals(before + 3, raised)
        assertEquals(com.eumeter.desk.PopPlace.Edge(450, 40, true), bridge.placeOf(JSONObject().put("at", at), 2.0))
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
        // …and then only on the person's yes in eusafe's own window (here the "person" says yes, and ticks "from now on")
        Thread { waitFor("eusafe's own question") { model.fillAsk != null }; model.fillAsk!!.let { it.remember = true; it.answer.complete(true) } }.start()
        val knowingly = ask(req("secret", "https://new-bank.example.net").put("id", id).put("elsewhere", true))
        assertEquals("bank-pw", knowingly.getString("password"))
        waitFor("remembered") { model.vault.entry(id)!!.current.urls.contains("https://new-bank.example.net") }

        val search = ask(req("search", "https://x.example").put("query", "mail")).getJSONArray("items")
        assertEquals("Mail", search.getJSONObject(0).getString("title"))
        assertFalse(search.getJSONObject(0).getBoolean("matches"))
    }

    /**
     * docs/EUSAFE.md §14.41 (7d) and §14.43: a sign-in typed at another host of the same site never rewrites the
     * login saved for the first. Before 2026-12-24 the computer answered "update: Bank" to a page at
     * evil.bank.example.com, and a yes put what was typed there into the bank's login.
     */
    @Test fun aSignInAtAnotherHostOfTheSiteNeitherAsksToUpdateNorRewritesTheLoginOfTheFirst() {
        val token = setUp()
        fun req(op: String, url: String) = JSONObject().put("op", op).put("token", token).put("url", url)
        val bank = model.vault.logins.single { it.current.title == "Bank" }
        val there = "https://evil.bank.example.com/login"
        val check = ask(req("check", there).put("user", "me").put("password", "typed-there"))
        assertFalse("not offered as a change of the bank's password", check.has("update"))
        assertTrue(check.getBoolean("new"))
        // and the save that follows the person's yes is the one that was asked: a login of its own
        assertEquals("added", ask(req("save", there).put("user", "me").put("password", "typed-there")).getString("saved"))
        assertEquals("bank-pw", model.vault.entry(bank.uid)!!.current.password)
        assertEquals("typed-there", model.vault.logins.single { it.uid != bank.uid && it.current.user == "me" && it.current.urls.any { u -> u.contains("evil.bank.example.com") } }.current.password)
        // the very login typed at a subdomain is known, and the exact host is updated as ever
        assertTrue(ask(req("check", "https://login.bank.example.com").put("user", "me").put("password", "bank-pw")).getBoolean("known"))
        assertEquals("Bank", ask(req("check", "https://www.bank.example.com/x").put("user", "me").put("password", "changed")).getString("update"))
    }

    /**
     * 2026-12-24: "known" against "update" tells a right guess of a saved password from a wrong one, and was answered
     * as often as asked. A handful of differing passwords in five minutes, a few checks a minute, then "slow-down".
     */
    @Test fun aBrowserCannotTryPasswordsAgainstTheVault() {
        val token = setUp()
        fun check(pw: String) = ask(JSONObject().put("op", "check").put("token", token).put("url", "https://bank.example.com").put("user", "me").put("password", pw))
        repeat(Bridge.MAX_DIFFERING) { assertEquals("guess ${it + 1}", "Bank", check("guess-$it").getString("update")) }
        // the next wrong one is not told apart any more
        check("guess-more").let { assertEquals(it.toString(), "slow-down", it.getString("error")); assertFalse(it.has("update")); assertFalse(it.has("known")) }
        // the right one still is "known" (a person signing in), up to the checks of a minute
        repeat(Bridge.MAX_CHECKS - Bridge.MAX_DIFFERING - 1) { assertTrue(check("bank-pw").getBoolean("known")) }
        check("bank-pw").let { assertEquals("past ${Bridge.MAX_CHECKS} checks a minute", "slow-down", it.getString("error")); assertFalse(it.has("known")) }
        assertTrue(Bridge.MAX_DIFFERING < Bridge.MAX_CHECKS)
    }

    /**
     * 2026-12-24: a saved password is written over on the browser's word alone. The one before stays in the entry's
     * history, eusafe's own window says that it happened, and only a handful are written over in five minutes.
     */
    @Test fun aSavedPasswordWrittenOverFromTheBrowserStaysInItsHistoryIsSaidAndIsBounded() {
        val token = setUp()
        fun save(pw: String) = ask(JSONObject().put("op", "save").put("token", token).put("url", "https://bank.example.com").put("user", "me").put("password", pw))
        val bank = model.vault.logins.single { it.current.title == "Bank" }.uid
        model.notice = null
        repeat(Bridge.MAX_DIFFERING) { assertEquals("updated", save("changed-$it").getString("saved")) }
        assertEquals("every password it had is in its history", listOf("bank-pw") + (0 until Bridge.MAX_DIFFERING).map { "changed-$it" }, model.vault.entry(bank)!!.versions.map { it.password })
        model.notice!!.let { assertTrue(it, "eubrowser saved a new password for \"Bank\"" in it && "kept in its history" in it) }
        // one more: refused, and nothing is changed
        save("changed-too-many").let { assertEquals(it.toString(), "slow-down", it.getString("error")) }
        assertEquals("changed-${Bridge.MAX_DIFFERING - 1}", model.vault.entry(bank)!!.current.password)
        // the same password again is "known" and a new login is added as ever: only writing over is bounded
        assertEquals("known", save("changed-${Bridge.MAX_DIFFERING - 1}").getString("saved"))
        assertEquals("added", ask(JSONObject().put("op", "save").put("token", token).put("url", "https://new.example.com").put("user", "n").put("password", "p")).getString("saved"))
    }

    /**
     * 2026-12-24: a password eusafe made and holds for a site was given for the asking, uncounted, and that one is
     * held was said for any site named. Both count among the different entries given to a browser in a short time.
     */
    @Test fun madePasswordsAreCountedLikeLoginsAndPastTheBoundEusafeAsks() {
        val token = setUp()
        bridge.fillMs = 250
        fun req(op: String, url: String) = JSONObject().put("op", op).put("token", token).put("url", url)
        val n = Bridge.MAX_RELEASED + 2
        val made = (1..n).associateWith { i ->
            val site = "https://site$i.example.com/join"
            val c = ask(req("suggest", site).put("make", true)).getJSONObject("candidate")
            ask(req("hold", site).put("id", c.getString("id"))).getJSONObject("held").getString("id") to c.getString("password")
        }
        // (making and holding them gave nothing the browser did not have; asked for afterwards, they are counted)
        for (i in 1..Bridge.MAX_RELEASED) {
            val site = "https://site$i.example.com/join"
            assertEquals(made[i]!!.first, ask(req("suggest", site)).getJSONObject("held").getString("id"))
            assertEquals(made[i]!!.second, ask(req("held", site).put("id", made[i]!!.first)).getString("password"))
        }
        for (i in Bridge.MAX_RELEASED + 1..n) {
            val site = "https://site$i.example.com/join"
            // that one is held is no longer said
            ask(req("suggest", site)).let { assertEquals(it.toString(), "slow-down", it.getString("error")); assertFalse(it.has("held")) }
            // the password itself: asked in eusafe's own window; nobody answers, nothing goes
            val a = ask(req("held", site).put("id", made[i]!!.first))
            assertEquals(a.toString(), "declined", a.getString("error")); assertFalse(a.toString().contains(made[i]!!.second))
        }
        // the question said what it is, and a yes gives it
        val last = "https://site$n.example.com/join"
        val seen = arrayOfNulls<LockModel.FillAsk>(1)
        Thread { waitFor("eusafe's own question") { model.fillAsk != null }; model.fillAsk!!.let { seen[0] = it; it.answer.complete(true) } }.start()
        assertEquals(made[n]!!.second, ask(req("held", last).put("id", made[n]!!.first)).getString("password"))
        seen[0]!!.let { assertTrue(it.many); assertFalse(it.elsewhere); assertEquals("https://site$n.example.com", it.site); assertEquals("password", it.what); assertFalse(it.mayRemember) }
        // one already given goes again without a question
        assertEquals(made[1]!!.second, ask(req("held", "https://site1.example.com/join").put("id", made[1]!!.first)).getString("password"))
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
        waitFor("and it says so") { model.notice?.contains("later.example.com") == true && model.notice!!.contains("is saved") }
    }

    /**
     * A LOGIN THAT WAITS IS NEVER DROPPED WITHOUT A WORD (2026-12-23). The browser was answered "queued"; what the
     * save answered when its turn came was thrown away. A lock asked while the unlock was still working left it
     * "locked" again, and the login was gone, nobody told. It waits for the next opening now; refused, it says so.
     */
    @Test fun aLoginThatWaitedAndMetALockWaitsForTheNextOpening() {
        val token = setUp()
        fun req(op: String, url: String) = JSONObject().put("op", op).put("token", token).put("url", url)
        model.lock(); waitFor("locked") { model.screen == LockModel.Screen.Locked }
        assertTrue(ask(req("save", "https://later.example.com").put("user", "x").put("password", "y")).getBoolean("queued"))
        // unlocked, and locked again before the unlock has done: the save's turn comes after that lock
        model.unlockQuick("computer pass".toCharArray()); model.lock()
        waitFor("locked again, all turns done") { model.screen == LockModel.Screen.Locked && !model.busy }; Thread.sleep(1_500)
        assertEquals(LockModel.Screen.Locked, model.screen)
        model.unlockQuick("computer pass".toCharArray())
        waitFor("saved at the next opening") { model.vault.live.any { it.current.title == "later.example.com" } }
        assertEquals("y", model.vault.live.single { it.current.title == "later.example.com" }.current.password)
        assertEquals("once", 1, model.vault.live.count { it.current.title == "later.example.com" })

        // one that is refused when its turn comes says so, and stays said
        model.lock(); waitFor("locked") { model.screen == LockModel.Screen.Locked }
        assertTrue(ask(req("save", "https://refused.example.com").put("user", "x").put("password", "y")).getBoolean("queued"))
        com.eumeter.common.SafeFile.faults = object : com.eumeter.common.SafeFile.Faults { override fun before(step: String, file: File) { if (file.name.endsWith(".eul") || "vault" in file.path) throw java.io.IOException("made-up: the disk is full") } }
        try {
            model.notice = null
            model.unlockQuick("computer pass".toCharArray())
            waitFor("said") { model.noticeStays && model.notice?.contains("refused.example.com") == true }
            assertTrue(model.notice, model.notice!!.contains("was not saved") && model.notice!!.contains("made-up"))
        } finally { com.eumeter.common.SafeFile.faults = null }
    }

    /**
     * A LOCK THAT LANDS BETWEEN "SAVE" IN THE BROWSER AND THE WRITE is the locked path, in the words of the locked
     * path (2026-12-23): the login waits and eusafe comes forward; a card or address, a made password to keep or to
     * hold answer "locked". They used to answer saved: "locked" (the bar: "eusafe did not take it"), and
     * "no-such-password" or "not-held", the wrong words. The tick "offer it there from now on" not kept is said.
     */
    @Test fun aLockBetweenTheLookAndTheWriteIsTheLockedPath() {
        val token = setUp()
        fun req(op: String, url: String) = JSONObject().put("op", op).put("token", token).put("url", url)
        fun unlock() { bridge.betweenLookAndWrite = null; model.unlockQuick("computer pass".toCharArray()); waitFor("open") { model.screen == LockModel.Screen.Open && !model.busy } }
        fun lockThere() { bridge.betweenLookAndWrite = { bridge.betweenLookAndWrite = null; model.lock() } }

        // a login: it waits, eusafe comes forward, and it is saved at the unlock
        lockThere(); val before = raised
        val a = ask(req("save", "https://between.example.com").put("user", "x").put("password", "y"))
        assertTrue(a.toString(), a.optBoolean("queued")); assertFalse(a.has("saved")); assertTrue(raised > before)
        assertTrue(model.attention!!.contains("between.example.com"))
        unlock(); waitFor("saved at the unlock") { model.vault.live.any { it.current.title == "between.example.com" } }

        // a made password, held and then kept as a login
        val made = ask(req("suggest", shop).put("make", true)).getJSONObject("candidate")
        lockThere()
        ask(req("hold", shop).put("id", made.getString("id"))).let { assertTrue(it.toString(), it.optBoolean("locked")); assertFalse(it.has("error")) }
        unlock()
        // (what was suggested before a lock is not remembered after it, 2026-12-25: the box asks for another)
        assertEquals("no-such-suggestion", ask(req("hold", shop).put("id", made.getString("id"))).optString("error"))
        val again = ask(req("suggest", shop).put("make", true)).getJSONObject("candidate")
        val held = ask(req("hold", shop).put("id", again.getString("id"))).getJSONObject("held").getString("id")
        lockThere()
        ask(req("keep", shop).put("id", held).put("user", "me")).let { assertTrue(it.toString(), it.optBoolean("locked")); assertFalse(it.has("error")) }
        unlock()
        assertEquals("added", ask(req("keep", shop).put("id", held).put("user", "me")).getString("saved"))

        // the tick on eusafe's own question, not kept: said
        val id = ask(req("logins", "https://bank.example.com")).getJSONArray("items").getJSONObject(0).getString("id")
        model.notice = null
        Thread { waitFor("eusafe's own question") { model.fillAsk != null }; bridge.betweenLookAndWrite = { bridge.betweenLookAndWrite = null; model.lock() }; model.fillAsk!!.let { it.remember = true; it.answer.complete(true) } }.start()
        assertEquals("bank-pw", ask(req("secret", "https://new-bank.example.net").put("id", id).put("elsewhere", true)).getString("password"))
        waitFor("said") { model.noticeStays && model.notice?.contains("was not kept") == true }
        assertTrue(model.notice, model.notice!!.contains("Offer it on https://new-bank.example.net from now on") && model.notice!!.contains("eusafe locked first"))
        unlock(); assertFalse(model.vault.entry(id)!!.current.urls.contains("https://new-bank.example.net"))
    }

    // ---- suggested passwords (2026-12-14) ----------------------------------------

    private val shop = "https://shop.example.com/signup"

    /**
     * A made password and the hosts of its site (2026-12-24, eusafe-core's one rule, Made.mayUpdate / Matching.exact):
     * what was made for shop.example.com is not said in the dropdown of another host of the site, goes there only
     * by the person's yes in eusafe's own window, and is never written into a login saved for another host.
     */
    @Test fun aMadePasswordStaysWithItsOwnHost() {
        val token = setUp()
        fun req(op: String, url: String = shop) = JSONObject().put("op", op).put("token", token).put("url", url)
        val other = "https://sub.shop.example.com/login"
        model.save(null, EntryDraft(title = "Parent", user = "me", password = "parent-pw", urls = listOf("https://example.com"))) {}
        waitFor("saved") { model.vault.live.size == 3 }
        val parent = model.vault.live.first { it.current.title == "Parent" }.uid
        val c = ask(req("suggest").put("make", true)).getJSONObject("candidate")
        val id = ask(req("hold").put("id", c.getString("id"))).getJSONObject("held").getString("id")
        val pw = c.getString("password")

        // its own host: said and given as before
        assertEquals(id, ask(req("suggest")).getJSONObject("held").getString("id"))
        assertEquals(pw, ask(req("held").put("id", id)).getString("password"))
        // another host of the site: not said
        ask(req("suggest", other)).let { assertTrue(it.toString(), it.getBoolean("ok")); assertFalse(it.toString(), it.has("held")) }
        // asked for by its id there: eusafe's own window asks; nobody answers, nothing goes
        ask(req("held", other).put("id", id)).let { assertEquals(it.toString(), "declined", it.optString("error")); assertFalse(it.toString().contains(pw)) }
        // the question names both hosts, and a yes gives it; the next time it asks again
        val seen = arrayOfNulls<LockModel.FillAsk>(1)
        Thread { waitFor("eusafe's own question") { model.fillAsk != null }; model.fillAsk!!.let { seen[0] = it; it.answer.complete(true) } }.start()
        assertEquals(pw, ask(req("held", other).put("id", id)).getString("password"))
        seen[0]!!.let { assertTrue(it.elsewhere); assertFalse(it.many); assertEquals("https://sub.shop.example.com", it.site); assertEquals(listOf("shop.example.com"), it.savedFor)
            assertEquals("password", it.what); assertFalse(it.mayRemember) }
        ask(req("held", other).put("id", id)).let { assertEquals(it.toString(), "declined", it.optString("error")) }

        // "Update" into a login saved for another host of the site: refused, and that login keeps its password
        ask(req("keep").put("id", id).put("user", "me").put("into", parent)).let { assertEquals(it.toString(), "no-such-password", it.optString("error")) }
        assertEquals("parent-pw", model.vault.entry(parent)!!.current.password)
        assertEquals("made", model.vault.entry(id)!!.current.kind)
        // as a login of its own host it is kept
        assertEquals("added", ask(req("keep").put("id", id).put("user", "me")).getString("saved"))
    }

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
        // (a suggestion made before the lock is not remembered through it, 2026-12-25; one that was HELD is an entry and stays)
        assertEquals("no-such-suggestion", ask(req("hold").put("id", c2.getString("id"))).optString("error"))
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

    // ---- identities and cards in forms (2026-12-15, docs/EUSAFE.md §14.7) --------------

    private fun field(name: String, value: String, hidden: Boolean = false) = com.eumeter.keys.core.EntryVersion.Field(name, value, hidden)
    private fun names(a: org.json.JSONArray) = (0 until a.length()).map { a.getJSONObject(it).getString("title") }

    @Test fun identitiesAndCardsGoOutOnlyForTheOnePickedAndACardOnlyOverHttps() {
        val token = setUp()
        fun req(op: String, url: String, top: String = url) = JSONObject().put("op", op).put("token", token).put("url", url).put("top", top)
        model.save(null, EntryDraft(kind = "identity", title = "Anna at home", fields = listOf(field("First names", "Anna Nora"), field("Last name", "Dyke"),
            field("Address line 1", "12 Long Lane"), field("Address line 2", "Flat 3"), field("City", "Exampleton"), field("Postcode", "EX1 2MP"), field("Country", "Ireland"), field("Phone", "+353 1 555 0100"),
            field("Email", "anna@example.org")))) {}
        model.save(null, EntryDraft(kind = "card", title = "Everyday card", fields = listOf(field("Cardholder", "Anna Dyke"), field("Card number", "4111 1111 1111 1111", true),
            field("Expires", "04/31"), field("Security code", "737", true)))) {}
        waitFor("saved") { model.vault.kept.size == 4 }
        val shop = "https://shop.example.com/checkout"

        // the list: a name and a telling line; never a value, never more of the number than its last four figures
        val list = ask(req("forms", shop))
        val items = list.getJSONArray("items")
        assertEquals(setOf("Anna at home", "Everyday card"), names(items).toSet())
        val card = (0 until items.length()).map { items.getJSONObject(it) }.first { it.getString("kind") == "card" }
        val anna = (0 until items.length()).map { items.getJSONObject(it) }.first { it.getString("kind") == "identity" }
        assertEquals("Visa ·· 1111", card.getString("line")); assertEquals("Exampleton", anna.getString("line"))
        assertEquals(setOf("id", "kind", "title", "line"), card.keySet())
        for (secret in listOf("4111111111111111", "4111 1111", "737", "anna@example.org", "+353")) assertFalse("the list carries \"$secret\"", list.toString().withoutIds(ids.all()).contains(secret))
        // logins are no part of it, and only the kinds asked for are listed
        assertEquals(listOf("Everyday card"), names(ask(req("forms", shop).put("kinds", org.json.JSONArray().put("card"))).getJSONArray("items")))

        // picked: the values for the fields the browser names, each with its other shapes; nothing it did not name
        val filled = ask(req("form", shop).put("id", anna.getString("id")).put("fields", org.json.JSONArray(listOf("given-name", "family-name", "postal-code", "country", "tel", "cc-number", "password"))))
        val v = filled.getJSONObject("values")
        assertEquals(setOf("given-name", "family-name", "postal-code", "country", "tel"), v.keySet())
        assertEquals("Anna Nora", v.getJSONObject("given-name").getString("v")); assertEquals("EX1 2MP", v.getJSONObject("postal-code").getString("v"))
        assertTrue(v.getJSONObject("country").getJSONArray("alt").toList().contains("IE"))
        assertEquals("no field named: nothing", 0, ask(req("form", shop).put("id", anna.getString("id"))).getJSONObject("values").length())
        // a form whose second address line is not to be filled (it holds something) still has one: the first line stays one line, and the second gets no value
        val line1 = org.json.JSONArray().put("address-line1")
        val alone = ask(req("form", shop).put("id", anna.getString("id")).put("fields", line1)).getJSONObject("values")
        val beside = ask(req("form", shop).put("id", anna.getString("id")).put("fields", line1).put("present", org.json.JSONArray(listOf("address-line2", "password", 7)))).getJSONObject("values")
        assertEquals(setOf("address-line1"), beside.keySet())
        assertEquals("12 Long Lane", beside.getJSONObject("address-line1").getString("v"))
        assertEquals("12 Long Lane, Flat 3", alone.getJSONObject("address-line1").getString("v"))

        // the card: its number and code for an https frame in an https page
        val all = org.json.JSONArray(com.eumeter.keys.core.Forms.CARD_NAMES)
        Thread { waitFor("eusafe's own question") { model.fillAsk != null }; model.fillAsk!!.answer.complete(true) }.start()
        val paid = ask(req("form", "https://pay.example.net/frame", shop).put("id", card.getString("id")).put("fields", all)).getJSONObject("values")
        assertEquals("4111111111111111", paid.getJSONObject("cc-number").getString("v")); assertEquals("737", paid.getJSONObject("cc-csc").getString("v"))
        assertEquals("04/31", paid.getJSONObject("cc-exp").getString("v")); assertEquals("04", paid.getJSONObject("cc-exp-month").getString("v"))
        // …and never otherwise: an http page, an https frame in an http page, an http frame in an https page
        for ((url, top) in listOf("http://shop.example.com/checkout" to "http://shop.example.com/checkout", "https://pay.example.net/frame" to "http://shop.example.com/",
            "http://pay.example.net/frame" to shop)) {
            val a = ask(req("form", url, top).put("id", card.getString("id")).put("fields", all))
            assertEquals("$url in $top", "not-https", a.getString("error")); assertFalse(a.toString().withoutIds(ids.all()).contains("4111"))
            val l = ask(req("forms", url, top))
            assertEquals("not-https", l.getString("cards")); assertEquals("no card is even listed there, identities are", listOf("Anna at home"), names(l.getJSONArray("items")))
        }
        // an identity is filled on http too (as a browser fills addresses there)
        assertEquals("Dyke", ask(req("form", "http://shop.example.com/").put("id", anna.getString("id")).put("fields", org.json.JSONArray().put("family-name")))
            .getJSONObject("values").getJSONObject("family-name").getString("v"))
        // a login is no form entry; nor is an archived card
        val bank = model.vault.logins.first().uid
        assertEquals("no-such-entry", ask(req("form", shop).put("id", bank).put("fields", all)).getString("error"))
        model.archive(card.getString("id"), true)
        waitFor("archived") { model.vault.archived.any { it.uid == card.getString("id") } }
        assertEquals("no-such-entry", ask(req("form", shop).put("id", card.getString("id")).put("fields", all)).getString("error"))
        assertEquals(listOf("Anna at home"), names(ask(req("forms", shop)).getJSONArray("items")))

        // eusafe's own switch: nothing of it at all, logins as before
        bridge.update { it.copy(forms = false) }
        assertFalse(ask(JSONObject().put("op", "status").put("token", token)).getBoolean("forms"))
        for (op in listOf("forms", "form", "formCheck", "formSave")) assertEquals("forms-off", ask(req(op, shop).put("id", anna.getString("id")).put("kind", "identity")).getString("error"))
        assertEquals(1, ask(req("logins", "https://bank.example.com")).getJSONArray("items").length())
    }

    @Test fun aNewAddressOrCardIsSavedOnlyOnTheYesAndTheCodeOnlyWhenAsked() {
        val token = setUp()
        fun req(op: String, kind: String, values: Map<String, String>) = JSONObject().put("op", op).put("token", token).put("url", "https://shop.example.com/checkout")
            .put("kind", kind).put("values", JSONObject(values))
        val card = mapOf("cc-name" to "Anna Dyke", "cc-number" to "5555 5555 5555 4444", "cc-exp-month" to "04", "cc-exp-year" to "2031", "cc-csc" to "987")
        // asking is not saving
        assertTrue(ask(req("formCheck", "card", card)).getBoolean("new"))
        assertEquals(2, model.vault.kept.size)
        assertEquals("added", ask(req("formSave", "card", card)).getString("saved"))
        val saved = model.vault.kept.single { it.current.kind == "card" }
        assertEquals("5555555555554444", saved.current.field("Card number")); assertEquals("04/31", saved.current.field("Expires")); assertEquals("Mastercard ·· 4444", saved.current.title)
        assertEquals("the security code is not kept unless asked for", "", saved.current.field("Security code"))
        assertTrue(ask(req("formCheck", "card", card)).getBoolean("known"))
        // a later expiry: "Update", naming the entry and what differs, never a value; with the code ticked it is kept, hidden
        val later = card + ("cc-exp-year" to "2034")
        val c = ask(req("formCheck", "card", later))
        assertEquals("Mastercard ·· 4444", c.getString("update")); assertEquals(saved.uid, c.getString("id")); assertEquals(listOf<Any>("Expires"), c.getJSONArray("changes").toList())
        assertFalse(c.toString().contains("5555555555554444"))
        assertEquals("updated", ask(req("formSave", "card", later).put("into", saved.uid).put("code", true)).getString("saved"))
        val now = model.vault.entry(saved.uid)!!.current
        assertEquals("04/34", now.field("Expires")); assertEquals("987", now.field("Security code")); assertTrue(now.fields.first { it.name == "Security code" }.hidden)

        // an address: new, then known; the same person elsewhere is an update or, when asked, a second identity
        val home = mapOf("name" to "Anna Dyke", "street-address" to "12 Long Lane", "address-level2" to "Exampleton", "postal-code" to "EX1 2MP", "country" to "IE")
        assertTrue(ask(req("formCheck", "identity", home)).getBoolean("new"))
        assertEquals("added", ask(req("formSave", "identity", home)).getString("saved"))
        assertTrue(ask(req("formCheck", "identity", home)).getBoolean("known"))
        assertEquals("known", ask(req("formSave", "identity", home)).getString("saved"))
        val moved = home + ("street-address" to "3 New Road")
        assertEquals("Anna Dyke", ask(req("formCheck", "identity", moved)).getString("update"))
        assertEquals("added", ask(req("formSave", "identity", moved).put("fresh", true)).getString("saved"))
        assertEquals(2, model.vault.kept.count { it.current.kind == "identity" })
        // too little to be either
        assertTrue(ask(req("formCheck", "identity", mapOf("email" to "a@example.org"))).getBoolean("nothing"))
        assertEquals("nothing-to-save", ask(req("formSave", "card", mapOf("cc-number" to "1234"))).getString("error"))
        assertEquals("no-kind", ask(req("formSave", "login", home)).getString("error"))

        // locked: the check says only that; and so does a save: nothing is kept for later (what it would change could not be said)
        model.lock()
        waitFor("locked") { model.screen == LockModel.Screen.Locked }
        assertTrue(ask(req("formCheck", "card", card)).getBoolean("locked"))
        assertTrue(ask(req("forms", "card", card)).getBoolean("locked"))
        val other = card + ("cc-number" to "4111111111111111")
        val said = ask(req("formSave", "card", other)); assertTrue(said.getBoolean("locked")); assertFalse(said.has("queued"))
        assertTrue(model.attention!!.contains("save the card"))
        model.unlockQuick("computer pass".toCharArray())
        waitFor("open again") { model.openState() != null && model.vault.kept.size == 5 }
        Thread.sleep(300)
        assertTrue("nothing was written behind the person's back", model.vault.kept.none { it.current.field("Card number") == "4111111111111111" })
        // the browser asks again, and says yes again
        assertTrue(ask(req("formCheck", "card", other)).getBoolean("new"))
        assertEquals("added", ask(req("formSave", "card", other)).getString("saved"))
    }

    // ---- a fresh reader's finds (docs/EUSAFE.md §14.13) ------------------------------------

    private fun card(title: String, number: String, code: String) = EntryDraft(kind = "card", title = title, fields = listOf(field("Cardholder", "Anna Dyke"), field("Card number", number, true),
        field("Expires", "04/31"), field("Security code", code, true)))

    /** A paired program that names every card in turn used to get every number and code without a sound. */
    @Test fun aCardsCodeAndASecondCardGoOutOnlyOnAYesInEusafesOwnWindow() {
        val token = setUp()
        bridge.fillMs = 400
        val shop = "https://shop.example.com/checkout"
        fun form(id: String, fields: List<String>, url: String = shop, top: String = shop) =
            ask(JSONObject().put("op", "form").put("token", token).put("url", url).put("top", top).put("id", id).put("fields", org.json.JSONArray(fields)))
        fun answering(f: (LockModel.FillAsk) -> Unit) = Thread { waitFor("eusafe's own question") { model.fillAsk != null }; f(model.fillAsk!!) }.also { it.start() }
        model.save(null, card("Everyday", "4111111111111111", "737")) {}
        model.save(null, card("Work", "5555555555554444", "986")) {}
        waitFor("saved") { model.vault.kept.size == 4 }
        val (a, b) = listOf("Everyday", "Work").map { t -> model.vault.kept.first { it.current.title == t }.uid }
        // nobody answers: no code, and nothing else of the card either
        val no = form(a, listOf("cc-number", "cc-csc"))
        assertEquals("declined", no.getString("error")); assertFalse(no.toString().withoutIds(ids.all()).contains("4111") || no.toString().withoutIds(ids.all()).contains("737"))
        // the first card without its code: the pick in the browser's list is enough
        assertEquals("4111111111111111", form(a, listOf("cc-number", "cc-exp")).getJSONObject("values").getJSONObject("cc-number").getString("v"))
        // its code: asked once, naming the card, the page and where the boxes really come from
        var q: LockModel.FillAsk? = null
        answering { q = it; it.answer.complete(true) }.let { t -> assertEquals("737", form(a, listOf("cc-csc"), url = "https://pay.example.net/f").getJSONObject("values").getJSONObject("cc-csc").getString("v")); t.join() }
        assertEquals("Everyday", q!!.title); assertEquals("https://shop.example.com", q!!.site); assertEquals("https://pay.example.net", q!!.card!!.inside)
        assertEquals("Visa ·· 1111", q!!.card!!.line); assertTrue(q!!.card!!.code); assertFalse(q!!.card!!.another)
        // the same checkout again: not asked again. Another site: asked
        assertEquals("737", form(a, listOf("cc-csc"), url = "https://pay.example.net/f").getJSONObject("values").getJSONObject("cc-csc").getString("v"))
        assertEquals("declined", form(a, listOf("cc-csc"), "https://evil.example.org/", "https://evil.example.org/").getString("error"))
        // another card: asked, even for its number alone
        assertEquals("declined", form(b, listOf("cc-number")).getString("error"))
        answering { assertTrue(it.card!!.another); it.withoutCode = true; it.answer.complete(true) }.let { t ->
            val v = form(b, listOf("cc-number", "cc-csc")).getJSONObject("values"); t.join()
            assertEquals("5555555555554444", v.getJSONObject("cc-number").getString("v")); assertFalse("filled without the code", v.has("cc-csc"))
        }
        assertTrue("a filled card is a used one", model.record!!.recent.contains(b) || run { waitFor("used") { model.record!!.recent.contains(b) }; true })
        // a lock answers every open question with a no, at once
        bridge.fillMs = 20_000
        val t = System.nanoTime()
        answering { model.lock() }.let { th -> assertEquals("declined", form(b, listOf("cc-csc")).getString("error")); th.join() }
        assertTrue((System.nanoTime() - t) / 1_000_000 < 10_000); assertEquals(null, model.fillAsk)
    }

    @Test fun manyIdentitiesInAShortTimeAreAskedAboutLikeLogins() {
        val token = setUp()
        bridge.fillMs = 150
        val n = Bridge.MAX_RELEASED + 2
        for (i in 1..n) { model.save(null, EntryDraft(kind = "identity", title = "P$i", fields = listOf(field("First names", "Anna$i"), field("Last name", "Dyke")))) {}; waitFor("saved $i") { model.vault.kept.size == 2 + i } }
        val given = model.vault.kept.filter { it.current.kind == "identity" }.count {
            ask(JSONObject().put("op", "form").put("token", token).put("url", "https://shop.example.com").put("id", it.uid).put("fields", org.json.JSONArray().put("name"))).has("values")
        }
        assertEquals(Bridge.MAX_RELEASED, given)
    }

    @Test fun theBarCanSayWhatAnUpdateWouldChangeAndASharedEntryIsSaidAsThat() {
        val token = setUp()
        fun req(op: String, kind: String, values: Map<String, String>) = JSONObject().put("op", op).put("token", token).put("url", "https://shop.example.com/checkout").put("top", "https://shop.example.com/checkout")
            .put("kind", kind).put("values", JSONObject(values))
        val home = mapOf("name" to "Anna Dyke", "address-line1" to "12 Long Lane", "postal-code" to "EX1 2MP", "tel" to "+353 1 555 0100")
        assertEquals("added", ask(req("formSave", "identity", home)).getString("saved"))
        val c = ask(req("formCheck", "identity", home + ("address-line1" to "3 New Road")))
        assertEquals("12 Long Lane", c.getJSONObject("was").getString("Address line 1")); assertTrue(c.getBoolean("moved")); assertEquals(1, c.getJSONObject("was").length())
        assertFalse(ask(req("formCheck", "identity", home + ("tel" to "+353 1 555 0199"))).getBoolean("moved"))
        // a card's number and code are in no answer, whatever changed
        assertEquals("added", ask(req("formSave", "card", mapOf("cc-number" to "4111111111111111", "cc-exp" to "04/31", "cc-csc" to "737")).put("code", true)).getString("saved"))
        val k = ask(req("formCheck", "card", mapOf("cc-number" to "4111111111111111", "cc-exp" to "05/34", "cc-csc" to "999")))
        assertEquals("04/31", k.getJSONObject("was").getString("Expires")); for (s in listOf("737", "4111111111111111")) assertFalse(k.toString().withoutIds(ids.all()).contains(s))

        // shared: said so in the list and at the check, and written to only when it is named as that
        val own = model.vault.kept.first { it.current.kind == "identity" }.uid
        val uid = runBlocking { model.changeNow { s -> s.moveToShare(own, s.createShare("Household")) } }!!
        waitFor("shared") { model.vault.entry(uid)?.share != null }
        val row = ask(req("forms", "identity", emptyMap())).getJSONArray("items").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.first { it.getString("id") == uid }
        assertTrue(row.has("shared"))
        val other = home + ("tel" to "+353 86 000 0000")
        val s = ask(req("formCheck", "identity", other))
        assertEquals("Anna Dyke", s.getString("shared")); assertFalse(s.has("update")); assertEquals(uid, s.getString("id"))
        assertEquals("nothing", ask(req("formSave", "identity", other).put("into", uid)).getString("saved"))
        assertEquals("+353 1 555 0100", model.vault.entry(uid)!!.current.field("Phone"))
        assertEquals("updated", ask(req("formSave", "identity", other).put("shared", uid)).getString("saved"))
        assertEquals("+353 86 000 0000", model.vault.entry(uid)!!.current.field("Phone"))
    }

    @Test fun aCopiedSecretIsMarkedAsOne() {
        val t = DesktopPlatform.SecretSelection("s3cret")
        assertEquals("s3cret", t.getTransferData(java.awt.datatransfer.DataFlavor.stringFlavor))
        val hint = DesktopPlatform.SecretSelection.HINT!!
        assertTrue(hint in t.transferDataFlavors)
        assertEquals("secret", (t.getTransferData(hint) as java.io.InputStream).readBytes().decodeToString())
        val map = java.awt.datatransfer.SystemFlavorMap.getDefaultFlavorMap() as java.awt.datatransfer.SystemFlavorMap
        assertTrue("x-kde-passwordManagerHint" in map.getNativesForFlavor(hint))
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
        // NO VAULT ON THIS COMPUTER YET (2026-12-25): a yes could not be sealed, so nobody is asked and nobody allowed;
        // the browser is told which it is. (It used to ask, and what a yes wrote was "changed from outside" later.)
        waitFor("welcome") { model.screen == LockModel.Screen.Welcome }
        val r = ask(JSONObject().put("op", "pair").put("name", "eubrowser"))
        assertEquals("no-vault", r.getString("error")); assertTrue(model.pairAsk == null)
        assertTrue(bridge.settings.clients.isEmpty())
        // with a vault, open: asked, and a no gives no token
        runCatching { bridge.stop() }
        setUp()
        Thread { waitFor("ask") { model.pairAsk != null }; model.pairAsk!!.answer.complete(false) }.start()
        val no = ask(JSONObject().put("op", "pair").put("name", "another browser"))
        assertEquals("declined", no.getString("error")); assertFalse(no.has("token"))
        assertEquals(1, bridge.settings.clients.size)
    }
}
