package com.eumeter.keys.core

import java.net.URLDecoder
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Time-based one-time codes (RFC 6238 / RFC 4226), fully offline. */
object Totp {
    class Spec(
        val secret: ByteArray,
        val digits: Int = 6,
        val period: Int = 30,
        /** "SHA1", "SHA256" or "SHA512". */
        val algorithm: String = "SHA1",
        val issuer: String? = null,
        val account: String? = null,
    )

    /** An otpauth://totp/… link (from a QR code) or a bare base32 secret; null if neither. */
    fun parse(text: String): Spec? {
        val t = text.trim()
        if (t.isEmpty()) return null
        if (!t.startsWith("otpauth://", ignoreCase = true)) return base32(t)?.takeIf { it.isNotEmpty() }?.let { Spec(it) }
        val rest = t.substring("otpauth://".length)
        if (!rest.startsWith("totp/", ignoreCase = true)) return null
        val label = decode(rest.substring(5).substringBefore('?'))
        val query = rest.substringAfter('?', "").split('&').filter { '=' in it }
            .associate { it.substringBefore('=').lowercase() to decode(it.substringAfter('=')) }
        val secret = base32(query["secret"] ?: return null)?.takeIf { it.isNotEmpty() } ?: return null
        val digits = query["digits"]?.toIntOrNull() ?: 6
        val period = query["period"]?.toIntOrNull() ?: 30
        val algorithm = (query["algorithm"] ?: "SHA1").uppercase()
        if (digits !in 6..8 || period !in 1..300 || algorithm !in setOf("SHA1", "SHA256", "SHA512")) return null
        val issuer = query["issuer"] ?: label.substringBefore(':', "").takeIf { it.isNotBlank() }
        val account = if (':' in label) label.substringAfter(':').trim() else label.takeIf { it.isNotBlank() }
        return Spec(secret, digits, period, algorithm, issuer, account)
    }

    fun code(spec: Spec, epochSeconds: Long): String {
        val counter = Math.floorDiv(epochSeconds, spec.period.toLong())
        val msg = ByteArray(8) { i -> (counter ushr (56 - 8 * i)).toByte() }
        val mac = Mac.getInstance("Hmac" + spec.algorithm)
        mac.init(SecretKeySpec(spec.secret, "Hmac" + spec.algorithm))
        val h = mac.doFinal(msg)
        val o = h[h.size - 1].toInt() and 0x0f
        val bin = ((h[o].toInt() and 0x7f) shl 24) or ((h[o + 1].toInt() and 0xff) shl 16) or
            ((h[o + 2].toInt() and 0xff) shl 8) or (h[o + 3].toInt() and 0xff)
        var mod = 1
        repeat(spec.digits) { mod *= 10 }
        return (bin % mod).toString().padStart(spec.digits, '0')
    }

    /** Seconds left before the code changes. */
    fun secondsLeft(spec: Spec, epochSeconds: Long): Int = (spec.period - Math.floorMod(epochSeconds, spec.period.toLong())).toInt()

    /** RFC 4648 base32, case-insensitive, spaces/hyphens/padding ignored; null if invalid. */
    fun base32(s: String): ByteArray? {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
        val clean = s.uppercase().filter { it != ' ' && it != '-' && it != '=' }
        val out = java.io.ByteArrayOutputStream()
        var buffer = 0; var bits = 0
        for (c in clean) {
            val v = alphabet.indexOf(c)
            if (v < 0) return null
            buffer = (buffer shl 5) or v; bits += 5
            if (bits >= 8) { bits -= 8; out.write((buffer shr bits) and 0xff) }
        }
        return out.toByteArray()
    }

    /** RFC 4648 base32 without padding: how a key's bytes are written in a link. */
    fun base32Of(bytes: ByteArray): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
        val out = StringBuilder()
        var buffer = 0; var bits = 0
        for (b in bytes) {
            buffer = (buffer shl 8) or (b.toInt() and 0xff); bits += 8
            while (bits >= 5) { bits -= 5; out.append(alphabet[(buffer shr bits) and 31]) }
            buffer = buffer and ((1 shl bits) - 1)
        }
        if (bits > 0) out.append(alphabet[(buffer shl (5 - bits)) and 31])
        return out.toString()
    }

    /** [spec] as the otpauth://totp/… link [parse] reads back: how a key that arrived another way is stored in an entry. */
    fun link(spec: Spec): String {
        fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")
        val issuer = spec.issuer?.takeIf { it.isNotBlank() }
        val label = listOfNotNull(issuer, spec.account?.takeIf { it.isNotBlank() }).joinToString(":") { enc(it) }
        return "otpauth://totp/$label?secret=${base32Of(spec.secret)}" +
            (issuer?.let { "&issuer=${enc(it)}" } ?: "") +
            (if (spec.algorithm != "SHA1") "&algorithm=${spec.algorithm}" else "") +
            (if (spec.digits != 6) "&digits=${spec.digits}" else "") +
            (if (spec.period != 30) "&period=${spec.period}" else "")
    }

    internal fun decode(s: String) = runCatching { URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") }.getOrDefault(s)
}

/**
 * What a scanned QR code (or a tapped link) says, for adding a one-time-code
 * key. Only time-based keys are taken; everything else is refused with the
 * reason in plain words, never guessed at.
 */
object OtpScan {
    sealed interface Result {
        /** [text] is what goes into an entry's "totp" (the link as scanned, trimmed). */
        class Key(val text: String, val spec: Totp.Spec) : Result {
            /** A name for a new login: the issuer, else the account. */
            val title: String get() = clean(spec.issuer).ifBlank { account }
            val account: String get() = clean(spec.account)
            /** WHAT GOES INTO A LOGIN'S NAME AND USER IS CLEANED AS WHAT IS SHOWN IS (2026-12-26, the ninth read's finding 6): marks nobody sees are the code's writer's. */
            private fun clean(s: String?): String = Shown.kept(s, 512)
            /**
             * The two as a screen shows them before the person has said anything: whoever wrote the code, or the
             * LINK, chose them, and a link can come from any page, so they are made fit to show ([Shown];
             * 2026-12-24, docs/EUSAFE.md §14.45).
             */
            val shown: String get() = listOf(title, account).filter { it.isNotBlank() }.distinct().joinToString(" · ") { Shown.name(it, 80) }
        }
        class No(val why: String) : Result
        /**
         * An authenticator app's export (Google Authenticator's "Transfer
         * accounts" code): several keys in one. [skipped] names what it held
         * that eusafe can't use, each with why; [part] is "2 of 3" when the app
         * split the export over several codes, else empty.
         */
        class Many(val keys: List<Key>, val skipped: List<String>, val part: String) : Result
    }

    fun read(scanned: String): Result {
        val t = scanned.trim()
        val lower = t.lowercase()
        return when {
            t.isEmpty() -> Result.No("The code was empty.")
            lower.startsWith("otpauth-migration:") -> migration(t)
            lower.startsWith("otpauth://hotp") -> Result.No(
                "That is a counter-based key. eusafe makes time-based codes only.")
            lower.startsWith("otpauth://totp") ->
                Totp.parse(t)?.let { Result.Key(t, it) } ?: Result.No("That one-time-code link is damaged or incomplete (no usable key in it).")
            lower.startsWith("otpauth:") -> Result.No("That one-time-code link is of a kind eusafe doesn't know.")
            else -> Result.No("That code isn't a one-time-code key, nor a Wi-Fi network's.")
        }
    }
}

/**
 * A protocol-buffers message, read by hand (no library): only what
 * [OtpScan.migration] needs — varints and length-delimited fields; the other
 * wire types are stepped over. Anything malformed throws, and the caller says
 * the code is damaged.
 */
private class Pb(private val b: ByteArray) {
    private var i = 0
    val more: Boolean get() = i < b.size
    fun varint(): Long {
        var v = 0L; var shift = 0
        while (true) {
            require(i < b.size && shift < 64)
            val x = b[i++].toInt()
            v = v or ((x and 0x7f).toLong() shl shift)
            if (x and 0x80 == 0) return v
            shift += 7
        }
    }
    fun bytes(): ByteArray {
        val n = varint()
        require(n >= 0 && n <= b.size - i)
        return b.copyOfRange(i, i + n.toInt()).also { i += n.toInt() }
    }
    fun skip(wire: Int) {
        when (wire) {
            0 -> varint()
            1 -> { require(b.size - i >= 8); i += 8 }
            2 -> bytes()
            5 -> { require(b.size - i >= 4); i += 4 }
            else -> throw IllegalArgumentException("wire type $wire")
        }
    }
}

/**
 * Google Authenticator's export code, read offline:
 *
 *   otpauth-migration://offline?data=<base64 of a protocol-buffers message>
 *   message { repeated Otp otp = 1; … int32 batch_size = 3; int32 batch_index = 4; }
 *   Otp { bytes secret = 1; string name = 2; string issuer = 3;
 *         algorithm = 4 (1 SHA1, 2 SHA256, 3 SHA512, 4 MD5);
 *         digits = 5 (1 six, 2 eight); type = 6 (1 counter-based, 2 time-based) }
 *
 * Time-based keys become ordinary keys; the rest are named with the reason.
 */
private fun OtpScan.migration(t: String): OtpScan.Result {
    val damaged = OtpScan.Result.No("That authenticator export code is damaged or incomplete. Show it again in the authenticator app and scan it once more.")
    val data = t.substringAfter('?', "").split('&').firstOrNull { it.startsWith("data=", ignoreCase = true) }?.substring(5) ?: return damaged
    val raw = try {
        java.util.Base64.getDecoder().decode(Totp.decode(data).trim().replace(' ', '+').replace('-', '+').replace('_', '/').trimEnd('=').let { it + "=".repeat((4 - it.length % 4) % 4) })
    } catch (_: IllegalArgumentException) { return damaged }
    val keys = ArrayList<OtpScan.Result.Key>()
    val skipped = ArrayList<String>()
    var size = 1; var index = 0
    try {
        val top = Pb(raw)
        while (top.more) {
            val tag = top.varint().toInt()
            when (tag ushr 3 to (tag and 7)) {
                1 to 2 -> {
                    val m = Pb(top.bytes())
                    var secret = ByteArray(0); var name = ""; var issuer = ""; var algorithm = 1; var digits = 1; var type = 0
                    while (m.more) {
                        val f = m.varint().toInt()
                        when (f ushr 3 to (f and 7)) {
                            1 to 2 -> secret = m.bytes()
                            2 to 2 -> name = String(m.bytes(), Charsets.UTF_8)
                            3 to 2 -> issuer = String(m.bytes(), Charsets.UTF_8)
                            4 to 0 -> algorithm = m.varint().toInt()
                            5 to 0 -> digits = m.varint().toInt()
                            6 to 0 -> type = m.varint().toInt()
                            else -> m.skip(f and 7)
                        }
                    }
                    // "Issuer:account" in the name, as authenticator apps write it.
                    val account = if (':' in name) name.substringAfter(':').trim() else name.trim()
                    val who = issuer.ifBlank { name.substringBefore(':', "").trim() }
                    // (the export's own words, made fit to show: an export can come from anyone, [Shown]; 2026-12-24, docs/EUSAFE.md §14.46)
                    val shown = listOf(who, account).filter { it.isNotBlank() }.joinToString(" · ") { Shown.name(it, 30) }.ifBlank { "(no name)" }
                    val alg = when (algorithm) { 0, 1 -> "SHA1"; 2 -> "SHA256"; 3 -> "SHA512"; else -> null }
                    when {
                        secret.isEmpty() -> skipped += "$shown: no key in it"
                        type == 1 -> skipped += "$shown: a counter-based key (eusafe makes time-based codes only)"
                        type != 2 -> skipped += "$shown: a kind of key eusafe doesn't know"
                        alg == null || digits !in 0..2 -> skipped += "$shown: made in a way eusafe doesn't know"
                        else -> {
                            val spec = Totp.Spec(secret, if (digits == 2) 8 else 6, 30, alg, who.ifBlank { null }, account.ifBlank { null })
                            keys += OtpScan.Result.Key(Totp.link(spec), spec)
                        }
                    }
                }
                3 to 0 -> size = top.varint().toInt()
                4 to 0 -> index = top.varint().toInt()
                else -> top.skip(tag and 7)
            }
        }
    } catch (_: RuntimeException) { return damaged }
    if (keys.isEmpty() && skipped.isEmpty()) return OtpScan.Result.No("That authenticator export code holds no keys.")
    return OtpScan.Result.Many(keys, skipped, if (size > 1) "${index + 1} of $size" else "")
}

/** Passwords and passphrases from the system's secure random source. */
object Generator {
    const val LOWER = "abcdefghijkmnopqrstuvwxyz"
    const val UPPER = "ABCDEFGHJKLMNPQRSTUVWXYZ"
    const val DIGITS = "23456789"
    const val SYMBOLS = "!#$%&*+-=?@^_~"

    /**
     * [length] characters from the chosen sets, at least one from each
     * (look-alikes l, I, O, 0 and 1 left out). Uniform: every draw is
     * SecureRandom.nextInt(bound), which has no modulo bias.
     */
    fun password(
        length: Int = 20,
        upper: Boolean = true,
        digits: Boolean = true,
        symbols: Boolean = true,
        random: SecureRandom = SecureRandom(),
    ): String {
        val sets = listOfNotNull(LOWER, UPPER.takeIf { upper }, DIGITS.takeIf { digits }, SYMBOLS.takeIf { symbols })
        require(length >= sets.size && length <= 128)
        val all = sets.joinToString("")
        val chars = CharArray(length) { all[random.nextInt(all.length)] }
        // Guarantee each set appears: put one of each at distinct random places.
        val places = (0 until length).shuffled(random).take(sets.size)
        sets.forEachIndexed { i, set -> chars[places[i]] = set[random.nextInt(set.length)] }
        return String(chars)
    }

    /** [words] words from the 2048-word list (11 bits each): 6 words ≈ 66 bits. */
    fun passphrase(words: Int = 6, separator: String = "-", random: SecureRandom = SecureRandom()): String {
        require(words in 3..20)
        return List(words) { Bip39.words[random.nextInt(2048)] }.joinToString(separator)
    }
}
