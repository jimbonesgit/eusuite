package com.eumeter.keys.core

import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.KeyFactory
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPrivateKeySpec
import java.security.spec.RSAPrivateCrtKeySpec
import java.util.Base64

/**
 * SSH KEYS KEPT IN EUSAFE (docs/EUSAFE.md §14.21): a private key is text in an entry's hidden field (a Server's
 * "Private key", or any hidden field that holds one), sealed like everything else. This reads it, says its
 * public half and fingerprint, and signs with it. The desktop's agent ([SshWire] is its wire format) hands
 * out signatures and never a key.
 *
 * READ: OpenSSH's own format (`-----BEGIN OPENSSH PRIVATE KEY-----`) for Ed25519, RSA and ECDSA (P-256, P-384,
 * P-521); PKCS#8 (`-----BEGIN PRIVATE KEY-----`) for Ed25519 and RSA; PKCS#1 (`-----BEGIN RSA PRIVATE KEY-----`).
 * A key protected with a passphrase of its own is refused in words (eusafe is what protects it here); so is
 * anything else, with what to do.
 *
 * Ed25519 is Bouncy Castle's plain classes (as Argon2id is, [PassphraseWrap]): Android has no Ed25519 of its
 * own before 13. RSA and ECDSA are the platform's.
 */
object SshKeys {
    const val ED25519 = "ssh-ed25519"
    const val RSA = "ssh-rsa"
    private const val MAX_TEXT = 64 * 1024

    sealed interface Read {
        class Ok(val key: Key) : Read
        class No(val why: String) : Read
    }

    class Key internal constructor(
        /** The key's kind as ssh names it: ssh-ed25519, ssh-rsa, ecdsa-sha2-nistp256… */
        val type: String,
        /** The public key as it goes over the wire and into authorized_keys (before base64). */
        val blob: ByteArray,
        val comment: String,
        private val signer: (data: ByteArray, flags: Int) -> ByteArray?,
        private val wiper: () -> Unit,
    ) {
        /** The line for a server's authorized_keys, or a git host's "SSH keys" page. Not a secret. */
        fun publicLine(comment: String = this.comment): String = (type + " " + Base64.getEncoder().encodeToString(blob) + " " + comment.replace(Regex("[\\r\\n]"), " ")).trim()
        /** As `ssh-keygen -l` and every "is this the key?" prompt show it. */
        val fingerprint: String get() = "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(sha256(blob))
        val bits: Int get() = when (type) { ED25519 -> 256; RSA -> SshWire.Reader(blob).run { string(); bytes(); BigInteger(1, bytes()).bitLength() }; else -> type.takeLastWhile { it.isDigit() }.toIntOrNull() ?: 0 }
        val kindWords: String get() = when (type) { ED25519 -> "Ed25519"; RSA -> "RSA $bits"; else -> "ECDSA P-$bits" }
        /**
         * The signature over [data] as an agent answers it (`string algorithm, string signature`); null when the
         * asker wants a way of signing this key does not do (an RSA key asked for the old SHA-1 signature).
         */
        fun sign(data: ByteArray, flags: Int = 0): ByteArray? = signer(data, flags)
        /** Every byte of the private half this key holds is overwritten; [sign] answers null from then on. */
        fun wipe() = wiper()
    }

    /** True for text that looks like a private key at all (so a page knows to say something about it). */
    fun looksLikeKey(text: String): Boolean = text.trimStart().startsWith("-----BEGIN ") && "PRIVATE KEY-----" in text.take(80)

    /** The key in an entry, if it keeps one: its "Private key" field first, else the first hidden field that holds a key. */
    fun fieldOf(v: EntryVersion): EntryVersion.Field? = v.fields.firstOrNull { it.name == "Private key" && looksLikeKey(it.value) } ?: v.fields.firstOrNull { it.hidden && looksLikeKey(it.value) }

    fun of(v: EntryVersion): Read? = fieldOf(v)?.let { read(it.value, v.title) }

    fun read(text: String, name: String = ""): Read { val made = ArrayList<ByteArray>(); return try { read(text, name, made) } finally { made.forEach { it.fill(0) } } }

    /** [made]: the file's bytes as they are taken out of its text, cleared by the caller. */
    private fun read(text: String, name: String, made: MutableList<ByteArray>): Read = try {
        val t = text.trim()
        require(t.length <= MAX_TEXT) { "it is too long to be a key" }
        val head = t.lineSequence().first().trim()
        val body = { made += Base64.getMimeDecoder().decode(t.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("-----") && ':' !in it }.joinToString("")); made.last() }
        when {
            head == "-----BEGIN OPENSSH PRIVATE KEY-----" -> openssh(body(), name)
            head == "-----BEGIN PRIVATE KEY-----" -> pkcs8(body(), name)
            head == "-----BEGIN RSA PRIVATE KEY-----" -> if ("ENCRYPTED" in t.take(200)) Read.No(PROTECTED) else pkcs1(Der(body()), name)
            head == "-----BEGIN ENCRYPTED PRIVATE KEY-----" -> Read.No(PROTECTED)
            head.startsWith("-----BEGIN ") && head.endsWith("PRIVATE KEY-----") -> Read.No("this kind of key file (${head.removePrefix("-----BEGIN ").removeSuffix("-----").lowercase()}) is not one eusafe reads. " +
                "On a computer, `ssh-keygen -p -N \"\" -f <the key file>` writes it in OpenSSH's own format, which it does")
            else -> Read.No("this is not a private key")
        }
    } catch (e: IllegalArgumentException) { Read.No(e.message?.takeIf { it.length < 200 && !it.contains("Illegal base64") && it != "cut short" } ?: "the key is damaged or incomplete")
    } catch (e: RuntimeException) { Read.No("the key is damaged or incomplete")
    } catch (e: java.security.GeneralSecurityException) { Read.No("the key is damaged or of a kind this device cannot use") }

    const val PROTECTED = "this key is protected with a passphrase of its own, which eusafe does not ask for: eusafe is what protects it here. " +
        "On a computer, `ssh-keygen -p -N \"\" -f <the key file>` removes the passphrase from the file; put that text here, then delete the file"

    /** A new Ed25519 key, as OpenSSH writes one without a passphrase. */
    fun generate(comment: String, random: SecureRandom = SecureRandom()): String {
        val seed = ByteArray(32).also { random.nextBytes(it) }
        try {
            val pub = org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters(seed, 0).generatePublicKey().encoded
            val check = ByteArray(4).also { random.nextBytes(it) }
            val c = comment.replace(Regex("[\\r\\n]"), " ").take(200)
            val priv = SshWire.Writer().raw(check).raw(check).string(ED25519).bytes(pub).bytes(seed + pub).string(c)
            var pad = 1
            while (priv.size % 8 != 0) priv.byte(pad++)
            val pubBlob = SshWire.Writer().string(ED25519).bytes(pub).done()
            val privBytes = priv.done()
            val all = SshWire.Writer().raw("openssh-key-v1\u0000".toByteArray()).string("none").string("none").bytes(ByteArray(0)).u32(1).bytes(pubBlob).bytes(privBytes).done()
            privBytes.fill(0)
            val b64 = Base64.getMimeEncoder(70, "\n".toByteArray()).encodeToString(all)
            all.fill(0)
            return "-----BEGIN OPENSSH PRIVATE KEY-----\n$b64\n-----END OPENSSH PRIVATE KEY-----\n"
        } finally { seed.fill(0) }
    }

    /**
     * THE PRIVATE HALF OF A KEY, HELD AS BYTES THAT CAN BE OVERWRITTEN (2026-12-25, docs/EUSAFE.md §14.51). Java's own
     * key objects and big numbers cannot be, so a [Key] keeps none: one is made for each signature and let go with it
     * (until Java next clears its memory such a passing copy may still lie there; nothing of eusafe's points to it).
     */
    private class Secret(private vararg val parts: ByteArray) {
        private var gone = false
        /** [f] with the parts, or null once they are wiped. A wipe on another thread waits for it. */
        fun <T> use(f: (Array<out ByteArray>) -> T?): T? = synchronized(this) { if (gone) null else f(parts) }
        fun wipe() = synchronized(this) { gone = true; parts.forEach { it.fill(0) } }
    }

    // ---- the formats --------------------------------------------------------------------------

    private fun openssh(b: ByteArray, name: String): Read {
        val magic = "openssh-key-v1\u0000".toByteArray()
        require(b.size > magic.size && b.copyOf(magic.size).contentEquals(magic)) { "the key is damaged or incomplete" }
        val r = SshWire.Reader(b, magic.size)
        val cipher = r.string(); r.string(); r.bytes()
        if (cipher != "none") return Read.No(PROTECTED)
        require(r.u32() == 1L) { "this file holds more than one key, which eusafe does not read" }
        r.bytes()
        val inner = r.bytes()
        try { return opensshKey(SshWire.Reader(inner), name) } finally { inner.fill(0) }
    }

    private fun opensshKey(p: SshWire.Reader, name: String): Read {
        require(p.u32() == p.u32()) { "the key is damaged or incomplete" }
        val type = p.string()
        return when {
            type == ED25519 -> {
                val pub = p.bytes(); val both = p.bytes(); val comment = p.string()
                require(pub.size == 32 && both.size == 64) { "the key is damaged or incomplete" }
                ed25519(both.copyOf(32).also { both.fill(0) }, comment.ifBlank { name })
            }
            type == RSA -> {
                val n = p.mpint(); val e = p.mpint(); val d = p.mpint(); val iqmp = p.mpint(); val pp = p.mpint(); val q = p.mpint(); val comment = p.string()
                rsa(n, e, d, pp, q, iqmp, comment.ifBlank { name })
            }
            type.startsWith("ecdsa-sha2-nistp") -> {
                val curve = p.string(); val point = p.bytes(); val d = p.mpint(); val comment = p.string()
                ecdsa(type, curve, point, d, comment.ifBlank { name })
            }
            else -> Read.No("this is a ${type.take(40)} key, a kind eusafe does not sign with (it does Ed25519, RSA and ECDSA)")
        }
    }

    private fun ed25519(seed: ByteArray, comment: String): Read {
        val pub = ByteArray(32).also { org.bouncycastle.math.ec.rfc8032.Ed25519.generatePublicKey(seed, 0, it, 0) }
        val blob = SshWire.Writer().string(ED25519).bytes(pub).done()
        val secret = Secret(seed)
        return Read.Ok(Key(ED25519, blob, comment, { data, _ ->
            // (straight from the seed: the key object of Bouncy Castle's keeps a copy of it that nothing can clear)
            secret.use { (own) -> ByteArray(64).also { org.bouncycastle.math.ec.rfc8032.Ed25519.sign(own, 0, data, 0, data.size, it, 0) } }?.let { SshWire.Writer().string(ED25519).bytes(it).done() }
        }, secret::wipe))
    }

    private fun rsa(n: BigInteger, e: BigInteger, d: BigInteger, p: BigInteger, q: BigInteger, qInv: BigInteger, comment: String): Read {
        require(n.bitLength() in 1024..16384 && e.signum() > 0 && p.signum() > 0 && q.signum() > 0) { "the key is damaged, or of a size eusafe does not use (RSA of 1024 to 16384 bits)" }
        fun key(d: BigInteger, p: BigInteger, q: BigInteger, qInv: BigInteger) =
            KeyFactory.getInstance("RSA").generatePrivate(RSAPrivateCrtKeySpec(n, e, d, p, q, d.mod(p - BigInteger.ONE), d.mod(q - BigInteger.ONE), qInv))
        key(d, p, q, qInv)       // (a key Java refuses is said now, not at the first signature)
        val secret = Secret(d.toByteArray(), p.toByteArray(), q.toByteArray(), qInv.toByteArray())
        val blob = SshWire.Writer().string(RSA).mpint(e).mpint(n).done()
        return Read.Ok(Key(RSA, blob, comment, { data, flags ->
            // (the old "ssh-rsa" signature is SHA-1: no server of the last years takes it, and eusafe does not make it)
            val (alg, jca) = when { flags and 4 != 0 -> "rsa-sha2-512" to "SHA512withRSA"; flags and 2 != 0 -> "rsa-sha2-256" to "SHA256withRSA"; else -> return@Key null }
            secret.use { (d, p, q, i) -> Signature.getInstance(jca).apply { initSign(key(BigInteger(d), BigInteger(p), BigInteger(q), BigInteger(i))); update(data) }.sign() }
                ?.let { SshWire.Writer().string(alg).bytes(it).done() }
        }, secret::wipe))
    }

    private fun ecdsa(type: String, curve: String, point: ByteArray, d: BigInteger, comment: String): Read {
        val (std, hash) = when (curve) { "nistp256" -> "secp256r1" to "SHA256"; "nistp384" -> "secp384r1" to "SHA384"; "nistp521" -> "secp521r1" to "SHA512"
            else -> return Read.No("this ECDSA key is on a curve eusafe does not use (${curve.take(20)})") }
        require(type == "ecdsa-sha2-$curve" && point.size in 65..133 && d.signum() > 0) { "the key is damaged or incomplete" }
        val params = java.security.AlgorithmParameters.getInstance("EC").apply { init(ECGenParameterSpec(std)) }.getParameterSpec(ECParameterSpec::class.java)
        fun key(d: BigInteger) = KeyFactory.getInstance("EC").generatePrivate(ECPrivateKeySpec(d, params))
        key(d)
        val secret = Secret(d.toByteArray())
        val blob = SshWire.Writer().string(type).string(curve).bytes(point).done()
        return Read.Ok(Key(type, blob, comment, { data, _ ->
            val sig = secret.use { (own) -> Signature.getInstance("${hash}withECDSA").apply { initSign(key(BigInteger(own))); update(data) }.sign() } ?: return@Key null
            val der = Der(sig).sequence()
            val rs = SshWire.Writer().mpint(der.integer()).mpint(der.integer()).done()
            SshWire.Writer().string(type).bytes(rs).done()
        }, secret::wipe))
    }

    private fun pkcs8(b: ByteArray, name: String): Read {
        val top = Der(b).sequence()
        top.integer()
        val oid = top.sequence().oid()
        val inner = top.octets()
        return try { when (oid) {
            "1.3.101.112" -> { val seed = Der(inner).octets(); require(seed.size == 32) { "the key is damaged or incomplete" }; ed25519(seed, name) }
            "1.2.840.113549.1.1.1" -> pkcs1(Der(inner), name)
            else -> Read.No("this key file holds a kind of key eusafe does not read from it (it reads Ed25519 and RSA there). " +
                "On a computer, `ssh-keygen -p -N \"\" -f <the key file>` writes it in OpenSSH's own format, which eusafe reads")
        } } finally { inner.fill(0) }
    }

    private fun pkcs1(der: Der, name: String): Read {
        val s = der.sequence()
        s.integer()
        val n = s.integer(); val e = s.integer(); val d = s.integer(); val p = s.integer(); val q = s.integer(); s.integer(); s.integer(); val qInv = s.integer()
        return rsa(n, e, d, p, q, qInv, name)
    }

    /** As much of DER as a key file needs: sequences, integers, octet strings, one object id. Every length is checked against what is held. */
    private class Der(private val b: ByteArray, private var i: Int = 0, private val end: Int = b.size) {
        private fun tlv(tag: Int): Pair<Int, Int> {
            require(i < end && (b[i].toInt() and 0xff) == tag) { "the key is damaged or incomplete" }
            i++
            require(i < end) { "the key is damaged or incomplete" }
            var len = b[i++].toInt() and 0xff
            if (len and 0x80 != 0) {
                val n = len and 0x7f
                require(n in 1..3 && i + n <= end) { "the key is damaged or incomplete" }
                len = 0; repeat(n) { len = (len shl 8) or (b[i++].toInt() and 0xff) }
            }
            require(len >= 0 && i + len <= end) { "the key is damaged or incomplete" }
            return (i to i + len).also { i += len }
        }
        fun sequence(): Der = tlv(0x30).let { (from, to) -> Der(b, from, to) }
        fun integer(): BigInteger = tlv(0x02).let { (from, to) -> require(to > from) { "the key is damaged or incomplete" }; b.copyOfRange(from, to).let { c -> BigInteger(c).also { c.fill(0) } } }
        fun octets(): ByteArray = tlv(0x04).let { (from, to) -> b.copyOfRange(from, to) }
        fun oid(): String = tlv(0x06).let { (from, to) ->
            require(to > from) { "the key is damaged or incomplete" }
            val out = StringBuilder().append((b[from].toInt() and 0xff) / 40).append('.').append((b[from].toInt() and 0xff) % 40)
            var v = 0L
            for (k in from + 1 until to) { v = (v shl 7) or (b[k].toInt() and 0x7f).toLong(); if (b[k].toInt() and 0x80 == 0) { out.append('.').append(v); v = 0 } }
            out.toString()
        }
    }
}

/** SSH's wire format (RFC 4251 §5), as keys and the agent's messages use it. A reader never goes past what it holds. */
object SshWire {
    class Reader(private val b: ByteArray, private var i: Int = 0) {
        val left: Int get() = b.size - i
        fun byte(): Int { require(i < b.size) { "cut short" }; return b[i++].toInt() and 0xff }
        fun u32(): Long { require(b.size - i >= 4) { "cut short" }; var v = 0L; repeat(4) { v = (v shl 8) or (b[i++].toLong() and 0xff) }; return v }
        fun bytes(): ByteArray { val n = u32(); require(n <= b.size - i) { "cut short" }; return b.copyOfRange(i, i + n.toInt()).also { i += n.toInt() } }
        fun string(): String = String(bytes(), Charsets.UTF_8)
        fun mpint(): BigInteger = bytes().let { b -> (if (b.isEmpty()) BigInteger.ZERO else BigInteger(b)).also { b.fill(0) } }
    }

    class Writer {
        private val out = ByteArrayOutputStream()
        val size: Int get() = out.size()
        fun byte(v: Int) = apply { out.write(v) }
        fun u32(v: Long) = apply { out.write((v ushr 24).toInt()); out.write((v ushr 16).toInt()); out.write((v ushr 8).toInt()); out.write(v.toInt()) }
        fun raw(b: ByteArray) = apply { out.write(b) }
        fun bytes(b: ByteArray) = apply { u32(b.size.toLong()); out.write(b) }
        fun string(s: String) = bytes(s.toByteArray(Charsets.UTF_8))
        fun mpint(v: BigInteger) = bytes(if (v.signum() == 0) ByteArray(0) else v.toByteArray())
        fun done(): ByteArray = out.toByteArray()
    }
}
