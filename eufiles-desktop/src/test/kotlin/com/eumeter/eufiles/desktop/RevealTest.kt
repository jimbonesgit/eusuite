package com.eumeter.eufiles.desktop

import com.eumeter.ui.filesmanager.Loc
import com.eumeter.ui.filesmanager.Reveal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Another program's "Show in folder" (SystemFiles' ShowItems): the file is picked in its folder, once that folder is on screen. */
class RevealTest {
    @Test fun `the file asked for is picked in its folder`() = Stage.play("Downloads", set = { h ->
        File(h, "Downloads").mkdirs(); for (n in listOf("a.txt", "b.pdf", "c.png")) File(h, "Downloads/$n").writeText(n)
        File(h, "Music").mkdirs()
    }) {
        // asked for a file in another folder: nothing here is picked, and the ask waits for its folder
        Reveal.wanted = Loc("fs", File(home, "Music/x.mp3").absolutePath)
        settle(400)
        assertTrue("nothing picked here: " + words(), words().none { it.endsWith(" selected") })
        Reveal.wanted = Loc("fs", File(home, "Downloads/b.pdf").absolutePath)
        until("b.pdf is picked") { shows("1 selected") }
        assertEquals(null, Reveal.wanted)
    }
}
