package com.eumeter.eutube.carrier

import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * THE CARRIER'S LOCK (eutube/docs/remote.md §5). The design is the family's device link's,
 * eu-common's LinkCrypto (docs/DEVICE_LINK.md §6), written again here because this module is
 * built inside SmartTube's build and cannot see eu-common: platform crypto only, the same on a
 * JVM and on Android 5+: P-256 ECDH, HKDF-SHA256, AES-256-GCM.
 *
 *  - Each end has an IDENTITY key, made once, kept in the app's private files.
 *  - FIRST LINK: commit-and-reveal. The phone commits to its key and a random value before it
 *    has seen the TV's; both screens then show the same six-digit [code], made from both keys
 *    and both random values. Someone in the middle has to guess it in one try, and a recorded
 *    handshake says nothing about a later one: the code is not a secret, it is a comparison.
 *  - EVERY CONNECTION: fresh ephemeral keys; the session keys come from DH(ephemeral,
 *    ephemeral) and DH(identity, identity), so only the two paired devices can make them, and an
 *    identity key stolen later does not open recorded sessions.
 *  - FRAMES: AES-GCM, one key per direction, the nonce a counter: a frame changed, replayed,
 *    dropped or out of order fails to open, and the connection is closed.
 */
object CarrierCrypto {
    private val random = SecureRandom()

    fun randomBytes(n: Int): ByteArray = ByteArray(n).also { random.nextBytes(it) }

    fun newPair(): KeyPair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1"), random) }.generateKeyPair()

    fun publicKey(bytes: ByteArray): PublicKey = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(bytes))
    fun privateKey(bytes: ByteArray): PrivateKey = KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(bytes))

    fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)

    /** A key's short name: the first 16 bytes of its SHA-256, in hex. */
    fun fingerprint(pub: ByteArray): String = hex(sha256(pub).copyOf(16))

    fun dh(mine: PrivateKey, theirs: ByteArray): ByteArray =
        KeyAgreement.getInstance("ECDH").run { init(mine); doPhase(publicKey(theirs), true); generateSecret() }

    /** HKDF-SHA256 (RFC 5869). */
    fun hkdf(salt: ByteArray, ikm: ByteArray, info: String, length: Int): ByteArray = hkdf(salt, ikm, info.toByteArray(Charsets.UTF_8), length)

    fun hkdf(salt: ByteArray, ikm: ByteArray, info: ByteArray, length: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(if (salt.isEmpty()) ByteArray(32) else salt, "HmacSHA256"))
        val prk = mac.doFinal(ikm)
        mac.init(SecretKeySpec(prk, "HmacSHA256"))
        val out = java.io.ByteArrayOutputStream()
        var t = ByteArray(0)
        var i = 1
        while (out.size() < length) {
            mac.update(t); mac.update(info); mac.update(i.toByte())
            t = mac.doFinal()
            out.write(t)
            i++
        }
        return out.toByteArray().copyOf(length)
    }

    fun commit(pub: ByteArray, r: ByteArray): ByteArray = sha256("eutube carrier commit".toByteArray() + pub + r)

    /** The six digits both screens show on a first link ("123 456"). */
    fun code(phonePub: ByteArray, tvPub: ByteArray, phoneR: ByteArray, tvR: ByteArray): String {
        val h = sha256("eutube carrier code".toByteArray() + phonePub + tvPub + phoneR + tvR)
        val n = (ByteBuffer.wrap(h, 0, 4).int.toLong() and 0xffffffffL) % 1_000_000L
        val s = n.toString().padStart(6, '0')
        return s.substring(0, 3) + " " + s.substring(3)
    }

    fun session(phone: Boolean, myEphemeral: PrivateKey, theirEphemeral: ByteArray, myIdentity: PrivateKey, theirIdentity: ByteArray, phoneNonce: ByteArray, tvNonce: ByteArray): Box {
        val ikm = dh(myEphemeral, theirEphemeral) + dh(myIdentity, theirIdentity)
        val keys = hkdf(phoneNonce + tvNonce, ikm, "eutube carrier v1 keys", 64)
        val toTv = keys.copyOfRange(0, 32)
        val toPhone = keys.copyOfRange(32, 64)
        return if (phone) Box(toTv, toPhone, "p>t", "t>p") else Box(toPhone, toTv, "t>p", "p>t")
    }

    /**
     * AWAY FROM THE LOCAL NETWORK (remote.md §27) a paired phone does not say who it is in the
     * clear: it KNOCKS. The knock key is made from DH(identity, identity), so only the two paired
     * devices have it; the knock is a MAC over the phone's fresh key and nonce. A screen answers a
     * knock it can check and nothing else, so a stranger who finds the port learns nothing from
     * it, and no fixed name of the phone crosses the open network.
     */
    fun knockKey(myIdentity: PrivateKey, theirIdentity: ByteArray): ByteArray = hkdf(ByteArray(0), dh(myIdentity, theirIdentity), "eutube carrier v1 knock", 32)

    fun knock(key: ByteArray, ephemeral: ByteArray, nonce: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, "HmacSHA256")); update("eutube carrier knock".toByteArray()); update(ephemeral); doFinal(nonce) }

    /** Compared without telling, by the time it takes, how much was right. */
    fun same(a: ByteArray, b: ByteArray): Boolean = MessageDigest.isEqual(a, b)

    /** Sealing and opening frames, one key and one counter per direction. */
    class Box(send: ByteArray, receive: ByteArray, private val sendLabel: String, private val receiveLabel: String) {
        private val sendKey = SecretKeySpec(send, "AES")
        private val receiveKey = SecretKeySpec(receive, "AES")
        private var sent = 0L
        private var received = 0L

        private fun nonce(n: Long) = ByteBuffer.allocate(12).putInt(0).putLong(n).array()

        @Synchronized fun seal(plain: String): String {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, sendKey, GCMParameterSpec(128, nonce(sent++)))
            c.updateAAD(sendLabel.toByteArray())
            return hex(c.doFinal(plain.toByteArray(Charsets.UTF_8)))
        }

        /** The text inside, or null when it does not open (changed, replayed, out of order, another key). */
        @Synchronized fun open(sealed: String): String? {
            val bytes = unhex(sealed) ?: return null
            return try {
                val c = Cipher.getInstance("AES/GCM/NoPadding")
                c.init(Cipher.DECRYPT_MODE, receiveKey, GCMParameterSpec(128, nonce(received)))
                c.updateAAD(receiveLabel.toByteArray())
                String(c.doFinal(bytes), Charsets.UTF_8).also { received++ }
            } catch (e: Exception) { null }
        }
    }

    private const val HEX = "0123456789abcdef"
    fun hex(bytes: ByteArray): String = buildString(bytes.size * 2) { for (b in bytes) { append(HEX[(b.toInt() shr 4) and 15]); append(HEX[b.toInt() and 15]) } }
    fun unhex(text: String): ByteArray? {
        if (text.length % 2 != 0) return null
        val out = ByteArray(text.length / 2)
        for (i in out.indices) {
            val hi = HEX.indexOf(text[2 * i]); val lo = HEX.indexOf(text[2 * i + 1])
            if (hi < 0 || lo < 0) return null
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }
}
