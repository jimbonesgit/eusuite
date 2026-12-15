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
 */
object PeoplePass {
    /** eusafe's carry name (the app was eulock when its files were first carried). */
    const val APP = "eulock"
    const val WITH = "with"
    const val ROOM_FILE = "room.json"

    /** A room's folder name in eusafe's carry folder: the same on every device and for every person in the room, and says nothing of where the room is. */
    fun tag(roomKey: String): String = java.security.MessageDigest.getInstance("SHA-256").digest(("eusafe-room v1\u0000$roomKey").toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }.take(24)

    private val COLLECTION_FILE = Regex("[0-9a-f]{32}/[^/]+")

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
     * this room (unused while eusafe is here; a [SuiteTree] needs one). [state]: this room's people agreements.
     */
    fun run(
        eusafe: LocalTree, roomKey: String, elsewhere: LocalTree, endpoint: Endpoint, state: MutableMap<String, FileState>,
        onProgress: (String) -> Unit = {}, onCheckpoint: (Map<String, FileState>) -> Unit = {},
    ): SuitePass.Outcome {
        val part = InsideTree(eusafe, "$WITH/${tag(roomKey)}") { COLLECTION_FILE.matches(it) }
        return SuitePass(SuiteTree(mapOf(APP to part as LocalTree), elsewhere), endpoint, onProgress, onCheckpoint).run(state)
    }

    /** The people pass's agreements key beside a room's own: never the room's. */
    fun stateKey(roomKey: String): String = "$roomKey#people"
}
