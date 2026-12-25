package com.eumeter.eusync.core

import org.json.JSONObject

/** This folder, or this storage, is not the room it is carried as: nothing was sent, fetched or deleted. The message is what the person reads. */
class OtherRoomException(message: String) : java.io.IOException(message)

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
    class Id(val names: Map<String, String>) { val uids: Set<String> get() = names.keys }

    fun id(record: ByteArray?): Id? = runCatching {
        val o = JSONObject(String(record ?: return null, Charsets.UTF_8)).takeIf { it.optString("kind") == "eumeter-room-data" } ?: return null
        val rows = o.optJSONArray("rooms") ?: return null
        val all = (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }.filter { !it.optString("uid").isNullOrBlank() }
        val here = all.map { it.optString("uid") }.toSet()
        val top = all.filter { r -> r.optString("parentRoomUid").let { p -> p.isBlank() || p == "null" || p !in here || p == r.optString("uid") } }
        val standing = top.filter { it.isNull("deletedAt") || it.optLong("deletedAt") == 0L }.ifEmpty { top }
        standing.associate { it.optString("uid") to it.optString("name") }.takeIf { it.isNotEmpty() }?.let(::Id)
    }.getOrNull()

    /** A room's name as its folder's, and what is one name: eu-common RoomNames, eumeter's own. */
    fun dirName(name: String): String = com.eumeter.common.RoomNames.dirName(name)
    fun same(a: String, b: String): Boolean = com.eumeter.common.RoomNames.same(a, b)

    /** A folder of rooms/ on this device. [path]: from rooms/ ("Health", "A/rooms/B"). [id]: null when it holds no record that can be read. */
    class Here(val path: String, val id: Id?, val empty: Boolean, /** Another shared room is carried in it. */ val shared: Boolean = false)

    sealed class Place { class Use(val path: String) : Place(); class Make(val name: String) : Place() }

    /**
     * Where the room of an invite is kept. [storage]: what its storage's record says; null when there is none yet.
     * [invited]: the name on the invite, used only where the record gives none. Throws [OtherRoomException] in words.
     */
    fun place(storage: Id?, invited: String, here: List<Here>): Place {
        val uid = storage?.let { s -> s.names.entries.firstOrNull { it.value == invited }?.key ?: s.uids.first() }
        val name = (uid?.let { storage.names[it] }?.takeIf { it.isNotBlank() } ?: invited.substringAfterLast('/')).ifBlank { "room" }
        if (uid != null) here.firstOrNull { it.id != null && uid in it.id.uids }?.let { h ->
            if ((h.id!!.uids - storage.uids).isEmpty()) return Place.Use(h.path)
            throw OtherRoomException(mixed(name, h.id.names.filterKeys { it !in storage.uids }.values.firstOrNull().orEmpty()) + AFTER)
        }
        val taken = here.firstOrNull { '/' !in it.path && same(it.path, name) }
            // (eumeter spells a room's folder by its name, so a room of this name whose folder is called otherwise is in the way too)
            ?: here.firstOrNull { '/' !in it.path && it.id != null && it.id.names.values.any { n -> same(n, name) } }
        if (taken == null) return Place.Make(dirName(name))
        if (taken.empty) return Place.Use(taken.path)
        throw OtherRoomException(inTheWay(name, taken))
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
    data class Known(val uid: String, val also: Set<String> = emptySet()) {
        fun text(): String = (listOf(uid) + also.sorted()).joinToString(" ")
        companion object { fun of(t: String): Known? = t.split(' ').filter { it.isNotBlank() }.takeIf { it.isNotEmpty() }?.let { Known(it[0], it.drop(1).toSet()) } }
    }

    /**
     * BEFORE A PASS, before anything is sent or fetched. [known]: null for a room joined or hosted before this was
     * asked. [hosting]: the storage is this person's. [far]: false when nothing in the storage moved since the last pass (the change feed
     * said so): then only this device is asked. Returns what is known from now on; throws [OtherRoomException].
     * Costs one listing, and the record only when it changed since the last agreement.
     */
    fun check(name: String, local: LocalTree, endpoint: Endpoint, state: Map<String, FileState>, known: Known?, hosting: Boolean, far: Boolean = true): Known? {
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
        val there = entry?.let { id(endpoint.download(it.ref)) }
        if (known != null) {
            judge(name, here, there, known)
            return if (there == null) known else Known(known.uid, there.uids - known.uid)
        }
        if (there == null) {
            // the storage says nothing yet: a host fills it; a guest's folder must not already be some room's
            if (here != null && !hosting) throw OtherRoomException(mixed(name, here.names.values.first()) + AFTER)
            return here?.uids?.singleOrNull()?.let { Known(it) }
        }
        if (here == null) return Known(there.names.entries.firstOrNull { it.value == name }?.key ?: there.uids.first(), emptySet()).let { Known(it.uid, there.uids - it.uid) }
        // the other half of a joining from before, still beside the record as the copy eusync made of it
        val beside = if (hosting) emptySet() else runCatching {
            local.siblingNames(RECORD).filter { it.startsWith("data.") && it.endsWith(".json") && ConflictSet.isConflictName(it) }.flatMapTo(HashSet()) { id(local.read(it))?.uids.orEmpty() }
        }.getOrDefault(emptySet())
        val both = here.uids.filter { it in there.uids }
        val extra = here.uids - there.uids
        // joined before this was asked: two rooms' rows here mean that two rooms were put together, also where the storage has both by now
        if (both.isEmpty() || extra.isNotEmpty() || !hosting && (here.uids + beside).size > 1)
            throw OtherRoomException(mixed(name, here.names.filterKeys { it !in there.uids }.values.firstOrNull() ?: here.names.values.firstOrNull { !same(it, name) }.orEmpty()) + AFTER)
        return Known(both.first(), there.uids - both.first())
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
