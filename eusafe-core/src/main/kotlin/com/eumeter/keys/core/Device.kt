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
 *  - [breachOn]: the known-breach check is switched on ON THIS DEVICE (off by
 *    default; [Breach], docs/EUSAFE.md §14.9): this device may hand five
 *    characters of each password's hash to the family app that asks the service.
 *  - [breachRunAt]: when a run of that check last began here (ms; 0: never),
 *    so a quiet run starts no more than once in [Breach.QUIET_GAP_MS].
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
    val breachOn: Boolean = false,
    val breachRunAt: Long = 0,
    /**
     * The person took the PIN or passphrase away on purpose and opens with the 24 words (2026-12-21): only then is no
     * way in asked for after the words. Anything else with no way in (a set-up left half-way) is asked every time.
     */
    val wordsByChoice: Boolean = false,
) {
    fun toJson(): String = JSONObject()
        .put("deviceId", deviceId).put("keyId", keyId)
        .put("folderRef", folderRef).put("folderLabel", folderLabel)
        .put("quick", quick ?: JSONObject.NULL).put("lockMinutes", lockMinutes)
        .put("quickOffered", quickOffered).put("clipTold", clipTold)
        .put("clipSeconds", clipSeconds).put("recent", org.json.JSONArray(recent))
        .put("pin", pin ?: JSONObject.NULL).put("wordsKept", wordsKept).put("fails", fails).put("fillAsked", fillAsked)
        .put("healthOldYears", healthOldYears)
        .put("breachOn", breachOn).put("breachRunAt", breachRunAt)
        .put("wordsByChoice", wordsByChoice)
        .toString(2) + "\n"

    companion object {
        fun parse(text: String?): DeviceRecord? = runCatching {
            val o = JSONObject(text ?: return null)
            DeviceRecord(
                o.getString("deviceId"), o.getString("keyId"),
                o.optString("folderRef"), o.optString("folderLabel"),
                // (one of the times the page offers, whatever the file says: a record is a plain file, and "a million
                // minutes" meant never; 2026-12-25)
                o.optJSONObject("quick"), o.optInt("lockMinutes", 5).takeIf { it in LOCK_CHOICES } ?: 5,
                // An older record with quick unlock on was offered it, by definition.
                o.optBoolean("quickOffered", o.optJSONObject("quick") != null), o.optBoolean("clipTold", false),
                o.optInt("clipSeconds", DEFAULT_CLIP_SECONDS).takeIf { it in CLIP_CHOICES } ?: DEFAULT_CLIP_SECONDS,
                o.optJSONArray("recent")?.let { a -> List(a.length()) { a.optString(it) }.filter { it.isNotEmpty() }.take(RECENT_KEPT) }.orEmpty(),
                o.optJSONObject("pin"),
                // A record from before the words could wait: they were written down at set-up, by definition.
                o.optBoolean("wordsKept", true), o.optInt("fails", 0).coerceAtLeast(0), o.optBoolean("fillAsked", false),
                o.optInt("healthOldYears", 0).takeIf { it in Health.OLD_CHOICES } ?: 0,
                // (only the JSON word true switches it on: a record that says anything else has it off)
                o.opt("breachOn") == true, o.optLong("breachRunAt", 0).coerceAtLeast(0),
                o.opt("wordsByChoice") == true,
            )
        }.getOrNull()

        /** The times offered for "lock after", in minutes. There is no "never". */
        val LOCK_CHOICES = listOf(1, 5, 10, 15, 30, 60)
        const val DEFAULT_CLIP_SECONDS = 45
        /** The clearing times offered. There is no "never": a password left on the clipboard is the worse mistake. */
        val CLIP_CHOICES = listOf(20, 45, 120)
        const val RECENT_KEPT = 40

        fun newDeviceId(random: SecureRandom = SecureRandom()): String =
            ByteArray(8).also { random.nextBytes(it) }.toHex()
    }
}

/**
 * A typed secret's seal (docs/EUSAFE_FORMAT.md §8, §9): the desktop's passphrase
 * for this computer, the phone's PIN or passphrase, a sealed export's
 * passphrase. The secret is stretched into a key, and the key seals:
 *
 *   key  = Argon2id (RFC 9106, version 0x13)(secret as UTF-8, salt[16], m KiB, t passes, p lanes, 32 bytes)
 *   blob = AES-256-GCM(key, iv[12], aad, what is kept)
 *
 * The seal names its own stretching ("kdf":"argon2id","m","t","p"), so the cost
 * can be raised later and every older seal still opens; a wrap stretched by
 * less than is written now is made again at the next right try ([stale]).
 * Until 2026-12-15 the stretching was PBKDF2-HMAC-SHA256 with "rounds" (600 000)
 * and no "kdf": those are still READ, by the platform's own PBKDF2, and never
 * written. Anything else a seal says of its stretching (another name, a cost
 * outside [Cost.readable], both kinds at once, a number that is not a whole
 * number) is refused before any work is done.
 *
 * Argon2id is Bouncy Castle's (org.bouncycastle.crypto.generators), held to the
 * RFC's test vector and to OpenSSL's answers in Argon2Test. It is the one piece
 * of eusafe's cryptography that is not the platform's own: neither the JDK nor
 * Android has it.
 *
 * Forgetting the passphrase loses nothing: the recovery phrase still opens
 * the vault and can set a new one.
 */
object PassphraseWrap {
    /** A device's wrap as written now. */
    const val TYPE = "passphrase-argon2id"
    /** A device's wrap as written until 2026-12-15: read, never written. */
    const val TYPE_PBKDF2 = "passphrase-pbkdf2"
    const val KDF_ARGON2ID = "argon2id"

    /**
     * What one try costs: [memoryKiB] of memory filled [passes] times, in [lanes] lanes.
     *
     * [WRITTEN] is what eusafe writes: 64 MiB, 3 passes, 1 lane (RFC 9106's second recommendation for memory and
     * passes; above OWASP's floor of 19 MiB × 2). One lane, because this implementation runs lanes one after
     * another: more lanes would cost the same here and buy nothing. Measured 2026-12-15: 0.18 s a try on one core
     * of the laptop this was written on (docs/EUSAFE.md §14.5 has the figures and the reasoning for a phone).
     */
    data class Cost(val memoryKiB: Int, val passes: Int, val lanes: Int) {
        /**
         * True for a cost this eusafe will work at. A file names its own cost, so a file made to waste a machine
         * must be refused before any of it is spent: no more than [MAX_MEMORY_KIB] of memory (twice what is
         * written: a desktop eusafe runs in 384 MB, a phone app in less), and no more than [MAX_WORK] KiB-passes
         * in all (eight times what is written, as PBKDF2's [MAX_ROUNDS] is: under two seconds on the laptop).
         * The lower bounds are Argon2's own (at least 8 KiB a lane, one pass). A weak cost is read: a seal that
         * opens was made by someone who knew the secret, and [stale] has it made again.
         */
        fun readable(): Boolean = lanes in 1..MAX_LANES && passes in 1..MAX_PASSES &&
            memoryKiB in 8 * lanes..MAX_MEMORY_KIB && memoryKiB.toLong() * passes <= MAX_WORK

        /** True when this costs less, in memory or in passes, than [other]. */
        fun weakerThan(other: Cost): Boolean = memoryKiB < other.memoryKiB || passes < other.passes

        companion object {
            val WRITTEN = Cost(memoryKiB = 65_536, passes = 3, lanes = 1)
        }
    }

    const val MAX_MEMORY_KIB = 131_072
    const val MAX_PASSES = 64
    const val MAX_LANES = 16
    /** Memory × passes, in KiB-passes: eight times [Cost.WRITTEN]'s 196 608. */
    const val MAX_WORK = 1_572_864L
    /** The salt a reader takes: Argon2 wants 8 bytes at least; eusafe writes 16. */
    private val SALT_BYTES = 8..64

    fun wrap(entropy: ByteArray, passphrase: CharArray, deviceId: String, random: SecureRandom = SecureRandom(), cost: Cost = Cost.WRITTEN): JSONObject =
        seal(entropy, passphrase, aad(deviceId), random, cost).put("type", TYPE)

    /** The phrase's bytes, or null for a wrong passphrase (or a wrap that is not one of ours). */
    fun unwrap(quick: JSONObject, passphrase: CharArray, deviceId: String): ByteArray? {
        // the wrap's type and its stretching must say the same thing
        when (quick.opt("type")) {
            TYPE -> if (!quick.has("kdf")) return null
            TYPE_PBKDF2 -> if (quick.has("kdf")) return null
            else -> return null
        }
        return open(quick, passphrase, aad(deviceId))?.let { e -> if (e.size == Phrase.ENTROPY_BYTES) e else { e.fill(0); null } }
    }

    /**
     * True for a device's wrap that was stretched by less than is written now: PBKDF2, or Argon2id at a lower
     * cost. Such a wrap still opens; whoever holds the secret at that moment ([LockModel]'s typed try) makes it
     * again. False for anything that is not a wrap of ours.
     */
    fun stale(wrap: JSONObject): Boolean = when (wrap.opt("type")) {
        TYPE_PBKDF2 -> true
        TYPE -> costOf(wrap)?.weakerThan(Cost.WRITTEN) ?: false
        else -> false
    }

    /**
     * The sealing itself, for anything a typed passphrase guards — a device's
     * wrap above, and an encrypted export ([Export]): the same stretching and
     * the same cipher, told apart by [aad], so one can never be opened as the
     * other. Returns {"kdf","m","t","p","salt","iv","blob"}.
     */
    fun seal(plain: ByteArray, passphrase: CharArray, aad: ByteArray, random: SecureRandom = SecureRandom(), cost: Cost = Cost.WRITTEN): JSONObject {
        require(cost.readable()) { "a cost eusafe itself would refuse to read: $cost" }
        val salt = ByteArray(16).also { random.nextBytes(it) }
        val key = argon2id(passphrase, salt, cost)
        return sealWith(key, salt, plain, aad, random)
            .put("kdf", KDF_ARGON2ID).put("m", cost.memoryKiB).put("t", cost.passes).put("p", cost.lanes)
    }

    /**
     * A seal as it was written until 2026-12-15 (PBKDF2, {"rounds","salt","iv","blob"}). Nothing writes this any
     * more: it is here so the tests can make the old files that must still open.
     */
    internal fun sealPbkdf2(plain: ByteArray, passphrase: CharArray, aad: ByteArray, random: SecureRandom = SecureRandom(), rounds: Int = PBKDF2_ROUNDS): JSONObject {
        val salt = ByteArray(16).also { random.nextBytes(it) }
        return sealWith(pbkdf2(passphrase, salt, rounds), salt, plain, aad, random).put("rounds", rounds)
    }

    /** [key] is wiped here. */
    private fun sealWith(key: ByteArray, salt: ByteArray, plain: ByteArray, aad: ByteArray, random: SecureRandom): JSONObject {
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val blob = try {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            c.updateAAD(aad)
            c.doFinal(plain)
        } finally { key.fill(0) }
        val b64 = Base64.getEncoder()
        return JSONObject().put("salt", b64.encodeToString(salt)).put("iv", b64.encodeToString(iv)).put("blob", b64.encodeToString(blob))
    }

    /** How a seal says it was stretched, once that is something this eusafe will do. */
    private sealed interface Stretching {
        class Argon2id(val cost: Cost) : Stretching
        class Pbkdf2(val rounds: Int) : Stretching
    }

    /** A whole number as JSON wrote it; null for text, a fraction, a number too large, or nothing. */
    private fun whole(o: JSONObject, key: String): Int? = when (val v = o.opt(key)) {
        is Int -> v
        is Long -> v.takeIf { it in Int.MIN_VALUE..Int.MAX_VALUE }?.toInt()
        else -> null
    }

    private fun costOf(sealed: JSONObject): Cost? {
        if (sealed.opt("kdf") != KDF_ARGON2ID) return null
        return Cost(whole(sealed, "m") ?: return null, whole(sealed, "t") ?: return null, whole(sealed, "p") ?: return null)
    }

    /**
     * FAIL CLOSED. A seal names exactly one stretching: "kdf":"argon2id" with m, t and p inside the bounds and no
     * "rounds"; or no "kdf", no m/t/p, and "rounds" (the old PBKDF2). Null for everything else.
     */
    private fun stretchingOf(sealed: JSONObject): Stretching? {
        if (sealed.has("kdf")) {
            if (sealed.has("rounds")) return null
            return costOf(sealed)?.takeIf { it.readable() }?.let { Stretching.Argon2id(it) }
        }
        if (sealed.has("m") || sealed.has("t") || sealed.has("p")) return null
        // A file from elsewhere names its own rounds: refuse numbers that are no stretching at all, or would never finish.
        return whole(sealed, "rounds")?.takeIf { it in 1..MAX_ROUNDS }?.let { Stretching.Pbkdf2(it) }
    }

    /** True when [sealed] names a stretching this eusafe reads ([open] is null without it, whatever the passphrase). */
    fun readable(sealed: JSONObject): Boolean = stretchingOf(sealed) != null
    /** True when [sealed] names the stretching of before 2026-12-15. */
    fun isPbkdf2(sealed: JSONObject): Boolean = stretchingOf(sealed) is Stretching.Pbkdf2

    /** What [seal] sealed, or null for a wrong passphrase or anything that isn't one of its seals. */
    fun open(sealed: JSONObject, passphrase: CharArray, aad: ByteArray): ByteArray? {
        val stretching = stretchingOf(sealed) ?: return null
        val b64 = Base64.getDecoder()
        val (salt, iv, blob) = try {
            Triple(b64.decode(sealed.opt("salt") as? String ?: return null), b64.decode(sealed.opt("iv") as? String ?: return null),
                b64.decode(sealed.opt("blob") as? String ?: return null))
        } catch (_: IllegalArgumentException) { return null }
        if (salt.isEmpty() || iv.size != 12 || blob.size < 16) return null
        val key = when (stretching) {
            is Stretching.Argon2id -> { if (salt.size !in SALT_BYTES) return null; argon2id(passphrase, salt, stretching.cost) }
            is Stretching.Pbkdf2 -> pbkdf2(passphrase, salt, stretching.rounds)
        }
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

    /** What PBKDF2 was written with. */
    const val PBKDF2_ROUNDS = 600_000

    /**
     * The most rounds a PBKDF2 file may name: eight times what eusafe wrote. (It was 20 000 000: a file made to waste
     * time kept a core busy for five seconds and more before it was refused. 2026-12-14, found by the soak.)
     */
    const val MAX_ROUNDS = 5_000_000

    private fun pbkdf2(passphrase: CharArray, salt: ByteArray, rounds: Int): ByteArray {
        val spec = PBEKeySpec(passphrase, salt, rounds, 256)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded } finally { spec.clearPassword() }
    }

    /**
     * Argon2id, version 0x13, no secret key and no associated data, 32 bytes out. The secret goes in as UTF-8,
     * as PBKDF2 took it (a char that is half of a pair, which UTF-8 cannot say, goes in as "?": the same every time).
     *
     * A machine that cannot find the memory says so ([NoMemory]); that is never told as a wrong passphrase, and
     * never counted as a wrong try.
     */
    internal fun argon2id(secret: CharArray, salt: ByteArray, cost: Cost, length: Int = 32): ByteArray {
        val buf = Charsets.UTF_8.encode(java.nio.CharBuffer.wrap(secret))
        val bytes = ByteArray(buf.remaining()).also { buf.get(it) }
        if (buf.hasArray()) buf.array().fill(0)
        return try { argon2id(bytes, salt, cost, length) } finally { bytes.fill(0) }
    }

    internal fun argon2id(secret: ByteArray, salt: ByteArray, cost: Cost, length: Int = 32): ByteArray {
        val params = org.bouncycastle.crypto.params.Argon2Parameters.Builder(org.bouncycastle.crypto.params.Argon2Parameters.ARGON2_id)
            .withVersion(org.bouncycastle.crypto.params.Argon2Parameters.ARGON2_VERSION_13)
            .withMemoryAsKB(cost.memoryKiB).withIterations(cost.passes).withParallelism(cost.lanes)
            .withSalt(salt).build()
        val out = ByteArray(length)
        try {
            org.bouncycastle.crypto.generators.Argon2BytesGenerator().apply { init(params) }.generateBytes(secret, out)
        } catch (_: OutOfMemoryError) {
            throw NoMemory(cost)
        }
        return out
    }

    /** There was not the memory to stretch a secret at [cost]. Nothing was tried; nothing is wrong with the secret. */
    class NoMemory(cost: Cost) : IllegalStateException("not enough free memory to check it (${cost.memoryKiB / 1024} MB are needed); close something and try again")

    private fun aad(deviceId: String) = "eulock-device $deviceId".toByteArray(Charsets.UTF_8)
}

/**
 * Wrong PINs or passphrases in a row, and the wait they earn. A PIN is short:
 * what keeps it from being tried through on the device is this wait, and on
 * the phone that the wrap is sealed again by a key the phone keeps; the slow
 * stretching of every try ([PassphraseWrap]) cannot make six digits strong
 * against someone who can run the tries themselves (docs/EUSAFE.md §14.5).
 * The wait: none for the first [FREE] slips, then 30 s, doubling to 15 minutes. The 24 words are never
 * made to wait: they are the way back in, and can't be guessed.
 */
object Tries {
    const val FREE = 5
    fun waitMs(fails: Int): Long = if (fails < FREE) 0 else minOf(30_000L shl minOf(fails - FREE, 5), 900_000L)
}
