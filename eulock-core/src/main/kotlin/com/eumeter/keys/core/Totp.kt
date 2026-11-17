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

    private fun decode(s: String) = runCatching { URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") }.getOrDefault(s)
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
            val title: String get() = spec.issuer?.takeIf { it.isNotBlank() } ?: spec.account.orEmpty()
            val account: String get() = spec.account.orEmpty()
        }
        class No(val why: String) : Result
    }

    fun read(scanned: String): Result {
        val t = scanned.trim()
        val lower = t.lowercase()
        return when {
            t.isEmpty() -> Result.No("The code was empty.")
            lower.startsWith("otpauth-migration:") -> Result.No(
                "That code is an authenticator app's export (several keys in one). eulock can't read those; " +
                    "scan the code the site itself shows.")
            lower.startsWith("otpauth://hotp") -> Result.No(
                "That is a counter-based key. eulock makes time-based codes only.")
            lower.startsWith("otpauth://totp") ->
                Totp.parse(t)?.let { Result.Key(t, it) } ?: Result.No("That one-time-code link is damaged or incomplete (no usable key in it).")
            lower.startsWith("otpauth:") -> Result.No("That one-time-code link is of a kind eulock doesn't know.")
            else -> Result.No("That code isn't a one-time-code key.")
        }
    }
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
