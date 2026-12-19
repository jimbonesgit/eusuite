package com.eumeter.eureferences

/**
 * The few things the rules ask of the platform they run on, here for JavaScript (the Word and Google Docs add-ons,
 * docs/EUREFERENCES.md "The add-ons"). It stands in for eureferences-core's own Platform.kt, which is the JVM's: the
 * add-ons' build compiles the core's rules with this file instead of that one. Each answer must be the same as the
 * JVM's, letter for letter (the add-ons' tests hold the two to the same fixtures).
 */
internal object Platform {
    fun nfkd(s: CharSequence): String = s.toString().asDynamic().normalize("NFKD") as String
    fun nfc(s: String): String = s.asDynamic().normalize("NFC") as String

    private val han = js("new RegExp('^\\\\p{Script=Han}$', 'u')")
    fun isHan(c: Char): Boolean = han.test(c.toString()) as Boolean

    /** SHA-256 of the text's UTF-8 (FIPS 180-4), written out: the browser's own is asynchronous. */
    fun sha256(s: String): ByteArray {
        val msg = s.encodeToByteArray()
        val k = intArrayOf(
            0x428a2f98, 0x71374491, -0x4a3f0431, -0x164a245b, 0x3956c25b, 0x59f111f1, -0x6dc07d5c, -0x54e3a12b,
            -0x27f85568, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, -0x7f214e02, -0x6423f959, -0x3e640e8c,
            -0x1b64963f, -0x1041b87a, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
            -0x67c1aeae, -0x57ce3993, -0x4ffcd838, -0x40a68039, -0x391ff40d, -0x2a586eb9, 0x06ca6351, 0x14292967,
            0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, -0x7e3d36d2, -0x6d8dd37b,
            -0x5d40175f, -0x57e599b5, -0x3db47490, -0x3893ae5d, -0x2e6d17e7, -0x2966f9dc, -0xbf1ca7b, 0x106aa070,
            0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
            0x748f82ee, 0x78a5636f, -0x7b3787ec, -0x7338fdf8, -0x6f410006, -0x5baf9315, -0x41065c09, -0x398e870e,
        )
        val h = intArrayOf(0x6a09e667, -0x4498517b, 0x3c6ef372, -0x5ab00ac6, 0x510e527f, -0x64fa9774, 0x1f83d9ab, 0x5be0cd19)
        val bitLen = msg.size.toLong() * 8
        val padded = ByteArray(((msg.size + 9 + 63) / 64) * 64)
        msg.copyInto(padded)
        padded[msg.size] = 0x80.toByte()
        for (i in 0 until 8) padded[padded.size - 1 - i] = (bitLen ushr (8 * i)).toByte()
        val w = IntArray(64)
        for (chunk in padded.indices step 64) {
            for (i in 0 until 16) {
                val j = chunk + i * 4
                w[i] = ((padded[j].toInt() and 0xff) shl 24) or ((padded[j + 1].toInt() and 0xff) shl 16) or ((padded[j + 2].toInt() and 0xff) shl 8) or (padded[j + 3].toInt() and 0xff)
            }
            for (i in 16 until 64) {
                val s0 = w[i - 15].rotateRight(7) xor w[i - 15].rotateRight(18) xor (w[i - 15] ushr 3)
                val s1 = w[i - 2].rotateRight(17) xor w[i - 2].rotateRight(19) xor (w[i - 2] ushr 10)
                w[i] = w[i - 16] + s0 + w[i - 7] + s1
            }
            var a = h[0]; var b = h[1]; var c = h[2]; var d = h[3]; var e = h[4]; var f = h[5]; var g = h[6]; var hh = h[7]
            for (i in 0 until 64) {
                val t1 = hh + (e.rotateRight(6) xor e.rotateRight(11) xor e.rotateRight(25)) + ((e and f) xor (e.inv() and g)) + k[i] + w[i]
                val t2 = (a.rotateRight(2) xor a.rotateRight(13) xor a.rotateRight(22)) + ((a and b) xor (a and c) xor (b and c))
                hh = g; g = f; f = e; e = d + t1; d = c; c = b; b = a; a = t1 + t2
            }
            h[0] += a; h[1] += b; h[2] += c; h[3] += d; h[4] += e; h[5] += f; h[6] += g; h[7] += hh
        }
        val out = ByteArray(32)
        for (i in 0 until 8) for (j in 0 until 4) out[i * 4 + j] = (h[i] ushr (24 - 8 * j)).toByte()
        return out
    }

    /** From the browser's (or node's) cryptographic generator. */
    fun randomBelow(n: Int): Int {
        val buf = js("new Uint32Array(1)")
        val crypto = js("typeof globalThis !== 'undefined' && globalThis.crypto")
        if (crypto != null && crypto != false && crypto.getRandomValues != undefined) {
            crypto.getRandomValues(buf)
            return ((buf[0] as Number).toDouble() % n).toInt()
        }
        return (js("Math.random()") as Double * n).toInt()
    }

    /**
     * Where group [n] of [m] stands in [input]. JavaScript's matches carry no group places, so the same pattern is
     * run again from where [m] was found, stuck to that place ("y") and asked for its places ("d"): the same match.
     */
    fun groupRange(m: MatchResult, n: Int, regex: Regex, input: CharSequence): IntRange {
        val flags = "duy" + (if (RegexOption.IGNORE_CASE in regex.options) "i" else "") + (if (RegexOption.MULTILINE in regex.options) "m" else "")
        val pattern = regex.pattern
        val again: dynamic = js("new RegExp(pattern, flags)")
        again.lastIndex = m.range.first
        val found: dynamic = again.exec(input.toString())
        if (found == null) throw IllegalStateException("group $n not found again")
        val at: dynamic = found.indices[n]
        return (at[0] as Int) until (at[1] as Int)
    }

    /** JavaScript runs one thing at a time: a plain map is shared safely. */
    fun <K : Any, V : Any> sharedMap(): MutableMap<K, V> = HashMap()
}

/** Where group [n] of this match stands in [input], the text [regex] was searched in (eureferences-core's Platform.kt). */
internal fun MatchResult.group(n: Int, regex: Regex, input: CharSequence): IntRange = Platform.groupRange(this, n, regex, input)
