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
        /** A later format ("EL2" …) — written by a newer eusafe. */
        data class NewerFormat(val version: String) : Opened
        /** A blank line. */
        data object NotALine : Opened
        /** The right key, but the line fails its check: damaged or cut off. */
        data object Damaged : Opened
    }

    fun seal(keys: VaultKeys, plain: ByteArray, random: SecureRandom): String = sealAs(VERSION, keys, plain, random)

    /**
     * The same sealing under another [version] tag. The tag is part of the
     * associated data, so a line sealed for one purpose (an unsaved editor's
     * draft, [DRAFT]) never opens as another (a vault entry): its tag fails.
     */
    internal fun sealAs(version: String, keys: VaultKeys, plain: ByteArray, random: SecureRandom): String {
        val nonce = ByteArray(NONCE).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, keys.secretKey(), GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(aad(version, keys.keyId))
        val sealed = cipher.doFinal(plain)
        return "$version ${keys.keyId} " + Base64.getEncoder().encodeToString(nonce + sealed)
    }

    /**
     * Open a line sealed by [sealAs] with [version]; null when it isn't one,
     * is under another key, or fails its check.
     */
    internal fun openAs(version: String, keys: VaultKeys, line: String): ByteArray? {
        val parts = line.trim().split(' ')
        if (parts.size != 3 || parts[0] != version || parts[1] != keys.keyId) return null
        val raw = try { Base64.getDecoder().decode(parts[2]) } catch (_: IllegalArgumentException) { return null }
        if (raw.size < NONCE + TAG_BITS / 8) return null
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, keys.secretKey(), GCMParameterSpec(TAG_BITS, raw, 0, NONCE))
            cipher.updateAAD(aad(version, parts[1]))
            cipher.doFinal(raw, NONCE, raw.size - NONCE)
        } catch (_: AEADBadTagException) { null }
    }

    /** The tag of an unsaved editor's draft (never a vault line: see [sealAs]). */
    const val DRAFT = "ELD1"

    fun open(keys: VaultKeys, line: String): Opened {
        // (a byte-order mark some tool put at the head of the file is not part of its first line)
        val t = line.trim().removePrefix("\uFEFF").trim()
        if (t.isEmpty()) return Opened.NotALine
        val parts = t.split(' ')
        // A vault file holds sealed lines and nothing else: anything else that is not blank is damage, and is
        // said. (Until 2026-12-14 a line that no longer began "EL" was passed over without a word: one wrong
        // letter at its start, and a version was gone with nothing reported.)
        if (parts.size != 3) return Opened.Damaged
        val (version, keyId, body) = parts
        if (version != VERSION) {
            return if (Regex("EL[0-9]+").matches(version)) Opened.NewerFormat(version) else Opened.Damaged
        }
        if (keyId != keys.keyId) return Opened.OtherKey(keyId)
        val raw = try { Base64.getDecoder().decode(body) } catch (_: IllegalArgumentException) { return Opened.Damaged }
        if (raw.size < NONCE + TAG_BITS / 8) return Opened.Damaged
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, keys.secretKey(), GCMParameterSpec(TAG_BITS, raw, 0, NONCE))
            cipher.updateAAD(aad(VERSION, keyId))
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

    /** The format number of a line written by a LATER format ("EL2 <keyId> <body>" → 2); null for this format's lines and for anything else. */
    fun newerFormatOf(line: String): Int? {
        val parts = line.trim().split(' ')
        if (parts.size != 3 || !parts[1].matches(Regex("[0-9a-f]{16}"))) return null
        val n = Regex("EL([0-9]{1,6})").matchEntire(parts[0])?.groupValues?.get(1)?.toIntOrNull() ?: return null
        return n.takeIf { it > Layout.FORMAT }
    }

    private fun aad(version: String, keyId: String) = "$version $keyId".toByteArray(Charsets.US_ASCII)
}
