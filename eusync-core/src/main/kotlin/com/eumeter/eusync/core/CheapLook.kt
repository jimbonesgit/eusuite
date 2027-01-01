package com.eumeter.eusync.core

import org.json.JSONObject

/** One entry of the storage's own list of what changed since a token (Drive: changes.list). */
data class Changed(
    val ref: String,
    /** Gone, trashed, or no longer reachable by this account. */
    val removed: Boolean = false,
    val isDir: Boolean = false,
    val name: String? = null,
    val parents: List<String> = emptyList(),
    /** The file's signature as the storage has it now (Drive: md5), where it says one. */
    val sig: String? = null,
)

/** The storage does not take the token any more: start again from a new one and look fully. */
class FeedRefused(message: String) : java.io.IOException(message)

/**
 * THE STORAGE'S OWN LIST OF WHAT CHANGED (docs/EUSYNC_SPEC.md §11). One small request answers "nothing" for
 * everything this account's eusync can see, where a look in the folders is a listing per folder. Google Drive has one
 * ([DriveFeed]); WebDAV has none, and a surface without one keeps looking in its folders as before.
 */
interface ChangeFeed {
    /** A token for "from now on". One request. */
    fun start(): String

    /** Everything since [token], oldest first. [Since.next] null: more than this reads; start again and look fully. */
    fun since(token: String): Since

    data class Since(val changes: List<Changed>, val next: String?, val requests: Int)
}

/**
 * THE CHEAP LOOK (Jim, 2026-12-21: "most of the checks a lil ping no changes and its done, then if theres something
 * the quick sync gets it together nicely"). Before a timed look it asks the change feed once and says, for every
 * part eusync carries (a record with its rooms, eusafe's vault, eubooks, the rest of the family, a room's own
 * storage), whether its folders need looking into this time. A part that the feed says did not move is not listed.
 *
 * The feed is never simply believed. Four belts, any of which makes a part look in its folders as it always did:
 *
 *  1. PROOF. A surface relies on the feed only after the feed has SHOWN a change that came from another device there:
 *     every file a look takes must turn up in the feed (announced before the look, or in the next answer). Until then,
 *     and after any change the feed failed to show ([DOUBT_AFTER_MISS] more proofs are then wanted), every look is a
 *     full one. What this app itself sends is checked the same way, and counts against the feed, never for it.
 *  2. THE BELT. Every [BELT_LOOKS]th look of a part, and at the latest [BELT_MS] after its last, is a full one.
 *  3. OWED. A part the feed said moved stays owed until a look of it has ended well: a look that failed (no network,
 *     a download that did not come) is not forgotten because the token has moved on.
 *  4. ANYTHING UNCLEAR. A new or refused token, more changes than are read, a change that cannot be placed in a known
 *     folder, a listing that was behind the file last time, a feed that could not be asked: full looks.
 *
 * Hand-asked and eumeter-asked syncs never ask the feed: they look in the folders as before, and tell this what they
 * took and sent ([done]) so the feed is checked against them too.
 *
 * Plain data in, plain data out: nothing here touches a network but [feed], and nothing here reads a record.
 */
class CheapLook(
    private val feed: ChangeFeed?,
    private val book: Book,
    private val save: (Book) -> Unit = {},
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** A folder of its own in the storage: the record's (with its rooms, the vault, books, the family), or a room's. */
    class Surface(
        val key: String,
        val rootRef: String,
        /** False where the storage has no change feed (WebDAV): its parts look in their folders every time. */
        val covered: Boolean,
        val parts: List<Part>,
    )

    /**
     * One thing carried inside a surface, with its own agreements: paths from the surface's root. [here]: false while
     * nothing of this part is carried on this device (what eusafe shares through a room, where eusafe is not installed
     * or lets eusync carry none of it): its pass does not run, so it is not named among the folders looked into; what
     * the feed or a belt asks of it meanwhile stays owed, for the day it is carried here.
     */
    class Part(val name: String, val here: () -> Boolean = { true }, val agreed: () -> Map<String, FileState>)

    class Plan internal constructor(
        /** Requests made to the feed for this plan. */
        val requests: Int,
        private val asked: String,
        private val why: Map<String, String>,
        private val quiet: Map<String, String>,
        private val away: Set<String> = emptySet(),
    ) {
        /** Must this part's folders be looked into this time? */
        fun look(surface: String, part: String): Boolean = why["$surface\u0000$part"] != null || "$surface\u0000$part" !in quiet

        /** The feed itself said this part moved, or a look of it is owed: not the belt, and not a feed still unproven. */
        fun moved(surface: String, part: String): Boolean = why["$surface\u0000$part"].let { it == MOVED || it == OWED }

        /** For the run line: what kind of look this part gets, and why. */
        fun kind(surface: String, part: String): String =
            if ("$surface\u0000$part" in away) NOT_HERE else why["$surface\u0000$part"]?.let { "full look ($it)" } ?: quiet["$surface\u0000$part"]?.let { "feed look: nothing moved ($it)" } ?: "full look"

        /** One line for the run log: what the feed was asked, what it cost, and what follows. */
        fun line(): String {
            val full = why.keys.map { it.substringAfter('\u0000') }.distinct()
            return "$asked, $requests request(s) | " +
                (if (full.isEmpty()) "no folder needs looking into" else "folders looked into for: " + full.joinToString(", "))
        }
    }

    /**
     * Ask the feed (one request when nothing moved) and decide every part. Call it BEFORE the looks of a timed pass:
     * what changes after this is in the next answer.
     */
    @Synchronized
    fun plan(surfaces: List<Surface>): Plan {
        val t = now()
        var requests = 0
        var all: String? = null
        var asked: String
        val moved = HashSet<String>()
        val covered = surfaces.filter { it.covered }
        val f = feed
        for (s in covered) book.surface(s.key).dirs.putIfAbsent(s.rootRef, "")
        if (f == null || covered.isEmpty()) {
            asked = "no changes feed for this storage"
        } else if (book.token == null) {
            requests++
            try {
                book.token = f.start()
                asked = "changes feed started"
                all = "the first look with the changes feed"
            } catch (e: Exception) {
                asked = "changes feed could not be started (${e.message?.take(80)})"
                all = "the changes feed could not be asked"
            }
            book.forgetExpected()
        } else {
            try {
                val since = f.since(book.token!!)
                requests += since.requests
                if (since.next == null) {
                    requests++
                    book.token = runCatching { f.start() }.getOrNull()
                    book.forgetExpected()
                    asked = "changes feed asked: more moved than it is read for"
                    all = "more moved than the changes feed is read for"
                } else {
                    val unplaced = classify(since.changes, covered, moved, t)
                    book.token = since.next
                    book.fresh = false
                    asked = "changes feed asked: " + (if (since.changes.isEmpty()) "nothing moved" else "${since.changes.size} change(s)")
                    if (unplaced > 0) {
                        asked += ", $unplaced in no folder known here"
                        all = "a change the feed could not place in a known folder"
                    }
                }
            } catch (e: FeedRefused) {
                requests += 2
                book.token = runCatching { f.start() }.getOrNull()
                book.forgetExpected()
                asked = "changes feed REFUSED its token, started again"
                all = "the changes feed's token was refused"
            } catch (e: Exception) {
                requests++
                asked = "changes feed could not be asked (${e.message?.take(80)})"
                all = "the changes feed could not be asked"
            }
        }
        val why = LinkedHashMap<String, String>()
        val quiet = HashMap<String, String>()
        val away = HashSet<String>()
        for (s in surfaces) {
            val sb = book.surface(s.key)
            for (p in s.parts) {
                val mark = sb.part(p.name)
                val k = "${s.key}\u0000${p.name}"
                val reason = when {
                    !s.covered || feed == null -> "this storage has no changes feed"
                    all != null -> all
                    mark.owed -> OWED
                    k in moved -> MOVED
                    sb.doubt > 0 -> if (sb.missedAt > 0L) "the changes feed did not show a change here; not relied on until it has shown ${sb.doubt} more"
                        else "the changes feed has not yet shown a change from another device here"
                    mark.behind -> "the folder's listing was behind last time"
                    mark.cheap + 1 >= BELT_LOOKS || t - mark.fullAt >= BELT_MS || mark.fullAt > t -> "the full look made every $BELT_LOOKS looks or ${BELT_MS / 3_600_000L} hours"
                    else -> null
                }
                if (!runCatching { p.here() }.getOrDefault(true)) {
                    // Not carried here: no folder is looked into for it, and the line does not say one is. What was asked
                    // of it is kept, so its first look once it is carried here is a full one.
                    away += k
                    if (reason != null && s.covered && feed != null) mark.owed = true
                } else if (reason != null) {
                    why[k] = reason
                    if (s.covered && feed != null) mark.owed = true
                } else {
                    mark.cheap++
                    quiet[k] = "${mark.cheap} of ${BELT_LOOKS - 1} before the next full look"
                }
            }
        }
        save(book)
        return Plan(requests, asked, why, quiet, away)
    }

    /**
     * HAS ANOTHER DEVICE WRITTEN IN THIS RECORD'S JOURNALS since the last timed look (Jim's T87: a session running on
     * two devices)? One request, and nothing is kept: no token moves on, no part is owed or settled, so the timed look
     * is exactly what it was. What this device sent or has taken already does not count. Null: the feed cannot say
     * (no feed, no token yet, no answer, not proven for this record), and the timed look is left to find it.
     */
    @Synchronized
    fun journalsMoved(s: Surface): Boolean? {
        val f = feed ?: return null
        val token = book.token ?: return null
        val sb = book.surface(s.key)
        if (!s.covered || sb.doubt > 0) return null
        val since = runCatching { f.since(token) }.getOrNull() ?: return null
        if (since.next == null) return null
        val agreed = HashMap<String, Pair<String, String>>()
        for (p in s.parts) if (p.name == RECORD) for ((path, fs) in p.agreed()) if (fs.ref.isNotEmpty()) agreed[fs.ref] = path to fs.remoteSig
        return since.changes.any { c ->
            if (c.isDir || c.removed) return@any false
            val have = agreed[c.ref]
            if (have != null && c.sig != null && c.sig == have.second) return@any false
            val path = have?.first ?: c.parents.firstNotNullOfOrNull { sb.dirs[it] }?.let { "$it/${c.name.orEmpty()}" } ?: return@any false
            path.startsWith("journal/") || "/journal/" in path
        }
    }

    /** Places every change; returns how many could not be placed. Checks what was expected of the feed. */
    private fun classify(changes: List<Changed>, surfaces: List<Surface>, moved: MutableSet<String>, t: Long): Int {
        class Hit(val surface: Surface, val part: String, val sig: String)
        val index: Map<String, Hit> by lazy {
            HashMap<String, Hit>().also { m ->
                for (s in surfaces) for (p in s.parts) for ((path, fs) in p.agreed()) {
                    if (path != MirrorSync.ROOT_SIG_KEY && fs.ref.isNotEmpty()) m[fs.ref] = Hit(s, p.name, fs.remoteSig)
                }
            }
        }
        val seen = HashSet<String>()
        var unplaced = 0
        book.loose.clear()
        for (c in changes) {
            seen += c.ref
            if (c.isDir) {
                // A new folder inside a known one is learned, so that what is put in it can be placed.
                if (!c.removed && c.name != null) for (s in surfaces) {
                    val dirs = book.surface(s.key).dirs
                    val parent = c.parents.firstNotNullOfOrNull { dirs[it] } ?: continue
                    if (dirs.size < DIRS_MAX) dirs[c.ref] = if (parent.isEmpty()) c.name else "$parent/${c.name}"
                    break
                }
                continue
            }
            val hit = index[c.ref]
            if (hit != null) {
                // The agreed signature: this device sent it, or has taken it already.
                if (!c.removed && c.sig != null && c.sig == hit.sig) continue
                moved += "${hit.surface.key}\u0000${hit.part}"
                if (!c.removed) book.surface(hit.surface.key).part(hit.part).announced[c.ref] = c.sig ?: ""
                continue
            }
            // A file never agreed on here that is gone: nothing to take.
            if (c.removed) continue
            var placed = false
            for (s in surfaces) {
                val sb = book.surface(s.key)
                val dir = c.parents.firstNotNullOfOrNull { sb.dirs[it] } ?: continue
                val path = if (dir.isEmpty()) c.name.orEmpty() else "$dir/${c.name.orEmpty()}"
                val part = partFor(s, path)
                if (part == null) {
                    for (p in s.parts) { moved += "${s.key}\u0000${p.name}"; sb.part(p.name).announced[c.ref] = c.sig ?: "" }
                } else {
                    moved += "${s.key}\u0000$part"
                    sb.part(part).announced[c.ref] = c.sig ?: ""
                }
                placed = true
                break
            }
            if (!placed) { unplaced++; if (book.loose.size < EXPECT_MAX) book.loose[c.ref] = c.sig ?: "" }
        }
        // WHAT WAS EXPECTED OF THE FEED: every file taken or sent since the last answer must be in this one.
        for (s in surfaces) {
            val sb = book.surface(s.key)
            val it = sb.expect.entries.iterator()
            while (it.hasNext()) {
                val (ref, e) = it.next()
                when {
                    ref in seen -> { if (e.took) sb.proof(); it.remove() }
                    // too fresh to judge: the feed may be a moment behind the file
                    t - e.at < SETTLE_MS && e.at <= t -> {}
                    else -> { sb.miss(t); it.remove() }
                }
            }
        }
        return unplaced
    }

    private fun partFor(s: Surface, path: String): String? {
        val p = partOf(path)
        val names = s.parts.map { it.name }
        return when {
            p in names -> p
            p != RECORD && PEOPLE in names -> PEOPLE
            p != RECORD && SUITE in names -> SUITE
            else -> null
        }
    }

    /**
     * A part's look has ended, or it sent something without looking. [looked]: its folders were looked into (a full
     * look, whoever asked); [ok]: and it took everything it saw. [took] and [sent]: file ref to its signature now.
     * [behind]: the listing was behind the file. [dirs]: folders seen, ref to path from the surface's root.
     */
    @Synchronized
    fun done(
        surface: String, part: String, looked: Boolean, ok: Boolean,
        took: Map<String, String> = emptyMap(), sent: Map<String, String> = emptyMap(),
        behind: Boolean = false, dirs: Map<String, String> = emptyMap(),
    ) {
        if (feed == null) return
        val t = now()
        val sb = book.surface(surface)
        val mark = sb.part(part)
        for ((ref, path) in dirs) if (sb.dirs.size < DIRS_MAX || ref in sb.dirs) sb.dirs[ref] = path
        // Only against a token that has answered once: before that, what is taken may be older than the token.
        if (book.token != null && !book.fresh) {
            for ((ref, sig) in took) {
                if (mark.announced[ref] == sig || book.loose[ref] == sig) sb.proof()
                else if (sb.expect.size < EXPECT_MAX) sb.expect[ref] = Expected(t, true)
            }
            for (ref in sent.keys) if (ref !in sb.expect && sb.expect.size < EXPECT_MAX) sb.expect[ref] = Expected(t, false)
        }
        if (looked) {
            if (ok) { mark.announced.clear(); mark.owed = false; mark.cheap = 0; mark.fullAt = t; mark.behind = behind }
            else if (behind) mark.behind = true
        }
        save(book)
    }

    class Expected(val at: Long, val took: Boolean)

    class Mark {
        var cheap = 0
        var fullAt = 0L
        var owed = false
        var behind = false
        val announced = HashMap<String, String>()
    }

    class SurfaceBook {
        /** How many more changes from another device the feed must show here before it is relied on. */
        var doubt = 1
        var missedAt = 0L
        val dirs = HashMap<String, String>()
        val expect = LinkedHashMap<String, Expected>()
        val parts = HashMap<String, Mark>()
        fun part(name: String): Mark = parts.getOrPut(name) { Mark() }
        fun proof() { if (doubt > 0) doubt-- }
        fun miss(t: Long) { doubt = DOUBT_AFTER_MISS; missedAt = t }
    }

    /** What is kept between looks, for one account's storage. Plain JSON ([text], [parse]). */
    class Book(
        /** Whose storage the token is for: another account's token is never used. */
        val who: String,
    ) {
        var token: String? = null
        /** Changes of the last answer that could be placed in no known folder: ref to signature. */
        val loose = HashMap<String, String>()
        val surfaces = HashMap<String, SurfaceBook>()
        fun surface(key: String): SurfaceBook = surfaces.getOrPut(key) { SurfaceBook() }
        /** The token is new: what a look takes now may have changed before the token began, and is no evidence about the feed. */
        var fresh = true
        internal fun forgetExpected() { fresh = true; surfaces.values.forEach { it.expect.clear() } }

        fun text(): String = JSONObject().apply {
            put("who", who)
            put("token", token ?: "")
            put("fresh", fresh)
            put("loose", JSONObject().also { d -> loose.forEach { (r, s) -> d.put(r, s) } })
            put("s", JSONObject().also { ss ->
                for ((k, sb) in surfaces) ss.put(k, JSONObject().apply {
                    put("doubt", sb.doubt); put("missedAt", sb.missedAt)
                    put("dirs", JSONObject().also { d -> sb.dirs.forEach { (r, p) -> d.put(r, p) } })
                    put("expect", JSONObject().also { d -> sb.expect.forEach { (r, e) -> d.put(r, JSONObject().put("at", e.at).put("took", e.took)) } })
                    put("p", JSONObject().also { pp ->
                        for ((n, m) in sb.parts) pp.put(n, JSONObject().apply {
                            put("cheap", m.cheap); put("fullAt", m.fullAt); put("owed", m.owed); put("behind", m.behind)
                            put("ann", JSONObject().also { d -> m.announced.forEach { (r, s) -> d.put(r, s) } })
                        })
                    })
                })
            })
        }.toString()

        companion object {
            /** The book kept as [text], or a new one: unreadable, or another account's, starts again (full looks). */
            fun parse(text: String?, who: String): Book {
                val b = Book(who)
                val o = runCatching { JSONObject(text.orEmpty()) }.getOrNull() ?: return b
                if (o.optString("who") != who) return b
                return runCatching {
                    b.token = o.optString("token").takeIf { it.isNotBlank() }
                    b.fresh = o.optBoolean("fresh", true)
                    o.optJSONObject("loose")?.let { d -> for (r in d.keys()) b.loose[r] = d.getString(r) }
                    val ss = o.optJSONObject("s") ?: JSONObject()
                    for (k in ss.keys()) {
                        val so = ss.getJSONObject(k)
                        val sb = b.surface(k)
                        sb.doubt = so.optInt("doubt", 1); sb.missedAt = so.optLong("missedAt", 0L)
                        so.optJSONObject("dirs")?.let { d -> for (r in d.keys()) sb.dirs[r] = d.getString(r) }
                        so.optJSONObject("expect")?.let { d -> for (r in d.keys()) d.getJSONObject(r).let { e -> sb.expect[r] = Expected(e.optLong("at"), e.optBoolean("took")) } }
                        so.optJSONObject("p")?.let { pp ->
                            for (n in pp.keys()) {
                                val mo = pp.getJSONObject(n)
                                val m = sb.part(n)
                                m.cheap = mo.optInt("cheap"); m.fullAt = mo.optLong("fullAt"); m.owed = mo.optBoolean("owed"); m.behind = mo.optBoolean("behind")
                                mo.optJSONObject("ann")?.let { d -> for (r in d.keys()) m.announced[r] = d.getString(r) }
                            }
                        }
                    }
                    b
                }.getOrElse { Book(who) }
            }
        }
    }

    companion object {
        /** The record's journals (its rooms' too), a room's journals. */
        const val RECORD = "record"
        /** eusafe's vault beside the record ([VaultPass]). */
        const val VAULT = "vault"
        /** eubooks beside the record ([BooksPass]). */
        const val BOOKS = "books"
        /** The rest of the family's folders beside the record ([SuitePass]). */
        const val SUITE = "suite"
        /** What eusafe shares with the people of a room with its own storage ([PeoplePass]). */
        const val PEOPLE = "people"

        /** eureferences beside the record ([RefsPass]): its PDFs in pieces, and what else it carries. */
        const val REFERENCES = "references"

        /**
         * AN APP WITH A PASS OF ITS OWN, by its folder under `eusuite/`: a change there wakes that part and no other.
         * The next one is a line here, a part of that name on the record's surface with its pass's agreements, and
         * its pass gated as [BOOKS] is. Until an app has its own pass, its folder is the family's ([SUITE]).
         */
        val OWN_PASS: Map<String, String> = mapOf("eubooks" to BOOKS, "eureferences" to REFERENCES)

        /** Which part a path from a surface's root belongs to. */
        fun partOf(path: String): String = when {
            !MirrorSync.isSuitePath(path) -> RECORD
            VaultPass.isVault(path) -> VAULT
            else -> OWN_PASS[path.removePrefix("${MirrorSync.SUITE_DIR}/").substringBefore('/')] ?: SUITE
        }

        /** A part looks fully at least every this many looks... */
        const val BELT_LOOKS = 8
        /** ...and at the latest this long after its last full look. */
        const val BELT_MS = 2 * 3_600_000L
        /** How long the feed is given to show a file that was just taken or sent, before its absence counts. */
        const val SETTLE_MS = 60_000L
        /** After the feed failed to show a change: how many it must show before it is relied on again. */
        const val DOUBT_AFTER_MISS = 3
        private const val DIRS_MAX = 4000
        private const val EXPECT_MAX = 500

        /** Refs and signatures of [paths] as [state] has them now: what [done] is told was taken or sent. */
        fun refs(state: Map<String, FileState>, paths: List<String>): Map<String, String> =
            paths.mapNotNull { p -> state[p]?.takeIf { it.ref.isNotEmpty() }?.let { it.ref to it.remoteSig } }.toMap()

        /** [Plan.kind] of a part nothing of which is carried on this device. */
        const val NOT_HERE = "not carried here"
        private const val MOVED = "the changes feed says it moved"
        private const val OWED = "a look is still owed from last time"

        /**
         * Is something of the vault on this device that has not been sent? [eusafe]: its carry folder, null where it
         * is not here or not letting eusync carry (then nothing of it can be waiting). An app that does not answer
         * counts as waiting: its pass runs and says so itself. No network.
         */
        fun vaultWaiting(eusafe: LocalTree?, state: Map<String, FileState>, now: Long = System.currentTimeMillis()): Boolean {
            if (eusafe == null) return false
            val stats = eusafe.statAll() ?: return true
            return stats.any { (p, stat) -> VaultPass.isVault("${VaultPass.DIR}/$p") && !StatTrust.unchanged(state["${VaultPass.DIR}/$p"], stat, now, p) { eusafe.md5(p) } }
        }

        /**
         * Is something here that has not been sent, by size and time against the agreements? No network.
         * [md5]: a file's hash ([LocalTree.md5], a stream) by the path [stats] names it by. Asked only for a file whose
         * size and time are the agreed ones but cannot be believed yet ([StatTrust]); one that cannot be read counts as waiting.
         */
        fun waiting(
            stats: Map<String, String>?, state: Map<String, FileState>, now: Long = System.currentTimeMillis(),
            md5: (String) -> String? = { null }, keep: (String) -> Boolean = { true },
        ): Boolean = stats == null || stats.any { (p, stat) -> keep(p) && !StatTrust.unchanged(state[p], stat, now, p) { md5(p) } }
    }
}
