package com.eumeter.keys.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * ONE-TIME CODES FROM ANOTHER AUTHENTICATOR'S FILE (docs/EUSAFE.md §14.18). The protected files here are made
 * by this test from the apps' published formats (Aegis's docs/vault.md and decrypt.py; 2FAS's as its backup
 * decryptors read it): no file written by the apps themselves was at hand, and the doc says so.
 */
class AuthenticatorsTest {
    @get:Rule val tmp = TemporaryFolder()

    private val secretA = "JBSWY3DPEHPK3PXP"; private val secretB = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"
    private fun read(text: String, name: String = "backup.json") = Import.readAny(name) { text.toByteArray().inputStream() }
    private fun plain(text: String, name: String = "backup.json") = (read(text, name) as Import.Read.Plain).batch
    private fun refused(text: String): String = try { read(text); fail("taken"); "" } catch (e: IllegalArgumentException) { e.message!! }
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it.toInt() and 0xff) }
    private fun gcm(key: ByteArray, nonce: ByteArray, plain: ByteArray): ByteArray =
        Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce)); doFinal(plain) }

    private fun aegisDb() = JSONObject().put("version", 3)
        .put("groups", JSONArray().put(JSONObject().put("uuid", "g1").put("name", "Work")))
        .put("entries", JSONArray()
            .put(JSONObject().put("type", "totp").put("uuid", "u1").put("name", "jim@example.org").put("issuer", "GitHub").put("groups", JSONArray().put("g1"))
                .put("icon", "AAAA").put("info", JSONObject().put("secret", secretA).put("algo", "SHA1").put("digits", 6).put("period", 30)))
            .put(JSONObject().put("type", "totp").put("uuid", "u2").put("name", "jim").put("issuer", "Bank")
                .put("info", JSONObject().put("secret", secretB).put("algo", "SHA256").put("digits", 8).put("period", 60)))
            .put(JSONObject().put("type", "hotp").put("uuid", "u3").put("name", "old").put("issuer", "Counter").put("info", JSONObject().put("secret", secretA).put("counter", 4)))
            .put(JSONObject().put("type", "steam").put("uuid", "u4").put("name", "gamer").put("issuer", "Steam").put("info", JSONObject().put("secret", secretA))))

    private fun aegisPlain() = JSONObject().put("version", 1).put("header", JSONObject().put("slots", JSONObject.NULL).put("params", JSONObject.NULL)).put("db", aegisDb())

    private fun aegisLocked(password: String, n: Int = 1 shl 10, slotType: Int = 1): JSONObject {
        val master = ByteArray(32) { (it + 7).toByte() }; val salt = ByteArray(32) { it.toByte() }
        val k = org.bouncycastle.crypto.generators.SCrypt.generate(password.toByteArray(), salt, 1 shl 10, 8, 1, 32)
        val kn = ByteArray(12) { 1 }; val wrapped = gcm(k, kn, master)
        val dn = ByteArray(12) { 2 }; val body = gcm(master, dn, aegisDb().toString().toByteArray())
        val slot = JSONObject().put("type", slotType).put("uuid", "s1").put("key", hex(wrapped.copyOf(32)))
            .put("key_params", JSONObject().put("nonce", hex(kn)).put("tag", hex(wrapped.copyOfRange(32, 48))))
            .put("n", n).put("r", 8).put("p", 1).put("salt", hex(salt))
        return JSONObject().put("version", 1)
            .put("header", JSONObject().put("slots", JSONArray().put(JSONObject().put("type", 2).put("uuid", "bio").put("key", "00").put("key_params", JSONObject())).put(slot))
                .put("params", JSONObject().put("nonce", hex(dn)).put("tag", hex(body.copyOfRange(body.size - 16, body.size)))))
            .put("db", Base64.getEncoder().encodeToString(body.copyOf(body.size - 16)))
    }

    private fun twoFasServices() = JSONArray()
        .put(JSONObject().put("name", "GitHub").put("secret", secretA).put("otp", JSONObject().put("account", "jim@example.org").put("issuer", "GitHub").put("digits", 6).put("period", 30).put("algorithm", "SHA1").put("tokenType", "TOTP")))
        .put(JSONObject().put("name", "Counter").put("secret", secretB).put("otp", JSONObject().put("tokenType", "HOTP").put("counter", 1)))

    private fun twoFasLocked(password: String): JSONObject {
        val salt = ByteArray(256) { it.toByte() }; val iv = ByteArray(12) { 9 }
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(password.toCharArray(), salt, 10_000, 256)).encoded
        val b64 = Base64.getEncoder()
        return JSONObject().put("services", JSONArray()).put("schemaVersion", 4).put("appOrigin", "android")
            .put("servicesEncrypted", b64.encodeToString(gcm(key, iv, twoFasServices().toString().toByteArray())) + ":" + b64.encodeToString(salt) + ":" + b64.encodeToString(iv))
            .put("reference", "x:y:z")
    }

    private fun check(b: Import.Batch, source: String) {
        assertEquals(source, b.source); assertTrue(b.codes)
        val gh = b.items.first { it.draft.title == "GitHub" }
        assertEquals("jim@example.org", gh.draft.user)
        assertEquals("the same id the scanner gives the same key", "otp:" + sha256(Totp.base32(secretA)!!).toHex(), gh.sourceKey)
        val spec = Totp.parse(gh.draft.totp)!!
        assertEquals("the code is the key's own: RFC 6238 arithmetic over what the file held", Totp.code(Totp.Spec(Totp.base32(secretA)!!), 1_700_000_000), Totp.code(spec, 1_700_000_000))
    }

    @Test fun aegisPlainAndProtected() {
        val b = plain(aegisPlain().toString())
        check(b, "Aegis")
        assertEquals(2, b.items.size)
        val bank = Totp.parse(b.items.first { it.draft.title == "Bank" }.draft.totp)!!
        assertEquals(listOf(8, 60, "SHA256"), listOf(bank.digits, bank.period, bank.algorithm))
        assertEquals("its group is a tag", listOf("Work"), b.items.first { it.draft.title == "GitHub" }.marks!!.tags)
        assertTrue("what is not taken is named with why", b.warnings.single().let { "Counter · old: a counter-based key" in it && "Steam · gamer: a steam key" in it })

        val l = read(aegisLocked("correct horse").toString()) as Import.Read.Locked
        assertEquals("A protected Aegis backup", l.what)
        assertNull("a wrong password is said as that, not as damage", l.open("wrong".toCharArray()))
        check(l.open("correct horse".toCharArray())!!, "Aegis")
    }

    @Test fun twoFasPlainAndProtected() {
        val b = plain(JSONObject().put("services", twoFasServices()).put("schemaVersion", 4).toString(), "x.2fas")
        check(b, "2FAS"); assertEquals(1, b.items.size); assertTrue("Counter" in b.warnings.single())
        val l = read(twoFasLocked("pw").toString(), "x.2fas") as Import.Read.Locked
        assertNull(l.open("no".toCharArray()))
        check(l.open("pw".toCharArray())!!, "2FAS")
    }

    @Test fun listsAndLinks() {
        val andotp = JSONArray().put(JSONObject().put("secret", secretA).put("issuer", "GitHub").put("label", "jim@example.org").put("digits", 6).put("type", "TOTP").put("algorithm", "SHA1").put("period", 30).put("tags", JSONArray().put("dev")))
        check(plain(andotp.toString()), "andOTP")
        val text = "otpauth://totp/GitHub:jim%40example.org?secret=$secretA&issuer=GitHub\n\notpauth://hotp/X:y?secret=$secretB&counter=1\nnot a link\n" +
            "otpauth://totp/GitHub:jim%40example.org?secret=$secretA&issuer=GitHub\n"
        val b = plain(text, "codes.txt")
        check(b, "a list of authenticator codes")
        assertEquals("one key twice in a file is one", 1, b.items.size)
        assertTrue(b.warnings.single().let { "line 2: that is a counter-based key" in it && "line 3" in it })
        val proton = JSONObject().put("version", 1).put("entries", JSONArray().put(JSONObject().put("id", "1").put("content", JSONObject().put("uri", "otpauth://totp/GitHub:jim%40example.org?secret=$secretA&issuer=GitHub").put("entry_type", "Totp").put("name", "GitHub"))))
        check(plain(proton.toString()), "Proton Authenticator")
    }

    @Test fun aHostileOrUselessFileIsRefusedInWordsBeforeAnyWork() {
        // a cost no Aegis writes: refused when the file is chosen, with no password asked and no memory taken
        val t0 = System.nanoTime()
        assertTrue("more work" in refused(aegisLocked("x", n = 1 shl 24).toString()))
        assertTrue("more work" in refused(aegisLocked("x", n = 3000).toString()))
        assertTrue((System.nanoTime() - t0) / 1_000_000 < 5000)
        // only a fingerprint slot: nothing a password can open
        assertTrue("fingerprint only" in refused(aegisLocked("x", slotType = 2).toString()))
        // cut, or with fields of the wrong shape
        val good = aegisLocked("pw")
        assertTrue("damaged" in refused(JSONObject(good.toString()).also { it.getJSONObject("header").getJSONArray("slots").getJSONObject(1).put("key", "zz") }.toString()))
        val l = read(JSONObject(good.toString()).put("db", good.getString("db").dropLast(8)).toString()) as Import.Read.Locked
        try { l.open("pw".toCharArray()); fail() } catch (e: IllegalArgumentException) { assertTrue("the right password and a cut body is damage", "damaged" in e.message!!) }
        assertTrue("damaged" in refused(JSONObject().put("services", JSONArray()).put("servicesEncrypted", "AAAA:BBBB").toString()))
        assertTrue("Ente Auth" in refused(JSONObject().put("kdfParams", JSONObject()).put("encryptedData", "x").toString()))
        assertTrue("no authenticator codes" in refused(JSONObject().put("version", 1).put("header", JSONObject()).put("db", JSONObject().put("entries", JSONArray())).toString()))
        // names that are formulas or markup stay text, and are cut to a length; a key of no base32 is named, not taken
        val odd = JSONObject().put("services", JSONArray()
            .put(JSONObject().put("name", "=HYPERLINK(\"http://x\")").put("secret", secretA).put("otp", JSONObject().put("account", "<b>" + "a".repeat(5000))))
            .put(JSONObject().put("name", "bad").put("secret", "not base32 !!").put("otp", JSONObject())))
        val b = plain(odd.toString())
        assertEquals("=HYPERLINK(\"http://x\")", b.items.single().draft.title)
        assertEquals(512, b.items.single().draft.user.length)
        assertTrue("bad: no usable key" in b.warnings.single())
        // what was read before is read as before
        assertTrue("not an export eusafe knows" in refused("{\"hello\":1}"))
    }

    @Test fun codesGoWhereTheyBelong() {
        val root = tmp.newFolder("w")
        var clock = 1_800_000_000_000L
        val s = VaultSession(VaultKeys.of(ByteArray(32) { 5 }), "dev000000000000a", FileFolder(File(root, "local")), FileFolder(File(root, "sync/eulock")), { clock += 1000; clock }, Hard.Seeded(1)).also { it.refresh() }
        val gh = s.save(null, EntryDraft(title = "My code hosting", user = "Jim@example.org", password = "pw", urls = listOf("https://github.com/login")))
        s.save(null, EntryDraft(title = "Bank", user = "jim", password = "pw", totp = "otpauth://totp/Bank:jim?secret=$secretB"))
        s.save(null, EntryDraft(title = "Other", user = "jim", password = "pw"))
        val batch = plain(JSONObject(aegisPlain().toString()).also {
            it.getJSONObject("db").getJSONArray("entries").put(JSONObject().put("type", "totp").put("name", "someone").put("issuer", "Other").put("info", JSONObject().put("secret", "KRSXG5A=").put("algo", "SHA1").put("digits", 6).put("period", 30)))
        }.toString())
        val p = Authenticators.place(batch, s.state)
        assertEquals("the bank's key is held already, whatever it is named", 1, p.already)
        assertEquals("GitHub's goes into the login of that site and user", listOf(gh), p.into.map { it.first.uid })
        assertEquals("another user's code for a name that is here is a login of its own", listOf("Other"), p.fresh.items.map { it.draft.title })
        assertFalse(p.fresh.items.any { it.draft.title == "GitHub" })
        // brought in, then the same file again: nothing new
        s.importItems(p.fresh.items, from = batch.source, strangers = true)
        s.save(gh, EntryDraft.of(s.state.entry(gh)!!.current).copy(totp = p.into.single().second.draft.totp))
        val again = Authenticators.place(batch, s.state)
        assertEquals(listOf(3, 0, 0), listOf(again.already, again.into.size, again.fresh.items.size))
    }
}
