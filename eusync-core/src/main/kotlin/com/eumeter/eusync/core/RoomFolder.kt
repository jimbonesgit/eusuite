package com.eumeter.eusync.core

import org.json.JSONObject

/** This folder, or this storage, is not the room it is carried as: nothing was sent, fetched or deleted. The message is what the person reads. */
class OtherRoomException(message: String) : java.io.IOException(message)

/**
 * A room kept here is invited to from a place eusync does not know it at, and what is there looks like it: the person is asked
 * (docs/EUSYNC_SPEC.md §19). Nothing was joined. A yes is the [message] handed back to the join, which looks at everything again: it
 * counts only while the answer would be the same question.
 */
class SameRoomQuestion(val room: String, message: String) : java.io.IOException(message)

/**
 * WHICH ROOM A FOLDER IS (2026-12-25, docs/EUSYNC_SPEC.md §18). A joined room is kept in `rooms/<name>` and used to take
 * that folder whatever was in it: an invite to a room called like a room of the person's own put the two together. A room
 * is not its name. It is the uid in its own record (`data.json`), and that is asked:
 *  - before a join ([place]): the room's own folder, wherever it is and whatever it is called; else a new one; and
 *    where another room has the name, nothing at all, in words;
 *  - before every pass ([check]): what is here and what is in the storage are the room that was joined, still.
 *
 * WHY A SECOND FOLDER IS NOT MADE, and why the other room's folder is not moved out of the way. eumeter on the phone finds a room's folder by
 * the room's name, so of two rooms with one name neither would be written where it is carried from. And a folder that
 * was another room's comes back: the record's own carry keeps every journal, and would lay the old room's into the new one.
 */
object RoomFolder {
    /** What a room's record says: the rooms it is the record of (one; a room inside it is not counted), each with its name. */
    class Id(val names: Map<String, String>, /** Every room it has a row of, one inside another and one deleted too. */ val all: Set<String> = names.keys) { val uids: Set<String> get() = names.keys }

    fun id(record: ByteArray?): Id? = runCatching {
        val o = JSONObject(String(record ?: return null, Charsets.UTF_8)).takeIf { it.optString("kind") == "eumeter-room-data" } ?: return null
        val rows = o.optJSONArray("rooms") ?: return null
        val all = (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }.filter { !it.optString("uid").isNullOrBlank() }
        val here = all.map { it.optString("uid") }.toSet()
        val top = all.filter { r -> r.optString("parentRoomUid").let { p -> p.isBlank() || p == "null" || p !in here || p == r.optString("uid") } }
        val standing = top.filter { it.isNull("deletedAt") || it.optLong("deletedAt") == 0L }.ifEmpty { top }
        standing.associate { it.optString("uid") to it.optString("name") }.takeIf { it.isNotEmpty() }?.let { Id(it, here) }
    }.getOrNull()

    /**
     * A record that is there and that [id] cannot read as a room's. One that names no room (no bytes yet, as a new room's files have
     * none) is only not written yet; anything else is not taken: eumeter may well read a room in it that eusync did not see.
     */
    fun unreadable(record: ByteArray): Boolean = id(record) == null && String(record, Charsets.UTF_8).isNotBlank() &&
        runCatching { JSONObject(String(record, Charsets.UTF_8)).let { it.has("rooms") && it.optJSONArray("rooms")?.length() != 0 } }.getOrDefault(true)

    /** A room's name as its folder's, and what is one name: eu-common RoomNames, eumeter's own. */
    fun dirName(name: String): String = com.eumeter.common.RoomNames.dirName(name)
    fun same(a: String, b: String): Boolean = com.eumeter.common.RoomNames.same(a, b)

    /** A folder of rooms/ on this device. [path]: from rooms/ ("Health", "A/rooms/B"). [id]: null when it holds no record that can be read. */
    class Here(val path: String, val id: Id?, val empty: Boolean, /** Another shared room is carried in it. */ val shared: Boolean = false,
        /** The address of the storage it is shared through now ([shared] or kept in place), or was last here; null: not known. */ val home: String? = null,
        /** It is shared through [home] now. */ val lives: Boolean = shared,
        /** Its record, read only when it has to be compared. */ val record: () -> ByteArray? = { null })

    /** Where an invite leads: its storage's [address] (Drive's own id of the folder, or the server's address) and [words] for a person. */
    class From(val address: String, val words: String)

    /** One address: a server's name in any case, its usual port said or not, a slash at the end or not. A folder's id on Drive as it is. */
    fun sameAddress(a: String, b: String): Boolean = plain(a) == plain(b)
    private fun plain(a: String): String = runCatching {
        val u = java.net.URI(a.trim()); val scheme = u.scheme?.lowercase() ?: return a.trim()
        val port = u.port.takeIf { it != -1 && it != (if (scheme == "https") 443 else 80) }
        scheme + "://" + (u.host ?: return a.trim()).lowercase() + (port?.let { ":$it" } ?: "") + u.path.orEmpty().trimEnd('/')
    }.getOrDefault(a.trim())
    /** An address as a person reads it; [owner]: whose folder Drive says it is. Never the name or password in it. */
    fun placeWords(address: String, owner: String? = null): String = runCatching { java.net.URI(address).takeIf { it.host != null } }.getOrNull()
        ?.let { "${it.scheme}://${it.host}${if (it.port == -1) "" else ":${it.port}"}${it.path.orEmpty().trimEnd('/')}" }
        ?: ("a folder on Google Drive" + (owner?.takeIf { it.isNotBlank() }?.let { " that belongs to $it" } ?: ""))

    sealed class Place { class Use(val path: String) : Place(); class Make(val name: String) : Place() }

    /**
     * Where the room of an invite is kept. [record]: its storage's record; null when there is none yet.
     * [invited]: the name on the invite, used only where the record gives none. [from]: where the invite leads.
     * [agreed]: the question the person said yes to. Throws [OtherRoomException] in words, or [SameRoomQuestion].
     */
    fun place(record: ByteArray?, invited: String, here: List<Here>, from: From, agreed: String? = null): Place {
        if (record != null && unreadable(record)) throw OtherRoomException("Not joined: the storage of “$invited” holds a record eusync cannot read as a room's. Nothing was sent, fetched or changed. Ask whoever invited you to sync once, then try again.")
        val storage = id(record)
        val uid = storage?.let { s -> s.names.entries.firstOrNull { it.value == invited }?.key ?: s.uids.first() }
        val name = (uid?.let { storage.names[it] }?.takeIf { it.isNotBlank() } ?: invited.substringAfterLast('/')).ifBlank { "room" }
        val own = if (uid == null) emptyList() else here.filter { it.id != null && uid in it.id.uids }
        // rows of other rooms in the same record: none may be of a room that is kept here
        if (uid != null) here.firstOrNull { h -> h.id != null && own.none { h.path == it.path || h.path.startsWith(it.path + "/") } && h.id.uids.any { it != uid && it in storage.all } }
            ?.let { h -> throw OtherRoomException("Not joined: the storage of “$name” says it also holds “${nameOf(h)}”, a room this device keeps for itself. " + APART) }
        (own.firstOrNull { it.home != null && sameAddress(it.home, from.address) } ?: own.firstOrNull { it.lives } ?: own.firstOrNull())?.let { h ->
            if ((h.id!!.uids - storage!!.uids).isNotEmpty()) throw OtherRoomException(mixed(name, h.id.names.filterKeys { it !in storage.uids }.values.firstOrNull().orEmpty()) + AFTER)
            if (h.home == null || !sameAddress(h.home, from.address)) {
                val question = elsewhere(name, uid!!, h, record!!, from)
                if (question != agreed) throw SameRoomQuestion(name, question)
            }
            return Place.Use(h.path)
        }
        val taken = here.firstOrNull { '/' !in it.path && same(it.path, name) }
            // (eumeter spells a room's folder by its name, so a room of this name whose folder is called otherwise is in the way too)
            ?: here.firstOrNull { '/' !in it.path && it.id != null && it.id.names.values.any { n -> same(n, name) } }
        if (taken == null) return Place.Make(dirName(name))
        if (taken.empty) return Place.Use(taken.path)
        throw OtherRoomException(inTheWay(name, taken))
    }

    private fun nameOf(h: Here) = h.id?.names?.values?.firstOrNull()?.takeIf { it.isNotBlank() } ?: h.path.substringAfterLast('/')

    /**
     * THE UID IS NOT PROOF (2026-12-26). Anybody who ever saw a room's record can write its uid into a storage of their own. What
     * tells the room from somebody's copy is where it is: Drive's id of the folder, the server's address, known here from its own
     * join ([Here.home]). At any other place:
     *  - shared here now: never, whatever is there. The room lives where it lives; a copy of it is still a copy.
     *  - only kept here (it was left, or it came with the person's own record): what is there has to hold what is kept here, which a
     *    uid alone does not give anybody; and even then the person is asked, since a copy taken once looks the same.
     * Returns the question; throws [OtherRoomException] where there is nothing to ask.
     */
    private fun elsewhere(name: String, uid: String, h: Here, record: ByteArray, from: From): String {
        val mine = "“${h.id!!.names[uid]?.takeIf { it.isNotBlank() } ?: name}”"
        if (h.lives) throw OtherRoomException("Not joined: this invite says it is for $mine, a room this device already shares, but it leads somewhere else.\n\n" +
            "The invite leads to: ${from.words}\n$mine is shared through: ${h.home?.let { placeWords(it) } ?: "another storage"}\n\n" + APART + " Anybody who was once in a room can make an invite that says it is that room.\n\n" +
            "What to do: nothing, if you did not expect this. If you were told the room has moved, ask its host yourself, not by answering this invite. If it is so, remove the shared room from eusync first (your files stay) and use the invite again: eusync then compares the two and asks you.")
        val here = things(h.record()); val there = things(record); val missing = here.filterKeys { it !in there }; val both = here.size - missing.size
        val n = if (here.size == 1) "1 thing" else "${here.size} things"
        if (here.isNotEmpty() && both * 2 < here.size) throw OtherRoomException("Not joined: this invite says it is for $mine, a room this device already keeps, but what it leads to is not that room: of the $n kept here, " +
            "${if (both == 0) "none is" else if (both == 1) "1 is" else "$both are"} there.\n\nThe invite leads to: ${from.words}\n\n" + APART + " If you think it should be the same room, ask its host yourself to sync once, then try again.")
        val lived = if (h.home == null) "eusync has no note of where this room was shared before." else "When it was last shared here, it was somewhere else: ${placeWords(h.home)}"
        val much = if (here.isEmpty()) "The room here holds nothing yet, so there is nothing to compare." else "Of the $n kept here, ${if (missing.isEmpty()) "all" else "$both"} are there too." +
            (missing.values.filter { it > 0 }.takeIf { it.isNotEmpty() }?.let { t -> " What is not there was written ${days(t.min(), t.max())}." } ?: "")
        return "This device already keeps $mine, and this invite says it is the same room.\n\nThe invite leads to: ${from.words}\n$lived\n\n$much\n\n" +
            "eusync cannot tell the room itself from a copy somebody took of it. Ask the room's host yourself, not by answering this invite. If you join, everything of the room on this device goes there, and what is there comes here."
    }
    private const val APART = "eusync does not put two rooms together. Nothing was sent, fetched or changed."
    private fun days(a: Long, b: Long): String { val f = java.text.SimpleDateFormat("yyyy/MM/dd", java.util.Locale.ROOT); val x = f.format(java.util.Date(a)); val y = f.format(java.util.Date(b)); return if (x == y) "on $x" else "from $x to $y" }
    /** What a room's record holds, thing by thing, with when it was last written. The room's own row and the devices' names are no proof of anything. */
    private fun things(record: ByteArray?): Map<String, Long> {
        val o = JSONObject(String(record ?: throw java.io.IOException("the room kept here could not be read just now; nothing was joined, try again"), Charsets.UTF_8)); val out = HashMap<String, Long>()
        for (t in o.keys()) { if (t == "rooms" || t == "writers") continue; val a = o.optJSONArray(t) ?: continue
            for (i in 0 until a.length()) a.optJSONObject(i)?.let { r -> r.optString("uid").takeIf { it.isNotBlank() }?.let { out["$t/$it"] = r.optLong("updatedAt").takeIf { m -> m > 0 } ?: r.optLong("timestamp") } } }
        return out
    }

    private fun inTheWay(name: String, h: Here): String {
        val other = h.id?.names?.values?.firstOrNull()?.takeIf { it.isNotBlank() }
        val what = when {
            h.shared -> "another shared room called “${other ?: h.path}”"
            other != null && !same(other, h.path) -> "a room of your own, now called “$other”, whose folder is still called “${h.path}”"
            other != null -> "a room of your own called “$other”"
            else -> "something that is not this room, in the folder “${h.path}” (eusync cannot read which room it is)"
        }
        return "Not joined: this device already has $what, and the room you were invited to is called “$name” as well. eusync does not put two rooms together. " +
            "Nothing was sent, fetched or changed.\n\n" +
            "What to do: ask whoever invited you to give their room another name in eumeter and sync once. Then join again with the same invite. " +
            "Renaming your own room is not enough: its folder keeps the name."
    }

    private fun mixed(name: String, own: String) = "Stopped: “$name” and ${if (own.isBlank()) "another room" else "“$own”, a room of your own,"} are in one folder on this device. " +
        "Nothing more is sent or fetched, and nothing was deleted on either side."

    /**
     * WHICH FILES ARE IN THE OTHER STORAGE, the first thing a person asks who joined that way before: every file eusync agreed on with
     * the shared room's storage (sent, or found the same there), whosever it was. From this device's own notes, no network.
     */
    fun alsoThere(state: Map<String, FileState>): List<String> = state.entries.filter { (p, s) -> p != MirrorSync.ROOT_SIG_KEY && s.remoteSig.isNotEmpty() }.map { it.key }.sorted()

    private const val AFTER = "\n\nWhat was sent before cannot be called back from here: anyone in the shared room may have it. The history names every file of this folder that is in the shared room's storage too, under “Sent up”. " +
        "What to do: remove this shared room from eusync (your files stay). Ask whoever invited you to give their room another name in eumeter and sync once, then join again with the same invite."

    /**
     * EUMETER ON THE PHONE WRITES THIS ROOM SOMEWHERE ELSE. Two live rooms of one name (one was renamed on another device, or by
     * the shared room's host: eumeter refuses it only where it is typed) get folders with a number, `Health-9`, and the
     * folder carried here is written no more: what the person records does not reach the others, and nobody says so.
     * [beside]: the folders of rooms/ by name, [record] the record in one. In words, or null; reads a record only where a name says it may be.
     */
    fun writtenElsewhere(name: String, uid: String?, beside: Collection<String>, record: (String) -> Id?): String? {
        val numbered = Regex("(.+)-\\d+")
        val at = if (uid == null) null else beside.filter { b -> numbered.matchEntire(b)?.let { same(it.groupValues[1], name) } == true }.firstOrNull { record(it)?.uids?.contains(uid) == true }
        return at?.let { "two rooms here are called “$name”, so eumeter keeps this one in another folder (“$it”) and what you record in it does not reach the others. Give one of the two another name in eumeter" }
    }

    /** What is known of a carried room between passes: its uid, and other rooms' rows its storage already held ([also]). */
    data class Known(val uid: String, val also: Set<String> = emptySet(), /** Rooms inside it that its storage's record names, looked at once. */ val inside: Set<String> = emptySet()) {
        fun text(): String = (listOf(uid) + also.sorted() + inside.sorted().map { "~$it" }).joinToString(" ")
        companion object {
            fun of(t: String): Known? = t.split(' ').filter { it.isNotBlank() }.takeIf { it.isNotEmpty() }?.let { w -> Known(w[0], w.drop(1).filter { !it.startsWith("~") }.toSet(), w.drop(1).filter { it.startsWith("~") }.map { it.drop(1) }.toSet()) }
            fun of(uid: String, there: Id) = Known(uid, there.uids - uid, there.all - there.uids - uid)
        }
    }

    /** Which rooms are kept elsewhere on this device: the name of one that is any of these uids, else null. Not asked for the room's own folder. */
    fun interface Kept { fun nameOf(uids: Set<String>): String?; companion object { val None = Kept { null } } }

    /** The storage of a carried room names a room it did not before: it must not be one this device keeps elsewhere, whoever wrote the row. */
    private fun notOneOfOurs(name: String, there: Id, known: Known?, here: Id?, kept: Kept) {
        val new = there.all - known?.let { it.also + it.inside + it.uid }.orEmpty() - here?.all.orEmpty()
        if (new.isNotEmpty()) kept.nameOf(new)?.let { throw OtherRoomException("Stopped: the storage of “$name” now says it holds “$it” as well, a room this device keeps elsewhere. eusync does not put two rooms together. Nothing was sent, fetched or deleted. Ask whoever keeps it.") }
    }
    private fun unread(name: String) = java.io.IOException("“$name”: its record in the storage could not be read as a room's; nothing was carried, the next sync looks again")

    /**
     * THE FOLDER DURING A PASS. [check] looked at the storage's record a moment ago; a storage that answers otherwise the second time (it
     * lies, or somebody wrote in between) must not get another room's record into this room's folder, nor may a room's folder it has
     * further inside (`rooms/<x>/`) be that of a room kept elsewhere: eumeter knows a folder by the first room in its record. So
     * every record is asked once more as it is written here, whatever its name (a conflict copy is read as a record too).
     */
    class Guarded(private val name: String, private val inner: LocalTree, private val kept: Kept, private val known: () -> Known?) : LocalTree by inner {
        override fun write(relpath: String, bytes: ByteArray) {
            val inside = A_RECORD.matchEntire(relpath)
            if (inside != null) {
                val there = id(bytes)
                if (there == null) { if (unreadable(bytes)) throw unread(name) } else {
                    val k = if (inside.groupValues[1].isEmpty()) known() else null
                    if (k != null) judge(name, null, there, k)
                    notOneOfOurs(name, there, k, null, kept)
                }
            }
            inner.write(relpath, bytes)
        }
    }
    private val A_RECORD = Regex("((?:.*/)?rooms/[^/]+/)?data[^/]*\\.json", RegexOption.IGNORE_CASE)

    /**
     * BEFORE A PASS, before anything is sent or fetched. [known]: null for a room joined or hosted before this was
     * asked. [hosting]: the storage is this person's. [far]: false when nothing in the storage moved since the last pass (the change feed
     * said so): then only this device is asked. Returns what is known from now on; throws [OtherRoomException].
     * Costs one listing, and the record only when it changed since the last agreement.
     */
    fun check(name: String, local: LocalTree, endpoint: Endpoint, state: Map<String, FileState>, known: Known?, hosting: Boolean, far: Boolean = true, kept: Kept = Kept.None): Known? {
        val agreed = state[RECORD]
        val stat = local.stat(RECORD)
        val here = if (stat == null) null else {
            val bytes = local.read(RECORD) ?: throw java.io.IOException("“$name”: its record on this device could not be read just now; nothing was carried, the next sync looks again")
            id(bytes) ?: if (known == null && !hosting) throw OtherRoomException("Stopped: the folder “$name” is kept in holds a record eusync cannot read as this room's. Nothing was sent, fetched or deleted.")
                else throw java.io.IOException("“$name”: its record on this device could not be read as a room's; nothing was carried, the next sync looks again")
        }
        if (known != null && !far) { judge(name, here, null, known); return known }
        val entry = endpoint.list(endpoint.rootRef).firstOrNull { !it.isDir && it.name == RECORD }
        if (known != null && entry != null && agreed != null && entry.sig != null && entry.sig == agreed.remoteSig) { judge(name, here, null, known); return known }
        val record = entry?.let { endpoint.download(it.ref) }; val there = id(record)
        if (record != null && unreadable(record)) throw if (known != null || hosting) unread(name) else OtherRoomException("Stopped: the storage of “$name” holds a record eusync cannot read as a room's. Nothing was sent, fetched or deleted. Ask whoever keeps it.")
        if (known != null) {
            judge(name, here, there, known)
            if (there != null) notOneOfOurs(name, there, known, here, kept)
            return if (there == null) known else Known.of(known.uid, there)
        }
        if (there != null) notOneOfOurs(name, there, null, here, kept)
        if (there == null) {
            // the storage says nothing yet: a host fills it; a guest's folder must not already be some room's
            if (here != null && !hosting) throw OtherRoomException(mixed(name, here.names.values.first()) + AFTER)
            return here?.uids?.singleOrNull()?.let { Known(it) }
        }
        if (here == null) return Known(there.names.entries.firstOrNull { it.value == name }?.key ?: there.uids.first()).let { Known.of(it.uid, there) }
        // the other half of a joining from before, still beside the record as the copy eusync made of it
        val beside = if (hosting) emptySet() else runCatching {
            local.siblingNames(RECORD).filter { it.startsWith("data.") && it.endsWith(".json") && ConflictSet.isConflictName(it) }.flatMapTo(HashSet()) { id(local.read(it))?.uids.orEmpty() }
        }.getOrDefault(emptySet())
        val both = here.uids.filter { it in there.uids }
        val extra = here.uids - there.uids
        // joined before this was asked: two rooms' rows here mean that two rooms were put together, also where the storage has both by now
        if (both.isEmpty() || extra.isNotEmpty() || !hosting && (here.uids + beside).size > 1)
            throw OtherRoomException(mixed(name, here.names.filterKeys { it !in there.uids }.values.firstOrNull() ?: here.names.values.firstOrNull { !same(it, name) }.orEmpty()) + AFTER)
        return Known.of(both.first(), there)
    }

    private fun judge(name: String, here: Id?, there: Id?, known: Known) {
        if (there != null && known.uid !in there.uids)
            throw OtherRoomException("Stopped: the storage of “$name” now holds another room (“${there.names.values.first()}”). Nothing was sent, fetched or deleted. Ask whoever keeps it.")
        if (here == null) return
        if (known.uid !in here.uids || (here.uids - known.uid - known.also - there?.uids.orEmpty()).isNotEmpty())
            throw OtherRoomException(mixed(name, here.names.filterKeys { it != known.uid && it !in known.also }.values.firstOrNull().orEmpty()) + AFTER)
    }

    const val RECORD = "data.json"
}
