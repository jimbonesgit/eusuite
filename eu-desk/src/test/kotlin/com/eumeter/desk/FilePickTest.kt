package com.eumeter.desk

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * THE ONE "CHOOSE A FILE" OF THE FAMILY'S DESKTOP APPS (Jim, 2026-12-27: "attach window opened by some apps still
 * brings up nautilus"): a made-up computer only. No chooser is started, nothing of this computer's is asked.
 */
class FilePickTest {
    @get:Rule val tmp = TemporaryFolder()
    @After fun back() { FilePick.world = FilePick.World() }

    /** [installed]: eufiles is on the computer; [role]: its system-role.json; [answer]: what each started program does. */
    private fun world(installed: Boolean, role: String?, answer: (List<String>) -> FilePick.Ran?): MutableList<List<String>> {
        val ran = mutableListOf<List<String>>()
        val roleFile = File(tmp.root, "config/eufiles/system-role.json")
        if (role != null) { roleFile.parentFile.mkdirs(); roleFile.writeText(role) }
        FilePick.world = object : FilePick.World() {
            override fun eufiles() = if (installed) "/opt/eufiles/bin/eufiles" else null
            override fun roleFile() = roleFile
            override fun run(cmd: List<String>): FilePick.Ran? { ran += cmd; return answer(cmd) }
            override fun swing(title: String, start: File, mode: FilePick.Mode, several: Boolean, suggested: File?): List<File> { ran += listOf("swing", mode.name); return emptyList() }
        }
        return ran
    }
    private fun eufilesWrites(cmd: List<String>, vararg paths: String): FilePick.Ran {
        File(cmd.first { it.startsWith("--out=") }.removePrefix("--out=")).writeText(paths.joinToString("") { it + "\u0000" })
        return FilePick.Ran(0, "a line eufiles printed, never read as a path\n")
    }

    @Test fun `with eufiles in GNOME Files' place, eufiles' chooser is asked and its paths come back`() {
        val ran = world(true, """{ "on": true, "before": "org.gnome.Nautilus.desktop" }""") { cmd -> eufilesWrites(cmd, "/home/x/One.pdf", "/home/x/Two with space.txt") }
        val got = FilePick.open("Attach a picture or file", several = true, start = tmp.root, filter = FilePick.Filter("Documents", listOf("*.pdf", "*.txt")), wants = "files to attach")
        assertEquals(listOf("/home/x/One.pdf", "/home/x/Two with space.txt"), got.map { it.path })
        val cmd = ran.single()
        assertEquals(listOf("/opt/eufiles/bin/eufiles", "--pick", "--multiple", "--title=Attach a picture or file", "--wants=files to attach", "--accept=*.pdf;*.txt"), cmd.take(6))
        assertTrue(cmd[6].startsWith("--out=")); assertEquals(tmp.root.absolutePath, cmd[7])
        assertFalse("the answer file is taken away", File(cmd[6].removePrefix("--out=")).exists())
    }

    @Test fun `eufiles closed without a choice is nothing chosen, and the system's chooser is not put up after it`() {
        val ran = world(true, """{"on":true}""") { FilePick.Ran(FilePick.CANCELLED, "") }
        assertEquals(emptyList<File>(), FilePick.open("Open a file"))
        assertEquals(1, ran.size)
    }

    @Test fun `never forced - without the switch, or without eufiles, the system's chooser as before`() {
        for ((installed, role) in listOf(true to """{"on": false}""", true to null, false to """{"on": true}""", true to "not json")) {
            File(tmp.root, "config").deleteRecursively()
            val ran = world(installed, role) { cmd -> if (cmd[0] == "zenity") FilePick.Ran(0, "/home/x/a.ics\n/home/x/b.ics\n") else null }
            assertFalse(FilePick.eufilesChooses())
            assertEquals(listOf("/home/x/a.ics", "/home/x/b.ics"), FilePick.open("Choose calendar files", several = true, start = tmp.root, filter = FilePick.Filter("Calendar files", listOf("*.ics"))).map { it.path })
            assertEquals(listOf("zenity", "--file-selection", "--title=Choose calendar files", "--filename=${tmp.root.absolutePath}/", "--multiple", "--separator=\n",
                "--file-filter=Calendar files | *.ics", "--file-filter=All files | *"), ran.single())
        }
    }

    @Test fun `eufiles that cannot start falls back to the system's chooser`() {
        val ran = world(true, """{"on":true}""") { cmd -> when (cmd[0]) { "zenity" -> FilePick.Ran(0, "/home/x/a.txt\n"); "kdialog" -> null; else -> FilePick.Ran(1, "") } }
        assertEquals(listOf("/home/x/a.txt"), FilePick.open("Open a file").map { it.path })
        assertEquals(listOf("/opt/eufiles/bin/eufiles", "zenity"), ran.map { it[0] })
    }

    @Test fun `zenity closed is nothing, no zenity goes to kdialog, neither goes to Swing`() {
        var ran = world(false, null) { cmd -> if (cmd[0] == "zenity") FilePick.Ran(1, "") else error("not reached") }
        assertEquals(emptyList<File>(), FilePick.open("Open a file")); assertEquals(1, ran.size)
        ran = world(false, null) { cmd -> if (cmd[0] == "kdialog") FilePick.Ran(0, "/home/x/k.txt\n") else null }
        assertEquals(listOf("/home/x/k.txt"), FilePick.open("Open a file").map { it.path }); assertEquals(listOf("zenity", "kdialog"), ran.map { it[0] })
        ran = world(false, null) { null }
        assertEquals(emptyList<File>(), FilePick.open("Open a file")); assertEquals(listOf("zenity", "kdialog", "swing"), ran.map { it[0] })
    }

    @Test fun `a folder and where to save are the system's, even with eufiles in place`() {
        val ran = world(true, """{"on":true}""") { cmd -> if (cmd[0] == "zenity") FilePick.Ran(0, if ("--save" in cmd) "/home/x/out.wav\n" else "/home/x/Songs\n") else error("eufiles is not asked: $cmd") }
        assertEquals("/home/x/Songs", FilePick.folder("Open a song's folder", tmp.root)?.path)
        assertEquals("/home/x/out.wav", FilePick.save("Export as a sound file", File(tmp.root, "song.wav"), FilePick.Filter("WAV sound", listOf("*.wav")))?.path)
        assertEquals(listOf("zenity", "--file-selection", "--directory", "--title=Open a song's folder", "--filename=${tmp.root.absolutePath}/"), ran[0])
        assertEquals(listOf("zenity", "--file-selection", "--save", "--confirm-overwrite", "--title=Export as a sound file", "--filename=${tmp.root.absolutePath}/song.wav",
            "--file-filter=WAV sound | *.wav", "--file-filter=All files | *"), ran[1])
        world(false, null) { FilePick.Ran(1, "") }
        assertNull(FilePick.folder("x")); assertNull(FilePick.save("x", File(tmp.root, "a")))
    }

    @Test fun `a program started from a packaged one does not inherit the launcher's words`() {
        val p = ProcessBuilder("sh", "-c", "echo \"[\$_JPACKAGE_LAUNCHER][\$LD_LIBRARY_PATH][\$KEPT]\"")
        p.environment().putAll(mapOf("_JPACKAGE_LAUNCHER" to "1", "LD_LIBRARY_PATH" to "/opt/euview/lib", "KEPT" to "yes"))
        assertEquals("[][][yes]", p.withoutOurLauncher().start().inputStream.bufferedReader().readText().trim())
    }
}
