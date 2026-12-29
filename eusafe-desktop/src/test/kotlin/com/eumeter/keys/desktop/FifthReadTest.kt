package com.eumeter.keys.desktop

import com.eumeter.keys.core.DeviceRecord
import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.core.LocalSeals
import com.eumeter.keys.ui.LockModel
import com.eumeter.keys.ui.frontAsk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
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

/**
 * The fifth hostile read of the computer's eusafe (2026-12-25, docs/EUSAFE.md §14.49): each finding as the reader
 * did it, on a made-up vault in the test's own folders. Each fix was taken out once and its test seen to fail.
 */
class FifthReadTest {
    @get:Rule val tmp = TemporaryFolder()

    private lateinit var model: LockModel
    private lateinit var platform: DesktopPlatform
    private lateinit var bridge: Bridge
    private lateinit var config: File
    private lateinit var data: File
    private var raised = 0
    private var raisedToUnlock = 0
    private var resets = 0
    private val inside = "/opt/eubrowser/eubrowser (process 77)"
    private val look0 = Who.look

    @After fun stop() { runCatching { bridge.stop() }; Who.look = look0 }

    private fun waitFor(what: String, ms: Long = 20_000, cond: () -> Boolean) {
        val until = System.currentTimeMillis() + ms
        while (!cond()) { check(System.currentTimeMillis() < until) { stuck("timed out: $what") }; Thread.sleep(10) }
    }

    private fun newBridge() = Bridge(model, config, File(tmp.newFolder(), "eusafe/agent.sock").toPath(), raise = { raised++ }, raiseToUnlock = { raisedToUnlock++ })
        .also { it.onReset = { resets++ } }

    private fun newModel(sealed: Boolean = false): LockModel {
        platform = DesktopPlatform(config, data)
        if (sealed) platform.seal = DeviceSeal(config)
        return LockModel(platform, CoroutineScope(SupervisorJob() + Dispatchers.Default)).also { it.start() }
    }

    /** A vault opened by a passphrase with one login; no browser allowed yet. */
    private fun vault(sealed: Boolean = false) {
        config = tmp.newFolder("config"); data = tmp.newFolder("data")
        model = newModel(sealed)
        waitFor("welcome") { model.screen == LockModel.Screen.Welcome }
        model.begin(null)
        val p = (model.screen as LockModel.Screen.Start).phrase
        model.establish(p, tmp.newFolder("Sync").path, "Sync")
        waitFor("quick") { model.screen is LockModel.Screen.Quick }
        model.enrolQuick(p, "computer pass".toCharArray())
        waitFor("open") { model.screen == LockModel.Screen.Open }
        model.save(null, EntryDraft(title = "Bank", user = "me", password = "bank-pw", urls = listOf("https://bank.example.com"))) {}
        waitFor("saved") { model.vault.live.size == 1 }
    }

    private fun yesToPairing() = Thread { waitFor("ask") { model.pairAsk != null }; model.pairAsk!!.answer.complete(true) }.apply { isDaemon = true; start() }
    private fun lock() { model.lock(); waitFor("locked") { model.screen == LockModel.Screen.Locked && !model.busy } }
    private fun unlock() { model.unlockQuick("computer pass".toCharArray()); waitFor("open") { model.screen == LockModel.Screen.Open && !model.busy } }
    private fun sealedN(): Long = JSONObject(File(config, "bridge.json").readText()).let { if (it.optString("seal").isEmpty()) -1 else it.optLong("n") }
    private fun last(label: String): Long = runBlocking { model.changeNow { s -> LocalSeals.last(s.state, s.deviceId, label) } }!!

    /** Over the real socket, as a program of this account speaks to it: the kernel names this test's own Java. */
    private fun socket(req: JSONObject, b: Bridge = bridge): JSONObject =
        SocketChannel.open(StandardProtocolFamily.UNIX).use { c ->
            c.connect(UnixDomainSocketAddress.of(b.socketPath))
            c.write(ByteBuffer.wrap((req.toString() + "\n").toByteArray()))
            val out = java.io.ByteArrayOutputStream(); val buf = ByteBuffer.allocate(4096)
            while (true) { buf.clear(); val n = c.read(buf); if (n < 0) break; out.write(buf.array(), 0, n) }
            JSONObject(out.toString(Charsets.UTF_8).trim())
        }
    private fun secret(token: String) = JSONObject().put("op", "secret").put("token", token).put("url", "https://bank.example.com").put("id", model.vault.logins.single().uid)

    // ── finding 4: an answer is bound to the program, not to a string it carries ──

    @Test fun theKernelNamesTheOneProgramOfAConnection() {
        vault(); bridge = newBridge(); bridge.start()
        val me = ProcessHandle.current()
        SocketChannel.open(StandardProtocolFamily.UNIX).use { c ->
            c.connect(UnixDomainSocketAddress.of(bridge.socketPath))
            // (asked from this end: the other end of a connection made inside one process is that process too)
            val w = Who.of(c)!!
            assertEquals(me.pid(), w.pid); assertEquals(java.nio.file.Files.readSymbolicLink(java.nio.file.Path.of("/proc/self/exe")).toString(), w.exe)
            assertTrue(w.still())
            // the same number given to another process later, or the same process running another file: not the same
            assertFalse(Who(w.pid, "1", w.exe).still()); assertFalse(Who(w.pid, w.started, "/tmp/other").still())
            assertFalse("a process that is gone", Who(999_999_999, "5", "/usr/bin/x").still())
        }
        assertTrue("a call made inside eusafe", Who.INSIDE.still())
    }

    @Test fun aBrowsersTokenCountsOnlyFromTheProgramItWasGivenTo() {
        vault(); bridge = newBridge(); bridge.start()
        yesToPairing()
        val token = socket(JSONObject().put("op", "pair").put("name", "eubrowser")).getString("token")
        val mine = bridge.settings.clients.single().exe
        assertTrue("the program is kept with what was allowed: $mine", mine.startsWith("/") && File(mine).name.startsWith("java"))
        assertTrue("and is under the seal", JSONObject(File(config, "bridge.json").readText()).getJSONArray("clients").getJSONObject(0).getString("exe") == mine)
        assertEquals("bank-pw", socket(secret(token)).getString("password"))
        assertTrue(socket(JSONObject().put("op", "status").put("token", token)).getBoolean("paired"))

        // ANOTHER PROGRAM OF THE ACCOUNT, WITH THE TOKEN IT READ OUT OF THE BROWSER'S SETTINGS
        Who.look = { pid -> look0(pid).let { Who(it.pid, it.started, "/home/someone/.cache/thief") } }
        model.notice = null
        for (op in listOf("secret", "logins", "search", "save", "passkeys", "forms")) {
            val a = socket(secret(token).put("op", op).put("user", "x").put("password", "y").put("query", "bank"))
            assertEquals("$op: $a", "not-allowed", a.optString("error")); assertFalse(a.toString().contains("bank-pw"))
        }
        assertFalse("it is not told that the token is a good one", socket(JSONObject().put("op", "status").put("token", token)).optBoolean("paired"))
        assertTrue("said, in words that stay: ${model.notice}", model.noticeStays && model.notice!!.contains("/home/someone/.cache/thief") && model.notice!!.contains("given nothing"))
        assertEquals("nothing was saved by it", 1, model.vault.logins.size)
        // the browser itself goes on as before
        Who.look = look0
        assertEquals("bank-pw", socket(secret(token)).getString("password"))
    }

    @Test fun aProgramThatBecameAnotherWhileTheQuestionStoodIsAllowedNothing() {
        vault(); bridge = newBridge(); bridge.start()
        // asks as one program; the person reads that name; by the time they answer, the process runs another file
        val asked = CompletableDeferred<String?>()
        Thread {
            waitFor("ask") { model.pairAsk != null }
            asked.complete(model.pairAsk!!.program)
            Who.look = { pid -> look0(pid).let { Who(it.pid, it.started, "/home/someone/.cache/other") } }
            model.pairAsk!!.answer.complete(true)
        }.apply { isDaemon = true }.start()
        model.notice = null
        val a = socket(JSONObject().put("op", "pair").put("name", "eubrowser"))
        assertEquals(a.toString(), "declined", a.optString("error")); assertFalse(a.has("token"))
        assertTrue("the question named the one process that asked: ${runBlocking { asked.await() }}", runBlocking { asked.await() }!!.contains("(process ${ProcessHandle.current().pid()})"))
        assertTrue(bridge.settings.clients.isEmpty())
        assertTrue(model.notice, model.notice!!.contains("no longer the same program"))
    }

    // ── findings 5 and 8: what is kept about other programs ──

    @Test fun anOlderSealedFilePutBackIsNotBelievedAndEverySwitchGoesOff() {
        vault(); bridge = newBridge()
        val file = File(config, "bridge.json")
        yesToPairing(); val token = bridge.handle(JSONObject().put("op", "pair").put("name", "eubrowser")) { inside }.getString("token")
        bridge.update { it.copy(sshAgent = true, terminal = true) }
        waitFor("sealed") { sealedN() >= 1 && JSONObject(file.readText()).optBoolean("terminal") }
        val older = file.readText(); val olderN = sealedN()
        // the person takes the browser away and switches the SSH agent and the terminal command off
        bridge.update { it.copy(sshAgent = false, terminal = false, clients = emptyList()) }
        waitFor("sealed again") { sealedN() > olderN && !JSONObject(file.readText()).optBoolean("terminal") }
        assertEquals("the count is kept inside the vault", sealedN(), last(Bridge.LABEL))
        assertTrue("and the sealed text names this device and the count", sealedN() >= 2)
        newBridge().let { b -> assertTrue(b.trusted()); assertEquals(0, resets); assertTrue(b.settings.clients.isEmpty()) }

        // THE OLDER FILE, WITH ITS OWN GOOD SEAL, PUT BACK
        file.writeText(older); model.notice = null
        newBridge().let { b ->
            assertFalse("not believed", b.trusted())
            assertEquals("EVERY switch is off, the ones that used to be kept too", BridgeSettings.OFF, b.settings)
            assertFalse(b.settings.enabled || b.settings.offerSave || b.settings.inline || b.settings.suggest || b.settings.forms || b.settings.passkeys || b.settings.sshAgent || b.settings.terminal)
            assertEquals("off", b.handle(secret(token)) { inside }.optString("error"))
            assertEquals(1, resets); assertEquals(Bridge.NOT_OWN, model.notice); assertTrue(model.noticeStays)
            assertTrue("sealed anew, past both", sealedN() > last(Bridge.LABEL) - 1 && sealedN() > olderN + 1)
        }
        // the count in the file raised by hand does not help: the seal is over the count
        file.writeText(JSONObject(older).put("n", 99).toString()); resets = 0
        newBridge().let { b -> assertFalse(b.trusted()); assertEquals(BridgeSettings.OFF, b.settings); assertEquals(1, resets) }
    }

    @Test fun aFileSealedBeforeTheCountIsBelievedOnceAndItsBrowserAsksOnceMore() {
        vault()
        val file = File(config, "bridge.json")
        val token = "cd".repeat(32)
        val hash = java.security.MessageDigest.getInstance("SHA-256").digest(token.toByteArray()).joinToString("") { "%02x".format(it) }
        val before = BridgeSettings(enabled = true, sshAgent = true, clients = listOf(BridgeSettings.Client("eubrowser", hash, 5L)))
        val seal = runBlocking { model.changeNow { s -> s.localMac(Bridge.LABEL, before.sealTextV1().toByteArray()).joinToString("") { "%02x".format(it) } } }!!
        val old = JSONObject(before.toJson()).put("seal", seal).also { it.remove("n") }.toString()
        file.writeText(old); model.notice = null
        bridge = newBridge(); bridge.start()
        assertTrue("believed this once", bridge.trusted()); assertTrue(bridge.settings.sshAgent); assertEquals(0, resets); assertNull(model.notice)
        assertEquals(1L, sealedN()); assertEquals(1L, last(Bridge.LABEL))
        // the browser in it was allowed before eusafe kept which program it is: nothing on the token alone
        assertEquals("not-allowed", socket(secret(token)).optString("error"))
        assertTrue(model.notice, model.notice!!.contains("Connect it once more"))
        // its "connect": one question, naming the program; it keeps its token and its one line
        yesToPairing()
        val a = socket(JSONObject().put("op", "pair").put("name", "eubrowser").put("token", token))
        assertTrue(a.toString(), a.getBoolean("ok")); assertFalse(a.has("token"))
        assertEquals(1, bridge.settings.clients.size); assertTrue(bridge.settings.clients.single().exe.startsWith("/"))
        assertEquals("bank-pw", socket(secret(token)).getString("password"))
        // and the old file is an old file from now on
        waitFor("sealed") { sealedN() >= 2 }
        file.writeText(old)
        newBridge().let { b -> assertFalse(b.trusted()); assertEquals(BridgeSettings.OFF, b.settings) }
    }

    /** Finding 8: allowing a browser while eusafe was locked wrote the file unsealed, and the next unlock called it "changed from outside". */
    @Test fun aBrowserAskingWhileEusafeIsLockedIsAskedAboutOnceItIsOpenAndNothingIsBlamed() {
        vault(); bridge = newBridge()
        lock(); model.notice = null
        // never unlocked: nothing is asked, nothing written
        bridge.pairMs = 300
        assertEquals("locked", bridge.handle(JSONObject().put("op", "pair").put("name", "eubrowser")) { inside }.optString("error"))
        assertEquals(1, raisedToUnlock); assertNull(model.pairAsk); assertFalse(File(config, "bridge.json").exists()); assertNull(model.attention)
        // unlocked while it waits: the question comes then
        bridge.pairMs = 20_000
        Thread { waitFor("asked to unlock") { model.attention?.contains("eubrowser asks to be connected") == true }; unlock(); waitFor("ask") { model.pairAsk != null }; model.pairAsk!!.answer.complete(true) }.apply { isDaemon = true }.start()
        val token = bridge.handle(JSONObject().put("op", "pair").put("name", "eubrowser")) { inside }.getString("token")
        waitFor("sealed") { sealedN() >= 1 }
        assertTrue(bridge.trusted()); assertEquals(0, resets); assertNull("nothing is said of a change from outside", model.notice)
        lock(); unlock()
        newBridge().let { b -> assertTrue(b.trusted()); assertEquals("bank-pw", b.handle(secret(token)) { inside }.optString("password")); assertEquals(0, resets); assertNull(model.notice) }
    }

    // ── finding 6: this computer's record ──

    @Test fun howLongUntilItLocksAndTheBreachCheckAreBelievedOnlyUnderTheSeal() {
        vault(sealed = true)
        val seal = platform.seal!!; val record = File(config, "device.json"); val kept = File(config, "device-seal.json")
        val now: (() -> Unit) -> Unit = { it() }
        fun settled() { waitFor("settled") { !model.busy }; Thread.sleep(50) }
        assertFalse("before the vault was asked, the check is off whatever the file says", platform.loadDevice()!!.breachOn)
        model.notice = null
        seal.look(model, now); settled()
        assertEquals(10 to false, seal.believed); assertTrue(kept.isFile); assertEquals(1L, last(DeviceSeal.LABEL)); assertNull(model.notice)
        // the person's own change, in Settings: sealed at once
        // (off the model's own thread, as the running program does it)
        seal.sealSoon = { Thread { seal.look(model, now) }.apply { isDaemon = true }.start() }
        model.setLockMinutes(30); waitFor("sealed") { JSONObject(kept.readText()).optInt("lockMinutes") == 30 }
        assertEquals(30 to false, seal.believed); waitFor("counted") { last(DeviceSeal.LABEL) == 2L }; assertNull(model.notice)
        val olderSeal = kept.readText()
        model.setLockMinutes(15); waitFor("sealed") { JSONObject(kept.readText()).optInt("lockMinutes") == 15 }; settled()

        // WRITTEN FROM OUTSIDE UNDER A RUNNING EUSAFE: read through what eusafe believes, said, and put back
        fun tamper(f: (JSONObject) -> Unit) { record.writeText(JSONObject(record.readText()).also(f).toString()) }
        tamper { it.put("lockMinutes", 60).put("breachOn", true) }
        platform.loadDevice()!!.let { assertEquals(15, it.lockMinutes); assertFalse(it.breachOn) }
        seal.look(model, now); settled()
        assertEquals(DeviceSeal.CHANGED, model.notice); assertEquals(15, model.record!!.lockMinutes); assertFalse(model.record!!.breachOn)
        DeviceRecord.parse(record.readText())!!.let { assertEquals("the file is put back", 15, it.lockMinutes); assertFalse(it.breachOn) }

        // WRITTEN WHILE EUSAFE WAS NOT RUNNING: the next start reads the seal
        tamper { it.put("lockMinutes", 60).put("breachOn", true) }
        model = newModel(sealed = true); waitFor("locked") { model.screen == LockModel.Screen.Locked }
        assertFalse("locked: the check is off", model.record!!.breachOn); assertFalse(platform.loadDevice()!!.breachOn)
        unlock(); model.notice = null
        platform.seal!!.look(model, now); settled()
        assertEquals(15 to false, platform.seal!!.believed); assertEquals(DeviceSeal.CHANGED, model.notice)
        waitFor("put back") { model.record!!.lockMinutes == 15 && !model.record!!.breachOn && DeviceRecord.parse(record.readText())!!.lockMinutes == 15 }

        // AN OLDER SEAL PUT BACK WITH THE RECORD: not believed; the check is off and it is said
        kept.writeText(olderSeal); tamper { it.put("lockMinutes", 30).put("breachOn", true) }
        model = newModel(sealed = true); waitFor("locked") { model.screen == LockModel.Screen.Locked }
        unlock(); model.notice = null
        platform.seal!!.look(model, now); settled()
        assertEquals(false, platform.seal!!.believed!!.second); assertEquals(DeviceSeal.NOT_OWN_ON, model.notice); assertFalse(model.record!!.breachOn)
        assertTrue("sealed anew, past the vault's count", JSONObject(kept.readText()).getLong("n") >= 4)

        // NO SEAL AT ALL AND THE CHECK MARKED ON (the reader's own try): off, said, and nothing asked on the file's word
        kept.delete(); tamper { it.put("breachOn", true) }
        model = newModel(sealed = true); waitFor("locked") { model.screen == LockModel.Screen.Locked }
        unlock(); model.notice = null
        assertFalse(model.record!!.breachOn)
        platform.seal!!.look(model, now); settled()
        assertEquals(DeviceSeal.NOT_OWN_ON, model.notice); assertFalse(model.record!!.breachOn); assertFalse(platform.loadDevice()!!.breachOn)
        // switched on by the person: believed from then on, through a lock and a new start
        val s = platform.seal!!
        s.sealSoon = { Thread { s.look(model, now) }.apply { isDaemon = true }.start() }
        model.notice = null
        model.setBreachOn(true); waitFor("sealed on") { JSONObject(kept.readText()).optBoolean("breachOn") }; settled()
        model = newModel(sealed = true); waitFor("locked") { model.screen == LockModel.Screen.Locked }
        assertFalse("locked: off, until the vault says otherwise", model.record!!.breachOn)
        // a wrong try while locked writes the record: what the file says of the check is not turned off by the way
        model.unlockQuick("not the passphrase".toCharArray()); waitFor("refused") { !model.busy && model.screen == LockModel.Screen.Locked }
        assertTrue("the file still says on", DeviceRecord.parse(record.readText())!!.breachOn)
        unlock(); model.notice = null
        platform.seal!!.look(model, now); settled()
        waitFor("on again") { model.record!!.breachOn }; assertNull("and nothing is called changed from outside", model.notice)
    }

    @Test fun aLockTimeThePageDoesNotOfferIsNeverRead() {
        val r = DeviceRecord("d", "k", lockMinutes = 15)
        for (bad in listOf(1_000_000, 0, -1, 61, 7)) assertEquals("$bad", 5, DeviceRecord.parse(JSONObject(r.toJson()).put("lockMinutes", bad).toString())!!.lockMinutes)
        for (ok in DeviceRecord.LOCK_CHOICES) assertEquals(ok, DeviceRecord.parse(JSONObject(r.toJson()).put("lockMinutes", ok).toString())!!.lockMinutes)
        assertEquals("the page offers exactly these", DeviceRecord.LOCK_CHOICES, com.eumeter.keys.ui.LOCK_MINUTES)
    }

    // ── finding 13: what a yes leaves in memory ends with the lock ──

    @Test fun whatAYesLeftInMemoryEndsWithTheLock() {
        vault(); bridge = newBridge()
        yesToPairing(); val token = bridge.handle(JSONObject().put("op", "pair").put("name", "eubrowser")) { inside }.getString("token")
        val made = bridge.handle(JSONObject().put("op", "suggest").put("token", token).put("url", "https://shop.example.com").put("make", true)) { inside }
        assertTrue(made.toString(), made.has("candidate")); assertTrue(bridge.remembered > 0)
        lock(); unlock()
        bridge.handle(JSONObject().put("op", "status").put("token", token)) { inside }
        assertEquals("nothing suggested, given or said yes to before the lock is remembered after it", 0, bridge.remembered)
        assertEquals("no-such-suggestion", bridge.handle(JSONObject().put("op", "hold").put("token", token).put("url", "https://shop.example.com").put("id", made.getJSONObject("candidate").getString("id"))) { inside }.optString("error"))
    }

    // ── finding 7, the computer's side: a copy by selection is eusafe's own copy ──

    @Test fun aCopyBySelectionInAWindowOrADialogIsEusafesOwnCopy() {
        vault()
        val clip = java.awt.datatransfer.Clipboard("made-up"); platform.clipboard = { clip }; platform.clearTickMs = 20
        var root: androidx.compose.ui.platform.ClipboardManager? = null; var dialog: androidx.compose.ui.platform.ClipboardManager? = null
        val scene = androidx.compose.ui.ImageComposeScene(600, 400)
        try {
            scene.setContent {
                ownText(model) {
                    root = androidx.compose.ui.platform.LocalClipboardManager.current
                    com.eumeter.keys.ui.AlertDialog(onDismissRequest = {}, confirmButton = {},
                        text = { dialog = androidx.compose.ui.platform.LocalClipboardManager.current; androidx.compose.material3.Text("made-up") })
                }
            }
            scene.render()
            assertTrue("the window's clipboard is eusafe's own", root is com.eumeter.keys.ui.OwnClipboard)
            assertTrue("and a dialog's, which Compose gives its own afresh", dialog is com.eumeter.keys.ui.OwnClipboard)
            // what Ctrl+C on a selection calls
            dialog!!.setText(androidx.compose.ui.text.AnnotatedString("picked-by-selection"))
            val held = clip.getContents(null)
            assertTrue("marked for a clipboard history as a secret", held is DesktopPlatform.SecretSelection)
            assertEquals("picked-by-selection", clip.getData(java.awt.datatransfer.DataFlavor.stringFlavor))
            assertTrue(model.notice, model.notice!!.startsWith("Copied"))
            // cleared at the lock, as a copy by the icon is
            lock()
            waitFor("cleared at the lock") { clip.getData(java.awt.datatransfer.DataFlavor.stringFlavor) == "" }
            // and at the clearing time
            unlock(); platform.steady = { 0L }
            root!!.setText(androidx.compose.ui.text.AnnotatedString("picked-again")); assertEquals("picked-again", clip.getData(java.awt.datatransfer.DataFlavor.stringFlavor))
            platform.steady = { 10_000_000L }
            waitFor("cleared at its time") { clip.getData(java.awt.datatransfer.DataFlavor.stringFlavor) == "" }
        } finally { scene.close() }
        // every window of the running program stands inside it
        val main = File("src/main/kotlin/com/eumeter/keys/desktop/Main.kt").readText()
        assertEquals("the three windows", 3, Regex("""\bownText\(model\) \{""").findAll(main).count())
    }

    // ── finding 12, the computer's side: what a page hands over is kept clean and short ──

    @Test fun whatAPageHandsOverToBeSavedIsCleanedAndBounded() {
        vault(); bridge = newBridge()
        yesToPairing(); val token = bridge.handle(JSONObject().put("op", "pair").put("name", "eubrowser")) { inside }.getString("token")
        fun save(user: String, pw: String, title: String? = null) = bridge.handle(JSONObject().put("op", "save").put("token", token).put("url", "https://shop.example.com")
            .put("user", user).put("password", pw).also { if (title != null) it.put("title", title) }) { inside }
        assertEquals("too-long", save("me", "p".repeat(Bridge.MAX_PASSWORD + 1)).optString("error"))
        assertEquals(1, model.vault.logins.size)
        assertEquals("added", save("a\u202Eb\u0000c\nd" + "x".repeat(2000), "pw-1", "Shop\u202E\u0007 one").optString("saved"))
        waitFor("saved") { model.vault.logins.size == 2 }
        val e = model.vault.logins.first { it.current.urls.any { u -> "shop.example.com" in u } }.current
        assertEquals("the one cleaner of eusafe-core", com.eumeter.keys.core.Shown.kept("a\u202Eb\u0000c\nd" + "x".repeat(2000), Bridge.MAX_WORD), e.user)
        assertTrue(e.user.length <= Bridge.MAX_WORD && e.user.none { it == '\u202E' || it == '\u0000' || it == '\n' })
        assertTrue(e.title, e.title.none { it == '\u202E' || it == '\u0007' })
        assertEquals("the password itself is kept as typed", "pw-1", e.password)
    }

    // ── finding 9: one question at a time ──

    @Test fun oneQuestionIsInFrontAtATimeAndItNeverChangesWhileItStands() {
        vault()
        val ssh = LockModel.SshAsk("laptop", "Ed25519", "SHA256:x", "/usr/bin/ssh (process 4)", "a sign-in", true, CompletableDeferred())
        val sec = LockModel.SecretAsk("Bank", "Bank", "its password", "/usr/bin/bash (process 5)", CompletableDeferred())
        model.secretAsk = sec; assertTrue(model.frontAsk === sec)
        model.sshAsk = ssh; assertTrue("the earlier kind in the order stands in front", model.frontAsk === ssh)
        val pair = LockModel.PairAsk("eubrowser", CompletableDeferred(), "/opt/x (process 6)")
        model.pairAsk = pair; assertTrue(model.frontAsk === pair)
        model.pairAsk = null; assertTrue(model.frontAsk === ssh)
        model.sshAsk = null; assertTrue(model.frontAsk === sec)
        model.secretAsk = null; assertNull(model.frontAsk)
        // the page draws only the one in front, and arms its answers anew for each (eusafe-ui Settings.kt `Asks`)
        val page = File("../eusafe-ui/kotlin/com/eumeter/keys/ui/Settings.kt").readText()
        assertTrue("LaunchedEffect(front) { model.askFront() }" in page || "model.askFront()" in page)
        for (kind in listOf("pairAsk", "passkeyAsk", "sshAsk", "secretAsk", "fillAsk")) assertTrue(kind, "model.$kind?.takeIf { it === front }" in page)
    }

    // ── findings 1 and 2: one rule for what is asked from outside ──

    @Test fun quickFindsKeysThatGiveAreNotLiveForAMomentAfterItComesUp() {
        assertFalse(QuickFinder.armed(1_000, 1_000)); assertFalse(QuickFinder.armed(1_000, 1_000 + LockModel.ASK_ARM_MS - 1))
        assertTrue(QuickFinder.armed(1_000, 1_000 + LockModel.ASK_ARM_MS))
        val page = File("src/main/kotlin/com/eumeter/keys/desktop/QuickFind.kt").readText()
        assertTrue("the page asks it before Enter and before a row's press", page.split("armed()").size >= 4)
    }

    @Test fun aBackupSwitchTurnedOverTheSocketIsSaid() {
        assertNull(SafeStay.switched(mapOf("eumeter" to true), mapOf("eumeter" to true)))
        val said = SafeStay.switched(mapOf("eumeter" to true, "eubooks" to false, com.eumeter.keys.ui.ProtectSwitches.CARRY to true),
            mapOf("eumeter" to false, "eubooks" to true, com.eumeter.keys.ui.ProtectSwitches.CARRY to false))!!
        assertTrue(said, "switched OFF: the backup of eumeter, carrying the backups with eusync" in said && "switched on: the backup of eubooks" in said && "from outside eusafe's window" in said)
        assertFalse('\u2014' in said)
        val main = File("src/main/kotlin/com/eumeter/keys/desktop/Main.kt").readText()
        assertTrue("the running program says it", "SafeStay.switched(" in main && "?.let(model::fail)" in main)
    }

    @Test fun anEndFromOutsideIsSaidOnceAtTheNextStart() {
        val dir = tmp.newFolder("ended")
        val e = SafeStay.EndedOutside(dir) { 1_797_700_000_000 }
        assertNull("the person's own Quit leaves nothing to say", e.said())
        e.note("the family's socket (an update of eusafe asks this way)")
        assertEquals("owner only", "rw-------", java.nio.file.attribute.PosixFilePermissions.toString(java.nio.file.Files.getPosixFilePermissions(File(dir, "ended-outside").toPath())))
        val said = SafeStay.EndedOutside(dir).said()!!
        assertTrue(said, said.startsWith("eusafe was ended on ") && "by the family's socket" in said && "nothing could ask it" in said)
        assertNull("once", SafeStay.EndedOutside(dir).said())
        File(dir, "ended-outside").writeText("1797700000000|x\u202Ey\nz\n"); assertFalse(SafeStay.EndedOutside(dir).said()!!.contains('\u202E'))
        val main = File("src/main/kotlin/com/eumeter/keys/desktop/Main.kt").readText()
        for (way in listOf("onOpenOutside = ", "onQuitOutside = ", "ended.note(")) assertTrue(way, way in main)
        assertTrue("every way in from outside goes through the one rule", main.split("SafeStay.askedFor(").size >= 5)
    }

    // ── finding 14: what a restore writes is the owner's alone ──

    @Test fun whatABackupGivesBackIsClosedToOtherAccounts() {
        val into = tmp.newFolder("restored")
        java.nio.file.Files.setPosixFilePermissions(into.toPath(), java.nio.file.attribute.PosixFilePermissions.fromString("rwxr-xr-x"))
        val sink = DesktopProtect(tmp.newFolder("pdata")).emptyFolder(into.path)!!
        sink.write("eumeter/notes/one.txt", "made-up".byteInputStream()); sink.write("top.txt", "x".byteInputStream())
        fun mode(f: File) = java.nio.file.attribute.PosixFilePermissions.toString(java.nio.file.Files.getPosixFilePermissions(f.toPath()))
        assertEquals("rwx------", mode(into)); assertEquals("rwx------", mode(File(into, "eumeter"))); assertEquals("rwx------", mode(File(into, "eumeter/notes")))
        assertEquals("rw-------", mode(File(into, "eumeter/notes/one.txt"))); assertEquals("rw-------", mode(File(into, "top.txt")))
        assertEquals("made-up", File(into, "eumeter/notes/one.txt").readText())
    }
}
