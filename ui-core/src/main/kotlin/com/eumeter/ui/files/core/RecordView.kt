package com.eumeter.ui.files.core

import org.json.JSONObject
import java.io.InputStream
import java.io.Reader

/**
 * EUMETER'S CABINETS AND ROOMS, AS EUFILES SEES THEM (Jim, 2026-11-13:
 * "both cabinets and rooms should be navigable within the eufiles system").
 *
 * Read-only and cheap. The cabinet tree comes from the record's `drawers`
 * table — scanned out of data.json as a STREAM (the record is ~12 MB; it
 * is never loaded whole) — and each cabinet's notes from eumeter's own
 * readable copies under `home/` (and `rooms/<room>/home/`), laid out as
 * home is, or still at the old root `cabinets/` (eu-common RecordPaths). Those
 * copies are projections, never read back by eumeter, so eufiles only ever
 * shows them; editing a note happens in eumeter.
 */
interface RecordAccess {
    /** A file in the eumeter folder by relative path, or null. */
    fun open(rel: String): InputStream?
    /** A folder's children by relative path ("" = the eumeter folder), or null when it isn't there. */
    fun list(rel: String): List<Child>?
    data class Child(val name: String, val isDir: Boolean, val size: Long, val modified: Long)
}

/** A folder of eufiles' shown in a cabinet (DrawerEntity.folderLink). */
data class FolderLink(val deviceId: String, val folderUid: String, val name: String) {
    fun toJson(): String = JSONObject().put("deviceId", deviceId).put("folderUid", folderUid).put("name", name).toString()
    companion object {
        fun parse(s: String?): FolderLink? = runCatching {
            if (s.isNullOrBlank()) return null
            val o = JSONObject(s); FolderLink(o.getString("deviceId"), o.getString("folderUid"), o.optString("name"))
        }.getOrNull()
    }
}

/** One cabinet or drawer row. */
data class Drawer(val uid: String, val name: String, val parentUid: String?, val folderLink: FolderLink?)

/** The main record ("" ) or a room (its folder under rooms/), with its cabinets. */
class RecordScope(val key: String, val name: String, val drawers: List<Drawer>) {
    /** Relative path of this scope's readable cabinets folder. */
    val cabinetsDir: String get() = if (key.isEmpty()) "cabinets" else "rooms/$key/cabinets"
    /** Relative path of this scope's home folder: the readable copies of the notes filed at home (since 2026-11-20). */
    val homeDir: String get() = if (key.isEmpty()) "home" else "rooms/$key/home"
    fun children(parentUid: String?): List<Drawer> = drawers.filter { it.parentUid == parentUid }
    fun byUid(uid: String): Drawer? = drawers.firstOrNull { it.uid == uid }
    /** From the top cabinet down to [uid]. */
    fun chain(uid: String): List<Drawer> = generateSequence(byUid(uid)) { d -> d.parentUid?.let(::byUid) }.toList().reversed()
}

object RecordView {

    /** Every device's folder lists (eufiles writes them into the eumeter folder; eusync carries them). */
    fun inventories(access: RecordAccess): List<Inventory> =
        access.list(InventoryCodec.DIR).orEmpty().filter { it.isDir }.flatMap { dev ->
            access.list("${InventoryCodec.DIR}/${dev.name}").orEmpty().filter { !it.isDir && it.name.endsWith(".jsonl") }.mapNotNull { f ->
                runCatching { access.open("${InventoryCodec.DIR}/${dev.name}/${f.name}")?.use { InventoryCodec.decode(it.bufferedReader().readText()) } }.getOrNull()
            }
        }

    /** The main record and every room, each with its cabinet tree. */
    fun scopes(access: RecordAccess): List<RecordScope> {
        val out = ArrayList<RecordScope>()
        // the main record: its Home and its cabinets (named for the record, not "Cabinets" — Home isn't a cabinet)
        out += RecordScope("", "eumeter", drawersOf(access, "data.json"))
        // a deleted room is not one of them: its folder stays only for eumeter's Deleted rooms to restore it from
        val dead = RecordMap.deadRoomFolders(access)
        for (r in access.list("rooms").orEmpty().filter { it.isDir && "rooms/${it.name}" !in dead }) {
            out += RecordScope(r.name, r.name, drawersOf(access, "rooms/${r.name}/data.json"))
        }
        return out
    }

    private fun drawersOf(access: RecordAccess, rel: String): List<Drawer> {
        return RecordMap.table(access, rel.substringBeforeLast('/', ""), "drawers").mapNotNull { o ->
            if (!o.isNull("deletedAt") && o.optLong("deletedAt", 0) > 0) return@mapNotNull null
            val uid = o.optString("uid").ifBlank { return@mapNotNull null }
            Drawer(uid, o.optString("name"), o.optString("parentUid").takeIf { !o.isNull("parentUid") && it.isNotBlank() },
                FolderLink.parse(o.optString("folderLink").takeIf { !o.isNull("folderLink") }))
        }
    }

    /** The folder segment eumeter writes for a drawer name (CabinetPaths.segment — kept identical). */
    fun segment(name: String): String = name.replace(Regex("[\\\\/:*?\"<>|]"), " ").replace(Regex("\\s+"), " ").trim().trimEnd('.')
    private fun uidSuffix(uid: String) = uid.filter { it.isLetterOrDigit() }.take(8).ifBlank { "x" }

    /**
     * Where a drawer's readable copy is, relative to the eumeter folder, or
     * null when eumeter hasn't written one (a cabinet with no notes yet).
     * Found by looking, not by re-deriving eumeter's clash rule: the folder
     * named for it, or its uid-suffixed twin. Under home/ first (the disk
     * mirrors home, 2026-11-20), else at the old root, cabinets/.
     */
    fun projectionDir(access: RecordAccess, scope: RecordScope, uid: String): String? =
        projectionDirs(access, scope, uid).firstOrNull()

    /** The drawer's folders that exist: under home/, then at the old root (cabinets/, before 2026-11-20). */
    fun projectionDirs(access: RecordAccess, scope: RecordScope, uid: String): List<String> =
        listOfNotNull(dirUnder(access, scope, scope.homeDir, uid), dirUnder(access, scope, scope.cabinetsDir, uid))

    private fun dirUnder(access: RecordAccess, scope: RecordScope, root: String, uid: String): String? {
        var dir = root
        for (d in scope.chain(uid)) {
            val base = segment(d.name).ifBlank { "drawer-" + uidSuffix(d.uid) }
            val kids = access.list(dir) ?: return null
            val pick = kids.firstOrNull { it.isDir && it.name == "$base-${uidSuffix(d.uid)}" } ?: kids.firstOrNull { it.isDir && it.name == base } ?: return null
            dir = "$dir/${pick.name}"
        }
        return dir
    }

    /**
     * HOME IS NOT A CABINET (Jim, 2026-11-20: "users might not expect
     * something not in a cabinet to their eyes and on the home to be hiding
     * in a cabinet"). THE DISK MIRRORS HOME: eumeter writes the readable
     * copies of notes filed at home at the top of `home/`, each cabinet a
     * folder beside them (rooms: `rooms/<room>/home/`). Until 2026-11-20
     * the root was `cabinets/`, home notes loose at its top; some copies are
     * still there (not yet moved, or an untouched original the person
     * imported, kept where it is). Both places are read: one note shows
     * once, home/ first (RecordPaths.merged). This path names Home inside
     * the scope for the views that need a place for it.
     */
    const val HOME_PATH = "~home"

    fun isHome(path: String) = path == HOME_PATH

    /** A note's readable copy and the folder it is in (under home/, or at the old root, cabinets/). */
    data class NoteCopy(val dir: String, val child: RecordAccess.Child) {
        val name: String get() = child.name
        val path: String get() = "$dir/${child.name}"
    }

    private fun isNoteFile(c: RecordAccess.Child) = !c.isDir && c.name.endsWith(".md") && !c.name.startsWith(".")

    /** The note copies directly in [dirs] (current first), one per name. Each folder's
     *  notes in name order: a folder listing's own order is the filesystem's (tmpfs gives
     *  newest first, ext4 its hash order), so it must never decide what is shown first. */
    private fun copiesIn(access: RecordAccess, dirs: List<String>): List<NoteCopy> =
        dirs.map { d -> access.list(d).orEmpty().filter(::isNoteFile).sortedBy { it.name.lowercase() }.map { NoteCopy(d, it) } }
            .fold(emptyList()) { acc, l -> com.eumeter.common.RecordPaths.merged(acc, l) { it.name } }

    /** The readable copies of the notes filed at the scope's home: the top of its home/, then any still at the old root. */
    fun homeNotes(access: RecordAccess, scope: RecordScope): List<NoteCopy> =
        copiesIn(access, listOf(scope.homeDir, scope.cabinetsDir)).let { l -> l.filterNot { RecordRefs.isGoneCopy(access, scope.key, it.name) } }

    /** The notes (readable .md copies) filed directly in a drawer, from both roots. */
    fun notes(access: RecordAccess, scope: RecordScope, uid: String): List<NoteCopy> {
        val childDirs = scope.children(uid).map { segment(it.name) }.toSet()
        return copiesIn(access, projectionDirs(access, scope, uid)).filter { it.name.removeSuffix(".md") !in childDirs && !RecordRefs.isGoneCopy(access, scope.key, it.name) }
    }
}

/**
 * A STREAMING SCAN of a JSON document for one top-level array, returned as
 * text — everything else is skipped character by character without being
 * kept. For pulling a small table (drawers) out of a big record.
 */
object JsonScan {
    fun topLevelArray(r: Reader, key: String): String? {
        val inp = PushbackReaderLite(r)
        if (inp.skipWs() != '{') return null
        while (true) {
            var c = inp.skipWs() ?: return null
            if (c == '}') return null
            if (c == ',') c = inp.skipWs() ?: return null
            if (c != '"') return null
            val k = readString(inp)
            if (inp.skipWs() != ':') return null
            val v = inp.skipWs() ?: return null
            if (k == key && v == '[') return "[" + captureUntilClose(inp, '[', ']')
            skipValue(inp, v)
        }
    }

    private fun readString(inp: PushbackReaderLite): String {
        val sb = StringBuilder()
        while (true) {
            val c = inp.read() ?: return sb.toString()
            if (c == '\\') { val n = inp.read() ?: return sb.toString(); sb.append('\\').append(n); continue }
            if (c == '"') return sb.toString()
            sb.append(c)
        }
    }

    /** Text from after an opening bracket to its matching close (inclusive), strings respected. */
    private fun captureUntilClose(inp: PushbackReaderLite, open: Char, close: Char): String {
        val sb = StringBuilder(); var depth = 1
        while (depth > 0) {
            val c = inp.read() ?: break
            sb.append(c)
            when (c) {
                '"' -> { while (true) { val d = inp.read() ?: break; sb.append(d); if (d == '\\') { inp.read()?.let(sb::append) } else if (d == '"') break } }
                open -> depth++
                close -> depth--
            }
        }
        return sb.toString()
    }

    private fun skipValue(inp: PushbackReaderLite, first: Char) {
        when (first) {
            '"' -> readString(inp)
            '{', '[' -> {
                var depth = 1
                while (depth > 0) {
                    when (inp.read() ?: return) {
                        '"' -> readString(inp)
                        '{', '[' -> depth++
                        '}', ']' -> depth--
                    }
                }
            }
            else -> { // number / true / false / null: up to the next , or }
                while (true) { val c = inp.read() ?: return; if (c == ',' || c == '}') { inp.unread(c); return } }
            }
        }
    }

    private class PushbackReaderLite(private val r: Reader) {
        private val buf = CharArray(64 * 1024); private var pos = 0; private var len = 0; private var back: Char? = null
        fun read(): Char? {
            back?.let { back = null; return it }
            if (pos == len) { len = r.read(buf); pos = 0; if (len <= 0) { len = 0; return null } }
            return buf[pos++]
        }
        fun unread(c: Char) { back = c }
        fun skipWs(): Char? { while (true) { val c = read() ?: return null; if (!c.isWhitespace()) return c } }
    }
}
