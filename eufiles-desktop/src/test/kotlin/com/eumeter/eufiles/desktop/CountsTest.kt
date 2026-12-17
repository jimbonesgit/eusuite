package com.eumeter.eufiles.desktop

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** A folder's count is what is straight in it; its details have the whole as well, and the two can't be confused. */
class CountsTest {
    @Test fun `a folder three deep counts what is straight in it, and its details the whole`() = Stage.play("Docs", set = { home ->
        File(home, "Docs/A/B/C").mkdirs()
        listOf("A/1", "A/2", "A/B/3", "A/B/C/4", "A/B/C/5").forEach { File(home, "Docs/$it.txt").writeText("x") }
    }) {
        until("the row says what is straight in it") { shows("3 items") }
        click(place("A").center, button = androidx.compose.ui.input.pointer.PointerButton.Secondary)
        click("Details")
        until("the details say both") { words().any { "3 here, 7 with everything inside" in it } }
        assertTrue(shows("3 items"))
    }
}
