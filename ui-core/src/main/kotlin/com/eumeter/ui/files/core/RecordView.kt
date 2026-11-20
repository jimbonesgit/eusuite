package com.eumeter.ui.files.core

import org.json.JSONArray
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
 * readable copies under `cabinets/` (and `rooms/<room>/cabinets/`). Those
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
        for (r in access.list("rooms").orEmpty().filter { it.isDir }) {
            out += RecordScope(r.name, r.name, drawersOf(access, "rooms/${r.name}/data.json"))
        }
        return out
    }

    private fun drawersOf(access: RecordAccess, rel: String): List<Drawer> {
        val text = access.open(rel)?.use { JsonScan.topLevelArray(it.bufferedReader(), "drawers") } ?: return emptyList()
        val a = runCatching { JSONArray(text) }.getOrNull() ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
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
     * named for it, or its uid-suffixed twin.
     */
    fun projectionDir(access: RecordAccess, scope: RecordScope, uid: String): String? {
        var dir = scope.cabinetsDir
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
     * in a cabinet"). eumeter writes the readable copies of notes filed at
     * home at the top of `cabinets/` (BackupUseCase; FILING_CABINET_SPEC
     * §16) — on disk only. Every view of eufiles shows them under a Home of
     * their own, at this path inside the scope, never inside the cabinets.
     */
    const val HOME_PATH = "~home"

    fun isHome(path: String) = path == HOME_PATH

    /** The readable copies of the notes filed at the scope's home (the top of its cabinets folder on disk). */
    fun homeNotes(access: RecordAccess, scope: RecordScope): List<RecordAccess.Child> =
        access.list(scope.cabinetsDir).orEmpty().filter { !it.isDir && it.name.endsWith(".md") && !it.name.startsWith(".") }

    /** The notes (readable .md copies) filed directly in a drawer. */
    fun notes(access: RecordAccess, scope: RecordScope, uid: String): List<RecordAccess.Child> {
        val dir = projectionDir(access, scope, uid) ?: return emptyList()
        val childDirs = scope.children(uid).map { segment(it.name) }.toSet()
        return access.list(dir).orEmpty().filter { !it.isDir && it.name.endsWith(".md") && !it.name.startsWith(".") }
            .filter { it.name.removeSuffix(".md") !in childDirs }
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
