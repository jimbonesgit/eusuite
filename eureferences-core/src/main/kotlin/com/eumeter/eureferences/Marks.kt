package com.eumeter.eureferences

import java.io.File

/**
 * WHAT THE PERSON MARKED IN A FILE THEY READ HERE (docs/EUREFERENCES.md "Reading a PDF"): highlights, notes and areas of a
 * page. Kept in `annotations.json` beside the library, a plain file, never inside the PDF: the PDF stays as it came, and
 * Zotero's own storage is never written. A mark that came from Zotero ([from]) is only shown.
 */
data class Mark(
    val id: String,
    /** "highlight", "underline", "note" (a point on the page) or "area" (a rectangle of it). */
    val kind: String,
    /** The page, counted from 0. */
    val page: Int,
    /** Where on the page, each as x, y, width, height in points from the page's top left corner. */
    val rects: List<List<Float>>,
    /** The words under a highlight, as they stand in the file. */
    val text: String = "",
    /** What the person wrote about it. */
    val comment: String = "",
    val colour: String = YELLOW,
    val made: String = "",
    val changed: String = "",
    /** The page's number as printed, when it is known ("323"). */
    val label: String = "",
    /** Zotero's key of it: it is Zotero's, and only shown here. */
    val from: String = "",
    /** [rects] are as Zotero keeps them: x1, y1, x2, y2 counted from the page's bottom left. */
    val up: Boolean = false,
) {
    val theirs: Boolean get() = from.isNotEmpty()
    /** [rects] as x, y, w, h from the top left of a page [height] points high. */
    fun boxes(height: Float): List<List<Float>> = if (!up) rects else rects.filter { it.size >= 4 }.map { r -> listOf(minOf(r[0], r[2]), height - maxOf(r[1], r[3]), kotlin.math.abs(r[2] - r[0]), kotlin.math.abs(r[3] - r[1])) }

    companion object {
        const val YELLOW = "#E0B020"
        /** Colours a mark can have: told apart on a white page, by people who do not tell red from green too. */
        val COLOURS = listOf(YELLOW, "#E0703A", "#D0508C", "#8E6BB0", "#4F82B8", "#3E9A94")
    }
}

/** `annotations.json`: the marks of each work's files. One writer, the same thread as the library's. */
class MarkFile(dir: File, private val save: (File, String) -> Unit) {
    private val file = File(dir, "annotations.json")
    /** By work, then by file ([key]). */
    private var all: Map<String, Map<String, List<Mark>>> = emptyMap()
    /** The file is there and cannot be read: it is never written over. */
    var damaged: String? = null; private set

    init {
        if (file.exists()) try {
            val o = Json.obj(Json.parse(file.readText())) ?: throw Json.Bad("it is not an object")
            all = Json.obj(o["works"])?.entries?.associate { (w, files) -> w.toString() to (Json.obj(files)?.entries?.associate { (f, l) -> f.toString() to Json.list(l).mapNotNull(::read) } ?: emptyMap()) } ?: emptyMap()
        } catch (e: Json.Bad) { damaged = "${file.path} cannot be read (${e.message}). Nothing was changed in it." }
    }

    fun of(work: String, file: String): List<Mark> = all[work]?.get(file) ?: emptyList()
    /** Every file of [work] that has marks. */
    fun of(work: String): Map<String, List<Mark>> = all[work] ?: emptyMap()
    val works: Set<String> get() = all.keys

    /** [m] kept: a new one, or the one of its id changed. */
    fun keep(work: String, file: String, m: Mark) = set(work, file, of(work, file).let { l -> if (l.any { it.id == m.id }) l.map { if (it.id == m.id) m else it } else l + m })
    fun remove(work: String, file: String, id: String) = set(work, file, of(work, file).filter { it.id != id })
    /** What Zotero says of this file now takes the place of what it said before; the person's own marks stay. */
    fun theirs(work: String, file: String, now: List<Mark>) { val l = of(work, file); val next = l.filter { !it.theirs } + now; if (next != l) set(work, file, next) }
    /** What stood under a file's earlier names ([from]) stands under [to] from now on: its content has been read, and names it. */
    fun moved(work: String, from: List<String>, to: String) {
        val files = all[work] ?: return; val old = from.filter { it != to && it in files }; if (old.isEmpty()) return
        val l = merged(of(work, to), old.flatMap { files.getValue(it) })
        all = all + (work to (files - old.toSet())); set(work, to, l)
    }
    /**
     * Marks that came with the library from another device: one that is not here is added, one that is here in an older
     * state is brought up to date, and what was marked here stays. A mark deleted there is not deleted here.
     */
    fun merge(work: String, file: String, theirs: List<Mark>) { val l = of(work, file); val next = merged(l, theirs); if (next != l) set(work, file, next) }
    private fun merged(mine: List<Mark>, more: List<Mark>): List<Mark> {
        val by = LinkedHashMap<String, Mark>(); for (m in mine) by[m.id] = m
        for (m in more) { val was = by[m.id]; if (was == null || m.changed.ifEmpty { m.made } > was.changed.ifEmpty { was.made }) by[m.id] = m }
        return by.values.toList()
    }
    /** The marks in this file are [now] from here on: what the devices that carry the library agreed on ([LibrarySync]). */
    fun put(work: String, file: String, now: List<Mark>) { val l = of(work, file); if (now.toSet() != l.toSet()) set(work, file, now) }
    fun newId(taken: List<Mark>): String = generateSequence { "m-" + (1..8).map { "23456789abcdefghijkmnpqrstuvwxyz"[Platform.randomBelow(32)] }.joinToString("") }.first { i -> taken.none { it.id == i } }

    private fun set(work: String, file: String, l: List<Mark>) {
        if (damaged != null) return
        val sorted = l.sortedWith(compareBy({ it.page }, { it.boxesTop() }))
        val files = (all[work] ?: emptyMap()).let { if (sorted.isEmpty()) it - file else it + (file to sorted) }
        all = if (files.isEmpty()) all - work else all + (work to files)
        this.file.parentFile?.mkdirs()
        save(this.file, Json.write(linkedMapOf("format" to 1, "works" to all.mapValues { (_, f) -> f.mapValues { (_, m) -> m.map(::write) } })))
    }
    private fun Mark.boxesTop(): Float = if (up) -(rects.firstOrNull()?.getOrNull(3) ?: 0f) else rects.firstOrNull()?.getOrNull(1) ?: 0f

    companion object {
        /** A linked file's name in this file: what names its content when that is known (so the marks follow the file to another device), else Zotero's key of it, else its path. */
        fun key(f: Linked): String = f.hash.ifEmpty { f.from.ifEmpty { f.path } }
        /** Every name [f] may have had here, the one it has now first. */
        fun keys(f: Linked): List<String> = listOf(f.hash, f.from, f.path).filter { it.isNotEmpty() }.distinct()

        fun write(m: Mark): Map<String, Any?> = linkedMapOf<String, Any?>("id" to m.id, "kind" to m.kind, "page" to m.page, "rects" to m.rects.map { r -> r.map { (Math.round(it * 100.0) / 100.0) } }).also { o ->
            if (m.text.isNotEmpty()) o["text"] = m.text; if (m.comment.isNotEmpty()) o["comment"] = m.comment; o["colour"] = m.colour
            if (m.label.isNotEmpty()) o["label"] = m.label; if (m.made.isNotEmpty()) o["made"] = m.made; if (m.changed.isNotEmpty()) o["changed"] = m.changed
            if (m.from.isNotEmpty()) o["from"] = m.from; if (m.up) o["from-bottom"] = true
        }
        fun read(v: Any?): Mark? {
            val o = Json.obj(v) ?: return null; val id = Json.text(o["id"]); if (id.isEmpty()) return null
            return Mark(id, Json.text(o["kind"]).ifEmpty { "highlight" }, Json.text(o["page"]).toDoubleOrNull()?.toInt() ?: 0, Json.list(o["rects"]).map { r -> Json.list(r).mapNotNull { Json.text(it).toFloatOrNull() } }.filter { it.size >= 4 },
                Json.text(o["text"]), Json.text(o["comment"]), Json.text(o["colour"]).ifEmpty { Mark.YELLOW }, Json.text(o["made"]), Json.text(o["changed"]), Json.text(o["label"]), Json.text(o["from"]), o["from-bottom"] == true)
        }

        /**
         * One of Zotero's annotations (its local API's `data` of an item of type annotation) as a mark to show. Ink is left
         * out: it is drawn lines, which nothing here draws.
         */
        fun zotero(d: Map<*, *>): Mark? {
            val kind = when (Json.text(d["annotationType"])) { "highlight" -> "highlight"; "underline" -> "underline"; "note", "text" -> "note"; "image" -> "area"; else -> return null }
            val at = runCatching { Json.obj(Json.parse(Json.text(d["annotationPosition"]))) }.getOrNull() ?: return null
            val rects = Json.list(at["rects"]).map { r -> Json.list(r).mapNotNull { Json.text(it).toFloatOrNull() } }.filter { it.size >= 4 }; if (rects.isEmpty()) return null
            return Mark("zotero/" + Json.text(d["key"]), kind, Json.text(at["pageIndex"]).toDoubleOrNull()?.toInt() ?: 0, rects, Json.text(d["annotationText"]), NoteText.plain(Json.text(d["annotationComment"])),
                Json.text(d["annotationColor"]).ifEmpty { Mark.YELLOW }, Json.text(d["dateAdded"]), Json.text(d["dateModified"]), Json.text(d["annotationPageLabel"]), "zotero/" + Json.text(d["key"]), up = true)
        }

        /** The marks of one file as a note: each quotation with its page, and what was written about it. */
        fun asNote(marks: List<Mark>, page: (Mark) -> String): String = marks.filter { it.text.isNotBlank() || it.comment.isNotBlank() }.joinToString("\n\n") { m ->
            val p = page(m).let { if (it.isEmpty()) "" else " (p. $it)" }
            when { m.text.isBlank() -> m.comment.trim() + p; m.comment.isBlank() -> "“${m.text.trim()}”$p"; else -> "“${m.text.trim()}”$p\n${m.comment.trim()}" }
        }
    }
}

/** One letter of a page, where it stands: x and the line it stands on (y) in points from the page's top left. */
class Letter(val text: String, val x: Float, val y: Float, val w: Float, val size: Float)

/**
 * THE WORDS OF ONE PAGE, in the order the file wrote them (which is the order they are read in, columns included, in
 * nearly every PDF): what dragging over a page selects, what a search finds, and where on the page it stands.
 */
class PageText(val width: Float, val height: Float, letters: List<Letter>) {
    val letters: List<Letter> = letters.filter { it.text.isNotEmpty() }
    /** Which line each letter stands in. */
    private val lineOf = IntArray(this.letters.size)
    val lines: Int
    /** The page as one text, and for each of its characters the letter it came from (-1 for a gap put in between). */
    val text: String
    private val from: IntArray

    init {
        var line = 0; val sb = StringBuilder(); val map = ArrayList<Int>()
        var before: Letter? = null
        for ((i, l) in this.letters.withIndex()) {
            val b = before
            if (b != null) {
                val s = maxOf(b.size, l.size)
                val sameLine = kotlin.math.abs(l.y - b.y) <= s * 0.6f && l.x >= b.x - s * 0.5f && l.x - (b.x + b.w) < s * 4f
                if (!sameLine) {
                    line++
                    // a word cut at the line's end is one word again; else a line's end is a space
                    if (sb.isNotEmpty() && sb.last() == '-' && l.text.first().isLowerCase() && sb.length > 1 && sb[sb.length - 2].isLetter()) { sb.setLength(sb.length - 1); map.removeAt(map.size - 1) }
                    else if (sb.isNotEmpty() && !sb.last().isWhitespace() && !l.text.first().isWhitespace()) { sb.append(' '); map += -1 }
                } else if (l.x - (b.x + b.w) > s * 0.18f && !sb.last().isWhitespace() && !l.text.first().isWhitespace()) { sb.append(' '); map += -1 }
            }
            lineOf[i] = line
            for (c in l.text) { sb.append(if (c == '\u00A0' || c == '\t') ' ' else c); map += i }
            before = l
        }
        lines = if (this.letters.isEmpty()) 0 else line + 1
        text = sb.toString(); from = map.toIntArray()
    }

    private fun top(l: Letter) = l.y - l.size * 0.82f
    private fun bottom(l: Letter) = l.y + l.size * 0.24f

    /** The letter under, or nearest to, a point of the page; -1 on a page without words. */
    fun at(x: Float, y: Float): Int {
        var best = -1; var d = Float.MAX_VALUE
        for ((i, l) in letters.withIndex()) {
            val dx = if (x < l.x) l.x - x else if (x > l.x + l.w) x - (l.x + l.w) else 0f
            val dy = if (y < top(l)) top(l) - y else if (y > bottom(l)) y - bottom(l) else 0f
            // a line is long and thin: being on the right line counts for more than being near sideways
            val dist = dx + dy * 3f
            if (dist < d) { d = dist; best = i; if (dist == 0f) break }
        }
        return best
    }

    /** Whether a point stands on a letter (and not in a margin). */
    fun on(x: Float, y: Float): Boolean { val i = at(x, y); if (i < 0) return false; val l = letters[i]; return x >= l.x - l.size && x <= l.x + l.w + l.size && y >= top(l) - l.size * 0.3f && y <= bottom(l) + l.size * 0.3f }

    /** The letters from [a] to [b], whichever comes first: one box for each line they stand in. */
    fun boxes(a: Int, b: Int): List<List<Float>> {
        if (letters.isEmpty() || a < 0 || b < 0) return emptyList()
        val lo = minOf(a, b).coerceIn(0, letters.lastIndex); val hi = maxOf(a, b).coerceIn(0, letters.lastIndex)
        val out = ArrayList<List<Float>>(); var i = lo
        while (i <= hi) {
            val line = lineOf[i]; var x0 = Float.MAX_VALUE; var x1 = -Float.MAX_VALUE; var y0 = Float.MAX_VALUE; var y1 = -Float.MAX_VALUE
            while (i <= hi && lineOf[i] == line) { val l = letters[i]; if (l.text.isNotBlank()) { x0 = minOf(x0, l.x); x1 = maxOf(x1, l.x + l.w); y0 = minOf(y0, top(l)); y1 = maxOf(y1, bottom(l)) }; i++ }
            if (x1 > x0) out += listOf(x0, y0, x1 - x0, y1 - y0)
        }
        return out
    }

    /** The same letters as words, as a person would copy them: lines joined, a word cut at a line's end whole again. */
    fun words(a: Int, b: Int): String {
        if (letters.isEmpty() || a < 0 || b < 0) return ""
        val lo = minOf(a, b); val hi = maxOf(a, b); val s = from.indexOfFirst { it >= lo }; val e = from.indexOfLast { it in 0..hi }
        return if (s < 0 || e < s) "" else text.substring(s, e + 1).replace(Regex("\\s+"), " ").trim()
    }

    /** The whole word around letter [i], as its first and last letter. */
    fun word(i: Int): Pair<Int, Int> {
        if (i !in letters.indices) return i to i
        val at = from.indexOfFirst { it == i }; if (at < 0) return i to i
        fun part(c: Char) = c.isLetterOrDigit() || c == '\'' || c == '’'
        if (!part(text[at])) return i to i
        var s = at; while (s > 0 && part(text[s - 1])) s--
        var e = at; while (e < text.lastIndex && part(text[e + 1])) e++
        return (from.slice(s..e).filter { it >= 0 }.minOrNull() ?: i) to (from.slice(s..e).filter { it >= 0 }.maxOrNull() ?: i)
    }

    /** Every place [query] stands on the page, capitals or not, as first and last letter. */
    fun find(query: String): List<Pair<Int, Int>> {
        val q = query.trim().replace(Regex("\\s+"), " "); if (q.isEmpty()) return emptyList()
        val out = ArrayList<Pair<Int, Int>>(); var i = 0
        while (true) {
            i = text.indexOf(q, i, ignoreCase = true); if (i < 0) break
            val part = from.slice(i until minOf(from.size, i + q.length)).filter { it >= 0 }
            if (part.isNotEmpty()) out += part.min() to part.max()
            i += maxOf(1, q.length)
        }
        return out
    }

    /** A few words around a place found, to show in a list. */
    fun around(hit: Pair<Int, Int>, room: Int = 40): String {
        val s = from.indexOfFirst { it >= hit.first }; val e = from.indexOfLast { it in 0..hit.second }; if (s < 0 || e < s) return ""
        val a = maxOf(0, s - room); val b = minOf(text.length, e + 1 + room)
        return (if (a > 0) "…" else "") + text.substring(a, b).replace(Regex("\\s+"), " ").trim() + (if (b < text.length) "…" else "")
    }
}

/** The number printed on a page of a work's file, as far as it can be told. */
object PageLabel {
    /**
     * Page [index] (from 0) of a file of [count] pages: when the work says "321–340" and the file has as many pages as that
     * (or one more, a cover sheet), the printed number; else the page counted from 1.
     */
    fun of(pages: String, index: Int, count: Int): String {
        val m = Regex("""^\s*(\d+)\s*[-–—]+\s*(\d+)\s*$""").find(pages) ?: return (index + 1).toString()
        val a = m.groupValues[1].toIntOrNull() ?: return (index + 1).toString(); var b = m.groupValues[2].toIntOrNull() ?: return (index + 1).toString()
        // "321-40" is 321 to 340
        if (b < a && m.groupValues[2].length < m.groupValues[1].length) b = (m.groupValues[1].dropLast(m.groupValues[2].length) + m.groupValues[2]).toIntOrNull() ?: b
        val span = b - a + 1
        return when (count) { span -> (a + index).toString(); span + 1 -> if (index == 0) "" else (a + index - 1).toString(); else -> (index + 1).toString() }
    }
}
