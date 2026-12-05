package com.eumeter.eureferences

import java.io.File
import kotlin.system.exitProcess

/**
 * The check from a terminal:
 *
 *     java -cp … com.eumeter.eureferences.CheckKt <text file> [library.bib|.json|.ris] [--style=apa|harvard|chicago|vancouver|ieee] [--entries]
 *
 * Prints what the citations and the reference list of the text say about each other and, with a library, the
 * corrections it would propose. It reads; it never changes the file and never touches a network.
 */
fun main(args: Array<String>) {
    val files = args.filter { !it.startsWith("--") }
    if (files.isEmpty() || files.size > 2) {
        System.err.println("usage: CheckKt <text file> [library.bib|.json|.ris] [--style=apa|harvard|chicago|vancouver|ieee] [--entries]")
        exitProcess(2)
    }
    val styleName = args.firstOrNull { it.startsWith("--style=") }?.substringAfter('=') ?: "apa"
    val style = Style.of(styleName) ?: run { System.err.println("unknown style: $styleName"); exitProcess(2) }
    val text = File(files[0]).readText()
    val library = files.getOrNull(1)?.let { ListLibrary.load(File(it)) }
    if ("--entries" in args) print(entriesText(text))
    print(checkText(text, library, style))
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
fun checkText(text: String, library: ReferenceLibrary?, style: Style): String {
    val report = Matcher.check(text, library)
    val sb = StringBuilder(report.toText())
    if (library == null) return sb.toString()
    val edits = Corrections.propose(text, library, style)
    sb.append("\nLibrary: ${library.works().size} works. Proposed corrections in ${style.label} style (${edits.size}); nothing has been changed.\n")
    fun one(s: String) = s.trim().replace(Regex("\\s*\\n\\s*"), " ⏎ ").let { if (it.length > 160) it.take(157) + "…" else it }
    for (e in edits) {
        sb.append("  line ${report.lineOf(e.start)}: ")
        if (e.oldText.isEmpty()) sb.append("add  ${one(e.newText)}") else sb.append("${one(e.oldText)}\n      →  ${one(e.newText)}")
        sb.append("\n      (${e.reason})\n")
    }
    return sb.toString()
}
