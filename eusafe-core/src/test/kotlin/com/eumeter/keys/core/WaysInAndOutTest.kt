package com.eumeter.keys.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.SecureRandom
import java.util.Base64

/**
 * 2026-11-22: the PIN's wrap and its record, the wait after wrong tries, the
 * two exports (and back in through the importer), and an authenticator app's
 * export code.
 */
class WaysInAndOutTest {
    @get:Rule val tmp = TemporaryFolder()

    private var now = 1_731_700_000_000L

    private fun session(phrase: Phrase, device: String, local: File) =
        VaultSession(VaultKeys.of(phrase), device, FileFolder(local), null, { now }).also { it.refresh() }

    // ---- the PIN ------------------------------------------------------------------

    @Test fun aPinWrapIsThePassphraseWrapAndTheRecordKeepsIt() {
        val p = Phrase.generate()
        val e = p.entropy()
        val pin = PassphraseWrap.wrap(e, "271828".toCharArray(), "dev1", SecureRandom(), cost = Hard.LIGHT).put("digits", true)
        val r = DeviceRecord("dev1", VaultKeys.of(p).keyId, pin = pin, wordsKept = false, fails = 3, fillAsked = true)
        val back = DeviceRecord.parse(r.toJson())!!
        assertEquals(r.toString(), back.toString())
        assertFalse(back.wordsKept)
        assertEquals(3, back.fails)
        assertTrue(back.pin!!.getBoolean("digits"))
        // The PIN gives the words back, a wrong one nothing; and nothing of the words is readable in the record.
        assertEquals(p, Phrase(PassphraseWrap.unwrap(back.pin!!, "271828".toCharArray(), "dev1")!!))
        assertNull(PassphraseWrap.unwrap(back.pin!!, "271829".toCharArray(), "dev1"))
        assertNull("another device's record opens nothing", PassphraseWrap.unwrap(back.pin!!, "271828".toCharArray(), "dev2"))
        assertFalse(r.toJson().contains(Base64.getEncoder().encodeToString(e)))
        for (pair in p.words().windowed(2)) assertFalse(r.toJson().contains(pair.joinToString(" ")))
    }

    @Test fun aRecordFromBeforeTheWordsCouldWaitHasThemWritten() {
        val old = DeviceRecord.parse("""{"deviceId":"0011223344556677","keyId":"a85b1cc58c8c556e","quick":null,"lockMinutes":5}""")!!
        assertTrue(old.wordsKept)
        assertNull(old.pin)
        assertEquals(0, old.fails)
        assertFalse(old.fillAsked)
    }

    @Test fun wrongTriesEarnAWaitThatGrowsAndStops() {
        for (n in 0 until Tries.FREE) assertEquals(0, Tries.waitMs(n))
        assertEquals(30_000, Tries.waitMs(5))
        assertEquals(60_000, Tries.waitMs(6))
        assertEquals(900_000, Tries.waitMs(10))
        assertEquals(900_000, Tries.waitMs(10_000))
    }

    @Test fun theSealOpensOnlyForItsOwnPurposeAndRefusesSillyCosts() {
        val plain = "what is kept".toByteArray()
        val a = "purpose a".toByteArray(); val b = "purpose b".toByteArray()
        val s = PassphraseWrap.seal(plain, "pass".toCharArray(), a, SecureRandom(), cost = Hard.LIGHT)
        assertEquals("what is kept", String(PassphraseWrap.open(s, "pass".toCharArray(), a)!!))
        assertNull(PassphraseWrap.open(s, "pass".toCharArray(), b))
        assertNull(PassphraseWrap.open(s, "Pass".toCharArray(), a))
        assertNull(PassphraseWrap.open(JSONObject(s.toString()).put("t", 0), "pass".toCharArray(), a))
        assertNull(PassphraseWrap.open(JSONObject(s.toString()).put("m", Int.MAX_VALUE), "pass".toCharArray(), a))
        // the seal of before 2026-12-15 (PBKDF2), which is still read, and its silly rounds
        val old = PassphraseWrap.sealPbkdf2(plain, "pass".toCharArray(), a, SecureRandom(), rounds = 1000)
        assertEquals("what is kept", String(PassphraseWrap.open(old, "pass".toCharArray(), a)!!))
        assertNull(PassphraseWrap.open(JSONObject(old.toString()).put("rounds", 0), "pass".toCharArray(), a))
        assertNull(PassphraseWrap.open(JSONObject(old.toString()).put("rounds", Int.MAX_VALUE), "pass".toCharArray(), a))
        assertNull(PassphraseWrap.open(JSONObject(s.toString()).put("blob", "!!"), "pass".toCharArray(), a))
        // A device's wrap is that seal: an export's passphrase never opens one, whatever the file says.
        val wrap = PassphraseWrap.wrap(ByteArray(32) { 7 }, "pass".toCharArray(), "dev", SecureRandom(), cost = Hard.LIGHT)
        assertNull(PassphraseWrap.open(wrap, "pass".toCharArray(), "eulock-export v1".toByteArray()))
    }

    // ---- export -------------------------------------------------------------------

    private val mail = EntryDraft(EntryVersion.KIND_LOGIN, "Example mail", "me@example.org", "correct, \"horse\"\nbattery",
        listOf("https://mail.example.org", "https://example.org/login"), "line one\nline two, with a comma",
        "otpauth://totp/Example:me?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ&issuer=Example",
        listOf(EntryVersion.Field("Member no", "12345", false), EntryVersion.Field("Card PIN", "4815", true), EntryVersion.Field("Archived", "x", false)))
    private val locker = EntryDraft(kind = EntryVersion.KIND_NOTE, title = "Locker", notes = "code 4815")

    @Test fun theCsvExportComesBackThroughTheImporter() {
        val s = session(Phrase.generate(), "aaaa000000000001", tmp.newFolder("a"))
        s.save(null, mail); s.save(null, locker)
        val gone = s.save(null, EntryDraft(title = "Deleted one", password = "x")); s.delete(gone)
        val text = Export.csv(s.state.live.map { it.current })
        assertTrue(text.startsWith("name,url,username,password,totp,notes,type,"))
        assertFalse("only what is live", text.contains("Deleted one"))

        val batch = Import.read("eusafe-export.csv") { text.byteInputStream() }
        assertEquals(2, batch.items.size)
        val m = batch.items.first { it.draft.title == "Example mail" }.draft
        assertEquals(mail.copy(fields = emptyList()), m.copy(fields = emptyList()))
        // Every extra field comes back by name and value; a CSV column can't carry "hidden", so the importer guesses it.
        assertEquals(setOf("Member no" to "12345", "Card PIN" to "4815", "Archived (field)" to "x"), m.fields.map { it.name to it.value }.toSet())
        assertTrue(m.fields.first { it.name == "Card PIN" }.hidden)
        assertFalse("a field named like a flag column never archives the entry", batch.items.any { it.deleted || it.marks?.archived == true })
        val l = batch.items.first { it.draft.title == "Locker" }.draft
        assertEquals(EntryVersion.KIND_NOTE, l.kind)
        assertEquals("code 4815", l.notes)

        // And into another vault.
        val t = session(Phrase.generate(), "bbbb000000000001", tmp.newFolder("b"))
        val r = t.importItems(batch.items)
        assertEquals(2, r.added)
        assertEquals(mail.password, t.state.live.first { it.current.title == "Example mail" }.current.password)
    }

    @Test fun theSealedExportKeepsEverythingAndOpensOnlyWithItsPassphrase() {
        val p = Phrase.generate()
        val s = session(p, "aaaa000000000001", tmp.newFolder("a"))
        val uid = s.save(null, mail.copy(password = "first"))
        now += 1000; s.save(uid, mail.copy(password = "second"))
        now += 1000; s.save(uid, mail)
        s.save(null, locker)
        val gone = s.save(null, EntryDraft(title = "Deleted one", password = "x")); s.delete(gone)

        val text = Export.sealed(s.state.entries, "for this file".toCharArray(), now, SecureRandom(), cost = Hard.LIGHT)
        assertTrue(Export.isSealed(text))
        assertFalse(Export.isSealed("name,url\nx,y\n"))
        for (plain in listOf("Example mail", "me@example.org", "battery", "4815", "Locker", "first", "GEZDGNBV", p.words()[0] + " " + p.words()[1]))
            assertFalse("\"$plain\" readable in the sealed export", text.contains(plain))
        assertNull(Export.openSealed(text, "for that file".toCharArray()))

        val batch = Export.openSealed(text, "for this file".toCharArray())!!
        assertEquals(3, batch.items.size)
        val t = session(Phrase.generate(), "bbbb000000000001", tmp.newFolder("b"))
        val r = t.importItems(batch.items)
        assertEquals(3, r.added)
        val back = t.state.entry(uid)!!
        assertEquals("the same entry, by its own id", mail.normalized(), EntryDraft.of(back.current))
        assertEquals("hidden stays hidden", listOf(false, true, false), back.current.fields.map { it.hidden })
        assertEquals("older passwords arrive as history", listOf("first", "second", mail.password), back.versions.map { it.password })
        assertTrue(t.state.entry(gone)!!.deleted)
        assertEquals(EntryVersion.KIND_NOTE, t.state.live.first { it.current.title == "Locker" }.current.kind)

        // Brought back into the vault it came from: nothing changes, nothing doubles.
        val again = s.importItems(batch.items)
        assertEquals(0, again.added); assertEquals(0, again.updated); assertEquals(3, again.unchanged)
        assertEquals(2, s.state.live.size)
    }

    @Test fun aNewerOrForeignExportIsRefusedInWords() {
        val text = Export.sealed(emptyList(), "p".toCharArray(), now, SecureRandom(), cost = Hard.LIGHT)
        val newer = JSONObject(text).put("v", 3).toString()
        assertTrue(runCatching { Export.openSealed(newer, "p".toCharArray()) }.exceptionOrNull()!!.message!!.contains("newer eusafe"))
        assertEquals(0, Export.openSealed(text, "p".toCharArray())!!.items.size)
    }

    // ---- an authenticator app's export code ----------------------------------------

    private fun varint(out: ByteArrayOutputStream, v: Long) { var x = v; while (x >= 0x80) { out.write(((x and 0x7f) or 0x80).toInt()); x = x ushr 7 }; out.write(x.toInt()) }
    private fun field(out: ByteArrayOutputStream, n: Int, bytes: ByteArray) { varint(out, ((n shl 3) or 2).toLong()); varint(out, bytes.size.toLong()); out.write(bytes) }
    private fun field(out: ByteArrayOutputStream, n: Int, v: Int) { varint(out, (n shl 3).toLong()); varint(out, v.toLong()) }

    private fun otp(secret: ByteArray, name: String, issuer: String, algorithm: Int = 1, digits: Int = 1, type: Int = 2): ByteArray =
        ByteArrayOutputStream().also { o ->
            field(o, 1, secret); field(o, 2, name.toByteArray()); field(o, 3, issuer.toByteArray())
            field(o, 4, algorithm); field(o, 5, digits); field(o, 6, type)
            if (type == 1) field(o, 7, 42)
        }.toByteArray()

    private fun migration(vararg otps: ByteArray, size: Int = 1, index: Int = 0): String {
        val o = ByteArrayOutputStream()
        for (x in otps) field(o, 1, x)
        field(o, 2, 1); field(o, 3, size); field(o, 4, index); field(o, 5, 123456)
        return "otpauth-migration://offline?data=" + java.net.URLEncoder.encode(Base64.getEncoder().encodeToString(o.toByteArray()), "UTF-8")
    }

    /**
     * An export can come from anyone, and the names of the keys eusafe passes over are said in eusafe's own words
     * (docs/EUSAFE.md §14.46): they are made fit to show first. No line break, no mark that turns the text round, not
     * endless. (The core's tests did not notice this taken out until 2026-12-24.)
     */
    @Test fun theNamesAnExportGivesForKeysPassedOverAreCleaned() {
        val key = "12345678901234567890".toByteArray()
        val code = migration(
            otp(key, "Bank\nLine two:carol\u202Eevil", "Bank\nLine two", type = 1),
            otp(key, "x".repeat(300) + ":" + "y".repeat(300), "x".repeat(300), algorithm = 4),
            otp(key, "\u200B:\u200B", "", type = 1))
        val r = OtpScan.read(code) as OtpScan.Result.Many
        assertEquals(3, r.skipped.size)
        for (line in r.skipped) {
            assertFalse(line, line.any { it == '\n' || it == '\r' || Character.getType(it) == Character.FORMAT.toInt() })
            assertTrue("not endless: ${line.length}", line.length < 140)
        }
        assertTrue(r.skipped[0], r.skipped[0].startsWith("Bank Line two · carolevil: "))
        assertTrue(r.skipped[1], r.skipped[1].startsWith(Shown.name("x".repeat(300), 30) + " · " + Shown.name("y".repeat(300), 30) + ": "))
        // each part cleaned to nothing: said without a name (the separator alone stands), never the marks themselves
        assertFalse(r.skipped[2], r.skipped[2].contains('\u200B'))
    }

    @Test fun anAuthenticatorExportGivesItsTimeBasedKeysAndNamesTheRest() {
        // RFC 6238's test key, so the codes can be checked against the published ones.
        val rfc = "12345678901234567890".toByteArray()
        val code = migration(
            otp(rfc, "Example:alice@example.org", "Example"),
            otp(ByteArray(20) { it.toByte() }, "bob", "", algorithm = 2, digits = 2),
            otp(rfc, "Counter:carol", "Counter", type = 1),
            otp(rfc, "Old:dave", "Old", algorithm = 4),
            size = 3, index = 1,
        )
        val r = OtpScan.read(code) as OtpScan.Result.Many
        assertEquals("2 of 3", r.part)
        assertEquals(2, r.keys.size)
        val a = r.keys[0]
        assertEquals("Example", a.title); assertEquals("alice@example.org", a.account)
        assertEquals("94287082".takeLast(6), Totp.code(a.spec, 59))
        // What is stored in the entry is an ordinary link, read back the same.
        val again = Totp.parse(a.text)!!
        assertTrue(again.secret.contentEquals(rfc)); assertEquals("Example", again.issuer); assertEquals("alice@example.org", again.account)
        val b = r.keys[1]
        assertEquals("bob", b.title)
        val bb = Totp.parse(b.text)!!
        assertEquals(8, bb.digits); assertEquals("SHA256", bb.algorithm); assertTrue(bb.secret.contentEquals(ByteArray(20) { it.toByte() }))
        assertEquals(2, r.skipped.size)
        assertTrue(r.skipped[0].contains("carol") && r.skipped[0].contains("counter"))
        assertTrue(r.skipped[1].contains("dave"))

        assertEquals("", (OtpScan.read(migration(otp(rfc, "x", "y"))) as OtpScan.Result.Many).part)
        assertTrue((OtpScan.read("otpauth-migration://offline?data=") as OtpScan.Result.No).why.contains("no keys"))
        assertTrue((OtpScan.read("otpauth-migration://offline?data=%%%") as OtpScan.Result.No).why.contains("damaged"))
        assertTrue((OtpScan.read("otpauth-migration://offline") as OtpScan.Result.No).why.contains("damaged"))
    }

    @Test fun base32IsWrittenAsItIsRead() {
        val r = SecureRandom()
        for (n in 0..40) {
            val b = ByteArray(n).also { r.nextBytes(it) }
            assertTrue(Totp.base32(Totp.base32Of(b))!!.contentEquals(b))
        }
        assertEquals("GEZDGNBVGY3TQOJQ", Totp.base32Of("1234567890".toByteArray()))
        assertNotNull(Totp.parse(Totp.link(Totp.Spec("k".toByteArray()))))
    }
}
