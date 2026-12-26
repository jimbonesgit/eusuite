// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.words

import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * ONE HAND'S OWN KEY MISTAKES, AS COUNTS OF KEY AGAINST KEY (Jim, 2026-12-25: "Everyone has their own common key errors
 * and mistakes, learning which key mistakes are common and correcting accordingly would be fantastic").
 *
 * The pairs ([MistakeStore]) remember a slip in one word. This is the pattern behind them: how often this hand hits m
 * when n was meant, leaves out an e, types a double letter once or a single one twice, or swaps two neighbours. So a
 * word it never mistyped before is put right too. One [Habits] is one keyboard held one way ([EuHabits.place]): the
 * finger's habits are the keyboard's and the hand's, not the language's, so two languages on one keyboard share them.
 *
 * WHAT IS KEPT ([text]): for a letter, how often it was meant; for a slip, how often it was made; and how far off the
 * middle of its keys the finger lands on average ([Lean]). Never a word, never an order, never a time: from the counts
 * nothing typed can be read back.
 *
 * WHAT IS LEARNT ([learn]): from a word that was committed and the letters that were hit for it. At most two slips apart
 * or it is not a slip but another word. A stray letter teaches nothing. What the person put right with their own hand
 * counts full, what the keyboard put right and the person let stand counts half.
 *
 * HABITS FADE: every time a letter is meant, all that is counted for it shrinks by one part in [Rule.window]. A habit
 * given up is gone after some hundreds of that letter; nothing has to be forgotten by hand.
 *
 * WHAT IS A HABIT ([active]): a slip made at least [Rule.atLeast] times, and, at the low end of what so few counts can
 * say ([Rule.doubt]), clearly more often ([Rule.over]) than such slips are made by anyone, and than THIS hand makes
 * them on the whole. A hurried hand that slips everywhere alike has no habit, and nothing changes for it.
 *
 * WHAT A HABIT DOES ([points]): HeliBoard's engine gives each candidate a score; one that the habits explain gets more,
 * by how many times likelier the habit makes that slip, in the engine's own measure. Only when what was typed is no word
 * (the caller sees to that); with no habit nothing is touched at all.
 *
 * Pure Kotlin, no Android; what it is worth is measured by tests/habits_bench.sh. The keyboard's side is [EuHabits].
 */
class Habits(val rule: Rule = Rule()) {
    data class Rule(
        /** In letters: how long a count lasts. */
        val window: Double = 600.0,
        val atLeast: Double = 4.0, val doubt: Double = 1.0, val over: Double = 1.5,
        /**
         * Times the engine's own measure of likelihood. The points decide the order of the candidates and, but for
         * a neighbouring key, how sure the keyboard is of the first of them, so whether it corrects by itself. The bench chose: with more, a new habit
         * pushed other right words aside, and more names that no dictionary has were changed.
         */
        val weight: Double = 2.0,
        /**
         * The price of moving the touches ([Lean]): the engine is then surer of everything, of a wrong guess too, and
         * would change more names no dictionary has. So a word whose touches were moved has to be better than the usual
         * limit before the keyboard corrects by itself, by this much for each key width it was moved on average.
         */
        val stricter: Double = 0.2,
        /** No slip is believed to be more than e to this many times likelier than usual. */
        val most: Double = 4.0,
    )

    /** The kinds of slip, and how often a hand without habits makes each. */
    enum class Kind(val text: String, val usual: Double) {
        /** [Slip.other] was hit for [Slip.meant]. */ HIT("hit", 0.004),
        /** [Slip.meant] was left out. */ LEFT("left", 0.006),
        /** [Slip.meant] was typed twice. */ TWICE("twice", 0.004),
        /** A double letter was typed once: counted for all letters together ([ANY]), there are few doubles. */ ONCE("once", 0.02),
        /** [Slip.meant] then [Slip.other] were typed the other way round. */ SWAP("swap", 0.004);
        companion object { fun of(s: String) = entries.firstOrNull { it.text == s } }
    }
    data class Slip(val kind: Kind, val meant: Char, val other: Char)

    /** What is counted of one letter, of all doubled letters or of one pair: how often it was meant, and the slips made at it. */
    private class Row(var meant: Double = 0.0) { val slips = HashMap<Slip, Double>() }
    private val letters = HashMap<Char, Row>()
    private val doubles = Row()
    /** Only pairs that were swapped at least once are followed. */
    private val pairs = HashMap<Pair<Char, Char>, Row>()
    private val off = HashSet<Slip>()
    /** How far off the middle of the keys this hand lands ([Lean]); it is in the same file. */
    val lean = Lean()
    private var found: Map<Slip, Double>? = null

    private fun row(s: Slip): Row? = when (s.kind) { Kind.ONCE -> doubles; Kind.SWAP -> pairs[s.meant to s.other]; else -> letters[s.meant] }
    private fun Row.again(w: Double) { val k = 1 - w / rule.window; meant = meant * k + w; for (e in slips) e.setValue(e.value * k) }

    /**
     * [typed] was hit and [meant] is what it became ([typed] itself when it was right). [weight]: 1, or less for what is
     * less sure. [partial]: [typed] may be only the beginning of the word, taken back in the middle of it ("wom", then
     * "won"): it is held against the beginning of [meant] it fits best. False when it taught nothing.
     */
    fun learn(typed: String, meant: String, weight: Double = 1.0, partial: Boolean = false): Boolean {
        var m = plain(meant); val t = plain(typed)
        var slips = between(t, m)
        if (partial && t.length >= 2) for (n in maxOf(2, t.length - 1)..minOf(m.length - 1, t.length + 1)) {
            val s = between(t, plain(meant).take(n)) ?: continue
            if (slips == null || s.size < slips.size) { slips = s; m = plain(meant).take(n) }
        }
        if (slips == null) return false
        found = null
        for (i in m.indices) {
            (letters[m[i]] ?: if (letters.size < MOST_LETTERS) Row().also { r -> letters[m[i]] = r } else null)?.again(weight)
            if (i > 0) if (m[i] == m[i - 1]) doubles.again(weight) else pairs[m[i - 1] to m[i]]?.again(weight)
        }
        for (s in slips) {
            val r = row(s) ?: if (s.kind == Kind.SWAP && pairs.size < MOST_PAIRS) Row(weight).also { pairs[s.meant to s.other] = it } else continue
            r.slips[s] = (r.slips[s] ?: 0.0) + weight
        }
        return true
    }

    /** The habits there are, each with how much likelier than usual it makes its slip (as a natural logarithm). */
    private fun found(): Map<Slip, Double> = found ?: HashMap<Slip, Double>().also { out ->
        for ((rows, kinds) in listOf(letters.values to listOf(Kind.HIT, Kind.LEFT, Kind.TWICE), listOf(doubles) to listOf(Kind.ONCE), pairs.values to listOf(Kind.SWAP))) {
            val meant = rows.sumOf { it.meant }
            for (kind in kinds) {
                // what this hand does on the whole: a letter has about four neighbours it may be hit for. (Pairs are only
                // followed once swapped, and the doubles are one whole already: nothing there to compare with.)
                val whole = if (kind == Kind.SWAP || kind == Kind.ONCE || meant <= 0) 0.0 else
                    rows.sumOf { r -> r.slips.entries.sumOf { if (it.key.kind == kind) it.value else 0.0 } } / meant / (if (kind == Kind.HIT) 4 else 1)
                val usual = maxOf(kind.usual, whole)
                for (r in rows) for ((s, c) in r.slips) {
                    if (s.kind != kind || c < rule.atLeast) continue
                    val sure = (c - rule.doubt * sqrt(c)) / r.meant
                    if (sure >= rule.over * usual) out[s] = minOf(rule.most, ln(sure / usual))
                }
            }
        }
        found = out
    }

    /** The habits that are used: those there are and that the person has not switched off, as [points] wants them. */
    fun active(): Map<Slip, Double> = found().filterKeys { it !in off }

    /** For the page: a habit, how often of how many times it could have been made (as they count now), and its switch. */
    data class Said(val slip: Slip, val times: Double, val meant: Double, val off: Boolean) { val share get() = if (meant > 0) times / meant else 0.0 }
    /** Every habit there is, and whatever was switched off; the most frequent first. */
    fun said(): List<Said> = (found().keys + off).mapNotNull { s -> row(s)?.let { r -> Said(s, r.slips[s] ?: 0.0, r.meant, s in off) } }
        .sortedWith(compareByDescending<Said> { it.share }.thenBy { it.slip.kind }.thenBy { it.slip.meant }.thenBy { it.slip.other })
    /** How many letters are counted, all told. */
    fun meant(): Double = letters.values.sumOf { it.meant }

    fun switch(s: Slip, on: Boolean) { if (on) off -= s else off += s }
    /** The slip is counted from nothing again; it is a habit again only when it is made again. */
    fun forget(s: Slip) { row(s)?.slips?.remove(s); off -= s; found = null }

    /** The counts as a plain file a person can read: one line for each letter, pair and slip, and one for the doubles. */
    fun text(): String = buildString {
        append(HEAD).append('\n')
        fun n(d: Double) = String.format(Locale.ROOT, "%.3f", d)
        for ((c, r) in letters.entries.sortedBy { it.key }) append("letter,$c,,").append(n(r.meant)).append(",\n")
        if (doubles.meant > 0) append("double,$ANY,,").append(n(doubles.meant)).append(",\n")
        for ((p, r) in pairs.entries.sortedBy { "${it.key}" }) append("pair,${p.first},${p.second},").append(n(r.meant)).append(",\n")
        for (r in (letters.values + doubles + pairs.values)) for ((s, c) in r.slips.entries.sortedBy { "${it.key}" })
            if (c >= 0.05 || s in off) append("${s.kind.text},${s.meant},${s.other},").append(n(c)).append(if (s in off) ",off\n" else ",\n")
        append(lean.text())
    }

    companion object {
        const val HEAD = "what,meant,typed,times,switch"
        /** What the keyboard put right and the person let stand counts this much: it may have been wrong and not seen. */
        const val HALF = 0.5
        const val MOST_LENGTH = 32          // as for the pairs
        const val MOST_LETTERS = 120
        /** In the place of a letter: whichever letter. */
        const val ANY = '*'
        private val ONE_OF_TWO = Slip(Kind.ONCE, ANY, ANY)
        const val MOST_PAIRS = 400
        /** A file is never longer than this. */
        const val MOST_BYTES = 256 * 1024L
        // HeliBoard's own scoring (jni/src/suggest/policyimpl/typing): a cost is taken off 1 after dividing by the most it
        // could be, LANGUAGE + PER_LETTER for each letter, and the rest times SCALE is the score. PER_NAT is what one
        // natural logarithm of likelihood costs there: its word frequencies are 255 steps of a factor 1.15, times 1.1214.
        private const val PER_NAT = 0.0315
        private const val LANGUAGE = 1.1214
        private const val PER_LETTER = 0.1
        private const val SCALE = 1_000_000

        /**
         * How much likelier the [active] habits make it that [word] was meant when [typed] was typed, in the
         * engine's measure ([Rule.weight] times this is added); 0 when they say nothing about it, and also when anything
         * else than habits would have had to happen: a guess on top of a habit is what turned names into words.
         *
         * With [near] (whether two keys are neighbours) a neighbour hit for a neighbour adds nothing: that is what is asked
         * for how sure the keyboard is of a word. The engine has weighed a near miss itself, and a habit of it on top only
         * changed names; it still decides which word stands first.
         */
        fun points(active: Map<Slip, Double>, typed: String, word: String, near: ((Char, Char) -> Boolean)? = null): Int {
            if (active.isEmpty() || ' ' in word) return 0
            val slips = between(plain(typed), plain(word)) ?: return 0
            val n = slips.sumOf { s -> (active[s] ?: return 0).takeUnless { s.kind == Kind.HIT && near?.invoke(s.meant, s.other) == true } ?: 0.0 }
            return (n * PER_NAT / (LANGUAGE + PER_LETTER * typed.length) * SCALE).toInt()
        }

        /** What [text] wrote. A line that is not one of its own is skipped; whatever else is wrong, it is a [Habits] with less in it. */
        fun read(text: String, rule: Rule = Rule()): Habits = Habits(rule).apply {
            for (line in text.lineSequence()) {
                val f = line.split(','); if (f.size != 5 || f[1].length != 1) continue
                if (f[0] == "across" || f[0] == "down") { if (f[1][0] == ANY) lean.read(f[0], f[2].toDoubleOrNull() ?: continue, f[3].toDoubleOrNull() ?: continue); continue }
                fun ok(c: Char) = c.isLetter() || (c == ANY && (f[0] == "double" || f[0] == Kind.ONCE.text))
                if (!ok(f[1][0])) continue
                val c = f[1][0]; val n = f[3].toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }?.coerceAtMost(rule.window) ?: continue
                when (f[0]) {
                    "letter" -> if (letters.size < MOST_LETTERS) letters.getOrPut(c) { Row() }.meant = n
                    "double" -> doubles.meant = n
                    "pair" -> if (f[2].length == 1 && f[2][0].isLetter() && pairs.size < MOST_PAIRS) pairs.getOrPut(c to f[2][0]) { Row() }.meant = n
                    else -> {
                        val s = Slip(Kind.of(f[0]) ?: continue, c, f[2].singleOrNull()?.takeIf(::ok) ?: continue)
                        val r = row(s) ?: continue
                        r.slips[s] = minOf(n, r.meant); if (f[4] == "off") off += s
                    }
                }
            }
        }

        /** The letters as keys: small, without their accents (an accent is another matter, HeliBoard's own), nothing but letters. */
        fun plain(s: String): String = Normalizer.normalize(s.lowercase(Locale.ROOT), Normalizer.Form.NFD).filter { it.isLetter() }

        /** The slips that make [m] into [t] (both [plain]): none, one or two; null when they are further apart, or a letter was typed that belongs nowhere. */
        fun between(t: String, m: String): List<Slip>? {
            if (t.length < 2 || m.length < 2 || t.length > MOST_LENGTH || m.length > MOST_LENGTH || abs(t.length - m.length) > 2) return null
            if (t == m) return emptyList()
            val d = Array(m.length + 1) { IntArray(t.length + 1) }
            for (i in 0..m.length) d[i][0] = i
            for (j in 0..t.length) d[0][j] = j
            for (i in 1..m.length) for (j in 1..t.length) {
                var v = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + if (m[i - 1] == t[j - 1]) 0 else 1)
                if (swapped(t, m, i, j)) v = minOf(v, d[i - 2][j - 2] + 1)
                d[i][j] = v
            }
            if (d[m.length][t.length] > 2) return null
            val out = ArrayList<Slip>(2)
            var i = m.length; var j = t.length
            while (i > 0 || j > 0) {
                val v = d[i][j]
                if (i > 0 && j > 0 && m[i - 1] == t[j - 1] && d[i - 1][j - 1] == v) { i--; j--; continue }
                if (swapped(t, m, i, j) && d[i - 2][j - 2] + 1 == v) { out += Slip(Kind.SWAP, m[i - 2], m[i - 1]); i -= 2; j -= 2; continue }
                if (i > 0 && j > 0 && d[i - 1][j - 1] + 1 == v) { out += Slip(Kind.HIT, m[i - 1], t[j - 1]); i--; j--; continue }
                if (i > 0 && d[i - 1][j] + 1 == v) {
                    val twin = (i > 1 && m[i - 2] == m[i - 1]) || (i < m.length && m[i] == m[i - 1])
                    out += if (twin) ONE_OF_TWO else Slip(Kind.LEFT, m[i - 1], m[i - 1]); i--; continue
                }
                val twin = (j > 1 && t[j - 2] == t[j - 1]) || (j < t.length && t[j] == t[j - 1])
                if (!twin) return null
                out += Slip(Kind.TWICE, t[j - 1], t[j - 1]); j--
            }
            return out
        }

        private fun swapped(t: String, m: String, i: Int, j: Int) =
            i > 1 && j > 1 && m[i - 1] == t[j - 2] && m[i - 2] == t[j - 1] && m[i - 1] != m[i - 2]
    }
}
