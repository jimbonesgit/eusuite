package com.eumeter.common

/**
 * A ONE-TIME CODE in a message ("Your verification code is 482 913",
 * "G-123456 is your Google verification code", "Use 7731 to sign in"):
 * what eumessages offers the computer's login fill over the device link
 * (docs/DEVICE_LINK.md L3, docs/INTEGRATION.md §5.4). Plain words only: a
 * message must SAY it is a code (code, OTP, passcode, PIN, verification,
 * sign in, log in, 2FA…) and hold one group of 4–8 digits (or a "G-123456"
 * style code); a phone number, an amount or a date is never taken.
 */
object OneTimeCode {
    private val SAYS = Regex(
        "(?i)\\b(code|otp|passcode|pass code|pin|verification|verify|one[- ]time|sign[- ]?in|log[- ]?in|login|2fa|two[- ]factor|authenticat\\w*|security code|confirm\\w*|código|codice|mot de passe|kod)\\b",
    )
    private val PREFIXED = Regex("\\b([A-Z]{1,3})-(\\d{4,8})\\b")
    private val DIGITS = Regex("(?<![\\d.,:/+\\-])(\\d{3}[ -]\\d{3}|\\d{4,8})(?![\\d:/%]|[.,]\\d|\\s?(?:€|\\$|£|%|kg|km|min|h\\b))")

    /** The code [text] carries, digits only ("482913"), or null. */
    fun find(text: String?): String? {
        if (text.isNullOrBlank() || text.length > 1_000) return null
        if (!SAYS.containsMatchIn(text)) return null
        PREFIXED.find(text)?.let { return it.groupValues[2] }
        val found = DIGITS.findAll(text).map { it.groupValues[1] }
            .map { it.filter(Char::isDigit) }
            .filter { it.length in 4..8 && !looksLikeYear(it) }
            .distinct().toList()
        return found.singleOrNull()
    }

    private fun looksLikeYear(d: String) = d.length == 4 && d.toInt() in 1900..2099
}
