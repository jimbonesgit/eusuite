package com.eumeter.keys.core

import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** HKDF with HMAC-SHA256 (RFC 5869), on the platform's own HMAC. */
object Hkdf {
    private const val HASH_LEN = 32

    fun extract(salt: ByteArray, ikm: ByteArray): ByteArray =
        hmac(if (salt.isEmpty()) ByteArray(HASH_LEN) else salt, ikm)

    fun expand(prk: ByteArray, info: ByteArray, length: Int): ByteArray {
        require(length in 1..255 * HASH_LEN)
        val out = ByteArray(length)
        var t = ByteArray(0)
        var done = 0
        var counter = 1
        while (done < length) {
            t = hmac(prk, t + info + byteArrayOf(counter.toByte()))
            val n = minOf(t.size, length - done)
            System.arraycopy(t, 0, out, done, n)
            done += n
            counter++
        }
        t.fill(0)
        return out
    }

    fun derive(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        val prk = extract(salt, ikm)
        return expand(prk, info, length).also { prk.fill(0) }
    }

    private fun hmac(key: ByteArray, data: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, "HmacSHA256")); doFinal(data) }
}

/**
 * The keys of one vault, all derived from the phrase's 32 bytes — nothing
 * random is stored anywhere, so the phrase alone always rebuilds them:
 *
 *   key   = HKDF-SHA256(ikm = phrase bytes, salt = "eulock/v1", info = "vault-key", 32 bytes)
 *   keyId = hex(HKDF-SHA256(same ikm, same salt, info = "key-id", 8 bytes))
 *
 * The key id is public: it is written in front of every vault line and in
 * eulock.json, so a wrong phrase is recognised at once and a phrase with one
 * mistyped word can be repaired (PhraseRepair). It reveals nothing about the
 * key.
 */
class VaultKeys private constructor(
    val keyId: String, private val key: ByteArray,
    /**
     * The owner's two key pairs for sharing ([ShareIdentity]; docs/EUSAFE.md §14.11), from the same words under
     * labels of their own: `share-x25519` and `share-ed25519` (EUSAFE_FORMAT §18.1). Wiped with the vault key.
     */
    val share: ShareIdentity,
) {

    @Volatile private var wiped = false

    /**
     * The AES-256 key. Callers never keep it beyond one operation. Refused
     * once wiped: sealing with the zeroed bytes would seal under a key anyone
     * knows.
     */
    // ONE AT A TIME WITH THE WIPE (2026-12-23). The check and the copy were two steps with nothing between them and
    // the wipe: a seal on one thread that had passed the check could copy the key while a lock on another thread was
    // zeroing it, whole zeros or half of them, and seal under that: an unsaved editor's draft that nothing opens
    // again, or a line under a key anyone knows. The copy is now whole and the real key, or it is refused.
    internal fun secretKey(): SecretKeySpec = synchronized(key) { check(!wiped) { "the vault is locked" }; SecretKeySpec(key, "AES") }

    /**
     * A MAC ONLY THE OPEN VAULT CAN MAKE, over something this device keeps outside the vault and in clear (2026-12-24,
     * docs/EUSAFE.md §14.35: the computer's list of allowed browsers, which any program of the account could write
     * to). HMAC-SHA256 under a key of its own, HKDF(vault key, "eulock/v1", "local-seal/<label>"); never the vault
     * key itself, and refused once wiped. It proves that whoever wrote [data] had the vault open, nothing more.
     */
    fun localMac(label: String, data: ByteArray): ByteArray {
        val k = synchronized(key) { check(!wiped) { "the vault is locked" }; Hkdf.derive(key, SALT, ("local-seal/$label").toByteArray(Charsets.UTF_8), 32) }
        return try { Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(k, "HmacSHA256")); doFinal(data) } } finally { k.fill(0) }
    }

    fun wipe() { synchronized(key) { wiped = true; key.fill(0) }; share.wipe() }

    override fun toString(): String = "VaultKeys($keyId)"

    companion object {
        private val SALT = "eulock/v1".toByteArray(Charsets.UTF_8)
        private val INFO_KEY = "vault-key".toByteArray(Charsets.UTF_8)
        private val INFO_ID = "key-id".toByteArray(Charsets.UTF_8)

        fun of(phrase: Phrase): VaultKeys {
            val e = phrase.entropy()
            return try { of(e) } finally { e.fill(0) }
        }

        fun of(entropy: ByteArray): VaultKeys {
            require(entropy.size == Phrase.ENTROPY_BYTES)
            val prk = Hkdf.extract(SALT, entropy)
            return try { VaultKeys(keyIdOf(entropy), Hkdf.expand(prk, INFO_KEY, 32), ShareIdentity.of(prk)) } finally { prk.fill(0) }
        }

        fun keyIdOf(entropy: ByteArray): String = Hkdf.derive(entropy, SALT, INFO_ID, 8).toHex()
    }
}
