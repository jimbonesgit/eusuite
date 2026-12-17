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

    /**
     * Copies a file or folder tree; returns the files copied. Short copies fail loudly. [onFile] reports each file as it starts.
     * [stop]: asked before each file and between its blocks — true ends the copy with [OpStopped], the half-written
     * file removed (a Cancel that has to wait for a 4 GB video to finish is no Cancel).
     *
     * EVERYTHING in the tree is copied, the names a listing leaves out too (`.git`, `.nomedia`, `notes.txt~`): a move
     * to another disk is this copy and then the original removed, and what the copy left out was removed with it.
     * A LINK is copied as a link, never as what it points to (a link to a folder above itself has no end); where the
     * place keeps no links (a USB stick), a link to a file is copied as that file and a link to a folder is refused.
     */
    fun copyTree(src: File, dst: File, onFile: (String) -> Unit = {}, stop: (() -> Boolean)? = null): Int {
        val sp = src.toPath()
        if (Files.isSymbolicLink(sp)) {
            if (stop?.invoke() == true) throw OpStopped()
            if (dst.exists() || Files.isSymbolicLink(dst.toPath())) throw java.nio.file.FileAlreadyExistsException(dst.path)
            val linked = runCatching { Files.createSymbolicLink(dst.toPath(), Files.readSymbolicLink(sp)) }.isSuccess
            if (linked) { onFile(src.name); return 1 }
            if (!src.isFile) error("“${src.name}” is a link to a folder, and that place can't keep links")
        } else if (src.isDirectory) {
            if (!dst.mkdirs() && !dst.isDirectory) error("Couldn't make ${dst.name}")
            // a folder that cannot be read is an error, never an empty folder (a move would go on to remove it)
            return (src.listFiles() ?: error("Couldn't read the folder ${src.name}")).sumOf { copyTree(it, File(dst, it.name), onFile, stop) }
        }
        if (stop?.invoke() == true) throw OpStopped()
        onFile(src.name)
        if (stop == null) Files.copy(sp, dst.toPath(), StandardCopyOption.COPY_ATTRIBUTES)
        else {
            if (dst.exists()) throw java.nio.file.FileAlreadyExistsException(dst.path)
            try {
                src.inputStream().use { i -> dst.outputStream().use { o ->
                    val buf = ByteArray(1 shl 16)
                    while (true) { if (stop()) throw OpStopped(); val n = i.read(buf); if (n < 0) break; o.write(buf, 0, n) }
                } }
            } catch (e: Throwable) { dst.delete(); throw e }
            dst.setLastModified(src.lastModified())
        }
        if (dst.length() != src.length()) { dst.delete(); error("${src.name} copied short") }
        return 1
    }

    /**
     * [copyTree] to a place that is NEW ([dst] not there yet): when it fails or is stopped part-way, what it had
     * written goes again, so a stopped copy never leaves half a folder that looks whole.
     */
    fun copyFresh(src: File, dst: File, onFile: (String) -> Unit = {}, stop: (() -> Boolean)? = null): Int {
        val fresh = !dst.exists() && !Files.isSymbolicLink(dst.toPath())
        return try { copyTree(src, dst, onFile, stop) } catch (e: Throwable) { if (fresh) runCatching { deleteTree(dst) }; throw e }
    }

    /** How many files (and bytes) a copy of [items] involves — for "Copying 12 of 340". Counts what [copyTree] copies: a link is one, never entered. */
    fun count(items: List<File>): Pair<Int, Long> {
        var n = 0; var b = 0L
        fun one(f: File) {
            if (Files.isSymbolicLink(f.toPath())) { n++; return }
            if (f.isDirectory) f.listFiles().orEmpty().forEach(::one) else { n++; b += f.length() }
        }
        items.forEach(::one)
        return n to b
    }

    /**
     * GONE FOR GOOD, never following a link: a link is removed, not what it points to, and a folder's walk does not
     * go through the links inside it. (File.deleteRecursively does: it emptied the folder a link pointed at.)
     * Nothing there is not an error; anything that cannot be removed throws.
     */
    fun deleteTree(f: File) {
        val p = f.toPath()
        if (!Files.exists(p, java.nio.file.LinkOption.NOFOLLOW_LINKS)) return
        if (Files.isSymbolicLink(p) || !Files.isDirectory(p, java.nio.file.LinkOption.NOFOLLOW_LINKS)) { Files.delete(p); return }
        Files.walkFileTree(p, object : java.nio.file.SimpleFileVisitor<java.nio.file.Path>() {
            override fun visitFile(file: java.nio.file.Path, attrs: java.nio.file.attribute.BasicFileAttributes): java.nio.file.FileVisitResult {
                Files.delete(file); return java.nio.file.FileVisitResult.CONTINUE }
            override fun postVisitDirectory(dir: java.nio.file.Path, exc: java.io.IOException?): java.nio.file.FileVisitResult {
                if (exc != null) throw exc; Files.delete(dir); return java.nio.file.FileVisitResult.CONTINUE }
        })
    }

    /** Moves (instantly when on one disk), else copies, checks, then deletes the original. A copy that fails or is [stop]ped leaves the original whole and nothing half-made. */
    fun move(src: File, dst: File, onFile: (String) -> Unit = {}, stop: (() -> Boolean)? = null) {
        runCatching { Files.move(src.toPath(), dst.toPath(), StandardCopyOption.ATOMIC_MOVE) }.getOrElse { moveByCopy(src, dst, onFile, stop) }
    }

    /** The move between two disks: the whole tree copied and checked, and only then the original removed (links and all, never through them). */
    fun moveByCopy(src: File, dst: File, onFile: (String) -> Unit = {}, stop: (() -> Boolean)? = null) {
        copyFresh(src, dst, onFile, stop)
        runCatching { deleteTree(src) }.onFailure { error("Copied ${src.name}, but couldn't remove the original") }
    }

    /** Is [inner] the same as, or inside, [outer]? (So a folder is never pasted into itself.) */
    fun isInside(inner: File, outer: File): Boolean {
        val i = inner.canonicalFile; val o = outer.canonicalFile
        return generateSequence(i) { it.parentFile }.any { it == o }
    }
}

/** A copy or move the person stopped (Cancel on the progress bar). */
class OpStopped : RuntimeException("you stopped it")

/** Why a file operation failed, in words for the person: the system's own are a path and an errno. */
object OpWords {
    fun why(e: Throwable): String {
        val m = generateSequence(e) { it.cause }.mapNotNull { it.message }.joinToString(" ")
        return when {
            e is OpStopped -> "you stopped it"
            m.contains("No space left", true) || m.contains("ENOSPC") || m.contains("EDQUOT") -> "there is no space left there"
            m.contains("Permission denied", true) || m.contains("EACCES") || m.contains("EPERM") || e is SecurityException -> "writing there isn't allowed"
            m.contains("Read-only file system", true) || m.contains("EROFS") -> "that place is read-only"
            e is java.nio.file.NoSuchFileException || e is java.io.FileNotFoundException -> "it isn't there any more"
            else -> e.message?.takeIf { it.isNotBlank() } ?: "it couldn't be written"
        }
    }

    /**
     * "Copied 3 of 12, then stopped at “x”: there is no space left there." — a batch that ended early says how far
     * it got ([done] of [total]) and where, never only the system's words.
     */
    fun partial(verbed: String, done: Int, total: Int, at: String, e: Throwable): String =
        if (e is OpStopped) "Stopped. $verbed $done of $total" + (if (done < total) " — “$at” and what came after were left as they were." else ".")
        else "$verbed $done of $total, then stopped at “$at”: ${why(e)}."
}

/**
 * WHICH OF ANDROID'S OWN FOLDERS COUNT AS THE PERSON'S FILES. `Android/data` and `Android/obb` are apps' private
 * stores (caches, game data): never in Recent, "By kind" or a search. `Android/media/<app>` is where chat apps
 * keep what was sent and received (WhatsApp's pictures, voice notes, documents) — those ARE the person's files,
 * and leaving them out made every WhatsApp file invisible (docs/USABILITY_2026-11-21.md U66).
 */
object AndroidPaths {
    val PRIVATE = listOf("/Android/data/", "/Android/obb/")
    /** True for a path inside an app's private store ([PRIVATE]), or that folder itself. */
    fun isAppPrivate(path: String): Boolean {
        val p = if (path.endsWith("/")) path else "$path/"
        return PRIVATE.any { p.contains(it) }
    }
}

/** Something deleted, waiting in a trash. */
data class TrashItem(val id: String, val name: String, val originalPath: String, val deletedAt: Long, val isDir: Boolean, val size: Long,
                     /** What was deleted, as the one who deleted it names it: its path, or for a folder with no path its place. An Undo finds it by this. */
                     val from: String = originalPath)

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

    /** [path], [from]: where it was, when [f] is only the copy of it ([CopiedTrash]). */
    fun trash(f: File, at: Long = System.currentTimeMillis(), path: String = f.absolutePath, from: String = path): TrashItem {
        files.mkdirs(); info.mkdirs()
        File(dir, ".nomedia").takeIf { !it.exists() }?.createNewFile()
        val now = at
        // two of one name deleted in the same millisecond (a batch of duplicates) must not share an id: the second
        // was renamed over the first in the trash, and the first was gone
        var id = "$now-" + f.name.take(80)
        var k = 2
        while (File(files, id).exists() || File(info, "$id.json").exists()) id = "$now.${k++}-" + f.name.take(80)
        val item = TrashItem(id, f.name, path, now, f.isDirectory, if (f.isDirectory) f.walkTopDown().filter { it.isFile }.sumOf { it.length() } else f.length(), from)
        FileWalk.move(f, File(files, id))
        File(info, "$id.json").writeText(JSONObject().put("name", item.name).put("path", item.originalPath).put("at", now)
            .put("dir", item.isDir).put("size", item.size).apply { if (from != path) put("from", from) }.toString())
        return item
    }
    internal fun kept(id: String) = File(files, id)

    override fun list(): List<TrashItem> = info.listFiles().orEmpty().filter { it.name.endsWith(".json") }.mapNotNull { j ->
        runCatching {
            val o = JSONObject(j.readText()); val id = j.name.removeSuffix(".json")
            if (!File(files, id).exists()) { j.delete(); null }
            else TrashItem(id, o.getString("name"), o.getString("path"), o.getLong("at"), o.optBoolean("dir"), o.optLong("size"),
                o.optString("from").ifEmpty { o.getString("path") })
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

    override fun deleteForever(id: String) { FileWalk.deleteTree(File(files, id)); File(info, "$id.json").delete() }

    /** Empties what has waited longer than [KEEP_DAYS]. */
    fun purgeOld(now: Long = System.currentTimeMillis()) =
        list().filter { now - it.deletedAt > KEEP_DAYS * 86_400_000L }.forEach { deleteForever(it.id) }

    companion object {
        const val DIR = ".eufiles-trash"
        const val KEEP_DAYS = 30L
    }
}

/**
 * A TRASH FOR WHAT HAS NO PATH (Jim, 2026-12-17: "a gentler delete option, it jumps to full completely wipe delete"): a
 * folder reached through Android's picker can't be given a trash of its own, so what is deleted there is copied whole into
 * [root] (eufiles' own storage) first and only then removed; putting it back copies it to where it was. [take] copies the
 * thing named [TrashItem.from] to a file or folder, [remove] removes it, [put] copies back (where it ended up, in words).
 */
class CopiedTrash(
    private val root: File,
    private val take: (from: String, isDir: Boolean, to: File) -> Unit,
    private val remove: (from: String) -> Unit,
    private val put: (copy: File, from: String, name: String) -> File,
) : TrashBin {
    private val bin = EufilesTrash(root)

    /** [label]: where it was, in words. Throws, with nothing removed, when the copy can't be made. */
    fun trash(from: String, name: String, isDir: Boolean, label: String, at: Long = System.currentTimeMillis()) {
        val stage = File(root, "incoming/$at").apply { mkdirs() }
        try {
            val copy = File(stage, name)
            take(from, isDir, copy)
            if (!copy.exists()) error("“$name” couldn't be kept a copy of")
            val kept = bin.trash(copy, at, path = label, from = from)
            // the original only goes once the copy is in the trash, and the copy goes again if the original won't
            try { remove(from) } catch (e: Throwable) { bin.deleteForever(kept.id); throw e }
        } finally { FileWalk.deleteTree(stage) }
    }

    override fun list() = bin.list()
    override fun restore(id: String): File {
        val item = list().firstOrNull { it.id == id } ?: error("It isn't in the trash any more.")
        return put(bin.kept(id), item.from, item.name).also { bin.deleteForever(id) }
    }
    override fun deleteForever(id: String) = bin.deleteForever(id)
    fun purgeOld() = bin.purgeOld()
}

/**
 * THE DESKTOP'S OWN TRASH (the freedesktop trash folder) — what the system file manager shows too: the home folder's, or a
 * drive's own ([top] = the drive's top folder, whose trash keeps its paths relative to it). Written and read here, without
 * `gio`: where that wasn't installed a delete used to be a wipe, and what it put in a drive's trash was never listed.
 */
class FreedesktopTrash(private val root: File = File(System.getProperty("user.home"), ".local/share/Trash"), private val top: File? = null) : TrashBin {
    private val files get() = File(root, "files")
    private val info get() = File(root, "info")

    /** Moves [f] in. Nothing is lost when it can't be: the note of where it was is taken back and [f] is still there. */
    fun trash(f: File, at: java.time.LocalDateTime = java.time.LocalDateTime.now(), shownAs: String = f.absolutePath): TrashItem {
        val abs = f.absoluteFile
        if (!files.isDirectory && !files.mkdirs() || !info.isDirectory && !info.mkdirs()) error("the Trash there can't be written")
        val told = if (top == null) abs.path else abs.path.removePrefix(top.absolutePath).trimStart('/')
        val enc = told.split('/').joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
        val dot = abs.name.lastIndexOf('.').takeIf { it > 0 } ?: abs.name.length
        var k = 1
        while (true) {
            val id = if (k == 1) abs.name else abs.name.substring(0, dot) + ".$k" + abs.name.substring(dot)
            k++
            val note = File(info, "$id.trashinfo")
            if (File(files, id).exists() || java.nio.file.Files.isSymbolicLink(File(files, id).toPath())) continue
            // made only if no one else has the name (another file manager may be deleting too)
            if (!note.createNewFile()) continue
            val stamp = at.withNano(0).format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME)
            try {
                note.writeText("[Trash Info]\nPath=$enc\nDeletionDate=$stamp\n")
                java.nio.file.Files.move(abs.toPath(), File(files, id).toPath())
            } catch (e: Throwable) { note.delete(); throw e }
            return TrashItem(id, abs.name, shownAs, System.currentTimeMillis(), File(files, id).isDirectory, 0L)
        }
    }

    override fun list(): List<TrashItem> = info.listFiles().orEmpty().filter { it.name.endsWith(".trashinfo") }.mapNotNull { f ->
        val id = f.name.removeSuffix(".trashinfo")
        val t = File(files, id)
        // (a link whose target is gone is still a thing that was deleted)
        if (!t.exists() && !java.nio.file.Files.isSymbolicLink(t.toPath())) return@mapNotNull null
        val lines = runCatching { f.readLines() }.getOrDefault(emptyList())
        val path = lines.firstOrNull { it.startsWith("Path=") }?.removePrefix("Path=")?.let { java.net.URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") }
            ?.let { if (top == null || it.startsWith("/")) it else File(top, it).path } ?: return@mapNotNull null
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

    override fun deleteForever(id: String) { FileWalk.deleteTree(File(files, id)); File(info, "$id.trashinfo").delete() }
}
