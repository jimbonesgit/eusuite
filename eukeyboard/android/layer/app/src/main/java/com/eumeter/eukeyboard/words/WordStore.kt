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
        // each file is read, folded and let go in turn: never every file in memory at once. A file over the door's
        // size, or past the count the door allows, is not read at all (it did not come by the door).
        val files = File(dir, KIND).listFiles().orEmpty().filter { it.name.endsWith(".jsonl") && it.length() <= MAX_FILE_BYTES }
            .sortedBy { it.name }.take(MAX_FILES)
        standing = HashMap(fold(files.asSequence().map { it.name to runCatching { it.readText() }.getOrDefault("") }, now()))
        // a long file of one's own is written down to its last line per word, and what was only ever seen, long ago, is let go
        own.takeIf { it.isFile && it.length() > COMPACT_BYTES }?.let { f ->
            runCatching { SafeFile.writeText(f, prune(CarryJournal.compact(f.readText()), now())) }
        }
        stamp = stampNow(); loaded = true
        return true
    }

    @Synchronized fun all(): List<Word> {
        refresh()
        return standing.values.groupBy { it.word }.values.flatMap(::said).sortedWith(compareByDescending<Word> { it.at }.thenBy { it.word })
    }
    @Synchronized fun find(word: String, lang: String): Word? { refresh(); return of(word).let { l -> l.firstOrNull { it.lang == lang } ?: l.firstOrNull { it.lang.isEmpty() } } }
    /** What stands for [word], after [said]. */
    private fun of(word: String): List<Word> = said(standing.values.filter { it.word == word })
    /** Whether [word] stands as forgotten in any language. */
    @Synchronized fun forgotten(word: String): Boolean { refresh(); return of(word).any { it.how == How.FORGOTTEN } }

    /**
     * Kept for good, at once (the person's own act). A name belongs to every language, so it is kept under none.
     * [typed]: the keeping is also one typing of it (the + on the strip puts the word in the text).
     */
    @Synchronized fun keep(word: String, typed: Boolean = false): Word? {
        val w = clean(word) ?: return null
        refresh()
        val was = standing.values.filter { it.word == w }
        val day = day(now())
        val kept = Word(w, "", How.KEPT, (was.maxOfOrNull { if (it.how == How.FORGOTTEN) 0 else it.uses } ?: 0) + (if (typed) 1 else 0),
            was.filter { it.how != How.FORGOTTEN }.minOfOrNull { it.first } ?: day, day, now(), device)
        put(kept)
        // what was learnt of it under a language is now said once, by the kept line
        for (o in was) if (o.lang.isNotEmpty() && o.by == device) gone(o)
        return kept
    }

    /**
     * Forgotten: not offered again, not relearnt by reading this. Like keeping, it is the person's word about the
     * WORD, so it is said once, under no language, and is newer than everything any device counted ([said]).
     */
    @Synchronized fun forget(word: String, @Suppress("UNUSED_PARAMETER") lang: String = ""): Boolean {
        val w = clean(word) ?: return false
        refresh()
        val was = standing.values.filter { it.word == w }
        val day = day(now())
        put(Word(w, "", How.FORGOTTEN, 0, was.minOfOrNull { it.first.ifEmpty { day } } ?: day, day, now(), device))
        for (o in was) if (o.lang.isNotEmpty() && o.by == device) gone(o)
        return true
    }

    /**
     * A word was typed and left standing. [inDictionary]: a dictionary already knows it (then it is not ours to keep
     * a line about). Returns what it now is; only [Seen.KNOWN] and [Seen.NOW_LEARNED] may be taught to the keyboard.
     */
    @Synchronized fun used(word: String, lang: String, inDictionary: Boolean): Seen {
        val w = countable(word) ?: return Seen.NOT_A_WORD
        if (inDictionary) return Seen.KNOWN
        refresh()
        val day = day(now())
        val was = of(w).let { l -> l.firstOrNull { it.how == How.KEPT } ?: l.firstOrNull { it.lang == lang && it.how != How.FORGOTTEN } }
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
        val was = of(w).firstOrNull { it.lang == lang } ?: return
        if (was.how != How.CANDIDATE && was.how != How.LEARNED) return
        // only what this device itself counted is taken back by it: another device's line is that device's to lower
        if (was.by != device) return
        val uses = was.uses - 1
        // a learnt word taken back often enough is a candidate again; a candidate at nothing is no line at all
        when {
            uses <= 0 -> gone(was)
            else -> put(was.copy(how = if (uses >= learnAfter) was.how else How.CANDIDATE, uses = uses, at = now(), by = device))
        }
    }

    /** Every line that stood for one word, one per language, those that did not show ([said]) too. For [back]. */
    data class Before(val word: String, val lines: List<Word>)

    /** How [word] stands now, to be put [back] if the keeping or forgetting that comes next is taken back. */
    @Synchronized fun before(word: String): Before? {
        val w = clean(word) ?: return null
        refresh()
        return Before(w, standing.values.filter { it.word == w })
    }

    /**
     * Undo of a [keep] or a [forget]: the word stands exactly as it stood at [b], here and on every device that
     * reads the files, also one that had already read what is taken back. The file is a journal, so nothing is
     * rubbed out: this device says anew what it had said before, and "I have no line" ([gone]) where it had none.
     * What another device wrote is left to that device's own file, with one exception: a "forget" of this device's
     * own that stood under newer countings has to be said again NOW, and would silence them; so those are said
     * again after it.
     */
    @Synchronized fun back(b: Before) {
        refresh()
        val then = b.lines.associateBy { it.uid }
        val since = standing.values.filter { it.word == b.word }
        var t = maxOf(now(), (since + b.lines).maxOfOrNull { it.at + 1 } ?: 0L)
        for (o in since) {
            val was = then[o.uid]
            if (o != was && o.by == device && was?.by != device) gone(o)
        }
        // a line that did not show, being older than a decision, is not said anew: it would then be newer than it
        val shown = said(b.lines)
        val decided = b.lines.filter { it.how.decided }.maxWithOrNull(compareBy<Word> { it.at }.thenBy { it.by })
        var forgotAnew = false
        for (was in b.lines.filter { it in shown || it === decided || it.by != device }.sortedBy { it.at }) {
            val untouched = standing[was.uid] == was
            when {
                forgotAnew || (!untouched && was.by == device) -> {
                    put(was.copy(at = t++, by = device))
                    if (was.how == How.FORGOTTEN) forgotAnew = true
                }
                was.uid !in standing -> standing[was.uid] = was
            }
        }
    }

    /** The words the keyboard should offer and swipe, with a 0..255 weight as its dictionaries count. */
    @Synchronized fun known(langs: Collection<String>): List<Pair<String, Int>> {
        refresh()
        return standing.values.groupBy { it.word }.values.flatMap(::said).filter { it.known && (it.lang.isEmpty() || it.lang in langs) }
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
        append(CarryJournal.line(w.uid, maxOf(now(), w.at), device, null))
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
        /** What the family door carries at most, and so what is read at most: files, bytes a file, words in all. */
        const val MAX_FILES = 32
        const val MAX_FILE_BYTES = 512 * 1024L
        const val MAX_WORDS = 20_000
        /** A line dated further ahead than this is a wrong clock or a forgery: it is not believed. */
        const val AHEAD_MS = 24 * 3600_000L
        /** A word only ever seen, and not for this long, is dropped when a device's own file is written down. */
        const val CANDIDATE_DAYS = 90
        private val DATE = Regex("\\d{4}/\\d{2}/\\d{2}")
        private val LANG = Regex("[a-z]{0,8}")

        /** The device a file speaks for: its name up to the first dot ("a1b2c3d4.conflict-1.jsonl" is a1b2c3d4's). */
        /**
         * WHAT THE LINES ABOUT ONE WORD SAY TOGETHER. A word can have a line under each language it was typed in
         * and one under none. Keeping and forgetting are the person's word about the word itself, whatever the
         * language: the newest of those decides. Kept: that line alone. Forgotten: that line alone, unless the word
         * was typed again SINCE (it then starts again, and what was counted since is what stands). No decision: what
         * each language counted. So a word is never listed as kept and forgotten at once, on any device that reads
         * the same lines.
         */
        fun said(lines: List<Word>): List<Word> {
            val decided = lines.filter { it.how == How.KEPT || it.how == How.FORGOTTEN }.maxWithOrNull(compareBy<Word> { it.at }.thenBy { it.by })
                ?: return lines
            if (decided.how == How.KEPT) return listOf(decided)
            return lines.filter { it.how != How.KEPT && it.how != How.FORGOTTEN && it.at > decided.at }.ifEmpty { listOf(decided) }
        }

        fun deviceOf(fileName: String): String = fileName.substringBefore('.')

        /** [text] (a compacted file of one device) without candidates not seen for [CANDIDATE_DAYS]. */
        fun prune(text: String, now: Long): String {
            val before = now - CANDIDATE_DAYS * 24 * 3600_000L
            return CarryJournal.parse(text).filter { l -> !(l.data?.optString("how") == How.CANDIDATE.text && l.at < before) }
                .joinToString("") { it.text() + "\n" }
        }

        fun uid(lang: String, word: String) = "$lang|$word"

        /** The family's date, 2026/12/21, on this device's clock. */
        fun day(ms: Long): String {
            val c = java.util.Calendar.getInstance(java.util.TimeZone.getDefault(), java.util.Locale.ROOT).apply { timeInMillis = ms }
            return String.format(java.util.Locale.ROOT, "%04d/%02d/%02d", c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH) + 1, c.get(java.util.Calendar.DAY_OF_MONTH))
        }

        /**
         * A word worth a line: letters, their marks and digits, with ' ’ - . allowed inside; at least one letter; of a
         * sane length; in one normal form. No spaces, no control or invisible characters (which could make a word
         * read as another on the page), no other signs: an address or a link is not a word.
         */
        fun clean(word: String?): String? {
            val w = java.text.Normalizer.normalize(word?.trim().orEmpty(), java.text.Normalizer.Form.NFC)
            if (w.isEmpty() || w.length > MAX_LENGTH) return null
            var letters = 0
            var i = 0
            while (i < w.length) {
                val c = w.codePointAt(i)
                when (Character.getType(c).toByte()) {
                    Character.UPPERCASE_LETTER, Character.LOWERCASE_LETTER, Character.TITLECASE_LETTER,
                    Character.MODIFIER_LETTER, Character.OTHER_LETTER -> letters++
                    Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.DECIMAL_DIGIT_NUMBER -> {}
                    else -> if (c != '\''.code && c != '’'.code && c != '-'.code && c != '.'.code) return null
                }
                i += Character.charCount(c)
            }
            return w.takeIf { letters > 0 }
        }

        /**
         * [word] as it is saved when it was typed where a sentence begins: its one capital, the first letter's, is
         * the sentence's and not the word's ("Respect" is "respect"). A word with a capital further in is left.
         */
        fun sentence(word: String): String =
            if (word.isNotEmpty() && word[0].isUpperCase() && word.drop(1).none { it.isUpperCase() }) word.replaceFirstChar { it.lowercase() } else word

        /** A word the keyboard may start counting by itself: [clean], and no digit in it (a code, a part number, half a password). */
        fun countable(word: String?): String? = clean(word)?.takeIf { w -> w.none { it.isDigit() } }

        fun data(w: Word): JSONObject = JSONObject().put("word", w.word).put("lang", w.lang).put("how", w.how.text)
            .put("uses", w.uses).put("first", w.first).put("last", w.last)

        private fun word(l: CarryJournal.Line): Word? {
            val d = l.data ?: return null
            val how = How.of(d.optString("how")) ?: return null
            val w = clean(d.optString("word")) ?: return null
            val lang = d.optString("lang")
            if (!LANG.matches(lang) || uid(lang, w) != l.uid) return null   // a line speaks only for the word its uid names
            fun day(s: String) = s.takeIf { DATE.matches(it) }.orEmpty()
            return Word(w, lang, how, d.optInt("uses", 0).coerceIn(0, 1_000_000), day(d.optString("first")), day(d.optString("last")), l.at, l.by)
        }

        private fun newer(a: CarryJournal.Line, b: CarryJournal.Line) = if (a.at != b.at) a.at > b.at else a.by >= b.by

        /**
         * Every device's file read together: uid → the word that stands (see the class comment for the rule).
         * [files] are (file name, whole text). A torn or foreign line is skipped, never fatal. Not believed, and
         * skipped: a line that speaks as another device than its file's ([deviceOf]: nobody can write as this
         * device by sending a file under another name); a line dated more than [AHEAD_MS] after [now] (a wrong
         * clock or a forged decision that nothing later could ever overrule); words past [MAX_WORDS].
         */
        fun fold(files: Sequence<Pair<String, String>>, now: Long): Map<String, Word> {
            // per uid and device, that device's last line; a tombstone is that device saying "I have no line for it"
            val last = HashMap<String, HashMap<String, CarryJournal.Line>>()
            for ((name, t) in files) {
                val device = deviceOf(name)
                for (l in CarryJournal.parse(t)) {
                    if (l.by != device || l.at > now + AHEAD_MS || l.uid.length > MAX_LENGTH + 10) continue
                    if (last.size >= MAX_WORDS && l.uid !in last) continue
                    val per = last.getOrPut(l.uid) { HashMap() }
                    val was = per[l.by]
                    if (was == null || newer(l, was)) per[l.by] = l
                }
            }
            val out = HashMap<String, Word>()
            for ((uid, per) in last) {
                val lines = per.values.toList()
                val words = lines.mapNotNull { l -> word(l)?.let { l to it } }
                val decision = words.filter { it.second.how.decided }.maxWithOrNull { a, b -> if (newer(a.first, b.first)) 1 else -1 }
                // a tombstone is a device's own last line, so its earlier observation is already gone from [per]:
                // it withdraws that device's line and no other's
                val seen = words.filter { !it.second.how.decided }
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
