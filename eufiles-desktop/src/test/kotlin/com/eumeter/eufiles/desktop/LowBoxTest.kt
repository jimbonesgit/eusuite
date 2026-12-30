package com.eumeter.eufiles.desktop

import com.eumeter.look.LowBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * eufiles' box with a field in it (Open with) is the family's one, `EuFieldBox` (FAMILY_UI §7): on a phone on its
 * side with its keyboard up 122 dp are left, and what is typed and the buttons stay in sight (eu-look LowBox draws it
 * with no window). With the material box put back it is higher than what is left and this fails.
 */
class LowBoxTest {
    @Test fun `an app is looked for in what the keyboard leaves`() {
        val home = java.nio.file.Files.createTempDirectory("eufiles-lowbox").toFile(); val job = kotlinx.coroutines.SupervisorJob()
        try {
            val lib = DesktopLibrary(kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined + job), DeskConfig(java.io.File(home, "desktop.properties")).apply { eumeterFolder = java.io.File(home, ".nowhere").apply { mkdirs() }.absolutePath }, opener = { }, board = null)
            // ten made-up programs: with more than eight the box has its search field
            val apps = (1..10).map { com.eumeter.desk.DesktopApps.App("made$it.desktop", "Made-up program $it", "made$it %f", listOf("text/plain"), java.io.File(home, "made$it.desktop")) }
            lib.openWithAsk = DesktopLibrary.OpenWithAsk(java.io.File(home, "a made-up file.txt"), com.eumeter.desk.DesktopApps.Choice("text/plain", apps[0], apps.take(5), apps.drop(5)))
            LowBox { OpenWithDialog(lib) }.use { b ->
                assertFalse("the box has no name over it where it is low", b.words().any { it.first.startsWith("Open “") })
                b.press("Find an app"); b.type("program 3"); b.shot("low-eufiles-open-with")
                b.fits("program 3", "Cancel"); b.press("Cancel"); assertEquals(null, lib.openWithAsk)
            }
        } finally { job.cancel(); home.deleteRecursively() }
    }

    /** The name box has the keys as it opens, with nothing pressed (the whole app on its own stage, whose effects run on Swing's thread as in the window). */
    @Test fun `a new folder's name is typed at once`() = Stage.play("Docs", set = { java.io.File(it, "Docs").mkdirs(); java.io.File(it, "Docs/a made-up file.txt").writeText("x") }) {
        assertFalse(typing()); click("New folder"); until("the name is asked") { shows("Make") }
        until("the field has the keys") { typing() }
    }
}
