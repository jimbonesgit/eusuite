package com.eumeter.keys.core

import java.security.MessageDigest
import java.security.SecureRandom

/**
 * The BIP39 English wordlist: 2048 words, every one identified by its first
 * four letters. Verified against the official file's SHA-256 on first use;
 * a mismatch throws rather than ever deriving keys from a different list.
 */
object Bip39 {
    const val OFFICIAL_SHA256 = "2f5eed53a4727b4bf8880d8f3f199efc90e58503646d9ff8eff3a2ed3b24dbda"

    val words: List<String> by lazy {
        val list = BIP39_WORD_ROWS.flatMap { it.split(' ') }
        val bytes = (list.joinToString("\n") + "\n").toByteArray(Charsets.UTF_8)
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).toHex()
        check(list.size == 2048 && hash == OFFICIAL_SHA256) {
            "eusafe's wordlist does not match the official BIP39 list — refusing to run"
        }
        list
    }

    private val index: Map<String, Int> by lazy { words.withIndex().associate { (i, w) -> w to i } }

    fun indexOf(word: String): Int? = index[word]
}

/**
 * A recovery phrase: 32 random bytes (256 bits), written as 24 words with
 * BIP39's checksum (the first 8 bits of the bytes' SHA-256) folded into the
 * last word. The bytes ARE the master secret — every key eusafe uses is
 * derived from them, so the phrase alone opens everything, forever.
 *
 * [toString] never prints the words.
 */
class Phrase(entropy: ByteArray) {
    private val bytes: ByteArray = entropy.copyOf()

    init { require(bytes.size == ENTROPY_BYTES) { "a phrase holds exactly 32 bytes" } }

    /** A copy — callers wipe theirs when done. */
    fun entropy(): ByteArray = bytes.copyOf()

    fun words(): List<String> = PhraseCodec.toWords(bytes)

    fun wipe() = bytes.fill(0)

    override fun toString(): String = "Phrase(24 words)"
    override fun equals(other: Any?): Boolean =
        other is Phrase && MessageDigest.isEqual(bytes, other.bytes)
    override fun hashCode(): Int = bytes.contentHashCode()

    companion object {
        const val ENTROPY_BYTES = 32
        const val WORDS = 24

        fun generate(random: SecureRandom = SecureRandom()): Phrase {
            val e = ByteArray(ENTROPY_BYTES).also { random.nextBytes(it) }
            return Phrase(e).also { e.fill(0) }
        }
    }
}

/** BIP39 encoding for 256-bit entropy: 264 bits → 24 words of 11 bits. */
object PhraseCodec {
    fun toWords(entropy: ByteArray): List<String> {
        require(entropy.size == Phrase.ENTROPY_BYTES)
        val checksum = sha256(entropy)[0]
        val bits = BooleanArray(264)
        for (i in 0 until 256) bits[i] = (entropy[i / 8].toInt() shr (7 - i % 8)) and 1 == 1
        for (i in 0 until 8) bits[256 + i] = (checksum.toInt() shr (7 - i)) and 1 == 1
        return List(Phrase.WORDS) { w ->
            var idx = 0
            for (b in 0 until 11) idx = (idx shl 1) or (if (bits[w * 11 + b]) 1 else 0)
            Bip39.words[idx]
        }
    }

    /** The entropy for 24 word indexes, or null when the checksum doesn't fit. */
    fun fromIndexes(indexes: IntArray): ByteArray? {
        require(indexes.size == Phrase.WORDS)
        val bits = BooleanArray(264)
        for (w in 0 until Phrase.WORDS) {
            val idx = indexes[w]
            require(idx in 0 until 2048)
            for (b in 0 until 11) bits[w * 11 + b] = (idx shr (10 - b)) and 1 == 1
        }
        val entropy = ByteArray(Phrase.ENTROPY_BYTES)
        for (i in 0 until 256) if (bits[i]) entropy[i / 8] = (entropy[i / 8].toInt() or (1 shl (7 - i % 8))).toByte()
        var checksum = 0
        for (i in 0 until 8) checksum = (checksum shl 1) or (if (bits[256 + i]) 1 else 0)
        return if ((sha256(entropy)[0].toInt() and 0xff) == checksum) entropy else { entropy.fill(0); null }
    }
}

/**
 * Reading a phrase someone typed, as forgivingly as is safe: case, numbering
 * ("1. abandon"), commas, line breaks and extra spaces are ignored, and a word
 * may be shortened to any prefix of four or more letters that only one word
 * starts with. Anything else is reported per word with suggestions — never
 * guessed. Guessing happens only in [PhraseRepair], and only against a
 * vault's key id.
 */
object PhraseReader {
    data class Slot(val typed: String, val index: Int?, val suggestions: List<String>) {
        val word: String? get() = index?.let { Bip39.words[it] }
    }

    data class Reading(val slots: List<Slot>, val phrase: Phrase?, val problem: String?)

    fun tokens(text: String): List<String> =
        text.lowercase().split(Regex("[^a-z]+")).filter { it.isNotEmpty() }

    fun resolve(token: String): Int? {
        Bip39.indexOf(token)?.let { return it }
        if (token.length < 4) return null
        val matches = Bip39.words.withIndex().filter { it.value.startsWith(token) }
        return matches.singleOrNull()?.index
    }

    fun suggestions(token: String, limit: Int = 4): List<String> {
        val byPrefix = if (token.length >= 4) Bip39.words.filter { it.startsWith(token.take(4)) } else emptyList()
        val byDistance = Bip39.words
            .map { it to editDistance(token, it) }
            .filter { it.second <= 2 }
            .sortedWith(compareBy({ it.second }, { it.first }))
            .map { it.first }
        return (byPrefix + byDistance).distinct().take(limit)
    }

    fun read(text: String): Reading {
        val slots = tokens(text).map { t ->
            val i = resolve(t)
            Slot(t, i, if (i == null) suggestions(t) else emptyList())
        }
        val unknown = slots.withIndex().filter { it.value.index == null }
        val problem = when {
            slots.isEmpty() -> null
            unknown.isNotEmpty() -> unknown.joinToString("; ") { (i, s) ->
                "word ${i + 1} \"${s.typed}\" isn't on the list" +
                    (if (s.suggestions.isNotEmpty()) " — " + s.suggestions.joinToString(" / ") + "?" else "")
            }
            slots.size != Phrase.WORDS -> "${slots.size} of ${Phrase.WORDS} words"
            else -> null
        }
        if (problem != null || slots.size != Phrase.WORDS) return Reading(slots, null, problem)
        val entropy = PhraseCodec.fromIndexes(IntArray(Phrase.WORDS) { slots[it].index!! })
            ?: return Reading(slots, null,
                "every word is on the list, but they don't fit together — one is probably wrong or two are swapped")
        return Reading(slots, Phrase(entropy).also { entropy.fill(0) }, null)
    }

    fun editDistance(a: String, b: String): Int {
        val d = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = d[0]; d[0] = i
            for (j in 1..b.length) {
                val tmp = d[j]
                d[j] = minOf(d[j] + 1, d[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1)
                prev = tmp
            }
        }
        return d[b.length]
    }
}

internal fun sha256(b: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(b)

internal fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it.toInt() and 0xff) }
