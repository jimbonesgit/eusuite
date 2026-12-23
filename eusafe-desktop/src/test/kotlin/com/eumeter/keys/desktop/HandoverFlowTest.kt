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
        private fun said() = VaultCarry.State(true, false, File(data, "carry").takeIf { it.isDirectory }?.let { VaultPass.waiting(CarryFolderTree(it), agreed) }, at, why, stored = VaultPass.stored(agreed, at))
        private val base: LockPlatform = if (phone) PhoneFlowTest.FakePhone(config, data).also { it.hasFinger = false; it.eusync = true } else DesktopPlatform(config, data)
        val platform = object : LockPlatform by base {
            override val eusyncHere get() = true
            override fun handoverDir(): File = File(data, "carry/" + Handover.DIR)
            override suspend fun eusyncVault(carry: Boolean): VaultCarry.State? { if (carry) quick(); return VaultCarry.parse(said().toJson()) }
        }
        val m = LockModel(platform, CoroutineScope(SupervisorJob() + Dispatchers.Default)).also { it.start(); it.handPollMs = 30; it.handCarryMs = 60 }
        fun file(n: String) = File(data, "carry/${Handover.DIR}/$n").takeIf { it.isFile }?.readText()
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
        c.m.keepWithEusync(); until("sent") { c.m.eusync?.sent == true }
        return c
    }

    /** A phone with nothing, on the page that brings the vault: eusync has fetched it, and the phone asks to be let in. */
    private fun phone(cloud: Cloud, name: String = "phone"): Triple<Device, Set<String>, () -> Phrase?> {
        val p = Device(name, cloud, phone = true); until("welcome") { p.m.screen == LockModel.Screen.Welcome }
        p.m.beginRecover()
        runBlocking { p.m.keyIdsIn(LockModel.EUSYNC_REF); p.m.askEusync(carry = true) }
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

    @Test fun onlyWhereEusyncCarriesTheVault() {
        val d = Device("alone", Cloud(), phone = false)
        until("welcome") { d.m.screen == LockModel.Screen.Welcome }
        d.m.begin(null); val ph = (d.m.screen as LockModel.Screen.Start).phrase
        d.m.startVault(ph, pass.toCharArray(), false); until("open") { d.m.screen == LockModel.Screen.Open && !d.m.busy }
        assertTrue(d.m.handHaveRefusal()!!.contains("eusync"))
        d.m.giveToOtherDevice(ByteArray(32)); assertTrue(d.m.handHave is LockModel.HandHave.Failed)
    }
}
