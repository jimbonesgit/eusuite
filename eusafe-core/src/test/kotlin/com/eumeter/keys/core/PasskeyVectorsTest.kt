package com.eumeter.keys.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.security.KeyFactory
import java.security.Signature
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.security.spec.ECPublicKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.concurrent.TimeUnit

/**
 * THE BYTES A SITE IS HANDED, against an implementation that is not eusafe (docs/EUSAFE_FORMAT.md §17).
 *
 * Two directions. `vectors.json` was written by fixtures/passkeys/make_passkey_fixtures.py (Python, its own
 * CBOR writer, the `cryptography` package for P-256): eusafe must write the same CBOR, the same client data,
 * the same authenticator data and attestation objects byte for byte, read the keys, and its public Suffix
 * List must answer as the system's copy does. And what eusafe signs is checked by fixtures/passkeys/rp_check.py,
 * a relying party's check written apart from eusafe, run here as a program: it must accept what is right and
 * refuse each thing made wrong. Neither touches a network.
 */
class PasskeyVectorsTest {
    private val dir = File("src/test/resources/fixtures/passkeys")
    private val v by lazy { JSONObject(File(dir, "vectors.json").readText()) }

    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
    private fun JSONArray.objects() = List(length()) { getJSONObject(it) }

    /** The fixture's way of writing a value in JSON, as what [Cbor.write] takes. */
    private fun value(x: Any): Any = when (x) {
        is JSONObject -> if (x.has("bytes")) hex(x.getString("bytes")) else x.getJSONArray("map").let { a -> LinkedHashMap<Any, Any>().also { m -> for (i in 0 until a.length()) a.getJSONArray(i).let { p -> m[key(p.get(0))] = value(p.get(1)) } } }
        is JSONArray -> List(x.length()) { value(x.get(it)) }
        is Int -> x.toLong()
        else -> x
    }
    private fun key(x: Any): Any = if (x is Int) x.toLong() else x

    /** What [Cbor.read] gave, in one comparable text. */
    private fun shown(x: Any?): String = when (x) {
        is ByteArray -> "h'${x.hex()}'"
        is String -> "\"$x\""
        is List<*> -> x.joinToString(",", "[", "]") { shown(it) }
        is Cbor.Pairs -> x.list.joinToString(",", "{", "}") { shown(it.first) + ":" + shown(it.second) }
        is Map<*, *> -> Cbor.read(Cbor.write(x)).let { shown(it) }
        else -> x.toString()
    }

    @Test fun cborIsWrittenAsTheOtherImplementationWritesItAndReadBack() {
        val cases = v.getJSONArray("cbor").objects()
        assertTrue(cases.size >= 35)
        for (c in cases) {
            val value = value(c.get("value"))
            assertEquals("written: ${c.get("value")}", c.getString("hex"), Cbor.write(value).hex())
            assertEquals("read back: ${c.getString("hex")}", shown(value), shown(Cbor.read(hex(c.getString("hex")))))
        }
    }

    @Test fun clientDataIsTheTextTheStandardSpells() {
        val cases = v.getJSONArray("clientData").objects()
        assertTrue(cases.size >= 6)
        for (c in cases) {
            val got = Passkeys.clientData(c.getString("type"), Passkeys.unb64(c.getString("challenge"))!!, c.getString("origin"), c.getBoolean("crossOrigin"), if (c.isNull("androidPackage")) null else c.getString("androidPackage"))
            assertEquals(c.getString("text"), String(got, Charsets.UTF_8))
        }
    }

    @Test fun keysAuthenticatorDataAndAttestationAreTheSameBytes() {
        var made = 0; var verified = 0
        for (k in v.getJSONArray("keys").objects()) {
            val priv = Passkeys.readKey(k.getString("pkcs8"))
            assertNotNull("the key is read", priv)
            // the public key of that private key, worked out here, is the one the other implementation wrote
            val spki = hex(k.getString("spki"))
            val pub = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(spki)) as ECPublicKey
            assertEquals(k.getString("x"), pub.w.affineX.toString(16).padStart(64, '0')); assertEquals(k.getString("y"), pub.w.affineY.toString(16).padStart(64, '0'))
            val cose = Passkeys.cose(pub)
            assertEquals(k.getString("cose"), cose.hex())
            val id = Passkeys.unb64(k.getString("credentialId"))!!
            for (m in k.getJSONArray("made").objects()) {
                val auth = Passkeys.authData(k.getString("rpId"), Passkeys.flags(m.getBoolean("uv"), m.getBoolean("backedUp"), attested = true), Passkeys.attested(id, cose))
                assertEquals(m.getString("authData"), auth.hex())
                assertEquals(m.getString("attestationObject"), Passkeys.attestationObject(auth).hex())
                made++
            }
            val p = Passkeys.imported(id, k.getString("rpId"), "", Passkeys.unb64(k.getString("userHandle")), "anna", "", Passkeys.unb64(k.getString("pkcs8"))!!, 1, true)!!
            for (s in k.getJSONArray("signed").objects()) {
                // eusafe's authenticator data for a sign-in is the other's; the other's signature verifies here; eusafe's own (ECDSA is not
                // the same bytes twice) verifies under the other's public key
                val text = s.getString("clientDataJSON").toByteArray()
                assertEquals(s.getString("clientDataJSON"), String(Passkeys.clientData(Passkeys.TYPE_GET, Passkeys.unb64(s.getString("challenge"))!!, s.getString("origin"))))
                val hash = Passkeys.sha256(text)
                val mine = Passkeys.sign(p, hash, s.getBoolean("uv"), s.getBoolean("backedUp"))!!
                assertEquals(s.getString("authData"), mine.authData.hex())
                fun verifies(sig: ByteArray) = Signature.getInstance("SHA256withECDSA").apply { initVerify(pub); update(hex(s.getString("authData"))); update(hash) }.verify(sig)
                assertTrue(verifies(hex(s.getString("signature")))); assertTrue(verifies(mine.signature))
                assertFalse(runCatching { verifies(mine.signature.clone().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() }) }.getOrDefault(false))
                verified++
            }
            assertTrue((priv as ECPrivateKey).params.order.bitLength() == 256)
        }
        assertTrue("keys × flags: $made made, $verified signed", made >= 12 && verified >= 12)
    }

    @Test fun theSuffixListAnswersAsTheSystemsCopyDoes() {
        assertEquals("every rule of the snapshot is carried", v.getInt("pslRules"), Psl.size)
        val hosts = v.getJSONArray("psl").objects()
        assertTrue(hosts.size >= 50)
        for (h in hosts) assertEquals(h.getString("host"), h.getString("suffix"), Psl.publicSuffix(h.getString("host")))
    }

    // ---- the relying party's check, run as a program ---------------------------------------------

    private fun python(): Boolean = runCatching {
        ProcessBuilder("python3", "-c", "import cryptography").redirectErrorStream(true).start().let { it.waitFor(30, TimeUnit.SECONDS) && it.exitValue() == 0 }
    }.getOrDefault(false)

    private fun check(cases: List<JSONObject>): List<JSONObject> {
        val p = ProcessBuilder("python3", "-I", File(dir, "rp_check.py").path).redirectErrorStream(false).start()
        p.outputStream.use { it.write(JSONArray(cases).toString().toByteArray()) }
        val out = p.inputStream.readBytes().toString(Charsets.UTF_8)
        assertTrue("the check ran", p.waitFor(120, TimeUnit.SECONDS) && p.exitValue() == 0)
        return JSONArray(out).objects().also { assertEquals(cases.size, it.size) }
    }

    /**
     * Seeded: a passkey made, registered and used to sign in, each step judged by the other implementation; then the
     * same steps with one thing wrong each, which it must refuse. Skipped (and said) where python3 with
     * `cryptography` is not installed; on the machine this was written on it runs.
     */
    @Test fun aRelyingPartyWrittenApartAcceptsWhatEusafeMakesAndRefusesWhatIsWrong() {
        assumeTrue("python3 with the cryptography package is not here: the independent check is skipped", python())
        val cases = ArrayList<JSONObject>(); val want = ArrayList<Pair<Boolean, String>>()
        fun add(ok: Boolean, what: String, c: JSONObject) { cases += c; want += ok to what }
        val sites = listOf("example.com" to "https://example.com", "example.com" to "https://login.example.com:8443", "login.example.co.uk" to "https://login.example.co.uk", "localhost" to "http://localhost:8080")
        val r = Hard.rng(20261215)
        repeat(40) { n ->
            val (rp, origin) = sites[n % sites.size]
            val uv = r.nextBoolean(); val backed = r.nextBoolean()
            val handle = ByteArray(1 + r.nextInt(64)).also { r.nextBytes(it) }
            val made = Passkeys.make(rp, "A site", handle, "anna$n", "Anna", uv, backed, 1_800_000_000_000L + n, Hard.Seeded(n.toLong()))
            val ch = ByteArray(16 + r.nextInt(48)).also { r.nextBytes(it) }
            val cd = Passkeys.clientData(Passkeys.TYPE_CREATE, ch, origin)
            fun reg(att: ByteArray = made.attestationObject, client: ByteArray = cd, challenge: ByteArray = ch, o: String = origin, id: String = rp, requireUv: Boolean = false) =
                JSONObject().put("what", "registration").put("attestationObject", Passkeys.b64(att)).put("clientDataJSON", Passkeys.b64(client)).put("challenge", Passkeys.b64(challenge))
                    .put("origin", o).put("rpId", id).put("requireUv", requireUv)
            add(true, "registration $n", reg())
            add(uv, "registration $n, the site requiring verification (verified: $uv)", reg(requireUv = true))
            add(false, "registration $n for another site's id", reg(id = "evil.example"))
            add(false, "registration $n from another origin", reg(o = "https://evil.example"))
            add(false, "registration $n with another challenge", reg(challenge = ch.clone().also { it[0] = (it[0] + 1).toByte() }))
            add(false, "registration $n with a sign-in's client data", reg(client = Passkeys.clientData(Passkeys.TYPE_GET, ch, origin)))
            add(false, "registration $n cut short", reg(att = made.attestationObject.copyOf(made.attestationObject.size - 1)))
            // sign-ins with it
            val ch2 = ByteArray(32).also { r.nextBytes(it) }
            val cd2 = Passkeys.clientData(Passkeys.TYPE_GET, ch2, origin)
            val uv2 = r.nextBoolean()
            val s = Passkeys.sign(made.passkey, Passkeys.sha256(cd2), uv2, backed)!!
            fun get(auth: ByteArray = s.authData, sig: ByteArray = s.signature, client: ByteArray = cd2, challenge: ByteArray = ch2, o: String = origin, id: String = rp, cose: ByteArray = made.cose, requireUv: Boolean = false) =
                JSONObject().put("what", "assertion").put("cose", cose.hex()).put("authenticatorData", Passkeys.b64(auth)).put("clientDataJSON", Passkeys.b64(client)).put("signature", Passkeys.b64(sig))
                    .put("challenge", Passkeys.b64(challenge)).put("origin", o).put("rpId", id).put("requireUv", requireUv)
            add(true, "sign-in $n", get())
            add(uv2, "sign-in $n, the site requiring verification (verified: $uv2)", get(requireUv = true))
            add(false, "sign-in $n for another site's id", get(id = "evil.example"))
            add(false, "sign-in $n from another origin", get(o = "https://evil.example"))
            add(false, "sign-in $n replayed against another challenge", get(challenge = ByteArray(32)))
            add(false, "sign-in $n with one bit of the client data changed", get(client = cd2.clone().also { it[it.size - 2] = (it[it.size - 2].toInt() xor 1).toByte() }))
            add(false, "sign-in $n with the verified flag turned on afterwards", get(auth = s.authData.clone().also { it[32] = (it[32].toInt() xor Passkeys.FLAG_UV).toByte() }))
            add(false, "sign-in $n under another passkey's public key", get(cose = Passkeys.make(rp, "", handle, "x", "", uv, backed, 1, Hard.Seeded(1000L + n)).cose))
            add(false, "sign-in $n with a registration's client data", get(client = cd))
        }
        // and eusafe's CBOR, read by the other reader
        val odd = Cbor.write(mapOf("b" to 1, "a" to listOf(true, false, -25L, ByteArray(3)), 10L to "ü", -1L to mapOf(1L to 2L)))
        add(true, "CBOR eusafe wrote", JSONObject().put("what", "cbor").put("hex", odd.hex()))
        val got = check(cases)
        var yes = 0; var no = 0
        for (i in cases.indices) {
            assertEquals("${want[i].second}: ${got[i].optString("why")}", want[i].first, got[i].getBoolean("ok"))
            if (want[i].first) yes++ else no++
        }
        assertEquals("{\"-1\": {\"1\": 2}, \"10\": \"\\u00fc\", \"a\": [true, false, -25, {\"bytes\": \"000000\"}], \"b\": 1}", got.last().getString("value"))
        Hard.say("passkey/independent check", "${cases.size} cases judged by rp_check.py: $yes accepted, $no refused, as each should be")
        assertTrue(yes >= 80 && no >= 250)
    }
}
