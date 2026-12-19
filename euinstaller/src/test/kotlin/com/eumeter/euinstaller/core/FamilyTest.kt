package com.eumeter.euinstaller.core

import java.io.File
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FamilyTest {
    private val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    private val pem = "-----BEGIN PUBLIC KEY-----\n" + Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(pair.public.encoded) + "\n-----END PUBLIC KEY-----"
    private fun sign(b: ByteArray) = Signature.getInstance("SHA256withECDSA").run { initSign(pair.private); update(b); sign() }

    private fun list(published: String = "2026-12-18T10:00:00Z", pkg: String = "com.eumeter.eumusic", base: String = "https://example.invalid/r/") = """
        {"format":1,"published":"$published","release":"2026-12-18","base":"$base","commit":"abc1234",
         "phone":[{"app":"eumusic","package":"$pkg","file":"eumusic-2026-12-18.apk","size":10,"sha256":"${"a".repeat(64)}",
                   "built":"2026-12-18T09:00:00Z","versionCode":1,"versionName":"0.1.0","minSdk":26,"signer":"x"}],
         "computer":[]}""".trimIndent().toByteArray()

    @Test fun aSignedListIsRead() {
        val j = list()
        val ix = IndexReader.read(j, sign(j), null, pem).getOrThrow()
        assertEquals(1, ix.phone.size)
        assertEquals("https://example.invalid/r/eumusic-2026-12-18.apk", ix.urlOf(ix.phone[0]))
        assertEquals("abc1234", ix.commit)
    }

    @Test fun aChangedListIsRefused() {
        val j = list(); val s = sign(j)
        val changed = String(j).replace("0.1.0", "9.9.9").toByteArray()
        assertTrue(IndexReader.read(changed, s, null, pem).isFailure)
    }

    @Test fun anotherKeyIsRefused() {
        val j = list()
        // the real family key did not sign this
        assertTrue(IndexReader.read(j, sign(j), null).isFailure)
    }

    @Test fun anOlderListIsRefused() {
        val j = list("2026-12-01T00:00:00Z")
        assertTrue(IndexReader.read(j, sign(j), "2026-12-18T00:00:00Z", pem).isFailure)
        assertTrue(IndexReader.read(j, sign(j), "2026-12-01T00:00:00Z", pem).isSuccess)
    }

    @Test fun notTheFamilysPackageIsLeftOut() {
        val j = list(pkg = "com.example.other")
        assertEquals(0, IndexReader.read(j, sign(j), null, pem).getOrThrow().phone.size)
    }

    @Test fun plainHttpIsRefused() {
        val j = list(base = "http://example.invalid/")
        assertTrue(IndexReader.read(j, sign(j), null, pem).isFailure)
    }

    @Test fun theListMakeIndexWritesIsRead() {
        // made by scripts/release/make-index.py and signed with openssl, as a release's is (the test writes it when openssl is here)
        val dir = File(System.getProperty("java.io.tmpdir"), "euinstaller-test-" + System.nanoTime()).apply { mkdirs() }
        try {
            val key = File(dir, "k.pem"); val pub = File(dir, "p.pem"); val j = File(dir, "i.json"); val s = File(dir, "i.sig")
            j.writeBytes(list())
            fun run(vararg a: String) = ProcessBuilder(*a).redirectErrorStream(true).start().waitFor()
            if (run("openssl", "ecparam", "-name", "prime256v1", "-genkey", "-noout", "-out", key.path) != 0) return
            run("openssl", "ec", "-in", key.path, "-pubout", "-out", pub.path)
            run("openssl", "dgst", "-sha256", "-sign", key.path, "-out", s.path, j.path)
            assertTrue(IndexReader.read(j.readBytes(), s.readBytes(), null, pub.readText()).isSuccess)
        } finally { dir.deleteRecursively() }
    }

    private val b = PhoneBuild("eumusic", "com.eumeter.eumusic", "f.apk", 1, "a".repeat(64), built = 2_000, 1, "0.1.0", 26, "")

    @Test fun whatIsOffered() {
        assertEquals(Kind.GET, decide(b, null, "abc1234", 35))
        assertEquals(Kind.NEEDS_ANDROID, decide(b.copy(minSdk = 36), null, "", 35))
        assertEquals(Kind.UP_TO_DATE, decide(b, Installed("0.1.0", 5_000, "a".repeat(64)), "", 35))
        assertEquals(Kind.UPDATE, decide(b, Installed("0.1.0", 1_000, "b".repeat(64)), "", 35))
        assertEquals(Kind.NEWER_HERE, decide(b, Installed("0.1.0", 3_000, "b".repeat(64)), "", 35))
        // what came from the list follows it, also when the newer file was built before this phone got the older one
        assertEquals(Kind.UPDATE, decide(b, Installed("0.1.0", 3_000, "b".repeat(64), fromList = true), "", 35))
        assertEquals(Kind.UP_TO_DATE, decide(b, Installed("0.1.0", 3_000, "a".repeat(64), fromList = true), "", 35))
        // built from the same source on this phone: not fetched again
        assertEquals(Kind.UP_TO_DATE, decide(b, Installed("0.1.0", 1_000, "b".repeat(64), "abc1234", 1_000), "abc1234", 35))
        // ... unless it was installed again since (by something that did not say)
        assertEquals(Kind.UPDATE, decide(b, Installed("0.1.0", 1_000, "b".repeat(64), "abc1234", 900), "abc1234", 35))
    }

    @Test fun whatATvIsShown() {
        val tube = b.copy(pkg = "com.eumeter.eutube"); val self = b.copy(pkg = "com.eumeter.euinstaller")
        assertTrue(OnTv.shows(tube, tv = true, installed = false))
        assertTrue(OnTv.shows(self, tv = true, installed = true))
        assertFalse(OnTv.shows(b, tv = true, installed = false))
        assertTrue(OnTv.shows(b, tv = true, installed = true))    // already there: it can be kept up to date
        assertTrue(OnTv.shows(b, tv = false, installed = false))  // a phone is shown everything
        assertTrue(OnTv.shows(tube, tv = false, installed = false))
    }

    @Test fun signers() {
        assertTrue(signedByFamily(listOf(Family.RELEASE_CERT), 35))
        assertFalse(signedByFamily(listOf(Family.DEBUG_CERT), 35))
        assertTrue(signedByFamily(listOf(Family.DEBUG_CERT), 26))
        assertFalse(signedByFamily(listOf("0".repeat(64)), 26))
        assertFalse(signedByFamily(listOf(Family.RELEASE_CERT, "0".repeat(64)), 35))
    }
}
