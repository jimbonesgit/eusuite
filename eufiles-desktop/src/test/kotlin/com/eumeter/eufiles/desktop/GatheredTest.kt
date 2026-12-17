package com.eumeter.eufiles.desktop

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * RECENT, STARRED, WHAT A SEARCH FOUND AND THE TRASH as the list with columns a folder is, with a real pointer (Jim,
 * 2026-12-17: ""recent" tab has no columns, would be nice if still some information columns so less visually blank").
 */
class GatheredTest {
    private fun stage(act: suspend Stage.() -> Unit) = Stage.play("Docs", w = 1400, set = { home ->
        File(home, "Docs/Work/Deep").mkdirs(); File(home, "Pictures").mkdirs()
        val files = listOf("Docs/a.txt" to "2026-12-01T10:00:00Z", "Docs/Work/report.txt" to "2026-12-16T10:00:00Z", "Pictures/photo.txt" to "2026-12-10T10:00:00Z")
        files.forEach { (f, _) -> File(home, f).writeText("x".repeat(100 + f.length * 50)) }
        File(home, "Docs/Work/Deep/report 2.txt").writeText("y")
        File(home, ".local/share").mkdirs()
        // one used later than them all, and gone since
        File(home, ".local/share/recently-used.xbel").writeText("<xbel>" + (files + ("Docs/gone.txt" to "2026-12-17T10:00:00Z")).joinToString("") { (f, t) ->
            "<bookmark href=\"file://${File(home, f).absolutePath}\" modified=\"$t\" visited=\"$t\"></bookmark>" } + "</xbel>")
    }, act = act)
    private fun Stage.order(vararg names: String) = names.sortedBy { place(it).top }
    private suspend fun Stage.go(place: String) { click(place); settle(300) }

    @Test fun `Recent has a folder's columns, and where each thing is and when it was used`() = stage {
        go("Recent"); until("it is listed") { shows("report.txt") }; shot("recent")
        for (h in listOf("Name", "Where", "Used", "Size", "Type")) assertTrue("$h: " + words(), shows(h))
        assertFalse("what isn't there any more isn't shown", shows("gone.txt"))
        assertEquals("the newest used first", listOf("report.txt", "photo.txt", "a.txt"), order("a.txt", "photo.txt", "report.txt"))
        assertTrue(words().toString(), shows("Docs › Work")); assertTrue(shows("Pictures"))
        // sorted by a heading: here only, not in every folder
        click("Where"); assertEquals(listOf("a.txt", "report.txt", "photo.txt"), order("a.txt", "photo.txt", "report.txt")); assertNull(lib.pref("browse.sort"))
        // resized as a folder's are, the same widths
        val e = place("Used").let { Offset(it.left - 8, it.center.y) }; drag(e, e + Offset(150f, 0f)); assertTrue(lib.pref("list.columns").orEmpty(), "WHERE:350" in lib.pref("list.columns").orEmpty())
        // beside the name selects, the name opens
        click(Offset(place("Size").center.x, place("photo.txt").center.y)); until("one selected") { shows("1 selected") }; assertEquals(emptyList<String>(), opened)
        key(Key.Escape); click("photo.txt"); until("it opens") { opened == listOf("photo.txt") }
    }

    @Test fun `a file gone while it was listed is said quietly and is gone from the list`() = stage {
        go("Recent"); until("it is listed") { shows("photo.txt") }
        File(home, "Pictures/photo.txt").delete(); click("photo.txt")
        until("the row goes") { !shows("photo.txt") }; assertEquals(emptyList<String>(), opened); assertNull("nothing failed", lib.problem)
    }

    @Test fun `Remove from Recent leaves the file`() = stage {
        go("Recent"); until("it is listed") { shows("photo.txt") }
        click("More for photo.txt"); click("Remove from Recent"); until("out of the list") { !shows("photo.txt") }
        assertTrue(File(home, "Pictures/photo.txt").exists())
    }

    @Test fun `Starred shows what is there, as it is now, in columns`() = stage {
        click("More for a.txt"); click("Star"); settle(200)
        click("More for Work"); click("Star"); settle(200)
        go("Starred"); until("both") { shows("a.txt") && shows("Work") }; shot("starred")
        assertEquals("the last starred first", listOf("Work", "a.txt"), order("a.txt", "Work"))
        for (h in listOf("Name", "Where", "Size", "Type", "Modified")) assertTrue(h, shows(h))
        assertTrue("its size is read: " + words(), shows("600 B")); assertTrue(shows("2 items"))
        // gone: not shown, and back when it is back
        val f = File(home, "Docs/a.txt"); val text = f.readText(); f.delete()
        until("the dead one goes by itself") { !shows("a.txt") }; f.writeText(text); until("and comes back") { shows("a.txt") }
    }

    @Test fun `what a search found says where it is, and a heading sorts it alone`() = stage {
        key(Key.F, ctrl = true); settle(300)
        write("report")
        until("both reports") { shows("report.txt") && shows("report 2.txt") && shows("Where") }; shot("found")
        assertTrue(words().toString(), shows("Docs › Work › Deep"))
        click("Size"); assertEquals(listOf("report.txt", "report 2.txt"), order("report.txt", "report 2.txt"))
        click("Size"); assertEquals(listOf("report 2.txt", "report.txt"), order("report.txt", "report 2.txt")); assertNull(lib.pref("browse.sort"))
    }

    @Test fun `the trash says where from and when, and several go back at once`() = stage {
        for (n in listOf("a.txt")) { click(Offset(place("Size").center.x, place(n).center.y)); key(Key.Delete); until("$n is deleted") { !shows(n) } }
        click("Trash", 1); until("a.txt is there") { shows("a.txt") }; shot("trash")
        for (h in listOf("Name", "From", "Deleted", "Size", "Type")) assertTrue("$h: " + words(), shows(h))
        click(Offset(place("Size").center.x, place("a.txt").center.y)); assertTrue(shows("1 selected"))
        click("Put back"); until("it is back") { File(home, "Docs/a.txt").exists() }
    }
}
