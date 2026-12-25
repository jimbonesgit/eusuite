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
import java.util.concurrent.atomic.AtomicLong

/**
 * THE BRIDGE'S VERBS AS ONE TABLE, AND EVERY ROW HELD TO (docs/EUSAFE.md §14.35, the fourth read, 2026-12-24).
 * Three reads running found one more verb each time that read or wrote with no bound, question or notice. The
 * table is in the code ([Bridge.VERBS]) and in the docs; a verb without a row fails here and makes no bridge.
 */
class BridgeVerbsTest {
    @get:Rule val tmp = TemporaryFolder()

    private lateinit var model: LockModel
    private lateinit var bridge: Bridge
    private lateinit var config: File
    private val rests = AskRest()
    private var raised = 0
    private var raisedToUnlock = 0
    private var resets = 0
    private val now = AtomicLong(1_000_000_000L)
    private val who = "/opt/eubrowser/eubrowser (process 77)"

    @After fun stop() { runCatching { bridge.stop() }; Bridge.clock = System::currentTimeMillis }

    private fun waitFor(what: String, ms: Long = 20_000, cond: () -> Boolean) {
        val until = System.currentTimeMillis() + ms
        while (!cond()) { check(System.currentTimeMillis() < until) { stuck("timed out: $what") }; Thread.sleep(10) }
    }

    private fun ask(req: JSONObject): JSONObject = bridge.handle(req) { who }

    private fun newBridge() = Bridge(model, config, File(tmp.newFolder(), "eusafe/agent.sock").toPath(), raise = { raised++ }, raiseToUnlock = { raisedToUnlock++ }, rest = rests)
        .also { it.onReset = { resets++ } }

    private fun pair(b: Bridge = bridge, name: String = "eubrowser"): String {
        Thread { waitFor("ask") { model.pairAsk != null }; model.pairAsk!!.answer.complete(true) }.start()
        return b.handle(JSONObject().put("op", "pair").put("name", name)) { who }.getString("token")
    }

    /** Set up, open by a passphrase, one login, the bridge on and one browser allowed: its token. The bridge's bounds count by [now]. */
    private fun setUp(): String {
        Bridge.clock = { now.get() }
        config = tmp.newFolder("config")
        model = LockModel(DesktopPlatform(config, tmp.newFolder("data")), CoroutineScope(SupervisorJob() + Dispatchers.Default)).also { it.start() }
        waitFor("welcome") { model.screen == LockModel.Screen.Welcome }
        model.begin(null)
        val p = (model.screen as LockModel.Screen.Start).phrase
        model.establish(p, tmp.newFolder("Sync").path, "Sync")
        waitFor("quick") { model.screen is LockModel.Screen.Quick }
        model.enrolQuick(p, "computer pass".toCharArray())
        waitFor("open") { model.screen == LockModel.Screen.Open }
        model.save(null, EntryDraft(title = "Bank", user = "me", password = "bank-pw", urls = listOf("https://bank.example.com"))) {}
        waitFor("saved") { model.vault.live.size == 1 }
        bridge = newBridge()
        return pair()
    }

    private fun lock() { model.lock(); waitFor("locked") { model.screen == LockModel.Screen.Locked && !model.busy } }
    private fun unlock() { model.unlockQuick("computer pass".toCharArray()); waitFor("open") { model.screen == LockModel.Screen.Open && !model.busy } }
    private fun minutes(n: Int) { now.addAndGet(n * 60_000L) }
    private fun sealed() = JSONObject(File(config, "bridge.json").readText()).optString("seal").isNotEmpty()

    @Test fun everyVerbHasItsRowAndTheDocsCarryTheSameTable() {
        val token = setUp()
        assertEquals("the verbs the bridge answers are the verbs of the table", Bridge.VERBS.keys, bridge.handled)
        val docs = File("../docs/EUSAFE.md").readText()
        for ((verb, row) in Bridge.VERBS) {
            for ((what, text) in listOf("gives" to row.gives, "writes" to row.writes, "bound" to row.bound, "question" to row.question, "notice" to row.notice))
                assertTrue("$verb: its row says what it $what", text.isNotBlank())
            // a verb that reads or writes says how much; only the three that give and change nothing of the vault may say "none"
            if (row.paired) assertFalse("$verb: an allowed browser's verb has a bound", row.bound == "none")
            if (row.over) { assertTrue("$verb writes over a saved thing: paced", "6 in 5 minutes" in row.bound); assertTrue("$verb: and said", "history" in row.notice) }
            assertTrue("docs/EUSAFE.md carries the row of \"$verb\" as the code has it:\n${Bridge.docRow(verb)}", Bridge.docRow(verb) in docs)
        }
        assertEquals("only these may be asked by a program that is not allowed", setOf("show", "status", "pair"), Bridge.VERBS.filter { !it.value.paired }.keys)
        assertEquals("only these write over a saved thing", setOf("save", "keep", "formSave"), Bridge.VERBS.filter { it.value.over }.keys)
        // a word that is no verb: refused, to the allowed browser too, and to anyone else as not allowed
        assertEquals("unknown", ask(JSONObject().put("op", "everything").put("token", token)).getString("error"))
        assertEquals("not-allowed", ask(JSONObject().put("op", "everything")).getString("error"))
        // a verb in the source with no row makes no bridge: the handlers are checked against the table when a bridge is made
        val src = File("src/main/kotlin/com/eumeter/keys/desktop/Bridge.kt").readText()
        assertTrue("the check that makes no bridge for a verb without a row is there", "init { check(handlers.keys == VERBS.keys)" in src)
        assertFalse("no verb is answered beside the table", Regex("""when \(op\) \{|"[a-zA-Z]+" -> """).containsMatchIn(src.substringAfter("fun handle(").substringBefore("private fun status(")))
    }

    /** Finding 1: suggest, hold, keep{into} wrote a made password over any saved login, as often as asked, with nothing said. */
    @Test fun aMadePasswordPutIntoASavedLoginIsBoundedSaidAndStaysInItsHistory() {
        val token = setUp()
        val url = "https://bank.example.com/login"
        fun req(op: String) = JSONObject().put("op", op).put("token", token).put("url", url)
        val bank = model.vault.logins.single().uid
        fun putIn(): JSONObject {
            val c = ask(req("suggest").put("make", true)).getJSONObject("candidate")
            val id = ask(req("hold").put("id", c.getString("id"))).getJSONObject("held").getString("id")
            return ask(req("keep").put("id", id).put("user", "me").put("into", bank))
        }
        model.notice = null
        repeat(Bridge.MAX_DIFFERING) { assertEquals("updated", putIn().getString("saved")) }
        model.notice!!.let { assertTrue(it, "eubrowser put the password eusafe made into \"Bank\"" in it && "kept in its history" in it) }
        val versions = model.vault.entry(bank)!!.versions.map { it.password }
        assertEquals("every password it had is in its history", Bridge.MAX_DIFFERING + 1, versions.size); assertEquals("bank-pw", versions.first())
        // one more: refused, nothing changed
        val before = model.vault.entry(bank)!!.current.password
        putIn().let { assertEquals(it.toString(), "slow-down", it.optString("error")) }
        assertEquals(before, model.vault.entry(bank)!!.current.password)
        // ...and it is ONE bound with "save": a typed password over the saved one is refused too
        ask(req("save").put("user", "me").put("password", "typed")).let { assertEquals(it.toString(), "slow-down", it.optString("error")) }
        assertEquals(before, model.vault.entry(bank)!!.current.password)
        // five minutes on, a person's next change goes through
        minutes(6)
        assertEquals("updated", ask(req("save").put("user", "me").put("password", "typed")).getString("saved"))
    }

    /** Finding 1: formSave{into} rewrote a saved address or card from the browser, unbounded and without a word. */
    @Test fun aSavedAddressWrittenOverFromTheBrowserIsBoundedSaidAndStaysInItsHistory() {
        val token = setUp()
        fun home(street: String) = mapOf("name" to "Anna Dyke", "street-address" to street, "address-level2" to "Exampleton", "postal-code" to "EX1 2MP", "country" to "IE")
        fun save(street: String, into: String? = null) = ask(JSONObject().put("op", "formSave").put("token", token).put("url", "https://shop.example.com/checkout")
            .put("kind", "identity").put("values", JSONObject(home(street))).also { if (into != null) it.put("into", into) })
        assertEquals("added", save("12 Long Lane").getString("saved"))
        val id = model.vault.kept.single { it.current.kind == "identity" }.uid
        model.notice = null
        repeat(Bridge.MAX_DIFFERING) { assertEquals("updated", save("${it + 1} New Road", id).getString("saved")) }
        model.notice!!.let { assertTrue(it, "eubrowser changed your address \"" in it && "kept in its history" in it) }
        assertEquals("what it held is in its history", Bridge.MAX_DIFFERING + 1, model.vault.entry(id)!!.versions.size)
        save("99 Too Many Street", id).let { assertEquals(it.toString(), "slow-down", it.optString("error")) }
        assertFalse(model.vault.entry(id)!!.current.fields.any { "Too Many" in it.value })
        minutes(6)
        assertEquals("updated", save("7 Later Lane", id).getString("saved"))
    }

    /** Finding 1: new logins, held passwords and new identities could be put into the vault without end. */
    @Test fun newThingsFromTheBrowserArePaced() {
        val token = setUp()
        fun save(i: Int) = ask(JSONObject().put("op", "save").put("token", token).put("url", "https://new$i.example.com").put("user", "u").put("password", "p$i"))
        repeat(Bridge.MAX_NEW) { assertEquals("added", save(it).getString("saved")) }
        save(100).let { assertEquals(it.toString(), "slow-down", it.optString("error")) }
        // a held password is one of them
        val site = "https://shop.example.com/join"
        val c = ask(JSONObject().put("op", "suggest").put("token", token).put("url", site).put("make", true)).getJSONObject("candidate")
        ask(JSONObject().put("op", "hold").put("token", token).put("url", site).put("id", c.getString("id"))).let { assertEquals(it.toString(), "slow-down", it.optString("error")) }
        // and a new address
        ask(JSONObject().put("op", "formSave").put("token", token).put("url", site).put("kind", "identity")
            .put("values", JSONObject(mapOf("name" to "Anna Dyke", "street-address" to "1 Lane", "address-level2" to "Exampleton", "postal-code" to "EX1 2MP", "country" to "IE"))))
            .let { assertEquals(it.toString(), "slow-down", it.optString("error")) }
        assertEquals("nothing more went in", 1 + Bridge.MAX_NEW, model.vault.kept.size)
        // the hour's bound holds through the short one's forgetting
        var added = Bridge.MAX_NEW
        while (added < Bridge.MAX_NEW_HOUR) { minutes(6); repeat(minOf(Bridge.MAX_NEW, Bridge.MAX_NEW_HOUR - added)) { assertEquals("added", save(1000 + added).getString("saved")); added++ } }
        minutes(6)
        save(5000).let { assertEquals(it.toString(), "slow-down", it.optString("error")) }
        minutes(61)
        assertEquals("added", save(5001).getString("saved"))
    }

    /** Finding 1: what waits for an unlock was uncapped and waited for ever. */
    @Test fun whatWaitsForAnUnlockIsFewAndIsLetGoAfterAWhile() {
        val token = setUp()
        fun save(i: Int) = ask(JSONObject().put("op", "save").put("token", token).put("url", "https://later$i.example.com").put("user", "u").put("password", "waiting-pw-$i"))
        lock()
        repeat(LockModel.MAX_WAITING) { assertTrue(save(it).getBoolean("queued")) }
        save(99).let { assertTrue(it.toString(), it.getBoolean("locked")); assertFalse("one more is not kept: the browser is told locked, not queued", it.has("queued")) }
        assertEquals(LockModel.MAX_WAITING, model.waiting)
        // waited too long: let go, and said in words that stay
        val was = LockModel.WAITING_MS
        try {
            LockModel.WAITING_MS = 200
            Thread.sleep(400)
            assertTrue("after its time one more may wait (the old ones were let go)", save(100).getBoolean("queued"))
            assertEquals(1, model.waiting)
            assertTrue(model.notice, model.noticeStays && "${LockModel.MAX_WAITING} logins that waited for eusafe to be unlocked were let go" in model.notice!!)
            Thread.sleep(400)
            unlock()
            Thread.sleep(500)
            assertEquals("none of those let go was saved", 1, model.vault.kept.size)
            assertEquals(0, model.waiting)
        } finally { LockModel.WAITING_MS = was }
        // within its time it is saved at the unlock, as before
        lock()
        assertTrue(save(200).getBoolean("queued"))
        unlock()
        waitFor("saved after unlock") { model.vault.live.any { it.current.title == "later200.example.com" } }
    }

    /** Finding 5: listings were unpaced, and searches named a whole vault two letters at a time. */
    @Test fun listingsArePacedAndSearchesNameOnlySoManyDifferentLogins() {
        val token = setUp()
        fun req(op: String, url: String = "https://bank.example.com") = JSONObject().put("op", op).put("token", token).put("url", url)
        repeat(Bridge.MAX_LISTS) { assertTrue(ask(req("logins", "https://site$it.example.com")).getBoolean("ok")) }
        ask(req("logins")).let { assertEquals(it.toString(), "slow-down", it.optString("error")) }
        repeat(Bridge.MAX_FORM_LISTS) { assertTrue(ask(req("forms").put("fields", JSONArray().put("name"))).optString("error") != "slow-down") }
        ask(req("forms").put("fields", JSONArray().put("name"))).let { assertEquals(it.toString(), "slow-down", it.optString("error")) }
        bridge.update { it.copy(passkeys = true) }
        repeat(Bridge.MAX_LISTS) { assertTrue(ask(req("passkeys").put("rpId", "bank.example.com").put("top", "https://bank.example.com")).optString("error") != "slow-down") }
        ask(req("passkeys").put("rpId", "bank.example.com").put("top", "https://bank.example.com")).let { assertEquals(it.toString(), "slow-down", it.optString("error")) }
        minutes(2)
        assertTrue(ask(req("logins")).getBoolean("ok"))
        // the hour's bound of listings
        var n = 1
        while (n < Bridge.MAX_LISTS_HOUR - Bridge.MAX_LISTS) { if (n % Bridge.MAX_LISTS == 0) minutes(2); assertTrue("listing $n", ask(req("logins")).getBoolean("ok")); n++ }
        minutes(2)
        ask(req("logins")).let { assertEquals(it.toString(), "slow-down", it.optString("error")) }

        // searches: each names one login of another address; past the bound of different ones, no more are named
        val many = Bridge.MAX_NAMED + 5
        for (i in 1..many) model.save(null, EntryDraft(title = "zq%03d".format(i), user = "u$i", password = "p$i", urls = listOf("https://z$i.example.org"))) {}
        waitFor("saved") { model.vault.live.size == 1 + many }
        minutes(61)
        var named = 0
        for (i in 1..many) {
            if (i % 50 == 0) minutes(2)
            val a = ask(req("search").put("query", "zq%03d".format(i)))
            if (a.optBoolean("ok")) { assertEquals(1, a.getJSONArray("items").length()); named++ } else assertEquals(a.toString(), "slow-down", a.getString("error"))
        }
        assertEquals("so many different logins of other addresses are named in an hour, and no more", Bridge.MAX_NAMED, named)
        // one already named is named again; the page's own login never counts
        assertTrue(ask(req("search").put("query", "zq001")).getBoolean("ok"))
        assertTrue(ask(req("search").put("query", "bank")).getBoolean("ok"))
        minutes(61)
        assertTrue(ask(req("search").put("query", "zq%03d".format(many))).getBoolean("ok"))
    }

    /** Finding 5: twelve every five minutes went for ever with no question. Past so many since the unlock, eusafe asks once, with the count and the program. */
    @Test fun pastSoManyDifferentEntriesSinceTheUnlockEusafeAsksOnceWithTheCountAndTheProgram() {
        val token = setUp()
        bridge.fillMs = 300
        val many = 2 * Bridge.MAX_SINCE + 3
        for (i in 1..many) model.save(null, EntryDraft(title = "L$i", user = "u$i", password = "pw-$i", urls = listOf("https://l$i.example.org"))) {}
        waitFor("saved") { model.vault.live.size == 1 + many }
        val ids = (1..many).associateWith { i -> model.vault.logins.single { it.current.title == "L$i" }.uid }
        fun secret(i: Int) = ask(JSONObject().put("op", "secret").put("token", token).put("url", "https://l$i.example.org/in").put("id", ids[i]))
        var given = 0
        fun giveUnasked(i: Int) { if (given % 10 == 0) minutes(6); val a = secret(i); assertEquals("login $i goes with no question: $a", "pw-$i", a.optString("password")); given++ }
        for (i in 1..Bridge.MAX_SINCE) giveUnasked(i)
        assertNull(model.fillAsk)
        // the next one: asked, with how many went and which program asks; nobody answers, nothing goes
        minutes(6)
        val seen = arrayOfNulls<LockModel.FillAsk>(1)
        val t = Thread { waitFor("eusafe's own question") { model.fillAsk != null }; seen[0] = model.fillAsk }.also { it.start() }
        val next = Bridge.MAX_SINCE + 1
        secret(next).let { assertEquals(it.toString(), "declined", it.optString("error")); assertFalse(it.toString().contains("pw-$next")) }
        t.join()
        seen[0]!!.let { assertNotNull("asked for the longer memory", it.since); assertEquals(Bridge.MAX_SINCE, it.since!!.count); assertEquals(who, it.since!!.program); assertFalse(it.many); assertFalse(it.elsewhere) }
        // one given before goes again without a question
        assertEquals("pw-1", secret(1).getString("password"))
        // a yes gives it, and as many more go before eusafe asks again
        Thread { waitFor("eusafe's own question") { model.fillAsk != null }; model.fillAsk!!.answer.complete(true) }.start()
        assertEquals("pw-$next", secret(next).getString("password")); given++
        for (i in next + 1..2 * Bridge.MAX_SINCE) giveUnasked(i)
        minutes(6)
        val again = arrayOfNulls<LockModel.FillAsk>(1)
        val t2 = Thread { waitFor("eusafe's own question") { model.fillAsk != null }; again[0] = model.fillAsk }.also { it.start() }
        secret(2 * Bridge.MAX_SINCE + 1).let { assertEquals(it.toString(), "declined", it.optString("error")) }
        t2.join()
        assertEquals(2 * Bridge.MAX_SINCE, again[0]!!.since!!.count)
        // a lock starts the count again
        lock(); unlock(); minutes(6)
        assertEquals("pw-${many}", secret(many).getString("password"))
    }

    /** Finding 8: bridge.json was believed as read, so a line added by any program was an allowed browser at the next start. */
    @Test fun whatWasKeptAboutOtherProgramsIsBelievedOnlyUnderEusafesOwnSeal() {
        val token = setUp()
        val file = File(config, "bridge.json")
        bridge.update { it.copy(sshAgent = true, terminal = true, closeLocks = false) }
        waitFor("sealed") { sealed() && JSONObject(file.readText()).optBoolean("terminal") }
        val good = file.readText()
        val bank = model.vault.logins.single().uid
        fun secret(b: Bridge, t: String) = b.handle(JSONObject().put("op", "secret").put("token", t).put("url", "https://bank.example.com").put("id", bank)) { who }

        // as eusafe left it: the next start believes it, with no question and nothing said
        model.notice = null
        newBridge().let { b ->
            assertEquals("bank-pw", secret(b, token).optString("password"))
            assertTrue(b.settings.sshAgent && b.settings.terminal); assertEquals(1, b.settings.clients.size)
            assertEquals(0, resets); assertNull(model.notice)
        }

        // A LINE ADDED FROM OUTSIDE: a browser of the attacker's own, under the old seal
        val rogue = "ab".repeat(32)
        val rogueHash = java.security.MessageDigest.getInstance("SHA-256").digest(rogue.toByteArray()).joinToString("") { "%02x".format(it) }
        val tampered = JSONObject(good).also { it.getJSONArray("clients").put(JSONObject().put("name", "eubrowser").put("tokenHash", rogueHash).put("added", 1L)) }.toString()
        file.writeText(tampered)
        newBridge().let { b ->
            val a = secret(b, rogue)
            assertFalse("nothing of the vault goes to it: $a", a.toString().contains("bank-pw")); assertEquals("off", a.optString("error"))
            assertEquals("everything in the file is put back: no browser, and EVERY switch off (2026-12-25)", BridgeSettings.OFF, b.settings)
            assertFalse(b.settings.enabled); assertFalse(b.settings.sshAgent); assertFalse(b.settings.terminal); assertTrue(b.settings.clients.isEmpty()); assertNull(b.settings.closeLocks)
            assertEquals("the SSH agent and the terminal's door are ended with it", 1, resets)
            assertTrue("said, in words that stay", model.noticeStays && model.notice == Bridge.NOT_OWN)
            assertEquals("off", secret(b, token).optString("error"))
            JSONObject(file.readText()).let { assertTrue(it.optString("seal").isNotEmpty()); assertEquals(0, it.getJSONArray("clients").length()) }
            // each browser asks again, in the question that names the program; then it is its own again
            val t2 = pair(b)
            assertEquals("bank-pw", secret(b, t2).optString("password"))
            waitFor("sealed again") { sealed() }
        }

        // A SWITCH TURNED FROM OUTSIDE (the terminal command on), a seal taken away, a seal made up: none is believed
        for ((what, text) in listOf(
            "a switch turned on" to JSONObject(file.readText()).put("terminal", true).toString(),
            "the seal taken away" to JSONObject(file.readText()).also { it.remove("seal") }.toString(),
            "a seal made up" to JSONObject(file.readText()).put("seal", "00".repeat(32)).toString(),
            "a file from before the seal" to BridgeSettings(enabled = true, clients = listOf(BridgeSettings.Client("eubrowser", rogueHash, 1L))).toJson())) {
            // (each from a believed, sealed state with one browser allowed)
            file.writeText(text); resets = 0; model.notice = null
            newBridge().let { b ->
                assertFalse("$what: not believed", b.trusted())
                assertFalse(secret(b, rogue).toString().contains("bank-pw"))
                assertTrue("$what: put back", !b.settings.enabled && !b.settings.terminal && b.settings.clients.isEmpty())
                assertEquals("$what: said", Bridge.NOT_OWN, model.notice); assertEquals(what, 1, resets)
                pair(b); waitFor("sealed again") { sealed() && JSONObject(file.readText()).getJSONArray("clients").length() == 1 }
            }
        }

        // NOTHING ON, NOBODY ALLOWED, NO SEAL (a new eusafe, or one whose filling was never used): nothing to believe, nothing said
        file.writeText(BridgeSettings().toJson()); resets = 0; model.notice = null
        newBridge().let { b ->
            assertTrue(b.trusted()); assertEquals(0, resets); assertNull(model.notice); assertTrue(sealed())
        }

        // CHANGED BY EUSAFE ITSELF WHILE LOCKED (Settings can be reached locked): its own, sealed at the next unlock
        val b = newBridge(); assertTrue(b.trusted())
        lock()
        b.update { it.copy(terminal = true) }
        assertFalse("locked, no seal can be made", sealed())
        assertTrue("locked: nothing is checked and nothing of the vault is given", b.trusted())
        unlock()
        assertTrue(b.trusted()); assertTrue(b.settings.terminal); assertEquals(0, resets); assertNull(model.notice)
        waitFor("sealed") { sealed() }
        // ...but what an outside hand wrote while eusafe was locked, read by the next start, is not eusafe's own
        lock()
        file.writeText(JSONObject(file.readText()).put("sshAgent", true).toString())
        val c = newBridge()
        assertTrue("locked: nothing checked yet", c.trusted()); assertTrue(c.settings.sshAgent)
        unlock()
        assertFalse(c.trusted()); assertFalse(c.settings.sshAgent); assertFalse(c.settings.terminal); assertEquals(1, resets); assertEquals(Bridge.NOT_OWN, model.notice)
    }

    /** Finding 9: questions were raised without end. Three noes rest them, at every door alike, and nothing comes to the front meanwhile. */
    @Test fun threeNoesRestTheQuestionsAndNothingComesToTheFront() {
        val token = setUp()
        bridge.pairMs = 150; bridge.fillMs = 150
        // asking to be allowed while the filling is ON: no rest at all before
        repeat(AskRest.NOS) { assertEquals("declined", ask(JSONObject().put("op", "pair").put("name", "other")).getString("error")) }
        val before = raised
        model.notice = null
        assertEquals("declined", ask(JSONObject().put("op", "pair").put("name", "other")).getString("error"))
        assertEquals("nothing is brought to the front while it rests", before, raised); assertNull(model.pairAsk)
        assertTrue(model.notice, model.notice!!.startsWith("Questions from other programs rest until "))
        assertNotNull(rests.words())
        // the allowed browser's own questions are another asker's: still asked, until its own three
        val id = model.vault.logins.single().uid
        fun elsewhere() = ask(JSONObject().put("op", "secret").put("token", token).put("url", "https://other.example.net").put("id", id).put("elsewhere", true))
        repeat(AskRest.NOS) { val r = raised; assertEquals("declined", elsewhere().getString("error")); assertEquals(r + 1, raised) }
        val r = raised
        assertEquals("declined", elsewhere().getString("error")); assertEquals(r, raised)
        // ...and six noes of all askers rest every door
        assertTrue(rests.resting("ssh")); assertTrue(rests.resting("terminal"))
    }

    /** Finding 9: the unlock box, which takes the keyboard, could be brought up in a loop. */
    @Test fun theUnlockBoxIsBroughtUpThreeTimesForABrowserAndThenRests() {
        val token = setUp()
        lock()
        fun logins() = ask(JSONObject().put("op", "logins").put("token", token).put("url", "https://bank.example.com"))
        repeat(AskRest.NOS) { val r = raisedToUnlock; assertTrue(logins().getBoolean("locked")); assertEquals(r + 1, raisedToUnlock) }
        val r = raisedToUnlock
        assertTrue("still told locked", logins().getBoolean("locked")); assertEquals("no fourth box", r, raisedToUnlock)
    }

    /** Finding 10: the unlock box said "eubrowser asks…" whichever client asked. */
    @Test fun theUnlockReasonNamesTheBrowserThatAsked() {
        setUp()
        val other = pair(name = "Otherfox")
        lock()
        ask(JSONObject().put("op", "logins").put("token", other).put("url", "https://bank.example.com"))
        assertTrue(model.attention, model.attention!!.startsWith("Otherfox asks to fill a login for bank.example.com"))
    }
}
