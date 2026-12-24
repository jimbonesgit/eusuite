package com.eumeter.eubooks.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a book is called and by whom, by rule (BookNames): placeholders, capitals, the one form of an author's name. */
class BookNamesTest {
    private fun title(said: String, authors: List<String> = emptyList(), contents: String? = null, heading: String? = null, file: String = "book.epub") =
        BookNames.title(said, authors, contents, { heading }, file)

    @Test fun aRealTitleIsTheBooksOwn() {
        assertEquals("Middlemarch" to BookNames.From.BOOK, title("Middlemarch", listOf("George Eliot"), "Something Else", "A Heading"))
        // a short real title is not a placeholder, and one that shares its file's plain name is no leftover
        assertEquals("Emma" to BookNames.From.BOOK, title("Emma", file = "Emma.epub"))
        assertEquals("It" to BookNames.From.BOOK, title("It", listOf("Stephen King")))
    }

    @Test fun testByTestIsAPlaceholder() {
        // Jim's book, 2026-12-23: the package says "test" by "test"; the contents file knows better
        assertEquals("The Salt Road" to BookNames.From.CONTENTS, title("test", listOf("test"), "The Salt Road", "Ignored"))
        // no contents title: the title page's heading
        assertEquals("The Salt Road" to BookNames.From.TITLE_PAGE, title("test", listOf("test"), null, "The Salt Road"))
        // neither: the file's name
        assertEquals("The Salt Road - Mara Venn" to BookNames.From.FILE, title("test", listOf("test"), null, null, "The_Salt_Road_-_Mara_Venn.epub"))
        // a heading that is no title is never taken
        assertEquals("Salt" to BookNames.From.FILE, title("Untitled", emptyList(), null, "Chapter 1", "Salt.epub"))
        assertEquals("Salt" to BookNames.From.FILE, title("", emptyList(), "Table of Contents".takeIf { false }, "Contents", "Salt.epub"))
    }

    @Test fun everyShapeOfPlaceholder() {
        for (t in listOf("", "  ", "test", "TEST", "Test.", "untitled", "Unknown", "[No Title]", "Document", "final_v2.docx", "book.indd", "9781234567890", "3f9a1c0b7e2d4a6f9b1c", "Untitled Document"))
            assertTrue(t, BookNames.placeholder(t))
        for (t in listOf("Testament", "The Test", "Unknown Soldiers", "1984", "Q", "V.", "Document of Surrender"))
            assertFalse(t, BookNames.placeholder(t))
        for (a in listOf("test", "Unknown", "Unknown Author", "admin", "calibre", ""))
            assertTrue(a, BookNames.placeholderAuthor(a))
        assertFalse(BookNames.placeholderAuthor("Anonymous"))
    }

    @Test fun aTitleThatIsOnlyItsAuthorOrItsFilesOddNameGivesWay() {
        assertEquals("Letters" to BookNames.From.CONTENTS, title("Mara Venn", listOf("Mara Venn"), "Letters"))
        // nothing better: it stays what the book says
        assertEquals("Mara Venn" to BookNames.From.BOOK, title("Mara Venn", listOf("Mara Venn")))
        assertEquals("The Salt Road" to BookNames.From.CONTENTS, title("salt_road_final_2019", emptyList(), "The Salt Road", null, "salt_road_final_2019.epub"))
    }

    @Test fun allCapitalsBecomeTitleCase() {
        assertEquals("The Salt Road: A History of the Coast", BookNames.shown("THE SALT ROAD: A HISTORY OF THE COAST"))
        assertEquals("War and Peace", BookNames.shown("WAR AND PEACE"))
        assertEquals("Henry IV, Part II", BookNames.shown("HENRY IV, PART II"))
        assertEquals("NASA and the USA in the Cold War", BookNames.shown("NASA AND THE USA IN THE COLD WAR"))
        assertEquals("O'Brien's Journey to L'Étranger", BookNames.shown("O'BRIEN'S JOURNEY TO L'ÉTRANGER"))
        assertEquals("Le Comte de Monte-Cristo", BookNames.shown("LE COMTE DE MONTE-CRISTO"))
        assertEquals("Der Zauberberg und die Zeit", BookNames.shown("DER ZAUBERBERG UND DIE ZEIT"))
        assertEquals("Learning 3D with U.S.A. Maps", BookNames.shown("LEARNING 3D WITH U.S.A. MAPS"))
        // left alone: an acronym, a title with small letters, a script without capitals
        for (t in listOf("NASA", "SPQR", "IT", "The Salt Road", "iPhone USA", "坊っちゃん", "1984", "QED: A Life"))
            assertEquals(t, BookNames.shown(t))
        assertEquals("Dracula", BookNames.shown("DRACULA"))
    }

    @Test fun oneFormOfAnAuthorsName() {
        fun shown(n: String, fileAs: String = "", lang: String = "") = BookNames.author(n, fileAs, lang).first
        assertEquals("Jane Austen", shown("Austen, Jane"))
        assertEquals("Jane Austen", shown("Jane Austen", "Austen, Jane"))
        assertEquals("Jane Austen", shown("", "Austen, Jane"))                    // an empty element with only file-as
        assertEquals("Jane Austen", shown("Austen, Jane", "Jane Austen"))         // the two swapped by the converter
        assertEquals("Martin Luther King Jr.", shown("King, Martin Luther, Jr."))
        assertEquals("Ludwig van Beethoven", shown("Beethoven, Ludwig van"))
        assertEquals("Vincent van Gogh", shown("van Gogh, Vincent"))
        assertEquals("Gabriel García Márquez", shown("García Márquez, Gabriel"))
        assertEquals("J. R. R. Tolkien", shown("Tolkien, J. R. R."))
        // never turned round: a firm; a family-first name
        assertEquals("Oxford University Press, Inc.", shown("Oxford University Press, Inc."))
        assertEquals("村上 春樹", shown("村上, 春樹"))
        assertEquals("Márai Sándor", shown("Márai, Sándor", lang = "hu"))
        assertEquals("Haruki Murakami", shown("Murakami, Haruki", lang = "en"))
        assertEquals("Murakami Haruki", shown("Murakami, Haruki", lang = "ja"))
        // no comma: nothing is guessed
        assertEquals("Natsume Sōseki", shown("Natsume Sōseki"))
        assertEquals("Austen, Jane", BookNames.author("Jane Austen").second)
        assertEquals("King, Martin Luther, Jr.", BookNames.author("Martin Luther King Jr.").second)
    }

    @Test fun severalAuthorsAndOnlyAuthors() {
        fun c(n: String, role: String = "", fileAs: String = "") = BookNames.Creator(n, fileAs, role)
        assertEquals(listOf("William Strunk", "E. B. White"), BookNames.authors(listOf(c("Strunk, William & White, E. B."))).first)
        assertEquals(listOf("Mara Venn", "Ilse Brandt"), BookNames.authors(listOf(c("Mara Venn; Ilse Brandt"))).first)
        assertEquals(listOf("Mara Venn", "Ilse Brandt"), BookNames.authors(listOf(c("Mara Venn and Ilse Brandt"))).first)
        assertEquals(listOf("Simon and Schuster"), BookNames.authors(listOf(c("Simon and Schuster"))).first)
        // a translator and an illustrator are not authors; with no author named, whoever is named is shown
        assertEquals(listOf("Mara Venn"), BookNames.authors(listOf(c("Tom Reed", "trl"), c("Venn, Mara", "aut"), c("Ann Pike", "ill"))).first)
        assertEquals(listOf("Tom Reed"), BookNames.authors(listOf(c("Tom Reed", "edt"))).first)
        // the same person twice, written two ways, is one; a placeholder is none; the contents file's author stands in
        assertEquals(listOf("J.R.R. Tolkien"), BookNames.authors(listOf(c("J.R.R. Tolkien"), c("Tolkien, J. R. R."))).first)
        assertEquals(listOf("Mara Venn"), BookNames.authors(listOf(c("test"), c("Unknown")), listOf("Mara Venn")).first)
        assertEquals(emptyList<String>(), BookNames.authors(listOf(c("test"))).first)
        assertEquals(BookNames.authorKey("Tolkien, J.R.R."), BookNames.authorKey("J. R. R. Tolkien"))
    }

    // ── what a hostile walk found, 2026-12-24 ──
    @Test fun anAuthorInCapitalsAndARoleInBrackets() {
        fun shown(n: String, lang: String = "") = BookNames.author(n, "", lang).first
        assertEquals("Omar Castellan", shown("OMAR CASTELLAN"))
        assertEquals("J. R. R. Tolkien", shown("J. R. R. TOLKIEN"))
        assertEquals("Ludwig van Beethoven", shown("LUDWIG VAN BEETHOVEN"))
        // left alone: one word (it may be a pen name or a set of initials), a firm, a name with small letters
        for (n in listOf("SAKI", "IBM", "Omar Castellan", "村上 春樹")) assertEquals(n, shown(n))
        // what stands in brackets after a name is what the person did, not part of the name
        assertEquals("Tom Reed", shown("Tom Reed (Translator)"))
        assertEquals("Tom Reed", shown("Tom Reed [Editor]"))
        assertEquals("Mara Venn" to "aut", BookNames.bare("Mara Venn (Author)"))
        assertEquals("Tom Reed" to "other", BookNames.bare("Tom Reed (translator)"))
        assertEquals("Mara Venn (the younger)" to "", BookNames.bare("Mara Venn (the younger)"))
        // a translator named only by brackets is no author when an author is named
        fun c(n: String, role: String = "") = BookNames.Creator(n, "", role)
        assertEquals(listOf("Mara Venn"), BookNames.authors(listOf(c("Mara Venn"), c("Tom Reed (Translator)"))).first)
        assertEquals(listOf("Tom Reed"), BookNames.authors(listOf(c("Tom Reed (Translator)"))).first)
    }

    @Test fun aTitleThatReadsLikeAFilesName() {
        for (t in listOf("book_final_v2 (1)", "salt_road", "The Salt Road (2)", "Salt Road v2", "report-final", "notes.docx")) assertTrue(t, BookNames.fileLike(t))
        for (t in listOf("The Final Problem", "Emma", "Catch-22", "Henry IV, Part 2", "V.", "The Copy", "Volume 2")) assertFalse(t, BookNames.fileLike(t))
    }

    @Test fun aFileNamedOnlyByACodeIsNoBetterThanALeftoverWord() {
        // "test" in a file called "b003": the file's name says no more than the book did, so it is not put in its place
        assertEquals("test" to BookNames.From.BOOK, title("test", listOf("test"), null, null, "b003.epub"))
        assertEquals("test" to BookNames.From.BOOK, title("test", emptyList(), null, null, "book-07.epub"))
        // a file's name that says something still stands in, and so does any name when the book says nothing at all
        assertEquals("The Salt Road" to BookNames.From.FILE, title("test", emptyList(), null, null, "The Salt Road.epub"))
        assertEquals(BookNames.From.FILE, title("", emptyList(), null, null, "b003.epub").second)
        assertFalse("its words do not contradict themselves", BookNames.From.FILE.words.contains("does not say"))
    }
}
