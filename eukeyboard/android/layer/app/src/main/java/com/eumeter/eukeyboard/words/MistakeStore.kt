// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.words

import com.eumeter.common.CarryJournal
import com.eumeter.common.SafeFile
import org.json.JSONObject
import java.io.File
import java.util.Locale

/**
 * THE MISTAKES A PERSON OFTEN CORRECTS, AS PLAIN FILES THEY OWN (Jim, 2026-12-23: "might be cool for eukeyboard to
 * learn common typos that I correct, certain mistakes are more common than others certainly").
 *
 * A pair is what was typed and what the person made of it themselves: "zorbelth" → "zorbleth". Like the words
 * ([WordStore]) the pairs are text in the family's carrier form ([CarryJournal]): `mistakes/<device>.jsonl`, one
 * file per device, which only that device writes. A line is one pair's state at one moment:
 *
 *     {"uid":"en|zorbelth|zorbleth","at":1798000000000,"by":"a1b2c3d4","data":{"typed":"zorbelth","meant":"zorbleth","lang":"en","how":"counted","times":3,"real":false,"after":0,"first":"2026/12/23","last":"2026/12/24"}}
 *
 * THE RULES ([pair], [count], [meant]):
 *  - both forms are words ([WordStore.countable]: letters and their marks, with ' ’ - . inside; never a digit), of
 *    [MIN_LENGTH] to [MAX_LENGTH] letters;
 *  - they are not the same word: the same but for capitals is not a mistake (capitals are the keyboard's own
 *    affair); the same but for an accent IS one ("cafe" → "café");
 *  - they are near: one slip apart when either is four letters or fewer, two otherwise (a slip is a letter wrong,
 *    missing, added, or two neighbours swapped). "the" → "there" is a change of mind, not a mistake;
 *  - what was typed is not the beginning of what was meant: that is a word finished from the strip, not a mistake;
 *  - what was meant is a word a dictionary or the person's own words know (the caller says): a slip put right into
 *    another slip teaches nothing;
 *  - a pair belongs to the language it was typed in, and is never offered in another;
 *  - what was typed is kept in small letters; what was meant keeps its capitals unless they were only the start of
 *    a sentence.
 * A pair is LEARNT when it was corrected [learnAfter] times (1..10, 3 to begin with). When what was typed is itself
 * a real word ("form" → "from"), it takes [REAL_WORD_FACTOR] times as many: nine, to begin with. A correction of the
 * keyboard's that the person takes back ([reverted]) counts one against the pair, so a learnt pair taken back once
 * is no longer learnt until it is corrected once more. If one typed form was corrected to two different words, the
 * first is only offered while it has been corrected at least twice as often as the second.
 *
 * WHAT STANDS when several devices' files are read together ([fold]): for one pair, the newest line. Forget is the
 * person's word and wins over every count made by a device that had not read it: each counted line says which
 * forget it was made after (`after`), and a line made in ignorance of the newest forget is not believed, however
 * new. A pair corrected again by someone who has read the forget starts again from one. A file speaks only for the
 * device it is named for; a line dated more than a day ahead is not believed; a line whose pair these rules would
 * refuse is skipped, so nothing can be carried in that the keyboard would not have counted itself.
 *
 * Pure Kotlin: no Android here. The keyboard's side is [EuMistakes].
 */
class MistakeStore(
    private val dir: File,
    val device: String,
    private val now: () -> Long = System::currentTimeMillis,
) {
    enum class How { COUNTED, FORGOTTEN;
        val text get() = name.lowercase(Locale.ROOT)
        companion object { fun of(s: String?) = entries.firstOrNull { it.text == s } }
    }

    /**
     * One pair as it stands. [real]: what was typed is itself a real word. [after]: the time of the forget this
     * count was begun after (0: none).
     */
    data class Mistake(
        val typed: String, val meant: String, val lang: String, val how: How, val times: Int, val real: Boolean,
        val after: Long, val first: String, val last: String, val at: Long, val by: String,
    ) {
        val uid get() = uid(lang, typed, meant)
    }

    /** What a correction did. */
    enum class Counted { NOT_A_PAIR, COUNTED, NOW_LEARNT, LEARNT, FULL }

    /** How many times a pair must be corrected before it is learnt (as with words: 3). */
    @Volatile var learnAfter: Int = LEARN_AFTER

    private val own: File get() = File(File(dir, KIND), "$device.jsonl")
    private var standing: MutableMap<String, Mistake> = HashMap()
    /** Pairs of which nothing stands but which were forgotten at this time: a count begun now is begun after it. */
    private var horizon: Map<String, Long> = emptyMap()
    private var stamp: String = ""
    private var loaded = false
    private var tidied = 0L          // the length of this device's file when it was last written down

    private fun stampNow(): String = File(dir, KIND).listFiles().orEmpty().filter { it.name.endsWith(".jsonl") }
        .sortedBy { it.name }.joinToString("|") { "${it.name}:${it.length()}:${it.lastModified()}" }

    /** Reads every device's file again if any changed since the last look. True if it did read. */
    @Synchronized fun refresh(): Boolean {
        val s = stampNow()
        if (loaded && s == stamp) return false
        val files = File(dir, KIND).listFiles().orEmpty().filter { it.name.endsWith(".jsonl") && it.length() <= MAX_FILE_BYTES }
            .sortedBy { it.name }.take(MAX_FILES)
        val read = fold(files.asSequence().map { it.name to runCatching { it.readText() }.getOrDefault("") }, now())
        standing = HashMap(read.stands); horizon = read.horizon
        // a long file of one's own is written down to its last line per pair, when that makes it clearly shorter
        own.takeIf { it.isFile && it.length() > COMPACT_BYTES }?.let { f ->
            runCatching {
                val short = tidy(f.readText(), now())
                if (short.toByteArray().size < f.length() * 9 / 10) SafeFile.writeText(f, short)
                tidied = f.length()
            }
        }
        stamp = stampNow(); loaded = true
        return true
    }

    /** How often [m] must have been corrected to be learnt. */
    fun need(m: Mistake): Int = if (m.real) learnAfter * REAL_WORD_FACTOR else learnAfter
    fun learnt(m: Mistake): Boolean = m.how == How.COUNTED && m.times >= need(m)

    /** Every pair that was counted and not forgotten, for the page: the most corrected first, then the newest. */
    @Synchronized fun all(): List<Mistake> {
        refresh()
        return standing.values.filter { it.how == How.COUNTED && it.times > 0 }
            .sortedWith(compareByDescending<Mistake> { it.times }.thenByDescending { it.at }.thenBy { it.uid })
    }

    /**
     * The person typed [typed] and made it [meant] themselves, in [lang]. [typedIsWord]: what was typed is a real
     * word. [meantIsWord]: a dictionary, or the person's own words, know what was meant (if not, nothing is
     * counted). [autoCapitalized]: the keyboard put the capital on [meant], so it says nothing about the word.
     */
    @Synchronized fun count(typed: String?, meant: String?, lang: String, typedIsWord: Boolean, meantIsWord: Boolean, autoCapitalized: Boolean = false): Counted {
        if (!meantIsWord || !LANG.matches(lang)) return Counted.NOT_A_PAIR
        val (t, m) = pair(typed, meant, autoCapitalized) ?: return Counted.NOT_A_PAIR
        refresh()
        val uid = uid(lang, t, m)
        val was = standing[uid]
        val t0 = now()
        val day = WordStore.day(t0)
        val next = when {
            was == null -> {
                if (standing.size >= MAX_PAIRS && !makeRoom()) return Counted.FULL
                val after = horizon[uid] ?: 0L
                Mistake(t, m, lang, How.COUNTED, 1, typedIsWord, after, day, day, maxOf(t0, after + 1), device)
            }
            // corrected again after "forget": it starts again from one, and says which forget it has read
            was.how == How.FORGOTTEN -> Mistake(t, m, lang, How.COUNTED, 1, typedIsWord, was.at, day, day, maxOf(t0, was.at + 1), device)
            else -> was.copy(times = minOf(was.times + 1, MAX_TIMES), real = was.real || typedIsWord, last = day, at = maxOf(t0, was.at + 1), by = device)
        }
        val before = was != null && learnt(was)
        put(next)
        return when {
            !learnt(next) -> Counted.COUNTED
            before -> Counted.LEARNT
            else -> Counted.NOW_LEARNT
        }
    }

    /**
     * The keyboard made [typed] into [meant] and the person took that back: one against the pair, in [lang] or, when
     * [lang] is null, in every language that has it. True if a learnt pair is no longer learnt.
     */
    @Synchronized fun reverted(typed: String?, meant: String?, lang: String? = null): Boolean {
        val t = WordStore.countable(typed)?.lowercase(Locale.ROOT) ?: return false
        val m = WordStore.countable(meant)?.lowercase(Locale.ROOT) ?: return false
        refresh()
        var unlearnt = false
        for (was in standing.values.filter { it.how == How.COUNTED && it.times > 0 && it.typed == t && it.meant.lowercase(Locale.ROOT) == m && (lang == null || it.lang == lang) }) {
            val next = was.copy(times = was.times - 1, at = maxOf(now(), was.at + 1), by = device)
            if (learnt(was) && !learnt(next)) unlearnt = true
            put(next)
        }
        return unlearnt
    }

    /** Forgotten: not offered, and not counted on from where it was by any device that reads this. */
    @Synchronized fun forget(m: Mistake): Boolean {
        refresh()
        val was = standing[m.uid] ?: return false
        if (was.how == How.FORGOTTEN) return true
        put(was.copy(how = How.FORGOTTEN, times = 0, last = WordStore.day(now()), at = maxOf(now(), was.at + 1), by = device))
        return true
    }

    /**
     * What the person means when they type [typed] in [lang], if a pair says so and is learnt; else null. The answer
     * takes the capitals of what was typed: a capital at the start, or all capitals.
     */
    @Synchronized fun meant(typed: String?, lang: String): String? {
        val t = WordStore.countable(typed) ?: return null
        refresh()
        val key = t.lowercase(Locale.ROOT)
        val best = best(standing.values.filter { it.lang == lang && it.typed == key }) ?: return null
        return shaped(best.meant, t)
    }

    /** Every learnt pair at once, "lang|typed" → meant, for a reader that must not wait (the keyboard while typing). */
    @Synchronized fun learntNow(): Map<String, String> {
        refresh()
        val out = HashMap<String, String>()
        for ((k, l) in standing.values.groupBy { it.lang + "|" + it.typed }) best(l)?.let { out[k] = it.meant }
        return out
    }

    /** Of the pairs for one typed form in one language, the one that is offered: learnt, and clearly ahead of the next. */
    private fun best(same: List<Mistake>): Mistake? {
        val l = same.filter { it.how == How.COUNTED && it.times > 0 }.sortedWith(compareByDescending<Mistake> { it.times }.thenBy { it.uid })
        val top = l.firstOrNull()?.takeIf(::learnt) ?: return null
        val second = l.getOrNull(1)
        return top.takeIf { second == null || top.times >= 2 * second.times }
    }

    /** At the cap: the oldest pair corrected only once (or taken back to nothing) gives its place. False if there is none. */
    private fun makeRoom(): Boolean {
        val out = standing.values.filter { it.how == How.COUNTED && it.times <= 1 }.minWithOrNull(compareBy<Mistake> { it.at }.thenBy { it.uid }) ?: return false
        standing.remove(out.uid)
        append(CarryJournal.line(out.uid, maxOf(now(), out.at + 1), device, null))
        return true
    }

    private fun put(m: Mistake) {
        standing[m.uid] = m
        append(CarryJournal.line(m.uid, m.at, m.by, data(m)))
    }

    private fun append(line: String) {
        own.parentFile?.mkdirs()
        SafeFile.appendLines(own, listOf(line))
        // the file only grows while the keyboard runs: past a size, and past twice what it last came down to, it is written down
        if (own.length() > minOf(maxOf(COMPACT_BYTES, 2 * tidied), KEEP_BYTES + 32 * 1024L)) runCatching {
            SafeFile.writeText(own, tidy(own.readText(), now()))
            tidied = own.length()
        }
        stamp = stampNow()
    }

    companion object {
        const val KIND = "mistakes"
        const val LEARN_AFTER = 3
        /** A typed form that is a real word needs this many times the corrections. */
        const val REAL_WORD_FACTOR = 3
        const val MIN_LENGTH = 2
        const val MAX_LENGTH = 32
        const val MAX_TIMES = 1_000_000
        /** Pairs in all, on disk and in memory. */
        const val MAX_PAIRS = 1_500
        /** Pairs a reading looks at before it stops taking new ones (most of a long file's are pairs that have gone). */
        const val MAX_SEEN = 8 * MAX_PAIRS
        const val COMPACT_BYTES = 192 * 1024L
        /** What a device's own file is brought under when it is written down: well inside what the family door carries. */
        const val KEEP_BYTES = 448 * 1024
        const val MAX_FILES = WordStore.MAX_FILES
        const val MAX_FILE_BYTES = WordStore.MAX_FILE_BYTES
        const val AHEAD_MS = WordStore.AHEAD_MS
        /** A pair corrected once, or a line that only says "gone", is dropped after this long when the file is written down. */
        const val STALE_DAYS = 90
        private val DATE = Regex("\\d{4}/\\d{2}/\\d{2}")
        private val LANG = Regex("[a-z]{2,8}")

        fun uid(lang: String, typed: String, meant: String) = "$lang|$typed|$meant"

        private fun letters(s: String) = s.codePointCount(0, s.length)
        private fun firstUpper(s: String) = s.isNotEmpty() && Character.isUpperCase(s.codePointAt(0))
        /** Only the first letter is a capital. */
        private fun firstOnly(s: String) = firstUpper(s) && s.substring(Character.charCount(s.codePointAt(0))).let { it == it.lowercase(Locale.ROOT) }
        /** Two letters or more, and no small one. */
        private fun allCaps(s: String) = letters(s) > 1 && s == s.uppercase(Locale.ROOT) && s != s.lowercase(Locale.ROOT)

        /**
         * [typed] and [meant] as a pair worth a line (typed in small letters, meant as it is kept), or null when the
         * rules in the class comment refuse it.
         */
        fun pair(typed: String?, meant: String?, autoCapitalized: Boolean = false): Pair<String, String>? {
            val t = WordStore.countable(typed) ?: return null
            val m = WordStore.countable(meant) ?: return null
            val tn = letters(t); val mn = letters(m)
            if (tn !in MIN_LENGTH..MAX_LENGTH || mn !in MIN_LENGTH..MAX_LENGTH) return null
            val tk = t.lowercase(Locale.ROOT); val mk = m.lowercase(Locale.ROOT)
            if (tk == mk) return null                    // the same word but for its capitals
            if (mk.startsWith(tk)) return null           // a word finished, not a word put right
            if (slips(tk, mk) > (if (minOf(tn, mn) <= 4) 1 else 2)) return null
            // a capital that only began a sentence, or a word shouted both times, says nothing about the word
            val plain = (firstOnly(m) && (autoCapitalized || firstUpper(t))) || (allCaps(m) && allCaps(t))
            return tk to (if (plain) mk else m)
        }

        /** [meant] with the capitals of [typed]: all capitals, or a capital at the start, or as it is kept. */
        fun shaped(meant: String, typed: String): String = when {
            allCaps(typed) -> meant.uppercase(Locale.ROOT)
            firstUpper(typed) && !firstUpper(meant) -> {
                val n = Character.charCount(meant.codePointAt(0))
                meant.substring(0, n).uppercase(Locale.ROOT) + meant.substring(n)
            }
            else -> meant
        }

        /**
         * How many slips apart two forms are: a letter wrong, missing or added, or two neighbours swapped, each one
         * slip. Stops counting at 3 (further apart is all the same here).
         */
        fun slips(a: String, b: String): Int {
            val x = points(a); val y = points(b)
            if (kotlin.math.abs(x.size - y.size) > 2) return 3
            var before = IntArray(y.size + 1)
            var row = IntArray(y.size + 1) { it }
            var next = IntArray(y.size + 1)
            for (i in 1..x.size) {
                next[0] = i
                for (j in 1..y.size) {
                    val same = x[i - 1] == y[j - 1]
                    var d = minOf(row[j] + 1, next[j - 1] + 1, row[j - 1] + if (same) 0 else 1)
                    if (i > 1 && j > 1 && x[i - 1] == y[j - 2] && x[i - 2] == y[j - 1]) d = minOf(d, before[j - 2] + 1)
                    next[j] = d
                }
                val spare = before; before = row; row = next; next = spare
            }
            return minOf(row[y.size], 3)
        }

        private fun points(s: String): IntArray {
            val out = IntArray(s.codePointCount(0, s.length))
            var i = 0; var n = 0
            while (i < s.length) { val c = s.codePointAt(i); out[n++] = c; i += Character.charCount(c) }
            return out
        }

        fun data(m: Mistake): JSONObject = JSONObject().put("typed", m.typed).put("meant", m.meant).put("lang", m.lang).put("how", m.how.text)
            .put("times", m.times).put("real", m.real).put("after", m.after).put("first", m.first).put("last", m.last)

        /** The pair a line states, or null when it states none these rules would have written. */
        private fun mistake(l: CarryJournal.Line): Mistake? {
            val d = l.data ?: return null
            val how = How.of(d.optString("how")) ?: return null
            val lang = d.optString("lang")
            val typed = d.optString("typed"); val meant = d.optString("meant")
            if (!LANG.matches(lang) || uid(lang, typed, meant) != l.uid) return null   // a line speaks only for the pair its uid names
            if (pair(typed, meant) != (typed to meant)) return null                    // and only for a pair the keyboard could have counted
            fun day(s: String) = s.takeIf { DATE.matches(it) }.orEmpty()
            return Mistake(typed, meant, lang, how, d.optInt("times", 0).coerceIn(0, MAX_TIMES), d.optBoolean("real", false),
                d.optLong("after", 0L).coerceIn(0L, l.at), day(d.optString("first")), day(d.optString("last")), l.at, l.by)
        }

        private fun newer(a: CarryJournal.Line, b: CarryJournal.Line) = if (a.at != b.at) a.at > b.at else a.by >= b.by

        /** What [fold] found: the pairs that stand, and for pairs of which nothing stands, when they were last forgotten. */
        class Folded(val stands: Map<String, Mistake>, val horizon: Map<String, Long>)

        private class Seen {
            var forgotten: Mistake? = null                 // the newest forget any device wrote
            var known = 0L                                 // the newest forget any line says it was made after
            val last = HashMap<String, Pair<CarryJournal.Line, Mistake?>>()   // per device, its newest line that is not a forget
        }

        /**
         * Every device's file read together (see the class comment for the rule). [files] are (file name, whole
         * text). A torn, foreign or refused line is skipped, never fatal. Not believed, and skipped: a line that
         * speaks as another device than its file's; a line dated more than [AHEAD_MS] after [now]; pairs past
         * [MAX_PAIRS] (the least corrected and oldest are the ones left out).
         */
        fun fold(files: Sequence<Pair<String, String>>, now: Long): Folded {
            val seen = HashMap<String, Seen>()
            for ((name, text) in files) {
                val device = WordStore.deviceOf(name)
                for (l in CarryJournal.parse(text)) {
                    if (l.by != device || l.at < 0 || l.at > now + AHEAD_MS || l.uid.length > 4 * MAX_LENGTH + 12) continue
                    val m = if (l.gone) null else (mistake(l) ?: continue)
                    if (seen.size >= MAX_SEEN && l.uid !in seen) continue
                    val s = seen.getOrPut(l.uid) { Seen() }
                    if (m != null) s.known = maxOf(s.known, m.after)
                    if (m?.how == How.FORGOTTEN) {
                        val f = s.forgotten
                        if (f == null || m.at > f.at || (m.at == f.at && m.by >= f.by)) s.forgotten = m
                    } else {
                        val was = s.last[l.by]
                        if (was == null || newer(l, was.first)) s.last[l.by] = l to m
                    }
                }
            }
            val stands = HashMap<String, Mistake>()
            val horizon = HashMap<String, Long>()
            for ((uid, s) in seen) {
                val forgot = s.forgotten
                // the newest forget anyone here knows of, whether its own line is still on disk or only spoken of
                val line = maxOf(forgot?.at ?: 0L, s.known)
                // a count stands only if its writer had read that forget; a "gone" line only says its writer holds no line
                val newest = s.last.values.filter { (l, m) -> if (m == null) l.at > line else m.after >= line && m.at > line }
                    .maxWithOrNull { a, b -> if (newer(a.first, b.first)) 1 else -1 }?.second
                when {
                    newest != null && newest.times > 0 -> stands[uid] = newest
                    forgot != null && forgot.at >= line -> stands[uid] = forgot
                    newest != null -> stands[uid] = newest           // taken back to nothing: kept, so its count goes on from there
                    line > 0L -> horizon[uid] = line
                }
            }
            // past the cap, what the person decided stays, then the most corrected, then the newest
            if (stands.size > MAX_PAIRS) {
                val keep = stands.values.sortedWith(compareByDescending<Mistake> { it.how == How.FORGOTTEN }.thenByDescending { it.times }.thenByDescending { it.at }.thenBy { it.uid })
                    .take(MAX_PAIRS).mapTo(HashSet()) { it.uid }
                stands.keys.retainAll(keep)
            }
            return Folded(stands, horizon)
        }

        /**
         * [text] (one device's own file) written down: its last line per pair; without lines that only say "gone",
         * or pairs corrected once or less, older than [STALE_DAYS]; and, if that is still over [KEEP_BYTES], without
         * the "gone" lines and then the least corrected pairs, oldest first, until it fits. A forget is never dropped.
         */
        fun tidy(text: String, now: Long): String {
            val before = now - STALE_DAYS * 24 * 3600_000L
            fun times(l: CarryJournal.Line) = l.data?.optInt("times", 0) ?: 0
            fun forgotten(l: CarryJournal.Line) = l.data?.optString("how") == How.FORGOTTEN.text
            var lines = CarryJournal.parse(CarryJournal.compact(text)).filter { l -> forgotten(l) || !(l.at < before && (l.gone || times(l) <= 1)) }
            fun bytes(l: CarryJournal.Line) = l.text().toByteArray().size + 1
            fun size(ls: List<CarryJournal.Line>) = ls.sumOf(::bytes)
            if (size(lines) > KEEP_BYTES) lines = lines.filter { !it.gone }
            var over = size(lines) - KEEP_BYTES
            if (over > 0) {
                val drop = HashSet<String>()
                for (l in lines.filter { !forgotten(it) }.sortedWith(compareBy<CarryJournal.Line> { times(it) }.thenBy { it.at })) {
                    if (over <= 0) break
                    drop += l.uid; over -= bytes(l)
                }
                lines = lines.filter { it.uid !in drop }
            }
            return lines.joinToString("") { it.text() + "\n" }
        }
    }
}
