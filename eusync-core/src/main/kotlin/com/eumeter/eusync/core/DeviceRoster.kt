package com.eumeter.eusync.core

import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.InputStreamReader

/**
 * WHOSE DEVICES ARE THESE — the record folder's writers, sorted into the
 * person's own, the people in each shared room, and the ones that are gone.
 *
 * Jim (2026-11-26): "I'm seeing codenames of devices that don't exist, and
 * seeing people in shared room device as if mine". Three causes, all in how
 * the old list ([WriterNames.devicesIn]) read the folder:
 *
 *  1. It walked the WHOLE record folder, `rooms/` included. A shared room's
 *     folder holds the other people's journals and writer rows, so every
 *     participant's phone landed in "your devices".
 *  2. A sealed journal SEGMENT (`journal/<writer>.<stamp>.jsonl`, since the
 *     2026-10-28 roll) was read as a writer called "<writer>.<stamp>": one
 *     phantom "device 3f9c2a" per segment, a device that never existed.
 *  3. Nothing was ever old. A reinstall, a test run or a retired laptop
 *     stayed in the list as if it were current, and a fresh pull stamped
 *     every journal file "today", so even "last wrote" said nothing.
 *
 * Here: the record's own scope (everything outside `rooms/`) and each room's
 * scope are read apart; a device is the person's when its writer row carries
 * their user id (or, lacking one, when it writes the person's own record);
 * when a device last wrote is read from what it wrote (segment stamps, the
 * stamps of its live journal's last rows), never from the file's date; and a
 * device that is removed, replaced by a newer install of the same name, never
 * named, or long quiet is listed apart as old, never as current.
 *
 * Pure Kotlin over [LocalTree], so the phone and the desktop sort alike.
 */
object DeviceRoster {

    /** Where a device stands, as far as the folder can tell. */
    enum class Status {
        /** Writing now (or this device itself). */
        CURRENT,
        /** On the removed list (`revoked.json`). */
        REMOVED,
        /** A newer install with the same name has written since. */
        REPLACED,
        /** It wrote, but never told the record a name (an early install, a test run). */
        NEVER_NAMED,
        /** Nothing written for [QUIET_AFTER_MS], or nothing of it left at all. */
        QUIET,
    }

    /** One device, as the roster shows it. */
    data class Entry(
        val writerId: String,
        /** The name the device gave itself; null when it never gave one. */
        val name: String?,
        /** The person behind it, as their writer row names them (in a room: their name there). */
        val person: String?,
        val userUid: String?,
        /** When it last wrote, from what it wrote; 0 when nothing of it is left to read. */
        val lastWriteMs: Long,
        val isSelf: Boolean,
        val status: Status,
        /** For [Status.REPLACED]: the newer install's id. */
        val replacedBy: String? = null,
        /** For [Status.REMOVED]: when it was put on the list. */
        val removedAt: Long = 0L,
    ) {
        /** What to call it: its own name. Never an id dressed up as a name. */
        val label: String get() = name ?: "A device with no name"

        /** The id, short: a detail for telling two alike apart, never the title. */
        val shortId: String get() = writerId.take(8)

        val isOld: Boolean get() = status != Status.CURRENT

        /** The [WriterNames.Device] the older removal flows take. */
        fun asDevice(): WriterNames.Device =
            WriterNames.Device(writerId, name, person, lastWriteMs, 0L, isSelf)
    }

    /** The people's devices in one shared room. */
    data class Room(
        /** The room's folder under the record, e.g. `rooms/kitchen`. */
        val path: String,
        /** The room's name (from its record when it says, else its folder's). */
        val name: String,
        /** Devices of other people in the room, newest first. */
        val others: List<Entry>,
    )

    data class Roster(
        /** The person's own devices that are current, this device first. */
        val mine: List<Entry>,
        /** The person's own devices that are gone: removed, replaced, unnamed, quiet. */
        val old: List<Entry>,
        /** Someone else's device that has written into the person's own record (not a room). Rare; worth seeing. */
        val strangers: List<Entry>,
        /** Each shared room with other people's devices in it. */
        val rooms: List<Room>,
    ) {
        /** Every own device, current first — what the destructive flows choose from. */
        val allMine: List<Entry> get() = mine + old
    }

    /** No writing for this long and a device is listed as old. */
    const val QUIET_AFTER_MS = 60L * 24 * 3600 * 1000

    /** An older install of the same name counts as replaced once it has been silent this long. */
    const val REPLACED_AFTER_MS = 7L * 24 * 3600 * 1000

    /** A device that never named itself is still given this long before it is called old. */
    const val UNNAMED_GRACE_MS = 7L * 24 * 3600 * 1000

    /**
     * The roster of [tree] (a record folder's local mirror).
     *
     * [selfWriterId] is this device's eumeter writer id (null when unknown;
     * the person is then the one most of the record's own writers name).
     * [revoked] is the record's `revoked.json` entries.
     */
    fun of(
        tree: LocalTree,
        selfWriterId: String?,
        now: Long = System.currentTimeMillis(),
        revoked: List<Revocations.Entry>? = null,
    ): Roster {
        val files = runCatching { tree.files() }.getOrDefault(emptySet())
        val removed = (revoked ?: Revocations.parse(
            runCatching { tree.read(Revocations.FILE_NAME)?.let { String(it) } }.getOrNull(),
        )).associateBy { it.writerId }

        // Each file's scope: "" for the record itself, "rooms/<a>" or
        // "rooms/<a>/rooms/<b>" for a room. eusuite/ (never local, but a
        // copied folder may hold one) belongs to no device list.
        val byScope = HashMap<String, MutableList<String>>()
        for (f in files) {
            if (f.startsWith("eusuite/")) continue
            byScope.getOrPut(scopeOf(f)) { mutableListOf() } += f
        }

        // Writer rows, per scope (a room's rows carry the name used in it).
        val rowsByScope = byScope.mapValues { (_, fs) ->
            fs.filter { it.substringAfterLast('/') == "data.json" }
                .fold(emptyMap<String, Row>()) { acc, p -> mergeRows(acc, rowsOf(tree, p)) }
        }
        // Journals, per scope: writer → last write.
        val writesByScope = byScope.mapValues { (_, fs) -> journalsOf(tree, fs, now) }
        val allRows = rowsByScope.values.fold(emptyMap<String, Row>()) { acc, m -> mergeRows(acc, m) }

        val mainRows = rowsByScope[""].orEmpty()
        val mainWrites = writesByScope[""].orEmpty()
        val ownUid: String? = selfWriterId?.let { allRows[it]?.userUid }
            ?: mainRows.values.mapNotNull { it.userUid }.groupingBy { it }.eachCount()
                .maxByOrNull { it.value }?.key

        fun isMine(id: String): Boolean {
            if (id == selfWriterId) return true
            val uid = allRows[id]?.userUid
            if (uid != null && ownUid != null) return uid == ownUid
            // No user id to go by (an older row, or none): a device that
            // writes the person's own record is theirs; one seen only in a
            // room is not.
            return id in mainWrites || (id in mainRows && uid == null)
        }

        // ── The person's own ───────────────────────────────────────────
        val ownIds = (mainRows.keys + mainWrites.keys).filter(::isMine).toMutableSet()
        // Their devices also write in their rooms; one seen only there is theirs too.
        for ((scope, w) in writesByScope) if (scope.isNotEmpty()) ownIds += w.keys.filter(::isMine)
        selfWriterId?.let { ownIds += it }
        val lastWrite: Map<String, Long> = HashMap<String, Long>().also { m ->
            for (w in writesByScope.values) for ((id, t) in w) m[id] = maxOf(m[id] ?: 0L, t)
        }
        val raw = ownIds.map { id ->
            val row = allRows[id]
            Entry(
                writerId = id, name = row?.name, person = mainRows[id]?.person ?: row?.person,
                userUid = row?.userUid, lastWriteMs = lastWrite[id] ?: 0L,
                isSelf = id == selfWriterId, status = Status.CURRENT,
            )
        }
        val own = raw.map { e -> e.copy(status = statusOf(e, raw, removed, now)).let { s ->
            if (s.status == Status.REPLACED) s.copy(replacedBy = newerTwin(e, raw)?.writerId) else s
        }.let { s -> removed[e.writerId]?.let { s.copy(removedAt = it.at) } ?: s } }
        val order = compareByDescending<Entry> { it.isSelf }.thenByDescending { it.lastWriteMs }
            .thenBy { it.label.lowercase() }

        // ── Someone else's, in the person's own record ─────────────────
        val strangers = mainWrites.keys.filter { !isMine(it) }.map { id ->
            val row = allRows[id]
            Entry(id, row?.name, row?.person, row?.userUid, mainWrites[id] ?: 0L, false,
                if (id in removed) Status.REMOVED else Status.CURRENT, removedAt = removed[id]?.at ?: 0L)
        }

        // ── Each shared room's other people ────────────────────────────
        val rooms = byScope.keys.filter { it.isNotEmpty() }.sorted().mapNotNull { scope ->
            val rows = rowsByScope[scope].orEmpty()
            val writes = writesByScope[scope].orEmpty()
            val others = (rows.keys + writes.keys).filter { !isMine(it) }.map { id ->
                val row = rows[id] ?: allRows[id]
                val t = writes[id] ?: 0L
                Entry(
                    writerId = id, name = row?.name, person = row?.person, userUid = row?.userUid,
                    lastWriteMs = t, isSelf = false,
                    status = if (t > 0L && now - t > QUIET_AFTER_MS) Status.QUIET else Status.CURRENT,
                )
            }.sortedWith(order)
            if (others.isEmpty()) null
            else Room(scope, roomNameOf(tree, scope), others)
        }

        return Roster(
            mine = own.filter { !it.isOld }.sortedWith(order),
            old = own.filter { it.isOld }.sortedWith(order),
            strangers = strangers.sortedWith(order),
            rooms = rooms,
        )
    }

    private fun statusOf(e: Entry, all: List<Entry>, removed: Map<String, Revocations.Entry>, now: Long): Status {
        if (e.writerId in removed && !e.isSelf) return Status.REMOVED
        if (e.isSelf) return Status.CURRENT
        if (newerTwin(e, all) != null) return Status.REPLACED
        if (e.name == null && (e.lastWriteMs == 0L || now - e.lastWriteMs > UNNAMED_GRACE_MS)) return Status.NEVER_NAMED
        if (e.lastWriteMs == 0L || now - e.lastWriteMs > QUIET_AFTER_MS) return Status.QUIET
        return Status.CURRENT
    }

    /** A newer install of [e] — same name, written since, while [e] has been silent a week. */
    private fun newerTwin(e: Entry, all: List<Entry>): Entry? {
        val name = e.name?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
        return all.filter { it.writerId != e.writerId && it.name?.trim()?.lowercase() == name }
            .filter { it.isSelf || it.lastWriteMs > e.lastWriteMs + REPLACED_AFTER_MS }
            .maxByOrNull { if (it.isSelf) Long.MAX_VALUE else it.lastWriteMs }
    }

    // ── The words, once for both apps ──────────────────────────────────

    /** The line under a current device: "this device · last wrote 2 days ago". */
    fun seenLine(e: Entry, ago: (Long) -> String): String = buildString {
        if (e.isSelf) append("this device")
        if (e.lastWriteMs > 0L) {
            if (isNotEmpty()) append(" · ")
            append("last wrote ").append(ago(e.lastWriteMs))
        } else if (!e.isSelf) {
            if (isNotEmpty()) append(" · ")
            append("nothing written yet")
        }
    }

    /** Why an old device is old, in a sentence. [all] names a replacement. */
    fun whyOld(e: Entry, all: List<Entry>, ago: (Long) -> String): String = when (e.status) {
        Status.REMOVED -> "Removed" + (if (e.removedAt > 0L) " " + ago(e.removedAt) else "") +
            ". It stops carrying your record the next time it syncs, if it ever does."
        Status.REPLACED -> {
            val newer = all.firstOrNull { it.writerId == e.replacedBy }
            "An earlier install: " + (if (newer?.isSelf == true) "this device" else "“${newer?.label ?: e.label}”") +
                " has written since" + (if (e.lastWriteMs > 0L) "; this one last wrote " + ago(e.lastWriteMs) else "") + "."
        }
        Status.NEVER_NAMED -> "Never gave itself a name: most likely an early install or a test run" +
            (if (e.lastWriteMs > 0L) ", last writing " + ago(e.lastWriteMs) else "") + "."
        Status.QUIET -> if (e.lastWriteMs > 0L) "Last wrote " + ago(e.lastWriteMs) + "."
        else "Nothing it wrote is left in the folder."
        Status.CURRENT -> seenLine(e, ago)
    }

    // ── Reading the folder ─────────────────────────────────────────────

    /** "" for the record, else the deepest `rooms/<name>` (nested rooms too). */
    fun scopeOf(path: String): String {
        val parts = path.split('/')
        var end = -1
        var i = 0
        while (i + 2 < parts.size) {   // rooms/<name>/<something>
            if (parts[i] == "rooms" && parts[i + 1].isNotEmpty()) { end = i + 2; i += 2 } else i++
        }
        return if (end < 0) "" else parts.subList(0, end).joinToString("/")
    }

    /** The writer a journal file belongs to (live, segment or conflict copy); null when not a journal. */
    fun writerOfJournal(path: String): String? {
        val dir = path.substringBeforeLast('/', "")
        if (dir != "journal" && !dir.endsWith("/journal")) return null   // never journal/archive/
        val name = path.substringAfterLast('/')
        if (!name.endsWith(".jsonl")) return null
        // Writer ids are hex or dashed UUIDs, never a dot or a space: what
        // follows one is a segment's stamp or a conflict copy's mark.
        return name.removeSuffix(".jsonl").substringBefore('.').substringBefore(' ').takeIf { it.isNotBlank() }
    }

    private data class Row(val name: String?, val person: String?, val userUid: String?, val stamp: Long)

    private fun mergeRows(a: Map<String, Row>, b: Map<String, Row>): Map<String, Row> {
        if (a.isEmpty()) return b
        val out = HashMap(a)
        for ((id, r) in b) {
            val cur = out[id]
            out[id] = when {
                cur == null -> r
                r.stamp >= cur.stamp -> Row(r.name ?: cur.name, r.person ?: cur.person, r.userUid ?: cur.userUid, r.stamp)
                else -> Row(cur.name ?: r.name, cur.person ?: r.person, cur.userUid ?: r.userUid, cur.stamp)
            }
        }
        return out
    }

    /** The `writers` rows of one data.json, streamed: the record is 12+ MB and is never built whole. */
    private fun rowsOf(tree: LocalTree, path: String): Map<String, Row> = runCatching {
        val bytes = tree.read(path) ?: return emptyMap()
        val out = HashMap<String, Row>()
        RecordScan.eachInTopArray(InputStreamReader(ByteArrayInputStream(bytes), Charsets.UTF_8), "writers") { text ->
            runCatching { JSONObject(text) }.getOrNull()?.let { o ->
                val id = o.optString("writerId").ifBlank { o.optString("uid") }
                if (id.isNotBlank()) out[id] = Row(
                    name = o.optString("name").trim().takeIf { it.isNotEmpty() },
                    person = o.optString("userName").trim().takeIf { it.isNotEmpty() },
                    userUid = o.optString("userUid").takeIf { it.isNotBlank() },
                    stamp = o.optLong("updatedAt"),
                )
            }
            true
        }
        out
    }.getOrDefault(emptyMap())

    /**
     * Writer → when it last wrote, for the journals among [files].
     *
     * Read from what was written, never the file's date: a fresh pull dates
     * every journal "now", which is how long-gone devices passed for current.
     * A segment's name carries its newest stamp; the live file's last rows
     * carry theirs (its header's `since` when it holds none yet).
     */
    private fun journalsOf(tree: LocalTree, files: List<String>, now: Long): Map<String, Long> {
        val out = HashMap<String, Long>()
        val ceiling = now + 24 * 3600 * 1000L   // a clock far ahead is not "newest"
        for (p in files) {
            val id = writerOfJournal(p) ?: continue
            val name = p.substringAfterLast('/').removeSuffix(".jsonl")
            val rest = name.substringAfter('.', "")
            val t: Long = when {
                rest.toLongOrNull() != null -> rest.toLong()                  // a segment: its stamp
                rest.isEmpty() -> liveStamp(tree, p)                          // the live journal
                else -> 0L                                                    // a conflict copy: existence only
            }
            out[id] = maxOf(out[id] ?: 0L, t.takeIf { it in 1 until ceiling } ?: 0L)
        }
        return out
    }

    private fun liveStamp(tree: LocalTree, path: String): Long = runCatching {
        val bytes = tree.read(path) ?: return 0L
        // The last 64 KB is plenty: rows are appended, newest last.
        val from = maxOf(0, bytes.size - 64 * 1024)
        val lines = String(bytes, from, bytes.size - from, Charsets.UTF_8).lineSequence().filter { it.isNotBlank() }.toList()
        var best = 0L
        for (line in lines.takeLast(200)) {
            val o = runCatching { JSONObject(line) }.getOrNull() ?: continue
            o.optJSONObject("row")?.optLong("updatedAt")?.let { best = maxOf(best, it) }
            if (o.has("since")) best = maxOf(best, o.optLong("since"))
        }
        best
    }.getOrDefault(0L)

    /** A room's name: its record's `rooms[0].name`, else its folder's name. */
    private fun roomNameOf(tree: LocalTree, scope: String): String {
        val folder = scope.substringAfterLast('/')
        return runCatching {
            val bytes = tree.read("$scope/data.json") ?: return folder
            var name: String? = null
            RecordScan.eachInTopArray(InputStreamReader(ByteArrayInputStream(bytes), Charsets.UTF_8), "rooms") { text ->
                name = runCatching { JSONObject(text).optString("name").trim() }.getOrNull()?.takeIf { it.isNotEmpty() }
                false
            }
            name ?: folder
        }.getOrDefault(folder)
    }
}
