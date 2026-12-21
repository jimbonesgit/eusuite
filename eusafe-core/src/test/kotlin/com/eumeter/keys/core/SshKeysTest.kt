package com.eumeter.keys.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.RSAPublicKeySpec

/**
 * SSH KEYS (docs/EUSAFE.md §14.21): keys as OpenSSH itself writes them are read (made here by this computer's
 * own ssh-keygen, in a temp folder, where there is one), the public line and fingerprint are OpenSSH's, and a
 * signature is one OpenSSH itself accepts (`ssh-keygen -Y verify`). Damaged and hostile key text is refused in words.
 */
class SshKeysTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun tool(vararg cmd: String, input: String? = null): Pair<Int, String> {
        val p = ProcessBuilder(*cmd).redirectErrorStream(true).start()
        if (input != null) p.outputStream.use { it.write(input.toByteArray()) } else p.outputStream.close()
        val out = p.inputStream.bufferedReader().readText()
        return p.waitFor() to out
    }
    private val keygen: Boolean by lazy { runCatching { ProcessBuilder("ssh-keygen", "-?").start().waitFor(); true }.getOrDefault(false) }
    private fun ok(text: String, name: String = "") = (SshKeys.read(text, name) as SshKeys.Read.Ok).key
    private fun no(text: String) = (SshKeys.read(text) as SshKeys.Read.No).why

    @Test fun aKeyMadeHereIsOneOpenSshReads() {
        val text = SshKeys.generate("jim@laptop", Hard.Seeded(7))
        val k = ok(text)
        assertEquals("ssh-ed25519", k.type); assertEquals("jim@laptop", k.comment); assertEquals("Ed25519", k.kindWords)
        assertTrue(k.publicLine().startsWith("ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAA"))
        assertTrue(k.fingerprint.startsWith("SHA256:") && k.fingerprint.length == 50)
        // the signature verifies against the public key in the blob
        val data = "hello".toByteArray()
        val sig = SshWire.Reader(k.sign(data)!!)
        assertEquals("ssh-ed25519", sig.string())
        val pub = SshWire.Reader(k.blob).run { string(); bytes() }
        val v = org.bouncycastle.crypto.signers.Ed25519Signer().apply { init(false, org.bouncycastle.crypto.params.Ed25519PublicKeyParameters(pub, 0)); update(data, 0, data.size) }
        assertTrue(v.verifySignature(sig.bytes()))
        assumeTrue("no ssh-keygen on this computer", keygen)
        val f = File(tmp.root, "made"); f.writeText(text)
        java.nio.file.Files.setPosixFilePermissions(f.toPath(), java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"))
        val (code, out) = tool("ssh-keygen", "-y", "-f", f.path)
        assertEquals(out, 0, code)
        assertEquals("OpenSSH derives the same public key from the file", k.publicLine("").trim(), out.trim().split(" ").take(2).joinToString(" "))
    }

    @Test fun openSshsOwnKeysAreReadAndTheirSignaturesAccepted() {
        assumeTrue("no ssh-keygen on this computer", keygen)
        for ((type, args) in listOf("ed25519" to emptyList(), "rsa" to listOf("-b", "2048"), "ecdsa" to listOf("-b", "256"), "ecdsa" to listOf("-b", "384"), "ecdsa" to listOf("-b", "521"))) {
            val f = File(tmp.root, "k-$type-${args.lastOrNull()}")
            assertEquals(0, tool("ssh-keygen", "-q", "-t", type, *args.toTypedArray(), "-N", "", "-C", "test@$type", "-f", f.path).first)
            val k = ok(f.readText())
            val pubLine = File(f.path + ".pub").readText().trim()
            assertEquals("the public line is OpenSSH's own", pubLine, k.publicLine())
            assertTrue("the fingerprint is OpenSSH's own", k.fingerprint in tool("ssh-keygen", "-l", "-f", f.path + ".pub").second)
            // an SSH signature file (PROTOCOL.sshsig) built from our signature, checked by OpenSSH itself
            val msg = File(tmp.root, "msg-$type-${args.lastOrNull()}").also { it.writeText("signed by eusafe\n") }
            val hash = java.security.MessageDigest.getInstance("SHA-512").digest(msg.readBytes())
            val signed = SshWire.Writer().raw("SSHSIG".toByteArray()).string("file").bytes(ByteArray(0)).string("sha512").bytes(hash).done()
            val sig = k.sign(signed, 4)
            assertNotNull(sig)
            val blob = SshWire.Writer().raw("SSHSIG".toByteArray()).u32(1).bytes(k.blob).string("file").bytes(ByteArray(0)).string("sha512").bytes(sig!!).done()
            val armored = "-----BEGIN SSH SIGNATURE-----\n" + java.util.Base64.getMimeEncoder(70, "\n".toByteArray()).encodeToString(blob) + "\n-----END SSH SIGNATURE-----\n"
            val sigFile = File(tmp.root, "sig-$type-${args.lastOrNull()}").also { it.writeText(armored) }
            val allowed = File(tmp.root, "allowed-$type-${args.lastOrNull()}").also { it.writeText("me@example.org $pubLine\n") }
            val (code, out) = tool("ssh-keygen", "-Y", "verify", "-f", allowed.path, "-I", "me@example.org", "-n", "file", "-s", sigFile.path, input = msg.readText())
            assertEquals("$type ${args.lastOrNull()}: $out", 0, code)
        }
        // a key with a passphrase of its own is refused in words, and so is the old SHA-1 RSA signature
        val p = File(tmp.root, "prot")
        assertEquals(0, tool("ssh-keygen", "-q", "-t", "ed25519", "-N", "secret-pass", "-f", p.path).first)
        assertTrue("passphrase of its own" in no(p.readText()))
        val rsa = File(tmp.root, "k-rsa-2048")
        assertNull(ok(rsa.readText()).sign("x".toByteArray(), 0))
        // PKCS#8 and PKCS#1 of the same RSA key (as 1Password and older tools write them)
        val pem = File(tmp.root, "pem"); rsa.copyTo(pem)
        java.nio.file.Files.setPosixFilePermissions(pem.toPath(), java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"))
        assertEquals(0, tool("ssh-keygen", "-q", "-p", "-N", "", "-m", "PEM", "-f", pem.path).first)
        assertTrue(pem.readText().startsWith("-----BEGIN RSA PRIVATE KEY-----"))
        assertEquals(ok(rsa.readText()).fingerprint, ok(pem.readText()).fingerprint)
        val p8 = File(tmp.root, "p8"); rsa.copyTo(p8)
        java.nio.file.Files.setPosixFilePermissions(p8.toPath(), java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"))
        assertEquals(0, tool("ssh-keygen", "-q", "-p", "-N", "", "-m", "PKCS8", "-f", p8.path).first)
        assertTrue(p8.readText().startsWith("-----BEGIN PRIVATE KEY-----"))
        assertEquals(ok(rsa.readText()).fingerprint, ok(p8.readText()).fingerprint)
    }

    @Test fun rsaSignsAsAskedAndVerifies() {
        val kp = java.security.KeyPairGenerator.getInstance("RSA").apply { initialize(2048, Hard.Seeded(3)) }.generateKeyPair()
        val pem = "-----BEGIN PRIVATE KEY-----\n" + java.util.Base64.getMimeEncoder().encodeToString(kp.private.encoded) + "\n-----END PRIVATE KEY-----\n"
        val k = ok(pem, "server")
        assertEquals("RSA 2048", k.kindWords); assertEquals("server", k.comment)
        val r = SshWire.Reader(k.blob); r.string(); val e = r.mpint(); val n = r.mpint()
        val pub = KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(n, e))
        for ((flags, alg, jca) in listOf(Triple(2, "rsa-sha2-256", "SHA256withRSA"), Triple(4, "rsa-sha2-512", "SHA512withRSA"))) {
            val s = SshWire.Reader(k.sign("data".toByteArray(), flags)!!)
            assertEquals(alg, s.string())
            assertTrue(Signature.getInstance(jca).apply { initVerify(pub); update("data".toByteArray()) }.verify(s.bytes()))
        }
    }

    @Test fun damagedAndHostileKeyTextIsRefusedInWords() {
        val good = SshKeys.generate("c", Hard.Seeded(1))
        assertEquals("this is not a private key", no("hello"))
        assertTrue("too long" in no("-----BEGIN OPENSSH PRIVATE KEY-----\n" + "A".repeat(70_000)))
        val body = good.lines().filter { !it.startsWith("-----") }.joinToString("")
        val raw = java.util.Base64.getDecoder().decode(body)
        val rnd = Hard.rng(11)
        // every cut, and a thousand flips: a key or a sentence, never anything thrown
        for (cut in 0 until raw.size) SshKeys.read("-----BEGIN OPENSSH PRIVATE KEY-----\n" + java.util.Base64.getEncoder().encodeToString(raw.copyOf(cut)) + "\n-----END OPENSSH PRIVATE KEY-----")
        repeat(1000) {
            val b = raw.copyOf(); b[rnd.nextInt(b.size)] = rnd.nextInt().toByte()
            for (head in listOf("OPENSSH PRIVATE KEY", "PRIVATE KEY", "RSA PRIVATE KEY"))
                SshKeys.read("-----BEGIN $head-----\n" + java.util.Base64.getEncoder().encodeToString(b) + "\n-----END $head-----")
        }
        // a length that lies: a string said to be 4 GB long
        val lie = SshWire.Writer().raw("openssh-key-v1\u0000".toByteArray()).string("none").string("none").u32(0xffffffffL).done()
        assertTrue("damaged" in no("-----BEGIN OPENSSH PRIVATE KEY-----\n" + java.util.Base64.getEncoder().encodeToString(lie) + "\n-----END OPENSSH PRIVATE KEY-----"))
        assertTrue("not one eusafe reads" in no("-----BEGIN EC PRIVATE KEY-----\nAAAA\n-----END EC PRIVATE KEY-----"))
        // an entry's key is found in its "Private key" field, and nowhere a secret is printed
        val v = EntryVersion(Edits.next(null, "u1", "dev", 1, 1_800_000_000_000, EntryDraft(kind = Kinds.SERVER, title = "box", fields = listOf(EntryVersion.Field("Private key", good, true))), false), "t")
        assertEquals("c", (SshKeys.of(v) as SshKeys.Read.Ok).key.comment)
        assertNull(SshKeys.of(EntryVersion(Edits.next(null, "u2", "dev", 2, 1_800_000_000_000, EntryDraft(title = "plain", password = "x"), false), "t")))
    }
}
