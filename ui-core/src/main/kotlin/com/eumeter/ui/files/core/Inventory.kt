package com.eumeter.ui.files.core

import org.json.JSONObject

/**
 * THE INVENTORY (Jim, 2026-11-13: "even when the files are not backed up
 * the other devices can see the organization and which files are there …
 * if a phone gets bricked, see what was on it where, what's lost or backed
 * up elsewhere … the structure and existence are cheap relative to the
 * files themselves").
 *
 * Each device describes each folder it has linked — names, sizes, times,
 * never contents — in one small file in the eumeter record, which eusync
 * already carries everywhere. So every device can browse every other
 * device's folders, search them, and say what would be lost.
 *
 * Pure Kotlin + org.json: shared by eufiles, and later eumeter's cabinets on
 * phone and desktop (docs/FILES_ROADMAP.md §5.1).
 */

/** One linked folder on one device. */
data class InvSource(
    val uid: String,
    /** What the user calls it ("Work", "Camera"). */
    val name: String,
    val deviceId: String,
    val deviceName: String,
    /** Who keeps it in sync: "Dropbox", "Google Drive", "This device"… */
    val provider: String,
    /** True when the provider is a cloud service: the files survive the device. */
    val cloudBacked: Boolean,
    /** Where it is, for people ("Dropbox › Work"); display only. */
    val rootHint: String = "",
    /** When this inventory was last taken (ms). */
    val indexedAt: Long = 0L,
    /** Copied into the eumeter folder ("Back up with eusync"), so eusync carries it to every device. */
    val backup: Boolean = false,
    /** When that copy last finished (ms); 0 = not yet. Files changed since aren't in it. */
    val backedUpAt: Long = 0L,
    /** Sub-folders the person kept out of the backup ("Don't back up this folder"). */
    val backupExcluded: List<String> = emptyList(),
) {
    /** Is [path] inside a sub-folder kept out of the backup? */
    fun excluded(path: String): Boolean = backupExcluded.any { path == it || path.startsWith("$it/") }
}

/** One file or folder inside a source; [path] is relative, '/'-separated, no leading slash. */
data class InvEntry(
    val path: String,
    val isDir: Boolean,
    val size: Long = 0L,
    val modified: Long = 0L,
    val mime: String? = null,
    val hash: String? = null,
) {
    val name: String get() = path.substringAfterLast('/')
    val parent: String get() = if ('/' in path) path.substringBeforeLast('/') else ""
}

class Inventory(val source: InvSource, entries: List<InvEntry>) {
    /** Sorted by path, so the written file is the same whenever nothing changed. */
    val entries: List<InvEntry> = entries.sortedBy { it.path }
    val files: List<InvEntry> get() = entries.filter { !it.isDir }
    val fileCount: Int get() = entries.count { !it.isDir }
    /** Files and folders straight in it, not counting what is inside those. */
    val hereCount: Int get() = entries.count { '/' !in it.path }
    val totalBytes: Long get() = entries.sumOf { if (it.isDir) 0L else it.size }
}

/**
 * The file format: JSON lines. Line 1 is the source; every other line is an
 * entry with short keys (p path, d dir, s size, m modified, t mime, h hash).
 * Deterministic, so "no write when nothing changed" holds — the rule that
 * keeps cloud sync clients calm (BACKUP_SPEC).
 */
object InventoryCodec {
    const val FORMAT = 1

    fun encode(inv: Inventory, includeIndexedAt: Boolean = true): String {
        val sb = StringBuilder()
        val s = inv.source
        val head = JSONObject()
            .put("eufilesInventory", FORMAT)
            .put("uid", s.uid).put("name", s.name)
            .put("deviceId", s.deviceId).put("deviceName", s.deviceName)
            .put("provider", s.provider).put("cloudBacked", s.cloudBacked)
            .put("rootHint", s.rootHint)
        if (s.backup) head.put("backup", true)
        if (s.backedUpAt > 0) head.put("backedUpAt", s.backedUpAt)
        if (s.backupExcluded.isNotEmpty()) head.put("backupExcluded", org.json.JSONArray(s.backupExcluded.sorted()))
        if (includeIndexedAt) head.put("indexedAt", s.indexedAt)
        sb.append(head.toString()).append('\n')
        for (e in inv.entries) {
            val o = JSONObject().put("p", e.path)
            if (e.isDir) o.put("d", 1) else o.put("s", e.size)
            if (e.modified > 0) o.put("m", e.modified)
            e.mime?.let { o.put("t", it) }
            e.hash?.let { o.put("h", it) }
            sb.append(o.toString()).append('\n')
        }
        return sb.toString()
    }

    /** Everything except the time it was taken: equal bodies = nothing to write. */
    fun body(inv: Inventory): String = encode(inv, includeIndexedAt = false)

    /** Null when [text] isn't an inventory (or is a newer format than this reader). */
    fun decode(text: String): Inventory? = runCatching {
        val lines = text.lineSequence().filter { it.isNotBlank() }.iterator()
        if (!lines.hasNext()) return null
        val h = JSONObject(lines.next())
        val format = h.optInt("eufilesInventory", 0)
        if (format < 1 || format > FORMAT) return null
        val src = InvSource(
            uid = h.getString("uid"), name = h.optString("name"),
            deviceId = h.getString("deviceId"), deviceName = h.optString("deviceName"),
            provider = h.optString("provider"), cloudBacked = h.optBoolean("cloudBacked"),
            rootHint = h.optString("rootHint"), indexedAt = h.optLong("indexedAt"),
            backup = h.optBoolean("backup"), backedUpAt = h.optLong("backedUpAt"),
            backupExcluded = h.optJSONArray("backupExcluded")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList(),
        )
        val entries = ArrayList<InvEntry>()
        while (lines.hasNext()) {
            val o = JSONObject(lines.next())
            entries += InvEntry(
                path = o.getString("p"), isDir = o.optInt("d", 0) == 1,
                size = o.optLong("s", 0L), modified = o.optLong("m", 0L),
                mime = o.optString("t").ifBlank { null }, hash = o.optString("h").ifBlank { null },
            )
        }
        Inventory(src, entries)
    }.getOrNull()

    /** Where a device's inventory of a source lives, relative to the eumeter folder. */
    fun relPath(deviceId: String, sourceUid: String) = "$DIR/$deviceId/$sourceUid.jsonl"
    const val DIR = "eufiles/inventory"
}

/** Names never indexed: system clutter and the insides of tools (FILES_ROADMAP §2.11 #13). */
object IgnoredNames {
    private val exact = setOf(
        ".git", ".DS_Store", "Thumbs.db", "desktop.ini", ".thumbnails", ".Trash", ".Trashes",
        ".dropbox", ".dropbox.cache", ".dropbox.attr", ".tmp.drivedownload", ".nomedia", "\$RECYCLE.BIN",
        ".Spotlight-V100", ".fseventsd", "lost+found",
    )
    /** Hidden (dot) names, and Android's own app-data folder, skipped unless a folder asks to show them. */
    fun hidden(name: String, atTop: Boolean): Boolean = name.startsWith(".") || (atTop && name == "Android")

    fun ignored(name: String): Boolean =
        name in exact || name.startsWith(".trashed-") || name.startsWith(".pending-") ||
            name.startsWith("~$") || name.endsWith(".swp") || name.endsWith("~")
}
