package com.eumeter.desk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** "Open with…" on the desktop: fixture desktop files and mimeapps.list only (nothing of this computer's is read). */
class DesktopAppsTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun write(f: File, text: String) = f.apply { parentFile.mkdirs(); writeText(text.trimIndent() + "\n") }

    private fun entry(name: String, exec: String, mime: String? = null, extra: String = "") = buildString {
        appendLine("[Desktop Entry]")
        appendLine("Type=Application")
        appendLine("Name=$name")
        appendLine("Exec=$exec")
        if (mime != null) appendLine("MimeType=$mime")
        if (extra.isNotEmpty()) appendLine(extra)
    }

    private lateinit var home: File
    private lateinit var usr: File
    private lateinit var snap: File
    private lateinit var config: File

    private fun apps(desktops: List<String> = listOf("ubuntu", "GNOME"), locale: String? = null): DesktopApps {
        home = File(tmp.root, "home/.local/share"); usr = File(tmp.root, "usr/share"); snap = File(tmp.root, "var/lib/snapd/desktop")
        config = File(tmp.root, "home/.config")
        return DesktopApps(home, listOf(usr, snap), config, listOf(File(tmp.root, "etc/xdg")), desktops, listOf(File(tmp.root, "bin")), locale)
    }

    @Test fun defaultFirstThenAddedThenDeclared_othersApart() {
        val a = apps()
        write(File(usr, "applications/org.gnome.TextEditor.desktop"), entry("Text Editor", "gnome-text-editor %U", "text/plain;"))
        write(File(usr, "applications/kate.desktop"), entry("Kate", "kate -b %U", "text/plain;text/x-csrc;"))
        write(File(snap, "applications/code_code.desktop"), entry("Visual Studio Code", "/snap/bin/code --new-window %F", "text/plain;inode/directory;"))
        write(File(usr, "applications/euview.desktop"), entry("euview", "/opt/euview/bin/euview %f", "application/pdf;"))
        write(File(usr, "applications/gimp.desktop"), entry("GIMP", "gimp %U", "image/png;"))
        write(File(usr, "applications/settings.desktop"), entry("Settings", "gnome-control-center"))
        write(File(config, "mimeapps.list"), """
            [Default Applications]
            text/x-csrc=missing.desktop;kate.desktop;
            [Added Associations]
            text/x-csrc=euview.desktop;
        """)
        val c = a.choiceFor("text/x-csrc")
        assertEquals("kate.desktop", c.default?.id)
        // default, then the person's added one, then the exact type's, then text/plain's (by name)
        assertEquals(listOf("kate.desktop", "euview.desktop", "org.gnome.TextEditor.desktop", "code_code.desktop"), c.forType.map { it.id })
        // a family app is only where the person put it, never forced in otherwise
        assertEquals(listOf("GIMP"), c.others.map { it.name })   // Settings takes no file
        assertFalse(a.choiceFor("application/pdf").default != null)
        assertEquals(listOf("euview.desktop"), a.choiceFor("application/pdf").forType.map { it.id })
    }

    @Test fun userFolderMasksSystemAndHiddenRemoves() {
        val a = apps()
        write(File(usr, "applications/foo.desktop"), entry("Foo (system)", "foo %f", "image/png;"))
        write(File(home, "applications/foo.desktop"), entry("Foo (mine)", "foo --mine %f", "image/png;"))
        write(File(usr, "applications/bar.desktop"), entry("Bar", "bar %f", "image/png;"))
        write(File(home, "applications/bar.desktop"), "[Desktop Entry]\nType=Application\nName=Bar\nExec=bar\nHidden=true\n")
        write(File(usr, "applications/kde/okular.desktop"), entry("Okular", "okular %U", "image/png;"))
        val ids = a.choiceFor("image/png").forType.map { it.id to it.name }
        assertTrue("Foo (mine)" in ids.map { it.second })
        assertFalse("Foo (system)" in ids.map { it.second })
        assertFalse(ids.any { it.first == "bar.desktop" })
        assertTrue(ids.any { it.first == "kde-okular.desktop" })   // subfolder id
    }

    @Test fun removedAssociationsHideLowerOnesNotHigher_andDesktopSpecificFirst() {
        val a = apps()
        write(File(usr, "applications/a.desktop"), entry("A", "a %f", "image/png;"))
        write(File(usr, "applications/b.desktop"), entry("B", "b %f", "image/jpeg;"))
        write(File(usr, "applications/c.desktop"), entry("C", "c %f", "image/jpeg;"))
        write(File(config, "mimeapps.list"), """
            [Added Associations]
            image/png=b.desktop;
            [Removed Associations]
            image/png=a.desktop;
        """)
        write(File(usr, "applications/mimeapps.list"), """
            [Default Applications]
            image/png=a.desktop
            [Added Associations]
            image/png=c.desktop;
        """)
        write(File(config, "gnome-mimeapps.list"), """
            [Default Applications]
            image/png=b.desktop
        """)
        val c = a.choiceFor("image/png")
        assertEquals("b.desktop", c.default?.id)        // desktop-specific file outranks the plain one and usr's
        // a: removed by the person's file (its MimeType= line and usr's default no longer count);
        // c: added by a lower file, and a removal only hides what it names
        assertEquals(listOf("b.desktop", "c.desktop"), c.forType.map { it.id })
    }

    @Test fun showInRulesTryExecNoDisplayAndLocale() {
        val a = apps(desktops = listOf("KDE"), locale = "fr_FR.UTF-8")
        write(File(usr, "applications/gnomeonly.desktop"), entry("G", "g %f", "image/png;", "OnlyShowIn=GNOME;"))
        write(File(usr, "applications/notkde.desktop"), entry("N", "n %f", "image/png;", "NotShowIn=KDE;"))
        write(File(usr, "applications/gone.desktop"), entry("Gone", "gone %f", "image/png;", "TryExec=not-installed-anywhere"))
        write(File(tmp.root, "bin/here").apply { parentFile.mkdirs() }, "#!/bin/sh\n").setExecutable(true)
        write(File(usr, "applications/here.desktop"), entry("Here", "here %f", "image/png;", "TryExec=here\nName[fr]=Ici"))
        write(File(usr, "applications/quiet.desktop"), entry("Quiet", "quiet %f", "image/png;", "NoDisplay=true"))
        val c = a.choiceFor("image/png")
        assertEquals(listOf("Ici"), c.forType.map { it.name })
        assertTrue(c.others.isEmpty())
        assertNull(c.default)
    }

    @Test fun wildcardTypes() {
        val a = apps()
        write(File(usr, "applications/viewer.desktop"), entry("Viewer", "viewer %f", "image/*;"))
        assertEquals(listOf("viewer.desktop"), a.choiceFor("image/webp").forType.map { it.id })
        assertTrue(a.choiceFor("audio/ogg").forType.isEmpty())
    }

    // ── Exec lines ──

    private fun app(exec: String, icon: String? = null) =
        DesktopApps.App("x.desktop", "My App", exec, emptyList(), File("/usr/share/applications/x.desktop"), icon = icon)

    private val doc = File("/home/u/My Docs/a b.txt")

    @Test fun execFieldCodes() {
        assertEquals(listOf("gedit", "/home/u/My Docs/a b.txt"), DesktopApps.expandExec(app("gedit %F"), listOf(doc)))
        assertEquals(listOf("gedit", "file:///home/u/My%20Docs/a%20b.txt"), DesktopApps.expandExec(app("gedit %U"), listOf(doc)))
        assertEquals(listOf("app", "--file=/home/u/My Docs/a b.txt"), DesktopApps.expandExec(app("app --file=%f"), listOf(doc)))
        assertEquals(listOf("app", "--icon", "myicon", "--name", "My App", "/usr/share/applications/x.desktop", "/home/u/My Docs/a b.txt"),
            DesktopApps.expandExec(app("app %i --name %c %k %f", icon = "myicon"), listOf(doc)))
        // no field code: the file goes at the end (GLib's rule); deprecated codes drop; %% is a percent
        assertEquals(listOf("app", "100%", "/home/u/My Docs/a b.txt"), DesktopApps.expandExec(app("app %d 100%% %m"), listOf(doc)))
        assertEquals(listOf("app"), DesktopApps.expandExec(app("app %i"), emptyList()))
    }

    @Test fun execQuoting() {
        assertEquals(listOf("/opt/My App/bin/app", "--title", "say \"hi\" \$HOME \\", ""),
            DesktopApps.splitExec("\"/opt/My App/bin/app\" --title \"say \\\"hi\\\" \\\$HOME \\\\\" \"\""))
        assertEquals(listOf("env", "FOO=1", "app", "%U"), DesktopApps.splitExec("  env FOO=1   app %U "))
    }

    @Test fun iniUnescapesAndFirstKeyWins() {
        val f = write(File(tmp.root, "x.desktop"), """
            # comment
            [Desktop Entry]
            Name=One\sTwo
            Name=Three
            [Desktop Action new]
            Name=Other
        """)
        val g = DesktopApps.readIni(f)
        assertEquals("One Two", g["Desktop Entry"]?.get("Name"))
        assertEquals("Other", g["Desktop Action new"]?.get("Name"))
    }

    // ── the person's default for a kind (Jim, 2026-12-27: "open with menu needs to have switch to make it the default or just once") ──

    /** A made-up computer with two programs for PDF; [tool] stands in for the desktop's own tools. */
    private fun pdfApps(tool: (List<String>) -> Boolean): DesktopApps {
        home = File(tmp.root, "home/.local/share"); usr = File(tmp.root, "usr/share"); config = File(tmp.root, "home/.config")
        write(File(usr, "applications/org.gnome.Papers.desktop"), entry("Papers", "papers %U", "application/pdf;"))
        write(File(usr, "applications/euview.desktop"), entry("euview", "/opt/euview/bin/euview %f", "application/pdf;"))
        write(File(usr, "applications/gnome-mimeapps.list"), """
            [Default Applications]
            application/pdf=org.gnome.Papers.desktop
        """)
        return DesktopApps(home, listOf(usr), config, emptyList(), listOf("GNOME"), emptyList(), null, tool)
    }

    @Test fun alwaysIsWrittenByTheDesktopsOwnToolAndSeenAsThePersonsChoice() {
        val asked = ArrayList<List<String>>()
        lateinit var a: DesktopApps
        // the stand-in tool does what `gio mime` does: the line in the person's mimeapps.list
        a = pdfApps { cmd -> asked += cmd; if (cmd[0] == "gio") { write(File(config, "mimeapps.list"), "[Default Applications]\n${cmd[2]}=${cmd[3]}"); true } else false }
        val before = a.choiceFor("application/pdf")
        assertEquals("org.gnome.Papers.desktop", before.default?.id)
        assertNull("the computer's own suggestion is not the person's choice", a.personsDefault("application/pdf"))

        assertTrue(a.setDefault("application/pdf", a.installed().getValue("euview.desktop")).isSuccess)
        assertEquals(listOf(listOf("gio", "mime", "application/pdf", "euview.desktop")), asked)
        val after = a.choiceFor("application/pdf")
        assertEquals("euview.desktop", after.default?.id)
        assertEquals("euview.desktop", after.forType.first().id)
    }

    @Test fun whereNoToolKeepsItItFailsWithWords() {
        val a = pdfApps { false }
        val r = a.setDefault("application/pdf", a.installed().getValue("euview.desktop"))
        assertEquals("The computer didn't keep euview as the default.", r.exceptionOrNull()?.message)
        assertNull(a.personsDefault("application/pdf"))
    }

    /**
     * THE REAL TOOL, in the test's own throwaway home (docs/TESTS.md: XDG_CONFIG_HOME and XDG_DATA_HOME are folders
     * made for this run; the guard below refuses anything else): `gio mime` writes the person's mimeapps.list and
     * `gio mime <kind>` then answers with the same program, as every other program on the desktop would be told.
     */
    @Test fun theDesktopsOwnGioKeepsItAndAnswersWithIt() {
        val configHome = File(System.getenv("XDG_CONFIG_HOME") ?: ""); val dataHome = File(System.getenv("XDG_DATA_HOME") ?: "")
        org.junit.Assume.assumeTrue("no gio here", DesktopApps.runTool(listOf("gio", "version")))
        assertTrue("not a test home: $configHome", configHome.path.contains("/build/eu-test/") && dataHome.path.contains("/build/eu-test/"))
        write(File(dataHome, "applications/eu-test-reader.desktop"), entry("Test Reader", "true %f", "application/x-eu-test-kind;"))
        val a = DesktopApps(dataHome, emptyList(), configHome)
        val app = a.installed().getValue("eu-test-reader.desktop")
        assertTrue(a.setDefault("application/x-eu-test-kind", app).isSuccess)
        assertTrue(File(configHome, "mimeapps.list").readText().contains("application/x-eu-test-kind=eu-test-reader.desktop"))
        val p = ProcessBuilder("gio", "mime", "application/x-eu-test-kind").redirectErrorStream(true).start()
        val said = p.inputStream.bufferedReader().readText(); p.waitFor()
        assertTrue(said, said.contains("eu-test-reader.desktop"))
    }
}
