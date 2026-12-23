package com.eumeter.keys.core.protect

import com.eumeter.keys.core.Hkdf
import com.eumeter.keys.core.Phrase
import com.eumeter.keys.core.VaultKeys
import com.eumeter.keys.core.toHex
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * THE KEYS OF SEALED BACKUPS, one per purpose, every one derived from the
 * phrase's 32 bytes by the vault's own rule (Keys.kt) — the same HKDF, the
 * same salt "eulock/v1", only the label differs — so the 24 words alone
 * rebuild them on any device, and a key for one purpose never opens another:
 *
 *   seal    = HKDF(phrase, "eulock/v1", info = "backup-key",      32 bytes)   AES-256-GCM
 *   ids     = HKDF(phrase, "eulock/v1", info = "backup-chunk-id", 32 bytes)   HMAC-SHA256: chunk names, the stream's check
 *   chunker = HKDF(phrase, "eulock/v1", info = "backup-chunker",   8 bytes)   seeds the cutting table
 *   keyId   = the vault's key id (public; names which phrase sealed a backup)
 *
 * And, only when built from the words at an unlock (never from what a device keeps, [import]), the root of the
 * keys eusafe hands a family app for its sealed carry (eu-common SealedCarry; docs/EUSAFE_PROTECT.md, P4):
 *
 *   carryRoot      = HKDF(phrase, "eulock/v1", info = "carry-root", 32 bytes)       never leaves eusafe
 *   carryKey(app)  = HKDF(carryRoot, "eulock/v1", info = "carry-key/<app>", 32)      handed to <app> alone
 *
 * A piece's name is a keyed hash of its content, so equal pieces are stored
 * once while a name says nothing about what is in it (a plain hash would let
 * anyone confirm a guessed file). The cutting table is keyed too, so where a
 * stream is cut doesn't fingerprint known content either.
 */
class ProtectKeys private constructor(
    val keyId: String,
    private val seal: ByteArray,
    private val ids: ByteArray,
    val chunkerSeed: Long,
    private val carryRoot: ByteArray? = null,
) {
    /**
     * The key [app] seals its carry with (eu-common SealedCarry.KEYED_APPS only), the same on every device of the
     * same words; null when these keys were read back from the device ([import]: the root is never kept).
     */
    fun carryKey(app: String): ByteArray? = synchronized(seal) {
        whole()
        val root = carryRoot ?: return null
        if (app !in com.eumeter.common.SealedCarry.KEYED_APPS) return null
        Hkdf.derive(root, SALT, "carry-key/$app".toByteArray(Charsets.UTF_8), 32)
    }

    /**
     * WIPED IS REFUSED, AND EVERY USE IS ONE STEP WITH THE WIPE (2026-12-23). These keys had no mark of being wiped:
     * used after a lock on another thread had zeroed them (or while it did), a backup was sealed, a piece named or
     * the keys written to the device's keeping with zeros, a key anyone knows. As the vault's own key refuses
     * ([com.eumeter.keys.core.VaultKeys.secretKey]).
     */
    private var wiped = false
    private fun whole() = check(!wiped) { "the vault is locked" }

    /** keyed name of a piece: 32 hex characters */
    fun chunkId(plain: ByteArray, off: Int = 0, len: Int = plain.size): String = mac(plain, off, len).copyOf(16).toHex()

    /** A running keyed check over a whole stream. */
    fun streamMac(): Mac = Mac.getInstance("HmacSHA256").apply { init(synchronized(seal) { whole(); SecretKeySpec(ids, "HmacSHA256") }) }

    private fun mac(b: ByteArray, off: Int, len: Int): ByteArray = streamMac().run { update(b, off, len); doFinal() }

    internal fun sealKey() = synchronized(seal) { whole(); SecretKeySpec(seal, "AES") }

    /** For the device's private keeping (backups run while the vault is locked): see [ProtectKeyStore]. */
    fun export(): ByteArray = synchronized(seal) { whole(); keyId.toByteArray(Charsets.US_ASCII) + seal + ids + java.nio.ByteBuffer.allocate(8).putLong(chunkerSeed).array() }

    fun wipe() = synchronized(seal) { wiped = true; seal.fill(0); ids.fill(0); carryRoot?.fill(0); Unit }

    override fun toString() = "ProtectKeys($keyId)"

    companion object {
        private val SALT = "eulock/v1".toByteArray(Charsets.UTF_8)

        fun of(phrase: Phrase): ProtectKeys { val e = phrase.entropy(); return try { of(e) } finally { e.fill(0) } }

        fun of(entropy: ByteArray): ProtectKeys {
            require(entropy.size == Phrase.ENTROPY_BYTES)
            val seed = Hkdf.derive(entropy, SALT, "backup-chunker".toByteArray(), 8)
            return ProtectKeys(
                VaultKeys.keyIdOf(entropy),
                Hkdf.derive(entropy, SALT, "backup-key".toByteArray(), 32),
                Hkdf.derive(entropy, SALT, "backup-chunk-id".toByteArray(), 32),
                java.nio.ByteBuffer.wrap(seed).long,
                Hkdf.derive(entropy, SALT, "carry-root".toByteArray(), 32),
            ).also { seed.fill(0) }
        }

        fun import(b: ByteArray): ProtectKeys? {
            if (b.size != 16 + 32 + 32 + 8) return null
            val id = String(b, 0, 16, Charsets.US_ASCII).takeIf { it.matches(Regex("[0-9a-f]{16}")) } ?: return null
            return ProtectKeys(id, b.copyOfRange(16, 48), b.copyOfRange(48, 80), java.nio.ByteBuffer.wrap(b, 80, 8).long)
        }
    }
}

/**
 * ONE SEALED FILE of a backup (a piece or a version's list):
 *
 *   "EUB1" ‖ nonce[12] ‖ AES-256-GCM(ciphertext ‖ tag[16])
 *   associated data = "EUB1 <keyId> <what>"   (what = "chunk <id>" | "version")
 *
 * A piece is bound to its name: moved under another name it fails its check.
 * The plaintext of a piece starts with one byte: 0 = stored, 1 = deflated.
 * Nothing new in the crypto: the vault's AES-GCM with random 96-bit nonces,
 * only framed as bytes instead of a text line.
 */
object Box {
    private val MAGIC = "EUB1".toByteArray(Charsets.US_ASCII)
    private const val NONCE = 12

    sealed interface Opened {
        class Ok(val plain: ByteArray) : Opened
        /** Not a backup file, or one from a newer eusafe. */
        data object Foreign : Opened
        /** Fails its check: damaged, cut off, renamed, or sealed with another phrase. */
        data object Damaged : Opened
    }

    fun seal(keys: ProtectKeys, what: String, plain: ByteArray, random: SecureRandom): ByteArray {
        val nonce = ByteArray(NONCE).also { random.nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, keys.sealKey(), GCMParameterSpec(128, nonce))
        c.updateAAD(aad(keys, what))
        return MAGIC + nonce + c.doFinal(plain)
    }

    fun open(keys: ProtectKeys, what: String, sealed: ByteArray): Opened {
        if (sealed.size < MAGIC.size + NONCE + 16) return if (sealed.size >= 4 && sealed.copyOf(4).contentEquals(MAGIC)) Opened.Damaged else Opened.Foreign
        if (!MessageDigest.isEqual(sealed.copyOf(4), MAGIC)) return Opened.Foreign
        return try {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, keys.sealKey(), GCMParameterSpec(128, sealed, 4, NONCE))
            c.updateAAD(aad(keys, what))
            Opened.Ok(c.doFinal(sealed, 4 + NONCE, sealed.size - 4 - NONCE))
        } catch (_: AEADBadTagException) { Opened.Damaged }
    }

    private fun aad(keys: ProtectKeys, what: String) = "EUB1 ${keys.keyId} $what".toByteArray(Charsets.UTF_8)

    internal fun b64(b: ByteArray): String = Base64.getEncoder().encodeToString(b)
}
