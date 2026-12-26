package com.eumeter.euinstaller.core

import org.json.JSONArray
import org.json.JSONObject

/**
 * THE STORE'S PAGES (docs/EUINSTALLER.md, "The store"; store/README.md for how one is written). The signed list names
 * eu-store.json by its SHA-256, and eu-store.json names every picture by its own, so nothing is shown that the family's
 * key did not vouch for. Plain Kotlin, tested on the JVM.
 */
data class Picture(val file: String, val where: String, val caption: String, val width: Int, val height: Int, val size: Long, val sha256: String,
    /** Where its file is, when that is not where the public release's are (a page that came with an early build). */
    val base: String? = null)
data class Titled(val title: String, val text: String)
data class News(val date: String, val items: List<String>)

data class StorePage(
    val app: String, val line: String, val about: List<String>, val platforms: List<String>,
    /** What it does, under headings. */
    val groups: List<Pair<String, List<Titled>>>,
    /** Every way a person can make it theirs. */
    val custom: List<Titled>,
    /** What it does more with another app of the family (title: that app). */
    val together: List<Titled>,
    val internet: String, val account: String, val system: String, val permissions: List<Titled>,
    val notYet: List<String>, val source: String, val builtOn: String,
    val shots: List<Picture>, val news: List<News>, val icon: Picture?,
)

data class StoreBook(
    /** The order shown, under headings. Never alphabetical. */
    val sections: List<Pair<String, List<String>>>,
    val pages: Map<String, StorePage>,
) {
    val order: List<String> get() = sections.flatMap { it.second }
    fun pictures(): List<Picture> = pages.values.flatMap { it.shots + listOfNotNull(it.icon) }
}

object StoreReader {
    const val MOST_BYTES = 4L shl 20
    /** No picture of the store is larger (store/build.py). */
    const val MOST_PICTURE = 400_000L
    private val NAME = Regex("[a-z0-9]+-[a-z0-9-]+\\.webp")

    /** The pages in [json], when it is the file the list names; null otherwise. A page that is not whole is left out. */
    fun read(json: ByteArray, named: ListedFile): StoreBook? {
        if (json.size.toLong() != named.size || Family.sha256(json) != named.sha256) return null
        return parse(json)
    }

    fun parse(json: ByteArray): StoreBook? = runCatching {
        val d = JSONObject(String(json, Charsets.UTF_8))
        if (d.optInt("format") != 1) return null
        val pages = d.getJSONArray("apps").objects().mapNotNull { runCatching { page(it) }.getOrNull() }.associateBy { it.app }
        StoreBook(d.optJSONArray("sections").objects().map { it.getString("title") to it.optJSONArray("apps").strings().filter(pages::containsKey) }.filter { it.second.isNotEmpty() }, pages)
    }.getOrNull()

    private fun page(o: JSONObject): StorePage {
        val needs = o.optJSONObject("needs") ?: JSONObject()
        return StorePage(
            app = o.getString("app"), line = o.getString("line"), about = o.optJSONArray("about").strings(), platforms = o.optJSONArray("platforms").strings(),
            groups = o.optJSONArray("groups").objects().map { it.getString("title") to it.optJSONArray("items").titled("title", "text") },
            custom = o.optJSONArray("custom").titled("title", "text"), together = o.optJSONArray("together").titled("app", "text"),
            internet = needs.optString("internet"), account = needs.optString("account"), system = needs.optString("system"),
            permissions = needs.optJSONArray("permissions").titled("name", "why"),
            notYet = o.optJSONArray("notyet").strings(), source = o.optString("source"), builtOn = o.optString("builton"),
            shots = o.optJSONArray("shots").objects().mapNotNull(::picture),
            news = o.optJSONArray("new").objects().map { News(it.getString("date"), it.optJSONArray("items").strings()) },
            icon = o.optJSONObject("icon")?.let(::picture),
        )
    }

    private fun picture(o: JSONObject): Picture? = Picture(
        o.optString("file"), o.optString("where"), o.optString("caption"), o.optInt("width"), o.optInt("height"), o.optLong("size"), o.optString("sha256"),
    ).takeIf { NAME.matches(it.file) && it.width in 1..8000 && it.height in 1..8000 && it.size in 1..MOST_PICTURE && Regex("[0-9a-f]{64}").matches(it.sha256) }

    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
    private fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else (0 until length()).map { optString(it) }.filter { it.isNotBlank() }
    private fun JSONArray?.titled(a: String, b: String): List<Titled> = objects().map { Titled(it.optString(a), it.optString(b)) }
}

/**
 * THE STORE'S FILES ON THIS DEVICE: its pages and pictures, each kept under its SHA-256 in [dir] and fetched with [get]
 * only when it is not there. A picture no page names any more is deleted when a new book is taken. Blocking.
 */
class StoreShelf(private val dir: java.io.File, private val get: (url: String, most: Long) -> ByteArray) {
    /** The pages the list names; null when there are none or they cannot be had (the apps are still listed without them). */
    fun book(ix: FamilyIndex): StoreBook? {
        val public = read(ix)
        val early = ix.early?.let(::read)
        val book = if (early == null) public else withEarly(public, early, ix)
        if (book == null) return null
        val keep = book.pictures().map { it.sha256 }.toSet() + listOfNotNull(ix.store?.sha256, ix.early?.store?.sha256)
        dir.listFiles()?.forEach { if (it.name !in keep) it.delete() }
        return book
    }

    private fun read(ix: FamilyIndex): StoreBook? {
        val named = ix.store ?: return null
        return StoreReader.read(file(ix.base, named.file, named.size, named.sha256) ?: return null, named)
    }

    fun picture(base: String, p: Picture): ByteArray? = file(p.base ?: base, p.file, p.size, p.sha256)

    private fun file(base: String, name: String, size: Long, sum: String): ByteArray? {
        val kept = java.io.File(dir, sum)
        runCatching { if (kept.isFile) kept.readBytes().takeIf { Family.sha256(it) == sum }?.let { return it } }
        val bytes = runCatching { get(base + name, size) }.getOrNull() ?: return null
        if (bytes.size.toLong() != size || Family.sha256(bytes) != sum) return null
        runCatching { dir.mkdirs(); val t = java.io.File(dir, "$sum.${Thread.currentThread().id}.tmp"); t.writeBytes(bytes); if (!t.renameTo(kept)) t.delete() }
        return bytes
    }
}

/** The public pages, but an app offered as an early build has the page that came with that build, its pictures too. */
internal fun withEarly(public: StoreBook?, early: StoreBook, ix: FamilyIndex): StoreBook? {
    val apps = (ix.phone.filter { it.early != null }.map { it.app } + ix.computer.filter { it.early != null }.map { it.app }).toSet()
    val base = ix.early?.base ?: return public
    val pages = early.pages.filterKeys { it in apps }.mapValues { (_, p) -> p.copy(shots = p.shots.map { it.copy(base = base) }, icon = p.icon?.copy(base = base)) }
    if (public == null) return if (pages.isEmpty()) null else StoreBook(early.sections.map { s -> s.first to s.second.filter(pages::containsKey) }.filter { it.second.isNotEmpty() }, pages)
    // an app there is only an early build of comes under its own heading, after the ones there
    val added = early.sections.map { s -> s.first to s.second.filter { it in pages && it !in public.order } }.filter { it.second.isNotEmpty() }
    val sections = public.sections.map { s -> s.first to s.second + added.filter { it.first == s.first }.flatMap { it.second } } + added.filter { a -> public.sections.none { it.first == a.first } }
    return StoreBook(sections, public.pages + pages)
}
