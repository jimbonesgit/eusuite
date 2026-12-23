package com.eumeter.eusync.core

import com.eumeter.app.domain.sync.Journal
import org.json.JSONObject

/**
 * FIXED-FILE ROOMS — how a room is shared through Google Drive without
 * asking anyone for their whole Drive.
 *
 * eusync holds `drive.file`: a device can read files its own user created
 * with the app or picked in Google's chooser, and nothing else — picking a
 * FOLDER does not cover the files another person's device put inside it
 * (proved 2026-09-13, ShareTest.kt). What a pick does give, permanently, is
 * that ONE file: readable after every in-place rewrite, writable by the
 * picker, listed in its folder, and — because the host created it — always
 * visible to the host.
 *
 * So a shared room on Drive is a folder in which EVERY file is made by the
 * host's app before anyone joins, and no device ever creates a file there
 * afterwards:
 *
 *   data.json            the room's record (host-created; everyone rewrites it in place)
 *   revoked.json         who has been stood down (host-created; may be empty)
 *   journal/<host>.jsonl the host's own journal
 *   journal/slot-N.jsonl empty journals, one per future writer
 *
 * A joiner picks all of those once. Their own journal — which eumeter
 * writes locally as journal/<their-writer-id>.jsonl — is carried inside a
 * SLOT: the first free one is claimed by writing the journal's header line
 * into it. [FixedRoomEndpoint] does the renaming in both directions, so
 * the sync engine and both eumeters see plain journal/<writer>.jsonl files
 * and never learn a slot exists. Journals never roll into new files (both
 * apps archive elsewhere and keep the live path), so a slot stays a slot.
 *
 * What does not travel in a Drive room: projections (standing-note
 * markdown, cabinet renderings — every device regenerates them from rows)
 * and per-capture files such as recordings. Rows are the record; the
 * joiner's local tree is filtered to the fixed set so nothing new is ever
 * pushed into the host's folder ([FixedRoomLocalTree]).
 */
object FixedRoom {
    const val SLOTS = 6
    private val SLOT_RE = Regex("slot-(\\d+)\\.jsonl")
    /** md5 of no bytes — what Drive reports for an empty file. */
    const val EMPTY_MD5 = "d41d8cd98f00b204e9800998ecf8427e"

    fun slotName(i: Int) = "slot-$i.jsonl"
    fun isSlotName(name: String) = SLOT_RE.matches(name)
    fun slotNumber(name: String): Int = SLOT_RE.matchEntire(name)?.groupValues?.get(1)?.toIntOrNull() ?: 0

    /** The writer a journal belongs to, from its header line — null when the
     *  bytes are empty or not a journal. */
    fun writerOf(bytes: ByteArray): String? {
        if (bytes.isEmpty()) return null
        val nl = bytes.indexOf('\n'.code.toByte()).let { if (it < 0) bytes.size else it }
        val first = String(bytes, 0, minOf(nl, 512), Charsets.UTF_8).trim()
        val o = runCatching { JSONObject(first) }.getOrNull() ?: return null
        if (o.optString("kind") != Journal.KIND) return null
        return o.optString("writerId").takeIf { it.isNotBlank() }
    }

    /** Is [path] one of the files a Drive room carries between devices? */
    fun isFixedPath(path: String): Boolean =
        path == "data.json" || path == Revocations.FILE_NAME ||
            (path.startsWith(Journal.DIR_NAME + "/") && path.endsWith(".jsonl") &&
                path.indexOf('/') == path.lastIndexOf('/'))

    /**
     * HOST: make sure the room folder carries every file a joiner will ever
     * need — the journal folder, revoked.json, and [SLOTS] empty slots. Safe
     * to run again; only what is missing is made. Returns what was created.
     */
    fun prepare(endpoint: Endpoint, roomRef: String, slots: Int = SLOTS): List<String> {
        val made = mutableListOf<String>()
        val top = endpoint.list(roomRef)
        if (top.none { !it.isDir && it.name == Revocations.FILE_NAME }) {
            endpoint.uploadNew(roomRef, Revocations.FILE_NAME, ByteArray(0))
            made += Revocations.FILE_NAME
        }
        val journal = top.firstOrNull { it.isDir && it.name == Journal.DIR_NAME }?.ref
            ?: endpoint.createDir(roomRef, Journal.DIR_NAME).also { made += Journal.DIR_NAME + "/" }
        val have = endpoint.list(journal).map { it.name }.toSet()
        for (i in 1..slots) {
            val n = slotName(i)
            if (n !in have) { endpoint.uploadNew(journal, n, ByteArray(0)); made += "${Journal.DIR_NAME}/$n" }
        }
        return made
    }

    /** More slots when a room fills up. Joiners must pick the new ones. */
    fun addSlots(endpoint: Endpoint, roomRef: String, count: Int): List<String> {
        val journal = endpoint.list(roomRef).firstOrNull { it.isDir && it.name == Journal.DIR_NAME }?.ref
            ?: endpoint.createDir(roomRef, Journal.DIR_NAME)
        val have = endpoint.list(journal).map { it.name }.toSet()
        var next = (have.map { slotNumber(it) }.maxOrNull() ?: 0) + 1
        val made = mutableListOf<String>()
        repeat(count) {
            val n = slotName(next++)
            endpoint.uploadNew(journal, n, ByteArray(0)); made += n
        }
        return made
    }

    /**
     * JOINER: what this device cannot yet see of the room, after a pick —
     * in the joiner's words. Empty = the pick is complete. Read through
     * the RAW endpoint (no slot renaming), because it asks about slots.
     */
    fun missing(endpoint: Endpoint, roomRef: String): List<String> {
        val out = mutableListOf<String>()
        val top = runCatching { endpoint.list(roomRef) }.getOrElse { return listOf("the room folder itself") }
        if (top.none { !it.isDir && it.name == "data.json" }) out += "data.json"
        if (top.none { !it.isDir && it.name == Revocations.FILE_NAME }) out += Revocations.FILE_NAME
        val journal = top.firstOrNull { it.isDir && it.name == Journal.DIR_NAME }
        if (journal == null) {
            out += "the “journal” folder (select the folder itself, don't open it)"
            out += "every file inside “journal”"
            return out
        }
        val kids = runCatching { endpoint.list(journal.ref) }.getOrDefault(emptyList())
        val slots = kids.filter { !it.isDir && isSlotName(it.name) }
        if (slots.isEmpty()) out += "the slot files inside “journal” (open it and select every file)"
        return out
    }

    /** A free slot is one with no bytes — its sig says so, or a download does. */
    internal fun isFree(inner: Endpoint, e: Endpoint.Entry): Boolean =
        e.sig == EMPTY_MD5 || (e.sig == null && runCatching { inner.download(e.ref).isEmpty() }.getOrDefault(false))
}

/**
 * The renaming layer: journal slots appear as journal/<writer>.jsonl, free
 * slots do not appear at all, and creating journal/<me>.jsonl claims one.
 *
 * [roomRefs] are the folders that are fixed-file rooms: the joined room's
 * own root, or — on the host's main-record endpoint — every room shared in
 * place under it. Their "journal" children are discovered as they are
 * listed, so the mapping costs nothing outside those folders.
 */
class FixedRoomEndpoint(
    private val inner: Endpoint,
    private val roomRefs: Set<String>,
    /** This device's writer id — the journal it may claim a slot for. */
    private val me: String?,
) : Endpoint {
    override val rootRef: String get() = inner.rootRef
    private val journalDirs = HashSet<String>()
    /** slot ref → writer, learned once per run; a slot's writer never changes. */
    private val slotWriters = HashMap<String, String>()

    fun isJournalDir(ref: String) = ref in journalDirs

    override fun list(dirRef: String): List<Endpoint.Entry> {
        val raw = inner.list(dirRef)
        if (dirRef in roomRefs) {
            raw.firstOrNull { it.isDir && it.name == Journal.DIR_NAME }?.let { journalDirs += it.ref }
        }
        if (dirRef !in journalDirs) return raw
        return raw.mapNotNull { e ->
            if (e.isDir || !FixedRoom.isSlotName(e.name)) return@mapNotNull e
            val w = slotWriters[e.ref]
                ?: if (FixedRoom.isFree(inner, e)) null
                else FixedRoom.writerOf(inner.download(e.ref))?.also { slotWriters[e.ref] = it }
            // A free slot is not a file anyone should see; an unreadable one
            // neither — the next run looks again.
            w?.let { Endpoint.Entry(e.ref, Journal.fileNameFor(it), false, e.sig) }
        }
    }

    override fun download(ref: String): ByteArray = inner.download(ref)

    override fun uploadNew(dirRef: String, name: String, bytes: ByteArray): Pair<String, String?> {
        if (dirRef in journalDirs && me != null && name == Journal.fileNameFor(me)) return claim(dirRef, bytes)
        if (dirRef in journalDirs && name.endsWith(".jsonl")) {
            // Someone else's journal being CREATED here would mean a device
            // pushing a journal it only received — never right in a shared
            // room, and under drive.file it would be invisible to everyone
            // else. Refuse loudly rather than litter the folder.
            throw IllegalStateException("only this device's own journal is written into a shared room ($name)")
        }
        return inner.uploadNew(dirRef, name, bytes)
    }

    /** Take the lowest free slot: write, then read back the header to be
     *  sure the write is ours (two joiners claiming at once is unlikely
     *  and, checked this way, harmless — the loser takes the next slot). */
    private fun claim(journalDir: String, bytes: ByteArray): Pair<String, String?> {
        val free = inner.list(journalDir)
            .filter { !it.isDir && FixedRoom.isSlotName(it.name) && FixedRoom.isFree(inner, it) }
            .sortedBy { FixedRoom.slotNumber(it.name) }
        for (slot in free) {
            val sig = inner.uploadUpdate(slot.ref, bytes)
            val back = runCatching { FixedRoom.writerOf(inner.download(slot.ref)) }.getOrNull()
            if (back == me) {
                slotWriters[slot.ref] = me!!
                return slot.ref to sig
            }
        }
        throw IllegalStateException(
            "This room has no free journal slot for a new device: the host adds more from the room's page in eusync.",
        )
    }

    override fun uploadUpdate(ref: String, bytes: ByteArray): String? = inner.uploadUpdate(ref, bytes)
    override fun createDir(parentRef: String, name: String): String = inner.createDir(parentRef, name)
    override fun delete(ref: String) {
        // A slot is never deleted — it is the room's, not the writer's.
        // Freeing one would be an in-place empty write, which nothing needs yet.
        if (ref in slotWriters) return
        inner.delete(ref)
    }
}

/** A joiner's view of its mirror: only the files a Drive room carries.
 *  Everything else eumeter writes there (projections, recordings) stays
 *  local — it would be invisible to the host anyway. */
class FixedRoomLocalTree(private val inner: LocalTree) : LocalTree {
    override fun files(): Set<String> = inner.files().filterTo(LinkedHashSet()) { FixedRoom.isFixedPath(it) }
    override fun listedFiles(): Set<String>? = inner.listedFiles()?.filterTo(LinkedHashSet()) { FixedRoom.isFixedPath(it) }
    override fun rootGone(): Boolean = inner.rootGone()
    override fun read(relpath: String): ByteArray? = inner.read(relpath)
    override fun md5(relpath: String): String? = inner.md5(relpath)
    override fun write(relpath: String, bytes: ByteArray) = inner.write(relpath, bytes)
    override fun delete(relpath: String) = inner.delete(relpath)
    override fun siblingNames(relpath: String): Set<String> = inner.siblingNames(relpath)
    override fun stat(relpath: String): String? = inner.stat(relpath)
    override fun statAll(): Map<String, String>? = inner.statAll()?.filterKeys { FixedRoom.isFixedPath(it) }
    override fun listDir(relpath: String): List<Pair<String, Boolean>>? =
        inner.listDir(relpath)?.filter { (n, d) ->
            when (relpath) {
                "" -> (d && n == Journal.DIR_NAME) || (!d && (n == "data.json" || n == Revocations.FILE_NAME))
                Journal.DIR_NAME -> !d && n.endsWith(".jsonl")
                else -> false
            }
        }
}
