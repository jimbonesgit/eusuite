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
 *  - [folderRef]/[folderLabel]: where the synced eulock/ folder is (a SAF
 *    tree uri on the phone, a path on the desktop); empty = none chosen.
 *  - [quick]: the phrase's bytes wrapped for quick unlock (fingerprint/screen
 *    lock on the phone, a passphrase on the desktop); null = phrase only.
 */
data class DeviceRecord(
    val deviceId: String,
    val keyId: String,
    val folderRef: String = "",
    val folderLabel: String = "",
    val quick: JSONObject? = null,
    val lockMinutes: Int = 5,
) {
    fun toJson(): String = JSONObject()
        .put("deviceId", deviceId).put("keyId", keyId)
        .put("folderRef", folderRef).put("folderLabel", folderLabel)
        .put("quick", quick ?: JSONObject.NULL).put("lockMinutes", lockMinutes)
        .toString(2) + "\n"

    companion object {
        fun parse(text: String?): DeviceRecord? = runCatching {
            val o = JSONObject(text ?: return null)
            DeviceRecord(
                o.getString("deviceId"), o.getString("keyId"),
                o.optString("folderRef"), o.optString("folderLabel"),
                o.optJSONObject("quick"), o.optInt("lockMinutes", 5),
            )
        }.getOrNull()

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

    fun wrap(entropy: ByteArray, passphrase: CharArray, deviceId: String, random: SecureRandom = SecureRandom(), rounds: Int = ROUNDS): JSONObject {
        val salt = ByteArray(16).also { random.nextBytes(it) }
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val key = stretch(passphrase, salt, rounds)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        c.updateAAD(aad(deviceId))
        val blob = c.doFinal(entropy)
        key.fill(0)
        val b64 = Base64.getEncoder()
        return JSONObject().put("type", TYPE).put("rounds", rounds)
            .put("salt", b64.encodeToString(salt)).put("iv", b64.encodeToString(iv)).put("blob", b64.encodeToString(blob))
    }

    /** The phrase's bytes, or null for a wrong passphrase. */
    fun unwrap(quick: JSONObject, passphrase: CharArray, deviceId: String): ByteArray? {
        if (quick.optString("type") != TYPE) return null
        val b64 = Base64.getDecoder()
        val key = stretch(passphrase, b64.decode(quick.getString("salt")), quick.getInt("rounds"))
        return try {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, b64.decode(quick.getString("iv"))))
            c.updateAAD(aad(deviceId))
            c.doFinal(b64.decode(quick.getString("blob"))).takeIf { it.size == Phrase.ENTROPY_BYTES }
        } catch (_: AEADBadTagException) {
            null
        } finally {
            key.fill(0)
        }
    }

    private fun stretch(passphrase: CharArray, salt: ByteArray, rounds: Int): ByteArray {
        val spec = PBEKeySpec(passphrase, salt, rounds, 256)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded } finally { spec.clearPassword() }
    }

    private fun aad(deviceId: String) = "eulock-device $deviceId".toByteArray(Charsets.UTF_8)
}
