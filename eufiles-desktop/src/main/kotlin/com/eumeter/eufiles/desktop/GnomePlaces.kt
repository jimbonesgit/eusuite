package com.eumeter.eufiles.desktop

import com.eumeter.ui.filesmanager.Bookmark
import com.eumeter.ui.filesmanager.Loc
import java.io.File
import java.net.URI

/**
 * WHAT GNOME'S FILES ALREADY KNOWS, read where it keeps it and read again
 * whenever it changes: the bookmarks of its side list
 * (`~/.config/gtk-3.0/bookmarks`, which every GTK file dialog shares) and
 * what is starred there (Nautilus' own small database). Nothing is copied
 * into eufiles' settings, so the two lists can't drift apart.
 */
object GnomePlaces {
    fun bookmarksFile(home: File) = File(home, ".config/gtk-3.0/bookmarks")
    fun starsDir(home: File) = File(home, ".local/share/nautilus/tags")

    /** One line of the bookmarks file: its link, and the name the person gave it (null = the folder's own). */
    data class Line(val uri: String, val name: String?)

    fun lines(text: String): List<Line> = text.lines().map { it.trimEnd('\r') }.filter { it.isNotBlank() }.map { l ->
        val sp = l.indexOf(' ')
        if (sp < 0) Line(l, null) else Line(l.substring(0, sp), l.substring(sp + 1).trim().ifEmpty { null })
    }

    /** A file:// link's folder, or null for a network place (eufiles shows those once the system has connected them). */
    fun fileOf(uri: String): File? = if (!uri.startsWith("file:")) null else
        runCatching { File(URI(uri)) }.recoverCatching { File(java.net.URLDecoder.decode(uri.removePrefix("file://").replace("+", "%2B"), "UTF-8")) }.getOrNull()

    /** The bookmarks to show: this computer's folders that are there ([isDir]), in GNOME's order. */
    fun bookmarks(text: String, isDir: (File) -> Boolean = { it.isDirectory }): List<Bookmark> = lines(text).mapNotNull { l ->
        val f = fileOf(l.uri)?.takeIf(isDir) ?: return@mapNotNull null
        Bookmark(Loc("fs", f.absolutePath), l.name ?: f.name.ifEmpty { "Computer" }, system = true)
    }.distinctBy { it.loc }

    /**
     * The file's text once the shown bookmarks are exactly [now] (one removed, renamed or put back in eufiles).
     * Every line eufiles doesn't show (a server, a folder on a drive that isn't plugged in) stays as it is, where it is.
     */
    fun edited(text: String, now: List<Bookmark>, isDir: (File) -> Boolean = { it.isDirectory }): String {
        val was = HashMap<String, Line>()
        // the lines not shown, by the shown one they stand after ("" = the top)
        val after = LinkedHashMap<String, MutableList<String>>()
        var last = ""
        for (l in lines(text)) {
            val f = fileOf(l.uri)
            if (f == null || !isDir(f)) after.getOrPut(last) { mutableListOf() } += raw(l)
            else { last = f.absolutePath; was.putIfAbsent(last, l) }
        }
        val out = ArrayList(after.remove("").orEmpty())
        for (b in now) {
            val f = File(b.loc.path)
            val l = was[b.loc.path]
            out += if (l != null && b.label == (l.name ?: f.name)) raw(l)
                else raw(Line(l?.uri ?: f.toPath().toUri().toASCIIString().trimEnd('/'), b.label.takeIf { it != f.name }))
            out += after.remove(b.loc.path).orEmpty()
        }
        after.values.forEach { out += it }
        return out.joinToString("") { it + "\n" }
    }

    private fun raw(l: Line) = if (l.name == null) l.uri else "${l.uri} ${l.name}"

    // ── starred ──

    const val STARS_QUERY = "SELECT ?f { ?f a <https://gitlab.gnome.org/GNOME/nautilus#File> ; <https://gitlab.gnome.org/GNOME/nautilus#starred> true }"

    /** The file:// links in the query tool's answer (one to a line). */
    fun starsIn(answer: String): List<File> = answer.lines().map { it.trim() }.filter { it.startsWith("file://") }.mapNotNull(::fileOf).distinct()

    /**
     * What is starred in GNOME's Files. The database is read from a copy, so a running Files never finds it locked.
     * Null when it couldn't be asked just now (the last answer then stands); empty where Files keeps none.
     */
    fun readStars(dir: File, scratch: File): List<File>? {
        if (!File(dir, "meta.db").isFile) return emptyList()
        return runCatching {
            scratch.mkdirs()
            dir.listFiles().orEmpty().filter { it.isFile && !it.name.endsWith("-shm") }.forEach { it.copyTo(File(scratch, it.name), overwrite = true) }
            if (!File(dir, "meta.db-wal").exists()) File(scratch, "meta.db-wal").delete()
            File(scratch, "meta.db-shm").delete()
            listOf(listOf("tinysparql", "query", "-d", scratch.absolutePath, STARS_QUERY), listOf("tracker3", "sparql", "-d", scratch.absolutePath, "-q", STARS_QUERY))
                .firstNotNullOfOrNull { cmd -> runCatching {
                    val p = ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.DISCARD).start()
                    val text = p.inputStream.bufferedReader().readText()
                    if (p.waitFor() == 0) starsIn(text) else null
                }.getOrNull() }
        }.getOrNull()
    }
}
