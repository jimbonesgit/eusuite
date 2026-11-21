package com.eumeter.ui.note

/**
 * MULTI-PAGE NOTES — one document, split on `## ` headings.
 *
 * A standing note can hold several pages (the phone shows them as tabs).
 * The stored form is plain markdown: each page is a `## name` heading
 * followed by its content, so a device that knows nothing about pages still
 * reads a sensible document. These two functions are the ONLY definition of
 * that format, shared by both platforms; a second copy would be a second
 * way to split a note.
 */
data class NotePage(val name: String, val content: String)

fun parsePages(markdown: String): List<NotePage> {
    if (markdown.isBlank()) return listOf(NotePage("", ""))

    val lines = markdown.lines()
    val headingIndices = lines.indices.filter { lines[it].startsWith("## ") }

    if (headingIndices.isEmpty()) return listOf(NotePage("", markdown))

    return buildList {
        val beforeFirst = lines.take(headingIndices.first()).joinToString("\n").trim()
        if (beforeFirst.isNotBlank()) add(NotePage("", beforeFirst))

        headingIndices.forEachIndexed { i, headIdx ->
            val name = lines[headIdx].removePrefix("## ").trim()
            val end = if (i + 1 < headingIndices.size) headingIndices[i + 1] else lines.size
            val content = lines.subList(headIdx + 1, end).joinToString("\n").trim()
            add(NotePage(name, content))
        }
    }.ifEmpty { listOf(NotePage("", "")) }
}

fun buildDoc(pages: List<NotePage>): String = buildString {
    pages.forEachIndexed { i, page ->
        if (page.name.isNotBlank()) append("## ${page.name}\n")
        if (page.content.isNotBlank()) append(page.content)
        if (i < pages.lastIndex) append("\n\n")
    }
}

/**
 * OPENING IS LOOKING (docs/EUFILES_RECORD_OPS.md §7.5; Jim, 2026-11-21: a note
 * "opens a new version of it, there isnt even a session going"). [parsePages] →
 * [buildDoc] is not the identity — a page's blank lines are trimmed, and other
 * writers (the desktop, an older build) store `## Page\n\ntext` — so an editor
 * that compared its rebuilt text with the stored text called an UNTOUCHED note
 * changed, and leaving it saved a new version. Two documents are the same note
 * when they read the same through the editor's own pages.
 */
fun sameDoc(a: String, b: String): Boolean = a == b || buildDoc(parsePages(a)) == buildDoc(parsePages(b))
