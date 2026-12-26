package com.eumeter.eureferences

/**
 * HOW THE PERSON HAS ARRANGED THEIR LIBRARY: folders inside folders, a work in as many of them as they like, tags,
 * notes, files and related works. It stands beside `library.json` in `arrangement.json` and never inside the works, so
 * that file stays the plain CSL-JSON any program reads. Everything here is a value: a change is a new one, which is what
 * makes every change undoable ([Shelf.undo]). Plain Kotlin, also run by the add-ons.
 */
data class Folder(
    val id: String,
    val name: String,
    /** The folder it stands in; "" at the top. Folders of one parent stand in the order of [Arrangement.folders]. */
    val parent: String = "",
    /** A saved search: this folder fills itself with what [find] finds, and nothing is put into it by hand. */
    val find: Find? = null,
)

data class Tag(val name: String, /** It came from Zotero and nobody typed it here. */ val zotero: Boolean = false)

/** A note on a work, as plain text. [html] is Zotero's own note as it came, while the text was not changed here. */
data class Note(val id: String, val text: String, val changed: String = "", val html: String = "", /** Zotero's key of it, or what stands for one. */ val from: String = "")

/**
 * A note that stands alone, of no work: a thought, a plan, a reading list. It may stand in folders and carry tags as a
 * work does. [note].from is Zotero's key of it where it came from there.
 */
data class Loose(val note: Note, val folders: List<String> = emptyList(), val tags: List<String> = emptyList()) {
    /** Every word of it, folded, as search reads it. */
    val words: String by lazy(LazyThreadSafetyMode.PUBLICATION) { " " + Names.fold(note.text + " " + tags.joinToString(" ")) }
    fun says(folded: List<String>): Boolean = folded.all { words.contains(" $it") }
}

/**
 * A file kept somewhere on the device it was linked on, named by its path: never copied, never moved. [hash] names it by
 * its content ([PdfCarry.hash]) once it has been read there, with its [size]: by these a phone asks for it, and what was
 * marked in it follows the file and not the place it stands in.
 */
data class Linked(val path: String, val title: String = "", val from: String = "", val hash: String = "", val size: Long = 0) {
    /** The same file: by what is in it when both say, else by where it came from or stands. */
    fun same(o: Linked): Boolean = (hash.isNotEmpty() && hash == o.hash) || from.ifEmpty { path } == o.from.ifEmpty { o.path }
    val name: String get() = title.ifEmpty { path.trimEnd('/').substringAfterLast('/').substringAfterLast('\\') }
    /** A PDF, by the file itself: Zotero names most of them "Full Text PDF", so the name alone does not say. */
    val pdf: Boolean get() = path.endsWith(".pdf", ignoreCase = true) || title.endsWith(".pdf", ignoreCase = true)
}

/** What is arranged about one work. */
data class About(
    val folders: List<String> = emptyList(),
    val tags: List<Tag> = emptyList(),
    val notes: List<Note> = emptyList(),
    val files: List<Linked> = emptyList(),
    val related: List<String> = emptyList(),
) {
    val isEmpty: Boolean get() = folders.isEmpty() && tags.isEmpty() && notes.isEmpty() && files.isEmpty() && related.isEmpty()
    fun tagged(name: String): Boolean = tags.any { it.name == name }
}

/** What a saved search asks for. Every part that is filled in has to hold. */
data class Find(
    val words: String = "", val tags: List<String> = emptyList(), /** CSL types. */ val types: List<String> = emptyList(),
    val from: Int? = null, val to: Int? = null, /** Only works in this folder, or in one inside it. */ val folder: String = "",
    val withFile: Boolean? = null, val withNote: Boolean? = null,
) {
    val isEmpty: Boolean get() = this == Find()
}

data class Arrangement(
    val folders: List<Folder> = emptyList(),
    val about: Map<String, About> = emptyMap(),
    /** A tag's colour, as "#D4860A"; the order is the person's. */
    val colours: Map<String, String> = emptyMap(),
    /** A work that was merged into another: its id, and the work it is now. */
    val same: Map<String, String> = emptyMap(),
    /** Notes standing alone, newest last. */
    val loose: List<Loose> = emptyList(),
    /**
     * A tag that was renamed: the name it was made under, and the name it has now. Kept so that another device, which
     * still adds the old name to a work, means this tag ([LibrarySync]); a tag never renamed is not in it.
     */
    val names: Map<String, String> = emptyMap(),
    /**
     * A preprint that is one work with its published version: the preprint's id, and where it belongs ([Version]). Both
     * stay whole in `library.json`, each an ordinary item any program reads; only this says they are one. A library from
     * before has none.
     */
    val versions: Map<String, Version> = emptyMap(),
    /** Pairs the person said are two works, not a preprint and its article ([Version.apart]): never proposed again. */
    val apart: Set<String> = emptySet(),
) {
    /** The preprints kept inside [published], in the order they were made one with it. */
    fun preprintsOf(published: String): List<String> = versions.filter { it.value.of == published }.keys.toList()
    fun looseNote(id: String): Loose? = loose.firstOrNull { it.note.id == id }
    /** The note [id] as [l]; null takes it away; one that is not there yet is added. */
    fun withLoose(id: String, l: Loose?): Arrangement = copy(loose = if (l == null) loose.filter { it.note.id != id } else if (looseNote(id) != null) loose.map { if (it.note.id == id) l else it } else loose + l)
    fun of(id: String): About = about[id] ?: NONE
    fun folder(id: String): Folder? = folders.firstOrNull { it.id == id }
    fun inside(parent: String): List<Folder> = folders.filter { it.parent == parent }

    /** [id] and every folder inside it, at any depth. */
    fun within(id: String): Set<String> {
        val out = linkedSetOf(id)
        while (true) { val n = out.size; for (f in folders) if (f.parent in out) out += f.id; if (out.size == n) return out }
    }

    /** "Thesis", "Chapter 1": from the top down to [id]. */
    fun path(id: String): List<String> {
        val out = ArrayList<String>(); var at = folder(id)
        while (at != null && out.size < 60) { out += at.name; at = folder(at.parent) }
        return out.reversed()
    }
    fun byPath(path: List<String>): Folder? {
        var parent = ""; var at: Folder? = null
        for (n in path) { at = folders.firstOrNull { it.parent == parent && it.name == n && it.find == null } ?: return null; parent = at.id }
        return at
    }

    /** Every folder in reading order, each with how deep it stands. [open] says whether one shows what is in it. */
    fun tree(open: (Folder) -> Boolean = { true }): List<Pair<Folder, Int>> {
        val by = folders.groupBy { it.parent }; val out = ArrayList<Pair<Folder, Int>>()
        fun put(p: String, d: Int) { for (f in by[p].orEmpty()) { out += f to d; if (d < 60 && open(f)) put(f.id, d + 1) } }
        put("", 0); return out
    }

    fun with(id: String, a: About): Arrangement = copy(about = if (a.isEmpty) about - id else about + (id to a))
    /** [change] for each of [ids] at once. */
    fun each(ids: Collection<String>, change: (About) -> About): Arrangement {
        val out = LinkedHashMap(about)
        for (i in ids) { val a = change(out[i] ?: NONE); if (a.isEmpty) out.remove(i) else out[i] = a }
        return copy(about = out)
    }

    /** [id] stands inside [parent], before [before] (or last). Nothing is moved into itself. */
    fun move(id: String, parent: String, before: String? = null): Arrangement {
        val f = folder(id) ?: return this
        if (parent.isNotEmpty() && (parent in within(id) || folder(parent) == null)) return this
        if (folder(parent)?.find != null || before == id) return this
        val rest = folders.filter { it.id != id }; val moved = f.copy(parent = parent)
        val at = before?.let { b -> rest.indexOfFirst { it.id == b } } ?: -1
        return copy(folders = if (at < 0) rest + moved else rest.take(at) + moved + rest.drop(at))
    }

    /** Takes folders out with those inside them; the works stay. */
    fun without(id: String): Arrangement {
        val gone = within(id)
        return copy(folders = folders.filter { it.id !in gone }.map { f -> if (f.find?.folder in gone) f.copy(find = f.find!!.copy(folder = "")) else f },
            about = about.mapValues { (_, a) -> if (a.folders.any { it in gone }) a.copy(folders = a.folders - gone) else a }.filterValues { !it.isEmpty },
            loose = loose.map { l -> if (l.folders.any { it in gone }) l.copy(folders = l.folders - gone) else l })
    }

    fun retagged(old: String, new: String): Arrangement = copy(
        names = if (old == new) names else names.filterValues { it != old }.let { rest -> if (new.isEmpty()) rest else rest + names.filterValues { it == old }.mapValues { new } + (if (old in names) emptyMap() else mapOf(old to new)) }.filter { it.key != it.value },
        about = about.mapValues { (_, a) -> if (!a.tagged(old)) a else a.copy(tags = a.tags.mapNotNull { t -> if (t.name != old) t else if (new.isEmpty() || a.tagged(new)) null else Tag(new) }) }.filterValues { !it.isEmpty },
        colours = colours[old]?.let { c -> if (new.isEmpty() || new in colours) colours - old else LinkedHashMap<String, String>().also { m -> for ((k, v) in colours) m[if (k == old) new else k] = if (k == old) c else v } } ?: colours,
        loose = loose.map { l -> if (old !in l.tags) l else l.copy(tags = l.tags.mapNotNull { if (it != old) it else new.takeIf { n -> n.isNotEmpty() } }.distinct()) },
        folders = folders.map { f -> if (f.find == null || old !in f.find.tags) f else f.copy(find = f.find.copy(tags = (if (new.isEmpty()) f.find.tags - old else f.find.tags.map { if (it == old) new else it }).distinct())) })

    /** [from] all become [into], on every work, in every saved search; [into] keeps its own colour, or takes the first there is. */
    fun merged(from: Collection<String>, into: String): Arrangement {
        var a = this; val colour = colours[into] ?: from.firstNotNullOfOrNull { colours[it] }
        for (t in from) if (t != into) a = a.retagged(t, into)
        return if (colour != null && into !in a.colours && a.about.values.any { it.tagged(into) }) a.copy(colours = a.colours + (into to colour)) else a
    }

    // ── as it is written ─────────────────────────────────────────────────

    fun json(): Map<String, Any?> {
        val out = linkedMapOf<String, Any?>("format" to 1)
        out["folders"] = folders.map { f -> linkedMapOf<String, Any?>("id" to f.id, "name" to f.name).also { if (f.parent.isNotEmpty()) it["in"] = f.parent; f.find?.let { q -> it["find"] = find(q) } } }
        if (colours.isNotEmpty()) out["tag-colours"] = colours
        if (same.isNotEmpty()) out["merged"] = same
        if (names.isNotEmpty()) out["tag-names"] = names
        if (versions.isNotEmpty()) out["versions"] = versions.mapValues { it.value.json() }
        if (apart.isNotEmpty()) out["not-versions"] = apart.map { it.split('\t') }
        if (loose.isNotEmpty()) out["notes"] = loose.map { l -> note(l.note).also { if (l.folders.isNotEmpty()) it["folders"] = l.folders; if (l.tags.isNotEmpty()) it["tags"] = l.tags } }
        out["works"] = Json.Entries(about.entries.asSequence().map { it.key to about(it.value) })
        return out
    }

    companion object {
        private val NONE = About()

        fun about(a: About): Map<String, Any?> {
            val o = LinkedHashMap<String, Any?>()
            if (a.folders.isNotEmpty()) o["folders"] = a.folders
            if (a.tags.isNotEmpty()) { val (z, own) = a.tags.partition { it.zotero }; if (own.isNotEmpty()) o["tags"] = own.map { it.name }; if (z.isNotEmpty()) o["zotero-tags"] = z.map { it.name } }
            if (a.notes.isNotEmpty()) o["notes"] = a.notes.map(::note)
            if (a.files.isNotEmpty()) o["files"] = a.files.map { f -> linkedMapOf<String, Any?>("path" to f.path).also { if (f.title.isNotEmpty()) it["title"] = f.title; if (f.from.isNotEmpty()) it["from"] = f.from; if (f.hash.isNotEmpty()) { it["hash"] = f.hash; it["size"] = f.size } } }
            if (a.related.isNotEmpty()) o["related"] = a.related
            return o
        }
        private fun note(n: Note): LinkedHashMap<String, Any?> = linkedMapOf<String, Any?>("id" to n.id, "text" to n.text).also { if (n.changed.isNotEmpty()) it["changed"] = n.changed; if (n.html.isNotEmpty()) it["html"] = n.html; if (n.from.isNotEmpty()) it["from"] = n.from }
        private fun note(o: Map<*, *>): Note = Note(Json.text(o["id"]), Json.text(o["text"]), Json.text(o["changed"]), Json.text(o["html"]), Json.text(o["from"]))
        fun about(v: Any?): About {
            val o = Json.obj(v) ?: return NONE
            return About(texts(o["folders"]), texts(o["tags"]).map { Tag(it) } + texts(o["zotero-tags"]).map { Tag(it, true) },
                Json.list(o["notes"]).mapNotNull { Json.obj(it) }.map(::note),
                Json.list(o["files"]).mapNotNull { Json.obj(it) }.map { Linked(Json.text(it["path"]), Json.text(it["title"]), Json.text(it["from"]), Json.text(it["hash"]).takeIf(PdfCarry::isHash).orEmpty(), Json.text(it["size"]).toDoubleOrNull()?.toLong() ?: 0) }, texts(o["related"]))
        }
        internal fun texts(v: Any?): List<String> = Json.list(v).map { Json.text(it) }.filter { it.isNotEmpty() }
        private fun map(v: Any?): Map<String, String> = Json.obj(v)?.entries?.associate { it.key.toString() to Json.text(it.value) } ?: emptyMap()

        internal fun find(q: Find): Map<String, Any?> {
            val o = LinkedHashMap<String, Any?>()
            if (q.words.isNotEmpty()) o["words"] = q.words; if (q.tags.isNotEmpty()) o["tags"] = q.tags; if (q.types.isNotEmpty()) o["types"] = q.types
            q.from?.let { o["from"] = it }; q.to?.let { o["to"] = it }; if (q.folder.isNotEmpty()) o["folder"] = q.folder
            q.withFile?.let { o["file"] = it }; q.withNote?.let { o["note"] = it }
            return o
        }
        internal fun find(v: Any?): Find? = Json.obj(v)?.let { o -> Find(Json.text(o["words"]), texts(o["tags"]), texts(o["types"]), Json.text(o["from"]).toIntOrNull(), Json.text(o["to"]).toIntOrNull(), Json.text(o["folder"]), o["file"] as? Boolean, o["note"] as? Boolean) }

        fun of(v: Any?): Arrangement {
            val o = Json.obj(v) ?: return Arrangement()
            val folders = Json.list(o["folders"]).mapNotNull { Json.obj(it) }.map { Folder(Json.text(it["id"]), Json.text(it["name"]), Json.text(it["in"]), find(it["find"])) }.filter { it.id.isNotEmpty() }.distinctBy { it.id }
            val ids = folders.map { it.id }.toSet()
            // a folder whose parent is not there stands at the top rather than nowhere
            return Arrangement(folders.map { if (it.parent.isEmpty() || it.parent in ids) it else it.copy(parent = "") },
                Json.obj(o["works"])?.entries?.associateTo(LinkedHashMap()) { it.key.toString() to about(it.value) } ?: emptyMap(), map(o["tag-colours"]), map(o["merged"]),
                Json.list(o["notes"]).mapNotNull { Json.obj(it) }.map { Loose(note(it), texts(it["folders"]).filter { f -> f in ids }, texts(it["tags"])) }.filter { it.note.id.isNotEmpty() && it.note.text.isNotEmpty() }.distinctBy { it.note.id }, map(o["tag-names"]),
                Json.obj(o["versions"])?.entries?.mapNotNull { (k, v) -> Version.of(v)?.let { k.toString() to it } }?.toMap() ?: emptyMap(),
                Json.list(o["not-versions"]).map { texts(it) }.filter { it.size == 2 }.map { Version.apart(it[0], it[1]) }.toSet())
        }
    }
}

/** A work and its place in the library, as search and a list read them. */
class Placed(val csl: Map<String, Any?>, val work: Work, val about: About) {
    val id: String = Json.text(csl["id"])
    /** Every word there is about it, folded: names, every field, tags and notes. */
    val words: String by lazy(LazyThreadSafetyMode.PUBLICATION) { " " + Names.fold(text()) }
    // What it is held against others by, and whether it is a preprint: found once for as long as the work stands as it is. Looked for again
    // after every answer, they were most of the seconds an answer took among five thousand works (the seventh walk, 6).
    internal val side: Same.Side by lazy(LazyThreadSafetyMode.PUBLICATION) { Same.Side(csl, work) }
    val sign: PreprintSign? by lazy(LazyThreadSafetyMode.PUBLICATION) { Preprints.sign(csl) }
    internal val arxiv: Pair<String, String>? by lazy(LazyThreadSafetyMode.PUBLICATION) { Preprints.arxiv(csl) }
    private fun text(): String {
        val sb = StringBuilder()
        fun put(v: Any?) { when (v) { is String -> sb.append(v).append(' '); is Map<*, *> -> for ((k, x) in v) if (k != "custom") put(x); is List<*> -> v.forEach(::put); is Number -> sb.append(Json.text(v)).append(' '); else -> {} } }
        for ((k, v) in csl) if (k != "id" && k != "custom" && k != "type") put(v)
        for (t in about.tags) sb.append(t.name).append(' ')
        for (n in about.notes) sb.append(n.text).append(' ')
        for (f in about.files) sb.append(f.name).append(' ')
        return sb.toString()
    }

    /**
     * Whether each of [folded] is in it: anywhere in a word ("erosion" is found by "rosion"), but for a single letter, which must begin
     * one, and for a phrase (typed in quotes, [split]), which must stand as those words in that order.
     */
    fun says(folded: List<String>): Boolean = Finding.says(words, folded)
    /** Whether each of [folded] begins a word of it: those come first in a list that was searched. */
    fun starts(folded: List<String>): Boolean = Finding.starts(words, folded)

    companion object {
        /** What was typed, as folded words; what stands between quotes is one of them, spaces and all: a phrase. */
        fun split(query: String): List<String> {
            if (query.none { it == '"' || it == '“' || it == '”' || it == '„' }) return Names.fold(query).split(' ').filter { it.isNotEmpty() }
            val out = ArrayList<String>(); val rest = StringBuilder(); var i = 0
            for (m in QUOTED.findAll(query)) { rest.append(query, i, m.range.first).append(' '); i = m.range.last + 1; Names.fold(m.groupValues[1]).takeIf { it.isNotEmpty() }?.let { out += it } }
            rest.append(query, i, query.length)
            return Names.fold(rest.toString()).split(' ').filter { it.isNotEmpty() } + out
        }
        private val QUOTED = Regex("[\"“”„]([^\"“”„]*)[\"“”„]?")

        /** The test a saved search stands for; made once and asked of every work. */
        fun test(q: Find, a: Arrangement): (Placed) -> Boolean {
            val words = split(q.words); val inside = if (q.folder.isEmpty()) null else a.within(q.folder); val types = q.types.toSet()
            return { p ->
                (types.isEmpty() || Json.text(p.csl["type"]) in types) && (q.from == null || (p.work.year ?: Int.MIN_VALUE) >= q.from) && (q.to == null || (p.work.year ?: Int.MAX_VALUE) <= q.to) &&
                    q.tags.all(p.about::tagged) && (inside == null || p.about.folders.any { it in inside }) &&
                    (q.withFile == null || q.withFile == p.about.files.isNotEmpty()) && (q.withNote == null || q.withNote == p.about.notes.isNotEmpty()) && p.says(words)
            }
        }
        /** Works in [folder] (and, when asked, in those inside it), or what the saved search finds. */
        fun test(folder: Folder, a: Arrangement, inside: Boolean): (Placed) -> Boolean {
            folder.find?.let { return test(it, a) }
            val all = if (inside) a.within(folder.id) else setOf(folder.id)
            return { p -> p.about.folders.any { it in all } }
        }
    }
}

/**
 * THE ONE RULE BY WHICH ANYTHING TYPED FINDS ANYTHING NAMED: works, folders, tags, wherever a field says "Find" or "Search".
 * What is typed is folded ([Names.fold]) and split into words ([Placed.split]; quotes make a phrase). A name has it when
 * every word is in it: anywhere inside a word ("ediment" finds "Sediment cores"), but for a single letter, which must begin
 * a word, and a phrase, which must stand as those words in that order. Names where the words BEGIN a word come first.
 */
object Finding {
    /** What was typed, as the words to look for. */
    fun words(typed: String): List<String> = Placed.split(typed)
    /** [text]: folded words, each with a space before it (as [of] makes them). */
    fun says(text: String, words: List<String>): Boolean = words.all { if (it.length < 2 || ' ' in it) text.contains(" $it") else text.contains(it) }
    fun starts(text: String, words: List<String>): Boolean = words.all { text.contains(" $it") }
    /** A name as [says] reads it; worked out once for each name (a list of thousands is asked again at every letter). */
    fun of(name: String): String = memo[name] ?: run { if (memo.size > 60_000) memo.clear(); (" " + Names.fold(name)).also { memo[name] = it } }
    private val memo = Platform.sharedMap<String, String>()
    fun has(name: String, words: List<String>): Boolean = words.isEmpty() || says(of(name), words)
    /** Those of [all] that have every word, in their order, the ones where each word begins a word first. */
    fun <T> pick(all: List<T>, words: List<String>, name: (T) -> String): List<T> {
        if (words.isEmpty()) return all
        val first = ArrayList<T>(); val rest = ArrayList<T>()
        for (x in all) { val t = of(name(x)); if (says(t, words)) (if (starts(t, words)) first else rest).add(x) }
        return if (rest.isEmpty()) first else first + rest
    }
}

/**
 * Works that stand here twice, or may (docs/EUREFERENCES.md "The library"), by the one rule there is ([Same.judge]).
 */
object Doubles {
    /** [sure]: each of them is certainly each other of them, and "Merge all" may take them. Else they are only likely, and each is the person's to settle. */
    class Group(val works: List<Placed>, val sure: Boolean)

    /** Every group of two or more, the sure ones first, each in the order given. [apart]: pairs the person said are two works ([Version.apart]), never shown again. */
    /** [asked]: pairs a file was asked about ([Shelf.questions]), which stand here whatever their names are shared by. */
    fun groups(works: List<Placed>, apart: Set<String> = emptySet(), asked: Collection<Pair<String, String>> = emptyList()): List<Group> {
        val by = HashMap<String, ArrayList<Int>>(works.size * 4); val side = arrayOfNulls<Same.Side>(works.size)
        for ((i, p) in works.withIndex()) { val s = p.side; side[i] = s; for (n in s.names()) by.getOrPut(n) { ArrayList(1) } += i }
        val said = HashMap<Long, Same.Is>()
        fun judged(i: Int, j: Int): Same.Is { val a = minOf(i, j); val b = maxOf(i, j); return said.getOrPut(a.toLong() * works.size + b) {
            if (apart.isNotEmpty() && Version.apart(works[a].id, works[b].id) in apart) Same.Is.TWO else Same.judge(side[a]!!, side[b]!!).let { j -> if (j != Same.Is.SAME && side[a]!!.title == side[b]!!.title && Same.entry(works[a].csl) == Same.entry(works[b].csl)) Same.Is.SAME else j } } }
        val same = ArrayList<IntArray>(); val maybe = ArrayList<IntArray>(); val seen = HashSet<Long>()
        for ((n, l) in by) { if (l.size < 2 || Same.crowded(n, l.size)) continue
            for (x in l.indices) for (y in x + 1 until l.size) { val i = l[x]; val j = l[y]; if (!seen.add(i.toLong() * works.size + j)) continue
                when (judged(i, j)) { Same.Is.SAME -> same += intArrayOf(i, j); Same.Is.MAYBE -> maybe += intArrayOf(i, j); Same.Is.TWO -> {} } } }
        // a group is sure only while every one of it is the same as every other: a poor record that fits two unlike works joins neither to the other
        val home = HashMap<Int, ArrayList<Int>>()
        for (e in same.sortedWith(compareBy({ it[0] }, { it[1] }))) { val a = home[e[0]] ?: arrayListOf(e[0]); val b = home[e[1]] ?: arrayListOf(e[1]); if (a === b) continue
            if (a.all { i -> b.all { j -> judged(i, j) == Same.Is.SAME } }) { a += b; for (i in a) home[i] = a } else maybe += e }
        if (asked.isNotEmpty()) { val at = works.withIndex().associate { it.value.id to it.index }; for ((x, y) in asked) { val i = at[x] ?: continue; val j = at[y] ?: continue; if (i != j && Version.apart(x, y) !in apart && judged(i, j) == Same.Is.TWO) { said[minOf(i, j).toLong() * works.size + maxOf(i, j)] = Same.Is.MAYBE; maybe += intArrayOf(i, j) } else if (i != j && judged(i, j) == Same.Is.MAYBE && seen.add(minOf(i, j).toLong() * works.size + maxOf(i, j))) maybe += intArrayOf(i, j) } }
        // A likely group holds only works each of which may be EVERY other in it (the sixth walk, 6: a record without its volume had
        // volumes 1, 2 and 3 in one group, and "Keep this one" put two of them in the bin). So a work may stand in several.
        val near = HashMap<Int, LinkedHashSet<Int>>(); for (e in maybe) { near.getOrPut(e[0]) { LinkedHashSet() } += e[1]; near.getOrPut(e[1]) { LinkedHashSet() } += e[0] }
        for (g in home.values) for (i in g) near[i]?.let { l -> l += g.filter { it != i && near[it] != null } }
        val open = ArrayList<List<Int>>(); val shown = HashSet<Long>(); fun pair(i: Int, j: Int) = minOf(i, j).toLong() * works.size + maxOf(i, j)
        for (e in maybe.sortedWith(compareBy({ minOf(it[0], it[1]) }, { maxOf(it[0], it[1]) }))) { if (home[e[0]] != null && home[e[0]] === home[e[1]] || !shown.add(pair(e[0], e[1]))) continue
            val g = arrayListOf(e[0], e[1]); for (k in near.getValue(e[0])) if (k !in g && g.all { k in near[it].orEmpty() && judged(it, k) != Same.Is.TWO }) g += k
            for (x in g) for (y in g) if (x < y) shown += pair(x, y); open += g.sorted() }
        return home.values.distinctBy { it[0] }.map { it.sorted() }.sortedBy { it[0] }.map { g -> Group(g.map { works[it] }, true) } + open.distinct().sortedWith(compareBy({ it[0] }, { it[1] })).map { g -> Group(g.map { works[it] }, false) }
    }
    /** The works of every group, sure or not. */
    fun of(works: List<Placed>): List<List<Placed>> = groups(works).map { it.works }

    /** [into] with what only [others] know: a field it lacks, and everything arranged about them. */
    fun merged(into: Placed, others: List<Placed>): Pair<Map<String, Any?>, About> {
        val csl = LinkedHashMap(into.csl); var a = into.about; val gone = (others.map { it.id } + into.id).toSet()
        for (o in others) {
            for ((k, v) in o.csl) if (k != "custom" && k != "id" && k !in csl && v != null && v != "") csl[k] = v
            // (each note keeps a name of its own: two that are called alike are still two)
            val taken = a.notes.mapTo(HashSet()) { it.id }
            a = About((a.folders + o.about.folders).distinct(), (a.tags + o.about.tags).distinctBy { it.name }, a.notes + o.about.notes.filter { n -> a.notes.none { it.text == n.text } }.map { n -> val i = generateSequence(n.id) { it + "x" }.first(taken::add); if (i == n.id) n else n.copy(id = i) },
                (a.files + o.about.files).distinctBy { it.path }, (a.related + o.about.related).distinct())
        }
        return csl to a.copy(related = a.related.filter { it !in gone })
    }
}
