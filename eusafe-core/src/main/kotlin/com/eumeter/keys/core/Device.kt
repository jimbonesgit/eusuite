package com.eumeter.keys.core

import org.json.JSONObject
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * What ONE device remembers about its vault, in its private storage. None of
 * it is needed to recover: lose it and the phrase rebuilds everything on a
 * new device id.
 *
 *  - [deviceId]: names this device's file in vault/. New on every install;
 *    never reused, so two installs never write the same file.
 *  - [keyId]: which vault this device opens.
 *  - [folderRef]/[folderLabel]: where the synced eusafe/ folder is (a SAF
 *    tree uri on the phone, a path on the desktop); empty = none chosen.
 *  - [quick]: the phrase's bytes wrapped for quick unlock (fingerprint/screen
 *    lock on the phone, a passphrase on the desktop); null = phrase only.
 *  - [quickOffered]: quick unlock has been offered here once (accepted or
 *    not), so it is never offered unasked again.
 *  - [clipTold]: the person has been told once that copies are cleared.
 *  - [clipSeconds]: how long a copied secret stays on the clipboard.
 *  - [recent]: the entries last opened on this device, newest first (their
 *    random ids only — nothing of their content), so home can lead with
 *    what is used. Never synced.
 *  - [pin]: the phrase's bytes wrapped by a PIN or passphrase chosen for
 *    eusafe on THIS phone ([PassphraseWrap], the desktop's own wrap; the phone
 *    seals that once more with a key its keystore holds). The desktop's typed
 *    passphrase is its [quick]; it has no [pin].
 *  - [wordsKept]: the person has written the 24 words down and typed four of
 *    them back. False from a first run until then (2026-11-22: the vault is
 *    usable at once, the words are offered and may wait) — meanwhile the PIN or
 *    passphrase wrap above is the ONLY way in, so it is never removed.
 *  - [fails]: wrong PINs/passphrases typed in a row ([Tries]).
 *  - [fillAsked]: filling in other apps was offered here once (taken or not).
 *  - [healthOldYears]: after how many years without a change Password health
 *    lists a password as old; 0 (the default) = age is not looked at.
 */
data class DeviceRecord(
    val deviceId: String,
    val keyId: String,
    val folderRef: String = "",
    val folderLabel: String = "",
    val quick: JSONObject? = null,
    val lockMinutes: Int = 5,
    val quickOffered: Boolean = false,
    val clipTold: Boolean = false,
    val clipSeconds: Int = DEFAULT_CLIP_SECONDS,
    val recent: List<String> = emptyList(),
    val pin: JSONObject? = null,
    val wordsKept: Boolean = true,
    val fails: Int = 0,
    val fillAsked: Boolean = false,
    val healthOldYears: Int = 0,
) {
    fun toJson(): String = JSONObject()
        .put("deviceId", deviceId).put("keyId", keyId)
        .put("folderRef", folderRef).put("folderLabel", folderLabel)
        .put("quick", quick ?: JSONObject.NULL).put("lockMinutes", lockMinutes)
        .put("quickOffered", quickOffered).put("clipTold", clipTold)
        .put("clipSeconds", clipSeconds).put("recent", org.json.JSONArray(recent))
        .put("pin", pin ?: JSONObject.NULL).put("wordsKept", wordsKept).put("fails", fails).put("fillAsked", fillAsked)
        .put("healthOldYears", healthOldYears)
        .toString(2) + "\n"

    companion object {
        fun parse(text: String?): DeviceRecord? = runCatching {
            val o = JSONObject(text ?: return null)
            DeviceRecord(
                o.getString("deviceId"), o.getString("keyId"),
                o.optString("folderRef"), o.optString("folderLabel"),
                o.optJSONObject("quick"), o.optInt("lockMinutes", 5),
                // An older record with quick unlock on was offered it, by definition.
                o.optBoolean("quickOffered", o.optJSONObject("quick") != null), o.optBoolean("clipTold", false),
                o.optInt("clipSeconds", DEFAULT_CLIP_SECONDS).takeIf { it in CLIP_CHOICES } ?: DEFAULT_CLIP_SECONDS,
                o.optJSONArray("recent")?.let { a -> List(a.length()) { a.optString(it) }.filter { it.isNotEmpty() }.take(RECENT_KEPT) }.orEmpty(),
                o.optJSONObject("pin"),
                // A record from before the words could wait: they were written down at set-up, by definition.
                o.optBoolean("wordsKept", true), o.optInt("fails", 0).coerceAtLeast(0), o.optBoolean("fillAsked", false),
                o.optInt("healthOldYears", 0).takeIf { it in Health.OLD_CHOICES } ?: 0,
            )
        }.getOrNull()

        const val DEFAULT_CLIP_SECONDS = 45
        /** The clearing times offered. There is no "never": a password left on the clipboard is the worse mistake. */
        val CLIP_CHOICES = listOf(20, 45, 120)
        const val RECENT_KEPT = 40

        fun newDeviceId(random: SecureRandom = SecureRandom()): String =
            ByteArray(8).also { random.nextBytes(it) }.toHex()
    }
}

/**
 * The desktop's quick unlock: the phrase's 32 bytes sealed with a key
 * stretched from a passphrase chosen for THIS computer only.
 *
 *   key  = PBKDF2-HMAC-SHA256(passphrase, salt[16], 600 000 rounds, 256 bits)
 *   blob = AES-256-GCM(key, iv[12], aad = "eulock-device <deviceId>", phrase bytes)
 *
 * Forgetting the passphrase loses nothing: the recovery phrase still opens
 * the vault and can set a new one.
 */
object PassphraseWrap {
    const val TYPE = "passphrase-pbkdf2"
    const val ROUNDS = 600_000

    fun wrap(entropy: ByteArray, passphrase: CharArray, deviceId: String, random: SecureRandom = SecureRandom(), rounds: Int = ROUNDS): JSONObject =
        seal(entropy, passphrase, aad(deviceId), random, rounds).put("type", TYPE)

    /** The phrase's bytes, or null for a wrong passphrase. */
    fun unwrap(quick: JSONObject, passphrase: CharArray, deviceId: String): ByteArray? {
        if (quick.optString("type") != TYPE) return null
        return open(quick, passphrase, aad(deviceId))?.let { e -> if (e.size == Phrase.ENTROPY_BYTES) e else { e.fill(0); null } }
    }

    /**
     * The sealing itself, for anything a typed passphrase guards — a device's
     * wrap above, and an encrypted export ([Export]): the same stretching and
     * the same cipher, told apart by [aad], so one can never be opened as the
     * other. Returns {"rounds","salt","iv","blob"}.
     */
    fun seal(plain: ByteArray, passphrase: CharArray, aad: ByteArray, random: SecureRandom = SecureRandom(), rounds: Int = ROUNDS): JSONObject {
        val salt = ByteArray(16).also { random.nextBytes(it) }
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val key = stretch(passphrase, salt, rounds)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        c.updateAAD(aad)
        val blob = c.doFinal(plain)
        key.fill(0)
        val b64 = Base64.getEncoder()
        return JSONObject().put("rounds", rounds)
            .put("salt", b64.encodeToString(salt)).put("iv", b64.encodeToString(iv)).put("blob", b64.encodeToString(blob))
    }

    /** What [seal] sealed, or null for a wrong passphrase or anything that isn't one of its seals. */
    fun open(sealed: JSONObject, passphrase: CharArray, aad: ByteArray): ByteArray? {
        val b64 = Base64.getDecoder()
        val rounds = sealed.optInt("rounds", 0)
        // A file from elsewhere names its own rounds: refuse numbers that are no stretching at all, or would never finish.
        if (rounds !in 1..MAX_ROUNDS) return null
        val (salt, iv, blob) = try {
            Triple(b64.decode(sealed.optString("salt")), b64.decode(sealed.optString("iv")), b64.decode(sealed.optString("blob")))
        } catch (_: IllegalArgumentException) { return null }
        if (salt.isEmpty() || iv.size != 12 || blob.size < 16) return null
        val key = stretch(passphrase, salt, rounds)
        return try {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            c.updateAAD(aad)
            c.doFinal(blob)
        } catch (_: AEADBadTagException) {
            null
        } finally {
            key.fill(0)
        }
    }

    /**
     * The most rounds a file may name: eight times what eusafe writes. (It was 20 000 000: a file made to waste
     * time kept a core busy for five seconds and more before it was refused. 2026-12-14, found by the soak.)
     */
    const val MAX_ROUNDS = 5_000_000

    private fun stretch(passphrase: CharArray, salt: ByteArray, rounds: Int): ByteArray {
        val spec = PBEKeySpec(passphrase, salt, rounds, 256)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded } finally { spec.clearPassword() }
    }

    private fun aad(deviceId: String) = "eulock-device $deviceId".toByteArray(Charsets.UTF_8)
}

/**
 * Wrong PINs or passphrases in a row, and the wait they earn. A PIN is short:
 * what keeps it from being tried through is the slow stretching of every try
 * ([PassphraseWrap]) and, on the device, this wait — none for the first
 * [FREE] slips, then 30 s, doubling to 15 minutes. The 24 words are never
 * made to wait: they are the way back in, and can't be guessed.
 */
object Tries {
    const val FREE = 5
    fun waitMs(fails: Int): Long = if (fails < FREE) 0 else minOf(30_000L shl minOf(fails - FREE, 5), 900_000L)
}
