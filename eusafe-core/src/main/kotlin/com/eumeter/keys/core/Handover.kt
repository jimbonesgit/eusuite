package com.eumeter.keys.core

import org.bouncycastle.math.ec.rfc7748.X25519
import org.json.JSONObject
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * THE VAULT'S WAY IN, HANDED FROM A DEVICE THAT HAS IT TO ONE THAT DOES NOT (docs/EUSAFE.md §14.24, from
 * docs/EUSAFE_HANDOVER.md way C; Jim, 2026-12-21). The new device gets the 32 bytes the 24 words stand for without
 * anyone typing the words. Both ends as plain JVM: nothing here touches a disk or a network.
 *
 * Two small files carry it, each written whole by one side only ([NEW] by the new device, [HAVE] by the one that
 * has the vault), in a folder eusync takes between the devices. Whoever holds that storage reads and may change
 * every message; nothing in them is secret but what is sealed.
 *
 *   1. new  → ask     its id, and a COMMITMENT: sha256 of its one-time public key and a random number
 *   2. have → key     its own one-time public key and random number
 *   3. new  → reveal  the public key and the number it committed to
 *      both now work out SIX FIGURES from everything said so far. The new device SHOWS them; the person TYPES them
 *      into the device that has the vault, which shows none of its own (so they cannot be typed from itself).
 *   4. have → sealed  only if the typed figures are its own: the 32 bytes under AES-256-GCM, the key from
 *      X25519(have, new) through HKDF-SHA256 salted with the whole conversation. One try; a wrong figure ends it.
 *
 * WHY IT HOLDS. Someone in the middle must talk to each side with keys of their own, so each side works out
 * different figures. To make them equal they would have to choose their key after seeing the other side's number;
 * the new device's commitment (sent before the answer exists) and the answer's number (made after the commitment
 * arrived) leave them one blind try in a million FOR EACH ASK THAT IS ANSWERED, at a moment the person chose.
 * So the device that has the vault answers at most [MAX_ASKS] asks in one hand-over the person started, and a
 * further ask ends it: at worst [MAX_ASKS] in a million for that hand-over. (Until 2026-12-25 it answered every
 * newer ask, one every two seconds for ten minutes: someone in the middle who had seen the new device's figures
 * could ask again and again, reveal only for the ask whose figures were the same, and so had about three hundred
 * tries, 3 in 10 000, where this header said one in a million. Nothing here can count the asks, an ask binding
 * nothing to a session: whoever answers must, as [com.eumeter.keys.ui.LockModel.giveToOtherDevice] does.)
 *
 * WHY THE FIGURES ARE TYPED INTO THE DEVICE THAT HAS THE VAULT (the proposal said the other way round). That
 * device is the one that gives the secret away, so it is the one that must be sure. Typed into the new device,
 * the new device would have to tell the other "they matched", and a device in the middle can say that as well as
 * the real one can.
 */
object Handover {
    const val DIR = "handover"
    const val NEW = "new.json"
    const val HAVE = "have.json"

    /** The whole of it, from the ask. */
    const val SESSION_MS = 10 * 60_000L
    /** From the figures being on screen to their being typed. */
    const val FIGURES_MS = 2 * 60_000L
    /** An ask older than this by the reader's clock was left behind by something that ended; it is not answered. */
    const val STALE_MS = 15 * 60_000L
    /**
     * How many asks one hand-over answers: the first, and the person starting again on the new device twice. Each
     * answer is one blind try in a million for someone in the middle; the ask after these ends the hand-over.
     */
    const val MAX_ASKS = 3
    /** No message is longer; a longer file is not read. */
    const val MAX_FILE = 4096

    private const val L_COMMIT = "eusafe-handover commit v1"
    private const val L_SAID = "eusafe-handover said v1"
    private const val L_FIGURES = "eusafe-handover figures v1"
    private const val L_SEAL = "eusafe-handover seal v1"

    private fun sha256(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b)
    private fun b64(b: ByteArray): String = Base64.getEncoder().encodeToString(b)
    private fun unb64(s: String, size: Int): ByteArray? = runCatching { Base64.getDecoder().decode(s) }.getOrNull()?.takeIf { it.size == size }
    private fun s(v: String) = v.toByteArray(Charsets.UTF_8)

    /** The label, then each part with its length: no two different lists give the same bytes. */
    private fun canon(label: String, vararg parts: ByteArray): ByteArray {
        val l = label.toByteArray(Charsets.US_ASCII)
        val buf = ByteBuffer.allocate(4 + l.size + parts.sumOf { 4 + it.size })
        buf.putInt(l.size).put(l)
        for (p in parts) buf.putInt(p.size).put(p)
        return buf.array()
    }

    private fun commitOf(id: String, pub: ByteArray, nonce: ByteArray) = sha256(canon(L_COMMIT, s(id), pub, nonce))
    /** Everything both sides said before the figures, in one hash. */
    private fun saidOf(id: String, commit: ByteArray, havePub: ByteArray, haveNonce: ByteArray, newPub: ByteArray, newNonce: ByteArray) =
        sha256(canon(L_SAID, s(id), commit, havePub, haveNonce, newPub, newNonce))
    private fun figuresOf(said: ByteArray): String {
        val h = sha256(canon(L_FIGURES, said))
        val n = ByteBuffer.wrap(h, 0, 8).long and Long.MAX_VALUE
        return "%06d".format(n % 1_000_000)
    }
    private fun sealKey(priv: ByteArray, pub: ByteArray, said: ByteArray): ByteArray? {
        val shared = ByteArray(32)
        // (false for a public key that gives the all-zero secret: one chosen to make the key known to everybody)
        if (!X25519.calculateAgreement(priv, 0, pub, 0, shared, 0)) return null
        return try { Hkdf.derive(shared, said, L_SEAL.toByteArray(Charsets.US_ASCII), 32) } finally { shared.fill(0) }
    }
    private fun gcm(mode: Int, key: ByteArray, iv: ByteArray, aad: ByteArray, data: ByteArray): ByteArray? = runCatching {
        Cipher.getInstance("AES/GCM/NoPadding").run { init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv)); updateAAD(aad); doFinal(data) }
    }.getOrNull()

    /** A message as it was read from a file: null for anything that is not one of ours (too long, not JSON, another version). */
    fun parse(text: String?): JSONObject? {
        if (text == null || text.length > MAX_FILE) return null
        val o = runCatching { JSONObject(text) }.getOrNull() ?: return null
        if (o.optInt("v") != 1) return null
        val id = o.optString("id")
        if (id.length != 32 || id.any { it !in "0123456789abcdef" }) return null
        return o
    }

    /** Six figures as they are shown: "482 913". */
    fun shown(figures: String): String = figures.take(3) + " " + figures.drop(3)
    /** What was typed, as six figures; null when it is not six figures (spaces and dashes do not count). */
    fun typed(text: String): String? = text.filter { it.isDigit() }.takeIf { it.length == 6 && text.all { c -> c.isDigit() || c == ' ' || c == '-' || c == '\u00a0' } }

    private fun message(t: String, id: String) = JSONObject().put("v", 1).put("t", t).put("id", id)
    /** What a side writes when it has stopped, for the other to stop too. [why]: "wrong", "late", "left", "other". */
    fun end(id: String, why: String): String = message("end", id).put("why", why).toString()

    // ── the new device ─────────────────────────────────────────────────────────

    /** The new device's side of one hand-over, in memory only. */
    class New internal constructor(val id: String, private val priv: ByteArray, private val pub: ByteArray, private val nonce: ByteArray, at: Long) {
        private val commit = commitOf(id, pub, nonce)
        private var said: ByteArray? = null
        private var havePub: ByteArray? = null
        /** The first thing it writes. */
        val ask: String = message("ask", id).put("commit", b64(commit)).put("at", at).toString()
        /** What it writes once the other side's key arrived ([keyArrived]). */
        val reveal: String get() = message("reveal", id).put("commit", b64(commit)).put("pub", b64(pub)).put("nonce", b64(nonce)).toString()

        /**
         * The other side's key: the six figures to show, or null when [m] is not that (another hand-over's, damaged).
         * Only the FIRST key counts: a second, different one for the same hand-over is somebody else's and is not taken.
         */
        fun keyArrived(m: JSONObject?): String? {
            if (m == null || m.optString("id") != id || m.optString("t") !in setOf("key", "sealed")) return null
            val p = unb64(m.optString("pub"), 32) ?: return null
            val n = unb64(m.optString("nonce"), 32) ?: return null
            havePub?.let { return if (it.contentEquals(p)) figuresOf(said!!) else null }
            havePub = p
            said = saidOf(id, commit, p, n, pub, nonce)
            return figuresOf(said!!)
        }

        /** The sealed secret: the 32 bytes, or null (not for this hand-over, not from the key the figures were made with, changed on the way). */
        fun sealedArrived(m: JSONObject?): ByteArray? {
            val hp = havePub ?: return null; val sd = said ?: return null
            if (m == null || m.optString("id") != id || m.optString("t") != "sealed") return null
            if (unb64(m.optString("pub"), 32)?.contentEquals(hp) != true) return null
            val iv = unb64(m.optString("iv"), 12) ?: return null
            val box = unb64(m.optString("box"), 32 + 16) ?: return null
            val key = sealKey(priv, hp, sd) ?: return null
            return try { gcm(Cipher.DECRYPT_MODE, key, iv, sd, box) } finally { key.fill(0) }
        }

        /** The other side stopped this hand-over: why, in its word; null when [m] says no such thing. */
        fun ended(m: JSONObject?): String? = m?.takeIf { it.optString("id") == id && it.optString("t") == "end" }?.optString("why")

        fun wipe() { priv.fill(0) }
    }

    fun begin(now: Long, random: SecureRandom = SecureRandom()): New {
        val priv = ByteArray(32).also { random.nextBytes(it) }
        val pub = ByteArray(32).also { X25519.scalarMultBase(priv, 0, it, 0) }
        val id = ByteArray(16).also { random.nextBytes(it) }.joinToString("") { "%02x".format(it) }
        return New(id, priv, pub, ByteArray(32).also { random.nextBytes(it) }, now)
    }

    // ── the device that has the vault ──────────────────────────────────────────

    /** Its side of one hand-over, in memory only. */
    class Have internal constructor(val id: String, private val commit: ByteArray, private val priv: ByteArray, private val pub: ByteArray, private val nonce: ByteArray) {
        private var said: ByteArray? = null
        private var newPub: ByteArray? = null
        private var tried = false
        /** What it writes first. */
        val key: String = message("key", id).put("pub", b64(pub)).put("nonce", b64(nonce)).toString()

        /** True once the new device has shown what it committed to: the figures can now be asked for. False: not that, or not what was committed. */
        fun revealArrived(m: JSONObject?): Boolean {
            if (said != null) return true
            if (m == null || m.optString("id") != id || m.optString("t") != "reveal") return false
            val p = unb64(m.optString("pub"), 32) ?: return false
            val n = unb64(m.optString("nonce"), 32) ?: return false
            if (!MessageDigest.isEqual(commitOf(id, p, n), commit)) return false
            newPub = p; said = saidOf(id, commit, pub, nonce, p, n)
            return true
        }

        /** A reveal for this hand-over that is NOT what was committed: somebody changed it on the way. */
        fun revealIsFalse(m: JSONObject?): Boolean = said == null && m != null && m.optString("id") == id && m.optString("t") == "reveal" && !revealArrived(m)

        /**
         * The figures the person typed, ONCE: the sealed message to write when they are right; null when they are
         * wrong, when this was tried before, or before the reveal. [entropy] is not kept and not wiped here.
         */
        fun seal(figures: String, entropy: ByteArray, random: SecureRandom = SecureRandom()): String? {
            val sd = said ?: return null; val np = newPub ?: return null
            if (tried) return null
            tried = true
            if (!MessageDigest.isEqual(figures.toByteArray(Charsets.US_ASCII), figuresOf(sd).toByteArray(Charsets.US_ASCII))) return null
            require(entropy.size == 32)
            val k = sealKey(priv, np, sd) ?: return null
            val iv = ByteArray(12).also { random.nextBytes(it) }
            val box = try { gcm(Cipher.ENCRYPT_MODE, k, iv, sd, entropy) } finally { k.fill(0) } ?: return null
            return message("sealed", id).put("pub", b64(pub)).put("nonce", b64(nonce)).put("iv", b64(iv)).put("box", b64(box)).toString()
        }

        val tryUsed: Boolean get() = tried
        fun wipe() { priv.fill(0) }
    }

    /**
     * An ask read from the folder: this device's side of it, or null when it is none, or one left behind (older or
     * newer than [STALE_MS] by this device's clock).
     */
    fun answer(m: JSONObject?, now: Long, random: SecureRandom = SecureRandom()): Have? {
        if (m == null || m.optString("t") != "ask") return null
        val commit = unb64(m.optString("commit"), 32) ?: return null
        if (kotlin.math.abs(now - m.optLong("at")) > STALE_MS) return null
        val priv = ByteArray(32).also { random.nextBytes(it) }
        val pub = ByteArray(32).also { X25519.scalarMultBase(priv, 0, it, 0) }
        return Have(m.getString("id"), commit, priv, pub, ByteArray(32).also { random.nextBytes(it) })
    }
}
