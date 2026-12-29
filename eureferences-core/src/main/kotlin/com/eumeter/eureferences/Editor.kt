package com.eumeter.eureferences

import java.io.File

/**
 * EUREFERENCES INSIDE AN EDITOR (2026-12-19, docs/EUREFERENCES.md "In euoffice"). A document open in euoffice is
 * checked, cited into and restyled by these rules, never by a second copy of them in the editor's page: the page
 * hands over what the editor gives it (the body as Markdown, the live citations' codes) and gets back what to show
 * and what to write. The answers say WHERE in words, never in offsets the editor cannot use: a stretch of text with
 * enough of its paragraph around it to be found once ([Anchor]).
 *
 * The library is the window's own ([Shelf] in [dir], only ever read here) and, when the request says so, the person's
 * Zotero on this computer, read through [zotero] exactly as the window reads it. Nothing is written anywhere. The
 * questions themselves are answered by [EditorRules], which the Word and Google Docs add-ons run too, compiled to
 * JavaScript, with a library the person picks in the add-on.
 */
class EditorDesk(private val dir: File, private val zotero: ZoteroFetch = ZoteroLocal, private val now: () -> Long = System::currentTimeMillis) {
    private var shelfStamp = -1L
    private var shelf: ListLibrary = ListLibrary(emptyList())
    private var shelfProblem: String? = null
    private var zoteroLib: ZoteroLibrary? = null
    private var zoteroAt = 0L
    private var merged: Pair<Any, ListLibrary>? = null

    private var arranged = Arrangement()
    private val styles = Styles(StyleFolder(dir) { _, _ -> throw IllegalStateException("the editor never writes") })
    private val rules = EditorRules({ arranged }, { styles }, ::library)

    /**
     * What the page asked, answered ([EditorRules]). Never throws: anything unforeseen is said in [error]. A check
     * may name a Word document's [path] instead of handing over its text: a document too long for the editor to hand
     * over is read from its file as last saved.
     */
    fun answer(req: Map<String, Any?>): Map<String, Any?> = try {
        val path = Json.text(req["path"]).ifEmpty { null }
        if (Json.text(req["op"]) == "check" && path != null) {
            val f = File(path)
            if (!f.isFile || !f.name.lowercase().endsWith(".docx")) mapOf("ok" to false, "error" to "Only a Word document (.docx) can be read from its file.")
            else rules.answer(req - "path" - "md" + ("text" to WordFile.read(f.readBytes()).text))
        } else if (Json.text(req["op"]) in setOf("restyle", "publish") && path != null) {
            // WHAT ITS CITATIONS READ AS IS IN ITS FILE AS LAST SAVED, each field's own text: the exact answer to whose words they are
            // (docs/EUREFERENCES.md "Whose words a citation's are"), WHERE THE FILE CAN BE HELD TO SPEAK OF THE CITATIONS NOW OPEN:
            // - a citation is known by what its code says (its works, what was last written), not by how the code is spelt: blanks
            //   and "\/" differ between the file and the open document (the ninth walk, 2a);
            // - one that stands as often in the file as in the open document is taken in its order. Standing more or less often
            //   (a copy deleted or made since the save), the file says which words stand only where all its copies read alike;
            // - one that is not in the file was put in since, or the file is another document's: the text is asked about it;
            // - a file that cannot be read, that holds none of the open citations, or that cannot say which copy is which,
            //   answers nothing, and the text answers for all of them.
            fun key(code: String): String = (LiveField.citation(code) ?: LiveField.citation("ADDIN " + code.trim()))?.let { Json.line(it.json) } ?: squeezed(code)
            val f = File(path); val read = if (f.isFile && f.name.lowercase().endsWith(".docx")) runCatching { WordFile.read(f.readBytes()) }.getOrNull() else null
            val shown = runCatching { read?.citations?.groupBy({ key(it.field.code.toString()) }, { it.shown }) }.getOrNull()
            val keys = Json.list(req["codes"]).map { key(Json.text(it)) }; val often = keys.groupingBy { it }.eachCount()
            val unsure = shown == null || keys.none { it in shown } || often.any { (k, n) -> shown[k].let { l -> l != null && l.size != n && l.map(HandWords::squash).distinct().size > 1 } }
            // (and where there is no text either, nothing can be known: said, and nothing written)
            val text = Json.text(req["md"]).isNotBlank() || Json.text(req["text"]).isNotBlank()
            if (unsure) rules.answer(req - "path" + ("blind" to !text)) else { val met = HashMap<String, Int>()
                val now = keys.map { k -> val l = shown!![k].orEmpty(); val n = met.merge(k, 1, Int::plus)!! - 1; if (l.size == often[k]) l[n] else l.firstOrNull().orEmpty() }
                // (one that is not in the file, and no text to ask about it: it cannot be known whose its words are)
                rules.answer(req - "path" + ("now" to now) + ("blind" to (!text && now.any { it.isBlank() }))) }
        } else rules.answer(req)
    } catch (e: Exception) {
        mapOf("ok" to false, "error" to "Something went wrong in eureferences itself (${e.javaClass.simpleName}${e.message?.let { ": $it" }.orEmpty()}).")
    }

    private fun squeezed(code: String) = code.trim().removePrefix("ADDIN ").trim()

    // ── the library ──────────────────────────────────────────────────────

    /** The library to use now, and plain words about anything that could not be read. */
    private fun library(req: Map<String, Any?>): Pair<ReferenceLibrary, List<String>> {
        val notes = ArrayList<String>()
        val file = File(dir, "library.json")
        val stamp = listOf(file, File(dir, "arrangement.json")).fold(0L) { n, f -> n * 31 + if (f.exists()) f.lastModified() xor f.length() else 0L }
        if (stamp != shelfStamp) {
            shelfStamp = stamp
            try { Shelf(dir) { _, _ -> throw IllegalStateException("the editor never writes the library") }.let { shelf = it.library(); arranged = it.arrangement }; shelfProblem = null }
            catch (e: Shelf.Damaged) { shelf = ListLibrary(emptyList()); shelfProblem = e.message }
        }
        shelfProblem?.let { notes += it }
        if (req["zotero"] != true) return shelf to notes
        try {
            val z = zoteroLib
            if (z == null) { zoteroLib = ZoteroLibrary.open(zotero); zoteroAt = now() }
            else if (now() - zoteroAt > 120_000) { z.refresh(); zoteroAt = now() }
        } catch (e: ZoteroUnavailable) { notes += (e.message ?: "Zotero could not be read.") }
        val z = zoteroLib ?: return shelf to notes
        val key = shelf to z.works()
        merged?.let { if (it.first == key) return it.second to notes }
        val ids = shelf.works().mapNotNull { Json.text(shelf.source(it)?.get("id")).ifEmpty { null } }.toSet()
        // (one of Zotero's that is here already, by its address, or certainly the same work under one DOI; a chapter under its book's DOI is not)
        val dois = shelf.works().filter { it.doi.isNotEmpty() }.groupBy { normalDoi(it.doi) }
        fun side(l: ReferenceLibrary, w: Work) = Same.Side(l.source(w) ?: CslJson.item(w), w)
        val extra = z.works().filter { w -> val id = Json.text(z.source(w)?.get("id")); id !in ids && z.addresses(w).none { ZoteroAddress.names(it) && shelf.at(it) != null } && (w.doi.isEmpty() || dois[normalDoi(w.doi)].orEmpty().none { Same.judge(side(shelf, it), side(z, w)) == Same.Is.SAME }) }
        val lib = shelf.with(extra.map { it to (z.source(it) ?: CslJson.item(it)) })
        merged = key to lib
        return lib to notes
    }
}

