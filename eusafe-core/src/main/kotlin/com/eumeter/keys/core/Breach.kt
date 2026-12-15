package com.eumeter.keys.core

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * THE KNOWN-BREACH CHECK (2026-12-15, docs/EUSAFE.md §14.9): whether a
 * password of the vault is in the published lists of passwords found in
 * breaches. Everything here is arithmetic and reading text: NOTHING IN THIS
 * FILE, OR ANYWHERE IN EUSAFE, TOUCHES A NETWORK. eusafe has no internet.
 * The one question that needs it is carried by a family app that has it (the
 * desktop: eubrowser, which asks eusafe's bridge for work), and what that app
 * is handed is only what [Run.take] gives: five hex characters at a time.
 *
 * The method (k-anonymity, the Pwned Passwords range query):
 *
 *   h      = SHA-1(password as UTF-8), 40 hex characters, capitals
 *   prefix = the first 5 of them      (all that ever leaves eusafe)
 *   suffix = the other 35             (never leaves)
 *
 * The service answers a prefix with every suffix it knows under it (several
 * hundred, each with how many times that password was seen in breaches), and
 * eusafe looks for its own suffix among them, here, in memory.
 *
 * A range answer comes from outside through another program, so it is read as
 * hostile input ([parseRange]): a bounded size, one strict shape, nothing
 * else accepted. What cannot be checked is whether the answer is TRUE: it
 * carries no signature. A carrier or a service that lies can make a breached
 * password look clean or a clean one look breached; it cannot learn a
 * password, make eusafe write anything but a count and a date, or crash it.
 */
object Breach {
    /** The entry kind eusafe keeps the answers in ([Stored]): its own, like "site"; never a secret of the person's, never listed. */
    const val KIND = "breach"
    /** One entry per vault, the same on every device, so two devices' answers are versions of one entry. */
    const val UID = "breach-results"

    /** The service whose lists are asked, as the pages name it beside every figure. */
    const val SOURCE = "Pwned Passwords (api.pwnedpasswords.com)"

    /** A password is asked about again no sooner than this after its last answer. */
    const val RECHECK_DAYS = 30
    const val DAY_MS = 24L * 3600 * 1000
    /** A quiet run (one nobody pressed a button for) starts no sooner than this after the last run on this device. */
    const val QUIET_GAP_MS = DAY_MS

    /** The longest range answer read, in characters. (A real one, padded, is 800 to 1 000 rows of about 40.) */
    const val MAX_BODY = 256 * 1024
    const val MAX_ROWS = 4000
    /** The most figures a count may have. */
    const val MAX_COUNT_DIGITS = 10
    /** The most results one stored entry is read for. */
    const val MAX_STORED = 20_000

    private const val HEX = "0123456789ABCDEF"

    /** SHA-1 of the password's UTF-8 bytes, 40 capital hex characters. The characters as they are: no trimming, no normalising. */
    fun sha1Hex(password: String): String {
        val bytes = password.toByteArray(Charsets.UTF_8)
        val d = try { MessageDigest.getInstance("SHA-1").digest(bytes) } finally { bytes.fill(0) }
        val out = CharArray(40)
        for (i in d.indices) { val b = d[i].toInt() and 0xff; out[2 * i] = HEX[b ushr 4]; out[2 * i + 1] = HEX[b and 15] }
        return String(out)
    }

    /** Exactly five capital hex characters: the only thing a carrier is ever handed, and the only thing it may be asked to fetch. */
    fun isPrefix(s: String): Boolean = s.length == 5 && s.all { it in HEX }

    // ---- reading a range answer ------------------------------------------------------

    sealed interface Range {
        /** The suffixes with a count above 0, capitals. [rows] is how many lines the answer had, padding included. */
        class Rows(val counts: Map<String, Long>, val rows: Int) : Range
        /** Not a range answer; [why] is for the person. */
        class Refused(val why: String) : Range
    }

    /**
     * One range answer, strictly: lines of 35 hex characters, a colon, 1 to
     * [MAX_COUNT_DIGITS] figures; lines end in CR LF or LF; one line break
     * at the very end is allowed, no empty line anywhere else, no space,
     * nothing before or after. No suffix twice. At least one line, at most
     * [MAX_ROWS], at most [MAX_BODY] characters in all. A count of 0 is the
     * service's padding (rows added so that every answer is about the same
     * size) and is left out. Small hex letters are taken as capitals.
     *
     * Never throws; never keeps more than the rows it accepted.
     */
    fun parseRange(text: String): Range {
        if (text.length > MAX_BODY) return Range.Refused("the answer is longer than any real one (${text.length} characters)")
        val counts = HashMap<String, Long>()
        val seen = HashSet<String>()
        var rows = 0
        var i = 0
        val n = text.length
        if (n == 0) return Range.Refused("the answer is empty")
        while (i < n) {
            if (rows >= MAX_ROWS) return Range.Refused("the answer has more rows than any real one (over $MAX_ROWS)")
            if (n - i < 37) return Range.Refused("row ${rows + 1} is cut short")
            val suffix = CharArray(35)
            for (k in 0 until 35) {
                val c = text[i + k]
                suffix[k] = when (c) {
                    in '0'..'9', in 'A'..'F' -> c
                    in 'a'..'f' -> c - 32
                    else -> return Range.Refused("row ${rows + 1} is not 35 hex characters")
                }
            }
            i += 35
            if (text[i] != ':') return Range.Refused("row ${rows + 1} has no colon after its 35 characters")
            i++
            var count = 0L
            var digits = 0
            while (i < n && text[i] in '0'..'9') {
                if (++digits > MAX_COUNT_DIGITS) return Range.Refused("row ${rows + 1} has a count of more than $MAX_COUNT_DIGITS figures")
                count = count * 10 + (text[i] - '0')
                i++
            }
            if (digits == 0) return Range.Refused("row ${rows + 1} has no count")
            // the end of the row: CR LF, LF, or the end of the answer
            if (i < n) {
                if (text[i] == '\r') i++
                if (i >= n || text[i] != '\n') return Range.Refused("row ${rows + 1} does not end where a row ends")
                i++
            }
            rows++
            val s = String(suffix)
            if (!seen.add(s)) return Range.Refused("row $rows repeats a row before it")
            if (count > 0) counts[s] = count
        }
        return Range.Rows(counts, rows)
    }

    // ---- what is kept: a count and a date per password, sealed in the vault -------------

    /** One answer: this password was found [count] times (0: not found) when asked at [at] (ms). */
    class Result(val count: Long, val at: Long) {
        val found: Boolean get() = count > 0
    }

    /**
     * The answers kept, as the vault holds them: one entry of kind [KIND]
     * (uid [UID]) with three fields:
     *
     *   salt     32 hex characters, random, made at the first write
     *   results  "<tag>:<count>:<seconds>" separated by single spaces
     *   source   the service asked ([SOURCE]); not hidden
     *
     *   tag = the first 8 bytes of HMAC-SHA-256(key = the salt's 16 bytes, the password as UTF-8), 16 small hex characters
     *
     * A RESULT BELONGS TO A PASSWORD, NOT TO AN ENTRY. An entry shows the
     * result whose tag is its current password's, so the moment a password
     * changes its old result no longer shows (the new password has another
     * tag), and the next write drops every result no kept password answers
     * to. The same password on three entries is asked about once. The tag is
     * salted so that the entry holds no plain hash of any password; it is
     * sealed like every line all the same.
     */
    class Stored(val salt: ByteArray, val results: Map<String, Result>, val source: String = SOURCE) {
        fun tag(password: String): String = tagOf(salt, password)
        fun of(password: String): Result? = if (password.isEmpty()) null else results[tag(password)]

        companion object {
            const val SALT = "salt"
            const val RESULTS = "results"
            const val SOURCE_FIELD = "source"

            /** What the vault holds, or null when nothing was ever kept (or what is there cannot be read as it). */
            fun read(state: VaultState): Stored? {
                val v = state.entry(UID)?.takeIf { !it.deleted }?.current?.takeIf { it.kind == KIND } ?: return null
                val salt = unhex(v.field(SALT))?.takeIf { it.size == 16 } ?: return null
                val out = LinkedHashMap<String, Result>()
                var i = 0
                val text = v.field(RESULTS)
                // split by hand: what is read is bounded whatever the field holds
                while (i < text.length && out.size < MAX_STORED) {
                    val j = text.indexOf(' ', i).let { if (it < 0) text.length else it }
                    val p = text.substring(i, j).split(':')
                    i = j + 1
                    if (p.size != 3 || p[0].length != 16 || !p[0].all { it in '0'..'9' || it in 'a'..'f' }) continue
                    val count = p[1].takeIf { it.length in 1..MAX_COUNT_DIGITS && it.all(Char::isDigit) }?.toLongOrNull() ?: continue
                    val at = p[2].takeIf { it.length in 1..12 && it.all(Char::isDigit) }?.toLongOrNull() ?: continue
                    out[p[0]] = Result(count, at * 1000)
                }
                return Stored(salt, out, v.field(SOURCE_FIELD).ifBlank { SOURCE })
            }
        }
    }

    fun tagOf(salt: ByteArray, password: String): String {
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(salt, "HmacSHA256")) }
        val bytes = password.toByteArray(Charsets.UTF_8)
        return try { mac.doFinal(bytes).copyOf(8).toHex() } finally { bytes.fill(0) }
    }

    private fun unhex(h: String): ByteArray? {
        if (h.length % 2 != 0 || !h.all { it in '0'..'9' || it in 'a'..'f' }) return null
        return ByteArray(h.length / 2) { h.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }

    /** The passwords the check is about: the ones Password health looks at ([VaultState.kept] with something in the password slot). */
    fun judged(state: VaultState): List<EntryHistory> = state.kept.filter { it.current.password.isNotEmpty() }

    /**
     * Write [fresh] answers (by tag) over what is kept, and drop every kept
     * result that no password of the vault answers to any more (a password
     * that was changed or whose entry went). Returns false, having written
     * nothing, when that would change nothing.
     */
    fun keep(s: VaultSession, salt: ByteArray, fresh: Map<String, Result>, random: SecureRandom = SecureRandom()): Boolean {
        val before = Stored.read(s.state)
        // (answers made under another salt than the vault's now: another device wrote first; they are tags of nothing here)
        val usable = before == null || before.salt.contentEquals(salt)
        val useSalt = before?.salt ?: salt
        val live = judged(s.state).mapTo(HashSet()) { tagOf(useSalt, it.current.password) }
        val merged = LinkedHashMap<String, Result>()
        before?.results?.forEach { (t, r) -> if (t in live) merged[t] = r }
        if (usable) fresh.forEach { (t, r) -> if (t in live) merged[t] = r }
        if (before != null && merged.size == before.results.size && merged.all { (t, r) -> before.results[t]?.let { it.count == r.count && it.at / 1000 == r.at / 1000 } == true }) return false
        if (before == null && merged.isEmpty()) return false
        val text = merged.entries.joinToString(" ") { (t, r) -> "$t:${r.count}:${r.at / 1000}" }
        s.save(UID, EntryDraft(
            kind = KIND, title = "Known-breach check",
            fields = listOf(
                EntryVersion.Field(Stored.SALT, useSalt.toHex(), true),
                EntryVersion.Field(Stored.RESULTS, text, true),
                EntryVersion.Field(Stored.SOURCE_FIELD, SOURCE, false),
            ),
        ))
        return true
    }

    /** Forget every kept answer (the check switched off and the person asked for that). Nothing when there is none. */
    fun forget(s: VaultSession) {
        val before = Stored.read(s.state) ?: return
        if (before.results.isEmpty()) return
        s.save(UID, EntryDraft(kind = KIND, title = "Known-breach check", fields = listOf(
            EntryVersion.Field(Stored.SALT, before.salt.toHex(), true), EntryVersion.Field(Stored.RESULTS, "", true), EntryVersion.Field(Stored.SOURCE_FIELD, SOURCE, false))))
    }

    // ---- what the pages say ------------------------------------------------------------

    class Found(val entry: EntryHistory, val result: Result)

    class Report(
        /** Entries whose current password was found, the most often seen first. */
        val found: List<Found>,
        /** How many of the passwords looked at have an answer kept (found or not). */
        val answered: Int,
        /** How many passwords are looked at. */
        val judged: Int,
        /** The oldest and the newest answer among them (ms); 0 when there is none. */
        val oldest: Long,
        val newest: Long,
        val source: String,
    ) {
        val waiting: Int get() = judged - answered
    }

    fun report(state: VaultState): Report {
        val stored = Stored.read(state)
        val all = judged(state)
        if (stored == null) return Report(emptyList(), 0, all.size, 0, 0, SOURCE)
        val with = all.mapNotNull { h -> stored.of(h.current.password)?.let { Found(h, it) } }
        return Report(
            with.filter { it.result.found }.sortedWith(compareByDescending<Found> { it.result.count }.thenByDescending { it.entry.current.at }),
            with.size, all.size, with.minOfOrNull { it.result.at } ?: 0, with.maxOfOrNull { it.result.at } ?: 0, stored.source,
        )
    }

    /** The answer kept for this entry's current password, or null (never asked, or the password changed since). */
    fun of(state: VaultState, h: EntryHistory): Result? =
        if (h.deleted || h.current.kind == KIND || h.current.password.isEmpty()) null else Stored.read(state)?.of(h.current.password)

    /** "1 time" / "3 861 493 times": the figure as it came, grouped in threes for reading. */
    fun times(count: Long): String = (if (count == 1L) "1 time" else "${grouped(count)} times")
    fun grouped(n: Long): String = n.toString().reversed().chunked(3).joinToString(" ").reversed()

    // ---- one run: which prefixes are asked, and what comes back -------------------------

    /**
     * One run of the check, in memory only: the prefixes still to be asked,
     * and for each the suffixes eusafe is looking for under it. A carrier is
     * handed prefixes ([take]) and brings back what the service said
     * ([answer]) or that it could not ([fail]). Thread-safe.
     *
     * What a carrier can do to it: bring an answer only for a prefix it was
     * handed and has not answered yet, once; anything else is refused. It
     * cannot learn from eusafe's replies whether a password was found (they
     * say only "taken" or "refused: not a range answer").
     *
     * [passwords] are read once, here; the run then holds SHA-1 suffixes and
     * tags, never a password. It is dropped when the vault locks.
     */
    class Run(
        val id: String,
        passwords: Collection<String>,
        val salt: ByteArray,
        /** True for a run the person pressed "Check now" for. */
        val asked: Boolean,
        random: java.util.Random = SecureRandom(),
        private val clock: () -> Long = System::currentTimeMillis,
        /** How long a carrier has to bring back a prefix it was handed before it is handed out again (ms). */
        private val answerMs: Long = 90_000,
        /** How often one prefix is handed out before it is given up. */
        private val tries: Int = 3,
    ) {
        private class Item(val prefix: String) {
            /** suffix (35 capitals) → the tags of the passwords that have it (one, but for a SHA-1 collision). */
            val wanted = HashMap<String, MutableSet<String>>()
            var handed = 0
            var handedAt = 0L
            var done = false
            var error: String? = null
        }

        private val items = LinkedHashMap<String, Item>()
        private val fresh = LinkedHashMap<String, Result>()
        val started: Long = clock()

        init {
            val byPrefix = HashMap<String, Item>()
            for (p in passwords.toSet()) {
                if (p.isEmpty()) continue
                val h = sha1Hex(p)
                val item = byPrefix.getOrPut(h.substring(0, 5)) { Item(h.substring(0, 5)) }
                item.wanted.getOrPut(h.substring(5)) { HashSet() }.add(tagOf(salt, p))
            }
            // In an order that says nothing: not the vault's, not the alphabet's.
            val order = byPrefix.values.toMutableList()
            order.shuffle(random)
            for (it in order) items[it.prefix] = it
        }

        /** How many requests the run is: one per distinct prefix. */
        val total: Int get() = items.size

        @get:Synchronized val answered: Int get() = items.values.count { it.done && it.error == null }
        @get:Synchronized val failed: Int get() = items.values.count { it.done && it.error != null }
        @get:Synchronized val finished: Boolean get() = items.values.all { it.done }
        /** Why prefixes were given up, each reason once, for the person. */
        @get:Synchronized val errors: List<String> get() = items.values.mapNotNull { it.error }.distinct()
        /** The answers so far, by tag. */
        @Synchronized fun results(): Map<String, Result> = LinkedHashMap(fresh)

        /** Up to [max] prefixes to fetch now: ones not handed out yet, and ones handed out and not brought back in time. */
        @Synchronized fun take(max: Int): List<String> {
            val now = clock()
            val out = ArrayList<String>()
            for (it in items.values) {
                if (it.done) continue
                if (it.handed > 0 && now - it.handedAt in 0 until answerMs) continue
                if (it.handed >= tries) { it.done = true; it.error = "no answer was brought back"; continue }
                if (out.size >= max) continue
                it.handed++; it.handedAt = now
                out += it.prefix
            }
            return out
        }

        /**
         * What the service said for [prefix], as the carrier brought it. Null when it was taken; otherwise why not
         * ("not-asked": no such prefix is waiting; anything else: [parseRange]'s refusal, which also ends that prefix).
         */
        @Synchronized fun answer(prefix: String, body: String): String? {
            val it = items[prefix]?.takeIf { !it.done && it.handed > 0 } ?: return NOT_ASKED
            return when (val r = parseRange(body)) {
                is Range.Refused -> { it.done = true; it.error = "an answer was not a range answer (${r.why})"; r.why }
                is Range.Rows -> {
                    val now = clock()
                    for ((suffix, tags) in it.wanted) for (t in tags) fresh[t] = Result(r.counts[suffix] ?: 0, now)
                    it.done = true
                    null
                }
            }
        }

        /** The carrier could not fetch [prefix] ([why] in words). It is handed out again until [tries] are used. False: no such prefix is waiting. */
        @Synchronized fun fail(prefix: String, why: String): Boolean {
            val it = items[prefix]?.takeIf { !it.done && it.handed > 0 } ?: return false
            if (it.handed >= tries) { it.done = true; it.error = why.take(200) } else it.handedAt = 0
            return true
        }

        companion object { const val NOT_ASKED = "not-asked" }
    }
}
