package com.eumeter.ui.files.core

import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * PLAIN FILES — the desktop, and the phone once "All files access" is on.
 * Pure java.io/nio: shared by every eufiles host that can see real paths.
 */
object FileWalk {
    /** A folder's tree as inventory entries; never follows symlinks; clutter and (unless asked) hidden names skipped. */
    fun walk(root: File, showHidden: Boolean, androidTop: Boolean = false): List<InvEntry> {
        val out = ArrayList<InvEntry>()
        val queue = ArrayDeque<Pair<File, String>>().apply { add(root to "") }
        while (queue.isNotEmpty()) {
            val (dir, rel) = queue.removeFirst()
            for (ch in dir.listFiles().orEmpty()) {
                if (IgnoredNames.ignored(ch.name) || ch.name == EufilesTrash.DIR) continue
                if (!showHidden && IgnoredNames.hidden(ch.name, atTop = androidTop && rel.isEmpty())) continue
                if (Files.isSymbolicLink(ch.toPath())) continue
                val p = if (rel.isEmpty()) ch.name else "$rel/${ch.name}"
                if (ch.isDirectory) { out += InvEntry(p, true, 0, ch.lastModified()); queue.add(ch to p) }
                else out += InvEntry(p, false, ch.length(), ch.lastModified())
            }
        }
        return out
    }

    /** A name not yet taken in [dir]: "a.txt", then "a (2).txt"… — copies and restores never overwrite. */
    fun freeName(dir: File, name: String): String {
        if (!File(dir, name).exists()) return name
        val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
        var n = 2
        while (File(dir, "${name.substring(0, dot)} ($n)${name.substring(dot)}").exists()) n++
        return "${name.substring(0, dot)} ($n)${name.substring(dot)}"
    }

    /** Copies a file or folder tree; returns the files copied. Short copies fail loudly. [onFile] reports each file as it starts. */
    fun copyTree(src: File, dst: File, onFile: (String) -> Unit = {}): Int {
        if (src.isDirectory) {
            if (!dst.mkdirs() && !dst.isDirectory) error("Couldn't make ${dst.name}")
            return src.listFiles().orEmpty().filter { !IgnoredNames.ignored(it.name) }.sumOf { copyTree(it, File(dst, it.name), onFile) }
        }
        onFile(src.name)
        Files.copy(src.toPath(), dst.toPath(), StandardCopyOption.COPY_ATTRIBUTES)
        if (dst.length() != src.length()) { dst.delete(); error("${src.name} copied short") }
        return 1
    }

    /** How many files (and bytes) a copy of [items] involves — for "Copying 12 of 340". */
    fun count(items: List<File>): Pair<Int, Long> {
        var n = 0; var b = 0L
        items.forEach { f -> f.walkTopDown().filter { it.isFile && !IgnoredNames.ignored(it.name) }.forEach { n++; b += it.length() } }
        return n to b
    }

    /** Moves (instantly when on one disk), else copies, checks, then deletes the original. */
    fun move(src: File, dst: File, onFile: (String) -> Unit = {}) {
        runCatching { Files.move(src.toPath(), dst.toPath(), StandardCopyOption.ATOMIC_MOVE) }.getOrElse {
            copyTree(src, dst, onFile)
            if (!src.deleteRecursively()) error("Copied ${src.name}, but couldn't remove the original")
        }
    }

    /** Is [inner] the same as, or inside, [outer]? (So a folder is never pasted into itself.) */
    fun isInside(inner: File, outer: File): Boolean {
        val i = inner.canonicalFile; val o = outer.canonicalFile
        return generateSequence(i) { it.parentFile }.any { it == o }
    }
}

/** Something deleted, waiting in a trash. */
data class TrashItem(val id: String, val name: String, val originalPath: String, val deletedAt: Long, val isDir: Boolean, val size: Long)

/** A trash eufiles can show, restore from and empty. */
interface TrashBin {
    fun list(): List<TrashItem>
    /** Puts it back where it was (or beside, renamed, if that name is taken now); returns where. */
    fun restore(id: String): File
    fun deleteForever(id: String)
    fun empty() = list().forEach { deleteForever(it.id) }
}

/**
 * THE PHONE'S TRASH. Android has no trash a file manager can use for any
 * file, so eufiles keeps its own: `<storage>/.eufiles-trash/files/<id>` and
 * `info/<id>.json` (where it came from, when). Deleting moves there (same
 * disk, instant); things older than [KEEP_DAYS] are emptied on the next look.
 */
class EufilesTrash(val volumeRoot: File) : TrashBin {
    private val dir get() = File(volumeRoot, DIR)
    private val files get() = File(dir, "files")
    private val info get() = File(dir, "info")

    fun trash(f: File): TrashItem {
        files.mkdirs(); info.mkdirs()
        File(dir, ".nomedia").takeIf { !it.exists() }?.createNewFile()
        val now = System.currentTimeMillis()
        val id = "$now-" + f.name.take(80)
        val item = TrashItem(id, f.name, f.absolutePath, now, f.isDirectory, if (f.isDirectory) f.walkTopDown().filter { it.isFile }.sumOf { it.length() } else f.length())
        FileWalk.move(f, File(files, id))
        File(info, "$id.json").writeText(JSONObject().put("name", item.name).put("path", item.originalPath).put("at", now)
            .put("dir", item.isDir).put("size", item.size).toString())
        return item
    }

    override fun list(): List<TrashItem> = info.listFiles().orEmpty().filter { it.name.endsWith(".json") }.mapNotNull { j ->
        runCatching {
            val o = JSONObject(j.readText()); val id = j.name.removeSuffix(".json")
            if (!File(files, id).exists()) { j.delete(); null }
            else TrashItem(id, o.getString("name"), o.getString("path"), o.getLong("at"), o.optBoolean("dir"), o.optLong("size"))
        }.getOrNull()
    }.sortedByDescending { it.deletedAt }

    override fun restore(id: String): File {
        val item = list().firstOrNull { it.id == id } ?: error("It isn't in the trash any more.")
        val orig = File(item.originalPath)
        val parent = orig.parentFile.apply { mkdirs() }
        val to = File(parent, FileWalk.freeName(parent, orig.name))
        FileWalk.move(File(files, id), to)
        File(info, "$id.json").delete()
        return to
    }

    override fun deleteForever(id: String) { File(files, id).deleteRecursively(); File(info, "$id.json").delete() }

    /** Empties what has waited longer than [KEEP_DAYS]. */
    fun purgeOld(now: Long = System.currentTimeMillis()) =
        list().filter { now - it.deletedAt > KEEP_DAYS * 86_400_000L }.forEach { deleteForever(it.id) }

    companion object {
        const val DIR = ".eufiles-trash"
        const val KEEP_DAYS = 30L
    }
}

/**
 * THE DESKTOP'S OWN TRASH (freedesktop: ~/.local/share/Trash) — what the
 * system file manager shows too. Files go in with `gio trash` (the host);
 * here they are listed from the `.trashinfo` files in `info/`, restored and emptied.
 */
class FreedesktopTrash(private val root: File = File(System.getProperty("user.home"), ".local/share/Trash")) : TrashBin {
    private val files get() = File(root, "files")
    private val info get() = File(root, "info")

    override fun list(): List<TrashItem> = info.listFiles().orEmpty().filter { it.name.endsWith(".trashinfo") }.mapNotNull { f ->
        val id = f.name.removeSuffix(".trashinfo")
        val t = File(files, id)
        if (!t.exists()) return@mapNotNull null
        val lines = runCatching { f.readLines() }.getOrDefault(emptyList())
        val path = lines.firstOrNull { it.startsWith("Path=") }?.removePrefix("Path=")?.let { java.net.URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") } ?: return@mapNotNull null
        val at = lines.firstOrNull { it.startsWith("DeletionDate=") }?.removePrefix("DeletionDate=")?.let {
            runCatching { java.time.LocalDateTime.parse(it).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli() }.getOrNull()
        } ?: f.lastModified()
        TrashItem(id, File(path).name, path, at, t.isDirectory, if (t.isDirectory) 0L else t.length())
    }.sortedByDescending { it.deletedAt }

    override fun restore(id: String): File {
        val item = list().firstOrNull { it.id == id } ?: error("It isn't in the Trash any more.")
        val orig = File(item.originalPath)
        val parent = orig.parentFile.apply { mkdirs() }
        val to = File(parent, FileWalk.freeName(parent, orig.name))
        FileWalk.move(File(files, id), to)
        File(info, "$id.trashinfo").delete()
        return to
    }

    override fun deleteForever(id: String) { File(files, id).deleteRecursively(); File(info, "$id.trashinfo").delete() }
}
