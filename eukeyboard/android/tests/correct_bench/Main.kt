// SPDX-License-Identifier: GPL-3.0-only
package correct

import com.android.inputmethod.latin.BinaryDictionary
import com.android.inputmethod.latin.utils.BinaryDictionaryUtils
import com.eumeter.eukeyboard.typing.EuCorrect
import habits.Board
import habits.KW
import habits.RH
import habits.THRESHOLD
import java.io.File
import java.util.Locale
import java.util.Random

/** A word, or two with a letter where the space belonged, as the finger hit it. */
class Hit(val meant: String, val typed: String, val xs: IntArray, val ys: IntArray, val before: String?)
class Got(val list: List<BinaryDictionary.Info>, val auto: String?)

fun base(s: String) = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).filter { it.isLetter() || it == ' ' || it == '\'' }

class Lang(val tag: String, file: String, rows: List<String>, text: File, val names: List<String>) {
    val b = Board(rows); val d = BinaryDictionary(file, Locale(tag.take(2)))
    var read: EuCorrect.Letters? = null
    val letters = rows.joinToString("").toList()
    val near: Map<Char, List<Char>> = letters.associateWith { a -> letters.filter { it != a && b.near(a, it) } }
    val space = letters.filter { c -> b.by.getValue(c).y > 300 && b.cx(c) > 378 - KW && b.cx(c) < 800 + KW }.toSet()
    val lines = text.readLines().filter { it.isNotBlank() }.map { it.split(' ') }
    fun known(w: String) = d.probability(w) >= 0
    fun ask(w: String, xs: IntArray, ys: IntArray, before: String?) = d.suggestions(w, xs, ys, before, b.info.nativeProximityInfo).sortedByDescending { it.score }

    /** [keys] hit, each meant for the key in [aims] (the same unless it is a slip: the finger is then between the two). */
    fun hit(meant: String, keys: String, aims: String, before: String?, r: Random): Hit {
        val xs = IntArray(keys.length); val ys = IntArray(keys.length)
        for (i in keys.indices) { val k = keys[i]; val a = aims.getOrElse(i) { k }
            val t = if (a == k) 0.0 else 0.1 + 0.3 * r.nextDouble()
            val kb = b.by.getValue(k).hitBox; val ay = if (a == ' ') 556.0 else b.cy(a); val ax = if (a == ' ') b.cx(k) else b.cx(a)
            xs[i] = (b.cx(k) * (1 - t) + ax * t + r.nextGaussian() * 0.14 * KW).toInt().coerceIn(kb.left, kb.right - 1)
            ys[i] = (b.cy(k) * (1 - t) + ay * t + r.nextGaussian() * 0.12 * RH).toInt().coerceIn(kb.top, kb.bottom - 1) }
        return Hit(meant, keys, xs, ys, before)
    }

    /** [n] slips in [w]: mostly a neighbouring key, else a letter left out, typed twice or swapped with the next. */
    fun slip(w: String, n: Int, r: Random, onlyNear: Boolean): Pair<String, String> {
        val k = StringBuilder(w); val a = StringBuilder(w); val at = HashSet<Int>()
        repeat(n) {
            val i = generateSequence { r.nextInt(k.length) }.first { it !in at }; at += i
            val q = if (onlyNear) 0.0 else r.nextDouble()
            when {
                q < 0.55 || k.length < 3 || n > 1 && it > 0 && q < 0.75 -> near.getValue(k[i]).let { l -> k.setCharAt(i, l[r.nextInt(l.size)]) }
                q < 0.75 -> { k.deleteCharAt(i); a.deleteCharAt(i); at.clear() }
                q < 0.85 -> { k.insert(i, k[i]); a.insert(i, a[i]); at.clear() }
                i + 1 < k.length && k[i] != k[i + 1] -> { val c = k[i]; k.setCharAt(i, k[i + 1]); k.setCharAt(i + 1, c); a.setLength(0); a.append(k); at += i + 1 }
                else -> near.getValue(k[i]).let { l -> k.setCharAt(i, l[r.nextInt(l.size)]) }
            }
        }
        return k.toString() to a.toString()
    }
}

fun main(args: Array<String>) {
    val dir = File(args[2]); val seed = (System.getProperty("seed") ?: "1").toLong(); val half = System.getProperty("half")?.toInt()
    val show = System.getProperty("show"); val times = (System.getProperty("times") ?: "4").toInt()
    val names = File(dir, "names.txt").readText().split(Regex("\\s+")).filter { it.isNotEmpty() }
    val chat = File(dir, "chat.txt").readText().split(Regex("\\s+")).filter { it.isNotEmpty() }
    val qwerty = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm"); val azerty = listOf("azertyuiop", "qsdfghjklm", "wxcvbn")
    for (l in listOf(Lang("en", args[0], qwerty, File(dir, "en.txt"), names), Lang("fr azerty", args[1], azerty, File(dir, "fr.txt"), names), Lang("fr qwerty", args[1], qwerty, File(dir, "fr.txt"), names))) {
        val r = Random(seed); val kinds = LinkedHashMap<String, MutableList<Hit>>()
        fun put(k: String, h: Hit) { if (!l.known(h.typed) || k.startsWith("right")) kinds.getOrPut(k) { ArrayList() } += h }
        for ((n, line) in l.lines.withIndex()) { if (half != null && n % 2 != half) continue
            for (i in line.indices) { val w = line[i]; val p = base(w).replace("œ", "oe"); val before = line.getOrNull(i - 1)
                put("right: a word", l.hit(w, p, p, before, r))
                repeat(times) {
                    if (p.length >= 3) l.slip(p, 1, r, false).let { (k, a) -> put("one slip", l.hit(w, k, a, before, r)) }
                    if (p.length in 4..7) { l.slip(p, 2, r, true).let { (k, a) -> put("two slips, neighbours, 4 to 7", l.hit(w, k, a, before, r)) }
                        l.slip(p, 2, r, false).let { (k, a) -> put("two slips, any kind, 4 to 7", l.hit(w, k, a, before, r)) } }
                    if (p.length >= 8) l.slip(p, 2, r, false).let { (k, a) -> put("two slips, 8 and more", l.hit(w, k, a, before, r)) } }
                val w2 = line.getOrNull(i + 1) ?: continue; val p2 = base(w2).replace("œ", "oe")
                for (c in l.space) {
                    put("letter for space", l.hit("$w $w2", p + c + p2, "$p $p2", before, r))
                    val first = r.nextBoolean(); val h = if (first) p else p2
                    if (h.length >= 4) l.slip(h, 1, r, false).let { (k, a) -> if (!l.known(k)) put("letter for space, and a slip in one word",
                        if (first) l.hit("$w $w2", k + c + p2, "$a $p2", before, r) else l.hit("$w $w2", p + c + k, "$p $a", before, r)) } }
            } }
        for (w in l.names) if (!l.known(w) && !l.known(w.replaceFirstChar { it.uppercase() }) && w.all { it in l.b.by }) repeat(3) { put("right: a name", l.hit(w, w, w, null, r)) }
        for (w in chat) if (!l.known(w) && w.all { it in l.b.by }) repeat(5) { put("right: chat", l.hit(w, w, w, null, r)) }
        val x = habits.Text(l.d, l.b); repeat(1500) { val w = x.name(r); put("right: a made-up name", l.hit(w, w, w, null, r)) }
        val table = File(dir, "../../layer/app/src/main/assets/euletters/${l.tag.take(2)}.txt")
        if (System.getProperty("letters") != null) { table.parentFile.mkdirs(); table.writeText(letters(l.d)); println("written: ${table.name}"); continue }
        l.read = EuCorrect.Letters(table.readText())
        System.getProperty("weight")?.let { l.d.weight = it.toFloat() }
        System.getProperty("dump")?.let { f -> File(f, l.tag.replace(' ', '_') + ".tsv").printWriter().use { o -> for ((k, hs) in kinds) for (h in hs) { val g = l.ask(h.typed, h.xs, h.ys, h.before).filter { it.word != h.typed }.take(18)
            o.println(listOf(k, h.meant, h.typed, g.joinToString("|") { "${it.word}^${"%.3f".format(norm(h.typed, it))}^${l.d.probability(it.word)}^${it.type and 0xFF}" }).joinToString("\t")) } }
            File(f, l.tag.replace(' ', '_') + ".words").printWriter().use { o -> l.d.words().forEach { w -> o.println("$w\t${l.d.probability(w)}") } }; continue }
        if (System.getProperty("sweep") != null) { sweep(l, kinds); continue }
        println("── ${l.tag}   (letters beside the space bar: ${l.space.joinToString("")})")
        for ((k, hs) in kinds) {
            var t0 = 0L; var t1 = 0L; val was = IntArray(3); val now = IntArray(3); var inList = 0; val shown = ArrayList<String>()
            for (h in hs) {
                val a = System.nanoTime(); val list = l.ask(h.typed, h.xs, h.ys, h.before); val old = before(l, h, list); val b = System.nanoTime()
                val new = after(l, h, list); val c = System.nanoTime(); t0 += b - a; t1 += c - b
                val m = base(h.meant)
                fun count(o: IntArray, g: String?) { val s = base(g ?: h.typed); if (s.equals(m, true)) o[0]++ else if (g == null) o[1]++ else o[2]++ }
                count(was, old); count(now, new)
                if (list.any { base(it.word).equals(m, true) }) inList++
                if (show != null && show in k && !base(new ?: h.typed).equals(m, true)) shown += "${h.typed} [${h.meant}] was $old now $new  ${list.take(4).joinToString { "${it.word} ${"%.2f".format(norm(h.typed, it))}" }}"
            }
            fun p(n: Int) = "%5.1f".format(Locale.ROOT, 100.0 * n / hs.size)
            println("  %-42s %5d  right %s -> %s   left as typed %s -> %s   to another word %s -> %s   (meant is offered %s)  ms %.2f + %.2f".format(Locale.ROOT, k, hs.size, p(was[0]), p(now[0]), p(was[1]), p(now[1]), p(was[2]), p(now[2]), p(inList), t0 / 1e6 / hs.size, t1 / 1e6 / hs.size))
            shown.shuffled(Random(3)).take(40).forEach { println("        $it") }
        }
    }
}

fun norm(typed: String, i: BinaryDictionary.Info) = BinaryDictionaryUtils.calcNormalizedScore(typed, i.word, i.score)
fun own(typed: String, i: BinaryDictionary.Info?, limit: Float = THRESHOLD) = i != null && (i.type and 0xFF == 3 || i.type and 0x10000000 != 0 && norm(typed, i) >= limit)

/** What stood before 2027/01/01: HeliBoard's own rule, and then the first split the engine lists (EuCorrect.spaceSlip as it was). */
fun before(l: Lang, h: Hit, list: List<BinaryDictionary.Info>): String? {
    if (l.known(h.typed)) return null
    val rest = list.filter { it.word != h.typed }; val first = rest.firstOrNull()
    if (own(h.typed, first)) return first!!.word
    return rest.firstOrNull { c -> val w = c.word; val i = w.indexOf(' ')
        i > 0 && i < w.length - 1 && w.indexOf(' ', i + 1) < 0 && w.length == h.typed.length && h.typed[i] in l.space &&
            w.regionMatches(0, h.typed, 0, i, true) && w.regionMatches(i + 1, h.typed, i + 1, w.length - i - 1, true) }?.word
}
/** HeliBoard's own rule handed to the app's own code: EuCorrect.guess. */
fun after(l: Lang, h: Hit, list: List<BinaryDictionary.Info>): String? {
    if (l.known(h.typed)) return null
    val rest = list.filter { it.word != h.typed }
    if (rest.isEmpty()) return null
    val n = EuCorrect.guess(h.typed, rest.map { it.word }, l.space, THRESHOLD, l.read?.read(h.typed), own(h.typed, rest[0]), { l.d.probability(it) }) { if (rest[it].type and 0xFF == 3) 9f else if (rest[it].type and 0x10000000 != 0) norm(h.typed, rest[it]) else -1f }
    return rest.getOrNull(n)?.word
}

/** What [EuCorrect.Letters] reads: for each three letters, how usual the third is after the two, common words counting for more. */
fun letters(d: BinaryDictionary): String {
    val three = DoubleArray(27 * 27 * 27); val two = DoubleArray(27 * 27)
    for (w in d.words()) { val p = d.probability(w); val b = w.split(' ').singleOrNull()?.let(EuCorrect::plain) ?: continue
        if (p < 40 || b.length < 2 || b.any { it !in 'a'..'z' }) continue
        val f = Math.pow(1.05, p - 100.0); var x = 0; var y = 0
        for (i in 0..b.length) { val z = if (i < b.length) b[i] - 'a' + 1 else 0; three[(x * 27 + y) * 27 + z] += f; two[x * 27 + y] += f; x = y; y = z } }
    val pair = DoubleArray(27 * 27); val one = DoubleArray(27)
    for (x in 0..26) for (y in 0..26) { if (x == 0 && y == 0) continue; for (z in 0..26) { pair[y * 27 + z] += three[(x * 27 + y) * 27 + z] } }
    for (z in 0..26) pair[z] = three[z]
    for (y in 0..26) one[y] = (0..26).sumOf { pair[y * 27 + it] }
    return buildString { for (x in 0..26) for (y in 0..26) for (z in 0..26) { val xy = x * 27 + y
        val p2 = pair[y * 27 + z] / maxOf(one[y], 1e-9) + 1e-3; val p = if (x == 0 && y == 0) p2 else 0.7 * three[xy * 27 + z] / maxOf(two[xy], 1e-9) + 0.3 * p2
        append('!' + (-8 * Math.log(p.coerceAtMost(1.0))).toInt().coerceIn(0, 93)) } }
}

fun sweep(l: Lang, kinds: Map<String, List<Hit>>) {
    println("── ${l.tag}")
    for ((k, hs) in kinds) { if (k == "right: a word") continue
        val a = hs.map { h -> val f = l.ask(h.typed, h.xs, h.ys, h.before).filter { it.word != h.typed }; val m = base(h.meant)
            Triple(f.firstOrNull()?.let { norm(h.typed, it) } ?: -1f, f.firstOrNull()?.let { base(it.word).equals(m, true) } == true, f.indexOfFirst { base(it.word).equals(m, true) }) }
        println("  %-42s first %5.1f  in 3 %5.1f ".format(k, 100.0 * a.count { it.second } / a.size, 100.0 * a.count { it.third in 0..2 } / a.size) +
            listOf(0.0, .05, .1, .125, .15, .175, .2, .225, .25, .3).joinToString(" ") { t -> "%.3f:%3.0f/%2.0f".format(t, 100.0 * a.count { it.first >= t && it.second } / a.size, 100.0 * a.count { it.first >= t && !it.second } / a.size) })
    }
}
