package com.eumeter.keys.core

import kotlin.math.ln

/**
 * PASSWORD HEALTH (2026-12-14): what the vault's own passwords say about
 * themselves, worked out on the device, in memory, each time it is asked.
 * Nothing here is written anywhere, no password and no hash of one leaves the
 * function that compares them, and nothing is sent: eusafe has no internet.
 * Whether a password is in known breaches is therefore not worked out here:
 * that is [Breach] (2026-12-15), which is off until the person switches it
 * on, is asked through another app, and whose answers the health page shows
 * beside these.
 *
 * What is looked at: every entry the person keeps ([VaultState.kept]: not
 * archived, not deleted, not a password only made and not yet saved) that
 * has something in its password slot, whatever its kind: logins, Wi-Fi,
 * servers, plain passwords. PINs and other hidden fields are not judged.
 *
 * The rules are modest on purpose, and every verdict carries its figures
 * ([Verdict]) so the page can say why.
 */
object Health {
    /** Under this many bits (by [judge]'s count) a password is called weak. */
    const val WEAK_BITS = 60

    /** The sizes of the sets a password draws on, as counted. */
    const val LOWER = 26
    const val UPPER = 26
    const val DIGITS = 10
    /** The printable ASCII characters that are no letter or digit, the space among them. */
    const val SYMBOLS = 33
    /** Anything else (é, ß, 字): counted as a set of 100, which is generous to the password. */
    const val OTHER = 100

    /**
     * How one password was judged.
     *
     *   bits = counted × log2(pool)
     *
     * [length] is its characters; [counted] is the same with every run of
     * three or more (the same character again, or neighbours in the alphabet,
     * the digits or a keyboard row, either way: "aaaa", "1234", "qwerty",
     * "cba") counted as ONE character; [pool] is the sum of the sets it draws
     * on ([sets] names them). It is an UPPER bound: a dictionary word scores
     * as if its letters were random, so a password called fine here may still
     * be guessable, and one called weak certainly is.
     */
    class Verdict(val length: Int, val counted: Int, val sets: List<String>, val pool: Int, val bits: Int, val common: Boolean) {
        val weak: Boolean get() = common || bits < WEAK_BITS
        /** Why, with the figures: for the page. */
        val why: String get() = buildString {
            val length = this@Verdict.length                  // not the builder's own
            append(if (length == 1) "1 character" else "$length characters")
            if (counted != length) append(", counted as $counted (runs like aaaa, 1234 or qwerty count once)")
            append(" from ").append(sets.joinToString(" + ")).append(" (a set of $pool): at most $bits bits")
            if (bits < WEAK_BITS) append(", under the $WEAK_BITS eusafe asks for")
            if (common) append(". It is also one of the most used passwords there are, which are tried first")
            append('.')
        }
    }

    fun judge(password: String): Verdict {
        var lower = false; var upper = false; var digit = false; var symbol = false; var other = false
        for (c in password) when {
            c in 'a'..'z' -> lower = true
            c in 'A'..'Z' -> upper = true
            c in '0'..'9' -> digit = true
            c.code in 32..126 -> symbol = true
            else -> other = true
        }
        val sets = listOfNotNull("lowercase".takeIf { lower }, "capitals".takeIf { upper }, "digits".takeIf { digit }, "symbols".takeIf { symbol }, "other letters".takeIf { other })
        val pool = (if (lower) LOWER else 0) + (if (upper) UPPER else 0) + (if (digit) DIGITS else 0) + (if (symbol) SYMBOLS else 0) + (if (other) OTHER else 0)
        val counted = counted(password)
        val bits = if (pool <= 1 || counted == 0) 0 else (counted * ln(pool.toDouble()) / ln(2.0)).toInt()
        return Verdict(password.length, counted, sets, pool, bits, isCommon(password))
    }

    private val ROWS = listOf("abcdefghijklmnopqrstuvwxyz", "0123456789", "1234567890", "qwertyuiop", "asdfghjkl", "zxcvbnm", "qwertzuiop", "azertyuiop")

    /**
     * Every way [b] follows [a]: 0 for the same character, ±(row + 1) for a neighbour in that row. Empty for neither.
     * (Two letters can be neighbours in more than one row: o then p is the alphabet and the top row of a keyboard.)
     */
    private fun steps(a: Char, b: Char): Set<Int> {
        val x = a.lowercaseChar(); val y = b.lowercaseChar()
        if (x == y) return setOf(0)
        val out = HashSet<Int>()
        for ((n, row) in ROWS.withIndex()) {
            val i = row.indexOf(x); if (i < 0) continue
            if (i + 1 < row.length && row[i + 1] == y) out += n + 1
            if (i > 0 && row[i - 1] == y) out += -(n + 1)
        }
        return out
    }

    /** The length with every run of three or more counted as one character. */
    fun counted(password: String): Int {
        var total = 0
        var i = 0
        while (i < password.length) {
            // the longest stretch from here in which every step is of one and the same kind
            var j = i
            var kinds: Set<Int>? = null
            while (j + 1 < password.length) {
                val s = steps(password[j], password[j + 1])
                val both = if (kinds == null) s else kinds intersect s
                if (both.isEmpty()) break
                kinds = both
                j++
            }
            total += 1
            i = if (j - i + 1 >= 3) j + 1 else i + 1
        }
        return total
    }

    /**
     * The short list of passwords that head every published count of the
     * most used ones. A password is "common" when it is one of them as it
     * stands, or once up to four digits or symbols at its end are taken off
     * ("password1!", "qwerty123"). Not a breach check: a list of forty-odd,
     * carried in the app.
     */
    val COMMON: Set<String> = setOf(
        "password", "passwort", "motdepasse", "123456", "1234567", "12345678", "123456789", "1234567890", "12345", "1234", "111111", "000000",
        "123123", "654321", "666666", "121212", "qwerty", "qwertz", "azerty", "qwertyuiop", "asdfgh", "asdfghjkl", "zxcvbnm", "qazwsx", "1q2w3e4r",
        "1qaz2wsx", "abc123", "abcd1234", "letmein", "welcome", "admin", "administrator", "root", "login", "master", "monkey", "dragon", "iloveyou",
        "sunshine", "princess", "football", "baseball", "superman", "batman", "shadow", "michael", "trustno1", "passw0rd", "p@ssw0rd", "p@ssword",
        "changeme", "secret", "hello", "freedom", "whatever", "starwars", "test", "guest", "default",
    )

    fun isCommon(password: String): Boolean {
        val p = password.lowercase()
        if (p in COMMON) return true
        var end = p.length
        while (end > 0 && p.length - end < 4 && !p[end - 1].isLetter()) end--
        return end < p.length && p.substring(0, end) in COMMON
    }

    /** When the entry's password became what it is now: the first of its latest versions, in a row, that carry it. */
    fun changedAt(h: EntryHistory): Long {
        val now = h.current.password
        var at = h.current.at
        for (v in h.versions.asReversed()) {
            if (v.deleted) continue
            if (v.password != now) break
            at = v.at
        }
        return at
    }

    class Weak(val entry: EntryHistory, val verdict: Verdict)
    class Old(val entry: EntryHistory, val since: Long)

    class Report(
        /** How many passwords were looked at. */
        val checked: Int,
        /** Each list: two or more entries with the very same password. The largest group first, the most recently changed first inside. */
        val reused: List<List<EntryHistory>>,
        /** The weakest first. */
        val weak: List<Weak>,
        /** Not changed for the time asked about, the longest first. Empty when that is off. */
        val old: List<Old>,
        /** Passwords eusafe made for a site and holds, not yet saved as a login. */
        val made: Int,
    ) {
        val reusedEntries: Int get() = reused.sumOf { it.size }
        /** True when the page has something to say that the person may want to act on. */
        val anything: Boolean get() = reused.isNotEmpty() || weak.isNotEmpty() || old.isNotEmpty()
        /** For home's one plain line: "3 reused · 1 weak". */
        val line: String get() = listOfNotNull(
            "$reusedEntries reused".takeIf { reused.isNotEmpty() }, "${weak.size} weak".takeIf { weak.isNotEmpty() },
            "${old.size} not changed for long".takeIf { old.isNotEmpty() },
        ).joinToString(" · ")
    }

    const val YEAR_MS = 365L * 24 * 3600 * 1000

    /** [oldYears] 0: age is not looked at. */
    fun report(state: VaultState, now: Long, oldYears: Int = 0): Report {
        val judged = state.kept.filter { it.current.password.isNotEmpty() }
        // Compared as the strings they are, in this map, which is gone when this returns. No hash is taken: there is nothing to keep.
        val reused = judged.groupBy { it.current.password }.values.filter { it.size > 1 }
            .map { g -> g.sortedByDescending { it.current.at } }
            .sortedWith(compareByDescending<List<EntryHistory>> { it.size }.thenByDescending { it.first().current.at })
        val weak = judged.map { Weak(it, judge(it.current.password)) }.filter { it.verdict.weak }
            .sortedWith(compareBy<Weak> { !it.verdict.common }.thenBy { it.verdict.bits }.thenByDescending { it.entry.current.at })
        val old = if (oldYears <= 0) emptyList() else judged.map { Old(it, changedAt(it)) }.filter { now - it.since >= oldYears * YEAR_MS }.sortedBy { it.since }
        return Report(judged.size, reused, weak, old, state.made.size)
    }

    /** The times offered for "not changed for": 0 is off. */
    val OLD_CHOICES = listOf(0, 1, 2, 3, 5)
}
