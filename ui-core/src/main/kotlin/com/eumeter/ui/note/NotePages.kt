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
