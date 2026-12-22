package com.eumeter.eufiles.desktop

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.PointerButton
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * RENAME, IN THE LINE (Jim, 2026-12-21: "rename should be in place in the line not a pop up ideally"): the real screens,
 * a real pointer and keys. The name becomes a field where it stands, in the list and on a tile; Enter takes it, Escape
 * leaves it, a press elsewhere takes it and is only that; a name that can't be used says so in the line. Never a dialog.
 */
class RenameInPlaceTest {
    private fun stage(prefs: Map<String, String> = emptyMap(), w: Int = 1200, act: suspend Stage.() -> Unit) = Stage.play("Docs", w = w, prefs = prefs, set = { home ->
        File(home, "Docs/Folder").mkdirs()
        listOf("a.txt", "b.txt", "report.pdf", "d.txt").forEach { File(home, "Docs/$it").writeText("x") }
    }, act = act)
    private fun Stage.rest(name: String) = Offset(place("Size").center.x, place(name).center.y)
    private fun Stage.docs(name: String) = File(home, "Docs/$name")
    /** No dialog is up: a dialog's Cancel is nowhere. */
    private fun Stage.noDialog() = assertFalse("a dialog came up: " + words(), shows("Cancel"))

    @Test fun `F2 turns the name into a field in its row, Enter takes the new name, and no dialog comes up`() = stage {
        click(rest("a.txt")); until("a is selected") { shows("1 selected") }
        val y = place("b.txt").top
        key(Key.F2); settle(300); noDialog(); shot("rename-list")
        assertEquals("the rows stay where they are", y, place("b.txt").top, 0f)
        write("first.txt"); key(Key.Enter)
        until("the file is renamed") { docs("first.txt").exists() && !docs("a.txt").exists() }
        until("the row says so") { shows("first.txt") }; noDialog()
        // and it can be taken back, as any rename
        key(Key.Z, ctrl = true); until("undone") { docs("a.txt").exists() && !docs("first.txt").exists() }
    }

    @Test fun `a name that is taken, or cannot be one, says so in the line and the field stays`() = stage {
        click(rest("a.txt")); key(Key.F2); settle(300)
        write("b.txt"); key(Key.Enter); settle(300)
        assertTrue(words().toString(), shows("“b.txt” is already here.")); noDialog()
        assertTrue("nothing was renamed", docs("a.txt").exists() && docs("b.txt").exists())
        write("x/y"); key(Key.Enter); settle(300)
        assertTrue(words().toString(), shows("A name can't have / in it.")); noDialog()
        write(""); key(Key.Enter); settle(300)
        assertTrue(words().toString(), shows("A name is needed."))
        // Escape leaves the name as it was
        key(Key.Escape); settle(300)
        assertFalse(words().toString(), shows("A name is needed."))
        assertTrue(docs("a.txt").exists()); assertTrue(shows("a.txt"))
    }

    @Test fun `Escape leaves it, and a press elsewhere takes the name and does nothing else`() = stage {
        click(rest("a.txt")); key(Key.F2); settle(300); write("gone.txt"); key(Key.Escape); settle(300)
        assertTrue("Escape renamed it", docs("a.txt").exists() && !docs("gone.txt").exists())
        key(Key.F2); settle(300); write("kept.txt")
        // the press lands on another file's name, which a click would open: this one only puts the field away
        click(place("d.txt").center)
        until("the name typed is taken") { docs("kept.txt").exists() && !docs("a.txt").exists() }
        assertEquals("the press that put the field away opened something", emptyList<String>(), opened)
        // left with a name that can't be used: the old name stays, and why is said quietly, with no dialog
        // (said even while the chip of the rename just made, with its Undo, is still up)
        settle(800)
        click(rest("b.txt")); key(Key.F2); settle(300); write("d.txt"); click(rest("report.pdf")); settle(400)
        assertTrue(docs("b.txt").exists()); noDialog()
        assertTrue(words().toString(), words().any { "already here" in it })
    }

    @Test fun `the name is picked without its ending, so typing keeps the kind`() = stage {
        click(rest("report.pdf")); key(Key.F2); settle(300)
        val picked = selection()
        assertEquals("report.pdf: the name without .pdf is picked", 0 to 6, picked)
    }

    @Test fun `the menu's Rename and the row's own button type in the line too`() = stage {
        click(rest("a.txt"), button = PointerButton.Secondary); settle(400)
        click("Rename…"); settle(400); noDialog()
        write("from-menu.txt"); key(Key.Enter); until("renamed from the menu") { docs("from-menu.txt").exists() }
        move(rest("b.txt")); settle(200); click(place("Rename b.txt").center); settle(300); noDialog()
        write("from-button.txt"); key(Key.Enter); until("renamed from the row's button") { docs("from-button.txt").exists() }
    }

    @Test fun `on a tile of the grid the name is typed in its place`() = stage(mapOf("browse.view" to "grid")) {
        click(place("Select a.txt").center); until("a is selected") { shows("1 selected") }
        key(Key.F2); settle(300); noDialog(); shot("rename-grid")
        write("tile.txt"); key(Key.Enter); until("renamed on its tile") { docs("tile.txt").exists() && !docs("a.txt").exists() }
    }

    @Test fun `in a narrow window's two-line rows too, as on a phone`() = stage(w = 520) {
        click(Offset(8f, place("a.txt").center.y)); until("a is ticked") { shows("1 selected") }
        key(Key.F2); settle(300); noDialog()
        write("narrow.txt"); key(Key.Enter); until("renamed") { docs("narrow.txt").exists() }
    }
}
