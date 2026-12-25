package com.eumeter.eusync.core

import org.json.JSONObject

/**
 * [inner] without everything under `<prefix>/`: what eusafe keeps for single shared rooms (`with/`) is no part
 * of what the person's own record carries.
 */
class HidingTree(private val inner: LocalTree, prefix: String) : LocalTree {
    private val dir = prefix.trim('/') + "/"
    private fun shown(p: String) = !p.startsWith(dir)
    override fun files(): Set<String> = inner.files().filterTo(HashSet(), ::shown)
    override fun listedFiles(): Set<String>? = inner.listedFiles()?.filterTo(HashSet(), ::shown)
    override fun read(relpath: String): ByteArray? = if (shown(relpath)) inner.read(relpath) else null
    override fun md5(relpath: String): String? = if (shown(relpath)) inner.md5(relpath) else null
    override fun write(relpath: String, bytes: ByteArray) { if (shown(relpath)) inner.write(relpath, bytes) }
    override fun delete(relpath: String) { if (shown(relpath)) inner.delete(relpath) }
    override fun siblingNames(relpath: String): Set<String> = if (shown(relpath)) inner.siblingNames(relpath) else emptySet()
    override fun stat(relpath: String): String? = if (shown(relpath)) inner.stat(relpath) else null
    override fun statAll(): Map<String, String>? = inner.statAll()?.filterKeys(::shown)
}

/** Only what is under `<prefix>/` of [inner] and that [keep] takes, seen from inside that folder. */
class InsideTree(private val inner: LocalTree, prefix: String, private val keep: (String) -> Boolean = { true }) : LocalTree {
    private val dir = prefix.trim('/') + "/"
    private fun inside(p: String): String? = p.takeIf { it.startsWith(dir) }?.substring(dir.length)?.takeIf { it.isNotEmpty() && keep(it) }
    override fun files(): Set<String> = inner.files().mapNotNullTo(HashSet(), ::inside)
    override fun listedFiles(): Set<String>? = inner.listedFiles()?.mapNotNullTo(HashSet(), ::inside)
    override fun read(relpath: String): ByteArray? = if (keep(relpath)) inner.read(dir + relpath) else null
    override fun md5(relpath: String): String? = if (keep(relpath)) inner.md5(dir + relpath) else null
    override fun write(relpath: String, bytes: ByteArray) { if (keep(relpath)) inner.write(dir + relpath, bytes) }
    override fun delete(relpath: String) { if (keep(relpath)) inner.delete(dir + relpath) }
    override fun siblingNames(relpath: String): Set<String> = inner.siblingNames(dir + relpath)
    override fun stat(relpath: String): String? = if (keep(relpath)) inner.stat(dir + relpath) else null
    override fun statAll(): Map<String, String>? {
        val all = inner.statAll() ?: return null
        val out = HashMap<String, String>()
        for ((p, s) in all) inside(p)?.let { out[it] = s }
        return out
    }
}

/**
 * WHAT EUSAFE SHARES BETWEEN TWO PEOPLE, CARRIED THROUGH A ROOM THEY SHARE (docs/EUSAFE.md §14.11,
 * docs/EUSAFE_FORMAT.md §21). eusync already carries a shared room between the people in it. Beside that room's
 * own files, at `eusuite/eulock/` IN THAT ROOM'S STORAGE, it carries the sealed collections each person's eusafe
 * put in its carry folder for this room: `with/<tag>/<collection id>/<device>.eushare`.
 *
 * eusync opens none of it and holds no key: the lines are sealed for the collection's members by eusafe, which
 * has no internet. It is the family's carry mode (nothing deleted for being absent; two copies of a line file
 * joined line by line), with agreements of its own, so it never makes a room or a record walk again.
 *
 * eusync also tells eusafe which rooms there are, the only way it can without eusafe asking anything: a small
 * file `with/<tag>/room.json` ({"name": …}) in eusafe's own carry folder, which never leaves the device.
 *
 * BOUNDED (2026-12-15, docs/EUSAFE.md §14.12, finding 8d). Whoever can write to the room's storage (everyone in
 * the room) can put files there, and until then all of them were brought onto every other person's device, however
 * many and however large. What a room brings IN is now bounded per pass ([Bounded]): [MAX_COLLECTIONS] collections
 * a room, [MAX_FILES] files a collection, [MAX_FILE] bytes a file and [MAX_TOTAL] bytes of new files a collection.
 * What is past that is left where it is, never deleted, and said in words ([run]'s `onRefused`). A file this
 * device already has is never left out (leaving it out would make the mirror send it again as new).
 *
 * AND NOTHING BUT THAT (2026-12-25, docs/EUSYNC_SPEC.md §17). The pass looked at all of `eusuite/`, so a member could
 * put files of any number and size under `eusuite/<anything>/`, or in a folder inside a collection: every other member
 * fetched them whole, kept them in eusync's own folder, and that folder being one for all rooms, sent them on into
 * every other room they were in. Now the pass is `eusuite/eulock/<collection>/<file>.eushare` and a room holds at most
 * [MAX_ROOM] bytes of it here; whatever else is there is not listed further, not fetched and not kept.
 */
object PeoplePass {
    /** eusafe's carry name (the app was eulock when its files were first carried). */
    const val APP = "eulock"
    const val WITH = "with"
    const val ROOM_FILE = "room.json"

    /** A room's folder name in eusafe's carry folder: the same on every device and for every person in the room, and says nothing of where the room is. */
    fun tag(roomKey: String): String = java.security.MessageDigest.getInstance("SHA-256").digest(("eusafe-room v1\u0000$roomKey").toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }.take(24)

    private val COLLECTION = Regex("[0-9a-f]{32}")
    private val COLLECTION_FILE = Regex("[0-9a-f]{32}/[^/]+")
    /** A file of a collection: a device's sealed lines (eusafe-core Sharing.EXT), one or in numbered parts. */
    private fun shared(name: String) = ".eushare" in name && com.eumeter.common.CarryNames.carried(name)

    /** eusafe's carry folder without what belongs to single rooms: what the person's own record carries. */
    fun own(eusafe: LocalTree): LocalTree = HidingTree(eusafe, WITH)

    /** Tell eusafe this room exists (its name only). Written only when it is not there or the name changed. */
    fun announce(eusafe: LocalTree, roomKey: String, name: String) {
        val path = "$WITH/${tag(roomKey)}/$ROOM_FILE"
        val had = runCatching { eusafe.read(path)?.let { JSONObject(String(it, Charsets.UTF_8)).optString("name") } }.getOrNull()
        if (had != name) eusafe.write(path, JSONObject().put("name", name).toString().toByteArray(Charsets.UTF_8))
    }

    /**
     * One room's pass. [eusafe]: eusafe's whole carry folder on this device; [elsewhere]: eusync's own folder for
     * what rooms bring. Nothing is kept there any more (this pass runs only while eusafe is here): what an older eusync
     * let a room put into it is removed. [state]: this room's people agreements.
     */
    fun run(
        eusafe: LocalTree, roomKey: String, elsewhere: LocalTree, endpoint: Endpoint, state: MutableMap<String, FileState>,
        onProgress: (String) -> Unit = {}, onCheckpoint: (Map<String, FileState>) -> Unit = {},
        /** In words, what of the room's storage was not brought in this pass and why ([Bounded]). */
        onRefused: (String) -> Unit = {},
    ): SuitePass.Outcome {
        val part = InsideTree(eusafe, "$WITH/${tag(roomKey)}") { COLLECTION_FILE.matches(it) && shared(it.substringAfter('/')) }
        for (f in elsewhere.files()) elsewhere.delete(f)
        val dir = "${MirrorSync.SUITE_DIR}/$APP/"
        state.keys.removeAll { it.startsWith("${MirrorSync.SUITE_DIR}/") && !it.startsWith(dir) }
        val bounded = Bounded(endpoint, { part.stat(it)?.substringBefore(':')?.toLongOrNull() }, onRefused)
        // (each room its own part of the folder, so nothing of one room can ever be another's to send)
        return SuitePass(SuiteTree(mapOf(APP to part as LocalTree), InsideTree(elsewhere, tag(roomKey))), bounded, onProgress, onCheckpoint, scope = dir.trimEnd('/')).run(state)
    }

    /**
     * A ROOM'S PASS AS AN APP MAKES IT, the phone and the computer alike: the room is named to eusafe ([announce]),
     * then carried ([run]). A failure of its own is the outcome's error, never thrown; a Stop is passed on.
     */
    fun carry(
        eusafe: LocalTree, roomKey: String, name: String, elsewhere: LocalTree, endpoint: () -> Endpoint, state: MutableMap<String, FileState>,
        onProgress: (String) -> Unit = {}, onCheckpoint: (Map<String, FileState>) -> Unit = {}, onRefused: (String) -> Unit = {},
    ): SuitePass.Outcome = try {
        announce(eusafe, roomKey, name)
        run(eusafe, roomKey, elsewhere, endpoint(), state, onProgress, onCheckpoint, onRefused)
    } catch (e: SyncInterruptedException) {
        throw e
    } catch (e: Exception) {
        SuitePass.Outcome(null, 0, e)
    }

    /**
     * THE CHEAP LOOK'S QUESTION (docs/EUSYNC_SPEC.md §11, 2026-12-22): is something of this room's shared
     * collections on this device that has not been sent? [stats]: eusafe's whole carry folder by size and time
     * ([LocalTree.statAll]), null when eusafe could not say. Asked of this device alone, no network, and no file is
     * opened: a collection file with no agreement, or whose size or time is not the agreed one, waits. An eusafe
     * that did not answer counts as waiting: the pass then runs and says so itself. What the pass brought is agreed
     * as it is written, so it does not count.
     */
    fun waiting(
        stats: Map<String, String>?, roomKey: String, state: Map<String, FileState>, now: Long = System.currentTimeMillis(),
        /** The hash ([LocalTree.md5]) of a file of eusafe's carry folder by the path [stats] names it by: asked only where a size and time are the agreed ones but cannot be believed yet ([StatTrust]); null counts as waiting. */
        md5: (String) -> String? = { null },
    ): Boolean {
        if (stats == null) return true
        val dir = "$WITH/${tag(roomKey)}/"
        return stats.any { (p, stat) ->
            val inside = p.takeIf { it.startsWith(dir) }?.substring(dir.length) ?: return@any false
            COLLECTION_FILE.matches(inside) && !StatTrust.unchanged(state["${MirrorSync.SUITE_DIR}/$APP/$inside"], stat, now, p) { md5(p) }
        }
    }

    const val MAX_COLLECTIONS = 256
    const val MAX_FILES = 256
    const val MAX_FILE = 8L * 1024 * 1024
    const val MAX_TOTAL = 32L * 1024 * 1024
    /** Bytes one room may keep on this device in all, what is here and what is new. */
    const val MAX_ROOM = 256L * 1024 * 1024

    /**
     * The room's storage as the people pass may see it. The folders are known by where they are: the room's root,
     * `eusuite`, `eusuite/eulock`, then one folder per collection. Collections and files are taken in the order
     * of their names, so every device leaves out the same ones. [has]: how long `<collection>/<file>` is on this
     * device; null: not here. Anything the pattern does not name is not in the listing: neither walked nor fetched.
     */
    private class Bounded(private val inner: Endpoint, private val has: (String) -> Long?, private val refused: (String) -> Unit) : Endpoint by inner {
        private val depth = HashMap<String, Int>().apply { put(inner.rootRef, 0) }
        private val collection = HashMap<String, String>()
        private val ours = HashSet<String>()
        private var room = 0L

        override fun list(dirRef: String): List<Endpoint.Entry> {
            val all = inner.list(dirRef)
            when (depth[dirRef]) {
                0 -> return all.filter { it.isDir && it.name == MirrorSync.SUITE_DIR }.onEach { depth[it.ref] = 1 }
                1 -> return all.filter { it.isDir && it.name == APP }.onEach { depth[it.ref] = 2 }
                2 -> {
                    val dirs = all.filter { it.isDir && COLLECTION.matches(it.name) }.sortedBy { it.name }
                    val keep = dirs.take(MAX_COLLECTIONS)
                    if (dirs.size > keep.size) refused("${dirs.size - keep.size} shared collections in this room were left where they are: a room carries at most $MAX_COLLECTIONS for eusafe")
                    keep.forEach { depth[it.ref] = 3; collection[it.ref] = it.name }
                    return keep
                }
                3 -> {
                    val c = collection[dirRef].orEmpty()
                    val out = ArrayList<Endpoint.Entry>()
                    var kept = 0; var fresh = 0L; var left = 0
                    for (e in all.sortedBy { it.name }) {
                        if (e.isDir || !shared(e.name)) continue
                        val had = has("$c/${e.name}"); val here = had != null
                        val size = e.size
                        if (here || (kept < MAX_FILES && (size == null || (size <= MAX_FILE && fresh + size <= MAX_TOTAL && room + size <= MAX_ROOM)))) {
                            out += e; kept++; ours += e.ref; room += size ?: had ?: 0
                            if (!here) fresh += size ?: 0
                        } else left++
                    }
                    if (left > 0) refused("$left ${if (left == 1) "file" else "files"} of a shared collection in this room ${if (left == 1) "was" else "were"} not brought in: too many or too large " +
                        "(at most $MAX_FILES files a collection, ${MAX_FILE shr 20} MB a file, ${MAX_TOTAL shr 20} MB of new files a pass, ${MAX_ROOM shr 20} MB a room). Nothing was deleted.")
                    return out
                }
            }
            // a folder that is not one of these is not this pass's (it was not in the listing above it)
            return emptyList()
        }

        /** Where the listing gave no size, or the file grew since: one that turns out too large stops this room's pass, in words, before it is written anywhere. */
        override fun download(ref: String): ByteArray {
            val bytes = inner.download(ref)
            if (ref in ours && bytes.size > MAX_FILE)
                throw java.io.IOException("a file of a shared collection is larger than eusync carries for eusafe (${bytes.size shr 20} MB; at most ${MAX_FILE shr 20} MB)")
            return bytes
        }
    }

    /** The people pass's agreements key beside a room's own: never the room's. */
    fun stateKey(roomKey: String): String = "$roomKey#people"
}
