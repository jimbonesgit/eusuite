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
    private fun stage(multiple: Boolean, act: suspend Stage.(MutableList<List<String>>) -> Unit) {
        val got = mutableListOf<List<String>>()
        Stage.play("Docs", set = { home ->
            File(home, "Docs/Folder").mkdirs(); File(home, "Docs/Folder/inside.pdf").writeText("%PDF")
            listOf("a.pdf", "b.txt").forEach { File(home, "Docs/$it").writeText("x") }
        }, host = { lib -> PickMode.host(lib, multiple, "files to attach", say = { lib.problem = it }) { got += it } }) { act(got) }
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
}
