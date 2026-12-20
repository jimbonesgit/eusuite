package com.eumeter.eureferences.shared

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.eumeter.common.SafeFile
import com.eumeter.eureferences.DocumentReport
import com.eumeter.eureferences.Formatter
import com.eumeter.eureferences.Json
import com.eumeter.eureferences.LiveField
import com.eumeter.eureferences.Matcher
import com.eumeter.eureferences.Names
import com.eumeter.eureferences.Shelf
import com.eumeter.eureferences.Style
import com.eumeter.eureferences.Styled
import com.eumeter.eureferences.Work
import com.eumeter.eureferences.WordChange
import com.eumeter.eureferences.WordFile
import com.eumeter.eureferences.ZoteroFetch
import com.eumeter.eureferences.ZoteroLibrary
import com.eumeter.eureferences.ZoteroLocal
import com.eumeter.eureferences.ZoteroUnavailable
import com.eumeter.look.EuChips
import com.eumeter.look.EuListMemory
import java.io.File
import java.time.Instant
import java.util.concurrent.Executor

/** The newest Back that is enabled: Escape in a window, Android's Back on a phone. */
interface Backs { @androidx.compose.runtime.Composable fun Register(enabled: Boolean, onBack: () -> Unit) }

/** What only the device does: a window on a computer, a phone; tests put their own in. */
interface Side {
    /** A phone: no Zotero beside it, no dropping, and a file is put where the person says AFTER it is written ([written]). */
    val phone: Boolean get() = false
    /** [file] is written; [said] gets the words for where it went, once it is there. */
    fun written(file: File, said: (String) -> Unit) = said("Written to ${file.path}")
    /** The system's own dialog; [done] is called on the window's thread, with nothing when the person backed out. */
    fun pickFiles(title: String, several: Boolean, done: (List<File>) -> Unit)
    fun saveFile(title: String, suggested: File, done: (File?) -> Unit)
    fun copy(plain: String, html: String?)
    /** A web address, or a file, in whatever program the person uses for it. */
    fun open(address: String)
}

/** One row of the list: the work, and what search reads of it. */
class Row(val item: Shelf.Item) {
    val work: Work get() = item.work
    val id: String get() = item.id
    internal val hay: String = " " + Names.fold((work.authors + work.editors).joinToString(" ") { it.family + " " + it.given } + " " + (work.year ?: "") + " " + work.title + " " + work.container + " " + work.doi)
    internal val who: String = work.authors.joinToString(" ") { Names.familyCore(it.family) }.ifEmpty { "￿" + Names.fold(work.title) }
}

enum class SortBy { ADDED, YEAR, AUTHOR, TITLE }

/** What a press on one of the document's buttons came to. */
class DocResult(val done: List<String>, val left: List<String>, val file: File?, /** Where it went, in words. */ val where: String? = null) {
    internal fun said(w: String) = DocResult(done, left, file, w)
}

/** A Word document as it stands open on the document page. */
class Doc(val file: File, val word: WordFile, val report: DocumentReport, val broken: Int) {
    val live = word.citations.count { it.live != null }
    val foreign = word.citations.count { it.kind == LiveField.Kind.OTHER }
    val byHand = word.citations.filter { it.changedByHand }.map { it.shown }
    /** Citations standing in the text as plain words: the ones that could be made live. */
    val typed = report.citations.size
    val style: String = word.preferences?.styleName.orEmpty()
    val carried = word.library().works().size
}

/**
 * EVERYTHING THE WINDOW HOLDS. The library's file is touched on one thread of its own ([work]), never the window's;
 * what the screens read is set on the window's thread ([ui]). [zotero] is asked only by [fromZotero], which only a
 * press of "From Zotero" calls.
 */
class Store(val dir: File, val side: Side, private val work: Executor, private val ui: Executor, private val zotero: ZoteroFetch = ZoteroLocal) {
    val chips = EuChips()
    var rows by mutableStateOf<List<Row>>(emptyList()); private set
    var ready by mutableStateOf(false); private set
    /** The library's file cannot be read: why. Nothing is written while this stands. */
    var damaged by mutableStateOf<String?>(null); private set
    /** What is being done, for a person; null when nothing is. */
    var busy by mutableStateOf<String?>(null); private set
    /** What the last bringing in came to. */
    var brought by mutableStateOf<Shelf.Brought?>(null)
    var problem by mutableStateOf<String?>(null)
    var doc by mutableStateOf<Doc?>(null); private set
    var docResult by mutableStateOf<DocResult?>(null)
    /** A document handed to the window (dropped, or named at the start): the document page opens. */
    var docAsked by mutableStateOf(0); private set
    var importAsked by mutableStateOf(0); private set

    // touched on [work] only
    private var shelf: Shelf? = null
    private var lastBrought: List<Map<String, Any?>> = emptyList()

    private val prefs = File(dir, "settings.json")
    private var kept: Map<String, Any?> = runCatching { Json.obj(Json.parse(prefs.readText()))!!.entries.associate { it.key.toString() to it.value } }.getOrDefault(emptyMap())
    val memory: EuListMemory = EuListMemory.of({ Json.text(kept[it]).ifEmpty { null } }, ::keepPref)
    var style by mutableStateOf(Style.entries.firstOrNull { it.name == Json.text(kept["style"]) } ?: Style.APA7); private set
    fun takeStyle(s: Style) { style = s; keepPref("style", s.name) }
    private fun keepPref(k: String, v: String) {
        kept = kept + (k to v)
        val all = kept
        work.execute { runCatching { dir.mkdirs(); SafeFile.writeText(prefs, Json.write(all)) } }
    }

    init {
        work.execute {
            try { shelf = Shelf(dir) { f, t -> SafeFile.writeText(f, t) }; show() }
            catch (e: Shelf.Damaged) { ui.execute { damaged = e.message; ready = true } }
        }
    }

    private fun show(then: () -> Unit = {}) {
        val s = shelf ?: return
        val old = rows.associateBy { it.id }
        val now = s.all().map { i -> old[i.id]?.takeIf { it.item === i } ?: Row(i) }
        ui.execute { rows = now; ready = true; then() }
    }

    private fun run(what: String, body: (Shelf) -> Unit) {
        busy = what; problem = null
        work.execute {
            try {
                val s = shelf
                if (s == null) ui.execute { problem = damaged ?: "The library is not open." } else body(s)
            } catch (e: ZoteroUnavailable) { ui.execute { problem = e.message } }
            catch (e: WordFile.NotWord) { ui.execute { problem = "That is not a Word document this program can read: ${e.message}" } }
            catch (e: Json.Bad) { ui.execute { problem = "The file could not be read (${e.message}). Nothing was changed." } }
            catch (e: java.io.IOException) { ui.execute { problem = "That did not work: ${e.message ?: "the file could not be read or written"}. Nothing was changed." } }
            // anything not foreseen is said too: a button that does nothing is the worst answer
            catch (e: Throwable) { ui.execute { problem = "Something went wrong in eureferences itself (${e.javaClass.simpleName}${e.message?.let { m -> ": $m" }.orEmpty()})." } }
            finally { ui.execute { busy = null } }
        }
    }

    private fun now() = Instant.now().toString().substringBefore('.').removeSuffix("Z") + "Z"

    // ── bringing in ──────────────────────────────────────────────────────

    private fun take(s: Shelf, items: List<Map<String, Any?>>, again: Boolean = false) {
        lastBrought = items
        val b = s.bringIn(items, now(), again)
        show { brought = b }
    }

    fun fromZotero() { brought = null; run("Reading your Zotero library…") { s -> take(s, ZoteroLibrary.open(zotero).items()) } }

    fun fromFiles(files: List<File>) {
        if (files.isEmpty()) return
        brought = null
        run(if (files.size == 1) "Reading ${files[0].name}…" else "Reading ${files.size} files…") { s ->
            take(s, files.flatMap { f ->
                if (f.length() > 200L * 1024 * 1024) throw java.io.IOException("${f.name} is too large to be a library")
                Shelf.itemsOf(f.name, f.readText())
            })
        }
    }

    fun fromText(text: String) { if (text.isNotBlank()) { brought = null; run("Reading…") { s -> take(s, Shelf.itemsOf("", text)) } } }

    /** Words shared from another app (a reference, BibTeX): brought in, on the page that says what came of it. */
    fun sharedText(text: String) { importAsked++; fromText(text) }

    /** What the last bringing in left out because it was deleted here. */
    fun bringBackDeleted() { brought = null; run("Bringing them back…") { s -> take(s, lastBrought, again = true) } }

    // ── the works ────────────────────────────────────────────────────────

    /** Typed ([id] null) or changed; [done] gets the id it is kept under. */
    fun keep(id: String?, w: Work, done: (String) -> Unit) = run("Keeping it…") { s -> val i = s.keep(id, w, now()); show { done(i.id) } }

    fun remove(ids: Set<String>) = run("Deleting…") { s ->
        val before = s.remove(ids)
        show { chips.offer(if (ids.size == 1) "Deleted" else "${ids.size} works deleted") { run("Putting back…") { it.putBack(before); show() } } }
    }

    /** [ending] is the name offered; the ending the person gives decides (json or bib). */
    fun export(ids: Set<String>?, ending: String = "json") {
        val name = if (ids?.size == 1) rows.firstOrNull { it.id in ids }?.work?.let { (it.authors.firstOrNull()?.family?.let(Names::familyFull) ?: "work") + (it.year ?: "") } ?: "work" else "references"
        side.saveFile("Export for another program (.json or .bib)", File(home(), "$name.$ending")) { picked ->
            if (picked == null) return@saveFile
            val to = if (picked.extension.lowercase() in setOf("json", "bib", "bibtex")) picked else File(picked.path + ".json")
            // the ending was added after the dialog asked about the name without it
            if (to != picked && to.exists()) { problem = "${to.name} is there already; choose another name. Nothing was written."; return@saveFile }
            if (to.canonicalFile.parentFile == dir.canonicalFile) { problem = "That folder is where eureferences keeps its own library. Choose another."; return@saveFile }
            run("Writing ${to.name}…") { s -> SafeFile.writeText(to, s.export(to.name, ids)); ui.execute { side.written(to) { chips.say(it) } } }
        }
    }

    fun shown(query: String, sort: SortBy, ascending: Boolean): List<Row> {
        val words = Names.fold(query).split(' ').filter { it.isNotEmpty() }
        val some = if (words.isEmpty()) rows else rows.filter { r -> words.all { r.hay.contains(" $it") } }
        val up = when (sort) {
            // [rows] are newest first, and works that came together keep the order they had
            SortBy.ADDED -> return if (ascending) some.reversed() else some
            SortBy.YEAR -> compareBy<Row> { it.work.year ?: Int.MIN_VALUE }
            SortBy.AUTHOR -> compareBy { it.who }
            SortBy.TITLE -> compareBy { Names.fold(it.work.title) }
        }
        return some.sortedWith(if (ascending) up else up.reversed())
    }

    fun copy(s: Styled, what: String) { side.copy(s.text, html(listOf(s))); chips.say("$what copied") }
    fun copy(s: String, what: String) { side.copy(s, null); chips.say("$what copied") }

    /** Several works as one bracket, "(Okafor et al., 2019; Tanaka, 2018)"; a numbered style has no numbers outside a document. */
    fun citationOf(works: List<Work>): String {
        val w = if (style.numeric) works else works.sortedBy(Formatter::sortKey)
        return Formatter.bracket(w.mapIndexed { i, x -> Formatter.inText(x, style, i + 1) }, style)
    }
    fun listOf(works: List<Work>): List<Styled> = (if (style.numeric) works else works.sortedBy(Formatter::sortKey)).mapIndexed { i, w -> Formatter.entryStyled(w, style, if (style.numeric) i + 1 else null) }
    fun copyCitation(works: List<Work>) = copy(citationOf(works), "Citation")
    fun copyList(works: List<Work>) { val l = listOf(works); side.copy(l.joinToString("\n") { it.text }, html(l)); chips.say(if (l.size == 1) "Entry copied" else "${l.size} entries copied") }

    // ── a Word document ──────────────────────────────────────────────────

    fun openDoc(f: File) {
        docAsked++; docResult = null
        run("Reading ${f.name}…") {
            val word = WordFile.read(f.readBytes())
            val d = Doc(f, word, Matcher.check(word.text, null), word.mended().second)
            ui.execute { doc = d }
        }
    }
    fun closeDoc() { doc = null; docResult = null; problem = null }

    /** [change] of the open document, always into a file of another name: the original is never written over. */
    private fun writeDoc(suffix: String, what: String, change: (Shelf, WordFile) -> WordChange) {
        val d = doc ?: return
        docResult = null
        run(what) { s ->
            val c = change(s, d.word)
            if (c.done.isEmpty()) { ui.execute { docResult = DocResult(emptyList(), c.left, null) }; return@run }
            val bytes = c.file.bytes()
            val free = generateSequence(1) { it + 1 }.map { File(d.file.absoluteFile.parentFile, d.file.nameWithoutExtension + " " + suffix + (if (it == 1) "" else " $it") + ".docx") }.first { !it.exists() }
            ui.execute {
                side.saveFile("Save the new document", free) { picked ->
                    if (picked == null) return@saveFile
                    val to = if (picked.extension.lowercase() == "docx") picked else File(picked.path + ".docx")
                    when {
                        to.canonicalFile == d.file.canonicalFile -> problem = "That is the document itself. Choose another name: it is never written over."
                        to != picked && to.exists() -> problem = "${to.name} is there already; choose another name. Nothing was written."
                        else -> run("Writing ${to.name}…") { SafeFile.write(to, bytes); ui.execute { docResult = DocResult(c.done, c.left, to); side.written(to) { w -> docResult = docResult?.takeIf { it.file == to }?.said(w) ?: docResult } } }
                    }
                }
            }
        }
    }
    fun makeLive() = writeDoc("live", "Finding each citation's work…") { s, w -> w.linked(if (s.size == 0) w.library() else s.library(), style) }
    fun restyle(to: Style) = writeDoc(to.label, "Writing it in ${to.label}…") { _, w -> w.restyled(to) }
    fun mend() = writeDoc("mended", "Mending…") { _, w -> w.mended().let { (f, n) -> WordChange(f, if (n == 0) emptyList() else listOf("$n citation${if (n == 1) "" else "s"} mended"), emptyList()) } }

    /** Files dropped on the window, or named when it was started: a Word document to its page, anything else into the library. */
    fun handed(files: List<File>) {
        val (word, other) = files.filter { it.isFile }.partition { it.extension.lowercase() == "docx" }
        word.firstOrNull()?.let(::openDoc)
        if (other.isNotEmpty()) { importAsked++; fromFiles(other) }
    }

    companion object {
        fun home() = File(System.getProperty("user.home").orEmpty().ifEmpty { "/" })
        private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        fun html(l: List<Styled>): String = l.joinToString("") { s -> "<p>" + s.runs().joinToString("") { (t, i) -> if (i) "<i>${esc(t)}</i>" else esc(t) } + "</p>" }
    }
}
