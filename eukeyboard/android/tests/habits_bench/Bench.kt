// SPDX-License-Identifier: GPL-3.0-only
package habits

import android.graphics.Rect
import com.android.inputmethod.keyboard.ProximityInfo
import com.android.inputmethod.latin.BinaryDictionary
import com.android.inputmethod.latin.utils.BinaryDictionaryUtils
import com.eumeter.eukeyboard.words.Habits
import com.eumeter.eukeyboard.words.Lean
import helium314.keyboard.keyboard.Key
import helium314.keyboard.keyboard.internal.TouchPositionCorrection
import java.util.Locale
import java.util.Random
import kotlin.math.pow

const val W = 1080; const val KW = 108; const val RH = 156
class Board(val rows: List<String>) {
    val keys = ArrayList<Key>(); val by = HashMap<Char, Key>()
    init {
        rows.forEachIndexed { r, row ->
            val x0 = (W - row.length * KW) / 2
            row.forEachIndexed { i, c ->
                val x = x0 + i * KW; val y = 10 + r * RH
                // a letter at the edge of a row is hit to the edge of the keyboard (Key.markAsLeftEdge, markAsRightEdge), but not beside shift and delete
                val l = if (i == 0 && r < 2) 0 else x; val rr = if (i == row.length - 1 && r < 2) W else x + KW
                Key(c.code, x + 5, y + 10, KW - 10, RH - 20, Rect(l, y, rr, y + RH)).let { keys += it; by[c] = it }
            }
        }
        keys += Key(','.code, 270, 488, 98, 136, Rect(265, 478, 373, 634))
        keys += Key(' '.code, 378, 488, 422, 136, Rect(373, 478, 805, 634))
        keys += Key('.'.code, 810, 488, 98, 136, Rect(805, 478, 913, 634))
    }
    // HeliBoard's own correction of touches, res/values/touch-position-correction.xml
    val info = ProximityInfo(32, 16, W, 644, KW, RH, keys,   // the commonest key with its gap (KeyboardParams.updateHistogram)
        TouchPositionCorrection().apply {
        load(arrayOf("0.0038756", "-0.0005677", "0.1577026", "-0.0236678", "0.0381731", "0.1529972", "-0.0086827", "0.0880847", "0.1522819")) })
    fun cx(c: Char) = by.getValue(c).let { it.x + it.width / 2.0 }
    fun cy(c: Char) = by.getValue(c).let { it.y + it.height / 2.0 }
    fun near(a: Char, c: Char) = kotlin.math.abs(cx(a) - cx(c)) <= 1.3 * KW && kotlin.math.abs(cy(a) - cy(c)) <= 1.3 * RH
    fun at(x: Double, y: Double): Char = by.entries.firstOrNull { it.value.hitBox.run { x >= left && x < right && y >= top && y < bottom } }?.key
        ?: by.entries.minBy { (cx(it.key) - x).pow(2) + (cy(it.key) - y).pow(2) }.key
}

/** One made-up person: how the finger lands, and what it does with the letters. All shares are of the times it could happen. */
class Person(
    val name: String, val sd: Double = 0.17, val lean: Pair<Double, Double> = 0.0 to 0.0,
    val keyLean: Map<Char, Pair<Double, Double>> = emptyMap(),
    val left: Map<Char, Double> = emptyMap(), val once: Double = 0.0, val twice: Map<Char, Double> = emptyMap(),
    val swap: Map<String, Double> = emptyMap(), val other: Map<String, Double> = emptyMap(), val noise: Double = 0.004,
)

class Typed(val word: String, val xs: IntArray, val ys: IntArray)

fun type(p: Person, b: Board, meant: String, r: Random): Typed {
    val s = StringBuilder(Habits.plain(meant))
    fun hit(q: Double) = r.nextDouble() < q
    var i = 0
    while (i < s.length) {                                   // what the hand does with the letters
        val c = s[i]
        val double = i + 1 < s.length && s[i + 1] == c
        if (i + 1 < s.length && !double && hit((p.swap["$c${s[i + 1]}"] ?: 0.0) + p.noise / 2)) { s.setCharAt(i, s[i + 1]); s.setCharAt(i + 1, c); i += 2; continue }
        if (double && hit(p.once)) { s.deleteCharAt(i); i++; continue }
        if (s.length > 2 && hit((p.left[c] ?: 0.0) + p.noise / 2)) { s.deleteCharAt(i); continue }
        if (hit((p.twice[c] ?: 0.0) + p.noise / 4)) { s.insert(i, c); i += 2; continue }
        for ((k, q) in p.other) if (k[0] == c && hit(q)) s.setCharAt(i, k[1])
        i++
    }
    val xs = IntArray(s.length); val ys = IntArray(s.length)
    for (j in s.indices) {                                   // where the finger lands, and so which key it is
        val c = s[j]; val l = p.keyLean[c] ?: (0.0 to 0.0)
        val x = (b.cx(c) + (r.nextGaussian() * p.sd + p.lean.first + l.first) * KW).coerceIn(0.0, W - 1.0)
        val y = (b.cy(c) + (r.nextGaussian() * p.sd * 0.8 + p.lean.second + l.second) * RH).coerceIn(0.0, 10.0 + 3 * RH - 1)
        s.setCharAt(j, b.at(x, y)); xs[j] = x.toInt(); ys[j] = y.toInt()
    }
    return Typed(s.toString(), xs, ys)
}

/**
 * One word typed: what was meant, which keys were hit and where, and what HeliBoard's engine answers to that (as its Java
 * side asks it). For the slips the answer does not depend on what is learnt, so it is asked once and every arm of the
 * bench decides on the same; for the leaning of the hand it is asked again with the touches moved ([leaning]).
 */
class Case(val meant: String, val name: Boolean, val typed: String, val known: Boolean, val list: List<BinaryDictionary.Info>, val xs: IntArray, val ys: IntArray, val before: String?) {
    /** Whether two keys are neighbours on the keyboard it was typed on. */
    var near: (Char, Char) -> Boolean = { _, _ -> false }
    /** How far its touches were moved, in parts of a key. */
    var away = 0.0
}

private fun ask(d: BinaryDictionary, b: Board, w: String, xs: IntArray, ys: IntArray, before: String?) =
    d.suggestions(w, xs, ys, before, b.info.nativeProximityInfo).sortedByDescending { it.score }

fun case(d: BinaryDictionary, b: Board, p: Person, meant: String, name: Boolean, before: String?, r: Random, asked: Boolean): Case {
    val t = type(p, b, meant, r)
    return Case(meant, name, t.word, d.probability(t.word) >= 0, if (asked) ask(d, b, t.word, t.xs, t.ys, before) else emptyList(), t.xs, t.ys, before)
}

/** The case as the engine sees it when each touch is moved back by what the hand is off (EuHabits.touches). */
fun leaning(c: Case, d: BinaryDictionary, b: Board, l: Lean): Case = if (l.away == 0.0) c else {
    val xs = c.xs.clone(); val ys = c.ys.clone()
    val (dx, dy) = l.off
    for (i in c.typed.indices) { xs[i] = (xs[i] - dx * KW).toInt().coerceIn(0, W - 1); ys[i] = (ys[i] - dy * RH).toInt().coerceIn(0, 10 + 3 * RH - 1) }
    Case(c.meant, c.name, c.typed, c.known, ask(d, b, c.typed, xs, ys, c.before), c.xs, c.ys, c.before)
}

/** Learnt from a word typed right: where the finger came down for each letter, against where HeliBoard's engine expects it. */
fun touched(c: Case, b: Board, l: Lean) { for (i in c.typed.indices) { val k = c.typed[i]; l.touched((c.xs[i] - b.cx(k)) / KW, (c.ys[i] - b.cy(k)) / RH - ENGINE_DOWN[b.rows.indexOfFirst { k in it }]) } }
val ENGINE_DOWN = doubleArrayOf(-0.0005677, 0.0381731, 0.0880847)

/** What stands first on the strip, and what the space bar leaves: Suggest.kt's rules for a word typed letter by letter. */
class Decided(val list: List<String>, val word: String)
val THRESHOLD = 0.5f - 0.5f * 0.24.pow(0.33).toFloat()       // SettingsValues: the confidence "modest", as installed

fun decide(c: Case, h: Habits?): Decided {
    class One(val word: String, val score: Int, val type: Int, val more: Int, val surer: Int)
    val rule = h?.rule ?: Habits.Rule()
    val on = if (h == null || c.known) emptyMap() else h.active()
    var list = c.list.map { One(it.word, it.score, it.type, Habits.points(on, c.typed, it.word), Habits.points(on, c.typed, it.word, c.near)) }
    if (on.isNotEmpty()) list = list.sortedByDescending { it.score + rule.weight * it.more }
    val rest = list.filter { it.word != c.typed }
    val first = rest.firstOrNull()
    // AutoCorrectionUtils.suggestionExceedsThreshold: a word the dictionary itself lists as the correction of what was typed; else by score
    fun sure() = BinaryDictionaryUtils.calcNormalizedScore(c.typed, first!!.word, minOf(Int.MAX_VALUE.toLong(), first.score + (rule.weight * first.surer).toLong()).toInt()) - rule.stricter * c.away
    val corrects = !c.known && first != null && (first.type and 0xFF == 3 || first.type and 0x10000000 != 0 && sure() >= THRESHOLD)
    return Decided(rest.map { it.word }, if (corrects) first!!.word else c.typed)
}

class Text(val d: BinaryDictionary, b: Board) {
    private val usable: List<Pair<String, Int>> = d.words().mapNotNull { w ->
        val p = d.probability(w)
        if (p < 60 || w.length !in 2..14 || w.any { !it.isLetter() } || w != w.lowercase() || Habits.plain(w).any { it !in b.by }) null else w to p
    }.sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first }).take(30000)
    private fun part(test: Boolean, power: Double) = usable.filter { (it.first.hashCode() * 31 ushr 3) % 2 == (if (test) 1 else 0) }.let { l ->
        var sum = 0.0; val c = DoubleArray(l.size) { sum += 1.15.pow(power * (l[it].second - 200)); sum }; l to c }
    // the words learnt from come as often as in text; those of the test are other words, and rarer ones have more of a say
    // (the commonest are soon put right by the pairs a person corrects, MistakeStore, whatever this does)
    private val halves = listOf(part(false, 1.0), part(true, 0.5))
    val size get() = usable.size
    /** A word by how common it is, from the half that is learnt from or the half kept for the test. */
    fun word(test: Boolean, r: Random): String { val (l, c) = halves[if (test) 1 else 0]; val x = r.nextDouble() * c.last(); return l[c.binarySearch(x).let { if (it < 0) -it - 1 else it }.coerceAtMost(l.size - 1)].first }
    /** A name no dictionary has. */
    fun name(r: Random): String { while (true) { val v = "aeiou"; val k = "bdfgklmnprstvz"; val s = buildString { repeat(2 + r.nextInt(2)) { append(k[r.nextInt(k.length)]); append(v[r.nextInt(5)]) }; if (r.nextBoolean()) append(k[r.nextInt(k.length)]) }; if (d.probability(s) < 0) return s } }
}

class Score { var real = 0; var realChanged = 0; var words = 0; var slips = 0; var right = 0; var first = 0; var three = 0; var wrong = 0; var spoilt = 0; var plain = 0; var names = 0; var spoiltNames = 0
    operator fun plusAssign(o: Score) { real += o.real; realChanged += o.realChanged; words += o.words; slips += o.slips; right += o.right; first += o.first; three += o.three; wrong += o.wrong; spoilt += o.spoilt; plain += o.plain; names += o.names; spoiltNames += o.spoiltNames } }

fun same(a: String, b: String) = Habits.plain(a) == Habits.plain(b)

private fun file(name: String) = System.getProperty("habits.keep")?.let { java.io.File(it, name) }
private fun answers(f: java.io.File?, like: List<Case>, make: () -> List<Case>): List<Case> {
    if (f != null && f.isFile) return like.zip(f.readLines()) { c, l -> l.split('\t').let { s -> check(s[0] == c.typed)
        Case(c.meant, c.name, c.typed, c.known, s[1].split('|').filter { it.isNotEmpty() }.map { e -> e.split('^').let { BinaryDictionary.Info(it[0], it[1].toInt(), it[2].toInt()) } }, c.xs, c.ys, c.before).also { n -> n.near = c.near } } }
    return make().also { l -> if (f != null) { f.parentFile.mkdirs(); f.writeText(l.joinToString("\n") { c -> c.typed + "\t" + c.list.joinToString("|") { "${it.word}^${it.score}^${it.type}" } }) } }
}
fun moved(id: String, cases: List<Case>, d: BinaryDictionary, b: Board, l: Lean): List<Case> = answers(file("$id-moved"), cases) { cases.map { leaning(it, d, b, l) } }
    .map { c -> Case(c.meant, c.name, c.typed, c.known, c.list, c.xs, c.ys, c.before).also { it.away = l.away; it.near = b::near } }

/** The cases of one person; the engine's answers are kept in a file between runs when -Dhabits.keep names a folder (asking is the slow part). */
fun cases(id: String, p: Person, b: Board, x: Text, test: Boolean, n: Int, seed: Long): List<Case> =
    answers(file("$id-$seed-$n"), make(p, b, x, test, n, Random(seed), false)) { make(p, b, x, test, n, Random(seed), true) }

private fun make(p: Person, b: Board, x: Text, test: Boolean, n: Int, r: Random, asked: Boolean): List<Case> = made(p, b, x, test, n, r, asked).onEach { it.near = b::near }
private fun made(p: Person, b: Board, x: Text, test: Boolean, n: Int, r: Random, asked: Boolean): List<Case> {
    var before: String? = null
    return List(n) { val name = r.nextInt(if (test) 3 else 40) == 0      // one in three in the test, so that there are enough of them to count
       ; val m = if (name) x.name(r) else x.word(test, r); case(x.d, b, p, m, name, before, r, asked).also { before = m } }
}

fun learn(c: Case, h: Habits, r: Random) {
    val got = decide(c, h).word; val seen = r.nextDouble() < 0.7
    when {
        same(got, c.meant) -> h.learn(c.typed, got, if (same(c.typed, got)) 1.0 else Habits.HALF)       // right: as typed, or put right by the keyboard
        seen -> h.learn(c.typed, c.meant, 1.0)                                                    // wrong and seen: put right by hand
        else -> h.learn(c.typed, got, if (same(c.typed, got)) 1.0 else Habits.HALF)                      // wrong and not seen: it learns what stands
    }
}

fun test(cases: List<Case>, h: Habits?): Score {
    val s = Score()
    for (c in cases) {
        val got = decide(c, h)
        if (c.name) { if (same(c.typed, c.meant)) { s.names++; if (!same(got.word, c.meant)) s.spoiltNames++ }; continue }
        s.words++
        if (same(c.typed, c.meant)) { s.plain++; if (!same(got.word, c.meant)) s.spoilt++ }
        else if (c.known) { s.real++; if (!same(got.word, c.typed)) s.realChanged++ }
        else {
            s.slips++; if (same(got.word, c.meant)) s.right++ else if (got.word != c.typed) s.wrong++
            got.list.indexOfFirst { same(it, c.meant) }.let { i -> if (i == 0) s.first++; if (i in 0..2) s.three++ }
        }
    }
    return s
}

/** [kind]: what sort of hand; [then]: what the hand becomes after [TURN] words. */
class Hand(val kind: String, val p: Person, val then: Person? = null)
const val TURN = 1000

fun people(french: Boolean): List<Hand> = listOf(
    Hand("none", Person("steady", sd = 0.10, noise = 0.0)),
    Hand("none", Person("hurried", sd = 0.22, noise = 0.012)),
    Hand("light", Person("lands a little low", lean = 0.0 to 0.12)),
    Hand("light", Person("m for n now and then", keyLean = mapOf('n' to (0.24 to 0.0)))),
    Hand("light", Person("double letters once, 1 in 8", once = 0.12)),
    Hand("heavy", Person("lands low", lean = 0.0 to 0.24)),
    Hand("heavy", Person("lands to the right", lean = 0.20 to 0.0)),
    Hand("heavy", Person("double letters once, 1 in 3", once = 0.3)),
    Hand("heavy", Person("a for e", other = mapOf("ea" to 0.05))),
    Hand("heavy", Person("leaves e and i out", left = mapOf('e' to 0.05, 'i' to 0.05))),
    Hand("heavy", Person("swaps two letters", swap = if (french) mapOf("ie" to .12, "re" to .08, "ou" to .08, "nt" to .08) else mapOf("ie" to .12, "er" to .08, "th" to .08, "in" to .08))),
    Hand("two", Person("lands low, double letters once", lean = 0.0 to 0.20, once = 0.25)),
    Hand("two", Person("m for n, s for d", keyLean = mapOf('n' to (0.36 to 0.0)), other = mapOf("ds" to 0.06))),
    Hand("changes", Person("low, then to the right", lean = 0.0 to 0.24), Person("", lean = 0.20 to 0.0)),
    Hand("changes", Person("a for e, then i for o", other = mapOf("ea" to 0.05)), Person("", keyLean = mapOf('o' to (-0.36 to 0.0)))),
)
