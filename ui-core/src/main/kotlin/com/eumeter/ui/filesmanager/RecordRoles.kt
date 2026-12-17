package com.eumeter.ui.filesmanager

import com.eumeter.ui.files.core.EumeterAsks
import com.eumeter.ui.files.core.RecordParts
import com.eumeter.ui.files.core.RecordRefs

/**
 * WHAT A LISTED THING IS TO EUMETER (docs/EUFILES_RECORD_OPS.md) — for the
 * file manager's actions: which files eufiles may rename, move and delete as
 * files, which it asks eumeter about, and which note "Edit in eumeter" opens.
 *
 * Two ways in: browsing eumeter's folder as files ("fs" places under the
 * host's [FilesHost.recordPath]), and eumeter's own view of its cabinets and
 * rooms ("eumeter:<room>" / "note:<room>" places, [Virtual]).
 */
internal data class RecordRole(
    /** Where it is in eumeter's folder; null in eumeter's own view (there everything is eumeter's). */
    val where: RecordParts.Where? = null,
    val note: RecordRefs.NoteRef? = null,
    val cabinet: RecordRefs.CabinetRef? = null,
    /** A room: its uid and name. */
    val roomUid: String? = null,
    val roomName: String? = null,
    /** For the person's file filed in a cabinet folder: that cabinet's name. */
    val cabinetName: String? = null,
    /** eumeter has deleted it already: a deleted room's folder, a deleted note's copy. Nothing to ask. */
    val gone: Boolean = false,
) {
    /** What to ask eumeter to delete it, or null when there is nothing to ask. */
    val ask: Pair<String, Map<String, String>>? get() = when {
        note != null -> EumeterAsks.DELETE_NOTE to mapOf(EumeterAsks.ARG_NOTE to note.uid, EumeterAsks.ARG_ROOM to note.roomUid.orEmpty(), EumeterAsks.ARG_NAME to note.name)
        cabinet != null -> EumeterAsks.DELETE_CABINET to mapOf(EumeterAsks.ARG_CABINET to cabinet.uid, EumeterAsks.ARG_ROOM to cabinet.roomUid.orEmpty(), EumeterAsks.ARG_NAME to cabinet.name)
        roomUid != null -> EumeterAsks.DELETE_ROOM to mapOf(EumeterAsks.ARG_ROOM to roomUid, EumeterAsks.ARG_NAME to roomName.orEmpty())
        else -> null
    }
}

internal object RecordRoles {

    /** [loc]'s path inside eumeter's folder ("" = the folder itself), or null when it isn't in it (or isn't a path). */
    fun recordRel(recordPath: String?, loc: Loc): String? {
        if (loc.root != "fs") return null
        val rp = recordPath?.trimEnd('/')?.takeIf { it.isNotEmpty() } ?: return null
        val p = loc.path.trimEnd('/')
        return when { p == rp -> ""; p.startsWith("$rp/") -> p.removePrefix("$rp/"); else -> null }
    }

    /** Where [i] is in eumeter's folder; null when it isn't in it. Cheap: nothing is read. */
    fun whereOf(lib: FilesHost, i: Item): RecordParts.Where? = recordRel(lib.recordPath, i.loc)?.let { RecordParts.classify(it, i.isDir) }

    /** True for anything eufiles must not rename, move or delete as a file: eumeter's own view, and eumeter's parts of its folder. */
    fun eumeters(lib: FilesHost, i: Item): Boolean =
        i.loc.root.startsWith("eumeter:") || i.loc.root.startsWith("note:") || whereOf(lib, i)?.canRenameOrMove == false

    /** A folder where nothing may be made or pasted: eumeter's view, or a part of its folder that isn't the person's (cabinet folders are). */
    fun closedFolder(lib: FilesHost, loc: Loc): Boolean {
        val rel = recordRel(lib.recordPath, loc) ?: return false
        return when (RecordParts.classify(rel, true).part) {
            RecordParts.Part.FOLDER_ITSELF, RecordParts.Part.USER, RecordParts.Part.CABINETS, RecordParts.Part.HOME, RecordParts.Part.CABINET -> false
            else -> true
        }
    }

    /** Does [loc] call for eumeter's roles at all (worth asking eumeter what it offers)? */
    fun inRecord(lib: FilesHost, loc: Loc): Boolean =
        loc.root.startsWith("eumeter:") || recordRel(lib.recordPath, loc) != null

    /** The roles of a listing of [loc], by item key (root|path). Reads the record: call off the main thread. */
    fun of(lib: FilesHost, loc: Loc, items: List<Item>): Map<String, RecordRole> {
        val access = lib.recordAccess ?: return emptyMap()
        val scopes = Virtual.scopes(lib)
        fun key(i: Item) = i.loc.root + "|" + i.loc.path
        // eumeter's own view: cabinets are cabinets, notes are notes
        if (loc.root.startsWith("eumeter:")) {
            val scopeKey = loc.root.removePrefix("eumeter:")
            val roomUid = RecordRefs.roomUid(access, scopeKey)
            val out = HashMap<String, RecordRole>()
            // (Home is no cabinet: nothing to remove or rename there)
            items.filter { it.isDir && it.loc.root == loc.root && !com.eumeter.ui.files.core.RecordView.isHome(it.loc.path) }.forEach { d ->
                out[key(d)] = RecordRole(cabinet = RecordRefs.CabinetRef(d.loc.path, d.name, scopeKey, roomUid))
            }
            items.filter { it.loc.root.startsWith("note:") }.groupBy { it.loc.path.substringBeforeLast('/') }.forEach { (dir, notes) ->
                val refs = RecordRefs.notesIn(access, scopes, dir, notes.map { it.name })
                notes.forEach { n -> refs[n.name]?.let { out[key(n)] = RecordRole(note = it) } }
            }
            return out
        }
        val rel = recordRel(lib.recordPath, loc) ?: return emptyMap()
        val out = HashMap<String, RecordRole>()
        val noteRefs by lazy { RecordRefs.notesIn(access, scopes, rel, items.filter { !it.isDir }.map { it.name }) }
        for (i in items) {
            val r = if (rel.isEmpty()) i.name else "$rel/${i.name}"
            val w = RecordParts.classify(r, i.isDir)
            out[key(i)] = when (w.part) {
                RecordParts.Part.NOTE_COPY -> RecordRole(w, note = noteRefs[i.name],
                    gone = noteRefs[i.name] == null && RecordRefs.isGoneCopy(access, RecordRefs.scopeOf(r).first, i.name))
                RecordParts.Part.CABINET -> RecordRole(w, cabinet = RecordRefs.cabinetAt(access, scopes, r))
                RecordParts.Part.ROOM -> roomRole(access, w, r, i.name)
                RecordParts.Part.CABINET_FILE -> RecordRole(w, cabinetName = RecordRefs.cabinetOfFile(scopes, r))
                else -> RecordRole(w)
            }
        }
        return out
    }

    /** A room's folder ([rel]). A DELETED room's still holds its own live-looking row: only the main record says it is deleted. */
    private fun roomRole(access: com.eumeter.ui.files.core.RecordAccess, w: RecordParts.Where, rel: String, name: String): RecordRole =
        if (rel in com.eumeter.ui.files.core.RecordMap.deadRoomFolders(access)) RecordRole(w, roomName = name, gone = true)
        else RecordRole(w, roomUid = RecordRefs.roomUid(access, name), roomName = name)

    /**
     * A listing of eumeter's folder without what eumeter has deleted (Jim, 2026-12-17: "if its gone it shouldnt show, dont
     * show dead stuff"): a deleted room's folder (kept for eumeter's Deleted rooms), the copy of a note that is gone, a gone
     * cabinet's folder of such copies (the phone clears those away when it next writes). They are still on the disk, so
     * "Show hidden files" shows them. Off the main thread.
     */
    fun withoutGone(lib: FilesHost, loc: Loc, items: List<Item>): List<Item> {
        val rel = recordRel(lib.recordPath, loc) ?: return items
        val access = lib.recordAccess ?: return items
        val dead by lazy { com.eumeter.ui.files.core.RecordMap.deadRoomFolders(access) }
        val scopes by lazy { Virtual.scopes(lib) }
        return items.filterNot { i ->
            val r = if (rel.isEmpty()) i.name else "$rel/${i.name}"
            // (a room in a room sits at rooms/A/rooms/B)
            if (i.isDir && r.startsWith("rooms/") && r in dead) return@filterNot true
            runCatching { when (RecordParts.classify(r, i.isDir).part) {
                RecordParts.Part.NOTE_COPY -> RecordRefs.isGoneCopy(access, RecordRefs.scopeOf(r).first, i.name)
                RecordParts.Part.CABINET -> RecordRefs.isGoneCabinet(access, scopes, r)
                else -> false
            } }.getOrDefault(false)
        }
    }

    /** The role of the folder [loc] itself — a room's or a cabinet's — for its own menu. Off the main thread. */
    fun ofFolder(lib: FilesHost, loc: Loc): RecordRole? {
        val access = lib.recordAccess ?: return null
        if (loc.root.startsWith("eumeter:")) {
            val scopeKey = loc.root.removePrefix("eumeter:")
            val roomUid = RecordRefs.roomUid(access, scopeKey)
            if (loc.path.isEmpty()) return if (scopeKey.isEmpty() || roomUid == null) null else RecordRole(roomUid = roomUid, roomName = scopeKey)
            if (com.eumeter.ui.files.core.RecordView.isHome(loc.path)) return null
            val name = Virtual.scopes(lib).firstOrNull { it.key == scopeKey }?.byUid(loc.path)?.name ?: return null
            return RecordRole(cabinet = RecordRefs.CabinetRef(loc.path, name, scopeKey, roomUid))
        }
        val rel = recordRel(lib.recordPath, loc) ?: return null
        val w = RecordParts.classify(rel, true)
        return when (w.part) {
            RecordParts.Part.ROOM -> roomRole(access, w, rel, w.room.orEmpty())
            RecordParts.Part.CABINET -> RecordRole(w, cabinet = RecordRefs.cabinetAt(access, Virtual.scopes(lib), rel))
            else -> RecordRole(w)
        }
    }
}
