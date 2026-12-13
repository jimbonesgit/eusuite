package com.eumeter.desk

import java.io.File

/**
 * WHAT KIND A FILE IS, BY ITS NAME, the way the desktop itself decides it: the
 * freedesktop shared-mime-info tables (`/usr/share/mime/globs2`, with the
 * person's own in ~/.local/share/mime first), read once into memory.
 *
 * A listing used to ask `Files.probeContentType` about every file: on Linux
 * that looks the name up in two other tables and knows few kinds ("Open
 * with…" then found no apps for a .md or an .epub).
 *
 * The tables' text is passed in, so tests need no system; [system] reads this computer's.
 *
 * ONE TABLE FOR THE FAMILY'S DESKTOP APPS (2026-12-13; it was eufiles' own): eufiles' listings asked this
 * table while its pinned and starred files asked Java's small one, euview and eusync's sending asked
 * `Files.probeContentType`, so the same file could be three kinds depending on where it was met, and the
 * default program followed whichever was asked.
 */
class MimeTable(globs2: List<String>, subclasses: List<String> = emptyList(), aliases: List<String> = emptyList()) {
    private class Hit(val weight: Int, val mime: String)

    private val exact = HashMap<String, Hit>()
    private val suffix = HashMap<String, Hit>()
    private val others = ArrayList<Triple<Regex, Boolean, Hit>>()
    private val parents = HashMap<String, MutableList<String>>()
    private val aliasOf = HashMap<String, String>()

    init {
        for (line in globs2) {
            if (line.isEmpty() || line[0] == '#') continue
            val p = line.split(':')
            if (p.size < 3) continue
            val hit = Hit(p[0].toIntOrNull() ?: continue, p[1])
            val glob = p[2]
            val cs = p.getOrNull(3)?.split(',')?.contains("cs") == true
            val plain = glob.none { it == '*' || it == '?' || it == '[' }
            fun keep(m: HashMap<String, Hit>, k: String) { val was = m[k]; if (was == null || was.weight < hit.weight) m[k] = hit }
            when {
                plain -> keep(exact, if (cs) glob else glob.lowercase())
                glob.startsWith("*.") && glob.drop(1).none { it == '*' || it == '?' || it == '[' } -> keep(suffix, if (cs) glob.drop(1) else glob.drop(1).lowercase())
                else -> others += Triple(regexOf(glob, cs), cs, hit)
            }
        }
        subclasses.forEach { l -> l.trim().split(' ').takeIf { it.size == 2 }?.let { (c, p) -> parents.getOrPut(c) { mutableListOf() } += p } }
        aliases.forEach { l -> l.trim().split(' ').takeIf { it.size == 2 }?.let { (a, m) -> aliasOf[a] = m } }
    }

    private fun regexOf(glob: String, cs: Boolean): Regex {
        val sb = StringBuilder()
        var i = 0
        while (i < glob.length) {
            val c = glob[i]
            val end = if (c == '[') glob.indexOf(']', i + 1) else -1
            when {
                c == '*' -> sb.append(".*")
                c == '?' -> sb.append('.')
                end > 0 -> { sb.append(glob.substring(i, end + 1)); i = end }
                else -> sb.append(Regex.escape(c.toString()))
            }
            i++
        }
        return if (cs) Regex(sb.toString()) else Regex(sb.toString(), RegexOption.IGNORE_CASE)
    }

    /** The kind [name] has by its name alone, or null when the tables don't know it. */
    fun of(name: String): String? {
        val low = name.lowercase()
        (exact[name] ?: exact[low])?.let { return it.mime }
        // the longest ending wins (".tar.gz" before ".gz"), the name's own case before any
        var dot = name.indexOf('.')
        while (dot >= 0) {
            (suffix[name.substring(dot)] ?: suffix[low.substring(dot)])?.let { return it.mime }
            dot = name.indexOf('.', dot + 1)
        }
        return others.filter { it.first.matches(name) }.maxByOrNull { it.third.weight }?.third?.mime
    }

    /** [mime] and the kinds it is a kind of, nearest first ("text/markdown", "text/plain"); octet-stream, everything's parent, left out. */
    fun lineage(mime: String): List<String> {
        val out = LinkedHashSet<String>()
        val queue = ArrayDeque(listOf(aliasOf[mime] ?: mime))
        while (queue.isNotEmpty()) {
            val m = queue.removeFirst()
            if (m == "application/octet-stream" && out.isNotEmpty() || !out.add(m)) continue
            queue += parents[m].orEmpty().map { aliasOf[it] ?: it }
            if (m.startsWith("text/") && m != "text/plain") queue += "text/plain"
        }
        // an old name an app may still declare
        aliasOf.filterValues { it == out.first() }.keys.forEach { out += it }
        if (mime !in out) out += mime
        return out.toList()
    }

    companion object {
        val system: MimeTable by lazy {
            val dataHome = System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() } ?: (System.getProperty("user.home") + "/.local/share")
            val dirs = (System.getenv("XDG_DATA_DIRS")?.takeIf { it.isNotBlank() } ?: "/usr/local/share:/usr/share").split(':').filter { it.isNotBlank() }
            // the first said of a weight is kept, so the person's own folder is read first
            fun read(n: String) = (listOf(dataHome) + dirs + "/usr/share").distinct().flatMap { d -> runCatching { File(d, "mime/$n").readLines() }.getOrDefault(emptyList()) }
            MimeTable(read("globs2"), read("subclasses"), read("aliases"))
        }
    }
}
