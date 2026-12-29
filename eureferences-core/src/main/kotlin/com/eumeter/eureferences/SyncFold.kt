package com.eumeter.eureferences

/**
 * THE LIBRARY AS LINES THAT CANNOT CONFLICT (docs/EUREFERENCES.md "The same library on every device").
 *
 * The form is the family carrier's (eu-common `CarryJournal`: one file a device, that only its own device writes, a
 * line `{"uid","at","by","data"}`), and the merge is the idea of eumeter's record (core-sync): a row has an id, each of
 * its fields the time and the writer of its last change, the later change of a field stands, a deletion is an entry and
 * not an absence. What is said again here, because this module depends on nothing:
 *
 * - A ROW is a work (`w/<id>`), a folder (`d/<id>`), a tag that has a colour or was renamed (`g/<id>`), a note of no
 *   work (`l/<id>`), a work that was merged into another (`s/<id>`), the marks in one file (`m/<work>⇥<file>`) or a
 *   device (`dev/<id>`). A row is a set of KEYS, each a small value: a field of the work (`c/title`), "is in this
 *   folder" (`f/<folder>`), "has this tag" (`t/<tag>`), one note (`n/<id>`), one linked file (`file/<name>`).
 * - A LINE sets some keys of one row at one moment ([SyncLine]); `null` takes a key away. Lines can be read in any
 *   order and any number of times: per key the latest stands ([Reg.after]: the later time, then the larger device).
 * - The time is not the clock alone: a device never writes a time that is not later than every line it has read
 *   ([SyncFold.maxAt]), so what was written knowing of a change is later than it whatever the clocks say.
 * - With each key a line says what it replaced ([Reg.was]: the change it knew, named by its time and device, [Reg.id];
 *   not by its value, or a value set and then set back would hide what another device did meanwhile). So two devices
 *   that changed one key without knowing of each other can be told from one that changed it after the other
 *   ([SyncFold.conflict]): the later still stands, and every other is kept and shown, never dropped.
 * - WHAT A DEVICE HELD WHEN IT BEGAN is not a change. It is written with a time below every real one ([SyncFold.FLOOR]),
 *   the earlier a device began the higher: so any change made anywhere stands over it, and of two devices that each
 *   began with a library the one that began first is the one that stands, in whatever order their files arrive.
 * - WHAT A DEVICE DID BEFORE IT MET THE OTHERS is a change, made before every change since ([SyncFold.BEFORE]): what it holds
 *   that is not what its sources said (docs/EUREFERENCES.md "The first meeting"). It stands over all that any device merely
 *   held, and under every change made after a meeting. A deletion is written one lower ([SyncFold.BEFORE_GONE]): a work one
 *   device deleted and another changed, neither knowing of the other, stands.
 * - A deleted row keeps its keys and gets `~gone`. A key of it changed LATER than the deletion brings it back: an edit
 *   made on one device after another deleted the work is not lost ([SyncFold.gone]).
 */
class SyncLine(val row: String, val at: Long, val by: String, val set: Map<String, Any?>, val was: Map<String, List<String>> = emptyMap()) {
    fun text(): String = Json.line(linkedMapOf("uid" to row, "at" to at, "by" to by, "data" to linkedMapOf<String, Any?>("set" to set).also { if (was.isNotEmpty()) it["was"] = was }))

    companion object {
        /** One line of a file; null for a torn or foreign one, which is skipped and never fatal. */
        fun parse(line: String): SyncLine? {
            if (line.isBlank()) return null
            val o = try { Json.obj(Json.parse(line)) } catch (e: Json.Bad) { null } ?: return null
            val row = o["uid"] as? String ?: return null; val at = (o["at"] as? Number)?.toLong() ?: return null
            if (at < 0 || at > SyncFold.LAST) return null
            val d = Json.obj(o["data"]) ?: return null; val set = Json.obj(d["set"]) ?: return null
            return SyncLine(row, at, Json.text(o["by"]), set.entries.associate { it.key.toString() to SyncJson.norm(it.value) },
                Json.obj(d["was"])?.entries?.associate { it.key.toString() to Json.list(it.value).map { h -> Json.text(h) } } ?: emptyMap())
        }
    }
}

object SyncJson {
    /** A value as it is compared: numbers as one kind, objects with their keys in order, nothing empty inside an object. */
    fun norm(v: Any?): Any? = when (v) {
        null, is String, is Boolean -> v
        is Double -> v
        is Number -> v.toDouble()
        is Map<*, *> -> java.util.TreeMap<String, Any?>().also { m -> for ((k, x) in v) if (x != null) m[k.toString()] = norm(x) }
        is List<*> -> v.map(::norm)
        else -> v.toString()
    }
    /** Twelve hex digits that name a value. */
    fun hash(v: Any?): String = Platform.sha256(Json.line(v)).take(6).joinToString("") { ((it.toInt() and 0xff) + 0x100).toString(16).substring(1) }
}

/** One change of one key. */
class Reg(val value: Any?, val at: Long, val by: String, val was: List<String>) {
    val hash: String by lazy(LazyThreadSafetyMode.NONE) { SyncJson.hash(value) }
    /** The change itself, as another line names it. */
    val id: String get() = at.toString(36) + "." + by
    fun after(o: Reg): Boolean = at > o.at || (at == o.at && by > o.by)
}

/** Every line read so far, folded. */
class SyncFold {
    private val rows = HashMap<String, HashMap<String, ArrayList<Reg>>>()
    var maxAt = 0L; private set
    val size: Int get() = rows.size
    fun rows(): Set<String> = rows.keys
    fun has(row: String): Boolean = row in rows

    /** Takes [l] in; the same line twice changes nothing. */
    fun add(l: SyncLine) {
        if (l.at > maxAt) maxAt = l.at
        val r = rows.getOrPut(l.row) { HashMap() }
        for ((k, v) in l.set) {
            val list = r.getOrPut(k) { ArrayList(1) }
            val reg = Reg(v, l.at, l.by, l.was[k].orEmpty())
            // a device's row is said again at every round and nobody else writes it: only what stands is kept
            if (l.row.startsWith("dev/")) { if (list.isEmpty()) list += reg else if (reg.after(list[0])) list[0] = reg }
            else if (list.none { it.at == l.at && it.by == l.by }) list += reg
        }
    }

    fun top(row: String, key: String): Reg? = rows[row]?.get(key)?.let(::top)
    /** Whether [by] has said [key] of [row] at the very time [at] already. */
    fun said(row: String, key: String, at: Long, by: String): Boolean = rows[row]?.get(key)?.any { it.at == at && it.by == by } ?: false
    private fun top(l: List<Reg>): Reg { var t = l[0]; for (i in 1 until l.size) if (l[i].after(t)) t = l[i]; return t }
    fun keys(row: String): Set<String> = rows[row]?.keys ?: emptySet()

    /** The row is deleted, and nothing of it was changed after that. */
    fun gone(row: String): Boolean {
        val r = rows[row] ?: return false; val g = r[GONE]?.let(::top) ?: return false
        if (g.value != true) return false
        // (a work made one with another stays gone until somebody puts it back: what another device did to it without knowing is in
        // that device's bin with it, and does not make it stand again beside the one it was made one with)
        if (row.startsWith("w/") && rows["s/" + row.substring(2)]?.get("into")?.let(::top)?.value != null) return true
        // (a link to it from another work, rewritten when that work was made one with a third, is no change of it: nobody typed anything in it)
        // (nor is its place in a list, "ord": a device gives a folder another place when two stand at one, which nobody did by hand. Said
        // by a device that had read only a part of another's lines, not yet the deletion, it made the deleted folder stand again on
        // every device: the ninth walk, 1, files arriving in parts)
        return r.none { (k, l) -> !k.startsWith("~") && !k.startsWith("r/") && k != "ord" && top(l).let { it.at > g.at && it.value != null } }
    }
    /** When it was deleted, by whom; null when it stands. */
    fun goneBy(row: String): Reg? = if (gone(row)) rows[row]?.get(GONE)?.let(::top) else null

    /** The row as it stands: its keys with their values; a deleted one keeps them and has [GONE]. Null when it has none. */
    fun row(row: String): Map<String, Any?>? {
        val r = rows[row] ?: return null; val gone = gone(row); val out = HashMap<String, Any?>(r.size * 2)
        for ((k, l) in r) { if (k.startsWith(OK) || (!gone && (k == GONE || k == GONE_AT))) continue; top(l).value?.let { out[k] = it } }
        return out.takeIf { it.isNotEmpty() }
    }

    /** Who wrote the first line of the row. */
    fun maker(row: String): String = rows[row]?.values?.flatten()?.minWithOrNull(compareBy<Reg> { it.at }.thenBy { it.by })?.by.orEmpty()
    /** Whether nothing was said of the row since it was first held ([begun]): an undo that brings it back is such a word. */
    fun untouched(row: String): Boolean = rows[row]?.values?.flatten()?.maxOfOrNull { it.at }?.let { it < FLOOR } ?: false
    /** Whether the row is something a device held when it began ([began]), not something made since. */
    fun begun(row: String): Boolean = rows[row]?.values?.flatten()?.minOfOrNull { it.at }?.let { it < FLOOR } ?: false
    /** The change that took [key] away, and the latest value it had before that; null while it stands or never had one. */
    fun taken(row: String, key: String): Pair<Reg, Any>? { val l = rows[row]?.get(key) ?: return null; val x = top(l); if (x.value != null) return null
        var b: Reg? = null; for (r in l) if (r.value != null && x.after(r) && (b == null || r.after(b))) b = r; return b?.let { x to it.value!! } }
    /** Whether [by] wrote any of the row. */
    fun wrote(row: String, by: String): Boolean = rows[row]?.values?.any { l -> l.any { it.by == by } } ?: false
    /** The latest change of anything in the row. */
    fun last(row: String): Reg? = rows[row]?.values?.map(::top)?.maxWithOrNull(compareBy<Reg> { it.at }.thenBy { it.by })

    /**
     * Two or more devices changed [key] without knowing of each other: the change that stands, and of every other
     * device the latest one that it did not know, the latest first. Null when the one that stands was made knowing the
     * others, or they say the same, or a person has let each of them go ([OK]).
     */
    fun conflict(row: String, key: String): Pair<Reg, List<Reg>>? {
        val r0 = rows[row] ?: return null; val l = r0[key] ?: return null; if (l.size < 2) return null
        val x = top(l); val known = HashSet<String>(); val todo = ArrayDeque(x.was)
        while (todo.isNotEmpty()) { val h = todo.removeFirst(); if (known.add(h)) for (r in l) if (r.id == h) todo += r.was }
        // (what another device merely held when it began is no change of anybody's: it is shown only beside what was merely held too)
        val others = l.filter { it.by != x.by }.groupBy { it.by }.values.map(::top).filter { it.hash != x.hash && it.id !in known && x.id !in it.was && r0[OK + it.id]?.let(::top)?.value != true && (it.at >= BEFORE_GONE || x.at < BEFORE_GONE) }
        return if (others.isEmpty()) null else x to others.sortedWith(compareBy<Reg> { -it.at }.thenBy { it.by })
    }
    /** The change of [key] that stands and the latest of each other device: what a line that settles all of it says it knew. */
    fun ids(row: String, key: String): List<String> = rows[row]?.get(key)?.groupBy { it.by }?.values?.map { top(it).id } ?: emptyList()

    companion object {
        const val GONE = "~gone"
        /** When a work went to the bin, as the bin shows it. */
        const val GONE_AT = "~at"
        /** `~ok/<change>`: a person was shown that change beside the one that stands, and let what stands be. It is shown no more, anywhere. */
        const val OK = "~ok/"
        /** Every time a change is written with is above this; what a device held when it began is written below it. */
        const val FLOOR = 1L shl 40
        /** The time of what a device did before it met the others: above all that any device held, below every change made since. */
        const val BEFORE = FLOOR
        /** The same for a deletion: one lower, so that what another device did to the deleted thing before the meeting brings it back ([gone]). */
        const val BEFORE_GONE = FLOOR - 1
        /** No line says a later time than this (a whole number a JSON reader keeps whole); one that does is not read. */
        const val LAST = 1L shl 52
        /** The time of what a device held when it began carrying at [since] (its clock, milliseconds): the earlier, the higher. */
        fun began(since: Long): Long = FLOOR - 1 - (since / 1000).coerceIn(1, FLOOR / 2)
    }
}
