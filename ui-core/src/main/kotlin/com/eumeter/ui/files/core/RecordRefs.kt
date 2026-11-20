package com.eumeter.ui.files.core

import org.json.JSONArray

/**
 * FROM A FILE IN EUMETER'S FOLDER TO THE THING IN EUMETER'S RECORD — the uid
 * eumeter knows it by, so "Edit in eumeter" opens the right note and "Delete
 * in eumeter" names the right room (docs/EUFILES_RECORD_OPS.md).
 *
 * Read-only and streamed like [RecordView]: the record's small tables
 * (`metrics` rows' names and filing, the `rooms` row) are pulled out of
 * data.json without loading it, and kept until data.json changes.
 *
 * A note's readable copy is named by eumeter's projection rule
 * (BackupUseCase.projectionFilename): the note's name, sanitised, ".md"; or,
 * when an earlier note in the same folder took that name, "<name>-<uid8>.md".
 * The file carries no uid, so the match is by that rule — and when it is
 * ambiguous (two notes could own the name) there is NO answer: a delete must
 * never be aimed at a guess.
 */
object RecordRefs {

    /** A standing note (or to-do) as eufiles needs it. */
    data class NoteRow(val uid: String, val name: String, val drawerUid: String?, val todo: Boolean)

    /** The note a readable copy belongs to. [room]: the room folder ("" = main record); [roomUid] when in a room. */
    data class NoteRef(val uid: String, val name: String, val room: String, val roomUid: String?)

    /** The cabinet (or drawer) a folder under cabinets/ shows. */
    data class CabinetRef(val uid: String, val name: String, val room: String, val roomUid: String?)

    /** The scope ("" or a room folder) and the path inside it for [rel]. */
    fun scopeOf(rel: String): Pair<String, String> {
        val r = rel.trim('/')
        if (!r.startsWith("rooms/")) return "" to r
        val rest = r.removePrefix("rooms/")
        return rest.substringBefore('/') to rest.substringAfter('/', "")
    }

    fun dataPath(scope: String) = if (scope.isEmpty()) "data.json" else "rooms/$scope/data.json"

    // ── the small tables, cached per data.json stamp ──
    private class Cached<T>(val stamp: String, val value: T)
    private val notesCache = HashMap<String, Cached<List<NoteRow>>>()
    private val roomCache = HashMap<String, Cached<String?>>()

    private fun stampOf(access: RecordAccess, scope: String): String {
        val dir = if (scope.isEmpty()) "" else "rooms/$scope"
        return access.list(dir).orEmpty().firstOrNull { it.name == "data.json" }?.let { "${it.size}:${it.modified}" } ?: "-"
    }

    /** The scope's live standing notes and to-dos (not archived, not deleted). */
    fun notes(access: RecordAccess, scope: String): List<NoteRow> {
        val stamp = stampOf(access, scope)
        synchronized(notesCache) { notesCache[scope]?.takeIf { it.stamp == stamp }?.let { return it.value } }
        val text = access.open(dataPath(scope))?.use { JsonScan.topLevelArray(it.bufferedReader(), "metrics") }
        val rows = parseNotes(text)
        synchronized(notesCache) { notesCache[scope] = Cached(stamp, rows) }
        return rows
    }

    internal fun parseNotes(text: String?): List<NoteRow> {
        val a = text?.let { runCatching { JSONArray(it) }.getOrNull() } ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val type = o.optString("inputType")
            if (type != "NOTE" && type != "TODO") return@mapNotNull null
            if (o.optBoolean("isArchived", false)) return@mapNotNull null
            if (!o.isNull("deletedAt") && o.optLong("deletedAt", 0) > 0) return@mapNotNull null
            val uid = o.optString("uid").ifBlank { return@mapNotNull null }
            val drawer = o.optString("drawerUid").takeIf { !o.isNull("drawerUid") && it.isNotBlank() }
                ?: runCatching { org.json.JSONObject(o.optString("config")).optString("drawerUid") }.getOrNull()?.takeIf { it.isNotBlank() }
            NoteRow(uid, o.optString("name"), drawer, type == "TODO")
        }
    }

    /** The room's uid, from its own data.json's `rooms` row; null for the main record or when it isn't there. */
    fun roomUid(access: RecordAccess, scope: String): String? {
        if (scope.isEmpty()) return null
        val stamp = stampOf(access, scope)
        synchronized(roomCache) { roomCache[scope]?.takeIf { it.stamp == stamp }?.let { return it.value } }
        val text = access.open(dataPath(scope))?.use { JsonScan.topLevelArray(it.bufferedReader(), "rooms") }
        val uid = parseRoomUid(text)
        synchronized(roomCache) { roomCache[scope] = Cached(stamp, uid) }
        return uid
    }

    internal fun parseRoomUid(text: String?): String? {
        val a = text?.let { runCatching { JSONArray(it) }.getOrNull() } ?: return null
        val live = (0 until a.length()).mapNotNull { a.optJSONObject(it) }
            .filter { it.isNull("deletedAt") || it.optLong("deletedAt", 0) <= 0 }
            .mapNotNull { it.optString("uid").takeIf { u -> u.isNotBlank() } }
        // a room's folder holds exactly its own row; anything else is not a room we can name
        return live.singleOrNull()
    }

    // ── matching folders and files to drawers and notes ──

    /** eumeter's sanitising of a note's name for its file (projectionFilename's base, without the fallback). */
    fun noteBase(name: String): String = name.replace(Regex("[\\\\/:*?\"<>|]"), " ").replace(Regex("\\s+"), " ").trim()

    private fun suffix(uid: String) = uid.filter { it.isLetterOrDigit() }.take(8).ifBlank { "x" }

    /**
     * The drawer a folder path under the scope's home/ (or the old
     * cabinets/) shows: the segments below the root walked down the drawer
     * tree. [Unit]-like answers: null = the root itself (home); [NOT_A_DRAWER] = a
     * folder eumeter doesn't know (the person's own, or stale).
     */
    fun drawerAt(scope: RecordScope, below: List<String>): String? {
        var parent: String? = null
        for (seg in below) {
            val kids = scope.children(parent)
            val hit = kids.filter { d ->
                val base = RecordView.segment(d.name).ifBlank { "drawer-" + suffix(d.uid) }
                seg == base || seg == "$base-${suffix(d.uid)}"
            }
            // a suffixed folder names its drawer exactly; a plain one may be claimed by two sanitised-alike siblings
            parent = (hit.firstOrNull { seg.endsWith("-" + suffix(it.uid)) } ?: hit.singleOrNull())?.uid ?: return NOT_A_DRAWER
        }
        return parent
    }

    const val NOT_A_DRAWER = "\u0000none"

    /** home/ (the disk mirrors home, 2026-11-20) or the old root cabinets/: below either, folders are drawers. */
    private fun isRoot(seg: String) = com.eumeter.common.RecordPaths.isRoot(seg)

    /**
     * The note [fileName] (in the folder of drawer [drawerUid], null = the
     * root: home) is the copy of, among [notes]; [siblings] = the file
     * names in that folder (to settle "Plan.md" when "Plan-1a2b3c4d.md"
     * is also there). Null when none, or when it can't be told for sure.
     */
    fun noteFor(fileName: String, drawerUid: String?, notes: List<NoteRow>, siblings: Set<String>): NoteRow? {
        if (!fileName.endsWith(".md", ignoreCase = true)) return null
        val stem = fileName.dropLast(3)
        val here = notes.filter { it.drawerUid == drawerUid }
        here.firstOrNull { n -> stem.equals(baseOf(n) + "-" + suffix(n.uid), ignoreCase = true) }?.let { return it }
        val plain = here.filter { n -> stem.equals(baseOf(n), ignoreCase = true) }
        if (plain.size <= 1) return plain.singleOrNull()
        // several notes sanitise to this name: the one whose suffixed copy ISN'T beside it took the plain name
        val unsuffixed = plain.filter { n -> siblings.none { it.equals(baseOf(n) + "-" + suffix(n.uid) + ".md", ignoreCase = true) } }
        return unsuffixed.singleOrNull()
    }

    private fun baseOf(n: NoteRow) = noteBase(n.name).ifBlank { "metric-" + suffix(n.uid) }

    /** The scope with this key among [scopes] (RecordView.scopes). */
    private fun scopeFor(scopes: List<RecordScope>, key: String) = scopes.firstOrNull { it.key == key }

    /**
     * The note a file at [rel] (relative to the eumeter folder) is the copy
     * of: a .md under cabinets/ or home/ (or rooms/<room>/cabinets/, rooms/<room>/home/).
     */
    fun noteAt(access: RecordAccess, scopes: List<RecordScope>, rel: String): NoteRef? {
        val (key, inner) = scopeOf(rel)
        val segs = inner.split('/').filter { it.isNotEmpty() }
        if (segs.size < 2 || !isRoot(segs[0])) return null
        val scope = scopeFor(scopes, key) ?: return null
        val drawer = drawerAt(scope, segs.subList(1, segs.size - 1))
        if (drawer == NOT_A_DRAWER) return null
        val dirRel = rel.trim('/').substringBeforeLast('/')
        val siblings = access.list(dirRel).orEmpty().filter { !it.isDir }.map { it.name }.toSet()
        val n = noteFor(segs.last(), drawer, notes(access, key), siblings) ?: return null
        return NoteRef(n.uid, n.name, key, roomUid(access, key))
    }

    /** Every note copy in one folder [dirRel] at once (a listing): file name → note. */
    fun notesIn(access: RecordAccess, scopes: List<RecordScope>, dirRel: String, fileNames: Collection<String>): Map<String, NoteRef> {
        val (key, inner) = scopeOf(dirRel)
        val segs = inner.split('/').filter { it.isNotEmpty() }
        if (segs.isEmpty() || !isRoot(segs[0])) return emptyMap()
        val scope = scopeFor(scopes, key) ?: return emptyMap()
        val drawer = drawerAt(scope, segs.drop(1))
        if (drawer == NOT_A_DRAWER) return emptyMap()
        val all = notes(access, key)
        val names = fileNames.toSet()
        val roomUid by lazy { roomUid(access, key) }
        return fileNames.mapNotNull { f -> noteFor(f, drawer, all, names)?.let { f to NoteRef(it.uid, it.name, key, roomUid) } }.toMap()
    }

    /** The cabinet a folder at [rel] under cabinets/ shows; null for the cabinets root or a folder eumeter doesn't know. */
    fun cabinetAt(access: RecordAccess, scopes: List<RecordScope>, rel: String): CabinetRef? {
        val (key, inner) = scopeOf(rel)
        val segs = inner.split('/').filter { it.isNotEmpty() }
        if (segs.size < 2 || !isRoot(segs[0])) return null
        val scope = scopeFor(scopes, key) ?: return null
        val uid = drawerAt(scope, segs.drop(1))?.takeIf { it != NOT_A_DRAWER } ?: return null
        return CabinetRef(uid, scope.byUid(uid)?.name ?: segs.last(), key, roomUid(access, key))
    }

    /** The cabinet a file at [rel] under cabinets/ is filed in (its folder's), for the delete words. */
    fun cabinetOfFile(scopes: List<RecordScope>, rel: String): String? {
        val (key, inner) = scopeOf(rel)
        val segs = inner.split('/').filter { it.isNotEmpty() }
        if (segs.size < 3 || !isRoot(segs[0])) return null
        val scope = scopeFor(scopes, key) ?: return null
        return drawerAt(scope, segs.subList(1, segs.size - 1))?.takeIf { it != NOT_A_DRAWER }?.let { scope.byUid(it)?.name }
    }
}
