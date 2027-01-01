package com.fsck.k9.ui.messageview

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * eumail (layer file, laid by eumail/android/apply.py into legacy/ui/legacy): the plain part of "a mail in
 * another language is translated" (docs/EUMAIL.md §14, the phone). No Android types in here, so
 * eumail/android/tests/translate_test.sh runs it on this computer's Java against stand-in servers.
 *
 * What it knows, each as the desktop's engine does it (Thunderbird 161's TranslationsParent.sys.mjs):
 *   - Mozilla's two lists: which records are usable ([usable]: the highest version with major version
 *     [MODEL_MAJOR], no variants, no "lex" files, each pair's files at its model's version) and which
 *     translator binary ([wasm]: major version [WASM_MAJOR]);
 *   - which steps translate one language into another ([plan]): directly, or through English in two;
 *   - which of the person's languages a mail is turned into, and when a mail is left alone ([decide]);
 *   - where the lists and files come from, the once-a-day rule, the size and SHA-256 check ([Source]).
 *
 * Mozilla's signature on the lists is NOT checked (as on the desktop): the lists are trusted as far as
 * HTTPS to Mozilla's server goes; every file is used only if its size and SHA-256 are the list's.
 */
object EumailTranslateCore {
    /** Who waits for the translator: what a person asked for, in the order asked, then the rest in the order it came. Main thread. */
    class Turns<T : Any> {
        private val asked = ArrayDeque<T>()
        private val others = ArrayDeque<T>()
        fun add(one: T, first: Boolean) = (if (first) asked else others).addLast(one)
        /** Before all nobody has pressed for: the mail just opened, and one in hand that had to make room. */
        fun ahead(one: T) = others.addFirst(one)
        /** Who is next. */
        fun peek(): T? = asked.firstOrNull() ?: others.firstOrNull()
        fun first(which: (T) -> Boolean) {
            val one = others.firstOrNull(which) ?: return
            others.remove(one)
            asked.addLast(one)
        }
        fun next(): T? = asked.removeFirstOrNull() ?: others.removeFirstOrNull()
        fun remove(which: (T) -> Boolean): Boolean = asked.removeAll(which) or others.removeAll(which)

        /** Everyone sent home: who they were. */
        fun clear(): List<T> = (asked + others).also {
            asked.clear()
            others.clear()
        }
    }

    const val LISTS = "https://firefox.settings.services.mozilla.com/v1/buckets/main/collections/" // Mozilla's settings server
    const val FILES = "https://firefox-settings-attachments.cdn.mozilla.net/" // Mozilla's file server for these lists
    const val MODELS = "translations-models-v2"
    const val WASM = "translations-wasm-v2"
    const val MODEL_MAJOR = 3 // LANGUAGE_MODEL_MAJOR_VERSION_MIN / _MAX of the engine whose bergamot-translator.js the layer carries
    const val WASM_MAJOR = 4  // BERGAMOT_MAJOR_VERSION of the same engine
    const val PIVOT = "en"
    const val DAY = 24L * 3600 * 1000
    const val HOUR = 3600L * 1000
    const val MONTH = 30 * DAY // a list older than this is not used before it was read again, where that can be
    const val FEW = 6         // fewer letters than this: too little to tell a language
    const val SHORT = 40      // fewer than this: Android's own telling is not relied on
    const val SAMPLE = 6000   // letters of the mail the language is told from
    const val CONFIDENT = 0.7f

    data class Record(
        val id: String,
        val name: String,
        val sourceLanguage: String,
        val targetLanguage: String,
        val fileType: String,
        val version: String,
        val variant: String,
        val location: String,
        val size: Long,
        val hash: String,
    )

    /** One translator run: the files that turn [from] into [to]. */
    data class Step(val from: String, val to: String, val files: Map<String, Record>)

    /** What translating needs: the binary and one step, or two through English. */
    data class Plan(val from: String, val to: String, val steps: List<Step>, val wasm: Record) {
        val records: List<Record> get() = listOf(wasm) + steps.flatMap { step -> step.files.values }
    }

    // ── the three choices ────────────────────────────────────────────────────────────────────────────
    const val AUTO = "auto" // translate
    const val ASK = "ask"   // offer (the phone's default: the files are large and the phone may be on mobile data)
    const val OFF = "off"   // leave
    fun mode(kept: String?): String = if (kept == AUTO || kept == OFF) kept else ASK

    // ── languages ────────────────────────────────────────────────────────────────────────────────────
    private fun base(tag: String): String = tag.trim().lowercase().replace('_', '-').substringBefore('-')

    /** The script a tag names or (Chinese only) implies; "" when it says nothing about one. */
    private fun script(tag: String): String {
        val parts = tag.trim().lowercase().replace('_', '-').split('-')
        parts.drop(1).firstOrNull { it.length == 4 && it.all { c -> c in 'a'..'z' } }?.let { return it }
        if (parts[0] == "zh") {
            return if (parts.drop(1).any { it == "tw" || it == "hk" || it == "mo" }) "hant" else "hans"
        }
        return ""
    }

    /** The same language (German is German whatever the country; Chinese in the two scripts is two). */
    fun same(a: String?, b: String?): Boolean {
        if (a.isNullOrBlank() || b.isNullOrBlank()) return false
        if (base(a) != base(b) || base(a).isEmpty()) return false
        val sa = script(a)
        val sb = script(b)
        return sa.isEmpty() || sb.isEmpty() || sa == sb
    }

    /**
     * The language a mail is in, from what the phone's own classifier says ([guesses]: language tag and how
     * sure, most likely first), or null when it is not sure enough to act on.
     */
    fun told(guesses: List<Pair<String, Float>>): String? {
        val (tag, score) = guesses.maxByOrNull { it.second } ?: return null
        if (score < CONFIDENT || tag.isBlank() || base(tag) == "und" || base(tag) == "un") return null
        return tag
    }

    /** The mail's language if it is to be translated or offered; null to leave the mail alone. */
    fun decide(language: String?, own: List<String>, never: Collection<String>): String? {
        if (language.isNullOrBlank()) return null
        if (own.any { same(it, language) }) return null
        if (never.any { same(it, language) }) return null
        return language
    }

    /** The first of the person's languages that is not the mail's: what the line offers before any list is read. */
    fun firstOther(language: String, own: List<String>): String? = own.firstOrNull { !same(it, language) }

    // ── versions (the engine compares them with Mozilla's version comparator; this is that order for a.b[x][n]) ──
    private val PART = Regex("^(\\d*)(\\D*)(\\d*)(.*)$")

    fun compareVersions(a: String, b: String): Int {
        val pa = a.split('.')
        val pb = b.split('.')
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val ma = PART.find(pa.getOrElse(i) { "0" })!!.groupValues
            val mb = PART.find(pb.getOrElse(i) { "0" })!!.groupValues
            val n = (ma[1].toLongOrNull() ?: 0L).compareTo(mb[1].toLongOrNull() ?: 0L)
            if (n != 0) return n
            val s = compareLetters(ma[2], mb[2])
            if (s != 0) return s
            val c = (ma[3].toLongOrNull() ?: 0L).compareTo(mb[3].toLongOrNull() ?: 0L)
            if (c != 0) return c
            val d = compareLetters(ma[4], mb[4])
            if (d != 0) return d
        }
        return 0
    }

    /** "3.0a" is before "3.0": a part with letters after its number is a pre-release of the part without. */
    private fun compareLetters(a: String, b: String): Int = when {
        a.isEmpty() && b.isEmpty() -> 0
        a.isEmpty() -> 1
        b.isEmpty() -> -1
        else -> a.compareTo(b)
    }

    /** The engine's isBetterRecordVersion: within [min].x … [max].x, and newer than [best]. */
    fun better(min: Int, max: Int, version: String, best: String?): Boolean =
        compareVersions("$min.0a", version) <= 0 && compareVersions("${max + 1}.0a", version) > 0 &&
            (best == null || compareVersions(best, version) < 0)

    private fun newest(records: List<Record>, min: Int, max: Int, key: (Record) -> String): List<Record> {
        val best = LinkedHashMap<String, Record>()
        for (r in records) {
            if (r.version.isEmpty()) continue
            val k = key(r)
            if (better(min, max, r.version, best[k]?.version)) best[k] = r
        }
        return best.values.toList()
    }

    /** The language files this engine can use, out of the whole list. */
    fun usable(all: List<Record>): List<Record> {
        val plain = all.filter { it.variant.isEmpty() && it.fileType != "lex" && it.sourceLanguage.isNotEmpty() && it.targetLanguage.isNotEmpty() }
        val top = newest(plain, MODEL_MAJOR, MODEL_MAJOR) { it.name + "\u0000" + it.sourceLanguage + "," + it.targetLanguage }
        val out = ArrayList<Record>()
        for ((_, group) in top.groupBy { it.sourceLanguage + "," + it.targetLanguage }) {
            val version = group.firstOrNull { it.fileType == "model" }?.version ?: continue
            out += group.filter { it.version == version }
        }
        return out
    }

    /** The translator binary this engine's glue can drive, out of the whole list. */
    fun wasm(all: List<Record>): Record? =
        newest(all.filter { it.name == "bergamot-translator" }, WASM_MAJOR, WASM_MAJOR) { it.name }.firstOrNull()

    private fun step(models: List<Record>, from: String, to: String): Step? {
        val model = models.firstOrNull { it.fileType == "model" && same(it.sourceLanguage, from) && same(it.targetLanguage, to) } ?: return null
        val group = models.filter { it.sourceLanguage == model.sourceLanguage && it.targetLanguage == model.targetLanguage }
        val files = LinkedHashMap<String, Record>()
        files["model"] = model
        val vocab = group.firstOrNull { it.fileType == "vocab" }
        val src = group.firstOrNull { it.fileType == "srcvocab" }
        val trg = group.firstOrNull { it.fileType == "trgvocab" }
        when {
            vocab != null && src == null && trg == null -> files["vocab"] = vocab
            vocab == null && src != null && trg != null -> { files["srcvocab"] = src; files["trgvocab"] = trg }
            else -> return null // the engine refuses a pair with no vocabulary, or with both kinds
        }
        return Step(model.sourceLanguage, model.targetLanguage, files)
    }

    /** The languages a mail can be translated from for a person whose languages are [own]. */
    fun languages(models: List<Record>, own: List<String>): List<String> {
        val files = usable(models)
        return files.map { it.sourceLanguage }.distinct().filter { from -> own.any { !same(it, from) && steps(files, from, it) != null } }
    }

    private fun steps(models: List<Record>, from: String, to: String): List<Step>? {
        if (same(from, to)) return null
        step(models, from, to)?.let { return listOf(it) }
        if (same(from, PIVOT) || same(to, PIVOT)) return null
        val first = step(models, from, PIVOT) ?: return null
        val second = step(models, PIVOT, to) ?: return null
        return listOf(first, second)
    }

    /**
     * How a mail in [language] is translated for a person whose languages are [own] (most wanted first):
     * into the first of them the translator can write from that language. Null: the translator does not
     * know the language, or can write none of the person's.
     */
    fun plan(models: List<Record>, wasmList: List<Record>, language: String, own: List<String>): Plan? {
        val binary = wasm(wasmList) ?: return null
        val files = usable(models)
        for (target in own) {
            if (same(target, language)) continue
            val s = steps(files, language, target) ?: continue
            return Plan(s.first().from, s.last().to, s, binary)
        }
        return null
    }

    // ── reading Mozilla's lists (a small JSON reader: the JVM this is tested on has none of Android's) ──
    class Json(private val s: String) {
        private var i = 0
        fun value(): Any? {
            ws()
            if (i >= s.length) throw IOException("the list ends too early")
            return when (val c = s[i]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> str()
                't' -> word("true", true)
                'f' -> word("false", false)
                'n' -> word("null", null)
                else -> if (c == '-' || c in '0'..'9') num() else throw IOException("the list is not JSON")
            }
        }
        private fun ws() { while (i < s.length && s[i].isWhitespace()) i++ }
        private fun word(w: String, v: Any?): Any? {
            if (!s.startsWith(w, i)) throw IOException("the list is not JSON")
            i += w.length
            return v
        }
        private fun num(): Any {
            val start = i
            while (i < s.length && (s[i] in '0'..'9' || s[i] in "+-.eE")) i++
            val t = s.substring(start, i)
            return t.toLongOrNull() ?: t.toDoubleOrNull() ?: throw IOException("the list is not JSON")
        }
        private fun str(): String {
            val b = StringBuilder()
            i++
            while (true) {
                if (i >= s.length) throw IOException("the list ends too early")
                val c = s[i++]
                when (c) {
                    '"' -> return b.toString()
                    '\\' -> {
                        if (i >= s.length) throw IOException("the list ends too early")
                        when (val e = s[i++]) {
                            'n' -> b.append('\n'); 't' -> b.append('\t'); 'r' -> b.append('\r')
                            'b' -> b.append('\b'); 'f' -> b.append('\u000C')
                            'u' -> {
                                if (i + 4 > s.length) throw IOException("the list ends too early")
                                b.append(s.substring(i, i + 4).toIntOrNull(16)?.toChar() ?: throw IOException("the list is not JSON"))
                                i += 4
                            }
                            else -> b.append(e)
                        }
                    }
                    else -> b.append(c)
                }
            }
        }
        private fun arr(): List<Any?> {
            val out = ArrayList<Any?>()
            i++
            ws()
            if (i < s.length && s[i] == ']') { i++; return out }
            while (true) {
                out += value()
                ws()
                if (i >= s.length) throw IOException("the list ends too early")
                when (s[i++]) { ',' -> {}; ']' -> return out; else -> throw IOException("the list is not JSON") }
            }
        }
        private fun obj(): Map<String, Any?> {
            val out = LinkedHashMap<String, Any?>()
            i++
            ws()
            if (i < s.length && s[i] == '}') { i++; return out }
            while (true) {
                ws()
                if (i >= s.length || s[i] != '"') throw IOException("the list is not JSON")
                val k = str()
                ws()
                if (i >= s.length || s[i++] != ':') throw IOException("the list is not JSON")
                out[k] = value()
                ws()
                if (i >= s.length) throw IOException("the list ends too early")
                when (s[i++]) { ',' -> {}; '}' -> return out; else -> throw IOException("the list is not JSON") }
            }
        }
    }

    /** The records of a list as Mozilla's server answers it ({"data": [...]}); a record without a file is left out. */
    fun parseRecords(json: String): List<Record> {
        val root = Json(json).value() as? Map<*, *> ?: throw IOException("the list of languages was not a list")
        val data = root["data"] as? List<*> ?: throw IOException("the list of languages was not a list")
        val out = ArrayList<Record>()
        for (item in data) {
            val r = item as? Map<*, *> ?: continue
            val a = r["attachment"] as? Map<*, *> ?: continue
            val location = a["location"] as? String ?: continue
            val hash = (a["hash"] as? String)?.lowercase() ?: continue
            val size = (a["size"] as? Number)?.toLong() ?: (a["size"] as? String)?.toLongOrNull() ?: continue
            if (!SAFE_LOCATION.matches(location) || location.contains("..") || !HASH.matches(hash) || size <= 0) continue
            out += Record(
                id = r["id"] as? String ?: continue,
                name = r["name"] as? String ?: "",
                sourceLanguage = r["sourceLanguage"] as? String ?: "",
                targetLanguage = r["targetLanguage"] as? String ?: "",
                fileType = r["fileType"] as? String ?: "",
                version = r["version"] as? String ?: "",
                variant = r["variant"] as? String ?: "",
                location = location,
                size = size,
                hash = hash,
            )
        }
        return out
    }

    private val SAFE_LOCATION = Regex("^[A-Za-z0-9][A-Za-z0-9._/-]*$")
    private val HASH = Regex("^[0-9a-f]{64}$")

    // ── the files ────────────────────────────────────────────────────────────────────────────────────
    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }

    /** A file is the one Mozilla lists: its size, then its SHA-256. */
    fun good(file: File, record: Record): Boolean = file.isFile && file.length() == record.size && sha256(file) == record.hash

    fun keptName(record: Record): String = record.id.replace(Regex("[^\\w.-]"), "_") + "-" + record.hash.take(16)

    /** A list kept at [readAt] is still today's at [now]. */
    fun fresh(readAt: Long, now: Long): Boolean = readAt in 1..now && now - readAt < DAY

    /**
     * Where the lists and the files come from, and where they are kept.
     * [folder]: kept for good (the app's files). [scratch]: unpacked copies, which may be thrown away (the app's cache).
     */
    class Source(
        private val folder: File,
        private val scratch: File,
        private val lists: String = LISTS,
        private val files: String = FILES,
        private val now: () -> Long = System::currentTimeMillis,
        /** Where a day-old list is read again while the kept one serves; null: the one who asks waits for it. */
        private val behind: java.util.concurrent.Executor? = null,
    ) {
        private class Held(val records: List<Record>, val until: Long)
        private val held = HashMap<String, Held>()
        /** Files whose sum was read since eumail started, as they were then: 60 MB were summed again for every mail. */
        private val summed = java.util.concurrent.ConcurrentHashMap<String, Long>()
        @Volatile var fetches = 0 // how many times a server was asked (for the tests)
            private set

        private fun listFile(name: String) = File(folder, "$name.json")
        private fun stampFile(name: String) = File(folder, "$name.at")
        private fun readAt(name: String): Long = try { stampFile(name).readText().trim().toLong() } catch (e: Exception) { 0L }
        private fun keptList(name: String): List<Record>? = try { parseRecords(listFile(name).readText()) } catch (e: Exception) { null }

        /** True when [records] can be answered without asking a server. */
        fun hasList(name: String): Boolean = synchronized(this) { held.containsKey(name) } || listFile(name).isFile

        /**
         * The list [name]. Read from Mozilla at most once a day; in between, and with no network, the kept
         * copy serves (asked again in an hour after a failure). [mayFetch] false: never asks a server (null
         * when no copy is kept). Throws when nothing is kept and the server cannot be read.
         */
        fun records(name: String, mayFetch: Boolean = true): List<Record>? {
            val t = now()
            synchronized(this) { held[name]?.let { if (t < it.until || !mayFetch) return it.records } }
            val kept = keptList(name)
            val at = readAt(name)
            if (kept != null && (fresh(at, t) || !mayFetch)) {
                // (an older one too, as what it is: it was read from its file, a megabyte and more, for every mail opened)
                synchronized(this) { held[name] = Held(kept, at + DAY) }
                return kept
            }
            if (!mayFetch) return null
            if (kept != null && behind != null && at in 1..t && t - at < MONTH) {
                synchronized(this) { held[name] = Held(kept, t + HOUR) } // (asked once meanwhile)
                behind.execute { runCatching { fetched(name, kept, t) } }
                return kept
            }
            return fetched(name, kept, t)
        }

        private fun fetched(name: String, kept: List<Record>?, t: Long): List<Record> {
            try {
                val body = String(fetch(base(lists) + name + "/records", 32L * 1024 * 1024, null), Charsets.UTF_8)
                val records = parseRecords(body)
                folder.mkdirs()
                writeWhole(listFile(name), body.toByteArray(Charsets.UTF_8))
                writeWhole(stampFile(name), t.toString().toByteArray())
                synchronized(this) { held[name] = Held(records, t + DAY) }
                return records
            } catch (e: IOException) {
                if (kept == null) throw e
                synchronized(this) { held[name] = Held(kept, t + HOUR) } // the kept list serves; asked again in an hour
                return kept
            }
        }

        fun kept(record: Record): File = File(folder, keptName(record))

        /** Kept already (by its size; its SHA-256 is checked again when it is used). */
        fun has(record: Record): Boolean = kept(record).let { it.isFile && it.length() == record.size }

        /** Bytes that would be fetched for these records. */
        fun toFetch(records: List<Record>): Long = records.filter { !has(it) }.sumOf { it.size }

        /**
         * The file of [record] as Mozilla serves it: the kept copy if it is still the one listed, else fetched
         * (once), checked, kept. A fetched file that is not the one listed is not used and not kept.
         */
        fun file(record: Record, progress: ((Long) -> Unit)? = null): File {
            val path = kept(record)
            if (path.isFile) {
                if (summed[path.path] == path.lastModified() && path.length() == record.size) return path
                if (good(path, record)) return path.also { summed[it.path] = it.lastModified() }
                path.delete() // damaged on disk: fetched again
                unpackedPath(record).delete()
            }
            folder.mkdirs()
            val part = File(folder, path.name + ".part")
            try {
                FileOutputStream(part).use { out -> fetchTo(base(files) + record.location, record.size, out, progress) }
                if (!good(part, record)) throw IOException("a fetched language file was not the one Mozilla lists; it was not used")
                if (!part.renameTo(path)) throw IOException("a language file could not be kept")
            } finally {
                part.delete()
            }
            return path
        }

        private fun unpackedPath(record: Record) = File(scratch, keptName(record) + ".raw")

        /**
         * The file of [record] ready for the translator: checked ([file]) and, since Mozilla serves these
         * packed (Zstandard), unpacked. The unpacked copy is made from the checked file only and may be
         * thrown away at any time (it is made again).
         */
        fun ready(record: Record, progress: ((Long) -> Unit)? = null): File = synchronized(locks.getOrPut(record.id) { Any() }) { made(record, progress) } // (a mail that came in and one that was pressed may want the same file)

        private val locks = java.util.concurrent.ConcurrentHashMap<String, Any>()

        private fun made(record: Record, progress: ((Long) -> Unit)?): File {
            val raw = unpackedPath(record)
            val path = file(record, progress)
            if (raw.isFile && raw.length() > 0 && raw.lastModified() >= path.lastModified()) return raw
            val head = ByteArray(4)
            FileInputStream(path).use { it.read(head) }
            if (!EumailZstd.isZstd(head)) return path
            scratch.mkdirs()
            val part = File(scratch, raw.name + ".part")
            try {
                FileInputStream(path).buffered(1 shl 16).use { input ->
                    FileOutputStream(part).buffered(1 shl 16).use { out -> EumailZstd.decompress(input, out) }
                }
                if (!part.renameTo(raw)) throw IOException("a language file could not be unpacked")
            } finally {
                part.delete()
            }
            return raw
        }

        /** Forget every kept language file and list (the lists and files come again when next needed). */
        fun clear() {
            synchronized(this) { held.clear() }
            folder.listFiles()?.forEach { it.delete() }
            scratch.listFiles()?.forEach { it.delete() }
        }

        private fun base(b: String) = if (b.endsWith("/")) b else "$b/"

        private fun writeWhole(file: File, bytes: ByteArray) {
            val part = File(file.parentFile, file.name + ".part")
            FileOutputStream(part).use { it.write(bytes) }
            if (!part.renameTo(file)) { part.delete(); throw IOException("a list could not be kept") }
        }

        private fun fetch(url: String, most: Long, progress: ((Long) -> Unit)?): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            fetchTo(url, most, out, progress)
            return out.toByteArray()
        }

        /** GET [url] into [out]; nothing of the person's is sent (no cookies, no mail, a plain client name). Stops past [most] bytes. */
        private fun fetchTo(url: String, most: Long, out: java.io.OutputStream, progress: ((Long) -> Unit)?) {
            fetches++
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 20_000
                c.readTimeout = 40_000
                c.useCaches = false
                c.instanceFollowRedirects = true
                c.setRequestProperty("User-Agent", "eumail")
                c.setRequestProperty("Accept-Encoding", "identity")
                val code = c.responseCode
                if (code != 200) throw IOException("Mozilla's server answered $code")
                c.inputStream.use { input ->
                    val buf = ByteArray(1 shl 16)
                    var total = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > most) throw IOException("Mozilla's server sent more than the list says")
                        out.write(buf, 0, n)
                        progress?.invoke(total)
                    }
                }
            } finally {
                c.disconnect()
            }
        }
    }

    // ── the mail's words, for telling its language ───────────────────────────────────────────────────
    private val UNSEEN = Regex("<(script|style|head|title|noscript|textarea)\\b[^>]*>.*?</\\1\\s*>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val COMMENT = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
    private val TAG = Regex("<[^>]*>")
    private val ENTITY = Regex("&(#x[0-9a-fA-F]{1,6}|#[0-9]{1,7}|[a-zA-Z]{2,8});")
    private val SPACE = Regex("\\s+")
    // every letter with a mark has a name here: a mail that writes "f&uuml;r" and "d&eacute;j&agrave;" was read as "f r" and "d j"
    private val NAMED = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "oelig" to "œ", "OElig" to "Œ", "euro" to "€", "rsquo" to "’", "lsquo" to "‘") +
        ("nbsp iexcl cent pound curren yen brvbar sect uml copy ordf laquo not shy reg macr deg plusmn sup2 sup3 acute micro para middot cedil sup1 ordm raquo frac14 frac12 frac34 iquest Agrave Aacute Acirc Atilde Auml Aring AElig Ccedil Egrave Eacute Ecirc Euml Igrave Iacute Icirc Iuml ETH Ntilde " +
            "Ograve Oacute Ocirc Otilde Ouml times Oslash Ugrave Uacute Ucirc Uuml Yacute THORN szlig agrave aacute acirc atilde auml aring aelig ccedil egrave eacute ecirc euml igrave iacute icirc iuml eth ntilde ograve oacute ocirc otilde ouml divide oslash ugrave uacute ucirc uuml yacute thorn yuml").split(" ").withIndex().associate { (i, name) -> name to (0xA0 + i).toChar().toString() } + mapOf("nbsp" to " ", "shy" to "")
    private val LINK = Regex("(?:https?://|www\\.)\\S+|[^\\s@]+@[^\\s@]+\\.[^\\s@]+", RegexOption.IGNORE_CASE)
    // with the line that leads to it ("On Monday Robin wrote:"), which is in the language of the mail program
    private val QUOTE = Regex("(?:(?<=[>\\n\\r])[^<>\\n\\r]{0,200}:\\s*(?:<[^>]*>\\s*){0,6})?<blockquote\\b.*</blockquote\\s*>|<div[^>]*(?:\\bgmail_quote\\b|id=.?(?:appendonsend|divRplyFwdMsg)\\b).*", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

    /** The words of a mail's HTML (what is not shown, the tags and the styles left out), spaces folded. */
    fun words(html: String): String {
        var t = UNSEEN.replace(html, " ")
        t = COMMENT.replace(t, " ")
        t = TAG.replace(t, " ")
        t = ENTITY.replace(t) { m ->
            val e = m.groupValues[1]
            when {
                e.startsWith("#x") || e.startsWith("#X") -> e.substring(2).toIntOrNull(16)?.let(::codePoint) ?: " "
                e.startsWith("#") -> e.substring(1).toIntOrNull()?.let(::codePoint) ?: " "
                else -> NAMED[e] ?: NAMED[e.lowercase()] ?: " "
            }
        }
        return SPACE.replace(t, " ").trim()
    }

    private fun codePoint(cp: Int): String = if (Character.isValidCodePoint(cp) && cp >= 32) String(Character.toChars(cp)) else " "

    /** Plain words (a message another family app asks about) as the translator takes them: a paragraph a line. */
    fun asHtml(text: String): String = text.lines().filter { it.isNotBlank() }
        .joinToString("") { "<p>" + it.trim().replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;") + "</p>" }

    /** The translator's answer to [asHtml] as plain words again, on the lines [text] has them on. */
    fun asText(text: String, html: String): String {
        val got = html.split(Regex("</p\\s*>", RegexOption.IGNORE_CASE)).map(::words).filter { it.isNotEmpty() }
        val lines = text.lines()
        if (got.size != lines.count { it.isNotBlank() }) return got.joinToString("\n")
        val next = got.iterator()
        return lines.joinToString("\n") { if (it.isBlank()) "" else next.next() }
    }

    /**
     * The part of a mail's words the language is told from; null when there is too little to tell. What the mail says
     * itself, without links and addresses and without the mail it answers (an answer in German under which a long
     * English mail is quoted was told as English); the whole where that is too little.
     */
    fun sample(html: String): String? {
        val whole = lettered(words(html))
        val own = if (QUOTE.containsMatchIn(html)) lettered(words(QUOTE.replace(html, " "))) else whole
        return (own.takeIf { it.count(Char::isLetter) >= 12 } ?: whole).takeIf { it.count(Char::isLetter) >= FEW }?.take(SAMPLE)
    }

    private fun lettered(words: String) = SPACE.replace(LINK.replace(words, " "), " ").trim()

    /** "34 MB": a size as the line says it (never "0 MB"). */
    fun megabytes(bytes: Long): Long = maxOf(1L, (bytes + 500_000L) / 1_000_000L)
}
