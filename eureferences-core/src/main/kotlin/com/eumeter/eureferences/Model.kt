package com.eumeter.eureferences

/**
 * One name on a work. [family] carries its particle as written ("van der Berg"); comparison folds it away
 * (see [Names]). [literal] is a name that is not a person's and must never be split or abbreviated
 * ("World Health Organization").
 */
data class Person(val family: String, val given: String = "", val literal: Boolean = false) {
    /** One string per initial: ["J", "A"] from "John Andrew" or "JA", ["J-P"] from "Jean-Pierre". */
    fun initialList(): List<String> {
        if (literal || given.isBlank()) return emptyList()
        val out = ArrayList<String>()
        for (part in given.trim().split(Regex("[\\s.]+")).filter { it.isNotBlank() }) {
            when {
                // "J.-P." arrives as "J" then "-P": the second half belongs to the first
                part.startsWith("-") && out.isNotEmpty() && part.length > 1 -> out[out.size - 1] = out.last() + "-" + part[1].uppercaseChar()
                part.contains('-') -> out += part.split('-').filter { it.isNotBlank() }.joinToString("-") { it.first().uppercase() }
                // "JA" as Vancouver writes two initials: each capital is one initial
                part.length <= 3 && part.all { it.isUpperCase() } -> part.forEach { out += it.toString() }
                else -> out += part.first().uppercase()
            }
        }
        return out
    }

    /** "J. A." by default; Vancouver asks for "JA" (no dot, no gap), Harvard for "J.A." (no gap). */
    fun initials(dot: String = ".", gap: String = " "): String =
        initialList().joinToString(gap) { one -> one.split('-').joinToString("-") { it + dot } }
}

/**
 * One work, as much of it as is known. Every field may be empty: a reference list read by rule gives what it
 * could find, a library gives more. [key] is the library's own handle (a BibTeX key, a CSL id); [type] is one of
 * "article", "book", "chapter", "thesis", "report", "web" or "" when nobody said.
 */
data class Work(
    val key: String = "",
    val type: String = "",
    val authors: List<Person> = emptyList(),
    /** The source cut its author list short with "et al.", so the list is known to be incomplete. */
    val etAl: Boolean = false,
    val editors: List<Person> = emptyList(),
    val year: Int? = null,
    /** The "a" of 2019a, where a list tells two works of one year apart. */
    val yearSuffix: String = "",
    val title: String = "",
    /** The journal, or the book a chapter sits in. */
    val container: String = "",
    val volume: String = "",
    val issue: String = "",
    val pages: String = "",
    val doi: String = "",
    val url: String = "",
    val publisher: String = "",
    val place: String = "",
    val edition: String = "",
) {
    /** What the formatter needs to know when [type] was never given: told from which fields are filled. */
    fun kind(): String = when {
        type.isNotEmpty() -> type
        container.isNotEmpty() && (publisher.isNotEmpty() || editors.isNotEmpty()) -> "chapter"
        container.isNotEmpty() -> "article"
        else -> "book"
    }

    /** A short line that names the work to a person: "Smith & Jones 2019 — Title". */
    fun label(): String {
        val who = when {
            authors.isEmpty() -> "(no author)"
            authors.size == 1 -> authors[0].family
            authors.size == 2 -> authors[0].family + " & " + authors[1].family
            else -> authors[0].family + " et al."
        }
        val t = if (title.length > 70) title.take(67) + "…" else title
        return who + " " + (year?.toString() ?: "n.d.") + yearSuffix + (if (t.isEmpty()) "" else " — $t")
    }
}

/** DOIs are compared without their resolver prefix and without case, which is how they are defined. */
fun normalDoi(doi: String): String =
    doi.trim().lowercase().removePrefix("https://doi.org/").removePrefix("http://doi.org/")
        .removePrefix("https://dx.doi.org/").removePrefix("http://dx.doi.org/").removePrefix("doi:").trim().trimEnd('.', ',', ';')
