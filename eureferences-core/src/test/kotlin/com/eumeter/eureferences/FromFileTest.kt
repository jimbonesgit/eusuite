package com.eumeter.eureferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A work made from a dropped file, by rule: what the file says of itself, else its name. Made-up files only. */
class FromFileTest {
    @Test fun `a PDF that prints its DOI and names its title and authors is an article with them`() {
        val c = FromFile.csl("okafor_2019_tidal.pdf", "Tidal memory in estuarine sediments", "Jane A. Okafor; Bo Lindqvist", "Journal of Coastal Studies 12 (2019) 45-67 https://doi.org/10.5555/made.up.2019.045. Abstract")
        assertEquals("article-journal", c["type"]); assertEquals("10.5555/made.up.2019.045", c["DOI"]); assertEquals("Tidal memory in estuarine sediments", c["title"])
        assertEquals(listOf(mapOf("family" to "Okafor", "given" to "Jane A."), mapOf("family" to "Lindqvist", "given" to "Bo")), c["author"])
        assertEquals(mapOf("date-parts" to listOf(listOf(2019))), c["issued"])
    }

    @Test fun `a title that is the name of the program that made the file is not taken, the file's name is`() {
        for (junk in listOf("Microsoft Word - draft3.docx", "untitled", "paper.pdf", "Slide 1", "")) {
            val c = FromFile.csl("Brandt 2021 Cores_at_depth.pdf", junk, "jbrandt")
            assertEquals(junk, "Brandt 2021 Cores at depth", c["title"]); assertEquals("document", c["type"]); assertNull(c["DOI"]); assertNull("a login is not a name", c["author"])
            assertEquals(mapOf("date-parts" to listOf(listOf(2021))), c["issued"])
        }
    }

    @Test fun `names are read as they are commonly written`() {
        fun who(s: String) = FromFile.people(s).map { "${it["family"]}, ${it["given"]}" }
        assertEquals(listOf("Okafor, Jane", "Lindqvist, Bo"), who("Okafor, Jane and Lindqvist, Bo"))
        assertEquals(listOf("Okafor, Jane", "Lindqvist, Bo"), who("Jane Okafor, Bo Lindqvist"))
        assertEquals(listOf("Okafor, Jane"), who("Okafor, Jane"))
        assertEquals(listOf("Tanaka, Mei", "Brandt, Ole"), who("Mei Tanaka & Ole Brandt"))
        assertEquals(emptyList<String>(), who("scanner"))
    }
}
