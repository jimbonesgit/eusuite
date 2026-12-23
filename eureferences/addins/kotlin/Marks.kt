package com.eumeter.eureferences

/**
 * What the rules name of the PDF side of the library, here for JavaScript. The core's own (Marks.kt, PdfCarry.kt) read
 * and write files, which a page in Word or Google Docs cannot; the rules only pass a library's marks through
 * ([Carried]) and ask whether a word is a file's hash ([Linked]). Each answer is the same as the JVM's: the add-ons'
 * tests hold the two to the same fixtures.
 */
data class Mark(
    val id: String, val kind: String, val page: Int, val rects: List<List<Float>>, val text: String = "", val comment: String = "", val colour: String = YELLOW,
    val made: String = "", val changed: String = "", val label: String = "", val from: String = "", val up: Boolean = false,
) {
    companion object { const val YELLOW = "#E0B020" }
}

object MarkFile {
    fun write(m: Mark): Map<String, Any?> = linkedMapOf<String, Any?>("id" to m.id, "kind" to m.kind, "page" to m.page, "rects" to m.rects.map { r -> r.map { kotlin.math.floor(it * 100.0 + 0.5) / 100.0 } }).also { o ->
        if (m.text.isNotEmpty()) o["text"] = m.text; if (m.comment.isNotEmpty()) o["comment"] = m.comment; o["colour"] = m.colour
        if (m.label.isNotEmpty()) o["label"] = m.label; if (m.made.isNotEmpty()) o["made"] = m.made; if (m.changed.isNotEmpty()) o["changed"] = m.changed
        if (m.from.isNotEmpty()) o["from"] = m.from; if (m.up) o["from-bottom"] = true
    }
    fun read(v: Any?): Mark? {
        val o = Json.obj(v) ?: return null; val id = Json.text(o["id"]); if (id.isEmpty()) return null
        return Mark(id, Json.text(o["kind"]).ifEmpty { "highlight" }, Json.text(o["page"]).toDoubleOrNull()?.toInt() ?: 0, Json.list(o["rects"]).map { r -> Json.list(r).mapNotNull { Json.text(it).toFloatOrNull() } }.filter { it.size >= 4 },
            Json.text(o["text"]), Json.text(o["comment"]), Json.text(o["colour"]).ifEmpty { Mark.YELLOW }, Json.text(o["made"]), Json.text(o["changed"]), Json.text(o["label"]), Json.text(o["from"]), o["from-bottom"] == true)
    }
}

object PdfCarry {
    private val HASH = Regex("[0-9a-f]{32}")
    fun isHash(s: String): Boolean = HASH.matches(s)
}
