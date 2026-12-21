// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.words

import com.eumeter.common.CarryJournal
import com.eumeter.common.SafeFile
import org.json.JSONObject
import java.io.File

/**
 * THE PERSON'S OWN WORDS, AS PLAIN FILES THEY OWN (docs/EUKEYBOARD.md §7).
 *
 * What the keyboard has learnt is not a binary file and not a company's server: it is a folder of text, in the
 * family's carrier form ([CarryJournal]): `words/<device>.jsonl`, one file per device, which only that device
 * writes. A line is one word's state at one moment:
 *
 *     {"uid":"|Anneliese","at":1798000000000,"by":"a1b2c3d4","data":{"word":"Anneliese","lang":"","how":"kept","uses":4,"first":"2026/12/21","last":"2026/12/24"}}
 *
 * `how` is one of
 *   - `kept`       the person said so (one press on the strip, or the page): for good, at once, never corrected away;
 *   - `learned`    typed and left standing [learnAfter] times: offered and no longer corrected;
 *   - `candidate`  seen, not yet believed: a typo typed once is this and nothing more;
 *   - `forgotten`  the person said no: not offered, not relearnt by any device that reads this.
 * `lang` is the language it was learnt in ("" for a kept word: a name belongs to every language).
 *
 * WHAT STANDS when several devices' files are read together ([fold]): what a person DECIDED (kept, forgotten) wins
 * over what a keyboard OBSERVED (learned, candidate), the newer decision over the older, and an observation made
 * after a "forget" starts the word again from nothing (typing a forgotten word three times is saying it is a word
 * after all). Counts are never added across files: the largest stands, so reading the same file twice changes
 * nothing. Because each device writes only its own file, carrying the folder between devices never makes a conflict.
 *
 * Pure Kotlin: no Android here. The keyboard's side is [EuWords].
 */
class WordStore(
    private val dir: File,
    val device: String,
    private val now: () -> Long = System::currentTimeMillis,
) {
    enum class How(val decided: Boolean) { KEPT(true), LEARNED(false), CANDIDATE(false), FORGOTTEN(true);
        val text get() = name.lowercase()
        companion object { fun of(s: String?) = entries.firstOrNull { it.text == s } }
    }

    data class Word(val word: String, val lang: String, val how: How, val uses: Int, val first: String, val last: String, val at: Long, val by: String) {
        val uid get() = uid(lang, word)
        /** Offered and never corrected away. */
        val known get() = how == How.KEPT || how == How.LEARNED
    }

    /** What typing a word did. */
    enum class Seen { KNOWN, NOW_LEARNED, CANDIDATE, NOT_A_WORD }

    /** How many times an unkept word must be typed and left standing before it is learnt (Jim, 2026-12-21: 3). */
    @Volatile var learnAfter: Int = LEARN_AFTER

    private val own: File get() = File(File(dir, KIND), "$device.jsonl")
    private var standing: MutableMap<String, Word> = HashMap()
    private var stamp: String = ""
    private var loaded = false

    /** The folder as it stands on disk, in a few characters: tells whether another device's file arrived. */
    private fun stampNow(): String = File(dir, KIND).listFiles().orEmpty().filter { it.name.endsWith(".jsonl") }
        .sortedBy { it.name }.joinToString("|") { "${it.name}:${it.length()}:${it.lastModified()}" }

    /** Reads every device's file again if any changed since the last look. True if it did read. */
    @Synchronized fun refresh(): Boolean {
        val s = stampNow()
        if (loaded && s == stamp) return false
        val texts = File(dir, KIND).listFiles().orEmpty().filter { it.name.endsWith(".jsonl") }.sortedBy { it.name }
            .map { runCatching { it.readText() }.getOrDefault("") }
        standing = HashMap(fold(texts))
        // a long file of one's own is written down to its last line per word
        own.takeIf { it.isFile && it.length() > COMPACT_BYTES }?.let { f ->
            runCatching { SafeFile.writeText(f, CarryJournal.compact(f.readText())) }
        }
        stamp = stampNow(); loaded = true
        return true
    }

    @Synchronized fun all(): List<Word> { refresh(); return standing.values.sortedWith(compareByDescending<Word> { it.at }.thenBy { it.word }) }
    @Synchronized fun find(word: String, lang: String): Word? { refresh(); return standing[uid(lang, word)] ?: standing[uid("", word)] }
    /** Whether [word] stands as forgotten in any language. */
    @Synchronized fun forgotten(word: String): Boolean { refresh(); return standing.values.any { it.word == word && it.how == How.FORGOTTEN } }

    /** Kept for good, at once (the person's own act). A name belongs to every language, so it is kept under none. */
    @Synchronized fun keep(word: String): Word? {
        val w = clean(word) ?: return null
        refresh()
        val was = standing.values.filter { it.word == w }
        val day = day(now())
        val kept = Word(w, "", How.KEPT, was.maxOfOrNull { if (it.how == How.FORGOTTEN) 0 else it.uses } ?: 0,
            was.filter { it.how != How.FORGOTTEN }.minOfOrNull { it.first } ?: day, day, now(), device)
        put(kept)
        // what was learnt of it under a language is now said once, by the kept line
        for (o in was) if (o.lang.isNotEmpty() && o.how != How.FORGOTTEN) gone(o)
        return kept
    }

    /** Forgotten, everywhere it stands and under [lang]: not offered again, not relearnt by reading this. */
    @Synchronized fun forget(word: String, lang: String = ""): Boolean {
        val w = clean(word) ?: return false
        refresh()
        val day = day(now())
        val under = (standing.values.filter { it.word == w }.map { it.lang } + lang).distinct()
        for (l in under) put(Word(w, l, How.FORGOTTEN, 0, standing[uid(l, w)]?.first ?: day, day, now(), device))
        return true
    }

    /**
     * A word was typed and left standing. [inDictionary]: a dictionary already knows it (then it is not ours to keep
     * a line about). Returns what it now is; only [Seen.KNOWN] and [Seen.NOW_LEARNED] may be taught to the keyboard.
     */
    @Synchronized fun used(word: String, lang: String, inDictionary: Boolean): Seen {
        val w = clean(word) ?: return Seen.NOT_A_WORD
        if (inDictionary) return Seen.KNOWN
        refresh()
        val day = day(now())
        val was = standing[uid("", w)]?.takeIf { it.how == How.KEPT } ?: standing[uid(lang, w)]
        return when (was?.how) {
            How.KEPT, How.LEARNED -> {
                val next = was.copy(uses = was.uses + 1, last = day, at = now(), by = device)
                // a known word's count is written on a new day or when it has doubled, not at every use: the file
                // would otherwise grow, and be carried again, with every word typed
                if (was.last != day || next.uses >= 2 * maxOf(1, written[was.uid] ?: was.uses)) put(next) else standing[was.uid] = next
                Seen.KNOWN
            }
            How.CANDIDATE -> {
                val uses = was.uses + 1
                val learnt = uses >= learnAfter
                put(was.copy(how = if (learnt) How.LEARNED else How.CANDIDATE, uses = uses, last = day, at = now(), by = device))
                if (learnt) Seen.NOW_LEARNED else Seen.CANDIDATE
            }
            // typed again after "forget": it starts again from nothing
            How.FORGOTTEN, null -> {
                val learnt = learnAfter <= 1
                put(Word(w, lang, if (learnt) How.LEARNED else How.CANDIDATE, 1, day, day, now(), device))
                if (learnt) Seen.NOW_LEARNED else Seen.CANDIDATE
            }
        }
    }

    /** The word was typed and then taken back (deleted, or corrected to something else): that counts against it. */
    @Synchronized fun undone(word: String, lang: String) {
        val w = clean(word) ?: return
        refresh()
        val was = standing[uid(lang, w)] ?: return
        if (was.how != How.CANDIDATE && was.how != How.LEARNED) return
        val uses = was.uses - 1
        // a learnt word taken back often enough is a candidate again; a candidate at nothing is no line at all
        when {
            uses <= 0 -> gone(was)
            else -> put(was.copy(how = if (uses >= learnAfter) was.how else How.CANDIDATE, uses = uses, at = now(), by = device))
        }
    }

    /** The words the keyboard should offer and swipe, with a 0..255 weight as its dictionaries count. */
    @Synchronized fun known(langs: Collection<String>): List<Pair<String, Int>> {
        refresh()
        return standing.values.filter { it.known && (it.lang.isEmpty() || it.lang in langs) }
            .map { it.word to if (it.how == How.KEPT) KEPT_WEIGHT else (LEARNED_WEIGHT + minOf(it.uses, 40)) }
    }

    private val written = HashMap<String, Int>()   // uid → the uses last written to the file

    private fun put(w: Word) {
        standing[w.uid] = w
        written[w.uid] = w.uses
        append(CarryJournal.line(w.uid, w.at, w.by, data(w)))
    }

    private fun gone(w: Word) {
        standing.remove(w.uid); written.remove(w.uid)
        append(CarryJournal.line(w.uid, now(), device, null))
    }

    private fun append(line: String) {
        own.parentFile?.mkdirs()
        SafeFile.appendLines(own, listOf(line))
        stamp = stampNow()
    }

    companion object {
        const val KIND = "words"
        const val LEARN_AFTER = 3
        const val KEPT_WEIGHT = 200
        const val LEARNED_WEIGHT = 140
        const val COMPACT_BYTES = 192 * 1024L
        const val MAX_LENGTH = 48

        fun uid(lang: String, word: String) = "$lang|$word"

        /** The family's date, 2026/12/21, on this device's clock. */
        fun day(ms: Long): String {
            val c = java.util.Calendar.getInstance(java.util.TimeZone.getDefault(), java.util.Locale.ROOT).apply { timeInMillis = ms }
            return String.format(java.util.Locale.ROOT, "%04d/%02d/%02d", c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH) + 1, c.get(java.util.Calendar.DAY_OF_MONTH))
        }

        /** A word worth a line: letters (with ' - . inside), no spaces, not a number, of a sane length. */
        fun clean(word: String?): String? {
            val w = word?.trim().orEmpty()
            if (w.isEmpty() || w.length > MAX_LENGTH || w.any { it.isWhitespace() || it == '\t' || it.isISOControl() }) return null
            if (w.none { it.isLetter() }) return null
            return w
        }

        fun data(w: Word): JSONObject = JSONObject().put("word", w.word).put("lang", w.lang).put("how", w.how.text)
            .put("uses", w.uses).put("first", w.first).put("last", w.last)

        private fun word(l: CarryJournal.Line): Word? {
            val d = l.data ?: return null
            val how = How.of(d.optString("how")) ?: return null
            val w = clean(d.optString("word")) ?: return null
            val lang = d.optString("lang")
            if (uid(lang, w) != l.uid) return null   // a line speaks only for the word its uid names
            return Word(w, lang, how, d.optInt("uses", 0).coerceIn(0, 1_000_000), d.optString("first"), d.optString("last"), l.at, l.by)
        }

        private fun newer(a: CarryJournal.Line, b: CarryJournal.Line) = if (a.at != b.at) a.at > b.at else a.by >= b.by

        /**
         * Every device's file read together: uid → the word that stands (see the class comment for the rule).
         * [texts] are whole files; a torn or foreign line is skipped, never fatal.
         */
        fun fold(texts: Iterable<String>): Map<String, Word> {
            // per uid and device, that device's last line; a tombstone is that device saying "I have no line for it"
            val last = HashMap<String, HashMap<String, CarryJournal.Line>>()
            for (t in texts) for (l in CarryJournal.parse(t)) {
                val per = last.getOrPut(l.uid) { HashMap() }
                val was = per[l.by]
                if (was == null || newer(l, was)) per[l.by] = l
            }
            val out = HashMap<String, Word>()
            for ((uid, per) in last) {
                val lines = per.values.toList()
                val words = lines.mapNotNull { l -> word(l)?.let { l to it } }
                val decision = words.filter { it.second.how.decided }.maxWithOrNull { a, b -> if (newer(a.first, b.first)) 1 else -1 }
                // the newest tombstone: an observation older than it was withdrawn (by its own device) or folded into a kept line
                val withdrawn = lines.filter { it.gone }.maxOfOrNull { it.at } ?: Long.MIN_VALUE
                val seen = words.filter { !it.second.how.decided && it.first.at > withdrawn }
                val after = seen.filter { decision == null || it.first.at > decision.first.at }
                val best = after.maxWithOrNull(compareBy<Pair<CarryJournal.Line, Word>> { it.second.uses }.thenBy { it.first.at }.thenBy { it.first.by })
                val stands: Word? = when {
                    decision == null -> best?.second
                    decision.second.how == How.KEPT -> decision.second.copy(uses = maxOf(decision.second.uses, seen.maxOfOrNull { it.second.uses } ?: 0))
                    else -> best?.second ?: decision.second     // forgotten, unless typed again since
                }
                if (stands != null) out[uid] = stands
            }
            // a word kept (under no language) stands over what was learnt of it under one, unless that was forgotten later
            for (k in out.values.filter { it.how == How.KEPT && it.lang.isEmpty() }.toList())
                for (o in out.values.filter { it.word == k.word && it.lang.isNotEmpty() }.toList())
                    if (o.how != How.FORGOTTEN || o.at < k.at) out.remove(o.uid)
            // and a "forget" newer than a keep takes the kept one down with it
            for (f in out.values.filter { it.how == How.FORGOTTEN }.toList())
                out[uid("", f.word)]?.takeIf { it.how == How.KEPT && it.at < f.at }?.let { out.remove(it.uid) }
            return out
        }
    }
}
