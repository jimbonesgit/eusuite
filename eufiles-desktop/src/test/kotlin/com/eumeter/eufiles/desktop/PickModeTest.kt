package com.eumeter.eufiles.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * ANOTHER PROGRAM'S "CHOOSE FILES" (PickMode; Jim, 2026-12-21: "the attach button still uses nautilus not eufiles"):
 * eumail's Attach… asks eufiles; a tap on a file ticks it, Send hands back the paths, a folder is still entered, nothing
 * is opened.
 */
class PickModeTest {
    private fun stage(multiple: Boolean, accept: List<String> = emptyList(), act: suspend Stage.(MutableList<List<String>>) -> Unit) {
        val got = mutableListOf<List<String>>()
        Stage.play("Docs", set = { home ->
            File(home, "Docs/Folder").mkdirs(); File(home, "Docs/Folder/inside.pdf").writeText("%PDF")
            listOf("a.pdf", "b.txt").forEach { File(home, "Docs/$it").writeText("x") }
        }, host = { lib -> PickMode.host(lib, multiple, "files to attach", accept, say = { lib.problem = it }) { got += it } }) { act(got) }
    }

    @Test fun `several are ticked and sent back as paths, nothing opened`() = stage(multiple = true) { got ->
        click("a.pdf"); click("b.txt"); until("two ticked") { shows("Send 2") }
        assertEquals(emptyList<String>(), opened)
        click("Send 2"); until("sent") { got.isNotEmpty() }
        assertEquals(listOf("a.pdf", "b.txt"), got.single().map { File(it).name }.sorted())
        assertTrue(got.single().all { File(it).isAbsolute && File(it).isFile })
    }

    @Test fun `a folder is entered, and one file alone is chosen at a tap`() = stage(multiple = false) { got ->
        click("Folder"); until("inside") { shows("inside.pdf") }
        click("inside.pdf"); until("chosen") { got.isNotEmpty() }
        assertEquals(listOf("inside.pdf"), got.single().map { File(it).name })
        assertEquals(emptyList<String>(), opened)
    }

    /** The asker's filter (eu-desk FilePick, 2026-12-27): only the kinds it takes are handed back; another is turned down in words. */
    @Test fun `only the asked-for kinds are chosen`() = stage(multiple = false, accept = listOf("*.pdf")) { got ->
        click("b.txt"); until("turned down") { lib.problem?.contains("b.txt") == true }
        assertEquals(emptyList<List<String>>(), got.toList())
        click("a.pdf"); until("chosen") { got.isNotEmpty() }
        assertEquals(listOf("a.pdf"), got.single().map { File(it).name })
        assertTrue(PickMode.accepts(listOf("*.ICS", "*.zip"), "Work.ics")); assertTrue(PickMode.accepts(emptyList(), "x")); assertTrue(!PickMode.accepts(listOf("*.ics"), "ics"))
    }
}
