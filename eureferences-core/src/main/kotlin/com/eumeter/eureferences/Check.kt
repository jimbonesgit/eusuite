package com.eumeter.eureferences

import java.io.File
import kotlin.system.exitProcess

private const val USAGE = "usage: CheckKt <text file> [library.bib|.json|.ris | --zotero] [--style=apa|harvard|chicago|mla|vancouver|ieee] [--numbers=square|round|superscript] [--entries]"

/**
 * The check from a terminal:
 *
 *     java -cp … com.eumeter.eureferences.CheckKt <text file> [library.bib|.json|.ris | --zotero]
 *         [--style=apa|harvard|chicago|mla|vancouver|ieee] [--numbers=square|round|superscript] [--entries]
 *
 * Prints what the citations and the reference list of the text say about each other and, with a library, the
 * corrections it would propose. It reads; it never changes the file. It touches no network, with one exception
 * the person has to ask for by name: `--zotero` reads the library from their own Zotero on this computer
 * (localhost only, see [ZoteroLibrary]). Without that word no connection of any kind is opened.
 */
fun main(args: Array<String>) {
    val result = runCheck(args)
    if (result.err.isNotEmpty()) System.err.println(result.err)
    print(result.out)
    if (result.code != 0) exitProcess(result.code)
}

/** What a run of the check came to: the exit code, what goes to the terminal, and what goes to its error line. */
class CheckResult(val code: Int, val out: String, val err: String = "")

/**
 * [main] without the terminal, so that it can be tested. [zotero] is only ever called when `--zotero` is among
 * [args]; tests pass fixtures.
 */
fun runCheck(args: Array<String>, zotero: ZoteroFetch = ZoteroLocal): CheckResult {
    val files = args.filter { !it.startsWith("--") }
    val live = "--zotero" in args
    val known = setOf("--zotero", "--entries")
    args.firstOrNull { it.startsWith("--") && it !in known && !it.startsWith("--style=") && !it.startsWith("--numbers=") }?.let { return CheckResult(2, "", "unknown option: $it\n$USAGE") }
    if (files.isEmpty() || files.size > 2) return CheckResult(2, "", USAGE)
    if (live && files.size == 2) return CheckResult(2, "", "one library at a time: a library file or --zotero, not both\n$USAGE")
    val styleName = args.firstOrNull { it.startsWith("--style=") }?.substringAfter('=') ?: "apa"
    val style = Style.of(styleName) ?: return CheckResult(2, "", "unknown style: $styleName")
    val numbersName = args.firstOrNull { it.startsWith("--numbers=") }?.substringAfter('=')
    val numbers = numbersName?.let { NumberForm.of(it) ?: return CheckResult(2, "", "unknown way to write numbers: $it") }
    val text = File(files[0]).readText()
    val library: ReferenceLibrary? = when {
        live -> try { ZoteroLibrary.open(zotero) } catch (e: ZoteroUnavailable) { return CheckResult(1, "", e.message ?: "Zotero could not be read.") }
        else -> files.getOrNull(1)?.let { ListLibrary.load(File(it)) }
    }
    val sb = StringBuilder()
    if ("--entries" in args) sb.append(entriesText(text))
    sb.append(checkText(text, library, style, numbers, if (live) "Zotero library" else "Library"))
    return CheckResult(0, sb.toString())
}

/** With --entries: every entry of the list as the fields it was read into, to see what the rules made of it. */
fun entriesText(text: String): String {
    val section = RefList.find(text) ?: return "No reference list found.\n\n"
    val sb = StringBuilder()
    for (e in RefList.entries(text, section)) {
        val w = e.work
        sb.append("${e.index + 1}. [${e.shape}] ${e.raw}\n")
        fun line(name: String, value: String) { if (value.isNotEmpty()) sb.append("     $name: $value\n") }
        line("label", e.label?.toString() ?: "")
        line("authors", w.authors.joinToString("; ") { if (it.given.isEmpty()) it.family else "${it.family}, ${it.given}" } + if (w.etAl) " et al." else "")
        line("editors", w.editors.joinToString("; ") { if (it.given.isEmpty()) it.family else "${it.family}, ${it.given}" })
        line("year", (w.year?.toString() ?: "") + w.yearSuffix); line("title", w.title); line("in", w.container)
        line("volume", w.volume); line("issue", w.issue); line("pages", w.pages); line("edition", w.edition)
        line("publisher", listOf(w.place, w.publisher).filter { it.isNotEmpty() }.joinToString(": ")); line("doi", w.doi); line("url", w.url)
    }
    return sb.append('\n').toString()
}

/** What [main] prints, as a string so that it can be tested. */
fun checkText(text: String, library: ReferenceLibrary?, style: Style, numbers: NumberForm? = null, libraryName: String = "Library"): String {
    val report = Matcher.check(text, library)
    val sb = StringBuilder(report.toText())
    if (library == null) return sb.toString()
    val edits = Corrections.propose(text, library, style, numbers)
    sb.append("\n$libraryName: ${library.works().size} works. Proposed corrections in ${style.label} style (${edits.size}); nothing has been changed.\n")
    fun one(s: String) = s.trim().replace(Regex("\\s*\\n\\s*"), " ⏎ ").let { if (it.length > 160) it.take(157) + "…" else it }
    for (e in edits) {
        sb.append("  line ${report.lineOf(e.start)}: ")
        if (e.oldText.isEmpty()) sb.append("add  ${one(e.newText)}") else sb.append("${one(e.oldText)}\n      →  ${one(e.newText)}")
        sb.append("\n      (${e.reason})\n")
    }
    return sb.toString()
}
