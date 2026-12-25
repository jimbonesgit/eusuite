package com.eumeter.keys.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import com.eumeter.keys.core.DeviceRecord
import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.core.Layout
import com.eumeter.keys.core.LocalSeals
import com.eumeter.keys.core.SshWire
import com.eumeter.keys.ui.DeviceUse
import com.eumeter.keys.ui.LockModel
import com.eumeter.keys.ui.LockPlatform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * The seventh hostile read's findings on the computer (2026-12-25, docs/EUSAFE.md §14.50): which program is asked by
 * its file and not by its name, what "never sealed" means, what holds while the vault cannot be written, and what
 * keeps eusafe open. A made-up vault in the test's own folders; the programs that ask are this test's own.
 */
class SeventhReadTest {
    @get:Rule val tmp = TemporaryFolder()

    private lateinit var model: LockModel
    private lateinit var platform: DesktopPlatform
    private lateinit var bridge: Bridge
    private lateinit var config: File
    private lateinit var data: File
    private lateinit var sync: File
    private var resets = 0
    private val look0 = Who.look
    private val ended = ArrayList<Process>()
    private val stops = ArrayList<() -> Unit>()

    @After fun stop() { stops.forEach { runCatching(it) }; Who.look = look0; ended.forEach { it.destroyForcibly(); it.waitFor(5, TimeUnit.SECONDS) } }

    private fun waitFor(what: String, ms: Long = 20_000, cond: () -> Boolean) {
        val until = System.currentTimeMillis() + ms
        while (!cond()) { check(System.currentTimeMillis() < until) { stuck("timed out: $what") }; Thread.sleep(10) }
    }
    private fun newBridge() = Bridge(model, config, File(tmp.newFolder(), "eusafe/agent.sock").toPath(), raise = {}).also { b -> b.onReset = { resets++ }; stops += { b.stop() } }
    private fun newModel(): LockModel {
        platform = DesktopPlatform(config, data).also { it.seal = DeviceSeal(config) }
        return LockModel(platform, CoroutineScope(SupervisorJob() + Dispatchers.Default)).also { it.start() }
    }
    private fun vault() {
        config = tmp.newFolder("config"); data = tmp.newFolder("data"); sync = tmp.newFolder("Sync")
        model = newModel(); waitFor("welcome") { model.screen == LockModel.Screen.Welcome }
        model.begin(null); val p = (model.screen as LockModel.Screen.Start).phrase
        words = p.words().joinToString(" ")
        model.establish(p, sync.path, "Sync"); waitFor("quick") { model.screen is LockModel.Screen.Quick }
        model.enrolQuick(p, "computer pass".toCharArray()); waitFor("open") { model.screen == LockModel.Screen.Open }
        model.save(null, EntryDraft(title = "Bank", user = "me", password = "bank-pw", urls = listOf("https://bank.example.com"))) {}
        waitFor("saved") { model.vault.live.size == 1 }
    }
    private var words = ""
    /** eusafe quit and started again, and unlocked. */
    private fun again() {
        model.lock(); waitFor("locked") { model.screen == LockModel.Screen.Locked && !model.busy }
        model = newModel(); waitFor("locked") { model.screen == LockModel.Screen.Locked && !model.busy }
        model.unlockQuick("computer pass".toCharArray()); waitFor("open") { model.screen == LockModel.Screen.Open && !model.busy }
        model.notice = null; resets = 0
    }
    /** The vault as a newer eusafe left it: this one may only read it. [back]: this one's again. */
    private fun readOnly(on: Boolean) {
        val h = File(sync, "eulock/${Layout.HEADER}")
        h.writeText(h.readText().let { if (on) it.replace("\"format\": 1", "\"format\": 2") else it.replace("\"format\": 2", "\"format\": 1") })
        again(); assertEquals(on, model.readOnly)
    }
    private fun last(label: String): Long = runBlocking { model.changeNow { s -> LocalSeals.last(s.state, s.deviceId, label) } }!!
    private val file get() = File(config, "bridge.json")
    private fun fileN() = JSONObject(file.readText()).let { if (it.optString("seal").isEmpty()) -1L else it.getLong("n") }
    private fun hashOf(token: String) = java.security.MessageDigest.getInstance("SHA-256").digest(token.toByteArray()).joinToString("") { "%02x".format(it) }
    private val now: (() -> Unit) -> Unit = { it() }

    // ── finding 4: by the file, not by the name ──

    private fun python(): String { val p = File("/usr/bin/python3"); assumeTrue("no python3 here", p.canExecute()); return p.toPath().toRealPath().toString() }
    private val ask = "import socket,sys\nfor l in sys.stdin:\n p,_,m=l.rstrip('\\n').partition(' ')\n s=socket.socket(socket.AF_UNIX); s.settimeout(30); s.connect(p); s.sendall(bytes.fromhex(m)); d=b''\n" +
        " while True:\n  try: c=s.recv(4096)\n  except OSError: break\n  if not c: break\n  d+=c\n  if len(d)>=5 and d[:1]==b'\\0' and len(d)>=4+int.from_bytes(d[:4],'big'): break\n s.close(); print(d.hex() or '-',flush=True)\n"
    /** A program of the account that sends what it is told to a socket and says what came back. */
    private inner class Asker(p: ProcessBuilder) {
        val process: Process = p.redirectErrorStream(true).start().also { ended += it }
        private val out = process.inputStream.bufferedReader()
        fun send(at: java.nio.file.Path, bytes: ByteArray): ByteArray {
            process.outputStream.write("$at ${bytes.joinToString("") { "%02x".format(it) }}\n".toByteArray()); process.outputStream.flush()
            val said = out.readLine() ?: "-"
            check(said == "-" || said.matches(Regex("([0-9a-f]{2})+"))) { said }
            return if (said == "-") ByteArray(0) else ByteArray(said.length / 2) { said.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        }
        fun json(at: java.nio.file.Path, o: JSONObject): JSONObject = JSONObject(String(send(at, (o.toString() + "\n").toByteArray())))
    }
    private val over = "/usr/bin/xz"
    /** The reader's trick: python bound over [over] in mounts of its own, and started under that name. */
    private fun arranged(): Asker {
        assumeTrue("no unshare, or no $over, here", File("/usr/bin/unshare").canExecute() && File(over).isFile && File(over).toPath().toRealPath().toString() == over)
        val trial = ProcessBuilder("/usr/bin/unshare", "-Urm", "sh", "-c", "mount --bind \"$1\" \"$2\" && echo up", "sh", python(), over).redirectErrorStream(true).start()
        val said = trial.inputStream.bufferedReader().readText().trim(); trial.waitFor()
        if (said != "up") System.err.println("SKIPPED: this computer does not let a program make mounts of its own: $said")
        assumeTrue("SKIPPED: this computer does not let a program make mounts of its own: $said", said == "up")
        return Asker(ProcessBuilder("/usr/bin/unshare", "-Urm", "sh", "-c", "mount --bind \"$1\" \"$2\" && exec \"$2\" -c \"$3\"", "sh", python(), over, ask))
    }
    private fun secret(token: String) = JSONObject().put("op", "secret").put("token", token).put("url", "https://bank.example.com").put("id", model.vault.logins.single().uid)

    /** The browser's door: its token from a program that is only CALLED the browser gives nothing; the program itself is answered. */
    @Test fun aProgramThatArrangedTheBrowsersNameIsGivenNothing() {
        vault(); bridge = newBridge(); bridge.start()
        val token = "ab".repeat(32)
        fun allow(exe: String) { assertTrue(bridge.trusted()); bridge.update { it.copy(enabled = true, clients = listOf(BridgeSettings.Client("eubrowser", hashOf(token), 5, exe))) }; assertTrue(bridge.trusted()) }
        // (the way there is sound: the program that was allowed, run plainly, gets its login)
        allow(python())
        val plain = Asker(ProcessBuilder(python(), "-c", ask))
        plain.json(bridge.socketPath, secret(token)).let { assertEquals(it.toString(), "bank-pw", it.optString("password")) }

        allow(over); val fake = arranged()
        model.notice = null
        for (op in listOf("secret", "logins", "search", "save", "check")) {
            val a = fake.json(bridge.socketPath, secret(token).put("op", op).put("user", "x").put("password", "y").put("query", "bank"))
            assertEquals("$op: $a", "not-allowed", a.optString("error")); assertFalse(a.toString().contains("bank-pw"))
        }
        assertEquals("the kernel does call it that", over, Who.look(fake.process.pid()).exe)
        assertFalse(fake.json(bridge.socketPath, JSONObject().put("op", "status").put("token", token)).optBoolean("paired"))
        assertTrue("said, and not as if that program had asked: ${model.notice}", model.noticeStays && "sandbox or container of its own" in model.notice!! && "given nothing" in model.notice!!)
        // connecting: not asked about, whatever name it came under
        model.notice = null
        val p = fake.json(bridge.socketPath, JSONObject().put("op", "pair").put("name", "eubrowser"))
        assertEquals(p.toString(), "sandboxed", p.optString("error")); assertNull(model.pairAsk)
        assertTrue(model.notice, "Flatpak or a Snap cannot be connected" in model.notice!!)
        assertEquals("nobody was added", 1, bridge.settings.clients.size)
    }

    @Test fun sshAndTheTerminalCommandRefuseAProgramWithAnArrangedName() {
        vault()
        val run = tmp.newFolder("run")
        val agent = SshAgent(model, File(run, "eusafe/ssh.sock").toPath()).also { it.unlockMs = 300; it.askMs = 1_500 }
        val door = SecretDoor(model, File(run, "eusafe/cli.sock").toPath()).also { it.unlockMs = 300; it.askMs = 1_500 }
        stops += { agent.stop() }; stops += { door.stop() }
        agent.start(); door.start()
        val list = SshWire.Writer().u32(1).raw(byteArrayOf(11)).done()
        val get = JSONObject().put("get", "Bank")
        val asked = java.util.concurrent.CopyOnWriteArrayList<LockModel.SecretAsk>()
        val person = Thread { try { while (true) { model.secretAsk?.let { a -> if (asked.none { it === a }) { asked += a; a.answer.complete(true) } }; Thread.sleep(10) } } catch (_: InterruptedException) {} }.apply { isDaemon = true; start() }
        stops += { person.interrupt() }
        // run plainly: ssh's listing is answered, and the command is asked about by its own name
        val plain = Asker(ProcessBuilder(python(), "-c", ask))
        assertTrue("the agent answers", plain.send(agent.socketPath, list).isNotEmpty())
        assertEquals("bank-pw", plain.json(door.socketPath, get).optString("value"))
        assertEquals(1, asked.size); assertTrue(asked[0].asker, asked[0].asker!!.startsWith(python() + " (process ${plain.process.pid()})"))
        // under an arranged name: neither, no question comes up, and it is said
        val fake = arranged(); model.notice = null
        assertEquals("no answer at all", 0, fake.send(agent.socketPath, list).size)
        assertTrue(model.notice, "SSH agent for a key" in model.notice!! && "sandbox or container of its own" in model.notice!!)
        model.notice = null
        assertFalse(fake.json(door.socketPath, get).optBoolean("ok"))
        assertEquals("nobody was asked", 1, asked.size); assertTrue(model.notice, "A command asked eusafe for a secret" in model.notice!!)
        // where such a program started the one that asks, the question's chain does not give it that name either
        val chain = Askers.chain(fake.process.pid(), parentOf = { null })!!
        assertTrue(chain, chain.startsWith("a program in a sandbox or container of its own, called $over in there")); assertNull(Peers.one(chain))
    }

    /** A question can stand for two minutes: the answer leaves only if the asker is still the browser then. */
    @Test fun theAskerIsLookedAtAgainWhenTheAnswerLeaves() {
        vault(); bridge = newBridge(); bridge.start()
        val token = "ab".repeat(32)
        assertTrue(bridge.trusted()); bridge.update { it.copy(enabled = true, clients = listOf(BridgeSettings.Client("eubrowser", hashOf(token), 5, python()))) }
        val asker = Asker(ProcessBuilder(python(), "-c", ask))
        var become = true
        val person = Thread { try { while (true) { model.fillAsk?.let { q ->
            if (become) Who.look = { pid -> look0(pid).let { Who(it.pid, it.started, it.exe, "1:2") } }     // (it runs another file by now)
            q.answer.complete(true) }; Thread.sleep(10) } } catch (_: InterruptedException) {} }.apply { isDaemon = true; start() }
        stops += { person.interrupt() }
        val elsewhere = secret(token).put("url", "https://other.example.org").put("elsewhere", true)
        asker.json(bridge.socketPath, elsewhere).let { assertEquals(it.toString(), "not-allowed", it.optString("error")); assertFalse("bank-pw" in it.toString()) }
        become = false; Who.look = look0
        asker.json(bridge.socketPath, elsewhere).let { assertEquals("the same, still the browser: $it", "bank-pw", it.optString("password")) }
    }

    @Test fun aBrowserReplacedUnderItselfIsToldToStartAgainAndNotCalledAThief() {
        vault(); bridge = newBridge(); bridge.start()
        val at = File(tmp.root, "browser"); File(python()).copyTo(at); at.setExecutable(true)
        val token = "ab".repeat(32)
        assertTrue(bridge.trusted()); bridge.update { it.copy(enabled = true, clients = listOf(BridgeSettings.Client("eubrowser", hashOf(token), 5, at.path))) }
        val asker = Asker(ProcessBuilder(at.path, "-c", ask))
        assertEquals("bank-pw", asker.json(bridge.socketPath, secret(token)).optString("password"))
        val next = File(tmp.root, "next"); File(python()).copyTo(next); next.setExecutable(true); assertTrue(next.renameTo(at))
        model.notice = null
        assertEquals("not-allowed", asker.json(bridge.socketPath, secret(token)).optString("error"))
        assertTrue(model.notice, "was updated" in model.notice!! && "start it again" in model.notice!! && "another program" !in model.notice!!)
        assertEquals("replaced", asker.json(bridge.socketPath, JSONObject().put("op", "pair").put("name", "eubrowser")).optString("error")); assertNull(model.pairAsk)
        // started again, it is the browser
        assertEquals("bank-pw", Asker(ProcessBuilder(at.path, "-c", ask)).json(bridge.socketPath, secret(token)).optString("password"))
    }

    // ── finding 7: "never sealed" is what the vault says ──

    @Test fun withTheSealFileDeletedALockTimeFromOutsideIsNotBelieved() {
        vault(); val record = File(config, "device.json"); val kept = File(config, "device-seal.json")
        platform.seal!!.look(model, now); assertEquals(1L, last(DeviceSeal.LABEL))
        model.lock(); waitFor("locked") { model.screen == LockModel.Screen.Locked && !model.busy }
        kept.delete(); record.writeText(JSONObject(record.readText()).put("lockMinutes", 60).toString())
        again(); platform.seal!!.look(model, now)
        assertEquals(DeviceSeal.UNKNOWN_LOCK to false, platform.seal!!.believed); assertEquals(DeviceSeal.NOT_OWN, model.notice)
        waitFor("shown") { model.record!!.lockMinutes == 5 }; assertEquals(5, DeviceRecord.parse(record.readText())!!.lockMinutes)
        // a shorter one is no gain to anybody and stays; still said
        waitFor("quiet") { !model.busy }; kept.delete(); record.writeText(JSONObject(record.readText()).put("lockMinutes", 1).toString())
        again(); platform.seal!!.look(model, now)
        assertEquals(1 to false, platform.seal!!.believed); assertEquals(DeviceSeal.NOT_OWN, model.notice)
    }

    /** A computer set up again from the 24 words is a new device to the vault; a file kept from before the count is not believed by it once more. */
    @Test fun aFileFromBeforeTheCountIsBelievedOncePerVault() {
        vault()
        val before = BridgeSettings(enabled = true, sshAgent = true, clients = listOf(BridgeSettings.Client("eubrowser", hashOf("cd"), 5L)))
        val seal = runBlocking { model.changeNow { s -> s.localMac(Bridge.LABEL, before.sealTextV1().toByteArray()).joinToString("") { "%02x".format(it) } } }!!
        val old = JSONObject(before.toJson()).put("seal", seal).also { it.remove("n") }.toString()
        file.writeText(old)
        newBridge().let { assertTrue("believed the one time", it.trusted()); assertTrue(it.settings.sshAgent) }
        val was = model.record!!.deviceId
        // eusafe's files on this computer gone, and set up again from the words; the kept old file is put beside the new record
        model.lock(); waitFor("locked") { model.screen == LockModel.Screen.Locked && !model.busy }
        config = tmp.newFolder("config2"); data = tmp.newFolder("data2")
        model = newModel(); waitFor("welcome") { model.screen == LockModel.Screen.Welcome }
        model.beginRecover()
        val ids = runBlocking { model.keyIdsIn(sync.path) }!!
        model.establish(model.phraseFor(words, ids)!!.first, sync.path, "Sync")
        waitFor("quick") { model.screen is LockModel.Screen.Quick && !model.busy }
        model.enrolQuick((model.screen as LockModel.Screen.Quick).phrase, "computer pass".toCharArray()); waitFor("open") { model.screen == LockModel.Screen.Open && !model.busy }
        assertTrue("a new device", model.record!!.deviceId != was); assertEquals("which never counted", 0L, last(Bridge.LABEL))
        file.writeText(old); model.notice = null
        newBridge().let { b -> assertFalse("not believed again", b.trusted()); assertEquals(BridgeSettings.OFF, b.settings); assertEquals(Bridge.NOT_OWN, model.notice) }
    }

    /** While no count can rise, no file is written that a later start could not tell from an older one. */
    @Test fun whileTheVaultCanOnlyBeReadASwitchOffHoldsForNowAndASwitchOnIsRefused() {
        vault(); bridge = newBridge(); assertTrue(bridge.trusted())
        val browser = BridgeSettings.Client("eubrowser", hashOf("ab".repeat(32)), 5, "/opt/x")
        bridge.update { it.copy(enabled = true, terminal = true, clients = listOf(browser)) }; assertTrue(bridge.trusted())
        val older = file.readText()
        bridge.update { it.copy(clients = emptyList()) }; assertTrue(bridge.trusted())
        val newest = file.readText(); val n = fileN(); assertEquals(n, last(Bridge.LABEL))

        readOnly(true); bridge = newBridge()
        assertTrue("the newest file is believed by the count it has", bridge.trusted()); assertTrue(bridge.settings.terminal); assertNull(model.notice)
        // MORE: not made, said, and the file as it was
        assertFalse(bridge.update { it.copy(sshAgent = true) }); assertFalse(bridge.settings.sshAgent); assertEquals(Bridge.NOT_KEPT, model.notice); assertEquals(newest, file.readText())
        assertFalse("nor a browser put back", bridge.update { it.copy(clients = listOf(browser)) })
        model.notice = null
        assertEquals("a browser is not asked about", "read-only", bridge.handle(JSONObject().put("op", "pair").put("name", "eubrowser")).optString("error")); assertNull(model.pairAsk)
        // LESS: at once, for this run, said; the file still the counted one
        model.notice = null
        assertTrue(bridge.update { it.copy(terminal = false) }); assertTrue(bridge.trusted())
        assertFalse(bridge.settings.terminal); waitFor("said") { model.notice == Bridge.FOR_NOW }
        assertEquals(n, fileN()); assertTrue("what the file says is what the vault counted", JSONObject(file.readText()).getBoolean("terminal")); assertEquals(0, resets)
        assertTrue("and it goes on holding", bridge.trusted()); assertFalse(bridge.settings.terminal)

        // the next start: the counted file, as it said; THE OLDER FILE of the days before is not believed though nothing can be written
        again(); newBridge().let { b -> assertTrue(b.trusted()); assertTrue(b.settings.terminal); assertTrue(b.settings.clients.isEmpty()) }
        file.writeText(older); again()
        newBridge().let { b -> assertFalse(b.trusted()); assertEquals(BridgeSettings.OFF, b.settings); assertEquals(Bridge.NOT_OWN, model.notice); assertEquals(1, resets) }
        assertEquals("a file that is not believed and cannot be replaced is left as it lies", older, file.readText())
        again(); newBridge().let { b -> assertFalse("and is not believed the next time either", b.trusted()) }

        // the vault can be written again: all is as ever
        file.writeText(newest); readOnly(false); bridge = newBridge(); assertTrue(bridge.trusted())
        assertTrue(bridge.update { it.copy(terminal = false) }); assertTrue(bridge.trusted()); assertEquals(n + 1, fileN()); assertEquals(n + 1, last(Bridge.LABEL))
    }

    /** What the vault could not count is found only when the disk refuses: the same end. */
    @Test fun aDiskThatRefusesTheCountLeavesTheFileAsItWas() {
        vault(); bridge = newBridge(); assertTrue(bridge.trusted())
        bridge.update { it.copy(enabled = true) }; assertTrue(bridge.trusted()); val before = file.readText()
        val local = File(data, "local"); val all = local.walkTopDown().toList()
        assumeTrue("(run as an administrator nothing is refused)", System.getProperty("user.name") != "root")
        val were = all.associateWith { java.nio.file.Files.getPosixFilePermissions(it.toPath()) }
        try {
            all.sortedByDescending { it.path.length }.forEach { it.setWritable(false) }
            assertFalse("the vault does take nothing", runCatching { runBlocking { model.saveNow(null, EntryDraft(title = "No")) } }.isSuccess)
            model.notice = null
            bridge.update { it.copy(sshAgent = true) }; bridge.trusted()
            waitFor("undone") { !bridge.settings.sshAgent }; assertTrue(bridge.settings.enabled)
            waitFor("said") { model.notice == Bridge.NOT_KEPT }; assertEquals(before, file.readText())
        } finally { were.entries.sortedBy { it.key.path.length }.forEach { (f, p) -> java.nio.file.Files.setPosixFilePermissions(f.toPath(), p) } }
        assertTrue(bridge.update { it.copy(sshAgent = true) }); assertTrue(bridge.trusted()); assertTrue(bridge.settings.sshAgent); assertEquals(fileN(), last(Bridge.LABEL))
    }

    @Test fun theLockTimeWhileTheVaultCanOnlyBeRead() {
        vault(); val kept = File(config, "device-seal.json"); val record = File(config, "device.json")
        fun live(): DeviceSeal = platform.seal!!.also { s -> s.look(model, now); s.sealSoon = { Thread { s.look(model, now) }.apply { isDaemon = true }.start() } }
        live(); model.setLockMinutes(15); waitFor("sealed") { last(DeviceSeal.LABEL) == 2L }
        readOnly(true); var s = live(); assertEquals(15 to false, s.believed); assertNull(model.notice)
        val sealed = kept.readText()
        model.setLockMinutes(60); waitFor("refused") { model.notice == DeviceSeal.NOT_KEPT && model.record!!.lockMinutes == 15 }
        assertEquals(15 to false, s.believed); assertEquals(sealed, kept.readText())
        waitFor("quiet") { !model.busy && DeviceRecord.parse(record.readText())!!.lockMinutes == 15 }; model.notice = null
        model.setLockMinutes(5); waitFor("for now") { model.notice == DeviceSeal.FOR_NOW }
        assertEquals(5 to false, s.believed); assertEquals(5, model.record!!.lockMinutes); assertEquals(sealed, kept.readText())
        waitFor("the file says what was counted") { !model.busy && DeviceRecord.parse(record.readText())!!.lockMinutes == 15 }
        model.notice = null; s.look(model, now); assertEquals("looked at again: it holds, and nothing is called an outside change", 5 to false, s.believed)
        assertTrue(model.notice, model.notice != DeviceSeal.CHANGED)
        again(); s = live(); assertEquals("the next start: as it was, as said", 15 to false, s.believed); assertNull(model.notice)
    }

    /** On a trip the vault is cut down to what was chosen; what eusafe itself counted for this computer goes along, or every older file would pass. */
    @Test fun theCountGoesOnATrip() {
        vault(); bridge = newBridge(); assertTrue(bridge.trusted())
        bridge.update { it.copy(enabled = true, terminal = true) }; assertTrue(bridge.trusted()); val older = file.readText()
        bridge.update { it.copy(terminal = false) }; assertTrue(bridge.trusted()); val n = fileN()
        var done = false
        model.travel(model.vault.live.map { it.uid }.toSet()) { done = true }; waitFor("travelled: ${model.notice}") { done && !model.busy }
        assertEquals("", model.record!!.folderRef); assertEquals(n, last(Bridge.LABEL))
        assertEquals("and it is nothing the person sees", listOf("Bank"), model.vault.live.map { it.current.title })
        file.writeText(older); again()
        newBridge().let { b -> assertFalse(b.trusted()); assertEquals(BridgeSettings.OFF, b.settings) }
    }

    // ── a save says where its entry was ──

    @Test fun everySaveOfTheDoorsSaysWhereItsEntryWas() {
        for (f in listOf("Bridge", "SshAgent", "SecretDoor", "QuickFind", "Main")) {
            val src = File("src/main/kotlin/com/eumeter/keys/desktop/$f.kt").readText()
            for (m in Regex("""model\.(saveNow|save)\((.*)""").findAll(src)) assertTrue("$f: ${m.value.take(120)}", m.groupValues[2].startsWith("null,") || "openedIn = " in m.groupValues[2])
        }
    }

    // ── what keeps eusafe open ──

    /** Whatever other programs ask, and however often: from the last touch of eusafe itself it is an hour and the lock time, and no longer. */
    @Test fun nothingAskedFromOutsideKeepsEusafeOpenForEver() {
        val clock = AtomicLong(1_000_000)
        config = tmp.newFolder("config"); data = tmp.newFolder("data")
        val real = DesktopPlatform(config, data)
        // (nobody is at the computer's keyboard as far as the desktop can say: eusafe counts its own use)
        val p = object : LockPlatform by real { override fun deviceUse(): DeviceUse? = null }
        model = LockModel(p, CoroutineScope(SupervisorJob() + Dispatchers.Default), clock = { clock.get() }).also { it.start() }
        waitFor("welcome") { model.screen == LockModel.Screen.Welcome }
        model.begin(null); val ph = (model.screen as LockModel.Screen.Start).phrase
        model.establish(ph, tmp.newFolder("Sync").path, "Sync"); waitFor("quick") { model.screen is LockModel.Screen.Quick }
        model.enrolQuick(ph, "computer pass".toCharArray()); waitFor("open") { model.screen == LockModel.Screen.Open }
        model.save(null, EntryDraft(title = "Bank", user = "me", password = "bank-pw", urls = listOf("https://bank.example.com"))) {}; waitFor("saved") { model.vault.live.size == 1 && !model.busy }
        bridge = newBridge(); val token = "ab".repeat(32)
        assertTrue(bridge.trusted()); bridge.update { it.copy(enabled = true, clients = listOf(BridgeSettings.Client("eubrowser", hashOf(token), 5))) }
        model.touched(); model.tick(); val from = clock.get()
        val lock = model.record!!.lockMinutes * 60_000L
        var minutes = 0
        while (model.screen == LockModel.Screen.Open && minutes < 300) {
            clock.addAndGet(60_000); minutes++
            // everything a program of the account can ask an open eusafe for, every minute
            for (op in listOf("secret", "status", "logins", "search", "suggest", "forms", "check", "passkeys", "breachWork"))
                bridge.handle(secret(token).put("op", op).put("user", "me").put("password", "bank-pw").put("query", "bank").put("make", true))
            SafeStay.askedFor(model, showing = true); model.front(); model.askFront()
            model.tick()
        }
        val stood = clock.get() - from
        assertEquals("locked", LockModel.Screen.Locked, model.screen)
        assertTrue("$minutes minutes", stood in LockModel.FILL_KEEPS_MS..LockModel.FILL_KEEPS_MS + lock + 120_000)
    }

    /** A page that changes under a pointer left over eusafe's window is not the person's hand: the idle time goes on. */
    @Test fun aPageMovingUnderARestingPointerIsNotUse() {
        val clock = AtomicLong(1_000_000)
        config = tmp.newFolder("config"); data = tmp.newFolder("data")
        val real = DesktopPlatform(config, data)
        val p = object : LockPlatform by real { override fun deviceUse(): DeviceUse? = null }
        model = LockModel(p, CoroutineScope(SupervisorJob() + Dispatchers.Default), clock = { clock.get() }).also { it.start() }
        waitFor("welcome") { model.screen == LockModel.Screen.Welcome }
        model.begin(null); val ph = (model.screen as LockModel.Screen.Start).phrase
        model.establish(ph, tmp.newFolder("Sync").path, "Sync"); waitFor("quick") { model.screen is LockModel.Screen.Quick }
        model.enrolQuick(ph, "computer pass".toCharArray()); waitFor("open") { model.screen == LockModel.Screen.Open && !model.busy }
        val scene = androidx.compose.ui.ImageComposeScene(560, 760)
        try {
            var t = 0L
            fun frames(n: Int = 6) = repeat(n) { t += 40_000_000; scene.render(t); Thread.sleep(5) }
            scene.setContent { Box(androidx.compose.ui.Modifier.fillMaxSize()) { com.eumeter.keys.ui.EulockApp(model) } }
            frames()
            fun idleAfter(what: () -> Unit): Boolean {     // true: eusafe took it for use
                model.touched(); clock.addAndGet(model.record!!.lockMinutes * 60_000L - 1_000)
                what(); frames(); model.tick()
                clock.addAndGet(2_000); model.tick()
                return model.screen == LockModel.Screen.Open
            }
            val at = androidx.compose.ui.geometry.Offset(280f, 700f)
            scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Enter, at); scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Move, at); frames()
            // the person's hand is use
            assertTrue("the pointer moved", idleAfter { scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Move, at.copy(x = 300f)) })
            assertTrue("a wheel turned where it stands", idleAfter { scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Scroll, at.copy(x = 300f), scrollDelta = androidx.compose.ui.geometry.Offset(0f, 1f)) })
            // a notice that another program brought comes up under the pointer, and goes: nobody did anything
            assertFalse("a page that moved by itself kept eusafe open", idleAfter {
                model.notice = "eubrowser saved a new password"; frames(); model.notice = null; frames()
                scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Move, at.copy(x = 300f))       // (as Compose tells the place again)
            })
        } finally { scene.close() }
    }

    // ── notifications, and a secret dragged out of the window ──

    /** Nothing of eusafe's can be dragged into another program: no page is made a source of a drag, and Compose's own text is none on the computer. */
    @Test fun nothingOfEusafesIsDraggedOutOfItsWindow() {
        val mine = listOf(File("src/main/kotlin"), File("../eusafe-ui/kotlin")).flatMap { d -> d.walkTopDown().filter { it.extension == "kt" }.toList() }
        assertTrue(mine.size > 20)
        for (f in mine) for (w in listOf("dragAndDropSource", "DragOut", "dragOut(", "TransferHandler", "startDragAndDropTransfer")) assertFalse("${f.name}: $w", w in f.readText())
        val jar = File(Class.forName("androidx.compose.foundation.text.selection.SelectionContainerKt").protectionDomain.codeSource.location.toURI())
        java.util.zip.ZipFile(jar).use { z ->
            val users = z.entries().asSequence().filter { it.name.endsWith(".class") && !it.name.startsWith("androidx/compose/foundation/draganddrop/") }
                .filter { e -> String(z.getInputStream(e).readBytes(), Charsets.ISO_8859_1).let { "DragAndDropSource" in it || "startDragAndDropTransfer" in it } }.map { it.name }.toList()
            assertEquals("no text of Compose's own starts a drag", emptyList<String>(), users)
        }
        // and the one notification eusafe raises names nothing: not the entry, not the site, not who asks
        val main = File("src/main/kotlin/com/eumeter/keys/desktop/Main.kt").readText()
        assertEquals("one place raises one", 1, Regex("FamilyNotify\\.(own|post)\\(").findAll(main).count())
        assertTrue("with fixed words", "FamilyNotify.own(\"eusafe\", TITLE, BODY," in main)
        assertFalse('$' in Waiting.BODY + Waiting.TITLE)
    }
}
