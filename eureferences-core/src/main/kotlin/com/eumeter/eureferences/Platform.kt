package com.eumeter.eureferences

import java.security.MessageDigest
import java.security.SecureRandom
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap

/**
 * The few things the rules ask of the platform they run on, here for the JVM. The rules themselves are plain Kotlin
 * and are also compiled to JavaScript for the Word and Google Docs add-ons (docs/EUREFERENCES.md "The add-ons"),
 * which bring their own copy of this one file (`eureferences/addins/kotlin/Platform.kt`). Each answer must be the
 * same on both, letter for letter.
 */
internal object Platform {
    /** Unicode's compatibility decomposition (NFKD). */
    fun nfkd(s: CharSequence): String = Normalizer.normalize(s, Normalizer.Form.NFKD)
    /** Unicode's canonical composition (NFC). */
    fun nfc(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFC)
    /** A Han (CJK ideograph) letter. */
    fun isHan(c: Char): Boolean = Character.UnicodeScript.of(c.code) == Character.UnicodeScript.HAN
    /** SHA-256 of the text's UTF-8. */
    fun sha256(s: String): ByteArray = MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8))
    private val random = SecureRandom()
    /** A random number from 0 until [n], unguessable. */
    fun randomBelow(n: Int): Int = random.nextInt(n)
    /** Where group [n] of [m] (found by [regex] in [input]) stands in [input]. */
    fun groupRange(m: MatchResult, n: Int, @Suppress("UNUSED_PARAMETER") regex: Regex, @Suppress("UNUSED_PARAMETER") input: CharSequence): IntRange = m.groups[n]!!.range
    /** A map that several threads may use at once. */
    fun <K : Any, V : Any> sharedMap(): MutableMap<K, V> = ConcurrentHashMap()
}

/**
 * Where group [n] of this match stands in [input], the text [regex] was searched in. The JVM knows it from the match
 * alone; JavaScript's matches do not carry it, so the add-ons' copy of [Platform] finds it again from [regex] and [input].
 */
internal fun MatchResult.group(n: Int, regex: Regex, input: CharSequence): IntRange = Platform.groupRange(this, n, regex, input)
