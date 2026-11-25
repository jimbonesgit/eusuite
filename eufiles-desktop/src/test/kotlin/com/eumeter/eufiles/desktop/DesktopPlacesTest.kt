package com.eumeter.eufiles.desktop

import com.eumeter.desk.DesktopApps
import com.eumeter.ui.filesmanager.Bookmark
import com.eumeter.ui.filesmanager.Loc
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** GNOME's bookmarks and stars, kinds by name, the apps for a file, and settings written a moment later. */
class DesktopPlacesTest {
    private val text = "file:///home/j/My%20Work Work\nsftp://server/home\nfile:///home/j/caf%C3%A9\nfile:///gone/away\nfile:///home/j/Plain\n"
    private val there: (File) -> Boolean = { it.path.startsWith("/home/j/") }

    @Test fun gnomesBookmarksAreReadInItsOrderWithItsNames() {
        assertEquals(listOf("/home/j/My Work" to "Work", "/home/j/café" to "café", "/home/j/Plain" to "Plain"),
            GnomePlaces.bookmarks(text, there).map { it.loc.path to it.label })
        assertTrue(GnomePlaces.bookmarks(text, there).all { it.system })
    }

    @Test fun editingThemTouchesOnlyWhatChangedAndKeepsWhatIsNotShown() {
        val l = GnomePlaces.bookmarks(text, there)
        assertEquals(text, GnomePlaces.edited(text, l, there))
        assertEquals("file:///home/j/My%20Work Work\nsftp://server/home\nfile:///home/j/Plain\nfile:///gone/away\n",
            GnomePlaces.edited(text, l.filter { it.label != "café" }, there))
        // put back by an undo: where it was
        val removed = GnomePlaces.edited(text, l.filter { it.label != "café" }, there)
        assertEquals("file:///home/j/My%20Work Work\nsftp://server/home\nfile:///home/j/caf%C3%A9\nfile:///home/j/Plain\nfile:///gone/away\n", GnomePlaces.edited(removed, l, there))
        val renamed = l.map { if (it.label == "Plain") it.copy(label = "Mine") else if (it.label == "Work") it.copy(label = "My Work") else it }
        assertEquals("file:///home/j/My%20Work\nsftp://server/home\nfile:///home/j/caf%C3%A9\nfile:///gone/away\nfile:///home/j/Plain Mine\n", GnomePlaces.edited(text, renamed, there))
        assertEquals("file:///home/j/New%20one\n", GnomePlaces.edited("", listOf(Bookmark(Loc("fs", "/home/j/New one"), "New one", system = true)), there))
    }

    @Test fun starsAreReadFromTheQueryToolsAnswer() {
        assertEquals(listOf("/home/j/a b.txt", "/home/j/dir"), GnomePlaces.starsIn("Results:\n  file:///home/j/a%20b.txt\n  file:///home/j/dir\n\n").map { it.path })
        assertEquals(emptyList<File>(), GnomePlaces.starsIn("Results:\n  None\n"))
    }

    private val table = MimeTable(listOf("# x", "50:text/markdown:*.md", "50:application/gzip:*.gz", "50:application/x-compressed-tar:*.tar.gz", "50:text/x-makefile:makefile",
        "50:text/x-c++src:*.C:cs", "50:text/x-csrc:*.c", "10:text/x-readme:readme*", "80:text/x-special:*.md2", "50:text/x-kotlin:*.kt"),
        listOf("text/x-kotlin text/plain", "application/x-compressed-tar application/gzip"), listOf("application/x-gzip application/gzip"))

    @Test fun kindsByName() {
        assertEquals("text/markdown", table.of("Notes.MD"))
        assertEquals("application/x-compressed-tar", table.of("a.b.tar.gz"))
        assertEquals("application/gzip", table.of("a.gz"))
        assertEquals("text/x-makefile", table.of("Makefile"))
        assertEquals("text/x-c++src", table.of("a.C")); assertEquals("text/x-csrc", table.of("a.c"))
        assertEquals("text/x-readme", table.of("README-first"))
        assertNull(table.of("nothing"))
        assertEquals(listOf("text/x-kotlin", "text/plain"), table.lineage("text/x-kotlin"))
        assertTrue("application/x-gzip" in table.lineage("application/gzip"))
    }

    @Test fun openWithTakesTheNearestKindsDefaultAndListsEachAppOnce() {
        fun app(id: String) = DesktopApps.App(id, id, "x %f", emptyList(), File("/x"))
        val m = OpenChoice.merged("text/x-kotlin", listOf(
            DesktopApps.Choice("text/x-kotlin", null, listOf(app("ide")), listOf(app("edit"), app("paint"))),
            DesktopApps.Choice("text/plain", app("edit"), listOf(app("edit"), app("ide")), listOf(app("paint")))))
        assertEquals("edit", m.default?.id)
        assertEquals(listOf("edit", "ide"), m.forType.map { it.id })
        assertEquals(listOf("paint"), m.others.map { it.id })
    }

    @Test fun aSmallChoiceIsWrittenAMomentLaterAndNothingIsLost() {
        val f = File(Files.createTempDirectory("eufiles-cfg").toFile(), "c.properties")
        val c = DeskConfig(f)
        repeat(50) { c.setPref("list.columns", "SIZE:$it") }
        c.flush()
        assertEquals("SIZE:49", DeskConfig(f).pref("list.columns"))
        c.setPref("list.columns", null); Thread.sleep(600)
        assertNull(DeskConfig(f).pref("list.columns"))
        assertTrue(DesktopLibrary(CoroutineScope(Job().apply { cancel() }), c).keepsTabs)
    }
}
