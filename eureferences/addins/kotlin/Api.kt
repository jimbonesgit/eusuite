// eureferences' rules for the Word and Google Docs add-ons (docs/EUREFERENCES.md "The add-ons"): the core's own
// EditorRules, compiled to JavaScript, asked in JSON exactly as euoffice's helper is asked over its pipe. No second
// copy of any rule lives in the add-ons' pages: they hand over the document's text and Zotero's field codes, and show
// and carry out what comes back. In the root package so that a page calls eureferences.ask(…) and nothing longer.
@file:OptIn(ExperimentalJsExport::class)

import com.eumeter.eureferences.Arrangement
import com.eumeter.eureferences.Carried
import com.eumeter.eureferences.CslJson
import com.eumeter.eureferences.CslStyle
import com.eumeter.eureferences.EditorRules
import com.eumeter.eureferences.Json
import com.eumeter.eureferences.ListLibrary
import com.eumeter.eureferences.ReferenceLibrary
import com.eumeter.eureferences.StyleAbout
import com.eumeter.eureferences.StyleFiles
import com.eumeter.eureferences.Styles
import com.eumeter.eureferences.XmlTree

private var library: ReferenceLibrary = ListLibrary(emptyList())
private var libraryName = ""
private var arranged = Arrangement()
private val shipped = HashMap<String, String>(); private val picked = LinkedHashMap<String, String>(); private val locales = LinkedHashMap<String, String>()
private var listed: List<StyleAbout>? = null
private val styles = Styles(object : StyleFiles {
    override fun all() = listed ?: (picked.entries.mapNotNull { StyleAbout.of(it.key, it.value, "added") } + shipped.entries.filter { it.key !in picked }.mapNotNull { StyleAbout.of(it.key, it.value, "") }).also { listed = it }
    override fun style(id: String) = picked[id] ?: shipped[id]
    override fun locale(lang: String) = locales[lang]
    override val languages get() = locales.keys.toList()
})
private val rules = EditorRules({ arranged }, { if (shipped.isEmpty() && picked.isEmpty()) null else styles }) { _ -> library to emptyList() }

/** The styles and languages the add-on carries (styles.js): {"styles":{id: csl},"locales":{"en-US": xml}}. */
@JsExport
fun useStyles(json: String) {
    val o = Json.obj(Json.parse(json)) ?: return
    Json.obj(o["styles"])?.forEach { (k, v) -> shipped[k.toString()] = Json.text(v) }; Json.obj(o["locales"])?.forEach { (k, v) -> locales[k.toString()] = Json.text(v) }
    listed = null; styles.forget()
}

/** A .csl file the person picked. Answers {"ok":true,"id":…,"label":…}, or what is wrong with it, with its line. */
@JsExport
fun addStyle(name: String, text: String): String = Json.line(
    try {
        val s = CslStyle.parse(text.removePrefix("\uFEFF")); val id = s.info.id.substringAfterLast('/').removeSuffix(".csl").ifEmpty { name.removeSuffix(".csl") }
        val was = picked[id]; picked[id] = text; listed = null; styles.forget()
        try { mapOf("ok" to true, "id" to id, "label" to styles.hand(id).label) } catch (e: Styles.Unusable) { if (was == null) picked.remove(id) else picked[id] = was; listed = null; styles.forget(); mapOf("ok" to false, "error" to e.message) }
    } catch (e: XmlTree.Bad) { mapOf("ok" to false, "error" to "$name: ${e.message}") }
)

@JsExport
fun forgetStyle(id: String) { picked.remove(id); listed = null; styles.forget() }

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
