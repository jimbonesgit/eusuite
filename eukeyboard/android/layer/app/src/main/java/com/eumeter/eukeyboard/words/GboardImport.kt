// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.words

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.zip.ZipInputStream

/**
 * THE WORDS A PERSON ADDED TO GBOARD BY HAND, BROUGHT IN (docs/EUKEYBOARD.md §9).
 *
 * What Gboard gives away, measured on Gboard 17.0.9 (2026-12-23): Settings, Dictionary, Personal dictionary, a
 * language (or All languages), the three dots, Export shares one file `PersonalDictionary-<number>.zip` that holds
 * one entry, `dictionary.txt`:
 *
 *     # Gboard Dictionary version:2
 *     # Gboard Dictionary format:shortcut<TAB>word<TAB>language_tag<TAB>pos_tag
 *     <TAB>Quimbasse<TAB><TAB>
 *     zb<TAB>Zorbleth<TAB><TAB>
 *
 * (version 1 had three columns, without the last). That is ALL of it: the words the person typed into that list.
 * What Gboard learnt from typing never leaves Gboard, and no app can read it. So this reads that one file, says
 * what it would do before anything is written ([plan]), does it through the store's own Keep ([apply]) and can
 * take it back ([undo]).
 *
 * What does not come: a word's shortcut (a kept word here has none; counted, and said), and a Japanese entry's
 * reading (the word is kept if it is a word by the store's rule; the Japanese converter is not given it: §10.2).
 * A kept word belongs to every language (the store's rule), so the language Gboard had it under is read, shown,
 * and not written.
 *
 * Pure Kotlin, nothing of Android: tested on the JVM. Nothing is ever written to disk by reading a file, and
 * nothing here writes to Android's shared personal dictionary.
 */
object GboardImport {
    /** The most of dictionary.txt that is read (uncompressed), and of a file handed in at all. */
    const val MAX_TEXT_BYTES = 4 * 1024 * 1024
    const val MAX_FILE_BYTES = 8 * 1024 * 1024
    /** The most that is read and thrown away of a zip's other entries before the zip is refused. */
    private const val MAX_OTHER_BYTES = 16L * 1024 * 1024
    private const val MAX_ENTRIES = 256
    /** The most words one file brings: the store's own most ([WordStore.MAX_WORDS]). */
    const val MAX_WORDS = WordStore.MAX_WORDS
    const val ENTRY = "dictionary.txt"
    /** Kept free in this device's file for ordinary typing after a bringing-in ([room]). */
    private const val RESERVE_BYTES = 64 * 1024L

    /** Why a file is not read at all. */
    enum class Failure {
        /** Neither a zip nor a text with Gboard's header or tab-separated lines. */
        NOT_A_DICTIONARY,
        /** A zip, but with no dictionary.txt inside. */
        NO_DICTIONARY_IN_ZIP,
        /** Larger than a personal dictionary can be: refused unread (this is also the answer to a zip bomb). */
        TOO_BIG,
        /** A zip that cannot be read to its end. */
        BROKEN_ZIP,
    }

    /** One word of the file. [lang]: our two-letter lower-case code, "" for every language. [shortcut]: "" if none. */
    data class Entry(val word: String, val lang: String, val shortcut: String)

    /** Lines that bring nothing, counted by reason. */
    data class Skipped(
        /** A line with no word in it. */
        val empty: Int = 0,
        /** Not a word by [WordStore.clean]: a space inside, a sign other than ' - . */
        val notAWord: Int = 0,
        /** A word the file already listed above. */
        val duplicate: Int = 0,
        /** Longer than [WordStore.MAX_LENGTH]. */
        val tooLong: Int = 0,
        /** A line without a tab: not in Gboard's form. */
        val unreadable: Int = 0,
        /** Good words past [MAX_WORDS]. */
        val overCap: Int = 0,
    ) {
        val total get() = empty + notAWord + duplicate + tooLong + unreadable + overCap
    }

    data class Result(
        val words: List<Entry>,
        val skipped: Skipped,
        /** Shortcuts the file holds that are left behind (not Japanese). */
        val shortcuts: Int,
        /** Japanese entries whose reading is left behind. */
        val readings: Int,
        /** The file's own version figure, 0 when it has no header. */
        val version: Int,
        val failure: Failure?,
    ) {
        val ok get() = failure == null
    }

    private fun failed(f: Failure) = Result(emptyList(), Skipped(), 0, 0, 0, f)

    /** Reads Gboard's exported zip, or the dictionary.txt inside it. Never throws; never writes anything. */
    fun parse(bytes: ByteArray): Result {
        if (bytes.size > MAX_FILE_BYTES) return failed(Failure.TOO_BIG)
        val text: ByteArray = if (isZip(bytes)) {
            when (val e = entry(bytes)) {
                is Found.Text -> e.bytes
                is Found.No -> return failed(e.why)
            }
        } else bytes
        if (text.size > MAX_TEXT_BYTES) return failed(Failure.TOO_BIG)
        return parseText(text)
    }

    private fun isZip(b: ByteArray) = b.size >= 4 && b[0] == 'P'.code.toByte() && b[1] == 'K'.code.toByte() &&
        ((b[2].toInt() == 3 && b[3].toInt() == 4) || (b[2].toInt() == 5 && b[3].toInt() == 6))

    private sealed class Found {
        class Text(val bytes: ByteArray) : Found()
        class No(val why: Failure) : Found()
    }

    /**
     * dictionary.txt out of the zip, in memory only. The sizes a zip states are not believed: what is counted is
     * what really comes out, and reading stops at the limit, so a small file that unpacks to gigabytes costs at
     * most the limit. Every other entry is read past and thrown away, up to a limit of its own.
     */
    private fun entry(bytes: ByteArray): Found = try {
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var other = 0L
            var entries = 0
            val buf = ByteArray(16 * 1024)
            while (true) {
                val e = zip.nextEntry ?: break
                if (++entries > MAX_ENTRIES) return Found.No(Failure.TOO_BIG)
                val name = e.name.replace('\\', '/').substringAfterLast('/')
                if (!e.isDirectory && name.equals(ENTRY, ignoreCase = true)) {
                    val got = readAtMost(zip, MAX_TEXT_BYTES + 1)
                    return if (got.size > MAX_TEXT_BYTES) Found.No(Failure.TOO_BIG) else Found.Text(got)
                }
                while (true) {
                    val r = zip.read(buf)
                    if (r < 0) break
                    other += r
                    if (other > MAX_OTHER_BYTES) return Found.No(Failure.TOO_BIG)
                }
            }
            Found.No(if (entries == 0) Failure.BROKEN_ZIP else Failure.NO_DICTIONARY_IN_ZIP)
        }
    } catch (e: Exception) {
        Found.No(Failure.BROKEN_ZIP)
    }

    /** At most [n] bytes of [input] (InputStream.readNBytes is newer than the oldest Android this runs on). */
    fun readAtMost(input: InputStream, n: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (out.size() < n) {
            val r = input.read(buf, 0, minOf(buf.size, n - out.size()))
            if (r < 0) break
            out.write(buf, 0, r)
        }
        return out.toByteArray()
    }

    private fun parseText(raw: ByteArray): Result {
        val from = if (raw.size >= 3 && raw[0] == 0xEF.toByte() && raw[1] == 0xBB.toByte() && raw[2] == 0xBF.toByte()) 3 else 0
        // strictly UTF-8: a picture or any other file picked by mistake is told apart here, not read as words
        val text = try {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(raw, from, raw.size - from)).toString()
        } catch (e: Exception) {
            return failed(Failure.NOT_A_DICTIONARY)
        }
        if (text.indexOf('\u0000') >= 0) return failed(Failure.NOT_A_DICTIONARY)

        val words = ArrayList<Entry>()
        val seen = HashSet<String>()
        var empty = 0; var notAWord = 0; var duplicate = 0; var tooLong = 0; var unreadable = 0; var overCap = 0
        var shortcuts = 0; var readings = 0; var version = 0
        var header = false; var tabbed = 0

        for (l in text.lineSequence()) {
            val line = l.trimEnd('\r')
            if (line.isBlank() && '\t' !in line) continue
            if (line.startsWith("#")) {
                if (line.contains("Gboard Dictionary", ignoreCase = true)) {
                    header = true
                    VERSION.find(line)?.let { version = it.groupValues[1].toIntOrNull() ?: version }
                }
                continue
            }
            val cols = line.split('\t')
            if (cols.size < 2) { unreadable++; continue }
            tabbed++
            // shortcut, word, language tag, (version 2) part of speech
            val word = cols[1].trim()
            if (word.isEmpty()) { empty++; continue }
            val nfc = java.text.Normalizer.normalize(word, java.text.Normalizer.Form.NFC)
            if (nfc.length > WordStore.MAX_LENGTH) { tooLong++; continue }
            val w = WordStore.clean(nfc)
            if (w == null) { notAWord++; continue }
            val lang = lang(cols.getOrNull(2))
            val shortcut = cols[0].trim()
            // a shortcut is left behind whether its line brings the word or repeats one already listed
            if (shortcut.isNotEmpty()) { if (lang == "ja") readings++ else shortcuts++ }
            if (w in seen) { duplicate++; continue }
            if (words.size >= MAX_WORDS) { overCap++; continue }
            seen += w
            words += Entry(w, lang, shortcut)
        }
        if (!header && tabbed == 0) return failed(Failure.NOT_A_DICTIONARY)
        return Result(words, Skipped(empty, notAWord, duplicate, tooLong, unreadable, overCap), shortcuts, readings, version, null)
    }

    private val VERSION = Regex("version\\s*:\\s*(\\d+)", RegexOption.IGNORE_CASE)
    private val LANG_PART = Regex("[a-z]{2,3}")

    /** Gboard's language tag (en-US, fr_CA, ja-JP, en, or nothing) as the store's code: "en", "fr", "ja", "". */
    fun lang(tag: String?): String {
        val first = tag.orEmpty().trim().lowercase(java.util.Locale.ROOT).split('-', '_').firstOrNull().orEmpty()
        return if (LANG_PART.matches(first)) first else ""
    }

    // ── against the person's words as they stand ──

    /**
     * What bringing a file in WOULD do, said before anything is written.
     * [toKeep]: the words that will be kept, in the file's order ([fresh] of them the store never saw, [known] of
     * them it had learnt or seen, which become kept). [alreadyKept]: nothing to do. [forgotten]: words the person
     * told the keyboard to forget: they stay forgotten (a decision is not undone by a file), and are named.
     * [noRoom]: good words past what this device's file, or the store, can still hold.
     */
    data class Plan(
        val toKeep: List<Entry>,
        val fresh: Int,
        val known: Int,
        val alreadyKept: Int,
        val forgotten: List<String>,
        val noRoom: Int,
    )

    /**
     * How many bytes may still be appended to this device's own words file, given its size now. The store does not
     * read a file past [WordStore.MAX_FILE_BYTES], this device's own included, so a bringing-in must never grow
     * it past that; some is kept back for ordinary typing afterwards.
     */
    fun room(ownFileBytes: Long): Long = WordStore.MAX_FILE_BYTES - RESERVE_BYTES - ownFileBytes

    /**
     * The most bytes keeping [word] and then undoing it appends to the file: the kept line, and for the undo a
     * line and a tombstone; with [lines] lines of its own standing before, a tombstone and a line again for each.
     */
    internal fun cost(word: String, lines: Int = 0): Long {
        // a letter may be written as \uXXXX by the JSON writer: six bytes at the most for one char
        val b = word.sumOf { c -> if (c.code < 0x80) 1L else 6L }
        val line = 176 + 2 * b   // the fixed part of a line is about 155 bytes, a few more where / is written with a backslash before it
        val tomb = 80 + b
        return line + (line + tomb) + lines * (tomb + line + 16)
    }

    /** What standing lines say about each word: read once, for a whole file. */
    private fun standing(store: WordStore): Map<String, List<WordStore.Word>> = store.all().groupBy { it.word }

    /** Reads the store, writes nothing. [room]: see [room]; the default is no limit but the store's count of words. */
    fun plan(parsed: Result, store: WordStore, room: Long = Long.MAX_VALUE): Plan {
        val now = standing(store)
        var slots = MAX_WORDS - store.all().size
        var left = room
        val toKeep = ArrayList<Entry>()
        val forgotten = ArrayList<String>()
        var fresh = 0; var known = 0; var already = 0; var noRoom = 0
        for (e in parsed.words) {
            val lines = now[e.word].orEmpty()
            when {
                lines.any { it.how == WordStore.How.KEPT } -> already++
                lines.any { it.how == WordStore.How.FORGOTTEN } -> forgotten += e.word
                else -> {
                    val mine = lines.count { it.by == store.device }
                    val c = cost(e.word, mine)
                    // a word seen under no language already has the line a kept word takes; any other needs a new one
                    val slot = if (lines.any { it.lang.isEmpty() }) 0 else 1
                    if (c > left || slot > slots) { noRoom++; continue }
                    left -= c; slots -= slot
                    toKeep += e
                    if (lines.isEmpty()) fresh++ else known++
                }
            }
        }
        return Plan(toKeep, fresh, known, already, forgotten, noRoom)
    }

    /** One word that was kept by [apply]: the line [WordStore.keep] wrote, and what stood for the word before. */
    data class Step(val kept: WordStore.Word, val before: List<WordStore.Word>)

    /** What [apply] did: hand it to [undo] to take it back. [complete]: false when writing failed part of the way. */
    data class Applied(val steps: List<Step>, val complete: Boolean = true) {
        val kept get() = steps.size
    }

    /**
     * Keeps [plan]'s words through the store's own [WordStore.keep], one by one. The store is looked at again
     * first, so a word kept or forgotten since the plan was shown is left as the person now has it. Bringing the
     * same file in twice keeps nothing the second time.
     */
    fun apply(plan: Plan, store: WordStore): Applied {
        val now = standing(store)
        val steps = ArrayList<Step>()
        for (e in plan.toKeep) {
            val before = now[e.word].orEmpty()
            if (before.any { it.how == WordStore.How.KEPT || it.how == WordStore.How.FORGOTTEN }) continue
            // a write that fails (a full disk) stops the bringing-in there: what was kept so far is said, and can be undone
            val kept = try { store.keep(e.word) } catch (x: Exception) { return Applied(steps, false) } ?: continue
            steps += Step(kept, before)
        }
        return Applied(steps)
    }

    /** What [undo] did. [left]: words changed since they were brought in (forgotten, or another device's now), not touched. */
    data class Undone(val removed: Int, val restored: Int, val left: Int)

    /**
     * Takes back what [apply] did, word by word, to what stood before.
     *
     * A word the store had never seen is WITHDRAWN, not forgotten: this device's kept line becomes a tombstone (a
     * "gone" line, the carrier's way of saying "this device has no line for it"), so on a device that carries the
     * files the word is simply no longer there, and typing it later is learnt as any new word is. The store has no
     * public withdraw, so it is done with two calls it does have: the kept line is replaced by a seen-once line
     * ([WordStore.restore]) and that one typing is taken back ([WordStore.undone]), which leaves the tombstone.
     * A word the store had learnt or seen gets its lines back as they were (said now, by this device, as the
     * store's undo of a Forget does).
     */
    fun undo(applied: Applied, store: WordStore): Undone {
        var removed = 0; var restored = 0; var left = 0
        for (s in applied.steps.asReversed()) {
            val w = s.kept.word
            val stands = store.find(w, "")
            if (stands == null || stands.how != WordStore.How.KEPT || stands.by != store.device) { left++; continue }
            val under = s.before.firstOrNull { it.lang.isEmpty() }
            if (under != null) {
                // it was seen under no language: that line is put back over the kept one
                store.restore(under)
            } else {
                store.restore(s.kept.copy(how = WordStore.How.CANDIDATE, uses = 1))
                store.undone(w, "")
            }
            // Keep took this device's own lines under a language away (another device's stand in its own file)
            for (o in s.before) if (o.lang.isNotEmpty() && o.by == store.device) store.restore(o)
            if (s.before.isEmpty()) removed++ else restored++
        }
        return Undone(removed, restored, left)
    }
}
