package com.eumeter.keys.desktop

import com.eumeter.common.VaultCarry
import com.eumeter.eusync.core.CarryFolderTree
import com.eumeter.eusync.core.DriveEndpoint
import com.eumeter.eusync.core.DriveRest
import com.eumeter.eusync.core.FileState
import com.eumeter.eusync.core.FileTree
import com.eumeter.eusync.core.LocalTree
import com.eumeter.eusync.core.VaultAsk
import com.eumeter.eusync.core.VaultPass
import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.core.Handover
import com.eumeter.keys.ui.LockModel
import com.eumeter.keys.ui.LockPlatform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * THE COMPUTER'S HALF OF A RUN WITH A PHONE ON THE EMULATOR (eusync/tests/phone_computer.sh; docs/EUSAFE.md §14.38).
 * Not a test of its own: it does nothing unless that script started it (EU_E2E_DRIVE and EU_E2E_DIR are set).
 *
 * A computer's eusafe (the real model, a made-up vault in a throwaway home) with eusync's own vault ask and vault
 * pass behind it, carrying to the script's stand-in for Google Drive through eusync's real Drive requests. It does
 * what a person at the computer would, when the script says so with a file in EU_E2E_DIR, and says what it saw
 * with another:
 *   computer.sent      its vault is in the stand-in; it now lets another device in and waits
 *   computer.typing    the phone's six figures are asked for; the script writes them to `figures`
 *   computer.done      handed over
 *   `change`           → a password is changed here, and nothing else is pressed → computer.changed (it is in the stand-in)
 *   `expect` (a title) → looks, as its timed look would, until an entry of that title made on the phone is here → computer.got
 *   `stop`             → ends
 * Every line it writes to `computer.log` there.
 */
class PhoneAndComputerRun {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun theComputersHalf() {
        val base = System.getenv("EU_E2E_DRIVE")?.trimEnd('/'); val dir = System.getenv("EU_E2E_DIR")?.let(::File)
        assumeTrue("only with eusync/tests/phone_computer.sh", base != null && dir != null && dir.isDirectory)
        base!!; dir!!
        check(base.startsWith("http://127.0.0.1:")) { "only a stand-in on this computer" }
        val log = File(dir, "computer.log")
        fun say(line: String) { log.appendText("${java.time.LocalTime.now().toString().take(8)} $line\n") }
        fun mark(name: String, text: String = "") { File(dir, name).writeText(text); say("-> $name $text") }
        fun asked(name: String): String? = File(dir, name).takeIf { it.isFile }?.readText()?.trim()
        fun until(what: String, seconds: Int = 600, ok: () -> Boolean) {
            val end = System.currentTimeMillis() + seconds * 1000L
            while (!ok()) { check(System.currentTimeMillis() < end && asked("stop") == null) { say("NEVER: $what"); "never: $what" }; Thread.sleep(250) }
        }

        val rest = DriveRest(tokenProvider = { "a-made-up-token" }, openConnection = { u: URL -> URL(base + u.file).openConnection() as HttpURLConnection })
        val cloud = DriveEndpoint(rest, "made-up-record")
        val data = tmp.newFolder("data"); val config = tmp.newFolder("config"); val kept = FileTree(tmp.newFolder("kept"))
        val agreed = HashMap<String, FileState>(); var at = 0L; var why: String? = null
        val lock = Any()
        fun quick() = synchronized(lock) {
            val o = VaultPass.run(File(data, "carry").takeIf { it.isDirectory }?.let(::CarryFolderTree), kept, cloud, agreed, onProgress = {})
            why = VaultPass.problem(o); if (why == null) at = System.currentTimeMillis()
            VaultPass.note(o)?.let { say("eusync: $it") }
        }
        val runs = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "computer-eusync").apply { isDaemon = true } }
        val queued = java.util.concurrent.atomic.AtomicInteger()
        val eusync = VaultAsk(object : VaultAsk.Host {
            override fun rooms() = listOf(VaultAsk.Room("a made-up record", main = true, carried = true))
            override fun eusafe(): LocalTree? = null
            override fun vault(): LocalTree? = File(data, "carry").takeIf { it.isDirectory }?.let(::CarryFolderTree)
            override fun elsewhere(): LocalTree = kept
            override fun agreed(stateKey: String): Map<String, FileState> = synchronized(lock) { HashMap(agreed) }
            override fun forget(stateKey: String) {}
            override fun askRooms(keys: List<String>) {}
            override fun roomsRunning() = false
            override fun askVault(recordKey: String) { if (queued.get() >= 2) return; queued.incrementAndGet(); runs.execute { try { quick() } catch (e: Exception) { say("eusync FAILED: $e") } finally { queued.decrementAndGet() } } }
            override fun vaultRunning() = queued.get() > 0
            override fun vaultAt(recordKey: String) = at
            override fun vaultWhy(recordKey: String) = why
        })
        val desk = DesktopPlatform(config, data)
        val platform = object : LockPlatform by desk {
            override val eusyncHere get() = true
            override fun handoverDir(): File = File(data, "carry/" + Handover.DIR)
            override suspend fun eusyncVault(carry: Boolean): VaultCarry.State? = VaultCarry.parse(eusync.answer(if (carry) VaultCarry.CARRY else VaultCarry.STATE).toJson())
        }
        val m = LockModel(platform, CoroutineScope(SupervisorJob() + Dispatchers.Default)).also { it.start() }
        val pass = "lantern river moss"
        try {
            until("welcome") { m.screen == LockModel.Screen.Welcome }
            m.begin(null); val ph = (m.screen as LockModel.Screen.Start).phrase
            m.startVault(ph, pass.toCharArray(), false); until("open") { m.screen == LockModel.Screen.Open && !m.busy }
            m.wordsWritten(m.takeFirstWords()!!); until("words") { m.record!!.wordsKept }
            runBlocking { m.saveNow(null, EntryDraft(title = "Mail", user = "ada", password = "one")) }
            m.keepWithEusync(); until("sent") { runBlocking { m.askEusync(carry = false) }?.sent == true }
            mark("computer.sent", m.record!!.keyId)

            m.giveToOtherDevice(runBlocking { m.fresh(pass.toCharArray()) }!!)
            until("the phone's figures asked for", 900) {
                (m.handHave as? LockModel.HandHave.Failed)?.let { say("give failed: ${it.why}"); m.clearGiving(); m.giveToOtherDevice(runBlocking { m.fresh(pass.toCharArray()) }!!) }
                m.handHave == LockModel.HandHave.Typing
            }
            mark("computer.typing")
            until("the figures from the script", 110) { asked("figures")?.let { it.filter(Char::isDigit).length == 6 } == true }
            check(m.handFigures(asked("figures")!!)) { "the figures were not taken" }
            until("handed over", 60) { m.handHave == LockModel.HandHave.Done || m.handHave is LockModel.HandHave.Failed }
            check(m.handHave == LockModel.HandHave.Done) { "not handed over: ${(m.handHave as? LockModel.HandHave.Failed)?.why}" }
            mark("computer.done")

            var changed = false; var got = false
            until("stop", 1500) {
                if (!changed && asked("change") != null) {
                    changed = true
                    val uid = m.vault.live.first { it.current.title == "Mail" }.uid
                    // the save and nothing else: eusafe asks eusync by itself (decisions B19.1)
                    runBlocking { m.saveNow(uid, EntryDraft(title = "Mail", user = "ada", password = asked("change")!!)) }
                    until("the change in the stand-in, unasked", 60) { Thread.sleep(500); synchronized(lock) { why == null } && queued.get() == 0 && runBlocking { m.askEusync(carry = false) }?.sent == true }
                    mark("computer.changed")
                }
                val title = asked("expect")
                if (!got && title != null) {
                    // as the computer's timed look would: a run, then what it brought is read
                    runBlocking { m.askEusync(carry = true) }; Thread.sleep(1500); runBlocking { m.lookForNews() }; Thread.sleep(500)
                    if (m.vault.live.any { it.current.title == title }) { got = true; mark("computer.got", title) }
                }
                asked("stop") != null
            }
        } finally { say("ended"); runCatching { m.lock() } }
    }
}
