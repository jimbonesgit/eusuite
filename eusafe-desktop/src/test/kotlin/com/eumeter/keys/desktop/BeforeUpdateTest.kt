package com.eumeter.keys.desktop

import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.core.LocalSeals
import com.eumeter.keys.ui.LockModel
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
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * The first unlock after the update that brought the seal (docs/EUSAFE.md §14.53): one question, and all is as it was.
 * The file here has the shape the released eusafe of 2026-12-25 writes; the same with that program's OWN files, and
 * the real eubrowser after it, is EubrowserEndToEndTest.afterTheUpdateOneYesAndTheRealBrowserGoesOnAsBefore.
 */
class BeforeUpdateTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var model: LockModel
    private lateinit var platform: DesktopPlatform
    private lateinit var config: File
    private lateinit var data: File
    private lateinit var bridge: Bridge
    private lateinit var before: BeforeUpdate
    private val raised = AtomicInteger()
    private val look0 = Who.look
    @After fun end() { Who.look = look0; runCatching { bridge.stop() } }

    private val program = "/opt/made-up/eubrowser"
    private val token = "ab".repeat(32)
    private val hash = java.security.MessageDigest.getInstance("SHA-256").digest(token.toByteArray()).joinToString("") { "%02x".format(it) }
    private val now: (() -> Unit) -> Unit = { it() }
    private fun waitFor(what: String, cond: () -> Boolean) { val until = System.currentTimeMillis() + 20_000; while (!cond()) { check(System.currentTimeMillis() < until) { stuck("timed out: $what") }; Thread.sleep(10) } }

    /** What the eusafe before the seal wrote: no seal, "closing locks it" always there, a browser with no program. */
    private fun old(more: JSONObject.() -> Unit = {}) = JSONObject("""{"enabled":true,"offerSave":true,"inline":true,"suggest":true,"forms":true,"passkeys":true,"lockOnClose":false,"sshAgent":true,"terminal":false,
        "clients":[{"name":"eubrowser","tokenHash":"$hash","added":5}]}""").apply(more).toString(2)

    private fun started() {
        platform = DesktopPlatform(config, data).also { it.seal = DeviceSeal(config) }
        model = LockModel(platform, CoroutineScope(SupervisorJob() + Dispatchers.Default)).also { it.start() }
        bridge = Bridge(model, config, File(tmp.newFolder(), "eusafe/agent.sock").toPath(), raise = { raised.incrementAndGet() })
        before = BeforeUpdate(config); bridge.before = before; platform.seal!!.before = before; bridge.atLogin = { true }
    }
    private fun vault() {
        config = tmp.newFolder("config"); data = tmp.newFolder("data"); started()
        waitFor("welcome") { model.screen == LockModel.Screen.Welcome }
        model.begin(null); val p = (model.screen as LockModel.Screen.Start).phrase
        model.establish(p, tmp.newFolder().path, "Sync"); waitFor("quick") { model.screen is LockModel.Screen.Quick && !model.busy }
        model.enrolQuick(p, "computer pass".toCharArray()); waitFor("open") { model.screen == LockModel.Screen.Open && !model.busy }
        model.save(null, EntryDraft(title = "Bank", user = "me", password = "bank-pw", urls = listOf("https://bank.example.com"))) {}; waitFor("saved") { model.vault.live.size == 1 && !model.busy }
    }
    /** eusafe quit, [files] as an older one left them, and started again as this one. */
    private fun updated(files: () -> Unit) {
        model.lock(); waitFor("locked") { model.screen == LockModel.Screen.Locked && !model.busy }; files()
        started(); waitFor("locked") { model.screen == LockModel.Screen.Locked }; unlock()
    }
    private fun unlock() { model.unlockQuick("computer pass".toCharArray()); waitFor("open") { model.screen == LockModel.Screen.Open && !model.busy } }
    /** What the running program does at an unlock (Main.kt): the two looks, then the question. */
    private fun looks(p: String? = program): Thread {
        bridge.trusted(); platform.seal!!.look(model, now)
        return kotlin.concurrent.thread { before.ask(model, p, { raised.incrementAndGet() }, leave = { bridge.update { it.copy(putBack = false) } },
            restore = { o -> bridge.restore(o.settings, p).also { if (it && o.breach) model.setBreachOn(true) } }) }
    }
    /** It ends, or the test fails: never a test that waits for ever. */
    private fun Thread.ended() { join(20_000); if (isAlive) { model.lock(); throw AssertionError("still waiting for the question's answer") } }
    private fun answer(yes: Boolean?) { waitFor("the question") { model.beforeAsk != null }; model.beforeAsk!!.let { model.beforeAsk = null; it.answer.complete(yes) } }
    private fun record(f: JSONObject.() -> Unit) { File(config, "device.json").let { it.writeText(JSONObject(it.readText()).apply(f).toString()) } }

    @Test fun oneYesAndEverythingIsAsItWas() {
        vault(); updated { File(config, "bridge.json").writeText(old()); record { put("lockMinutes", 15).put("breachOn", true) } }
        val t = looks()
        waitFor("the question") { model.beforeAsk != null }
        // off, set aside, and shown whole; nothing else is said
        assertEquals(BridgeSettings.OFF, bridge.settings); assertFalse(model.record!!.breachOn); assertNull(model.notice)
        assertEquals("the lock time is the one it was, and needs no word", 15, model.record!!.lockMinutes)
        assertEquals(listOf("Filling in eubrowser, with suggestions under login boxes, the offer to save new logins, made passwords, identities and cards, passkeys",
            "ssh and git use the SSH keys kept in eusafe, and eusafe starts when you log in", "The known-breach check, which eubrowser carries"), model.beforeAsk!!.lines)
        assertEquals(program, model.beforeAsk!!.program); assertEquals(1, raised.get())
        assertEquals("a browser is told that eusafe did this, not the person", true, bridge.handle(JSONObject().put("op", "status").put("token", token)).opt("asks"))
        assertEquals("off", bridge.handle(JSONObject().put("op", "logins").put("token", token).put("url", "https://bank.example.com")).optString("error"))
        answer(true); t.ended()
        waitFor("the check") { model.record!!.breachOn }
        with(bridge.settings) { assertTrue(enabled && offerSave && inline && suggest && forms && passkeys && sshAgent); assertFalse(terminal || putBack); assertEquals(listOf(program), clients.map { it.exe }); assertNull("never chosen", closeLocks) }
        // its old token counts, from that program's file and no other
        assertEquals("not-allowed", bridge.handle(JSONObject().put("op", "logins").put("token", token).put("url", "https://bank.example.com"), Who(9, "1", "/home/x/thief")).optString("error"))
        // asked once: neither the file set aside nor an old one put back brings the question again
        assertFalse(File(config, "before-update.json").exists())
        updated { File(config, "before-update.json").writeText(JSONObject().put("bridge", JSONObject(old { put("terminal", true) })).toString()); File(config, "bridge.json").writeText(old { put("terminal", true) }) }
        looks().ended(); assertNull("a file put there later proposes nothing", model.beforeAsk); assertFalse(bridge.settings.terminal); assertEquals(Bridge.NOT_OWN, model.notice)
    }

    /** A file a program put there before this eusafe's first unlock adds nothing to the honest question, and alone asks none (the ninth read's finding 5). */
    @Test fun whatAnotherProgramPutBesideItIsNotAsked() {
        val planted = JSONObject().put("bridge", JSONObject(old { put("terminal", true) })).put("breach", true)
        vault(); updated { File(config, "before-update.json").writeText(planted.toString()); File(config, "bridge.json").writeText(old()) }
        val t = looks(); waitFor("the question") { model.beforeAsk != null }
        assertEquals(model.beforeAsk!!.lines.toString(), 2, model.beforeAsk!!.lines.size); assertFalse(model.beforeAsk!!.lines.any { "terminal" in it || "breach" in it })
        // not answered; the kept file changed meanwhile: it is not eusafe's any more
        answer(null); t.ended(); val kept = File(config, "before-update.json"); assertTrue(JSONObject(kept.readText()).has("seal"))
        updated { kept.writeText(JSONObject(kept.readText()).put("said", planted.toString()).toString()) }
        looks().ended(); assertNull(model.beforeAsk); assertFalse(bridge.settings.enabled)
    }

    @Test fun leftOffStaysOffAndUnansweredIsAskedAgain() {
        vault(); updated { File(config, "bridge.json").writeText(old()) }
        val t = looks(); waitFor("the question") { model.beforeAsk != null }
        model.lock(); t.ended(); waitFor("locked") { model.screen == LockModel.Screen.Locked && !model.busy }; assertNull(model.beforeAsk)
        unlock(); val t2 = looks(); answer(null); t2.ended(); assertEquals("a window closed is no answer", BridgeSettings.OFF, bridge.settings)
        updated {}; val t3 = looks(); answer(false); t3.ended()
        Quitting.first(20_000) { bridge.trusted() }   // (as a quit does: what was written last is sealed before the vault locks)
        assertFalse(bridge.settings.enabled); assertFalse("the person's own choice now: eubrowser keeps still", bridge.handle(JSONObject().put("op", "status")).has("asks"))
        updated {}; looks().ended(); assertNull("and for good", model.beforeAsk); assertNull(model.notice)
    }

    /** eubrowser's own Connect while the question stands: one yes, not two. */
    @Test fun aBrowserThatConnectsWaitsForTheOneQuestion() {
        vault(); updated { File(config, "bridge.json").writeText(old()) }
        val me = java.nio.file.Files.readSymbolicLink(java.nio.file.Path.of("/proc/self/exe")).toString()
        val who = Who.look(ProcessHandle.current().pid())
        val t = looks(me); waitFor("the question") { model.beforeAsk != null }
        var a: JSONObject? = null
        val c = kotlin.concurrent.thread { a = bridge.handle(JSONObject().put("op", "pair").put("name", "eubrowser").put("token", token), who) }
        Thread.sleep(400); assertNull("no second question beside it", model.pairAsk); assertNull(a)
        answer(true); t.ended(); c.ended()
        assertTrue(a.toString(), a!!.getBoolean("ok")); assertFalse("it keeps the token it has", a!!.has("token")); assertNull(model.pairAsk)
        assertEquals(1, bridge.handle(JSONObject().put("op", "logins").put("token", token).put("url", "https://bank.example.com"), who).getJSONArray("items").length())
    }

    /** With no eubrowser found there is no program to name: the switches come back, and it asks to connect itself. */
    @Test fun withNoEubrowserOnTheComputerNoPermissionIsGiven() {
        vault(); updated { File(config, "bridge.json").writeText(old()) }
        val t = looks(null); waitFor("the question") { model.beforeAsk != null }; assertNull(model.beforeAsk!!.program); answer(true); t.ended()
        assertTrue(bridge.settings.enabled && bridge.settings.inline); assertTrue(bridge.settings.clients.isEmpty())
    }

    @Test fun nothingThatWasOnIsNothingToAsk() {
        vault(); updated { File(config, "bridge.json").writeText(old { put("enabled", false).put("sshAgent", false) }) }
        looks().ended(); assertNull(model.beforeAsk); assertNull("and nothing is blamed", model.notice); assertFalse(bridge.settings.enabled); assertTrue("a new eusafe's own choices", bridge.settings.inline)
    }

    /** A yes to a browser, or the switch in Settings, after everything was put off: it works as a new one does. */
    @Test fun aNewYesBringsANewEusafesChoices() {
        vault(); bridge.trusted(); bridge.update { it.copy(enabled = true) }; assertTrue(bridge.trusted())
        updated { File(config, "bridge.json").writeText(old()) }       // (not its first count: changed from outside)
        looks().ended(); assertEquals(Bridge.NOT_OWN, model.notice); assertEquals(BridgeSettings.OFF, bridge.settings)
        kotlin.concurrent.thread { waitFor("ask") { model.pairAsk != null }; model.pairAsk!!.answer.complete(true) }
        assertTrue(bridge.handle(JSONObject().put("op", "pair").put("name", "eubrowser")).getBoolean("ok"))
        with(bridge.settings) { assertTrue(enabled && offerSave && inline && suggest && forms && passkeys); assertFalse(putBack || sshAgent) }
        assertEquals("the person's own choices are kept", BridgeSettings(enabled = true, inline = false), BridgeSettings(inline = false).switchedOn())
    }

    @Test fun noNoticeTakesThePlaceOfAnother() {
        vault(); model.notice = null
        model.fail("the first"); model.fail("the second"); model.fail("the first"); model.fail("the third")
        assertEquals("the first", model.notice); assertTrue(model.noticeStays)
        model.notice = "Copied"; assertFalse("a passing word passes", model.noticeStays); model.notice = null
        for (n in listOf("the first", "the second", "the third")) { model.nextNotice(); assertEquals(n, model.notice); assertTrue(model.noticeStays); model.notice = null }
        model.nextNotice(); assertNull(model.notice); assertEquals(0, model.noticesWaiting)
        repeat(100) { model.fail("many $it") }; assertTrue(model.noticesWaiting <= LockModel.MAX_NOTICES)
        assertTrue("the page takes the next when one has gone", "model.nextNotice()" in File("../eusafe-ui/kotlin/com/eumeter/keys/ui/Settings.kt").readText())
    }

    @Test fun eubrowsersProgramIsFoundWhereItsLauncherStartsIt() {
        val home = tmp.newFolder("home"); assertNull(BeforeUpdate.eubrowser(home.path, null))
        val fx = File(home, ".local/share/eubrowser/firefox/firefox"); fx.parentFile.mkdirs(); fx.writeText(""); fx.setExecutable(true)
        assertEquals(fx.toPath().toRealPath().toString(), BeforeUpdate.eubrowser(home.path, null))
        // (the engine as Mozilla ships it: "firefox" only starts "firefox-bin", which is what then runs)
        val bin = File(fx.parentFile, "firefox-bin"); bin.writeText(""); bin.setExecutable(true)
        assertEquals(bin.toPath().toRealPath().toString(), BeforeUpdate.eubrowser(home.path, null)); assertEquals(bin.toPath().toRealPath().toString(), BeforeUpdate.eubrowser("/nowhere", File(home, ".local/share/eubrowser").path))
        val launcher = File("../eubrowser/desktop/eubrowser").readText()
        assertFalse("whoever starts eusafe does not choose it", "getenv(\"EUBROWSER_HOME\")" in File("src/main/kotlin/com/eumeter/keys/desktop/BeforeUpdate.kt").readText())
        assertTrue("as the launcher says", "APP=\"\${EUBROWSER_HOME:-\$HOME/.local/share/eubrowser}\"" in launcher && "FX=\"\$APP/firefox\"" in launcher)
    }
}
