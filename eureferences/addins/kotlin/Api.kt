// eureferences' rules for the Word and Google Docs add-ons (docs/EUREFERENCES.md "The add-ons"): the core's own
// EditorRules, compiled to JavaScript, asked in JSON exactly as euoffice's helper is asked over its pipe. No second
// copy of any rule lives in the add-ons' pages: they hand over the document's text and Zotero's field codes, and show
// and carry out what comes back. In the root package so that a page calls eureferences.ask(…) and nothing longer.
@file:OptIn(ExperimentalJsExport::class)

import com.eumeter.eureferences.Arrangement
import com.eumeter.eureferences.Carried
import com.eumeter.eureferences.CslJson
import com.eumeter.eureferences.EditorRules
import com.eumeter.eureferences.Json
import com.eumeter.eureferences.ListLibrary
import com.eumeter.eureferences.ReferenceLibrary

private var library: ReferenceLibrary = ListLibrary(emptyList())
private var libraryName = ""
private var arranged = Arrangement()
private val rules = EditorRules({ arranged }) { _ -> library to emptyList() }

/**
 * Takes the library from a file the person picked: its [name] (the ending says BibTeX, CSL-JSON or RIS) and its
 * [text]. Answers {"ok":true,"works":n} or {"ok":false,"error":"…"} in plain words; the library in use is kept
 * when the new one cannot be read.
 */
@JsExport
fun useLibrary(name: String, text: String): String = Json.line(
    try {
        val lib = ListLibrary.of(name, text)
        if (lib.works().isEmpty() && text.isNotBlank()) mapOf("ok" to false, "error" to "No works could be read from $name. Export the library as CSL JSON, BibTeX or RIS.")
        else { library = lib; arranged = if (text.trimStart().removePrefix("\uFEFF").trimStart().firstOrNull().let { it == '[' || it == '{' }) Carried.arrangement(CslJson.items(text).mapNotNull { Json.obj(it) }.map { o -> o.entries.associate { it.key.toString() to it.value } }) else Arrangement(); libraryName = name; mapOf("ok" to true, "works" to lib.works().size, "name" to name) }
    } catch (e: Exception) {
        mapOf("ok" to false, "error" to "$name could not be read (${e.message ?: e::class.simpleName}). Export the library as CSL JSON, BibTeX or RIS.")
    }
)

/** Forgets the library: the rules then check a document against its own list alone. */
@JsExport
fun forgetLibrary() { library = ListLibrary(emptyList()); arranged = Arrangement(); libraryName = "" }

/** One question in JSON (op: hello, check, search, cite, restyle, styles), its answer in JSON. Never throws. */
@JsExport
fun ask(request: String): String = Json.line(
    try {
        val req = Json.obj(Json.parse(request))?.entries?.associate { it.key.toString() to it.value }
        if (req == null) mapOf("ok" to false, "error" to "bad request")
        else rules.answer(req).let { if (Json.text(req["op"]) == "hello") it + ("library" to libraryName) else it }
    } catch (e: Exception) {
        mapOf("ok" to false, "error" to "bad request (${e.message})")
    }
)
