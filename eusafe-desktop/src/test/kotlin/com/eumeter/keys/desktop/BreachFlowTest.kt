package com.eumeter.keys.desktop

import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.eumeter.keys.core.Breach
import com.eumeter.keys.core.DeviceRecord
import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.ui.BreachCheck
import com.eumeter.keys.ui.LockModel
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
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
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.SocketChannel
import java.util.Collections

/**
 * THE KNOWN-BREACH CHECK THROUGH EUSAFE'S REAL DOOR (docs/EUSAFE.md §14.9), with the test playing eubrowser: it asks
 * the socket for work, fetches each beginning from a STAND-IN range server ON 127.0.0.1 that the test starts, and
 * hands the answers back. **Nothing here asks api.pwnedpasswords.com or any other machine**: the stand-in's answers
 * are made from SHA-1 hashes worked out in the test. (eubrowser's own side, the fetch and its one allowed address,
 * is `eubrowser/desktop/tests/eulock_breach_test.py`.)
 */
class BreachFlowTest {
    @get:Rule val tmp = TemporaryFolder()

    private lateinit var model: LockModel
    private lateinit var bridge: Bridge
    private lateinit var config: File
    private lateinit var sync: File
    private var raised = 0
    private var server: HttpServer? = null
    private val fetched = Collections.synchronizedList(ArrayList<String>())
    private val headers = Collections.synchronizedList(ArrayList<Map<String, List<String>>>())
    /** Everything eusafe said to the "browser" over the socket, as text. */
    private val said = Collections.synchronizedList(ArrayList<String>())
    @Volatile private var now = 1_800_000_000_000L

    /** The passwords the stand-in service "knows", with how often it says they were seen. */
    private val known = mapOf("password" to 3_861_493L, "qwerty123" to 77L)

    @After fun stop() { runCatching { bridge.stop() }; server?.stop(0) }

    private fun waitFor(what: String, ms: Long = 20_000, cond: () -> Boolean) {
        val until = System.currentTimeMillis() + ms
        while (!cond()) { check(System.currentTimeMillis() < until) { stuck("timed out: $what") }; Thread.sleep(10) }
    }

    private fun ask(req: JSONObject, ms: Int = 15_000): JSONObject {
        SocketChannel.open(StandardProtocolFamily.UNIX).use { c ->
            c.connect(UnixDomainSocketAddress.of(bridge.socketPath))
            val b = ByteBuffer.wrap((req.toString() + "\n").toByteArray()); while (b.hasRemaining()) c.write(b)
            val out = java.io.ByteArrayOutputStream(); val buf = ByteBuffer.allocate(8192)
            while (true) { buf.clear(); val n = c.read(buf); if (n < 0) break; out.write(buf.array(), 0, n) }
            val text = out.toString(Charsets.UTF_8)
            said += text
            return JSONObject(text.trim())
        }
    }

    /** A range answer for [prefix] as the service's documentation describes it: what it "knows" under it, and padding rows of count 0. */
    private fun rangeFor(prefix: String): String {
        val r = java.util.Random(prefix.hashCode().toLong())
        val rows = known.filter { Breach.sha1Hex(it.key).startsWith(prefix) }.map { Breach.sha1Hex(it.key).substring(5) to it.value } +
            List(40) { (1..35).map { "0123456789ABCDEF"[r.nextInt(16)] }.joinToString("") to if (it % 4 == 0) 0L else r.nextInt(5000).toLong() + 1 }
        return rows.shuffled(r).joinToString("\r\n") { "${it.first}:${it.second}" }
    }

    /** The stand-in range server: 127.0.0.1 only, a port of its own, GET /range/<five hex> and nothing else. */
    private fun standIn(): String {
        val s = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0)
        s.createContext("/") { x ->
            fetched += x.requestURI.toString(); headers += x.requestHeaders.toMap()
            val prefix = Regex("^/range/([0-9A-F]{5})$").find(x.requestURI.toString())?.groupValues?.get(1)
            val body = (prefix?.let(::rangeFor) ?: "not found").toByteArray()
            x.sendResponseHeaders(if (prefix != null) 200 else 404, body.size.toLong()); x.responseBody.use { it.write(body) }
        }
        s.start(); server = s
        return "http://127.0.0.1:${s.address.port}"
    }

    /** What the test's stand-in for eubrowser does with one beginning: asks the stand-in server on this machine. */
    private fun fetch(origin: String, prefix: String): String {
        check(Breach.isPrefix(prefix)) { "the browser refuses what is not five hex characters: $prefix" }
        val c = java.net.URI("$origin/range/$prefix").toURL().openConnection() as java.net.HttpURLConnection
        check(c.url.host == "127.0.0.1")
        c.setRequestProperty("Add-Padding", "true")
        return c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
    }

    /** One whole pass as eubrowser makes it: ask for work until there is none, fetch, hand back. Returns the beginnings fetched. */
    private fun carry(token: String, origin: String): List<String> {
        val out = ArrayList<String>()
        while (true) {
            val w = ask(JSONObject().put("op", "breachWork").put("token", token))
            if (!w.has("prefixes")) return out
            val list = w.getJSONArray("prefixes")
            for (i in 0 until list.length()) {
                val p = list.getString(i); out += p
                val a = ask(JSONObject().put("op", "breachAnswer").put("token", token).put("job", w.getString("job")).put("prefix", p).put("body", fetch(origin, p)))
                assertEquals("eusafe says only that it took it", setOf("ok", "taken"), a.keySet())
            }
        }
    }

    /** Set up and open; six entries; the bridge on and one browser allowed: its token. The check is as a first run has it: off. */
    private fun setUp(): String {
        config = tmp.newFolder("config"); sync = tmp.newFolder("Sync")
        val platform = DesktopPlatform(config, tmp.newFolder("data"))
        model = LockModel(platform, CoroutineScope(SupervisorJob() + Dispatchers.Default)).also { it.start() }
        model.breach.wall = { now }
        waitFor("welcome") { model.screen == LockModel.Screen.Welcome }
        model.begin(null)
        val p = (model.screen as LockModel.Screen.Start).phrase
        model.establish(p, sync.path, "Sync")
        waitFor("quick") { model.screen is LockModel.Screen.Quick }
        model.skipQuick(p)
        save(EntryDraft(title = "Mail", user = "me@example.org", password = "password", urls = listOf("https://mail.example.org")))
        save(EntryDraft(title = "Shop", user = "me@example.org", password = "password", urls = listOf("https://shop.example.com")))
        save(EntryDraft(title = "Forum", user = "me", password = "qwerty123"))
        save(EntryDraft(title = "Bank", user = "bank-user", password = "kzqxjvwpbmtyh-7Q!", urls = listOf("https://bank.example.com")))
        save(EntryDraft(title = "Server", user = "root", password = "Vq7-hx2-PLm-93s-Tz"))
        save(EntryDraft(title = "No password here", user = "only-a-name"))
        bridge = Bridge(model, config, File(tmp.newFolder("run"), "eusafe/agent.sock").toPath(), raise = { raised++ })
        bridge.start()
        platform.bridge = bridge
        bridge.update { it.copy(enabled = true) }
        Thread { waitFor("ask") { model.pairAsk != null }; model.pairAsk!!.answer.complete(true) }.start()
        return ask(JSONObject().put("op", "pair").put("name", "eubrowser")).getString("token")
    }

    private fun save(d: EntryDraft, uid: String? = null): String = runBlocking { model.saveNow(uid, d) }!!
    private fun uid(title: String) = model.vault.live.first { it.current.title == title }.uid
    private fun on() { model.setBreachOn(true); waitFor("on") { model.breach.on } }

    private val dir = System.getProperty("eusafe.shots")?.let(::File)?.also { it.mkdirs() }
    private fun draw(name: String, w: Int = 720, h: Int = 1900, content: @Composable () -> Unit) {
        val scene = ImageComposeScene(w, h, Density(2f)) {
            com.eumeter.keys.ui.EuLockTheme { androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background) { content() } }
        }
        try {
            var t = 0L
            repeat(4) { scene.render(t); t += 100_000_000 }
            val bytes = scene.render(t).encodeToData(EncodedImageFormat.PNG)!!.bytes
            assertTrue(bytes.size > 1000)
            dir?.let { File(it, "breach-$name.png").writeBytes(bytes) }
        } finally { scene.close() }
    }

    // ---- off until the person turns it on ----------------------------------------------

    @Test fun offByDefaultNothingIsHandedOutAndTheBrowserIsToldSo() {
        val token = setUp()
        assertFalse(model.record!!.breachOn); assertFalse(DeviceRecord.parse(File(config, "device.json").readText())!!.breachOn)
        assertFalse(ask(JSONObject().put("op", "status").put("token", token)).getBoolean("breach"))
        assertEquals("breach-off", ask(JSONObject().put("op", "breachWork").put("token", token).put("wait", true)).getString("error"))
        assertEquals("breach-off", ask(JSONObject().put("op", "breachAnswer").put("token", token).put("job", "x").put("prefix", "5BAA6").put("body", "x")).getString("error"))
        assertFalse("Check now does nothing while off", model.breach.checkNow())
        assertEquals(BreachCheck.State.Idle, model.breach.state)
        // only the JSON word true switches it on in a record
        for (v in listOf("\"true\"", "1", "\"yes\"", "null", "{}", "[true]")) {
            val o = JSONObject(model.record!!.toJson()); val text = o.toString().replace("\"breachOn\":false", "\"breachOn\":$v")
            assertTrue(text.contains("\"breachOn\":$v")); assertFalse("breachOn: $v", DeviceRecord.parse(text)!!.breachOn)
        }
        draw("01-page-off") { com.eumeter.keys.ui.BreachPage(model) {} }
        draw("02-health-never-asked") { com.eumeter.keys.ui.HealthPage(model, {}, {}) }
        // switched on: said to an allowed browser, and to no one else
        on()
        assertTrue(DeviceRecord.parse(File(config, "device.json").readText())!!.breachOn)
        assertTrue(ask(JSONObject().put("op", "status").put("token", token)).getBoolean("breach"))
        assertFalse("to anyone else the word is not there at all", ask(JSONObject().put("op", "status").put("token", "0".repeat(64))).has("breach"))
        assertFalse(ask(JSONObject().put("op", "status")).has("breach"))
    }

    // ---- a browser the person did not allow, a bridge switched off ---------------------------

    @Test fun onlyAnAllowedBrowserIsHandedWorkOrHeard() {
        val token = setUp(); on()
        assertTrue(model.breach.checkNow())
        for (t in listOf<Any?>(null, "", "0".repeat(64), token.dropLast(1), token + "0", token.uppercase(), 7, true)) {
            for (op in listOf("breachWork", "breachAnswer")) {
                val req = JSONObject().put("op", op).put("job", "x").put("prefix", "5BAA6").put("body", "x")
                if (t != null) req.put("token", t)
                assertEquals("$op with token $t", "not-allowed", ask(req).getString("error"))
            }
        }
        val s = model.breach.state as BreachCheck.State.Running
        assertFalse("nothing was handed out", s.handed); assertEquals(0, s.answered)
        // the person takes the browser's permission away: its token is nothing
        bridge.update { it.copy(clients = emptyList()) }
        assertEquals("not-allowed", ask(JSONObject().put("op", "breachWork").put("token", token)).getString("error"))
        assertNotNull("…and the page says what is missing", model.platform.breachCarrier!!.missing())
        // filling switched off altogether: the door answers nothing but "off"
        bridge.update { it.copy(enabled = false) }
        assertEquals("off", ask(JSONObject().put("op", "breachWork").put("token", token)).getString("error"))
        assertTrue(model.platform.breachCarrier!!.missing()!!.contains("off"))
        draw("03-page-no-browser") { com.eumeter.keys.ui.BreachPage(model) {} }
        assertTrue(fetched.isEmpty())
    }

    // ---- the whole way round, against the stand-in on 127.0.0.1 ------------------------------

    @Test fun checkNowAsksOncePerDifferentPasswordAndSaysWhatWasFoundWithItsFigures() {
        val token = setUp(); val origin = standIn(); on()
        val versions = model.vault.versionCount
        assertTrue(model.breach.checkNow())
        draw("04-page-waiting") { com.eumeter.keys.ui.BreachPage(model) {} }
        val carried = carry(token, origin)
        waitFor("kept") { Breach.report(model.vault).answered == 5 }

        // WHAT LEFT eusafe: four beginnings for five passwords (one password is on two entries), each five hex characters
        assertEquals(4, carried.size); assertEquals(4, carried.toSet().size)
        assertEquals(listOf("password", "qwerty123", "kzqxjvwpbmtyh-7Q!", "Vq7-hx2-PLm-93s-Tz").map { Breach.sha1Hex(it).substring(0, 5) }.toSet(), carried.toSet())
        assertEquals(carried.map { "/range/$it" }, fetched.toList())
        assertTrue(headers.all { it.entries.any { (k, v) -> k.equals("Add-Padding", true) && v == listOf("true") } })
        // …and nothing else: no password, no whole hash, no rest of a hash, no name, no id, no word of what was found
        val all = said.joinToString("\n")
        val secrets = listOf("password", "qwerty123", "kzqxjvwpbmtyh-7Q!", "Vq7-hx2-PLm-93s-Tz")
        for (p in secrets) {
            assertFalse(all.contains("\"$p\"")); assertFalse(all.contains(Breach.sha1Hex(p), true)); assertFalse(all.contains(Breach.sha1Hex(p).substring(5), true))
            assertFalse(all.contains(Breach.sha1Hex(p).substring(0, 8), true))
        }
        for (w in listOf("Mail", "Shop", "Forum", "Bank", "Server", "me@example.org", "bank-user", "3861493", "found", "count") + model.vault.live.map { it.uid })
            assertFalse("eusafe said \"$w\" to the browser", all.contains(w))

        // WHAT THE PERSON IS TOLD, with its figures and its source
        val r = Breach.report(model.vault)
        assertEquals(setOf(uid("Mail"), uid("Shop"), uid("Forum")), r.found.map { it.entry.uid }.toSet())
        assertEquals(listOf(3_861_493L, 3_861_493L, 77L), r.found.map { it.result.count })
        assertEquals(now / 1000 * 1000, r.found.first().result.at); assertEquals(Breach.SOURCE, r.source)
        assertEquals(5, r.answered); assertEquals(5, r.judged); assertEquals(0, r.waiting)
        assertEquals(0L, Breach.of(model.vault, model.vault.entry(uid("Bank"))!!)!!.count)
        assertNull("an entry with no password has nothing said of it", Breach.of(model.vault, model.vault.entry(uid("No password here"))!!))
        val done = model.breach.state as BreachCheck.State.Done
        assertEquals(4, done.total); assertEquals(4, done.answered); assertEquals(0, done.failed); assertTrue(done.asked); assertNull(done.kept)
        assertEquals("one sealed line for the whole run", versions + 1, model.vault.versionCount)
        assertEquals(now, model.record!!.breachRunAt)
        draw("05-page-done") { com.eumeter.keys.ui.BreachPage(model) {} }
        draw("06-health-found") { com.eumeter.keys.ui.HealthPage(model, {}, {}) }
        draw("07-home") { com.eumeter.keys.ui.HomeScreen(model, {}, {}, {}) }
        draw("08-entry-found") { com.eumeter.keys.ui.EntryScreen(model, uid("Mail"), {}, {}) }
        draw("09-entry-not-found") { com.eumeter.keys.ui.EntryScreen(model, uid("Bank"), {}, {}) }

        // THE PASSWORD CHANGES: what was found for the old one is no longer said of the entry, at once
        save(EntryDraft(title = "Mail", user = "me@example.org", password = "a-new-one-Zx81!-kept"), uid("Mail"))
        assertNull(Breach.of(model.vault, model.vault.entry(uid("Mail"))!!))
        assertEquals(setOf(uid("Shop"), uid("Forum")), Breach.report(model.vault).found.map { it.entry.uid }.toSet())
        assertEquals(1, Breach.report(model.vault).waiting)

        // sealed: nothing of it is readable in the folder, and locked there is nothing to show or hand out
        for (f in sync.walkTopDown().filter { it.isFile }) { val t = f.readText(); assertFalse(t.contains("3861493")); assertFalse(t.contains("breach")) }
        model.lock(); waitFor("locked") { model.screen == LockModel.Screen.Locked }
        assertEquals(0, Breach.report(model.vault).answered)
    }

    // ---- by itself, quietly, and no more often than it says -----------------------------------

    @Test fun aQuietRunAsksOnlyWhatIsDueAndAtMostOnceADay() {
        val token = setUp(); val origin = standIn(); on()
        // the first quiet run: everything is due, and it starts when the browser asks (nobody pressed anything)
        assertEquals(4, carry(token, origin).size)
        waitFor("kept") { Breach.report(model.vault).answered == 5 }
        assertFalse((model.breach.state as BreachCheck.State.Done).asked)
        waitFor("stamped") { model.record!!.breachRunAt == now }
        // a new password an hour later: not asked about before a day has passed since the last run
        now += 3_600_000
        save(EntryDraft(title = "New", user = "me", password = "brand-new-Lk4!x"))
        fetched.clear()
        assertTrue(carry(token, origin).isEmpty()); assertTrue(fetched.isEmpty())
        now += Breach.QUIET_GAP_MS - 3_600_000 - 1
        assertTrue("one millisecond short of a day", carry(token, origin).isEmpty())
        now += 1
        assertEquals("a day on: the new one, and only it", listOf(Breach.sha1Hex("brand-new-Lk4!x").substring(0, 5)), carry(token, origin))
        waitFor("kept") { Breach.report(model.vault).answered == 6 }
        // days later nothing is due: nothing is asked, however often the browser comes
        now += 20 * Breach.DAY_MS; fetched.clear()
        repeat(3) { assertTrue(carry(token, origin).isEmpty()) }; assertTrue(fetched.isEmpty())
        // 30 days after the first answers those are due again; the newer one is not yet
        now = 1_800_000_000_000L + Breach.RECHECK_DAYS * Breach.DAY_MS
        assertEquals(4, carry(token, origin).toSet().size)
        assertFalse(fetched.contains("/range/" + Breach.sha1Hex("brand-new-Lk4!x").substring(0, 5)))
        // a restart keeps the day: the record says when the last run began
        assertEquals(now, DeviceRecord.parse(File(config, "device.json").readText())!!.breachRunAt)
        // switched off again: nothing, at once
        model.setBreachOn(false); waitFor("off") { !model.breach.on }
        now += 400 * Breach.DAY_MS
        assertEquals("breach-off", ask(JSONObject().put("op", "breachWork").put("token", token)).getString("error"))
    }

    // ---- locked ---------------------------------------------------------------------------

    @Test fun lockedThereIsNoWorkNobodyIsAskedToUnlockAndARunInHandIsGone() {
        val token = setUp(); val origin = standIn(); on()
        assertTrue(model.breach.checkNow())
        val w = ask(JSONObject().put("op", "breachWork").put("token", token))
        val p = w.getJSONArray("prefixes").getString(0)
        val versions = sync.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        model.lock(); waitFor("locked") { model.screen == LockModel.Screen.Locked && model.openState() == null }
        raised = 0
        assertEquals("the run went with the keys", "no-such-job", ask(JSONObject().put("op", "breachAnswer").put("token", token).put("job", w.getString("job")).put("prefix", p).put("body", fetch(origin, p))).getString("error"))
        val none = ask(JSONObject().put("op", "breachWork").put("token", token))
        assertTrue(none.optBoolean("none")); assertFalse(none.has("prefixes"))
        assertFalse(model.breach.checkNow())
        assertEquals("eusafe is not brought forward for it", 0, raised); assertNull(model.attention)
        assertEquals(BreachCheck.State.Idle, model.breach.state)
        assertEquals("nothing was written", versions, sync.walkTopDown().filter { it.isFile }.sumOf { it.length() })
    }

    // ---- a carrier that lies, floods or stalls ------------------------------------------------

    @Test fun aCarrierThatLiesIsRefusedOrCanOnlyMoveACount() {
        val token = setUp(); val origin = standIn(); on()
        model.breach.answerMs = 400; model.breach.tries = 2
        assertTrue(model.breach.checkNow())
        val w = ask(JSONObject().put("op", "breachWork").put("token", token))
        val job = w.getString("job")
        val handed = (0 until w.getJSONArray("prefixes").length()).map { w.getJSONArray("prefixes").getString(it) }
        assertEquals(4, handed.size)
        fun answer(prefix: Any?, body: Any?, j: Any? = job) = ask(JSONObject().put("op", "breachAnswer").put("token", token).put("job", j).put("prefix", prefix).put("body", body))
        val good = "0".repeat(35) + ":1"
        // for a beginning nobody asked for, for another run, for what is no beginning at all
        val never = "00000".takeIf { it !in handed } ?: "11111"
        assertEquals("not-asked", answer(never, good).getString("error"))
        assertEquals("no-such-job", answer(handed[0], good, "another-job").getString("error"))
        assertEquals("no-such-job", answer(handed[0], good, JSONObject.NULL).getString("error"))
        for (bad in listOf<Any?>("", "5baa6", "5BAA6X", "../../etc/passwd", "https://evil.example/", 12345, JSONArray().put(handed[0]), JSONObject.NULL))
            assertEquals("prefix $bad", "not-a-prefix", answer(bad, good).getString("error"))
        assertEquals("nothing of that counted as an answer", 0, (model.breach.state as BreachCheck.State.Running).answered)

        // what is no range answer ends that beginning and is said, in words, as that
        assertEquals("not-a-range", answer(handed[0], "<html><body>blocked</body></html>").getString("error"))
        assertEquals("the same one cannot be answered again", "not-asked", answer(handed[0], good).getString("error"))
        // a body that is not text is taken as "could not be fetched", never as an answer
        assertTrue(answer(handed[1], 12345).optBoolean("taken")); assertEquals(0, (model.breach.state as BreachCheck.State.Running).answered)
        // far too much: longer than any real answer (refused as no range answer), and longer than a request may be (refused unread)
        val big = (good + "\r\n").repeat(Breach.MAX_BODY / 39 + 10)
        assertTrue(big.length > Breach.MAX_BODY && big.length < Bridge.MAX_REQUEST - 2000)
        assertEquals("not-a-range", answer(handed[2], big).getString("error"))
        assertEquals("too-long", answer(handed[3], "A".repeat(Bridge.MAX_REQUEST)).getString("error"))

        // stalls: what was handed out and never brought back (handed[3]; and handed[1], said to have failed) is handed
        // out once more, then given up; the run ends by itself
        now += 450
        val again = ask(JSONObject().put("op", "breachWork").put("token", token)).getJSONArray("prefixes")
        assertEquals(setOf(handed[1], handed[3]), (0 until again.length()).map { again.getString(it) }.toSet())
        now += 450
        assertTrue(ask(JSONObject().put("op", "breachWork").put("token", token)).optBoolean("none"))
        waitFor("the run ends") { model.breach.state is BreachCheck.State.Done }
        val done = model.breach.state as BreachCheck.State.Done
        assertEquals(4, done.total); assertEquals(4, done.failed); assertEquals(0, done.answered)
        assertTrue(done.errors.joinToString(), done.errors.any { it.contains("not a range answer") } && done.errors.any { it.contains("no answer was brought back") })
        // whatever it did, nothing is said to be found, and nothing was written
        Thread.sleep(300)
        assertNull(Breach.Stored.read(model.vault))
        assertTrue(Breach.report(model.vault).found.isEmpty())
        draw("10-page-failed") { com.eumeter.keys.ui.BreachPage(model) {} }
    }

    @Test fun aRightBeginningWithAnotherBeginningsAnswerReadsNotFound() {
        val token = setUp(); val origin = standIn(); on()
        assertTrue(model.breach.checkNow())
        val w = ask(JSONObject().put("op", "breachWork").put("token", token))
        val job = w.getString("job")
        val list = w.getJSONArray("prefixes")
        val mine = Breach.sha1Hex("password").substring(0, 5)
        for (i in 0 until list.length()) {
            val p = list.getString(i)
            // the carrier gives, for "password"'s beginning, the answer of a beginning that holds nothing of ours
            val body = if (p == mine) fetch(origin, "00000") else fetch(origin, p)
            assertTrue(ask(JSONObject().put("op", "breachAnswer").put("token", token).put("job", job).put("prefix", p).put("body", body)).optBoolean("taken"))
        }
        waitFor("kept") { Breach.report(model.vault).answered == 5 }
        // A LIMIT, PINNED: eusafe cannot tell. The breached password reads "not found"; the honest ones are as they are.
        assertEquals(0L, Breach.of(model.vault, model.vault.entry(uid("Mail"))!!)!!.count)
        assertEquals(listOf(uid("Forum")), Breach.report(model.vault).found.map { it.entry.uid })
    }

    @Test fun checkNowReachesAWaitingBrowserAtOnceAndAWaitWithNoWorkEndsByItself() {
        val token = setUp(); on()
        // spend the first quiet run's turn so that only the button gives work
        model.breach.wall = { now }; assertTrue(model.breach.checkNow()); model.breach.cancel()
        bridge.breachWaitMs = 4_000
        var got: JSONObject? = null
        val t0 = System.currentTimeMillis()
        val t = Thread { got = ask(JSONObject().put("op", "breachWork").put("token", token).put("wait", true)) }.also { it.start() }
        Thread.sleep(600); assertNull("held while there is nothing", got)
        assertTrue(model.breach.checkNow())
        t.join(3_000)
        assertNotNull(got); assertEquals(4, got!!.getJSONArray("prefixes").length()); assertTrue("at once (${System.currentTimeMillis() - t0} ms)", System.currentTimeMillis() - t0 < 2_500)
        model.breach.cancel()
        bridge.breachWaitMs = 700
        val t1 = System.currentTimeMillis()
        assertTrue(ask(JSONObject().put("op", "breachWork").put("token", token).put("wait", true)).optBoolean("none"))
        assertTrue((System.currentTimeMillis() - t1) in 600..3_000)
        assertTrue("without \"wait\" it answers at once", System.currentTimeMillis().let { s -> ask(JSONObject().put("op", "breachWork").put("token", token)); System.currentTimeMillis() - s } < 500)
    }

    /**
     * THE TWO REAL HALVES TOGETHER (only with EULOCK_E2E=1, as EubrowserEndToEndTest): this eusafe, a real headless
     * eubrowser on a copy of the engine with the layer as it is, and the harness's stand-in range server on 127.0.0.1.
     * The check is switched on only once the browser has named that stand-in.
     */
    @Test fun aRealEubrowserCarriesTheCheckToTheStandIn() {
        org.junit.Assume.assumeTrue(System.getenv("EULOCK_E2E") == "1")
        val harness = File("../eubrowser/desktop/tests/eulock_breach_test.py").absoluteFile
        org.junit.Assume.assumeTrue(harness.isFile)
        val engine = engineArgs()
        setUp()
        model.breach.wall = System::currentTimeMillis
        // as if the person had allowed eubrowser once (the harness's profile holds this token), on a socket of the harness's runtime folder
        bridge.stop()
        val runtime = tmp.newFolder("rt")
        bridge = Bridge(model, config, File(runtime, "eusafe/agent.sock").toPath(), raise = { raised++ })
        val hash = java.security.MessageDigest.getInstance("SHA-256").digest("test-token".toByteArray()).joinToString("") { "%02x".format(it) }
        bridge.update { it.copy(enabled = true, clients = listOf(BridgeSettings.Client("eubrowser", hash, 0))) }
        bridge.start()
        val log = File(runtime, "harness.log")
        // (not -I: the harness takes own_home.py from its own folder, which -I leaves out)
        val proc = ProcessBuilder(listOf("python3", "-E", "-s", harness.path, "--runtime", runtime.path) + engine).redirectErrorStream(true).redirectOutput(log).start()
        try {
            waitFor("the browser to name the stand-in", 180_000) { File(runtime, "breach.ready").exists() || !proc.isAlive }
            assertTrue(log.takeIf { it.exists() }?.readText().orEmpty(), File(runtime, "breach.ready").exists())
            assertNull("nothing was asked while the check was off", Breach.Stored.read(model.vault))
            on()
            assertTrue(model.breach.checkNow())
            waitFor("the answers", 120_000) { Breach.report(model.vault).answered == 5 }
        } finally {
            File(runtime, "breach.done").writeText("done")
            proc.waitFor()
        }
        val out = log.readText()
        println(out)
        assertEquals(out, 0, proc.exitValue())
        val asked = Regex("FETCHED (.*)").find(out)!!.groupValues[1].split(" ")
        assertEquals(listOf("password", "qwerty123", "kzqxjvwpbmtyh-7Q!", "Vq7-hx2-PLm-93s-Tz").map { Breach.sha1Hex(it).substring(0, 5) }.toSet(), asked.toSet())
        assertEquals("each once", 4, asked.size)
        val r = Breach.report(model.vault)
        assertEquals(setOf(uid("Mail"), uid("Shop"), uid("Forum")), r.found.map { it.entry.uid }.toSet())
        assertEquals(listOf(3_861_493L, 3_861_493L, 77L), r.found.map { it.result.count })
        val done = model.breach.state as BreachCheck.State.Done
        assertEquals(4, done.answered); assertEquals(0, done.failed)
    }

    @Test fun aDeviceWithNoCarrierIsToldSoAndStillShowsWhatAnotherFound() {
        val p = PhoneFlowTest.FakePhone(tmp.newFolder("p-config"), tmp.newFolder("p-data")).also { it.hasFinger = false }
        val m = LockModel(p, CoroutineScope(SupervisorJob() + Dispatchers.Default)).also { it.start() }
        waitFor("welcome") { m.screen == LockModel.Screen.Welcome }
        m.begin(null)
        m.startVault((m.screen as LockModel.Screen.Start).phrase, "271828".toCharArray(), finger = false)
        waitFor("open") { m.screen == LockModel.Screen.Open }
        assertNull(p.breachCarrier)
        runBlocking { m.saveNow(null, EntryDraft(title = "Mail", user = "me", password = "password")) }
        val salt = ByteArray(16) { 3 }
        runBlocking { m.changeNow { s -> Breach.keep(s, salt, mapOf(Breach.tagOf(salt, "password") to Breach.Result(12, now))) } }
        assertEquals(1, Breach.report(m.vault).found.size)
        draw("11-phone-page") { com.eumeter.keys.ui.BreachPage(m) {} }
        draw("12-phone-health") { com.eumeter.keys.ui.HealthPage(m, {}, {}) }
    }
}
