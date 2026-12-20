package com.eumeter.eustudio

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** A project on the shelf: its folder, the name its project.json gives it, when it last changed. */
class Shelved(val folder: File, val name: String, val changed: Long)

/**
 * THE PROJECTS KEPT IN ONE PLACE (the phone keeps them in its own files, where
 * no file manager shows them), and a project as ONE FILE so it can leave that
 * place and come back: a zip of exactly the files the format names
 * (project.json, instruments/, patterns/, samples/, FORMAT.md), which opened
 * on a computer is an ordinary project folder.
 */
object Library {
    /** Every folder of [home] that holds a project, the one changed last first. */
    fun list(home: File): List<Shelved> = home.listFiles().orEmpty()
        .filter { it.isDirectory && !it.name.startsWith(".") && File(it, ProjectFiles.PROJECT).isFile }
        .map { dir ->
            val name = runCatching { (Json.parse(File(dir, ProjectFiles.PROJECT).readText()) as? Map<*, *>)?.get("name") as? String }.getOrNull()
            Shelved(dir, name?.takeIf { it.isNotBlank() } ?: dir.name, changed(dir))
        }
        .sortedByDescending { it.changed }

    private fun changed(dir: File): Long {
        var t = File(dir, ProjectFiles.PROJECT).lastModified()
        for (sub in listOf(ProjectFiles.INSTRUMENTS, ProjectFiles.PATTERNS, ProjectFiles.SAMPLES))
            File(dir, sub).listFiles().orEmpty().forEach { if (it.isFile) t = maxOf(t, it.lastModified()) }
        return t
    }

    /** A folder of [home] for a project named [name]: the name as an id, numbered when it is taken. Not made. */
    fun folderFor(home: File, name: String): File = File(home, Ids.from(name, home.list().orEmpty().toList()))

    // DELETED, WITH A WAY BACK: a deleted piece is put aside under a hidden name, where Undo finds it, and goes for good
    // the next time the shelf is opened afresh ([clearAside])
    private const val ASIDE = ".deleted-"

    /** [folder] off the shelf; where it was put, or null when it could not be moved. */
    fun putAside(folder: File): File? = File(folder.parentFile, "$ASIDE${System.nanoTime()}-${folder.name}").takeIf { folder.renameTo(it) }

    /** What [putAside] put away, back on the shelf (under a numbered name when its own was taken meanwhile). */
    fun bringBack(aside: File): File? {
        val name = aside.name.removePrefix(ASIDE).substringAfter('-')
        return File(aside.parentFile, Ids.from(name, aside.parentFile.list().orEmpty().toList())).takeIf { aside.renameTo(it) }
    }

    fun clearAside(home: File) { home.listFiles().orEmpty().filter { it.isDirectory && it.name.startsWith(ASIDE) }.forEach { it.deleteRecursively() } }

    /** The project's files, as the format names them, with their paths inside the folder. Nothing else in the folder is taken. */
    fun files(folder: File): List<Pair<String, File>> {
        val out = ArrayList<Pair<String, File>>()
        for (top in listOf(ProjectFiles.PROJECT, ProjectFiles.FORMAT_DOC)) File(folder, top).takeIf { it.isFile }?.let { out += top to it }
        for ((sub, ext) in listOf(ProjectFiles.INSTRUMENTS to ".json", ProjectFiles.PATTERNS to ".json", ProjectFiles.SAMPLES to ".wav"))
            File(folder, sub).listFiles().orEmpty().filter { it.isFile && !it.name.startsWith(".") && it.name.lowercase().endsWith(ext) }
                .sortedBy { it.name }.forEach { out += "$sub/${it.name}" to it }
        return out
    }

    /** The project as one zip, its files under a folder of the project folder's name. Returns how many files went in. */
    fun zip(folder: File, out: OutputStream): Int {
        val files = files(folder)
        ZipOutputStream(out).use { z ->
            for ((rel, f) in files) {
                z.putNextEntry(ZipEntry("${folder.name}/$rel").apply { time = f.lastModified() })
                f.inputStream().use { it.copyTo(z) }
                z.closeEntry()
            }
        }
        return files.size
    }

    /** The most a project brought in may hold, unpacked: a zip that claims more is refused, not tried. */
    const val MAX_BYTES = 2L * 1024 * 1024 * 1024
    const val MAX_FILES = 5000

    /**
     * A zipped project into a new folder of [home], named after the project
     * (or [fallback]). Only the format's own files are taken, by their names
     * (an entry reaching outside, or of another kind, is left out), whether
     * the zip holds them at its top or under one folder. Throws [IOException]
     * with words for the person when the zip holds no project or is too big;
     * nothing is left behind then. No project already there is touched.
     */
    fun unzip(input: InputStream, home: File, fallback: String): File {
        home.mkdirs()
        val temp = File(home, ".incoming-${System.nanoTime()}")
        try {
            var total = 0L; var count = 0
            // read once into a holding folder under each entry's own path, then find where project.json is
            val seen = ArrayList<String>()
            ZipInputStream(input).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    val name = e.name.replace('\\', '/')
                    if (e.isDirectory || !safe(name)) continue
                    if (++count > MAX_FILES) throw IOException("That file holds too many files to be a project")
                    val target = File(temp, name)
                    target.parentFile.mkdirs()
                    target.outputStream().use { o ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = z.read(buf); if (n < 0) break
                            total += n
                            if (total > MAX_BYTES) throw IOException("That file is too big to be a project")
                            o.write(buf, 0, n)
                        }
                    }
                    seen += name
                }
            }
            val proj = seen.filter { it == ProjectFiles.PROJECT || it.endsWith("/" + ProjectFiles.PROJECT) }.minByOrNull { it.length }
                ?: throw IOException("That file is not an eustudio project: it holds no ${ProjectFiles.PROJECT}")
            val root = File(temp, proj).parentFile
            val loaded = ProjectFiles.read(root)
            val project = loaded.project ?: throw IOException("The project in that file cannot be read: " + (loaded.errors.firstOrNull()?.toString() ?: ""))
            val dest = folderFor(home, project.name.ifBlank { root.name.takeIf { root != temp } ?: fallback })
            dest.mkdirs()
            for ((rel, f) in files(root)) {
                val to = File(dest, rel)
                to.parentFile.mkdirs()
                f.copyTo(to, overwrite = true)
            }
            return dest
        } finally {
            temp.deleteRecursively()
        }
    }

    /** A path inside the zip that stays inside: no "..", nothing absolute, no hidden parts. */
    internal fun safe(name: String): Boolean {
        if (name.isEmpty() || name.startsWith("/") || name.contains(':')) return false
        return name.split('/').none { it.isEmpty() || it == "." || it == ".." || it.startsWith(".") }
    }
}
