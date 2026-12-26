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

    private fun readOne(cid: String): ShareView = ShareReader.read(me, cid, local.shareFiles(cid).map { it to local.readShare(cid, it).orEmpty() })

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
    /** Files of other devices judged to hold no line of their collection, by content and by everything else the collection's files held then: asked again only when any of it changes (a key may have come). */
    private val judgedNothing = HashSet<String>()
    /** Files the last [sync] left where they were for holding no line of a collection THIS PERSON IS IN, as `<collection>/<file>`. (Of a collection they hold no key to, every file is such a file, and nothing is said.) */
    private val notOurs = LinkedHashSet<String>()
    /** Files the last [sync] found holding many lines that are not their collection's, as `<collection>/<file>`: what is the collection's was taken. */
    private val mixed = LinkedHashSet<String>()
    /** This device's own files, where a folder holds so much that is not the collection's in them that they are not written over. */
    private val blocked = LinkedHashSet<String>()
    /** As [judgedNothing], for a file with many lines new here of which none is the collection's. */
    private val judgedRubbish = HashSet<String>()
    /** Files of a later eusafe's lines alone, in a collection that does not say one is used. */
    private val laterOnly = LinkedHashSet<String>()

    /**
     * What a carried file holds beside what is held here already ([known]), read line by line and never whole (docs/EUSAFE.md
     * §14.51). A line of a collection cannot be judged before every key is in hand, so here only what is NEW is
     * counted, up to the ceilings; [stepOne] judges it, and reads on where what was read was the collection's.
     */
    private class Read(val text: String, val new: Int, val stopped: Boolean)
    private fun readFrom(f: VaultFolder, cid: String, name: String, known: Set<String>): Read? = f.openShare(cid, name)?.use { input ->
        val out = LinkedHashSet<String>(); var new = 0; var bad = 0; var bytes = 0L; var stopped = false
        LineTake.lines(input) { l, n ->
            if (l == null || l in out) { bad++; bytes += n }
            else if (l.startsWith(Sharing.FILE_HEAD + " ")) {}
            else { out += l; if (l !in known) { new++; bytes += n } }
            stopped = bad + new > Layout.MAX_FILE_LINES || bytes > Layout.MAX_FILE_BYTES
            !stopped
        }
        Read(if (out.isEmpty()) "" else out.joinToString("\n", postfix = "\n"), new, stopped)
    }
    /** What the last [sync] left unread, in words for the person; empty: nothing. */
    val said: List<String> get() = buildList {
        if (mixed.isNotEmpty()) add("Among the shared collections, ${mixed.joinToString()} ${if (mixed.size == 1) "holds" else "hold"} many lines that are not of ${if (mixed.size == 1) "its" else "their"} collection. " +
            "What is was taken; the rest was left where it is. No member's eusafe writes such lines: someone who can write where the collection is carried put them there.")
        if (blocked.isNotEmpty()) add("Among the shared collections, this device's own ${blocked.joinToString()} holds, where it is carried, many lines this eusafe cannot tell are its own. It is not written over, " +
            "so what you change in that collection waits on this device. Look again in a while; if this stays, someone put them there: delete that file where it is carried, and eusafe writes it anew.")
        if (laterOnly.isNotEmpty()) add("Among the shared collections, ${laterOnly.joinToString()} ${if (laterOnly.size == 1) "holds" else "hold"} only lines of a newer eusafe than this one, and the collection does not say that one was used: " +
            "left where ${if (laterOnly.size == 1) "it is" else "they are"}, not copied to this device. If someone in it has a newer eusafe, update this one.")
        if (notOurs.isNotEmpty()) add("Among the shared collections, ${notOurs.joinToString()} ${if (notOurs.size == 1) "holds" else "hold"} no line of ${if (notOurs.size == 1) "its" else "their"} collection: " +
            "left where ${if (notOurs.size == 1) "it is" else "they are"}, not copied to this device. No member's eusafe writes such a file; it can be deleted.")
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
        mixed.clear(); laterOnly.clear(); notOurs.clear(); blocked.clear()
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
        val names = (local.shareFiles(cid) + f.shareFiles(cid)).toSortedSet()
        val held = LinkedHashSet<String>(); val there = HashSet<String>()
        // WHAT IS NOT THE COLLECTION'S IS LEFT WHERE IT IS (2026-12-25, docs/EUSAFE.md §14.48, §14.51), as in vault/: a
        // file that holds no line of this collection is not copied here, and a copy of one is never put back where the
        // folder lacks it; of one that holds many lines that are not the collection's, those that are, are taken.
        val texts = LinkedHashMap<String, Pair<String?, String?>>(); val cut = HashSet<String>(); val many = HashSet<String>()
        for (name in names) {
            val mine = local.readShare(cid, name)
            val theirs = readFrom(f, cid, name, linesOf(mine).toHashSet())
            if (theirs?.stopped == true) cut += name
            if (theirs != null && theirs.new > LineTake.MAX_STRAYS) many += name
            texts[name] = mine to theirs?.text
        }
        val asked = texts.filter { (n, t) -> n != own && (t.first == null || t.second == null) }.keys + many
        val nothing = HashSet<String>(); var more = false; val left = HashSet<String>()
        // (stopped at a ceiling by what is no line at all, or by one line over and over: nothing there to judge)
        for (n in cut - many) if (n == own) { left += n; blocked += "$cid/$n" } else if (views[cid]?.tip != null) (if (texts.getValue(n).second.isNullOrEmpty()) notOurs else mixed) += "$cid/$n"
        if (asked.isNotEmpty()) {
            val joined = texts.mapValues { (_, t) -> union(t.first, t.second) }
            var v: ShareView? = null
            // (judged once per content, and per content of every file of the collection: a key that arrives later,
            //  in whichever file, asks again. Hashing is all a look costs while nothing changes.)
            val all = Sharing.lineHash(joined.entries.joinToString("\u0000") { it.key + "\u0000" + Sharing.lineHash(it.value) })
            val mine = views[cid]?.tip != null
            fun say(n: String, member: Boolean) {
                if (!member || texts.getValue(n).second == null) return
                if (joined.getValue(n).lineSequence().any { ShareReader.isLater(it) }) laterOnly += "$cid/$n" else notOurs += "$cid/$n"
            }
            for (n in asked) {
                val text = joined.getValue(n)
                if (text.isEmpty()) continue
                val mark = "$cid $all ${Sharing.lineHash(text)}"
                if (n != own && mark in judgedNothing) { nothing += n; say(n, mine); continue }
                val view = if (mark in judgedRubbish) null else v ?: ShareReader.read(me, cid, joined.toList()).also { v = it }
                if (n in many) {
                    // many lines not held here before: honest on a first look, and then they hold. Where more than a few do
                    // not, only those that do are taken (of the rest a key may still come: they stay in the folder).
                    val (t, theirs) = texts.getValue(n)
                    val had = linesOf(t).toHashSet(); val new = linesOf(theirs).filter { it !in had }
                    val good = if (view == null) HashSet() else new.filterTo(HashSet(), ShareReader.holds(view))
                    if (new.size - good.size > LineTake.MAX_STRAYS) {
                        if (good.isEmpty()) { if (judgedRubbish.size > 256) judgedRubbish.clear(); judgedRubbish += mark }
                        if (n == own) { left += n; blocked += "$cid/$n" }        // a key of it may be on its way: not written over
                        else if (mine || view?.tip != null) mixed += "$cid/$n"
                        texts[n] = t to linesOf(theirs).filter { it in had || it in good }.let { if (it.isEmpty()) "" else it.joinToString("\n", postfix = "\n") }
                    }
                    if (n in cut && good.isNotEmpty()) more = true
                    if (n == own || good.isNotEmpty()) continue
                }
                // (judged before, and then something of it was the collection's: else it stood among [judgedNothing])
                if (view == null) continue
                if (!ShareReader.holdsAny(view, text)) {
                    nothing += n; if (judgedNothing.size > 256) judgedNothing.clear(); judgedNothing += mark
                    mixed -= "$cid/$n"
                    say(n, mine || view.tip != null)
                }
            }
        }
        for ((name, t) in texts) {
            if (name in nothing) continue
            val (mine, theirs) = t
            val both = union(mine, theirs)
            if (both.isEmpty()) continue
            if (both != mine.orEmpty()) local.writeShare(cid, name, both)
            held += linesOf(both)
            there += linesOf(if (name == own || theirs == null) both else theirs)
            // this device's own file is its to write; another's only when the folder has none
            if ((name == own && both != theirs.orEmpty() && name !in left && name !in cut) || (name != own && theirs == null)) f.writeShare(cid, name, both)
        }
        if (more) return true
        // What this device holds and the folder holds in no file (a hand-over file taken in; a file cut short
        // there): carried in this device's own file, so the folder alone is the whole collection.
        val carry = held.filter { it !in there }
        if (carry.isNotEmpty() && own !in left) {
            local.appendShare(cid, own, carry)
            f.writeShare(cid, own, union(local.readShare(cid, own), null))
        }
        return false
    }

    /** The end of this device's own file that a cut-short write left: a last line with no line break that does not count. */
    private fun dropTornTail(cid: String) {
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
    private fun put(cid: String, lines: List<String>) {
        local.appendShare(cid, own, lines)
        if (mainWanted && main == null) pending = true
        for (f in listOfNotNull(main) + others) try {
            if (f === main || f.shareIds().contains(cid)) {
                val mine = local.readShare(cid, own)
                val theirs = readFrom(f, cid, own, linesOf(mine).toHashSet())
                // (many lines there that this device does not hold: the next look judges them, [stepOne])
                if (theirs != null && (theirs.stopped || theirs.new > LineTake.MAX_STRAYS)) pending = true
                else f.writeShare(cid, own, union(mine, theirs?.text))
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
        put(cid, listOf(line))
    }

    /** One more version of an entry of [cid], signed by this person and sealed under the collection's newest key. */
    internal fun save(cid: String, uid: String, draft: EntryDraft?, deleted: Boolean, marks: Marks?, restoring: EntryVersion?) {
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
        put(cid, listOf(ShareWriter.entryLine(me, cid, tip.key, json, random)))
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
