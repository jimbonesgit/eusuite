// SPDX-License-Identifier: GPL-3.0-only
package habits

import com.android.inputmethod.latin.BinaryDictionary
import com.eumeter.eukeyboard.words.Habits
import com.eumeter.eukeyboard.words.Lean
import java.util.Locale
import java.util.Random

fun pct(a: Int, b: Int) = if (b == 0) "  -  " else "%5.1f".format(Locale.ROOT, 100.0 * a / b)
fun rule(s: String): Habits.Rule { var t = Habits.Rule(); for (kv in s.split(',').filter { it.isNotEmpty() }) { val (k, v) = kv.split('='); val d = v.toDouble()
    t = when (k) { "window" -> t.copy(window = d); "atLeast" -> t.copy(atLeast = d); "doubt" -> t.copy(doubt = d); "over" -> t.copy(over = d); "weight" -> t.copy(weight = d); "most" -> t.copy(most = d)
        "stricter" -> t.copy(stricter = d); else -> error(k) } }; return t }

val STEPS = listOf(0, 50, 200, 500, 1000, 1500, 2500, 5000)
typealias Pairs = java.util.TreeMap<Int, Pair<Score, Score>>          // by words typed: today, and with what was learnt
fun Pairs.plus(k: Int, today: Score, now: Score) { getOrPut(k) { Score() to Score() }.let { it.first += today; it.second += now } }

fun main(a: Array<String>) {
    fun p(k: String, d: Int) = System.getProperty("habits.$k")?.toInt() ?: d
    val n = p("words", 3000); val seeds = p("from", 1).let { it until it + p("seeds", 1) }
    val rules = System.getProperty("habits.rules", "").split(';').map(::rule); val who = System.getProperty("habits.who", "").split(';').filter { it.isNotEmpty() }
    val langs = listOf(Triple("en", a[0], listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")), Triple("fr", a[1], listOf("azertyuiop", "qsdfghjklm", "wxcvbn")))
    val pool = java.util.concurrent.Executors.newFixedThreadPool(p("threads", 3))
    val jobs = langs.flatMap { (lang, file, rows) -> people(lang == "fr").filter { who.isEmpty() || it.p.name in who || it.kind in who }.map { hand -> pool.submit(java.util.concurrent.Callable {
        val b = Board(rows); val x = Text(BinaryDictionary(file, Locale(lang)), b)       // each has its own: the engine is not shared
        val outs = rules.map { Pairs() }
        for (seed in seeds) {
            val id = "$lang-${hand.p.name.replace(' ', '_')}"
            val one = cases(id, hand.p, b, x, false, STEPS.last(), 1000L * seed + 7); val test1 = cases(id, hand.p, b, x, true, n, 77_000L + seed)
            val two = hand.then?.let { cases("$id-then", it, b, x, false, STEPS.last(), 2000L * seed + 7) }; val test2 = hand.then?.let { cases("$id-then", it, b, x, true, n, 78_000L + seed) }
            // where the hand lands is learnt from what is typed right, whatever the rule: once for all of them
            val lean = Lean(); val r = Random(seed.toLong()); val hs = rules.map { Habits(it) }; val rs = rules.map { Random(seed.toLong()) }
            for (k in 0..STEPS.last()) {
                val later = two != null && k >= TURN; val tests = if (later && k > TURN) test2!! else test1
                if (k in STEPS) { val off = lean.away > 0 && System.getProperty("habits.nolean") == null
                    val t = if (off) moved("$id-$seed-$n-$k", tests, x.d, b, lean) else tests
                    for ((h, o) in hs.zip(outs)) o.plus(k, test(tests, null), test(t, h)) }
                if (k == STEPS.last()) break
                val c = if (later) two!![k - TURN] else one[k]
                for ((h, q) in hs.zip(rs)) learn(c, h, q)
                if (same(c.typed, c.meant) && same(decide(c, null).word, c.typed)) touched(c, b, lean)
            }
        }
        Triple(lang, hand, outs) }) } }
    pool.shutdown(); val got = try { jobs.map { it.get() } } catch (e: Exception) { pool.shutdownNow(); throw e }
    for ((i, r) in rules.withIndex()) {
        println(r)
        fun show(name: String, all: List<Pairs>) { val s = Pairs(); for (o in all) for ((k, v) in o) s.plus(k, v.first, v.second)
            println("  %-34s slips %6d names %6d".format(name, s.getValue(0).first.slips, s.getValue(0).first.names))
            for ((k, v) in s) { val (t, w) = v; if (k > 0) println("     %5d words: put right %s -> %s%%  first %s -> %s%%  to a wrong word %s -> %s%%  names changed %s -> %s%% (%+d)  words typed right changed %d -> %d".format(
                k, pct(t.right, t.slips), pct(w.right, w.slips), pct(t.first, t.slips), pct(w.first, w.slips), pct(t.wrong, t.slips), pct(w.wrong, w.slips), pct(t.spoiltNames, t.names), pct(w.spoiltNames, w.names), w.spoiltNames - t.spoiltNames, t.spoilt, w.spoilt)) } }
        if (System.getProperty("show") != null) for ((l, h, o) in got) show("$l ${h.kind}: ${h.p.name}", listOf(o[i]))
        for (kind in got.map { it.second.kind }.distinct()) show(kind, got.filter { it.second.kind == kind }.map { it.third[i] })
        show("everybody", got.map { it.third[i] })
    }
}
