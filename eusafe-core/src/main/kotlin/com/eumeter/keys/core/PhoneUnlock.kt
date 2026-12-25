package com.eumeter.keys.core

import org.bouncycastle.math.ec.rfc7748.X25519
import org.bouncycastle.math.ec.rfc8032.Ed25519
import org.json.JSONObject
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.MGF1ParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource
import javax.crypto.spec.SecretKeySpec

/**
 * THE COMPUTER'S eusafe OPENED BY THE PHONE'S FINGERPRINT (docs/DEVICE_LINK.md §9, design v2, 2026-12-21). Both ends'
 * messages, signatures, wraps and the answer's crypto, as plain JVM; the phone's keystore stays in the phone app (it
 * hands in what its RSA key decrypted, after the fingerprint).
 *
 *  - The computer keeps its root (the 24 words' secret) wrapped under a random W per generation, W never kept there.
 *  - The phone keeps W only as RSA-OAEP ciphertext to a keystore key that needs the fingerprint for every use.
 *  - Enrolment: both ends prove they hold this vault (its share-ed25519 key, the same from the same words), each under
 *    a label of its own and bound to a challenge and both devices.
 *  - Every ask is signed by the computer's own ask key Kc (made at enrolment, its public half pinned by the phone), and
 *    carries a number the person picks on the phone: only someone at that computer can answer.
 *  - The answer is sealed to the ask's one-time X25519 key: whoever carries it (eusync) reads nothing.
 *  - A new W after every unlock, retired by use (a good unwrap of g+1), never by an acknowledgement.
 *
 * Nothing here touches a disk or a network, and so nothing here counts: no app calls this yet (2026-12-25). The app
 * that does must keep its count of wrong picks and of asks on its disk, and write it BEFORE a pick or an ask is
 * judged, refusing in words when the write did not land (docs/EUSAFE.md §14.48, 2: a count written after judging is
 * no count on a full disk).
 */
object PhoneUnlock {
    const val L_COMPUTER = "eusafe-phone-unlock computer v1"
    const val L_PHONE = "eusafe-phone-unlock phone v1"
    const val L_W = "eusafe-phone-unlock w v1"
    const val L_ASK = "eusafe-phone-unlock ask v1"
    const val L_ANSWER = "eusafe-phone-unlock answer v1"
    const val L_WRAP = "eusafe-phone-unlock wrap v1"
    const val L_NO = "eusafe-phone-unlock no v1"

    /** How long an enrolment's challenge and an ask stand. */
    const val ENROL_MS = 2 * 60_000L
    const val ASK_MS = 120_000L

    /** OAEP as the phone's keystore can do it on every Android eusafe runs on: SHA-256, MGF1 with SHA-1, no label. */
    val OAEP: OAEPParameterSpec = OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA1, PSource.PSpecified.DEFAULT)
    const val OAEP_TRANSFORM = "RSA/ECB/OAEPPadding"

    private val rnd = SecureRandom()
    fun random(n: Int) = ByteArray(n).also { rnd.nextBytes(it) }
    fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    fun unhex(s: String): ByteArray? = runCatching { require(s.length % 2 == 0); ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() } }.getOrNull()
    fun b64(b: ByteArray): String = Base64.getEncoder().encodeToString(b)
    fun unb64(s: String?): ByteArray? = s?.let { runCatching { Base64.getDecoder().decode(it) }.getOrNull() }

    /** What is signed or bound: the label, then each part with its length (no two different lists give the same bytes). */
    fun canon(label: String, vararg parts: ByteArray): ByteArray {
        val l = label.toByteArray(Charsets.US_ASCII)
        val buf = ByteBuffer.allocate(4 + l.size + parts.sumOf { 4 + it.size })
        buf.putInt(l.size).put(l)
        for (p in parts) buf.putInt(p.size).put(p)
        return buf.array()
    }
    private fun s(v: String) = v.toByteArray(Charsets.UTF_8)
    private fun i(v: Long) = ByteBuffer.allocate(8).putLong(v).array()
    private fun sha256(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b)
    private fun gsBytes(gs: List<Long>): ByteArray = ByteBuffer.allocate(8 * gs.size).apply { gs.forEach { putLong(it) } }.array()

    private fun gcm(mode: Int, key: ByteArray, iv: ByteArray, aad: ByteArray, data: ByteArray): ByteArray? = runCatching {
        Cipher.getInstance("AES/GCM/NoPadding").run { init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv)); updateAAD(aad); doFinal(data) }
    }.getOrNull()

    fun edPublic(seed: ByteArray) = ByteArray(32).also { Ed25519.generatePublicKey(seed, 0, it, 0) }
    fun edSign(seed: ByteArray, m: ByteArray) = ByteArray(64).also { Ed25519.sign(seed, 0, m, 0, m.size, it, 0) }
    fun edVerify(pub: ByteArray?, m: ByteArray, sig: ByteArray?): Boolean =
        pub != null && sig != null && pub.size == 32 && sig.size == 64 && runCatching { Ed25519.verify(sig, 0, pub, 0, m, 0, m.size) }.getOrDefault(false)
    private fun xPublic(priv: ByteArray) = ByteArray(32).also { X25519.scalarMultBase(priv, 0, it, 0) }
    private fun xAgree(priv: ByteArray, pub: ByteArray): ByteArray? {
        if (pub.size != 32) return null
        val out = ByteArray(32)
        return if (X25519.calculateAgreement(priv, 0, pub, 0, out, 0)) out else null
    }

    fun rsaPublic(spki: ByteArray): PublicKey? = runCatching { KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(spki)) }.getOrNull()

    // ── the computer ───────────────────────────────────────────────────────────

    /**
     * One pairing as the computer keeps it (in its own device record, never synced). [kcSeed]: its ask key's private
     * half. [wraps]: generation → the root wrapped under that generation's W; at most two.
     */
    data class ComputerSide(
        val id: String, val computerId: String, val keyId: String, val name: String, val kcSeed: ByteArray, val phoneSpki: ByteArray,
        val phoneId: String, val peer: String, val wraps: Map<Long, String> = emptyMap(), val highest: Long = 0, val forgotten: List<String> = emptyList(),
    ) {
        val newest: Long get() = wraps.keys.maxOrNull() ?: 0
        fun toJson(): JSONObject = JSONObject().put("id", id).put("computer", computerId).put("keyId", keyId).put("name", name)
            .put("kc", b64(kcSeed)).put("spki", b64(phoneSpki)).put("phone", phoneId).put("peer", peer).put("highest", highest)
            .put("wraps", JSONObject().apply { for ((g, w) in wraps) put(g.toString(), w) })
        companion object {
            fun parse(o: JSONObject?): ComputerSide? = runCatching {
                o ?: return null
                val w = o.optJSONObject("wraps") ?: JSONObject()
                ComputerSide(o.getString("id"), o.getString("computer"), o.getString("keyId"), o.optString("name"), unb64(o.getString("kc"))!!,
                    unb64(o.getString("spki"))!!, o.optString("phone"), o.optString("peer"),
                    w.keys().asSequence().associate { it.toLong() to w.getString(it) }, o.optLong("highest"))
            }.getOrNull()
        }
    }

    /** An enrolment begun on the computer, waiting for the phone's key (in memory only). */
    class EnrolPending(val id: String, val challenge: ByteArray, val computerId: String, val keyId: String, val name: String, val kcSeed: ByteArray,
                       val peer: String, val until: Long, val message: JSONObject)

    /** The computer, its vault open: asks the phone to enrol. Signed with the vault's share key. */
    fun enrolAsk(share: ShareIdentity, computerId: String, keyId: String, name: String, peer: String, now: Long): EnrolPending {
        val id = hex(random(16)); val challenge = random(32); val kc = random(32); val until = now + ENROL_MS
        val kcPub = edPublic(kc)
        val sig = share.sign(canon(L_COMPUTER, s(id), challenge, s(computerId), s(keyId), s(name), kcPub, s(peer), i(until)))
        val m = JSONObject().put("t", "enrol-ask").put("id", id).put("challenge", b64(challenge)).put("computer", computerId).put("keyId", keyId)
            .put("name", name).put("kc", b64(kcPub)).put("peer", peer).put("until", until).put("sig", b64(sig))
        return EnrolPending(id, challenge, computerId, keyId, name, kc, peer, until, m)
    }

    /**
     * The phone's key, checked against the vault's own share key ([sharePub], the same on both): the pairing it makes,
     * with no generation yet. Null when anything doesn't hold (and [refused]: an RSA key forgotten before).
     */
    fun enrolKeyArrived(p: EnrolPending, m: JSONObject, sharePub: ByteArray, now: Long, refused: Collection<String> = emptyList()): ComputerSide? {
        if (m.optString("t") != "enrol-key" || m.optString("id") != p.id || now > p.until) return null
        val spki = unb64(m.optString("spki")) ?: return null
        val phoneId = m.optString("phone").takeIf { it.isNotBlank() } ?: return null
        if (hex(sha256(spki)) in refused) return null
        val ok = edVerify(sharePub, canon(L_PHONE, s(p.id), p.challenge, s(p.computerId), s(p.keyId), spki, s(phoneId), s(p.peer)), unb64(m.optString("sig")))
        if (!ok || rsaPublic(spki) == null) return null
        return ComputerSide(p.id, p.computerId, p.keyId, p.name, p.kcSeed, spki, phoneId, p.peer)
    }

    /**
     * A new generation: a fresh W wraps [root]; the wrap is kept (at most two: the newest accepted and this one) and W
     * goes to the phone sealed to its keystore key, signed by Kc. W itself is wiped here.
     */
    fun newGeneration(c: ComputerSide, root: ByteArray): Pair<ComputerSide, JSONObject> {
        val g = maxOf(c.newest, c.highest) + 1
        val w = random(32)
        try {
            val key = Hkdf.derive(w, s(c.id), s(L_WRAP), 32)
            val iv = random(12)
            val ct = gcm(Cipher.ENCRYPT_MODE, key, iv, canon(L_WRAP, s(c.id), s(c.computerId), s(c.keyId), i(g)), root)!!
            key.fill(0)
            val plain = w + i(g) + s(c.id) + s(c.keyId)
            val oaep = Cipher.getInstance(OAEP_TRANSFORM).run { init(Cipher.ENCRYPT_MODE, rsaPublic(c.phoneSpki), OAEP); doFinal(plain) }
            plain.fill(0)
            val sig = edSign(c.kcSeed, canon(L_W, s(c.id), i(g), oaep))
            // keep the highest accepted generation's wrap and this one; a pending one before it is replaced
            val kept = c.wraps.filterKeys { it == c.highest } + (g to b64(iv + ct))
            return c.copy(wraps = kept) to JSONObject().put("t", "w").put("id", c.id).put("g", g).put("w", b64(oaep)).put("sig", b64(sig))
        } finally { w.fill(0) }
    }

    /** An ask waiting on the computer (in memory only: its one-time key never touches a disk). */
    class AskPending(val id: String, val nonce: ByteArray, val ephPriv: ByteArray, val ephPub: ByteArray, val gs: List<Long>, val number: Int, val until: Long,
                     val signed: ByteArray, val message: JSONObject) {
        fun wipe() { ephPriv.fill(0) }
    }

    /** An ask, after the person clicked: signed by Kc, with the number the locked page shows. */
    fun ask(c: ComputerSide, now: Long): AskPending {
        val id = hex(random(16)); val nonce = random(32)
        val priv = random(32); val pub = xPublic(priv)
        // every generation it still accepts (2026-12-21: naming only the newest locked out a phone whose newest W was lost)
        val gs = c.wraps.keys.filter { it >= c.highest }.sorted()
        val number = 10 + rnd.nextInt(90)
        val until = now + ASK_MS
        val signed = canon(L_ASK, s(c.id), s(id), nonce, pub, gsBytes(gs), i(number.toLong()), i(until))
        val sig = edSign(c.kcSeed, signed)
        val m = JSONObject().put("t", "ask").put("id", c.id).put("ask", id).put("nonce", b64(nonce)).put("eph", b64(pub))
            .put("gs", org.json.JSONArray(gs)).put("number", number).put("until", until).put("sig", b64(sig))
        return AskPending(id, nonce, priv, pub, gs, number, until, signed, m)
    }

    sealed interface Opened {
        /** The root, and the pairing with generation [usedG] proved (older ones retired). The caller wipes [root]. */
        class Root(val root: ByteArray, val pairing: ComputerSide, val usedG: Long) : Opened
        data class Refused(val why: String) : Opened
        data object Nothing : Opened
    }

    /** The phone's answer to the waiting ask. Accepted once; [a]'s one-time key is wiped whatever happens. */
    fun answerArrived(c: ComputerSide, a: AskPending, m: JSONObject, now: Long): Opened {
        try {
            if (m.optString("id") != c.id || m.optString("ask") != a.id) return Opened.Nothing
            if (m.optString("t") == "no") return Opened.Refused(m.optString("why").take(40))
            if (m.optString("t") != "answer" || now > a.until) return Opened.Nothing
            val g = m.optLong("g", -1)
            if (g < c.highest || g !in c.wraps || g !in a.gs) return Opened.Nothing
            val phoneEph = unb64(m.optString("eph")) ?: return Opened.Nothing
            val ct = unb64(m.optString("ct")) ?: return Opened.Nothing
            if (ct.size < 12 + 16) return Opened.Nothing
            val shared = xAgree(a.ephPriv, phoneEph) ?: return Opened.Nothing
            val info = canon(L_ANSWER, sha256(a.signed), a.ephPub, phoneEph, i(g), s(c.id), s(c.keyId))
            val key = Hkdf.derive(shared, a.nonce, info, 32); shared.fill(0)
            val w = gcm(Cipher.DECRYPT_MODE, key, ct.copyOfRange(0, 12), info, ct.copyOfRange(12, ct.size)); key.fill(0)
            w ?: return Opened.Nothing
            try {
                if (w.size != 32) return Opened.Nothing
                val wrap = unb64(c.wraps[g]) ?: return Opened.Nothing
                val wk = Hkdf.derive(w, s(c.id), s(L_WRAP), 32)
                val root = gcm(Cipher.DECRYPT_MODE, wk, wrap.copyOfRange(0, 12), canon(L_WRAP, s(c.id), s(c.computerId), s(c.keyId), i(g)), wrap.copyOfRange(12, wrap.size))
                wk.fill(0)
                root ?: return Opened.Nothing
                if (VaultKeys.keyIdOf(root) != c.keyId) { root.fill(0); return Opened.Nothing }
                // proved by use: this generation is the accepted one, older ones go
                val proved = c.copy(highest = g, wraps = c.wraps.filterKeys { it >= g })
                return Opened.Root(root, proved, g)
            } finally { w.fill(0) }
        } finally { a.wipe() }
    }

    // ── the phone ────────────────────────────────────────────────────────────

    /** The pairing as the phone keeps it (in eusafe's own files). [ws]: generation → W sealed to its keystore key. */
    data class PhoneSide(val id: String, val computerId: String, val keyId: String, val name: String, val kcPub: ByteArray, val peer: String,
                         val alias: String, val at: Long, val ws: Map<Long, String> = emptyMap(), val pausedUntil: Long = 0, val off: Boolean = false) {
        fun toJson(): JSONObject = JSONObject().put("id", id).put("computer", computerId).put("keyId", keyId).put("name", name).put("kc", b64(kcPub))
            .put("peer", peer).put("alias", alias).put("at", at).put("pausedUntil", pausedUntil).put("off", off)
            .put("ws", JSONObject().apply { for ((g, w) in ws) put(g.toString(), w) })
        companion object {
            fun parse(o: JSONObject?): PhoneSide? = runCatching {
                o ?: return null
                val w = o.optJSONObject("ws") ?: JSONObject()
                PhoneSide(o.getString("id"), o.getString("computer"), o.getString("keyId"), o.optString("name"), unb64(o.getString("kc"))!!,
                    o.optString("peer"), o.getString("alias"), o.optLong("at"), w.keys().asSequence().associate { it.toLong() to w.getString(it) },
                    o.optLong("pausedUntil"), o.optBoolean("off"))
            }.getOrNull()
        }
    }

    /** An enrolment ask, checked on the phone against its own share key; null when it isn't this vault's or is stale. */
    class EnrolAsk(val id: String, val challenge: ByteArray, val computerId: String, val keyId: String, val name: String, val kcPub: ByteArray, val peer: String, val until: Long)

    fun checkEnrolAsk(m: JSONObject, sharePub: ByteArray, keyId: String, now: Long): EnrolAsk? {
        if (m.optString("t") != "enrol-ask" || m.optString("keyId") != keyId) return null
        val challenge = unb64(m.optString("challenge")) ?: return null
        val kc = unb64(m.optString("kc")) ?: return null
        val until = m.optLong("until")
        if (now > until || until > now + ENROL_MS + 60_000) return null
        val e = EnrolAsk(m.optString("id"), challenge, m.optString("computer"), m.optString("keyId"), m.optString("name").take(60), kc, m.optString("peer"), until)
        if (e.id.length != 32 || e.computerId.isBlank()) return null
        val ok = edVerify(sharePub, canon(L_COMPUTER, s(e.id), challenge, s(e.computerId), s(e.keyId), s(m.optString("name")), kc, s(e.peer), i(until)), unb64(m.optString("sig")))
        return if (ok) e else null
    }

    /** The phone's answer to an enrolment, its vault open: its keystore key's public half, signed with the share key. */
    fun enrolKey(e: EnrolAsk, share: ShareIdentity, spki: ByteArray, phoneId: String): JSONObject {
        val sig = share.sign(canon(L_PHONE, s(e.id), e.challenge, s(e.computerId), s(e.keyId), spki, s(phoneId), s(e.peer)))
        return JSONObject().put("t", "enrol-key").put("id", e.id).put("spki", b64(spki)).put("phone", phoneId).put("sig", b64(sig))
    }

    fun phoneSide(e: EnrolAsk, alias: String, now: Long) = PhoneSide(e.id, e.computerId, e.keyId, e.name, e.kcPub, e.peer, alias, now)

    /** A generation's W arriving (signed by Kc): kept as it came, the newest two. Null when not this pairing's or not signed. */
    fun wArrived(p: PhoneSide, m: JSONObject): PhoneSide? {
        if (m.optString("t") != "w" || m.optString("id") != p.id) return null
        val g = m.optLong("g", -1); val w = unb64(m.optString("w")) ?: return null
        if (g < 1 || !edVerify(p.kcPub, canon(L_W, s(p.id), i(g), w), unb64(m.optString("sig")))) return null
        val all = p.ws + (g to b64(w))
        return p.copy(ws = all.keys.sortedDescending().take(2).associateWith { all.getValue(it) })
    }

    /** An ask, checked BEFORE anything is shown: signed by Kc, this pairing's, in time, a generation the phone holds. */
    /** [g]: the newest generation the ask accepts that this phone holds. */
    class Ask(val id: String, val nonce: ByteArray, val eph: ByteArray, val g: Long, val number: Int, val until: Long, val signed: ByteArray)

    fun checkAsk(p: PhoneSide, m: JSONObject, now: Long): Ask? {
        if (m.optString("t") != "ask" || m.optString("id") != p.id || p.off) return null
        val nonce = unb64(m.optString("nonce")) ?: return null
        val eph = unb64(m.optString("eph")) ?: return null
        val arr = m.optJSONArray("gs") ?: return null
        if (arr.length() !in 1..4) return null
        val gs = (0 until arr.length()).map { arr.optLong(it, -1) }
        val number = m.optInt("number", -1); val until = m.optLong("until")
        if (now > until || until > now + ASK_MS + 60_000 || number !in 10..99 || eph.size != 32 || nonce.size != 32) return null
        val askId = m.optString("ask")
        val signed = canon(L_ASK, s(p.id), s(askId), nonce, eph, gsBytes(gs), i(number.toLong()), i(until))
        if (!edVerify(p.kcPub, signed, unb64(m.optString("sig")))) return null
        val g = gs.filter { it >= 1 && it in p.ws }.maxOrNull() ?: return null
        return Ask(askId, nonce, eph, g, number, until, signed)
    }

    /** The three numbers the person picks from: the ask's and two others, in an order the ask decides. */
    fun choices(a: Ask): List<Int> {
        val r = java.util.Random(ByteBuffer.wrap(a.nonce).long)
        val out = linkedSetOf(a.number)
        while (out.size < 3) out += 10 + r.nextInt(90)
        return out.toList().shuffled(r)
    }

    /** The W ciphertext the keystore must open for [a] (after the fingerprint); null: the phone hasn't that generation. */
    fun sealedW(p: PhoneSide, a: Ask): ByteArray? = unb64(p.ws[a.g])

    /**
     * What the keystore opened ([plain] = W ‖ g ‖ pairing id ‖ key id), checked, then W sealed to the ask's one-time key.
     * [plain] is wiped here. Null when it isn't what this ask needs.
     */
    fun answer(p: PhoneSide, a: Ask, plain: ByteArray): JSONObject? {
        try {
            if (plain.size != 32 + 8 + s(p.id).size + s(p.keyId).size) return null
            val g = ByteBuffer.wrap(plain, 32, 8).long
            if (g != a.g || !plain.copyOfRange(40, plain.size).contentEquals(s(p.id) + s(p.keyId))) return null
            val w = plain.copyOfRange(0, 32)
            val priv = random(32); val pub = xPublic(priv)
            val shared = xAgree(priv, a.eph); priv.fill(0)
            shared ?: return null
            val info = canon(L_ANSWER, sha256(a.signed), a.eph, pub, i(g), s(p.id), s(p.keyId))
            val key = Hkdf.derive(shared, a.nonce, info, 32); shared.fill(0)
            val iv = random(12)
            val ct = gcm(Cipher.ENCRYPT_MODE, key, iv, info, w)!!
            key.fill(0); w.fill(0)
            return JSONObject().put("t", "answer").put("id", p.id).put("ask", a.id).put("g", g).put("eph", b64(pub)).put("ct", b64(iv + ct))
        } finally { plain.fill(0) }
    }

    /** A refusal; it changes nothing on the computer but what its page says. */
    fun no(p: PhoneSide, askId: String, why: String): JSONObject = JSONObject().put("t", "no").put("id", p.id).put("ask", askId).put("why", why)
}
