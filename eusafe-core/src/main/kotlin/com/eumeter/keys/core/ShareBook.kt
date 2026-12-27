package com.eumeter.keys.core

import org.json.JSONObject
import java.security.SecureRandom

/**
 * THE SHARED COLLECTIONS ON ONE DEVICE (docs/EUSAFE.md §14.11; EUSAFE_FORMAT §19): their lines in this device's
 * private copy (`shared/<cid>/`), brought in step with the folder(s) that carry them by the vault's own rules
 * (a device writes only its own file; copies are joined line by line; nothing is ever removed), read into
 * [views], and written to. Held by [VaultSession], which decides which collections' entries the person sees.
 */
class Shares internal constructor(
    private val me: ShareIdentity,
    private val deviceId: String,
    private val local: VaultFolder,
    private val clock: () -> Long,
    private val random: SecureRandom,
) {
    var views: Map<String, ShareView> = emptyMap(); private set
    /** True when this device holds lines a folder that should have them does not. */
    var pending: Boolean = false; private set

    private val own = Sharing.ownFile(deviceId)

    internal fun read() {
        views = local.shareIds().filter(Sharing::isCid).sorted().associateWith(::readOne).filterValues { it.lines.isNotEmpty() }
    }

    private fun readOne(cid: String): ShareView = run { sizes[cid] = local.shareSize(cid, own) }.let { ShareReader.read(me, cid, local.shareFiles(cid).map { it to local.readShare(cid, it).orEmpty() }) }.also { if (cid in laterBeside) it.newer = true }

    /**
     * Whether [cid] as [f] holds it is one this person can open. A shared room's storage is carried by everyone
     * in the room, and holds collections between two of them that are nothing to a third: those are left there.
     */
    internal fun opens(f: VaultFolder, cid: String): Boolean {
        views[cid]?.let { return it.tip != null }
        val files = f.shareFiles(cid).map { it to readFrom(f, cid, it, emptySet())?.text.orEmpty() }
        val size = files.sumOf { it.second.length.toLong() }
        peeked[cid]?.takeIf { it.first == size }?.let { return it.second }
        return (runCatching { ShareReader.read(me, cid, files).tip != null }.getOrDefault(false)).also { peeked[cid] = size to it }
    }
    private val peeked = HashMap<String, Pair<Long, Boolean>>()
    /**
     * What the lines of a file that are not held here were judged to be, by content and by everything else the
     * collection's files held then: asked again only when any of it changes (a key may have come).
     */
    private class Judged(/** none of them is the collection's: how many are nothing at all */ val bad: Int, /** and those that cannot be told yet, while few */ val unknown: List<String>, val unknowns: Int, val later: Boolean)
    private val judged = HashMap<String, Judged>()
    /** What the last [sync] found in carried files OF A COLLECTION THIS PERSON IS IN, as `<collection>/<file>`. (Of a collection they hold no key to, every line is such a line, and nothing is said.) */
    private val notOurs = LinkedHashSet<String>()
    private val mixed = LinkedHashSet<String>()
    /** Files of another member's name with many lines under a key this device does not have: it may only be on its way. */
    private val noKey = LinkedHashSet<String>()
    private val few = LinkedHashMap<String, Int>()
    private val unread = LinkedHashSet<String>()
    /** This device's own files, where a folder holds so much that is not the collection's in them that they are not written over. */
    private val blocked = LinkedHashSet<String>()
    /** Files of a later eusafe's lines alone, in a collection that does not say one is used. */
    private val laterOnly = LinkedHashSet<String>()
    /**
     * A MEMBER'S FILE THAT HOLDS LINES OF A LATER EUSAFE BESIDE THE COLLECTION'S OWN: a newer eusafe writes on in it. Those lines are not
     * copied here (§14.54), but while they stand where the collection is carried it is read on this device and not written, so
     * that nothing an older eusafe makes of it stands in front of what the newer one wrote.
     */
    private val laterBeside = LinkedHashMap<String, String>()

    /**
     * What a carried file holds beside what is held here already ([known]), read line by line and never whole (docs/EUSAFE.md
     * §14.51). A line of a collection cannot be judged before every key is in hand, so here only what is NEW is
     * counted, up to the ceilings; [stepOne] judges it, and reads on where what was read was the collection's.
     */
    private class Read(val text: String, val new: Int, val stopped: Boolean)
    private fun readFrom(f: VaultFolder, cid: String, name: String, known: Set<String>): Read? = f.openShare(cid, name)?.use { input ->
        val out = LinkedHashSet<String>(); var new = 0; var bad = 0; var bytes = 0L; var stopped = false; val b = budget
        LineTake.lines(input) { l, n ->
            if (l == null || l in out) { bad++; bytes += n }
            else if (l.startsWith(Sharing.FILE_HEAD + " ")) {}
            else { out += l; if (l !in known) { new++; bytes += n } }
            // (what is new is at first anybody's: a thousand lines of any file are read however many files there are)
            stopped = !b.allows(bad + new, bytes)
            !stopped
        }
        Read(if (out.isEmpty()) "" else out.joinToString("\n", postfix = "\n"), new, stopped)
    }
    /** What may still be read this time of lines that turn out not to be a collection's, over every carried file: [LineTake.Budget]. */
    private var budget = LineTake.Budget()
    /** What the last [sync] left unread, in words for the person; empty: nothing. */
    val said: List<String> get() = buildList {
        for ((n, k) in few) add("Among the shared collections, $n: $k line${if (k == 1) "" else "s"} damaged or cut off, or not of its collection (left where ${if (k == 1) "it is" else "they are"}).")
        if (unread.isNotEmpty()) add("Among the shared collections, ${unread.joinToString()} could not be read. Everything else there was; eusafe looks again each time.")
        if (mixed.isNotEmpty()) add("Among the shared collections, ${mixed.joinToString()} ${if (mixed.size == 1) "holds" else "hold"} many lines that are not of ${if (mixed.size == 1) "its" else "their"} collection. " +
            "What is was taken; the rest was left where it is. No member's eusafe writes such lines: someone who can write where the collection is carried put them there.")
        if (noKey.isNotEmpty()) add("Among the shared collections, ${noKey.joinToString()} ${if (noKey.size == 1) "holds" else "hold"} many lines under a key this device does not have: left where ${if (noKey.size == 1) "it is" else "they are"}, and taken the day the key comes. " +
            "If this stays for days, ask the people in that collection whether one of their devices wrote ${if (noKey.size == 1) "it" else "them"}.")
        if (blocked.isNotEmpty()) add("Among the shared collections, this device's own ${blocked.joinToString()} holds, where it is carried, many lines this eusafe cannot tell are its own. It is not written over, " +
            "so what you change in that collection waits on this device. Look again in a while; if this stays, someone put them there: delete that file where it is carried, and eusafe writes it anew.")
        for (at in laterBeside.values) add("Among the shared collections, $at holds lines of a newer eusafe than this one: that collection is read here, and not changed until this eusafe is updated.")
        if (laterOnly.isNotEmpty()) add("Among the shared collections, ${laterOnly.joinToString()} ${if (laterOnly.size == 1) "holds" else "hold"} only lines of a newer eusafe than this one, and the collection does not say that one was used: " +
            "left where ${if (laterOnly.size == 1) "it is" else "they are"}, not copied to this device. If someone in it has a newer eusafe, update this one.")
        if (notOurs.isNotEmpty()) add("Among the shared collections, ${notOurs.joinToString()} ${if (notOurs.size == 1) "holds" else "hold"} no line of ${if (notOurs.size == 1) "its" else "their"} collection: " +
            "left where ${if (notOurs.size == 1) "it is" else "they are"}, not copied to this device. No member's eusafe writes such a file; it can be deleted.")
    }

    /** How long this device's own file of each collection was when it was last read: another eusafe on this device may have added to it. */
    private val sizes = HashMap<String, Long>()
    /** [f] in this device's turn to write ([VaultFolder.alone]), with [cid] as its files are now. */
    private fun <T> writing(cid: String, f: () -> T): T = local.alone(VaultFolder.WRITING) { if (local.shareSize(cid, own).let { it >= 0 && it != sizes[cid] } || asides(cid).isNotEmpty()) reread(cid); f() }
    private fun asides(cid: String): List<String> = local.shareFiles(cid).filter { OneWriter.isAside(it, own, Sharing.EXT) }
    /** As in the vault: what was saved into [cid] without a turn, brought into this device's own file of it, and only then its file goes. */
    private fun home(cid: String, sure: Boolean) {
        for (n in asides(cid)) {
            if (!sure) throw OneWriter.Busy()
            val new = linesOf(local.readShare(cid, n)) - linesOf(local.readShare(cid, own)).toSet()
            if (new.isNotEmpty()) local.appendShare(cid, own, new)
            local.deleteShare(cid, n)
        }
    }
    private fun reread(cid: String) { views = (views + (cid to readOne(cid))).toSortedMap() }

    private fun linesOf(text: String?): List<String> = text.orEmpty().lineSequence().map { it.trim().removePrefix("﻿").trim() }.filter { it.isNotEmpty() && !it.startsWith(Sharing.FILE_HEAD + " ") }.toList()

    /** Every line of [a], then every line of [b] not there; a line that is only the beginning of another is the rest of a write that was cut, and goes. */
    internal fun union(a: String?, b: String?): String {
        val lines = LinkedHashSet<String>()
        lines += linesOf(a); lines += linesOf(b)
        if (lines.isEmpty()) return ""
        val sorted = lines.sorted()
        val cut = HashSet<String>()
        for (i in 0 until sorted.size - 1) if (sorted[i + 1].startsWith(sorted[i])) cut += sorted[i]
        return lines.filter { it !in cut }.joinToString("\n", postfix = "\n")
    }

    /**
     * IN STEP WITH WHAT CARRIES THEM. [main] is the vault's own folder (null: none, or not reachable now) and
     * takes every collection; each of [others] carries the collections it has a directory for (a shared room of
     * eusync's, EUSAFE_FORMAT §21). Then, where this person owns a collection that two of their devices changed
     * apart, the two are joined ([write] false: not now).
     */
    internal fun sync(main: VaultFolder?, others: List<VaultFolder>, folderWanted: Boolean, write: Boolean) {
        this.main = main; this.others = others; mainWanted = folderWanted
        if (main != null || others.isNotEmpty()) laterBeside.clear()   // (else as it was last seen)
        mixed.clear(); laterOnly.clear(); notOurs.clear(); blocked.clear(); few.clear(); noKey.clear(); unread.clear(); budget = LineTake.Budget()
        var waiting = folderWanted && main == null && local.shareIds().isNotEmpty()
        for (cid in local.shareIds().filter(Sharing::isCid)) dropTornTail(cid)
        fun step(f: VaultFolder, ids: Collection<String>) {
            for (cid in ids) try { var n = 0; while (stepOne(f, cid) && n++ < 100) {} } catch (e: Exception) { waiting = true } catch (e: OutOfMemoryError) { waiting = true }
        }
        if (main != null) step(main, (local.shareIds() + runCatching { main.shareIds() }.getOrElse { waiting = true; emptyList() }).filter(Sharing::isCid).toSortedSet())
        for (o in others) step(o, runCatching { o.shareIds() }.getOrElse { waiting = true; emptyList() }.filter(Sharing::isCid).toSortedSet())
        // (what the others brought goes to the vault's folder in the same run, so the person's other devices have it)
        if (main != null && others.isNotEmpty()) step(main, local.shareIds().filter(Sharing::isCid).toSortedSet())
        read()
        if (write) for (v in views.values.toList()) if (v.mine && v.heads.size > 1 && !v.newer) {
            runCatching { change(v.cid, emptyList(), emptySet(), null) }
        }
        pending = waiting || blocked.isNotEmpty()
    }

    /** One collection brought in step with [f]. True when a file there had more of the collection's lines than one look reads: look again now. */
    private fun stepOne(f: VaultFolder, cid: String): Boolean {
        // WHAT IS THE COLLECTION'S IS TAKEN, AND NOTHING ELSE, however little (2026-12-26, docs/EUSAFE.md §14.54), as in
        // vault/: a line that is not, or cannot be told yet, stays where it is and is judged again when anything changes.
        local.alone(VaultFolder.WRITING) { sure -> home(cid, sure) }
        val here = local.shareFiles(cid).toSet()
        val names = (here + f.shareFiles(cid)).sortedWith(compareBy({ if (it == own) 0 else if (it in here) 1 else if (SHARE_FILE.matches(it)) 2 else 3 }, { it }))
        val member = views[cid]?.tip != null
        class File(val mine: List<String>, val theirs: List<String>?, val stopped: Boolean) { val had = mine.toHashSet(); val new = theirs.orEmpty().filter { it !in had }; var take: List<String> = emptyList(); var stay: List<String> = emptyList(); var blocked = false }
        val files = LinkedHashMap<String, File>()
        for (name in names) {
            val mine = linesOf(local.readShare(cid, name))
            val theirs = try { readFrom(f, cid, name, mine.toHashSet()) } catch (e: Exception) { if (name == own) throw e; if (member) unread += "$cid/$name"; continue }
            files[name] = File(mine, theirs?.let { linesOf(it.text) }, theirs?.stopped == true)
        }
        var more = false
        if (files.values.any { it.new.isNotEmpty() }) {
            val all = Sharing.lineHash(files.entries.joinToString("\u0000") { (n, x) -> n + "\u0000" + Sharing.lineHash((x.mine + x.new).joinToString("\n")) })
            var view: ShareView? = null
            for ((n, x) in files) {
                if (x.new.isEmpty()) continue
                val mark = "$cid $all $n"
                val j = judged[mark] ?: run {
                    val v = view ?: ShareReader.read(me, cid, files.entries.map { (k, y) -> k to (y.mine + y.new).joinToString("\n") }).also { view = it }
                    val by = x.new.groupBy(ShareReader.judge(v))
                    x.take = by[ShareReader.Line.HOLDS].orEmpty()
                    val unknown = by[ShareReader.Line.UNKNOWN].orEmpty()
                    val few = unknown.size <= LineTake.MAX_STRAYS && unknown.sumOf { it.length.toLong() } <= LineTake.MAX_STRAY_BYTES
                    // (the beginning of a line that is there whole is an interrupted write's leftover, and says nothing)
                    val whole = by[ShareReader.Line.BAD]?.let { java.util.TreeSet(x.mine + x.take) }
                    val bad = by[ShareReader.Line.BAD].orEmpty().count { b -> whole!!.ceiling(b)?.startsWith(b) != true }
                    Judged(bad, if (few) unknown else emptyList(), unknown.size, unknown.any(ShareReader::isLater)).also { if (x.take.isEmpty()) { if (judged.size > 256) judged.clear(); judged[mark] = it } }
                }
                budget.spend(j.bad + j.unknowns, x.new.filter { x.take.isEmpty() }.sumOf { it.length.toLong() })
                x.stay = j.unknown
                x.blocked = n == own && (j.unknowns > j.unknown.size || (x.stopped && x.take.isEmpty()))
                if (x.stopped && x.take.isNotEmpty()) more = true
                val at = "$cid/$n"
                if (j.later && (x.mine.isNotEmpty() || x.take.isNotEmpty())) laterBeside[cid] = at
                if (member || view?.tip != null) when {
                    x.blocked -> blocked += at
                    n != own && x.take.isEmpty() && x.mine.isEmpty() -> if (j.later) laterOnly += at else if (j.bad > 0) notOurs += at else if (x.stopped || j.unknowns > LineTake.MAX_STRAYS) noKey += at
                    x.stopped && x.take.isEmpty() || j.bad > LineTake.MAX_STRAYS -> mixed += at
                    j.bad > 0 && n != own -> few[at] = j.bad
                }
            }
        }
        for ((n, x) in files) if (x.new.isEmpty() && x.stopped) if (n == own) { x.blocked = true; blocked += "$cid/$n" } else if (member) (if (x.theirs.isNullOrEmpty()) notOurs else mixed) += "$cid/$n"
        val held = LinkedHashSet<String>(); val there = HashSet<String>(); val absent = LinkedHashMap<String, List<String>>()
        for ((name, x) in files) {
            // (a file new here that brings nothing new is not copied: any number may be made of one real line)
            if (x.mine.isEmpty() && name != own && x.take.all { it in held }) { there += x.theirs.orEmpty(); continue }
            // (what is here is read again in this device's turn to write: another eusafe on it may have saved meanwhile)
            val both = local.alone(VaultFolder.WRITING) { sure ->
                val now = local.readShare(cid, name)
                union(now, x.take.joinToString("\n")).also { if (it.isNotEmpty() && linesOf(it) != linesOf(now)) { if (!sure) throw OneWriter.Busy(); local.writeShare(cid, name, it) } }
            }
            if (both.isEmpty()) continue
            val lines = linesOf(both)
            held += lines
            if (name == own) {
                // this device's own file is its to write; what cannot be told yet stays in it there
                there += lines
                local.alone(VaultFolder.SENDING) { sure ->
                if (!sure) throw OneWriter.Busy()
                val latest = union(local.readShare(cid, own), null)
                val text = if (x.stay.isEmpty()) latest else latest + x.stay.joinToString("\n", postfix = "\n")
                if (!x.blocked && (x.theirs != linesOf(text) || (f.shareSize(cid, own).let { it >= 0 && it != text.length.toLong() }))) f.writeShare(cid, name, text)
                }
            } else if (x.theirs == null) absent[name] = lines else there += x.theirs
        }
        if (more) return true
        val judge by lazy { ShareReader.judge(ShareReader.read(me, cid, files.entries.map { (k, y) -> k to (y.mine + y.take).joinToString("\n") })) }
        // another's file that is gone from the folder: put back only where the folder lacks a line of it, and only what is the collection's
        for ((name, ls) in absent) {
            if (ls.any { it !in there }) {
                val ours = ls.filter { it in there || judge(it) == ShareReader.Line.HOLDS }
                if (ours.any { it !in there }) f.writeShare(cid, name, ours.joinToString("\n", postfix = "\n"))
            }
            there += ls
        }
        // What this device holds and the folder holds in no file (a hand-over file taken in; a file cut short
        // there): carried in this device's own file, so the folder alone is the whole collection.
        val carry = held.filter { it !in there && judge(it) == ShareReader.Line.HOLDS }
        if (carry.isNotEmpty() && files[own]?.blocked != true) {
            append(cid, carry)
            val stay = files[own]?.stay.orEmpty()
            local.alone(VaultFolder.SENDING) { sure ->
                if (!sure) throw OneWriter.Busy()
                f.writeShare(cid, own, union(local.readShare(cid, own), null) + (if (stay.isEmpty()) "" else stay.joinToString("\n", postfix = "\n")))
            }
        }
        return false
    }

    /** The end of this device's own file that a cut-short write left: a last line with no line break that does not count. */
    private fun dropTornTail(cid: String) = local.alone(VaultFolder.WRITING) { sure -> if (sure) dropTail(cid) }
    private fun dropTail(cid: String) {
        val text = local.readShare(cid, own) ?: return
        if (text.isEmpty() || text.endsWith("\n")) return
        val tail = text.substringAfterLast('\n').trim()
        val v = readOne(cid)
        val h = Sharing.lineHash(tail)
        if (h in v.keyLines || v.accepted.any { it.hash == h }) return
        val rest = text.substring(0, text.length - text.substringAfterLast('\n').length)
        runCatching { local.writeShare(cid, own, rest) }
    }

    private fun view(cid: String): ShareView = views[cid] ?: throw IllegalArgumentException("that collection is not on this device")

    /** Where the last [sync] found the collections carried: the vault's folder (all of them), and those that carry some. */
    private var main: VaultFolder? = null
    private var others: List<VaultFolder> = emptyList()
    private var mainWanted = false

    /** [lines] into this device's own file of [cid], then that file to every folder that carries the collection. */
    private fun put(cid: String, lines: List<String>) { append(cid, lines); push(cid) }
    private fun append(cid: String, lines: List<String>) { local.alone(VaultFolder.WRITING) { sure ->
        if (sure) { home(cid, true); local.appendShare(cid, own, lines) } else local.writeShare(cid, OneWriter.asideOf(own, Sharing.EXT), lines.joinToString("\n", postfix = "\n")) } }
    private fun push(cid: String) {
        if (mainWanted && main == null) pending = true
        for (f in listOfNotNull(main) + others) try {
            if (f === main || f.shareIds().contains(cid)) local.alone(VaultFolder.SENDING) { sure ->
                if (!sure || asides(cid).isNotEmpty()) throw OneWriter.Busy()   // (it goes at the next look, with what waits beside it)
                val mine = local.readShare(cid, own)
                val had = linesOf(mine).toHashSet()
                val theirs = readFrom(f, cid, own, had)
                val new = linesOf(theirs?.text).filter { it !in had }
                // (lines there that this device does not hold: what is the collection's is joined at the next look, [stepOne]; here nothing of them is lost)
                if (theirs != null && (theirs.stopped || new.size > LineTake.MAX_STRAYS)) pending = true
                else f.writeShare(cid, own, union(mine, null) + (if (new.isEmpty()) "" else new.joinToString("\n", postfix = "\n")))
            }
        } catch (e: Exception) { pending = true } catch (e: OutOfMemoryError) { pending = true }
        reread(cid)
    }

    /** A NEW COLLECTION owned by this person, who is its one member. Returns its id. */
    internal fun create(name: String, single: Boolean, myName: String): String {
        val salt = ByteArray(16).also { random.nextBytes(it) }
        val (line, _) = ShareWriter.keyLine(me, salt, 1, emptyList(), name, single, listOf(me.person(myName)), emptyMap(), emptyList(), clock(), deviceId, random)
        val cid = Sharing.cidOf(me.ePub, salt)
        put(cid, listOf(line))
        return cid
    }

    /**
     * THE OWNER CHANGES THE COLLECTION: people [add]ed, people [remove]d (by signing key), a new [name]. One new
     * key line with a NEW KEY, over every head there is (so it also joins what two devices changed apart). Of
     * each person removed it names the last lines seen from each of their devices: nothing else of theirs will
     * count. What they already read they keep.
     */
    internal fun change(cid: String, add: List<Person>, remove: Set<String>, name: String?, myName: String? = null) {
        writing(cid) { append(cid, listOf(changed(cid, add, remove, name, myName))) }
        push(cid)
    }
    private fun changed(cid: String, add: List<Person>, remove: Set<String>, name: String?, myName: String?): String {
        val v = view(cid)
        val tip = v.tip ?: throw IllegalStateException("this collection cannot be read on this device")
        check(v.mine) { "only the person who made a collection changes who is in it" }
        check(!v.newer) { "this collection was written by a newer eusafe: update eusafe before changing it" }
        require(me.eKey !in remove) { "the owner stays" }
        // Several heads: those in every head, and those some head added since the line all of them come from.
        val heads = v.heads
        var members: List<Person> = tip.members
        var joinedName = tip.name
        if (heads.size > 1) {
            fun ancestors(k: KeyLine): Set<String> { val seen = HashSet<String>(); val todo = ArrayDeque(listOf(k.hash)); while (todo.isNotEmpty()) { val h = todo.removeFirst(); if (seen.add(h)) v.keyLines[h]?.prev?.let(todo::addAll) }; return seen }
            val common = heads.map(::ancestors).reduce { a, b -> a intersect b }
            val base = common.mapNotNull { v.keyLines[it] }.maxWithOrNull(compareBy<KeyLine>({ it.n }, { it.hash }))
            val every = heads.map { h -> h.members.map { it.eKey }.toSet() }.reduce { a, b -> a intersect b }
            val all = heads.flatMap { it.members }.distinctBy { it.eKey }
            members = all.filter { it.eKey in every || (base != null && !base.has(it.eKey)) }
            // (a name one side gave since then is the name; two sides' names: the tip's)
            if (base != null && tip.name == base.name) heads.firstOrNull { it.name != base.name }?.let { joinedName = it.name }
        }
        members = members.filter { it.eKey !in remove }
        for (p in add) if (members.none { it.eKey == p.eKey }) members = members + p
        if (myName != null) members = members.map { if (it.eKey == me.eKey) me.person(myName) else it }
        require(members.size <= Sharing.MAX_MEMBERS) { "a collection has at most ${Sharing.MAX_MEMBERS} members" }
        val gen = heads.maxOf { it.n }
        val gone = v.keyLines.values.flatMap { it.members }.map { it.eKey }.toSet().filter { e -> members.none { it.eKey == e } && heads.any { it.has(e) } }
        val closed = v.keyLines.values.flatMap { it.closed } + gone.map { e ->
            val theirs = v.accepted.filter { it.by == e }
            val namedBy = theirs.mapTo(HashSet()) { it.dev + " " + it.prev }
            Closure(e, gen, theirs.groupBy { it.dev }.mapValues { (dev, ls) -> ls.filter { (dev + " " + it.hash) !in namedBy }.map { it.hash }.toSet() })
        }
        val old = HashMap<String, ByteArray>()
        for (k in v.keyLines.values) { old[k.kid] = k.key.k; old.putAll(k.old) }
        val (line, _) = ShareWriter.keyLine(me, Sharing.unb64u(tip.body.optString("salt"))!!, gen + 1, heads.map { it.hash }.sorted(), name ?: joinedName, tip.single,
            members, old, closed, clock(), deviceId, random)
        return line
    }

    /** One more version of an entry of [cid], signed by this person and sealed under the collection's newest key. */
    internal fun save(cid: String, uid: String, draft: EntryDraft?, deleted: Boolean, marks: Marks?, restoring: EntryVersion?) {
        writing(cid) { append(cid, listOf(version(cid, uid, draft, deleted, marks, restoring))) }
        push(cid)
    }
    private fun version(cid: String, uid: String, draft: EntryDraft?, deleted: Boolean, marks: Marks?, restoring: EntryVersion?): String {
        val v = view(cid)
        val tip = v.tip ?: throw IllegalStateException("this collection cannot be read on this device")
        check(!v.newer) { "this collection was written by a newer eusafe: update eusafe before changing it" }
        check(!v.shutOut) { "This collection has a newer key that was not handed to you: you are no longer in it. What you have of it stays readable." }
        check(v.member) { "you are not in this collection" }
        val previous = v.entries.firstOrNull { it.uid == uid }?.current
        val seq = (v.maxSeq[deviceId] ?: 0L) + 1
        val json = Edits.next(previous, uid, deviceId, seq, clock(), draft, deleted, marks, restoring)
        val last = v.accepted.filter { it.by == me.eKey && it.dev == deviceId }.maxByOrNull { it.version.seq }
        json.put("by", me.eKey).put("prev", last?.hash.orEmpty())
        return ShareWriter.entryLine(me, cid, tip.key, json, random)
    }

    /** THE HAND-OVER FILE (EUSAFE_FORMAT §19.7): every line this device holds of [cid]. */
    fun export(cid: String): String {
        val v = view(cid)
        return "${Sharing.FILE_HEAD} ${Sharing.FORMAT} $cid\n" + v.lines.joinToString("\n", postfix = "\n")
    }

    /**
     * TAKE A HAND-OVER FILE IN: its lines into this device's own file of that collection (those not held yet).
     * Returns the collection's id and how many lines were new. Throws [IllegalArgumentException], in words, for
     * anything that is not one collection's lines.
     */
    internal fun import(text: String): Pair<String, Int> {
        require(text.length <= 64 * 1024 * 1024) { "That file is too large to be a shared collection." }
        var cid: String? = null
        val lines = LinkedHashSet<String>()
        for (l0 in text.lineSequence()) {
            val l = l0.trim().removePrefix("﻿").trim()
            if (l.isEmpty()) continue
            val p = l.split(' ')
            val named = when {
                p[0] == Sharing.FILE_HEAD && p.size == 3 -> p[2]
                (p[0].startsWith("ESK") && p.size >= 5) || (p[0].startsWith("ESL") && p.size >= 4) -> p[1]
                else -> throw IllegalArgumentException("That is not a shared collection's file.")
            }
            require(Sharing.isCid(named) && (cid == null || cid == named)) { "That is not one shared collection's file." }
            cid = named
            if (p[0] != Sharing.FILE_HEAD) lines += l
        }
        val id = cid ?: throw IllegalArgumentException("That file holds nothing.")
        require(lines.isNotEmpty()) { "That file holds nothing." }
        val have = views[id]?.lines ?: local.shareFiles(id).flatMapTo(HashSet()) { linesOf(local.readShare(id, it)) }
        val new = lines.filter { it !in have }
        if (new.isNotEmpty()) put(id, new) else reread(id)
        return id to new.size
    }

    companion object {
        private val SHARE_FILE = Regex("[0-9a-f]{16}" + Regex.escape(Sharing.EXT))

        /** A person as their entry in a vault keeps them (EUSAFE_FORMAT §18.3); null when it is not one. */
        fun personOf(v: EntryVersion): Person? {
            if (v.kind != Sharing.KIND_PERSON) return null
            val x = Sharing.unb64u(v.field(Sharing.F_X))?.takeIf { it.size == 32 } ?: return null
            val e = Sharing.unb64u(v.field(Sharing.F_E))?.takeIf { it.size == 32 } ?: return null
            return Person(x, e, v.field(Sharing.F_THEIR_NAME))
        }

        fun personDraft(p: Person, title: String, checked: String, room: String = ""): EntryDraft = EntryDraft(
            kind = Sharing.KIND_PERSON, title = title.ifBlank { p.name.ifBlank { p.words.take(3).joinToString(" ") } },
            fields = listOf(
                EntryVersion.Field(Sharing.F_THEIR_NAME, p.name, false), EntryVersion.Field(Sharing.F_X, p.xKey, false),
                EntryVersion.Field(Sharing.F_E, p.eKey, false), EntryVersion.Field(Sharing.F_CHECKED, checked, false),
            ) + (if (room.isEmpty()) emptyList() else listOf(EntryVersion.Field(Sharing.F_ROOM, room, false))),
        )
    }
}
