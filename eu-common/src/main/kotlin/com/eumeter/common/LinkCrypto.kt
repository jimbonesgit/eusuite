package com.eumeter.common

import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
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
 * THE LINK'S OWN LOCK, on top of the Bluetooth pairing (docs/DEVICE_LINK.md §6).
 * Platform crypto only, the same on the phone (Android 8+) and the computer
 * (JDK 17): P-256 ECDH, HKDF-SHA256, AES-256-GCM.
 *
 *  - Each end has an IDENTITY key, made once and kept in its own app storage.
 *  - FIRST LINK: the two exchange identity keys by commit-and-reveal (the
 *    phone commits to its key and a random value before it has seen the
 *    computer's), and both screens show the same six-digit [code] derived
 *    from both keys and both random values. The person confirms the codes
 *    match on BOTH; only then does each end keep (pin) the other's key.
 *    Someone in the middle would have to guess the code in one try
 *    (one in a million), because the commitment fixes the phone's half first.
 *  - EVERY CONNECTION: fresh EPHEMERAL keys in `hi`; the session keys come
 *    from DH(ephemeral, ephemeral) and DH(identity, identity), so only the
 *    two pinned devices can make them (authentication), and a stolen identity
 *    key later doesn't open recorded sessions (forward secrecy).
 *  - FRAMES: AES-GCM, one key per direction, the nonce a frame counter, so a
 *    frame dropped, replayed, reordered or changed fails to open and the
 *    connection is dropped.
 */
object LinkCrypto {
    private val random = SecureRandom()

    fun randomBytes(n: Int): ByteArray = ByteArray(n).also { random.nextBytes(it) }

    private fun generator(): KeyPairGenerator =
        KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1"), random) }

    /** A fresh key pair (an identity or a connection's ephemeral). */
    fun newPair(): KeyPair = generator().generateKeyPair()

    fun publicBytes(pair: KeyPair): ByteArray = pair.public.encoded
    fun privateBytes(pair: KeyPair): ByteArray = pair.private.encoded

    fun publicKey(bytes: ByteArray): PublicKey = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(bytes))
    fun privateKey(bytes: ByteArray): PrivateKey = KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(bytes))

    fun pair(pub: ByteArray, priv: ByteArray): KeyPair = KeyPair(publicKey(pub), privateKey(priv))

    /** A key's short name: the first 16 bytes of its SHA-256, in hex. */
    fun fingerprint(pub: ByteArray): String = LinkFrames.hex(LinkFrames.sha256(pub).copyOf(16))

    fun dh(mine: PrivateKey, theirs: ByteArray): ByteArray =
        KeyAgreement.getInstance("ECDH").run { init(mine); doPhase(publicKey(theirs), true); generateSecret() }

    /** HKDF-SHA256 (RFC 5869). */
    fun hkdf(salt: ByteArray, ikm: ByteArray, info: String, length: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(if (salt.isEmpty()) ByteArray(32) else salt, "HmacSHA256"))
        val prk = mac.doFinal(ikm)
        mac.init(SecretKeySpec(prk, "HmacSHA256"))
        val out = java.io.ByteArrayOutputStream()
        var t = ByteArray(0)
        var i = 1
        while (out.size() < length) {
            mac.update(t); mac.update(info.toByteArray()); mac.update(i.toByte())
            t = mac.doFinal()
            out.write(t)
            i++
        }
        return out.toByteArray().copyOf(length)
    }

    /** The phone's commitment to its identity key and random value, sent before it sees the computer's. */
    fun commit(pub: ByteArray, r: ByteArray): ByteArray =
        LinkFrames.sha256("eu-link commit".toByteArray() + pub + r)

    /** The six digits both screens show on a first link ("123 456"). */
    fun code(phonePub: ByteArray, computerPub: ByteArray, phoneR: ByteArray, computerR: ByteArray): String {
        val h = LinkFrames.sha256("eu-link code".toByteArray() + phonePub + computerPub + phoneR + computerR)
        val n = (ByteBuffer.wrap(h, 0, 4).int.toLong() and 0xffffffffL) % 1_000_000L
        val s = "%06d".format(n)
        return s.substring(0, 3) + " " + s.substring(3)
    }

    /**
     * The two directions' keys for one connection: from both ephemeral and both
     * identity keys, salted with both `hi` nonces. [phone] = which end this is.
     */
    fun session(
        phone: Boolean,
        myEphemeral: PrivateKey, theirEphemeral: ByteArray,
        myIdentity: PrivateKey, theirIdentity: ByteArray,
        phoneNonce: ByteArray, computerNonce: ByteArray,
    ): Box {
        val ikm = dh(myEphemeral, theirEphemeral) + dh(myIdentity, theirIdentity)
        val keys = hkdf(phoneNonce + computerNonce, ikm, "eu-link v2 keys", 64)
        val toComputer = keys.copyOfRange(0, 32)
        val toPhone = keys.copyOfRange(32, 64)
        return if (phone) Box(send = toComputer, receive = toPhone, sendLabel = "p>c", receiveLabel = "c>p")
        else Box(send = toPhone, receive = toComputer, sendLabel = "c>p", receiveLabel = "p>c")
    }

    /** Sealing and opening frames in one direction each; counters make every nonce unique. */
    class Box(send: ByteArray, receive: ByteArray, private val sendLabel: String, private val receiveLabel: String) {
        private val sendKey = SecretKeySpec(send, "AES")
        private val receiveKey = SecretKeySpec(receive, "AES")
        private var sent = 0L
        private var received = 0L

        private fun nonce(n: Long) = ByteBuffer.allocate(12).putInt(0).putLong(n).array()

        @Synchronized
        fun seal(plain: String): String {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, sendKey, GCMParameterSpec(128, nonce(sent++)))
            c.updateAAD(sendLabel.toByteArray())
            return LinkFrames.b64(c.doFinal(plain.toByteArray(Charsets.UTF_8)))
        }

        /** The line inside, or null when it doesn't open (changed, replayed, out of order, another key). */
        @Synchronized
        fun open(sealed: String): String? {
            val bytes = LinkFrames.unb64(sealed) ?: return null
            return runCatching {
                val c = Cipher.getInstance("AES/GCM/NoPadding")
                c.init(Cipher.DECRYPT_MODE, receiveKey, GCMParameterSpec(128, nonce(received)))
                c.updateAAD(receiveLabel.toByteArray())
                String(c.doFinal(bytes), Charsets.UTF_8).also { received++ }
            }.getOrNull()
        }
    }
}
