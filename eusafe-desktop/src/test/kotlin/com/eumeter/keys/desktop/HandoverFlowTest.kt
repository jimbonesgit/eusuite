package com.eumeter.keys.desktop

import com.eumeter.common.VaultCarry
import com.eumeter.eusync.core.CarryFolderTree
import com.eumeter.eusync.core.Digest
import com.eumeter.eusync.core.Endpoint
import com.eumeter.eusync.core.FileState
import com.eumeter.eusync.core.FileTree
import com.eumeter.eusync.core.VaultPass
import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.core.Handover
import com.eumeter.keys.core.Phrase
import com.eumeter.keys.ui.LockModel
import com.eumeter.keys.ui.LockPlatform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * THE HAND-OVER, THE WHOLE WAY (docs/EUSAFE.md §14.24): a computer with a vault kept with eusync, a phone with
 * nothing, eusync's own vault pass between them over a record's folder held in memory. The phone is let in with six
 * figures and no words. Both eusafes and eusync's pass are the real ones. Made-up throughout.
 */
class HandoverFlowTest {
    @get:Rule val tmp = TemporaryFolder()

    private class Cloud : Endpoint {
        val files = sortedMapOf<String, ByteArray>(); private val dirs = sortedSetOf<String>()
        override val rootRef = ""
        private fun at(d: String, n: String) = if (d.isEmpty()) n else "$d/$n"
        @Synchronized override fun list(dirRef: String): List<Endpoint.Entry> {
            val under = (files.keys + dirs.map { "$it/" }).filter { dirRef.isEmpty() || it.startsWith("$dirRef/") }.map { if (dirRef.isEmpty()) it else it.removePrefix("$dirRef/") }.filter { it.isNotEmpty() }
            return under.filter { '/' in it }.map { it.substringBefore('/') }.distinct().map { Endpoint.Entry(at(dirRef, it), it, true, null) } +
                under.filter { '/' !in it }.map { Endpoint.Entry(at(dirRef, it), it, false, Digest.md5(files.getValue(at(dirRef, it)))) }
        }
        @Synchronized override fun download(ref: String): ByteArray = files.getValue(ref)
        @Synchronized override fun uploadNew(dirRef: String, name: String, bytes: ByteArray): Pair<String, String?> { files[at(dirRef, name)] = bytes; return at(dirRef, name) to Digest.md5(bytes) }
        @Synchronized override fun uploadUpdate(ref: String, bytes: ByteArray): String? { files[ref] = bytes; return Digest.md5(bytes) }
        @Synchronized override fun createDir(parentRef: String, name: String): String = at(parentRef, name).also { dirs += it }
        @Synchronized override fun delete(ref: String) { files.remove(ref) }
    }

    private inner class Device(val name: String, val cloud: Cloud, phone: Boolean) {
        val data: File = tmp.newFolder("$name-data")
        private val config = tmp.newFolder("$name-config")
        private val kept = FileTree(tmp.newFolder("$name-kept"))
        private val agreed = HashMap<String, FileState>()
        var at = 0L; var why: String? = null
        @Synchronized fun quick() {
            val o = VaultPass.run(File(data, "carry").takeIf { it.isDirectory }?.let(::CarryFolderTree), kept, cloud, agreed)
            why = VaultPass.problem(o); if (why == null) at = System.currentTimeMillis()
        }
        /**
         * EUSYNC AS IT REALLY ANSWERS (2026-12-23): eusync's own [VaultAsk], the rules the phone's door and the
         * computer's socket both answer by, over a host that does what both real ones do: an ask QUEUES a run and
         * returns at once, saying "running" until that run has ended. The run itself is a moment later, on a thread
         * of its own (the phone's work queue, the computer's collector). This test used to run the pass inside the
         * ask and answer "not running" every time, which no eusync ever does, and so it passed while a real phone,
         * whose page stops asking once the vault is there, never asked a second time (docs/EUSAFE.md §14.36).
         */
        private val runs = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "$name-eusync").apply { isDaemon = true } }
        private val queued = java.util.concurrent.atomic.AtomicInteger()
        /** How many runs eusafe's asks have started here. */
        val asks = java.util.concurrent.atomic.AtomicInteger()
        /** eusync carries a record here; false: it is installed and not set up. [answers] false: it is not running. */
        @Volatile var carries = true
        @Volatile var answers = true
        /** How long a queued run waits before it starts: Android's part on a phone. */
        @Volatile var startsAfterMs = 20L
        private val eusync = com.eumeter.eusync.core.VaultAsk(object : com.eumeter.eusync.core.VaultAsk.Host {
            override fun rooms() = if (carries) listOf(com.eumeter.eusync.core.VaultAsk.Room("a made-up record", main = true, carried = true)) else emptyList()
            override fun eusafe(): com.eumeter.eusync.core.LocalTree? = null
            override fun vault(): com.eumeter.eusync.core.LocalTree? = File(data, "carry").takeIf { it.isDirectory }?.let(::CarryFolderTree)
            override fun elsewhere(): com.eumeter.eusync.core.LocalTree = kept
            override fun agreed(stateKey: String): Map<String, FileState> = synchronized(this@Device) { HashMap(agreed) }
            override fun forget(stateKey: String) {}
            override fun askRooms(keys: List<String>) {}
            override fun roomsRunning() = false
            override fun askVault(recordKey: String) {
                // one waiting at most, as the phone's queue and the computer's conflated collector have it
                if (queued.get() >= 2) return
                queued.incrementAndGet(); asks.incrementAndGet()
                runs.execute { try { Thread.sleep(startsAfterMs); quick() } finally { queued.decrementAndGet() } }
            }
            override fun vaultRunning() = queued.get() > 0
            override fun vaultAt(recordKey: String) = at
            override fun vaultWhy(recordKey: String) = why
        })
        private val base: LockPlatform = if (phone) PhoneFlowTest.FakePhone(config, data).also { it.hasFinger = false; it.eusync = true } else DesktopPlatform(config, data)
        val platform = object : LockPlatform by base {
            override val eusyncHere get() = true
            override fun handoverDir(): File = File(data, "carry/" + Handover.DIR)
            // (through the words on the wire, as the door and the socket carry them)
            override suspend fun eusyncVault(carry: Boolean): VaultCarry.State? = if (!answers) null else VaultCarry.parse(eusync.answer(if (carry) VaultCarry.CARRY else VaultCarry.STATE).toJson())
        }
        val m = LockModel(platform, CoroutineScope(SupervisorJob() + Dispatchers.Default)).also { it.start(); it.handPollMs = 30; it.handCarryMs = 60 }
        fun file(n: String) = File(data, "carry/${Handover.DIR}/$n").takeIf { it.isFile }?.readText()
        fun headerHere() = File(data, "carry/" + com.eumeter.keys.core.Layout.HEADER).let { it.isFile && it.length() > 0 }
    }

    private fun until(what: String, ok: () -> Boolean) { val end = System.currentTimeMillis() + 20_000; while (!ok()) { check(System.currentTimeMillis() < end) { stuck("never: $what") }; Thread.sleep(15) } }
    private fun settled(m: LockModel) { Thread.sleep(60); until("settled") { !m.busy } }
    private val pass = "lantern river moss"

    private fun computer(cloud: Cloud): Device {
        val c = Device("computer", cloud, phone = false)
        until("welcome") { c.m.screen == LockModel.Screen.Welcome }
        c.m.begin(null); val ph = (c.m.screen as LockModel.Screen.Start).phrase
        c.m.startVault(ph, pass.toCharArray(), false); until("open") { c.m.screen == LockModel.Screen.Open && !c.m.busy }
        c.m.wordsWritten(c.m.takeFirstWords()!!); until("words") { c.m.record!!.wordsKept }
        runBlocking { c.m.saveNow(null, EntryDraft(title = "Mail", user = "ada", password = "one")) }; settled(c.m)
        // (the page that shows this asks again and again, EusyncStanding; here the test does)
        c.m.keepWithEusync(); until("sent") { runBlocking { c.m.askEusync(carry = false) }?.sent == true }
        return c
    }

    /** A phone with nothing, on the page that brings the vault: eusync has fetched it, and the phone asks to be let in. */
    private fun phone(cloud: Cloud, name: String = "phone"): Triple<Device, Set<String>, () -> Phrase?> {
        val p = Device(name, cloud, phone = true); until("welcome") { p.m.screen == LockModel.Screen.Welcome }
        p.m.beginRecover()
        // AS THE PAGE DOES (RecoverScreen): asked to fetch once, then how it stands until the vault is here, and not
        // again after that. What eusync said last is then whatever that last answer was, often "running".
        runBlocking { p.m.keyIdsIn(LockModel.EUSYNC_REF); p.m.askEusync(carry = true) }
        until("the vault brought to $name") { runBlocking { p.m.askEusync(carry = false); !p.m.keyIdsIn(LockModel.EUSYNC_REF).isNullOrEmpty() } && p.headerHere() }
        val ids = runBlocking { p.m.keyIdsIn(LockModel.EUSYNC_REF) }!!
        var got: Phrase? = null
        p.m.bringFromOtherDevice({ ids }) { got = it }
        return Triple(p, ids, { got })
    }

    private fun give(c: Device) { c.m.giveToOtherDevice(runBlocking { c.m.fresh(pass.toCharArray()) }!!) }

    @Test fun aPhoneIsLetInWithSixFiguresAndNoWords() {
        val cloud = Cloud(); val c = computer(cloud)
        assertNull(c.m.handHaveRefusal())
        val (p, ids, got) = phone(cloud)
        assertEquals(setOf(c.m.record!!.keyId), ids)
        assertEquals(LockModel.HandNew.Waiting, p.m.handNew)
        give(c)
        until("figures on the phone") { p.m.handNew is LockModel.HandNew.Figures }
        until("asked for on the computer") { c.m.handHave == LockModel.HandHave.Typing }
        assertNull("nothing handed before the figures", got())
        val figures = (p.m.handNew as LockModel.HandNew.Figures).figures
        assertFalse("not six figures: not taken, and no try used", c.m.handFigures("12345"))
        assertTrue(c.m.handFigures(Handover.shown(figures)))
        until("handed over") { got() != null }
        assertEquals(LockModel.HandHave.Done, c.m.handHave); assertEquals(LockModel.HandNew.Off, p.m.handNew)
        // the phone opens the vault with what it was handed, as with typed words
        p.m.establish(got()!!, LockModel.EUSYNC_REF, LockModel.EUSYNC_LABEL)
        until("open on the phone") { p.m.screen is LockModel.Screen.Quick || p.m.screen == LockModel.Screen.Open }
        (p.m.screen as? LockModel.Screen.Quick)?.let { p.m.skipQuick(it.phrase) }; settled(p.m)
        assertEquals("one", p.m.vault.live.first { it.current.title == "Mail" }.current.password)
        assertEquals(c.m.record!!.keyId, p.m.record!!.keyId)
        // what travelled: the phone's ask is taken back, and nothing in the record's folder is the secret or the figures
        assertEquals("{}", p.file(Handover.NEW))
        val travelled = cloud.files.filterKeys { "/${Handover.DIR}/" in it }
        assertTrue(travelled.keys.toString(), travelled.keys.all { it.endsWith("/new.json") || it.endsWith("/have.json") })
        assertTrue(travelled.values.none { figures in String(it) })
    }

    /**
     * THE FAULT OF 2026-12-23, by itself: the last thing eusync said before the hand-over began was "running" (the
     * answer to the ask that fetched the vault), and nothing on the new device's page asks again. Every step must
     * still be carried, by asks of the hand-over's own, without anyone pressing a sync.
     */
    @Test fun everyStepIsAskedForAlsoWhenEusyncLastSaidRunning() {
        val cloud = Cloud(); val c = computer(cloud)
        val p = Device("phone", cloud, phone = true); until("welcome") { p.m.screen == LockModel.Screen.Welcome }
        p.m.beginRecover()
        runBlocking { p.m.keyIdsIn(LockModel.EUSYNC_REF) }
        // the vault comes with runs of the test's own, so that the one answer the model holds is a "running"
        until("the vault brought") { p.quick(); !runBlocking { p.m.keyIdsIn(LockModel.EUSYNC_REF) }.isNullOrEmpty() && p.headerHere() }
        p.startsAfterMs = 400
        assertTrue("the answer to a carry says running", runBlocking { p.m.askEusync(carry = true) }!!.running)
        p.startsAfterMs = 20
        val ids = runBlocking { p.m.keyIdsIn(LockModel.EUSYNC_REF) }!!
        val before = p.asks.get()
        var got: Phrase? = null
        p.m.bringFromOtherDevice({ ids }) { got = it }
        give(c)
        until("figures on the phone") { p.m.handNew is LockModel.HandNew.Figures }
        until("asked for on the computer") { c.m.handHave == LockModel.HandHave.Typing }
        assertTrue(c.m.handFigures((p.m.handNew as LockModel.HandNew.Figures).figures))
        until("handed over") { got != null }
        assertTrue("the phone's hand-over asked eusync for a run at each of its steps: ${p.asks.get() - before}", p.asks.get() - before >= 3)
    }

    /** eusync was asked and its run does not start (Android holds it back): the page is told, and told again when it has. */
    @Test fun aRunThatDoesNotStartIsSaid() {
        val cloud = Cloud(); computer(cloud); val (p, _, _) = phone(cloud)
        p.m.clearBringing()
        p.m.handSlowMs = 150; p.startsAfterMs = 1_500
        p.m.bringFromOtherDevice({ emptySet() }) { }
        until("said to be slow") { p.m.handSlow }
        assertTrue(handoverTroubleOf(p.m)!!.contains("has not finished"))
        p.startsAfterMs = 20
        until("no longer slow") { !p.m.handSlow }
        assertNull(handoverTroubleOf(p.m))
        p.m.clearBringing()
    }
    private fun handoverTroubleOf(m: LockModel) = com.eumeter.keys.ui.handoverTrouble(m.eusync, m.eusyncAsked, m.handSlow, m.platform.deviceWord)

    /**
     * A CHANGE IS SENT AT ONCE (decisions B19.1, docs/EUSAFE.md): a save on the open vault asks eusync for a run by
     * itself, several saves make few asks, and the other device has it after a run of its own. Quiet where eusync is
     * not running or carries nothing, and nothing is asked once locked.
     */
    @Test fun aSaveAsksEusyncByItselfAndQuietlyWhereItCannot() {
        val cloud = Cloud(); val c = computer(cloud)
        c.m.carrySettleMs = 80
        until("quiet after the first sending") { Thread.sleep(300); !runBlocking { c.m.askEusync(carry = false) }!!.running }
        val before = c.asks.get()
        repeat(5) { n -> runBlocking { c.m.saveNow(null, EntryDraft(title = "Shop $n", user = "ada", password = "two")) } }
        until("asked by itself") { c.asks.get() > before }
        until("in the record's folder") { runBlocking { c.m.askEusync(carry = false) }?.sent == true }
        assertTrue("five saves close together made ${c.asks.get() - before} asks", c.asks.get() - before <= 2)
        assertTrue(cloud.files.keys.any { "/vault/" in it })

        // eusync is on the computer and not running: it is not asked to carry (which would start it), and nothing is said
        Thread.sleep(300); val quiet = c.asks.get(); c.answers = false
        runBlocking { c.m.saveNow(null, EntryDraft(title = "Quiet", user = "ada", password = "three")) }; Thread.sleep(500)
        assertEquals(quiet, c.asks.get())
        // eusync is there and carries no record: not asked either
        c.answers = true; c.carries = false
        runBlocking { c.m.saveNow(null, EntryDraft(title = "Unset", user = "ada", password = "four")) }; Thread.sleep(500)
        assertEquals(quiet, c.asks.get())
        // locked before the moment has passed: no ask leaves a locked eusafe
        c.carries = true; c.m.carrySettleMs = 600
        runBlocking { c.m.saveNow(null, EntryDraft(title = "Late", user = "ada", password = "five")) }
        c.m.lock(); until("locked") { c.m.screen == LockModel.Screen.Locked }
        Thread.sleep(900); assertEquals(quiet, c.asks.get())
    }

    @Test fun wrongFiguresEndItOnBothAndNothingCrosses() {
        val cloud = Cloud(); val c = computer(cloud); val (p, _, got) = phone(cloud)
        give(c)
        until("figures") { p.m.handNew is LockModel.HandNew.Figures && c.m.handHave == LockModel.HandHave.Typing }
        val figures = (p.m.handNew as LockModel.HandNew.Figures).figures
        assertTrue(c.m.handFigures("%06d".format((figures.toInt() + 1) % 1_000_000)))
        until("ended on the computer") { c.m.handHave is LockModel.HandHave.Failed }
        until("ended on the phone") { p.m.handNew is LockModel.HandNew.Failed }
        assertTrue((p.m.handNew as LockModel.HandNew.Failed).why.contains("were not these"))
        assertFalse("no second try", c.m.handFigures(figures))
        Thread.sleep(300); assertNull(got())
        assertFalse(cloud.files.filterKeys { it.endsWith("/have.json") }.values.any { "sealed" in String(it) })
        assertEquals(LockModel.Screen.Recover, p.m.screen)
    }

    @Test fun aSecondDeviceAskingALockAndNobodyAnsweringAllEndIt() {
        val cloud = Cloud(); val c = computer(cloud); val (p, _, got) = phone(cloud)
        give(c)
        until("figures") { p.m.handNew is LockModel.HandNew.Figures && c.m.handHave == LockModel.HandHave.Typing }
        // another device asks into the same folder while the figures wait: the computer stops, whoever it was
        val (p2, _, got2) = phone(cloud, "second")
        until("stopped") { c.m.handHave is LockModel.HandHave.Failed }
        assertTrue((c.m.handHave as LockModel.HandHave.Failed).why.contains("Another device"))
        assertFalse(c.m.handFigures((p.m.handNew as? LockModel.HandNew.Figures)?.figures ?: "000000"))
        p.m.clearBringing(); p2.m.clearBringing()

        // the computer locks while it waits: the hand-over is over, and the phone hears it
        val (p3, _, got3) = phone(cloud, "third")
        c.m.clearGiving(); give(c)
        until("figures again") { p3.m.handNew is LockModel.HandNew.Figures && c.m.handHave == LockModel.HandHave.Typing }
        c.m.lock(); until("locked") { c.m.screen == LockModel.Screen.Locked }
        assertEquals(LockModel.HandHave.Off, c.m.handHave)
        until("the phone hears") { p3.m.handNew is LockModel.HandNew.Failed }
        assertFalse("a locked eusafe takes no figures", c.m.handFigures("123456"))

        // nobody answers: it ends by itself and takes its ask back
        val (p4, _, got4) = phone(cloud, "fourth")
        p4.m.clearBringing(); p4.m.handSessionMs = 200
        p4.m.bringFromOtherDevice({ emptySet() }) { }
        until("gave up") { p4.m.handNew is LockModel.HandNew.Failed }
        // (it says so first and takes the ask back as it ends, a moment later and on a thread of its own: waited for, not read at once)
        val saidAt = System.currentTimeMillis()
        until("its ask taken back") { p4.file(Handover.NEW)?.contains("\"end\"") == true }
        // (and promptly: it is the next thing the same turn does, one small file; five seconds is a machine at its worst, not a wait)
        (System.currentTimeMillis() - saidAt).let { assertTrue("the ask was taken back only after $it ms", it < 5_000) }
        assertNull(got()); assertNull(got2()); assertNull(got3()); assertNull(got4())
    }

    /**
     * Someone in the middle who has seen the new device's figures asks the device that has the vault again and
     * again, never revealing, until an ask's figures happen to be the same. Each answer is one blind try in a
     * million, so one hand-over answers [Handover.MAX_ASKS] asks and the next ends it, said in words (2026-12-25,
     * the fifth read's finding 3; it used to answer every ask, about three hundred in a session).
     */
    @Test fun oneHandOverAnswersAFewAsksAndTheNextEndsIt() {
        val cloud = Cloud(); val c = computer(cloud)
        c.m.handPollMs = 30
        give(c)
        val dir = File(c.data, "carry/" + Handover.DIR).also { it.mkdirs() }
        val answers = HashSet<String>()
        repeat(Handover.MAX_ASKS) { i ->
            val ask = Handover.begin(System.currentTimeMillis())
            File(dir, Handover.NEW).writeText(ask.ask)
            until("ask $i answered") { Handover.parse(c.file(Handover.HAVE))?.let { it.optString("id") == ask.id && it.optString("t") != "end" } == true }
            answers += c.file(Handover.HAVE)!!
            assertEquals("still waiting, no figures were revealed", LockModel.HandHave.Waiting, c.m.handHave)
        }
        assertEquals("a fresh key each time", Handover.MAX_ASKS, answers.size)
        val further = Handover.begin(System.currentTimeMillis())
        File(dir, Handover.NEW).writeText(further.ask)
        until("ended") { c.m.handHave is LockModel.HandHave.Failed }
        assertEquals(LockModel.HAND_TOO_MANY, (c.m.handHave as LockModel.HandHave.Failed).why)
        until("said to the other side") { Handover.parse(c.file(Handover.HAVE))?.optString("t") == "end" }
        Thread.sleep(200)
        assertFalse("the further ask is never answered", Handover.parse(c.file(Handover.HAVE))?.optString("id") == further.id)
        assertFalse("and takes no figures", c.m.handFigures("123456"))
    }

    /**
     * THE FOURTH READ'S PROBE, AS A TEST (2026-12-25): forty asks put into this computer's hand-over folder one after
     * the other, as a program that only writes eusync's files would, each waited for as long as an answer could take.
     * It used to get forty answers, each a fresh try at the six figures. It gets [Handover.MAX_ASKS], the hand-over
     * ends at the next, and the thirty-six after that are answered by nothing at all.
     */
    @Test fun fortyAsksOnTheComputerGetThreeAnswers() {
        val cloud = Cloud(); val c = computer(cloud)
        c.m.handPollMs = 20
        give(c)
        val dir = File(c.data, "carry/" + Handover.DIR).also { it.mkdirs() }
        val answered = HashSet<String>()
        repeat(40) { i ->
            val ask = Handover.begin(System.currentTimeMillis())
            File(dir, Handover.NEW).writeText(ask.ask)
            fun mine() = Handover.parse(c.file(Handover.HAVE))?.let { it.optString("id") == ask.id && it.optString("t") != "end" } == true
            if (i < Handover.MAX_ASKS) until("ask $i answered") { mine() }
            else { if (i == Handover.MAX_ASKS) until("ended") { c.m.handHave is LockModel.HandHave.Failed }; Thread.sleep(120) }
            if (mine()) answered += ask.id
        }
        assertEquals("forty asks, three answers", Handover.MAX_ASKS, answered.size)
        assertEquals(LockModel.HAND_TOO_MANY, (c.m.handHave as LockModel.HandHave.Failed).why)
        assertFalse("and no figures are taken after it ended", c.m.handFigures("123456"))
    }

    @Test fun onlyWhereEusyncCarriesTheVault() {
        val d = Device("alone", Cloud(), phone = false)
        until("welcome") { d.m.screen == LockModel.Screen.Welcome }
        d.m.begin(null); val ph = (d.m.screen as LockModel.Screen.Start).phrase
        d.m.startVault(ph, pass.toCharArray(), false); until("open") { d.m.screen == LockModel.Screen.Open && !d.m.busy }
        assertTrue(d.m.handHaveRefusal()!!.contains("eusync"))
        d.m.giveToOtherDevice(ByteArray(32)); assertTrue(d.m.handHave is LockModel.HandHave.Failed)
    }
}
