package com.eumeter.eumessages.desktop

import com.eumeter.common.SealedCarry
import com.eumeter.eumessages.ThreadCarry
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Base64

/**
 * THE PHONE'S MESSAGES THROUGH EUSYNC, SEALED (docs/EUSAFE_PROTECT.md P4): the phone's writer (ThreadCarry.Writer,
 * the same code the phone runs) over a made-up store, the files as eusync would carry them (copied byte for byte),
 * and this computer opening them into a real Store. Made-up messages, throwaway folders and keys only.
 */
class CarryThroughEusyncTest {
    @get:Rule val tmp = TemporaryFolder()

    private val raw = ByteArray(32) { (it * 7).toByte() }
    private fun key() = SealedCarry.Key.of(raw)!!

    /** A phone's store, made up. */
    private class Phone(override var epoch: String = "e1") : ThreadCarry.Source {
        val msgs = sortedMapOf<Long, ThreadCarry.Msg>()
        val laters = ArrayList<ThreadCarry.Later>()
        override fun msgsAfter(row: Long, max: Int) = msgs.tailMap(row + 1).entries.take(max).map { it.key to it.value }
        override fun msgRows(): Set<Long> = msgs.keys.toSet()
        override fun eachMsg(f: (Long, ThreadCarry.Msg) -> Unit) = msgs.forEach { (r, m) -> f(r, m) }
        override fun later(): List<ThreadCarry.Later> = laters.toList()
    }

    private fun m(text: String, time: Long, key: String = "anna", out: Boolean = false) =
        ThreadCarry.Msg("org.signal", key, if (key == "anna") "Anna Berg" else "Bob", false, "", if (out) "" else "Anna Berg", text, time, out)

    private class Rig(val phoneCarry: File, val phoneState: File, val desk: File, val deskStore: Store)

    private fun rig(): Rig {
        val desk = tmp.newFolder("desk-home")
        return Rig(tmp.newFolder("phone-carry"), tmp.newFolder("phone-state"), desk, Store(desk))
    }

    private fun writer(r: Rig, clock: () -> Long = System::currentTimeMillis) = ThreadCarry.Writer(r.phoneCarry, r.phoneState, "phoneA", key(), clock)

    /** What eusync does: the phone's carry folder, byte for byte, into the computer's. */
    private fun carry(r: Rig) { File(r.phoneCarry, "threads").copyRecursively(File(r.desk, "carry/threads"), overwrite = true) }

    private fun deskCarry(r: Rig): DeskCarry = DeskCarry(r.deskStore, askEusafe = { null }, readSoon = false).also {
        it.setOn(true)
        assertTrue(it.keyIn(JSONObject().put("key", Base64.getEncoder().encodeToString(raw))).optBoolean("ok"))
    }

    private fun texts(s: Store, title: String = "Anna Berg"): List<String> {
        val c = s.conversations(null, "", false, false).firstOrNull { it.conv.title == title }?.conv ?: return emptyList()
        return s.messages(c.id).map { it.text }
    }

    @Test fun roundTripSearchableAndNeverNews() {
        val r = rig()
        val phone = Phone().apply {
            msgs[1] = m("dinner on Tuesday?", 1_000); msgs[2] = m("yes, at eight", 2_000, out = true); msgs[3] = m("bring the plums", 3_000, key = "bob")
            laters += ThreadCarry.Later("org.signal", "bob", "Bob", 99_000, "ask about plums")
        }
        assertEquals(4, writer(r).bringUpToDate(phone).written)
        carry(r)
        val dc = deskCarry(r)
        val read = dc.readNow()!!
        assertEquals(4, read.applied); assertEquals(0, read.refused)
        assertEquals(listOf("dinner on Tuesday?", "yes, at eight"), texts(r.deskStore))
        // searched like every message here
        assertEquals(listOf("Bob"), r.deskStore.conversations(null, "plums", false, false).map { it.conv.title })
        // history, not news: nothing counted unread
        assertTrue(r.deskStore.conversations(null, "", false, false).all { it.conv.unread == 0 })
        // the answer-later mark came with it
        val bob = r.deskStore.convByKey("org.signal", "bob")!!
        assertEquals(99_000L, bob.remindAt); assertEquals("ask about plums", bob.remindNote)
        // read again: nothing new
        assertEquals(0, dc.readNow()!!.applied)
        assertEquals(3L, r.deskStore.carriedCount())
    }

    @Test fun eusyncSeesOnlySealedBytes() {
        val r = rig()
        val phone = Phone().apply { msgs[1] = m("the secret is 4417", 1_000); laters += ThreadCarry.Later("org.signal", "anna", "Anna Berg", 5, "call mum") }
        writer(r).bringUpToDate(phone)
        val all = File(r.phoneCarry, "threads").walk().filter { it.isFile }.joinToString("\n") { it.readText() }
        for (word in listOf("secret", "4417", "Anna", "signal", "call mum", "m:e1:1")) assertFalse(word, all.contains(word))
        assertTrue(all.lines().filter { it.isNotBlank() }.all { it.startsWith("EUC1 ") })
        // and nothing of the key or the writer's ledger is in the carry folder
        assertEquals(setOf("threads"), r.phoneCarry.list()!!.toSet())
    }

    @Test fun tamperedOrMovedLinesAreRefused() {
        val r = rig()
        val phone = Phone().apply { msgs[1] = m("first", 1_000); msgs[2] = m("second", 2_000) }
        writer(r).bringUpToDate(phone)
        carry(r)
        val f = File(r.desk, "carry/threads/phoneA.eucl")
        val lines = f.readLines()
        // the second line edited by someone without the key; the first copied into another device's file
        val body = lines[1].substringAfterLast(' ')
        val bad = lines[1].substringBeforeLast(' ') + " " + body.substring(0, 20) + (if (body[20] == 'A') 'B' else 'A') + body.substring(21)
        f.writeText(lines[0] + "\n" + bad + "\n")
        File(r.desk, "carry/threads/phoneB.eucl").writeText(lines[0] + "\n")
        val read = deskCarry(r).readNow()!!
        assertEquals(1, read.applied); assertEquals(2, read.refused)
        assertEquals(listOf("first"), texts(r.deskStore))
    }

    @Test fun aLongMessageStillFitsTheDoorAndAnOversizedFileIsNotRead() {
        val r = rig()
        writer(r).bringUpToDate(Phone().apply { msgs[1] = m("x".repeat(300_000), 1_000) })
        val f = File(r.phoneCarry, "threads/phoneA.eucl")
        assertTrue(f.length() < SealedCarry.PIECE)
        carry(r)
        // a file no phone could have written (longer than its door hands): left unread, said
        File(r.desk, "carry/threads/phoneZ.eucl").writeBytes(ByteArray(SealedCarry.DOOR + 1) { 'A'.code.toByte() })
        val read = deskCarry(r).readNow()!!
        assertEquals(1, read.applied); assertEquals(1, read.refused)
        assertTrue(texts(r.deskStore).single().endsWith("[cut: longer on the phone]"))
    }

    @Test fun anotherKeyIsSaidNotGuessed() {
        val r = rig()
        ThreadCarry.Writer(r.phoneCarry, r.phoneState, "phoneA", SealedCarry.Key.of(ByteArray(32) { 3 })!!).bringUpToDate(Phone().apply { msgs[1] = m("hi", 1) })
        carry(r)
        val dc = deskCarry(r)
        val read = dc.readNow()!!
        assertEquals(0, read.applied); assertEquals(1, read.otherKey)
        assertTrue(dc.status().contains("other recovery words"))
    }

    @Test fun deletionCarriedAndAnOlderFilePutBackUndoesNothing() {
        val r = rig()
        var now = 10_000L
        val w = writer(r) { now }
        val phone = Phone().apply { msgs[1] = m("keep me", 1_000); msgs[2] = m("delete me", 2_000) }
        w.bringUpToDate(phone)
        carry(r)
        val old = File(r.desk, "carry/threads/phoneA.eucl").readBytes()   // the file as it was, kept by someone
        val dc = deskCarry(r)
        dc.readNow()
        assertEquals(listOf("keep me", "delete me"), texts(r.deskStore))
        // deleted on the phone, and the first message's words changed (an edit): both told by a line
        now = 20_000
        phone.msgs.remove(2L); phone.msgs[1] = m("keep me (edited)", 1_000)
        w.bringUpToDate(phone, lookOver = true)
        carry(r)
        dc.readNow()
        assertEquals(listOf("keep me (edited)"), texts(r.deskStore))
        // the older file put back (a rollback by the cloud, a stale copy): read again from its start, it changes nothing
        File(r.desk, "carry/threads/phoneA.eucl").writeBytes(old)
        val again = dc.readNow()!!
        assertEquals(0, again.applied); assertEquals(2, again.stale)
        assertEquals(listOf("keep me (edited)"), texts(r.deskStore))
    }

    @Test fun deleteAllOnThePhoneGoesHereToo() {
        val r = rig()
        val w = writer(r)
        val phone = Phone("e1").apply { msgs[1] = m("old one", 1_000) }
        w.bringUpToDate(phone); carry(r)
        val dc = deskCarry(r); dc.readNow()
        assertEquals(listOf("old one"), texts(r.deskStore))
        // "Delete all": a new store (epoch), its rows numbered from 1 again
        phone.epoch = "e2"; phone.msgs.clear(); phone.msgs[1] = m("new one", 5_000)
        w.bringUpToDate(phone); carry(r); dc.readNow()
        assertEquals(listOf("new one"), texts(r.deskStore))
    }

    @Test fun oneCopyBesideWhatBluetoothBrought() {
        val r = rig()
        // the Bluetooth link told this computer first (Link.kt, the phone's msg line)
        val link = Link(r.deskStore, null, eusync = { null }, recheckMs = 0, wire = { object : Wire {
            override fun start(onLine: (String) -> Unit) {}; override fun write(line: String) {}; override fun stop() {}
        } })
        link.heard(JSONObject().put("t", "hello").put("epoch", "e1").put("name", "Phone").toString())
        link.heard(JSONObject().put("t", "msg").put("id", 1).put("pkg", "org.signal").put("key", "anna").put("title", "Anna Berg").put("group", false)
            .put("addr", "").put("sender", "Anna Berg").put("text", "dinner on Tuesday?").put("time", 1_000).put("out", false).toString())
        // then the carry brings the same message, and one more
        val phone = Phone().apply { msgs[1] = m("dinner on Tuesday?", 1_000); msgs[2] = m("and wine", 2_000) }
        writer(r).bringUpToDate(phone); carry(r)
        deskCarry(r).readNow()
        assertEquals(listOf("dinner on Tuesday?", "and wine"), texts(r.deskStore))
        // a deletion on the phone takes the row the link brought too (the same message)
        phone.msgs.remove(1L)
        writer(r).bringUpToDate(phone); carry(r)
        DeskCarry(r.deskStore, askEusafe = { null }, readSoon = false).readNow()
        assertEquals(listOf("and wine"), texts(r.deskStore))
    }

    @Test fun offUntilSwitchedOn() {
        val r = rig()
        val dc = DeskCarry(r.deskStore, askEusafe = { error("eusafe is not asked while off") })
        assertFalse(dc.on)
        assertNull(dc.readNow())
        assertEquals(emptyList<String>(), dc.offers())
        // a key handed while off is refused, and no carry folder is made
        assertFalse(dc.keyIn(JSONObject().put("key", Base64.getEncoder().encodeToString(raw))).optBoolean("ok"))
        assertFalse(File(r.desk, "carry").exists()); assertFalse(File(r.desk, "carry.key").exists())
        // the phone's writer is only ever run while its switch is on (PhoneCarry.kick); with nothing new it writes nothing
        val w = writer(r)
        w.bringUpToDate(Phone())
        assertTrue(File(r.phoneCarry, "threads").listFiles().orEmpty().isEmpty())
    }

    @Test fun switchedOnItWantsAKeyThenHasOneAndOffForgetsIt() {
        val r = rig()
        var asked = 0
        val dc = DeskCarry(r.deskStore, askEusafe = { asked++; JSONObject().put("ok", false) })
        dc.setOn(true)
        Thread.sleep(300)
        assertEquals(listOf(SealedCarry.WANTED), dc.offers())
        assertTrue(asked >= 1)
        assertTrue(File(r.desk, "carry/threads").isDirectory)
        assertFalse(dc.keyIn(JSONObject().put("key", Base64.getEncoder().encodeToString(ByteArray(8)))).optBoolean("ok"))
        assertTrue(dc.keyIn(JSONObject().put("key", Base64.getEncoder().encodeToString(raw))).optBoolean("ok"))
        // held, it says so in hello (eusafe hands it again at each unlock); the same key changes nothing
        assertEquals(listOf(SealedCarry.HAS), dc.offers())
        assertTrue(dc.keyIn(JSONObject().put("key", Base64.getEncoder().encodeToString(raw))).optBoolean("ok"))
        assertTrue(File(r.desk, "carry.key").readBytes().contentEquals(raw))
        val perms = java.nio.file.Files.getPosixFilePermissions(File(r.desk, "carry.key").toPath())
        assertEquals(java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"), perms)
        dc.setOn(false)
        assertFalse(File(r.desk, "carry.key").exists())
    }

    // ── fresh review, 2026-12-19 (docs/EUSAFE_PROTECT.md P4) ─────────────────

    private fun forge(r: Rig, device: String, uid: String, at: Long, data: JSONObject?) {
        val line = SealedCarry.seal(key(), SealedCarry.scope(ThreadCarry.APP, ThreadCarry.KIND, device),
            com.eumeter.common.CarryJournal.line(uid, at, device, data), java.security.SecureRandom())
        File(r.desk, "carry/threads").mkdirs()
        File(r.desk, "carry/threads/$device.eucl").appendText(line + "\n")
    }

    @Test fun anotherKeyHolderCantDeleteChangeOrFreezeThisPhonesMessages() {
        val r = rig()
        var now = 10_000L
        val w = writer(r) { now }
        val phone = Phone().apply { msgs[1] = m("keep me", 1_000) }
        w.bringUpToDate(phone); carry(r)
        val dc = deskCarry(r); dc.readNow()
        // another device holding the key (a second phone, one stood down in eusync) writes, in its own file, lines
        // for phone A's uid: a deletion and an edit, dated far ahead so A's own later lines would count as older
        forge(r, "phoneB", "m:e1:1", Long.MAX_VALUE - 1, null)
        forge(r, "phoneB", "m:e1:1", Long.MAX_VALUE, ThreadCarry.Msg("org.signal", "anna", "Anna Berg", false, "", "Anna Berg", "forged", 1_000, false).json())
        dc.readNow()
        assertTrue(texts(r.deskStore).contains("keep me"))
        assertFalse(texts(r.deskStore).contains("keep me (edited)"))
        // and phone A's own edit still lands: nothing of A's was frozen
        now = 20_000; phone.msgs[1] = m("keep me (edited)", 1_000)
        w.bringUpToDate(phone, lookOver = true); carry(r)
        dc.readNow()
        assertTrue(texts(r.deskStore).contains("keep me (edited)"))
        assertFalse(texts(r.deskStore).contains("keep me"))
    }

    @Test fun oneLineThatCantBeLandedNeverStopsTheLinesAfterIt() {
        val r = rig()
        writer(r).bringUpToDate(Phone().apply { msgs[1] = m("first", 1_000); msgs[2] = m("second", 2_000); msgs[3] = m("third", 3_000) })
        carry(r)
        val landed = ArrayList<String>()
        val sink = object : ThreadCarry.Sink {
            override fun appliedAt(uid: String) = Long.MIN_VALUE
            override fun msg(uid: String, at: Long, m: ThreadCarry.Msg) { if (m.text == "second") error("cannot land"); landed += m.text }
            override fun msgGone(uid: String, at: Long) {}
            override fun later(uid: String, at: Long, l: ThreadCarry.Later) {}
            override fun laterGone(uid: String, at: Long, pkg: String, key: String) {}
        }
        val offsets = HashMap<String, Long>()
        val read = ThreadCarry.read(File(r.desk, "carry"), key(), sink, offsets)
        assertEquals(listOf("first", "third"), landed)
        assertEquals(2, read.applied); assertEquals(1, read.refused)
        assertEquals(File(r.desk, "carry/threads/phoneA.eucl").length(), offsets["phoneA.eucl"])
    }

    @Test fun aNumberTakenAgainHereIsNeverReachedByThePhonesLaterLines() {
        val r = rig()
        val w = writer(r)
        val phone = Phone().apply { msgs[1] = m("from the phone", 1_000) }
        w.bringUpToDate(phone); carry(r)
        val dc = deskCarry(r); dc.readNow()
        val s = r.deskStore
        // deleted here (the newest row), then a message heard here alone, in another conversation, takes its number
        val anna = s.convByKey("org.signal", "anna")!!
        val row = s.messages(anna.id).single().id
        s.deleteMsg(row)
        s.ingest("org.signal", Parsed("carl", "Carl", false, styled = true, messages = listOf(Incoming("Carl", "heard here", 5_000, false))))
        val carl = s.convByKey("org.signal", "carl")!!
        assertEquals(row, s.messages(carl.id).single().id)
        // the phone deletes its message: Carl's is not touched
        phone.msgs.remove(1L); w.bringUpToDate(phone); carry(r); dc.readNow()
        assertEquals(listOf("heard here"), s.messages(carl.id).map { it.text })
    }

    @Test fun aPhoneRowsNumberUsedAgainLandsInItsOwnConversationAtOnce() {
        val r = rig()
        val w = writer(r)
        val phone = Phone().apply { msgs[1] = m("a", 1_000); msgs[2] = m("b", 2_000) }
        w.bringUpToDate(phone); carry(r)
        val dc = deskCarry(r); dc.readNow()
        // on the phone the newest message is deleted and the next one, in Bob's chat, takes its number, between two runs
        phone.msgs.remove(2L); phone.msgs[2] = m("bring the plums", 3_000, key = "bob")
        w.bringUpToDate(phone, lookOver = false); carry(r); dc.readNow()
        assertEquals(listOf("a"), texts(r.deskStore))
        assertEquals(listOf("bring the plums"), texts(r.deskStore, "Bob"))
    }

    @Test fun aKeyFollowsTheWords() {
        val r = rig()
        val phone = Phone().apply { msgs[1] = m("before", 1_000) }
        writer(r).bringUpToDate(phone)
        carry(r)
        val dc = deskCarry(r); dc.readNow()
        // eusafe recovered with other words on both: the phone's eumessages and this one are handed the new key
        val other = ByteArray(32) { 5 }
        phone.msgs[2] = m("after", 2_000)
        ThreadCarry.Writer(r.phoneCarry, r.phoneState, "phoneA", SealedCarry.Key.of(other)!!).bringUpToDate(phone)
        carry(r)
        assertTrue(dc.keyIn(JSONObject().put("key", Base64.getEncoder().encodeToString(other))).optBoolean("ok"))
        assertTrue(File(r.desk, "carry.key").readBytes().contentEquals(other))
        dc.readNow()
        assertEquals(listOf("before", "after"), texts(r.deskStore))
        // the lines from before the change stay in the journal, but aren't reported while everything is read
        assertFalse(dc.status().contains("other recovery words"))
    }

    @Test fun theCarryNeverGoesIntoABackup() {
        for (p in listOf("carry/", "carry/threads/phoneA.eucl", "carry-state/", "carry-state/device", "carry-key.bin")) assertTrue(p, ThreadCarry.keptOutOfBackup(p))
        for (p in listOf("media/", "media/a.jpg", "carrying.txt", "senders/")) assertFalse(p, ThreadCarry.keptOutOfBackup(p))
    }

    @Test fun theLongestLineAPhoneCanWriteFitsTheDoor() {
        // every field at its cut, of characters a JSON writer escapes to six bytes each
        val esc = "\u0001"; val wide = "\u2001"
        val worst = ThreadCarry.Msg(esc.repeat(200), esc.repeat(1000), esc.repeat(1000), true, esc.repeat(1000), esc.repeat(1000), wide.repeat(ThreadCarry.MAX_TEXT + 10), Long.MAX_VALUE, true)
        val plain = com.eumeter.common.CarryJournal.line("m:" + "e".repeat(36) + ":" + Long.MAX_VALUE, Long.MAX_VALUE, "d".repeat(64), worst.json())
        val sealed = SealedCarry.seal(key(), SealedCarry.scope(ThreadCarry.APP, ThreadCarry.KIND, "d".repeat(64)), plain, java.security.SecureRandom())
        assertTrue("${sealed.length}", sealed.toByteArray().size + 1 <= SealedCarry.DOOR)
    }
}
