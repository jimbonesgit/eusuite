package com.eumeter.euview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LibraryZoteroRulesTest {
    private fun r(u: String, at: Long = 0) = Recent(u, u, null, null, at)

    @Test fun recentGoesToFrontOnceAndIsCapped() {
        val list = listOf(r("a"), r("b"), r("c"))
        assertEquals(listOf("b", "a", "c"), LibraryRules.addRecent(list, r("b")).map { it.uri })
        val capped = LibraryRules.addRecent(list, r("d"), cap = 3)
        assertEquals(listOf("d", "a", "b"), capped.map { it.uri })
        assertEquals(listOf("c"), LibraryRules.dropped(list, capped).map { it.uri })
    }

    @Test fun placeAddedOnce() {
        val p = Place("t", "T", 1)
        assertEquals(1, LibraryRules.addPlace(listOf(p), p.copy(addedAt = 2)).size)
    }

    @Test fun storagePaths() {
        assertEquals(listOf("storage", "ABCD1234", "paper.pdf"), ZoteroRules.storagePath("ABCD1234", 0, "storage:paper.pdf"))
        assertEquals(listOf("papers", "x.pdf"), ZoteroRules.storagePath("K", 2, "attachments:papers/x.pdf"))
        assertNull(ZoteroRules.storagePath("K", 2, "/home/someone/x.pdf"))
        assertNull(ZoteroRules.storagePath("K", 3, null))
    }

    @Test fun yearsAndCreators() {
        assertEquals("2019", ZoteroRules.year("2019-03-00 March 2019"))
        assertEquals("", ZoteroRules.year(null))
        assertEquals("Smith & Jones", ZoteroRules.creatorsLine(listOf("Smith", "Jones")))
        assertEquals("Smith et al.", ZoteroRules.creatorsLine(listOf("Smith", "Jones", "Lee")))
    }

    @Test fun noteText() {
        assertEquals("Title\nOne & two\n• a\n• b",
            ZoteroRules.noteText("<div><h1>Title</h1><p>One &amp; two</p><ul><li>a</li><li>b</li></ul></div>"))
    }

    @Test fun bibtex() {
        val bib = """
            @comment{ignored}
            @article{smith2020,
              title = {The {Great} Walrus},
              author = {Smith, Jane and Doe, John},
              year = 2020,
              journal = "Seas",
              file = {Full Text PDF:files/12/Smith - 2020.pdf:application/pdf}
            }
            @book{lee, title={Second}, author={Ann Lee}}
        """.trimIndent()
        val e = ZoteroRules.parseBib(bib)
        assertEquals(2, e.size)
        assertEquals("article", e[0].type)
        assertEquals("The Great Walrus", e[0].fields["title"])
        assertEquals("2020", e[0].fields["year"])
        assertEquals("Seas", e[0].fields["journal"])
        assertEquals(listOf("Smith", "Doe"), ZoteroRules.bibLastNames(e[0].fields["author"]))
        assertEquals(listOf("Lee"), ZoteroRules.bibLastNames(e[1].fields["author"]))
        val f = ZoteroRules.bibFiles(e[0].fields["file"]).single()
        assertEquals("Full Text PDF", f.first)
        assertEquals(listOf("files", "12", "Smith - 2020.pdf"), f.second)
        assertEquals("application/pdf", f.third)
    }

    @Test fun engineMimes() {
        assertEquals("text/javascript", Engines.mimeOf("engines/pdfjs/build/pdf.min.mjs"))
        assertEquals("application/wasm", Engines.mimeOf("x/openjpeg.wasm"))
        assertEquals("application/octet-stream", Engines.mimeOf("cmaps/Adobe-GB1-0.bcmap"))
    }

    @Test fun fieldLabels() {
        assertEquals("Publication title", fieldLabel("publicationTitle"))
        assertEquals("URL", fieldLabel("url"))
    }
}
