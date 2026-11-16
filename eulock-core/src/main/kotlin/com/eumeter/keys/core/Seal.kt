package com.eumeter.keys.core

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec

/**
 * One sealed line of a vault file — the whole on-disk format:
 *
 *   EL1 <keyId> <base64( nonce[12] ‖ AES-256-GCM ciphertext ‖ tag[16] )>
 *
 * The associated data is the ASCII prefix "EL1 <keyId>", so the version and
 * the key id cannot be swapped onto another line unnoticed. The plaintext is
 * one UTF-8 JSON object (VaultEntry). Every line stands alone: a damaged or
 * cut-off line fails its tag and is skipped, never taking its neighbours with
 * it. Nonces are 96 random bits per line.
 */
object Seal {
    const val VERSION = "EL1"
    private const val NONCE = 12
    private const val TAG_BITS = 128

    sealed interface Opened {
        class Ok(val plain: ByteArray) : Opened
        /** Sealed under a different phrase. */
        data class OtherKey(val keyId: String) : Opened
        /** A later format ("EL2" …) — written by a newer eulock. */
        data class NewerFormat(val version: String) : Opened
        /** Not a vault line at all (blank, a stray text line). */
        data object NotALine : Opened
        /** The right key, but the line fails its check: damaged or cut off. */
        data object Damaged : Opened
    }

    fun seal(keys: VaultKeys, plain: ByteArray, random: SecureRandom): String {
        val nonce = ByteArray(NONCE).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, keys.secretKey(), GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(aad(keys.keyId))
        val sealed = cipher.doFinal(plain)
        return "$VERSION ${keys.keyId} " + Base64.getEncoder().encodeToString(nonce + sealed)
    }

    fun open(keys: VaultKeys, line: String): Opened {
        val t = line.trim()
        if (t.isEmpty()) return Opened.NotALine
        val parts = t.split(' ')
        if (parts.size != 3) return if (t.startsWith("EL")) Opened.Damaged else Opened.NotALine
        val (version, keyId, body) = parts
        if (version != VERSION) {
            return if (Regex("EL[0-9]+").matches(version)) Opened.NewerFormat(version) else Opened.NotALine
        }
        if (keyId != keys.keyId) return Opened.OtherKey(keyId)
        val raw = try { Base64.getDecoder().decode(body) } catch (_: IllegalArgumentException) { return Opened.Damaged }
        if (raw.size < NONCE + TAG_BITS / 8) return Opened.Damaged
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, keys.secretKey(), GCMParameterSpec(TAG_BITS, raw, 0, NONCE))
            cipher.updateAAD(aad(keyId))
            Opened.Ok(cipher.doFinal(raw, NONCE, raw.size - NONCE))
        } catch (_: AEADBadTagException) {
            Opened.Damaged
        }
    }

    /** The key id a line claims, without opening it (null for non-lines). */
    fun keyIdOf(line: String): String? {
        val parts = line.trim().split(' ')
        return if (parts.size == 3 && parts[0] == VERSION && parts[1].matches(Regex("[0-9a-f]{16}"))) parts[1] else null
    }

    private fun aad(keyId: String) = "$VERSION $keyId".toByteArray(Charsets.US_ASCII)
}
